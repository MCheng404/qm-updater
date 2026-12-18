package com.qm.updater.repository

import android.net.Uri
import com.qm.updater.data.extension.BuiltinExtensions
import com.qm.updater.data.extension.InstalledSourceExtension
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.ExtensionSourceIcon
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.Source
import com.qm.updater.download.cloud.CLOUD_DESKTOP_UA
import com.qm.updater.search.SearchQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 内置扩展示例的原生执行器。
 *
 * 两个示例站均为 WordPress + Dux/子比主题，列表页共用 `article.excerpt` 结构；
 * 这里只需要解析标题、摘要、缩略图和文章链接。文章页内的网盘分享链接不在列表阶段解析，
 * 而是点击下载时由 [com.qm.updater.download.cloud.CloudDriveResolver] 统一提取并解析直链。
 */
internal class BuiltinExtensionRunner(private val client: OkHttpClient) {

	private data class Site(
		val id: String,
		val hostSuffix: String,
		val host: String,
		val categoryUrl: String,
		val displayName: String
	)

	private val sites = listOf(
		Site(
			id = BuiltinExtensions.GNDOWN_ID,
			hostSuffix = "gndown.com",
			host = "https://www.gndown.com",
			categoryUrl = "https://www.gndown.com/category/anzhuoruanjian/anzhuoyingyong",
			displayName = "GnDown"
		),
		Site(
			id = BuiltinExtensions.OSSSR_ID,
			hostSuffix = "osssr.com",
			host = "https://www.osssr.com",
			categoryUrl = "https://www.osssr.com/category/android",
			displayName = "OSSSR"
		)
	)

	private fun siteFor(extension: InstalledSourceExtension): Site? =
		sites.firstOrNull { it.id == extension.id }

	suspend fun search(extension: InstalledSourceExtension, query: SearchQuery): List<AppUpdate> {
		val site = siteFor(extension) ?: return emptyList()
		if (query.isBlank) return emptyList()
		val raw = query.raw.trim()
		val results = if (query.urlLike) {
			val url = if (raw.startsWith("http", true)) raw else "https://$raw"
			val host = runCatching { URI(url).host }.getOrNull()?.lowercase(Locale.ROOT).orEmpty()
			if (!host.endsWith(site.hostSuffix)) return emptyList()
			if (looksLikeArticleUrl(url)) {
				val html = fetchHtml(url) ?: return emptyList()
				listOfNotNull(parseArticle(extension, site, html, url))
			} else {
				parseList(extension, site, fetchHtml(url) ?: return emptyList(), url)
			}
		} else {
			val searchUrl = "${site.host}/?s=${URLEncoder.encode(raw, Charsets.UTF_8.name()).replace("+", "%20")}"
			parseList(extension, site, fetchHtml(searchUrl) ?: return emptyList(), searchUrl)
		}
		return results
			.distinctBy { it.officialUrl }
			.take(30)
	}

	private suspend fun fetchHtml(url: String): String? {
		val request = Request.Builder()
			.url(url)
			.header("User-Agent", CLOUD_DESKTOP_UA)
			.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
			.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
			.build()
		return try {
			val response = client.newCall(request).await()
			response.use { resp ->
				if (!resp.isSuccessful) return null
				val body = resp.body ?: return null
				val length = body.contentLength()
				if (length > 3 * 1024 * 1024) return null
				withContext(Dispatchers.IO) { body.string() }
			}
		} catch (e: IOException) {
			null
		}
	}

