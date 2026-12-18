package com.qm.updater.download.cloud

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder

/**
 * 百度网盘分享链接解析。
 *
 * 公开分享的「提取码校验 + 文件列表」可匿名完成；真正的下载直链自 2026 起要求登录，
 * 因此需在设置里填写包含 BDUSS / STOKEN 的 Cookie。填写后会依次尝试列表直链与
 * `/api/sharedownload` 两种方式。
 */
internal class BaiduResolver(private val http: CloudHttp) {

	suspend fun resolve(url: String, config: CloudDriveConfig): CloudDownloadTarget {
		val uri = runCatching { URI(url) }.getOrNull()
			?: throw CloudDriveException("百度网盘链接格式不正确")
		val surl = Regex("/s/([A-Za-z0-9_-]+)").find(uri.path.orEmpty())?.groupValues?.getOrNull(1)
			?: throw CloudDriveException("百度网盘分享链接缺少分享 ID")
		val shortUrl = surl.removePrefix("1")
		val pwd = queryParam(uri.rawQuery, "pwd").orEmpty()
			.ifBlank { queryParam(uri.rawQuery, "password").orEmpty() }
		val cookies = linkedMapOf<String, String>()
		config.baiduCookie.split(';').forEach { part ->
			val name = part.substringBefore('=').trim()
			val value = part.substringAfter('=', "").trim()
			if (name.isNotEmpty() && value.isNotEmpty()) cookies[name] = value
		}
		val jar = CookieJar(cookies)
		val headers = mapOf(
			"User-Agent" to CLOUD_DESKTOP_UA,
			"Referer" to "https://pan.baidu.com/"
		)
		// 百度 /s/... 会先 302 到 /share/init，必须逐跳收集 Set-Cookie（BAIDUID / csrfToken）
		var currentUrl = url
		var referer = "https://pan.baidu.com/"
		var pageResp: CloudResponse? = null
		var hops = 0
		while (hops < 6) {
			hops++
			val resp = http.getNoRedirect(
				currentUrl,
				headers + ("Cookie" to jar.header()) + ("Referer" to referer)
			)
			jar.absorb(resp)
			pageResp = resp
			if (resp.code in 300..399) {
				val location = resp.header("Location") ?: break
				referer = currentUrl
				currentUrl = runCatching { URI(currentUrl).resolve(location).toString() }.getOrNull() ?: break
				continue
			}
			break
		}
		val pageHtml = pageResp?.body.orEmpty()
		val shareRef = pageResp?.finalUrl?.ifBlank { currentUrl } ?: currentUrl

		val pageHeaders = headers + ("Referer" to shareRef) + ("Cookie" to jar.header())
		if (pwd.isNotBlank()) {
			val ts = System.currentTimeMillis()
			val verifyUrl = "https://pan.baidu.com/share/verify?surl=${enc(shortUrl)}&t=$ts" +
				"&channel=chunlei&web=1&app_id=250528&clienttype=0"
			val verify = http.postForm(
				verifyUrl,
				mapOf("pwd" to pwd, "vcode" to "", "vcode_str" to ""),
				pageHeaders + ("X-Requested-With" to "XMLHttpRequest")
			)
			jar.absorb(verify)
			val verifyJson = runCatching { JsonParser.parseString(verify.body).asJsonObject }.getOrNull()
			if (verifyJson?.int("errno") != 0) {
				val msg = verifyJson?.string("err_msg").orEmpty().ifBlank { "提取码不正确" }
				throw CloudDriveException("百度网盘：$msg")
			}
			verifyJson.string("randsk")?.let { randsk ->
				if (jar["BDCLND"].isNullOrBlank()) jar.put("BDCLND", randsk)
			}
		}

		val shareUid = Regex("""share_uk\\?["']?\s*:\s*["']?(\d+)""").find(pageHtml)?.groupValues?.getOrNull(1)
			?: Regex("""share_uk["']?\s*:\s*["']?(\d+)""").find(pageHtml)?.groupValues?.getOrNull(1)
			?: throw CloudDriveException("百度网盘分享页解析失败（缺少分享者信息）")
		val shareId = Regex("""shareid\\?["']?\s*:\s*(\d+)""").find(pageHtml)?.groupValues?.getOrNull(1)
			?: throw CloudDriveException("百度网盘分享页解析失败（缺少 shareid）")
		val sign = Regex("""sign["']?\s*:\s*["']([^"']+)["']""").find(pageHtml)?.groupValues?.getOrNull(1).orEmpty()
		val timestamp = Regex("""timestamp["']?\s*:\s*(\d+)""").find(pageHtml)?.groupValues?.getOrNull(1).orEmpty()

		var dir = "/"
		var file: BaiduFile? = null
		var depth = 0
		while (depth < 5 && file == null) {
			val listUrl = "https://pan.baidu.com/share/list?shorturl=${enc(shortUrl)}&root=${if (dir == "/") 1 else 0}&web=1&page=1&num=100" +
				"&dir=${enc(dir)}&t=${System.currentTimeMillis()}&channel=chunlei&app_id=250528&clienttype=0"
			val listResp = http.get(
				listUrl,
				headers + ("Referer" to shareRef) + ("Cookie" to jar.header())
			)
			jar.absorb(listResp)
			val root = runCatching { JsonParser.parseString(listResp.body).asJsonObject }.getOrNull()
				?: throw CloudDriveException("百度网盘文件列表返回异常")
			if (root.int("errno") != 0) {
				val msg = root.string("show_msg").orEmpty().ifBlank { "文件列表获取失败（${root.int("errno")}）" }
				throw CloudDriveException("百度网盘：$msg")
			}
			val list = root.array("list") ?: root.get("list")
			val items = mutableListOf<com.google.gson.JsonElement>()
			list?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { items += it }
			val apks = mutableListOf<BaiduFile>()
			var nextDir: String? = null
			for (item in items) {
				val obj = runCatching { item.asJsonObject }.getOrNull() ?: continue
				val name = obj.string("server_filename").orEmpty()
				val fsId = obj.long("fs_id") ?: 0L
				val isDir = obj.int("isdir") == 1
				if (isDir) {
					if (nextDir == null) nextDir = obj.string("path")
				} else if (name.lowercase().endsWith(".apk")) {
					apks += BaiduFile(
						fsId = fsId,
						name = name,
						size = obj.long("size") ?: 0L,
						dlink = obj.string("dlink").orEmpty()
					)
				}
			}
			if (apks.isNotEmpty()) {
				file = apks.maxByOrNull { it.size } ?: apks.first()
				break
			}
			if (nextDir.isNullOrBlank()) break
			dir = nextDir!!
			depth++
		}
		val apk = file ?: throw CloudDriveException("百度网盘分享里没有找到 APK 文件")

		var direct = apk.dlink.takeIf { it.startsWith("http") }
		if (direct == null && config.baiduCookie.isNotBlank() && shareId.isNotBlank() && shareUid.isNotBlank()) {
			val ts = if (timestamp.isNotBlank()) timestamp else (System.currentTimeMillis() / 1000).toString()
			val downloadUrl = "https://pan.baidu.com/api/sharedownload?sign=${enc(sign)}&timestamp=$ts" +
				"&channel=chunlei&web=1&app_id=250528&clienttype=0" +
				"&bdstoken=${enc(jar["bdstoken"].orEmpty())}"
			val body = "encrypt=0&product=share&type=nolimit&uk=$shareUid&primaryid=$shareId" +
				"&fid_list=${enc("[${apk.fsId}]")}"
			val resp = http.postForm(
				downloadUrl,
				body.split('&').mapNotNull { part ->
					val k = part.substringBefore('=').takeIf { it.isNotBlank() } ?: return@mapNotNull null
					k to part.substringAfter('=', "")
				}.toMap(),
				headers + ("Referer" to shareRef) + ("Cookie" to jar.header())
			)
			val root = runCatching { JsonParser.parseString(resp.body).asJsonObject }.getOrNull()
			if (root?.int("errno") == 0) {
				direct = root.array("list")?.firstOrNull()
					?.let { runCatching { it.asJsonObject.string("dlink") }.getOrNull() }
					?.takeIf { it.startsWith("http") }
			} else if (root != null) {
				val msg = root.string("show_msg").orEmpty().ifBlank { root.string("errmsg").orEmpty() }
				if (msg.isNotBlank()) throw CloudDriveException("百度网盘：$msg")
			}
		}
		val directUrl = direct
			?: throw CloudDriveException("百度网盘直链需要登录：请在「设置 → 扩展 → 网盘直链解析」填写百度 Cookie（含 BDUSS）")

		return CloudDownloadTarget(
			url = directUrl,
			headers = mapOf(
				"User-Agent" to "netdisk;P2SP;3.0.0.0",
				"Referer" to "https://pan.baidu.com/"
			) + ("Cookie" to jar.header()),
			size = apk.size,
			provider = CloudProvider.BAIDU
		)
	}

