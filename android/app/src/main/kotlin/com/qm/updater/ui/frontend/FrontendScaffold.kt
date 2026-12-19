package com.qm.updater.ui.frontend

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qm.updater.R
import com.qm.updater.data.ui.Screen
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBarWithTrailingItem
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationScrollState
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationScrollHint
import io.github.neoruaa.glasmio.ui.CompactBottomControlSize
import io.github.neoruaa.glasmio.ui.GlasmioBarButtonItemBadge
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost as MiuixSnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState as MiuixSnackbarHostState
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 底部导航项（两套前端的底栏共用同一份数据）。 */
@Immutable
data class UiTab(
	val route: String,
	val label: String,
	val icon: ImageVector,
	val badge: String? = null,
	val symbol: SfSymbol? = null
)

/** 底栏右侧独立搜索按钮（iOS 风格，默认关闭，可在设置 → 外观中开启）。 */
@Immutable
data class UiDockSearchButton(
	val label: String,
	val onClick: () -> Unit
)

/** Liquid Glass 悬浮底栏尺寸（官方 Glasmio 导航栏本体 58dp，留白维持视觉节奏）。 */
val GlassDockHeight: Dp = 58.dp
val GlassDockHorizontalMargin: Dp = 20.dp
val GlassDockVerticalMargin: Dp = 10.dp

/** 内容最后一项与悬浮胶囊之间再多留出的空间，避免贴住玻璃边缘。 */
val GlassDockContentClearance: Dp = 8.dp

/** Liquid Glass 底栏（悬浮玻璃胶囊）本体占用的高度（不含系统导航栏 inset）。 */
val GlassDockReservedHeight: Dp =
	GlassDockHeight + GlassDockVerticalMargin * 2

/**
 * Miuix 前端启用 GPU 模糊底栏时，页面滚动内容需要预留的底部空间（底栏高度 + 余量）。
 * 0.dp 表示底栏不是悬浮层（普通 Miuix 底栏 / Liquid Glass 底栏自行处理），列表无需额外留白。
 */
val LocalBottomOverlayInset: ProvidableCompositionLocal<Dp> = compositionLocalOf { 0.dp }

/**
 * Liquid Glass 下安装在底栏位置的玻璃横幅/迷你胶囊使用的 Haze 采样源。
 *
 * 整页内容被录制为 Haze source；横幅与胶囊通过 hazeBlur 消费，实现真正的背景模糊
 * （而非仅靠半透明渐变的伪毛玻璃）。顶栏位置或非玻璃前端为 null，回落到渐变材质。
 */
val LocalGlassBannerHaze: ProvidableCompositionLocal<HazeState?> = compositionLocalOf { null }

/**
 * Liquid Glass 前端底栏使用的窗口级内容采样源：整页内容（壁纸 + 滚动列表）录制进同一个
 * Glasmio `LayerBackdrop`，底栏与独立搜索按钮再通过官方材质采样它做折射、模糊和接触融合。
 */
private val LocalDockBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * 跨前端根脚手架。
 *
 *  - Miuix：直接使用 Miuix Scaffold（底部导航 + Snackbar + 弹窗浮层宿主）；
 *  - Liquid Glass：内容层录制进 Glasmio `LayerBackdrop`，底部悬浮玻璃导航胶囊使用官方
 *    `GlasmioNavigationBar` / `GlasmioNavigationBarWithTrailingItem` 实时采样整页内容并处理
 *    选择透镜、按压形变、角标与搜索按钮接触融合；再垫一层液态玻璃壁纸。
 */
