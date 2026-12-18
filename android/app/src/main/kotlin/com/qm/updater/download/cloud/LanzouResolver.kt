package com.qm.updater.download.cloud

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder

/**
 * 蓝奏云分享链接解析。
 *
 * 支持：
 *  - 单文件（/i...、/tp/... 与旧版任意 ID）；
 *  - 文件夹（/b...、/filemoreajax.php）：自动挑选目录里的 APK；
 *  - 旧版 /ajaxm.php 与新版 /ajaxfiles.php 两套下载流程。
 *
 * 蓝奏云通常无需登录；个别网络出口会触发「验证并下载」页，此时直接回退为明确错误提示。
 */
internal class LanzouResolver(private val http: CloudHttp) {

	suspend fun resolve(url: String, config: CloudDriveConfig): CloudDownloadTarget {
		val uri = runCatching { URI(url) }.getOrNull()
			?: throw CloudDriveException("蓝奏云链接格式不正确")
		val origin = "${uri.scheme}://${uri.host}"
		val headers = mapOf(
			"User-Agent" to CLOUD_DESKTOP_UA,
			"Referer" to "$origin/"
		)
		val password = queryParam(uri.rawQuery, "pwd").orEmpty()
			.ifBlank { queryParam(uri.rawQuery, "p").orEmpty() }

		val first = http.get(url, headers)
		if (!first.successful && first.code != 404) throw CloudDriveException("蓝奏云页面打开失败（HTTP ${first.code}）")
		val html = first.body
		if (html.contains("系统发现您的网络异常") || html.contains("验证并下载")) {
			throw CloudDriveException("蓝奏云要求浏览器验证后下载，请稍后重试")
		}

		val path = uri.rawPath.orEmpty()
		val fileId = path.trim('/').split('/').lastOrNull().orEmpty()
		val isFolder = path.contains("/b") || html.contains("filemoreajax.php") && !html.contains("/ajaxfiles.php")
		if (isFolder) {
			val apkId = resolveFolderApkId(html, origin, headers)
				?: throw CloudDriveException("蓝奏云文件夹里没有找到 APK 文件")
			val fileUrl = "$origin/$apkId"
			return resolveSingleFile(fileUrl, origin, headers, password)
		}
		return resolveSingleFile(url, origin, headers, password, firstHtml = html)
	}

	private suspend fun resolveFolderApkId(html: String, origin: String, headers: Map<String, String>): String? {
		val postPath = LanzouHtml.postPath(html) ?: return null
		val fields = LinkedHashMap<String, String>()
		for (key in listOf("lx", "fid", "uid", "puid", "rep", "up", "vip", "webfoldersign", "t", "k", "ls")) {
			LanzouHtml.property(html, key)?.let { fields[key] = it }
		}
		fields["pg"] = "1"
		if ("lx" !in fields) fields["lx"] = "2"
		if ("rep" !in fields) fields["rep"] = "0"
		if ("up" !in fields) fields["up"] = "1"
		if ("webfoldersign" !in fields) fields["webfoldersign"] = ""
		val postUrl = if (postPath.startsWith("http")) postPath else origin + postPath
		val response = http.postForm(postUrl, fields, headers)
		if (!response.successful) return null
		val root = runCatching { JsonParser.parseString(response.body) }.getOrNull()
			?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
		val list = root.getAsJsonArray("text") ?: return null
		val apks = list.mapNotNull { element ->
			val obj = runCatching { element.asJsonObject }.getOrNull() ?: return@mapNotNull null
			val id = obj.string("id").orEmpty()
			val name = obj.string("name_all").orEmpty()
			if (id.isBlank() || !name.lowercase().endsWith(".apk")) null else Triple(id, name, obj.string("size").orEmpty())
		}
		// 优先选名称里带 arm64 / v8a 的包，没有就取列表第一个
		return apks.firstOrNull { it.second.contains("arm64", true) || it.second.contains("v8a", true) }?.first
			?: apks.firstOrNull()?.first
	}

