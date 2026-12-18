package com.qm.updater.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 全局下拉刷新容器（更新页 / 应用页共用）。
 *
 * 统一基于 Material3 PullToRefreshBox 的手势与状态机，不使用两套 UI 库自带的下拉头，
 * 避免出现英文默认文案与页面刷新提示重复。指示器按当前界面风格分叉：
 *  - Miuix：HyperOS 风格扁平胶囊 + 双弧旋转 + 线性进度条 + 律动圆点；
 *  - Liquid Glass：悬浮玻璃胶囊 + 轨道扫描仪 + 呼吸核心 + 信号柱。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QmPullRefreshBox(
	isRefreshing: Boolean,
	onRefresh: () -> Unit,
	pullText: String,
	releaseText: String,
	refreshingText: String,
	refreshingSubtitle: String,
	doneText: String,
	doneSubtitle: String,
	modifier: Modifier = Modifier,
	indicatorTopPadding: Dp = 0.dp,
	content: @Composable BoxScope.() -> Unit
) {
	val state = rememberPullToRefreshState()
	var sawRefresh by remember { mutableStateOf(false) }
	var showDone by remember { mutableStateOf(false) }

	LaunchedEffect(isRefreshing) {
		if (isRefreshing) {
			sawRefresh = true
			showDone = false
		} else if (sawRefresh) {
			sawRefresh = false
			showDone = true
			delay(900)
			showDone = false
		}
	}

	// 刷新结束后短暂显示「刷新完成」：提前一帧用 sawRefresh 兜底，避免两帧之间闪回下拉态。
	val finishing = !isRefreshing && sawRefresh
	val done = showDone || finishing

	PullToRefreshBox(
		isRefreshing = isRefreshing,
		onRefresh = onRefresh,
		modifier = modifier,
		state = state,
		indicator = {
			QmRefreshIndicator(
				state = state,
				isRefreshing = isRefreshing,
				done = done,
				pullText = pullText,
				releaseText = releaseText,
				refreshingText = refreshingText,
				refreshingSubtitle = refreshingSubtitle,
				doneText = doneText,
				doneSubtitle = doneSubtitle,
				modifier = Modifier
					.align(Alignment.TopCenter)
					.padding(top = indicatorTopPadding + 6.dp)
			)
		},
		content = content
	)
}

@Composable
private fun QmRefreshIndicator(
	state: PullToRefreshState,
	isRefreshing: Boolean,
	done: Boolean,
	pullText: String,
	releaseText: String,
	refreshingText: String,
	refreshingSubtitle: String,
	doneText: String,
	doneSubtitle: String,
	modifier: Modifier = Modifier
) {
	val drag = state.distanceFraction.coerceIn(0f, 1f)
	val active = isRefreshing || done
	val visible = active || drag > 0.001f

	val title = when {
		isRefreshing -> refreshingText
		done -> doneText
		drag >= 0.55f -> releaseText
		else -> pullText
	}
	val subtitle = if (done) doneSubtitle else refreshingSubtitle

	AnimatedVisibility(
		visible = visible,
		modifier = modifier,
		enter = fadeIn(tween(130)) + scaleIn(
			initialScale = 0.86f,
			animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f)
		),
		exit = fadeOut(tween(190)) + scaleOut(targetScale = 0.9f, animationSpec = tween(170))
	) {
		if (LocalUiFrontend.current == UiFrontend.LIQUID_GLASS) {
			GlassRefreshPill(
				drag = drag,
				isRefreshing = isRefreshing,
				done = done,
				active = active,
				title = title,
				subtitle = subtitle
			)
		} else {
			MiuixRefreshPill(
				drag = drag,
				isRefreshing = isRefreshing,
				done = done,
				active = active,
				title = title,
				subtitle = subtitle
			)
		}
	}
}

// ---------------------------------------------------------------------------
// Miuix 风格：扁平胶囊 + 双弧旋转 + 底部线性进度条 + 律动圆点
// ---------------------------------------------------------------------------

