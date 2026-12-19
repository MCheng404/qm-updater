package com.qm.updater.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 安装包缓存的行为约束。
 *
 * 这里只跑纯 JVM 逻辑：缓存对象本身不碰 Android API，上限来自注入的 lambda，
 * 所以能用临时目录把「存 → 命中 → 残缺失效 → 超限淘汰 → 清空」整条链路测干净。
 */
class ApkCacheTest {

	private lateinit var root: File
	private var limitMb = 1024L

	private val cache by lazy { ApkCache(root) { limitMb } }

	@Before
	fun setUp() {
		root = Files.createTempDirectory("apk-cache").toFile()
		limitMb = 1024L
	}

	@After
	fun tearDown() {
		root.deleteRecursively()
	}

	private fun source(name: String, size: Int): File {
		val dir = Files.createTempDirectory("apk-src").toFile()
		return File(dir, name).apply { writeBytes(ByteArray(size) { 1 }) }
	}

	@Test
	fun `store then find returns same bytes and count`() {
		val a = source("a.apk", 128)
		val b = source("b.apk", 64)
		val key = cache.keyFor("com.example.app", 42, "https://example.com/app.apk")

		val stored = cache.store(key, listOf(a, b))
		assertNotNull(stored)
		assertEquals(192L, stored!!.bytes)

		val hit = cache.find(key)
		assertNotNull(hit)
		assertEquals(2, hit!!.files.size)
		assertEquals(192L, hit.bytes)
		assertTrue(hit.files.all { it.name.endsWith(".apk") })
	}

	@Test
	fun `store moves file away from original location`() {
		val a = source("a.apk", 32)
		val key = cache.keyFor("com.example.app", 1, "https://example.com/a.apk")
		cache.store(key, listOf(a))
		assertTrue(!a.exists())
	}

	@Test
	fun `missing part invalidates the whole entry`() {
		val a = source("a.apk", 32)
		val key = cache.keyFor("com.example.app", 2, "https://example.com/a.apk")
		val stored = cache.store(key, listOf(a))!!
		stored.files.first().delete()

		assertNull(cache.find(key))
		// 半残目录应被顺手清掉，避免每次安装都白查
		assertTrue(cache.find(key) == null)
	}

	@Test
	fun `find on unknown key is null`() {
		assertNull(cache.find("nope"))
	}

	@Test
	fun `empty source list is rejected`() {
		assertNull(cache.store("k", emptyList()))
	}

	@Test
	fun `trim keeps entries while total stays under the limit`() {
		// 上限 128 MB 是硬下限，这里用小于它的数据量验证「不该删就不删」
		limitMb = 128L
		val big = { name: String -> source(name, 300 * 1024) }
		cache.store("pkg-1", listOf(big("1.apk")))
		cache.store("pkg-2", listOf(big("2.apk")))
		cache.store("pkg-3", listOf(big("3.apk")))
		cache.trim()
		assertNotNull(cache.find("pkg-1"))
		assertNotNull(cache.find("pkg-2"))
		assertNotNull(cache.find("pkg-3"))
	}

	@Test
	fun `trim evicts oldest entries when total exceeds the limit`() {
		// 128 MB 是上限下限，这里用 200 MB 稀疏文件压过它
		limitMb = 128L
		// 稀疏文件：真实占用几乎为 0，但 length() 够大，足以触发上限
		val sparse = File(Files.createTempDirectory("apk-sparse").toFile(), "huge.apk").apply {
			java.io.RandomAccessFile(this, "rw").use { it.setLength(200L * 1024 * 1024) }
		}
		val small = source("small.apk", 64)
		cache.store("old", listOf(sparse))
		Thread.sleep(20)
		cache.store("fresh", listOf(small))

		cache.trim()

		assertNull(cache.find("old"))
		assertNotNull(cache.find("fresh"))
	}

	@Test
	fun `clear frees everything and reports bytes`() {
		cache.store("pkg-1", listOf(source("1.apk", 256)))
		val usage = cache.usage()
		assertTrue(usage > 0L)
		assertEquals(usage, cache.clear())
		assertEquals(0L, cache.usage())
		assertNull(cache.find("pkg-1"))
	}

