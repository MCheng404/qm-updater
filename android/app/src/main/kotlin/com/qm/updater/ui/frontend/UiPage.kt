package com.qm.updater.ui.frontend

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.scaffold.GlasmioPinnedPage
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderScrollEdgeState
import io.github.neoruaa.glasmio.ui.GlasmioTopBar
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 页面滚动容器向根脚手架汇报当前活跃的 LazyListState。
 * 底栏据此驱动 Glasmio 官方滚动收起（compact）与滚动提示动画，同一时间只保留当前页面的状态。
 * 转场动画期间新旧页面会短暂共存，[clear] 只清除自己上报的那一个，
 * 避免退出页在 onDispose 时把刚进入页面的状态误清空。
 */
@Stable
class PageScrollStateReporter(private val onChange: (LazyListState?) -> Unit) {
	private var current: LazyListState? = null
	fun report(state: LazyListState) {
		current = state
		onChange(state)
	}

	fun clear(state: LazyListState) {
		if (current === state) {
			current = null
			onChange(null)
		}
	}
}

val LocalPageScrollStateReporter = compositionLocalOf<PageScrollStateReporter?> { null }

/** 设置二级页内部共享同一个 LazyListState，供滚动条、顶栏模糊与底栏滚动动画共同使用。 */
val LocalSettingsListState = staticCompositionLocalOf<LazyListState> {
	error("SettingsSubPage must provide LocalSettingsListState")
}

@Composable
fun ReportPageListState(listState: LazyListState) {
	val reporter = LocalPageScrollStateReporter.current
	DisposableEffect(listState, reporter) {
		reporter?.report(listState)
		onDispose { reporter?.clear(listState) }
	}
}

/**
 * 跨前端页面骨架：统一承载顶栏、可选悬浮搜索栏与滚动内容。
 *
 * 顶栏不再占据内容层之外的实体遮挡区，而是悬浮在整页内容之上：
 *  - Miuix（GPU 模糊开启）：顶栏 + 搜索栏覆盖一层 Haze 窗口级模糊，滚动内容从下方穿过时实时模糊；
 *  - Liquid Glass：使用 Glasmio 官方 [GlasmioPinnedPage]，页面主体独立录制为 backdrop，
 *    顶栏保持透明悬浮，内容滚入顶栏区域时由 Glasmio 的 progressive blur 与 scroll-edge fade 处理，
 *    顶栏动作使用官方 `GlasmioToolbarActionGroup` 的合并玻璃胶囊与按压/变形动画。
 *
 * [content] 收到的是包含顶栏与搜索栏高度的 [PaddingValues]：滚动列表把它加到 contentPadding 顶部，
 * 初始内容从顶栏下方开始；滚动之后列表项会自然穿过悬浮顶栏并触发模糊。
 */
@Composable
fun UiPage(
	title: String,
	modifier: Modifier = Modifier,
	subtitle: String? = null,
	onBack: (() -> Unit)? = null,
	actions: @Composable RowScope.() -> Unit = {},
	listState: LazyListState? = null,
	header: (@Composable () -> Unit)? = null,
	content: @Composable (PaddingValues) -> Unit
) {
	// 顶栏下方统一展示安装通道状态胶囊（Root / Shizuku / ADB 或权限提醒），
	// 双前端共用 header 顶部同一套布局；原 subtitle 已经可以显示页面自己的说明文字。
	val combinedHeader: @Composable () -> Unit = {
		Column(Modifier.fillMaxWidth()) {
			InstallBadgeHeader()
			header?.invoke()
		}
	}
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> MiuixUiPage(
			title = title,
			subtitle = subtitle,
			onBack = onBack,
			actions = actions,
			modifier = modifier,
			header = combinedHeader,
			content = content
		)

		UiFrontend.LIQUID_GLASS -> GlassUiPage(
			title = title,
			subtitle = subtitle,
			onBack = onBack,
			actions = actions,
			modifier = modifier,
			listState = listState,
			header = combinedHeader,
			content = content
		)
	}
}

