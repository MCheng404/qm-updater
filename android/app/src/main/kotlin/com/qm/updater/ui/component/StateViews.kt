package com.qm.updater.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.valentinilk.shimmer.ShimmerBounds
import com.valentinilk.shimmer.rememberShimmer
import com.valentinilk.shimmer.shimmer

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

/** 骨架屏：用带流光动效的占位卡片占位，避免整屏白与静态卡片的「假死」感。 */
@Composable
fun LoadingList(modifier: Modifier = Modifier, contentPadding: PaddingValues? = null) {
	// Shimmer（com.valentinilk/compose-shimmer）：所有骨架项共享同一动画时钟，流光整屏同步扫过
	val shimmer = rememberShimmer(shimmerBounds = ShimmerBounds.Window)
	val colors = frontendColors()
	val content: LazyListScope.() -> Unit = {
		items(8, key = { "skeleton-$it" }, contentType = { "skeleton" }) {
			val cardShape = RoundedCornerShape(22.dp)
			Box(
				Modifier
					.fillMaxWidth()
					.height(76.dp)
					.clip(cardShape)
					.shimmer(shimmer)
					.background(colors.cardContainer)
			) {
				Row(
					modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					Box(
						Modifier
							.size(46.dp)
							.clip(RoundedCornerShape(14.dp))
							.background(colors.divider)
					)
					Spacer(Modifier.width(14.dp))
					Column(
						modifier = Modifier.weight(1f),
						verticalArrangement = Arrangement.spacedBy(9.dp)
					) {
						Box(
							Modifier
								.fillMaxWidth(0.56f)
								.height(15.dp)
								.clip(RoundedCornerShape(8.dp))
								.background(colors.divider)
						)
						Box(
							Modifier
								.fillMaxWidth(0.82f)
								.height(11.dp)
								.clip(RoundedCornerShape(6.dp))
								.background(colors.divider.copy(alpha = 0.62f))
						)
					}
				}
			}
		}
	}
	if (contentPadding != null) {
		AppList(modifier, contentPadding = contentPadding, content = content)
	} else {
		AppList(modifier, content = content)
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

/**
 * 刷新态：居中文字 + 循环动效，**不显示列表**。
 *
 * 之前刷新时列表照常铺在下面，只有顶栏一个小转圈，
 * 既看不清「正在刷新」，又会让人对着半截旧数据反复滚动。
 */
@Composable
fun RefreshingView(
	text: String,
	modifier: Modifier = Modifier
) = Box(
	modifier = modifier.fillMaxSize(),
	contentAlignment = Alignment.Center
) {
	val colors = frontendColors()
	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(14.dp)
	) {
		CircularProgressIndicator(
			modifier = Modifier.size(34.dp),
			color = colors.primary,
			trackColor = colors.divider
		)
		UiText(
			text = text,
			style = UiTextStyle.Caption,
			color = colors.secondaryText
		)
	}
}