@Composable
fun UiScaffold(
	snackbarHost: @Composable () -> Unit = {},
	bottomBar: @Composable () -> Unit = {},
	/** Miuix 前端是否使用官方悬浮胶囊底栏（Liquid Glass 忽略此参数，始终悬浮）。 */
	floatingBottomBar: Boolean = false,
	/**
	 * Liquid Glass 底部安装横幅/迷你胶囊是否处于显示中。
	 * 只有为 true 时才把整页挂为 Haze 采样源，避免空闲时白白多一份全屏 Layer 录制。
	 */
	glassBannerHazeEnabled: Boolean = false,
	content: @Composable (PaddingValues) -> Unit
) {
	when (LocalUiFrontend.current) {
		// Miuix 前端：
		//  - GPU 加速开启（Android 12+）：底栏用 Haze（chrisbanes/haze）对滚到底下的页面内容做 GPU 背景模糊；
		//    页面内容延伸到底栏之下（padding.bottom = 0），由 [LocalBottomOverlayInset] 告诉列表多留底部空间；
		//  - 关闭或低版本：回落到原生不透明 Miuix NavigationBar + 原 Scaffold 内边距。
		UiFrontend.MIUIX -> {
			val customBackground = LocalUiBackground.current.hasBackdrop
			val surface = MiuixTheme.colorScheme.surface
			// 自定义背景时 Scaffold 必须透明，否则会盖住 FrontendTheme 铺在下方的背景层
			val scaffoldColor = if (customBackground) Color.Transparent else surface
			if (floatingBottomBar) {
				// Miuix 悬浮胶囊底栏（官方 FloatingNavigationBar）：
				// 胶囊自带 squircle 背景与阴影，直接叠在内容上方；内容延伸到底栏之下，
				// 由 LocalBottomOverlayInset 通知列表额外留白。
				// 胶囊本体 52dp + 系统底部留白 max(24dp, navInset)，再加 12dp 滚动余量。
				val density = LocalDensity.current
				val navInset = with(density) {
					WindowInsets.navigationBars.getBottom(this).toDp()
				}
				val overlayInset = 52.dp + maxOf(24.dp, navInset) + 12.dp
				CompositionLocalProvider(LocalBottomOverlayInset provides overlayInset) {
					MiuixScaffold(
						modifier = Modifier.fillMaxSize(),
						snackbarHost = snackbarHost,
						bottomBar = {
							Box(Modifier.fillMaxWidth()) { bottomBar() }
						},
						containerColor = scaffoldColor,
						content = { padding ->
							Box(Modifier.fillMaxSize()) {
								content(
									PaddingValues(
										start = padding.calculateStartPadding(LocalLayoutDirection.current),
										top = padding.calculateTopPadding(),
										end = padding.calculateEndPadding(LocalLayoutDirection.current),
										bottom = 0.dp
									)
								)
							}
						}
					)
				}
			} else if (!gpuAccelerationActive(LocalGpuAcceleration.current)) {
				MiuixScaffold(
					modifier = Modifier.fillMaxSize(),
					snackbarHost = snackbarHost,
					bottomBar = bottomBar,
					containerColor = scaffoldColor,
					content = content
				)
			} else {
				val hazeState = rememberHazeState()
				val appearance = LocalAppearanceConfig.current
				val dockBlur = appearance.dockBlurRadius.coerceIn(2.dp, 40.dp)
				val blurTintAlpha = appearance.blurTintAlpha.coerceIn(0f, 1f)
				val blurStyle = remember(surface, dockBlur, blurTintAlpha) {
					HazeBlurStyle {
						blurRadius(dockBlur)
						colorEffects(listOf(HazeColorEffect.tint(surface.copy(alpha = blurTintAlpha))))
						fallbackColorEffect(HazeColorEffect.tint(surface))
					}
				}
				// Miuix NavigationBar 实测高度 = ItemHeight(56dp) + max(24dp, 导航栏 inset)；再留 12dp 滚动余量
				val density = LocalDensity.current
				val navInset = with(density) {
					androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(this).toDp()
				}
				val overlayInset = 56.dp + maxOf(24.dp, navInset) + 12.dp

				CompositionLocalProvider(LocalBottomOverlayInset provides overlayInset) {
					MiuixScaffold(
						modifier = Modifier.fillMaxSize(),
						snackbarHost = snackbarHost,
						bottomBar = {
							Box(
								modifier = Modifier
									.fillMaxWidth()
									.hazeBlur(
										input = HazeInput.Sources(hazeState),
										style = blurStyle,
										// 按用户选择的模糊质量档渲染（省电 0.4 / 均衡 0.6 / 高清 1.0）
										performanceMode = HazePerformanceMode.Fixed(
											appearance.blurQuality.coerceIn(0.25f, 1f)
										),
										expandLayerBounds = false
									)
							) { bottomBar() }
						},
						containerColor = scaffoldColor,
						content = { padding ->
							// hazeSource：把整页内容录制为底栏 Haze 效果的采样源；
							// 底栏透明判断（UiBottomBar）与列表底部留白（AppList / SettingsSubPage）
							// 都读取外层 CompositionLocalProvider 提供的 LocalBottomOverlayInset。
							Box(
								modifier = Modifier
									.fillMaxSize()
									.hazeSource(hazeState)
							) {
								content(
									PaddingValues(
										start = padding.calculateStartPadding(LocalLayoutDirection.current),
										top = padding.calculateTopPadding(),
										end = padding.calculateEndPadding(LocalLayoutDirection.current),
										bottom = 0.dp
									)
								)
							}
						}
					)
				}
			}
		}

		UiFrontend.LIQUID_GLASS -> {
			// 单次录制整页内容（壁纸 + 页面列表），底部导航胶囊在其外单独合成并采样，
			// 避免控制自身被录进采样源造成递归采样。
			val contentBackdrop = rememberLayerBackdrop()
			val glassColors = LocalGlassColors.current
			val bannerHazeState = rememberHazeState()
			val density = LocalDensity.current
			val navInset = with(density) {
				androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(this).toDp()
			}
			val overlayInset = navInset + GlassDockReservedHeight + GlassDockContentClearance
			CompositionLocalProvider(
				LocalDockBackdrop provides contentBackdrop,
				LocalBottomOverlayInset provides overlayInset,
				LocalGlassBannerHaze provides bannerHazeState
			) {
				Box(Modifier.fillMaxSize()) {
					Box(
						modifier = Modifier
							.fillMaxSize()
							.glassBackdropSource(contentBackdrop)
							.trackBackdropPosition(contentBackdrop)
							.then(if (glassBannerHazeEnabled) Modifier.hazeSource(bannerHazeState) else Modifier)
					) {
						// 兜底静态背景：真正的动态壁纸由页面自己的 Glasmio 背景层绘制；
						// 这里只铺同色系静态渐变，避免同一帧叠画多份动态壁纸（页面切换时也能采到不透明底色）。
						AppBackdropFillLayer(
							dark = glassColors.isDark,
							modifier = Modifier.matchParentSize()
						)
						Box(Modifier.fillMaxSize()) {
							content(PaddingValues(0.dp))
						}
					}
					GlasmioBackdropProvider(contentBackdrop) {
						Box(Modifier.align(Alignment.BottomCenter)) { bottomBar() }
					}
					Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
				}
			}
		}
	}
}

