package com.qm.updater.repository

import android.util.Log
import com.qm.updater.data.github.GitHubAuthor
import com.qm.updater.data.github.GitHubRelease
import com.qm.updater.data.github.GitHubReleaseAsset
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val SIZE_VALUE = Regex("""(?i)(\d+(?:\.\d+)?)\s*(GB|MB|KB|B)\b""")
private val SEMVER_PRERELEASE = Regex("""^\d+\.\d+(?:\.\d+)?-""")
private val PRERELEASE_WORD = Regex(
    """(?i)(^|[._-])(alpha|beta|rc|pre|preview|nightly|canary|dev|snapshot)([._-]|\d|$)"""
)

/**
 * GitHub Releases 的「无 API」回退通道。
 *
 * 背景：未认证的 GitHub REST API 只有 60 次/小时/IP，移动网络共享出口极容易被 403 限流；
 * 部分国内加速节点也只转发 github.com 网页/附件，不转发 api.github.com。
 * 但 GitHub 自己给每个仓库都提供了无需登录、不走 API 配额的公开页面：
 *   · `/{owner}/{repo}/releases.atom`：最新 Release 的 Atom 订阅（标题、标签、说明、作者）；
 *   · `/{owner}/{repo}/releases/expanded_assets/{tag}`：该 Release 的附件列表 HTML 片段。
 *
 * 当 API 全部线路都不可用时，用这两类公开页面拼出与 REST API 相同结构的 [GitHubRelease]，
 * 让 GitHub 更新源不会因为限流/API 节点失效而整源静默失败。
 *
 * 注意：Atom 不包含 prerelease 标记，这里用标签名做保守判断（semver 预发布后缀或常见
 * alpha/beta/rc/nightly 等关键词），仅在 API 不可用时作为兜底。
 */
