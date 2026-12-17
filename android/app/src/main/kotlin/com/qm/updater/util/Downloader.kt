package com.qm.updater.util

import android.util.Log
import com.qm.updater.R
import com.qm.updater.prefs.Prefs
import io.github.darkryh.yukitoki.manager.ChecksumAlgorithm
import io.github.darkryh.yukitoki.manager.ChecksumSpec
import io.github.darkryh.yukitoki.manager.DownloadDestination
import io.github.darkryh.yukitoki.manager.DownloadFailure
import io.github.darkryh.yukitoki.manager.DownloadManager
import io.github.darkryh.yukitoki.manager.DownloadManagerConfig
import io.github.darkryh.yukitoki.manager.DownloadPriority
import io.github.darkryh.yukitoki.manager.DownloadRequest
import io.github.darkryh.yukitoki.manager.DownloadResult
import io.github.darkryh.yukitoki.manager.DownloadSegmentation
import io.github.darkryh.yukitoki.manager.DownloadState
import io.github.darkryh.yukitoki.manager.OverwritePolicy
import io.github.darkryh.yukitoki.manager.ProgressGranularity
import io.github.darkryh.yukitoki.manager.RetryPolicy
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.http.Headers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Path.Companion.toOkioPath
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 下载失败。携带可直接展示给用户的原因。 */
class DownloadException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 边下边装的流。`length` 来自 Content-Length，未知时为 -1。 */
class DownloadStream(
    val stream: InputStream,
    val length: Long
) : Closeable {
    override fun close() = stream.close()
}

/**
 * 下载器（后端下载逻辑现代化重写）。
 *
 * ### 加速引擎
 * 多线程分段下载由 GitHub 开源库 **Yukitoki Download Manager**（`io.github.darkryh.yukitoki:download-manager`）提供：
 *  - HTTP Range 并行分块（`DownloadSegmentation.MaxSegments(threads)`，默认 4 线程，设置中可在 2–8 间调整）；
 *  - 服务器不支持 Range / 文件较小时由库自动回退为单流，无需调用方判断；
 *  - 内置重试（3 次指数退避 + 抖动）、空闲超时（30s）、SHA-256 校验（`expectedChecksum`）；
 *  - 通过 Ktor OkHttp 引擎的 `preconfigured` 复用本项目的 OkHttpClient，
 *    因此镜像改写（MirrorInterceptor）、代理、User-Agent 与单线程路径完全一致。
 *
 * ### 前台 / 后台
 * `foreground` 参数区分交互式安装（UI 点击安装，`HIGH` 优先级）与后台调用
 * （内嵌 MCP 服务 / 静默批量安装，`LOW` 优先级），两者共用同一个下载引擎与分段配置，
 * 后台任务不会抢占前台安装的带宽/连接；并发文件数由 `DownloadManagerConfig` 限制为 2。
 *
 * ### 回退与兼容
 * 设置中关闭「多线程分段下载」或线程数不足 2 时走 [downloadLegacy]（原 OkHttp 单流 + 重试 + SHA-256 校验）。
 * [downloadStream] 保留给需要边下边读的旧调用方（单流）。
 */
