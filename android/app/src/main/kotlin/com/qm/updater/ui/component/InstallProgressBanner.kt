package com.qm.updater.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.ui.ActiveInstallState
import com.qm.updater.data.ui.InstallBannerPhase
import com.qm.updater.ui.frontend.GlassDockHeight
import com.qm.updater.ui.frontend.GlassDockHorizontalMargin
import com.qm.updater.ui.frontend.GlassDockReservedHeight
import com.qm.updater.ui.frontend.GlassDockVerticalMargin
import com.qm.updater.ui.frontend.LocalAppearanceConfig
import com.qm.updater.ui.frontend.LocalGlassBannerHaze
import com.qm.updater.ui.frontend.LocalGpuAcceleration
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.frontend.gpuAccelerationActive
import com.qm.updater.util.ApkCache
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.CompactBottomControlSize
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 全局下载/安装通知栏宿主：负责出现/收起动画并保留最后一条状态用于滑出；
 * 由底栏上方（底部）或状态栏下方（顶部）两种位置复用。
 *
 * 双前端各有独立视觉：
 *  - Miuix（HyperOS）：不透明卡片 + 右侧强调色胶囊徽标 + 贴卡片底边的整宽进度线；
 *  - Liquid Glass：悬浮毛玻璃胶囊 + 图标外圈发光进度环 + 右侧玻璃泡徽标 + 强调色光晕阴影。
 *
 * [dockCompactProgress] 仅在 Liquid Glass 前端 + 底部位置传入底栏的滚动折叠进度：
 * 底栏收起为紧凑胶囊时，通知栏跟随向下折叠成迷你胶囊并与底栏共用同一行位置：
 *  - 未启用独立搜索按钮：从紧凑底栏圆圈位置（左侧）向右延伸展开；
 *  - 启用独立搜索按钮：保持在两个圆圈之间、有边距的水平居中。
 * 迷你胶囊内容：进度环 + 百分比（单应用 / 安装中或未知总量为应用名）；
 * 多应用下载时为进度环 + 已完成数/总应用数。点击可重新展开；底栏回到展开态时通知栏始终展开。
 */
@Composable
fun InstallProgressBannerHost(
	activeInstall: ActiveInstallState?,
	slideFromBottom: Boolean,
	modifier: Modifier = Modifier,
	dockCompactProgress: State<Float>? = null,
	dockSearchButton: Boolean = false
) {
	var lastInstall by remember { mutableStateOf<ActiveInstallState?>(null) }
	LaunchedEffect(activeInstall) {
		if (activeInstall != null) lastInstall = activeInstall
	}
	val offset: (Int) -> Int = { if (slideFromBottom) it / 3 else -it / 3 }
	AnimatedVisibility(
		visible = activeInstall != null,
		enter = fadeIn(tween(180)) +
			slideInVertically(tween(260, easing = FastOutSlowInEasing)) { offset(it) },
		exit = fadeOut(tween(140)) +
			slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { offset(it) },
		modifier = modifier
	) {
		val state = activeInstall ?: lastInstall ?: return@AnimatedVisibility
		when (LocalUiFrontend.current) {
			UiFrontend.MIUIX -> MiuixInstallBanner(state)
			UiFrontend.LIQUID_GLASS -> if (dockCompactProgress != null) {
				GlassDockInstallBanner(state, dockCompactProgress, dockSearchButton)
			} else {
				GlassInstallBanner(state)
			}
		}
	}
}

/** 通知栏文案与进度快照，供两套风格的排版复用。 */
private data class BannerTexts(
	val appName: String,
	val versionLine: String?,
	val status: String,
	val percent: Int?,
	val paused: Boolean,
	val installing: Boolean
)

