package com.qm.updater.download

/**
 * 一次下载的暂停开关。
 *
 * 为什么不用协程取消来做暂停：取消（[kotlinx.coroutines.CancellationException]）在引擎里的语义是
 * 「这次下载作废」——会清掉 `.parts` 半成品目录；而暂停必须保留已经下好的分段文件，
 * 用户点「继续」时才能从断点续传。因此暂停走一个独立的异常信号 [DownloadPausedException]，
 * 由引擎在读写循环里轮询本对象的状态抛出来，半成品原样保留。
 *
 * 线程模型：UI 线程调用 [pause] / [resume]，IO 线程读取 [isPaused]，因此字段用 @Volatile。
 */
class DownloadControl {

	@Volatile
	var isPaused: Boolean = false
		private set

	fun pause() {
		isPaused = true
	}

	fun resume() {
		isPaused = false
	}

	/** 在下载循环里调用：已请求暂停就抛出信号，让引擎自然退出（不清理半成品）。 */
	fun checkpoint() {
		if (isPaused) throw DownloadPausedException()
	}
}

/** 用户主动暂停。与失败、取消都不同：不是错误，半成品保留，重新发起下载即可续传。 */
class DownloadPausedException : Exception("download paused")