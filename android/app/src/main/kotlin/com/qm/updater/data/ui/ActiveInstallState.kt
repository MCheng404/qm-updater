package com.qm.updater.data.ui

import androidx.compose.runtime.Immutable

/**
 * 底栏上方全局安装进度条展示的状态。
 *
 * 由 [com.qm.updater.util.InstallLog] 在安装开始时创建、进度更新时刷新、安装结束/失败/取消时清空；
 * 与具体页面无关，因此切到其它标签页也能继续看到当前正在更新的应用与进度。
 *
 * [total] <= 0 表示总大小未知（显示不定进度条）。
 */
@Immutable
data class ActiveInstallState(
	val id: Int,
	val appName: String,
	val progress: Long = 0L,
	val total: Long = 0L
) {
	/** 0f..1f；总大小未知时返回 null。 */
	val fraction: Float?
		get() = total.takeIf { it > 0L }?.let { (progress.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
}