package com.qm.updater.download

import com.qm.updater.util.AppLog
import com.qm.updater.util.DownloadException
import com.qm.updater.util.sched.QmScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

/** 下载引擎抽象：方便测试替换与将来接入别的传输层。 */
interface DownloadEngine {
	/**
	 * 下载 [spec] 描述的文件到本地临时文件并完成校验。
	 *
	 * 正常结束返回可读文件；失败抛 [DownloadException]；协程取消抛 [CancellationException]
	 * 并自动清理半成品；用户暂停抛 [DownloadPausedException] 并**保留**半成品供续传。
	 */
	suspend fun download(
		spec: DownloadSpec,
		onProgress: (DownloadProgress) -> Unit = {},
		control: DownloadControl? = null,
	): File
}

/**
 * 基于 OkHttp + 协程的下载引擎。
 *
 * 设计要点（对应旧实现的四个实际缺陷）：
 *
 * 1. **不再阻塞线程等待第三方管理器**：旧实现 `runBlocking { task.await() }` 把 Yukitoki
 *    的挂起任务桥回同步世界，既浪费一个线程，也让「协程取消」变成要在 `finally` 里手动
 *    `cancel()` 的补丁。这里全程 suspend，取消 = 取消 `Call`。
 * 2. **真正的断点续传**：每段独立落盘，重试与跨进程重启都能从已有字节继续，
 *    而不是像旧实现那样任何一次 IOException 都整包重下。
 * 3. **分段失败的局部重试**：单段重试不拖累其它段，重试带指数退避 + 抖动。
 * 4. **结构化的失败原因**：[DownloadError] 由引擎产出，文案在上层渲染，
 *    UI 不必再对字符串做匹配。
 */
