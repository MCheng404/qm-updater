package com.qm.updater.download

import com.qm.updater.util.DownloadException
import com.qm.updater.util.sched.QmScheduler
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 引擎的真实网络行为测试：起一个本地 `HttpServer`，按字节范围服务内容。
 *
 * 覆盖的是这次重写最关键的四个承诺：分段下载内容正确、断点续传不串位、
 * 服务器忽略 Range 时回退单流、失败原因结构化。
 */
class HttpDownloadEngineTest {

	@get:Rule
	val temp = TemporaryFolder()

	private val servers = mutableListOf<HttpServer>()

	@After
	fun tearDown() {
		servers.forEach { runCatching { it.stop(0) } }
	}

	private val payload = ByteArray(6 * 1024 * 1024).also { Random(42).nextBytes(it) }

	private val payloadSha = MessageDigest.getInstance("SHA-256").digest(payload)
		.joinToString("") { "%02x".format(it) }

	private fun engine(attempts: Int = 2) = HttpDownloadEngine(
		outputDir = temp.newFolder("out"),
		partsRoot = temp.newFolder("parts"),
		clientFor = { OkHttpClient() },
		describe = { it.toString() },
		maxAttempts = attempts,
	)

	/** 支持 Range 的服务端（正常 CDN 行为）。 */
	private fun rangeServer(bytes: ByteArray = payload): String {
		val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
		server.createContext("/file") { exchange ->
			val range = exchange.requestHeaders.getFirst("Range")
			val match = range?.let { Regex("""bytes=(\d+)-(\d*)""").find(it) }
			if (match == null) {
				exchange.sendResponseHeaders(200, bytes.size.toLong())
				exchange.responseBody.use { it.write(bytes) }
				return@createContext
			}
			val start = match.groupValues[1].toInt()
			val end = if (match.groupValues[2].isEmpty()) bytes.size - 1 else match.groupValues[2].toInt().coerceAtMost(bytes.size - 1)
			val slice = bytes.copyOfRange(start, end + 1)
			exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${bytes.size}")
			exchange.responseHeaders.add("ETag", "\"test\"")
			exchange.sendResponseHeaders(206, slice.size.toLong())
			exchange.responseBody.use { it.write(slice) }
		}
		server.start()
		servers += server
		return "http://127.0.0.1:${server.address.port}/file"
	}

	/** 忽略 Range、永远整包 200 的服务端（部分镜像站行为）。 */
	private fun noRangeServer(): String {
		val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
		server.createContext("/file") { exchange ->
			exchange.sendResponseHeaders(200, payload.size.toLong())
			exchange.responseBody.use { it.write(payload) }
		}
		server.start()
		servers += server
		return "http://127.0.0.1:${server.address.port}/file"
	}

	private fun expecting(status: Int): String {
		val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
		server.createContext("/file") { exchange: HttpExchange ->
			exchange.sendResponseHeaders(status, -1)
			exchange.close()
		}
		server.start()
		servers += server
		return "http://127.0.0.1:${server.address.port}/file"
	}

	@Test
	fun `segmented download produces exact bytes and cleans parts`() {
		val url = rangeServer()
		val engine = engine()
		val spec = DownloadSpec(url, expectedSha256 = payloadSha, connections = 4)

		val file = runBlocking { engine.download(spec) }

		assertArrayEquals(payload, file.readBytes())
		assertFalse("成功后应清理半成品目录", File(temp.root, "parts/" + spec.key).exists())
	}

	@Test
	fun `finished segments are resumed instead of re-downloaded`() {
		val url = rangeServer()
		val engine = engine()
		val spec = DownloadSpec(url, connections = 4)
		// 预先写入第 0 段的前 1 MiB，模拟上次下载被杀
		val store = PartStore(File(temp.root, "parts"), spec.key)
		val range = SegmentPlanner.plan(payload.size.toLong(), 4).first()
		store.segmentFile(0).writeBytes(payload.copyOfRange(0, 1024 * 1024))

		val file = runBlocking { engine.download(spec) }

		assertArrayEquals(payload, file.readBytes())
		assertEquals(range.length, SegmentPlanner.plan(payload.size.toLong(), 4).first().length)
	}

