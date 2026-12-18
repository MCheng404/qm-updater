package com.qm.updater.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

/**
 * 主题种子色（HyperOS 品牌蓝）。
 * Miuix 会以它为种子生成整套 token 化的浅色/深色配色。
 */
val KeyColor = Color(0xFF3482FF)

/** 主题偏好：0 = 跟随系统，1 = 深色，2 = 浅色。 */
object ThemePref {
	const val SYSTEM = 0
	const val DARK = 1
	const val LIGHT = 2
	const val MAX = LIGHT

	fun normalize(value: Int): Int = if (value in SYSTEM..MAX) value else SYSTEM
}

/**
 * 强调色来源（原「动态取色」主题已拆成独立设置）。
 *
 * - [APP_BACKGROUND]：从当前应用背景取色（默认；动态壁纸 / 纯色 / 自定义图片）；
 * - [SYSTEM]：从系统壁纸动态取色（Material You，Android 12+）；
 * - [CUSTOM]：使用外观设置中的自定义强调色。
 */
object AccentSource {
	const val APP_BACKGROUND = 0
	const val SYSTEM = 1
	const val CUSTOM = 2
	const val MAX = CUSTOM

	fun normalize(value: Int): Int = value.coerceIn(APP_BACKGROUND, MAX)
}

/** 当前实际生效的强调色（由 [FrontendTheme] 根据强调色来源计算后下发）。 */
val LocalEffectiveAccentColor = compositionLocalOf { KeyColor }

/**
 * 系统动态色（Material You）。
 *
 * 读 `android.R.color.system_accent1_500` —— 这是系统按**壁纸**算出的强调色，
 * Android 12+ 才有。低于 12 或 OEM 资源不可用时返回 null，调用方回落。
 * 把 LocalConfiguration 作为 remember key，系统深浅/壁纸配色变化触发重组时会重新读取。
 */
@Composable
fun systemKeyColorOrNull(): Color? {
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
	val context = LocalContext.current
	val configuration = LocalConfiguration.current
	return remember(context, configuration) {
		runCatching { Color(context.resources.getColor(android.R.color.system_accent1_500, context.theme)) }
			.getOrNull()
	}
}

/** 系统动态色；不可用时回落品牌蓝（兼容旧调用）。 */
@Composable
fun systemKeyColor(): Color = systemKeyColorOrNull() ?: KeyColor

@Composable
fun isDarkTheme(theme: Int): Boolean = when (ThemePref.normalize(theme)) {
	ThemePref.DARK -> true
	ThemePref.LIGHT -> false
	else -> isSystemInDarkTheme()
}

private fun colorSchemeModeOf(theme: Int): ColorSchemeMode = when (ThemePref.normalize(theme)) {
	ThemePref.DARK -> ColorSchemeMode.MonetDark
	ThemePref.LIGHT -> ColorSchemeMode.MonetLight
	else -> ColorSchemeMode.MonetSystem
}

@Composable
fun AppTheme(
	theme: Int,
	accentColor: Color = KeyColor,
	content: @Composable () -> Unit
) {
	val normalizedTheme = ThemePref.normalize(theme)
	val mode = colorSchemeModeOf(normalizedTheme)
	// 强调色已由 FrontendTheme 根据「应用背景 / 系统 / 自定义」来源计算好，
	// 这里只负责用最终种子色构建当前明暗模式的色板。
	val controller = remember(mode, accentColor) {
		ThemeController(
			colorSchemeMode = mode,
			keyColor = accentColor,
			paletteStyle = ThemePaletteStyle.TonalSpot
		)
	}

	// 状态栏 / 导航栏图标明暗跟随主题，窗口底色保持透明由页面背景层负责。
	val view = LocalView.current
	val dark = isDarkTheme(normalizedTheme)
	if (!view.isInEditMode) {
		SideEffect {
			val activity = view.context as? Activity ?: return@SideEffect
			val controllerInsets = WindowCompat.getInsetsController(activity.window, view)
			controllerInsets.isAppearanceLightStatusBars = !dark
			controllerInsets.isAppearanceLightNavigationBars = !dark
			activity.window.setBackgroundDrawableResource(android.R.color.transparent)
		}
	}

	MiuixTheme(controller = controller, content = content)
}