/**
 * 旧版独立顶栏组件（保留给尚未迁移到 [UiPage] 的界面）。
 * 新页面统一使用 [UiPage]：窗口级滚动模糊 + 悬浮玻璃顶栏 + 官方 Glasmio 顶栏动作组。
 */
@Composable
fun UiTopBar(
	title: String,
	subtitle: String? = null,
	onBack: (() -> Unit)? = null,
	actions: @Composable RowScope.() -> Unit = {}
) {
	UiPageTopBarContent(title = title, subtitle = subtitle, onBack = onBack, actions = actions)
}

/** 跨前端底部导航栏。 */
@Composable
fun UiBottomBar(
	tabs: List<UiTab>,
	selectedRoute: String?,
	onSelect: (UiTab) -> Unit,
	searchButton: UiDockSearchButton? = null,
	navigationScrollState: GlasmioNavigationScrollState? = null,
	/** Miuix 前端是否使用官方悬浮胶囊底栏；独立搜索按钮仅在该模式下生效。 */
	floatingBottomBar: Boolean = false
) {
	// 设置二级页（settings/*）仍属于「设置」标签，高亮设置而不是让底部导航没有任何选中项。
	val activeRoute = if (selectedRoute?.startsWith(Screen.Settings.route + "/") == true) {
		Screen.Settings.route
	} else {
		selectedRoute
	}
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> {
			if (floatingBottomBar) {
				MiuixFloatingDock(
					tabs = tabs,
					activeRoute = activeRoute,
					onSelect = onSelect,
					searchButton = searchButton
				)
			} else {
				// 普通 Miuix 底栏：不使用独立搜索按钮（独立搜索按钮仅限悬浮底栏类型）。
				// GPU 模糊底栏启用时 NavigationBar 自身必须透明（否则会盖住 Haze 的模糊层），
				// 颜色与分隔线交给 Haze 的 tint 处理。
				val overlayBar = LocalBottomOverlayInset.current > 0.dp
				val customBackground = LocalUiBackground.current.hasBackdrop
				val barColor = when {
					overlayBar -> Color.Transparent
					customBackground -> MiuixTheme.colorScheme.surface.copy(alpha = 0.86f)
					else -> MiuixTheme.colorScheme.surface
				}
				NavigationBar(
					color = barColor,
					showDivider = !overlayBar && !customBackground
				) {
					MiuixNavigationItems(tabs, activeRoute, onSelect)
				}
			}
		}

		UiFrontend.LIQUID_GLASS -> GlassNavigationDock(
			tabs = tabs,
			selectedRoute = activeRoute,
			onSelect = onSelect,
			searchButton = searchButton,
			navigationScrollState = navigationScrollState
		)
	}
}

