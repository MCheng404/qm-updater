package com.qm.updater.data.vivo

import com.google.gson.JsonObject

/** vivo 关键词搜索命中项（下载地址需另外通过 packages_update versionCode=0 查询）。 */
data class VivoSearchHit(
	val packageName: String,
	val title: String,
	val icon: String,
	val versionName: String = "",
	val versionCode: Long = 0L,
	val downloadUrl: String = "",
	val md5: String = ""
)

/**
 * 解析 `POST https://main.appstore.vivo.com.cn/port/packages/` 的搜索响应。
 *
 * 规则同步自 AppMarket（Apache-2.0）的 `VivoApi.parseVivoSearch`：
 * - 校验 code/retcode == 0；
 * - 数据位于 `data.appSearchResponse.value[]`；
 * - 过滤广告（ad 1..2）与不可下载条目（problemLevel >= 1）。
 */
internal fun parseVivoSearch(json: JsonObject, filterAds: Boolean = true): List<VivoSearchHit> {
	val code = json.longOf("code") ?: json.longOf("retcode") ?: 0L
	if (code != 0L) return emptyList()
	val data = json.objOf("data") ?: json
	val response = data.objOf("appSearchResponse") ?: data
	val list = response.arrayOf("value") ?: return emptyList()
	val seen = HashSet<String>()
	return list.mapNotNull { element ->
		val item = runCatching { element.asJsonObject }.getOrNull() ?: return@mapNotNull null
		val pkg = item.stringOf("package_name").trim()
		if (pkg.isEmpty()) return@mapNotNull null
		if (filterAds && (item.longOf("ad") == 1L || item.longOf("ad") == 2L)) return@mapNotNull null
		if ((item.longOf("problemLevel") ?: 0L) >= 1L) return@mapNotNull null
		if (!seen.add(pkg.lowercase())) return@mapNotNull null
		val rawIcon = item.stringOf("icon_url")
		val icon = when {
			rawIcon.startsWith("http://img.wsdl.vivo.com.cn", ignoreCase = true) ->
				"https://imgwsdl.vivo.com.cn" + rawIcon.substring("http://img.wsdl.vivo.com.cn".length)
			rawIcon.startsWith("http://", ignoreCase = true) -> "https://" + rawIcon.substring(7)
			else -> rawIcon
		}
		val rawDownload = item.stringOf("download_url")
		VivoSearchHit(
			packageName = pkg,
			title = item.stringOf("title_zh").ifBlank { pkg },
			icon = icon,
			versionName = item.stringOf("version_name"),
			versionCode = item.longOf("version_code") ?: 0L,
			downloadUrl = if (rawDownload.startsWith("http://", ignoreCase = true)) {
				"https://" + rawDownload.substring(7)
			} else {
				rawDownload
			},
			md5 = item.stringOf("md5").trim().lowercase()
		)
	}
}

private fun JsonObject.longOf(key: String): Long? {
	val element = get(key) ?: return null
	if (!element.isJsonPrimitive) return null
	val primitive = element.asJsonPrimitive
	return when {
		primitive.isNumber -> runCatching { primitive.asLong }.getOrNull()
		primitive.isString -> primitive.asString.trim().toLongOrNull()
		else -> null
	}
}

private fun JsonObject.stringOf(key: String): String {
	val element = get(key) ?: return ""
	if (!element.isJsonPrimitive) return ""
	val primitive = element.asJsonPrimitive
	return if (primitive.isString) primitive.asString else primitive.asString
}

private fun JsonObject?.objOf(key: String): JsonObject? =
	this?.get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject?.arrayOf(key: String) =
	this?.get(key)?.takeIf { it.isJsonArray }?.asJsonArray