@Composable
private fun MiuixRefreshPill(
	drag: Float,
	isRefreshing: Boolean,
	done: Boolean,
	active: Boolean,
	title: String,
	subtitle: String
) {
	val colors = frontendColors()
	val shape = remember { RoundedCornerShape(20.dp) }

	val transition = rememberInfiniteTransition(label = "miuixRefresh")
	val spin by transition.animateFloat(
		initialValue = 0f,
		targetValue = 360f,
		animationSpec = infiniteRepeatable(tween(1050, easing = LinearEasing)),
		label = "miuixSpin"
	)
	val phase by transition.animateFloat(
		initialValue = 0f,
		targetValue = 1f,
		animationSpec = infiniteRepeatable(tween(1450, easing = LinearEasing)),
		label = "miuixPhase"
	)

	val appear = if (active) 1f else drag
	Column(
		modifier = Modifier
			.graphicsLayer {
				translationY = if (active) 0f else -(1f - appear) * 16.dp.toPx()
			}
			.width(240.dp)
			.shadow(
				elevation = 7.dp,
				shape = shape,
				ambientColor = Color.Black.copy(alpha = 0.10f),
				spotColor = Color.Black.copy(alpha = 0.14f)
			)
			.clip(shape)
			.background(colors.cardContainer)
			.border(1.dp, colors.primary.copy(alpha = 0.16f), shape)
			.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 7.dp)
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			if (done) {
				Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
					UiIcon(
						imageVector = Icons.Rounded.CheckCircle,
						contentDescription = null,
						tint = colors.primary,
						size = 27.dp
					)
				}
			} else {
				MiuixDualArc(
					progress = drag,
					spin = spin,
					active = isRefreshing,
					color = colors.primary,
					modifier = Modifier.size(32.dp)
				)
			}
			Spacer(Modifier.width(10.dp))
			Column(modifier = Modifier.weight(1f)) {
				UiText(
					text = title,
					style = UiTextStyle.Sub,
					color = colors.onCardContainer,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				Spacer(Modifier.height(1.dp))
				UiText(
					text = subtitle,
					style = UiTextStyle.Tiny,
					color = colors.secondaryText,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
			}
			Spacer(Modifier.width(8.dp))
			if (done) {
				Spacer(Modifier.width(20.dp))
			} else {
				RefreshDots(
					progress = drag,
					phase = phase,
					active = isRefreshing,
					color = colors.primary,
					modifier = Modifier.width(20.dp).height(12.dp)
				)
			}
		}
		Spacer(Modifier.height(5.dp))
		RefreshProgressLine(
			progress = drag,
			phase = phase,
			active = isRefreshing,
			done = done,
			color = colors.primary,
			modifier = Modifier.fillMaxWidth().height(2.5.dp)
		)
	}
}

/** 双弧旋转：外圈主扫弧 + 内圈反向细弧，下拉时随进度展开。 */
@Composable
private fun MiuixDualArc(
	progress: Float,
	spin: Float,
	active: Boolean,
	color: Color,
	modifier: Modifier = Modifier
) {
	Canvas(modifier = modifier) {
		val stroke = 2.5.dp.toPx()
		val radius = (size.minDimension - stroke) / 2f
		val topLeft = Offset(center.x - radius, center.y - radius)
		val diameter = radius * 2f

		drawCircle(
			color = color.copy(alpha = 0.12f),
			radius = radius,
			center = center,
			style = Stroke(width = stroke)
		)
		drawArc(
			color = color,
			startAngle = spin - 90f,
			sweepAngle = if (active) 112f else 30f + 235f * progress,
			useCenter = false,
			topLeft = topLeft,
			size = Size(diameter, diameter),
			style = Stroke(width = stroke, cap = StrokeCap.Round)
		)

		val innerRadius = radius * 0.58f
		val innerStroke = 1.9.dp.toPx()
		drawArc(
			color = color.copy(alpha = 0.45f),
			startAngle = -spin * 1.6f,
			sweepAngle = if (active) 82f else 18f + 118f * progress,
			useCenter = false,
			topLeft = Offset(center.x - innerRadius, center.y - innerRadius),
			size = Size(innerRadius * 2f, innerRadius * 2f),
			style = Stroke(width = innerStroke, cap = StrokeCap.Round)
		)
	}
}

