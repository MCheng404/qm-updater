package com.qm.updater.data.references

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceCatalogTest {

	@Test
	fun `catalog entries are unique and sections cover all references`() {
		val all = ReferenceCatalog.all

		assertEquals(all.size, all.map { it.id }.toSet().size)
		assertEquals(all.size, ReferenceCatalog.total)
		assertEquals(all.size, ReferenceCatalog.sections.sumOf { it.references.size })
		assertTrue(all.all { it.url.startsWith("https://") })
		assertTrue(all.all { it.name.isNotBlank() || it.nameRes != 0 })
	}

	@Test
	fun `repositories are deduplicated and upstream lives in references group`() {
		val repositories = ReferenceCatalog.repositories
		assertEquals(repositories.size, repositories.map { it.key }.toSet().size)

		val upstream = ReferenceCatalog.all.single { it.id == "apkupdater" }
		assertEquals(ReferenceGroup.REFERENCES, upstream.group)
		assertEquals("https://github.com/rumboalla/apkupdater", upstream.url)
		assertEquals("github:rumboalla/apkupdater", upstream.repository?.key)

		val versionCompare = ReferenceCatalog.all.single { it.id == "versioncompare" }
		assertEquals("https://github.com/G00fY2/version-compare", versionCompare.url)
		assertNotNull(BUNDLED_REPOSITORY_DESCRIPTIONS[versionCompare.repository?.key])
		// 搜索与文本分组：Jsoup / versioncompare 归位，并加入 pinyin4j 与 java-string-similarity
		assertEquals(ReferenceGroup.TEXT, versionCompare.group)
		val textIds = ReferenceCatalog.sections.single { it.group == ReferenceGroup.TEXT }.references.map { it.id }
		assertTrue(textIds.containsAll(listOf("jsoup", "versioncompare", "pinyin4j", "string-similarity")))
		// 新增 UI 动效/排版库随目录一起展示
		assertTrue(ReferenceCatalog.all.any { it.id == "shimmer" })
		assertTrue(ReferenceCatalog.all.any { it.id == "markdown-renderer" })
		assertEquals(
			"A simple shimmer library for Jetpack Compose.",
			BUNDLED_REPOSITORY_DESCRIPTIONS["github:valentinilk/compose-shimmer"]
		)
		assertEquals(
			"Markdown renderer for Kotlin Multiplatform Projects (Android, iOS, Desktop), using Compose.",
			BUNDLED_REPOSITORY_DESCRIPTIONS["github:mikepenz/multiplatform-markdown-renderer"]
		)
	}

	@Test
	fun `resolved descriptions use fetched repository text verbatim and dedupe repeated repos`() {
		val uiRefs = ReferenceCatalog.sections.single { it.group == ReferenceGroup.UI }.references
		val fetched = mapOf(
			"github:compose-miuix-ui/miuix" to "A UI library for Compose Multiplatform (updated)",
			"github:androidx/androidx" to "Development environment for Android Jetpack extension libraries"
		)

		val resolved = resolveReferenceDescriptions(uiRefs, fetched)

		assertEquals("A UI library for Compose Multiplatform (updated)", resolved["miuix"])
		assertEquals(
			"Development environment for Android Jetpack extension libraries",
			resolved["graphics-shapes"]
		)
		// 同一仓库后续条目不重复显示描述
		assertEquals("", resolved["profileinstaller"])
		assertEquals("", resolved["compose"])
		assertEquals("", resolved["androidx"])
		assertEquals("", resolved["tests"])
	}

	@Test
	fun `missing cache falls back to bundled snapshot and English non-repository copy`() {
		val resolved = resolveReferenceDescriptions(ReferenceCatalog.all, emptyMap())

		assertEquals(
			"APKUpdater is an open source tool that simplifies the process of finding updates for your installed apps.",
			resolved["apkupdater"]
		)
		assertEquals("Android client application", resolved["fdroid"])
		assertEquals(
			"The F-Droid compatible repo at https://apt.izzysoft.de/fdroid/",
			resolved["izzy"]
		)
		assertTrue(resolved["android-sdk"].orEmpty().startsWith("PackageManager"))
		assertTrue(resolved["android-package-manager"].orEmpty().startsWith("Installed apps"))
	}

	@Test
	fun `fetched empty description overrides stale bundled snapshot`() {
		val upstream = ReferenceCatalog.all.filter { it.id == "apkupdater" }
		val resolved = resolveReferenceDescriptions(
			upstream,
			mapOf("github:rumboalla/apkupdater" to "")
		)
		assertEquals("", resolved["apkupdater"])
	}
}