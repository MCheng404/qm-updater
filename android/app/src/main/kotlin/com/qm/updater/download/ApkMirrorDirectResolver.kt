package com.qm.updater.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URI

/** APKMirror 页面触发了 Cloudflare 人机认证，需要回退到浏览器打开下载页。 */
class ApkMirrorChallengeException(cause: Throwable? = null) :
	IOException("APKMirror Cloudflare challenge", cause)

/** APKMirror 下载页结构无法解析或请求失败（不是 Cloudflare 认证）。 */
class ApkMirrorResolveException(message: String, cause: Throwable? = null) :
	IOException(message, cause)

/** 解析出的可下载直链、下载时应携带的来源页以及请求头。 */
data class ApkMirrorResolvedLink(
	val url: String,
	val referer: String,
	val headers: Map<String, String>
)

/**
 * APKMirror 直链解析器。
 *
 * 默认流程：APKMirror 的 `.../android-apk-download/` 页面通常先给出一个带 `key=` 的中间页，
 * 中间页再给出真实安装包（`download.php?id=...&key=...` 或 `.apk` 直链）。这里用桌面浏览器
 * 请求头模拟浏览器依次访问，最多跟随 [MAX_HOPS] 跳（不真正下载中间文件），
 * 遇到 Cloudflare 挑战立即抛出 [ApkMirrorChallengeException] 交给上层回退浏览器。
 */
