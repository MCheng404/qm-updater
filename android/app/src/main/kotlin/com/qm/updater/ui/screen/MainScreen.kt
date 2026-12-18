package com.qm.updater.ui.screen

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.res.stringResource
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.qm.updater.R
import com.qm.updater.data.ui.ActiveInstallState
import com.qm.updater.data.ui.Screen
import com.qm.updater.data.ui.SettingsRoute
import com.qm.updater.ui.component.InstallProgressBanner
import com.qm.updater.ui.frontend.AppearanceConfig
import com.qm.updater.ui.frontend.FrontendTheme
import com.qm.updater.ui.frontend.GlassSnackbarHost
import com.qm.updater.ui.frontend.UiBackground
import com.qm.updater.ui.frontend.GlassSnackbarState
import com.qm.updater.ui.frontend.LocalPageScrollStateReporter
import com.qm.updater.ui.frontend.PageScrollStateReporter
import com.qm.updater.ui.frontend.MiuixSnackbar
import com.qm.updater.ui.frontend.UiBottomBar
import com.qm.updater.ui.frontend.UiDockSearchButton
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiScaffold
import com.qm.updater.ui.frontend.UiTab
import com.qm.updater.ui.frontend.effective
import com.qm.updater.util.Badger
import com.qm.updater.util.SnackBar
import com.qm.updater.util.Themer
import com.qm.updater.viewmodel.AboutViewModel
import com.qm.updater.viewmodel.AppsViewModel
import com.qm.updater.viewmodel.MainViewModel
import com.qm.updater.viewmodel.SearchViewModel
import com.qm.updater.viewmodel.SettingsViewModel
import com.qm.updater.viewmodel.UpdatesViewModel
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationScrollState
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioNavigationScrollState
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import top.yukonga.miuix.kmp.basic.SnackbarHostState as MiuixSnackbarHostState

