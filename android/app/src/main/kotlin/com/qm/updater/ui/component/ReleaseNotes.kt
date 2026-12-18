package com.qm.updater.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.ui.frontend.FrontendColors
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.frontend.uiTextStyle

/** 单个更新说明最多保留的字符数，避免超长 release body 拖慢弹窗排版。 */
private const val MAX_RELEASE_NOTES_CHARS = 5000

/** 默认折叠时最多展示的块数（标题 / 段落 / 列表项 / 表格等各算一块）。 */
private const val DEFAULT_COLLAPSED_BLOCKS = 8

private val HeadingRegex = Regex("^(#{1,6})\\s+(.+?)\\s*#*\\s*$")
private val ListItemRegex = Regex("^( *)([-*+•]|\\d+[.)])\\s+(.*)$")
private val DividerRegex = Regex("^\\s*(?:-{3,}|\\*{3,}|_{3,})\\s*$")
private val FenceRegex = Regex("^(```+|~~~+)")
private val TaskRegex = Regex("^\\[([ xX])]\\s+(.*)$")
private val FullChangelogRegex = Regex("^(?:\\*\\*)?Full Changelog(?:\\*\\*)?\\s*:?", RegexOption.IGNORE_CASE)
private val ReleaseTitleRegex = Regex(
	"^(?:qm\\s*updater\\s+)?v?\\d+(?:\\.\\d+)+(?:[-+][\\w.-]+)?(?:\\s*(?:发行说明|更新说明|更新日志|更新日誌|更新說明|release\\s*notes?|changelog))?$",
	RegexOption.IGNORE_CASE
)
private val DefaultReleaseHeadings = setOf(
	"what's changed",
	"whats changed",
	"what's new",
	"whats new",
	"test build",
	"release notes",
	"release note",
	"changelog",
	"change log",
	"full changelog",
	"更新日志",
	"更新日誌",
	"更新内容",
	"更新说明",
	"更新說明",
	"发行说明",
	"發行說明"
)
private val InlineRegex = Regex(
	"\\[([^\\]]+)]\\(([^)\\s]+)\\)" +
		"|`([^`]+)`" +
		"|\\*\\*([^*]+)\\*\\*" +
		"|~~([^~]+)~~" +
		"|(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)" +
		"|__([^_]+)__" +
		"|(?<!_)_([^_\\n]+)_(?!_)" +
		"|<(https?://[^>]+)>" +
		"|(https?://[^\\s<>()]+)"
)

/**
 * 更新说明的结构化块。
 *
 * 不走通用 Markdown 渲染器：弹窗内容区很窄，通用渲染器里的嵌套列表、长行和表格容易
 * 被裁切或漏渲染；这里拆成明确的块后逐项用 Compose 原生布局排版，列表项使用
 * `weight(1f)` 完整换行，嵌套层级、续行和编号都能完整显示。
 */
internal sealed interface ReleaseNoteBlock {
	data class Heading(val level: Int, val text: String) : ReleaseNoteBlock
	data class Paragraph(val text: String) : ReleaseNoteBlock
	data class ListItem(
		val text: String,
		val depth: Int,
		val number: String? = null,
		val checked: Boolean? = null
	) : ReleaseNoteBlock

	data class Quote(val text: String) : ReleaseNoteBlock
	data class Code(val text: String) : ReleaseNoteBlock
	data class Table(val header: List<String>, val rows: List<List<String>>) : ReleaseNoteBlock
	data object Divider : ReleaseNoteBlock
}

/**
 * 过滤发行说明里自动生成 / 每个版本都重复出现的默认内容：
 *  - GitHub 自动加的 `What's Changed`、`Full Changelog`；
 *  - 发行标题（`QM Updater vX.Y.Z 发行说明` / 单独版本号标题），弹窗标题已经展示名称和版本；
 *  - 每版固定附带的「设备安装指导」表格；
 *  - 每版固定附带的「构建与验证」段落；
 *  - `New Contributors` 自动区块与测试版说明。
 *
 * 保留正文里的功能更新、修复说明等真正有差异的内容。
 */
