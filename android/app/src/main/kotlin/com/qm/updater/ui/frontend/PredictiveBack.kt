package com.qm.updater.ui.frontend

/**
 * 应用内页面预测性返回（predictive back）动画风格。
 *
 * 默认 [FOLLOW_STYLE]：Miuix 前端使用 [MIUIX]，Liquid Glass 前端使用 [RELEASE]。
 */
enum class PredictiveBackStyle(val id: Int) {
	FOLLOW_STYLE(0),
	AOSP(1),
	MIUIX(2),
	RELEASE(3);

	companion object {
		fun fromId(id: Int): PredictiveBackStyle = entries.firstOrNull { it.id == id } ?: FOLLOW_STYLE
	}
}

/** 页面退出动画的方向偏好。 */
enum class PredictiveBackDirection(val id: Int) {
	FOLLOW_GESTURE(0),
	ALWAYS_LEFT(1),
	ALWAYS_RIGHT(2);

	companion object {
		fun fromId(id: Int): PredictiveBackDirection = entries.firstOrNull { it.id == id } ?: FOLLOW_GESTURE
	}
}

/** 页面退场方向：向左滑出 / 向右滑出。 */
enum class BackExitDirection { LEFT, RIGHT }

object PredictiveBackPolicy {
	const val SWIPE_EDGE_LEFT = 0
	const val SWIPE_EDGE_RIGHT = 1
	const val SWIPE_EDGE_NONE = 2

	/** 将设置项解析为实际动画风格（跟随风格根据当前前端决定）。 */
	fun resolveStyle(styleId: Int, frontendId: Int): PredictiveBackStyle {
		val requested = PredictiveBackStyle.fromId(styleId)
		if (requested != PredictiveBackStyle.FOLLOW_STYLE) return requested
		return if (frontendId == UiFrontend.LIQUID_GLASS.id) {
			PredictiveBackStyle.RELEASE
		} else {
			PredictiveBackStyle.MIUIX
		}
	}

	/**
	 * 将方向偏好与手势边缘解析为页面退场方向。
	 *
	 * 跟随手势时页面跟着手指移动：从左边缘向右滑 → 页面向右退出；
	 * 从右边缘向左滑 → 页面向左退出。没有手势边缘信息（按键/导航栏返回）时沿用向右退出。
	 */
	fun resolveExitDirection(directionId: Int, swipeEdge: Int): BackExitDirection =
		when (PredictiveBackDirection.fromId(directionId)) {
			PredictiveBackDirection.ALWAYS_LEFT -> BackExitDirection.LEFT
			PredictiveBackDirection.ALWAYS_RIGHT -> BackExitDirection.RIGHT
			PredictiveBackDirection.FOLLOW_GESTURE -> when (swipeEdge) {
				SWIPE_EDGE_LEFT -> BackExitDirection.RIGHT
				SWIPE_EDGE_RIGHT -> BackExitDirection.LEFT
				else -> BackExitDirection.RIGHT
			}
		}

	/** 动画强度百分比 (50..150) → 系数 (0.5..1.5)。 */
	fun intensityFactor(percent: Int): Float =
		percent.coerceIn(
			AppearanceLimits.PREDICTIVE_INTENSITY_MIN,
			AppearanceLimits.PREDICTIVE_INTENSITY_MAX
		) / 100f
}