package com.qm.updater.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.UpdatesUiState
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.LocalSearch
import com.qm.updater.ui.component.AppList
import com.qm.updater.ui.component.EmptyState
import com.qm.updater.ui.component.ErrorState
import com.qm.updater.ui.component.IgnoreConfirmDialog
import com.qm.updater.ui.component.LoadingList
import com.qm.updater.ui.component.PackageSignatureDialog
import com.qm.updater.ui.component.UiSearchBar
import com.qm.updater.ui.component.UpdateGroupCard
import com.qm.updater.ui.component.QmPullRefreshBox
import com.qm.updater.ui.component.groupByPackage
import com.qm.updater.ui.frontend.ReportPageListState
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiIconButton
import com.qm.updater.ui.frontend.UiPage
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.cachedSystemApp
import com.qm.updater.util.isSystemApp
import com.qm.updater.viewmodel.UpdatesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** 组合空状态副标题：先报检查数量，再列出生效的过滤条件（「排除商店」不影响更新扫描，故不列出）。 */
@Composable
private fun activeFilterHint(prefs: Prefs): String? {
	// stringResource 是 @Composable，不能放进 buildList 的普通 lambda，必须先求值
	val prefix = stringResource(R.string.filter_hint_prefix)
	val system = stringResource(R.string.filter_hint_system)
	val disabled = stringResource(R.string.filter_hint_disabled)
	val ignored = stringResource(R.string.filter_hint_ignored)

	val active = ArrayList<String>(4)
	if (prefs.excludeSystem.get()) active.add(system)
	if (prefs.excludeDisabled.get()) active.add(disabled)
	if (prefs.ignoredApps.get().isNotEmpty()) active.add(ignored)

	if (active.isEmpty()) return null
	return prefix + active.joinToString(stringResource(R.string.list_separator))
}

@Composable
private fun scannedLine(scannedApps: Int): String =
	pluralStringResource(R.plurals.scanned_apps, scannedApps, scannedApps)

/**
 * 更新页：支持页面内搜索，按应用名 / 包名 / 版本 / 来源 / 更新说明过滤当前更新列表。
 * 搜索激活时只展示命中的分段（用户应用 / 系统应用），不再显示空分段的占位说明。
 */