@Composable
fun MainScreen(mainViewModel: MainViewModel = koinViewModel()) {
	val appsViewModel: AppsViewModel = koinViewModel()
	val updatesViewModel: UpdatesViewModel = koinViewModel()
	val searchViewModel: SearchViewModel = koinViewModel()
	val settingsViewModel: SettingsViewModel = koinViewModel()
	val aboutViewModel: AboutViewModel = koinViewModel()

	val navController = rememberNavController()
	val backStackEntry = navController.currentBackStackEntryAsState().value
	val currentRoute = backStackEntry?.destination?.route
	// 当前可见页面的列表状态：由各页通过 LocalPageScrollStateReporter 上报，
	// 供 Glasmio 底栏驱动滚动收起（compact）与滚动提示动画。
	var activeListState by remember { mutableStateOf<LazyListState?>(null) }
	val navigationScrollState = rememberGlasmioNavigationScrollState(activeListState)
	val scrollStateReporter = remember { PageScrollStateReporter { state -> activeListState = state } }
	LaunchedEffect(currentRoute) { navigationScrollState.expand() }

	// 主题（Int：0 跟随系统 / 1 深色 / 2 浅色 / 3 动态取色 / 4 纯黑）
	val theme = koinInject<Themer>().flow().collectAsStateWithLifecycle().value
	// 双前端架构：0 = Miuix，1 = Liquid Glass。切前端与切主题一样，整棵树即时重组，无需重启。
	val settings = settingsViewModel.state().collectAsStateWithLifecycle().value
	val appearance = remember(settings) {
		AppearanceConfig.fromSettings(
			accentColor = settings.accentColor,
			fontScalePercent = settings.fontScale,
			topBarBlurRadius = settings.topBarBlurRadius,
			dockBlurRadius = settings.dockBlurRadius,
			blurTintPercent = settings.blurTintAlpha,
			blurQualityLevel = settings.blurQuality,
			glassCardIntensityPercent = settings.glassCardIntensity,
			wallpaperIntensityPercent = settings.wallpaperIntensity,
			wallpaperBlurRadius = settings.wallpaperBlurRadius,
			appIconCornerPercent = settings.appIconCorner
		)
	}
	val frontend = UiFrontend.fromId(settings.uiFrontend).effective()
	// 悬浮底栏：Liquid Glass 始终悬浮；Miuix 由设置开关控制（默认开启）
	val floatingBottomBar = frontend == UiFrontend.LIQUID_GLASS || settings.floatingBottomBar
	// 首次安装启动时自动进入引导设置；完成后写入偏好，设置页可随时重新打开。
	var onboardingActive by rememberSaveable { mutableStateOf(!settings.onboardingCompleted) }
	// 步骤状态提升到 FrontendTheme 外层，切换前端导致整棵主题子树重建时不会丢失进度。
	var onboardingStep by rememberSaveable { mutableIntStateOf(0) }

	// 页面内搜索触发信号：底栏搜索按钮 / 启动偏好「应用页搜索」/ 旧版 lastTab=search 迁移
	val startWithSearch = remember { mainViewModel.shouldStartWithSearch() }
	var appsSearchToken by rememberSaveable { mutableLongStateOf(if (startWithSearch) 1L else 0L) }
	var updatesSearchToken by rememberSaveable { mutableLongStateOf(0L) }
	// 离开应用 / 更新主页面时递增对应页面的搜索重置信号：
	// NavHost 会用 saveState/restoreState 保留页面内 rememberSaveable 状态，
	// 若不主动重置，切去别的页面再切回来时搜索框仍会保持展开与旧关键词。
	var appsSearchResetToken by rememberSaveable { mutableLongStateOf(0L) }
	var updatesSearchResetToken by rememberSaveable { mutableLongStateOf(0L) }
	var lastTopRoute by rememberSaveable { mutableStateOf<String?>(null) }
	LaunchedEffect(currentRoute) {
		val topRoute = currentRoute?.substringBefore("/") ?: return@LaunchedEffect
		val previous = lastTopRoute
		if (previous != null && topRoute != previous) {
			when (previous) {
				Screen.Apps.route -> appsSearchResetToken += 1
				Screen.Updates.route -> updatesSearchResetToken += 1
			}
		}
		lastTopRoute = topRoute
	}

	// 首帧触发一次刷新
	LaunchedEffect(Unit) {
		mainViewModel.refresh(appsViewModel, updatesViewModel)
	}

	// 提示消息：两套前端各自一个宿主，按当前生效前端分流
	val miuixSnackbarState = remember { MiuixSnackbarHostState() }
	val glassSnackbarState = remember { GlassSnackbarState() }
	val snackBar = koinInject<SnackBar>()
	LaunchedEffect(snackBar, frontend) {
		snackBar.flow().collect {
			when (frontend) {
				UiFrontend.MIUIX -> miuixSnackbarState.showSnackbar(it)
				UiFrontend.LIQUID_GLASS -> glassSnackbarState.show(it)
			}
		}
	}

	// 通知点击进入（冷启动 + 热启动）
	val activity = LocalActivity.current as? ComponentActivity
	LaunchedEffect(activity) {
		mainViewModel.processIntent(activity?.intent, updatesViewModel, navController)
	}
	IntentListener(mainViewModel, updatesViewModel, navController)

	FrontendTheme(
		theme = theme,
		frontend = UiFrontend.fromId(settings.uiFrontend),
		gpuAcceleration = settings.gpuAcceleration,
		background = UiBackground(
			style = settings.backgroundStyle,
			solidColor = Color(settings.backgroundSolidColor),
			imageUri = settings.backgroundImageUri,
			dim = settings.backgroundDim / 100f
		),
		cardOpacity = settings.cardOpacity / 100f,
		appearance = appearance
	) {
		Box(Modifier.fillMaxSize()) {
			UiScaffold(
				floatingBottomBar = floatingBottomBar,
				snackbarHost = {
					when (frontend) {
						UiFrontend.MIUIX -> MiuixSnackbar(miuixSnackbarState)
						UiFrontend.LIQUID_GLASS -> GlassSnackbarHost(glassSnackbarState)
					}
				},
				bottomBar = {
					BottomBar(
						mainViewModel = mainViewModel,
						navController = navController,
						showSearchButton = settings.dockSearchButton && floatingBottomBar,
						floatingBottomBar = floatingBottomBar,
						onSearchRequest = { targetRoute ->
							if (targetRoute == Screen.Updates.route) {
								updatesSearchToken += 1
							} else {
								appsSearchToken += 1
							}
						},
						navigationScrollState = navigationScrollState
					)
				}
			) { padding ->
				CompositionLocalProvider(LocalPageScrollStateReporter provides scrollStateReporter) {
					NavHost(
						navController = navController,
						// consumeWindowInsets 是这里的关键：
						// Miuix 的 Scaffold 在没有 topBar 时会把「状态栏内边距」加到 padding 上；
						// 而顶栏 **无条件**再加一次顶部系统栏内边距，
						// 于是顶部被顶两次状态栏高度。消费掉 padding 后，
						// 顶栏内部的 windowInsetsPadding 会解析为 0，顶部只保留一次内边距。
						// （Liquid Glass 前端 UiScaffold 传入的 padding 为 0，不受影响。）
						modifier = Modifier
							.padding(padding)
							.consumeWindowInsets(padding)
							.nestedScroll(navigationScrollState.nestedScrollConnection),
						mainViewModel = mainViewModel,
						appsViewModel = appsViewModel,
						updatesViewModel = updatesViewModel,
						searchViewModel = searchViewModel,
						settingsViewModel = settingsViewModel,
						aboutViewModel = aboutViewModel,
						appsSearchToken = appsSearchToken,
						updatesSearchToken = updatesSearchToken,
						appsSearchResetToken = appsSearchResetToken,
						updatesSearchResetToken = updatesSearchResetToken,
						sourcesAlwaysExpanded = settings.updateSourcesAlwaysExpanded,
						onOpenOnboarding = {
							onboardingStep = 0
							onboardingActive = true
						}
					)
				}
			}

			if (onboardingActive) {
				OnboardingScreen(
					viewModel = settingsViewModel,
					theme = theme,
					canDismiss = settings.onboardingCompleted,
					step = onboardingStep,
					onStepChange = { onboardingStep = it },
					onFinish = {
						settingsViewModel.completeOnboarding()
						onboardingStep = 0
						onboardingActive = false
					},
					onDismiss = {
						onboardingStep = 0
						onboardingActive = false
					}
				)
			}
		}
	}
}

