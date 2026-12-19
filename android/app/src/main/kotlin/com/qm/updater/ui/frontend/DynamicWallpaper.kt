package com.qm.updater.ui.frontend

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.qm.updater.ui.theme.LocalEffectiveAccentColor
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** 代码绘制的动态壁纸风格（设置 → 外观 → 界面背景）。 */
object DynamicWallpaperStyle {
	/** 极光流云：多团极光色斑缓慢漂移（默认）。 */
	const val AURORA = 0

	/** 星云漫游：星云与闪烁星点。 */
	const val NEBULA = 1

	/** 潮汐波纹：多层正弦波带缓慢起伏。 */
	const val TIDE = 2

	/** 暮色流霞：渐变暮色、缓慢移动的日晕与山峦剪影。 */
	const val SUNSET = 3

	/** 浮光掠影：上浮消散的柔和光斑与光环。 */
	const val BOKEH = 4

	const val COUNT = 5

	fun normalize(value: Int): Int = value.coerceIn(0, COUNT - 1)
}

private const val TAU = 6.2831855f

/**
 * 壁纸的基础渐变色（不包含光斑/星点等前景元素）。
 *
 * 用于页面下方兜底层：Liquid Glass / 页面切换等场景需要一层与动态壁纸同色系的不透明底色，
 * 但不需要再完整绘制一份多径向渐变壁纸（首帧三份叠加会显著拖慢冷启动）。
 */
internal fun wallpaperBaseGradient(styleId: Int, dark: Boolean, accent: Color): List<Color> =
	when (DynamicWallpaperStyle.normalize(styleId)) {
		DynamicWallpaperStyle.NEBULA -> listOf(
			if (dark) Color(0xFF070A16) else Color(0xFFF1F3FF),
			if (dark) Color(0xFF0E1630) else Color(0xFFEAF2FF),
			if (dark) Color(0xFF15102B) else Color(0xFFFFF4FB)
		)
		DynamicWallpaperStyle.TIDE -> listOf(
			if (dark) Color(0xFF061B2E) else Color(0xFFE8F7FF),
			if (dark) Color(0xFF0A2A3F) else Color(0xFFD8F1FB),
			if (dark) Color(0xFF0B1626) else Color(0xFFF0FBFF)
		)
		DynamicWallpaperStyle.SUNSET -> listOf(
			if (dark) Color(0xFF13102E) else Color(0xFFBFD8FF),
			if (dark) lerp(Color(0xFF4B1D52), accent, 0.16f) else Color(0xFFFDE5D5),
			if (dark) Color(0xFFB85C4E) else Color(0xFFFFD1B0)
		)
		DynamicWallpaperStyle.BOKEH -> listOf(
			if (dark) Color(0xFF07101E) else Color(0xFFF3F8FF),
			if (dark) Color(0xFF0E1B2C) else Color(0xFFECF1FF),
			if (dark) Color(0xFF141226) else Color(0xFFFDF1F7)
		)
		else -> listOf(
			if (dark) Color(0xFF070B18) else Color(0xFFEEF5FF),
			if (dark) Color(0xFF0D1A33) else Color(0xFFF7F2FF),
			if (dark) Color(0xFF130F2A) else Color(0xFFE7FAF5)
		)
	}

/**
 * 动态壁纸更新间隔（纳秒，约 22fps）。
 *
 * 壁纸本身是 22~32 秒的超慢速循环，30fps 在 Liquid Glass 下每帧都会触发
 * 整页采样层录制 + 顶栏/底栏模糊重算，开销仍然偏大；降到 22fps 视觉几乎无差别，
 * 但能把持续重绘与滚动/加载争抢的帧预算降下来。
 */
private const val WALLPAPER_FRAME_INTERVAL_NS = 45_000_000L

/**
 * 冷启动后的壁纸静默窗口：应用刚打开时先让首帧、首次组合与安装列表刷新完成，
 * 壁纸动效延后约 1.4s 再启动，避免从第一帧起就持续触发整页录制 + 顶栏模糊。
 * 首次进入动画壁纸时才初始化，之后切页/切主题不会再延迟。
 */
