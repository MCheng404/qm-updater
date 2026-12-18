package com.qm.updater.util

import com.qm.updater.R
import com.qm.updater.download.DownloadControl
import com.qm.updater.download.DownloadEngine
import com.qm.updater.download.DownloadError
import com.qm.updater.download.DownloadPausedException
import com.qm.updater.download.DownloadSpec
import com.qm.updater.download.HttpDownloadEngine
import com.qm.updater.download.cloud.CloudDriveException
import com.qm.updater.download.cloud.CloudDriveResolver
import com.qm.updater.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** 下载失败。携带可直接展示给用户的原因。 */
class DownloadException(
	message: String,
	val error: DownloadError? = null,
	cause: Throwable? = null,
) : IOException(message, cause)

/** 边下边装的流。`length` 来自 Content-Length，未知时为 -1。 */
class DownloadStream(
	val stream: InputStream,
	val length: Long
) : Closeable {
	override fun close() = stream.close()
}

/**
 * 下载器（门面）。
 *
 * 这一层现在只做三件事：读偏好、限并发、把引擎的结构化进度重新映射成 UI 需要的
 * `(written, total)` 回调。真正的传输逻辑在 [HttpDownloadEngine]，要点：
 *
 *  - 全程协程 + OkHttp 异步回调桥接，取消会真的断开连接（旧实现 `runBlocking` 桥接
 *    第三方管理器，取消只取消外层的等待，连接仍在后台跑到超时）；
 *  - HTTP Range 分段下载到**每段一个文件**，断点续传按段生效，重试不再整包重下；
 *  - 服务器不支持 Range、文件过小、或用户在设置里关掉多线程时自动回退单流续传；
 *  - 失败原因归一化为 [DownloadError]，文案由 [DownloadMessages] 渲染。
 *
 * 对外 API（[download] / [withDownloadedFile] / [downloadStream]）保持兼容，
 * 调用方无需改动；唯一的变化是 [download] 从阻塞函数变成了 suspend ——
 * 它的所有调用点本来就在协程里，之前只是被迫占着一个线程等待。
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
		private const val MIN_THREADS = 2
		private const val MAX_THREADS = 8

		/** 同时进行的下载文件数上限：超过这个数，分段线程会互相抢带宽反而更慢。 */
		private const val MAX_CONCURRENT_FILES = 2
	}

	private val messages = DownloadMessages(stringer)

	/**
	 * 给下载用的 client 各配一份独立 [Dispatcher]。
	 *
	 * 复用同一个 client 时，分段下载（每段一个 call）会和 Retrofit 的接口请求抢
	 * OkHttp 默认的 `maxRequestsPerHost = 5` 配额：4 段 + 一次版本查询就会把某个
	 * 域名排满，表现为「下载卡住、等接口超时」。`newBuilder()` 保留连接池、
	 * 拦截器（镜像改写 / 代理 / UA）与超时，只换调度器，因此不会影响其它链路。
	 */
	private val downloadClients = ConcurrentHashMap<OkHttpClient, OkHttpClient>()

	private fun downloadClientFor(url: String): OkHttpClient =
		downloadClients.computeIfAbsent(clientFor(url)) { base ->
			base.newBuilder().dispatcher(com.qm.updater.util.sched.QmScheduler.newLightDispatcher()).build()
		}

	private val engine: DownloadEngine = HttpDownloadEngine(
		outputDir = dir,
		partsRoot = File(dir, ".parts"),
		clientFor = ::downloadClientFor,
		describe = messages::describe
	)

	private val gate = Semaphore(MAX_CONCURRENT_FILES)

	/** 国内网盘分享链接解析器：懒加载，避免未使用网盘时初始化额外解析器状态。 */
	private val cloudResolver: CloudDriveResolver by lazy { CloudDriveResolver(client, prefs) }

	/**
	 * 下载到缓存文件；失败抛 [DownloadException]，不会返回空文件。
	 *
	 * @param foreground true = 前台交互式安装，false = 后台 MCP/静默调用（仅用于日志与配额区分）
	 */
	suspend fun download(
		url: String,
		onProgress: ((written: Long, total: Long) -> Unit)? = null,
		referer: String = "",
		expectedSha256: String = "",
		foreground: Boolean = true,
		control: DownloadControl? = null
	): File {
		dir.mkdirs()
		val connections = if (prefs.downloadMultiThread.get()) {
			prefs.downloadThreads.get().coerceIn(MIN_THREADS, MAX_THREADS)
		} else {
			1
		}
		var targetUrl = url
		var targetHeaders: Map<String, String> = emptyMap()
		var targetReferer = referer
		if (cloudResolver.isSupported(url)) {
			onProgress?.invoke(0L, -1L)
			try {
				val target = cloudResolver.resolve(url)
				targetUrl = target.url
				targetHeaders = target.headers
				targetReferer = target.headers["Referer"] ?: referer
				AppLog.log(TAG, "网盘直链解析完成（${target.provider.label}）：${targetUrl.take(120)}")
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (e: CloudDriveException) {
				val error = DownloadError.Unknown(e.message ?: "cloud")
				val message = e.message?.takeIf { it.isNotBlank() } ?: "网盘直链解析失败"
				AppLog.log(TAG, "网盘直链解析失败：$message")
				throw DownloadException(message, error, e)
			} catch (e: Exception) {
				val error = DownloadError.Unknown(e.message ?: e.javaClass.simpleName)
				AppLog.log(TAG, "网盘直链解析异常：${e.message}")
				throw DownloadException(e.message?.takeIf { it.isNotBlank() } ?: "网盘直链解析失败", error, e)
			}
		}
		val spec = DownloadSpec(
			url = targetUrl,
			referer = targetReferer,
			expectedSha256 = expectedSha256.trim(),
			connections = connections,
			foreground = foreground,
			headers = targetHeaders,
			cacheKey = url
		)
		AppLog.log(TAG, "开始下载（${connections} 线程，${if (foreground) "前台" else "后台"}）：$url")
		return try {
			gate.withPermit {
				engine.download(spec, { progress ->
					onProgress?.invoke(progress.bytes, progress.total)
				}, control)
			}.also { file ->
				AppLog.log(TAG, "下载完成 ${file.name}（${file.length()} 字节）")
			}
		} catch (paused: DownloadPausedException) {
			AppLog.log(TAG, "下载已暂停：$url")
			throw paused
		} catch (e: DownloadException) {
			AppLog.log(TAG, "下载失败：${e.message}")
			throw e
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

	/**
	 * 以流的形式下载（边下边装）。失败抛 [DownloadException]。
	 *
	 * 分段下载需要随机写入，天生不适合「边下边读」，所以这条路径保持单流；
	 * 提供 [expectedSha256] 时返回的流会边读边算摘要，读到末尾比对。
	 */
	fun downloadStream(url: String, referer: String = "", expectedSha256: String = ""): DownloadStream {
		val response = executeWithRetry(url, referer)
		if (!response.isSuccessful) {
			val code = response.code
			val message = response.message
			response.close()
			val error = DownloadError.Http(code, message)
			throw DownloadException(messages.describe(error), error)
		}
		val body = response.body
		val raw = body.byteStream()
		val stream = if (expectedSha256.isBlank()) raw else Sha256VerifyingInputStream(raw, expectedSha256, stringer)
		return DownloadStream(stream, body.contentLength())
	}

	/** 读到 EOF 时校验 SHA-256 的输入流。 */
	private class Sha256VerifyingInputStream(
		private val delegate: InputStream,
		private val expectedSha256: String,
		private val stringer: Stringer
	) : InputStream() {
		private val digest = MessageDigest.getInstance("SHA-256")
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
				throw DownloadException(
					stringer.get(R.string.download_error_sha, expectedSha256.take(16), actual.take(16))
				)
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
		repeat(3) { attempt ->
			try {
				val request = Request.Builder()
					.url(url)
					.apply { if (referer.isNotEmpty()) header("Referer", referer) }
					.build()
				return clientFor(url).newCall(request).execute()
			} catch (io: IOException) {
				last = io
				AppLog.log(TAG, "第 ${attempt + 1}/3 次请求失败：$url · ${io.javaClass.simpleName}")
			}
		}
		val error = DownloadError.Network(last?.message ?: "unknown")
		throw DownloadException(messages.describe(error), error, last)
	}
}