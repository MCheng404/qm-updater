package com.qm.updater.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.qm.updater.R
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.frontend.uiTextStyle

/** 单个更新说明最多渲染的字符数，避免超长 release body 拖慢弹窗排版。 */
private const val MAX_RELEASE_NOTES_CHARS = 6000

/**
 * 更新说明（Markdown）展示区。
 *
 * 使用 multiplatform-markdown-renderer 的原生 Compose 渲染：GitHub / GitLab Release 的
 * Markdown（标题、列表、代码块、表格、链接）直接排版为与双前端一致的文字样式，
 * 普通商店的纯文本说明也能正常展示。
 */
@Composable
fun ReleaseNotesSection(
	notes: String,
	modifier: Modifier = Modifier,
	title: String? = null
) {
	val trimmed = notes.trim()
	if (trimmed.isEmpty()) return
	val colors = frontendColors()
	val body = uiTextStyle(UiTextStyle.Sub)
	val small = uiTextStyle(UiTextStyle.Caption)
	val heading = uiTextStyle(UiTextStyle.Body).copy(fontWeight = FontWeight.SemiBold)
	val quote = uiTextStyle(UiTextStyle.Sub).copy(fontStyle = FontStyle.Italic)
	val code = uiTextStyle(UiTextStyle.Tiny).copy(fontFamily = FontFamily.Monospace)
	val content = if (trimmed.length > MAX_RELEASE_NOTES_CHARS) {
		trimmed.take(MAX_RELEASE_NOTES_CHARS) + "\n\n…"
	} else {
		trimmed
	}

	Column(modifier = modifier.fillMaxWidth().padding(top = 2.dp)) {
		UiText(
			text = title ?: stringResource(R.string.signature_release_notes),
			style = UiTextStyle.Tiny,
			color = colors.secondaryText
		)
		Markdown(
			content = content,
			modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
			colors = markdownColor(
				text = colors.onSurface,
				codeBackground = colors.cardContainer,
				inlineCodeBackground = colors.cardContainer,
				dividerColor = colors.divider,
				tableBackground = colors.cardContainer.copy(alpha = 0.42f),
				// onSurface 在深色主题下是亮色（亮文字），在浅色主题下是深色；据此推断深浅主题，避免反转
				darkTheme = colors.onSurface.luminance() > 0.5f
			),
			typography = markdownTypography(
				h1 = heading,
				h2 = heading,
				h3 = heading,
				h4 = small.copy(fontWeight = FontWeight.SemiBold),
				h5 = small.copy(fontWeight = FontWeight.SemiBold),
				h6 = small.copy(fontWeight = FontWeight.SemiBold),
				text = body,
				paragraph = body,
				quote = quote,
				code = code,
				inlineCode = code,
				ordered = body,
				bullet = body,
				list = body,
				table = small,
				alertTitle = heading,
				textLink = TextLinkStyles(
					style = SpanStyle(
						color = colors.primary,
						fontWeight = FontWeight.SemiBold,
						textDecoration = TextDecoration.Underline
					)
				)
			)
		)
	}
}