/**
 * Miuix 悬浮底栏：接入官方 [FloatingNavigationBar] / [FloatingNavigationBarItem]（HyperOS 风格胶囊），
 * 自带 squircle 背景、阴影与底部系统留白。
 *
 * 开启底栏独立搜索按钮时，在胶囊右侧放置独立圆形搜索按钮（不并入胶囊），位置与胶囊垂直居中。
 */
@Composable
private fun MiuixFloatingDock(
	tabs: List<UiTab>,
	activeRoute: String?,
	onSelect: (UiTab) -> Unit,
	searchButton: UiDockSearchButton? = null
) {
	if (tabs.isEmpty()) return
	Box(modifier = Modifier.fillMaxWidth()) {
		FloatingNavigationBar(
			color = MiuixTheme.colorScheme.surfaceContainer,
			showDivider = false,
			defaultWindowInsetsPadding = true
		) {
			tabs.forEach { tab ->
				FloatingNavigationBarItem(
					selected = tab.route == activeRoute,
					onClick = { onSelect(tab) },
					icon = tab.icon,
					label = tab.label,
					badge = if (tab.badge.isNullOrEmpty()) null else {
						{ Badge { MiuixText(tab.badge) } }
					}
				)
			}
		}
		if (searchButton != null) {
			// 胶囊高 52dp、按钮 44dp：顶部偏移 4dp 使两者垂直中心对齐；右侧留 12dp。
			Box(
				modifier = Modifier
					.align(Alignment.TopEnd)
					.windowInsetsPadding(
						WindowInsets.displayCutout.union(WindowInsets.navigationBars)
							.only(WindowInsetsSides.Horizontal)
					)
					.padding(top = 4.dp, end = 12.dp)
			) {
				MiuixDockSearchButton(searchButton)
			}
		}
	}
}