internal fun cleanReleaseNotes(raw: String): String {
	if (raw.isBlank()) return ""
	var text = raw.replace("\r\n", "\n").replace('\r', '\n')
	text = text.replace(Regex("<!--[\\s\\S]*?-->"), "")
	text = text.replace(Regex("(?i)</?(?:details|summary)[^>]*>"), "")
	text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
	val lines = text.lines()
	val kept = ArrayList<String>(lines.size)
	var fence: String? = null
	var skipLevel: Int? = null
	for (rawLine in lines) {
		val trimmed = rawLine.trim()
		val fenceMatch = FenceRegex.find(trimmed)
		if (fence == null && fenceMatch != null) {
			fence = fenceMatch.groupValues[1].take(3)
			if (skipLevel == null) kept += rawLine
			continue
		}
		if (fence != null) {
			if (trimmed.startsWith(fence)) fence = null
			if (skipLevel == null) kept += rawLine
			continue
		}
		val heading = HeadingRegex.matchEntire(trimmed)
		if (heading != null) {
			val level = heading.groupValues[1].length
			val title = heading.groupValues[2].trim().trimEnd('#').trim()
			val normalized = normalizeHeading(title)
			val activeSkip = skipLevel
			if (activeSkip != null) {
				if (level <= activeSkip) {
					skipLevel = null
				} else {
					continue
				}
			}
			if (isInstallGuideHeading(normalized)) break
			if (isBuildVerificationHeading(normalized) || isNewContributorsHeading(normalized)) {
				skipLevel = level
				continue
			}
			if (isDefaultReleaseHeading(title, normalized)) continue
			kept += rawLine
			continue
		}
		if (skipLevel != null) continue
		if (isDefaultAutoLine(trimmed)) continue
		kept += rawLine
	}
	val cleaned = kept.joinToString("\n").trim().replace(Regex("\\n{3,}"), "\n\n").trim()
	if (cleaned.length <= MAX_RELEASE_NOTES_CHARS) return cleaned
	return cleaned.take(MAX_RELEASE_NOTES_CHARS).trimEnd() + "\n\n…"
}

internal fun hasDisplayableReleaseNotes(raw: String): Boolean = parseReleaseNotes(raw).isNotEmpty()

