package com.qm.updater.ui.frontend

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 双前端统一的语义色板。
 *
 * 页面代码只引用这里的「语义名」（primary / onSurface / secondaryText / cardContainer …），
 * 不再直接摸 `MiuixTheme.colorScheme` 或 `LocalGlassColors`，这样同一份页面在两套前端下都能取到对等色。
 */
@Immutable
data class FrontendColors(
	val primary: Color,
	val onPrimary: Color,
	val background: Color,
	val onBackground: Color,
	val surface: Color,
	val onSurface: Color,
	val secondaryText: Color,
	val error: Color,
	val divider: Color,
	val cardContainer: Color,
	val onCardContainer: Color,
	val accentContainer: Color,
	val onAccentContainer: Color,
	val chipContainer: Color,
	val onChipContainer: Color
)

@Composable
@ReadOnlyComposable
fun frontendColors(): FrontendColors = when (LocalUiFrontend.current) {
	UiFrontend.MIUIX -> with(MiuixTheme.colorScheme) {
		FrontendColors(
			primary = primary,
			onPrimary = onPrimary,
			background = background,
			onBackground = onBackground,
			surface = surface,
			onSurface = onSurface,
			secondaryText = onSurfaceVariantSummary,
			error = error,
			divider = dividerLine,
			cardContainer = surfaceContainerHigh,
			onCardContainer = onSurface,
			accentContainer = primaryContainer,
			onAccentContainer = onPrimaryContainer,
			chipContainer = secondaryContainer,
			onChipContainer = onSecondaryContainer
		)
	}

	UiFrontend.LIQUID_GLASS -> with(LocalGlassColors.current) {
		// 自定义强调色可能是浅色（琥珀 / 荧光绿 / 灰白），按相对亮度自动选深色或白色前景，
		// 避免按钮与胶囊文字在浅强调色上「白字白底」看不清。
		val onAccent = contrastOnColor(accent)
		FrontendColors(
			primary = accent,
			onPrimary = onAccent,
			background = groupedBackground,
			onBackground = content,
			surface = elevatedBackground,
			onSurface = content,
			secondaryText = secondaryContent,
			error = destructive,
			divider = separator,
			cardContainer = container,
			onCardContainer = content,
			accentContainer = prominentContainer,
			onAccentContainer = onAccent,
			chipContainer = container,
			onChipContainer = accent
		)
	}
}

/**
 * 按背景相对亮度选择可读前景色。
 *
 * 亮度阈值取 0.32：品牌蓝（#3482FF）等中深色仍用白字，琥珀 / 青色 / 浅绿 / 灰阶等
 * 明显偏亮的强调色自动改用近黑文字，保证自定义强调色下的按钮可读性。
 */
fun contrastOnColor(background: Color): Color =
	if (background.luminance() > 0.32f) Color(0xFF111111) else Color.White

/** 统一的文字层级（两套前端各自映射到本家的排版 token）。 */
enum class UiTextStyle { Title, Heading, Body, Sub, Caption, Tiny, Label }

@Composable
@ReadOnlyComposable
fun uiTextStyle(style: UiTextStyle): TextStyle = when (LocalUiFrontend.current) {
	UiFrontend.MIUIX -> when (style) {
		UiTextStyle.Title -> MiuixTheme.textStyles.title3
		UiTextStyle.Heading -> MiuixTheme.textStyles.headline2
		UiTextStyle.Body -> MiuixTheme.textStyles.body1
		UiTextStyle.Sub -> MiuixTheme.textStyles.body2
		UiTextStyle.Caption -> MiuixTheme.textStyles.footnote1
		UiTextStyle.Tiny -> MiuixTheme.textStyles.footnote2
		UiTextStyle.Label -> MiuixTheme.textStyles.button
	}

	UiFrontend.LIQUID_GLASS -> when (style) {
		UiTextStyle.Title -> IosTypography.title2
		UiTextStyle.Heading -> IosTypography.headline
		UiTextStyle.Body -> IosTypography.body
		UiTextStyle.Sub -> IosTypography.subheadline
		UiTextStyle.Caption -> IosTypography.footnote
		UiTextStyle.Tiny -> IosTypography.caption1
		UiTextStyle.Label -> IosTypography.callout
	}
}

/** 跨前端文字：自动套用当前前端的排版与默认前景色。 */
@Composable
fun UiText(
	text: String,
	modifier: Modifier = Modifier,
	style: UiTextStyle = UiTextStyle.Body,
	color: Color = Color.Unspecified,
	maxLines: Int = Int.MAX_VALUE,
	overflow: TextOverflow = TextOverflow.Clip,
	textAlign: TextAlign? = null
) {
	val resolvedColor = if (color == Color.Unspecified) frontendColors().onSurface else color
	if (textAlign != null) {
		Text(
			text = text,
			modifier = modifier,
			color = resolvedColor,
			maxLines = maxLines,
			overflow = overflow,
			textAlign = textAlign,
			style = uiTextStyle(style)
		)
	} else {
		Text(
			text = text,
			modifier = modifier,
			color = resolvedColor,
			maxLines = maxLines,
			overflow = overflow,
			style = uiTextStyle(style)
		)
	}
}

/** 跨前端图标（两套前端统一使用 Material 矢量图标）。 */
@Composable
fun UiIcon(
	imageVector: ImageVector,
	contentDescription: String?,
	modifier: Modifier = Modifier,
	tint: Color = Color.Unspecified,
	size: Dp = 22.dp
) {
	val resolvedTint = if (tint == Color.Unspecified) frontendColors().onSurface else tint
	Icon(
		imageVector = imageVector,
		contentDescription = contentDescription,
		modifier = modifier.size(size),
		tint = resolvedTint
	)
}