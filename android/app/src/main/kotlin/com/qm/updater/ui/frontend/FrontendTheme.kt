package com.qm.updater.ui.frontend

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.qm.updater.ui.theme.AppTheme
import com.qm.updater.ui.theme.KeyColor
import com.qm.updater.ui.theme.ThemePref
import com.qm.updater.ui.theme.isDarkTheme
import com.qm.updater.ui.theme.isPureBlackTheme
import com.qm.updater.ui.theme.systemKeyColor
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost

/**
 * 双前端主题入口：同一份 `theme` 偏好同时驱动两套设计系统。
 *
 *  - [UiFrontend.MIUIX]：沿用 Miuix ThemeController（Monet 风格色板）；
 *  - [UiFrontend.LIQUID_GLASS]：GlasmioTheme（iOS 26 液态玻璃色板）+ GlasmioBackdropHost
 *    （采样层 = 液态玻璃壁纸或自定义背景，覆盖层 = 整个应用界面）。
 *
 * [gpuAcceleration]：设置→外观里的「GPU 加速」开关，向下经 [LocalGpuAcceleration] 分发给各 GPU 效果
 * （Haze 模糊底栏、RenderEffect 壁纸柔化）；关闭后全部回落到普通绘制，低版本设备自动忽略。
 *
 * [background] / [cardOpacity]：设置→外观里的「界面背景与透明度」。
 *  - 自定义背景经 [LocalUiBackground] 下发，两套前端各自在内容层之下绘制；
 *  - [cardOpacity] 同时作用于 Miuix Card 与 Liquid Glass 的玻璃容器色（alpha 乘算）。
 */
@Composable
fun FrontendTheme(
	theme: Int,
	frontend: UiFrontend,
	gpuAcceleration: Boolean = true,
	background: UiBackground = UiBackground(),
	cardOpacity: Float = 1f,
	content: @Composable () -> Unit
) {
	val effective = frontend.effective()
	val opacity = cardOpacity.coerceIn(0.3f, 1f)
	CompositionLocalProvider(
		LocalUiFrontend provides effective,
		LocalGpuAcceleration provides gpuAcceleration,
		LocalUiBackground provides background,
		LocalCardOpacity provides opacity
	) {
		when (effective) {
			UiFrontend.MIUIX -> MiuixFrontendTheme(theme, content)
			UiFrontend.LIQUID_GLASS -> LiquidGlassAppTheme(theme, opacity, content)
		}
	}
}

@Composable
private fun MiuixFrontendTheme(theme: Int, content: @Composable () -> Unit) {
	AppTheme(theme) {
		if (LocalUiBackground.current.isCustom) {
			// 自定义背景：铺在 Miuix 内容之下；Scaffold / 顶栏 / 卡片在自定义背景时改为透明或半透明
			Box(Modifier.fillMaxSize()) {
				AppBackgroundLayer(Modifier.matchParentSize())
				Box(Modifier.fillMaxSize()) { content() }
			}
		} else {
			content()
		}
	}
}

@Composable
private fun LiquidGlassAppTheme(theme: Int, cardOpacity: Float, content: @Composable () -> Unit) {
	val dark = isDarkTheme(theme)
	val pureBlack = isPureBlackTheme(theme)
	// 动态取色：取系统壁纸主色做玻璃强调色；其余主题沿用 HyperOS 品牌蓝作种子
	val accent = systemKeyColor().takeIf { theme == ThemePref.DYNAMIC } ?: KeyColor

	val view = LocalView.current
	if (!view.isInEditMode) {
		SideEffect {
			val activity = view.context as? Activity ?: return@SideEffect
			val insets = WindowCompat.getInsetsController(activity.window, view)
			insets.isAppearanceLightStatusBars = !dark
			insets.isAppearanceLightNavigationBars = !dark
			if (pureBlack) activity.window.setBackgroundDrawableResource(android.R.color.black)
		}
	}

	val baseColors = defaultGlassColors(isDark = dark, accent = accent)
	// 卡片 / 面板不透明度：
	//  - container / prominentContainer 用于玻璃面板与按钮；
	//  - elevatedBackground 是 GlasmioCard / GlasmioGroupedList 的卡片填充色，原版为纯不透明，
	//    这里保留适度的玻璃底色 alpha（浅色 72% / 深色 62%），让壁纸色团透出来，再乘用户的不透明度设置。
	val glassCardAlpha = if (dark) 0.62f else 0.72f
	val glassColors = baseColors.copy(
		container = baseColors.container.copy(alpha = baseColors.container.alpha * cardOpacity),
		prominentContainer = baseColors.prominentContainer.copy(alpha = baseColors.prominentContainer.alpha * cardOpacity),
		elevatedBackground = baseColors.elevatedBackground.copy(alpha = glassCardAlpha * cardOpacity)
	)

	GlasmioTheme(
		isDark = dark,
		colors = glassColors
	) {
		GlasmioBackdropHost(
			modifier = Modifier.fillMaxSize(),
			sampledContent = { AppBackdropLayer(dark = dark, pureBlack = pureBlack) },
			overlayContent = {
				Box(Modifier.fillMaxSize()) { content() }
			}
		)
	}
}

/**
 * 液态玻璃壁纸：柔和渐变 + 三团高饱和色斑。
 *
 * 玻璃材质本身只会「折射/模糊身后已有的东西」，如果背景是纯色，再贵的透镜也看不出效果。
 * 这层壁纸就是给 Glasmio 控件与 backdrop 底栏提供可折射的色彩。
 */
@Composable
fun GlassWallpaper(dark: Boolean, pureBlack: Boolean, modifier: Modifier = Modifier) {
	val base = when {
		pureBlack -> listOf(Color(0xFF000000), Color(0xFF05070B), Color(0xFF000000))
		dark -> listOf(Color(0xFF0B1220), Color(0xFF121425), Color(0xFF0E1B1F))
		else -> listOf(Color(0xFFEAF2FF), Color(0xFFF6F0FF), Color(0xFFE9FBF4))
	}
	val alphaScale = if (pureBlack) 0.28f else if (dark) 0.5f else 0.55f
	// GPU 加速：色斑层交给 RenderEffect 做高斯模糊（GPU 离屏层，静态壁纸只渲染一次后缓存），
	// 得到柔和极光色团；关闭开关或 Android 12 以下保持原来的清晰圆斑绘制。
	val gpuBlurEnabled = gpuAccelerationActive(LocalGpuAcceleration.current)
	Box(modifier.fillMaxSize().background(Brush.linearGradient(base))) {
		Canvas(Modifier.fillMaxSize().gpuBlur(64.dp, enabled = gpuBlurEnabled)) {
			val short = minOf(size.width, size.height)
			drawCircle(
				color = Color(0xFF4C8DFF).copy(alpha = alphaScale),
				radius = short * 0.55f,
				center = Offset(size.width * 0.12f, size.height * 0.10f)
			)
			drawCircle(
				color = Color(0xFFFF7AB6).copy(alpha = alphaScale * 0.85f),
				radius = short * 0.48f,
				center = Offset(size.width * 0.92f, size.height * 0.30f)
			)
			drawCircle(
				color = Color(0xFF39D2C0).copy(alpha = alphaScale * 0.8f),
				radius = short * 0.52f,
				center = Offset(size.width * 0.25f, size.height * 0.92f)
			)
			drawCircle(
				color = Color(0xFFFFB65C).copy(alpha = alphaScale * 0.55f),
				radius = short * 0.34f,
				center = Offset(size.width * 0.86f, size.height * 0.78f)
			)
		}
	}
}