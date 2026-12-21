package com.qm.updater.ui.screen

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.qm.updater.R
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.util.ApkCache
import com.qm.updater.util.ApkStorageLocation
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiDialog
import com.qm.updater.ui.frontend.UiDropdownRow
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSliderRow
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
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
	var showStorageDialog by remember { mutableStateOf(false) }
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
						title = stringResource(R.string.apk_storage_location),
						summary = s.apkCacheDirDisplay,
						onClick = { showStorageDialog = true }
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

	if (showStorageDialog) {
		ApkStorageDialog(
			vm = vm,
			currentMode = s.apkCacheStorageMode,
			currentCustomPath = s.apkCacheCustomPath,
			onDismiss = { showStorageDialog = false }
		)
	}
}

/**
 * 安装包保存位置选择器。
 *
 * 公共目录与自定义目录可能触发系统“所有文件访问权限”（Android 10 及以下为存储读写权限）；
 * 授权返回后自动继续应用，迁移期间由 [ApkCache.migrateTo] 保证失败可回滚。
 */
@Composable
private fun ApkStorageDialog(
	vm: SettingsViewModel,
	currentMode: Int,
	currentCustomPath: String,
	onDismiss: () -> Unit
) {
	val context = LocalContext.current
	val resources = LocalResources.current
	val colors = frontendColors()
	var selectedMode by remember(currentMode, currentCustomPath) {
		mutableIntStateOf(ApkStorageLocation.Mode.fromId(currentMode).id)
	}
	var customPath by remember(currentMode, currentCustomPath) { mutableStateOf(currentCustomPath) }
	var error by remember { mutableStateOf<String?>(null) }
	var pendingApply by remember { mutableStateOf<Pair<Int, String>?>(null) }

	fun finishApply(modeId: Int, path: String) {
		error = null
		pendingApply = null
		vm.setApkCacheLocation(modeId, path)
		onDismiss()
	}

	val allFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
		val pending = pendingApply
		if (pending != null) {
			val (modeId, path) = pending
			pendingApply = null
			val dir = vm.apkStorageTargetDir(modeId, path)
			if (dir != null && vm.apkStoragePermissionGranted(dir)) {
				finishApply(modeId, path)
			} else {
				error = resources.getString(R.string.apk_storage_permission_denied)
			}
		}
	}
	val writePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
		val pending = pendingApply
		if (pending != null) {
			val (modeId, path) = pending
			pendingApply = null
			if (granted) finishApply(modeId, path)
			else error = resources.getString(R.string.apk_storage_permission_denied)
		}
	}
	val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
		if (uri != null) {
			val dir = vm.resolveApkStorageTree(uri)
			if (dir == null) {
				error = resources.getString(R.string.apk_storage_custom_not_local)
			} else {
				customPath = dir.absolutePath
				selectedMode = ApkStorageLocation.Mode.CUSTOM.id
				error = null
			}
		}
	}

	fun requestApply(modeId: Int, path: String) {
		error = null
		val mode = ApkStorageLocation.Mode.fromId(modeId)
		val dir = vm.apkStorageTargetDir(modeId, path)
		if (dir == null) {
			error = resources.getString(
				if (mode == ApkStorageLocation.Mode.CUSTOM) R.string.apk_storage_custom_not_chosen
				else R.string.apk_storage_invalid
			)
			return
		}
		when (vm.apkStoragePermission(dir)) {
			ApkStorageLocation.Permission.NONE -> finishApply(modeId, path)
			ApkStorageLocation.Permission.ALL_FILES -> {
				if (vm.apkStoragePermissionGranted(dir)) {
					finishApply(modeId, path)
				} else {
					pendingApply = modeId to path
					error = resources.getString(R.string.apk_storage_permission_request)
					val packageUri = Uri.parse("package:${context.packageName}")
					val launched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
						runCatching {
							allFilesLauncher.launch(
								Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri)
							)
						}.isSuccess || runCatching {
							allFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
						}.isSuccess
					} else {
						false
					}
					if (!launched) {
						pendingApply = null
						error = resources.getString(R.string.apk_storage_permission_launcher_failed)
					}
				}
			}
			ApkStorageLocation.Permission.WRITE_EXTERNAL -> {
				if (vm.apkStoragePermissionGranted(dir)) {
					finishApply(modeId, path)
				} else {
					pendingApply = modeId to path
					error = resources.getString(R.string.apk_storage_permission_request)
					writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
				}
			}
		}
	}

	val selectedDir = vm.apkStorageTargetDir(selectedMode, customPath)
	val selectedDisplay = when {
		selectedMode == ApkStorageLocation.Mode.CUSTOM.id && customPath.isBlank() ->
			stringResource(R.string.apk_storage_custom_not_chosen)
		selectedDir != null -> vm.formatApkStoragePath(selectedDir)
		else -> stringResource(R.string.apk_storage_invalid)
	}
	val appExternalAvailable = vm.apkStorageTargetDir(ApkStorageLocation.Mode.APP_EXTERNAL.id, customPath) != null

	UiDialog(
		title = stringResource(R.string.apk_storage_dialog_title),
		summary = stringResource(R.string.apk_storage_dialog_summary),
		onDismissRequest = onDismiss
	) {
		Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
			StorageOptionRow(
				title = stringResource(R.string.apk_storage_private_title),
				summary = stringResource(R.string.apk_storage_private_summary),
				selected = selectedMode == ApkStorageLocation.Mode.PRIVATE.id,
				onClick = {
					selectedMode = ApkStorageLocation.Mode.PRIVATE.id
					error = null
				}
			)
			if (appExternalAvailable) {
				StorageOptionRow(
					title = stringResource(R.string.apk_storage_app_external_title),
					summary = stringResource(R.string.apk_storage_app_external_summary),
					selected = selectedMode == ApkStorageLocation.Mode.APP_EXTERNAL.id,
					onClick = {
						selectedMode = ApkStorageLocation.Mode.APP_EXTERNAL.id
						error = null
					}
				)
			}
			StorageOptionRow(
				title = stringResource(R.string.apk_storage_public_title),
				summary = stringResource(R.string.apk_storage_public_summary),
				selected = selectedMode == ApkStorageLocation.Mode.PUBLIC_DOWNLOADS.id,
				onClick = {
					selectedMode = ApkStorageLocation.Mode.PUBLIC_DOWNLOADS.id
					error = null
				}
			)
			StorageOptionRow(
				title = stringResource(R.string.apk_storage_custom_title),
				summary = stringResource(R.string.apk_storage_custom_summary),
				selected = selectedMode == ApkStorageLocation.Mode.CUSTOM.id,
				onClick = {
					selectedMode = ApkStorageLocation.Mode.CUSTOM.id
					error = null
					if (customPath.isBlank()) folderPicker.launch(null)
				}
			)
			if (selectedMode == ApkStorageLocation.Mode.CUSTOM.id) {
				UiTextButton(
					text = stringResource(R.string.apk_storage_custom_pick),
					onClick = { folderPicker.launch(null) },
					modifier = Modifier.fillMaxWidth()
				)
			}
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.clip(RoundedCornerShape(14.dp))
					.background(colors.chipContainer)
					.padding(horizontal = 12.dp, vertical = 10.dp)
			) {
				UiText(
					text = stringResource(R.string.apk_storage_target_label, selectedDisplay),
					style = UiTextStyle.Caption,
					color = colors.onChipContainer
				)
			}
			error?.let { message ->
				UiText(
					text = message,
					style = UiTextStyle.Caption,
					color = colors.error
				)
			}
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(top = 2.dp),
				horizontalArrangement = Arrangement.spacedBy(10.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				UiTextButton(
					text = stringResource(R.string.apk_storage_cancel),
					onClick = onDismiss
				)
				UiButton(
					onClick = { requestApply(selectedMode, customPath) },
					enabled = selectedDir != null,
					modifier = Modifier.weight(1f)
				) {
					UiText(
						text = stringResource(R.string.apk_storage_apply),
						style = UiTextStyle.Label,
						color = colors.onPrimary,
						textAlign = TextAlign.Center,
						maxLines = 1
					)
				}
			}
		}
	}
}

@Composable
private fun StorageOptionRow(
	title: String,
	summary: String,
	selected: Boolean,
	onClick: () -> Unit
) {
	val colors = frontendColors()
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(16.dp))
			.background(if (selected) colors.accentContainer else colors.cardContainer)
			.clickable(onClick = onClick)
			.padding(horizontal = 14.dp, vertical = 11.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(10.dp)
	) {
		Column(
			modifier = Modifier.weight(1f),
			verticalArrangement = Arrangement.spacedBy(2.dp)
		) {
			UiText(
				text = title,
				style = UiTextStyle.Label,
				color = if (selected) colors.onAccentContainer else colors.onCardContainer
			)
			UiText(
				text = summary,
				style = UiTextStyle.Caption,
				color = if (selected) colors.onAccentContainer else colors.secondaryText
			)
		}
		if (selected) {
			UiIcon(
				imageVector = Icons.Rounded.Check,
				contentDescription = null,
				tint = colors.primary,
				size = 18.dp
			)
		}
	}
}

/** 缓存上限候选（MB）。 */
private val CACHE_LIMITS = listOf(256, 512, 1024, 2048, 4096)