	private suspend fun resolveSingleFile(
		url: String,
		origin: String,
		headers: Map<String, String>,
		password: String,
		firstHtml: String? = null
	): CloudDownloadTarget {
		val html = firstHtml ?: http.get(url, headers).let { response ->
			if (!response.successful) throw CloudDriveException("蓝奏云文件页打开失败（HTTP ${response.code}）")
			if (response.body.contains("系统发现您的网络异常")) {
				throw CloudDriveException("蓝奏云要求浏览器验证后下载，请稍后重试")
			}
			response.body
		}
		val pageHeaders = headers + ("Referer" to url)

		// 旧版带密码页
		if (html.contains("passwdinput") || (html.contains("'sign'") && html.contains("downprocess"))) {
			return resolveLegacyPage(html, origin, pageHeaders, password)
		}

		// 新版 iframe -> /fn?... -> /ajaxfiles.php
		val iframeSrc = LanzouHtml.iframeSrc(html)
		if (iframeSrc != null) {
			val iframeUrl = if (iframeSrc.startsWith("http")) iframeSrc else origin + iframeSrc
			val iframe = http.get(iframeUrl, pageHeaders + ("Referer" to url))
			if (!iframe.successful) throw CloudDriveException("蓝奏云下载页打开失败（HTTP ${iframe.code}）")
			val iframeHtml = iframe.body
			if (iframeHtml.contains("ajaxfiles.php")) return resolveAjaxFiles(iframeHtml, origin, pageHeaders + ("Referer" to iframeUrl))
			if (iframeHtml.contains("ajaxm.php") || iframeHtml.contains("downprocess")) {
				return resolveLegacyPage(iframeHtml, origin, pageHeaders + ("Referer" to iframeUrl), password)
			}
			throw CloudDriveException("蓝奏云页面结构已变化，暂时无法解析")
		}

		// 有些域名直接在主页面给出 ajaxfiles.php
		if (html.contains("ajaxfiles.php")) return resolveAjaxFiles(html, origin, pageHeaders)
		if (html.contains("ajaxm.php")) return resolveLegacyPage(html, origin, pageHeaders, password)
		throw CloudDriveException("蓝奏云页面结构已变化，暂时无法解析")
	}

	private suspend fun resolveAjaxFiles(html: String, origin: String, headers: Map<String, String>): CloudDownloadTarget {
		val postPath = LanzouHtml.postPath(html)
			?: throw CloudDriveException("蓝奏云未找到下载接口")
		val sign = LanzouHtml.variable(html, "wp_sign")
			?: throw CloudDriveException("蓝奏云未找到下载签名")
		val ajaxdata = LanzouHtml.variable(html, "ajaxdata").orEmpty()
		val down3 = LanzouHtml.variable(html, "down_3").orEmpty()
		val fields = linkedMapOf(
			"action" to "downprocess",
			"websignkey" to ajaxdata,
			"signs" to ajaxdata,
			"sign" to sign,
			"websign" to "",
			"kd" to "0",
			"ves" to "1"
		)
		val postUrl = if (postPath.startsWith("http")) postPath else origin + postPath
		val response = http.postForm(postUrl, fields, headers)
		if (!response.successful) throw CloudDriveException("蓝奏云下载接口失败（HTTP ${response.code}）")
		val root = runCatching { JsonParser.parseString(response.body) }.getOrNull()?.asJsonObject
			?: throw CloudDriveException("蓝奏云下载接口返回异常")
		if (root.string("zt") != "1") throw CloudDriveException("蓝奏云下载链接获取失败")
		val dom = root.string("dom").orEmpty().ifBlank { "https://developer2oss.lanzouc.com:661" }
		val tail = root.string("url").orEmpty()
		if (tail.isBlank()) throw CloudDriveException("蓝奏云下载链接为空")
		val direct = if (tail.startsWith("http")) tail else "$dom/file/$tail$down3"
		return CloudDownloadTarget(
			url = direct,
			headers = mapOf(
				"User-Agent" to CLOUD_DESKTOP_UA,
				"Referer" to (headers["Referer"] ?: "$origin/")
			),
			provider = CloudProvider.LANZOU
		)
	}