/** 把清理后的 Markdown 解析成结构化块；纯函数，便于单测覆盖。 */
internal fun parseReleaseNotes(raw: String): List<ReleaseNoteBlock> {
	val cleaned = cleanReleaseNotes(raw)
	if (cleaned.isEmpty()) return emptyList()
	val lines = cleaned.lines()
	val blocks = ArrayList<ReleaseNoteBlock>()
	var i = 0
	while (i < lines.size) {
		val line = lines[i]
		val trimmed = line.trim()
		if (trimmed.isEmpty()) {
			i++
			continue
		}
		val fenceMatch = FenceRegex.find(trimmed)
		if (fenceMatch != null) {
			val marker = fenceMatch.groupValues[1].take(3)
			val codeLines = ArrayList<String>()
			i++
			while (i < lines.size) {
				val t = lines[i].trim()
				if (t.startsWith(marker)) {
					i++
					break
				}
				codeLines += lines[i].trimEnd()
				i++
			}
			blocks += ReleaseNoteBlock.Code(codeLines.joinToString("\n"))
			continue
		}
		val heading = HeadingRegex.matchEntire(trimmed)
		if (heading != null) {
			blocks += ReleaseNoteBlock.Heading(
				level = heading.groupValues[1].length,
				text = heading.groupValues[2].trim().trimEnd('#').trim()
			)
			i++
			continue
		}
		if (DividerRegex.matches(trimmed)) {
			blocks += ReleaseNoteBlock.Divider
			i++
			continue
		}
		if (trimmed.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1].trim())) {
			val header = parseTableCells(trimmed)
			i += 2
			val rows = ArrayList<List<String>>()
			while (i < lines.size) {
				val t = lines[i].trim()
				if (t.isEmpty() || !t.contains('|')) break
				rows += parseTableCells(t)
				i++
			}
			blocks += ReleaseNoteBlock.Table(header, rows)
			continue
		}
		val expandedLine = line.replace("\t", "    ")
		val listMatch = ListItemRegex.matchEntire(expandedLine)
		if (listMatch != null) {
			val indent = listMatch.groupValues[1].length
			val marker = listMatch.groupValues[2]
			var content = listMatch.groupValues[3].trim()
			var number: String? = null
			var checked: Boolean? = null
			if (marker.firstOrNull()?.isDigit() == true) {
				number = marker
			} else {
				val task = TaskRegex.matchEntire(content)
				if (task != null) {
					checked = task.groupValues[1].equals("x", ignoreCase = true)
					content = task.groupValues[2]
				}
			}
			blocks += ReleaseNoteBlock.ListItem(
				text = content,
				depth = (indent / 2).coerceIn(0, 4),
				number = number,
				checked = checked
			)
			i++
			continue
		}
		// 列表项的缩进续行：并回上一个列表项，避免续行被当成独立段落或丢失。
		if (blocks.lastOrNull() is ReleaseNoteBlock.ListItem &&
			line.isNotEmpty() &&
			line.first().isWhitespace() &&
			!isBlockStart(lines, i)
		) {
			val previous = blocks.removeAt(blocks.lastIndex) as ReleaseNoteBlock.ListItem
			blocks += previous.copy(text = previous.text + "\n" + trimmed)
			i++
			continue
		}
		if (trimmed.startsWith(">")) {
			val quoteLines = ArrayList<String>()
			while (i < lines.size) {
				val t = lines[i].trim()
				if (!t.startsWith(">")) break
				quoteLines += t.removePrefix(">").trimStart()
				i++
			}
			val quote = quoteLines.joinToString("\n").trim()
			if (quote.isNotEmpty()) blocks += ReleaseNoteBlock.Quote(quote)
			continue
		}
		val paragraph = ArrayList<String>()
		paragraph += trimmed
		i++
		while (i < lines.size) {
			val t = lines[i].trim()
			if (t.isEmpty()) break
			if (isBlockStart(lines, i)) break
			paragraph += t
			i++
		}
		blocks += ReleaseNoteBlock.Paragraph(paragraph.joinToString(" "))
	}
	return blocks
}

private fun normalizeHeading(title: String): String =
	title.trim().trim(':', '：').lowercase().replace(Regex("\\s+"), " ")

private fun isDefaultReleaseHeading(title: String, normalized: String): Boolean {
	if (normalized in DefaultReleaseHeadings) return true
	if (ReleaseTitleRegex.matches(normalized)) return true
	if (normalized.contains("qm updater") &&
		(normalized.contains("发行说明") || normalized.contains("發行說明") ||
			normalized.contains("更新日志") || normalized.contains("更新日誌") ||
			normalized.contains("release notes"))
	) {
		return true
	}
	return false
}

private fun isInstallGuideHeading(normalized: String): Boolean =
	normalized.contains("设备安装指导") ||
		normalized.contains("設備安裝指導") ||
		normalized.contains("安装指导") ||
		normalized.contains("安裝指導") ||
		normalized.contains("installation guide") ||
		normalized.contains("install guide")

private fun isBuildVerificationHeading(normalized: String): Boolean =
	normalized == "构建与验证" || normalized == "構建與驗證" ||
		normalized == "build & verification" || normalized == "build and verification" ||
		normalized == "build verification"

private fun isNewContributorsHeading(normalized: String): Boolean =
	normalized == "new contributors" || normalized == "新贡献者" || normalized == "新貢獻者"

