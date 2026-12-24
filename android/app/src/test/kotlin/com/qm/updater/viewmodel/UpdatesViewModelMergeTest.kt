package com.qm.updater.viewmodel

import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.TencentSource
import com.qm.updater.data.ui.VivoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesViewModelMergeTest {

	private fun update(
		pkg: String,
		source: com.qm.updater.data.ui.Source = TencentSource,
		version: String = "2.0.0",
		code: Long = 200,
		installing: Boolean = false,
		paused: Boolean = false,
		downloading: Boolean = false,
		progress: Long = 0
	) = AppUpdate(
		name = pkg,
		packageName = pkg,
		version = version,
		oldVersion = "1.0.0",
		versionCode = code,
		oldVersionCode = 100,
		source = source,
		iconUri = com.qm.updater.testUri,
		link = Link.Url("https://example.com/$pkg.apk"),
		isInstalling = installing,
		paused = paused,
		downloading = downloading,
		progress = progress
	)

	@Test
	fun progressiveScanKeepsActiveDownloadCardsIntact() {
		val localDownloading = update("com.example.a", installing = true, downloading = true, progress = 4096)
		val localPaused = update("com.example.b", source = VivoSource, paused = true, progress = 1024)
		val current = listOf(localDownloading, localPaused, update("com.example.c"))
		// 旧快照里 A 还是普通卡片（没有安装态）、B 已消失、C 有更新版本。
		val incoming = listOf(
			update("com.example.a"),
			update("com.example.c", version = "2.1.0", code = 210),
			update("com.example.d")
		)
		val merged = mergeScanWithLocalState(incoming, current, emptySet())

		val a = merged.first { it.packageName == "com.example.a" }
		val b = merged.first { it.packageName == "com.example.b" }
		assertTrue("正在下载的卡片应保留 installing 标记", a.isInstalling)
		assertTrue("正在下载的卡片应保留 downloading 标记", a.downloading)
		assertEquals(4096L, a.progress)
		assertTrue("暂停的卡片应保留 paused 标记", b.paused)
		assertEquals(1024L, b.progress)
		// 多个下载卡片共存，且普通条目使用最新扫描结果。
		assertEquals(4, merged.size)
		assertEquals("2.1.0", merged.first { it.packageName == "com.example.c" }.version)
		assertTrue(merged.any { it.packageName == "com.example.d" })
	}

	@Test
	fun lateSnapshotDoesNotResurrectInstalledApp() {
		val current = listOf(update("com.example.b"))
		val incoming = listOf(update("com.example.a"), update("com.example.b"))
		val merged = mergeScanWithLocalState(incoming, current, setOf("com.example.a"))

		assertFalse("已安装成功的包不应被迟到的扫描快照带回列表", merged.any { it.packageName == "com.example.a" })
		assertTrue(merged.any { it.packageName == "com.example.b" })
	}

	@Test
	fun installedTombstoneWinsOverActiveState() {
		val active = update("com.example.a", installing = true, downloading = true, progress = 100)
		val merged = mergeScanWithLocalState(
			incoming = listOf(update("com.example.a")),
			current = listOf(active),
			installedPackages = setOf("com.example.a")
		)
		assertTrue(merged.isEmpty())
	}

	@Test
	fun noLocalStateReturnsIncomingAsIs() {
		val incoming = listOf(update("com.example.a"), update("com.example.b"))
		assertEquals(incoming, mergeScanWithLocalState(incoming, emptyList(), emptySet()))
	}
}