private val wallpaperAnimationGateUntil: Long by lazy { SystemClock.elapsedRealtime() + 1400L }

private data class StarSeed(
	val x: Float,
	val y: Float,
	val radiusDp: Float,
	val phase: Float,
	val speed: Float,
	val alpha: Float
)

private data class BokehSeed(
	val x: Float,
	val speed: Float,
	val phase: Float,
	val radius: Float,
	val alpha: Float,
	val colorIndex: Int,
	val ring: Boolean
)

/**
 * 纯代码绘制的动态壁纸。
 *
 * - 不依赖任何位图/视频素材，只通过 Canvas + 径向/线性渐变实时绘制，包体零增量；
 * - 动画值在 Canvas 的绘制阶段读取（而不是在组合阶段解包），每帧只触发重绘、不触发重组；
 * - 遵循外观设置：壁纸色彩强度控制透明度，柔化半径控制光斑渐变扩散程度（不挂逐帧 RenderEffect，
 *   避免高模糊半径下每帧离屏高斯模糊带来的 GPU 开销）；
 * - 同时适配浅色/深色主题与当前强调色（从应用背景取色时使用该壁纸的代表色）。
 */
@Composable
fun DynamicWallpaper(
	styleId: Int,
	dark: Boolean,
	modifier: Modifier = Modifier,
	animated: Boolean = true,
	previewPhase: Float = 0.18f
) {
	val appearance = LocalAppearanceConfig.current
	val accent = LocalEffectiveAccentColor.current
	val intensity = appearance.wallpaperIntensity.coerceIn(0f, 1.5f)
	val style = DynamicWallpaperStyle.normalize(styleId)
	if (intensity <= 0.001f) {
		Box(
			modifier
				.fillMaxSize()
				.background(if (dark) Color(0xFF0B1020) else Color(0xFFF3F6FC))
		)
		return
	}
	val softness = 0.62f + (appearance.wallpaperBlurRadius.coerceIn(0.dp, 100.dp).value / 100f) * 0.85f
	val durationMs = when (style) {
		DynamicWallpaperStyle.NEBULA -> 30000
		DynamicWallpaperStyle.TIDE -> 22000
		DynamicWallpaperStyle.SUNSET -> 32000
		DynamicWallpaperStyle.BOKEH -> 24000
		else -> 26000
	}
	// 动态壁纸本身是 22~32 秒的慢速循环，没必要跟随 60/120Hz 每帧重绘：
	// 按约 30fps 量化更新 phase，减少背景 Canvas、玻璃采样层和顶栏模糊的整帧重算
	// （120Hz 设备上降为 1/4 帧量，显著降低冷启动与持续滚动时的 GPU/CPU 争抢）。
	val phase: State<Float>? = if (animated) {
		produceState<Float>(initialValue = 0f, key1 = style, key2 = durationMs) {
			val gateUntil = wallpaperAnimationGateUntil
			val remaining = gateUntil - SystemClock.elapsedRealtime()
			if (remaining > 0L) delay(remaining)
			val durationNanos = durationMs * 1_000_000L
			val startNanos = withFrameNanos { it }
			var lastUpdateNanos = startNanos
			while (true) {
				withFrameNanos { now ->
					if (now - lastUpdateNanos >= WALLPAPER_FRAME_INTERVAL_NS) {
						lastUpdateNanos = now
						value = ((now - startNanos) % durationNanos).toFloat() / durationNanos.toFloat()
					}
				}
			}
		}
	} else {
		null
	}
	val stars = remember {
		val random = Random(20261218)
		List(38) {
			StarSeed(
				x = random.nextFloat(),
				y = random.nextFloat() * 0.82f,
				radiusDp = 0.55f + random.nextFloat() * 1.55f,
				phase = random.nextFloat(),
				speed = 0.45f + random.nextFloat() * 1.25f,
				alpha = 0.35f + random.nextFloat() * 0.65f
			)
		}
	}
	val bokehSeeds = remember {
		val random = Random(9527)
		List(13) {
			BokehSeed(
				x = 0.06f + random.nextFloat() * 0.88f,
				speed = 0.55f + random.nextFloat() * 0.85f,
				phase = random.nextFloat(),
				radius = 0.035f + random.nextFloat() * 0.095f,
				alpha = 0.22f + random.nextFloat() * 0.38f,
				colorIndex = random.nextInt(5),
				ring = random.nextFloat() < 0.32f
			)
		}
	}

	Canvas(modifier.fillMaxSize()) {
		val p = phase?.value ?: previewPhase
		when (style) {
			DynamicWallpaperStyle.NEBULA -> drawNebula(p, dark, accent, intensity, softness, stars)
			DynamicWallpaperStyle.TIDE -> drawTide(p, dark, accent, intensity, softness)
			DynamicWallpaperStyle.SUNSET -> drawSunset(p, dark, accent, intensity, softness)
			DynamicWallpaperStyle.BOKEH -> drawBokeh(p, dark, accent, intensity, softness, bokehSeeds)
			else -> drawAurora(p, dark, accent, intensity, softness)
		}
	}
}