private fun isDefaultAutoLine(trimmed: String): Boolean {
	if (trimmed.isEmpty()) return false
	if (FullChangelogRegex.containsMatchIn(trimmed)) return true
	if (trimmed.startsWith("> 自动测试版") || trimmed.startsWith("自动测试版：")) return true
	return false
}

private fun isBlockStart(lines: List<String>, index: Int): Boolean {
	val line = lines[index]
	val trimmed = line.trim()
	if (trimmed.isEmpty()) return true
	if (FenceRegex.containsMatchIn(trimmed)) return true
	if (HeadingRegex.matches(trimmed)) return true
	if (DividerRegex.matches(trimmed)) return true
	if (trimmed.startsWith(">")) return true
	if (ListItemRegex.matches(line.replace("\t", "    "))) return true
	if (trimmed.contains('|') && index + 1 < lines.size && isTableSeparator(lines[index + 1].trim())) return true
	return false
}

private fun isTableSeparator(line: String): Boolean {
	if (!line.contains('|') && !line.contains('-')) return false
	val cells = parseTableCells(line)
	if (cells.isEmpty()) return false
	if (!line.contains('|') && cells.size <= 1) return false
	return cells.all { cell ->
		val trimmed = cell.trim()
		val dashes = trimmed.trim(':')
		dashes.length >= 2 && dashes.all { it == '-' }
	}
}

private fun parseTableCells(line: String): List<String> {
	var s = line.trim()
	if (s.startsWith("|")) s = s.substring(1)
	if (s.endsWith("|")) s = s.dropLast(1)
	val cells = ArrayList<String>()
	val current = StringBuilder()
	var escaped = false
	for (ch in s) {
		if (escaped) {
			current.append(ch)
			escaped = false
			continue
		}
		when (ch) {
			'\\' -> {
				current.append(ch)
				escaped = true
			}
			'|' -> {
				cells += current.toString().trim().replace("\\|", "|")
				current.clear()
			}
			else -> current.append(ch)
		}
	}
	cells += current.toString().trim().replace("\\|", "|")
	return cells
}

/**
 * 更新说明（Markdown）展示区。
 *
 * 特化渲染：标题、段落、嵌套列表、编号/任务列表、引用、代码块、表格都以完整换行方式
 * 排版，长内容默认折叠一部分并提供「展开全部」；表格转成逐行文本，窄弹窗内不会被裁切。
 * 纯文本更新说明同样适用。
 */
@Composable
fun ReleaseNotesSection(
	notes: String,
	modifier: Modifier = Modifier,
	title: String? = null,
	maxCollapsedBlocks: Int = DEFAULT_COLLAPSED_BLOCKS
) {
	val blocks = remember(notes) { parseReleaseNotes(notes) }
	if (blocks.isEmpty()) return
	val colors = frontendColors()
	var expanded by remember(notes) { mutableStateOf(false) }
	val canCollapse = blocks.size > maxCollapsedBlocks
	val visibleBlocks = if (!canCollapse || expanded) blocks else blocks.take(maxCollapsedBlocks)
	Column(modifier = modifier.fillMaxWidth().padding(top = 2.dp)) {
		UiText(
			text = title ?: stringResource(R.string.signature_release_notes),
			style = UiTextStyle.Tiny,
			color = colors.secondaryText
		)
		Column(
			modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
			verticalArrangement = Arrangement.spacedBy(5.dp)
		) {
			visibleBlocks.forEach { block -> ReleaseNoteBlockView(block = block, colors = colors) }
		}
		if (canCollapse) {
			UiTextButton(
				text = stringResource(
					if (expanded) R.string.release_notes_collapse else R.string.release_notes_expand
				),
				onClick = { expanded = !expanded },
				modifier = Modifier.padding(top = 4.dp)
			)
		}
	}
}

