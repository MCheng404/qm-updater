package com.qm.updater.ui.component

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.official.hostOf
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.ui.frontend.MorphProgressIndicator
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiInlineIconButton
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.isSystemApp

/** 可安装的更新项（更新页 / 搜索结果通用）。点击卡片查看包名与签名详情。 */
@Composable
fun UpdateCard(
	update: AppUpdate,
	onInstall: () -> Unit,
	onIgnore: (() -> Unit)? = null,
	modifier: Modifier = Modifier,
	onClick: (() -> Unit)? = null
) {
	val colors = frontendColors()
	// 官网待解析条目：包名可能是 `official.` 占位，改为展示官网域名；版本未知时显示「待下载识别」
	val packageText = if (isSyntheticOfficialPackage(update.packageName)) {
		hostOf(update.officialUrl).ifBlank { update.packageName }
	} else {
		update.packageName
	}
	val targetVersionText = if (update.metadataPending && update.version.isBlank()) {
		stringResource(R.string.official_version_pending)
	} else {
		update.version
	}
	UiCard(modifier = modifier.fillMaxWidth(), onClick = onClick) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically
		) {
			UpdateIcon(update)
			Spacer(Modifier.width(14.dp))

			Column(
				modifier = Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(3.dp)
			) {
				UiText(
					text = update.name.ifEmpty { packageText },
					style = UiTextStyle.Body,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				Row(verticalAlignment = Alignment.CenterVertically) {
					SourceBadge(update.source)
					Spacer(Modifier.width(6.dp))
					UiText(
						text = packageText,
						style = UiTextStyle.Caption,
						color = colors.secondaryText,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						modifier = Modifier.weight(1f, fill = false)
					)
				}
				Row(verticalAlignment = Alignment.CenterVertically) {
					VersionChip(update.oldVersion.ifEmpty { "?" })
					UiText(
						text = "  →  ",
						style = UiTextStyle.Tiny,
						color = colors.secondaryText
					)
					VersionChip(targetVersionText)
				}
			}

			Spacer(Modifier.width(8.dp))

			if (onIgnore != null) {
				UiInlineIconButton(onClick = onIgnore) {
					UiIcon(
						imageVector = Icons.Rounded.Block,
						contentDescription = stringResource(R.string.ignore_version),
						tint = colors.secondaryText,
						size = 20.dp
					)
				}
			}

			InstallAction(update, onInstall)
		}
	}
}

/**
 * 安装动作区。
 *
 * 下载中：androidx graphics-shapes 的形变指示器（八角星 ↔ 圆 随进度形变）；
 * 空闲：下载按钮。
 */
@Composable
private fun InstallAction(update: AppUpdate, onInstall: () -> Unit) {
	if (update.isInstalling) {
		val fraction = if (update.total > 0L) {
			(update.progress.toFloat() / update.total.toFloat()).coerceIn(0f, 1f)
		} else {
			null
		}
		if (fraction != null) {
			MorphProgressIndicator(
				progress = fraction,
				modifier = Modifier.padding(horizontal = 10.dp).size(28.dp),
				color = frontendColors().primary
			)
		} else {
			val transition = rememberInfiniteTransition(label = "InstallMorph")
			val indeterminate by transition.animateFloat(
				initialValue = 0f,
				targetValue = 1f,
				animationSpec = infiniteRepeatable(animation = tween(900), repeatMode = RepeatMode.Reverse),
				label = "InstallMorphProgress"
			)
			MorphProgressIndicator(
				progress = indeterminate,
				modifier = Modifier.padding(horizontal = 10.dp).size(28.dp),
				color = frontendColors().primary
			)
		}
	} else {
		UiInlineIconButton(onClick = onInstall) {
			UiIcon(
				imageVector = Icons.Rounded.Download,
				contentDescription = stringResource(R.string.install_cd),
				tint = frontendColors().primary,
				size = 22.dp
			)
		}
	}
}