@Composable
private fun rememberBannerTexts(state: ActiveInstallState, animatedFraction: Float): BannerTexts {
	val phase = state.phase
	val fraction = state.fraction
	val percent = fraction?.let { (animatedFraction * 100f).roundToInt().coerceIn(0, 100) }
	val appName = state.appName.ifBlank { stringResource(R.string.install_banner_unknown_app) }
	val versionLine = state.version.takeIf { it.isNotBlank() }?.let {
		stringResource(R.string.download_card_updating_version, it)
	}
	val status = when (phase) {
		InstallBannerPhase.PAUSED -> if (percent != null) {
			stringResource(R.string.install_banner_paused, percent)
		} else {
			stringResource(R.string.install_banner_paused_unknown)
		}

		InstallBannerPhase.INSTALLING -> stringResource(R.string.download_card_hint_installing)

		InstallBannerPhase.DOWNLOADING -> when {
			fraction != null && percent != null -> stringResource(
				R.string.download_card_hint_downloading,
				percent,
				ApkCache.format(state.progress),
				ApkCache.format(state.total)
			)

			state.progress > 0L -> stringResource(
				R.string.download_card_hint_downloading_unknown,
				ApkCache.format(state.progress)
			)

			else -> stringResource(R.string.download_card_hint_connecting)
		}
	}
	return BannerTexts(
		appName = appName,
		versionLine = versionLine,
		status = status,
		percent = percent,
		paused = phase == InstallBannerPhase.PAUSED,
		installing = phase == InstallBannerPhase.INSTALLING
	)
}

// ---------------------------------------------------------------------------
// Miuix（HyperOS）风格：不透明卡片 + 强调色胶囊徽标 + 贴底整宽进度线
// ---------------------------------------------------------------------------

@Composable
private fun MiuixInstallBanner(state: ActiveInstallState, modifier: Modifier = Modifier) {
	val colors = frontendColors()
	val animatedFraction by animateFloatAsState(
		targetValue = state.fraction ?: 0f,
		animationSpec = tween(220),
		label = "miuixBannerProgress"
	)
	val texts = rememberBannerTexts(state, animatedFraction)
	val barColor = if (texts.paused) colors.secondaryText else colors.primary
	val indeterminate = texts.installing || state.fraction == null
	val shape = remember { RoundedCornerShape(22.dp) }

	Box(
		modifier = modifier
			.fillMaxWidth()
			.widthIn(max = 500.dp)
			.padding(horizontal = 16.dp, vertical = 4.dp),
		contentAlignment = Alignment.Center
	) {
		val cardColors = MiuixCardDefaults.defaultColors(
			color = MiuixTheme.colorScheme.surfaceContainerHigh,
			contentColor = MiuixTheme.colorScheme.onSurface
		)
		MiuixCard(
			modifier = Modifier.fillMaxWidth(),
			cornerRadius = 22.dp,
			insideMargin = PaddingValues(0.dp),
			colors = cardColors
		) {
			// clip 保证贴底进度线的两端跟随卡片圆角
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.clip(shape)
			) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					AppIcon(
						packageName = state.packageName,
						iconUri = state.iconUri,
						size = 40.dp
					)
					Spacer(Modifier.width(12.dp))
					Column(modifier = Modifier.weight(1f)) {
						UiText(
							text = texts.appName,
							style = UiTextStyle.Label,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis
						)
						if (texts.versionLine != null) {
							UiText(
								text = texts.versionLine,
								style = UiTextStyle.Tiny,
								color = colors.secondaryText,
								maxLines = 1,
								overflow = TextOverflow.Ellipsis
							)
						}
						UiText(
							text = texts.status,
							style = UiTextStyle.Caption,
							color = if (texts.paused) colors.primary else colors.secondaryText,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis
						)
					}
					Spacer(Modifier.width(10.dp))
					MiuixBannerBadge(texts, animatedFraction)
				}
				val barModifier = Modifier
					.fillMaxWidth()
					.height(4.dp)
				if (indeterminate) {
					LinearProgressIndicator(
						modifier = barModifier,
						color = barColor,
						trackColor = colors.divider
					)
				} else {
					LinearProgressIndicator(
						progress = { animatedFraction.coerceIn(0f, 1f) },
						modifier = barModifier,
						color = barColor,
						trackColor = colors.divider
					)
				}
			}
		}
	}
}

