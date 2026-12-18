package com.qm.updater.download

/**
 * 进度上报节流器：既限制字节增量，也限制时间间隔。
 *
 * 为什么不只按时间节流：4 线程 8 MB/s 的下载，每 100ms 就有几百次 `read()` 回调，
 * 全部转发到通知栏会让 `NotificationManager` 成为瓶颈（release 包里尤其明显）。
 * 只按字节节流又会在慢速网络上「一动不动」，所以两者取「任一满足才发」。
 */
class ProgressThrottle(
	private val minBytesDelta: Long = 256L * 1024,
	private val minIntervalMs: Long = 150L,
) {
	private var lastBytes = 0L
	private var lastTime = 0L
	private var started = false

	fun shouldEmit(bytes: Long, now: Long): Boolean {
		if (!started) {
			started = true
			lastBytes = bytes
			lastTime = now
			return true
		}
		val bigEnough = bytes - lastBytes >= minBytesDelta
		val oldEnough = now - lastTime >= minIntervalMs
		if (bigEnough || oldEnough) {
			lastBytes = bytes
			lastTime = now
			return true
		}
		return false
	}

	fun reset() {
		lastBytes = 0L
		lastTime = 0L
		started = false
	}
}

/**
 * 瞬时速度估算（指数滑动平均）。
 *
 * 直接用「总字节 / 总耗时」会在分段连接陆续启动时给出严重偏低的读数，
 * 所以按采样间隔算瞬时值再做平滑，抖动更小。
 */
class SpeedMeter(
	private val smoothing: Double = 0.35,
	private val clock: () -> Long = System::currentTimeMillis,
) {
	private var lastBytes = 0L
	private var lastTime = 0L
	private var started = false
	private var value = 0.0

	fun sample(bytes: Long): Long {
		val now = clock()
		if (!started) {
			started = true
			lastTime = now
			lastBytes = bytes
			return 0L
		}
		val elapsed = now - lastTime
		if (elapsed < 200L) return value.toLong()
		val delta = bytes - lastBytes
		val instant = delta * 1000.0 / elapsed
		value = if (value == 0.0) instant else value * (1 - smoothing) + instant * smoothing
		lastTime = now
		lastBytes = bytes
		return value.toLong().coerceAtLeast(0L)
	}
}