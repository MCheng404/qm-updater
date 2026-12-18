package com.qm.updater.download

/** 闭区间字节范围（HTTP Range 语义，`endInclusive` 是最后一个字节的下标）。 */
data class ByteRange(val start: Long, val endInclusive: Long) {

	val length: Long get() = endInclusive - start + 1

	init {
		require(start >= 0) { "start must be >= 0" }
		require(endInclusive >= start) { "endInclusive must be >= start" }
	}

	/** `bytes=start-end` 头值。 */
	val headerValue: String get() = "bytes=$start-$endInclusive"
}

/**
 * 分段规划：纯函数，便于单测覆盖边界。
 *
 * 规则（都是实测踩出来的）：
 *  - 总长未知或 <=0 → 单段（无从切分）；
 *  - 文件小于两倍最小段长 → 单段（切了也是多开一个连接抢同一段带宽，还多三次握手）；
 *  - 段数上限同时受 [connections]、总长/最小段长、[MAX_SEGMENTS] 约束；
 *  - 余数摊到前几段，保证段与段之间首尾相接、无重叠、无空洞。
 */
object SegmentPlanner {

	/** 单段最小字节数（2 MiB）。低于此值并行收益被握手与调度开销吃掉。 */
	const val MIN_SEGMENT_BYTES: Long = 2L * 1024 * 1024

	/** 硬上限，避免用户把线程数调到 8 以上时开出一堆短命连接。 */
	const val MAX_SEGMENTS: Int = 8

	fun plan(
		total: Long,
		connections: Int,
		minSegmentBytes: Long = MIN_SEGMENT_BYTES,
	): List<ByteRange> {
		if (total <= 0L) return emptyList()
		val bySize = (total / minSegmentBytes.coerceAtLeast(1L)).toInt()
		val segments = minOf(connections, bySize, MAX_SEGMENTS)
		if (segments <= 1) return listOf(ByteRange(0L, total - 1L))

		val base = total / segments
		val remainder = total % segments
		val ranges = ArrayList<ByteRange>(segments)
		var cursor = 0L
		for (index in 0 until segments) {
			val size = base + if (index < remainder) 1L else 0L
			if (size <= 0L) continue
			ranges += ByteRange(cursor, cursor + size - 1L)
			cursor += size
		}
		return ranges
	}
}

/**
 * 从 `Content-Range: bytes 0-0/123456` 里取出总长度。取不到返回 -1。
 */
fun parseContentRangeTotal(header: String?): Long {
	if (header.isNullOrBlank()) return -1L
	val slash = header.lastIndexOf('/')
	if (slash < 0 || slash == header.lastIndex) return -1L
	return header.substring(slash + 1).trim().toLongOrNull() ?: -1L
}