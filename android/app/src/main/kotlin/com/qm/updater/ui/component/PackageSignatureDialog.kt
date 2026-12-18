package com.qm.updater.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.official.hostOf
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDialog
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.frontend.uiTextStyle
import com.qm.updater.util.getSignature
import com.qm.updater.util.toSha1
import com.qm.updater.util.toSha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 设备上某个已安装应用的包名 / 版本 / 签名证书摘要。 */
data class InstalledSignatureInfo(
	val packageName: String,
	val versionName: String,
	val versionCode: Long,
	val signatureSha256: String,
	val signatureSha1: String
)

/**
 * 读取已安装应用的包名、版本与签名证书摘要。
 *
 *  - Android 9+ 使用 `GET_SIGNING_CERTIFICATES`（`signingInfo`），旧版本回落到 `GET_SIGNATURES`；
 *  - 用 `getSignature()` 取原始证书字节后自行哈希，避免「取不到签名时把空字节的哈希当成签名」；
 *  - 应用未安装或读取失败返回 null（例如搜索出来但设备上还没装的应用）。
 */
fun readInstalledSignatureInfo(context: Context, packageName: String): InstalledSignatureInfo? = runCatching {
	val pm = context.packageManager
	val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
		pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
	} else {
		@Suppress("DEPRECATION")
		pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
	}
	val raw = info.getSignature()
	InstalledSignatureInfo(
		packageName = packageName,
		versionName = info.versionName.orEmpty(),
		versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			info.longVersionCode
		} else {
			@Suppress("DEPRECATION")
			info.versionCode.toLong()
		},
		signatureSha256 = if (raw.isEmpty()) "" else raw.toSha256(),
		signatureSha1 = if (raw.isEmpty()) "" else raw.toSha1()
	)
}.getOrNull()

/** 复制纯文本到系统剪贴板并弹出「已复制」提示（隐私弹窗与关于页共用）。 */
fun copyPlainText(context: Context, label: String, text: String) {
	val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
	clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
	Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
}

/**
 * 应用信息弹窗（双前端通用，点击应用卡片打开）。
 *
 * 布局（自上而下）：
 *  1. 头部卡片：应用图标 + 包名（点击复制）+ 来源徽标，以及「已安装版本 → 候选版本」的版本流转条；
 *  2. 应用信息：包名（占位包名显示为「待下载识别」）、官网地址（如有）；
 *  3. 签名校验：已安装签名的 SHA-256 / SHA-1（等宽字体展示，点击复制）；
 *  4. 更新候选：来源与版本、安装包文件 SHA-256、更新说明（原生排版 Markdown）；
 *  5. 底部说明。
 *
 * 相比旧版把十几个字段平铺成一列，这里按「身份 → 签名 → 候选版本」分组到独立卡片，
 * 并用图标和胶囊标签建立层级，长内容（哈希、说明）不再把其他字段挤在一起。
 */