class Downloader(
	private val client: OkHttpClient,
	private val apkPureClient: OkHttpClient,
	private val auroraClient: OkHttpClient,
	private val dir: File,
	private val prefs: Prefs,
	private val stringer: Stringer
) {

	companion object {
		private const val TAG = "Downloader"
		private const val MAX_ATTEMPTS = 3
		private const val DEFAULT_THREADS = 4
		private const val MIN_THREADS = 2
		private const val MAX_THREADS = 8
	}

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	/** 每个 OkHttpClient（通用 / APKPure / Aurora）对应一个复用其网络栈的 Yukitoki 下载管理器。 */
	private val managers = ConcurrentHashMap<OkHttpClient, DownloadManager>()

	/**
	 * 下载到缓存文件；失败抛 [DownloadException]，不会返回空文件。
	 *
	 * @param foreground true = 前台交互式安装（高优先级），false = 后台 MCP/静默调用（低优先级）
	 */
	fun download(
		url: String,
		onProgress: ((written: Long, total: Long) -> Unit)? = null,
		referer: String = "",
		expectedSha256: String = "",
		foreground: Boolean = true
	): File {
		dir.mkdirs()
		val enabled = prefs.downloadMultiThread.get()
		val threads = prefs.downloadThreads.get().coerceIn(MIN_THREADS, MAX_THREADS)
		return if (enabled && threads >= MIN_THREADS) {
			downloadAccelerated(url, onProgress, referer, expectedSha256, foreground, threads)
		} else {
			downloadLegacy(url, onProgress, referer, expectedSha256)
		}
	}

	/**
	 * 下载到临时文件 → 交给 [block] 消费（流式安装读取文件）→ 无论成功与否都删除临时文件。
	 * 前台/后台安装的非静默路径统一走这里：先完整下载（可多线程加速 + 校验），再安装。
	 */
	suspend fun <T> withDownloadedFile(
		url: String,
		onProgress: ((written: Long, total: Long) -> Unit)? = null,
		referer: String = "",
		expectedSha256: String = "",
		foreground: Boolean = true,
		block: suspend (File) -> T
	): T {
		val file = download(url, onProgress, referer, expectedSha256, foreground)
		return try {
			block(file)
		} finally {
			runCatching { file.delete() }
		}
	}

	/** Yukitoki 多线程分段下载。 */
	private fun downloadAccelerated(
		url: String,
		onProgress: ((written: Long, total: Long) -> Unit)?,
		referer: String,
		expectedSha256: String,
		foreground: Boolean,
		threads: Int
	): File {
		val target = File(dir, randomUUID())
		val sha = expectedSha256.trim()
		val checksum = sha.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' } }
			?.let { ChecksumSpec(ChecksumAlgorithm.SHA_256, it) }
		val request = DownloadRequest(
			url = url,
			destination = DownloadDestination.File(target.toOkioPath()),
			headers = if (referer.isNotBlank()) {
				Headers.build { append("Referer", referer) }
			} else {
				Headers.Empty
			},
			overwritePolicy = OverwritePolicy.REPLACE,
			retryPolicy = RetryPolicy.Default,
			progressGranularity = ProgressGranularity(minBytesDelta = 64 * 1024, minInterval = 150.milliseconds),
			priority = if (foreground) DownloadPriority.HIGH else DownloadPriority.LOW,
			segmentation = DownloadSegmentation.MaxSegments(threads),
			expectedChecksum = checksum
		)
		val manager = managerFor(url)
		Log.i(TAG, "开始多线程下载（${threads} 线程，${if (foreground) "前台" else "后台"}）: $url")
		return runBlocking {
			val task = manager.enqueue(request)
			val progressJob = launch {
				task.state.collect { snapshot ->
					val progress = (snapshot?.state as? DownloadState.Running)?.progress ?: return@collect
					onProgress?.invoke(progress.bytesDownloaded, progress.totalBytes ?: -1L)
				}
			}
			try {
				when (val result = task.await()) {
					is DownloadResult.Success -> {
						val file = File(result.file.path.toString())
						if (!file.exists() || file.length() == 0L) {
							runCatching { file.delete() }
							throw DownloadException(stringer.get(R.string.download_error_empty))
						}
						Log.i(TAG, "下载完成 $url -> ${file.name} (${file.length()} 字节)")
						file
					}

					is DownloadResult.Cancelled -> throw DownloadException(stringer.get(R.string.download_error_cancelled))

					is DownloadResult.Failure -> throw DownloadException(
						"${failureMessage(result.failure)}: $url"
					)
				}
			} finally {
				progressJob.cancel()
			}
		}
	}

	/** 按域名取得对应网络栈的 Yukitoki 管理器（懒加载；每个 OkHttpClient 一个）。 */
	private fun managerFor(url: String): DownloadManager {
		val okHttpClient = clientFor(url)
		return managers.computeIfAbsent(okHttpClient) { baseClient ->
			// 通过 OkHttp 引擎的 preconfigured 复用项目现有 OkHttpClient：
			// 镜像改写、代理、UA 拦截器全部沿用，无需重复实现网络层。
			val httpClient = HttpClient(OkHttp) {
				engine {
					preconfigured = baseClient
				}
				install(HttpTimeout) {
					requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
					connectTimeoutMillis = 30_000
					socketTimeoutMillis = 90_000
				}
			}
			DownloadManager.create(
				httpClient = httpClient,
				scope = scope,
				config = DownloadManagerConfig(
					maxConcurrentDownloads = 2,
					bufferSizeBytes = 64 * 1024,
					deletePartialOnFailure = true,
					deletePartialOnCancel = true,
					idleTimeout = 30.seconds,
					maxRetainedFinished = 16
				)
			)
		}
	}

	private fun failureMessage(failure: DownloadFailure): String = when (failure) {
		is DownloadFailure.HttpStatus -> "HTTP ${failure.code}" + (failure.message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
		is DownloadFailure.Network -> stringer.get(R.string.download_error_network, failure.message)
		is DownloadFailure.Timeout -> stringer.get(R.string.download_error_timeout, failure.message)
		is DownloadFailure.ChecksumMismatch ->
			stringer.get(R.string.download_error_sha, failure.expectedHex.take(16), failure.actualHex.take(16))
		is DownloadFailure.SizeMismatch -> stringer.get(R.string.download_error_size, failure.expectedBytes, failure.actualBytes)
		is DownloadFailure.PermissionDenied -> stringer.get(R.string.download_error_permission, failure.message)
		is DownloadFailure.NoSpace -> stringer.get(R.string.download_error_no_space)
		is DownloadFailure.AlreadyExists -> stringer.get(R.string.download_error_exists)
		is DownloadFailure.FileSystem -> stringer.get(R.string.download_error_filesystem, failure.message)
		is DownloadFailure.ServerChanged -> stringer.get(R.string.download_error_server_changed, failure.message)
		DownloadFailure.ManagerClosed -> stringer.get(R.string.download_error_closed)
		is DownloadFailure.Unexpected -> stringer.get(R.string.download_error_failed, failure.message)
	}

	/** 传统 OkHttp 单线程下载（关闭多线程加速或线程数不足时使用）。 */
	private fun downloadLegacy(
		url: String,
		onProgress: ((written: Long, total: Long) -> Unit)?,
		referer: String,
		expectedSha256: String
	): File {
		val file = File(dir, randomUUID())
		val response = executeWithRetry(url, referer)
		val digest = java.security.MessageDigest.getInstance("SHA-256")
		response.use { res ->
			if (!res.isSuccessful) {
				throw DownloadException("HTTP ${res.code}（${res.message}）: $url")
			}
			val body = res.body ?: throw DownloadException(stringer.get(R.string.download_error_empty))
			val expected = body.contentLength()
			var written = 0L
			body.byteStream().use { input ->
				file.outputStream().use { output ->
					val buffer = ByteArray(64 * 1024)
					while (true) {
						val read = input.read(buffer)
						if (read < 0) break
						output.write(buffer, 0, read)
						digest.update(buffer, 0, read)
						written += read
						onProgress?.invoke(written, expected)
					}
				}
			}
			if (written == 0L) {
				file.delete()
				throw DownloadException(stringer.get(R.string.download_error_empty))
			}
			if (expected > 0 && written != expected) {
				file.delete()
				throw DownloadException(stringer.get(R.string.download_error_truncated, written, expected))
			}
			verifySha256(file, digest, expectedSha256, url)
			Log.i(TAG, "下载完成（单线程） $url -> ${file.name} ($written 字节)")
		}
		return file
	}

	/**
	 * 以流的形式下载（边下边装）。失败抛 [DownloadException]。
	 *
	 * 保留单流实现：供需要边下边读的调用方使用；后台/前台安装的主要路径已改为
	 * [download] / [withDownloadedFile]，以享受多线程分段加速与统一校验。
	 *
	 * 提供 [expectedSha256] 时返回的流会边读边计算摘要，读到末尾时比对，
	 * 不一致立即抛 [DownloadException]（内容未完整读出就关闭则不校验）。
	 */
	fun downloadStream(url: String, referer: String = "", expectedSha256: String = ""): DownloadStream {
		val response = executeWithRetry(url, referer)
		if (!response.isSuccessful) {
			val code = response.code
			val message = response.message
			response.close()
			throw DownloadException("HTTP $code ($message): $url")
		}
		val body = response.body
		if (body == null) {
			response.close()
			throw DownloadException(stringer.get(R.string.download_error_empty))
		}
		val raw = body.byteStream()
		val stream = if (expectedSha256.isBlank()) raw else Sha256VerifyingInputStream(raw, expectedSha256, stringer)
		return DownloadStream(stream, body.contentLength())
	}

	private fun verifySha256(file: File, digest: java.security.MessageDigest, expectedSha256: String, url: String) {
		if (expectedSha256.isBlank()) return
		val actual = digest.digest().joinToString("") { "%02x".format(it) }
		if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
			file.delete()
			throw DownloadException(stringer.get(R.string.download_error_sha, expectedSha256.take(16), actual.take(16)))
		}
	}

	/** 读到 EOF 时校验 SHA-256 的输入流。 */
	private class Sha256VerifyingInputStream(
		private val delegate: InputStream,
		private val expectedSha256: String,
		private val stringer: Stringer
	) : InputStream() {
		private val digest = java.security.MessageDigest.getInstance("SHA-256")
		private var verified = false

		override fun read(): Int {
			val b = delegate.read()
			if (b < 0) {
				verifyIfNeeded()
			} else {
				digest.update(b.toByte())
			}
			return b
		}

		override fun read(b: ByteArray): Int = read(b, 0, b.size)

		override fun read(b: ByteArray, off: Int, len: Int): Int {
			val n = delegate.read(b, off, len)
			if (n < 0) {
				verifyIfNeeded()
			} else if (n > 0) {
				digest.update(b, off, n)
			}
			return n
		}

		private fun verifyIfNeeded() {
			if (verified) return
			verified = true
			val actual = digest.digest().joinToString("") { "%02x".format(it) }
			if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
				throw DownloadException(stringer.get(R.string.download_error_sha, expectedSha256.take(16), actual.take(16)))
			}
		}

		override fun close() = delegate.close()
	}

	/** 按域名选择专用 client（APKPure / Aurora 需要特定 UA）。 */
	private fun clientFor(url: String): OkHttpClient = when {
		url.contains("apkpure", true) || url.contains("pureapk", true) -> apkPureClient
		url.contains("aurora", true) -> auroraClient
		else -> client
	}

	private fun executeWithRetry(url: String, referer: String = ""): Response {
		var last: IOException? = null
		repeat(MAX_ATTEMPTS) { attempt ->
			try {
				val request = Request.Builder()
					.url(url)
					.apply { if (referer.isNotEmpty()) header("Referer", referer) }
					.build()
				return clientFor(url).newCall(request).execute()
			} catch (io: IOException) {
				last = io
				Log.w(TAG, "第 ${attempt + 1}/$MAX_ATTEMPTS 次下载失败: $url", io)
			}
		}
		throw DownloadException(
			stringer.get(
				R.string.download_error_request_failed,
				last?.message ?: stringer.get(R.string.download_error_unknown_reason),
				url
			),
			last
		)
	}
}