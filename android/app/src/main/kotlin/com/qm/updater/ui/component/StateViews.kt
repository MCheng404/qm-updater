package com.qm.updater.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.ui.frontend.LocalBottomOverlayInset
import com.qm.updater.ui.frontend.MorphProgressIndicator
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors

/**
 * 统一的应用列表容器（两套前端共用；卡片本身由 [UiCard] 负责观感差异）。
 *
 * [contentPadding] 默认底部附加 [LocalBottomOverlayInset]（Miuix GPU 模糊底栏高度）：
 * 列表可以滚到底栏下方被模糊，但最后一张卡片能完整滚出底栏上方。
 */
@Composable
fun AppList(
	modifier: Modifier = Modifier,
	state: LazyListState = rememberLazyListState(),
	contentPadding: PaddingValues = PaddingValues(
		start = 12.dp,
		end = 12.dp,
		top = 8.dp,
		bottom = 8.dp + LocalBottomOverlayInset.current
	),
	content: LazyListScope.() -> Unit
) = LazyColumn(
	modifier = modifier.fillMaxSize(),
	state = state,
	contentPadding = contentPadding,
	verticalArrangement = Arrangement.spacedBy(10.dp),
	content = content
)

/**
 * 静态骨架屏：一次性在单个 Canvas 里画完整组占位卡片。
 *
 * 旧实现用 LazyColumn + 8 组嵌套节点 + 10fps 呼吸动画：
 *  · 每次呼吸都会重组/重绘所有占位卡片；在 Liquid Glass / Miuix GPU 模糊下，
 *    整页采样层也会跟着每帧重录，刷新与下载期间极易掉帧；
 *  · 一张骨架卡 8+ 个布局节点，首帧还要走 LazyColumn 测量与槽位分配。
 * 现在骨架不再做循环动画，所有卡片、图标槽与文字条都由一个 Canvas 直接绘制
 * （零子节点、零重组、零持续重绘），只在等待数据时静态显示，数据到达后直接替换为真实列表。
 */
@Composable
fun LoadingList(modifier: Modifier = Modifier, contentPadding: PaddingValues? = null) {
	val colors = frontendColors()
	val cardColor = colors.cardContainer
	val dividerColor = colors.divider
	val dividerSoft = dividerColor.copy(alpha = dividerColor.alpha * 0.62f)
	val canvasModifier = Modifier
		.fillMaxSize()
		.then(if (contentPadding != null) Modifier.padding(contentPadding) else Modifier)
	Canvas(modifier = canvasModifier) {
		drawSkeletonCards(cardColor, dividerColor, dividerSoft)
	}
}

/** 在单个绘制节点内按 8 条上限绘制静态占位卡片，尺寸与真实应用卡片保持一致。 */
private fun DrawScope.drawSkeletonCards(card: Color, divider: Color, dividerSoft: Color) {
	val gap = 10.dp.toPx()
	val cardHeight = 76.dp.toPx()
	val insetX = 14.dp.toPx()
	val iconSize = 46.dp.toPx()
	val iconGap = 14.dp.toPx()
	val textGap = 9.dp.toPx()
	val titleHeight = 15.dp.toPx()
	val subtitleHeight = 11.dp.toPx()
	val columnHeight = titleHeight + textGap + subtitleHeight
	val cardRadius = CornerRadius(22.dp.toPx())
	val iconRadius = CornerRadius(14.dp.toPx())
	val titleRadius = CornerRadius(8.dp.toPx())
	val subtitleRadius = CornerRadius(6.dp.toPx())
	val textLeft = insetX + iconSize + iconGap
	val textWidth = (size.width - textLeft - insetX).coerceAtLeast(0f)
	var top = 0f
	var index = 0
	while (index < 8 && top + cardHeight <= size.height + 0.5f) {
		drawRoundRect(
			color = card,
			topLeft = Offset(0f, top),
			size = Size(size.width, cardHeight),
			cornerRadius = cardRadius
		)
		val iconTop = top + (cardHeight - iconSize) / 2f
		drawRoundRect(
			color = divider,
			topLeft = Offset(insetX, iconTop),
			size = Size(iconSize, iconSize),
			cornerRadius = iconRadius
		)
		val columnTop = top + (cardHeight - columnHeight) / 2f
		drawRoundRect(
			color = divider,
			topLeft = Offset(textLeft, columnTop),
			size = Size(textWidth * 0.56f, titleHeight),
			cornerRadius = titleRadius
		)
		drawRoundRect(
			color = dividerSoft,
			topLeft = Offset(textLeft, columnTop + titleHeight + textGap),
			size = Size(textWidth * 0.82f, subtitleHeight),
			cornerRadius = subtitleRadius
		)
		top += cardHeight + gap
		index++
	}
}

@Composable
fun EmptyState(
	text: String,
	modifier: Modifier = Modifier,
	detail: String? = null,
	hint: String? = null
) = Box(
	modifier.fillMaxSize(),
	contentAlignment = Alignment.Center
) {
	val colors = frontendColors()
	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(12.dp),
		modifier = Modifier.padding(horizontal = 32.dp)
	) {
		UiIcon(
			imageVector = Icons.Rounded.HelpOutline,
			contentDescription = null,
			tint = colors.secondaryText,
			size = 44.dp
		)
		UiText(
			text = text,
			style = UiTextStyle.Body,
			color = colors.secondaryText,
			textAlign = TextAlign.Center
		)
		if (detail != null) {
			UiText(
				text = detail,
				style = UiTextStyle.Caption,
				color = colors.secondaryText,
				textAlign = TextAlign.Center
			)
		}
		if (hint != null) {
			UiText(
				text = hint,
				style = UiTextStyle.Caption,
				color = colors.secondaryText.copy(alpha = 0.8f),
				textAlign = TextAlign.Center
			)
		}
	}
}

@Composable
fun ErrorState(text: String = stringResource(R.string.something_went_wrong)) =
	EmptyState(text)

/**
 * 首次加载时的居中指示器。
 *
 * 形变动画由 androidx graphics-shapes 的 Morph 驱动：八角星 ↔ 圆 往复形变。
 */
@Composable
fun LoadingIndicator(modifier: Modifier = Modifier) {
	val transition = rememberInfiniteTransition(label = "LoadingMorph")
	val progress by transition.animateFloat(
		initialValue = 0f,
		targetValue = 1f,
		animationSpec = infiniteRepeatable(
			animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
			repeatMode = RepeatMode.Reverse
		),
		label = "MorphProgress"
	)
	Box(
		modifier.fillMaxSize(),
		contentAlignment = Alignment.Center
	) {
		MorphProgressIndicator(
			progress = progress,
			modifier = Modifier.size(46.dp),
			color = frontendColors().primary
		)
	}
}

