package com.qm.updater.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesParserTest {

	@Test
	fun `filters default release title build section and install guide`() {
		val raw = """
			## What's Changed

			## QM Updater v2.5.7 发行说明

			> 本版本完善搜索与下载体验。

			### 界面与交互
			- **双风格下拉刷新**：新增 QmPullRefresh。
			- **设置标题通俗化**：调整标题。

			### 构建与验证
			- 版本号统一升级至 **2.5.7**。
			- Android 单元测试全部通过。

			## 设备安装指导

			| 设备架构 | 直接下载 | 说明 |
			| --- | --- | --- |
			| arm64-v8a | [qm-updater-2.5.7-arm64-v8a.apk](https://example.com/a.apk) | 推荐 |

			**Full Changelog**: https://example.com/compare/v2.5.6...v2.5.7
		""".trimIndent()

		val cleaned = cleanReleaseNotes(raw)
		assertFalse(cleaned.contains("What's Changed"))
		assertFalse(cleaned.contains("QM Updater v2.5.7 发行说明"))
		assertFalse(cleaned.contains("构建与验证"))
		assertFalse(cleaned.contains("版本号统一升级"))
		assertFalse(cleaned.contains("设备安装指导"))
		assertFalse(cleaned.contains("qm-updater-2.5.7-arm64-v8a.apk"))
		assertFalse(cleaned.contains("Full Changelog"))
		assertTrue(cleaned.contains("本版本完善搜索与下载体验"))
		assertTrue(cleaned.contains("界面与交互"))
		assertTrue(cleaned.contains("双风格下拉刷新"))

		val blocks = parseReleaseNotes(raw)
		assertTrue(blocks.any { it is ReleaseNoteBlock.Quote })
		assertTrue(blocks.filterIsInstance<ReleaseNoteBlock.ListItem>().size == 2)
		assertEquals(
			"界面与交互",
			(blocks.first { it is ReleaseNoteBlock.Heading } as ReleaseNoteBlock.Heading).text
		)
	}

	@Test
	fun `renders nested list items with continuation and task markers`() {
		val raw = """
			- 父级条目
			  - 子级条目 **重点**
			    子级续行说明
			  - 另一个子项
			1. 第一项
			2. 第二项
			- [x] 已完成任务
			- [ ] 未完成任务
		""".trimIndent()

		val items = parseReleaseNotes(raw).filterIsInstance<ReleaseNoteBlock.ListItem>()
		assertEquals(7, items.size)
		assertEquals(0, items[0].depth)
		assertEquals(1, items[1].depth)
		assertEquals("子级条目 **重点**\n子级续行说明", items[1].text)
		assertEquals("1.", items[3].number)
		assertEquals("2.", items[4].number)
		assertEquals(true, items[5].checked)
		assertEquals(false, items[6].checked)
	}

	@Test
	fun `parses tables without losing any row and filters boilerplate-only notes`() {
		val raw = """
			| 项目 | 状态 |
			| --- | --- |
			| 列表渲染 | 完成 |
			| 弹窗高度 | 修复 |
		""".trimIndent()
		val table = parseReleaseNotes(raw).filterIsInstance<ReleaseNoteBlock.Table>().single()
		assertEquals(listOf("项目", "状态"), table.header)
		assertEquals(2, table.rows.size)
		assertEquals(listOf("弹窗高度", "修复"), table.rows[1])

		val boilerplate = """
			## What's Changed

			## QM Updater v2.5.7 发行说明

			### 构建与验证
			- 版本号统一升级至 2.5.7。

			## 设备安装指导
			| 文件 | 下载 |
			| --- | --- |
		""".trimIndent()
		assertFalse(hasDisplayableReleaseNotes(boilerplate))
	}
}