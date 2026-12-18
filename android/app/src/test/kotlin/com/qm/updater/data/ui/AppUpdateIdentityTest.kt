package com.qm.updater.data.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppUpdateIdentityTest {

	@Test
	fun placeholderResultsFromSameExtensionHaveDistinctIds() {
		// 内置扩展抓取的文章列表：来源、占位包名、版本号、版本名全部相同，只有文章链接和标题不同。
		val ids = (1..5).map { index ->
			computeUpdateId(
				sourceName = "GnDown",
				packageName = "official.www.gndown.com",
				versionCode = 0L,
				version = "",
				officialUrl = "https://www.gndown.com/$index.html",
				name = "示例应用 $index"
			)
		}
		assertEquals(ids.size, ids.toSet().size)
	}

	@Test
	fun sameIdentityIsStableAcrossCalls() {
		val first = computeUpdateId(
			"GnDown", "official.www.gndown.com", 0L, "", "https://www.gndown.com/1.html", "示例应用"
		)
		val second = computeUpdateId(
			"GnDown", "official.www.gndown.com", 0L, "", "https://www.gndown.com/1.html", "示例应用"
		)
		assertEquals(first, second)
	}
}