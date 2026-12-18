package com.qm.updater.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSearchTest {

	private data class Entry(val name: String, val pkg: String, val keywords: String = "")

	private fun search(items: List<Entry>, query: String): List<Entry> =
		LocalSearch.rank(items, query, { SearchCandidate(it.name, it.pkg, it.keywords) })

	@Test
	fun blankQueryKeepsOriginalOrder() {
		val items = listOf(
			Entry("WeChat", "com.tencent.mm"),
			Entry("QQ", "com.tencent.mobileqq")
		)
		assertEquals(items, search(items, "   "))
	}

	@Test
	fun matchesNamePackageVersionAndSourceKeywords() {
		val items = listOf(
			Entry("WeChat", "com.tencent.mm", "8.0.50 official site weixin.qq.com"),
			Entry("Bilibili", "tv.danmaku.bili", "7.1.0 f-droid"),
			Entry("QQ", "com.tencent.mobileqq", "9.0.0 github")
		)
		// 包名命中：完整匹配优先于仅命中首段（tencent）的条目
		assertEquals(listOf("WeChat", "QQ"), search(items, "tencent.mm").map { it.name })
		// 版本号
		assertEquals(listOf("Bilibili"), search(items, "7.1.0").map { it.name })
		// 来源名称（关键词）
		assertEquals(listOf("QQ"), search(items, "github").map { it.name })
		// 名称包含、大小写不敏感
		assertEquals(listOf("WeChat"), search(items, "wechat").map { it.name })
	}

	@Test
	fun normalizesFullWidthAndWhitespace() {
		val items = listOf(
			Entry("微信", "com.tencent.mm"),
			Entry("QQ", "com.tencent.mobileqq")
		)
		assertEquals(listOf("QQ"), search(items, "  ＱＱ ").map { it.name })
		// 多词查询里部分词元命中也能返回结果
		assertEquals(listOf("微信"), search(items, "腾讯  微信").map { it.name })
	}

	@Test
	fun ranksExactAndPrefixMatchesAboveContains() {
		val items = listOf(
			Entry("MyChat", "com.example.mychat"),
			Entry("Chat", "com.example.chat"),
			Entry("Chatty Pro", "com.example.chatty"),
			Entry("Unrelated", "com.example.other")
		)
		val result = search(items, "chat").map { it.name }
		assertEquals("Chat", result.first())
		assertTrue(result.indexOf("Chatty Pro") < result.indexOf("MyChat"))
		assertTrue("Unrelated" !in result)
	}

	@Test
	fun multiTokenPartialMatchReturnsRelevantItem() {
		val items = listOf(
			Entry("QQ Music", "com.tencent.qqmusic", "official site y.qq.com"),
			Entry("QQ", "com.tencent.mobileqq", "im"),
			Entry("Telegram", "org.telegram.messenger", "github")
		)
		val result = search(items, "qq music").map { it.name }
		assertEquals(listOf("QQ Music", "QQ"), result)
	}

	@Test
	fun searchesChineseNamesByPinyinAndInitials() {
		val items = listOf(
			Entry("微信", "com.tencent.mm"),
			Entry("QQ", "com.tencent.mobileqq"),
			Entry("支付宝", "com.eg.android.AlipayGphone"),
			Entry("重庆公交", "com.example.cqbus")
		)
		// 全拼
		assertEquals(listOf("微信"), search(items, "weixin").map { it.name })
		// 首字母缩写
		assertEquals(listOf("微信"), search(items, "wx").map { it.name })
		assertEquals(listOf("支付宝"), search(items, "zfb").map { it.name })
		// 全拼前缀
		assertEquals(listOf("支付宝"), search(items, "zhifu").map { it.name })
		// 多音字：重庆同时支持 chongqing / zhongqing
		assertEquals(listOf("重庆公交"), search(items, "chongqing").map { it.name })
		assertEquals(listOf("重庆公交"), search(items, "cq").map { it.name })
	}

	@Test
	fun toleratesTransposedLettersWithJaroWinkler() {
		val items = listOf(
			Entry("Telegram", "org.telegram.messenger"),
			Entry("WhatsApp", "com.whatsapp"),
			Entry("Settings", "com.android.settings")
		)
		// 字母顺序写错（ar -> ra）不再只能靠子序列碰运气
		assertEquals(listOf("Telegram"), search(items, "telegarm").map { it.name })
		assertEquals(listOf("WhatsApp"), search(items, "whatsppa").map { it.name })
		// 短查询不启用拼写容错，避免误召回
		assertTrue(search(items, "qq").isEmpty())
		// 完全无关的查询仍不应召回
		assertTrue(search(items, "zzzzzz").isEmpty())
	}

	@Test
	fun tieBreakIsAppliedForEqualScores() {
		val items = listOf(
			Entry("Beta", "com.example.beta"),
			Entry("Alpha", "com.example.alpha")
		)
		val ranked = LocalSearch.rank(
			items = items,
			rawQuery = "com.example",
			toCandidate = { SearchCandidate(it.name, it.pkg) },
			tieBreak = compareBy { it.name }
		)
		assertEquals(listOf("Alpha", "Beta"), ranked.map { it.name })
	}
}