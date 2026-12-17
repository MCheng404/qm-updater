package com.qm.updater.ui.frontend

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toIntSize
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.kyant.shapes.Capsule
import com.qm.updater.data.ui.Screen
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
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
	val badge: String? = null
)

/** 底栏右侧独立搜索按钮（iOS 风格，默认关闭，可在设置 → 外观中开启）。 */
@Immutable
data class UiDockSearchButton(
	val label: String,
	val onClick: () -> Unit
)

/** Liquid Glass 悬浮底栏尺寸：胶囊本体 64dp，左右 20dp，上下各 10dp 留白。 */
val GlassDockHeight: Dp = 64.dp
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

/** PaddingValues 没有 copy：按原方向保留 start/top/end，仅把 bottom 清零（内容延伸到底栏之下）。 */
private fun PaddingValues.withoutBottom(layoutDirection: LayoutDirection): PaddingValues = PaddingValues(
	start = calculateStartPadding(layoutDirection),
	top = calculateTopPadding(),
	end = calculateEndPadding(layoutDirection),
	bottom = 0.dp
)

/**
 * 单次录制的整页内容图层：内容只画进 [layer] 一次，再直接合成到屏幕，同时供底栏玻璃采样。
 *
 * 相比 backdrop 库自带的 `layerBackdrop`（先正常 drawContent 一次、再 recordLayer 重复画一次），
 * 每帧少一次全屏内容绘制，滚动时更省 GPU。
 */
private class RecordedContentBackdrop(
	private val layer: GraphicsLayer
) : Backdrop {
	var coordinates: LayoutCoordinates? = null

	override val isCoordinatesDependent: Boolean = true

	override fun DrawScope.drawBackdrop(
		density: Density,
		coordinates: LayoutCoordinates?,
		layerBlock: (GraphicsLayerScope.() -> Unit)?
	) {
		val source = this@RecordedContentBackdrop.coordinates ?: return
		val target = coordinates ?: return
		val offset = try {
			source.localPositionOf(target)
		} catch (_: Exception) {
			target.positionInWindow() - source.positionInWindow()
		}
		withTransform({ translate(-offset.x, -offset.y) }) {
			drawLayer(layer)
		}
	}
}

/** 液态玻璃前端底栏采样用的背景层（自定义单次录制 Backdrop，见 [RecordedContentBackdrop]）。 */
private val LocalDockBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * 跨前端根脚手架。
 *
 *  - Miuix：直接使用 Miuix Scaffold（底部导航 + Snackbar + 弹窗浮层宿主）；
 *  - Liquid Glass：内容层整体录进单次录制 Backdrop，底部悬浮玻璃胶囊（[GlassDock]）
 *    用 `drawBackdrop(blur + lens + vibrancy)` 实时采样内容层做折射，再垫一层液态玻璃壁纸。
 */