class ApkMirrorDirectResolver(
	private val client: OkHttpClient
) {

	companion object {
		private const val MAX_HOPS = 3

		const val BROWSER_UA =
			"Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

		/** 该地址是否是 APKMirror 的下载页（而不是已解析出的文件直链或 API）。 */
		fun isDownloadPage(url: String): Boolean {
			val parsed = url.toHttpUrlOrNull() ?: return false
			if (!parsed.host.endsWith("apkmirror.com", ignoreCase = true)) return false
			val path = parsed.encodedPath.lowercase()
			return path.contains("/apk/") || (path.contains("/download/") && parsed.queryParameter("key") == null)
		}

		/** 是否已经是可以直接下载安装包的地址。 */
		fun isDirectFileUrl(url: String): Boolean {
			val parsed = url.toHttpUrlOrNull() ?: return false
			val path = parsed.encodedPath.lowercase()
			return path.contains("download.php") ||
				path.endsWith(".apk") ||
				parsed.host.startsWith("download.", ignoreCase = true)
		}

		/**
		 * Cloudflare 人机认证检测。
		 *
		 * APKMirror 实测在挑战时返回 HTTP 403 + `Cf-Mitigated: challenge`，正文为
		 * `Just a moment...` 且包含 `challenge-platform` / `cf-chl` 脚本；这里同时检查
		 * 响应头和正文，避免不同节点只返回其中一部分特征时漏判。
		 */
		fun looksLikeChallenge(statusCode: Int, cfMitigated: String?, body: String): Boolean {
			if (cfMitigated?.contains("challenge", ignoreCase = true) == true) return true
			val head = body.take(8192).lowercase()
			val bodyChallenge = head.contains("just a moment") ||
				head.contains("challenge-platform") ||
				head.contains("cf-chl") ||
				head.contains("enable javascript and cookies to continue")
			if (!bodyChallenge) return false
			return statusCode == 403 || statusCode == 503 || statusCode == 429 || statusCode == 200
		}

		/**
		 * 从页面 HTML 中找出「下一步」地址：优先直接文件链接，其次带 key 的中间下载页。
		 * 返回经 baseUrl 解析后的绝对 HTTPS 地址；找不到返回 null。
		 */
		fun extractNextUrl(html: String, baseUrl: String): String? {
			if (html.isBlank()) return null
			val document = Jsoup.parse(html, baseUrl)
			val baseUri = runCatching { URI(baseUrl) }.getOrNull() ?: return null

			val candidates = mutableListOf<String>()
			val elements: List<Element> = buildList {
				addAll(document.select("a[href]"))
				addAll(document.select("form[action]"))
			}
			for (element in elements) {
				val raw = element.attr("href").ifBlank { element.attr("action") }.trim()
				if (raw.isBlank() || raw.startsWith("#") || raw.startsWith("javascript:", true)) continue
				val absolute = runCatching { baseUri.resolve(raw).toString() }.getOrNull() ?: continue
				val parsed = absolute.toHttpUrlOrNull() ?: continue
				if (!parsed.host.endsWith("apkmirror.com", ignoreCase = true)) continue
				if (absolute == baseUrl) continue
				if (candidates.any { it == absolute }) continue
				candidates += absolute
			}

			candidates.firstOrNull { isDirectFileUrl(it) }?.let { return it }
			return candidates.firstOrNull { url ->
				val lower = url.lowercase()
				(lower.contains("key=") || lower.contains("/download/")) && !isDirectFileUrl(url)
			}
		}
	}

	private fun browserRequest(
		url: String,
		referer: String,
		clearance: CloudflareClearance? = null
	): Request = Request.Builder()
		.url(url)
		.header("User-Agent", clearance?.userAgent?.takeIf { it.isNotBlank() } ?: BROWSER_UA)
		.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
		.header("Accept-Language", "en-US,en;q=0.9")
		.header("Referer", referer)
		.apply {
			if (clearance != null && clearance.cookieHeader.isNotBlank()) {
				header("Cookie", clearance.cookieHeader)
			}
		}
		.build()

	/**
	 * 解析下载页直链。
	 *
	 * [clearance] 非空时沿用 WebView 验证得到的 `cf_clearance` Cookie 与同一 User-Agent；
	 * 否则使用解析器内置桌面 UA。跳到中间页或直链时都会继续携带同一组凭据。
	 */
	suspend fun resolve(
		pageUrl: String,
		clearance: CloudflareClearance? = null
	): ApkMirrorResolvedLink = withContext(Dispatchers.IO) {
		var current = pageUrl
		var referer = "https://www.apkmirror.com/"
		for (hop in 0 until MAX_HOPS) {
			if (isDirectFileUrl(current)) {
				return@withContext ApkMirrorResolvedLink(current, referer, downloadHeaders(referer, clearance))
			}
			val response = try {
				client.newCall(browserRequest(current, referer, clearance)).execute()
			} catch (io: IOException) {
				throw ApkMirrorResolveException("请求 APKMirror 下载页失败", io)
			}
			val body: String
			val code: Int
			val cfMitigated: String?
			response.use { resp ->
				code = resp.code
				cfMitigated = resp.header("cf-mitigated")
				body = resp.body?.string().orEmpty()
			}
			if (looksLikeChallenge(code, cfMitigated, body)) {
				throw ApkMirrorChallengeException()
			}
			if (code !in 200..299) {
				throw ApkMirrorResolveException("APKMirror 返回 HTTP $code")
			}
			val next = extractNextUrl(body, current)
				?: throw ApkMirrorResolveException("APKMirror 下载页中没有找到下载链接（第 ${hop + 1} 步）")
			if (isDirectFileUrl(next)) {
				return@withContext ApkMirrorResolvedLink(next, current, downloadHeaders(current, clearance))
			}
			referer = current
			current = next
		}
		// 达到最大跳数后若 last current 仍是中间页，视为解析失败
		throw ApkMirrorResolveException("APKMirror 下载页跳转层级过多")
	}

	private fun downloadHeaders(
		referer: String,
		clearance: CloudflareClearance? = null
	): Map<String, String> = buildMap {
		put("User-Agent", clearance?.userAgent?.takeIf { it.isNotBlank() } ?: BROWSER_UA)
		put("Accept", "*/*")
		put("Referer", referer)
		if (clearance != null && clearance.cookieHeader.isNotBlank()) {
			put("Cookie", clearance.cookieHeader)
		}
	}
}