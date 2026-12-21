package com.qm.updater

import com.qm.updater.data.official.OfficialAdapters
import com.qm.updater.data.official.OfficialSitePresets
import com.qm.updater.data.official.OfficialSiteRecognizer
import com.qm.updater.data.official.encodeOfficialCustomSite
import com.qm.updater.data.official.hostOf
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.official.looksLikeOfficialUrl
import com.qm.updater.data.official.matchesQuery
import com.qm.updater.data.official.normalizeOfficialUrl
import com.qm.updater.data.official.parseOfficialCustomSites
import com.qm.updater.data.official.syntheticPackageFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficialSiteTest {

	@Test
	fun normalizesOfficialUrls() {
		assertEquals("https://weixin.qq.com/", normalizeOfficialUrl("weixin.qq.com"))
		assertEquals("https://weixin.qq.com/", normalizeOfficialUrl(" https://weixin.qq.com "))
		assertEquals("https://example.com/download?id=1", normalizeOfficialUrl("https://example.com/download?id=1#frag"))
		assertEquals("weixin.qq.com", hostOf("https://weixin.qq.com/"))
		assertEquals("example.com", hostOf("https://www.example.com/path"))
		assertNull(normalizeOfficialUrl("ftp://example.com"))
		assertNull(normalizeOfficialUrl("not a url"))
		assertNull(normalizeOfficialUrl("localhost"))
	}

	@Test
	fun detectsUrlLikeQueries() {
		assertTrue(looksLikeOfficialUrl("https://weixin.qq.com"))
		assertTrue(looksLikeOfficialUrl("weixin.qq.com"))
		assertTrue(looksLikeOfficialUrl("example.com/download"))
		assertFalse(looksLikeOfficialUrl("微信"))
		assertFalse(looksLikeOfficialUrl("com.tencent.mm"))
		assertFalse(looksLikeOfficialUrl("hello world"))
	}

	@Test
	fun matchesPresetAliasesAndPrefixes() {
		val weixin = OfficialSitePresets.weixin
		val bilibili = OfficialSitePresets.bilibili
		assertTrue(weixin.matchesQuery("微信"))
		assertTrue(weixin.matchesQuery("wechat"))
		assertTrue(weixin.matchesQuery("com.tencent.mm"))
		assertTrue(weixin.matchesQuery("weixin.qq.com"))
		assertFalse(weixin.matchesQuery("微信读书"))
		assertTrue(bilibili.matchesQuery("哔哩"))
		assertTrue(bilibili.matchesQuery("哔哩哔哩"))
		assertTrue(bilibili.matchesQuery("bilibili"))
		assertTrue(bilibili.matchesQuery("b站"))
		assertTrue(bilibili.matchesQuery("tv.danmaku.bili"))
	}

	@Test
	fun parsesAndDeduplicatesCustomSites() {
		val first = encodeOfficialCustomSite("示例应用", "com.example.app", "example.com/download")
		val duplicate = encodeOfficialCustomSite("另一个名字", "com.other", "https://example.com/download")
		val invalid = "坏地址|com.bad|ftp://bad"
		val sites = parseOfficialCustomSites(listOf(first, duplicate, invalid, "").joinToString("\n"))
		assertEquals(1, sites.size)
		val site = sites.first()
		assertEquals("示例应用", site.displayName)
		assertEquals("com.example.app", site.packageName)
		assertEquals("https://example.com/download", site.url)
		assertTrue(site.custom)
		assertEquals("example.com", site.host)
	}

	@Test
	fun buildsSyntheticPackageName() {
		val pkg = syntheticPackageFor("https://weixin.qq.com/")
		assertEquals("official.weixin.qq.com", pkg)
		assertTrue(isSyntheticOfficialPackage(pkg))
		assertFalse(isSyntheticOfficialPackage("com.tencent.mm"))
		assertNotNull(normalizeOfficialUrl("https://www.bilibili.com/"))
	}

	@Test
	fun detectsNewOfficialAdapters() {
		assertEquals(OfficialAdapters.TIM, OfficialSiteRecognizer.detectAdapter("tim.qq.com"))
		assertEquals(OfficialAdapters.YUANBAO, OfficialSiteRecognizer.detectAdapter("yuanbao.tencent.com"))
		assertEquals(OfficialAdapters.DOUYIN, OfficialSiteRecognizer.detectAdapter("www.douyin.com"))
		assertEquals(OfficialAdapters.MEITUAN, OfficialSiteRecognizer.detectAdapter("dd.meituan.com"))
		assertEquals(OfficialAdapters.AMAP, OfficialSiteRecognizer.detectAdapter("www.amap.com"))
		assertEquals(OfficialAdapters.COOLAPK, OfficialSiteRecognizer.detectAdapter("www.coolapk.com"))
		assertEquals(OfficialAdapters.TONGYI, OfficialSiteRecognizer.detectAdapter("tongyi.aliyun.com"))
		assertEquals(OfficialAdapters.DEEPSEEK, OfficialSiteRecognizer.detectAdapter("www.deepseek.com"))
		assertEquals(OfficialAdapters.TAOBAO, OfficialSiteRecognizer.detectAdapter("www.taobao.com"))
	}

	@Test
	fun includesCommonAppPresets() {
		val presets = OfficialSitePresets.all
		assertEquals(24, presets.size)
		assertEquals(presets.size, presets.map { it.id }.distinct().size)
		assertTrue(presets.all { it.packageName.isNotBlank() && it.url.startsWith("https://") })
		assertTrue(presets.map { it.packageName }.distinct().size == presets.size)
		assertTrue(OfficialSitePresets.qq.matchesQuery("QQ"))
		assertTrue(OfficialSitePresets.qq.matchesQuery("com.tencent.mobileqq"))
		assertTrue(OfficialSitePresets.qqMusic.matchesQuery("qq音乐"))
		assertTrue(OfficialSitePresets.neteaseMusic.matchesQuery("网易云"))
		assertTrue(OfficialSitePresets.tencentVideo.matchesQuery("腾讯视频"))
		assertTrue(OfficialSitePresets.iqiyi.matchesQuery("爱奇艺"))
		assertTrue(OfficialSitePresets.baiduMap.matchesQuery("百度地图"))
		assertTrue(OfficialSitePresets.alipay.matchesQuery("支付宝"))
		assertTrue(OfficialSitePresets.douyu.matchesQuery("斗鱼"))
		assertTrue(OfficialSitePresets.wps.matchesQuery("wps"))
		assertTrue(OfficialSitePresets.xunlei.matchesQuery("迅雷"))
		assertTrue(OfficialSitePresets.douyin.matchesQuery("抖音"))
		assertTrue(OfficialSitePresets.meituan.matchesQuery("美团"))
		assertTrue(OfficialSitePresets.amap.matchesQuery("高德"))
		assertTrue(OfficialSitePresets.ucBrowser.matchesQuery("UC浏览器"))
		assertTrue(OfficialSitePresets.quark.matchesQuery("夸克"))
		assertTrue(OfficialSitePresets.neteaseMail.matchesQuery("网易邮箱大师"))
		assertTrue(OfficialSitePresets.tim.matchesQuery("TIM"))
		assertTrue(OfficialSitePresets.coolapk.matchesQuery("酷安"))
		assertTrue(OfficialSitePresets.tongyi.matchesQuery("通义"))
		assertTrue(OfficialSitePresets.yuanbao.matchesQuery("腾讯元宝"))
		assertTrue(OfficialSitePresets.deepseek.matchesQuery("DeepSeek"))
		assertTrue(OfficialSitePresets.taobao.matchesQuery("淘宝"))
		assertFalse(OfficialSitePresets.qq.matchesQuery("微信"))
	}
}