@Composable
private fun BoxScope.MiuixAdaptiveTopBarTitle(
	title: String,
	subtitle: String?,
	hasBack: Boolean,
	actionsWidthPx: Int,
	containerWidth: Dp
) {
	if (title.isEmpty()) return
	val density = LocalDensity.current
	val colors = frontendColors()
	val textMeasurer = rememberTextMeasurer()
	val titleStyle = uiTextStyle(UiTextStyle.Title)
	val subtitleStyle = uiTextStyle(UiTextStyle.Sub)
	val subtitleText = subtitle?.takeIf { it.isNotBlank() }
	val measuredWidth = remember(title, subtitleText, titleStyle, subtitleStyle, textMeasurer, density) {
		val titleWidthPx = textMeasurer.measure(
			text = title,
			style = titleStyle,
			maxLines = 1,
			softWrap = false
		).size.width
		val subtitleWidthPx = subtitleText?.let {
			textMeasurer.measure(
				text = it,
				style = subtitleStyle,
				maxLines = 1,
				softWrap = false
			).size.width
		} ?: 0
		with(density) { maxOf(titleWidthPx, subtitleWidthPx).toDp() }
	}
	val leftOccupied = if (hasBack) 54.dp else 26.dp
	val rightOccupied = with(density) { actionsWidthPx.toDp() } + 16.dp
	val centeredSpace = (containerWidth - maxOf(leftOccupied, rightOccupied) * 2).coerceAtLeast(0.dp)
	val canCenter = centeredSpace > 0.dp && measuredWidth <= centeredSpace

	if (canCenter) {
		Column(
			modifier = Modifier
				.align(Alignment.Center)
				.widthIn(max = centeredSpace),
			horizontalAlignment = Alignment.CenterHorizontally
		) {
			UiText(
				text = title,
				style = UiTextStyle.Title,
				color = colors.onSurface,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				textAlign = TextAlign.Center
			)
			if (subtitleText != null) {
				UiText(
					text = subtitleText,
					style = UiTextStyle.Sub,
					color = colors.secondaryText,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					textAlign = TextAlign.Center
				)
			}
		}
	} else {
		// 可用宽度不足以居中时退回左对齐，与 Miuix 原生顶栏一致。
		Box(
			modifier = Modifier
				.fillMaxSize()
				.padding(start = leftOccupied, end = rightOccupied),
			contentAlignment = Alignment.CenterStart
		) {
			Column(horizontalAlignment = Alignment.Start) {
				UiText(
					text = title,
					style = UiTextStyle.Title,
					color = colors.onSurface,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					textAlign = TextAlign.Start
				)
				if (subtitleText != null) {
					UiText(
						text = subtitleText,
						style = UiTextStyle.Sub,
						color = colors.secondaryText,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						textAlign = TextAlign.Start
					)
				}
			}
		}
	}
}

@Composable
private fun MiuixUiPage(
	title: String,
	subtitle: String?,
	onBack: (() -> Unit)?,
	actions: @Composable RowScope.() -> Unit,
	modifier: Modifier,
	header: (@Composable () -> Unit)?,
	content: @Composable (PaddingValues) -> Unit
) {
	val surface = MiuixTheme.colorScheme.surface
	val appearance = LocalAppearanceConfig.current
	val topBarBlur = appearance.topBarBlurRadius.coerceIn(2.dp, 40.dp)
	val blurTintAlpha = appearance.blurTintAlpha.coerceIn(0f, 1f)
	val hazeState = rememberHazeState()
	val barShape = RoundedCornerShape(26.dp)
	val blurStyle = remember(surface, topBarBlur, blurTintAlpha) {
		HazeBlurStyle {
			blurRadius(topBarBlur)
			colorEffects(
				listOf(
					HazeColorEffect.tint(
						surface.copy(alpha = blurTintAlpha)
					)
				)
			)
			fallbackColorEffect(HazeColorEffect.tint(surface))
		}
	}
	var overlayHeightPx by remember { mutableIntStateOf(0) }
	// 顶栏右侧动作区域宽度：自适应居中标题用它和左侧返回键一起计算可用宽度。
	var actionsWidthPx by remember { mutableIntStateOf(0) }
	val topPadding = with(LocalDensity.current) { overlayHeightPx.toDp() }

	Box(modifier.fillMaxSize()) {
		// 采样层：整页滚动内容。悬浮顶栏在采样层之外合成，避免模糊采样到自己。
		Box(
			modifier = Modifier
				.fillMaxSize()
				.hazeSource(hazeState)
		) {
			content(
				PaddingValues(
					top = topPadding,
					bottom = LocalBottomOverlayInset.current
				)
			)
		}
		// 外层量取「状态栏 + 上下留白 + 顶栏」的总高度，保证首屏内容从悬浮顶栏下方开始；
		// 内层顶栏带圆角裁切 + Haze 模糊，左右露出滚动的页面内容，形成悬浮胶囊样式。
		Box(
			modifier = Modifier
				.align(Alignment.TopCenter)
				.fillMaxWidth()
				.onSizeChanged { overlayHeightPx = it.height }
		) {
			Column(Modifier.fillMaxWidth()) {
				Box(
					modifier = Modifier
						.statusBarsPadding()
						.padding(horizontal = 12.dp, vertical = 6.dp)
						.fillMaxWidth()
						.clip(barShape)
						.hazeBlur(
							input = HazeInput.Sources(hazeState),
							style = blurStyle,
							performanceMode = HazePerformanceMode.Fixed(appearance.blurQuality.coerceIn(0.25f, 1f)),
							expandLayerBounds = false
						)
						.border(
							width = 0.8.dp,
							color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f),
							shape = barShape
						)
				) {
					SmallTopAppBar(
						// 标题改由下方覆盖层绘制，以便在空间允许时居中、空间不足时退回左对齐。
						title = "",
						subtitle = "",
						// 透明底：模糊层由外层 Haze 统一绘制，自定义背景时也能透出背景图
						color = Color.Transparent,
						navigationIcon = {
							if (onBack != null) {
								UiIconButton(onClick = onBack) {
									UiIcon(Icons.Rounded.ArrowBack, contentDescription = null)
								}
							}
						},
						actions = {
							Row(
								modifier = Modifier.onSizeChanged { actionsWidthPx = it.width },
								verticalAlignment = Alignment.CenterVertically
							) {
								actions()
							}
						}
					)
					BoxWithConstraints(Modifier.matchParentSize()) {
						MiuixAdaptiveTopBarTitle(
							title = title,
							subtitle = subtitle,
							hasBack = onBack != null,
							actionsWidthPx = actionsWidthPx,
							containerWidth = maxWidth
						)
					}
				}
				// 搜索栏等额外头部紧贴悬浮顶栏下方，并计入顶部留白。
				header?.invoke()
			}
		}
	}
}