	@Test
	fun `key is stable and sanitized`() {
		val key = cache.keyFor("com.example.app", 7, "https://example.com/x.apk")
		assertEquals("com.example.app-7", key)
		val urlKey = cache.keyFor("", 0, "https://example.com/x.apk")
		assertTrue(urlKey.startsWith("url-"))
		assertTrue(urlKey.none { it == '/' || it == ':' })
	}

	@Test
	fun `migrateTo moves entries into new root and commits`() {
		var current = root
		val dynamic = ApkCache({ current }) { limitMb }
		val newRoot = Files.createTempDirectory("apk-cache-new").toFile()
		try {
			val key = dynamic.keyFor("com.example.app", 9, "https://example.com/new.apk")
			dynamic.store(key, listOf(source("new.apk", 128)))
			val moved = dynamic.migrateTo(newRoot) { current = newRoot }
			assertTrue(moved)
			val hit = dynamic.find(key)
			assertNotNull(hit)
			assertEquals(128L, hit!!.bytes)
			assertTrue(hit.files.first().absolutePath.startsWith(newRoot.absolutePath))
			assertTrue(dynamic.usage() >= 128L)
			assertTrue(root.listFiles().isNullOrEmpty())
		} finally {
			newRoot.deleteRecursively()
		}
	}

	@Test
	fun `migrateTo failure keeps old cache and does not commit`() {
		val dynamic = ApkCache({ root }) { limitMb }
		val blocker = File(root.parentFile, "not-a-dir-${System.nanoTime()}").apply { writeText("x") }
		try {
			val key = dynamic.keyFor("com.example.app", 10, "https://example.com/keep.apk")
			dynamic.store(key, listOf(source("keep.apk", 64)))
			var committed = false
			val moved = dynamic.migrateTo(blocker) { committed = true }
			assertTrue(!moved)
			assertTrue(!committed)
			assertNotNull(dynamic.find(key))
		} finally {
			blocker.delete()
		}
	}

	@Test
	fun `migrateTo preserves unrelated files and clear only removes cache entries`() {
		var current = root
		val dynamic = ApkCache({ current }) { limitMb }
		val newRoot = Files.createTempDirectory("apk-cache-new").toFile()
		try {
			val key = dynamic.keyFor("com.example.app", 11, "https://example.com/user.apk")
			dynamic.store(key, listOf(source("user.apk", 64)))
			val userFile = File(newRoot, "用户资料.txt").apply { writeText("keep me") }
			val userDir = File(newRoot, "OtherApp").apply { mkdirs() }
			File(userDir, "note.txt").writeText("keep dir")
			var committed = false
			val moved = dynamic.migrateTo(newRoot) { current = newRoot; committed = true }
			assertTrue(moved)
			assertTrue(committed)
			assertNotNull(dynamic.find(key))
			assertEquals("keep me", userFile.readText())
			assertEquals("keep dir", File(userDir, "note.txt").readText())
			dynamic.clear()
			assertNull(dynamic.find(key))
			assertTrue(userFile.exists())
			assertTrue(File(userDir, "note.txt").exists())
		} finally {
			newRoot.deleteRecursively()
		}
	}

	@Test
	fun `migrateTo keeps newer entry already in destination`() {
		var current = root
		val dynamic = ApkCache({ current }) { limitMb }
		val newRoot = Files.createTempDirectory("apk-cache-new").toFile()
		try {
			val key = dynamic.keyFor("com.example.app", 12, "https://example.com/dup.apk")
			dynamic.store(key, listOf(source("old.apk", 32)))
			val incremental = ApkCache(newRoot) { limitMb }
			incremental.store(key, listOf(source("fresh.apk", 128)))
			Thread.sleep(20)
			val moved = dynamic.migrateTo(newRoot) { current = newRoot }
			assertTrue(moved)
			val hit = dynamic.find(key)
			assertNotNull(hit)
			assertEquals(128L, hit!!.bytes)
		} finally {
			newRoot.deleteRecursively()
		}
	}

	@Test
	fun `format renders human readable sizes`() {
		assertEquals("0 B", ApkCache.format(0))
		assertTrue(ApkCache.format(1024).endsWith("KB"))
		assertTrue(ApkCache.format(5L * 1024 * 1024).endsWith("MB"))
	}
}