@Composable
fun UiScaffold(
	snackbarHost: @Composable () -> Unit = {},
	bottomBar: @Composable () -> Unit = {},
	content: @Composable (PaddingValues) -> Unit
) {
	when (LocalUiFrontend.current) {
		// Miuix 前端：
		//  - GPU 加速开启（Android 12+）：底栏用 Haze（chrisbanes/haze）对滚到底下的页面内容做 GPU 背景模糊；
		//    页面内容延伸到底栏之下（padding.bottom = 0），由 [LocalBottomOverlayInset] 告诉列表多留底部空间；
		//  - 关闭或低版本：回落到原生不透明 Miuix NavigationBar + 原 Scaffold 内边距。
		UiFrontend.MIUIX -> {
			val customBackground = LocalUiBackground.current.isCustom
			val surface = MiuixTheme.colorScheme.surface
			// 自定义背景时 Scaffold 必须透明，否则会盖住 FrontendTheme 铺在下方的背景层
			val scaffoldColor = if (customBackground) Color.Transparent else surface
			if (!gpuAccelerationActive(LocalGpuAcceleration.current)) {
				MiuixScaffold(
					modifier = Modifier.fillMaxSize(),
					snackbarHost = snackbarHost,
					bottomBar = bottomBar,
					containerColor = scaffoldColor,
					content = content
				)
			} else {
				val hazeState = rememberHazeState()
				val blurStyle = remember(surface) {
					HazeBlurStyle {
						blurRadius(28.dp)
						colorEffects(listOf(HazeColorEffect.tint(surface.copy(alpha = 0.74f))))
						fallbackColorEffect(HazeColorEffect.tint(surface))
					}
				}
				// Miuix NavigationBar 实测高度 = ItemHeight(56dp) + max(24dp, 导航栏 inset)；再留 12dp 滚动余量
				val density = LocalDensity.current
				val navInset = with(density) {
					WindowInsets.navigationBars.getBottom(this).toDp()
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
										// Balanced 档：GPU 模糊按 0.75 采样质量渲染，在观感与功耗间取平衡
										performanceMode = HazePerformanceMode.Fixed(0.6f),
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
								content(padding.withoutBottom(LocalLayoutDirection.current))
							}
						}
					)
				}
			}
		}

		UiFrontend.LIQUID_GLASS -> {
			val contentLayer = rememberGraphicsLayer()
			val dockBackdrop = remember(contentLayer) { RecordedContentBackdrop(contentLayer) }
			val glassColors = LocalGlassColors.current
			val density = LocalDensity.current
			val navInset = with(density) {
				WindowInsets.navigationBars.getBottom(this).toDp()
			}
			// 页面内容现在直接铺到屏幕底部（会被悬浮胶囊采样并折射）；
			// 列表/设置页通过 LocalBottomOverlayInset 预留「导航栏 inset + 胶囊 + 上下留白 + 余量」，
			// 保证最后一项能完整滚到胶囊上方，而不是在胶囊中段被硬裁切。
			val overlayInset = navInset + GlassDockReservedHeight + GlassDockContentClearance
			CompositionLocalProvider(
				LocalDockBackdrop provides dockBackdrop,
				LocalBottomOverlayInset provides overlayInset
			) {
				Box(Modifier.fillMaxSize()) {
					// 被底栏采样的图层：壁纸 + 页面内容（页面本身半透明，玻璃才能折射出内容）。
					// drawWithContent 中只把内容录进 contentLayer 一次，再 drawLayer 合成到屏幕。
					Box(
						modifier = Modifier
							.fillMaxSize()
							.onGloballyPositioned { dockBackdrop.coordinates = it }
							.drawWithContent {
								val layerSize = this.size.toIntSize()
								contentLayer.record(layerSize) {
									this@drawWithContent.drawContent()
								}
								drawLayer(contentLayer)
							}
					) {
						AppBackdropLayer(
							dark = glassColors.isDark,
							pureBlack = false,
							modifier = Modifier.matchParentSize()
						)
						Box(Modifier.fillMaxSize()) {
							content(PaddingValues(0.dp))
						}
					}
					Box(Modifier.align(Alignment.BottomCenter)) { bottomBar() }
					Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
				}
			}
		}
	}
}

/**
 * 跨前端顶栏。
 *
 * Miuix：SmallTopAppBar（原生体验）；
 * Liquid Glass：状态栏内边距 + 返回玻璃圆钮 + 标题（+ 副标题）+ 操作区。
 */
