package com.qm.updater.download.cloud

import com.qm.updater.data.extension.BuiltinExtensions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudDriveParsingTest {

	@Test
	fun extractsCloudLinksFromGndownArticle() {
		val html = """
			<html><body>
			<p>夸克云：<a href="/target/aHR0cHM6Ly9wYW4ucXVhcmsuY24vcy9mMGY3MzYzYmI2NTc=">https://pan.quark.cn/s/f0f7363bb657</a></p>
			<p>蓝奏云：<a href="/target/aHR0cHM6Ly9nbmRvd24ubGFuem91ZS5jb20vYjAwZWcxN2VsYQ==">https://gndown.lanzoue.com/b00eg17ela</a></p>
			</body></html>
		""".trimIndent()
		val links = CloudArticleParser.candidates(html, "https://www.gndown.com/15245.html")
		assertTrue(links.contains("https://pan.quark.cn/s/f0f7363bb657"))
		assertTrue(links.contains("https://gndown.lanzoue.com/b00eg17ela"))
	}

	@Test
	fun extractsCloudLinksFromOsssrArticle() {
		val html = """
			<html><body>
			<p><a href="https://www.osssr.com/link?url=aHR0cHM6Ly9wYW4ucXVhcmsuY24vcy81YjY3Y2RjODYwYTM&amp;sig=abc">https://pan.quark.cn/s/5b67cdc860a3</a></p>
			<p><a href="https://www.osssr.com/link?url=aHR0cHM6Ly9vc3Nzci5sYW56b3VtLmNvbS9iMDF4cGJkMWE=&amp;sig=def">https://osssr.lanzoum.com/b01xpbd1a</a></p>
			</body></html>
		""".trimIndent()
		val links = CloudArticleParser.candidates(html, "https://www.osssr.com/16329.html")
		assertTrue(links.contains("https://pan.quark.cn/s/5b67cdc860a3"))
		assertTrue(links.contains("https://osssr.lanzoum.com/b01xpbd1a"))
	}

	@Test
	fun recognisesAllSupportedCloudProviders() {
		assertEquals(
			CloudProvider.LANZOU,
			CloudArticleParser.providerFor("https://gndown.lanzoue.com/b00eg17ela")
		)
		assertEquals(
			CloudProvider.CTFILE,
			CloudArticleParser.providerFor("https://url33.ctfile.com/d/2655733-154728571-0c9633?p=2023")
		)
		assertEquals(
			CloudProvider.QUARK,
			CloudArticleParser.providerFor("https://pan.quark.cn/s/f0f7363bb657")
		)
		assertEquals(
			CloudProvider.PAN123,
			CloudArticleParser.providerFor("https://www.123912.com/s/wszYTd-zOw6d")
		)
		assertEquals(
			CloudProvider.BAIDU,
			CloudArticleParser.providerFor("https://pan.baidu.com/s/1YN7JjM1U8wbupcH-LQqv2w?pwd=1rv3")
		)
		assertEquals(null, CloudArticleParser.providerFor("https://example.com/file.apk"))
	}

	@Test
	fun parsesLanzouNewIframePage() {
		val html = """
			<script>
			var wp_sign = 'AWdaZAk4Dj9RWAc4';
			var ajaxdata = 'mRij';
			var down_3 = '&toolsdown';
			var kdns = 1;
			$.ajax({ type: 'post', url : '/ajaxfiles.php?file=319802676' });
			data : { 'sign': wp_sign, 'ajaxdata': ajaxdata }
			</script>
		""".trimIndent()
		assertEquals("/ajaxfiles.php?file=319802676", LanzouHtml.postPath(html))
		assertEquals("AWdaZAk4Dj9RWAc4", LanzouHtml.variable(html, "wp_sign"))
		assertEquals("mRij", LanzouHtml.variable(html, "ajaxdata"))
		assertEquals("&toolsdown", LanzouHtml.variable(html, "down_3"))
		assertEquals("AWdaZAk4Dj9RWAc4", LanzouHtml.property(html, "sign"))
	}

	@Test
	fun parsesLanzouFolderPage() {
		val html = """
			<script>
			var ibjlth = '1797609183';
			var _hhxva = '1897298d5ad08f';
			$.ajax({ url : '/filemoreajax.php?file=12432690' });
			data : { 'lx':2, 'fid':12432690, 'uid':'3182351', 'puid':'UGNXMQ', 'pg':1,
				'rep':'0', 't':ibjlth, 'k':_hhxva, 'up':1, 'vip':'0', 'webfoldersign':'' }
			</script>
		""".trimIndent()
		assertEquals("/filemoreajax.php?file=12432690", LanzouHtml.postPath(html))
		assertEquals("2", LanzouHtml.property(html, "lx"))
		assertEquals("12432690", LanzouHtml.property(html, "fid"))
		assertEquals("3182351", LanzouHtml.property(html, "uid"))
		assertEquals("1797609183", LanzouHtml.property(html, "t"))
		assertEquals("1897298d5ad08f", LanzouHtml.property(html, "k"))
	}

	@Test
	fun builtinExtensionsAreDisabledByDefault() {
		assertEquals(2, BuiltinExtensions.all.size)
		assertTrue(BuiltinExtensions.all.all { !it.enabled && it.builtin })
		assertEquals(setOf(BuiltinExtensions.GNDOWN_ID, BuiltinExtensions.OSSSR_ID), BuiltinExtensions.all.map { it.id }.toSet())
		assertFalse(BuiltinExtensions.all.any { it.manifest.catalog == null || it.manifest.search == null })
		assertNotNull(BuiltinExtensions.all.first().manifest.fields.packageName)
	}

	@Test
	fun decodesBase64WithUrlSafePadding() {
		val decoded = CloudArticleParser.decodeBase64("aHR0cHM6Ly9wYW4ucXVhcmsuY24vcy81YjY3Y2RjODYwYTM")
		assertEquals("https://pan.quark.cn/s/5b67cdc860a3", decoded)
	}
}