/** 右侧三颗圆点：刷新中依次律动，下拉时随进度点亮。 */
@Composable
private fun RefreshDots(
	progress: Float,
	phase: Float,
	active: Boolean,
	color: Color,
	modifier: Modifier = Modifier
) {
	Canvas(modifier = modifier) {
		val dotRadius = 2.3.dp.toPx()
		val usable = (size.width - dotRadius * 2f).coerceAtLeast(1f)
		for (index in 0 until 3) {
			val x = dotRadius + usable * index / 2f
			val wave = sin(((phase + index * 0.20f) % 1f) * PI).toFloat().coerceIn(0f, 1f)
			val alpha: Float
			val radius: Float
			when {
				active -> {
					alpha = 0.35f + 0.60f * wave
					radius = dotRadius * (0.82f + 0.36f * wave)
				}
				progress > 0f -> {
					val lit = (progress * 3f - index).coerceIn(0f, 1f)
					alpha = 0.20f + 0.70f * lit
					radius = dotRadius * (0.78f + 0.22f * lit)
				}
				else -> {
					alpha = 0.22f
					radius = dotRadius * 0.82f
				}
			}
			drawCircle(
				color = color.copy(alpha = alpha),
				radius = radius,
				center = Offset(x, center.y)
			)
		}
	}
}

/** 胶囊底部 2.5dp 线性进度条：下拉填充、刷新中匀速滑过、完成时填满。 */
@Composable
private fun RefreshProgressLine(
	progress: Float,
	phase: Float,
	active: Boolean,
	done: Boolean,
	color: Color,
	modifier: Modifier = Modifier
) {
	Canvas(modifier = modifier) {
		val corner = CornerRadius(size.height / 2f, size.height / 2f)
		drawRoundRect(
			color = color.copy(alpha = 0.10f),
			size = size,
			cornerRadius = corner
		)
		when {
			done -> drawRoundRect(
				color = color.copy(alpha = 0.90f),
				size = size,
				cornerRadius = corner
			)
			active -> {
				val segment = size.width * 0.34f
				val travel = size.width + segment
				val x = phase * travel - segment
				clipRect(left = 0f, top = 0f, right = size.width, bottom = size.height) {
					drawRoundRect(
						color = color,
						topLeft = Offset(x, 0f),
						size = Size(segment, size.height),
						cornerRadius = corner
					)
				}
			}
			else -> drawRoundRect(
				color = color.copy(alpha = 0.78f),
				size = Size(size.width * progress.coerceIn(0f, 1f), size.height),
				cornerRadius = corner
			)
		}
	}
}

// ---------------------------------------------------------------------------
// Liquid Glass 风格：悬浮玻璃胶囊 + 轨道扫描仪 + 呼吸核心 + 信号柱
// ---------------------------------------------------------------------------

