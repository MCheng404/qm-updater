package com.qm.updater.util.sched

import android.util.Log

/** JNI 桥接：libqmsched 提供 sched_setaffinity 封装。 */
internal object SchedulerNative {
	private val loaded: Boolean = runCatching { System.loadLibrary("qmsched") }
		.onFailure { Log.w("SchedulerNative", "libqmsched 加载失败，将回退默认线程调度", it) }
		.isSuccess

	fun setAffinity(tid: Int, cpus: IntArray): Boolean {
		if (!loaded || cpus.isEmpty()) return false
		return runCatching { nativeSetAffinity(tid, cpus) == 0 }.getOrDefault(false)
	}

	@JvmStatic
	private external fun nativeSetAffinity(tid: Int, cpus: IntArray): Int
}