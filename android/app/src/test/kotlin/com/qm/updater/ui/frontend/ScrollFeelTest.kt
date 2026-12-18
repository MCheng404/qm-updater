package com.qm.updater.ui.frontend

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ScrollFeelTest {

	@Test
	fun scrollStyleFallsBackToIos() {
		assertEquals(ScrollStyle.CLASSIC, ScrollStyle.fromId(0))
		assertEquals(ScrollStyle.IOS, ScrollStyle.fromId(1))
		assertEquals(ScrollStyle.CUSTOM, ScrollStyle.fromId(2))
		assertEquals(ScrollStyle.IOS, ScrollStyle.fromId(99))
	}

	@Test
	fun iosConfigIgnoresCustomParameters() {
		val config = ScrollFeel.configFor(ScrollStyle.IOS, 20, 40, 900, 15)
		assertEquals(BounceOverscrollConfig.IosPreset, config)
	}

	@Test
	fun customConfigClampsAndMapsPercentages() {
		val config = ScrollFeel.configFor(ScrollStyle.CUSTOM, 80, 30, 600, 10)
		assertEquals(0.80f, config.resistance, 0.0001f)
		assertEquals(0.30f, config.maxOverscrollFraction, 0.0001f)
		assertEquals(600f, config.springStiffness, 0.0001f)
		assertEquals(0.10f, config.flingBounceFactor, 0.0001f)

		val clampedHigh = ScrollFeel.configFor(ScrollStyle.CUSTOM, 999, 999, 9999, 999)
		assertEquals(AppearanceLimits.SCROLL_RESISTANCE_MAX / 100f, clampedHigh.resistance, 0.0001f)
		assertEquals(AppearanceLimits.SCROLL_MAX_FRACTION_MAX / 100f, clampedHigh.maxOverscrollFraction, 0.0001f)
		assertEquals(AppearanceLimits.SCROLL_STIFFNESS_MAX.toFloat(), clampedHigh.springStiffness, 0.0001f)
		assertEquals(AppearanceLimits.SCROLL_FLING_BOUNCE_MAX / 100f, clampedHigh.flingBounceFactor, 0.0001f)

		val clampedLow = ScrollFeel.configFor(ScrollStyle.CUSTOM, -10, -10, 0, -10)
		assertEquals(AppearanceLimits.SCROLL_RESISTANCE_MIN / 100f, clampedLow.resistance, 0.0001f)
		assertEquals(AppearanceLimits.SCROLL_MAX_FRACTION_MIN / 100f, clampedLow.maxOverscrollFraction, 0.0001f)
		assertEquals(AppearanceLimits.SCROLL_STIFFNESS_MIN.toFloat(), clampedLow.springStiffness, 0.0001f)
		assertEquals(0f, clampedLow.flingBounceFactor, 0.0001f)
	}

	@Test
	fun bounceDeltaAppliesResistanceAndNeverExceedsMax() {
		val first = BounceMath.applyBounceDelta(
			current = 0f,
			delta = 100f,
			viewport = 1000f,
			resistance = 0.56f,
			maxFraction = 0.22f
		)
		assertEquals(56f, first, 0.01f)

		var offset = 0f
		var previousDelta = Float.MAX_VALUE
		repeat(80) {
			val next = BounceMath.applyBounceDelta(offset, 100f, 1000f, 0.56f, 0.22f)
			val applied = next - offset
			assertTrue("越接近边缘增量应越小", applied <= previousDelta + 0.001f)
			previousDelta = applied
			offset = next
		}
		assertTrue(offset <= 220f + 0.001f)
		assertTrue(offset > 150f)

		// 超过边界方向继续拉也不会越过最大回弹幅度
		val clamped = BounceMath.applyBounceDelta(-219f, -100f, 1000f, 0.56f, 0.22f)
		assertTrue(clamped >= -220f && clamped < -219f)
		val zeroViewport = BounceMath.applyBounceDelta(12f, 10f, 0f, 0.56f, 0.22f)
		assertEquals(12f, zeroViewport, 0.001f)
	}

	@Test
	fun springStepConvergesToRest() {
		var position = Offset(180f, -120f)
		var velocity = Offset.Zero
		val dt = 1f / 120f
		repeat(240) {
			val next = BounceMath.springStep(position, velocity, 420f, 0.90f, dt)
			position = next.first
			velocity = next.second
		}
		assertTrue("弹簧应回落到原点：$position", abs(position.x) < 1f && abs(position.y) < 1f)
		assertTrue("速度应衰减：$velocity", abs(velocity.x) < 20f && abs(velocity.y) < 20f)
	}

	@Test
	fun higherStiffnessReboundsFaster() {
		var softPos = 100f
		var softVel = 0f
		var stiffPos = 100f
		var stiffVel = 0f
		val dt = 1f / 120f
		repeat(30) {
			BounceMath.springStep(Offset(softPos, 0f), Offset(softVel, 0f), 180f, 0.9f, dt).let {
				softPos = it.first.x
				softVel = it.second.x
			}
			BounceMath.springStep(Offset(stiffPos, 0f), Offset(stiffVel, 0f), 900f, 0.9f, dt).let {
				stiffPos = it.first.x
				stiffVel = it.second.x
			}
		}
		assertTrue("刚度更高的弹簧应更快回到原点", abs(stiffPos) < abs(softPos))
	}
}