@Composable
fun UiTopBar(
	title: String,
	subtitle: String? = null,
	onBack: (() -> Unit)? = null,
	actions: @Composable RowScope.() -> Unit = {}
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> {
			// 自定义背景时顶栏透明，让背景图/纯色从状态栏下方连续铺开
			val customBackground = LocalUiBackground.current.isCustom
			SmallTopAppBar(
				title = title,
				subtitle = subtitle.orEmpty(),
				color = if (customBackground) Color.Transparent else MiuixTheme.colorScheme.surface,
				navigationIcon = {
					if (onBack != null) {
						UiIconButton(onClick = onBack) {
							UiIcon(Icons.Rounded.ArrowBack, contentDescription = null)
						}
					}
				},
				actions = actions
			)
		}

		UiFrontend.LIQUID_GLASS -> {
			val colors = frontendColors()
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.statusBarsPadding()
					.height(60.dp)
					.padding(horizontal = 12.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				if (onBack != null) {
					UiIconButton(onClick = onBack) {
						UiIcon(Icons.Rounded.ArrowBack, contentDescription = null)
					}
					Spacer(Modifier.width(8.dp))
				} else {
					Spacer(Modifier.width(6.dp))
				}
				Column(modifier = Modifier.weight(1f)) {
					UiText(
						text = title,
						style = UiTextStyle.Title,
						color = colors.onSurface,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
					if (!subtitle.isNullOrEmpty()) {
						UiText(
							text = subtitle,
							style = UiTextStyle.Tiny,
							color = colors.secondaryText,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis
						)
					}
				}
				Row(
					horizontalArrangement = Arrangement.spacedBy(6.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					actions()
				}
			}
		}
	}
}

/** 跨前端底部导航栏。 */
@Composable
fun UiBottomBar(
	tabs: List<UiTab>,
	selectedRoute: String?,
	onSelect: (UiTab) -> Unit,
	searchButton: UiDockSearchButton? = null
) {
	// 设置二级页（settings/*）仍属于「设置」标签，高亮设置而不是让底栏没有任何选中项。
	val activeRoute = if (selectedRoute?.startsWith(Screen.Settings.route + "/") == true) {
		Screen.Settings.route
	} else {
		selectedRoute
	}
	when (LocalUiFrontend.current) {
		// GPU 模糊底栏启用时 NavigationBar 自身必须透明（否则会盖住 Haze 的模糊层），
		// 颜色与分隔线交给 Haze 的 tint 处理。
		UiFrontend.MIUIX -> {
			val overlayBar = LocalBottomOverlayInset.current > 0.dp
			val customBackground = LocalUiBackground.current.isCustom
			val barColor = when {
				overlayBar -> Color.Transparent
				customBackground -> MiuixTheme.colorScheme.surface.copy(alpha = 0.86f)
				else -> MiuixTheme.colorScheme.surface
			}
			if (searchButton == null) {
				NavigationBar(
					color = barColor,
					showDivider = !overlayBar && !customBackground
				) {
					MiuixNavigationItems(tabs, activeRoute, onSelect)
				}
			} else {
				// 独立搜索按钮：导航栏右侧留出 58dp，按钮为独立圆形（类似 iOS 26 底栏搜索）
				val barBackground = if (overlayBar) Color.Transparent else barColor
				Box(modifier = Modifier.fillMaxWidth().background(barBackground)) {
					NavigationBar(
						modifier = Modifier.fillMaxWidth().padding(end = 58.dp),
						color = Color.Transparent,
						showDivider = false
					) {
						MiuixNavigationItems(tabs, activeRoute, onSelect)
					}
					MiuixDockSearchButton(
						search = searchButton,
						modifier = Modifier
							.align(Alignment.BottomEnd)
							.navigationBarsPadding()
							.padding(end = 8.dp, bottom = 6.dp)
					)
				}
			}
		}

		UiFrontend.LIQUID_GLASS -> GlassDock(
			tabs = tabs,
			selectedRoute = activeRoute,
			onSelect = onSelect,
			searchButton = searchButton
		)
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

/**
 * Liquid Glass 悬浮底栏：胶囊本身不做填充，而是通过 backdrop 库实时采样身后内容层
 * （blur + 透镜折射 + vibrancy），再叠一层半透明容器色 —— 即 AndroidLiquidGlass 的核心玩法。
 *
 * 布局注意：
 *  - 系统导航栏 inset 与胶囊留白放在外层 Box，胶囊本体严格 64dp 高，便于和
 *    [LocalBottomOverlayInset] 的计算保持一致；
 *  - 页面内容不再在胶囊高度处硬裁切，而是铺到底部并滚过玻璃胶囊下方，
 *    列表通过 [LocalBottomOverlayInset] 留白，保证最后一项能完整停在胶囊上方。
 */
@Composable
private fun GlassDock(
	tabs: List<UiTab>,
	selectedRoute: String?,
	onSelect: (UiTab) -> Unit,
	searchButton: UiDockSearchButton? = null
) {
	if (tabs.isEmpty()) return
	val backdrop = LocalDockBackdrop.current ?: return
	val colors = frontendColors()
	val glass = LocalGlassColors.current
	val isDark = glass.isDark
	val containerColor = if (isDark) {
		Color(0xFF101216).copy(alpha = 0.46f)
	} else {
		Color(0xFFF8FAFC).copy(alpha = 0.40f)
	}
	val selectedIndex = tabs.indexOfFirst { it.route == selectedRoute }.coerceAtLeast(0)

	Box(
		modifier = Modifier
			.fillMaxWidth()
			.navigationBarsPadding()
			.padding(horizontal = GlassDockHorizontalMargin, vertical = GlassDockVerticalMargin),
		contentAlignment = Alignment.Center
	) {
		Row(
			modifier = Modifier
				.widthIn(max = 460.dp)
				.fillMaxWidth()
				.height(GlassDockHeight),
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			GlassDockSurface(
				backdrop = backdrop,
				containerColor = containerColor,
				isDark = isDark,
				modifier = Modifier.weight(1f).fillMaxHeight()
			) {
				BoxWithConstraints(
					modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 5.dp)
				) {
					val tabWidth = maxWidth / tabs.size
					val indicatorOffset by animateDpAsState(
						targetValue = tabWidth * selectedIndex,
						animationSpec = spring(
							dampingRatio = 0.82f,
							stiffness = Spring.StiffnessMediumLow
						),
						label = "GlassDockIndicator"
					)
					Box(
						modifier = Modifier
							.offset(x = indicatorOffset)
							.width(tabWidth)
							.fillMaxHeight()
							.clip(Capsule())
							.background(
								Brush.verticalGradient(
									listOf(
										colors.primary.copy(alpha = if (isDark) 0.26f else 0.18f),
										colors.primary.copy(alpha = if (isDark) 0.16f else 0.11f)
									)
								)
							)
							.border(
								width = 0.8.dp,
								color = Color.White.copy(alpha = if (isDark) 0.16f else 0.48f),
								shape = Capsule()
							)
					)
					Row(
						modifier = Modifier
							.fillMaxSize()
							.selectableGroup(),
						verticalAlignment = Alignment.CenterVertically
					) {
						tabs.forEach { tab ->
							val selected = tab.route == selectedRoute
							val interactionSource = remember { MutableInteractionSource() }
							val pressed by interactionSource.collectIsPressedAsState()
							val scale by animateFloatAsState(
								targetValue = if (pressed) 0.92f else 1f,
								label = "GlassDockTabScale"
							)
							Box(
								modifier = Modifier
									.weight(1f)
									.fillMaxHeight()
									.selectable(
										selected = selected,
										interactionSource = interactionSource,
										indication = null,
										role = Role.Tab,
										onClick = { onSelect(tab) }
									)
									.graphicsLayer {
										scaleX = scale
										scaleY = scale
									},
								contentAlignment = Alignment.Center
							) {
								Column(
									horizontalAlignment = Alignment.CenterHorizontally,
									verticalArrangement = Arrangement.Center
								) {
									Box {
										Icon(
											imageVector = tab.icon,
											contentDescription = tab.label,
											tint = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.62f),
											modifier = Modifier.size(21.dp)
										)
										if (!tab.badge.isNullOrEmpty()) {
											GlassDockBadge(
												text = tab.badge,
												color = colors.error,
												modifier = Modifier
													.align(Alignment.TopEnd)
													.offset(x = 11.dp, y = (-5).dp)
											)
										}
									}
									Spacer(Modifier.height(2.dp))
									Text(
										text = tab.label,
										color = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.68f),
										style = IosTypography.caption1.copy(fontSize = 10.sp, lineHeight = 12.sp),
										fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
										maxLines = 1,
										overflow = TextOverflow.Ellipsis,
										textAlign = TextAlign.Center
									)
								}
							}
						}
					}
				}
			}

			if (searchButton != null) {
				val interactionSource = remember { MutableInteractionSource() }
				val pressed by interactionSource.collectIsPressedAsState()
				val scale by animateFloatAsState(
					targetValue = if (pressed) 0.92f else 1f,
					label = "GlassDockSearchScale"
				)
				GlassDockSurface(
					backdrop = backdrop,
					containerColor = containerColor,
					isDark = isDark,
					modifier = Modifier
						.size(GlassDockHeight)
						.graphicsLayer {
							scaleX = scale
							scaleY = scale
						}
				) {
					Box(
						modifier = Modifier
							.fillMaxSize()
							.clip(Capsule())
							.clickable(
								interactionSource = interactionSource,
								indication = null,
								role = Role.Button,
								onClick = searchButton.onClick
							),
						contentAlignment = Alignment.Center
					) {
						Icon(
							imageVector = Icons.Rounded.Search,
							contentDescription = searchButton.label,
							tint = colors.onSurface.copy(alpha = 0.86f),
							modifier = Modifier.size(24.dp)
						)
					}
				}
			}
		}
	}
}

