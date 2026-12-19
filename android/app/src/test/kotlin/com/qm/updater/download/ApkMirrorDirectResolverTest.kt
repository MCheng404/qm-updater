package com.qm.updater.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkMirrorDirectResolverTest {

    @Test
    fun `detects cloudflare challenge by header or body`() {
        assertTrue(
            ApkMirrorDirectResolver.looksLikeChallenge(
                statusCode = 403,
                cfMitigated = "challenge",
                body = "<html><head><title>Just a moment...</title></head></html>"
            )
        )
        assertTrue(
            ApkMirrorDirectResolver.looksLikeChallenge(
                statusCode = 503,
                cfMitigated = null,
                body = "<script src=\"/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1\"></script>"
            )
        )
        assertTrue(
            ApkMirrorDirectResolver.looksLikeChallenge(
                statusCode = 200,
                cfMitigated = null,
                body = "<title>Just a moment...</title><div id=\"cf-chl\"></div>"
            )
        )
        assertFalse(
            ApkMirrorDirectResolver.looksLikeChallenge(
                statusCode = 200,
                cfMitigated = null,
                body = "<html><body><a href=\"/apk/app/download/?key=abc\">Download APK</a></body></html>"
            )
        )
        assertFalse(
            ApkMirrorDirectResolver.looksLikeChallenge(
                statusCode = 404,
                cfMitigated = null,
                body = "<title>Page not found</title>"
            )
        )
    }

    @Test
    fun `extracts direct file link before intermediate download page`() {
        val html = """
            <html><body>
              <a href="/apk/foo/bar/download/?key=abc123">Download APK</a>
              <a href="https://www.apkmirror.com/wp-content/themes/APKMirror/download.php?id=99&key=xyz">Download</a>
            </body></html>
        """.trimIndent()
        val base = "https://www.apkmirror.com/apk/foo/bar/android-apk-download/"
        assertEquals(
            "https://www.apkmirror.com/wp-content/themes/APKMirror/download.php?id=99&key=xyz",
            ApkMirrorDirectResolver.extractNextUrl(html, base)
        )
    }

    @Test
    fun `falls back to key intermediate page`() {
        val html = """
            <html><body>
              <a href="/apk/foo/bar/download/?key=abc123">Download APK</a>
              <a href="https://other.example.com/apk/evil/download/?key=nope">External</a>
            </body></html>
        """.trimIndent()
        val base = "https://www.apkmirror.com/apk/foo/bar/android-apk-download/"
        assertEquals(
            "https://www.apkmirror.com/apk/foo/bar/download/?key=abc123",
            ApkMirrorDirectResolver.extractNextUrl(html, base)
        )
    }

    @Test
    fun `returns null when page has no download link`() {
        val html = "<html><body><a href=\"https://www.apkmirror.com/\">Home</a></body></html>"
        assertNull(
            ApkMirrorDirectResolver.extractNextUrl(
                html,
                "https://www.apkmirror.com/apk/foo/bar/android-apk-download/"
            )
        )
        assertNull(ApkMirrorDirectResolver.extractNextUrl("", "https://www.apkmirror.com/apk/foo/bar/"))
    }

    @Test
    fun `variant page downloadButton wins over decoy direct file links`() {
        val html = """
            <html><body>
              <header>
                <a href="/wp-content/uploads/apkmirror-installer.apk">Get APKMirror Installer</a>
                <a href="/wp-content/themes/APKMirror/download.php?id=1&key=wrong">Sponsored download</a>
              </header>
              <main>
                <a class="accent_bg btn btn-flat downloadButton"
                   href="/apk/wechat/wechat/wechat-8-0-81-release/wechat-8-0-81-android-apk-download/download/?key=right">
                  Download APK 282.87 MB
                </a>
              </main>
              <aside>
                <a href="/apk/wechat/wechat/other-release/other-android-apk-download/download/?key=other">Other version</a>
              </aside>
            </body></html>
        """.trimIndent()
        val base = "https://www.apkmirror.com/apk/wechat/wechat/wechat-8-0-81-release/wechat-8-0-81-android-apk-download/"
        assertEquals(
            "https://www.apkmirror.com/apk/wechat/wechat/wechat-8-0-81-release/wechat-8-0-81-android-apk-download/download/?key=right",
            ApkMirrorDirectResolver.extractNextUrl(html, base)
        )
    }

    @Test
    fun `confirmation page download-link wins over other direct links`() {
        val html = """
            <html><body>
              <div class="sidebar">
                <a href="/wp-content/themes/APKMirror/download.php?id=111&key=decoy">Recommended app</a>
              </div>
              <div class="card-with-tabs">
                <a id="download-link" rel="nofollow"
                   href="/wp-content/themes/APKMirror/download.php?id=222&amp;key=real">here</a>
                <a href="https://play.google.com/store/apps/details?id=com.apkmirror.helper.prod">Google Play</a>
                <a href="/apk/apkmirror/apkmirror-installer-official/">APKMirror</a>
              </div>
            </body></html>
        """.trimIndent()
        val base = "https://www.apkmirror.com/apk/google-inc/youtube/youtube-21-51-367-release/youtube-21-51-367-2-android-apk-download/download/?key=abc"
        assertEquals(
            "https://www.apkmirror.com/wp-content/themes/APKMirror/download.php?id=222&key=real",
            ApkMirrorDirectResolver.extractNextUrl(html, base)
        )
    }

    @Test
    fun `prefers plain apk button when page has both apk and bundle buttons`() {
        val html = """
            <html><body>
              <a class="downloadButton" href="/apk/app/release/download/?key=bundle">Download APK Bundle Base APK and 27 splits</a>
              <a class="downloadButton" href="/apk/app/release/download/?key=apk&forcebaseapk=true">Download APK 203.86 MB</a>
            </body></html>
        """.trimIndent()
        val base = "https://www.apkmirror.com/apk/google-inc/app/app-release/app-android-apk-download/"
        assertEquals(
            "https://www.apkmirror.com/apk/app/release/download/?key=apk&forcebaseapk=true",
            ApkMirrorDirectResolver.extractNextUrl(html, base)
        )
    }

    @Test
    fun `prefers bundle button when target link expects apkm bundle`() {
        val html = """
            <html><body>
              <a class="downloadButton" href="/apk/app/release/download/?key=bundle">Download APK Bundle Base APK and 27 splits</a>
              <a class="downloadButton" href="/apk/app/release/download/?key=apk&forcebaseapk=true">Download APK 203.86 MB</a>
            </body></html>
        """.trimIndent()
        val base = "https://www.apkmirror.com/apk/google-inc/app/app-release/app-android-apk-download/"
        assertEquals(
            "https://www.apkmirror.com/apk/app/release/download/?key=bundle",
            ApkMirrorDirectResolver.extractNextUrl(html, base, preferBundle = true)
        )
    }

    @Test
    fun `confirmation page download-link wins over sidebar download button`() {
        val html = """
            <html><body>
              <div class="sidebar">
                <a class="downloadButton" href="/apk/apkmirror/apkmirror-installer-official/">Download APKMirror Installer</a>
                <a href="/wp-content/themes/APKMirror/download.php?id=111&key=decoy">Recommended app</a>
              </div>
              <div class="card-with-tabs">
                <a id="download-link" rel="nofollow"
                   href="/wp-content/themes/APKMirror/download.php?id=333&amp;key=bundle">here</a>
              </div>
            </body></html>
        """.trimIndent()
        val base = "https://www.apkmirror.com/apk/google-inc/youtube/youtube-21-51-367-release/youtube-21-51-367-2-android-apk-download/download/?key=abc"
        assertEquals(
            "https://www.apkmirror.com/wp-content/themes/APKMirror/download.php?id=333&key=bundle",
            ApkMirrorDirectResolver.extractNextUrl(html, base, preferBundle = true)
        )
    }

    @Test
    fun `recognizes apkm xapk apks as direct file urls`() {
        assertTrue(ApkMirrorDirectResolver.isDirectFileUrl("https://www.apkmirror.com/wp-content/uploads/app.apkm"))
        assertTrue(ApkMirrorDirectResolver.isDirectFileUrl("https://download.apkmirror.com/foo/bar.apks"))
        assertTrue(ApkMirrorDirectResolver.isDirectFileUrl("https://www.apkmirror.com/files/app.xapk"))
        assertTrue(
            ApkMirrorDirectResolver.isDownloadPage(
                "https://www.apkmirror.com/apk/app/app-release/app-android-apk-download/download/?key=abc"
            )
        )
        assertFalse(
            ApkMirrorDirectResolver.isDownloadPage(
                "https://www.apkmirror.com/apk/app/app-release/app-1.0.apkm"
            )
        )
        assertFalse(
            ApkMirrorDirectResolver.isDownloadPage(
                "https://download.apkmirror.com/apk/app-release/app-1.0.apkm"
            )
        )
    }

    @Test
    fun `handles form action and distinguishes download pages from direct files`() {
        val html = """
            <html><body>
              <form action="/wp-content/themes/APKMirror/download.php?id=7&key=k"></form>
            </body></html>
        """.trimIndent()
        assertEquals(
            "https://www.apkmirror.com/wp-content/themes/APKMirror/download.php?id=7&key=k",
            ApkMirrorDirectResolver.extractNextUrl(
                html,
                "https://www.apkmirror.com/apk/foo/bar/download/?key=abc"
            )
        )
        assertTrue(
            ApkMirrorDirectResolver.isDownloadPage(
                "https://www.apkmirror.com/apk/telegram-fz-llc/telegram/telegram-13-4-5-3-android-apk-download/"
            )
        )
        assertFalse(
            ApkMirrorDirectResolver.isDownloadPage(
                "https://www.apkmirror.com/wp-content/themes/APKMirror/download.php?id=99&key=xyz"
            )
        )
        assertFalse(
            ApkMirrorDirectResolver.isDownloadPage(
                "https://github.com/foo/bar/releases/download/v1/app.apk"
            )
        )
        assertTrue(
            ApkMirrorDirectResolver.isDirectFileUrl(
                "https://www.apkmirror.com/wp-content/themes/APKMirror/download.php?id=99&key=xyz"
            )
        )
        assertTrue(
            ApkMirrorDirectResolver.isDirectFileUrl("https://download.apkmirror.com/foo/bar.apk")
        )
    }
}