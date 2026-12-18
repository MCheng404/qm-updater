package com.qm.updater.ui.component

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.ui.Link
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDialog
import com.qm.updater.ui.frontend.UiProgressBar
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.viewmodel.SelfUpdateState

/**
 * 应用自身更新悬浮弹窗（Miuix / Liquid Glass 双前端共用）。
 *
 * 全部控件走 Ui* 抽象：Miuix 下呈现为 OverlayDialog + Miuix 卡片，
 * Liquid Glass 下呈现为 GlasmioAlertDialog 毛玻璃弹窗 + GlasmioCard，
 * 颜色统一取自 [frontendColors]，不直接引用任一设计系统的色板。
 *
 * 内容包含：应用图标与版本流转、更新日志（Markdown 原生排版）、
 * 下载/安装进度以及立即更新 / 暂停 / 继续 / 取消操作。
 */
@Composable
fun SelfUpdateDialogHost(
	state: SelfUpdateState,
	onDismiss: () -> Unit,
	onStartOrResume: (UriHandler) -> Unit,
	onPause: () -> Unit,
	onCancel: () -> Unit
) {
	val update = state.update
	if (!state.dialogVisible || update == null) return
	val context = LocalContext.current
	val uriHandler = LocalUriHandler.current
	val colors = frontendColors()
	val packageSize = (update.link as? Link.Url)?.size ?: 0L

	UiDialog(
		title = stringResource(R.string.self_update_dialog_title, update.version),
		summary = stringResource(R.string.self_update_dialog_summary, update.oldVersion, update.version),
		onDismissRequest = onDismiss
	) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.verticalScroll(rememberScrollState())
				.padding(top = 4.dp),
			verticalArrangement = Arrangement.spacedBy(10.dp)
		) {
			// ① 应用信息与版本流转
			UiCard(
				modifier = Modifier.fillMaxWidth(),
				contentPadding = PaddingValues(14.dp)
			) {
				Row(verticalAlignment = Alignment.CenterVertically) {
					AppIcon(packageName = context.packageName, size = 54.dp)
					Spacer(Modifier.width(14.dp))
					Column(
						modifier = Modifier.weight(1f),
						verticalArrangement = Arrangement.spacedBy(4.dp)
					) {
						UiText(
							text = stringResource(R.string.about_brand),
							style = UiTextStyle.Body,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis
						)
						Row(
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(6.dp)
						) {
							SelfUpdateVersionChip(text = update.oldVersion)
							UiText(
								text = "→",
								style = UiTextStyle.Tiny,
								color = colors.secondaryText
							)
							SelfUpdateVersionChip(text = update.version, highlighted = true)
						}
						if (packageSize > 0L) {
							UiText(
								text = stringResource(
									R.string.self_update_package_size,
									Formatter.formatShortFileSize(context, packageSize)
								),
								style = UiTextStyle.Tiny,
								color = colors.secondaryText
							)
						}
					}
				}
			}

			// ② 下载 / 安装进度与控制
			if (state.installing) {
				UiCard(
					modifier = Modifier.fillMaxWidth(),
					contentPadding = PaddingValues(14.dp)
				) {
					val fraction = if (state.total > 0L) {
						(state.progress.toFloat() / state.total.toFloat()).coerceIn(0f, 1f)
					} else {
						0f
					}
					UiProgressBar(
						progress = fraction,
						modifier = Modifier.fillMaxWidth(),
						indeterminate = !state.paused && state.total <= 0L
					)
					UiText(
						text = selfUpdateProgressText(state, context),
						style = UiTextStyle.Caption,
						color = if (state.paused) colors.primary else colors.secondaryText,
						modifier = Modifier.padding(top = 8.dp)
					)
					Row(
						modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
						horizontalArrangement = Arrangement.spacedBy(10.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						if (state.downloading) {
							if (state.paused) {
								UiButton(
									onClick = { onStartOrResume(uriHandler) },
									modifier = Modifier.weight(1f)
								) {
									UiText(
										text = stringResource(R.string.install_resume),
										style = UiTextStyle.Label,
										color = colors.onPrimary
									)
								}
							} else {
								UiTextButton(
									text = stringResource(R.string.install_pause),
									onClick = onPause,
									modifier = Modifier.weight(1f)
								)
							}
						}
						UiTextButton(
							text = stringResource(R.string.install_cancel),
							onClick = onCancel,
							modifier = if (state.downloading) Modifier.weight(1f) else Modifier.fillMaxWidth()
						)
					}
				}
			}

			// ③ 更新日志（Markdown）
			UiCard(
				modifier = Modifier.fillMaxWidth(),
				contentPadding = PaddingValues(14.dp)
			) {
				val title = stringResource(R.string.self_update_changelog)
				if (update.whatsNew.isBlank()) {
					UiText(
						text = title,
						style = UiTextStyle.Tiny,
						color = colors.secondaryText
					)
					UiText(
						text = stringResource(R.string.self_update_no_changelog),
						style = UiTextStyle.Caption,
						color = colors.secondaryText,
						modifier = Modifier.padding(top = 6.dp)
					)
				} else {
					ReleaseNotesSection(
						notes = update.whatsNew,
						title = title
					)
				}
			}

			// ④ 主操作按钮
			if (!state.installing) {
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.spacedBy(10.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					UiTextButton(
						text = stringResource(R.string.self_update_later),
						onClick = onDismiss,
						modifier = Modifier.weight(1f)
					)
					UiButton(
						onClick = { onStartOrResume(uriHandler) },
						modifier = Modifier.weight(1f)
					) {
						UiText(
							text = stringResource(R.string.self_update_now),
							style = UiTextStyle.Label,
							color = colors.onPrimary
						)
					}
				}
			}
		}
	}
}

@Composable
private fun SelfUpdateVersionChip(text: String, highlighted: Boolean = false) {
	val colors = frontendColors()
	UiText(
		text = text,
		style = UiTextStyle.Tiny,
		color = if (highlighted) colors.primary else colors.secondaryText,
		maxLines = 1,
		overflow = TextOverflow.Ellipsis,
		modifier = Modifier
			.clip(RoundedCornerShape(999.dp))
			.background(if (highlighted) colors.primary.copy(alpha = 0.14f) else colors.cardContainer)
			.padding(horizontal = 9.dp, vertical = 4.dp)
	)
}

@Composable
private fun selfUpdateProgressText(state: SelfUpdateState, context: Context): String {
	if (state.paused) return stringResource(R.string.self_update_paused)
	val hasTotal = state.total > 0L
	val percent = if (hasTotal) {
		((state.progress.toFloat() / state.total.toFloat()) * 100f).toInt().coerceIn(0, 100)
	} else {
		0
	}
	if (state.downloading) {
		return when {
			hasTotal -> stringResource(
				R.string.self_update_downloading_bytes,
				percent,
				Formatter.formatShortFileSize(context, state.progress),
				Formatter.formatShortFileSize(context, state.total)
			)
			state.progress > 0L -> stringResource(
				R.string.self_update_downloading_unknown,
				Formatter.formatShortFileSize(context, state.progress)
			)
			else -> stringResource(R.string.self_update_downloading)
		}
	}
	return if (hasTotal) {
		stringResource(R.string.self_update_installing_progress, percent)
	} else {
		stringResource(R.string.self_update_installing)
	}
}