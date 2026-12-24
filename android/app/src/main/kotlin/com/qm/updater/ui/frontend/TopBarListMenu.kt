package com.qm.updater.ui.frontend

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem

/**
 * 顶栏折叠菜单中的一项。
 *
 * [checked] 非空表示这是一个可开关的过滤项；[showProgress] 用于一键更新等带进度的条目。
 * [closeOnClick] 为 false 时点击后菜单保持展开，方便连续调整多个过滤开关。
 */
data class TopBarMenuAction(
	val title: String,
	val subtitle: String? = null,
	val checked: Boolean? = null,
	val closeOnClick: Boolean = true,
	val iconRes: Int? = null,
	val iconVector: ImageVector? = null,
	val iconTint: Color? = null,
	val showProgress: Boolean = false,
	val progress: Float? = null,
	val progressTrackColor: Color? = null,
	val progressColor: Color? = null,
	val onClick: () -> Unit
)

/**
 * 顶栏「列表按钮」：把搜索以外的右侧动作收进一个列表菜单。
 *
 * Miuix 使用 Material3 DropdownMenu 承载带开关/副标题的菜单行；
 * Liquid Glass 使用官方 GlasmioMenu，保留玻璃形变与勾选样式。
 */
@Composable
fun TopBarListMenu(
	actions: List<TopBarMenuAction>,
	modifier: Modifier = Modifier
) {
	if (actions.isEmpty()) return
	val colors = frontendColors()
	val contentDescription = stringResource(R.string.top_bar_more)
	var expanded by remember { mutableStateOf(false) }
	val shape = RoundedCornerShape(22.dp)

	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> Box(modifier) {
			UiIconButton(onClick = { expanded = true }) {
				UiIcon(
					imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
					contentDescription = contentDescription,
					tint = colors.onSurface,
					size = 22.dp
				)
			}
			DropdownMenu(
				expanded = expanded,
				onDismissRequest = { expanded = false },
				modifier = Modifier.widthIn(min = 236.dp, max = 308.dp),
				shape = shape,
				containerColor = colors.cardContainer,
				tonalElevation = 0.dp,
				shadowElevation = 8.dp,
				border = BorderStroke(0.8.dp, colors.divider)
			) {
				actions.forEach { action ->
					MiuixTopBarMenuRow(
						action = action,
						onClick = {
							if (action.closeOnClick) expanded = false
							action.onClick()
						}
					)
				}
			}
		}

		UiFrontend.LIQUID_GLASS -> {
			Box(modifier) {
				GlasmioMenu(
					expanded = expanded,
					onExpandedChange = { expanded = it },
					itemCount = actions.size,
					alignToAnchorStart = false,
					menuWidth = 232.dp,
					anchor = { open ->
						UiIconButton(onClick = open) {
							UiIcon(
								imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
								contentDescription = contentDescription,
								tint = colors.onSurface,
								size = 22.dp
							)
						}
					}
				) { backdrop, close ->
					actions.forEach { action ->
						GlasmioMenuItem(
							title = action.title,
							onClick = {
								if (action.closeOnClick) close()
								action.onClick()
							},
							checked = action.checked,
							backdrop = backdrop
						)
					}
				}
			}
		}
	}
}

@Composable
private fun MiuixTopBarMenuRow(
	action: TopBarMenuAction,
	onClick: () -> Unit
) {
	val colors = frontendColors()
	val leading: (@Composable () -> Unit)? = when {
		action.showProgress -> {
			{
				com.qm.updater.ui.component.UpdateAllProgressRing(
					progress = action.progress,
					color = action.progressColor ?: colors.primary,
					trackColor = action.progressTrackColor ?: colors.divider,
					modifier = Modifier.size(20.dp),
					strokeWidth = 2.dp
				)
			}
		}

		action.iconRes != null -> {
			{
				Icon(
					painter = painterResource(action.iconRes),
					contentDescription = null,
					modifier = Modifier.size(20.dp),
					tint = action.iconTint ?: colors.onSurface
				)
			}
		}

		action.iconVector != null -> {
			{
				UiIcon(
					imageVector = action.iconVector,
					contentDescription = null,
					tint = action.iconTint ?: colors.onSurface,
					size = 20.dp
				)
			}
		}

		else -> null
	}

	Row(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(14.dp))
			.clickable(onClick = onClick)
			.padding(horizontal = 12.dp, vertical = 10.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		if (leading != null) {
			leading()
			Spacer(Modifier.width(10.dp))
		}
		Column(Modifier.weight(1f)) {
			UiText(
				text = action.title,
				style = UiTextStyle.Body,
				color = colors.onSurface,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			if (!action.subtitle.isNullOrBlank()) {
				UiText(
					text = action.subtitle,
					style = UiTextStyle.Tiny,
					color = colors.secondaryText,
					modifier = Modifier.padding(top = 1.dp),
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
			}
		}
		if (action.checked != null) {
			Spacer(Modifier.width(8.dp))
			UiSwitch(
				checked = action.checked,
				onCheckedChange = { onClick() }
			)
		}
	}
}