/** 已安装应用项；点击卡片查看包名与签名详情，点击操作按钮切换「忽略」。 */
@Composable
fun InstalledCard(
	app: AppInstalled,
	modifier: Modifier = Modifier,
	onClick: (() -> Unit)? = null,
	onIgnore: () -> Unit
) {
	// 系统应用判定带缓存（AppInfoCache），逐项调用不会产生跨进程查询
	val context = LocalContext.current
	val colors = frontendColors()
	UiCard(modifier = modifier.fillMaxWidth(), onClick = onClick) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically
		) {
			InstalledIcon(app)
			Spacer(Modifier.width(14.dp))

			Column(
				modifier = Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(3.dp)
			) {
				UiText(
					text = app.name.ifEmpty { app.packageName },
					style = UiTextStyle.Body,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				UiText(
					text = app.packageName,
					style = UiTextStyle.Caption,
					color = colors.secondaryText,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)

				// 补上版本与系统应用标记：只看得到名字和包名时，
				// 用户无法判断「是不是同一个应用」「是不是系统自带」。
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(6.dp)
				) {
					UiText(
						text = stringResource(
							R.string.app_version_line,
							app.version.ifBlank { "?" }
						),
						style = UiTextStyle.Tiny,
						color = colors.secondaryText,
						maxLines = 1
					)
					if (context.isSystemApp(app.packageName)) {
						UiText(
							text = stringResource(R.string.app_tag_system),
							style = UiTextStyle.Tiny,
							color = colors.primary
						)
					}
				}
				// 签名摘要：直接展示 SHA-256 前缀，点击卡片可查看完整指纹并复制
				if (app.signatureSha256.isNotBlank()) {
					UiText(
						text = stringResource(R.string.app_signature_line, app.signatureSha256.take(16)),
						style = UiTextStyle.Tiny,
						color = colors.secondaryText,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
				}
			}

			Spacer(Modifier.width(6.dp))

			Row(
				horizontalArrangement = Arrangement.spacedBy(6.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				UiInlineIconButton(
					onClick = { openAppSystemSettings(context, app.packageName) },
					size = 40.dp
				) {
					UiIcon(
						imageVector = Icons.Rounded.Settings,
						contentDescription = stringResource(R.string.app_system_settings),
						tint = colors.secondaryText,
						size = 19.dp
					)
				}
				UiInlineIconButton(onClick = onIgnore, size = 40.dp) {
					UiIcon(
						imageVector = if (app.ignored) Icons.Rounded.Delete else Icons.Rounded.Block,
						contentDescription = stringResource(
								if (app.ignored) R.string.unignore_cd else R.string.ignore_cd
							),
						tint = if (app.ignored) colors.error else colors.secondaryText,
						size = 20.dp
					)
				}
			}
		}
	}
}

/** 打开指定应用的系统「应用信息」设置页；部分 ROM 没有独立详情页时回落到系统设置首页。 */
private fun openAppSystemSettings(context: Context, packageName: String) {
	val detailsIntent = Intent(
		Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
		Uri.fromParts("package", packageName, null)
	).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
	runCatching {
		context.startActivity(detailsIntent)
	}.recoverCatching {
		context.startActivity(
			Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		)
	}.onFailure {
		Log.w("AppCards", "无法打开应用系统设置: $packageName", it)
	}
}

/**
 * 更新项（按应用归并版）。
 *
 * 一个应用只占一行；若同一应用在多个来源都有更新，则在版本号下方给出可点击切换的来源徽章，
 * 而不是把它拆成多条列表项。默认选中「推荐度最高」的候选（见 [groupByPackage] 的排序）。
 */
@Composable
fun UpdateGroupCard(
	candidates: List<AppUpdate>,
	onInstall: (AppUpdate) -> Unit,
	onIgnore: (AppUpdate) -> Unit,
	modifier: Modifier = Modifier,
	onClick: ((AppUpdate) -> Unit)? = null,
	sourcesAlwaysExpanded: Boolean = false
) {
	if (candidates.isEmpty()) return
	val packageName = candidates.first().packageName
	val context = LocalContext.current
	val colors = frontendColors()

	// 标题必须取「设备上真实的安装名」，不能用候选自带的 name ——
	// 各来源对同一应用的命名不一致（实测 Play 叫 "Microsoft Edge Canary"、ApkMirror 叫 "Edge Canary"），
	// 直接用候选名会导致切换来源时标题跟着跳变。
	val installedName = remember(packageName) {
		runCatching {
			context.packageManager
				.getApplicationLabel(context.packageManager.getApplicationInfo(packageName, 0))
				.toString()
		}.getOrNull()
	}
	val title = installedName?.takeIf { it.isNotBlank() }
		?: candidates.first().name.ifEmpty { packageName }

	// 记住每个应用选中的来源，滚动往返不丢失
	var selectedIndex by rememberSaveable(packageName) { mutableIntStateOf(0) }
	val index = selectedIndex.coerceIn(0, candidates.lastIndex)
	val selected = candidates[index]

	// 安装中的状态可能属于任意一个候选（用户可能切换后再装），优先展示它
	val active = candidates.firstOrNull { it.isInstalling } ?: selected

	UiCard(
		modifier = modifier.fillMaxWidth(),
		onClick = onClick?.let { callback -> { callback(selected) } }
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically
		) {
			UpdateIcon(selected)
			Spacer(Modifier.width(14.dp))

			Column(
				modifier = Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(4.dp)
			) {
				UiText(
					text = title,
					style = UiTextStyle.Body,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				UiText(
					text = packageName,
					style = UiTextStyle.Caption,
					color = colors.secondaryText,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				// weight(fill = false)：两个版本标签按比例共享行宽，各自超出时自己省略，
				// 而不是把对方挤出卡片外（GMS 那种超长版本号曾导致整卡布局崩坏）。
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = Alignment.CenterVertically
				) {
					VersionChip(
						text = selected.oldVersion.ifEmpty { "?" },
						modifier = Modifier.weight(1f, fill = false)
					)
					UiText(
						text = "  →  ",
						style = UiTextStyle.Tiny,
						color = colors.secondaryText
					)
					VersionChip(
						text = if (selected.metadataPending && selected.version.isBlank()) {
							stringResource(R.string.official_version_pending)
						} else {
							selected.version
						},
						modifier = Modifier.weight(1f, fill = false)
					)
				}
				SourceSelector(
					candidates = candidates,
					selectedIndex = index,
					onSelect = { selectedIndex = it },
					alwaysExpanded = sourcesAlwaysExpanded
				)
			}

			Spacer(Modifier.width(8.dp))

			UiInlineIconButton(onClick = { onIgnore(selected) }) {
				UiIcon(
					imageVector = Icons.Rounded.Block,
					contentDescription = stringResource(R.string.ignore_version),
					tint = colors.secondaryText,
					size = 20.dp
				)
			}

			InstallAction(active) { onInstall(selected) }
		}
	}
}