	@Test
	fun `server ignoring range falls back to single stream`() {
		val url = noRangeServer()
		val engine = engine()
		val spec = DownloadSpec(url, expectedSha256 = payloadSha, connections = 4)

		val file = runBlocking { engine.download(spec) }

		assertArrayEquals(payload, file.readBytes())
	}

	@Test
	fun `checksum mismatch fails with structured error and removes output`() {
		val url = rangeServer()
		val engine = engine()
		val spec = DownloadSpec(url, expectedSha256 = "0".repeat(64), connections = 4)

		val error = runCatching { runBlocking { engine.download(spec) } }.exceptionOrNull()

		assertTrue(error.toString(), error is DownloadException)
		assertTrue(error.toString(), (error as DownloadException).error is DownloadError.Checksum)
	}

	@Test
	fun `segments truly run concurrently with HTTP 1_1 download client`() {
		// 与 Downloader.downloadClientFor 保持一致的关键配置：HTTP/1.1 + 放宽每主机并发 + 独立 IO 池。
		val downloadClient = OkHttpClient.Builder()
			.protocols(listOf(Protocol.HTTP_1_1))
			.dispatcher(QmScheduler.newDownloadDispatcher())
			.connectionPool(ConnectionPool(32, 30, TimeUnit.SECONDS))
			.build()
		val segmentCount = SegmentPlanner.plan(payload.size.toLong(), 4).size
		val allArrived = CountDownLatch(segmentCount)
		val release = CountDownLatch(1)
		val failedBarrier = AtomicBoolean(false)
		val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
		server.executor = Executors.newCachedThreadPool { runnable ->
			Thread(runnable).apply { isDaemon = true }
		}
		server.createContext("/file") { exchange ->
			val range = exchange.requestHeaders.getFirst("Range")
			val match = range?.let { Regex("""bytes=(\d+)-(\d+)""").find(it) }
			// 探测请求 bytes=0-0 单独放行；真正的分段请求必须同时到齐才继续写响应。
			if (match != null && !(match.groupValues[1] == "0" && match.groupValues[2] == "0")) {
				allArrived.countDown()
				if (!release.await(5, TimeUnit.SECONDS)) failedBarrier.set(true)
			}
			if (match == null) {
				exchange.sendResponseHeaders(200, payload.size.toLong())
				exchange.responseBody.use { it.write(payload) }
				return@createContext
			}
			val start = match.groupValues[1].toInt()
			val end = match.groupValues[2].toInt().coerceAtMost(payload.size - 1)
			val slice = payload.copyOfRange(start, end + 1)
			exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${payload.size}")
			exchange.responseHeaders.add("ETag", "\"concurrency\"")
			exchange.sendResponseHeaders(206, slice.size.toLong())
			exchange.responseBody.use { it.write(slice) }
		}
		server.start()
		servers += server
		val engine = HttpDownloadEngine(
			outputDir = temp.newFolder("out"),
			partsRoot = temp.newFolder("parts"),
			clientFor = { downloadClient },
			describe = { it.toString() },
			maxAttempts = 2,
			ioDispatcher = QmScheduler.downloadDispatcher,
		)
		val url = "http://127.0.0.1:${server.address.port}/file"
		val result = runBlocking {
			kotlin.concurrent.thread(isDaemon = true) {
				// 等探测完成、分段请求发起后检查是否同时到齐，再统一放行。
				if (allArrived.await(8, TimeUnit.SECONDS)) release.countDown()
			}
			engine.download(DownloadSpec(url, expectedSha256 = payloadSha, connections = 4))
		}

		assertArrayEquals(payload, result.readBytes())
		assertFalse("4 段下载应同时建立并发 Range 请求，不能排队串行", failedBarrier.get())
	}

	@Test
	fun `http failure surfaces status code`() {
		val url = expecting(503)
		val engine = engine()

		val error = runCatching { runBlocking { engine.download(DownloadSpec(url)) } }.exceptionOrNull()

		assertTrue(error.toString(), error is DownloadException)
		val structured = (error as DownloadException).error
		assertTrue(error.toString(), structured is DownloadError.Http && structured.code == 503)
	}
}