@Composable
fun UpdatesScreen(
	viewModel: UpdatesViewModel,
	searchToken: Long = 0L,
	sourcesAlwaysExpanded: Boolean = false,
	resetToken: Long = 0L
) {
	val state = viewModel.state().collectAsStateWithLifecycle().value
	val refreshing = viewModel.refreshing().collectAsStateWithLifecycle().value
	val handler = LocalUriHandler.current
	val focusManager = LocalFocusManager.current
	val prefs: Prefs = koinInject()
	val colors = frontendColors()
	val listState = rememberLazyListState()
	var infoTarget by remember { mutableStateOf<AppUpdate?>(null) }
	// 忽略应用前的二次确认（设置里可关）。与列表项解耦，关闭后自动回到原状态。
	var pendingIgnore by remember { mutableStateOf<AppUpdate?>(null) }

	var searchActive by rememberSaveable { mutableStateOf(false) }
	var query by rememberSaveable { mutableStateOf("") }
	var focusRequestKey by rememberSaveable { mutableLongStateOf(0L) }
	var handledSearchToken by rememberSaveable { mutableLongStateOf(0L) }
	var handledResetToken by rememberSaveable { mutableLongStateOf(0L) }

	// 离开页面后再次返回：先重置搜索（收起并清空关键词），
	// 若本次返回同时由底栏搜索按钮触发（searchToken 也递增），再重新展开一个干净的搜索框。
	// 底栏搜索按钮 / 启动偏好触发：展开搜索并自动聚焦。
	LaunchedEffect(searchToken, resetToken) {
		if (resetToken > handledResetToken) {
			handledResetToken = resetToken
			searchActive = false
			query = ""
			focusManager.clearFocus()
		}
		if (searchToken > handledSearchToken) {
			handledSearchToken = searchToken
			searchActive = true
			focusRequestKey++
		}
	}

	val trimmed = query.trim()
	val searching = trimmed.isNotEmpty()
	val closeSearch = {
		searchActive = false
		query = ""
		focusManager.clearFocus()
	}

	LaunchedEffect(searchActive, trimmed) {
		runCatching { listState.scrollToItem(0) }
	}

	UiPage(
		title = stringResource(R.string.tab_updates),
		listState = listState,
		actions = {
			// 搜索已展开时隐藏顶栏搜索图标：关闭搜索只保留搜索框自带的关闭按钮
			if (!searchActive) {
				UiIconButton(onClick = {
					searchActive = true
					focusRequestKey++
				}) {
					UiIcon(
						imageVector = Icons.Rounded.Search,
						contentDescription = stringResource(R.string.tab_search),
						tint = colors.onSurface,
						size = 22.dp
					)
				}
			}
			UiIconButton(onClick = { viewModel.installAll() }) {
				UiIcon(
					imageVector = Icons.Rounded.Download,
					contentDescription = stringResource(R.string.install_all),
					tint = colors.primary,
					size = 22.dp
				)
			}
			UiIconButton(onClick = { viewModel.refresh(load = false) }) {
				UiIcon(
					imageVector = Icons.Rounded.Refresh,
					contentDescription = stringResource(R.string.refresh_updates),
					tint = colors.onSurface,
					size = 22.dp
				)
			}
		},
		header = {
			AnimatedVisibility(
				visible = searchActive,
				enter = fadeIn(tween(190)) + expandVertically(spring(dampingRatio = 0.88f, stiffness = 420f)),
				exit = fadeOut(tween(140)) + shrinkVertically(spring(dampingRatio = 0.9f, stiffness = 480f))
			) {
				UiSearchBar(
					query = query,
					onQueryChange = { query = it },
					placeholder = stringResource(R.string.search_updates_hint),
					onSearch = { focusManager.clearFocus() },
					onCancel = closeSearch,
					focusRequestKey = focusRequestKey
				)
			}
		}
	) { pad ->
		ReportPageListState(listState)
		val listPadding = PaddingValues(
			start = 12.dp,
			end = 12.dp,
			top = pad.calculateTopPadding() + 8.dp,
			bottom = pad.calculateBottomPadding() + 8.dp
		)
		QmPullRefreshBox(
			modifier = Modifier.fillMaxSize(),
			indicatorTopPadding = pad.calculateTopPadding(),
			isRefreshing = refreshing,
			pullText = stringResource(R.string.refresh_pull),
			releaseText = stringResource(R.string.refresh_release),
			refreshingText = stringResource(R.string.refreshing_updates),
			refreshingSubtitle = stringResource(R.string.refresh_updates_subtitle),
			doneText = stringResource(R.string.refresh_done),
			doneSubtitle = stringResource(R.string.refresh_done_subtitle),
			// 下拉刷新与顶栏刷新按钮共用同一个自定义刷新胶囊；保留旧列表避免整页闪烁。
			onRefresh = { viewModel.refresh(load = false) }
		) {
			when (state) {
				UpdatesUiState.Loading -> LoadingList(contentPadding = listPadding)

				UpdatesUiState.Error -> ErrorState()

				is UpdatesUiState.Success -> {
					val filtered = remember(state.updates, trimmed) {
						LocalSearch.updates(state.updates, trimmed)
					}
					when {
						state.updates.isEmpty() -> {
							// 上游这里只有一句"没有更新"，于是「真的没有更新」和「过滤/数据源出问题」
							// 在界面上完全无法区分，用户只能认为功能坏了。
							// 现在先说明本轮实际检查了多少个应用，再列出生效中的过滤条件。
							EmptyState(
								text = stringResource(R.string.no_updates),
								detail = scannedLine(state.scannedApps),
								hint = activeFilterHint(prefs)
							)
						}

						searching && filtered.isEmpty() -> {
							EmptyState(
								text = stringResource(R.string.no_search_results),
								detail = stringResource(R.string.search_no_matching_updates)
							)
						}

						else -> {
							// 按包名归并：一个应用一行，多个来源作为该行下可切换的选项，
							// 而不是把同一应用的多个来源拆成多条列表项。
							val groups = remember(filtered) { filtered.groupByPackage() }
							val context = LocalContext.current

							// 自动识别系统应用并分段。
							// 预热的系统标记直接从内存读取；若存在未预热的包，则异步计算。
							// 注意：不能用 produceState(initialValue = initialSplit, key1 = groups)，
							// produceState 内部的 remember 不随 key 重建；当 groups 更新（新来源结果到达）时
							// 旧的非空 value 会让生产者跳过计算，导致界面一直停留在旧来源的列表，
							// 表现为「不切换界面就看不到新获取的来源」。这里用随 groups 重建的 remember + state。
							val initialSplit = remember(groups, context) {
								if (groups.all { context.cachedSystemApp(it.first().packageName) != null }) {
									groups.partition { context.cachedSystemApp(it.first().packageName) == true }
								} else {
									null
								}
							}
							var asyncSplit by remember(groups, context) {
								mutableStateOf<Pair<List<List<AppUpdate>>, List<List<AppUpdate>>>?>(null)
							}
							LaunchedEffect(groups, context) {
								if (initialSplit == null) {
									asyncSplit = withContext(Dispatchers.IO) {
										groups.partition { context.isSystemApp(it.first().packageName) }
									}
								}
							}
							val splitResult = initialSplit ?: asyncSplit
							if (splitResult == null) {
								LoadingList(contentPadding = listPadding)
							} else {
								val (systemGroups, userGroups) = splitResult

							// === 为什么每项都要显式声明 contentType ===
							// 列表里混了三类结构完全不同的项：分段标题、分隔线/说明文字、应用卡片。
							// 不声明 contentType 时，LazyColumn 认为它们「可以互相复用组合槽」，
							// 于是卡片可能被按标题那种纯文本项去测量 —— 实测表现为
							// 「系统应用段的第一张卡片被撑到 1900px 高、内容错位，滚动后才恢复」。
							// 声明后，卡片只会与卡片复用，结构不同的项各自独立。
							AppList(state = listState, contentPadding = listPadding) {
								if (userGroups.isNotEmpty()) {
									item(key = "header-user", contentType = TYPE_HEADER) {
										SectionHeader(
											stringResource(R.string.section_user_apps),
											userGroups.size
										)
									}
									items(
										items = userGroups,
										key = { "user:" + it.first().packageName },
										contentType = { TYPE_CARD }
									) { candidates ->
										UpdateGroupCard(
											candidates = candidates,
											onInstall = { viewModel.install(it, handler) },
											onIgnore = {
											if (viewModel.confirmIgnore()) pendingIgnore = it
											else viewModel.ignoreApp(it.packageName)
										},
											modifier = Modifier.animateItem(),
											onClick = { infoTarget = it },
											sourcesAlwaysExpanded = sourcesAlwaysExpanded,
											onCancel = { viewModel.cancelInstall(it.id) },
											onPauseToggle = { item ->
												if (item.paused || viewModel.isPaused(item.id)) {
													viewModel.install(item, handler)
												} else {
													viewModel.pauseInstall(item.id)
												}
											}
										)
									}
								}

								// 两段之间画明显分界线（只在前面确实有内容且后面有系统段时才画）
								if (userGroups.isNotEmpty() && (systemGroups.isNotEmpty() || !searching)) {
									item(key = "separator", contentType = TYPE_SEPARATOR) { SectionSeparator() }
								}

								if (systemGroups.isNotEmpty()) {
									item(key = "header-system", contentType = TYPE_HEADER) {
										SectionHeader(
											stringResource(R.string.section_system_apps),
											systemGroups.size
										)
									}
									items(
										items = systemGroups,
										key = { "system:" + it.first().packageName },
										contentType = { TYPE_CARD }
									) { candidates ->
										UpdateGroupCard(
											candidates = candidates,
											onInstall = { viewModel.install(it, handler) },
											onIgnore = {
											if (viewModel.confirmIgnore()) pendingIgnore = it
											else viewModel.ignoreApp(it.packageName)
										},
											modifier = Modifier.animateItem(),
											onClick = { infoTarget = it },
											sourcesAlwaysExpanded = sourcesAlwaysExpanded,
											onCancel = { viewModel.cancelInstall(it.id) },
											onPauseToggle = { item ->
												if (item.paused || viewModel.isPaused(item.id)) {
													viewModel.install(item, handler)
												} else {
													viewModel.pauseInstall(item.id)
												}
											}
										)
									}
								} else if (!searching) {
									// 未开启「允许更新系统应用」时，明确告诉用户去哪开，
									// 而不是让系统应用「凭空消失」。
									// 读的是扫描结果带回来的状态，不是直接读偏好 ——
									// 偏好不可观察，直接读会与设置切换不同步。
									item(key = "header-system", contentType = TYPE_HEADER) {
										SectionHeader(
											stringResource(R.string.section_system_apps),
											0
										)
									}
									when {
										!state.systemAppsIncluded -> item(
											key = "system-off",
											contentType = TYPE_NOTE
										) { SectionNote(stringResource(R.string.system_section_disabled)) }

										else -> item(
											key = "system-empty",
											contentType = TYPE_NOTE
										) { SectionNote(stringResource(R.string.system_section_empty)) }
									}
								}
							}
							}
						}
					}
				}
			}
		}

		// 从最新 state 解析弹窗目标：弹窗打开期间新来源到达时，签名/来源信息随列表即时更新，
		// 而不是停留在点击瞬间的旧 AppUpdate 快照。
		val liveUpdates = (state as? UpdatesUiState.Success)?.updates
		val liveInfoTarget = infoTarget?.let { target ->
			liveUpdates?.firstOrNull { it.id == target.id && it.source == target.source }
				?: liveUpdates?.filter { it.packageName == target.packageName }
					?.maxWithOrNull(compareBy<AppUpdate>({ it.versionCode }, { it.version }))
		}
		LaunchedEffect(state, infoTarget) {
			if (infoTarget != null && (state is UpdatesUiState.Success) && liveInfoTarget == null) {
				infoTarget = null
			}
		}
		liveInfoTarget?.let { target ->
			PackageSignatureDialog(
				packageName = target.packageName,
				update = target,
				onDismiss = { infoTarget = null }
			)
		}

		val livePendingIgnore = pendingIgnore?.let { target ->
			liveUpdates?.firstOrNull { it.id == target.id && it.source == target.source } ?: target
		}
		livePendingIgnore?.let { target ->
			IgnoreConfirmDialog(
				name = target.name.ifBlank { target.packageName },
				onConfirm = { viewModel.ignoreApp(target.packageName) },
				onDismiss = { pendingIgnore = null }
			)
		}
	}
}

