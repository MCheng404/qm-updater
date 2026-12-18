package com.qm.updater.ui.frontend

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.qm.updater.ui.theme.AccentSource
import com.qm.updater.ui.theme.ThemePref
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceConfigTest {

	@Test
	fun `default config matches the original hardcoded appearance`() {
		val config = AppearanceConfig()

		assertEquals(Color(AppearanceLimits.ACCENT_COLOR_DEFAULT), config.accentColor)
		assertEquals(1f, config.fontScale)
		assertEquals(26.dp, config.topBarBlurRadius)
		assertEquals(28.dp, config.dockBlurRadius)
		assertEquals(0.72f, config.blurTintAlpha)
		assertEquals(0.6f, config.blurQuality)
		assertEquals(1f, config.glassCardIntensity)
		assertEquals(1f, config.wallpaperIntensity)
		assertEquals(64.dp, config.wallpaperBlurRadius)
		assertEquals(0.28f, config.appIconCorner)
	}

	@Test
	fun `fromSettings maps percentage and level values`() {
		val config = AppearanceConfig.fromSettings(
			accentColor = 0x80112233.toInt(),
			fontScalePercent = 120,
			topBarBlurRadius = 30,
			dockBlurRadius = 20,
			blurTintPercent = 50,
			blurQualityLevel = AppearanceLimits.BLUR_QUALITY_HIGH,
			glassCardIntensityPercent = 130,
			wallpaperIntensityPercent = 80,
			wallpaperBlurRadius = 40,
			appIconCornerPercent = 40
		)

		// 强调色强制不透明
		assertEquals(Color(0xFF112233.toInt()), config.accentColor)
		assertEquals(1.2f, config.fontScale)
		assertEquals(30.dp, config.topBarBlurRadius)
		assertEquals(20.dp, config.dockBlurRadius)
		assertEquals(0.5f, config.blurTintAlpha)
		assertEquals(1.0f, config.blurQuality)
		assertEquals(1.3f, config.glassCardIntensity)
		assertEquals(0.8f, config.wallpaperIntensity)
		assertEquals(40.dp, config.wallpaperBlurRadius)
		assertEquals(0.4f, config.appIconCorner)
	}

	@Test
	fun `fromSettings clamps out of range values`() {
		val low = AppearanceConfig.fromSettings(
			accentColor = AppearanceLimits.ACCENT_COLOR_DEFAULT,
			fontScalePercent = 10,
			topBarBlurRadius = 0,
			dockBlurRadius = -5,
			blurTintPercent = 0,
			blurQualityLevel = -3,
			glassCardIntensityPercent = 1,
			wallpaperIntensityPercent = -20,
			wallpaperBlurRadius = -10,
			appIconCornerPercent = 0
		)

		assertEquals(0.8f, low.fontScale)
		assertEquals(2.dp, low.topBarBlurRadius)
		assertEquals(2.dp, low.dockBlurRadius)
		assertEquals(0.2f, low.blurTintAlpha)
		assertEquals(0.4f, low.blurQuality)
		assertEquals(0.5f, low.glassCardIntensity)
		assertEquals(0f, low.wallpaperIntensity)
		assertEquals(0.dp, low.wallpaperBlurRadius)
		assertEquals(0.1f, low.appIconCorner)

		val high = AppearanceConfig.fromSettings(
			accentColor = AppearanceLimits.ACCENT_COLOR_DEFAULT,
			fontScalePercent = 500,
			topBarBlurRadius = 200,
			dockBlurRadius = 200,
			blurTintPercent = 500,
			blurQualityLevel = 99,
			glassCardIntensityPercent = 500,
			wallpaperIntensityPercent = 500,
			wallpaperBlurRadius = 500,
			appIconCornerPercent = 500
		)

		assertEquals(1.4f, high.fontScale)
		assertEquals(40.dp, high.topBarBlurRadius)
		assertEquals(40.dp, high.dockBlurRadius)
		assertEquals(1f, high.blurTintAlpha)
		assertEquals(1.0f, high.blurQuality)
		assertEquals(1.5f, high.glassCardIntensity)
		assertEquals(1.5f, high.wallpaperIntensity)
		assertEquals(100.dp, high.wallpaperBlurRadius)
		assertEquals(0.5f, high.appIconCorner)
	}

	@Test
	fun `blur quality levels map to the expected factors`() {
		assertEquals(0.4f, AppearanceLimits.blurQualityFactor(0))
		assertEquals(0.6f, AppearanceLimits.blurQualityFactor(1))
		assertEquals(1.0f, AppearanceLimits.blurQualityFactor(2))
		// 越界档位收敛到边界档
		assertEquals(0.4f, AppearanceLimits.blurQualityFactor(-1))
		assertEquals(1.0f, AppearanceLimits.blurQualityFactor(9))
	}

	@Test
	fun `contrast color keeps white on deep accents and switches to dark on light accents`() {
		// 默认品牌蓝 / 深紫 / 纯黑等中深色背景保留白字
		assertEquals(Color.White, contrastOnColor(Color(0xFF3482FF)))
		assertEquals(Color.White, contrastOnColor(Color(0xFF6750A4)))
		assertEquals(Color.White, contrastOnColor(Color.Black))
		// 琥珀 / 浅绿 / 青 / 白等亮色强调色改用近黑文字
		assertEquals(Color(0xFF111111), contrastOnColor(Color(0xFFFFC107)))
		assertEquals(Color(0xFF111111), contrastOnColor(Color(0xFF8BC34A)))
		assertEquals(Color(0xFF111111), contrastOnColor(Color(0xFF26C6DA)))
		assertEquals(Color(0xFF111111), contrastOnColor(Color.White))
	}

	@Test
	fun `theme and accent source normalize legacy and out of range values`() {
		assertEquals(ThemePref.SYSTEM, ThemePref.normalize(3))
		assertEquals(ThemePref.SYSTEM, ThemePref.normalize(4))
		assertEquals(ThemePref.DARK, ThemePref.normalize(ThemePref.DARK))
		assertEquals(ThemePref.LIGHT, ThemePref.normalize(ThemePref.LIGHT))
		assertEquals(ThemePref.SYSTEM, ThemePref.normalize(-1))
		assertEquals(ThemePref.SYSTEM, ThemePref.normalize(99))
		assertEquals(AccentSource.APP_BACKGROUND, AccentSource.normalize(-1))
		assertEquals(AccentSource.SYSTEM, AccentSource.normalize(1))
		assertEquals(AccentSource.CUSTOM, AccentSource.normalize(2))
		assertEquals(AccentSource.CUSTOM, AccentSource.normalize(9))
	}
}