// ---------------------------------------------------------------- 风格 0：极光流云

private fun DrawScope.drawAurora(
	p: Float,
	dark: Boolean,
	accent: Color,
	intensity: Float,
	softness: Float
) {
	val w = size.width
	val h = size.height
	val minDim = minOf(w, h)
	drawRect(
		Brush.verticalGradient(
			listOf(
				if (dark) Color(0xFF070B18) else Color(0xFFEEF5FF),
				if (dark) Color(0xFF0D1A33) else Color(0xFFF7F2FF),
				if (dark) Color(0xFF130F2A) else Color(0xFFE7FAF5)
			)
		)
	)
	val a = p * TAU
	val primary = lerp(Color(0xFF4C8DFF), accent, 0.62f)
	val pink = Color(0xFFFF7AB6)
	val teal = Color(0xFF39D2C0)
	val amber = Color(0xFFFFB65C)
	val baseAlpha = if (dark) 0.58f else 0.44f
	val radius = minDim * 0.72f * softness

	drawGlow(
		center = Offset(w * (0.16f + 0.06f * sin(a)), h * (0.22f + 0.05f * cos(a * 0.8f))),
		radius = radius,
		color = primary,
		alpha = baseAlpha * intensity
	)
	drawGlow(
		center = Offset(w * (0.84f - 0.06f * cos(a)), h * (0.28f + 0.05f * sin(a * 0.9f + 1f))),
		radius = radius * 0.9f,
		color = teal,
		alpha = baseAlpha * 0.85f * intensity
	)
	drawGlow(
		center = Offset(w * (0.52f + 0.10f * sin(a + 2.2f)), h * (0.78f + 0.05f * cos(a * 0.7f))),
		radius = radius * 0.95f,
		color = pink,
		alpha = baseAlpha * 0.78f * intensity
	)
	drawGlow(
		center = Offset(w * (0.15f + 0.08f * cos(a * 0.8f + 0.7f)), h * (0.88f + 0.04f * sin(a))),
		radius = radius * 0.8f,
		color = amber,
		alpha = baseAlpha * 0.62f * intensity
	)
	// 极光帘幕：横向缓慢移动的柔和亮带，增加层次感
	val ribbonX = w * (0.5f + 0.12f * sin(a * 0.6f))
	drawGlow(
		center = Offset(ribbonX, h * 0.42f),
		radius = minDim * 0.5f * softness,
		color = lerp(teal, accent, 0.3f),
		alpha = 0.16f * intensity
	)
}

// ---------------------------------------------------------------- 风格 1：星云漫游

