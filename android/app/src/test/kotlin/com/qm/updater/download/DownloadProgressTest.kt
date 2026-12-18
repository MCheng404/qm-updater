package com.qm.updater.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProgressTest {

	@Test
	fun `fraction is clamped and unknown total reports zero`() {
		assertEquals(0.5f, DownloadProgress(DownloadPhase.DOWNLOADING, 50L, 100L).fraction, 0.0001f)
		assertEquals(0f, DownloadProgress(DownloadPhase.DOWNLOADING, 50L, -1L).fraction, 0.0001f)
		assertEquals(1f, DownloadProgress(DownloadPhase.DOWNLOADING, 200L, 100L).fraction, 0.0001f)
	}

	@Test
	fun `url key is stable and distinct per url`() {
		val a = DownloadSpec("https://example.com/app.apk").key
		val b = DownloadSpec("https://example.com/app.apk").key
		val c = DownloadSpec("https://example.com/app-2.apk").key
		assertEquals(a, b)
		assertNotEquals(a, c)
		assertEquals(24, a.length)
		assertTrue(a.all { it in '0'..'9' || it in 'a'..'f' })
	}

	@Test
	fun `throttle emits first sample then waits for threshold`() {
		val throttle = ProgressThrottle(minBytesDelta = 1024, minIntervalMs = 1000)
		assertTrue(throttle.shouldEmit(0L, now = 0L))
		assertFalse(throttle.shouldEmit(100L, now = 10L))
		assertTrue("字节增量达标即发送", throttle.shouldEmit(2048L, now = 20L))
		assertFalse(throttle.shouldEmit(2100L, now = 30L))
		assertTrue("时间达标也发送，避免慢速网络进度停滞", throttle.shouldEmit(2200L, now = 1200L))
	}

	@Test
	fun `speed meter smooths samples`() {
		var now = 0L
		val meter = SpeedMeter(clock = { now })
		now = 1000L
		assertEquals(0L, meter.sample(0L))
		now = 2000L
		assertEquals(1_000_000L, meter.sample(1_000_000L))
		now = 3000L
		// 第二秒没有新增字节，EMA 会把速度往下拉，但不会归零
		val speed = meter.sample(1_000_000L)
		assertTrue(speed in 1 until 1_000_000L)
	}
}