package com.qm.updater.ui.screen

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberPlatformOverscrollFactory
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import com.qm.updater.data.ui.InstallBannerPosition
import com.qm.updater.data.ui.Screen
import com.qm.updater.data.ui.SettingsRoute
import com.qm.updater.data.ui.SettingsSnapshot
import com.qm.updater.ui.component.InstallProgressBannerHost
import com.qm.updater.ui.component.SelfUpdateDialogHost
import com.qm.updater.ui.frontend.AppearanceConfig
import com.qm.updater.ui.frontend.BackExitDirection
import com.qm.updater.ui.frontend.FrontendTheme
import com.qm.updater.ui.frontend.GlassSnackbarHost
import com.qm.updater.ui.frontend.UiBackground
import com.qm.updater.ui.frontend.GlassSnackbarState
import com.qm.updater.ui.frontend.IosBounceOverscrollFactory
import com.qm.updater.ui.frontend.ProvideInstallAccessBadgeText
import com.qm.updater.ui.frontend.LocalPageScrollStateReporter
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.PageScrollStateReporter
import com.qm.updater.ui.frontend.MiuixSnackbar
import com.qm.updater.ui.frontend.PredictiveBackPolicy
import com.qm.updater.ui.frontend.PredictiveBackStyle
import com.qm.updater.ui.frontend.ScrollFeel
import com.qm.updater.ui.frontend.ScrollStyle
import com.qm.updater.ui.frontend.TabSwitchPolicy
import com.qm.updater.ui.frontend.TabSwitchStyle
import com.qm.updater.ui.frontend.UiBottomBar
import com.qm.updater.ui.frontend.UiDockSearchButton
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiScaffold
import com.qm.updater.ui.frontend.UiTab
import com.qm.updater.ui.frontend.effective
import com.qm.updater.ui.frontend.gpuAccelerationActive
import com.qm.updater.ui.theme.isDarkTheme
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
import kotlinx.coroutines.delay
import kotlin.math.abs
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import top.yukonga.miuix.kmp.basic.SnackbarHostState as MiuixSnackbarHostState

/**
 * 路由相关的轻量副作用：只在本组件内订阅当前路由，
 * 避免 NavHost 首次确定起始目的地（null → 路由）或切换标签时导致 MainScreen 整页重组。
 */
