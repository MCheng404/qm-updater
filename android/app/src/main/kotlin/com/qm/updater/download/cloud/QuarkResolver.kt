package com.qm.updater.download.cloud

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder

/**
 * 夸克网盘分享链接解析。
 *
 * 流程：分享 token → 递归浏览分享目录找 APK → `file/share/download` 获取临时直链。
 * 游客可正常获取 token 与目录列表；下载接口自 2026 起要求登录 Cookie，未配置时会给出明确提示。
 */
internal class QuarkResolver(private val http: CloudHttp) {

	suspend fun resolve(url: String, config: CloudDriveConfig): CloudDownloadTarget {
		val uri = runCatching { URI(url) }.getOrNull()
			?: throw CloudDriveException("夸克网盘链接格式不正确")
		val pwdId = Regex("/s/([A-Za-z0-9_-]+)").find(uri.path.orEmpty())?.groupValues?.getOrNull(1)
			?: throw CloudDriveException("夸克分享链接缺少分享 ID")
		val passcode = queryParam(uri.rawQuery, "pwd").orEmpty()
			.ifBlank { queryParam(uri.rawQuery, "passcode").orEmpty() }
		val baseHeaders = mapOf(
			"User-Agent" to CLOUD_DESKTOP_UA,
			"Origin" to "https://pan.quark.cn",
			"Referer" to "https://pan.quark.cn/",
			"Accept" to "application/json"
		)

		val tokenJson = "{\"pwd_id\":${quote(pwdId)},\"passcode\":${quote(passcode)}}"
		val tokenResponse = http.postJson(
			"https://drive-pc.quark.cn/1/clouddrive/share/sharepage/token?pr=ucpro&fr=pc",
			tokenJson,
			baseHeaders
		)
		if (!tokenResponse.successful) {
			throw CloudDriveException("夸克网盘分享信息获取失败（HTTP ${tokenResponse.code}）")
		}
		val tokenRoot = parseObject(tokenResponse.body)
		if (tokenRoot.int("code") != 0) {
			throw CloudDriveException(quarkError(tokenRoot, "夸克网盘分享链接无效或访问密码错误"))
		}
		val stoken = tokenRoot.obj("data")?.string("stoken").orEmpty()
		if (stoken.isBlank()) throw CloudDriveException("夸克网盘未返回分享凭证")

		val apk = findQuarkApk(pwdId, stoken, baseHeaders)
			?: throw CloudDriveException("夸克网盘分享里没有找到 APK 文件")

		val downloadHeaders = baseHeaders.withCookie(config.quarkCookie)
		val payload = JsonObject().apply {
			add("fids", JsonArray().apply { add(apk.fid) })
			addProperty("pwd_id", pwdId)
			addProperty("stoken", stoken)
			add("fids_token", JsonArray().apply { add(apk.token) })
		}
		val downloadResponse = http.postJson(
			"https://drive-pc.quark.cn/1/clouddrive/file/share/download?pr=ucpro&fr=pc",
			payload.toString(),
			downloadHeaders
		)
		val downloadRoot = runCatching { parseObject(downloadResponse.body) }.getOrNull()
		if (!downloadResponse.successful || downloadRoot == null || downloadRoot.int("code") != 0) {
			if (downloadResponse.code == 401 || downloadRoot?.int("code") == 31001 || config.quarkCookie.isBlank()) {
				throw CloudDriveException("夸克网盘下载需要登录：请在「设置 → 扩展 → 网盘直链解析」填写夸克 Cookie")
			}
			throw CloudDriveException("夸克网盘直链获取失败：${quarkError(downloadRoot, "HTTP ${downloadResponse.code}")}")
		}

		var direct = findString(downloadRoot, setOf("download_url", "downloadUrl", "url"))
		// 部分账号/资源会返回异步任务，需要轮询 task 接口
		if (direct.isNullOrBlank()) {
			val taskId = findString(downloadRoot, setOf("task_id", "taskId"))
			if (!taskId.isNullOrBlank()) {
				for (attempt in 0 until 12) {
					kotlinx.coroutines.delay(600)
					val taskResp = http.get(
						"https://drive-pc.quark.cn/1/clouddrive/task?task_id=${enc(taskId)}&pr=ucpro&fr=pc",
						downloadHeaders
					)
					val taskRoot = runCatching { parseObject(taskResp.body) }.getOrNull()
					val urlInTask = taskRoot?.let { findString(it, setOf("download_url", "downloadUrl")) }
					if (!urlInTask.isNullOrBlank()) {
						direct = urlInTask
						break
					}
				}
			}
		}
		val directUrl = direct?.takeIf { it.startsWith("http") }
			?: throw CloudDriveException("夸克网盘未返回可用的下载地址（可能需要登录 Cookie）")

		return CloudDownloadTarget(
			url = directUrl,
			headers = mapOf(
				"User-Agent" to CLOUD_DESKTOP_UA,
				"Referer" to "https://pan.quark.cn/"
			).withCookie(config.quarkCookie),
			size = apk.size,
			provider = CloudProvider.QUARK
		)
	}

