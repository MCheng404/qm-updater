package com.qm.updater.util.display

import android.app.Activity
import android.content.Context
import android.view.Display
import android.view.Window
import android.view.WindowManager
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 高刷新率显示模式控制。
 *
 * Android 默认不会强制应用使用屏幕最高刷新率：部分机型 / 系统调度在应用窗口没有声明偏好时
 * 会跟随省电策略停在 60Hz。这里读取 [Display.getSupportedModes] 并设置
 * [WindowManager.LayoutParams.preferredDisplayModeId] / `preferredRefreshRate`，
 * 让应用在支持 90/120/144Hz 的设备上稳定运行在最高档（同时保留分辨率的合理下限）。
 */
object RefreshRateController {

	data class DisplayMode(
		val id: Int,
		val width: Int,
		val height: Int,
		val refreshRate: Float
	) {
		val area: Long get() = width.toLong() * height
	}

	private var activityRef: WeakReference<Activity>? = null

	fun attach(activity: Activity) {
		activityRef = WeakReference(activity)
	}

	fun detach(activity: Activity) {
		if (activityRef?.get() === activity) activityRef = null
	}

	/**
	 * 从可用显示模式中挑选最佳模式：
	 *  - 先排除面积不到最大面积 50% 的低分辨率模式（避免为了 144Hz 掉到 720p）；
	 *  - 在剩余模式中取最高刷新率档位（允许 0.75Hz 浮点误差）；
	 *  - 同刷新率下优先更大分辨率，再优先当前模式，最后按 modeId 稳定排序。
	 */
	fun pickBestMode(modes: List<DisplayMode>, currentModeId: Int? = null): DisplayMode? {
		if (modes.isEmpty()) return null
		val maxArea = modes.maxOf { it.area }
		val viable = if (maxArea > 0L) modes.filter { it.area * 2L >= maxArea } else modes
		val pool = viable.ifEmpty { modes }
		val maxRefresh = pool.maxOf { it.refreshRate }
		val topTier = pool.filter { abs(it.refreshRate - maxRefresh) <= 0.75f }
		return topTier.sortedWith(
			compareByDescending<DisplayMode> { it.area }
				.thenByDescending { it.refreshRate }
				.thenBy { if (it.id == currentModeId) 0 else 1 }
				.thenBy { it.id }
		).first()
	}

	fun apply(window: Window, enabled: Boolean) {
		val display = displayOf(window) ?: return
		val attrs = window.attributes
		if (!enabled) {
			// 0 = 交还给系统默认模式选择
			attrs.preferredDisplayModeId = 0
			attrs.preferredRefreshRate = 0f
			runCatching { window.attributes = attrs }
			return
		}
		val modes = display.supportedModes.map {
			DisplayMode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate)
		}
		val currentId = runCatching { display.mode?.modeId }.getOrNull()
		val best = pickBestMode(modes, currentId) ?: return
		attrs.preferredDisplayModeId = best.id
		attrs.preferredRefreshRate = best.refreshRate
		runCatching { window.attributes = attrs }
	}

	/** 在当前前台 Activity 上立即应用设置（设置页切换高刷新率时无需重启）。 */
	fun applyCurrent(enabled: Boolean) {
		val activity = activityRef?.get() ?: return
		activity.runOnUiThread {
			runCatching { apply(activity.window, enabled) }
		}
	}

	data class RefreshSummary(
		val currentHz: Float,
		val maxHz: Float,
		val supportedHz: List<Float>
	)

	/** 开发者设置中展示的屏幕刷新率摘要。 */
	fun summary(context: Context): RefreshSummary? {
		val display = (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
			?: return null
		val modes = display.supportedModes
		val max = modes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
		val supported = modes
			.map { it.refreshRate }
			.distinctBy { (it * 10f).roundToInt() }
			.sorted()
		return RefreshSummary(display.refreshRate, max, supported)
	}

	fun formatRate(value: Float): String {
		val rounded = value.roundToInt()
		return if (abs(value - rounded) < 0.05f) rounded.toString() else "%.1f".format(value)
	}

	@Suppress("DEPRECATION")
	private fun displayOf(window: Window): Display? =
		(window.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
}