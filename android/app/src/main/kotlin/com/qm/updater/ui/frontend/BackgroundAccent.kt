package com.qm.updater.ui.frontend

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.qm.updater.ui.theme.KeyColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 从当前应用背景推导强调色（强调色来源默认值）。
 *
 * - 动态壁纸：按壁纸风格的代表色取色（不依赖当前强调色，避免自我循环）；
 * - 纯色背景：按背景色相生成饱和度/明度合适的强调色；
 * - 自定义图片：在 IO 线程降采样后计算代表色，失败时回落品牌蓝。
 */
@Composable
fun rememberBackgroundAccent(background: UiBackground, dark: Boolean): Color {
	val context = LocalContext.current
	val style = background.effectiveStyle
	val imageUri = background.imageUri
	var imageColor by remember(imageUri) { mutableStateOf<Color?>(null) }

	LaunchedEffect(style, imageUri) {
		imageColor = if (style == BackgroundStyle.IMAGE && imageUri.isNotBlank()) {
			withContext(Dispatchers.IO) { extractImageAccent(context, imageUri) }
		} else {
			null
		}
	}

	val derived = when (style) {
		BackgroundStyle.SOLID -> accentFromArgb(background.solidColor.toArgb())
		BackgroundStyle.IMAGE -> imageColor ?: KeyColor
		else -> wallpaperKeyColor(background.dynamicStyle)
	}
	return remember(derived, dark) {
		// 深浅主题只微调明度，保持应用背景与强调色属于同一色系。
		adjustForTheme(derived, dark)
	}
}

/** 动态壁纸各风格的代表色（与原硬编码主色一致）。 */
fun wallpaperKeyColor(styleId: Int): Color = when (DynamicWallpaperStyle.normalize(styleId)) {
	DynamicWallpaperStyle.NEBULA -> Color(0xFF8B5CF6)
	DynamicWallpaperStyle.TIDE -> Color(0xFF0EA5E9)
	DynamicWallpaperStyle.SUNSET -> Color(0xFFF97316)
	DynamicWallpaperStyle.BOKEH -> Color(0xFFEC4899)
	else -> Color(0xFF3F8CFF)
}

/** 从 ARGB 背景色提取可用的强调色：中性灰阶回落品牌蓝，过暗/过亮则归一化。 */
fun accentFromArgb(argb: Int): Color {
	val hsv = FloatArray(3)
	AndroidColor.colorToHSV(argb, hsv)
	if (hsv[1] < 0.18f) return KeyColor
	hsv[1] = hsv[1].coerceAtLeast(0.55f)
	hsv[2] = hsv[2].coerceIn(0.62f, 0.88f)
	return Color(AndroidColor.HSVToColor(hsv))
}

private fun adjustForTheme(color: Color, dark: Boolean): Color {
	val hsv = FloatArray(3)
	AndroidColor.colorToHSV(color.toArgb(), hsv)
	hsv[2] = if (dark) hsv[2].coerceIn(0.72f, 0.92f) else hsv[2].coerceIn(0.56f, 0.78f)
	return Color(AndroidColor.HSVToColor(hsv))
}

private fun extractImageAccent(context: Context, uriString: String): Color? = runCatching {
	val uri = Uri.parse(uriString)
	val resolver = context.contentResolver
	// 先只读尺寸，再按 64px 目标降采样，避免直接解码超大原图导致内存峰值。
	val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
	resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
	if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
	var sample = 1
	while (bounds.outWidth / sample > 64 || bounds.outHeight / sample > 64) sample *= 2
	val bitmap = resolver.openInputStream(uri)?.use { stream ->
		BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = sample })
	} ?: return@runCatching null
	try {
		// 缩到 8×8 后取平均色；若整图偏灰，则改取原图里饱和度最高的代表色。
		val small = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
		val pixels = IntArray(small.width * small.height)
		small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
		if (small !== bitmap) small.recycle()
		var r = 0L
		var g = 0L
		var b = 0L
		var count = 0
		var bestPixel = 0
		var bestScore = -1f
		val hsv = FloatArray(3)
		for (pixel in pixels) {
			val a = (pixel ushr 24) and 0xFF
			if (a < 32) continue
			r += (pixel shr 16) and 0xFF
			g += (pixel shr 8) and 0xFF
			b += pixel and 0xFF
			count++
			AndroidColor.colorToHSV(pixel or 0xFF000000.toInt(), hsv)
			val score = hsv[1] * hsv[2]
			if (score > bestScore) {
				bestScore = score
				bestPixel = pixel or 0xFF000000.toInt()
			}
		}
		if (count == 0) return@runCatching null
		val average = AndroidColor.rgb((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
		AndroidColor.colorToHSV(average, hsv)
		accentFromArgb(if (hsv[1] < 0.18f) bestPixel else average)
	} finally {
		bitmap.recycle()
	}
}.getOrNull()