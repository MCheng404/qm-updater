package com.qm.updater.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 半成品仓库：元信息往返、目录隔离、过期清理。 */
class PartStoreTest {

	@get:Rule
	val temp = TemporaryFolder()

	private fun store(url: String = "https://example.com/app.apk"): PartStore =
		PartStore(temp.root, DownloadSpec(url).key)

	@Test
	fun `meta round trip keeps resume information`() {
		val store = store()
		val meta = PartStore.PartMeta(url = "https://example.com/app.apk", total = 12_345L, segments = 4, etag = "\"abc\"")
		store.writeMeta(meta)

		val restored = store.readMeta()
		assertNotNull(restored)
		assertEquals(12_345L, restored!!.total)
		assertEquals(4, restored.segments)
		assertEquals("\"abc\"", restored.etag)
		assertEquals("https://example.com/app.apk", restored.url)
	}

	@Test
	fun `missing meta returns null`() {
		assertNull(store().readMeta())
	}

	@Test
	fun `corrupt meta is ignored instead of crashing`() {
		val store = store()
		store.ensureDir()
		File(store.dir, "meta.txt").writeText("garbage without separator")
		assertNull(store.readMeta())
	}

	@Test
	fun `different urls get separate working directories`() {
		val a = store("https://example.com/a.apk").ensureDir()
		val b = store("https://example.com/b.apk").ensureDir()
		assertTrue(a.isDirectory)
		assertTrue(b.isDirectory)
		assertFalse(a.absolutePath == b.absolutePath)
	}

	@Test
	fun `segment files are numbered for stable resume`() {
		val store = store()
		assertEquals("seg-000.bin", store.segmentFile(0).name)
		assertEquals("seg-011.bin", store.segmentFile(11).name)
	}

	@Test
	fun `clear removes the whole working directory`() {
		val store = store()
		store.segmentFile(0).writeBytes(ByteArray(16))
		assertTrue(store.hasPartial())
		store.clear()
		assertFalse(store.dir.exists())
	}

	@Test
	fun `stale sweep only removes old directories`() {
		val root = temp.newFolder("parts")
		val old = File(root, "old").apply { mkdirs() }
		val fresh = File(root, "fresh").apply { mkdirs() }
		File(old, "seg-000.bin").writeBytes(ByteArray(4))
		File(fresh, "seg-000.bin").writeBytes(ByteArray(4))
		val stamp = System.currentTimeMillis()
		File(old, "seg-000.bin").setLastModified(stamp - PartStore.STALE_MS - 60_000)
		File(fresh, "seg-000.bin").setLastModified(stamp)

		PartStore.sweepStale(root, stamp)

		assertFalse(old.exists())
		assertTrue(fresh.exists())
	}
}