private fun DrawScope.drawNebula(
	p: Float,
	dark: Boolean,
	accent: Color,
	intensity: Float,
	softness: Float,
	stars: List<StarSeed>
) {
	val w = size.width
	val h = size.height
	val minDim = minOf(w, h)
	drawRect(
		Brush.linearGradient(
			colors = listOf(
				if (dark) Color(0xFF050816) else Color(0xFFEDF2FF),
				if (dark) Color(0xFF0B1026) else Color(0xFFF5EEFF),
				if (dark) Color(0xFF130A24) else Color(0xFFEAF7FF)
			),
			start = Offset(0f, 0f),
			end = Offset(w, h)
		)
	)
	val a = p * TAU
	val violet = lerp(Color(0xFF8B5CF6), accent, 0.35f)
	val cyan = Color(0xFF22D3EE)
	val rose = Color(0xFFE879F9)
	val baseAlpha = if (dark) 0.56f else 0.40f
	val radius = minDim * 0.66f * softness

	drawGlow(
		center = Offset(w * (0.26f + 0.08f * cos(a)), h * (0.30f + 0.06f * sin(a))),
		radius = radius,
		color = violet,
		alpha = baseAlpha * intensity
	)
	drawGlow(
		center = Offset(w * (0.78f + 0.07f * sin(a * 0.9f + 1.5f)), h * (0.24f + 0.06f * cos(a * 0.8f))),
		radius = radius * 0.85f,
		color = cyan,
		alpha = baseAlpha * 0.82f * intensity
	)
	drawGlow(
		center = Offset(w * (0.52f + 0.10f * cos(a + 2.1f)), h * (0.74f + 0.05f * sin(a * 0.7f + 0.8f))),
		radius = radius * 0.92f,
		color = rose,
		alpha = baseAlpha * 0.72f * intensity
	)

	val starColor = if (dark) Color.White else lerp(Color(0xFF1E293B), accent, 0.35f)
	val starScale = if (dark) 0.86f else 0.42f
	for (star in stars) {
		val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin((p * star.speed + star.phase) * TAU))
		drawCircle(
			color = starColor.copy(
				alpha = (star.alpha * twinkle).coerceIn(0f, 1f) * starScale * minOf(intensity, 1f)
			),
			radius = star.radiusDp * density,
			center = Offset(w * star.x, h * star.y)
		)
	}
}

// ---------------------------------------------------------------- 风格 2：潮汐波纹

private data class TideLayer(
	val baseYFraction: Float,
	val ampFraction: Float,
	val frequency: Float,
	val speed: Float,
	val phase: Float,
	val color: Color,
	val darkAlpha: Float,
	val lightAlpha: Float
)

private fun DrawScope.drawTide(
	p: Float,
	dark: Boolean,
	accent: Color,
	intensity: Float,
	softness: Float
) {
	val w = size.width
	val h = size.height
	val minDim = minOf(w, h)
	drawRect(
		Brush.verticalGradient(
			listOf(
				if (dark) Color(0xFF061B2E) else Color(0xFFE8F7FF),
				if (dark) Color(0xFF0A2A3F) else Color(0xFFD8F1FB),
				if (dark) Color(0xFF0B1626) else Color(0xFFF0FBFF)
			)
		)
	)
	val a = p * TAU
	// 海面月光/光晕
	drawGlow(
		center = Offset(w * (0.72f + 0.03f * sin(a)), h * 0.22f),
		radius = minDim * 0.52f * softness,
		color = lerp(Color(0xFF7DD3FC), accent, 0.42f),
		alpha = (if (dark) 0.34f else 0.36f) * intensity
	)

	val layers = listOf(
		TideLayer(0.56f, 0.045f, 1.45f, 1.00f, 0.0f, lerp(Color(0xFF3B82F6), accent, 0.55f), 0.42f, 0.38f),
		TideLayer(0.66f, 0.050f, 1.15f, -0.85f, 1.3f, Color(0xFF14B8A6), 0.40f, 0.34f),
		TideLayer(0.77f, 0.055f, 0.90f, 1.15f, 2.4f, accent, 0.44f, 0.38f),
		TideLayer(0.88f, 0.042f, 1.55f, -0.72f, 3.6f, Color(0xFF6366F1), 0.52f, 0.40f)
	)
	for (layer in layers) {
		val baseY = h * layer.baseYFraction
		val amp = h * layer.ampFraction
		val path = Path()
		path.moveTo(0f, h)
		path.lineTo(0f, baseY + sin(layer.phase) * amp)
		val steps = 44
		for (i in 1..steps) {
			val x = w * i / steps
			val theta = (x / w) * TAU * layer.frequency + p * TAU * layer.speed + layer.phase
			path.lineTo(x, baseY + sin(theta) * amp)
		}
		path.lineTo(w, h)
		path.close()
		val alpha = ((if (dark) layer.darkAlpha else layer.lightAlpha) * intensity).coerceIn(0f, 1f)
		val bottom = lerp(layer.color, if (dark) Color.Black else Color.White, 0.32f)
		drawPath(
			path = path,
			brush = Brush.verticalGradient(
				colors = listOf(
					layer.color.copy(alpha = alpha),
					bottom.copy(alpha = alpha * 0.58f)
				),
				startY = baseY - amp,
				endY = h
			)
		)
	}
	// 顶部薄雾
	drawRect(
		Brush.verticalGradient(
			listOf(Color.White.copy(alpha = (if (dark) 0.035f else 0.14f) * intensity), Color.Transparent),
			startY = 0f,
			endY = h * 0.45f
		)
	)
}

