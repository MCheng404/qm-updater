package com.qm.updater.domain

import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.TencentSource
import com.qm.updater.data.ui.VivoSource
import com.qm.updater.data.ui.XiaomiSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGroupingTest {

	private fun update(
		pkg: String,
		version: String,
		versionCode: Long,
		source: com.qm.updater.data.ui.Source
	) = AppUpdate(
		name = "App",
		packageName = pkg,
		version = version,
		oldVersion = "1.0",
		versionCode = versionCode,
		oldVersionCode = 100,
		source = source,
		iconUri = com.qm.updater.testUri,
		link = Link.Url("https://example.com/$pkg-${source.name}.apk")
	)

	@Test
	fun latestVersionCandidates_keepsOnlyNewestVersionCodeSources() {
		val candidates = listOf(
			update("com.example.app", "2.0.0", 200, TencentSource),
			update("com.example.app", "1.9.0", 190, XiaomiSource),
			update("com.example.app", "2.0.0", 200, VivoSource)
		)
		val filtered = AppGrouping.latestVersionCandidates(candidates)
		assertEquals(2, filtered.size)
		assertTrue(filtered.all { it.versionCode == 200L })
		assertTrue(filtered.any { it.source == TencentSource })
		assertTrue(filtered.any { it.source == VivoSource })
	}

	@Test
	fun latestVersionCandidates_fallsBackToVersionNameWhenCodeMissing() {
		val candidates = listOf(
			update("com.example.app", "2.0.0", 0, TencentSource),
			update("com.example.app", "1.8.0", 0, XiaomiSource)
		)
		val filtered = AppGrouping.latestVersionCandidates(candidates)
		assertEquals(1, filtered.size)
		assertEquals("2.0.0", filtered.first().version)
	}

	@Test
	fun latestVersionCandidates_keepsAllWhenOnlyOneSource() {
		val only = listOf(update("com.example.app", "2.0.0", 0, TencentSource))
		assertEquals(only, AppGrouping.latestVersionCandidates(only))
	}
}