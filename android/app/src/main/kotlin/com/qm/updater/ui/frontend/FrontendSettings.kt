package com.qm.updater.ui.frontend

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioListRowText
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem
import io.github.neoruaa.glasmio.ui.GlasmioSectionTitle
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference

/**
 * 设置页专用控件：分组、标题、开关行、箭头行、下拉行、滑块行。
 * 同一份设置页代码，在 Miuix 下呈现为 Miuix Preference，在 Liquid Glass 下呈现为 iOS 分组列表。
 */

@Composable
fun UiSectionTitle(text: String, modifier: Modifier = Modifier) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> SmallTitle(text = text, modifier = modifier)
		UiFrontend.LIQUID_GLASS -> GlasmioSectionTitle(
			title = text,
			modifier = modifier.padding(start = 10.dp, top = 14.dp, bottom = 2.dp)
		)
	}
}

@Composable
fun UiGroup(
	modifier: Modifier = Modifier,
	content: @Composable ColumnScope.() -> Unit
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> {
			val opacity = LocalCardOpacity.current
			MiuixCard(
				modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
				colors = MiuixCardDefaults.defaultColors(
					color = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = opacity),
					contentColor = MiuixTheme.colorScheme.onSurfaceContainer
				),
				content = content
			)
		}

		UiFrontend.LIQUID_GLASS -> GlasmioGroupedList(
			modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
			content = content
		)
	}
}

@Composable
private fun GlassRowTitle(text: String) {
	GlasmioListRowText(
		text = text,
		modifier = Modifier.fillMaxWidth(),
		maxLines = 2
	)
}

@Composable
private fun GlassRowSubtitle(text: String, maxLines: Int) {
	GlasmioListRowText(
		text = text,
		modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
		secondary = true,
		maxLines = maxLines
	)
}

@Composable
fun UiSwitchRow(
	title: String,
	checked: Boolean,
	onCheckedChange: (Boolean) -> Unit,
	modifier: Modifier = Modifier,
	summary: String? = null,
	enabled: Boolean = true
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> SwitchPreference(
			title = title,
			summary = summary.orEmpty(),
			checked = checked,
			enabled = enabled,
			onCheckedChange = onCheckedChange,
			modifier = modifier
		)

		UiFrontend.LIQUID_GLASS -> {
			val summaryText = summary?.takeIf { it.isNotBlank() }
			if (summaryText == null) {
				GlasmioListRow(
					title = title,
					modifier = modifier,
					enabled = enabled,
					trailing = {
						GlasmioSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
					}
				)
			} else {
				GlasmioListRow(
					titleContent = { GlassRowTitle(title) },
					modifier = modifier,
					subtitleContent = { GlassRowSubtitle(summaryText, maxLines = 3) },
					enabled = enabled,
					trailing = {
						GlasmioSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
					}
				)
			}
		}
	}
}

@Composable
fun UiArrowRow(
	title: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	summary: String? = null,
	enabled: Boolean = true,
	leading: (@Composable () -> Unit)? = null
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> ArrowPreference(
			title = title,
			summary = summary.orEmpty(),
			onClick = onClick,
			enabled = enabled,
			startAction = leading,
			modifier = modifier
		)

		UiFrontend.LIQUID_GLASS -> {
			val summaryText = summary?.takeIf { it.isNotBlank() }
			if (summaryText == null) {
				GlasmioListRow(
					title = title,
					modifier = modifier,
					leading = leading,
					onClick = if (enabled) onClick else null,
					enabled = enabled
				)
			} else {
				GlasmioListRow(
					titleContent = { GlassRowTitle(title) },
					modifier = modifier,
					subtitleContent = { GlassRowSubtitle(summaryText, maxLines = 3) },
					leading = leading,
					onClick = if (enabled) onClick else null,
					enabled = enabled
				)
			}
		}
	}
}

/**
 * 下拉选择行。
 *
 * Miuix：WindowDropdownPreference；Liquid Glass：点击弹出分组式玻璃选项列表。
 */
