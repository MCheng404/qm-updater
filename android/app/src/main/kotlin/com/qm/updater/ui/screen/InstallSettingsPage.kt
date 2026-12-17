package com.qm.updater.ui.screen

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiDropdownRow
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSliderRow
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.viewmodel.SettingsViewModel
import kotlin.math.roundToInt

/**
 * 安装方式。
 *
 * 三件事按重要性排：安装模式（最常改）→ 权限状态（root / Shizuku，决定能不能装）
 * → 安装前确认。原先四者平铺在一屏里，现在顺序即使用频率。
 */
@Composable
fun InstallSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
	val s = vm.state().collectAsStateWithLifecycle().value
	val rootState by vm.root().collectAsStateWithLifecycle()

	SettingsSubPage(title = stringResource(R.string.settings_install), onBack = onBack) { pad ->
		LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
			item {
				UiSectionTitle(stringResource(R.string.settings_group_install_mode))
				UiGroup {
					UiDropdownRow(
						title = stringResource(R.string.settings_install_mode),
						summary = stringResource(R.string.settings_install_mode_summary),
						items = listOf(
							stringResource(R.string.install_mode_auto),
							stringResource(R.string.install_mode_session),
							stringResource(R.string.install_mode_root)
						),
						selectedIndex = s.installMode.coerceIn(0, 2),
						onSelectedIndexChange = { vm.setInstallMode(it) }
					)
					UiSwitchRow(
						title = stringResource(R.string.confirm_ignore),
						summary = stringResource(R.string.confirm_ignore_summary),
						checked = s.confirmIgnore,
						onCheckedChange = vm::setConfirmIgnore
					)
					UiSwitchRow(
						title = stringResource(R.string.fake_play_installer),
						summary = stringResource(R.string.fake_play_installer_summary),
						checked = s.fakePlayInstaller,
						onCheckedChange = vm::setFakePlayInstaller
					)
				}
			}

			item {
				UiSectionTitle(stringResource(R.string.settings_group_permission))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.shizuku_enable),
						summary = stringResource(R.string.shizuku_enable_summary),
						checked = s.useShizuku,
						onCheckedChange = vm::setUseShizuku
					)
					UiArrowRow(
						title = stringResource(R.string.shizuku_status),
						summary = vm.shizukuStatus(),
						onClick = { vm.openShizuku() }
					)
					UiArrowRow(
						title = stringResource(R.string.root_status),
						summary = when (rootState) {
							SettingsViewModel.RootState.Granted -> stringResource(R.string.root_granted)
							SettingsViewModel.RootState.Denied -> stringResource(R.string.root_denied)
							SettingsViewModel.RootState.Checking -> stringResource(R.string.root_checking)
							SettingsViewModel.RootState.Unknown -> stringResource(R.string.root_unknown)
						},
						onClick = { vm.requestRoot() }
					)
				}
			}

			item {
				UiNote(stringResource(R.string.install_mode_note))
			}

			// 后端下载加速：Yukitoki 多线程分段下载（默认开启，4 线程）
			item {
				UiSectionTitle(stringResource(R.string.settings_group_download))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.download_multithread),
						summary = stringResource(R.string.download_multithread_summary),
						checked = s.downloadMultiThread,
						onCheckedChange = vm::setDownloadMultithread
					)
					UiSliderRow(
						title = stringResource(R.string.download_threads),
						summary = pluralStringResource(R.plurals.download_threads_value, s.downloadThreads, s.downloadThreads),
						value = s.downloadThreads.coerceIn(2, 8).toFloat(),
						onValueChange = { vm.setDownloadThreads(it.roundToInt()) },
						valueRange = 2f..8f,
						steps = 5,
						enabled = s.downloadMultiThread
					)
				}
				UiNote(stringResource(R.string.download_threads_note))
			}
		}
	}
}
