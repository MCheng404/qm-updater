package com.qm.updater.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.ui.InstallBannerPhase
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiIconButton
import com.qm.updater.ui.frontend.UiProgressBar
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import kotlin.math.roundToInt

/**
 * 更新页「一键更新全部应用」的进度环。
 * 已知总大小时绘制确定进度圆弧；总大小未知时退回系统不定进度环。
 */
@Composable
internal fun UpdateAllProgressRing(
	progress: Float?,
	color: Color,
	trackColor: Color,
	modifier: Modifier = Modifier,
	strokeWidth: Dp = 2.dp
) {
	if (progress == null) {
		CircularProgressIndicator(
			modifier = modifier,
			color = color,
			strokeWidth = strokeWidth
		)
		return
	}
	Canvas(modifier = modifier) {
		val stroke = strokeWidth.toPx()
		val inset = stroke / 2f
		val arcSize = Size(
			width = (size.width - stroke).coerceAtLeast(0f),
			height = (size.height - stroke).coerceAtLeast(0f)
		)
		val topLeft = Offset(inset, inset)
		drawArc(
			color = trackColor,
			startAngle = -90f,
			sweepAngle = 360f,
			useCenter = false,
			topLeft = topLeft,
			size = arcSize,
			style = Stroke(width = stroke, cap = StrokeCap.Round)
		)
		drawArc(
			color = color,
			startAngle = -90f,
			sweepAngle = 360f * progress.coerceIn(0f, 1f),
			useCenter = false,
			topLeft = topLeft,
			size = arcSize,
			style = Stroke(width = stroke, cap = StrokeCap.Round)
		)
	}
}

/** 更新列表顶部的整行醒目卡片：空闲时是入口，批量更新中切换为进度 + 取消面板。 */
@Composable
internal fun OneClickUpdateCard(
	count: Int,
	running: Boolean,
	completed: Int,
	total: Int,
	fraction: Float?,
	phase: InstallBannerPhase,
	currentApp: String?,
	enabled: Boolean,
	onStart: () -> Unit,
	onCancel: () -> Unit,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val title = if (running) {
		stringResource(R.string.update_all_progress_title, completed.coerceAtMost(total), total)
	} else {
		stringResource(R.string.update_all_card_title)
	}
	val subtitle = if (!running) {
		stringResource(R.string.update_all_card_subtitle, count)
	} else {
		val phaseLabel = stringResource(
			if (phase == InstallBannerPhase.INSTALLING) R.string.update_all_phase_installing
			else R.string.update_all_phase_updating
		)
		val percent = fraction?.let {
			stringResource(R.string.update_all_percent, (it * 100f).roundToInt().coerceIn(0, 100))
		} ?: stringResource(R.string.update_all_percent_unknown)
		val current = currentApp?.takeIf { it.isNotBlank() }?.let {
			stringResource(R.string.update_all_current_app, it)
		}
		listOfNotNull(phaseLabel, percent, current).joinToString(" · ")
	}
	UiCard(
		modifier = modifier.fillMaxWidth(),
		onClick = if (!running && enabled) onStart else null,
		contentPadding = PaddingValues(14.dp)
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Box(
				modifier = Modifier
					.size(46.dp)
					.clip(RoundedCornerShape(16.dp))
					.background(colors.primary.copy(alpha = 0.12f)),
				contentAlignment = Alignment.Center
			) {
				if (running) {
					UpdateAllProgressRing(
						progress = fraction,
						color = colors.primary,
						trackColor = colors.divider,
						modifier = Modifier.size(26.dp),
						strokeWidth = 2.5.dp
					)
				} else {
					UiIcon(
						imageVector = Icons.Rounded.Download,
						contentDescription = null,
						tint = colors.primary,
						size = 24.dp
					)
				}
			}
			Spacer(Modifier.width(12.dp))
			Column(Modifier.weight(1f)) {
				UiText(
					text = title,
					style = UiTextStyle.Heading,
					color = colors.onSurface,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				Spacer(Modifier.height(2.dp))
				UiText(
					text = subtitle,
					style = UiTextStyle.Caption,
					color = if (running) colors.primary else colors.secondaryText,
					maxLines = 2,
					overflow = TextOverflow.Ellipsis
				)
				if (running) {
					Spacer(Modifier.height(8.dp))
					UiProgressBar(
						progress = fraction ?: 0f,
						indeterminate = fraction == null,
						modifier = Modifier
							.fillMaxWidth()
							.height(4.dp)
							.clip(RoundedCornerShape(2.dp))
					)
				}
			}
			Spacer(Modifier.width(10.dp))
			if (running) {
				UiTextButton(
					text = stringResource(R.string.update_all_cancel),
					onClick = onCancel
				)
			} else {
				UiButton(
					onClick = onStart,
					enabled = enabled
				) {
					UiText(
						text = stringResource(R.string.update_all_card_action),
						style = UiTextStyle.Label,
						color = colors.onPrimary,
						maxLines = 1
					)
				}
			}
		}
	}
}