@Composable
private fun NavigationRouteEffects(
	navController: NavHostController,
	navigationScrollState: GlasmioNavigationScrollState,
	onLeaveApps: () -> Unit,
	onLeaveUpdates: () -> Unit
) {
	val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
	var lastTopRoute by rememberSaveable { mutableStateOf<String?>(null) }
	LaunchedEffect(currentRoute) {
		navigationScrollState.expand()
		val topRoute = currentRoute?.substringBefore("/") ?: return@LaunchedEffect
		val previous = lastTopRoute
		if (previous != null && topRoute != previous) {
			when (previous) {
				Screen.Apps.route -> onLeaveApps()
				Screen.Updates.route -> onLeaveUpdates()
			}
		}
		lastTopRoute = topRoute
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainScreen(mainViewModel: MainViewModel = koinViewModel()) {
	val appsViewModel: AppsViewModel = koinViewModel()
	val updatesViewModel: UpdatesViewModel = koinViewModel()
	val searchViewModel: SearchViewModel = koinViewModel()
	val settingsViewModel: SettingsViewModel = koinViewModel()
	val aboutViewModel: AboutViewModel = koinViewModel()

	val navController = rememberNavController()
	// 当前可见页面的列表状态：由各页通过 LocalPageScrollStateReporter 上报，
	// 供 Glasmio 底栏驱动滚动收起（compact）与滚动提示动画。
	var activeListState by remember { mutableStateOf<LazyListState?>(null) }
	val navigationScrollState = rememberGlasmioNavigationScrollState(activeListState)
	val scrollStateReporter = remember { PageScrollStateReporter { state -> activeListState = state } }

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
			appIconCornerPercent = settings.appIconCorner,
			contentCardBlur = settings.contentCardBlur
		)
	}
	// 界面风格切换过渡：
	//  - requestedFrontend 随设置立即变化，但界面实际渲染的 frontend 要等遮罩+模糊遮到最浓时才切换，
	//    避免两套设计系统在屏幕上硬切；
	//  - switchProgress 0→1（模糊/遮罩增强）→ 切换前端 → 1→0（模糊/遮罩减弱）。
	val requestedFrontend = UiFrontend.fromId(settings.uiFrontend).effective()
	var displayedFrontend by remember { mutableStateOf(requestedFrontend) }
	val switchProgress = remember { Animatable(0f) }
	LaunchedEffect(requestedFrontend) {
		while (displayedFrontend != requestedFrontend) {
			val target = requestedFrontend
			val fadeInMs = ((1f - switchProgress.value) * SWITCH_BLUR_IN_MS).toInt().coerceAtLeast(80)
			switchProgress.animateTo(1f, tween(fadeInMs, easing = FastOutSlowInEasing))
			// 遮罩最浓的一刻替换前端，用户看不到硬切换
			displayedFrontend = target
			val fadeOutMs = (switchProgress.value * SWITCH_BLUR_OUT_MS).toInt().coerceAtLeast(120)
			switchProgress.animateTo(0f, tween(fadeOutMs, easing = LinearOutSlowInEasing))
		}
	}
	val frontend = displayedFrontend
	// 悬浮底栏：Liquid Glass 始终悬浮；Miuix 由设置开关控制（默认开启）
	val floatingBottomBar = frontend == UiFrontend.LIQUID_GLASS || settings.floatingBottomBar
	// 全局下载/安装通知栏状态：底部放在底栏上方，顶部悬浮在状态栏下方
	val activeInstall = mainViewModel.activeInstall().collectAsStateWithLifecycle().value
	// 应用自身更新弹窗状态（启动静默检查 / 关于页手动检查共用）
	val selfUpdateState by aboutViewModel.selfUpdateState().collectAsStateWithLifecycle()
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

	// 主界面左右滑动切换界面（应用 / 更新 / 设置）：仅顶级页面生效，可在外观设置关闭。
	// 注意：不在这里读取 currentBackStackEntryAsState，避免 NavHost 首次确定起始路由时
	// 触发整个 MainScreen（包含全部页面与玻璃容器）重新组合/布局；手势结束时再从
	// NavController 读取当前目的地即可。
	val tabRoutes = remember(mainViewModel) { mainViewModel.screens.map { it.route } }
	val tabSwipeModifier = Modifier.pointerInput(settings.tabSwipeEnabled, onboardingActive, tabRoutes) {
		if (!settings.tabSwipeEnabled || onboardingActive) return@pointerInput
		val threshold = 64.dp.toPx()
		// 快速轻扫时即使滑动距离不够，也按松手速度判定方向，手感更接近系统手势。
		val flingVelocityThreshold = 420.dp.toPx()
		val velocityTracker = VelocityTracker()
		var dragTotal = 0f
		detectHorizontalDragGestures(
			onDragStart = {
				dragTotal = 0f
				velocityTracker.resetTracking()
			},
			onDragCancel = {
				dragTotal = 0f
				velocityTracker.resetTracking()
			},
			onDragEnd = {
				val velocityX = velocityTracker.calculateVelocity().x
				val step = when {
					abs(velocityX) >= flingVelocityThreshold -> if (velocityX < 0f) 1 else -1
					abs(dragTotal) >= threshold -> if (dragTotal < 0f) 1 else -1
					else -> 0
				}
				val currentRoute = navController.currentDestination?.route
				val fromIndex = tabRoutes.indexOf(currentRoute)
				val targetIndex = fromIndex + step
				dragTotal = 0f
				velocityTracker.resetTracking()
				if (fromIndex >= 0 && targetIndex in tabRoutes.indices) {
					mainViewModel.navigateTo(navController, tabRoutes[targetIndex])
				}
			},
			onHorizontalDrag = { change, dragAmount ->
				velocityTracker.addPosition(change.uptimeMillis, change.position)
				change.consume()
				dragTotal += dragAmount
			}
		)
	}

	// 首帧触发一次刷新：稍作延迟，让首屏完成布局绘制，避免包扫描/root dex 与首帧组合争抢 CPU
	LaunchedEffect(Unit) {
		delay(220)
		mainViewModel.refresh(appsViewModel, updatesViewModel)
	}
	// 完成引导后静默检查一次应用自身更新；有新版本时弹出带更新日志的悬浮弹窗
	LaunchedEffect(settings.onboardingCompleted) {
		if (settings.onboardingCompleted) {
			delay(900)
			aboutViewModel.autoCheckSelfUpdate()
		}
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

	// 风格切换过渡参数：整屏高斯模糊 + 主题化遮罩，遮罩最浓时切换前端
	val darkTheme = isDarkTheme(theme)
	val switchBlurEnabled = gpuAccelerationActive(settings.gpuAcceleration)
	val switchScrimColor = if (darkTheme) Color(0xFF0A0A0C) else Color.White
	val switchScrimPeak = if (switchBlurEnabled) {
		if (darkTheme) 0.34f else 0.44f
	} else {
		0.9f
	}

	Box(Modifier.fillMaxSize()) {
		StyleSwitchBlur(
			progress = switchProgress,
			maxBlur = SWITCH_BLUR_RADIUS,
			enabled = switchBlurEnabled
		) {
			FrontendTheme(
				theme = theme,
				frontend = displayedFrontend,
				gpuAcceleration = settings.gpuAcceleration,
				background = UiBackground(
					style = settings.backgroundStyle,
					dynamicStyle = settings.backgroundDynamicStyle,
					solidColor = Color(settings.backgroundSolidColor),
					imageUri = settings.backgroundImageUri,
					dim = settings.backgroundDim / 100f
				),
				cardOpacity = settings.cardOpacity / 100f,
				appearance = appearance,
				accentSource = settings.accentSource
			) {
				// 全局滑动风格：经典使用系统平台回弹，iOS / 自定义使用自研橡皮筋 + 弹簧回弹。
				val scrollStyle = ScrollStyle.fromId(settings.scrollStyle)
				val scrollScope = rememberCoroutineScope()
				val platformOverscrollFactory = rememberPlatformOverscrollFactory()
				val bounceOverscrollFactory = remember(
					scrollStyle,
					settings.scrollBounceResistance,
					settings.scrollBounceMaxFraction,
					settings.scrollBounceStiffness,
					settings.scrollFlingBounce,
					scrollScope
				) {
					IosBounceOverscrollFactory(
						ScrollFeel.configFor(
							scrollStyle,
							settings.scrollBounceResistance,
							settings.scrollBounceMaxFraction,
							settings.scrollBounceStiffness,
							settings.scrollFlingBounce
						),
						scrollScope
					)
				}
				val scrollOverscrollFactory = when (scrollStyle) {
					ScrollStyle.CLASSIC -> platformOverscrollFactory
					ScrollStyle.IOS, ScrollStyle.CUSTOM -> bounceOverscrollFactory
				}
				CompositionLocalProvider(LocalOverscrollFactory provides scrollOverscrollFactory) {
				Box(Modifier.fillMaxSize()) {
			UiScaffold(
				floatingBottomBar = floatingBottomBar,
				// 只有底部玻璃安装横幅显示时才挂 Haze 采样源，空闲时不额外录制整页内容
				glassBannerHazeEnabled = activeInstall != null &&
					settings.installBannerPosition == InstallBannerPosition.BOTTOM,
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
						activeInstall = activeInstall,
						showInstallBanner = settings.installBannerPosition == InstallBannerPosition.BOTTOM,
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
				ProvideInstallAccessBadgeText(
					enabled = settings.showInstallBadge,
					installMode = settings.installMode,
					useShizuku = settings.useShizuku,
					onClick = {
						if (navController.currentDestination?.route != SettingsRoute.INSTALL) {
							navController.navigate(SettingsRoute.INSTALL)
						}
					}
				) {
					CompositionLocalProvider(
						LocalPageScrollStateReporter provides scrollStateReporter
					) {
						NavigationRouteEffects(
							navController = navController,
							navigationScrollState = navigationScrollState,
							onLeaveApps = { appsSearchResetToken += 1 },
							onLeaveUpdates = { updatesSearchResetToken += 1 }
						)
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
							.nestedScroll(navigationScrollState.nestedScrollConnection)
							.then(tabSwipeModifier),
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
						settings = settings,
						onOpenOnboarding = {
							onboardingStep = 0
							onboardingActive = true
						}
					)
					}
				}
			}

			if (settings.installBannerPosition == InstallBannerPosition.TOP) {
				InstallProgressBannerHost(
					activeInstall = activeInstall,
					slideFromBottom = false,
					modifier = Modifier
						.align(Alignment.TopCenter)
						.statusBarsPadding()
						.padding(top = 4.dp)
						.zIndex(10f)
				)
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
			SelfUpdateDialogHost(
				state = selfUpdateState,
				onDismiss = aboutViewModel::dismissSelfUpdateDialog,
				onStartOrResume = aboutViewModel::startOrResumeSelfUpdate,
				onPause = aboutViewModel::pauseSelfUpdate,
				onCancel = aboutViewModel::cancelSelfUpdate
			)
			}
		}
		}
		}

		// 全局遮罩：随切换进度先渐显再渐隐
		Canvas(modifier = Modifier.matchParentSize()) {
			val progress = switchProgress.value
			if (progress > 0.001f) {
				drawRect(color = switchScrimColor.copy(alpha = switchScrimPeak * progress))
			}
		}
	}
}

/**
 * 风格切换过渡的模糊宿主：只在这里读取动画进度并对其内容施加 [Modifier.blur]，
 * 进度变化仅重组这个小壳体，不带动整个 MainScreen 重组；空闲（进度 0）时不挂任何图形层，
 * 避免自绘 graphicsLayer 每帧重设 RenderEffect 引起的无限重绘（曾导致整屏卡死、触摸无响应）。
 */
@Composable
private fun StyleSwitchBlur(
	progress: Animatable<Float, AnimationVector1D>,
	maxBlur: Dp,
	enabled: Boolean,
	content: @Composable () -> Unit
) {
	val blur = if (enabled) maxBlur * progress.value else 0.dp
	Box(
		modifier = Modifier
			.fillMaxSize()
			.then(
				if (blur > 0.05.dp) {
					Modifier.blur(blur, edgeTreatment = BlurredEdgeTreatment.Unbounded)
				} else {
					Modifier
				}
			)
	) {
		content()
	}
}

/** 风格切换过渡：模糊增强耗时、模糊减弱耗时与最大模糊半径。 */
private const val SWITCH_BLUR_IN_MS = 220
private const val SWITCH_BLUR_OUT_MS = 340
private const val SWITCH_BLUR_RADIUS_VALUE = 26f
private val SWITCH_BLUR_RADIUS = SWITCH_BLUR_RADIUS_VALUE.dp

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
	activeInstall: ActiveInstallState? = null,
	showInstallBanner: Boolean = true,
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
	val glassDock = LocalUiFrontend.current == UiFrontend.LIQUID_GLASS
	if (glassDock) {
		// Liquid Glass：通知栏与底栏共用同一个 Box 叠放——
		// 展开态卡片浮在底栏正上方；折叠态迷你胶囊与底栏紧凑圆圈共用同一行位置（覆盖在底栏之上）。
		Box(
			modifier = Modifier.fillMaxWidth(),
			contentAlignment = Alignment.BottomCenter
		) {
			UiBottomBar(
				tabs = tabs,
				selectedRoute = selectedRoute,
				onSelect = { tab -> mainViewModel.navigateTo(navController, tab.route) },
				searchButton = searchButton,
				navigationScrollState = navigationScrollState,
				floatingBottomBar = floatingBottomBar
			)
			if (showInstallBanner) {
				InstallProgressBannerHost(
					activeInstall = activeInstall,
					slideFromBottom = true,
					dockCompactProgress = navigationScrollState?.compactProgress,
					dockSearchButton = searchButton != null,
					modifier = Modifier
						.fillMaxWidth()
						.align(Alignment.BottomCenter)
				)
			}
		}
	} else {
		Column(
			modifier = Modifier.fillMaxWidth(),
			horizontalAlignment = Alignment.CenterHorizontally
		) {
			// 显示位置设为「底部」时，在底栏上方绘制全局进度条。
			if (showInstallBanner) {
				InstallProgressBannerHost(
					activeInstall = activeInstall,
					slideFromBottom = true
				)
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
	settings: SettingsSnapshot = SettingsSnapshot(),
	onOpenOnboarding: () -> Unit = {}
) = NavHost(
	navController = navController,
	startDestination = mainViewModel.getStartRoute(),
	modifier = modifier,
	enterTransition = { navEnterTransition(settings) },
	exitTransition = { navExitTransition(settings) },
	popEnterTransition = { navPopEnterTransition(settings) },
	popExitTransition = { navPopExitTransition(settings) },
	predictivePopEnterTransition = { swipeEdge -> navPredictivePopEnterTransition(swipeEdge, settings) },
	predictivePopExitTransition = { swipeEdge -> navPredictivePopExitTransition(swipeEdge, settings) }
) {
	composable(Screen.Apps.route) {
		AppsScreen(appsViewModel, searchViewModel, appsSearchToken, appsSearchResetToken)
	}
	composable(Screen.Updates.route) {
		UpdatesScreen(
			viewModel = updatesViewModel,
			searchToken = updatesSearchToken,
			sourcesAlwaysExpanded = sourcesAlwaysExpanded,
			hideOldSources = settings.hideOldUpdateSources,
			resetToken = updatesSearchResetToken,
			updateAllButtonEnabled = settings.updateAllButtonEnabled,
			updateAllButtonPosition = settings.updateAllButtonPosition
		)
	}
	composable(Screen.Settings.route) {
		SettingsScreen(
			viewModel = settingsViewModel,
			appsViewModel = appsViewModel,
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
	composable(SettingsRoute.SEARCH_SOURCES) {
		SearchSourcesSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.EXTENSIONS) {
		ExtensionSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.FILTER) {
		FilterSettingsPage(settingsViewModel) { navController.popBackStack() }
	}
	composable(SettingsRoute.IGNORED_APPS) {
		IgnoredAppsPage(
			appsViewModel = appsViewModel,
			onBack = { navController.popBackStack() }
		)
	}
	composable(SettingsRoute.INSTALL) {
		InstallSettingsPage(
			vm = settingsViewModel,
			onBack = { navController.popBackStack() },
			onOpenWirelessAdb = { navController.navigate(SettingsRoute.WIRELESS_ADB) }
		)
	}
	composable(SettingsRoute.WIRELESS_ADB) {
		WirelessAdbPage(settingsViewModel) { navController.popBackStack() }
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

private fun topLevelTabIndex(route: String?): Int = when (route) {
	Screen.Apps.route -> 0
	Screen.Updates.route -> 1
	Screen.Settings.route -> 2
	else -> -1
}

/** 目标页在底栏顺序里是否位于来源页右侧（用于决定滑动/层叠方向）。 */
private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.tabForward(): Boolean =
	topLevelTabIndex(targetState.destination.route) > topLevelTabIndex(initialState.destination.route)

/**
 * 主界面标签切换入场：按「外观 → 切换动画风格」选择，方向跟随底栏顺序或滑动手势方向。
 *  - 滑动平移：整页沿手势方向平移 + 轻微淡化；
 *  - 淡入缩放：无横向位移，轻量淡入 + 轻微放大；
 *  - 层叠视差：新页从侧边滑入 62% 并轻微放大，旧页小幅退让。
 */
private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.tabEnterTransition(
	settings: SettingsSnapshot,
	forward: Boolean
): EnterTransition {
	val style = TabSwitchPolicy.resolve(settings.tabSwitchStyle, settings.uiFrontend)
	val slideDirection = if (forward) {
		AnimatedContentTransitionScope.SlideDirection.Start
	} else {
		AnimatedContentTransitionScope.SlideDirection.End
	}
	return when (style) {
		TabSwitchStyle.FADE_SCALE ->
			fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(260))
		TabSwitchStyle.SLIDE ->
			slideIntoContainer(slideDirection, NavPageSpring) { it } +
				fadeIn(tween(160), initialAlpha = 0.92f)
		TabSwitchStyle.STACK, TabSwitchStyle.FOLLOW_STYLE ->
			slideIntoContainer(slideDirection, NavPageSpring) { (it * 0.62f).toInt() } +
				scaleIn(
					initialScale = 0.94f,
					animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f)
				) +
				fadeIn(tween(180), initialAlpha = 0.78f)
	}
}

/** 主界面标签切换退场，与 [tabEnterTransition] 配对。 */
private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.tabExitTransition(
	settings: SettingsSnapshot,
	forward: Boolean
): ExitTransition {
	val style = TabSwitchPolicy.resolve(settings.tabSwitchStyle, settings.uiFrontend)
	val slideDirection = if (forward) {
		AnimatedContentTransitionScope.SlideDirection.Start
	} else {
		AnimatedContentTransitionScope.SlideDirection.End
	}
	return when (style) {
		TabSwitchStyle.FADE_SCALE ->
			fadeOut(tween(160)) + scaleOut(targetScale = 0.985f, animationSpec = tween(180))
		TabSwitchStyle.SLIDE ->
			slideOutOfContainer(slideDirection, NavPageSpring) { it } +
				fadeOut(tween(160), targetAlpha = 0.92f)
		TabSwitchStyle.STACK, TabSwitchStyle.FOLLOW_STYLE ->
			slideOutOfContainer(slideDirection, NavPageSpring) { (it * 0.26f).toInt() } +
				scaleOut(targetScale = 0.97f, animationSpec = tween(200)) +
				fadeOut(tween(180), targetAlpha = 0.72f)
	}
}

/**
 * 转场：
 *  - 顶部标签之间切换：按设置的主界面切换动画风格（默认跟随双前端风格）；
 *  - 进入设置二级页：新页面从右侧整页推入，旧页面向左退让 28% 并压暗；
 *  - 返回：反向播放，上一页从左侧 28% 滑回并恢复亮度，当前页向右退出。
 */
private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navEnterTransition(
	settings: SettingsSnapshot
): EnterTransition =
	if (isTabSwitch()) {
		tabEnterTransition(settings, forward = tabForward())
	} else {
		slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, NavPageSpring) { it } +
			fadeIn(tween(160, delayMillis = 40))
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navExitTransition(
	settings: SettingsSnapshot
): ExitTransition =
	if (isTabSwitch()) {
		tabExitTransition(settings, forward = tabForward())
	} else {
		slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, NavPageSpring) {
			-(it * 0.28f).toInt()
		} + fadeOut(tween(220), targetAlpha = 0.86f)
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navPopEnterTransition(
	settings: SettingsSnapshot
): EnterTransition =
	if (isTabSwitch()) {
		tabEnterTransition(settings, forward = tabForward())
	} else {
		val direction = PredictiveBackPolicy.resolveExitDirection(
			settings.predictiveBackDirection,
			PredictiveBackPolicy.SWIPE_EDGE_NONE
		)
		val style = PredictiveBackPolicy.resolveStyle(settings.predictiveBackStyle, settings.uiFrontend)
		popEnterTransitionFor(direction, style, PredictiveBackPolicy.intensityFactor(settings.predictiveBackIntensity))
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navPopExitTransition(
	settings: SettingsSnapshot
): ExitTransition =
	if (isTabSwitch()) {
		tabExitTransition(settings, forward = tabForward())
	} else {
		val direction = PredictiveBackPolicy.resolveExitDirection(
			settings.predictiveBackDirection,
			PredictiveBackPolicy.SWIPE_EDGE_NONE
		)
		val style = PredictiveBackPolicy.resolveStyle(settings.predictiveBackStyle, settings.uiFrontend)
		popExitTransitionFor(direction, style, PredictiveBackPolicy.intensityFactor(settings.predictiveBackIntensity))
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navPredictivePopEnterTransition(
	swipeEdge: Int,
	settings: SettingsSnapshot
): EnterTransition =
	if (isTabSwitch()) {
		tabEnterTransition(settings, forward = tabForward())
	} else {
		val direction = PredictiveBackPolicy.resolveExitDirection(settings.predictiveBackDirection, swipeEdge)
		val style = PredictiveBackPolicy.resolveStyle(settings.predictiveBackStyle, settings.uiFrontend)
		popEnterTransitionFor(direction, style, PredictiveBackPolicy.intensityFactor(settings.predictiveBackIntensity))
	}

private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.navPredictivePopExitTransition(
	swipeEdge: Int,
	settings: SettingsSnapshot
): ExitTransition =
	if (isTabSwitch()) {
		tabExitTransition(settings, forward = tabForward())
	} else {
		val direction = PredictiveBackPolicy.resolveExitDirection(settings.predictiveBackDirection, swipeEdge)
		val style = PredictiveBackPolicy.resolveStyle(settings.predictiveBackStyle, settings.uiFrontend)
		popExitTransitionFor(direction, style, PredictiveBackPolicy.intensityFactor(settings.predictiveBackIntensity))
	}

private fun slideDirectionFor(direction: BackExitDirection): AnimatedContentTransitionScope.SlideDirection =
	if (direction == BackExitDirection.LEFT) {
		AnimatedContentTransitionScope.SlideDirection.Start
	} else {
		AnimatedContentTransitionScope.SlideDirection.End
	}

/** 页面返回退场动画：AOSP / Miuix / 释放 三种风格共用方向参数，差异在位移、缩放与淡出幅度。 */
private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.popExitTransitionFor(
	direction: BackExitDirection,
	style: PredictiveBackStyle,
	intensity: Float
): ExitTransition {
	val slideDirection = slideDirectionFor(direction)
	return when (style) {
		PredictiveBackStyle.AOSP -> {
			slideOutOfContainer(
				slideDirection,
				tween(280, easing = FastOutSlowInEasing)
			) { it } +
				scaleOut(
					targetScale = (1f - 0.10f * intensity).coerceIn(0.75f, 0.98f),
					animationSpec = tween(280, easing = FastOutSlowInEasing)
				) +
				fadeOut(tween(260, easing = FastOutSlowInEasing), targetAlpha = 0.65f)
		}
		PredictiveBackStyle.MIUIX -> {
			slideOutOfContainer(slideDirection, NavPageSpring) { it } +
				fadeOut(tween(200), targetAlpha = 0.94f)
		}
		PredictiveBackStyle.RELEASE -> {
			val releaseSpring = spring<IntOffset>(
				dampingRatio = 0.72f,
				stiffness = 300f,
				visibilityThreshold = IntOffset(1, 1)
			)
			slideOutOfContainer(slideDirection, releaseSpring) {
				(it * 0.10f * intensity).toInt().coerceAtLeast(1)
			} +
				scaleOut(
					targetScale = (1f + 0.05f * intensity).coerceIn(1f, 1.12f),
					animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f)
				) +
				fadeOut(tween(260, easing = FastOutSlowInEasing), targetAlpha = 0f)
		}
		PredictiveBackStyle.FOLLOW_STYLE -> {
			// resolveStyle 已展开为具体风格，不会走到这里；保留兜底避免穷举告警。
			slideOutOfContainer(slideDirection, NavPageSpring) { it } +
				fadeOut(tween(200), targetAlpha = 0.94f)
		}
	}
}

/** 上一页返回时的入场动画，与退场方向保持一致但位移更小（形成层叠视差）。 */
private fun AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.popEnterTransitionFor(
	direction: BackExitDirection,
	style: PredictiveBackStyle,
	intensity: Float
): EnterTransition {
	val slideDirection = slideDirectionFor(direction)
	return when (style) {
		PredictiveBackStyle.AOSP -> {
			slideIntoContainer(
				slideDirection,
				tween(280, easing = FastOutSlowInEasing)
			) { (it * 0.22f * intensity).toInt().coerceAtLeast(1) } +
				scaleIn(
					initialScale = (1f - 0.06f * intensity).coerceIn(0.85f, 0.99f),
					animationSpec = tween(280, easing = FastOutSlowInEasing)
				) +
				fadeIn(tween(260, easing = FastOutSlowInEasing))
		}
		PredictiveBackStyle.MIUIX -> {
			slideIntoContainer(slideDirection, NavPageSpring) { (it * 0.28f).toInt() } +
				fadeIn(tween(200), initialAlpha = 0.86f)
		}
		PredictiveBackStyle.RELEASE -> {
			val releaseSpring = spring<IntOffset>(
				dampingRatio = 0.72f,
				stiffness = 300f,
				visibilityThreshold = IntOffset(1, 1)
			)
			slideIntoContainer(slideDirection, releaseSpring) {
				(it * 0.06f * intensity).toInt()
			} +
				scaleIn(
					initialScale = (1f - 0.04f * intensity).coerceIn(0.90f, 0.99f),
					animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f)
				) +
				fadeIn(tween(220))
		}
		PredictiveBackStyle.FOLLOW_STYLE -> {
			slideIntoContainer(slideDirection, NavPageSpring) { (it * 0.28f).toInt() } +
				fadeIn(tween(200), initialAlpha = 0.86f)
		}
	}
}