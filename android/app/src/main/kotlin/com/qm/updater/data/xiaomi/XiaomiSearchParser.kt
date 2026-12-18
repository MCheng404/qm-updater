package com.qm.updater.data.xiaomi

import com.google.gson.JsonObject

/** 小米应用商店关键词搜索命中项。 */
data class XiaomiSearchHit(
	val appId: Long,
	val packageName: String,
	val displayName: String,
	val versionName: String,
	val versionCode: Long,
	val icon: String
)

private const val XIAOMI_THUMB = "https://sf0.market.xiaomi.com/thumbnail/"

/**
 * 解析 `GET https://app.market.xiaomi.com/apm/search` 的响应。
 *
 * 规则同步自 AppMarket（Apache-2.0）的 `XiaomiApi.parseSearch`：
 * 遍历 `list[]` 的每个卡片节点，从 `data.listApp` / `data.appList` 取应用条目，
 * 并按设置过滤广告位、快游戏与预约应用。
 */
internal fun parseXiaomiSearch(
	json: JsonObject,
	filterAds: Boolean = true,
	filterQuickGames: Boolean = true,
	filterReservation: Boolean = true
): List<XiaomiSearchHit> {
	val list = json.arrayOf("list") ?: return emptyList()
	val seen = HashSet<String>()
	val out = ArrayList<XiaomiSearchHit>()
	for (nodeElement in list) {
		val node = runCatching { nodeElement.asJsonObject }.getOrNull() ?: continue
		val cardType = node.stringOf("type")
		val data = node.objOf("data") ?: continue
		val apps = data.arrayOf("listApp") ?: data.arrayOf("appList") ?: continue
		for (appElement in apps) {
			val o = runCatching { appElement.asJsonObject }.getOrNull() ?: continue
			val pkg = o.stringOf("packageName").trim()
			if (pkg.isEmpty()) continue
			if (filterAds && (o.boolOf("isSearchTopAd") || o.longOf("isSearchTopAd") == 1L)) continue
			if (filterQuickGames && isQuickGame(cardType, o)) continue
			if (filterReservation && isReservation(o)) continue
			if (!seen.add(pkg.lowercase())) continue
			val rawIcon = o.stringOf("icon")
			val icon = when {
				rawIcon.isBlank() -> ""
				rawIcon.startsWith("http", ignoreCase = true) -> {
					if (rawIcon.startsWith("http://")) "https://" + rawIcon.substring(7) else rawIcon
				}
				rawIcon.startsWith("webp/") || rawIcon.startsWith("png/") -> XIAOMI_THUMB + rawIcon
				else -> XIAOMI_THUMB + "webp/l144q80/" + rawIcon
			}
			out += XiaomiSearchHit(
				appId = o.longOf("appId") ?: o.longOf("id") ?: 0L,
				packageName = pkg,
				displayName = o.stringOf("displayName").ifBlank { pkg },
				versionName = o.stringOf("versionName"),
				versionCode = o.longOf("versionCode") ?: 0L,
				icon = icon
			)
		}
	}
	return out
}

private fun isQuickGame(cardType: String, o: JsonObject): Boolean {
	val type = (cardType + " " + o.stringOf("type")).lowercase()
	if (type.contains("quickgame") || type.contains("quick_game") || type.contains("quick game")) return true
	val gameType = o.stringOf("gameType").ifBlank { o.stringOf("game_type") }
	return gameType == "7" || gameType == "8"
}

private fun isReservation(o: JsonObject): Boolean {
	if (o.boolOf("isBooking") || o.boolOf("is_booking")) return true
	val booking = o.stringOf("isBooking").ifBlank { o.stringOf("is_booking") }.ifBlank { o.stringOf("booking") }
	return booking == "1" || booking.equals("true", ignoreCase = true)
}

private fun JsonObject.longOf(key: String): Long? {
	val element = get(key) ?: return null
	if (!element.isJsonPrimitive) return null
	val primitive = element.asJsonPrimitive
	return when {
		primitive.isNumber -> runCatching { primitive.asLong }.getOrNull()
		primitive.isString -> primitive.asString.trim().toLongOrNull()
		primitive.isBoolean -> if (primitive.asBoolean) 1L else 0L
		else -> null
	}
}

private fun JsonObject.boolOf(key: String): Boolean {
	val element = get(key) ?: return false
	if (!element.isJsonPrimitive) return false
	val primitive = element.asJsonPrimitive
	return when {
		primitive.isBoolean -> primitive.asBoolean
		primitive.isString -> primitive.asString.equals("true", ignoreCase = true) || primitive.asString == "1"
		primitive.isNumber -> runCatching { primitive.asLong != 0L }.getOrDefault(false)
		else -> false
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