@Composable
fun IntentListener(
	mainViewModel: MainViewModel,
	updatesViewModel: UpdatesViewModel,
	navController: NavController
) {
	val activity = LocalActivity.current as? ComponentActivity ?: return
	DisposableEffect(activity) {
		val listener = Consumer<Intent> {
			mainViewModel.processIntent(it, updatesViewModel, navController)
		}
		activity.addOnNewIntentListener(listener)
		onDispose { activity.removeOnNewIntentListener(listener) }
	}
}

@Composable
fun BottomBar(
	mainViewModel: MainViewModel,
	navController: NavController,
	showSearchButton: Boolean = false,
	floatingBottomBar: Boolean = false,
	onSearchRequest: (targetRoute: String) -> Unit = {},
	navigationScrollState: GlasmioNavigationScrollState? = null
) {
	val badges = koinInject<Badger>().flow().collectAsStateWithLifecycle().value
	val backStackEntry = navController.currentBackStackEntryAsState().value
	val selectedRoute = backStackEntry?.destination?.route

	val tabs = mainViewModel.screens.map { screen ->
		UiTab(
			route = screen.route,
			label = stringResource(screen.resourceId),
			icon = screen.icon,
			badge = badges[screen.route].orEmpty().ifEmpty { null }
		)
	}
	val searchButton = if (showSearchButton && floatingBottomBar) {
		UiDockSearchButton(
			label = stringResource(R.string.tab_search),
			onClick = {
				// iOS 逻辑：当前在「更新」页就搜索更新；其他页面都进入「应用」页搜索
				val targetRoute = if (selectedRoute == Screen.Updates.route) {
					Screen.Updates.route
				} else {
					Screen.Apps.route
				}
				if (selectedRoute != targetRoute) {
					mainViewModel.navigateTo(navController, targetRoute)
				}
				onSearchRequest(targetRoute)
			}
		)
	} else {
		null
	}
	val activeInstall = mainViewModel.activeInstall().collectAsStateWithLifecycle().value
	// 退出动画期间 activeInstall 已变 null，保留最后一条状态用于滑出动画
	var lastInstall by remember { mutableStateOf<ActiveInstallState?>(null) }
	LaunchedEffect(activeInstall) {
		if (activeInstall != null) lastInstall = activeInstall
	}
	Column(
		modifier = Modifier.fillMaxWidth(),
		horizontalAlignment = Alignment.CenterHorizontally
	) {
		// 有应用正在更新时，在底栏上方绘制全局进度条与信息
		AnimatedVisibility(
			visible = activeInstall != null,
			enter = fadeIn(tween(180)) + slideInVertically(tween(240)) { it / 3 },
			exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 3 }
		) {
			(activeInstall ?: lastInstall)?.let { InstallProgressBanner(it) }
		}
		UiBottomBar(
			tabs = tabs,
			selectedRoute = selectedRoute,
			onSelect = { tab -> mainViewModel.navigateTo(navController, tab.route) },
			searchButton = searchButton,
			navigationScrollState = navigationScrollState,
			floatingBottomBar = floatingBottomBar
		)
	}
}