class GitHubReleaseFallback(
    private val client: OkHttpClient
) {

    companion object {
        private const val TAG = "GitHubReleaseFallback"

        /** 回退时最多解析多少条记录（只取最近的几条，控制附件片段请求数）。 */
        private const val MAX_RELEASES = 6
    }

    internal data class AtomEntry(
        val tag: String,
        val title: String,
        val body: String,
        val author: String
    )

    suspend fun getReleases(owner: String, repo: String): List<GitHubRelease> = coroutineScope {
        val atomUrl = "https://github.com/$owner/$repo/releases.atom"
        val xml = fetchText(atomUrl)
        val entries = parseAtomEntries(xml).take(MAX_RELEASES)
        if (entries.isEmpty()) {
            Log.w(TAG, "Releases Atom 中没有可用条目：$owner/$repo")
            return@coroutineScope emptyList()
        }
        entries.map { entry ->
            async {
                val assets = runCatching {
                    val url = "https://github.com/$owner/$repo/releases/expanded_assets/${encodeTagPath(entry.tag)}"
                    parseAssetsFragment(fetchText(url))
                }.getOrElse { e ->
                    Log.w(TAG, "获取 $owner/$repo ${entry.tag} 附件片段失败：${e.message ?: e.javaClass.simpleName}")
                    emptyList()
                }
                GitHubRelease(
                    name = entry.title.ifBlank { entry.tag },
                    prerelease = isPrereleaseTag(entry.tag),
                    assets = assets,
                    tag_name = entry.tag,
                    author = GitHubAuthor("https://github.com/${encodePathSegment(owner)}.png?size=120"),
                    body = entry.body
                )
            }
        }.awaitAll()
    }

    private suspend fun fetchText(url: String): String = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/atom+xml,text/html;q=0.9,*/*;q=0.8")
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(IOException("HTTP ${resp.code}"))
                        }
                        return
                    }
                    val text = try {
                        resp.body?.string().orEmpty()
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                        return
                    }
                    if (continuation.isActive) continuation.resume(text)
                }
            }
        })
    }

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun encodeTagPath(tag: String): String =
        tag.split('/').joinToString("/") { encodePathSegment(it) }
}

/**
 * 解析 GitHub Releases Atom XML。纯函数，便于单测。
 */
internal fun parseAtomEntries(xml: String): List<GitHubReleaseFallback.AtomEntry> {
    if (xml.isBlank()) return emptyList()
    return runCatching {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        doc.select("entry").mapNotNull { entry ->
            val link = entry.selectFirst("link[rel=alternate]")?.attr("href")?.trim().orEmpty()
            val rawTag = link.substringAfter("/releases/tag/", "")
                .substringBefore("?")
                .substringBefore("#")
            if (rawTag.isEmpty()) return@mapNotNull null
            val tag = runCatching {
                URLDecoder.decode(rawTag.replace("+", "%2B"), StandardCharsets.UTF_8.name())
            }.getOrDefault(rawTag)
            GitHubReleaseFallback.AtomEntry(
                tag = tag,
                title = entry.selectFirst("title")?.text()?.trim().orEmpty(),
                body = entry.selectFirst("content")?.text().orEmpty(),
                author = entry.selectFirst("author > name")?.text()?.trim().orEmpty()
            )
        }
    }.getOrElse { emptyList() }
}

/**
 * 解析 `releases/expanded_assets/{tag}` 的 HTML 片段。
 *
 * 每个附件是一行 `li.Box-row`，其中包含指向 `/owner/repo/releases/download/...` 的链接、
 * `.text-bold` 文件名、`sha256:` 摘要与文件大小文本（如 `2.12 MB`）。
 */
internal fun parseAssetsFragment(html: String): List<GitHubReleaseAsset> {
    if (html.isBlank()) return emptyList()
    return runCatching {
        val doc = Jsoup.parse(html)
        doc.select("li.Box-row").mapNotNull { li ->
            val link = li.selectFirst("a[href*=\"/releases/download/\"]") ?: return@mapNotNull null
            val href = link.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null
            val url = when {
                href.startsWith("https://") || href.startsWith("http://") -> href
                href.startsWith("/") -> "https://github.com$href"
                else -> "https://github.com/$href"
            }
            // 优先从单独的 <span> 读大小：真实页面里是 `2.12 MB` 这样的独立 span，
            // 也避免相邻行内 span 被 text() 拼成 `812 Bsha256:...` 导致边界匹配失败。
            val sizeText = li.select("span")
                .map { it.text().trim() }
                .firstOrNull { SIZE_VALUE.matches(it) }
            val sizeMatch = sizeText?.let { SIZE_VALUE.find(it) } ?: SIZE_VALUE.find(li.text())
            GitHubReleaseAsset(
                size = sizeMatch?.let { parseAssetSize(it.value) } ?: 0L,
                browser_download_url = url
            )
        }.distinctBy { it.browser_download_url }
    }.getOrElse { emptyList() }
}

/** 把 `2.12 MB` / `812 B` / `1.5 GB` 之类的 GitHub 展示文本换算成字节数。 */
internal fun parseAssetSize(text: String): Long {
    val m = SIZE_VALUE.find(text.trim()) ?: return 0L
    val value = m.groupValues[1].toDoubleOrNull() ?: return 0L
    val multiplier = when (m.groupValues[2].uppercase()) {
        "GB" -> 1024.0 * 1024.0 * 1024.0
        "MB" -> 1024.0 * 1024.0
        "KB" -> 1024.0
        else -> 1.0
    }
    return (value * multiplier).toLong().coerceAtLeast(0L)
}

/** 根据 tag 保守判断 prerelease（仅在无 API 回退时使用）。 */
internal fun isPrereleaseTag(tag: String): Boolean {
    val normalized = tag.trim().removePrefix("v").removePrefix("V")
    return SEMVER_PRERELEASE.containsMatchIn(normalized) || PRERELEASE_WORD.containsMatchIn(normalized)
}