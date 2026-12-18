package com.qm.updater.ui.screen

import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.ui.component.AppIcon
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiDivider
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.viewmodel.AppsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 「已忽略的应用」列表项：已安装的读取名称/版本/图标，已卸载的仍保留包名以便移除忽略标记。 */
private data class IgnoredAppEntry(
	val packageName: String,
	val name: String,
	val version: String,
	val installed: Boolean
)

@Suppress("DEPRECATION")
private fun readIgnoredEntry(pm: PackageManager, packageName: String): IgnoredAppEntry {
	val info = runCatching { pm.getPackageInfo(packageName, 0) }.getOrNull()
		?: return IgnoredAppEntry(packageName, packageName, "", false)
	val label = runCatching { info.applicationInfo?.loadLabel(pm)?.toString() }.getOrNull()
		?.takeIf { it.isNotBlank() } ?: packageName
	return IgnoredAppEntry(packageName, label, info.versionName.orEmpty(), true)
}

/**
 * 已忽略的应用管理页（设置 → 更新 → 已忽略的应用）。
 * 列出所有被忽略的包名，支持逐个「取消忽略」；取消后应用恢复正常更新检查与批量更新。
 */
@Composable
fun IgnoredAppsPage(appsViewModel: AppsViewModel, onBack: () -> Unit) {
	val ignoredPackages by appsViewModel.ignoredPackages().collectAsStateWithLifecycle()
	val context = LocalContext.current
	var entries by remember { mutableStateOf<List<IgnoredAppEntry>>(emptyList()) }
	LaunchedEffect(ignoredPackages) {
		entries = withContext(Dispatchers.IO) {
			val pm = context.applicationContext.packageManager
			ignoredPackages
				.map { readIgnoredEntry(pm, it) }
				.sortedWith(
					compareBy<IgnoredAppEntry> { !it.installed }
						.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
						.thenBy { it.packageName }
				)
		}
	}

	SettingsSubPage(title = stringResource(R.string.ignored_apps_title), onBack = onBack) { pad ->
		LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
			item { UiNote(stringResource(R.string.ignored_apps_note)) }
			item {
				UiGroup {
					if (entries.isEmpty()) {
						Box(
							modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 20.dp),
							contentAlignment = Alignment.Center
						) {
							UiText(
								text = stringResource(R.string.ignored_apps_empty),
								style = UiTextStyle.Sub,
								color = frontendColors().secondaryText
							)
						}
					} else {
						entries.forEachIndexed { index, entry ->
							if (index > 0) UiDivider()
							Row(
								modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(12.dp)
							) {
								AppIcon(packageName = entry.packageName, size = 42.dp)
								Column(modifier = Modifier.weight(1f)) {
									UiText(
										text = entry.name,
										style = UiTextStyle.Body,
										maxLines = 1,
										overflow = TextOverflow.Ellipsis
									)
									val detail = if (entry.installed) {
										listOf(entry.packageName, entry.version)
											.filter { it.isNotBlank() }
											.joinToString(" · ")
									} else {
										"${entry.packageName} · ${stringResource(R.string.ignored_apps_not_installed)}"
									}
									UiText(
										text = detail,
										style = UiTextStyle.Tiny,
										color = frontendColors().secondaryText,
										maxLines = 1,
										overflow = TextOverflow.Ellipsis
									)
								}
								Spacer(Modifier.width(2.dp))
								UiTextButton(
									text = stringResource(R.string.ignored_apps_unignore),
									onClick = { appsViewModel.unignore(entry.packageName) }
								)
							}
						}
					}
				}
			}
		}
	}
}