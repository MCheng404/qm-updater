package com.qm.updater.util

import android.content.Context
import android.os.Build
import com.qm.updater.R
import com.qm.updater.data.github.GitHubArtifactUrl
import com.qm.updater.data.github.GitHubReleaseAsset
import com.qm.updater.download.ApkMirrorChallengeBroker
import com.qm.updater.download.ApkMirrorChallengeException
import com.qm.updater.download.ApkMirrorDirectResolver
import com.qm.updater.download.ApkMirrorResolveException
import com.qm.updater.download.DownloadControl
import com.qm.updater.download.DownloadEngine
import com.qm.updater.download.DownloadError
import com.qm.updater.download.DownloadPausedException
import com.qm.updater.download.DownloadSpec
import com.qm.updater.download.HttpDownloadEngine
import com.qm.updater.download.cloud.CloudDriveException
import com.qm.updater.download.cloud.CloudDriveResolver
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.ApkAbiSelector
import com.qm.updater.util.sched.QmScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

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
	private val stringer: Stringer,
	private val context: Context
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

	/**
	 * 为下载派生独立客户端。
	 *
	 * 关键修复（多线程分段下载不生效）：
	 *  1. **强制 HTTP/1.1**：OkHttp 默认优先 HTTP/2，多个 Range 请求会被多路复用到**同一条 TCP 连接**；
	 *     国内网络/VPN/加速节点往往按单连接限速，8 段加起来速度还是单线程，甚至一条流卡住全部超时。
	 *     HTTP/1.1 下每个并发请求都会建立独立连接，才能真正跑满多线程。
	 *  2. **独立 Dispatcher（maxRequestsPerHost=32）**：默认每主机上限 5，会把 6~8 段请求排队压回 5 段。
	 *  3. **独立线程池**：不再与 QmScheduler.lightExecutor（最多 4 线程）共用，避免 body 阻塞读取饿死
	 *     OkHttp 异步回调，导致实际并发数只有 4。
	 *  4. 关闭 HTTP 缓存并放宽连接池，避免大文件 Range 响应写两份缓存、连接被复用占用。
	 */
	private fun downloadClientFor(url: String): OkHttpClient =
		downloadClients.computeIfAbsent(clientFor(url)) { base ->
			base.newBuilder()
				.protocols(listOf(Protocol.HTTP_1_1))
				.dispatcher(QmScheduler.newDownloadDispatcher())
				.connectionPool(ConnectionPool(32, 30, TimeUnit.SECONDS))
				.cache(null)
				.connectTimeout(10, TimeUnit.SECONDS)
				.readTimeout(30, TimeUnit.SECONDS)
				.writeTimeout(20, TimeUnit.SECONDS)
				.build()
		}

	private val engine: DownloadEngine = HttpDownloadEngine(
		outputDir = dir,
		partsRoot = File(dir, ".parts"),
		clientFor = ::downloadClientFor,
		describe = messages::describe,
		ioDispatcher = QmScheduler.downloadDispatcher
	)

	private val gate = Semaphore(MAX_CONCURRENT_FILES)

	/** 国内网盘分享链接解析器：懒加载，避免未使用网盘时初始化额外解析器状态。 */
	private val cloudResolver: CloudDriveResolver by lazy { CloudDriveResolver(client, prefs) }

	/** APKMirror 下载页直链解析器（复用主客户端，保留代理设置）。 */
	private val apkMirrorResolver: ApkMirrorDirectResolver by lazy { ApkMirrorDirectResolver(client) }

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
		control: DownloadControl? = null,
		preferApkMirrorBundle: Boolean = false
	): File {
		dir.mkdirs()
		val connections = if (prefs.downloadMultiThread.get()) {
			prefs.downloadThreads.get().coerceIn(MIN_THREADS, MAX_THREADS)
		} else {
			1
		}
		// GitHub Actions 产物是一个 ZIP（内含一个或多个 APK），先完整下载再按 ABI 解包出 APK。
		if (GitHubArtifactUrl.isArtifactUrl(url)) {
			AppLog.log(TAG, "GitHub Actions 构建产物下载：$url")
			return downloadGitHubArtifact(url, onProgress, foreground, control, connections)
		}
		var targetUrl = url
		var targetHeaders: Map<String, String> = emptyMap()
		var targetReferer = referer
		var apkMirrorPageUrl: String? = null
		if (ApkMirrorDirectResolver.isDownloadPage(url) && prefs.apkMirrorMode.get() != 2) {
			onProgress?.invoke(0L, -1L)
			try {
				var resolved = tryResolveApkMirror(url, preferApkMirrorBundle)
				if (resolved == null && prefs.apkMirrorMode.get() == 0) {
					// 直链解析撞上 Cloudflare：先打开应用内验证页，通过后带着 cf_clearance 重试解析；
					// 用户取消或验证失败才抛回给上层回退外部浏览器。
					AppLog.log(TAG, "APKMirror 触发 Cloudflare 人机认证，打开应用内验证：$url")
					val clearance = ApkMirrorChallengeBroker.solve(context, url)
						?: throw ApkMirrorChallengeException()
					AppLog.log(TAG, "WebView 验证完成，使用 cf_clearance 重试直链解析")
					resolved = try {
						apkMirrorResolver.resolve(url, clearance, preferApkMirrorBundle)
					} catch (still: ApkMirrorChallengeException) {
						throw still
					} catch (e: ApkMirrorResolveException) {
						throw e
					} catch (e: Exception) {
						throw ApkMirrorResolveException(e.message ?: "APKMirror 直链解析失败", e)
					}
				}
				if (resolved == null) throw ApkMirrorChallengeException()
				targetUrl = resolved.url
				targetHeaders = resolved.headers
				targetReferer = resolved.referer
				apkMirrorPageUrl = url
				AppLog.log(TAG, "APKMirror 直链解析完成${if (preferApkMirrorBundle) "（Bundle）" else ""}：${targetUrl.take(120)}")
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (challenge: ApkMirrorChallengeException) {
				AppLog.log(TAG, "APKMirror 直链解析触发 Cloudflare 人机认证：$url")
				throw challenge
			} catch (e: ApkMirrorResolveException) {
				AppLog.log(TAG, "APKMirror 直链解析失败：${e.message}")
				throw e
			} catch (e: Exception) {
				AppLog.log(TAG, "APKMirror 直链解析异常：${e.message}")
				throw ApkMirrorResolveException(e.message ?: "APKMirror 直链解析失败", e)
			}
		}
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
			val file = gate.withPermit {
				engine.download(spec, { progress ->
					onProgress?.invoke(progress.bytes, progress.total)
				}, control)
			}
			if (apkMirrorPageUrl != null) validateApkMirrorDownload(file)
			file.also {
				AppLog.log(TAG, "下载完成 ${file.name}（${file.length()} 字节）")
			}
		} catch (paused: DownloadPausedException) {
			AppLog.log(TAG, "下载已暂停：$url")
			throw paused
		} catch (e: DownloadException) {
			// 直链下载阶段同样可能撞上 Cloudflare 保护（解析页通过、文件端点被拦截），统一按认证处理。
			if (apkMirrorPageUrl != null && e.error is DownloadError.Http &&
				(e.error.code == 403 || e.error.code == 503 || e.error.code == 429)
			) {
				AppLog.log(TAG, "APKMirror 直链触发保护（HTTP ${e.error.code}），回退浏览器。")
				throw ApkMirrorChallengeException(e)
			}
			AppLog.log(TAG, "下载失败：${e.message}")
			throw e
		}
	}

	/**
	 * APKMirror 直链下载结果校验：APK / APK Bundle（apkm）都是 ZIP，魔数必须是 `PK`。
	 * 若文件端点被 Cloudflare 拦截返回 HTML 或选到了网页而不是安装包，删除文件并报错，
	 * 避免把 HTML 当 APK 交给安装器，也避免缓存被污染。
	 */
	private fun validateApkMirrorDownload(file: File) {
		val head = ByteArray(512)
		val read = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(0)
		val isZip = read >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
		if (isZip) return
		runCatching { file.delete() }
		val preview = if (read > 0) String(head, 0, read, Charsets.UTF_8).lowercase() else ""
		if (preview.contains("just a moment") || preview.contains("challenge-platform") ||
			preview.contains("cf-chl") || preview.contains("enable javascript")
		) {
			AppLog.log(TAG, "APKMirror 文件端点返回 Cloudflare 验证页，按认证失败处理")
			throw ApkMirrorChallengeException()
		}
		throw ApkMirrorResolveException("APKMirror 返回的不是有效的安装包")
	}

	/** 复用之前 WebView 验证留下的 cf_clearance 尝试解析；挑战时返回 null 交由上层决定是否启动验证页。 */
	private suspend fun tryResolveApkMirror(
		pageUrl: String,
		preferBundle: Boolean = false
	): com.qm.updater.download.ApkMirrorResolvedLink? {
		// WebView CookieManager 在主线程访问最稳妥（首次调用还可能触发 WebView 初始化）。
		val cached = withContext(Dispatchers.Main) { ApkMirrorChallengeBroker.cachedClearance(context) }
		return try {
			apkMirrorResolver.resolve(pageUrl, cached, preferBundle)
		} catch (challenge: ApkMirrorChallengeException) {
			null
		}
	}

	/**
	 * 下载 GitHub Actions 产物并解出适用于本机的 APK。
	 *
	 * GitHub artifacts API 对公开仓库的匿名下载可能要求登录或受限流影响，
	 * 因此按 [GitHubArtifactUrl.candidateUrls] 依次尝试 API 直链和 nightly.link 免登录代理；
	 * 压缩包内若有多个 APK，则用 [ApkAbiSelector] 按本机 ABI 选最匹配的一个。
	 */
	private suspend fun downloadGitHubArtifact(
		artifactUrl: String,
		onProgress: ((written: Long, total: Long) -> Unit)?,
		foreground: Boolean,
		control: DownloadControl?,
		connections: Int
	): File {
		val candidates = GitHubArtifactUrl.candidateUrls(artifactUrl)
		var lastError: DownloadException? = null
		for ((index, candidate) in candidates.withIndex()) {
			onProgress?.invoke(0L, -1L)
			val token = prefs.githubToken.get().trim()
			val headers = buildMap {
				put("Accept", "application/octet-stream, application/vnd.github+json;q=0.9, */*;q=0.8")
				if (token.isNotEmpty() && candidate.startsWith("https://api.github.com/", ignoreCase = true)) {
					put("Authorization", "Bearer $token")
					put("X-GitHub-Api-Version", "2022-11-28")
				}
			}
			val spec = DownloadSpec(
				url = candidate,
				connections = connections,
				foreground = foreground,
				headers = headers,
				cacheKey = artifactUrl
			)
			try {
				val archive = gate.withPermit {
					engine.download(spec, { progress ->
						onProgress?.invoke(progress.bytes, progress.total)
					}, control)
				}
				AppLog.log(TAG, "Actions 产物压缩包下载完成（${index + 1}/${candidates.size}）：${archive.name}")
				return extractApkFromArtifact(archive)
			} catch (paused: DownloadPausedException) {
				throw paused
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (e: DownloadException) {
				lastError = e
				AppLog.log(TAG, "Actions 产物地址下载失败（${candidate.substringBefore('#').take(100)}）：${e.message}")
				if (index == candidates.lastIndex) break
			} catch (e: IOException) {
				val wrapped = DownloadException(
					stringer.get(R.string.github_artifact_download_failed),
					DownloadError.Unknown(e.message ?: e.javaClass.simpleName),
					e
				)
				lastError = wrapped
				AppLog.log(TAG, "Actions 产物下载异常（${candidate.substringBefore('#').take(100)}）：${e.message}")
				if (index == candidates.lastIndex) break
			}
		}
		throw lastError ?: DownloadException(
			stringer.get(R.string.github_artifact_download_failed),
			DownloadError.Unknown("artifact download failed")
		)
	}

	/**
	 * 从 Actions 产物 ZIP 中解出 APK 文件到下载目录；若下载到的本身已经是 APK（含 AndroidManifest.xml）
	 * 则直接返回原文件。产物中没有 APK 或压缩包损坏时删除临时文件并抛出可读错误。
	 */
	private fun extractApkFromArtifact(archive: File): File {
		var zip: ZipFile? = null
		var keepArchive = false
		try {
			zip = ZipFile(archive)
			val entries = zip.entries().asSequence().toList()
			val apkEntries = entries.filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) }
			if (apkEntries.isEmpty()) {
				// 上传的是已打包好的 APK 本身（APK 本质也是 ZIP，内部有 AndroidManifest.xml）
				if (entries.any { it.name == "AndroidManifest.xml" }) {
					keepArchive = true
					return archive
				}
				throw DownloadException(
					stringer.get(R.string.github_artifact_no_apk),
					DownloadError.Unknown("no apk in artifact")
				)
			}
			val chosen = if (apkEntries.size == 1) {
				apkEntries.first()
			} else {
				val assets = apkEntries.map { GitHubReleaseAsset(it.size, it.name) }
				val selectedName = ApkAbiSelector.select(assets, Build.SUPPORTED_ABIS.toList())?.browser_download_url
				apkEntries.firstOrNull { it.name == selectedName } ?: apkEntries.maxByOrNull { it.size }!!
			}
			val out = File(dir, "gh-artifact-${UUID.randomUUID().toString().take(8)}.apk")
			try {
				zip.getInputStream(chosen).use { input ->
					out.outputStream().use { output -> input.copyTo(output) }
				}
			} catch (e: IOException) {
				runCatching { out.delete() }
				throw e
			}
			AppLog.log(TAG, "已从 Actions 产物解出 APK：${chosen.name}（${out.length()} 字节）")
			return out
		} catch (e: DownloadException) {
			throw e
		} catch (e: Exception) {
			throw DownloadException(
				stringer.get(R.string.github_artifact_no_apk),
				DownloadError.Unknown(e.message ?: e.javaClass.simpleName),
				e
			)
		} finally {
			runCatching { zip?.close() }
			if (!keepArchive) runCatching { archive.delete() }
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
		preferApkMirrorBundle: Boolean = false,
		block: suspend (File) -> T
	): T {
		val file = download(url, onProgress, referer, expectedSha256, foreground, preferApkMirrorBundle = preferApkMirrorBundle)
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