// ---------------------------------------------------------------- 风格 3：暮色流霞

private fun DrawScope.drawSunset(
	p: Float,
	dark: Boolean,
	accent: Color,
	intensity: Float,
	softness: Float
) {
	val w = size.width
	val h = size.height
	val minDim = minOf(w, h)
	val topColor = if (dark) Color(0xFF13102E) else Color(0xFFBFD8FF)
	val midColor = if (dark) lerp(Color(0xFF4B1D52), accent, 0.16f) else Color(0xFFFDE5D5)
	val bottomColor = if (dark) Color(0xFFB85C4E) else Color(0xFFFFD1B0)
	drawRect(
		Brush.verticalGradient(
			colors = listOf(topColor, midColor, bottomColor),
			startY = 0f,
			endY = h
		)
	)
	val a = p * TAU
	// 缓慢起伏的“呼吸”节奏
	val sunX = w * (0.57f + 0.07f * sin(a))
	val sunY = h * (0.46f + 0.042f * sin(a * 0.8f + 0.6f))
	val sunColor = if (dark) Color(0xFFFFD28A) else Color(0xFFFFF0C9)
	drawGlow(
		center = Offset(sunX, sunY),
		radius = minDim * 0.62f * softness,
		color = sunColor,
		alpha = (if (dark) 0.60f else 0.52f) * intensity
	)
	drawCircle(
		color = sunColor.copy(alpha = 0.88f * minOf(intensity, 1f)),
		radius = minDim * 0.105f,
		center = Offset(sunX, sunY)
	)
	// 暖色流霞
	drawGlow(
		center = Offset(w * (0.30f + 0.06f * cos(a * 0.7f)), h * 0.58f),
		radius = minDim * 0.46f * softness,
		color = Color(0xFFFF8FA3),
		alpha = 0.24f * intensity
	)
	drawGlow(
		center = Offset(w * (0.82f + 0.05f * sin(a * 0.6f + 1f)), h * 0.62f),
		radius = minDim * 0.40f * softness,
		color = Color(0xFFFFB86B),
		alpha = 0.22f * intensity
	)
	// 远近两层山峦剪影
	drawHill(
		baseY = h * 0.68f,
		amp = h * 0.052f,
		frequency = 1.2f,
		phase = 0.5f,
		color = (if (dark) Color(0xFF1D1238) else Color(0xFF8D7EBB)).copy(
			alpha = if (dark) 0.74f else 0.36f
		)
	)
	drawHill(
		baseY = h * 0.79f,
		amp = h * 0.062f,
		frequency = 0.8f,
		phase = 2.4f,
		color = (if (dark) Color(0xFF0A0718) else Color(0xFF5F538A)).copy(
			alpha = if (dark) 0.90f else 0.52f
		)
	)
}

