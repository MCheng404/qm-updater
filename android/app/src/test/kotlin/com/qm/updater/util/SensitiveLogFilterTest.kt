package com.qm.updater.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveLogFilterTest {

    @Test
    fun `redacts github tokens in multiple formats`() {
        val raw = "using ghp_abcdefghijklmnopqrstuvwxyz1234567890 and github_pat_11ABCDEFG_abcdefghijklmnopqrstuvwxyz"
        val out = SensitiveLogFilter.redact(raw)
        assertFalse(out.contains("ghp_abcdefghijklmnopqrstuvwxyz1234567890"))
        assertFalse(out.contains("github_pat_11ABCDEFG_abcdefghijklmnopqrstuvwxyz"))
        assertTrue(out.contains("[REDACTED_GITHUB_TOKEN]"))
    }

    @Test
    fun `redacts authorization headers and bearer values`() {
        val raw = "Authorization: Bearer abcdef1234567890\nProxy-Authorization=Basic dXNlcjpwYXNz\nretry with Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig"
        val out = SensitiveLogFilter.redact(raw)
        assertFalse(out.contains("abcdef1234567890"))
        assertFalse(out.contains("dXNlcjpwYXNz"))
        assertFalse(out.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(out.contains("Authorization: [REDACTED]"))
        assertTrue(out.contains("Proxy-Authorization=[REDACTED]"))
    }

    @Test
    fun `redacts cookie headers and common auth keys`() {
        val raw = "Cookie: BDUSS=abc123def456; STOKEN=xyz789\ncf_clearance=clearance-value; BDUSS=abc123def456\nmcpToken: my-mcp-token-123"
        val out = SensitiveLogFilter.redact(raw)
        assertFalse(out.contains("abc123def456"))
        assertFalse(out.contains("xyz789"))
        assertFalse(out.contains("clearance-value"))
        assertFalse(out.contains("my-mcp-token-123"))
        assertTrue(out.contains("Cookie: [REDACTED]"))
        assertTrue(out.contains("cf_clearance=[REDACTED]"))
        assertTrue(out.contains("mcpToken: [REDACTED]"))
    }

    @Test
    fun `redacts sensitive url query parameters without losing url structure`() {
        val raw = "resolved https://cdn.example.com/app.apk?id=42&key=secretKey123&token=tok456&sign=sig789"
        val out = SensitiveLogFilter.redact(raw)
        assertFalse(out.contains("secretKey123"))
        assertFalse(out.contains("tok456"))
        assertFalse(out.contains("sig789"))
        assertTrue(out.contains("https://cdn.example.com/app.apk?id=42&key=[REDACTED]"))
        assertTrue(out.contains("&token=[REDACTED]"))
        assertTrue(out.contains("&sign=[REDACTED]"))
    }

    @Test
    fun `redacts json secret fields`() {
        val raw = """{"githubToken":"ghp_hidden_value_123456","password":"p@ssword","ok":"kept"}"""
        val out = SensitiveLogFilter.redact(raw)
        assertFalse(out.contains("ghp_hidden_value_123456"))
        assertFalse(out.contains("p@ssword"))
        assertTrue(out.contains("\"githubToken\":\"[REDACTED]\""))
        assertTrue(out.contains("\"password\":\"[REDACTED]\""))
        assertTrue(out.contains("\"ok\":\"kept\""))
    }

    @Test
    fun `replaces configured secret values verbatim`() {
        val raw = "cookie blob SESSDATA=very-secret-cookie-value was used; short abc kept"
        val out = SensitiveLogFilter.redact(raw, extraSecrets = listOf("very-secret-cookie-value", "abc"))
        assertFalse(out.contains("very-secret-cookie-value"))
        assertTrue(out, out.contains("cookie blob SESSDATA=[REDACTED] was used"))
        // 过短的值不当作凭据整串替换，避免误伤普通文本。
        assertEquals("short abc kept", out.substringAfter("was used; "))
    }

    @Test
    fun `keeps ordinary log text intact`() {
        val raw = "2026-12-19 10:00:00.000 [ApkMirror] 版本 1.2.3 下载成功 · 剩余 42 次"
        assertEquals(raw, SensitiveLogFilter.redact(raw))
    }
}