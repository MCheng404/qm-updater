package com.qm.updater.ui.component

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.ApkCache
import com.qm.updater.util.appLabelCached
import com.qm.updater.util.cachedAppLabel
import com.qm.updater.util.cachedSystemApp
import com.qm.updater.util.isSystemApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 可安装的更新项（更新页 / 搜索结果通用）。点击卡片查看包名与签名详情。 */
@Composable
fun UpdateCard(
	update: AppUpdate,
	onInstall: () -> Unit,
	onIgnore: (() -> Unit)? = null,
	modifier: Modifier = Modifier,
	onClick: (() -> Unit)? = null,
	onCancel: (() -> Unit)? = null,
	onPauseToggle: (() -> Unit)? = null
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
	// 下载 / 安装进行中：卡片切换为专用形态（应用名 + 进度条 + 下载提示 + 正在更新版本 + 按钮），
	// 隐藏来源与包名，并且不再响应点击（不弹出包名/签名详情浮层）。
	if (update.isInstalling) {
		DownloadingUpdateCard(
			title = update.name.ifEmpty { packageText },
			versionText = targetVersionText,
			update = update,
			modifier = modifier,
			onPauseToggle = onPauseToggle,
			onCancel = onCancel
		)
		return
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
						contentDescription = stringResource(R.string.ignore_cd),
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
 * 下载 / 安装进行中的专用卡片形态。
 *
 * 结构（自上而下）：应用名称 → 进度条 → 下载提示（百分比 / 已下载大小 / 暂停态）→
 * 「正在更新 xxx 版本」→ 暂停/继续、取消按钮。
 * 不渲染来源徽章、来源选择器与包名，也不接收外层 `onClick`，因此无法展开包名/签名详情浮层。
 */
@Composable
private fun DownloadingUpdateCard(
	title: String,
	versionText: String,
	update: AppUpdate,
	modifier: Modifier = Modifier,
	onPauseToggle: (() -> Unit)?,
	onCancel: (() -> Unit)?
) {
	val colors = frontendColors()
	val fraction: Float? = if (update.total > 0L) {
		(update.progress.toFloat() / update.total.toFloat()).coerceIn(0f, 1f)
	} else {
		null
	}
	val animatedFraction by animateFloatAsState(
		targetValue = fraction ?: 0f,
		animationSpec = tween(220),
		label = "downloadCardProgress"
	)
	val percent = fraction?.let { (animatedFraction * 100f).roundToInt().coerceIn(0, 100) }
	val hint = when {
		update.downloading && update.paused -> if (percent != null) {
			stringResource(R.string.download_card_hint_paused, percent)
		} else {
			stringResource(R.string.download_card_hint_paused_unknown)
		}

		update.downloading -> if (fraction != null && percent != null) {
			stringResource(
				R.string.download_card_hint_downloading,
				percent,
				ApkCache.format(update.progress),
				ApkCache.format(update.total)
			)
		} else if (update.progress > 0L) {
			stringResource(R.string.download_card_hint_downloading_unknown, ApkCache.format(update.progress))
		} else {
			stringResource(R.string.download_card_hint_connecting)
		}

		else -> if (percent != null) {
			stringResource(R.string.download_card_hint_installing_pct, percent)
		} else {
			stringResource(R.string.download_card_hint_installing)
		}
	}

	UiCard(modifier = modifier.fillMaxWidth(), onClick = null) {
		Column(
			modifier = Modifier.fillMaxWidth(),
			verticalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically
			) {
				UpdateIcon(update, size = 42.dp)
				Spacer(Modifier.width(12.dp))
				UiText(
					text = title,
					style = UiTextStyle.Body,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f)
				)
			}

			val barModifier = Modifier
				.fillMaxWidth()
				.height(6.dp)
				.clip(RoundedCornerShape(50))
			if (fraction != null) {
				LinearProgressIndicator(
					progress = { animatedFraction.coerceIn(0f, 1f) },
					modifier = barModifier,
					color = colors.primary,
					trackColor = colors.divider
				)
			} else {
				LinearProgressIndicator(
					modifier = barModifier,
					color = colors.primary,
					trackColor = colors.divider
				)
			}

			UiText(
				text = hint,
				style = UiTextStyle.Caption,
				color = if (update.downloading && update.paused) colors.primary else colors.secondaryText,
				maxLines = 2,
				overflow = TextOverflow.Ellipsis
			)

			UiText(
				text = stringResource(R.string.download_card_updating_version, versionText.ifBlank { "?" }),
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)

			if ((update.downloading && onPauseToggle != null) || onCancel != null) {
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
					verticalAlignment = Alignment.CenterVertically
				) {
					if (update.downloading && onPauseToggle != null) {
						UiTextButton(
							text = stringResource(
								if (update.paused) R.string.install_resume else R.string.install_pause
							),
							onClick = onPauseToggle
						)
					}
					if (onCancel != null) {
						UiTextButton(
							text = stringResource(R.string.install_cancel),
							onClick = onCancel
						)
					}
				}
			}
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
	// 系统应用判定带缓存（AppInfoCache），只读内存；未预热时异步补齐，绝不在组合阶段做 IPC
	val context = LocalContext.current
	val colors = frontendColors()
	val systemApp by produceState(
		initialValue = context.cachedSystemApp(app.packageName),
		key1 = app.packageName
	) {
		if (value == null) {
			value = withContext(Dispatchers.IO) { context.isSystemApp(app.packageName) }
		}
	}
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
					if (systemApp == true) {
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

/** 候选来源的稳定身份：用于在选择来源时跨刷新/跨来源重排保持选中项。 */
private fun AppUpdate.candidateKey(): String =
	"${source.name}|${versionCode}|${version}|${id}"

/**
 * 更新项（按应用归并版）。
 *
 * 一个应用只占一行；若同一应用在多个来源都有更新，则在版本号下方给出可点击切换的来源徽章，
 * 而不是把它拆成多条列表项。默认选中「推荐度最高」的候选（见 [groupByPackage] 的排序）。
 */
@Composable
fun UpdateGroupCard(
	group: UpdateGroup,
	onInstall: (AppUpdate) -> Unit,
	onIgnore: (AppUpdate) -> Unit,
	modifier: Modifier = Modifier,
	onClick: ((AppUpdate) -> Unit)? = null,
	sourcesAlwaysExpanded: Boolean = false,
	onCancel: ((AppUpdate) -> Unit)? = null,
	onPauseToggle: ((AppUpdate) -> Unit)? = null
) {
	val candidates = group.candidates
	if (candidates.isEmpty()) return
	val packageName = group.packageName
	val context = LocalContext.current
	val colors = frontendColors()

	// 标题必须取「设备上真实的安装名」，不能用候选自带的 name ——
	// 各来源对同一应用的命名不一致（实测 Play 叫 "Microsoft Edge Canary"、ApkMirror 叫 "Edge Canary"），
	// 直接用候选名会导致切换来源时标题跟着跳变。
	// 预热的显示名直接从内存缓存取；未预热时在 IO 线程查询，避免组合阶段阻塞主线程。
	val installedName by produceState<String?>(
		initialValue = cachedAppLabel(packageName),
		key1 = packageName
	) {
		if (value == null) {
			value = withContext(Dispatchers.IO) { context.appLabelCached(packageName) }
		}
	}
	val title = installedName?.takeIf { it.isNotBlank() }
		?: candidates.first().name.ifEmpty { packageName }

	// 记住每个应用手动选中的来源（按来源身份而非下标）：
	//  - 未手动选择时 selectedKey 为 null，始终跟随排序后的第一个候选（推荐度最高），
	//    这样新来源异步到达并排在前面时会立刻显示，而不是停留在旧的 index=0 来源；
	//  - 用户手动切换后记住候选身份，新候选插入/重排也不会让选择漂移到别的来源。
	var selectedKey by rememberSaveable(packageName) { mutableStateOf<String?>(null) }
	val rememberedIndex = selectedKey?.let { key ->
		candidates.indexOfFirst { it.candidateKey() == key }
	} ?: -1
	val index = (if (rememberedIndex >= 0) rememberedIndex else 0).coerceIn(0, candidates.lastIndex)
	val selected = candidates[index]

	// 安装中的状态可能属于任意一个候选（用户可能切换后再装），优先展示它
	val active = candidates.firstOrNull { it.isInstalling } ?: selected

	// 下载 / 安装进行中：切换为专用卡片形态；忽略来源、包名与点击详情
	if (active.isInstalling) {
		DownloadingUpdateCard(
			title = title,
			versionText = if (active.metadataPending && active.version.isBlank()) {
				stringResource(R.string.official_version_pending)
			} else {
				active.version
			},
			update = active,
			modifier = modifier,
			onPauseToggle = onPauseToggle?.let { cb -> { cb(active) } },
			onCancel = onCancel?.let { cb -> { cb(active) } }
		)
		return
	}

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
					onSelect = { pickedIndex ->
						candidates.getOrNull(pickedIndex)?.let { selectedKey = it.candidateKey() }
					},
					alwaysExpanded = sourcesAlwaysExpanded
				)
			}

			Spacer(Modifier.width(8.dp))

			// 进行中状态已在上方走专用卡片形态，这里渲染的是空闲卡片：显示「忽略」+ 安装按钮
			UiInlineIconButton(onClick = { onIgnore(selected) }) {
				UiIcon(
					imageVector = Icons.Rounded.Block,
					contentDescription = stringResource(R.string.ignore_cd),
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