@Composable
private fun ReleaseNoteBlockView(block: ReleaseNoteBlock, colors: FrontendColors) {
	val bodyStyle = uiTextStyle(UiTextStyle.Sub)
	val captionStyle = uiTextStyle(UiTextStyle.Caption)
	val tinyStyle = uiTextStyle(UiTextStyle.Tiny)
	val headingStyle = bodyStyle.copy(fontWeight = FontWeight.SemiBold)
	val subHeadingStyle = captionStyle.copy(fontWeight = FontWeight.SemiBold)
	when (block) {
		is ReleaseNoteBlock.Heading -> {
			val style = if (block.level <= 2) headingStyle else subHeadingStyle
			Text(
				text = inlineMarkdown(block.text, colors),
				style = style,
				color = colors.onSurface,
				modifier = Modifier.fillMaxWidth().padding(top = if (block.level <= 2) 3.dp else 1.dp)
			)
		}

		is ReleaseNoteBlock.Paragraph -> Text(
			text = inlineMarkdown(block.text, colors),
			style = bodyStyle,
			color = colors.onSurface,
			modifier = Modifier.fillMaxWidth()
		)

		is ReleaseNoteBlock.ListItem -> {
			val marker = when {
				block.number != null -> block.number
				block.checked != null -> if (block.checked) "☑" else "☐"
				block.depth == 0 -> "•"
				block.depth == 1 -> "◦"
				else -> "▪"
			}
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(start = (block.depth * 14).dp),
				verticalAlignment = Alignment.Top
			) {
				Text(
					text = marker,
					style = bodyStyle,
					color = colors.secondaryText,
					maxLines = 1,
					modifier = Modifier.widthIn(min = 15.dp).padding(end = 5.dp)
				)
				Text(
					text = inlineMarkdown(block.text, colors),
					style = bodyStyle,
					color = colors.onSurface,
					modifier = Modifier.weight(1f)
				)
			}
		}

		is ReleaseNoteBlock.Quote -> Row(
			modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
			horizontalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Box(
				modifier = Modifier
					.width(2.dp)
					.fillMaxHeight()
					.background(colors.divider, RoundedCornerShape(1.dp))
			)
			Text(
				text = inlineMarkdown(block.text, colors),
				style = bodyStyle.copy(fontStyle = FontStyle.Italic),
				color = colors.secondaryText,
				modifier = Modifier.weight(1f)
			)
		}

		is ReleaseNoteBlock.Code -> Text(
			text = block.text,
			style = tinyStyle.copy(fontFamily = FontFamily.Monospace),
			color = colors.onSurface,
			modifier = Modifier
				.fillMaxWidth()
				.clip(RoundedCornerShape(8.dp))
				.background(colors.cardContainer.copy(alpha = 0.62f))
				.padding(8.dp)
		)

		is ReleaseNoteBlock.Table -> Column(
			modifier = Modifier
				.fillMaxWidth()
				.clip(RoundedCornerShape(8.dp))
				.background(colors.cardContainer.copy(alpha = 0.62f))
				.padding(8.dp),
			verticalArrangement = Arrangement.spacedBy(3.dp)
		) {
			if (block.header.any { it.isNotBlank() }) {
				Text(
					text = inlineMarkdown(block.header.joinToString(" · ") { it.replace("\\|", "|") }, colors),
					style = captionStyle.copy(fontWeight = FontWeight.SemiBold),
					color = colors.secondaryText,
					modifier = Modifier.fillMaxWidth()
				)
			}
			block.rows.forEach { row ->
				val rowText = buildAnnotatedString {
					row.forEachIndexed { index, cell ->
						if (index > 0) append("  ·  ")
						appendInline(this, cell.replace("\\|", "|"), colors, bold = index == 0)
					}
				}
				Text(
					text = rowText,
					style = captionStyle,
					color = colors.onSurface,
					modifier = Modifier.fillMaxWidth()
				)
			}
		}

		ReleaseNoteBlock.Divider -> HorizontalDivider(color = colors.divider)
	}
}

