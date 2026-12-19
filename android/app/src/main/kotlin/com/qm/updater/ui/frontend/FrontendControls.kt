package com.qm.updater.ui.frontend

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioCard
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.overlay.OverlayDialog as MiuixOverlayDialog

/**
 * 双前端基础控件套件。
 *
 * 页面层只调用 `Ui*` 组件；每个组件内部按 [LocalUiFrontend] 分叉到 Miuix 或 Glasmio/Glass 的实现。
 */

@Composable
fun UiIconButton(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	content: @Composable () -> Unit
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> MiuixIconButton(onClick = onClick, modifier = modifier, enabled = enabled) { content() }
		UiFrontend.LIQUID_GLASS -> GlasmioIconButton(onClick = onClick, modifier = modifier, enabled = enabled) { content() }
	}
}

/**
 * 列表卡片内的紧凑图标按钮。
 *
 * Liquid Glass 下不使用 [GlasmioIconButton]（每个按钮都是带 shader 的 GlassSurface），
 * 改为轻量半透明圆底，避免长列表每屏创建大量玻璃采样层导致滑动掉帧。
 */
@Composable
fun UiInlineIconButton(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	size: Dp = 44.dp,
	content: @Composable () -> Unit
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> UiIconButton(
			onClick = onClick,
			modifier = modifier.size(size),
			enabled = enabled,
			content = content
		)

		UiFrontend.LIQUID_GLASS -> {
			val glass = LocalGlassColors.current
			val shape = CircleShape
			val interactionSource = remember { MutableInteractionSource() }
			val pressed by interactionSource.collectIsPressedAsState()
			val pressScale by animateFloatAsState(
				targetValue = if (pressed && enabled) 0.88f else 1f,
				animationSpec = spring(dampingRatio = 0.72f, stiffness = 900f),
				label = "inlineIconPress"
			)
			Box(
				modifier = modifier
					.size(size)
					.graphicsLayer {
						scaleX = pressScale
						scaleY = pressScale
					}
					.clip(shape)
					.background(glass.container)
					.border(
						width = 0.9.dp,
						color = if (glass.isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.52f),
						shape = shape
					)
					.clickable(
						enabled = enabled,
						interactionSource = interactionSource,
						indication = null,
						role = Role.Button,
						onClick = onClick
					),
				contentAlignment = Alignment.Center
			) {
				content()
			}
		}
	}
}

/** 主按钮（实心胶囊）。content 里请使用白色文字。 */
@Composable
fun UiButton(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	content: @Composable () -> Unit
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> MiuixButton(onClick = onClick, modifier = modifier, enabled = enabled) { content() }
		// Glass 端的 GlasmioButton 是半透明玻璃底，配白字会看不见；主按钮直接用实心强调色胶囊。
		UiFrontend.LIQUID_GLASS -> GlassPrimaryButton(onClick = onClick, modifier = modifier, enabled = enabled) { content() }
	}
}

/**
 * Glass 端主按钮：实心强调色胶囊 + 按压缩放。
 *
 * 不复用 [GlasmioButton]：它的底色是玻璃材质（浅色），页面按「主按钮用白字」的约定传
 * `onPrimary`，叠在浅色玻璃上会整块看不清，所以这里自己画一层强调色底。
 */
@Composable
private fun GlassPrimaryButton(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	content: @Composable () -> Unit
) {
	val colors = frontendColors()
	val interactionSource = remember { MutableInteractionSource() }
	val pressed by interactionSource.collectIsPressedAsState()
	val pressScale by animateFloatAsState(
		targetValue = if (pressed && enabled) 0.97f else 1f,
		animationSpec = spring(dampingRatio = 0.7f, stiffness = 900f),
		label = "primaryPress"
	)
	Box(
		modifier = modifier
			.graphicsLayer {
				scaleX = pressScale
				scaleY = pressScale
			}
			.clip(RoundedCornerShape(percent = 50))
			.background(if (enabled) colors.primary else colors.primary.copy(alpha = 0.38f))
			.clickable(
				enabled = enabled,
				interactionSource = interactionSource,
				indication = null,
				role = Role.Button,
				onClick = onClick
			)
			.padding(horizontal = 18.dp, vertical = 13.dp),
		contentAlignment = Alignment.Center
	) {
		content()
	}
}

/** 次按钮（文字型）。 */
@Composable
fun UiTextButton(
	text: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> MiuixTextButton(text = text, onClick = onClick, modifier = modifier, enabled = enabled)
		UiFrontend.LIQUID_GLASS -> TextActionChip(text = text, onClick = onClick, modifier = modifier, enabled = enabled)
	}
}

/** Glass 端的文字按钮：玻璃胶囊 + 强调色文字。 */
@Composable
private fun TextActionChip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
	GlasmioButton(onClick = onClick, modifier = modifier, enabled = enabled) {
		UiText(
			text = text,
			style = UiTextStyle.Label,
			color = if (enabled) frontendColors().primary else frontendColors().secondaryText
		)
	}
}

/** 通用内容卡片圆角；顶层复用避免每次组合重新分配 Shape。 */
private val CardShape = RoundedCornerShape(24.dp)

