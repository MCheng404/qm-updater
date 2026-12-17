package com.qm.updater.repository

import com.qm.updater.util.net.Mirrors
import com.qm.updater.util.net.NodeRefresher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubAccessTest {

    @Test
    fun builtinDefaultProxyIsApiCapable() {
        Mirrors.resetToBuiltin()
        val proxies = Mirrors.githubProxies
        assertEquals("https://gh-proxy.org/", proxies[1].value)
        assertEquals(
            listOf("https://gh-proxy.org/", "https://gh-proxy.com/"),
            Mirrors.PREFERRED_GITHUB_PREFIXES.take(2)
        )
        assertTrue("https://gh-proxy.org/" in Mirrors.PREFERRED_GITHUB_PREFIXES)
        assertTrue("release-assets.githubusercontent.com" in Mirrors.GITHUB_HOSTS)
    }

    @Test
    fun parsesAtomFeedEntries() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xml:lang="en-US">
              <title>Release notes from qm-updater</title>
              <entry>
                <id>tag:github.com,2008:Repository/1/v2.5.0</id>
                <updated>2026-12-17T10:18:11Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/MCheng404/qm-updater/releases/tag/v2.5.0"/>
                <title>QM Updater v2.5.0</title>
                <content type="html">&lt;h2&gt;What&#39;s Changed&lt;/h2&gt;</content>
                <author><name>github-actions[bot]</name></author>
              </entry>
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/MCheng404/qm-updater/releases/tag/v2.4.2"/>
                <title>QM Updater v2.4.2</title>
                <content type="html">Bug fixes</content>
                <author><name>MCheng404</name></author>
              </entry>
            </feed>
        """.trimIndent()

        val entries = parseAtomEntries(xml)
        assertEquals(2, entries.size)
        assertEquals("v2.5.0", entries[0].tag)
        assertEquals("QM Updater v2.5.0", entries[0].title)
        assertTrue(entries[0].body.contains("What's Changed"))
        assertEquals("v2.4.2", entries[1].tag)
    }

    @Test
    fun parsesExpandedAssetsFragment() {
        val html = """
            <div class="Box Box--condensed">
              <ul>
                <li class="Box-row d-flex flex-column flex-md-row">
                  <div class="col-12 col-md-6">
                    <span><a href="/owner/repo/releases/download/v1.2.0/demo-arm64.apk" rel="nofollow"><span class="text-bold">demo-arm64.apk</span></a></span>
                  </div>
                  <div>
                    <span class="Truncate-text">sha256:abcdef</span>
                    <span>18.4 MB</span>
                    <span>2026-01-01T00:00:00Z</span>
                  </div>
                </li>
                <li class="Box-row">
                  <div><span><a href="/owner/repo/releases/download/v1.2.0/demo-x64.apk"><span class="text-bold">demo-x64.apk</span></a></span></div>
                  <div><span>812 B</span><span>sha256:123456</span></div>
                </li>
              </ul>
            </div>
        """.trimIndent()

        val assets = parseAssetsFragment(html)
        assertEquals(2, assets.size)
        assertEquals(
            "https://github.com/owner/repo/releases/download/v1.2.0/demo-arm64.apk",
            assets[0].browser_download_url
        )
        assertTrue(assets[0].size in 18_000_000L..20_000_000L)
        assertEquals(
            "https://github.com/owner/repo/releases/download/v1.2.0/demo-x64.apk",
            assets[1].browser_download_url
        )
        assertEquals(812L, assets[1].size)
    }

    @Test
    fun parsesHumanAssetSizes() {
        assertEquals(812L, parseAssetSize("812 B"))
        assertEquals(1536L, parseAssetSize("1.5 KB"))
        assertEquals(2222981L, parseAssetSize("2.12 MB"))
        assertEquals(1073741824L, parseAssetSize("1 GB"))
        assertEquals(0L, parseAssetSize("—"))
    }

    @Test
    fun detectsPrereleaseTags() {
        assertFalse(isPrereleaseTag("v2.5.0"))
        assertFalse(isPrereleaseTag("app-v3.2.0"))
        assertFalse(isPrereleaseTag("release-1.0"))
        assertTrue(isPrereleaseTag("v1.0.0-beta.1"))
        assertTrue(isPrereleaseTag("2.0.0-rc1"))
        assertTrue(isPrereleaseTag("nightly-20261217"))
    }

    @Test
    fun validatesAndNormalizesNodePrefixes() {
        val validated = NodeRefresher.validate(
            listOf(
                "https://a.example/",
                "http://b.example/",
                "https://a.example",
                " https://a.example/path ",
                ""
            )
        )
        assertEquals(listOf("https://a.example/", "https://a.example/path/"), validated)
    }
}