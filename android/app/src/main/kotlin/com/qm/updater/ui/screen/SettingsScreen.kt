package com.qm.updater.ui.screen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.ui.BuiltInSource
import com.qm.updater.data.ui.SettingsRoute
import com.qm.updater.data.ui.SettingsSnapshot
import com.qm.updater.ui.frontend.ReportPageListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiPage
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.viewmodel.AppsViewModel
import com.qm.updater.viewmodel.SettingsViewModel

/**
 * 设置主页面：现在只有「入口」，没有任何具体设置项。
 *
 * ### 为什么这么改
 * 原来这里平铺了 11 个分组、约 40 个控件，其中真正每天会碰的不到 5 个
 * （安装方式、定时检查、主题）。其余是「配一次就不再看」的参数
 * （各镜像线路、代理、MCP 端口、11 个来源开关）。把它们和常用项放在同一层级的后果是：
 * 打开设置要先滚动过 20 行才能摸到「安装方式」。
 *
 * 改法参照 AppMarket（MIUI 系）的做法：**主页面只做索引，细节进二级页**。
 * 每个分组的控件套进 [UiGroup]——Miuix 下是 Card，Liquid Glass 下是玻璃分组列表，
 * 40 条控件不再连成一片，一眼看得出哪几项是一组。
 *
 * ### 副标题的取舍
 * 每个入口都带一句 summary，说明「进去能看到什么、当前是什么状态」，
 * 例如「安装方式 · 自动」「已启用 3 / 11 个来源」。这样即使不进二级页，
 * 也能在这里判断要不要进 —— 这是把 40 项收成 9 项后必须补的信息密度。
 */
@Composable
fun SettingsScreen(
	viewModel: SettingsViewModel,
	appsViewModel: AppsViewModel,
	onNavigate: (String) -> Unit,
	onOpenOnboarding: () -> Unit = {}
) {
	val s = viewModel.state().collectAsStateWithLifecycle().value
	val ignoredPackages by appsViewModel.ignoredPackages().collectAsStateWithLifecycle()
	val ignoredSummary = if (ignoredPackages.isEmpty()) {
		stringResource(R.string.ignored_apps_entry_empty)
	} else {
		stringResource(R.string.ignored_apps_entry_count, ignoredPackages.size)
	}
	val mcp by viewModel.mcpState().collectAsStateWithLifecycle()
	val extensions by viewModel.extensions().collectAsStateWithLifecycle()

	// 内置来源开关的启用数，两个入口共用同一个声明式目录
	val sourceFlags = BuiltInSource.entries.map { it.isEnabled(s) }
	val onCount = sourceFlags.count { it }
	val sourceCountText = stringResource(R.string.sources_enabled_count, onCount, sourceFlags.size)
	val searchFlags = BuiltInSource.entries.map { it.isSearchEnabled(s) }
	val searchSourceText = stringResource(
		R.string.search_sources_summary,
		searchFlags.count { it },
		searchFlags.size
	)
	val extensionSummary = stringResource(
		R.string.extensions_summary,
		extensions.count { it.enabled },
		extensions.size
	)

	val listState = rememberLazyListState()
	UiPage(
		title = stringResource(R.string.tab_settings),
		listState = listState
	) { pad ->
		ReportPageListState(listState)
		LazyColumn(
			modifier = Modifier.fillMaxSize(),
			state = listState,
			// 顶栏悬浮 + GPU 模糊底栏悬浮在内容之上：上下都留出安全区，首尾项才能滚动完整可见
			contentPadding = PaddingValues(
				top = pad.calculateTopPadding() + 8.dp,
				bottom = pad.calculateBottomPadding() + 24.dp
			)
		) {
			// ---- 更新来源：11 个开关全塞进一个列表没人受得了，移进二级页 ----
			item {
				UiSectionTitle(stringResource(R.string.settings_group_update))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.settings_sources),
						summary = sourceCountText,
						onClick = { onNavigate(SettingsRoute.SOURCES) }
					)
					UiArrowRow(
						title = stringResource(R.string.search_sources_title),
						summary = if (s.searchEnabled) searchSourceText else stringResource(R.string.search_enabled_summary),
						onClick = { onNavigate(SettingsRoute.SEARCH_SOURCES) }
					)
					UiArrowRow(
						title = stringResource(R.string.settings_extensions),
						summary = extensionSummary,
						onClick = { onNavigate(SettingsRoute.EXTENSIONS) }
					)
					UiArrowRow(
						title = stringResource(R.string.settings_filter),
						summary = filterSummary(s),
						onClick = { onNavigate(SettingsRoute.FILTER) }
					)
					UiArrowRow(
						title = stringResource(R.string.ignored_apps_title),
						summary = ignoredSummary,
						onClick = { onNavigate(SettingsRoute.IGNORED_APPS) }
					)
				}
			}

			// ---- 安装 ----
			item {
				UiSectionTitle(stringResource(R.string.settings_group_install))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.settings_install),
						summary = stringResource(
							when (s.installMode) {
								0 -> R.string.install_mode_auto
								1 -> R.string.install_mode_session
								3 -> R.string.install_mode_adb
								else -> R.string.install_mode_root
							}
						),
						onClick = { onNavigate(SettingsRoute.INSTALL) }
					)
					UiArrowRow(
						title = stringResource(R.string.wireless_adb_title),
						summary = stringResource(R.string.wireless_adb_settings_summary),
						onClick = { onNavigate(SettingsRoute.WIRELESS_ADB) }
					)
				}
			}

			// ---- 网络 ----
			item {
				UiSectionTitle(stringResource(R.string.settings_group_network))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.settings_china_sources),
						summary = stringResource(
							R.string.network_summary, viewModel.effectiveGithubPrefix()
						),
						onClick = { onNavigate(SettingsRoute.NETWORK) }
					)
					UiArrowRow(
						title = stringResource(R.string.settings_proxy),
						summary = if (s.proxyEnabled) {
							proxySummary(s)
						} else {
							stringResource(R.string.proxy_off_summary)
						},
						onClick = { onNavigate(SettingsRoute.PROXY) }
					)
				}
			}

			// ---- 自动化 ----
			item {
				UiSectionTitle(stringResource(R.string.settings_group_automation))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.settings_alarm),
						summary = if (s.enableAlarm) {
							val frequency = stringResource(
								when (s.alarmFrequency) {
									0 -> R.string.settings_alarm_daily
									1 -> R.string.settings_alarm_3day
									else -> R.string.settings_alarm_weekly
								}
							)
							val action = stringResource(
								when (s.alarmAction) {
									0 -> R.string.alarm_action_notify
									1 -> R.string.alarm_action_download
									else -> R.string.alarm_action_install
								}
							)
							stringResource(R.string.alarm_on_summary_action, s.alarmHour, action, frequency)
						} else {
							stringResource(R.string.alarm_off_summary)
						},
						onClick = { onNavigate(SettingsRoute.ALARM) }
					)
					UiArrowRow(
						title = stringResource(R.string.mcp_service),
						summary = when {
							mcp.error != null -> stringResource(R.string.mcp_status_error)
							mcp.running -> stringResource(
								R.string.mcp_running_summary, mcp.boundAddress, mcp.port
							)

							else -> stringResource(R.string.mcp_status_stopped)
						},
						onClick = { onNavigate(SettingsRoute.MCP) }
					)
				}
			}

			// ---- 其他 ----
			item {
				UiSectionTitle(stringResource(R.string.settings_group_other))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.settings_onboarding),
						summary = stringResource(R.string.settings_onboarding_summary),
						onClick = onOpenOnboarding
					)
					UiArrowRow(
						title = stringResource(R.string.settings_ui),
						summary = stringResource(
							R.string.appearance_summary,
							themeLabel(s.theme) + " · " + frontendLabel(s.uiFrontend)
						),
						onClick = { onNavigate(SettingsRoute.APPEARANCE) }
					)
					UiArrowRow(
						title = stringResource(R.string.about),
						summary = versionText(),
						onClick = { onNavigate(SettingsRoute.ABOUT) }
					)
					if (s.developerMode) {
						UiArrowRow(
							title = stringResource(R.string.developer_settings),
							summary = stringResource(R.string.developer_settings_summary),
							onClick = { onNavigate(SettingsRoute.DEVELOPER) }
						)
					}
					// 复制应用列表是独立工具，不属于任何设置分组，也不值得单开一页，
					// 所以留在主页面末尾。
					UiArrowRow(
						title = stringResource(R.string.copy_app_list),
						onClick = { viewModel.copyAppList() }
					)
				}
			}
		}
	}
}

