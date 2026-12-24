package com.qm.updater.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.AppsUiState
import com.qm.updater.data.ui.SearchUiState
import com.qm.updater.repository.LocalSearch
import com.qm.updater.ui.component.AppList
import com.qm.updater.ui.component.EmptyState
import com.qm.updater.ui.component.ErrorState
import com.qm.updater.ui.component.InstalledCard
import com.qm.updater.ui.component.IgnoreConfirmDialog
import com.qm.updater.ui.component.LoadingList
import com.qm.updater.ui.component.PackageSignatureDialog
import com.qm.updater.ui.component.QmPullRefreshBox
import com.qm.updater.ui.component.SearchSectionHeader
import com.qm.updater.ui.component.SearchStatusNote
import com.qm.updater.ui.component.UiSearchBar
import com.qm.updater.ui.component.UpdateCard
import com.qm.updater.ui.component.prefetchAppIcons
import com.qm.updater.ui.component.MIN_SEARCH_QUERY_LENGTH
import com.qm.updater.ui.component.SEARCH_DEBOUNCE_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDialog
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiIconButton
import com.qm.updater.ui.frontend.ReportPageListState
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.UiPage
import com.qm.updater.ui.frontend.TopBarListMenu
import com.qm.updater.ui.frontend.TopBarMenuAction
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.viewmodel.AppsViewModel
import com.qm.updater.viewmodel.SearchViewModel

/**
 * 应用页：同时承载「已安装应用」与搜索（不再有独立搜索页）。
 *
 * 搜索激活后：
 *  - 本地按名称 / 包名 / 版本即时过滤已安装应用（1 个字符即可命中）；
 *  - 输入达到 2 个字符后，防抖并行搜索所有已启用在线来源，增量展示在线结果；
 *  - 离线/本地结果与在线结果分区展示，可直接安装在线条目。
 */