@Composable
private fun RowScope.MiuixNavigationItems(
	tabs: List<UiTab>,
	activeRoute: String?,
	onSelect: (UiTab) -> Unit
) {
	tabs.forEach { tab ->
		NavigationBarItem(
			selected = tab.route == activeRoute,
			onClick = { onSelect(tab) },
			icon = tab.icon,
			label = tab.label,
			badge = if (tab.badge.isNullOrEmpty()) null else {
				{ Badge { MiuixText(tab.badge) } }
			}
		)
	}
}

@Composable
private fun MiuixDockSearchButton(
	search: UiDockSearchButton,
	modifier: Modifier = Modifier
) {
	val interactionSource = remember { MutableInteractionSource() }
	val pressed by interactionSource.collectIsPressedAsState()
	val scale by animateFloatAsState(
		targetValue = if (pressed) 0.92f else 1f,
		label = "MiuixDockSearchScale"
	)
	val surface = MiuixTheme.colorScheme.surfaceContainer
	val borderColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f)
	Box(
		modifier = modifier
			.size(44.dp)
			.graphicsLayer {
				scaleX = scale
				scaleY = scale
			}
			.clip(CircleShape)
			.background(surface)
			.border(0.8.dp, borderColor, CircleShape)
			.clickable(
				interactionSource = interactionSource,
				indication = null,
				role = Role.Button,
				onClick = search.onClick
			),
		contentAlignment = Alignment.Center
	) {
		Icon(
			imageVector = Icons.Rounded.Search,
			contentDescription = search.label,
			tint = MiuixTheme.colorScheme.primary,
			modifier = Modifier.size(22.dp)
		)
	}
}

private const val SEARCH_TRAILING_KEY = "__dock_search__"

/**
 * Liquid Glass 悬浮底栏：完整接入 Glasmio 官方底栏。
 *
 * - 主胶囊使用 [GlasmioNavigationBarWithTrailingItem]（开启搜索按钮时）或 [GlasmioNavigationBar]；
 * - 自动获得：玻璃材质折射、选择透镜/拖拽、按压形变、滚动收起为圆形胶囊、角标、
 *   与独立搜索按钮的 CASDF 接触融合（BottomNavigationContact）；
 * - 整页内容通过 [LocalDockBackdrop] 窗口级采样，滚动列表从底栏下方穿过并被折射。
 */