@Composable
fun PackageSignatureDialog(
	packageName: String,
	update: AppUpdate? = null,
	onDismiss: () -> Unit
) {
	val context = LocalContext.current
	val colors = frontendColors()
	val synthetic = isSyntheticOfficialPackage(packageName)
	val loadState by produceState<Pair<Boolean, InstalledSignatureInfo?>>(
		initialValue = if (synthetic) true to null else false to null,
		packageName,
		synthetic
	) {
		value = if (synthetic) {
			true to null
		} else {
			true to withContext(Dispatchers.IO) { readInstalledSignatureInfo(context, packageName) }
		}
	}
	val loaded = loadState.first
	val installed = loadState.second
	val fallbackName = if (synthetic) hostOf(update?.officialUrl.orEmpty()).ifBlank { packageName } else packageName
	val title = update?.name?.ifBlank { fallbackName }
		?: installed?.packageName
		?: fallbackName
	val displayPackage = if (synthetic) stringResource(R.string.official_package_pending) else packageName

	UiDialog(
		title = title,
		summary = buildString {
			append(update?.source?.name ?: stringResource(R.string.signature_dialog_summary))
			update?.version?.takeIf { it.isNotBlank() }?.let { append(" · "); append(it) }
		},
		onDismissRequest = onDismiss
	) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.verticalScroll(rememberScrollState())
				.padding(top = 4.dp),
			verticalArrangement = Arrangement.spacedBy(10.dp)
		) {
			// ① 头部卡片：图标 + 包名 + 来源 + 版本流转
			UiCard(
				modifier = Modifier.fillMaxWidth(),
				contentPadding = PaddingValues(14.dp)
			) {
				Row(verticalAlignment = Alignment.CenterVertically) {
					if (update != null) {
						UpdateIcon(update = update, size = 54.dp)
					} else {
						AppIcon(packageName = packageName, size = 54.dp)
					}
					Spacer(Modifier.width(14.dp))
					Column(
						modifier = Modifier.weight(1f),
						verticalArrangement = Arrangement.spacedBy(3.dp)
					) {
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.then(
									if (!synthetic) {
										Modifier
											.clip(RoundedCornerShape(8.dp))
											.clickable {
												copyPlainText(
													context,
													context.getString(R.string.signature_package),
													packageName
												)
											}
									} else {
										Modifier
									}
								),
							verticalAlignment = Alignment.CenterVertically
						) {
							UiText(
								text = displayPackage,
								style = UiTextStyle.Sub,
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
								modifier = Modifier.weight(1f, fill = false)
							)
							if (!synthetic) {
								Spacer(Modifier.width(5.dp))
								UiIcon(
									imageVector = Icons.Rounded.ContentCopy,
									contentDescription = stringResource(R.string.copy_to_clipboard),
									tint = colors.primary,
									size = 14.dp
								)
							}
						}
						if (update != null) {
							Row(
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(5.dp)
							) {
								SourceBadge(source = update.source, size = 15.dp)
								UiText(
									text = update.source.name,
									style = UiTextStyle.Tiny,
									color = colors.secondaryText,
									maxLines = 1,
									overflow = TextOverflow.Ellipsis
								)
							}
						}
					}
				}

				Spacer(Modifier.height(12.dp))
				HorizontalDivider(color = colors.divider)
				Spacer(Modifier.height(10.dp))

				// 版本流转：已安装 → 候选
				val installedText = when {
					synthetic -> stringResource(R.string.signature_badge_not_installed)
					!loaded -> stringResource(R.string.signature_loading)
					installed != null -> stringResource(
						R.string.signature_badge_installed,
						installed.versionName.ifBlank { "?" },
						installed.versionCode
					)
					else -> stringResource(R.string.signature_badge_not_installed)
				}
				val candidateText = update?.let { candidate ->
					val versionLabel = if (candidate.metadataPending && candidate.version.isBlank()) {
						stringResource(R.string.official_version_pending)
					} else if (candidate.versionCode > 0L) {
						"${candidate.version} (${candidate.versionCode})"
					} else {
						candidate.version.ifBlank { stringResource(R.string.official_version_pending) }
					}
					stringResource(R.string.signature_badge_candidate, versionLabel)
				}
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(6.dp)
				) {
					VersionBadge(
						text = installedText,
						highlighted = installed != null,
						modifier = Modifier.weight(1f, fill = false)
					)
					if (candidateText != null) {
						UiIcon(
							imageVector = Icons.Rounded.ArrowForward,
							contentDescription = null,
							tint = colors.secondaryText,
							size = 14.dp
						)
						VersionBadge(
							text = candidateText,
							highlighted = true,
							modifier = Modifier.weight(1f, fill = false)
						)
					}
				}
			}

			// ② 应用信息
			SignatureSection(stringResource(R.string.signature_section_app)) {
				SignatureRow(
					label = stringResource(R.string.signature_package),
					value = displayPackage,
					copyable = !synthetic,
					showDivider = update?.officialUrl?.isNotBlank() == true
				)
				update?.officialUrl?.takeIf { it.isNotBlank() }?.let { officialUrl ->
					SignatureRow(
						label = stringResource(R.string.signature_official_url),
						value = officialUrl,
						copyable = true,
						showDivider = false
					)
				}
			}

			// ③ 签名校验：已安装签名摘要
			SignatureSection(stringResource(R.string.signature_section_signature)) {
				when {
					synthetic && update?.metadataPending == true -> SignatureRow(
						label = stringResource(R.string.official_pending_note_title),
						value = stringResource(R.string.official_pending_note),
						showDivider = false
					)

					synthetic -> SignatureRow(
						label = stringResource(R.string.signature_installed_sha256),
						value = stringResource(R.string.signature_not_installed),
						showDivider = false
					)

					!loaded -> SignatureRow(
						label = stringResource(R.string.signature_installed_sha256),
						value = stringResource(R.string.signature_loading),
						showDivider = false
					)

					installed != null -> {
						SignatureRow(
							label = stringResource(R.string.signature_installed_version),
							value = "${installed.versionName.ifBlank { "?" }} (${installed.versionCode})",
							showDivider = true
						)
						SignatureRow(
							label = stringResource(R.string.signature_installed_sha256),
							value = installed.signatureSha256.ifBlank { "—" },
							copyable = installed.signatureSha256.isNotBlank(),
							mono = true,
							showDivider = installed.signatureSha1.isNotBlank()
						)
						if (installed.signatureSha1.isNotBlank()) {
							SignatureRow(
								label = stringResource(R.string.signature_installed_sha1),
								value = installed.signatureSha1,
								copyable = true,
								mono = true,
								showDivider = false
							)
						}
					}

					else -> SignatureRow(
						label = stringResource(R.string.signature_installed_sha256),
						value = stringResource(R.string.signature_not_installed),
						showDivider = false
					)
				}
			}

			// ④ 更新候选：来源版本、安装包文件摘要、更新说明
			if (update != null) {
				val candidate = update
				SignatureSection(stringResource(R.string.signature_section_update)) {
					SignatureRow(
						label = stringResource(R.string.signature_candidate),
						value = candidate.source.name + " · " + if (candidate.metadataPending && candidate.version.isBlank()) {
							stringResource(R.string.official_version_pending)
						} else if (candidate.versionCode > 0L) {
							"${candidate.version} (${candidate.versionCode})"
						} else {
							candidate.version.ifBlank { stringResource(R.string.official_version_pending) }
						},
						showDivider = true
					)
					SignatureRow(
						label = stringResource(R.string.signature_file_sha256),
						value = candidate.sha256.ifBlank {
							stringResource(
								if (candidate.metadataPending) R.string.signature_hash_after_download else R.string.signature_hash_unavailable
							)
						},
						copyable = candidate.sha256.isNotBlank(),
						mono = candidate.sha256.isNotBlank(),
						showDivider = candidate.metadataPending
					)
					if (candidate.metadataPending) {
						SignatureRow(
							label = stringResource(R.string.official_pending_note_title),
							value = stringResource(R.string.official_pending_note),
							showDivider = false
						)
					}
				}
				// 更新说明：GitHub / GitLab release body 等 Markdown 内容以原生排版展示
				ReleaseNotesSection(notes = candidate.whatsNew)
			}

			UiText(
				text = stringResource(R.string.signature_dialog_note),
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp)
			)
		}
	}
}

