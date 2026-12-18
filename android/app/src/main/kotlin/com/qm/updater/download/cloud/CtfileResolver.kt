package com.qm.updater.download.cloud

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder
import kotlin.random.Random

/**
 * 城通网盘（ctfile.com / urlXX.ctfile.com）分享链接解析。
 *
 * 优先走公开的 webapi 直链接口；若站点已切换到新版 API 且触发 423 人机校验，
 * 会给出明确的用户提示（城通 2026 起对部分分享链接启用了浏览器验证）。
 */
internal class CtfileResolver(private val http: CloudHttp) {

	suspend fun resolve(url: String, config: CloudDriveConfig): CloudDownloadTarget {
		val uri = runCatching { URI(url) }.getOrNull()
			?: throw CloudDriveException("城通网盘链接格式不正确")
		val origin = "${uri.scheme}://${uri.host}"
		val path = uri.rawPath.orEmpty()
		val shareId = path.trim('/').split('/').lastOrNull().orEmpty().substringBefore('.')
		if (!shareId.contains("-")) throw CloudDriveException("城通网盘分享链接缺少文件 ID")
		val passcode = queryParam(uri.rawQuery, "p").orEmpty()
			.ifBlank { queryParam(uri.rawQuery, "passcode").orEmpty() }
		val headers = mapOf(
			"User-Agent" to CLOUD_DESKTOP_UA,
			"Referer" to url,
			"Origin" to origin
		)
		val legacy = tryLegacy(shareId, path, passcode, origin, headers)
		if (legacy != null) return legacy

		// 新版 API：/url/resource；带密码的分享通常会返回 423 captcha_required
		val kind = when {
			path.contains("/d/") || shareId.count { it == '-' } >= 2 -> "dir"
			else -> "file"
		}
		val resourceUrl = "https://api.ctfile.com/url/resource?kind=$kind&id=${enc(shareId)}" +
			"&folder_id=0&fk=&passcode=${enc(passcode)}&type_id=0"
		val response = http.get(resourceUrl, headers + ("Origin" to "https://ctfile.com"))
		if (response.code == 423 || response.body.contains("captcha_required")) {
			throw CloudDriveException("城通网盘触发了浏览器人机校验，请更换其他网盘链接或稍后重试")
		}
		if (!response.successful) {
			throw CloudDriveException("城通网盘分享信息获取失败（HTTP ${response.code}）")
		}
		val root = runCatching { JsonParser.parseString(response.body).asJsonObject }.getOrNull()
		val direct = findUrl(root)
		if (!direct.isNullOrBlank()) {
			return CloudDownloadTarget(
				url = direct,
				headers = mapOf("User-Agent" to CLOUD_DESKTOP_UA, "Referer" to "$origin/"),
				provider = CloudProvider.CTFILE
			)
		}
		throw CloudDriveException("城通网盘新版页面需要浏览器验证，暂时无法直接解析")
	}

	private suspend fun tryLegacy(
		shareId: String,
		path: String,
		passcode: String,
		origin: String,
		headers: Map<String, String>
	): CloudDownloadTarget? {
		val kind = if (path.contains("/file/")) "file" else if (shareId.count { it == '-' } >= 2) "f" else "file"
		val token = randomToken()
		val infoUrl = "https://webapi.ctfile.com/getfile.php?path=$kind&f=${enc(shareId)}" +
			"&passcode=${enc(passcode)}&token=$token&r=${Random.nextLong(100000, 999999999)}&ref=${enc(origin)}"
		val response = http.get(infoUrl, headers)
		if (!response.successful) return null
		val root = runCatching { JsonParser.parseString(response.body).asJsonObject }.getOrNull() ?: return null
		if (root.int("code") != 200) return null
		val file = root.obj("file") ?: return null
		val direct: String
		if (file.int("is_vip") == 1) {
			direct = listOf("vip_dx_url", "vip_yd_url", "vip_lt_url", "vip_url")
				.firstNotNullOfOrNull { file.string(it)?.takeIf { url -> url.startsWith("http") } }
				?: return null
		} else {
			val uid = file.string("userid") ?: file.string("uid") ?: return null
			val fid = file.string("file_id") ?: file.string("fid") ?: return null
			val chk = file.string("file_chk") ?: return null
			val urlUrl = "https://webapi.ctfile.com/get_file_url.php?uid=${enc(uid)}&fid=${enc(fid)}" +
				"&file_chk=${enc(chk)}&app=0&acheck=2&rd=${Random.nextDouble()}"
			val urlResp = http.get(urlUrl, headers)
			val urlRoot = runCatching { JsonParser.parseString(urlResp.body).asJsonObject }.getOrNull()
				?: return null
			if (urlRoot.int("code") == 200) {
				direct = urlRoot.string("downurl")?.takeIf { it.startsWith("http") }
					?: urlRoot.string("url")?.takeIf { it.startsWith("http") }
					?: return null
			} else {
				val message = urlRoot.string("message").orEmpty()
				if (message.isNotBlank()) throw CloudDriveException("城通网盘：$message")
				return null
			}
		}
		return CloudDownloadTarget(
			url = direct,
			headers = mapOf("User-Agent" to CLOUD_DESKTOP_UA, "Referer" to "$origin/"),
			provider = CloudProvider.CTFILE
		)
	}

	private fun findUrl(root: JsonObject?): String? {
		if (root == null) return null
		val queue = ArrayDeque<Any>()
		queue.add(root)
		var steps = 0
		while (queue.isNotEmpty() && steps < 200) {
			steps++
			when (val current = queue.removeFirst()) {
				is JsonObject -> {
					for ((key, value) in current.entrySet()) {
						if (value.isJsonPrimitive && value.asJsonPrimitive.isString) {
							val text = runCatching { value.asString }.getOrNull()
							if (!text.isNullOrBlank() && text.startsWith("http") &&
								(key.contains("url", true) || key.contains("down", true))) return text
						} else if (value.isJsonObject) queue.add(value)
						else if (value.isJsonArray) value.asJsonArray.forEach { queue.add(it) }
					}
				}
				is com.google.gson.JsonArray -> current.forEach { queue.add(it) }
			}
		}
		return null
	}

	private fun JsonObject.obj(key: String): JsonObject? =
		get(key)?.takeIf { it.isJsonObject }?.asJsonObject

	private fun JsonObject.string(key: String): String? {
		val value = get(key) ?: return null
		if (value.isJsonNull || !value.isJsonPrimitive) return null
		return runCatching { value.asString }.getOrNull()
	}

	private fun JsonObject.int(key: String): Int? =
		get(key)?.let { runCatching { it.asInt }.getOrNull() }

	private fun randomToken(): String {
		val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
		return (1..32).map { chars[Random.nextInt(chars.length)] }.joinToString("")
	}

	private fun enc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

	private fun queryParam(query: String?, key: String): String? {
		if (query.isNullOrBlank()) return null
		return query.split('&').firstOrNull { it.substringBefore('=') == key }
			?.substringAfter('=', "")
			?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
	}
}