/**
 * 通用卡片容器。
 *
 * Miuix：Card（容器色）；Liquid Glass：半透明玻璃卡片（高光渐变 + 细描边）。
 * 「内容卡片模糊」开启且处于 GPU 加速环境时，从 [LocalContentCardHaze] 采样页面背景，
 * 在卡片范围内做 Haze 磨砂模糊；关闭或低版本时保持零额外开销的平面材质。
 */
@Composable
fun UiCard(
	modifier: Modifier = Modifier,
	onClick: (() -> Unit)? = null,
	contentPadding: PaddingValues = PaddingValues(14.dp),
	content: @Composable ColumnScope.() -> Unit
) {
	val appearance = LocalAppearanceConfig.current
	val gpuActive = gpuAccelerationActive(LocalGpuAcceleration.current)
	val activeHaze = LocalContentCardHaze.current?.takeIf { appearance.contentCardBlur && gpuActive }
	val perfMode = remember(appearance.blurQuality) {
		HazePerformanceMode.Fixed(appearance.blurQuality.coerceIn(0.25f, 1f))
	}
	val cardShape = CardShape

	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> {
			// 卡片不透明度：LocalCardOpacity 默认 1f（与原 surfaceContainer 一致）；调低后透出下方背景
			val opacity = LocalCardOpacity.current
			val surfaceColor = MiuixTheme.colorScheme.surfaceContainer
			val colors = MiuixCardDefaults.defaultColors(
				color = if (activeHaze != null) {
					surfaceColor.copy(alpha = (opacity * 0.82f).coerceAtLeast(0.5f))
				} else {
					surfaceColor.copy(alpha = opacity)
				},
				contentColor = MiuixTheme.colorScheme.onSurfaceContainer
			)
			val blurStyle = remember(surfaceColor, opacity) {
				HazeBlurStyle {
					blurRadius(18.dp)
					colorEffects(
						listOf(
							HazeColorEffect.tint(surfaceColor.copy(alpha = 0.18f * opacity))
						)
					)
					fallbackColorEffect(HazeColorEffect.tint(surfaceColor.copy(alpha = 0.9f)))
				}
			}
			val cardModifier = if (activeHaze != null) {
				modifier
					.clip(cardShape)
					.hazeBlur(
						input = HazeInput.Sources(activeHaze),
						style = blurStyle,
						performanceMode = perfMode,
						expandLayerBounds = false
					)
					.let { if (onClick != null) it.clickable { onClick() } else it }
			} else if (onClick != null) {
				modifier.clickable { onClick() }
			} else {
				modifier
			}
			MiuixCard(
				modifier = cardModifier,
				insideMargin = contentPadding,
				colors = colors,
				content = content
			)
		}

		UiFrontend.LIQUID_GLASS -> {
			val glassTint = frontendColors().surface
			val blurStyle = remember(glassTint) {
				HazeBlurStyle {
					blurRadius(18.dp)
					colorEffects(listOf(HazeColorEffect.tint(glassTint.copy(alpha = 0.10f))))
					fallbackColorEffect(HazeColorEffect.tint(glassTint.copy(alpha = 0.8f)))
				}
			}
			val cardModifier = modifier.fillMaxWidth().let { base ->
				if (activeHaze != null) {
					base
						.clip(cardShape)
						.hazeBlur(
							input = HazeInput.Sources(activeHaze),
							style = blurStyle,
							performanceMode = perfMode,
							expandLayerBounds = false
						)
				} else {
					base
				}
			}
			GlasmioCard(
				modifier = cardModifier,
				onClick = onClick
			) {
				Column(
					modifier = Modifier.padding(contentPadding),
					content = content
				)
			}
		}
	}
}

/** 横向进度条（安装/检查进度）。不确定进度时设置 [indeterminate] 显示循环动画。 */
@Composable
fun UiProgressBar(
	progress: Float,
	modifier: Modifier = Modifier,
	indeterminate: Boolean = false
) {
	val colors = frontendColors()
	if (indeterminate) {
		LinearProgressIndicator(
			modifier = modifier,
			color = colors.primary,
			trackColor = colors.divider
		)
	} else {
		LinearProgressIndicator(
			progress = { progress.coerceIn(0f, 1f) },
			modifier = modifier,
			color = colors.primary,
			trackColor = colors.divider
		)
	}
}

@Composable
fun UiSwitch(
	checked: Boolean,
	onCheckedChange: (Boolean) -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> MiuixSwitch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled)
		UiFrontend.LIQUID_GLASS -> GlasmioSwitch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled)
	}
}

@Composable
fun UiSlider(
	value: Float,
	onValueChange: (Float) -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
	steps: Int = 0
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> MiuixSlider(
			value = value,
			onValueChange = onValueChange,
			modifier = modifier,
			enabled = enabled,
			valueRange = valueRange,
			steps = steps
		)

		UiFrontend.LIQUID_GLASS -> GlasmioSlider(
			value = value,
			onValueChange = onValueChange,
			modifier = modifier,
			valueRange = valueRange,
			enabled = enabled
		)
	}
}

