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
	/** 动态壁纸（代码实时绘制，默认）。 */
	const val DEFAULT = 0
	const val SOLID = 1
	const val IMAGE = 2
	const val MAX = IMAGE
}

/**
 * 当前生效的背景配置。
 *
 * [style] 为 [BackgroundStyle.DEFAULT] 时由 [DynamicWallpaper] 绘制代码动态壁纸，
 * 具体风格由 [dynamicStyle]（[DynamicWallpaperStyle]）决定；
 * [style] 为 [BackgroundStyle.IMAGE] 但 [imageUri] 为空（例如图片被删除）时自动回落到动态壁纸，
 * 避免出现一块黑屏。
 */
@Immutable
data class UiBackground(
	val style: Int = BackgroundStyle.DEFAULT,
	val dynamicStyle: Int = DynamicWallpaperStyle.AURORA,
	val solidColor: Color = Color(0xFF0F172A),
	val imageUri: String = "",
	val dim: Float = 0.30f
) {
	val effectiveStyle: Int
		get() = if (style == BackgroundStyle.IMAGE && imageUri.isBlank()) BackgroundStyle.DEFAULT else style

	/** 是否使用用户自定义背景（纯色 / 图片）；动态壁纸属于默认背景。 */
	val isCustom: Boolean get() = effectiveStyle != BackgroundStyle.DEFAULT

	/** 两套前端都由统一背景层铺底（动态壁纸 / 纯色 / 图片）。 */
	val hasBackdrop: Boolean get() = true
}

/** 由 [FrontendTheme] 提供；页面与控件通过它读取当前背景与卡片不透明度。 */
val LocalUiBackground = compositionLocalOf { UiBackground() }

/** 卡片 / 设置面板的不透明度（0.3f..1f）；1f 表示完全沿用各前端原有材质。 */
val LocalCardOpacity = compositionLocalOf { 1f }

/**
 * 统一背景绘制层（双前端通用）：
 *  - 动态壁纸：代码实时绘制当前选中的 5 种风格之一（[DynamicWallpaper]）；
 *  - 纯色：直接铺一层 [UiBackground.solidColor]；
 *  - 图片：Coil `AsyncImage` 全屏居中裁切 + 可调暗色遮罩（保证前景文字可读）。
 */
@Composable
fun AppBackgroundLayer(
	dark: Boolean,
	modifier: Modifier = Modifier
) {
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

		else -> DynamicWallpaper(
			styleId = bg.dynamicStyle,
			dark = dark,
			modifier = modifier
		)
	}
}

/**
 * Liquid Glass 前端的「可被玻璃采样」背景层：与 Miuix 共用同一套背景，
 * 动态壁纸下同样铺 [DynamicWallpaper]。
 */
@Composable
fun AppBackdropLayer(dark: Boolean, modifier: Modifier = Modifier) {
	AppBackgroundLayer(
		dark = dark,
		modifier = modifier.fillMaxSize()
	)
}