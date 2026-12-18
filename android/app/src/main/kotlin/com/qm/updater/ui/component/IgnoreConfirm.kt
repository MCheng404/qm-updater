package com.qm.updater.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiDialog
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors

/**
 * 「忽略」的二次确认弹窗。
 *
 * 抽成公共组件的原因：应用页忽略的是**已安装应用**，更新页忽略的是**某个版本**，
 * 两处文案不同但交互完全一致。之前只有应用页有确认、更新页点了就直接忽略，
 * 设置里那个「忽略前确认」开关在更新页等于没生效。
 */
@Composable
fun IgnoreConfirmDialog(
	name: String,
	onConfirm: () -> Unit,
	onDismiss: () -> Unit
) {
	val colors = frontendColors()
	UiDialog(
		title = stringResource(R.string.ignore_confirm_title),
		onDismissRequest = onDismiss
	) {
		Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
			UiText(
				text = stringResource(R.string.ignore_confirm_summary, name),
				style = UiTextStyle.Caption,
				color = colors.secondaryText
			)
			UiButton(
				onClick = { onConfirm(); onDismiss() },
				modifier = Modifier.fillMaxWidth()
			) {
				UiText(
					text = stringResource(R.string.ignore_confirm_ok),
					style = UiTextStyle.Label,
					color = colors.onPrimary
				)
			}
			UiButton(
				onClick = onDismiss,
				modifier = Modifier.fillMaxWidth()
			) {
				UiText(
					text = stringResource(R.string.close),
					style = UiTextStyle.Label,
					color = colors.onPrimary
				)
			}
		}
	}
}