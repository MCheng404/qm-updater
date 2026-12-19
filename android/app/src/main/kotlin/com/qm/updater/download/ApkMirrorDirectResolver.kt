package com.qm.updater.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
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
 * APKMirror 的真实下载流程是两段式页面，而不是页面上任意一个下载链接：
 *  1. 变体页（`.../android-apk-download/`）里只有 `a.downloadButton` 是目标变体的入口，
 *     它指向 `.../download/?key=...` 确认页；页面上同时存在其他版本、相关应用、广告等链接。
 *  2. 确认页里只有 `a#download-link`（`.card-with-tabs` 中文本为 `here` 的链接）才是
 *     本次变体对应的最终文件（`download.php?id=...&key=...`）。
 *
 * 旧实现按文档顺序扫描全页 `a[href]`/`form[action]`，优先取任意 `download.php`，
 * 否则取任意带 `key=` 或 `/download/` 的链接；一旦页面出现广告/其它变体/推荐应用的
 * 下载链接，就会把别的文件当成当前更新下载（抓错文件）。现在改为按 APKMirror 的明确
 * 结构提取，并保留少量旧页面结构兜底。
 */
class ApkMirrorDirectResolver(
	private val client: OkHttpClient
) {

	companion object {
		private const val MAX_HOPS = 4

		const val BROWSER_UA =
			"Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

		private const val DOWNLOAD_LINK_SELECTOR = "a#download-link[href]"
		private const val DOWNLOAD_BUTTON_SELECTOR = "a.downloadButton[href]"
		private const val DOWNLOAD_CARD_SELECTOR = ".card-with-tabs a[href]"

		private fun isApkMirrorHost(host: String?): Boolean {
			val lower = host?.lowercase().orEmpty()
			return lower == "apkmirror.com" || lower.endsWith(".apkmirror.com")
		}

		/** 该地址是否是 APKMirror 的下载页（而不是已解析出的文件直链或 API）。 */
		fun isDownloadPage(url: String): Boolean {
			val parsed = url.toHttpUrlOrNull() ?: return false
			if (!isApkMirrorHost(parsed.host)) return false
			if (isDirectFileUrl(url)) return false
			val path = parsed.encodedPath.lowercase()
			// 变体页（/apk/.../android-apk-download/）、应用页与确认页（/apk/.../download/?key=...）
			// 都需要交给解析器；download.php / .apkm 等文件直链已在上面排除。
			return path.contains("/apk/") || path.contains("/download/")
		}

		/** 是否已经是可以直接下载安装包的地址。 */
		fun isDirectFileUrl(url: String): Boolean {
			val parsed = url.toHttpUrlOrNull() ?: return false
			if (!isApkMirrorHost(parsed.host)) return false
			val path = parsed.encodedPath.lowercase()
			return path.contains("download.php") ||
				path.endsWith(".apk") ||
				path.endsWith(".apkm") ||
				path.endsWith(".xapk") ||
				path.endsWith(".apks") ||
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

		private fun resolveApkMirrorUrl(baseUri: URI, raw: String): String? {
			if (raw.isBlank() || raw.startsWith("#") || raw.startsWith("javascript:", true)) return null
			val absolute = runCatching { baseUri.resolve(raw.trim()).toString() }.getOrNull() ?: return null
			val parsed = absolute.toHttpUrlOrNull() ?: return null
			if (!isApkMirrorHost(parsed.host)) return null
			return absolute
		}

		private fun Element.absApkMirrorUrl(baseUri: URI, attr: String): String? =
			resolveApkMirrorUrl(baseUri, attr(attr))

		/** `a.downloadButton` 是否是 APKMirror Bundle（分卷包）按钮。 */
		private fun isBundleButton(element: Element): Boolean {
			val text = element.text()
			val href = element.attr("href")
			return text.contains("bundle", ignoreCase = true) ||
				href.contains("bundle", ignoreCase = true)
		}

		private fun looksLikeIntermediateDownload(url: String): Boolean {
			if (isDirectFileUrl(url)) return false
			val parsed = url.toHttpUrlOrNull() ?: return false
			val path = parsed.encodedPath.lowercase()
			val hasKey = parsed.queryParameter("key") != null
			return hasKey && (path.contains("/download/") || path.contains("download.php"))
		}

		private fun extractDownloadButton(
			document: Document,
			baseUri: URI,
			preferBundle: Boolean = false
		): String? {
			val buttons = document.select(DOWNLOAD_BUTTON_SELECTOR)
				.mapNotNull { element -> element.absApkMirrorUrl(baseUri, "href")?.let { element to it } }
			if (buttons.isEmpty()) return null
			val bundle = buttons.firstOrNull { (element, _) -> isBundleButton(element) }
			val plainApk = buttons.firstOrNull { (element, _) -> !isBundleButton(element) }
			// 同一页面可能同时提供普通 APK 与 APK Bundle 两个按钮：
			//  - 来源标记为 bundle（Link.Xapk）时必须走 Bundle 按钮，否则会把普通 APK
			//    交给分卷安装器报「压缩包内没有 APK」；
			//  - 普通下载默认优先单文件 APK；只有页面没有 APK 按钮时才回退 Bundle。
			return (if (preferBundle) bundle ?: plainApk else plainApk ?: bundle)?.second
		}

		private fun extractConfirmationDownloadLink(document: Document, baseUri: URI): String? {
			// 真实确认页：<a id="download-link" href="/wp-content/.../download.php?id=...&key=...">here</a>
			document.selectFirst(DOWNLOAD_LINK_SELECTOR)
				?.absApkMirrorUrl(baseUri, "href")
				?.takeIf { isDirectFileUrl(it) }
				?.let { return it }

			val cardLinks = document.select(DOWNLOAD_CARD_SELECTOR)
				.mapNotNull { element ->
					element.absApkMirrorUrl(baseUri, "href")?.let { element to it }
				}
			// 确认页卡片里文本为 here 的链接才是文件；同卡片中的 Google Play / APKMirror 安装器链接要跳过。
			cardLinks.firstOrNull { (element, url) ->
				element.text().trim().equals("here", ignoreCase = true) && isDirectFileUrl(url)
			}?.let { return it.second }
			cardLinks.firstOrNull { (_, url) -> isDirectFileUrl(url) }?.let { return it.second }
			return null
		}

		/**
		 * 从页面 HTML 中找出「下一步」地址。
		 *
		 * 按优先级：
		 *  1. 确认页的 `a#download-link`（或 `.card-with-tabs` 中文本为 here 的链接）——最终文件；
		 *  2. 变体页的 `a.downloadButton` —— 本次选中变体的确认页/直链（若同时有 APK 与 Bundle，取 APK）；
		 *  3. 旧版/兜底结构：明确的 `here` 直链、`download.php`，最后才是带 `key=` 的下载确认页。
		 *
		 * 不再把全页任意 `download.php` / `.apk` 链接置于 `downloadButton` 之前，避免广告或
		 * 其他版本/推荐应用的下载链接被误抓。返回经 baseUrl 解析后的绝对 HTTPS 地址；找不到返回 null。
		 */
		fun extractNextUrl(html: String, baseUrl: String, preferBundle: Boolean = false): String? {
			if (html.isBlank()) return null
			val document = Jsoup.parse(html, baseUrl)
			val baseUri = runCatching { URI(baseUrl) }.getOrNull() ?: return null

			// 1. 确认页专属的最终下载链接（a#download-link / 卡片里的 here）必须先于 downloadButton：
			//    确认页可能还带有侧栏的 downloadButton，优先它才能保证拿到当前变体的真实文件。
			//    变体页的普通 downloadButton 不会被这些选择器命中，不受影响。
			extractConfirmationDownloadLink(document, baseUri)?.let { return it }

			// 2. 变体页的下载按钮（APKMirror 页面中唯一对应「当前选中变体」的入口）
			extractDownloadButton(document, baseUri, preferBundle)?.let { return it }

			val allResolved = document.select("a[href], form[action]")
				.mapNotNull { element ->
					val attr = if (element.hasAttr("href")) "href" else "action"
					element.absApkMirrorUrl(baseUri, attr)?.takeIf { it != baseUrl }
				}
				.distinct()

			// 3. 兜底：文本为 here 的直链（旧版确认页没有 id / card 容器时）
			document.select("a[href]")
				.mapNotNull { element ->
					if (!element.text().trim().equals("here", ignoreCase = true)) return@mapNotNull null
					element.absApkMirrorUrl(baseUri, "href")
				}
				.firstOrNull { isDirectFileUrl(it) }
				?.let { return it }

			// 4. 兜底：页面上唯一的 download.php 直链（仍放在 downloadButton 之后，避免抢跑）
			allResolved.firstOrNull { url ->
				url.toHttpUrlOrNull()?.encodedPath?.contains("download.php", ignoreCase = true) == true
			}?.let { return it }

			// 5. 最后才回退到带 key 的中间下载页
			return allResolved.firstOrNull { looksLikeIntermediateDownload(it) }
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
	 * 否则使用解析器内置移动浏览器 UA。跳到中间页或直链时都会继续携带同一组凭据。
	 */
	suspend fun resolve(
		pageUrl: String,
		clearance: CloudflareClearance? = null,
		preferBundle: Boolean = false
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
				// 防御：这一跳如果返回的不是网页，就说明它其实已经是文件。
				// 不做这个判断的话，下面会把整个安装包读进内存当 HTML 解析（OOM + 解析失败）。
				val contentType = resp.header("Content-Type").orEmpty()
				if (contentType.isNotBlank() && !contentType.contains("html", ignoreCase = true)) {
					return@withContext ApkMirrorResolvedLink(current, referer, downloadHeaders(referer, clearance))
				}
				body = resp.body?.string().orEmpty()
			}
			if (looksLikeChallenge(code, cfMitigated, body)) {
				throw ApkMirrorChallengeException()
			}
			if (code !in 200..299) {
				throw ApkMirrorResolveException("APKMirror 返回 HTTP $code")
			}
			val next = extractNextUrl(body, current, preferBundle)
				?: throw ApkMirrorResolveException("APKMirror 下载页中没有找到下载链接（第 ${hop + 1} 步）")
			if (isDirectFileUrl(next)) {
				return@withContext ApkMirrorResolvedLink(next, current, downloadHeaders(current, clearance))
			}
			if (next == current) {
				throw ApkMirrorResolveException("APKMirror 下载页链接循环")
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