	private fun parseList(
		extension: InstalledSourceExtension,
		site: Site,
		html: String,
		requestUrl: String
	): List<AppUpdate> {
		val document = Jsoup.parse(html, requestUrl)
		val articles = document.select("article.excerpt, article")
		if (articles.isEmpty()) return emptyList()
		val result = mutableListOf<AppUpdate>()
		for (article in articles) {
			val anchor = article.selectFirst("header h2 a, h2 a, h3 a") ?: article.selectFirst("a[href]") ?: continue
			val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }
			if (!looksLikeArticleUrl(href)) continue
			val title = cleanTitle(
				anchor.text().ifBlank { anchor.attr("title") }.ifBlank { article.selectFirst("h2, h3")?.text().orEmpty() }
			)
			if (title.isBlank()) continue
			val summary = article.selectFirst("p.note, .note, p")?.text()?.trim().orEmpty().take(600)
			val icon = article.selectFirst("img.thumb, img")?.let { imageUrl(it, requestUrl) }.orEmpty()
			result += buildUpdate(extension, site, title, href, summary, icon)
		}
		return result
	}

	private fun parseArticle(
		extension: InstalledSourceExtension,
		site: Site,
		html: String,
		url: String
	): AppUpdate? {
		val document = Jsoup.parse(html, url)
		val title = cleanTitle(
			document.selectFirst("h1")?.text()
				?: document.selectFirst("meta[property=og:title]")?.attr("content")
				?: document.title()
		)
		if (title.isBlank()) return null
		val summary = document.selectFirst("meta[name=description]")?.attr("content")
			?: document.selectFirst("article p")?.text().orEmpty()
		val icon = document.selectFirst("meta[property=og:image]")?.attr("content")
			?: document.selectFirst("article img")?.let { imageUrl(it, url) }.orEmpty()
		return buildUpdate(extension, site, title, url, summary.trim().take(600), icon)
	}

	private fun buildUpdate(
		extension: InstalledSourceExtension,
		site: Site,
		title: String,
		articleUrl: String,
		summary: String,
		iconUrl: String
	): AppUpdate {
		val host = runCatching { URI(articleUrl).host }.getOrNull()?.lowercase(Locale.ROOT) ?: site.hostSuffix
		return AppUpdate(
			name = title.take(120),
			packageName = "official.$host",
			version = "",
			oldVersion = "",
			versionCode = 0L,
			oldVersionCode = 0L,
			source = Source(extension.manifest.name, ExtensionSourceIcon),
			iconUri = iconUrl.takeIf { it.startsWith("http") }?.let { Uri.parse(it) } ?: Uri.EMPTY,
			link = Link.Url(articleUrl, 0L, site.host + "/"),
			whatsNew = summary,
			officialUrl = articleUrl,
			metadataPending = true,
			searchKeywords = "${site.displayName} ${extension.manifest.name} $articleUrl"
		)
	}

	private fun imageUrl(img: Element, baseUrl: String): String {
		val raw = img.attr("data-src").ifBlank { img.attr("data-original").ifBlank { img.attr("src") } }
		if (raw.isBlank()) return ""
		return runCatching { URI(baseUrl).resolve(raw).toString() }.getOrDefault(raw)
	}

	private fun cleanTitle(text: String): String {
		var title = text.replace(Regex("\\s+"), " ").trim()
		title = title.substringBefore(" - ").substringBefore(" – ").substringBefore(" | ").trim()
		title = title.removeSuffix("- GnDown").removeSuffix("- OSSSR").trim()
		return title
	}

	private fun looksLikeArticleUrl(url: String): Boolean {
		val path = runCatching { URI(url).path }.getOrNull()?.lowercase(Locale.ROOT) ?: return false
		if (path.contains("/category/") || path.contains("/page/") || path.contains("/tag/")) return false
		return path.endsWith(".html") || Regex("/\\d+/?$").matches(path) || path.contains("/archives/")
	}

	private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
		continuation.invokeOnCancellation { runCatching { cancel() } }
		enqueue(object : Callback {
			override fun onFailure(call: Call, e: IOException) {
				if (continuation.isActive) continuation.resumeWithException(e)
			}

			override fun onResponse(call: Call, response: Response) {
				if (continuation.isActive) continuation.resume(response) else response.close()
			}
		})
	}
}