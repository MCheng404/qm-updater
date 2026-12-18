package com.qm.updater.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.official.hostOf
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.ui.frontend.UiDialog
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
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
 * 包名与签名详情弹窗（双前端通用）。
 *
 * 点击应用卡片打开：展示包名、本机已安装版本、已安装签名证书的 SHA-256 / SHA-1，
 * 以及当前选中更新候选的来源版本与远端文件 SHA-256（来源提供时），所有凭据均可点击复制。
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

	UiDialog(
		title = title,
		summary = stringResource(R.string.signature_dialog_summary),
		onDismissRequest = onDismiss
	) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.verticalScroll(rememberScrollState())
				.padding(top = 4.dp),
			verticalArrangement = Arrangement.spacedBy(10.dp)
		) {
			update?.officialUrl?.takeIf { it.isNotBlank() }?.let { officialUrl ->
				SignatureField(
					label = stringResource(R.string.signature_official_url),
					value = officialUrl,
					copyable = true
				)
			}
			SignatureField(
				label = stringResource(R.string.signature_package),
				value = if (synthetic) stringResource(R.string.official_package_pending) else packageName,
				copyable = !synthetic
			)

			when {
				synthetic && update?.metadataPending == true -> SignatureField(
					label = stringResource(R.string.official_pending_note_title),
					value = stringResource(R.string.official_pending_note)
				)

				synthetic -> SignatureField(
					label = stringResource(R.string.signature_installed_sha256),
					value = stringResource(R.string.signature_not_installed)
				)

				!loaded -> SignatureField(
					label = stringResource(R.string.signature_installed_sha256),
					value = stringResource(R.string.signature_loading)
				)

				installed != null -> {
					SignatureField(
						label = stringResource(R.string.signature_installed_version),
						value = "${installed.versionName.ifBlank { "?" }} (${installed.versionCode})"
					)
					SignatureField(
						label = stringResource(R.string.signature_installed_sha256),
						value = installed.signatureSha256.ifBlank { "—" },
						copyable = installed.signatureSha256.isNotBlank()
					)
					if (installed.signatureSha1.isNotBlank()) {
						SignatureField(
							label = stringResource(R.string.signature_installed_sha1),
							value = installed.signatureSha1,
							copyable = true
						)
					}
				}

				else -> SignatureField(
					label = stringResource(R.string.signature_installed_sha256),
					value = stringResource(R.string.signature_not_installed)
				)
			}

			update?.let { candidate ->
				val versionLabel = if (candidate.metadataPending && candidate.version.isBlank()) {
					stringResource(R.string.official_version_pending)
				} else if (candidate.versionCode > 0L) {
					"${candidate.version} (${candidate.versionCode})"
				} else {
					candidate.version.ifBlank { stringResource(R.string.official_version_pending) }
				}
				SignatureField(
					label = stringResource(R.string.signature_candidate),
					value = "${candidate.source.name} · $versionLabel"
				)
				SignatureField(
					label = stringResource(R.string.signature_file_sha256),
					value = candidate.sha256.ifBlank {
						stringResource(
							if (candidate.metadataPending) R.string.signature_hash_after_download else R.string.signature_hash_unavailable
						)
					},
					copyable = candidate.sha256.isNotBlank()
				)
				if (candidate.metadataPending) {
					SignatureField(
						label = stringResource(R.string.signature_candidate),
						value = stringResource(R.string.official_pending_note)
					)
				}
				// 更新说明：GitHub / GitLab release body 等 Markdown 内容以原生排版展示
				ReleaseNotesSection(notes = candidate.whatsNew)
			}

			UiText(
				text = stringResource(R.string.signature_dialog_note),
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				modifier = Modifier.padding(top = 2.dp)
			)
		}
	}
}

@Composable
private fun SignatureField(
	label: String,
	value: String,
	copyable: Boolean = false
) {
	val context = LocalContext.current
	val colors = frontendColors()
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.then(
				if (copyable) Modifier.clickable { copyPlainText(context, label, value) } else Modifier
			)
			.padding(vertical = 2.dp)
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
					size = 15.dp
				)
			}
		}
		UiText(
			text = value,
			style = UiTextStyle.Caption,
			color = colors.onSurface,
			modifier = Modifier.padding(top = 1.dp)
		)
	}
}