@Composable
private fun GlassNavigationDock(
	tabs: List<UiTab>,
	selectedRoute: String?,
	onSelect: (UiTab) -> Unit,
	searchButton: UiDockSearchButton? = null,
	navigationScrollState: GlasmioNavigationScrollState? = null
) {
	if (tabs.isEmpty()) return
	val backdrop = LocalDockBackdrop.current ?: return
	val selectedKey = tabs.firstOrNull { it.route == selectedRoute }?.route ?: tabs.first().route
	val compactProgress = navigationScrollState?.compactProgress
		?: remember { mutableFloatStateOf(0f) }
	val scrollHintProgress = navigationScrollState?.scrollHintProgress
		?: remember { mutableFloatStateOf(0f) }
	// 底栏开始折叠/滚动收起后不再显示角标数量：紧凑圆形玻璃胶囊里角标会与图标、
	// 选中透镜和玻璃形变动画互相叠压；只在完整展开状态保留数量。
	// 选中项由 Glasmio 的 MorphingSelectedNavigationItem 负责绘制，其选中着色器会把
	// 角标整体染成实心色块，因此选中项也不携带角标，未选中项仍正常显示红色数量。
	// 用 derivedStateOf 只在跨越阈值时重组，避免滚动时每帧重组底栏。
	val collapsed by remember(compactProgress) {
		derivedStateOf { compactProgress.value > 0.01f }
	}
	val glassItems = tabs.map { tab ->
		val badge = tab.badge?.takeIf { it.isNotBlank() && !collapsed && tab.route != selectedKey }
		GlasmioTabItem(
			key = tab.route,
			label = tab.label,
			symbol = tab.symbol ?: tab.defaultSymbol(),
			contentDescription = tab.label,
			badge = badge?.let { text ->
				val count = text.toIntOrNull()
				if (count != null && count >= 0) {
					GlasmioBarButtonItemBadge.badgeWithCount(count)
				} else {
					GlasmioBarButtonItemBadge.badgeWithString(text)
				}
			}
		)
	}
	val onExpand: () -> Unit = { navigationScrollState?.expand() }
	val barModifier = Modifier
		.fillMaxWidth()
		.widthIn(max = 460.dp)
		.glasmioNavigationScrollHint(scrollHintProgress)

	Box(
		modifier = Modifier
			.fillMaxWidth()
			.navigationBarsPadding()
			.padding(horizontal = GlassDockHorizontalMargin, vertical = GlassDockVerticalMargin),
		contentAlignment = Alignment.Center
	) {
		if (searchButton != null) {
			val trailingItem = GlasmioTabItem(
				key = SEARCH_TRAILING_KEY,
				label = searchButton.label,
				symbol = SfSymbol.Search,
				contentDescription = searchButton.label
			)
			GlasmioNavigationBarWithTrailingItem(
				items = glassItems,
				trailingItem = trailingItem,
				selectedKey = selectedKey,
				onSelected = { key ->
					if (key == SEARCH_TRAILING_KEY) {
						searchButton.onClick()
					} else {
						tabs.firstOrNull { it.route == key }?.let(onSelect)
					}
				},
				onExpand = onExpand,
				compactProgress = compactProgress,
				compactSize = CompactBottomControlSize,
				modifier = barModifier,
				backdrop = backdrop
			)
		} else {
			GlasmioNavigationBar(
				items = glassItems,
				selectedKey = selectedKey,
				onSelected = { key -> tabs.firstOrNull { it.route == key }?.let(onSelect) },
				onExpand = onExpand,
				compactProgress = compactProgress,
				compactSize = CompactBottomControlSize,
				modifier = barModifier,
				backdrop = backdrop
			)
		}
	}
}

/** 没有显式提供 SF Symbol 的自定义底栏项回落到 Glasmio 内置符号。 */
private fun UiTab.defaultSymbol(): SfSymbol = when (route) {
	Screen.Apps.route -> SfSymbol.SquareStack
	Screen.Updates.route -> SfSymbol.Download
	Screen.Settings.route -> SfSymbol.Gearshape
	else -> SfSymbol.SquareStack
}

// ---------------------------------------------------------------- Snackbar

/** Liquid Glass 前端使用的轻量 Snackbar 状态（顺序展示、2.6s 自动消失）。 */
class GlassSnackbarState {
	var message by mutableStateOf<String?>(null)
		private set

	suspend fun show(text: String) {
		message = text
		delay(2600)
		if (message == text) message = null
	}
}

@Composable
fun GlassSnackbarHost(state: GlassSnackbarState) {
	val colors = frontendColors()
	val bottomInset = LocalBottomOverlayInset.current
	AnimatedVisibility(visible = state.message != null, enter = fadeIn(), exit = fadeOut()) {
		val text = state.message ?: return@AnimatedVisibility
		Box(
			modifier = Modifier
				.padding(bottom = bottomInset + 8.dp, start = 32.dp, end = 32.dp),
			contentAlignment = Alignment.Center
		) {
			Box(
				modifier = Modifier
					.clip(RoundedCornerShape(50))
					.background(colors.surface.copy(alpha = 0.94f))
					.padding(horizontal = 18.dp, vertical = 10.dp)
			) {
				UiText(
					text = text,
					style = UiTextStyle.Caption,
					color = colors.onSurface,
					maxLines = 3,
					overflow = TextOverflow.Ellipsis
				)
			}
		}
	}
}

/** Miuix 前端的 SnackbarHost 透传（组件层不直接暴露 Miuix 类型）。 */
@Composable
fun MiuixSnackbar(hostState: MiuixSnackbarHostState) = MiuixSnackbarHost(hostState)