@Composable
private fun GlassRefreshPill(
	drag: Float,
	isRefreshing: Boolean,
	done: Boolean,
	active: Boolean,
	title: String,
	subtitle: String
) {
	val colors = frontendColors()
	val shape = remember { RoundedCornerShape(27.dp) }

	val transition = rememberInfiniteTransition(label = "glassRefresh")
	val spin by transition.animateFloat(
		initialValue = 0f,
		targetValue = 360f,
		animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
		label = "glassOrbitSpin"
	)
	val pulse by transition.animateFloat(
		initialValue = 0f,
		targetValue = 1f,
		animationSpec = infiniteRepeatable(
			animation = tween(720, easing = FastOutSlowInEasing),
			repeatMode = RepeatMode.Reverse
		),
		label = "glassOrbitPulse"
	)

	val backgroundBrush = remember(colors.cardContainer, colors.primary) {
		val base = colors.cardContainer.copy(alpha = 0.84f)
		val tinted = lerp(colors.cardContainer, colors.primary, 0.12f).copy(alpha = 0.82f)
		Brush.linearGradient(listOf(base, tinted))
	}
	val borderBrush = remember(colors.primary) {
		Brush.linearGradient(
			listOf(
				colors.primary.copy(alpha = 0.58f),
				colors.primary.copy(alpha = 0.12f),
				colors.primary.copy(alpha = 0.40f)
			)
		)
	}

	val appear = if (active) 1f else drag
	Row(
		modifier = Modifier
			.graphicsLayer {
				translationY = if (active) 0f else -(1f - appear) * 16.dp.toPx()
			}
			.width(258.dp)
			.shadow(
				elevation = 13.dp,
				shape = shape,
				ambientColor = colors.primary.copy(alpha = 0.22f),
				spotColor = colors.primary.copy(alpha = 0.28f)
			)
			.clip(shape)
			.background(backgroundBrush)
			.border(1.dp, borderBrush, shape)
			.padding(start = 11.dp, end = 13.dp, top = 9.dp, bottom = 9.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		if (done) {
			Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
				UiIcon(
					imageVector = Icons.Rounded.CheckCircle,
					contentDescription = null,
					tint = colors.primary,
					size = 29.dp
				)
			}
		} else {
			OrbitScanner(
				progress = drag,
				spin = spin,
				pulse = pulse,
				active = isRefreshing,
				color = colors.primary,
				modifier = Modifier.size(34.dp)
			)
		}
		Spacer(Modifier.width(10.dp))
		Column(modifier = Modifier.weight(1f)) {
			UiText(
				text = title,
				style = UiTextStyle.Sub,
				color = colors.onCardContainer,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			Spacer(Modifier.height(1.dp))
			UiText(
				text = subtitle,
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
		}
		Spacer(Modifier.width(8.dp))
		if (done) {
			Spacer(Modifier.width(20.dp))
		} else {
			RefreshSignalBars(
				progress = drag,
				spin = spin,
				active = isRefreshing,
				color = colors.primary,
				modifier = Modifier.width(20.dp).height(18.dp)
			)
		}
	}
}

/** 左侧「轨道扫描仪」：下拉时按进度展开扫描弧，刷新时旋转的弧 + 三颗轨道点 + 呼吸核心。 */
@Composable
private fun OrbitScanner(
	progress: Float,
	spin: Float,
	pulse: Float,
	active: Boolean,
	color: Color,
	modifier: Modifier = Modifier
) {
	Canvas(modifier = modifier) {
		val strokeWidth = 2.6.dp.toPx()
		val radius = (size.minDimension - strokeWidth) / 2f
		val centerPoint = center

		drawCircle(
			color = color.copy(alpha = 0.16f),
			radius = radius,
			center = centerPoint,
			style = Stroke(width = strokeWidth)
		)

		val sweep = if (active) 118f else 38f + 250f * progress
		drawArc(
			color = color,
			startAngle = spin - 90f,
			sweepAngle = sweep,
			useCenter = false,
			topLeft = Offset(centerPoint.x - radius, centerPoint.y - radius),
			size = Size(radius * 2f, radius * 2f),
			style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
		)

		for (index in 0 until 3) {
			val radians = ((spin * 1.15f + index * 120f) * (PI / 180f)).toFloat()
			val orbitRadius = radius * 0.55f
			val dotCenter = Offset(
				centerPoint.x + cos(radians) * orbitRadius,
				centerPoint.y + sin(radians) * orbitRadius
			)
			drawCircle(
				color = color.copy(alpha = 0.95f - index * 0.24f),
				radius = (2.2f - index * 0.35f).dp.toPx(),
				center = dotCenter
			)
		}

		drawCircle(
			color = color.copy(alpha = 0.12f + 0.22f * pulse),
			radius = radius * (0.34f + 0.10f * pulse),
			center = centerPoint
		)
		drawCircle(
			color = color,
			radius = radius * 0.17f,
			center = centerPoint
		)
	}
}

/** 右侧三根迷你信号柱：刷新中呈波浪律动，下拉时随进度逐级点亮。 */
@Composable
private fun RefreshSignalBars(
	progress: Float,
	spin: Float,
	active: Boolean,
	color: Color,
	modifier: Modifier = Modifier
) {
	Canvas(modifier = modifier) {
		val barWidth = 3.dp.toPx()
		val gap = 2.6.dp.toPx()
		val totalWidth = barWidth * 3f + gap * 2f
		val startX = (size.width - totalWidth) / 2f

		for (index in 0 until 3) {
			val radians = ((spin * 2.1f + index * 62f) * (PI / 180f)).toFloat()
			val wave = ((sin(radians) + 1f) / 2f).coerceIn(0f, 1f)
			val level = if (active) {
				0.30f + 0.70f * wave
			} else {
				0.22f + 0.78f * progress * ((index + 1) / 3f)
			}
			val barHeight = (size.height * level).coerceAtLeast(barWidth)
			drawRoundRect(
				color = color.copy(alpha = if (active) 0.55f + 0.40f * wave else 0.50f + 0.40f * progress),
				topLeft = Offset(startX + index * (barWidth + gap), size.height - barHeight),
				size = Size(barWidth, barHeight),
				cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
			)
		}
	}
}