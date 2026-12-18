package com.qm.updater.data.ui

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.qm.updater.data.tencent.parseTencentSearchPage
import com.qm.updater.data.vivo.parseVivoSearch
import com.qm.updater.data.xiaomi.parseXiaomiSearch
import com.qm.updater.prefs.PreferenceStorage
import com.qm.updater.prefs.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSearchParsersTest {

	private class MemoryStorage : PreferenceStorage {
		private val values = mutableMapOf<String, Any?>()
		override fun read(key: String): Any? = values[key]
		override fun write(key: String, value: Any?) {
			if (value == null) values.remove(key) else values[key] = value
		}
	}

	@Test
	fun `tencent search page parses normal apps and applies filters`() {
		val html = """
			<html><body><script id="__NEXT_DATA__" type="application/json">{
			  "page": "/search",
			  "props": { "pageProps": { "dynamicCardResponse": { "ret": "0", "data": { "components": [
			    { "cardId": "YYB_HOME_SEARCH_NORMAL_GAME", "data": { "itemData": [
			      { "pkg_name": "com.tencent.mm", "name": "微信", "icon": "http://pp.myapp.com/a.png", "game_type": "1", "is_booking": "0" },
			      { "pkg_name": "com.example.cloud", "name": "云游戏", "game_type": "7", "is_booking": "0" },
			      { "pkg_name": "com.example.book", "name": "预约应用", "game_type": "1", "is_booking": "1" }
			    ] } }
			  ] } } } }
			}</script></body></html>
		""".trimIndent()

		val filtered = parseTencentSearchPage(html)
		assertEquals(1, filtered.size)
		assertEquals("com.tencent.mm", filtered[0].packageName)
		assertEquals("https://pp.myapp.com/a.png", filtered[0].icon)

		val all = parseTencentSearchPage(html, filterQuickGames = false, filterReservation = false)
		assertEquals(3, all.size)
	}

	@Test
	fun `vivo search parses root response and skips ads and blocked entries`() {
		val json = JsonParser.parseString(
			"""{
			  "result": true,
			  "value": [
			    { "package_name": "com.tencent.mm", "title_zh": "微信", "icon_url": "https://img/1.webp",
			      "version_name": "8.0.81", "version_code": 3240,
			      "download_url": "http://appstore.vivo.com.cn/appinfo/downloadApkFile?id=40413", "ad": 0 },
			    { "package_name": "com.example.ad", "title_zh": "广告", "ad": 1, "problemLevel": 0 },
			    { "package_name": "com.example.blocked", "title_zh": "不可下载", "ad": 0, "problemLevel": 1 }
			  ]
			}"""
		).asJsonObject

		val hits = parseVivoSearch(json)
		assertEquals(1, hits.size)
		assertEquals("com.example.ad", parseVivoSearch(json, filterAds = false).let { it.first { h -> h.title == "广告" }.packageName })
		assertEquals("com.tencent.mm", hits[0].packageName)
		assertEquals(3240L, hits[0].versionCode)
		assertTrue(hits[0].downloadUrl.startsWith("https://"))

		val rejected = parseVivoSearch(JsonParser.parseString("""{ "code": 1, "value": [] }""").asJsonObject)
		assertTrue(rejected.isEmpty())
	}

	@Test
	fun `xiaomi search parses cards and skips ads quick games and reservations`() {
		val json = JsonParser.parseString(
			"""{
			  "list": [
			    { "type": "app", "data": { "listApp": [
			      { "appId": 101, "packageName": "com.example.app", "displayName": "示例", "versionName": "1.2.3",
			        "versionCode": 123, "icon": "iconhash", "isSearchTopAd": false },
			      { "appId": 102, "packageName": "com.example.ad", "displayName": "广告", "versionName": "1.0",
			        "versionCode": 10, "icon": "x", "isSearchTopAd": true },
			      { "appId": 103, "packageName": "com.example.quick", "displayName": "快游戏", "versionName": "1.0",
			        "versionCode": 10, "icon": "x", "type": "quickGame" },
			      { "appId": 104, "packageName": "com.example.book", "displayName": "预约", "versionName": "1.0",
			        "versionCode": 10, "icon": "x", "isBooking": true }
			    ] } }
			  ]
			}"""
		).asJsonObject

		val hits = parseXiaomiSearch(json)
		assertEquals(1, hits.size)
		assertEquals("com.example.app", hits[0].packageName)
		assertEquals(123L, hits[0].versionCode)
		assertEquals("https://sf0.market.xiaomi.com/thumbnail/webp/l144q80/iconhash", hits[0].icon)

		assertEquals(4, parseXiaomiSearch(json, filterAds = false, filterQuickGames = false, filterReservation = false).size)
	}

	@Test
	fun `search source switches are independent from update source switches`() {
		val prefs = Prefs(MemoryStorage(), Gson())
		assertTrue(prefs.searchEnabled.get())
		assertFalse(BuiltInSource.APKMIRROR.isSearchEnabled(prefs))

		BuiltInSource.GITHUB.setSearchEnabled(prefs, false)
		assertFalse(BuiltInSource.GITHUB.isSearchEnabled(prefs))
		assertTrue(BuiltInSource.GITHUB.isEnabled(prefs))

		BuiltInSource.TENCENT.setSearchEnabled(prefs, true)
		assertTrue(BuiltInSource.TENCENT.isSearchEnabled(prefs))
		assertFalse(BuiltInSource.TENCENT.isEnabled(prefs))

		val snapshot = SettingsSnapshot(searchUseGitHub = false, searchUseTencent = true)
		assertFalse(BuiltInSource.GITHUB.isSearchEnabled(snapshot))
		assertTrue(BuiltInSource.TENCENT.isSearchEnabled(snapshot))
	}
}