	private data class QuarkFile(val fid: String, val token: String, val size: Long)

	private suspend fun findQuarkApk(
		pwdId: String,
		stoken: String,
		headers: Map<String, String>
	): QuarkFile? {
		val queue = ArrayDeque<Pair<String, Int>>()
		queue.add("0" to 0)
		var visited = 0
		while (queue.isNotEmpty() && visited < 30) {
			val (folderFid, depth) = queue.removeFirst()
			visited++
			if (depth > 4) continue
			val detailUrl = "https://drive-pc.quark.cn/1/clouddrive/share/sharepage/detail" +
				"?pr=ucpro&fr=pc&pwd_id=${enc(pwdId)}&stoken=${enc(stoken)}" +
				"&pdir_fid=${enc(folderFid)}&force=0&_page=1&_page_size=100&_sort=file_type:asc,updated_at:desc"
			val response = http.get(detailUrl, headers)
			if (!response.successful) continue
			val root = runCatching { parseObject(response.body) }.getOrNull() ?: continue
			val list = root.obj("data")?.array("list") ?: continue
			val files = mutableListOf<QuarkFile>()
			for (element in list) {
				val obj = runCatching { element.asJsonObject }.getOrNull() ?: continue
				val name = obj.string("file_name").orEmpty()
				val fileType = obj.int("file_type") ?: 0
				val fid = obj.string("fid").orEmpty()
				val token = obj.string("share_fid_token").orEmpty()
				val size = obj.long("size") ?: 0L
				if (fid.isBlank()) continue
				when {
					fileType == 0 -> queue.add(fid to (depth + 1))
					name.lowercase().endsWith(".apk") -> files += QuarkFile(fid, token, size)
				}
			}
			if (files.isNotEmpty()) {
				return files.firstOrNull { it.size > 0 && files.maxOf { f -> f.size } == it.size } ?: files.first()
			}
		}
		return null
	}

	private fun quarkError(root: JsonObject?, fallback: String): String {
		val message = root?.string("message").orEmpty().ifBlank { root?.string("msg").orEmpty() }
		return if (message.isBlank() || message.equals("ok", true) || message.contains("require login", true)) fallback else message
	}

	private fun parseObject(json: String): JsonObject =
		JsonParser.parseString(json).asJsonObject

	private fun JsonObject.obj(key: String): JsonObject? =
		get(key)?.takeIf { it.isJsonObject }?.asJsonObject

	private fun JsonObject.array(key: String): JsonArray? =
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

	private fun findString(element: JsonElement, keys: Set<String>, depth: Int = 0): String? {
		if (depth > 8) return null
		when {
			element.isJsonObject -> {
				val obj = element.asJsonObject
				for ((key, value) in obj.entrySet()) {
					if (key in keys && value.isJsonPrimitive) {
						val text = runCatching { value.asString }.getOrNull()
						if (!text.isNullOrBlank()) return text
					}
				}
				for ((_, value) in obj.entrySet()) {
					findString(value, keys, depth + 1)?.let { return it }
				}
			}
			element.isJsonArray -> {
				for (item in element.asJsonArray) {
					findString(item, keys, depth + 1)?.let { return it }
				}
			}
		}
		return null
	}

	private fun quote(value: String): String = buildString(value.length + 2) {
		append('"')
		for (ch in value) {
			when (ch) {
				'\\' -> append("\\\\")
				'"' -> append("\\\"")
				'\n' -> append("\\n")
				'\r' -> append("\\r")
				else -> append(ch)
			}
		}
		append('"')
	}

	private fun enc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

	private fun queryParam(query: String?, key: String): String? {
		if (query.isNullOrBlank()) return null
		return query.split('&').firstOrNull { it.substringBefore('=') == key }
			?.substringAfter('=', "")
			?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
	}
}