private fun inlineMarkdown(text: String, colors: FrontendColors): AnnotatedString =
	buildAnnotatedString { appendInline(this, text, colors) }

private fun appendInline(
	builder: AnnotatedString.Builder,
	text: String,
	colors: FrontendColors,
	bold: Boolean = false,
	italic: Boolean = false,
	strike: Boolean = false,
	code: Boolean = false
) {
	if (text.isEmpty()) return
	var cursor = 0
	for (match in InlineRegex.findAll(text)) {
		if (match.range.first > cursor) {
			appendStyled(builder, text.substring(cursor, match.range.first), colors, bold, italic, strike, code)
		}
		when {
			match.groups[1] != null -> {
				val label = match.groupValues[1]
				val url = match.groupValues[2]
				appendLink(builder, url, colors) {
					appendInline(this, label, colors, bold, italic, strike, code)
				}
			}

			match.groups[3] != null -> {
				builder.withStyle(
					SpanStyle(
						fontFamily = FontFamily.Monospace,
						background = colors.cardContainer
					)
				) {
					append(match.groupValues[3])
				}
			}

			match.groups[4] != null || match.groups[7] != null -> {
				val inner = match.groupValues[4].ifEmpty { match.groupValues[7] }
				appendInline(builder, inner, colors, bold = true, italic = italic, strike = strike, code = code)
			}

			match.groups[5] != null -> {
				appendInline(builder, match.groupValues[5], colors, bold, italic, strike = true, code = code)
			}

			match.groups[6] != null || match.groups[8] != null -> {
				val inner = match.groupValues[6].ifEmpty { match.groupValues[8] }
				appendInline(builder, inner, colors, bold = bold, italic = true, strike = strike, code = code)
			}

			match.groups[9] != null || match.groups[10] != null -> {
				val rawUrl = match.groupValues[9].ifEmpty { match.groupValues[10] }
				val url = rawUrl.trimEnd('.', ',', ';', ':', '!', '?', '。', '，', '；', '：', '！', '？')
				if (url.isEmpty()) {
					appendStyled(builder, rawUrl, colors, bold, italic, strike, code)
				} else {
					appendLink(builder, url, colors) { append(url) }
					val trailing = rawUrl.removePrefix(url)
					if (trailing.isNotEmpty()) builder.append(trailing)
				}
			}

			else -> appendStyled(builder, match.value, colors, bold, italic, strike, code)
		}
		cursor = match.range.last + 1
	}
	if (cursor < text.length) {
		appendStyled(builder, text.substring(cursor), colors, bold, italic, strike, code)
	}
}

private fun appendStyled(
	builder: AnnotatedString.Builder,
	text: String,
	colors: FrontendColors,
	bold: Boolean,
	italic: Boolean,
	strike: Boolean,
	code: Boolean
) {
	if (text.isEmpty()) return
	builder.withStyle(
		SpanStyle(
			fontWeight = if (bold) FontWeight.SemiBold else null,
			fontStyle = if (italic) FontStyle.Italic else null,
			textDecoration = if (strike) TextDecoration.LineThrough else null,
			fontFamily = if (code) FontFamily.Monospace else null,
			background = if (code) colors.cardContainer else Color.Unspecified
		)
	) {
		append(text)
	}
}

private fun appendLink(
	builder: AnnotatedString.Builder,
	url: String,
	colors: FrontendColors,
	content: AnnotatedString.Builder.() -> Unit
) {
	val linkStyle = SpanStyle(
		color = colors.primary,
		fontWeight = FontWeight.SemiBold,
		textDecoration = TextDecoration.Underline
	)
	builder.withLink(
		LinkAnnotation.Url(
			url = url,
			styles = TextLinkStyles(style = linkStyle)
		)
	) {
		content()
	}
}