	private suspend fun resolveLegacyPage(
		html: String,
		origin: String,
		headers: Map<String, String>,
		password: String
	): CloudDownloadTarget {
		val postPath = LanzouHtml.postPath(html)
			?: throw CloudDriveException("蓝奏云未找到提交地址")
		val postUrl = if (postPath.startsWith("http")) postPath else origin + postPath
		val fields = LinkedHashMap<String, String>()
		fields["action"] = "downprocess"
		fields["ves"] = "1"
		LanzouHtml.property(html, "sign")?.let { fields["sign"] = it }
		LanzouHtml.property(html, "signs")?.let { fields["signs"] = it }
		LanzouHtml.property(html, "websign")?.let { fields["websign"] = it }
		LanzouHtml.property(html, "websignkey")?.let { fields["websignkey"] = it }
		if (password.isNotBlank()) {
			fields["p"] = password
			fields["kd"] = "1"
		}
		if (fields["sign"].isNullOrBlank()) {
			// 旧版无密码页通常只有 iframe 里的 sign
			LanzouHtml.variable(html, "wp_sign")?.let { fields["sign"] = it }
		}
		if (fields["sign"].isNullOrBlank()) throw CloudDriveException("蓝奏云未找到下载签名")

		val response = http.postForm(postUrl, fields, headers)
		if (!response.successful) throw CloudDriveException("蓝奏云下载接口失败（HTTP ${response.code}）")
		val root = runCatching { JsonParser.parseString(response.body) }.getOrNull()?.asJsonObject
		if (root == null) {
			// 密码错误时接口可能返回 HTML
			throw CloudDriveException("蓝奏云链接解析失败，可能访问密码不正确")
		}
		val zt = root.string("zt")
		if (zt != null && zt != "1") {
			throw CloudDriveException(root.string("inf").orEmpty().ifBlank { "蓝奏云链接解析失败，可能访问密码不正确" })
		}
		val dom = root.string("dom").orEmpty()
		val tail = root.string("url").orEmpty()
		if (tail.isBlank()) throw CloudDriveException("蓝奏云下载链接为空")
		val direct = if (tail.startsWith("http")) tail else "${dom.ifBlank { origin }}/file/$tail"
		return CloudDownloadTarget(
			url = direct,
			headers = mapOf(
				"User-Agent" to CLOUD_DESKTOP_UA,
				"Referer" to (headers["Referer"] ?: "$origin/")
			),
			provider = CloudProvider.LANZOU
		)
	}

	private fun queryParam(query: String?, key: String): String? {
		if (query.isNullOrBlank()) return null
		return query.split('&').firstOrNull { it.substringBefore('=') == key }
			?.substringAfter('=', "")
			?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
	}

	private fun JsonObject.string(key: String): String? {
		val element = get(key) ?: return null
		if (element.isJsonNull || !element.isJsonPrimitive) return null
		return runCatching { element.asString }.getOrNull()
	}
}

/** 蓝奏云 HTML 纯解析逻辑（供解析器与单测共用）。 */
internal object LanzouHtml {
	private val POST_URL = Regex("""url\s*:\s*['"]([^'"]+)['"]""")
	private val IFRAME = Regex("""<iframe[^>]+src=["']([^"']*/fn\?[^"']+)["']""", RegexOption.IGNORE_CASE)

	fun postPath(html: String): String? =
		POST_URL.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.contains("ajax") || it.startsWith("/") }

	fun iframeSrc(html: String): String? =
		IFRAME.find(html)?.groupValues?.getOrNull(1)

	/** 读取 JS 对象里的 `'key': value`；value 若为变量名则继续读取 `var 变量名 = '...'`。 */
	fun property(html: String, key: String): String? {
		val match = Regex("""['"]${Regex.escape(key)}['"]\s*:\s*('([^']*)'|"([^"]*)"|([A-Za-z0-9_]+))""")
			.find(html) ?: return null
		val single = match.groupValues.getOrNull(2).orEmpty()
		val double = match.groupValues.getOrNull(3).orEmpty()
		val token = match.groupValues.getOrNull(4).orEmpty()
		if (single.isNotEmpty()) return single
		if (double.isNotEmpty()) return double
		if (token.isEmpty()) return null
		if (token.all { it.isDigit() }) return token
		return variable(html, token)
	}

	fun variable(html: String, name: String): String? {
		val match = Regex("""(?:var\s+)?${Regex.escape(name)}\s*=\s*('([^']*)'|"([^"]*)"|([A-Za-z0-9_]+))""")
			.find(html) ?: return null
		val single = match.groupValues.getOrNull(2).orEmpty()
		val double = match.groupValues.getOrNull(3).orEmpty()
		val token = match.groupValues.getOrNull(4).orEmpty()
		return when {
			single.isNotEmpty() -> single
			double.isNotEmpty() -> double
			token.isNotEmpty() && token != name -> token
			else -> null
		}
	}
}