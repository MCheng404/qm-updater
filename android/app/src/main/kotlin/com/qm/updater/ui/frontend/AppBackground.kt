package com.qm.updater.ui.frontend

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

/** 界面背景样式（设置 → 外观 → 界面背景）。 */
object BackgroundStyle {
	const val DEFAULT = 0
	const val SOLID = 1
	const val IMAGE = 2
}

/**
 * 当前生效的自定义背景配置。
 *
 * [style] 为 [BackgroundStyle.IMAGE] 但 [imageUri] 为空（例如图片被删除）时自动回落到默认壁纸，
 * 避免出现一块黑屏。
 */
@Immutable
data class UiBackground(
	val style: Int = BackgroundStyle.DEFAULT,
	val solidColor: Color = Color(0xFF0F172A),
	val imageUri: String = "",
	val dim: Float = 0.30f
) {
	val effectiveStyle: Int
		get() = if (style == BackgroundStyle.IMAGE && imageUri.isBlank()) BackgroundStyle.DEFAULT else style

	/** 是否使用用户自定义背景（纯色 / 图片）。 */
	val isCustom: Boolean get() = effectiveStyle != BackgroundStyle.DEFAULT
}

/** 由 [FrontendTheme] 提供；页面与控件通过它读取当前背景与卡片不透明度。 */
val LocalUiBackground = compositionLocalOf { UiBackground() }

/** 卡片 / 设置面板的不透明度（0.3f..1f）；1f 表示完全沿用各前端原有材质。 */
val LocalCardOpacity = compositionLocalOf { 1f }

/**
 * 自定义背景绘制层：
 *  - 纯色：直接铺一层 [UiBackground.solidColor]；
 *  - 图片：Coil `AsyncImage` 全屏居中裁切 + 可调暗色遮罩（保证前景文字可读）；
 *  - 默认样式不绘制（由各前端的默认皮肤负责）。
 */
@Composable
fun AppBackgroundLayer(modifier: Modifier = Modifier) {
	val bg = LocalUiBackground.current
	when (bg.effectiveStyle) {
		BackgroundStyle.SOLID -> Box(modifier.background(bg.solidColor))

		BackgroundStyle.IMAGE -> Box(modifier) {
			AsyncImage(
				model = bg.imageUri,
				contentDescription = null,
				contentScale = ContentScale.Crop,
				modifier = Modifier.fillMaxSize()
			)
			val dim = bg.dim.coerceIn(0f, 1f)
			if (dim > 0f) {
				Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
			}
		}

		else -> Unit
	}
}

/**
 * Liquid Glass 前端的「可被玻璃采样」背景层：自定义背景时绘制用户背景，
 * 否则绘制默认的极光壁纸（[GlassWallpaper]）。
 */
@Composable
fun AppBackdropLayer(dark: Boolean, pureBlack: Boolean, modifier: Modifier = Modifier) {
	when (LocalUiBackground.current.effectiveStyle) {
		BackgroundStyle.DEFAULT -> GlassWallpaper(dark = dark, pureBlack = pureBlack, modifier = modifier)
		else -> AppBackgroundLayer(modifier.fillMaxSize())
	}
}