// LazyColumn 的组合槽复用分组标识；结构不同的项必须分开，否则会被错误复用（见上方注释）
private const val TYPE_HEADER = "sectionHeader"
private const val TYPE_SEPARATOR = "separator"
private const val TYPE_NOTE = "sectionNote"
private const val TYPE_CARD = "updateCard"

/** 分段标题，例如「用户应用 · 3」。 */
@Composable
private fun SectionHeader(label: String, count: Int) {
	val colors = frontendColors()
	Row(
		modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		UiText(
			text = label,
			style = UiTextStyle.Sub,
			color = colors.primary
		)
		Spacer(Modifier.width(6.dp))
		UiText(
			text = count.toString(),
			style = UiTextStyle.Caption,
			color = colors.secondaryText
		)
	}
}

/**
 * 用户应用与系统应用之间的分界线。
 * 用 2dp 实线 + 上下留白，比默认的 1dp 分隔线明显得多，一眼能看出分段。
 */
@Composable
private fun SectionSeparator() {
	val colors = frontendColors()
	Box(
		Modifier
			.fillMaxWidth()
			.padding(horizontal = 8.dp, vertical = 14.dp)
			.height(2.dp)
			.background(colors.divider)
	)
}

/** 分段内的说明文字，用于「未开启」或「暂无更新」等状态。 */
@Composable
private fun SectionNote(text: String) = UiText(
	text = text,
	style = UiTextStyle.Caption,
	color = frontendColors().secondaryText,
	modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
)