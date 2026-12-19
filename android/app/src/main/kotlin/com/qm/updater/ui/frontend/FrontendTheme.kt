package com.qm.updater.ui.frontend

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import com.qm.updater.ui.theme.AccentSource
import com.qm.updater.ui.theme.AppTheme
import com.qm.updater.ui.theme.LocalEffectiveAccentColor
import com.qm.updater.ui.theme.ThemePref
import com.qm.updater.ui.theme.isDarkTheme
import com.qm.updater.ui.theme.systemKeyColorOrNull
import dev.chrisbanes.haze.hazeSource
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import io.github.neoruaa.glasmio.icons.GlasmioIconResolver
import io.github.neoruaa.glasmio.icons.MaterialGlasmioIconResolver

/**
 * Liquid Glass 前端统一使用 Glasmio 内置的 Material 图标回退，不加载 glasmio-icons 自带的
 * 71 MB 全量 SF Symbols 资源（打包时已剔除 assets/glasmio/sfcompose）。
 * 单独包一层 resolver 而不是直接传 MaterialGlasmioIconResolver：Glasmio 内部以其对象身份
 * 判断是否需要回退，只有传入其它 resolver 才会跳过 SF Symbols 资源加载。
 */
private val MaterialFallbackIconResolver = GlasmioIconResolver { systemName ->
	MaterialGlasmioIconResolver.resolve(systemName)
}

/**
 * 双前端主题入口：同一份 `theme` 偏好同时驱动两套设计系统。
 *
 *  - [UiFrontend.MIUIX]：沿用 Miuix ThemeController（Monet 风格色板）；
 *  - [UiFrontend.LIQUID_GLASS]：GlasmioTheme（iOS 26 液态玻璃色板）+ GlasmioBackdropHost
 *    （采样层 = 液态玻璃壁纸或自定义背景，覆盖层 = 整个应用界面）。
 *
 * [accentSource]：强调色来源。默认从当前应用背景取色；也可跟随系统壁纸或使用自定义强调色。
 * [gpuAcceleration]：设置→外观里的「GPU 加速」开关，向下经 [LocalGpuAcceleration] 分发给各 GPU 效果。
 * [background] / [cardOpacity]：设置→外观里的「界面背景与透明度」。
 */
@Composable
fun FrontendTheme(
	theme: Int,
	frontend: UiFrontend,
	gpuAcceleration: Boolean = true,
	background: UiBackground = UiBackground(),
	cardOpacity: Float = 1f,
	appearance: AppearanceConfig = AppearanceConfig(),
	accentSource: Int = AccentSource.APP_BACKGROUND,
	content: @Composable () -> Unit
) {
	val effective = frontend.effective()
	val opacity = cardOpacity.coerceIn(0.3f, 1f)
	val dark = isDarkTheme(theme)
	// 默认从当前应用背景（动态壁纸 / 纯色 / 图片）推导强调色；系统取色不可用时也回落到背景取色。
	val backgroundAccent = rememberBackgroundAccent(background, dark)
	val effectiveAccent = when (AccentSource.normalize(accentSource)) {
		AccentSource.SYSTEM -> systemKeyColorOrNull() ?: backgroundAccent
		AccentSource.CUSTOM -> appearance.accentColor
		else -> backgroundAccent
	}
	val baseDensity = LocalDensity.current
	val fontScale = appearance.fontScale.coerceIn(0.8f, 1.4f)
	val scaledDensity = remember(baseDensity, fontScale) {
		Density(baseDensity.density, baseDensity.fontScale * fontScale)
	}
	CompositionLocalProvider(
		LocalUiFrontend provides effective,
		LocalGpuAcceleration provides gpuAcceleration,
		LocalUiBackground provides background,
		LocalCardOpacity provides opacity,
		LocalAppearanceConfig provides appearance,
		LocalEffectiveAccentColor provides effectiveAccent,
		LocalDensity provides scaledDensity
	) {
		when (effective) {
			UiFrontend.MIUIX -> MiuixFrontendTheme(theme, effectiveAccent, content)
			UiFrontend.LIQUID_GLASS -> LiquidGlassAppTheme(theme, opacity, appearance, effectiveAccent, content)
		}
	}
}

@Composable
private fun MiuixFrontendTheme(
	theme: Int,
	accentColor: Color,
	content: @Composable () -> Unit
) {
	val dark = isDarkTheme(theme)
	val cardHazeState = rememberContentCardBlurSource()
	AppTheme(theme, accentColor) {
		// 两套前端都由统一背景层铺底；Miuix 的 Scaffold / 顶栏 / 底栏据此使用透明或半透明材质
		Box(Modifier.fillMaxSize()) {
			AppBackgroundLayer(
				dark = dark,
				modifier = Modifier
					.matchParentSize()
					.then(if (cardHazeState != null) Modifier.hazeSource(cardHazeState) else Modifier)
			)
			CompositionLocalProvider(LocalContentCardHaze provides cardHazeState) {
				Box(Modifier.fillMaxSize()) { content() }
			}
		}
	}
}

@Composable
private fun LiquidGlassAppTheme(
	theme: Int,
	cardOpacity: Float,
	appearance: AppearanceConfig,
	accent: Color,
	content: @Composable () -> Unit
) {
	val dark = isDarkTheme(theme)

	val view = LocalView.current
	if (!view.isInEditMode) {
		SideEffect {
			val activity = view.context as? Activity ?: return@SideEffect
			val insets = WindowCompat.getInsetsController(activity.window, view)
			insets.isAppearanceLightStatusBars = !dark
			insets.isAppearanceLightNavigationBars = !dark
			activity.window.setBackgroundDrawableResource(android.R.color.transparent)
		}
	}

	val baseColors = defaultGlassColors(isDark = dark, accent = accent)
	// 卡片 / 面板不透明度：
	//  - container / prominentContainer 用于玻璃面板与按钮；
	//  - elevatedBackground 是 GlasmioCard / GlasmioGroupedList 的卡片填充色，保留适度的玻璃底色 alpha
	//    （浅色 72% / 深色 62%），先乘外观设置里的「玻璃卡片浓度」，再乘用户的不透明度设置。
	val glassCardAlpha = (if (dark) 0.62f else 0.72f) *
		appearance.glassCardIntensity.coerceIn(0.5f, 1.5f)
	val glassColors = baseColors.copy(
		container = baseColors.container.copy(alpha = (baseColors.container.alpha * cardOpacity).coerceIn(0f, 1f)),
		prominentContainer = baseColors.prominentContainer.copy(alpha = (baseColors.prominentContainer.alpha * cardOpacity).coerceIn(0f, 1f)),
		elevatedBackground = baseColors.elevatedBackground.copy(alpha = (glassCardAlpha * cardOpacity).coerceIn(0f, 1f))
	)

	GlasmioTheme(
		isDark = dark,
		colors = glassColors
	) {
		GlasmioIconProvider(resolver = MaterialFallbackIconResolver) {
			GlasmioBackdropHost(
				modifier = Modifier.fillMaxSize(),
				// 兜底层：页面自身已绘动态壁纸，这里只铺轻量同色渐变，避免首帧叠画多份完整壁纸。
				sampledContent = { AppBackdropFillLayer(dark = dark) },
				overlayContent = {
					Box(Modifier.fillMaxSize()) { content() }
				}
			)
		}
	}
}