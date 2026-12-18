package com.qm.updater.ui.frontend

import org.junit.Assert.assertEquals
import org.junit.Test

class PredictiveBackPolicyTest {

	@Test
	fun followStyleUsesFrontendDefault() {
		assertEquals(
			PredictiveBackStyle.MIUIX,
			PredictiveBackPolicy.resolveStyle(PredictiveBackStyle.FOLLOW_STYLE.id, UiFrontend.MIUIX.id)
		)
		assertEquals(
			PredictiveBackStyle.RELEASE,
			PredictiveBackPolicy.resolveStyle(PredictiveBackStyle.FOLLOW_STYLE.id, UiFrontend.LIQUID_GLASS.id)
		)
	}

	@Test
	fun explicitStyleOverridesFrontend() {
		assertEquals(
			PredictiveBackStyle.AOSP,
			PredictiveBackPolicy.resolveStyle(PredictiveBackStyle.AOSP.id, UiFrontend.MIUIX.id)
		)
		assertEquals(
			PredictiveBackStyle.MIUIX,
			PredictiveBackPolicy.resolveStyle(PredictiveBackStyle.MIUIX.id, UiFrontend.LIQUID_GLASS.id)
		)
	}

	@Test
	fun followGestureUsesSwipeEdge() {
		val follow = PredictiveBackDirection.FOLLOW_GESTURE.id
		// 从左边缘向右滑 → 页面跟随手指向右退出
		assertEquals(
			BackExitDirection.RIGHT,
			PredictiveBackPolicy.resolveExitDirection(follow, PredictiveBackPolicy.SWIPE_EDGE_LEFT)
		)
		// 从右边缘向左滑 → 页面向左退出
		assertEquals(
			BackExitDirection.LEFT,
			PredictiveBackPolicy.resolveExitDirection(follow, PredictiveBackPolicy.SWIPE_EDGE_RIGHT)
		)
		// 按键/导航栏返回没有边缘信息，沿用默认向右
		assertEquals(
			BackExitDirection.RIGHT,
			PredictiveBackPolicy.resolveExitDirection(follow, PredictiveBackPolicy.SWIPE_EDGE_NONE)
		)
	}

	@Test
	fun forcedDirectionIgnoresGestureEdge() {
		assertEquals(
			BackExitDirection.LEFT,
			PredictiveBackPolicy.resolveExitDirection(
				PredictiveBackDirection.ALWAYS_LEFT.id,
				PredictiveBackPolicy.SWIPE_EDGE_LEFT
			)
		)
		assertEquals(
			BackExitDirection.RIGHT,
			PredictiveBackPolicy.resolveExitDirection(
				PredictiveBackDirection.ALWAYS_RIGHT.id,
				PredictiveBackPolicy.SWIPE_EDGE_RIGHT
			)
		)
	}

	@Test
	fun intensityFactorClampsRange() {
		assertEquals(1f, PredictiveBackPolicy.intensityFactor(100), 0.0001f)
		assertEquals(0.5f, PredictiveBackPolicy.intensityFactor(10), 0.0001f)
		assertEquals(1.5f, PredictiveBackPolicy.intensityFactor(500), 0.0001f)
	}
}