@Composable
fun AppsScreen(
	viewModel: AppsViewModel,
	searchViewModel: SearchViewModel,
	searchToken: Long = 0L,
	resetToken: Long = 0L
) {
	val state = viewModel.state().collectAsStateWithLifecycle().value
	val refreshing = viewModel.refreshing().collectAsStateWithLifecycle().value
	val searchState = searchViewModel.state().collectAsStateWithLifecycle().value
	val context = LocalContext.current
	val handler = LocalUriHandler.current
	val focusManager = LocalFocusManager.current
	val colors = frontendColors()
	val listState = rememberLazyListState()
	val iconSizePx = with(LocalDensity.current) { 52.dp.roundToPx() }
	val loadedApps = (state as? AppsUiState.Success)?.apps

	// 应用列表就绪后在 IO 线程顺序预取图标，避免快速滑动时逐项解码造成掉帧
	LaunchedEffect(loadedApps, iconSizePx) {
		if (!loadedApps.isNullOrEmpty()) {
			val packages = loadedApps.map { it.packageName }
			withContext(Dispatchers.IO) {
				prefetchAppIcons(context, packages, iconSizePx)
			}
		}
	}

	var searchActive by rememberSaveable { mutableStateOf(false) }
	var query by rememberSaveable { mutableStateOf("") }
	var focusRequestKey by rememberSaveable { mutableLongStateOf(0L) }
	var handledSearchToken by rememberSaveable { mutableLongStateOf(0L) }
	var handledResetToken by rememberSaveable { mutableLongStateOf(0L) }

	// 离开页面后再次返回：先重置搜索（收起并清空关键词 / 在线结果），
	// 若本次返回同时由底栏搜索按钮触发（searchToken 也递增），再重新展开一个干净的搜索框。
	// 底栏搜索按钮 / 启动偏好触发：展开搜索并自动聚焦。
	LaunchedEffect(searchToken, resetToken) {
		if (resetToken > handledResetToken) {
			handledResetToken = resetToken
			searchActive = false
			query = ""
			focusManager.clearFocus()
			searchViewModel.clear()
		}
		if (searchToken > handledSearchToken) {
			handledSearchToken = searchToken
			searchActive = true
			focusRequestKey++
		}
	}

	val trimmed = query.trim()
	val closeSearch = {
		searchActive = false
		query = ""
		focusManager.clearFocus()
		searchViewModel.clear()
	}

	// 输入防抖：先清掉上一轮在线结果（避免显示与当前关键词不匹配的条目），
	// 停顿 400ms 后才对所有启用来源发请求；不足 2 个字符只做本地过滤。
	LaunchedEffect(searchActive, trimmed) {
		if (!searchActive) {
			searchViewModel.clear()
			return@LaunchedEffect
		}
		if (trimmed.length >= MIN_SEARCH_QUERY_LENGTH) {
			searchViewModel.clear()
			delay(SEARCH_DEBOUNCE_MS)
			searchViewModel.search(trimmed)
		} else {
			searchViewModel.clear()
		}
	}

	// 查询变化或进出搜索时回到列表顶部，避免停留在旧结果的滚动位置
	LaunchedEffect(searchActive, trimmed) {
		runCatching { listState.scrollToItem(0) }
	}

	val localMatches = remember(loadedApps, trimmed) {
		loadedApps?.let { LocalSearch.installedApps(it, trimmed) }.orEmpty()
	}

	// 「忽略」是破坏性且不易撤销的操作，加一道二次确认；
	// 用户可在设置里关掉（prefs.confirmIgnore）。
	var pendingIgnore by remember { mutableStateOf<AppInstalled?>(null) }
	// 包名 / 签名详情弹窗的目标应用（本地应用 / 在线结果共用两个目标状态）
	var infoTarget by remember { mutableStateOf<AppInstalled?>(null) }
	var infoUpdateTarget by remember { mutableStateOf<AppUpdate?>(null) }
	// 二次确认开关必须在**点击时**读取：改成组合期读取的话，用户在设置里改完返回，
	// 页面已被导航缓存、不会重新组合，拿到的仍是旧值 —— 这正是「确认开关不生效」的原因。
	val onIgnoreRequest: (AppInstalled) -> Unit = { target ->
		if (viewModel.confirmIgnore()) pendingIgnore = target else viewModel.ignore(target.packageName)
	}

	UiPage(
		title = stringResource(R.string.tab_apps),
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
			// 系统应用 / 应用商店 / 已停用三个过滤开关折叠进顶栏列表按钮，
			// 顶栏只保留独立的搜索按钮与列表按钮，避免右侧动作过多挤占标题居中空间。
			TopBarListMenu(
				actions = listOf(
					TopBarMenuAction(
						title = stringResource(R.string.exclude_system_apps),
						checked = state.excludeSystem(),
						closeOnClick = false,
						iconRes = if (state.excludeSystem()) R.drawable.ic_system else R.drawable.ic_system_off,
						iconTint = if (state.excludeSystem()) colors.primary else colors.secondaryText,
						onClick = { viewModel.onSystemClick() }
					),
					TopBarMenuAction(
						title = stringResource(R.string.exclude_app_store),
						checked = state.excludeAppStore(),
						closeOnClick = false,
						iconRes = if (state.excludeAppStore()) R.drawable.ic_appstore else R.drawable.ic_appstore_off,
						iconTint = if (state.excludeAppStore()) colors.primary else colors.secondaryText,
						onClick = { viewModel.onAppStoreClick() }
					),
					TopBarMenuAction(
						title = stringResource(R.string.exclude_disabled_apps),
						checked = state.excludeDisabled(),
						closeOnClick = false,
						iconRes = if (state.excludeDisabled()) R.drawable.ic_disabled else R.drawable.ic_disabled_off,
						iconTint = if (state.excludeDisabled()) colors.primary else colors.secondaryText,
						onClick = { viewModel.onDisabledClick() }
					)
				)
			)
		},
		header = {
			// 搜索栏悬浮顶栏下方：展开/收起时高度平滑变化，列表内容随 padding 一起移动
			AnimatedVisibility(
				visible = searchActive,
				enter = fadeIn(tween(190)) + expandVertically(spring(dampingRatio = 0.88f, stiffness = 420f)),
				exit = fadeOut(tween(140)) + shrinkVertically(spring(dampingRatio = 0.9f, stiffness = 480f))
			) {
				UiSearchBar(
					query = query,
					onQueryChange = { query = it },
					placeholder = stringResource(R.string.search_hint),
					onSearch = {
						if (trimmed.length >= MIN_SEARCH_QUERY_LENGTH) {
							searchViewModel.search(trimmed, force = true)
						}
					},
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
			refreshingText = stringResource(R.string.refreshing_apps),
			refreshingSubtitle = stringResource(R.string.refresh_apps_subtitle),
			doneText = stringResource(R.string.refresh_done),
			doneSubtitle = stringResource(R.string.refresh_done_subtitle),
			onRefresh = { viewModel.refresh(load = false) }
		) {
			when (state) {
				is AppsUiState.Loading -> LoadingList(contentPadding = listPadding)

				AppsUiState.Error -> ErrorState()

				is AppsUiState.Success -> when {
					trimmed.isNotEmpty() -> SearchResultsContent(
						localMatches = localMatches,
						searchState = searchState,
						listState = listState,
						contentPadding = listPadding,
						onAppClick = { infoTarget = it },
						onIgnore = onIgnoreRequest,
						onInstall = { update -> searchViewModel.install(update, handler) },
						onUpdateClick = { infoUpdateTarget = it },
						onCancel = { update -> searchViewModel.cancelInstall(update.id) },
						onPauseToggle = { update ->
							if (update.paused || searchViewModel.isPaused(update.id)) {
								searchViewModel.install(update, handler)
							} else {
								searchViewModel.pauseInstall(update.id)
							}
						}
					)

					state.apps.isEmpty() -> EmptyState(stringResource(R.string.no_apps))

					else -> AppList(state = listState, contentPadding = listPadding) {
						// 只读到个位数应用，几乎可以断定是系统没放行「获取已安装的应用信息」
						// （小米等 ROM 会在首次调用 getInstalledPackages 时弹窗，未授权就只返回自身）。
						// 此前这里什么都不提示，用户看到的就是「应用列表是空的、出现得很慢」。
						if (state.apps.size <= 3) {
							item(key = "app-list-permission-hint", contentType = "permissionHint") {
								AppListPermissionHint(state.apps.size)
							}
						}
						items(state.apps, key = { it.packageName }, contentType = { "installedCard" }) { app ->
							InstalledCard(
								app = app,
								onClick = { infoTarget = app },
								onIgnore = { onIgnoreRequest(app) },
								modifier = Modifier.animateItem()
							)
						}
					}
				}
			}
		}

		// 二次确认弹窗。放在内容同层，关闭即回到原状态。
		pendingIgnore?.let { target ->
			IgnoreConfirmDialog(
				name = target.name.ifEmpty { target.packageName },
				onConfirm = { viewModel.ignore(target.packageName) },
				onDismiss = { pendingIgnore = null }
			)
		}

		// 包名 / 签名详情（点击任意应用卡片打开）
		infoTarget?.let { target ->
			PackageSignatureDialog(
				packageName = target.packageName,
				onDismiss = { infoTarget = null }
			)
		}
		infoUpdateTarget?.let { target ->
			PackageSignatureDialog(
				packageName = target.packageName,
				update = target,
				onDismiss = { infoUpdateTarget = null }
			)
		}
	}
}

/**
 * 应用页搜索结果显示：
 *  - 已安装应用（本地过滤，即时）；
 *  - 在线搜索结果（多来源，增量到达；加载中 / 失败以轻量提示行展示）。
 */
@Composable
private fun SearchResultsContent(
	localMatches: List<AppInstalled>,
	searchState: SearchUiState,
	listState: androidx.compose.foundation.lazy.LazyListState,
	contentPadding: PaddingValues,
	onAppClick: (AppInstalled) -> Unit,
	onIgnore: (AppInstalled) -> Unit,
	onInstall: (AppUpdate) -> Unit,
	onUpdateClick: (AppUpdate) -> Unit,
	onCancel: (AppUpdate) -> Unit,
	onPauseToggle: (AppUpdate) -> Unit
) {
	val updates = (searchState as? SearchUiState.Success)?.updates.orEmpty()
	val loading = searchState is SearchUiState.Loading
	val error = searchState is SearchUiState.Error

	if (!loading && !error && localMatches.isEmpty() && updates.isEmpty()) {
		EmptyState(stringResource(R.string.no_search_results))
		return
	}
	if (localMatches.isEmpty() && loading) {
		LoadingList(contentPadding = contentPadding)
		return
	}
	if (localMatches.isEmpty() && error) {
		ErrorState()
		return
	}

	AppList(state = listState, contentPadding = contentPadding) {
		if (localMatches.isNotEmpty()) {
			item(key = "search-header-installed", contentType = TYPE_SEARCH_HEADER) {
				SearchSectionHeader(stringResource(R.string.search_section_installed), localMatches.size)
			}
			items(localMatches, key = { "installed:" + it.packageName }, contentType = { "installedCard" }) { app ->
				InstalledCard(
					app = app,
					onClick = { onAppClick(app) },
					onIgnore = { onIgnore(app) },
					modifier = Modifier.animateItem()
				)
			}
		}

		when {
			updates.isNotEmpty() -> {
				item(key = "search-header-online", contentType = TYPE_SEARCH_HEADER) {
					SearchSectionHeader(stringResource(R.string.search_section_online), updates.size)
				}
				items(
					updates,
					// 不能只用 hashCode 后的 id 做 key：不同来源/扩展返回的同名占位包名条目可能哈希碰撞，
					// 拼上原始身份字段，确保 LazyColumn 的 key 严格唯一。
					key = { "online:${it.id}:${it.packageName}:${it.officialUrl}:${it.name}" },
					contentType = { "updateCard" }
				) { update ->
					UpdateCard(
						update = update,
						onInstall = { onInstall(update) },
						onClick = { onUpdateClick(update) },
						modifier = Modifier.animateItem(),
						onCancel = { onCancel(update) },
						onPauseToggle = { onPauseToggle(update) }
					)
				}
			}

			loading -> item(key = "search-online-loading", contentType = TYPE_SEARCH_NOTE) {
				SearchStatusNote(stringResource(R.string.search_online_loading), loading = true)
			}

			error -> item(key = "search-online-error", contentType = TYPE_SEARCH_NOTE) {
				SearchStatusNote(stringResource(R.string.search_online_failed))
			}
		}
	}
}

private const val TYPE_SEARCH_HEADER = "searchHeader"
private const val TYPE_SEARCH_NOTE = "searchNote"

private fun AppsUiState.excludeSystem() = when (this) {
	is AppsUiState.Loading -> excludeSystem
	is AppsUiState.Success -> excludeSystem
	else -> false
}

private fun AppsUiState.excludeAppStore() = when (this) {
	is AppsUiState.Loading -> excludeAppStore
	is AppsUiState.Success -> excludeAppStore
	else -> false
}

private fun AppsUiState.excludeDisabled() = when (this) {
	is AppsUiState.Loading -> excludeDisabled
	is AppsUiState.Success -> excludeDisabled
	else -> false
}

/**
 * 「只读到很少应用」时的提示。
 *
 * 这不是可有可无的文案：MIUI/HyperOS 未放行「获取已安装的应用信息」时，
 * `getInstalledPackages` 只会返回应用自身，于是应用列表几乎为空 —— 用户看到的现象就是
 * 「应用半天不出来 / 没有应用」。给出原因 + 一键跳到系统设置，才有可操作性。
 */
@Composable
private fun AppListPermissionHint(count: Int) {
	val context = LocalContext.current
	val colors = frontendColors()
	UiCard(modifier = Modifier.fillMaxWidth()) {
		Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
			UiText(
				text = stringResource(R.string.app_list_permission_title),
				style = UiTextStyle.Body
			)
			UiText(
				text = stringResource(R.string.app_list_permission_summary, count),
				style = UiTextStyle.Caption,
				color = colors.secondaryText
			)
			UiButton(
				onClick = {
					runCatching {
						context.startActivity(
							android.content.Intent(
								android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
								android.net.Uri.parse("package:" + context.packageName)
							).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
						)
					}
				},
				modifier = Modifier.fillMaxWidth()
			) {
				UiText(
					text = stringResource(R.string.app_list_permission_action),
					style = UiTextStyle.Label,
					color = colors.onPrimary
				)
			}
		}
	}
}
