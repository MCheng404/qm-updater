package com.qm.updater.ui.screen

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.qm.updater.R
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.util.ApkCache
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
fun InstallSettingsPage(
	vm: SettingsViewModel,
	onBack: () -> Unit,
	onOpenWirelessAdb: () -> Unit = {}
) {
	val s = vm.state().collectAsStateWithLifecycle().value
	val rootState by vm.root().collectAsStateWithLifecycle()
	val cacheBytes by vm.cacheUsage().collectAsStateWithLifecycle()
	LaunchedEffect(Unit) { vm.refreshCacheUsage() }
	val context = LocalContext.current
	// Shizuku 已安装且正在运行时，无线 ADB 设置自动隐藏（入口保留在开发者设置中）。
	// pingBinder/PackageManager 都在后台线程查询，页面恢复（ON_RESUME）时刷新，
	// 避免每次重组都做跨进程调用。
	var shizukuReady by remember { mutableStateOf(false) }
	var shizukuStatus by remember { mutableStateOf("") }
	val lifecycleOwner = LocalLifecycleOwner.current
	val refreshScope = rememberCoroutineScope()
	DisposableEffect(lifecycleOwner, s.useShizuku) {
		fun refreshShizuku() {
			refreshScope.launch {
				val (ready, status) = vm.queryShizuku(context)
				shizukuReady = ready
				shizukuStatus = status
			}
		}
		val observer = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) refreshShizuku()
		}
		lifecycleOwner.lifecycle.addObserver(observer)
		refreshShizuku()
		onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
	}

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
							stringResource(R.string.install_mode_root),
							stringResource(R.string.install_mode_adb)
						),
						selectedIndex = s.installMode.coerceIn(0, 3),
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
						summary = shizukuStatus,
						onClick = { vm.openShizuku() }
					)
					if (!shizukuReady) {
						UiArrowRow(
							title = stringResource(R.string.wireless_adb_title),
							summary = com.qm.updater.adb.AdbManager.endpoint(context)?.let { ep ->
								stringResource(R.string.wireless_adb_paired_at, ep.host, ep.port)
							} ?: stringResource(R.string.wireless_adb_settings_summary),
							onClick = onOpenWirelessAdb
						)
					}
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

			// 后端下载加速：HTTP Range 多线程分段下载（自研引擎，默认开启，4 线程）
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

				// 安装包缓存：下载完的包留在本地，进程被杀 / 误关应用后不必重下
				item {
					UiSectionTitle(stringResource(R.string.apk_cache_title))
					UiGroup {
						UiSwitchRow(
							title = stringResource(R.string.apk_cache_enabled),
							summary = stringResource(R.string.apk_cache_enabled_summary),
							checked = s.apkCacheEnabled,
							onCheckedChange = vm::setApkCacheEnabled
						)
						UiDropdownRow(
							title = stringResource(R.string.apk_cache_limit),
							summary = stringResource(R.string.apk_cache_limit_value, s.apkCacheLimitMb),
							items = CACHE_LIMITS.map { stringResource(R.string.apk_cache_limit_value, it) },
							selectedIndex = CACHE_LIMITS.indexOf(s.apkCacheLimitMb).takeIf { it >= 0 } ?: 1,
							onSelectedIndexChange = { vm.setApkCacheLimit(CACHE_LIMITS[it]) },
							enabled = s.apkCacheEnabled
						)
						UiArrowRow(
							title = stringResource(R.string.apk_cache_usage),
							summary = ApkCache.format(cacheBytes) + " · " + stringResource(R.string.apk_cache_clear_action),
							onClick = { vm.clearApkCache() }
						)
					}
					UiNote(stringResource(R.string.apk_cache_note))
				}
			}
		}
	}

/** 缓存上限候选（MB）。 */
private val CACHE_LIMITS = listOf(256, 512, 1024, 2048, 4096)