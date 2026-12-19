package com.qm.updater.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 下载/安装进度的**进程内**总线。
 *
 * 旧实现每个进度帧都通过 `startForegroundService()` 给前台服务发一个 Intent，问题是：
 *  · 应用退到后台时（下载期间最常见的状态），Android 12+ 会直接拒绝 `startForegroundService()`；
 *  · 服务被系统回收后再被一条进度 Intent 拉起时，服务里的 `startForeground()` 会抛
 *    `ForegroundServiceStartNotAllowedException`，而服务里没有任何兜底 —— **进程直接闪退**；
 *  · 每个进度帧都要走一次 Binder + 主线程消息，下载越快越容易在主线程堆积。
 *
 * 现在进度只写内存里的 [StateFlow]：服务活着就自己订阅刷新通知，服务没起来就什么都不做，
 * 再也不会因为「刷新一次进度」把进程搞崩。
 */
object InstallProgressBus {

	/** 一次进度快照；[total] <= 0 表示总大小未知。 */
	data class Progress(val id: Int, val written: Long, val total: Long)

	private val state = MutableStateFlow<Progress?>(null)

	fun flow(): StateFlow<Progress?> = state.asStateFlow()

	fun update(id: Int, written: Long, total: Long) {
		state.value = Progress(id, written, total)
	}

	/** 任务结束后清掉，避免服务继续用最后一次进度刷通知。 */
	fun clear(id: Int) {
		if (state.value?.id == id) state.value = null
	}
}
