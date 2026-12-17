package com.qm.updater.ui.frontend

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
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

		UiFrontend.LIQUID_GLASS -> GlasmioListRow(
			title = title,
			subtitle = summary,
			modifier = modifier,
			enabled = enabled,
			trailing = {
				GlasmioSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
			}
		)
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

		UiFrontend.LIQUID_GLASS -> GlasmioListRow(
			title = title,
			subtitle = summary,
			leading = leading,
			onClick = if (enabled) onClick else null,
			enabled = enabled,
			modifier = modifier
		)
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
			GlasmioListRow(
				title = title,
				subtitle = summary,
				detail = items.getOrNull(safeIndex).orEmpty(),
				modifier = modifier,
				enabled = enabled,
				onClick = if (enabled) ({ show = true }) else null
			)
			if (show) {
				GlasmioOptionDialog(
					title = title,
					items = items,
					selectedIndex = safeIndex,
					onSelect = {
						onSelectedIndexChange(it)
						show = false
					},
					onDismiss = { show = false }
				)
			}
		}
	}
}

/** Glass 前端的下拉选项弹窗。 */
@Composable
private fun GlasmioOptionDialog(
	title: String,
	items: List<String>,
	selectedIndex: Int,
	onSelect: (Int) -> Unit,
	onDismiss: () -> Unit
) {
	val colors = frontendColors()
	Dialog(onDismissRequest = onDismiss) {
		Surface(
			shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
			color = colors.surface,
			tonalElevation = 6.dp
		) {
			Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
				UiText(
					text = title,
					style = UiTextStyle.Heading,
					modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 8.dp)
				)
				GlasmioGroupedList(
					modifier = Modifier
						.fillMaxWidth()
						.heightIn(max = 420.dp)
						.verticalScroll(rememberScrollState())
				) {
					items.forEachIndexed { index, item ->
						GlasmioListRow(
							title = item,
							showTopSeparator = index > 0,
							onClick = { onSelect(index) },
							trailing = if (index == selectedIndex) {
								{ UiText("✓", style = UiTextStyle.Label, color = colors.primary) }
							} else {
								null
							}
						)
					}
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
	enabled: Boolean = true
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
			modifier = modifier
		)

		UiFrontend.LIQUID_GLASS -> Column(modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
			Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				UiText(text = title, style = UiTextStyle.Body, modifier = Modifier.weight(1f))
				if (!summary.isNullOrEmpty()) {
					UiText(
						text = summary,
						style = UiTextStyle.Sub,
						color = frontendColors().secondaryText
					)
				}
			}
			GlasmioSlider(
				value = value,
				onValueChange = onValueChange,
				modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
				valueRange = valueRange,
				enabled = enabled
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