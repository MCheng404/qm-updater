package com.qm.updater.data.references

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepositoryDescriptionParserTest {

	@Test
	fun `strips GitHub appended suffix and keeps repository description as written`() {
		val html = """
			<html><head>
			<meta property="og:description" content="A UI library for Compose Multiplatform. Contribute to compose-miuix-ui/miuix development by creating an account on GitHub." />
			</head></html>
		""".trimIndent()

		assertEquals(
			"A UI library for Compose Multiplatform.",
			parseGitHubHtmlDescription(html, "compose-miuix-ui", "miuix")
		)
	}

	@Test
	fun `reads name description meta and preserves Chinese original text`() {
		val html = """
			<html><head>
			<meta name="description" content="开源多源的应用商店 Contribute to HSSkyBoy/AppMarket development by creating an account on GitHub.">
			</head></html>
		""".trimIndent()

		assertEquals(
			"开源多源的应用商店",
			parseGitHubHtmlDescription(html, "HSSkyBoy", "AppMarket")
		)
	}

	@Test
	fun `returns null for repositories without a description`() {
		val html = """
			<html><head>
			<meta name="description" content="Contribute to example/empty development by creating an account on GitHub.">
			</head></html>
		""".trimIndent()

		assertNull(parseGitHubHtmlDescription(html, "example", "empty"))
		assertNull(parseGitHubHtmlDescription("", "example", "empty"))
	}
}