package com.qm.updater.ui.frontend

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 外观细节参数的取值范围与默认值。 */
object AppearanceLimits {
	const val ACCENT_COLOR_DEFAULT = 0xFF3482FF.toInt()

	const val FONT_SCALE_MIN = 80
	const val FONT_SCALE_MAX = 140

	const val BLUR_RADIUS_MIN = 2
	const val BLUR_RADIUS_MAX = 40

	const val BLUR_TINT_MIN = 20
	const val BLUR_TINT_MAX = 100

	const val BLUR_QUALITY_LOW = 0
	const val BLUR_QUALITY_BALANCED = 1
	const val BLUR_QUALITY_HIGH = 2
	const val BLUR_QUALITY_MAX = BLUR_QUALITY_HIGH

	const val GLASS_INTENSITY_MIN = 50
	const val GLASS_INTENSITY_MAX = 150

	const val WALLPAPER_INTENSITY_MIN = 0
	const val WALLPAPER_INTENSITY_MAX = 150

	const val WALLPAPER_BLUR_MIN = 0
	const val WALLPAPER_BLUR_MAX = 100

	const val APP_ICON_CORNER_MIN = 10
	const val APP_ICON_CORNER_MAX = 50

	const val PREDICTIVE_INTENSITY_MIN = 50
	const val PREDICTIVE_INTENSITY_MAX = 150

	// 滑动风格（自定义弹性回弹参数）
	const val SCROLL_RESISTANCE_MIN = 20
	const val SCROLL_RESISTANCE_MAX = 90
	const val SCROLL_MAX_FRACTION_MIN = 8
	const val SCROLL_MAX_FRACTION_MAX = 40
	const val SCROLL_STIFFNESS_MIN = 180
	const val SCROLL_STIFFNESS_MAX = 900
	const val SCROLL_FLING_BOUNCE_MIN = 0
	const val SCROLL_FLING_BOUNCE_MAX = 15

	/** Haze 模糊质量档位 → 采样质量系数（原硬编码 0.6f 作为均衡档默认值）。 */
	fun blurQualityFactor(level: Int): Float = when (level.coerceIn(0, BLUR_QUALITY_MAX)) {
		0 -> 0.4f
		1 -> 0.6f
		else -> 1.0f
	}
}

/**
 * 此前散落在各前端组件里的硬编码外观参数，统一通过 [LocalAppearanceConfig] 下发。
 *
 * 默认值逐项与原硬编码保持一致，未修改设置时视觉效果不变。
 */
@Immutable
data class AppearanceConfig(
	val accentColor: Color = Color(AppearanceLimits.ACCENT_COLOR_DEFAULT),
	val fontScale: Float = 1f,
	val topBarBlurRadius: Dp = 26.dp,
	val dockBlurRadius: Dp = 28.dp,
	val blurTintAlpha: Float = 0.72f,
	val blurQuality: Float = 0.6f,
	val glassCardIntensity: Float = 1f,
	val wallpaperIntensity: Float = 1f,
	val wallpaperBlurRadius: Dp = 64.dp,
	val appIconCorner: Float = 0.28f,
	/** 内容卡片是否应用背景磨砂模糊（默认开启）。 */
	val contentCardBlur: Boolean = true
) {
	companion object {
		fun fromSettings(
			accentColor: Int,
			fontScalePercent: Int,
			topBarBlurRadius: Int,
			dockBlurRadius: Int,
			blurTintPercent: Int,
			blurQualityLevel: Int,
			glassCardIntensityPercent: Int,
			wallpaperIntensityPercent: Int,
			wallpaperBlurRadius: Int,
			appIconCornerPercent: Int,
			contentCardBlur: Boolean = true
		): AppearanceConfig = AppearanceConfig(
			// 强调色强制不透明，避免误输入带 alpha 的色值让主题色透底
			accentColor = Color(accentColor or 0xFF000000.toInt()),
			fontScale = fontScalePercent.coerceIn(
				AppearanceLimits.FONT_SCALE_MIN,
				AppearanceLimits.FONT_SCALE_MAX
			) / 100f,
			topBarBlurRadius = topBarBlurRadius.coerceIn(
				AppearanceLimits.BLUR_RADIUS_MIN,
				AppearanceLimits.BLUR_RADIUS_MAX
			).dp,
			dockBlurRadius = dockBlurRadius.coerceIn(
				AppearanceLimits.BLUR_RADIUS_MIN,
				AppearanceLimits.BLUR_RADIUS_MAX
			).dp,
			blurTintAlpha = blurTintPercent.coerceIn(
				AppearanceLimits.BLUR_TINT_MIN,
				AppearanceLimits.BLUR_TINT_MAX
			) / 100f,
			blurQuality = AppearanceLimits.blurQualityFactor(blurQualityLevel),
			glassCardIntensity = glassCardIntensityPercent.coerceIn(
				AppearanceLimits.GLASS_INTENSITY_MIN,
				AppearanceLimits.GLASS_INTENSITY_MAX
			) / 100f,
			wallpaperIntensity = wallpaperIntensityPercent.coerceIn(
				AppearanceLimits.WALLPAPER_INTENSITY_MIN,
				AppearanceLimits.WALLPAPER_INTENSITY_MAX
			) / 100f,
			wallpaperBlurRadius = wallpaperBlurRadius.coerceIn(
				AppearanceLimits.WALLPAPER_BLUR_MIN,
				AppearanceLimits.WALLPAPER_BLUR_MAX
			).dp,
			appIconCorner = appIconCornerPercent.coerceIn(
				AppearanceLimits.APP_ICON_CORNER_MIN,
				AppearanceLimits.APP_ICON_CORNER_MAX
			) / 100f,
			contentCardBlur = contentCardBlur
		)
	}
}

val LocalAppearanceConfig = compositionLocalOf<AppearanceConfig> { AppearanceConfig() }