@Composable
private fun GlassUiPage(
	title: String,
	subtitle: String?,
	onBack: (() -> Unit)?,
	actions: @Composable RowScope.() -> Unit,
	modifier: Modifier,
	listState: LazyListState?,
	header: (@Composable () -> Unit)?,
	content: @Composable (PaddingValues) -> Unit
) {
	val bottomOverlay = LocalBottomOverlayInset.current
	// GlasmioPinnedPage 会在 bottomPadding 基础上固定再加 24dp；这里扣掉 24dp，
	// 让最终底部留白恰好等于 LocalBottomOverlayInset，避免与根脚手架重复预留。
	val pageBottomPadding = (bottomOverlay - 24.dp).coerceAtLeast(0.dp)
	val blurProgress = listState?.let { rememberGlasmioHeaderScrollEdgeState(it) }
	var headerHeightPx by remember { mutableIntStateOf(0) }
	val density = LocalDensity.current
	val glassColors = LocalGlassColors.current
	val cardHazeState = rememberContentCardBlurSource()

	GlasmioPinnedPage(
		title = title,
		subtitle = subtitle,
		modifier = modifier,
		onNavigateBack = onBack,
		actions = actions,
		showScrollBar = listState != null,
		scrollBarState = listState,
		// 页面自身在 Glasmio 的 backdrop 采样层内绘制同一份背景壁纸：
		// 之前把 backgroundColor 设为透明、壁纸只画在根脚手架外层，导致页面的 pageBackdrop
		// 只有透明底 + 列表内容，顶栏渐进模糊采样到透明区域并出现内容穿透/折射伪影。
		// 把壁纸放进页面采样层后，顶栏滚动模糊与动作玻璃都能采到连续不透明的背景。
		backgroundColor = Color.Transparent,
		background = {
			AppBackdropLayer(
				dark = glassColors.isDark,
				modifier = Modifier
					.matchParentSize()
					.then(if (cardHazeState != null) Modifier.hazeSource(cardHazeState) else Modifier)
			)
		},
		bottomPadding = pageBottomPadding,
		topBarBlurProgressProvider = if (blurProgress != null) {
			{ blurProgress.value }
		} else {
			{ 0f }
		}
	) { pad ->
		val baseTop = pad.calculateTopPadding()
		val headerHeight = with(density) { headerHeightPx.toDp() }
		val contentPadding = PaddingValues(
			top = baseTop + headerHeight,
			bottom = pad.calculateBottomPadding()
		)
		CompositionLocalProvider(LocalContentCardHaze provides cardHazeState) {
			Box(Modifier.fillMaxSize()) {
				content(contentPadding)
				if (header != null) {
					// 搜索栏悬浮在顶栏下方：参与页面内容的顶部排布，但不随列表滚动。
					Box(
						modifier = Modifier
							.align(Alignment.TopCenter)
							.fillMaxWidth()
							.padding(top = (baseTop - 6.dp).coerceAtLeast(0.dp))
							.onSizeChanged { headerHeightPx = it.height }
					) {
						header()
					}
				}
			}
		}
	}
}

/**
 * 旧版非悬浮顶栏内容（保留给尚未迁移的界面）。
 * 新页面请使用 [UiPage]，在玻璃风格下自动得到透明悬浮顶栏与窗口级滚动模糊。
 */
@Composable
internal fun UiPageTopBarContent(
	title: String,
	subtitle: String? = null,
	onBack: (() -> Unit)? = null,
	actions: @Composable RowScope.() -> Unit = {}
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> {
			val customBackground = LocalUiBackground.current.hasBackdrop
			SmallTopAppBar(
				title = title,
				subtitle = subtitle.orEmpty(),
				color = when {
					customBackground -> Color.Transparent
					else -> MiuixTheme.colorScheme.surface
				},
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
			GlasmioTopBar(
				title = title,
				subtitle = subtitle,
				modifier = Modifier.fillMaxWidth().statusBarsPadding(),
				navigation = onBack?.let { navigateBack ->
					{
						UiIconButton(onClick = navigateBack) {
							UiIcon(Icons.Rounded.ArrowBack, contentDescription = null)
						}
					}
				},
				actions = actions
			)
		}
	}
}