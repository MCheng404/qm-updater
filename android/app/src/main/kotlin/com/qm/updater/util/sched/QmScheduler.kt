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

	/** OkHttp 异步请求使用的 Dispatcher，底层走 light 线程池。 */
	fun newLightDispatcher(): Dispatcher = Dispatcher(lightExecutor)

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