/** 过滤摘要：把三个「是否忽略某类版本」压成一句人话，全关时显示「不过滤」。 */
@Composable
private fun filterSummary(s: SettingsSnapshot): String {
	val active = buildList {
		if (s.ignoreAlpha) add(stringResource(R.string.ignore_alpha))
		if (s.ignoreBeta) add(stringResource(R.string.ignore_beta))
		if (s.ignorePreRelease) add(stringResource(R.string.ignore_preRelease))
	}
	return if (active.isEmpty()) {
		stringResource(R.string.filter_none_summary)
	} else {
		active.joinToString(stringResource(R.string.list_separator))
	}
}

/** 代理摘要：只显示类型与端口，不回显主机（主机可能很长，会把摘要撑到两行）。 */
@Composable
private fun proxySummary(s: SettingsSnapshot): String {
	val type = stringResource(
		if (s.proxyType == 1) R.string.proxy_type_socks else R.string.proxy_type_http
	)
	val port = s.proxyPort
	return if (port in 1..65535) "$type · $port" else type
}

/** 前端名：与外观页两张选择卡的标题一致。 */
@Composable
private fun frontendLabel(id: Int): String = when (UiFrontend.fromId(id)) {
	UiFrontend.MIUIX -> stringResource(R.string.ui_frontend_miuix_title)
	UiFrontend.LIQUID_GLASS -> stringResource(R.string.ui_frontend_glass_title)
}

/** 主题名：与外观二级页的下拉选项文案保持一致，避免两处各写一份。 */
@Composable
private fun themeLabel(theme: Int): String = stringResource(
	when (theme) {
		1 -> R.string.theme_dark
		2 -> R.string.theme_light
		else -> R.string.theme_system
	}
)