/**
 * 跨前端单行输入框。
 *
 * Miuix 端已迁移到 0.9.5 推荐的 **状态式 TextFieldState API**（旧的 value/onValueChange 重载已废弃）：
 * 外部值与内部 state 双向同步，调用方仍然只面对普通的 `value / onValueChange`。
 */
@Composable
fun UiTextField(
	value: String,
	onValueChange: (String) -> Unit,
	modifier: Modifier = Modifier,
	label: String = "",
	enabled: Boolean = true,
	singleLine: Boolean = true,
	keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
	keyboardActions: KeyboardActions = KeyboardActions.Default,
	trailingIcon: (@Composable () -> Unit)? = null
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> {
			val state = rememberTextFieldState(initialText = value)
			LaunchedEffect(value) {
				if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
			}
			LaunchedEffect(state) {
				snapshotFlow { state.text.toString() }.distinctUntilChanged().collect { onValueChange(it) }
			}
			// Miuix 的 state 版 TextField 只提供 `onKeyboardAction: KeyboardActionHandler`，
			// 这里把通用 KeyboardActions 按当前 ImeAction 映射过去；未提供对应回调时执行系统默认行为。
			val keyboardActionHandler = remember(keyboardOptions, keyboardActions) {
				if (keyboardActions == KeyboardActions.Default) {
					null
				} else {
					KeyboardActionHandler { performDefaultAction ->
						val actionScope = object : KeyboardActionScope {
							override fun defaultKeyboardAction(imeAction: ImeAction) = Unit
						}
						val callback = when (keyboardOptions.imeAction) {
							ImeAction.Search -> keyboardActions.onSearch
							ImeAction.Send -> keyboardActions.onSend
							ImeAction.Go -> keyboardActions.onGo
							ImeAction.Done -> keyboardActions.onDone
							ImeAction.Next -> keyboardActions.onNext
							ImeAction.Previous -> keyboardActions.onPrevious
							else -> keyboardActions.onDone
						}
						if (callback != null) callback(actionScope) else performDefaultAction()
					}
				}
			}
			MiuixTextField(
				state = state,
				modifier = modifier,
				label = label,
				useLabelAsPlaceholder = true,
				enabled = enabled,
				keyboardOptions = keyboardOptions,
				onKeyboardAction = keyboardActionHandler,
				lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
				trailingIcon = trailingIcon
			)
		}

		UiFrontend.LIQUID_GLASS -> GlasmioTextField(
			value = value,
			onValueChange = onValueChange,
			modifier = modifier,
			placeholder = label,
			enabled = enabled,
			trailing = trailingIcon,
			keyboardOptions = keyboardOptions,
			keyboardActions = keyboardActions
		)
	}
}

/**
 * 跨前端对话框。
 *
 * Miuix：OverlayDialog（需要在 Miuix Scaffold 内）；
 * Liquid Glass：GlasmioAlertDialog（毛玻璃弹窗，宿主由 GlasmioBackdropHost 提供）。
 */
@Composable
fun UiDialog(
	title: String,
	onDismissRequest: () -> Unit,
	summary: String? = null,
	content: @Composable ColumnScope.() -> Unit
) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> MiuixOverlayDialog(
			show = true,
			title = title,
			summary = summary,
			onDismissRequest = onDismissRequest
		) {
			Column(content = content)
		}

		UiFrontend.LIQUID_GLASS -> {
			// GlasmioAlertDialog 自身没有高度上限：内容一长，整个弹窗会超过屏幕并被裁切。
			// 这里统一按屏幕高度限制弹窗与内容滚动区，保证任意页面调用 UiDialog 都不会溢出。
			val screenHeight = LocalConfiguration.current.screenHeightDp.dp
			val dialogMaxHeight = minOf(screenHeight * 0.82f, 680.dp).coerceAtLeast(240.dp)
			val contentMaxHeight = (dialogMaxHeight - 118.dp).coerceAtLeast(160.dp)
			GlasmioAlertDialog(
				onDismissRequest = onDismissRequest,
				title = title,
				message = summary,
				modifier = Modifier.heightIn(max = dialogMaxHeight)
			) {
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.heightIn(max = contentMaxHeight)
						.verticalScroll(rememberScrollState())
				) {
					content()
				}
			}
		}
	}
}


/** 跨前端分段标签（用于状态角标 / 小胶囊文案）。 */
@Composable
fun UiPill(
	text: String,
	modifier: Modifier = Modifier,
	containerColor: Color = Color.Unspecified,
	contentColor: Color = Color.Unspecified
) {
	val colors = frontendColors()
	val bg = if (containerColor == Color.Unspecified) colors.chipContainer else containerColor
	val fg = if (contentColor == Color.Unspecified) colors.onChipContainer else contentColor
	Box(
		modifier = modifier
			.padding(vertical = 1.dp)
			.clip(RoundedCornerShapeCompat)
			.background(bg)
			.padding(horizontal = 8.dp, vertical = 3.dp),
		contentAlignment = Alignment.Center
	) {
		UiText(text = text, style = UiTextStyle.Tiny, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

private val RoundedCornerShapeCompat = androidx.compose.foundation.shape.RoundedCornerShape(50)