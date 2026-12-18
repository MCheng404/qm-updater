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