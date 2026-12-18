package com.qm.updater.download.cloud

import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/**
 * 从软件下载站文章页提取网盘分享链接。
 *
 * 目前适配两类页面（均为子比/Dux 主题常见格式）：
 *  - gndown.com：下载按钮为 `/target/<base64>`；
 *  - osssr.com：下载按钮为 `/link?url=<base64>&sig=...`，同时链接文本直接显示网盘地址。
 * 另外也会识别正文里直接出现的各网盘链接。
 */
object CloudArticleParser {

	fun candidates(html: String, articleUrl: String): List<String> {
		val document = Jsoup.parse(html, articleUrl)
		val result = LinkedHashSet<String>()
		for (anchor in document.select("a[href]")) {
			val href = anchor.attr("href").trim()
			val absolute = runCatching { anchor.absUrl("href") }.getOrDefault("").ifBlank { href }
			extractCandidate(absolute)?.let { result += it }
			extractCandidate(anchor.text().trim())?.let { result += it }
		}
		// 少数页面把网盘链接放在纯文本或 data-url 属性里
		for (element in document.select("[data-url], [data-href]")) {
			for (attr in listOf("data-url", "data-href")) {
				extractCandidate(element.attr(attr).trim())?.let { result += it }
			}
		}
		return result.toList()
	}

	private fun extractCandidate(raw: String): String? {
		if (raw.isBlank()) return null
		val text = raw.trim().trimEnd('。', '，', '；', '、', ')', '）')
		if (text.startsWith("http://") || text.startsWith("https://")) {
			val uri = runCatching { URI(text) }.getOrNull() ?: return null
			val host = uri.host.orEmpty().lowercase()
			when {
				host.endsWith("gndown.com") && uri.path.orEmpty().startsWith("/target/") -> {
					val encoded = uri.path.orEmpty().removePrefix("/target/").trim('/')
					return decodeBase64(encoded)?.takeIf { isCloudUrl(it) }
				}
				host.endsWith("osssr.com") && uri.path.orEmpty().startsWith("/link") -> {
					val encoded = queryParam(uri.rawQuery, "url") ?: queryParam(uri.rawQuery, "u")
					return encoded?.let { decodeBase64(it) }?.takeIf { isCloudUrl(it) }
				}
				isCloudUrl(text) -> return text
			}
		}
		return null
	}

	fun decodeBase64(value: String): String? {
		var normalized = value.trim().replace(' ', '+').replace('-', '+').replace('_', '/')
		while (normalized.length % 4 != 0) normalized += "="
		return runCatching { String(Base64.getDecoder().decode(normalized), Charsets.UTF_8) }
			.getOrNull()?.trim()?.takeIf { it.startsWith("http") }
	}

	fun isCloudUrl(url: String): Boolean = providerFor(url) != null

	fun providerFor(url: String): CloudProvider? {
		val host = runCatching { URI(url.trim()).host }.getOrNull()?.lowercase() ?: return null
		return when {
			host.contains("lanzou") || host.contains("lanzn") -> CloudProvider.LANZOU
			host.contains("ctfile.") -> CloudProvider.CTFILE
			host == "pan.quark.cn" -> CloudProvider.QUARK
			host.contains("123pan") || Regex("""^[a-z0-9.-]*123\d{3}\.com$""").matches(host) -> CloudProvider.PAN123
			host == "pan.baidu.com" || host == "yun.baidu.com" -> CloudProvider.BAIDU
			else -> null
		}
	}

	private fun queryParam(query: String?, key: String): String? {
		if (query.isNullOrBlank()) return null
		return query.split('&').firstOrNull { it.substringBefore('=') == key }
			?.substringAfter('=', "")
			?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
	}
}

internal fun cloudPriority(provider: CloudProvider): Int = when (provider) {
	CloudProvider.LANZOU -> 100
	CloudProvider.CTFILE -> 90
	CloudProvider.QUARK -> 80
	CloudProvider.PAN123 -> 70
	CloudProvider.BAIDU -> 60
	CloudProvider.UNKNOWN -> 0
}