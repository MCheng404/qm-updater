package com.qm.updater.data.tencent

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** 应用宝搜索结果（搜索页只有基础信息，下载地址/版本/签名仍需逐包查询 apkinfo）。 */
data class TencentSearchHit(
	val packageName: String,
	val name: String,
	val icon: String
)

private const val SEARCH_CARD_ID = "YYB_HOME_SEARCH_NORMAL_GAME"
private val CLOUD_OR_DESKTOP_GAME_TYPES = setOf("7", "8")
private val NEXT_DATA = Regex(
	"""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""",
	RegexOption.DOT_MATCHES_ALL
)

/**
 * 解析 sj.qq.com 搜索页的 `__NEXT_DATA__`。
 *
 * 规则同步自 AppMarket（Apache-2.0）的 `TencentParser.parseSearchPage`：
 * 只保留 `YYB_HOME_SEARCH_NORMAL_GAME` 卡片里的普通应用，并按设置过滤
 * 快游戏/桌面游戏（game_type 7/8）与预约应用（is_booking=1）。
 */
internal fun parseTencentSearchPage(
	html: String,
	filterQuickGames: Boolean = true,
	filterReservation: Boolean = true
): List<TencentSearchHit> {
	val raw = NEXT_DATA.find(html)?.groupValues?.getOrNull(1) ?: return emptyList()
	val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return emptyList()
	if (root.str("page") != "/search") return emptyList()
	val card = root.obj("props")?.obj("pageProps")?.obj("dynamicCardResponse") ?: return emptyList()
	if (card.str("ret") != "0") return emptyList()
	val components = card.obj("data")?.arr("components") ?: return emptyList()
	val items = components
		.mapNotNull { runCatching { it.asJsonObject }.getOrNull() }
		.firstOrNull { it.str("cardId") == SEARCH_CARD_ID }
		?.obj("data")
		?.arr("itemData")
		?: return emptyList()

	val seen = HashSet<String>()
	return items.mapNotNull { element ->
		val item = runCatching { element.asJsonObject }.getOrNull() ?: return@mapNotNull null
		val pkg = item.str("pkg_name").trim()
		if (pkg.isEmpty()) return@mapNotNull null
		if (filterQuickGames && item.str("game_type") in CLOUD_OR_DESKTOP_GAME_TYPES) return@mapNotNull null
		if (filterReservation && item.str("is_booking") == "1") return@mapNotNull null
		if (!seen.add(pkg.lowercase())) return@mapNotNull null
		val icon = item.str("icon").let { if (it.startsWith("http://")) "https://" + it.substring(7) else it }
		TencentSearchHit(packageName = pkg, name = item.str("name").ifBlank { pkg }, icon = icon)
	}
}

private fun JsonObject?.str(key: String): String {
	val element = this?.get(key) ?: return ""
	if (!element.isJsonPrimitive) return ""
	val primitive = element.asJsonPrimitive
	return if (primitive.isString) primitive.asString else if (primitive.isNumber) primitive.asString else if (primitive.isBoolean) primitive.asBoolean.toString() else ""
}

private fun JsonObject?.obj(key: String): JsonObject? =
	this?.get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject?.arr(key: String) =
	this?.get(key)?.takeIf { it.isJsonArray }?.asJsonArray