/** HyperOS 风格右侧徽标：胶囊底 + 百分比（暂停显示暂停图标，安装/未知总量显示转圈）。 */
@Composable
private fun MiuixBannerBadge(texts: BannerTexts, animatedFraction: Float) {
	val colors = frontendColors()
	val pausedColor = colors.chipContainer
	val activeColor = colors.accentContainer
	Box(
		modifier = Modifier
			.height(30.dp)
			.widthIn(min = 52.dp)
			.clip(RoundedCornerShape(15.dp))
			.background(if (texts.paused) pausedColor else activeColor)
			.padding(horizontal = 10.dp),
		contentAlignment = Alignment.Center
	) {
		when {
			texts.paused -> UiIcon(
				imageVector = Icons.Rounded.Pause,
				contentDescription = null,
				tint = colors.onChipContainer,
				size = 16.dp
			)

			texts.installing || texts.percent == null -> CircularProgressIndicator(
				modifier = Modifier.size(16.dp),
				color = colors.onAccentContainer,
				strokeWidth = 2.dp
			)

			else -> UiText(
				text = stringResource(R.string.install_banner_percent, texts.percent),
				style = UiTextStyle.Label,
				color = colors.onAccentContainer
			)
		}
	}
}

// ---------------------------------------------------------------------------
// Liquid Glass 风格：悬浮毛玻璃胶囊 + 图标进度环 + 玻璃泡徽标
// ---------------------------------------------------------------------------

/**
 * Liquid Glass 横幅 / 迷你胶囊的 Haze 背景模糊（真实采样页面内容做 GPU 模糊，不再只是半透明渐变）。
 *
 * 仅在底部位置（[LocalGlassBannerHaze] 不为空）且开启 GPU 加速时生效；
 * 顶栏位置或关闭 GPU 加速时原样返回，由半透明渐变兜底。
 */
@Composable
private fun Modifier.glassBannerBlur(): Modifier {
	val hazeState = LocalGlassBannerHaze.current ?: return this
	if (!gpuAccelerationActive(LocalGpuAcceleration.current)) return this
	val appearance = LocalAppearanceConfig.current
	val radius = appearance.dockBlurRadius.coerceIn(6.dp, 36.dp)
	val quality = appearance.blurQuality.coerceIn(0.25f, 1f)
	val tint = frontendColors().cardContainer
	val style = remember(radius, tint) {
		HazeBlurStyle {
			blurRadius(radius)
			colorEffects(listOf(HazeColorEffect.tint(tint.copy(alpha = 0.18f))))
			fallbackColorEffect(HazeColorEffect.tint(tint))
		}
	}
	return this.hazeBlur(
		input = HazeInput.Sources(hazeState),
		style = style,
		performanceMode = HazePerformanceMode.Fixed(quality),
		expandLayerBounds = false
	)
}

/** 当前是否真正启用了背景模糊（决定底色 alpha 用透一点还是保守的渐变兜底）。 */
@Composable
private fun glassBannerBlurActive(): Boolean =
	LocalGlassBannerHaze.current != null && gpuAccelerationActive(LocalGpuAcceleration.current)