@Composable
fun NavHost(
	navController: NavHostController,
	modifier: Modifier,
	mainViewModel: MainViewModel,
	appsViewModel: AppsViewModel,
	updatesViewModel: UpdatesViewModel,
	searchViewModel: SearchViewModel,
	settingsViewModel: SettingsViewModel,
	aboutViewModel: AboutViewModel,
	appsSearchToken: Long = 0L,
	updatesSearchToken: Long = 0L,
	appsSearchResetToken: Long = 0L,
	updatesSearchResetToken: Long = 0L,
	sourcesAlwaysExpanded: Boolean = false,
	onOpenOnboarding: () -> Unit = {}
) = NavHost(
	navController = navController,
	startDestination = mainViewModel.getStartRoute(),
	modifier = modifier,
	enterTransition = { navEnterTransition() },
	exitTransition = { navExitTransition() },
	popEnterTransition = { navPopEnterTransition() },
	popExitTransition = { navPopExitTransition() }
) {
	composable(Screen.Apps.route) {
		AppsScreen(appsViewModel, searchViewModel, appsSearchToken, appsSearchResetToken)
	}
	composable(Screen.Updates.route) {
		UpdatesScreen(updatesViewModel, updatesSearchToken, sourcesAlwaysExpanded, updatesSearchResetToken)
	}
	composable(Screen.Settings.route) {
		SettingsScreen(
			viewModel = settingsViewModel,
			onNavigate = { navController.navigate(it) },
			onOpenOnboarding = onOpenOnboarding
		)
	}

	// ---- 设置二级页 ----
	// 全部注册在同一层级（不进 bottomBar），返回键直接 pop 回设置主页面。
	// 路由常量集中在 SettingsRoute，避免字符串散落在两处写错。
	composable(SettingsRoute.SOURCES) {
		SourcesSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.EXTENSIONS) {
		ExtensionSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.FILTER) {
		FilterSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.INSTALL) {
		InstallSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.NETWORK) {
		NetworkSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.PROXY) {
		ProxySettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.MCP) {
		McpSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.ALARM) {
		AlarmSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.APPEARANCE) {
		AppearanceSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.ABOUT) {
		AboutSettingsPage(
			viewModel = settingsViewModel,
			aboutViewModel = aboutViewModel,
			onBack = { navController.popBackStack() },
			onOpenDeveloper = { navController.navigate(SettingsRoute.DEVELOPER) }
		)
	}
	composable(SettingsRoute.DEVELOPER) {
		DeveloperSettingsPage(
			vm = settingsViewModel,
			onBack = { navController.popBackStack() },
			onNavigate = { navController.navigate(it) },
			onOpenOnboarding = onOpenOnboarding
		)
	}
}

/** iOS 风格页面转场弹簧：响应快、略微过冲，进入与返回使用同一物理参数。 */
private val NavPageSpring = spring<IntOffset>(
	dampingRatio = 0.86f,
	stiffness = 380f,
	visibilityThreshold = IntOffset(1, 1)
)

private fun isTopLevelNavRoute(route: String?): Boolean =
	route == Screen.Apps.route || route == Screen.Updates.route || route == Screen.Settings.route

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.isTabSwitch(): Boolean {
	val from = initialState.destination.route
	val to = targetState.destination.route
	return from != to && isTopLevelNavRoute(from) && isTopLevelNavRoute(to)
}

/**
 * 转场：
 *  - 顶部标签之间切换：轻量淡入 + 轻微放大（无横向位移，符合 iOS Tab 切换）；
 *  - 进入设置二级页：新页面从右侧整页推入，旧页面向左退让 28% 并压暗；
 *  - 返回：反向播放，上一页从左侧 28% 滑回并恢复亮度，当前页向右退出。
 */
private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navEnterTransition(): EnterTransition =
	if (isTabSwitch()) {
		fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(260))
	} else {
		slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, NavPageSpring) { it } +
			fadeIn(tween(160, delayMillis = 40))
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navExitTransition(): ExitTransition =
	if (isTabSwitch()) {
		fadeOut(tween(160)) + scaleOut(targetScale = 0.985f, animationSpec = tween(180))
	} else {
		slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, NavPageSpring) {
			-(it * 0.28f).toInt()
		} + fadeOut(tween(220), targetAlpha = 0.86f)
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navPopEnterTransition(): EnterTransition =
	if (isTabSwitch()) {
		fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(260))
	} else {
		slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, NavPageSpring) {
			(it * 0.28f).toInt()
		} + fadeIn(tween(200), initialAlpha = 0.86f)
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navPopExitTransition(): ExitTransition =
	if (isTabSwitch()) {
		fadeOut(tween(160)) + scaleOut(targetScale = 0.985f, animationSpec = tween(180))
	} else {
		slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, NavPageSpring) { it } +
			fadeOut(tween(200), targetAlpha = 0.94f)
	}