	private data class BaiduFile(val fsId: Long, val name: String, val size: Long, val dlink: String)

	private class CookieJar(initial: Map<String, String>) {
		private val values = LinkedHashMap(initial)
		operator fun get(key: String): String? = values[key]
		fun put(key: String, value: String) { if (value.isNotBlank()) values[key] = value }
		fun header(): String = values.entries.joinToString("; ") { "${it.key}=${it.value}" }
		fun absorb(response: CloudResponse) {
			response.headerValues("Set-Cookie").forEach { raw ->
				val pair = raw.substringBefore(';')
				val name = pair.substringBefore('=').trim()
				val value = pair.substringAfter('=', "").trim()
				if (name.isNotEmpty() && value.isNotEmpty()) put(name, value)
			}
		}
	}

	private fun JsonObject.obj(key: String): JsonObject? =
		get(key)?.takeIf { it.isJsonObject }?.asJsonObject

	private fun JsonObject.array(key: String) =
		get(key)?.takeIf { it.isJsonArray }?.asJsonArray

	private fun JsonObject.string(key: String): String? {
		val element = get(key) ?: return null
		if (element.isJsonNull || !element.isJsonPrimitive) return null
		return runCatching { element.asString }.getOrNull()
	}

	private fun JsonObject.int(key: String): Int? =
		get(key)?.let { runCatching { it.asInt }.getOrNull() }

	private fun JsonObject.long(key: String): Long? =
		get(key)?.let { runCatching { it.asLong }.getOrNull() }

	private fun enc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

	private fun queryParam(query: String?, key: String): String? {
		if (query.isNullOrBlank()) return null
		return query.split('&').firstOrNull { it.substringBefore('=') == key }
			?.substringAfter('=', "")
			?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
	}
}