/** 分组小标题 + 卡片容器，让弹窗内的字段有清晰的层级。 */
@Composable
private fun SignatureSection(
	title: String,
	content: @Composable ColumnScope.() -> Unit
) {
	Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
		UiSectionTitle(text = title, modifier = Modifier.padding(start = 4.dp))
		UiCard(
			modifier = Modifier.fillMaxWidth(),
			contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)
		) {
			Column(content = content)
		}
	}
}

/** 版本胶囊：用于头部的「已安装 → 候选」版本流转条。 */
@Composable
private fun VersionBadge(
	text: String,
	highlighted: Boolean,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	Box(
		modifier = modifier
			.clip(RoundedCornerShape(999.dp))
			.background(if (highlighted) colors.primary.copy(alpha = 0.14f) else colors.cardContainer)
			.padding(horizontal = 10.dp, vertical = 4.dp),
		contentAlignment = Alignment.Center
	) {
		UiText(
			text = text,
			style = UiTextStyle.Tiny,
			color = if (highlighted) colors.primary else colors.secondaryText,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis
		)
	}
}

/**
 * 信息行。
 *  - 普通字段：左标签、右数值，可复制时末尾带复制图标，整行可点击；
 *  - 摘要/哈希（`mono = true`）：标签在上、等宽字体数值在下自动换行，方便肉眼比对。
 */
@Composable
private fun SignatureRow(
	label: String,
	value: String,
	copyable: Boolean = false,
	mono: Boolean = false,
	showDivider: Boolean = false
) {
	val context = LocalContext.current
	val colors = frontendColors()
	val clickModifier = if (copyable) {
		Modifier.clickable { copyPlainText(context, label, value) }
	} else {
		Modifier
	}
	Column(modifier = Modifier.fillMaxWidth()) {
		if (mono) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.then(clickModifier)
					.padding(vertical = 9.dp),
				verticalArrangement = Arrangement.spacedBy(3.dp)
			) {
				Row(verticalAlignment = Alignment.CenterVertically) {
					UiText(
						text = label,
						style = UiTextStyle.Tiny,
						color = colors.secondaryText,
						modifier = Modifier.weight(1f)
					)
					if (copyable) {
						UiIcon(
							imageVector = Icons.Rounded.ContentCopy,
							contentDescription = stringResource(R.string.copy_to_clipboard),
							tint = colors.primary,
							size = 14.dp
						)
					}
				}
				Text(
					text = value,
					color = colors.onSurface,
					style = uiTextStyle(UiTextStyle.Tiny).copy(fontFamily = FontFamily.Monospace),
					textAlign = TextAlign.Start,
					modifier = Modifier.fillMaxWidth()
				)
			}
		} else {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.then(clickModifier)
					.padding(vertical = 10.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				UiText(
					text = label,
					style = UiTextStyle.Tiny,
					color = colors.secondaryText,
					modifier = Modifier.weight(0.38f)
				)
				Spacer(Modifier.width(10.dp))
				UiText(
					text = value,
					style = UiTextStyle.Caption,
					color = colors.onSurface,
					textAlign = TextAlign.End,
					modifier = Modifier.weight(1f)
				)
				if (copyable) {
					Spacer(Modifier.width(6.dp))
					UiIcon(
						imageVector = Icons.Rounded.ContentCopy,
						contentDescription = stringResource(R.string.copy_to_clipboard),
						tint = colors.primary,
						size = 14.dp
					)
				}
			}
		}
		if (showDivider) {
			HorizontalDivider(color = colors.divider)
		}
	}
}