@Composable
private fun GlassInstallBanner(state: ActiveInstallState, modifier: Modifier = Modifier) {
	val colors = frontendColors()
	val glass = LocalGlassColors.current
	val blurActive = glassBannerBlurActive()
	val animatedFraction by animateFloatAsState(
		targetValue = state.fraction ?: 0f,
		animationSpec = tween(220),
		label = "glassBannerProgress"
	)
	val texts = rememberBannerTexts(state, animatedFraction)
	val shape = remember { RoundedCornerShape(28.dp) }

	val backgroundBrush = remember(colors.cardContainer, colors.primary, glass.isDark, blurActive) {
		// 有 Haze 背景模糊时底色更通透，让模糊后的页面透出来；无模糊时保持原本较实的渐变兜底
		val baseAlpha = if (blurActive) (if (glass.isDark) 0.52f else 0.46f) else (if (glass.isDark) 0.80f else 0.74f)
		val tintAlpha = if (blurActive) (if (glass.isDark) 0.48f else 0.42f) else (if (glass.isDark) 0.76f else 0.68f)
		val base = colors.cardContainer.copy(alpha = baseAlpha)
		val tinted = lerp(colors.cardContainer, colors.primary, 0.16f).copy(alpha = tintAlpha)
		Brush.linearGradient(listOf(tinted, base, base))
	}
	val borderBrush = remember(colors.primary, glass.isDark) {
		Brush.linearGradient(
			listOf(
				Color.White.copy(alpha = if (glass.isDark) 0.36f else 0.88f),
				colors.primary.copy(alpha = 0.30f),
				Color.White.copy(alpha = if (glass.isDark) 0.10f else 0.32f)
			)
		)
	}

	Box(
		modifier = modifier
			.fillMaxWidth()
			.widthIn(max = 500.dp)
			.padding(horizontal = 16.dp, vertical = 4.dp),
		contentAlignment = Alignment.Center
	) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.shadow(
					elevation = 14.dp,
					shape = shape,
					ambientColor = colors.primary.copy(alpha = 0.20f),
					spotColor = colors.primary.copy(alpha = 0.26f)
				)
				.clip(shape)
				.glassBannerBlur()
				.background(backgroundBrush)
				.border(1.dp, borderBrush, shape)
				.padding(start = 10.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			GlassProgressIcon(
				state = state,
				fraction = if (texts.installing) null else animatedFraction,
				indeterminate = texts.installing || state.fraction == null,
				paused = texts.paused,
				ringSize = 54.dp,
				iconSize = 38.dp,
				strokeWidth = 3.dp
			)
			Spacer(Modifier.width(11.dp))
			Column(modifier = Modifier.weight(1f)) {
				UiText(
					text = texts.appName,
					style = UiTextStyle.Sub,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				if (texts.versionLine != null) {
					UiText(
						text = texts.versionLine,
						style = UiTextStyle.Tiny,
						color = colors.secondaryText,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
				}
				UiText(
					text = texts.status,
					style = UiTextStyle.Tiny,
					color = if (texts.paused) colors.primary else colors.secondaryText,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
			}
			Spacer(Modifier.width(8.dp))
			// 右侧玻璃泡徽标：与 Miuix 的横向强调色胶囊区分开
			Box(
				modifier = Modifier
					.size(46.dp)
					.clip(CircleShape)
					.background(Color.White.copy(alpha = if (glass.isDark) 0.10f else 0.36f))
					.border(
						width = 1.dp,
						color = Color.White.copy(alpha = if (glass.isDark) 0.18f else 0.60f),
						shape = CircleShape
					),
				contentAlignment = Alignment.Center
			) {
				when {
					texts.paused -> UiIcon(
						imageVector = Icons.Rounded.Pause,
						contentDescription = null,
						tint = colors.primary,
						size = 20.dp
					)

					texts.installing || texts.percent == null -> CircularProgressIndicator(
						modifier = Modifier.size(18.dp),
						color = colors.primary,
						strokeWidth = 2.dp
					)

					else -> UiText(
						text = stringResource(R.string.install_banner_percent, texts.percent),
						style = UiTextStyle.Caption,
						color = colors.primary
					)
				}
			}
		}
	}
}

/**
 * Liquid Glass + 底部位置专用：跟随底栏滚动折叠，与底栏共用同一行位置。
 *
 *  - 底栏展开（compactProgress ≤ 0.05）时始终展开，并清除手动展开标记；
 *  - 底栏收起（compactProgress > 0.4）时折叠成迷你胶囊；
 *  - 展开态卡片仍位于底栏正上方；折叠态胶囊与底栏紧凑圆圈**共用同一位置**
 *    （垂直中心对齐底栏圆心；无独立搜索按钮时从左侧圆圈位置向右延伸，
 *    启用独立搜索按钮时在两个圆圈之间水平居中并保留边距）；
 *  - 点击迷你胶囊可重新展开（底栏保持原状），直到下一次底栏展开再收起。
 */
@Composable
private fun GlassDockInstallBanner(
	state: ActiveInstallState,
	compactProgress: State<Float>,
	searchButtonEnabled: Boolean
) {
	var userExpanded by remember { mutableStateOf(false) }
	// 用 derivedStateOf 只在跨越阈值时重组，避免底栏收起动画期间逐帧重组通知栏
	val dockCompact by remember(compactProgress) {
		derivedStateOf { compactProgress.value > 0.4f }
	}
	val dockExpanded by remember(compactProgress) {
		derivedStateOf { compactProgress.value <= 0.05f }
	}
	LaunchedEffect(dockExpanded) {
		if (dockExpanded) userExpanded = false
	}
	val collapsed = dockCompact && !userExpanded

	// 底栏几何：与 GlassNavigationDock 的 padding / 高度保持一致
	val density = LocalDensity.current
	val navInset = with(density) {
		WindowInsets.navigationBars.getBottom(this).toDp()
	}
	// 展开态卡片：底部预留整个底栏高度，卡片落在底栏正上方
	val dockReserved = navInset + GlassDockReservedHeight
	// 折叠态迷你胶囊：与 CompactBottomControlSize 同高，垂直中心对齐底栏紧凑圆圈
	val capsuleSize = CompactBottomControlSize
	val compactBottomPadding = navInset + GlassDockVerticalMargin + (GlassDockHeight - capsuleSize) / 2
	// 紧凑底栏圆圈位于左侧（水平边距 + 内部居中偏移），胶囊从该位置向右延伸
	val compactStartPadding = GlassDockHorizontalMargin + (GlassDockHeight - capsuleSize) / 2
	// 避开紧凑圆圈后再留 10dp 间距，避免迷你胶囊向右延伸时遮住底栏圆圈；
	// 启用独立搜索按钮时左右两侧都要避开各自圆圈，胶囊在中间居中。
	val compactCircleClearance = compactStartPadding + capsuleSize + 10.dp

	AnimatedContent(
		targetState = collapsed,
		modifier = Modifier.fillMaxWidth(),
		contentAlignment = Alignment.BottomCenter,
		transitionSpec = {
			if (targetState) {
				// 展开 → 胶囊：卡片向下滑出，迷你胶囊自上方落位（折叠到底栏同一行）
				(fadeIn(tween(200, delayMillis = 50)) +
					scaleIn(initialScale = 0.82f, animationSpec = tween(260, easing = FastOutSlowInEasing)) +
					slideInVertically(tween(260, easing = FastOutSlowInEasing)) { -it / 3 })
					.togetherWith(
						fadeOut(tween(120)) +
							scaleOut(targetScale = 0.86f, animationSpec = tween(160)) +
							slideOutVertically(tween(160, easing = FastOutSlowInEasing)) { it / 4 }
					)
			} else {
				// 胶囊 → 展开：卡片带回弹展开，迷你胶囊向下滑出
				(fadeIn(tween(200)) +
					scaleIn(initialScale = 0.92f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f)) +
					slideInVertically(tween(260, easing = FastOutSlowInEasing)) { -it / 4 })
					.togetherWith(
						fadeOut(tween(110)) +
							scaleOut(targetScale = 0.82f, animationSpec = tween(150)) +
							slideOutVertically(tween(150, easing = FastOutSlowInEasing)) { it / 4 }
					)
			}.using(SizeTransform(clip = false))
		},
		label = "glassInstallBannerMorph"
	) { compact ->
		if (compact) {
			Box(
				modifier = Modifier
					.fillMaxWidth()
					.padding(bottom = compactBottomPadding),
				contentAlignment = if (searchButtonEnabled) Alignment.Center else Alignment.CenterStart
			) {
				GlassCompactCapsule(
					state = state,
					onClick = { userExpanded = true },
					modifier = if (searchButtonEnabled) {
						// 独立搜索按钮启用：左右各避开圆圈并留间距，水平居中于两个圆圈之间
						Modifier.padding(horizontal = compactCircleClearance)
					} else {
						// 未启用独立搜索按钮：从左侧紧凑圆圈右侧留出间距后向右延伸
						Modifier.padding(start = compactCircleClearance, end = GlassDockHorizontalMargin)
					}
				)
			}
		} else {
			Box(
				modifier = Modifier
					.fillMaxWidth()
					.padding(bottom = dockReserved)
			) {
				GlassInstallBanner(state = state)
			}
		}
	}
}

/**
 * 折叠态迷你玻璃胶囊（与底栏共用位置）：
 *  - 单应用：进度环 + 百分比（安装中 / 未知总量显示应用名）；
 *  - 多应用：进度环（整体进度）+ 已完成数/总应用数；
 * 点击重新展开。
 */
@Composable
private fun GlassCompactCapsule(
	state: ActiveInstallState,
	onClick: () -> Unit,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val glass = LocalGlassColors.current
	val blurActive = glassBannerBlurActive()
	val animatedFraction by animateFloatAsState(
		targetValue = state.fraction ?: 0f,
		animationSpec = tween(220),
		label = "glassCapsuleProgress"
	)
	val texts = rememberBannerTexts(state, animatedFraction)
	val multiApp = state.isMultiApp
	// 多应用会话的进度环展示整体进度：已完成应用 + 当前应用的小数进度
	val overallFraction = if (multiApp) {
		((state.completedApps + animatedFraction) / state.totalApps.toFloat()).coerceIn(0f, 1f)
	} else {
		animatedFraction
	}
	val shape = remember { RoundedCornerShape(50) }
	val expandLabel = stringResource(R.string.install_banner_expand)
	val interaction = remember { MutableInteractionSource() }
	val pressed by interaction.collectIsPressedAsState()
	val pressScale by animateFloatAsState(
		targetValue = if (pressed) 0.93f else 1f,
		animationSpec = spring(dampingRatio = 0.7f, stiffness = 700f),
		label = "glassCapsulePress"
	)

	val backgroundBrush = remember(colors.cardContainer, colors.primary, glass.isDark, blurActive) {
		val baseAlpha = if (blurActive) (if (glass.isDark) 0.54f else 0.48f) else (if (glass.isDark) 0.82f else 0.78f)
		val tintAlpha = if (blurActive) (if (glass.isDark) 0.50f else 0.44f) else (if (glass.isDark) 0.78f else 0.72f)
		val base = colors.cardContainer.copy(alpha = baseAlpha)
		val tinted = lerp(colors.cardContainer, colors.primary, 0.16f).copy(alpha = tintAlpha)
		Brush.linearGradient(listOf(tinted, base))
	}
	val borderBrush = remember(colors.primary, glass.isDark) {
		Brush.linearGradient(
			listOf(
				Color.White.copy(alpha = if (glass.isDark) 0.38f else 0.90f),
				colors.primary.copy(alpha = 0.34f),
				Color.White.copy(alpha = if (glass.isDark) 0.12f else 0.36f)
			)
		)
	}

	Row(
		modifier = modifier
			.graphicsLayer {
				scaleX = pressScale
				scaleY = pressScale
			}
			.shadow(
				elevation = 10.dp,
				shape = shape,
				ambientColor = colors.primary.copy(alpha = 0.20f),
				spotColor = colors.primary.copy(alpha = 0.26f)
			)
			.clip(shape)
			.glassBannerBlur()
			.background(backgroundBrush)
			.border(1.dp, borderBrush, shape)
			.clickable(
				interactionSource = interaction,
				indication = null,
				onClickLabel = expandLabel,
				role = Role.Button,
				onClick = onClick
			)
			.padding(start = 5.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		GlassProgressIcon(
			state = state,
			fraction = if (texts.installing) null else overallFraction,
			indeterminate = texts.installing || state.fraction == null,
			paused = texts.paused,
			ringSize = 34.dp,
			iconSize = 24.dp,
			strokeWidth = 2.2.dp
		)
		Spacer(Modifier.width(8.dp))
		// 两行简洁内容：单应用 = 应用名 + 状态/进度；多应用 = 已完成/总数 + 当前应用名
		val primaryLabel: String
		val secondaryLabel: String
		if (multiApp) {
			primaryLabel = stringResource(
				R.string.install_banner_batch_progress,
				state.completedApps,
				state.totalApps
			)
			secondaryLabel = texts.appName
		} else {
			primaryLabel = texts.appName
			secondaryLabel = when {
				texts.paused || texts.installing -> texts.status
				texts.percent != null -> stringResource(
					R.string.install_banner_compact_progress,
					texts.percent,
					ApkCache.format(state.progress)
				)
				state.progress > 0L -> stringResource(
					R.string.install_banner_compact_downloaded,
					ApkCache.format(state.progress)
				)
				else -> stringResource(R.string.install_banner_phase_preparing)
			}
		}
		Column(
			modifier = Modifier.widthIn(max = 150.dp),
			verticalArrangement = Arrangement.Center
		) {
			UiText(
				text = primaryLabel,
				style = UiTextStyle.Label,
				color = if (texts.paused) colors.secondaryText else colors.onCardContainer,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			UiText(
				text = secondaryLabel,
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
		}
	}
}

/**
 * 玻璃风格图标：应用图标外圈环绕发光进度环。
 * 已知总量时画静态进度弧；安装中 / 未知总量 / 连接中画旋转弧。
 */
@Composable
private fun GlassProgressIcon(
	state: ActiveInstallState,
	fraction: Float?,
	indeterminate: Boolean,
	paused: Boolean,
	ringSize: Dp,
	iconSize: Dp,
	strokeWidth: Dp,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val activeColor = if (paused) colors.secondaryText else colors.primary
	val spin by rememberInfiniteTransition(label = "glassBannerRing").animateFloat(
		initialValue = 0f,
		targetValue = 360f,
		animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
		label = "glassBannerRingSpin"
	)
	Box(
		modifier = modifier.size(ringSize),
		contentAlignment = Alignment.Center
	) {
		Canvas(modifier = Modifier.matchParentSize()) {
			val stroke = strokeWidth.toPx()
			val radius = (size.minDimension - stroke) / 2f
			val centerPoint = center
			drawCircle(
				color = activeColor.copy(alpha = 0.18f),
				radius = radius,
				center = centerPoint,
				style = Stroke(width = stroke)
			)
			if (indeterminate) {
				drawArc(
					color = activeColor,
					startAngle = spin - 90f,
					sweepAngle = 96f,
					useCenter = false,
					topLeft = Offset(centerPoint.x - radius, centerPoint.y - radius),
					size = Size(radius * 2f, radius * 2f),
					style = Stroke(width = stroke, cap = StrokeCap.Round)
				)
			} else {
				val progress = (fraction ?: 0f).coerceIn(0f, 1f)
				if (progress > 0.001f) {
					drawArc(
						color = activeColor,
						startAngle = -90f,
						sweepAngle = 360f * progress,
						useCenter = false,
						topLeft = Offset(centerPoint.x - radius, centerPoint.y - radius),
						size = Size(radius * 2f, radius * 2f),
						style = Stroke(width = stroke, cap = StrokeCap.Round)
					)
				}
			}
		}
		AppIcon(
			packageName = state.packageName,
			iconUri = state.iconUri,
			size = iconSize
		)
	}
}