/** 右下角悬浮胶囊：空闲显示可更新数量，更新中切换为进度环 + 取消按钮。 */
@Composable
internal fun FloatingUpdateAllButton(
	count: Int,
	running: Boolean,
	completed: Int,
	total: Int,
	fraction: Float?,
	enabled: Boolean,
	onStart: () -> Unit,
	onCancel: () -> Unit,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val label = if (running) {
		stringResource(R.string.update_all_fab_running, completed.coerceAtMost(total), total)
	} else {
		stringResource(R.string.update_all_fab_label, count)
	}
	UiButton(
		onClick = if (running) onCancel else onStart,
		enabled = running || enabled,
		modifier = modifier.shadow(10.dp, RoundedCornerShape(50))
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			if (running) {
				UpdateAllProgressRing(
					progress = fraction,
					color = colors.onPrimary,
					trackColor = colors.onPrimary.copy(alpha = 0.30f),
					modifier = Modifier.size(18.dp),
					strokeWidth = 2.dp
				)
			} else {
				UiIcon(
					imageVector = Icons.Rounded.Download,
					contentDescription = null,
					tint = colors.onPrimary,
					size = 18.dp
				)
			}
			Spacer(Modifier.width(7.dp))
			UiText(
				text = label,
				style = UiTextStyle.Label,
				color = colors.onPrimary,
				maxLines = 1
			)
			if (running) {
				Spacer(Modifier.width(5.dp))
				UiIcon(
					imageVector = Icons.Rounded.Close,
					contentDescription = stringResource(R.string.update_all_cancel_desc),
					tint = colors.onPrimary,
					size = 16.dp
				)
			}
		}
	}
}

/** 顶栏动作按钮：空闲时图标 + 数量角标，更新中显示进度环与取消入口。 */
@Composable
internal fun TopBarUpdateAllAction(
	count: Int,
	running: Boolean,
	fraction: Float?,
	onStart: () -> Unit,
	onCancel: () -> Unit
) {
	val colors = frontendColors()
	if (running) {
		UiIconButton(onClick = onCancel) {
			Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
				UpdateAllProgressRing(
					progress = fraction,
					color = colors.primary,
					trackColor = colors.divider,
					modifier = Modifier.size(22.dp),
					strokeWidth = 2.5.dp
				)
				UiIcon(
					imageVector = Icons.Rounded.Close,
					contentDescription = stringResource(R.string.update_all_cancel_desc),
					tint = colors.primary,
					size = 11.dp
				)
			}
		}
		return
	}
	Box {
		UiIconButton(onClick = onStart) {
			UiIcon(
				imageVector = Icons.Rounded.Download,
				contentDescription = stringResource(R.string.update_all_badge_desc),
				tint = colors.primary,
				size = 22.dp
			)
		}
		if (count > 0) {
			Box(
				modifier = Modifier
					.align(Alignment.TopEnd)
					.offset(x = 2.dp, y = (-2).dp)
					.defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
					.clip(CircleShape)
					.background(colors.primary)
					.padding(horizontal = 3.dp),
				contentAlignment = Alignment.Center
			) {
				UiText(
					text = if (count > 99) "99+" else count.toString(),
					style = UiTextStyle.Tiny,
					color = colors.onPrimary,
					maxLines = 1
				)
			}
		}
	}
}