/**
 * 来源选择器：列出该应用所有可用来源，点击切换。
 * 只有一个来源时退化为普通来源角标，不占用额外空间。
 */
@Composable
private fun SourceSelector(
	candidates: List<AppUpdate>,
	selectedIndex: Int,
	onSelect: (Int) -> Unit,
	alwaysExpanded: Boolean = false
) {
	val colors = frontendColors()
	val selected = candidates.getOrNull(selectedIndex) ?: candidates.first()
	if (candidates.size == 1) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			SourceBadge(selected.source)
			Spacer(Modifier.width(6.dp))
			UiText(
				text = selected.source.name,
				style = UiTextStyle.Tiny,
				color = colors.secondaryText
			)
		}
		return
	}

	// 用户手动展开状态：按包名记住，滚动往返不丢失；「始终展开」开启时强制展开
	var manualExpanded by rememberSaveable(selected.packageName) { mutableStateOf(false) }
	val expanded = alwaysExpanded || manualExpanded

	Column(modifier = Modifier.fillMaxWidth()) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically
		) {
			SourceBadge(selected.source, size = 16.dp)
			Spacer(Modifier.width(6.dp))
			UiText(
				text = selected.source.name,
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f, fill = false)
			)
			Spacer(Modifier.width(6.dp))
			// 「共 N 个来源」从静态文字改为展开按钮；展开后显示该应用全部来源的完整列表。
			Row(
				modifier = Modifier
					.clip(RoundedCornerShape(50))
					.background(colors.chipContainer)
					.then(
						if (alwaysExpanded) Modifier else Modifier.clickable { manualExpanded = !manualExpanded }
					)
					.padding(horizontal = 8.dp, vertical = 4.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				UiText(
					text = sourceLabel(candidates.size),
					style = UiTextStyle.Tiny,
					color = colors.secondaryText,
					maxLines = 1
				)
				Spacer(Modifier.width(2.dp))
				UiIcon(
					imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
					contentDescription = stringResource(
						if (expanded) R.string.source_list_collapse else R.string.source_list_expand
					),
					tint = colors.secondaryText,
					size = 15.dp
				)
			}
		}

		AnimatedVisibility(
			visible = expanded,
			enter = expandVertically(spring(dampingRatio = 0.88f, stiffness = 420f)) + fadeIn(tween(150)),
			exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 480f)) + fadeOut(tween(120))
		) {
			Column(
				modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
				verticalArrangement = Arrangement.spacedBy(2.dp)
			) {
				candidates.forEachIndexed { index, candidate ->
					val isSelected = index == selectedIndex
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.clip(RoundedCornerShape(10.dp))
							.background(if (isSelected) colors.accentContainer else Color.Transparent)
							.clickable { onSelect(index) }
							.padding(horizontal = 6.dp, vertical = 5.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						SourceBadge(candidate.source, size = 16.dp)
						Spacer(Modifier.width(8.dp))
						Column(modifier = Modifier.weight(1f)) {
							UiText(
								text = candidate.source.name,
								style = UiTextStyle.Tiny,
								color = if (isSelected) colors.primary else colors.onSurface,
								maxLines = 1,
								overflow = TextOverflow.Ellipsis
							)
							if (candidate.version.isNotBlank()) {
								UiText(
									text = candidate.version,
									style = UiTextStyle.Tiny,
									color = colors.secondaryText,
									maxLines = 1,
									overflow = TextOverflow.Ellipsis
								)
							}
						}
						if (isSelected) {
							UiIcon(
								imageVector = Icons.Rounded.Check,
								contentDescription = null,
								tint = colors.primary,
								size = 16.dp
							)
						}
					}
				}
			}
		}
	}
}

/**
 * 「共 3 个来源」。
 * 只报数量、不重复来源名：选中项已由高亮徽章表达，带上名字会被卡片宽度截断成
 * 「ApkMirror · 共 3 …」（实测）。
 */
@Composable
private fun sourceLabel(total: Int): String = pluralStringResource(R.plurals.source_with_count, total, total)