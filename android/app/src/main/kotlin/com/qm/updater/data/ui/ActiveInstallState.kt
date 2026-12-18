package com.qm.updater.data.ui

import android.net.Uri
import androidx.compose.runtime.Immutable

/** 底栏下载通知栏的显示位置：默认底部（底栏上方），可选顶部（状态栏下方悬浮）。 */
object InstallBannerPosition {
	const val BOTTOM = 0
	const val TOP = 1
	const val MAX = TOP
}

/** 全局下载/安装通知栏当前阶段。 */
enum class InstallBannerPhase {
	DOWNLOADING,
	PAUSED,
	INSTALLING
}

/**
 * 全局下载/安装通知栏展示的状态。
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
	val total: Long = 0L,
	val packageName: String = "",
	val iconUri: Uri = Uri.EMPTY,
	val version: String = "",
	val phase: InstallBannerPhase = InstallBannerPhase.DOWNLOADING
) {
	/** 0f..1f；总大小未知时返回 null。 */
	val fraction: Float?
		get() = total.takeIf { it > 0L }?.let { (progress.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
}