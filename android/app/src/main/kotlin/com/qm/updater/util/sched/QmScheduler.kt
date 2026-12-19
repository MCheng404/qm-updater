package com.qm.updater.util.sched

import android.os.Build
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import okhttp3.Dispatcher
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 自适应线程调度器。
 *
 * 启动时读取 sysfs 识别 CPU 簇，随后建立两组带亲和性的线程池：
 *  - heavy：下载后的 SHA-256 校验、合并等重计算任务，绑定超大核/大核；
 *  - light / io：网络请求、文件读写、轻量后台任务，绑定中核/小核。
 *
 * 通过 JNI 调用 sched_setaffinity 完成绑定；若设备/ROM 拒绝（返回 false），
 * 自动回退为普通线程池，不影响功能。
 */
object QmScheduler {

	private val affinityWarned = AtomicBoolean(false)

	val topology: CpuTopology by lazy {
		runCatching { detectDeviceTopology() }
			.onFailure { Log.w(TAG, "CPU 拓扑探测失败，使用默认调度", it) }
			.getOrElse { CpuTopology.EMPTY }
	}

	private fun detectDeviceTopology(): CpuTopology {
		val model = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			sanitizeSocValue(Build.SOC_MODEL)
		} else {
			""
		}
		val vendor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			sanitizeSocValue(Build.SOC_MANUFACTURER)
		} else {
			""
		}
		return CpuTopologyDetector.detect(socModel = model, socManufacturer = vendor)
	}

	private fun sanitizeSocValue(value: String?): String =
		value?.trim()?.takeUnless { it.isEmpty() || it.equals("unknown", ignoreCase = true) }.orEmpty()

	private val heavyThreads: Int
		get() = topology.heavyWorkerCount

	private val lightThreads: Int
		get() = topology.lightWorkerCount

	private val heavyExecutor: ExecutorService by lazy {
		Executors.newFixedThreadPool(
			heavyThreads,
			affinityThreadFactory(
				namePrefix = "qm-heavy",
				cores = topology.heavyCores,
				priority = Process.THREAD_PRIORITY_DISPLAY,
				fallbackPriority = Process.THREAD_PRIORITY_FOREGROUND
			)
		)
	}

	private val lightExecutor: ExecutorService by lazy {
		Executors.newFixedThreadPool(
			lightThreads,
			affinityThreadFactory(
				namePrefix = "qm-light",
				cores = topology.lightCores,
				priority = Process.THREAD_PRIORITY_DEFAULT,
				fallbackPriority = Process.THREAD_PRIORITY_DEFAULT
			)
		)
	}

	/** 高消耗任务调度器：绑定超大核 / 大核。 */
	val heavyDispatcher: CoroutineDispatcher by lazy { heavyExecutor.asCoroutineDispatcher() }

	/** 低消耗任务调度器：绑定中核 / 小核（网络、磁盘 IO、轻量后台）。 */
	val ioDispatcher: CoroutineDispatcher by lazy { lightExecutor.asCoroutineDispatcher() }

	/**
	 * 分段下载专用 IO 线程池。
	 *
	 * 分段读取 body 是阻塞 IO，会占住线程直到读完；如果与 OkHttp 的异步回调 / 普通网络请求
	 * 共用只有 4 个线程的 lightExecutor，8 段下载会互相排队，表现就是「多线程不生效」。
	 * 这里单独开 16 个线程（仍绑定轻核簇），保证 2 个文件 × 8 段并发不会被线程数卡住。
	 */
	private val downloadExecutor: ExecutorService by lazy {
		Executors.newFixedThreadPool(
			DOWNLOAD_IO_THREADS,
			affinityThreadFactory(
				namePrefix = "qm-download",
				cores = topology.lightCores,
				priority = Process.THREAD_PRIORITY_DEFAULT,
				fallbackPriority = Process.THREAD_PRIORITY_DEFAULT
			)
		)
	}

	/** OkHttp 异步 Dispatcher 专用下载线程池，与读取 body 的下载线程池隔离，避免互相饿死。 */
	private val downloadHttpExecutor: ExecutorService by lazy {
		Executors.newFixedThreadPool(
			DOWNLOAD_HTTP_THREADS,
			affinityThreadFactory(
				namePrefix = "qm-dl-http",
				cores = topology.lightCores,
				priority = Process.THREAD_PRIORITY_DEFAULT,
				fallbackPriority = Process.THREAD_PRIORITY_DEFAULT
			)
		)
	}

	const val DOWNLOAD_IO_THREADS = 16
	const val DOWNLOAD_HTTP_THREADS = 16

	/** 下载协程使用的线程池：独立于普通 lightExecutor，避免阻塞整条网络链路。 */
	val downloadDispatcher: CoroutineDispatcher by lazy { downloadExecutor.asCoroutineDispatcher() }

	/** OkHttp 异步请求使用的 Dispatcher，底层走 light 线程池。 */
	fun newLightDispatcher(): Dispatcher = Dispatcher(lightExecutor)

	/**
	 * 下载专用 OkHttp Dispatcher。
	 * 默认每主机只允许 5 个并发请求（maxRequestsPerHost=5），8 段下载会被直接压回 5 段；
	 * 这里放宽到 32，保证用户设置的 2~8 线程能真正全部同时在飞。
	 */
	fun newDownloadDispatcher(): Dispatcher = Dispatcher(downloadHttpExecutor).apply {
		maxRequests = 64
		maxRequestsPerHost = 32
	}

	/**
	 * 独立网络池：给 GitHub API / 配额查询 / 主客户端使用。
	 *
	 * lightExecutor 只有最多 4 个线程，启动时应用清单/商店查询/图标加载会长时间占满它；
	 * 之前保存 Token 后查询 `/rate_limit`、或检查 GitHub 更新会被这些请求排队，表现为
	 * 「配置个密钥都要等 8 秒」。这里单独开 8 个网络线程，避免与后台刷新互相阻塞。
	 */
	private val networkHttpExecutor: ExecutorService by lazy {
		Executors.newFixedThreadPool(
			NETWORK_HTTP_THREADS,
			affinityThreadFactory(
				namePrefix = "qm-net",
				cores = topology.lightCores,
				priority = Process.THREAD_PRIORITY_DEFAULT,
				fallbackPriority = Process.THREAD_PRIORITY_DEFAULT
			)
		)
	}

	const val NETWORK_HTTP_THREADS = 8

	fun newNetworkDispatcher(): Dispatcher = Dispatcher(networkHttpExecutor).apply {
		maxRequests = 64
		maxRequestsPerHost = 16
	}

	/** 预加载拓扑信息（App 启动时调用，避免首次下载时才做文件探测）。 */
	fun warmUp() {
		runCatching {
			val info = topology
			Log.i(TAG, "CPU 调度已就绪：${info.summary}")
		}.onFailure { Log.w(TAG, "CPU 调度预热失败", it) }
	}

	private fun affinityThreadFactory(
		namePrefix: String,
		cores: IntArray,
		priority: Int,
		fallbackPriority: Int
	): ThreadFactory {
		val sequence = AtomicInteger(0)
		val coreCopy = cores.copyOf()
		return ThreadFactory { runnable ->
			Thread({
				runCatching { Process.setThreadPriority(priority) }
					.recoverCatching { Process.setThreadPriority(fallbackPriority) }
				if (coreCopy.isNotEmpty()) {
					val bound = SchedulerNative.setAffinity(Process.myTid(), coreCopy)
					if (!bound && affinityWarned.compareAndSet(false, true)) {
						Log.w(TAG, "当前设备拒绝线程亲和性绑定，回退系统默认调度")
					}
				}
				runnable.run()
			}, "$namePrefix-${sequence.incrementAndGet()}").apply {
				isDaemon = true
				uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { thread, error ->
					Log.e(TAG, "线程 ${thread.name} 未捕获异常", error)
				}
			}
		}
	}

	private const val TAG = "QmScheduler"
}