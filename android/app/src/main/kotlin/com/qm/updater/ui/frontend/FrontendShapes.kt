package com.qm.updater.ui.frontend

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star
import kotlin.math.min

/**
 * androidx graphics-shapes（androidx.graphics:graphics-shapes:1.1.0）在本项目里的两处落地：
 *
 *  1. [SquircleShape] —— 用 RoundedPolygon 描述「连续曲率圆角」（smoothing > 0），
 *     给应用图标做裁切，代替普通 RoundedCornerShape（与 Miuix 新平滑圆角方向一致）；
 *  2. [MorphProgressIndicator] —— Morph 驱动的形变指示器：8 角星 ↔ 圆之间按进度连续形变，
 *     用于两套前端的安装/刷新进度反馈。
 */

private val squircleCache = HashMap<Pair<Float, Float>, SquircleShape>()

/** 连续曲率圆角形状：radiusFraction 为圆角占边长比例，smoothing 越大越接近超椭圆（0.6~1.0）。 */
fun squircleShape(radiusFraction: Float = 0.28f, smoothing: Float = 0.72f): Shape =
	squircleCache.getOrPut(radiusFraction to smoothing) { SquircleShape(radiusFraction, smoothing) }

private class SquircleShape(private val radiusFraction: Float, private val smoothing: Float) : Shape {
	private val polygon: RoundedPolygon = RoundedPolygon.rectangle(
		width = 1f,
		height = 1f,
		rounding = CornerRounding(radius = radiusFraction, smoothing = smoothing)
	)

	override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
		val side = min(size.width, size.height)
		val cx = size.width / 2f
		val cy = size.height / 2f
		val path = Path()
		polygon.cubics.forEachIndexed { index, cubic ->
			val x0 = cx + cubic.anchor0X * side
			val y0 = cy + cubic.anchor0Y * side
			if (index == 0) path.moveTo(x0, y0)
			path.cubicTo(
				cx + cubic.control0X * side, cy + cubic.control0Y * side,
				cx + cubic.control1X * side, cy + cubic.control1Y * side,
				cx + cubic.anchor1X * side, cy + cubic.anchor1Y * side
			)
		}
		path.close()
		return Outline.Generic(path)
	}
}

/**
 * 形变进度指示器：progress 从 0→1 时形状由「八角星」连续形变为「圆」，
 * 形变由 androidx.graphics.shapes.Morph 计算，绘制由 Compose Canvas 完成。
 *
 * @param progress 0f..1f；进度越大越接近圆的形态
 * @param strokeOnly true 时只描边（环形指示），false 时实心
 */
@Composable
fun MorphProgressIndicator(
	progress: Float,
	modifier: Modifier = Modifier,
	color: Color = Color.Unspecified,
	strokeOnly: Boolean = false
) {
	val tint = if (color == Color.Unspecified) frontendColors().primary else color
	val animated by animateFloatAsState(
		targetValue = progress.coerceIn(0f, 1f),
		animationSpec = tween(durationMillis = 420),
		label = "MorphProgress"
	)
	// Morph 需要两条顶点数相同的轮廓：星形用 2*n 个顶点，圆用同样的分段数，避免匹配退化。
	val morph = remember {
		Morph(
			start = RoundedPolygon.star(numVerticesPerRadius = 8, radius = 1f, innerRadius = 0.62f, rounding = CornerRounding(0.16f)),
			end = RoundedPolygon.circle(numVertices = 16, radius = 1f)
		)
	}
	Canvas(modifier = modifier) {
		val half = min(size.width, size.height) / 2f
		val cx = size.width / 2f
		val cy = size.height / 2f
		val path = Path()
		morph.asCubics(animated).forEachIndexed { index, cubic ->
			if (index == 0) {
				path.moveTo(cx + cubic.anchor0X * half, cy + cubic.anchor0Y * half)
			}
			path.cubicTo(
				cx + cubic.control0X * half, cy + cubic.control0Y * half,
				cx + cubic.control1X * half, cy + cubic.control1Y * half,
				cx + cubic.anchor1X * half, cy + cubic.anchor1Y * half
			)
		}
		path.close()
		if (strokeOnly) {
			drawPath(path = path, color = tint, style = Stroke(width = half * 0.22f))
		} else {
			drawPath(path = path, color = tint)
		}
	}
}