private fun DrawScope.drawHill(
	baseY: Float,
	amp: Float,
	frequency: Float,
	phase: Float,
	color: Color
) {
	val w = size.width
	val h = size.height
	val path = Path()
	path.moveTo(0f, h)
	path.lineTo(0f, baseY + sin(phase) * amp)
	val steps = 40
	for (i in 1..steps) {
		val x = w * i / steps
		val y = baseY + sin((x / w) * TAU * frequency + phase) * amp
		path.lineTo(x, y)
	}
	path.lineTo(w, h)
	path.close()
	drawPath(path = path, color = color)
}

// ---------------------------------------------------------------- 风格 4：浮光掠影

private fun DrawScope.drawBokeh(
	p: Float,
	dark: Boolean,
	accent: Color,
	intensity: Float,
	softness: Float,
	seeds: List<BokehSeed>
) {
	val w = size.width
	val h = size.height
	val minDim = minOf(w, h)
	drawRect(
		Brush.linearGradient(
			colors = listOf(
				if (dark) Color(0xFF07101E) else Color(0xFFF3F8FF),
				if (dark) Color(0xFF0E1B2C) else Color(0xFFECF1FF),
				if (dark) Color(0xFF141226) else Color(0xFFFDF1F7)
			),
			start = Offset(0f, 0f),
			end = Offset(w, h)
		)
	)
	val a = p * TAU
	drawGlow(
		center = Offset(w * (0.22f + 0.05f * cos(a)), h * (0.22f + 0.04f * sin(a))),
		radius = minDim * 0.68f * softness,
		color = lerp(Color(0xFF4C8DFF), accent, 0.5f),
		alpha = (if (dark) 0.34f else 0.28f) * intensity
	)
	drawGlow(
		center = Offset(w * (0.80f + 0.05f * sin(a * 0.8f)), h * 0.72f),
		radius = minDim * 0.58f * softness,
		color = Color(0xFFF472B6),
		alpha = (if (dark) 0.24f else 0.22f) * intensity
	)

	val palette = listOf(
		accent,
		Color(0xFF2DD4BF),
		Color(0xFFF472B6),
		Color(0xFFFBBF24),
		Color(0xFF818CF8)
	)
	val alphaScale = if (dark) 1f else 0.78f
	for (seed in seeds) {
		val progress = ((p * seed.speed + seed.phase) % 1f + 1f) % 1f
		// 顶部与底部淡入淡出，循环时不会出现突兀跳变
		val fade = sin(progress * PI.toFloat()).coerceIn(0f, 1f)
		if (fade <= 0.02f) continue
		val x = w * (seed.x + 0.05f * sin(a + seed.phase * TAU))
		val y = h * (1.08f - progress * 1.18f)
		val radius = minDim * seed.radius *
			(0.86f + 0.14f * sin(a * 0.7f + seed.phase * TAU))
		val color = palette[seed.colorIndex % palette.size]
		val alpha = (seed.alpha * fade * alphaScale * intensity).coerceIn(0f, 1f)
		if (seed.ring) {
			drawCircle(
				color = color.copy(alpha = alpha * 0.9f),
				radius = radius,
				center = Offset(x, y),
				style = Stroke(width = (radius * 0.075f).coerceAtLeast(1f))
			)
		} else {
			drawGlow(center = Offset(x, y), radius = radius, color = color, alpha = alpha)
		}
	}
}

// ---------------------------------------------------------------- 公共绘制辅助

/** 柔和径向光斑：中心亮、边缘自然衰减到透明。 */
private fun DrawScope.drawGlow(center: Offset, radius: Float, color: Color, alpha: Float) {
	if (radius <= 0.5f) return
	val a = alpha.coerceIn(0f, 1f)
	if (a <= 0.001f) return
	drawCircle(
		brush = Brush.radialGradient(
			0f to color.copy(alpha = a),
			0.42f to color.copy(alpha = a * 0.48f),
			0.78f to color.copy(alpha = a * 0.12f),
			1f to Color.Transparent,
			center = center,
			radius = radius
		),
		radius = radius,
		center = center
	)
}