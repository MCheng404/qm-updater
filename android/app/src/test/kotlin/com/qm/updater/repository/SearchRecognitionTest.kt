package com.qm.updater.repository

import com.qm.updater.data.official.OfficialAdapters
import com.qm.updater.data.official.OfficialSitePresets
import com.qm.updater.data.official.OfficialSiteRecognizer
import com.qm.updater.data.official.looksLikeOfficialUrl
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRecognitionTest {

	@Test
	fun detectsQueryIntent() {
		assertEquals(SearchIntent.URL, SearchQuery.parse("https://weixin.qq.com/download").intent)
		assertEquals(SearchIntent.URL, SearchQuery.parse("weixin.qq.com").intent)
		assertEquals(SearchIntent.URL, SearchQuery.parse("example.com/download").intent)
		assertEquals(SearchIntent.PACKAGE, SearchQuery.parse("com.tencent.mm").intent)
		assertEquals(SearchIntent.PACKAGE, SearchQuery.parse("tv.danmaku.bili").intent)
		assertEquals(SearchIntent.PACKAGE, SearchQuery.parse("air.tv.douyu.android").intent)
		assertEquals(SearchIntent.PACKAGE, SearchQuery.parse("cn.wps.moffice_eng").intent)
		assertEquals(SearchIntent.PACKAGE, SearchQuery.parse("com.example.app").intent)
		assertEquals(SearchIntent.KEYWORD, SearchQuery.parse("微信").intent)
		assertEquals(SearchIntent.KEYWORD, SearchQuery.parse("hello world").intent)
		assertTrue(SearchQuery.parse("").isBlank)
	}

	@Test
	fun extractsPackageFromStoreUrls() {
		assertEquals(
			"com.tencent.mm",
			SearchQuery.parse("https://play.google.com/store/apps/details?id=com.tencent.mm&hl=zh_CN").storePackage
		)
		assertEquals(
			"com.tencent.mm",
			SearchQuery.parse("play.google.com/store/apps/details?id=com.tencent.mm").storePackage
		)
		assertEquals(
			"org.telegram.messenger",
			SearchQuery.parse("https://f-droid.org/en/packages/org.telegram.messenger/").storePackage
		)
		assertEquals(
			"com.example.app",
			SearchQuery.parse("https://app.mi.com/details?id=com.example.app").storePackage
		)
		assertEquals(
			"com.tencent.mm",
			SearchQuery.parse("https://apkpure.com/wechat/com.tencent.mm").storePackage
		)
		assertEquals(null, SearchQuery.parse("https://weixin.qq.com/download").storePackage)
		assertEquals(null, SearchQuery.parse("https://play.google.com/store/apps/details?id=12345").storePackage)
	}

	@Test
	fun distinguishesPackagesFromOfficialUrls() {
		assertTrue(looksLikeOfficialUrl("https://weixin.qq.com"))
		assertTrue(looksLikeOfficialUrl("weixin.qq.com"))
		assertTrue(looksLikeOfficialUrl("example.com/download"))
		assertFalse(looksLikeOfficialUrl("com.tencent.mm"))
		assertFalse(looksLikeOfficialUrl("air.tv.douyu.android"))
		assertFalse(looksLikeOfficialUrl("com.example.app"))
		assertFalse(looksLikeOfficialUrl("微信"))
		assertFalse(looksLikeOfficialUrl("hello world"))
	}

	@Test
	fun relevanceSupportsInitialsSubsequenceAndDiacritics() {
		assertTrue(SearchQuery.parse("vs code").relevance("Visual Studio Code", "") > 0)
		assertTrue(SearchQuery.parse("vsc").relevance("Visual Studio Code", "") > 0)
		assertEquals(1100, SearchQuery.parse("cafe").relevance("Café", "com.example.cafe"))
		assertTrue(SearchQuery.parse("网云").relevance("网易云音乐", "com.netease.cloudmusic") > 0)
		assertEquals(0, SearchQuery.parse("腾讯").relevance("Visual Studio Code", "com.microsoft.vscode"))
	}

	@Test
	fun officialRecognizerRanksAndRejectsPartialNoise() {
		val sites = OfficialSitePresets.all
		assertEquals("qq", OfficialSiteRecognizer.matchKeywordSites(sites, "QQ").first().id)
		assertEquals("bilibili", OfficialSiteRecognizer.matchKeywordSites(sites, "哔哩").first().id)
		assertTrue(OfficialSiteRecognizer.matchKeywordSites(sites, "微信读书").isEmpty())
		assertTrue(OfficialSiteRecognizer.hostMatches(OfficialSitePresets.bilibili, "bilibili.com"))
		assertTrue(OfficialSiteRecognizer.hostMatches(OfficialSitePresets.qqMusic, "y.qq.com"))
		assertFalse(OfficialSiteRecognizer.hostMatches(OfficialSitePresets.weixin, "im.qq.com"))
	}

	@Test
	fun detectsAdaptersByHostWithLabelBoundaries() {
		assertEquals(OfficialAdapters.QQ_MUSIC, OfficialSiteRecognizer.detectAdapter("y.qq.com"))
		assertEquals(OfficialAdapters.TENCENT_VIDEO, OfficialSiteRecognizer.detectAdapter("v.qq.com"))
		assertEquals(OfficialAdapters.QQ, OfficialSiteRecognizer.detectAdapter("im.qq.com"))
		assertEquals(OfficialAdapters.QQ, OfficialSiteRecognizer.detectAdapter("notweixin.qq.com"))
		assertEquals(OfficialAdapters.WEIXIN, OfficialSiteRecognizer.detectAdapter("mp.weixin.qq.com"))
		assertEquals(OfficialAdapters.BILIBILI, OfficialSiteRecognizer.detectAdapter("www.bilibili.com"))
		assertEquals(OfficialAdapters.GENERIC, OfficialSiteRecognizer.detectAdapter("notqq.com"))
	}

	@Test
	fun identifiesPlaceholderPackagesAndSourcePriorities() {
		assertTrue(SearchIdentity.isPlaceholderPackage(""))
		assertTrue(SearchIdentity.isPlaceholderPackage("official.weixin.qq.com"))
		assertTrue(SearchIdentity.isPlaceholderPackage("apkmirror.unknown.foo"))
		assertTrue(SearchIdentity.isPlaceholderPackage("Developer Name"))
		assertFalse(SearchIdentity.isPlaceholderPackage("com.tencent.mm"))
		assertFalse(SearchIdentity.isPlaceholderPackage("tv.danmaku.bili"))

		assertTrue(SearchSourcePriority.of("Official Site") > SearchSourcePriority.of("GitHub"))
		assertTrue(SearchSourcePriority.of("F-Droid (Main)") > SearchSourcePriority.of("F-Droid (Izzy)"))
		assertTrue(SearchSourcePriority.of("F-Droid (Main)") > 0)
		assertTrue(SearchSourcePriority.of("Tencent MyApp") > SearchSourcePriority.of("ApkMirror"))
		assertTrue(SearchSourcePriority.of("Ext:demo@1") > 0)
	}
}