package com.qm.updater.download.cloud

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder

/**
 * 123 云盘分享链接解析。
 *
 * 目录接口为公开接口，游客即可遍历分享目录；下载接口在流量受限资源上会返回
 * 5112（需要注册登录或付费），此时引导用户在设置中填写 123 云盘 Cookie 后重试。
 */
internal class Pan123Resolver(private val http: CloudHttp) {

	suspend fun resolve(url: String, config: CloudDriveConfig): CloudDownloadTarget {
		val uri = runCatching { URI(url) }.getOrNull()
			?: throw CloudDriveException("123 云盘链接格式不正确")
		val shareKey = Regex("/s/([A-Za-z0-9_-]+)").find(uri.path.orEmpty())?.groupValues?.getOrNull(1)
			?: throw CloudDriveException("123 云盘分享链接缺少分享 ID")
		val password = queryParam(uri.rawQuery, "pwd").orEmpty()
			.ifBlank { queryParam(uri.rawQuery, "password").orEmpty() }
		val origin = "${uri.scheme}://${uri.host}"
		val hosts = listOf(origin, "https://www.123912.com", "https://www.123865.com", "https://www.123pan.cn")
			.distinct()

		var workingBase: String? = null
		var root: JsonObject? = null
		for (base in hosts) {
			val api = "$base/b/api/share/get?limit=100&next=0&orderBy=share_id&orderDirection=desc" +
				"&shareKey=${enc(shareKey)}&SharePwd=${enc(password)}&ParentFileId=0&Page=1"
			val response = http.get(api, headers(base, config.pan123Cookie))
			if (response.code == 404) continue
			val parsed = runCatching { JsonParser.parseString(response.body).asJsonObject }.getOrNull()
			if (parsed != null && parsed.int("code") == 0) {
				workingBase = base
				root = parsed
				break
			}
			if (parsed != null) {
				val message = parsed.string("message").orEmpty()
				if (message.isNotBlank()) throw CloudDriveException("123 云盘：$message")
			}
		}
		val base = workingBase ?: throw CloudDriveException("123 云盘分享信息获取失败")
		val firstData = root?.obj("data") ?: throw CloudDriveException("123 云盘分享信息为空")

		val apk = findApk(
			base,
			shareKey,
			password,
			config.pan123Cookie,
			firstData.array("InfoList").orEmptyItems()
		) ?: throw CloudDriveException("123 云盘分享里没有找到 APK 文件")

		val payload = JsonObject().apply {
			addProperty("ShareKey", shareKey)
			addProperty("FileID", apk.fileId)
			addProperty("S3KeyFlag", apk.s3KeyFlag)
			addProperty("Size", apk.size)
			addProperty("Etag", apk.etag)
			addProperty("Type", 0)
		}
		val response = http.postJson(
			"$base/b/api/share/download/info?client=android&version=1&utm_source=android",
			payload.toString(),
			headers(base, config.pan123Cookie) + ("Content-Type" to "application/json; charset=utf-8")
		)
		val result = runCatching { JsonParser.parseString(response.body).asJsonObject }.getOrNull()
		val code = result?.int("code")
		if (!response.successful || result == null || code != 0) {
			val message = result?.string("message").orEmpty()
			if (code == 5112 || message.contains("登录") || message.contains("付费")) {
				throw CloudDriveException("123 云盘：$message（可在「设置 → 扩展 → 网盘直链解析」填写 Cookie）")
			}
			if (config.pan123Cookie.isBlank()) {
				throw CloudDriveException("123 云盘直链获取失败：${message.ifBlank { "HTTP ${response.code}" }}")
			}
			throw CloudDriveException("123 云盘直链获取失败：${message.ifBlank { "HTTP ${response.code}" }}")
		}
		val direct = findUrl(result.obj("data")) ?: findUrl(result)
			?: throw CloudDriveException("123 云盘未返回可用的下载地址")
		return CloudDownloadTarget(
			url = direct,
			headers = mapOf(
				"User-Agent" to CLOUD_DESKTOP_UA,
				"Referer" to "$base/"
			).withCookie(config.pan123Cookie),
			size = apk.size,
			provider = CloudProvider.PAN123
		)
	}

	private data class Pan123File(
		val fileId: Long,
		val name: String,
		val size: Long,
		val etag: String,
		val s3KeyFlag: String
	)

	private suspend fun findApk(
		base: String,
		shareKey: String,
		password: String,
		cookie: String,
		initial: List<JsonObject>
	): Pan123File? {
		val queue = ArrayDeque<Pair<List<JsonObject>, Int>>()
		queue.add(initial to 0)
		var visited = 0
		while (queue.isNotEmpty() && visited < 30) {
			val (items, depth) = queue.removeFirst()
			visited++
			val apks = mutableListOf<Pan123File>()
			for (item in items) {
				val name = item.string("FileName").orEmpty()
				val type = item.int("Type") ?: 0
				val fileId = item.long("FileId") ?: 0L
				if (fileId <= 0L) continue
				if (type == 0) {
					if (name.lowercase().endsWith(".apk")) {
						apks += Pan123File(
							fileId = fileId,
							name = name,
							size = item.long("Size") ?: 0L,
							etag = item.string("Etag").orEmpty(),
							s3KeyFlag = item.string("S3KeyFlag").orEmpty()
						)
					}
				} else if (depth < 4) {
					val api = "$base/b/api/share/get?limit=100&next=0&orderBy=share_id&orderDirection=desc" +
						"&shareKey=${enc(shareKey)}&SharePwd=${enc(password)}&ParentFileId=$fileId&Page=1"
					val child = http.get(api, headers(base, cookie))
					val childRoot = runCatching { JsonParser.parseString(child.body).asJsonObject }.getOrNull()
					val childItems = childRoot?.obj("data")?.array("InfoList").orEmptyItems()
					if (childItems.isNotEmpty()) queue.add(childItems to (depth + 1))
				}
			}
			if (apks.isNotEmpty()) {
				return apks.maxByOrNull { it.size } ?: apks.first()
			}
		}
		return null
	}

	private fun headers(base: String, cookie: String): Map<String, String> = mapOf(
		"User-Agent" to CLOUD_DESKTOP_UA,
		"Referer" to "$base/",
		"Origin" to base,
		"Accept" to "application/json"
	).withCookie(cookie)

	private fun findUrl(element: JsonElement?, depth: Int = 0): String? {
		if (element == null || depth > 6) return null
		if (element.isJsonObject) {
			val obj = element.asJsonObject
			for (key in listOf("redirect_url", "DownloadUrl", "downloadUrl", "download_url", "url")) {
				val value = obj.get(key)
				if (value != null && value.isJsonPrimitive) {
					val text = runCatching { value.asString }.getOrNull()
					if (!text.isNullOrBlank() && text.startsWith("http")) return text
				}
			}
			for ((_, value) in obj.entrySet()) findUrl(value, depth + 1)?.let { return it }
		} else if (element.isJsonArray) {
			for (item in element.asJsonArray) findUrl(item, depth + 1)?.let { return it }
		}
		return null
	}

	private fun JsonObject.obj(key: String): JsonObject? =
		get(key)?.takeIf { it.isJsonObject }?.asJsonObject

	private fun JsonObject.array(key: String): JsonArray? =
		get(key)?.takeIf { it.isJsonArray }?.asJsonArray

	private fun JsonArray?.orEmptyItems(): List<JsonObject> =
		this?.mapNotNull { runCatching { it.asJsonObject }.getOrNull() }.orEmpty()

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