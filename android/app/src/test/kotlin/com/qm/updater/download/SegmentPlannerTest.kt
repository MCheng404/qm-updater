package com.qm.updater.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分段规划的边界：段必须首尾相接、无重叠、总长守恒。 */
class SegmentPlannerTest {

	@Test
	fun `unknown or empty total yields no ranges`() {
		assertTrue(SegmentPlanner.plan(0L, 4).isEmpty())
		assertTrue(SegmentPlanner.plan(-1L, 4).isEmpty())
	}

	@Test
	fun `single connection stays single range`() {
		val ranges = SegmentPlanner.plan(100L * 1024 * 1024, 1)
		assertEquals(1, ranges.size)
		assertEquals(ByteRange(0L, 100L * 1024 * 1024 - 1), ranges.single())
	}

	@Test
	fun `small files are not split`() {
		// 3 MiB 在 2 MiB 最小段长下最多只能切 1 段（两段会有 1 段不足 2 MiB）
		val ranges = SegmentPlanner.plan(3L * 1024 * 1024, 4)
		assertEquals(1, ranges.size)
	}

	@Test
	fun `ranges are contiguous and cover the whole file`() {
		val total = 97L * 1024 * 1024 + 123L
		val ranges = SegmentPlanner.plan(total, 4)
		assertEquals(4, ranges.size)
		assertEquals(0L, ranges.first().start)
		assertEquals(total - 1L, ranges.last().endInclusive)
		ranges.zipWithNext().forEach { (a, b) ->
			assertEquals("段之间不应有空洞或重叠", a.endInclusive + 1L, b.start)
		}
		assertEquals(total, ranges.sumOf { it.length })
	}

	@Test
	fun `connection count is capped by size and hard limit`() {
		val total = 40L * 1024 * 1024
		assertEquals(4, SegmentPlanner.plan(total, 4).size)
		assertEquals(8, SegmentPlanner.plan(total, 32).size)
	}

	@Test
	fun `content range total is parsed`() {
		assertEquals(123456L, parseContentRangeTotal("bytes 0-0/123456"))
		assertEquals(-1L, parseContentRangeTotal("bytes 0-0/*"))
		assertEquals(-1L, parseContentRangeTotal(null))
		assertEquals(-1L, parseContentRangeTotal(""))
	}

	@Test
	fun `range header value matches http syntax`() {
		assertEquals("bytes=1024-2047", ByteRange(1024L, 2047L).headerValue)
		assertEquals(1024L, ByteRange(1024L, 2047L).length)
	}
}