@Composable
fun UiDropdownRow(
	title: String,
	items: List<String>,
	selectedIndex: Int,
	onSelectedIndexChange: (Int) -> Unit,
	modifier: Modifier = Modifier,
	summary: String? = null,
	enabled: Boolean = true
) {
	val safeIndex = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
	val selectedLabel = items.getOrNull(safeIndex).orEmpty()
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> WindowDropdownPreference(
			title = title,
			summary = summary.orEmpty(),
			items = items,
			selectedIndex = safeIndex,
			enabled = enabled,
			onSelectedIndexChange = onSelectedIndexChange,
			modifier = modifier
		)

		UiFrontend.LIQUID_GLASS -> {
			var show by remember { mutableStateOf(false) }
			// 默认 238dp 在长选项（如 APKMirror / 镜像线路名）下容易把文字省略得过多；
			// 在屏幕宽度允许范围内加宽菜单，同时保留左右安全边距。
			val menuWidth = minOf(LocalConfiguration.current.screenWidthDp.dp - 32.dp, 320.dp)
			// 官方 GlasmioMenu：菜单从行锚点形变展开，选项用 GlasmioMenuItem 带 checkmark 呈现
			GlasmioMenu(
				expanded = show,
				onExpandedChange = { if (enabled) show = it },
				itemCount = items.size,
				modifier = Modifier.fillMaxWidth(),
				alignToAnchorStart = true,
				menuWidth = menuWidth,
				anchor = { open ->
					BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
						// GlasmioListRow 的 detail 是单行无宽度约束布局：当前选项很长时会抢占整行，
						// 把左侧标题/说明挤成一字一行，导致整张卡片异常高。
						// 这里改为受控宽度的 trailing 文本，超长省略，同时限制说明最多两行。
						val valueMaxWidth = (maxWidth * 0.36f).coerceIn(72.dp, 132.dp)
						val subtitleText = summary?.takeIf { it.isNotBlank() }
						val subtitleContent: (@Composable () -> Unit)? = if (subtitleText == null) {
							null
						} else {
							{ GlassRowSubtitle(subtitleText, maxLines = 2) }
						}
						val valueContent: (@Composable () -> Unit)? = if (selectedLabel.isBlank()) {
							null
						} else {
							{
								GlasmioListRowText(
									text = selectedLabel,
									modifier = Modifier.widthIn(max = valueMaxWidth),
									secondary = true,
									textAlign = TextAlign.End,
									maxLines = 1
								)
							}
						}
						GlasmioListRow(
							titleContent = { GlassRowTitle(title) },
							modifier = Modifier.fillMaxWidth(),
							subtitleContent = subtitleContent,
							onClick = if (enabled) open else null,
							trailing = valueContent,
							enabled = enabled,
							showDisclosure = true
						)
					}
				}
			) { backdrop, close ->
				items.forEachIndexed { index, item ->
					GlasmioMenuItem(
						title = item,
						onClick = {
							onSelectedIndexChange(index)
							close()
						},
						checked = index == safeIndex,
						backdrop = backdrop
					)
				}
			}
		}
	}
}

@Composable
fun UiSliderRow(
	title: String,
	value: Float,
	onValueChange: (Float) -> Unit,
	modifier: Modifier = Modifier,
	summary: String? = null,
	valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
	steps: Int = 0,
	enabled: Boolean = true,
	onValueChangeFinished: (() -> Unit)? = null
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> SliderPreference(
			value = value,
			onValueChange = onValueChange,
			title = title,
			summary = summary.orEmpty(),
			valueRange = valueRange,
			steps = steps,
			enabled = enabled,
			modifier = modifier,
			onValueChangeFinished = onValueChangeFinished
		)

		UiFrontend.LIQUID_GLASS -> Column(modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
			Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				UiText(
					text = title,
					style = UiTextStyle.Body,
					modifier = Modifier.weight(1f),
					maxLines = 2,
					overflow = TextOverflow.Ellipsis
				)
				if (!summary.isNullOrEmpty()) {
					UiText(
						text = summary,
						style = UiTextStyle.Sub,
						color = frontendColors().secondaryText,
						modifier = Modifier.padding(start = 8.dp).widthIn(max = 132.dp),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
				}
			}
			GlasmioSlider(
				value = value,
				onValueChange = onValueChange,
				modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
				valueRange = valueRange,
				enabled = enabled,
				onValueChangeFinished = onValueChangeFinished
			)
		}
	}
}

/** 分组下方的灰色说明文字。 */
@Composable
fun UiNote(text: String, modifier: Modifier = Modifier) {
	UiText(
		text = text,
		style = UiTextStyle.Tiny,
		color = frontendColors().secondaryText,
		modifier = modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 8.dp)
	)
}

@Composable
fun UiDivider(modifier: Modifier = Modifier) {
	HorizontalDivider(modifier = modifier, color = frontendColors().divider)
}