/** 单块液态玻璃表面（主胶囊 / 独立搜索按钮共用同一套模糊、折射、高光与阴影参数）。 */
@Composable
private fun GlassDockSurface(
	backdrop: Backdrop,
	containerColor: Color,
	isDark: Boolean,
	modifier: Modifier = Modifier,
	content: @Composable () -> Unit
) {
	Box(
		modifier = modifier.drawBackdrop(
			backdrop = backdrop,
			shape = { Capsule() },
			effects = {
				vibrancy()
				blur(14.dp.toPx())
				lens(24.dp.toPx(), 24.dp.toPx())
			},
			highlight = {
				Highlight(
					width = 0.8.dp,
					blurRadius = 0.4.dp,
					alpha = if (isDark) 0.42f else 0.72f,
					style = HighlightStyle.Default(
						color = Color.White.copy(alpha = if (isDark) 0.36f else 0.72f),
						angle = 45f
					)
				)
			},
			shadow = {
				Shadow(
					radius = 22.dp,
					offset = DpOffset(0.dp, 7.dp),
					color = Color.Black.copy(alpha = if (isDark) 0.30f else 0.12f)
				)
			},
			onDrawSurface = {
				drawRect(containerColor)
				drawRect(
					Brush.verticalGradient(
						0f to Color.White.copy(alpha = if (isDark) 0.10f else 0.22f),
						0.45f to Color.Transparent,
						1f to Color.Black.copy(alpha = if (isDark) 0.14f else 0.03f)
					)
				)
			}
		),
		content = { content() }
	)
}

/** 底栏图标角标：固定最小 16dp 高、胶囊圆角，避免多位数字把图标挤歪或被裁切。 */
@Composable
private fun GlassDockBadge(
	text: String,
	color: Color,
	modifier: Modifier = Modifier
) {
	Box(
		modifier = modifier
			.heightIn(min = 16.dp)
			.widthIn(min = 16.dp)
			.clip(RoundedCornerShape(50))
			.background(color)
			.border(1.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(50))
			.padding(horizontal = 4.dp, vertical = 1.dp),
		contentAlignment = Alignment.Center
	) {
		Text(
			text = text,
			color = Color.White,
			fontSize = 9.sp,
			lineHeight = 10.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			textAlign = TextAlign.Center
		)
	}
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
					.background(if (colors.onSurface == Color.Black) Color(0xE6FFFFFF) else Color(0xE6202024))
					.padding(horizontal = 18.dp, vertical = 10.dp)
			) {
				UiText(
					text = text,
					style = UiTextStyle.Caption,
					color = if (colors.onSurface == Color.Black) Color.Black else Color.White,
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