class HttpDownloadEngine(
	private val outputDir: File,
	private val partsRoot: File,
	private val clientFor: (String) -> OkHttpClient,
	private val describe: (DownloadError) -> String,
	private val maxAttempts: Int = 3,
	private val bufferSize: Int = 64 * 1024,
	private val minSegmentBytes: Long = SegmentPlanner.MIN_SEGMENT_BYTES,
	/** 下载协程调度器：由 Downloader 注入独立线程池，测试默认沿用 QmScheduler.ioDispatcher。 */
	private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = QmScheduler.ioDispatcher,
) : DownloadEngine {

	override suspend fun download(
		spec: DownloadSpec,
		onProgress: (DownloadProgress) -> Unit,
		control: DownloadControl?,
	): File {
		if (spec.url.isBlank()) {
			throw DownloadException(describe(DownloadError.Empty), DownloadError.Empty)
		}
		val store = PartStore(partsRoot, spec.key)
		val client = clientFor(spec.url)
		// 进度回调来自 UI/通知层，绝不能让它抛出的异常中断下载（更不能冒泡成崩溃）。
		runCatching { onProgress(DownloadProgress(DownloadPhase.CONNECTING, 0L, -1L)) }
		return try {
			withContext(ioDispatcher) {
				control?.checkpoint()
				outputDir.mkdirs()
				PartStore.sweepStale(partsRoot)
				val probe = probe(client, spec)
				if (probe.total > 0L) ensureSpace(probe.total, store)
				AppLog.log(
					TAG,
					"探测完成：Range=${probe.acceptRanges} 总长=${probe.total} ETag=${probe.etag.take(32)} · ${spec.url}"
				)

				val target = if (probe.acceptRanges && spec.connections > 1 && probe.total > 0L) {
					segmented(client, spec, store, probe, onProgress, control)
				} else {
					val reason = when {
						probe.total <= 0L -> "总长未知"
						!probe.acceptRanges -> "服务器未返回 206/Range 支持"
						spec.connections <= 1 -> "单线程模式"
						else -> "文件过小"
					}
					AppLog.log(TAG, "回退单流下载（$reason）· ${spec.url}")
					singleStream(client, spec, store, probe, onProgress, control)
				}
				control?.checkpoint()
				verify(target, spec, onProgress)
				store.clear()
				target
			}
		} catch (paused: DownloadPausedException) {
			// 暂停：半成品目录必须原样保留，下次点「继续」才能断点续传
			throw paused
		} catch (cancel: CancellationException) {
			store.clear()
			throw cancel
		}
	}

	// ---------------------------------------------------------------- 探测

	private data class Probe(
		val acceptRanges: Boolean,
		val total: Long,
		val etag: String,
	)

	/**
	 * 用 `Range: bytes=0-0` 探一次头。
	 *
	 * 为什么不用 HEAD：一部分 CDN（含某些镜像加速站）对 HEAD 返回 200 且不带
	 * `Content-Length`，但对 GET + Range 会老实给出 `Content-Range`。0-0 只有 1 字节，
	 * 代价可以忽略，却同时拿到了「能不能分段」和「总长」两个关键信息。
	 */
	private suspend fun probe(client: OkHttpClient, spec: DownloadSpec): Probe {
		val request = baseRequest(spec)
			.header("Range", "bytes=0-0")
			.build()
		return try {
			client.newCall(request).await().use { response ->
				when {
					response.code == 206 -> Probe(
						acceptRanges = true,
						total = parseContentRangeTotal(response.header("Content-Range")),
						etag = response.header("ETag").orEmpty(),
					)

					response.isSuccessful -> Probe(
						acceptRanges = false,
						total = response.body.contentLength(),
						etag = response.header("ETag").orEmpty(),
					)

					else -> throw httpException(response.code, response.message)
				}
			}
		} catch (download: DownloadException) {
			// 自己抛出的结构化错误不能被下面的 IOException 分支重新包成 Network
			throw download
		} catch (io: IOException) {
			throw networkException(io)
		}
	}

	// ---------------------------------------------------------------- 分段

	private suspend fun segmented(
		client: OkHttpClient,
		spec: DownloadSpec,
		store: PartStore,
		probe: Probe,
		onProgress: (DownloadProgress) -> Unit,
		control: DownloadControl?,
	): File {
		val ranges = SegmentPlanner.plan(probe.total, spec.connections, minSegmentBytes)
		// 暂停后恢复：只有在「总长 / 段数 / ETag」都没变时才沿用上次的分段文件。
		// 段数变了（用户改了线程数）或远端文件变了还必须沿用旧段文件，拼接出来的必然是坏文件。
		val previous = store.readMeta()
		if (previous != null && (previous.total != probe.total || previous.segments != ranges.size ||
				previous.etag != probe.etag || previous.url != spec.identity)) {
			store.clear()
		}
		store.writeMeta(
			PartStore.PartMeta(
				url = spec.identity,
				total = probe.total,
				segments = ranges.size,
				etag = probe.etag,
			)
		)
		val reporter = Reporter(probe.total, ranges.size, onProgress)
		reporter.reset(ranges.indices.sumOf { index ->
			val file = store.segmentFile(index)
			if (file.isFile) min(file.length(), ranges[index].length) else 0L
		})
		reporter.emit(DownloadProgress(DownloadPhase.DOWNLOADING, reporter.current(), probe.total, ranges.size))
		AppLog.log(TAG, "分段下载 ${ranges.size} 段 · 总长 ${probe.total} · ${spec.url}")

		// 必须等所有段跑完再拼接：`launch` 只是提交，`coroutineScope` 的结构化并发
		// 只保证「块结束时子协程都已结束」，块内的后续代码仍然会立刻执行。
		coroutineScope {
			ranges.forEachIndexed { index, range ->
				launch(ioDispatcher) {
					downloadRange(client, spec, range, store.segmentFile(index), reporter, control)
				}
			}
		}
		control?.checkpoint()

		// 所有段成功后拼接。段文件是顺序读，一次 64 KiB 拷贝即可。
		val target = newOutputFile(spec)
		target.outputStream().buffered(bufferSize).use { output ->
			ranges.indices.forEach { index ->
				control?.checkpoint()
				val segment = store.segmentFile(index)
				if (!segment.isFile) {
					val error = DownloadError.Size(probe.total, 0L)
					throw DownloadException(describe(error), error)
				}
				segment.inputStream().buffered(bufferSize).use { input -> input.copyTo(output) }
			}
		}
		return target
	}

	private suspend fun downloadRange(
		client: OkHttpClient,
		spec: DownloadSpec,
		range: ByteRange,
		file: File,
		reporter: Reporter,
		control: DownloadControl?,
	) {
		var attempt = 0
		while (true) {
			control?.checkpoint()
			val existing = if (file.isFile) file.length() else 0L
			if (existing >= range.length) return
			try {
				val start = range.start + existing
				val request = baseRequest(spec)
					.header("Range", "bytes=$start-${range.endInclusive}")
					.build()
				client.newCall(request).await().use { response ->
					if (response.code != 206) throw httpException(response.code, response.message)
					RandomAccessFile(file, "rw").use { raf ->
						raf.seek(existing)
						var written = existing
						response.body.byteStream().use { input ->
							val buffer = ByteArray(bufferSize)
							while (written < range.length) {
								currentCoroutineContext().ensureActive()
								control?.checkpoint()
								val read = input.read(buffer)
								if (read < 0) break
								val writable = min(read.toLong(), range.length - written).toInt()
								raf.write(buffer, 0, writable)
								written += writable
								reporter.add(writable.toLong())
							}
						}
					}
				}
				if (file.length() >= range.length) return
				throw IOException("segment ${range.headerValue} truncated at ${file.length()}")
			} catch (paused: DownloadPausedException) {
				throw paused
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (download: DownloadException) {
				attempt++
				val code = (download.error as? DownloadError.Http)?.code
				if (code == null || code !in 500..599 || attempt >= maxAttempts) throw download
				AppLog.log(TAG, "分段遇到 HTTP $code，重试 $attempt/${maxAttempts - 1} · ${range.headerValue}")
				delay(backoffMs(attempt))
			} catch (io: IOException) {
				attempt++
				if (attempt >= maxAttempts) throw networkException(io)
				AppLog.log(TAG, "分段重试 $attempt/${maxAttempts - 1} · ${range.headerValue} · ${io.javaClass.simpleName}")
				delay(backoffMs(attempt))
			}
		}
	}

	// ---------------------------------------------------------------- 单流

	private suspend fun singleStream(
		client: OkHttpClient,
		spec: DownloadSpec,
		store: PartStore,
		probe: Probe,
		onProgress: (DownloadProgress) -> Unit,
		control: DownloadControl?,
	): File {
		val part = store.streamFile()
		val reporter = Reporter(probe.total, 1, onProgress)
		// 上次的半成品：只有长度合理且没超过总长时才续传，否则重下。
		var written = if (part.isFile && (probe.total <= 0L || part.length() <= probe.total)) part.length() else 0L
		reporter.reset(written)
		reporter.emit(DownloadProgress(DownloadPhase.DOWNLOADING, written, probe.total, 1))
		var attempt = 0

		while (true) {
			control?.checkpoint()
			if (probe.total > 0L && written >= probe.total) break
			try {
				val builder = baseRequest(spec)
				if (written > 0L && probe.acceptRanges) builder.header("Range", "bytes=$written-")
				client.newCall(builder.build()).await().use { response ->
					if (!response.isSuccessful) throw httpException(response.code, response.message)
					// 服务器忽略 Range 回了 200 全量：必须从头覆盖，否则文件会被拼错。
					val append = written > 0L && response.code == 206
					RandomAccessFile(part, "rw").use { raf ->
						if (!append) {
							raf.setLength(0)
							written = 0L
							reporter.reset(0L)
						}
						raf.seek(written)
						response.body.byteStream().use { input ->
							val buffer = ByteArray(bufferSize)
							while (true) {
								currentCoroutineContext().ensureActive()
								control?.checkpoint()
								val read = input.read(buffer)
								if (read < 0) break
								raf.write(buffer, 0, read)
								written += read
								reporter.add(read.toLong())
							}
						}
					}
				}
				if (probe.total > 0L && written < probe.total) {
					throw IOException("stream truncated at $written/${probe.total}")
				}
				break
			} catch (paused: DownloadPausedException) {
				throw paused
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (download: DownloadException) {
				attempt++
				val code = (download.error as? DownloadError.Http)?.code
				if (code == null || code !in 500..599 || attempt >= maxAttempts) throw download
				AppLog.log(TAG, "单流遇到 HTTP $code，重试 $attempt/${maxAttempts - 1}")
				delay(backoffMs(attempt))
			} catch (io: IOException) {
				attempt++
				if (attempt >= maxAttempts) throw networkException(io)
				AppLog.log(TAG, "单流重试 $attempt/${maxAttempts - 1} · ${io.javaClass.simpleName}")
				delay(backoffMs(attempt))
			}
		}

		val target = newOutputFile(spec)
		part.renameTo(target)
		if (!target.isFile) {
			part.inputStream().buffered(bufferSize).use { input ->
				target.outputStream().buffered(bufferSize).use { output -> input.copyTo(output) }
			}
			part.delete()
		}
		return target
	}

	// ---------------------------------------------------------------- 校验

	private suspend fun verify(
		file: File,
		spec: DownloadSpec,
		onProgress: (DownloadProgress) -> Unit,
	) {
		runCatching { onProgress(DownloadProgress(DownloadPhase.VERIFYING, file.length(), file.length())) }
		if (file.length() <= 0L) {
			file.delete()
			throw DownloadException(describe(DownloadError.Empty), DownloadError.Empty)
		}
		if (spec.expectedSha256.isNotBlank()) {
			// SHA-256 校验是纯 CPU 重计算，交给超大核/大核线程池执行，避免拖慢下载 IO 线程
			val actual = withContext(QmScheduler.heavyDispatcher) { sha256(file) }
			if (!actual.equals(spec.expectedSha256, ignoreCase = true)) {
				file.delete()
				val error = DownloadError.Checksum(spec.expectedSha256)
				throw DownloadException(describe(error), error)
			}
		}
		runCatching { onProgress(DownloadProgress(DownloadPhase.COMPLETED, file.length(), file.length())) }
	}

	private fun sha256(file: File): String {
		val digest = MessageDigest.getInstance("SHA-256")
		file.inputStream().buffered(bufferSize).use { input ->
			val buffer = ByteArray(bufferSize)
			while (true) {
				val read = input.read(buffer)
				if (read < 0) break
				digest.update(buffer, 0, read)
			}
		}
		return digest.digest().joinToString("") { "%02x".format(it) }
	}

	// ---------------------------------------------------------------- 杂项

	private fun newOutputFile(spec: DownloadSpec): File =
		File(outputDir, "${spec.key.take(8)}-${UUID.randomUUID().toString().take(8)}.apk")

	private fun baseRequest(spec: DownloadSpec): Request.Builder = Request.Builder()
		.url(spec.url)
		// 关掉透明压缩：Range 与 Content-Length 在 gzip 下对不上，会算出错误的偏移。
		.header("Accept-Encoding", "identity")
		.apply { if (spec.referer.isNotBlank()) header("Referer", spec.referer) }
		.apply {
			spec.headers.forEach { (name, value) ->
				if (!name.equals("Accept-Encoding", true) && !name.equals("Range", true)) {
					runCatching { header(name, value) }
				}
			}
		}

	private fun ensureSpace(total: Long, store: PartStore) {
		// usableSpace 对不存在的目录返回 0，先确保目录存在，否则这条预检形同虚设。
		partsRoot.mkdirs()
		val usable = store.dir.let { if (it.exists()) it.usableSpace else partsRoot.usableSpace }
		// 留 64 MiB 余量：拼接与校验阶段还要再写一份临时数据。
		val needed = total + 64L * 1024 * 1024
		if (usable in 1 until needed) {
			val error = DownloadError.NoSpace(total, usable)
			throw DownloadException(describe(error), error)
		}
	}

	private fun backoffMs(attempt: Int): Long {
		val base = 400L * (1 shl (attempt - 1).coerceIn(0, 4))
		return base + (0..250).random()
	}

	private fun httpException(code: Int, message: String): DownloadException {
		val error = DownloadError.Http(code, message)
		return DownloadException(describe(error), error)
	}

	private fun networkException(io: IOException): DownloadException {
		val error = when (io) {
			is SocketTimeoutException -> DownloadError.Timeout(io.message ?: "timeout")
			is UnknownHostException -> DownloadError.Network(io.message ?: "unknown host")
			else -> DownloadError.Network(io.message ?: io.javaClass.simpleName)
		}
		return DownloadException(describe(error), error, io)
	}

	/**
	 * 多线程进度汇总：所有段共享一个 [AtomicLong]，由节流器决定何时回调。
	 * `emit` 加了锁，避免多个下载线程同时进入回调（通知栏 API 并非线程安全的装饰）。
	 */
	private class Reporter(
		private val total: Long,
		private val connections: Int,
		private val onProgress: (DownloadProgress) -> Unit,
	) {
		private val bytes = AtomicLong(0L)
		private val meter = SpeedMeter()
		private val throttle = ProgressThrottle()
		private val lock = Any()

		fun add(delta: Long) {
			val now = bytes.addAndGet(delta)
			val stamp = System.currentTimeMillis()
			if (!throttle.shouldEmit(now, stamp)) return
			emit(DownloadProgress(DownloadPhase.DOWNLOADING, now, total, connections, meter.sample(now)))
		}

		fun reset(value: Long) {
			bytes.set(value)
			throttle.reset()
		}

		/** 当前已写字节数（用于暂停后恢复时把已有分段进度算进总进度）。 */
		fun current(): Long = bytes.get()

		fun emit(progress: DownloadProgress) {
			synchronized(lock) { runCatching { onProgress(progress) } }
		}
	}

	private companion object {
		const val TAG = "Downloader"
	}
}

/**
 * 把 OkHttp 的异步回调桥接成协程，并在取消时真正 `cancel()` 底层连接。
 *
 * 这是旧实现最隐蔽的缺陷：用 `runBlocking` 包住异步任务时，父协程被取消并不会
 * 传播到 OkHttp 的 `Call`，下载线程会一直跑到超时，通知栏则停在最后一个百分比。
 */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
	continuation.invokeOnCancellation { runCatching { cancel() } }
	enqueue(object : Callback {
		override fun onFailure(call: Call, e: IOException) {
			if (continuation.isActive) continuation.resumeWithException(e)
		}

		override fun onResponse(call: Call, response: Response) {
			if (continuation.isActive) {
				continuation.resume(response)
			} else {
				runCatching { response.close() }
			}
		}
	})
}