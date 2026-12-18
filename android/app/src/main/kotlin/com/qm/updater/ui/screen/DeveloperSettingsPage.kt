package com.qm.updater.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.ui.SettingsRoute
import com.qm.updater.domain.RequestDeviceProfile
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.AppLog
import com.qm.updater.util.RequestDeviceInfo
import com.qm.updater.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_VISIBLE_LOGS = 80

/**
 * 开发者设置（仅开发者模式开启后显示入口）。
 *
 * 包含：
 *  - 自定义源：扩展源管理入口、内置来源入口、是否向自定义源请求注入设备信息占位符；
 *  - 请求设备信息：当前设备型号 / 系统 / ABI / 应用版本 / User-Agent 等只读快照，可逐项或整体复制；
 *  - 调试工具：网络诊断、重新打开首次引导、最近业务日志（查看 / 刷新 / 复制 / 清空）。
 */
@Composable
fun DeveloperSettingsPage(
	vm: SettingsViewModel,
	onBack: () -> Unit,
	onNavigate: (String) -> Unit,
	onOpenOnboarding: () -> Unit = {}
) {
	val context = LocalContext.current
	val s = vm.state().collectAsStateWithLifecycle().value
	val profile = remember(context) { RequestDeviceInfo(context).current() }
	val refreshSummary = remember(context) {
		com.qm.updater.util.display.RefreshRateController.summary(context)
	}
	val cpuSummary = remember { com.qm.updater.util.sched.QmScheduler.topology.summary }
	val colors = frontendColors()

	var showLogs by rememberSaveable { mutableStateOf(false) }
	var logs by remember { mutableStateOf<List<String>>(emptyList()) }
	val scope = rememberCoroutineScope()
	val exportLogLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.CreateDocument("text/plain")
	) { uri ->
		if (uri != null) {
			scope.launch {
				val ok = withContext(Dispatchers.IO) {
					runCatching {
						val payload = vm.buildLogExport()
						val stream = context.contentResolver.openOutputStream(uri)
							?: error("openOutputStream returned null")
						stream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
					}.isSuccess
				}
				vm.notifyLogExport(ok)
			}
		}
	}

	SettingsSubPage(title = stringResource(R.string.developer_settings), onBack = onBack) { pad ->
		LazyColumn(
			modifier = Modifier,
			state = LocalSettingsListState.current,
			contentPadding = pad
		) {
			item(key = "developer-note") {
				UiNote(stringResource(R.string.developer_mode_active))
			}

			item(key = "developer-adb") {
				UiSectionTitle(stringResource(R.string.developer_section_adb))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.wireless_adb_title),
						summary = if (com.qm.updater.adb.AdbManager.isPaired(context)) {
							val ep = com.qm.updater.adb.AdbManager.endpoint(context)!!
							stringResource(R.string.wireless_adb_paired_at, ep.host, ep.port)
						} else {
							stringResource(R.string.wireless_adb_settings_summary)
						},
						onClick = { onNavigate(SettingsRoute.WIRELESS_ADB) }
					)
				}
				UiNote(stringResource(R.string.developer_adb_note))
			}

			item(key = "developer-custom-sources") {
				UiSectionTitle(stringResource(R.string.developer_section_custom_sources))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.developer_custom_source_manage),
						summary = stringResource(R.string.developer_custom_source_manage_summary),
						onClick = { onNavigate(SettingsRoute.EXTENSIONS) }
					)
					UiArrowRow(
						title = stringResource(R.string.developer_builtin_sources),
						summary = stringResource(R.string.developer_builtin_sources_summary),
						onClick = { onNavigate(SettingsRoute.SOURCES) }
					)
					UiSwitchRow(
						title = stringResource(R.string.developer_send_device_info),
						summary = stringResource(R.string.developer_send_device_info_summary),
						checked = s.extensionDeviceInfo,
						onCheckedChange = vm::setExtensionDeviceInfo
					)
				}
				UiNote(stringResource(R.string.developer_placeholders_note))
			}

			item(key = "developer-device-info") {
				UiSectionTitle(stringResource(R.string.developer_section_device_info))
				UiGroup {
					Column(
						modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
						verticalArrangement = Arrangement.spacedBy(2.dp)
					) {
						DeviceInfoRow(
							label = stringResource(R.string.developer_device_model),
							value = listOf(profile.manufacturer, profile.model)
								.filter { it.isNotBlank() }
								.joinToString(" "),
							onClick = { vm.copyToClipboard(profile.model) }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_device_name),
							value = profile.device,
							onClick = { vm.copyToClipboard(profile.device) }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_android),
							value = "${profile.androidVersion} · API ${profile.sdkInt}",
							onClick = { vm.copyToClipboard("${profile.androidVersion} (API ${profile.sdkInt})") }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_abi),
							value = buildAbiSummary(profile),
							onClick = { vm.copyToClipboard(profile.supportedAbis.joinToString(", ")) }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_app_version),
							value = "${profile.appVersion} (${profile.appVersionCode})",
							onClick = { vm.copyToClipboard("${profile.appVersion} (${profile.appVersionCode})") }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_package),
							value = profile.packageName,
							onClick = { vm.copyToClipboard(profile.packageName) }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_user_agent),
							value = profile.userAgent,
							onClick = { vm.copyToClipboard(profile.userAgent) }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_locale),
							value = profile.locale,
							onClick = { vm.copyToClipboard(profile.locale) }
						)
						DeviceInfoRow(
							label = stringResource(R.string.developer_timezone),
							value = profile.timeZone,
							onClick = { vm.copyToClipboard(profile.timeZone) }
						)
						if (refreshSummary != null) {
							val rateText = stringResource(
								R.string.refresh_rate_summary_value,
								com.qm.updater.util.display.RefreshRateController.formatRate(refreshSummary.currentHz),
								com.qm.updater.util.display.RefreshRateController.formatRate(refreshSummary.maxHz),
								refreshSummary.supportedHz.joinToString(" / ") {
									com.qm.updater.util.display.RefreshRateController.formatRate(it)
								}
							)
							DeviceInfoRow(
								label = stringResource(R.string.developer_display_refresh_rate),
								value = rateText,
								onClick = { vm.copyToClipboard(rateText) }
							)
						}
						DeviceInfoRow(
							label = stringResource(R.string.developer_cpu_topology),
							value = cpuSummary,
							onClick = { vm.copyToClipboard(cpuSummary) }
						)
					}
					Row(
						modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
					) {
						UiTextButton(
							text = stringResource(R.string.developer_copy_device_info),
							onClick = { vm.copyToClipboard(profile.asText()) }
						)
					}
				}
				UiNote(stringResource(R.string.developer_device_info_summary))
			}

			item(key = "developer-tools") {
				UiSectionTitle(stringResource(R.string.developer_section_tools))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.network_diagnostics),
						summary = stringResource(R.string.network_diagnostics_summary),
						onClick = { onNavigate(SettingsRoute.NETWORK) }
					)
					UiArrowRow(
						title = stringResource(R.string.developer_logs),
						summary = stringResource(R.string.developer_logs_summary),
						onClick = {
							showLogs = !showLogs
							if (showLogs) logs = AppLog.recent(MAX_VISIBLE_LOGS)
						}
					)
					UiArrowRow(
						title = stringResource(R.string.developer_logs_export),
						summary = stringResource(R.string.developer_logs_export_summary),
						onClick = {
							val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(Date())
							exportLogLauncher.launch("qm-updater-log-$stamp.txt")
						}
					)
					UiArrowRow(
						title = stringResource(R.string.settings_onboarding),
						summary = stringResource(R.string.settings_onboarding_summary),
						onClick = onOpenOnboarding
					)
				}
			}

			if (showLogs) {
				item(key = "developer-log-panel") {
					UiGroup {
						Column(
							modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
							verticalArrangement = Arrangement.spacedBy(6.dp)
						) {
							if (logs.isEmpty()) {
								UiText(
									text = stringResource(R.string.developer_logs_empty),
									style = UiTextStyle.Caption,
									color = colors.secondaryText
								)
							} else {
								logs.forEach { line ->
									UiText(
										text = line,
										style = UiTextStyle.Tiny,
										color = colors.secondaryText
									)
								}
							}
							Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
								UiTextButton(
									text = stringResource(R.string.developer_logs_refresh),
									onClick = { logs = AppLog.recent(MAX_VISIBLE_LOGS) }
								)
								UiTextButton(
									text = stringResource(R.string.developer_logs_copy),
									onClick = { vm.copyToClipboard(vm.buildLogExport()) },
									enabled = logs.isNotEmpty()
								)
								UiTextButton(
									text = stringResource(R.string.developer_logs_export),
									onClick = {
										val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(Date())
										exportLogLauncher.launch("qm-updater-log-$stamp.txt")
									}
								)
								UiTextButton(
									text = stringResource(R.string.developer_logs_clear),
									onClick = {
										AppLog.clear()
										logs = emptyList()
									},
									enabled = logs.isNotEmpty()
								)
							}
						}
					}
				}
			}
		}
	}
}

private fun buildAbiSummary(profile: RequestDeviceProfile): String = buildString {
	append(profile.abi.ifBlank { "—" })
	if (profile.supportedAbis.size > 1) {
		append(" · ")
		append(profile.supportedAbis.joinToString(", "))
	}
}

@Composable
private fun DeviceInfoRow(label: String, value: String, onClick: () -> Unit) {
	val colors = frontendColors()
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clickable(onClick = onClick)
			.padding(vertical = 4.dp)
	) {
		UiText(
			text = label,
			style = UiTextStyle.Tiny,
			color = colors.secondaryText
		)
		UiText(
			text = value.ifBlank { "—" },
			style = UiTextStyle.Caption,
			color = colors.onSurface
		)
	}
}