package com.qm.updater.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkMirrorChallengeTest {

	@Test
	fun `sanitize webview user agent removes wv marker`() {
		val raw = "Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/160.0.0.0 Mobile Safari/537.36"
		val clean = ApkMirrorChallengeBroker.sanitizeUserAgent(raw)
		assertFalse(clean.contains("wv"))
		assertTrue(clean.contains("Android 10; K)"))
		assertTrue(clean.contains("Chrome/160.0.0.0"))
		assertEquals(
			"Mozilla/5.0 (Linux; Android 14; Pixel 9) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36",
			ApkMirrorChallengeBroker.sanitizeUserAgent(
				"Mozilla/5.0 (Linux; Android 14; Pixel 9) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
			)
		)
	}

	@Test
	fun `contains clearance detects cf_clearance cookie only`() {
		assertTrue(ApkMirrorChallengeBroker.containsClearance("foo=1; cf_clearance=abc123; bar=2"))
		assertTrue(ApkMirrorChallengeBroker.containsClearance("cf_clearance=abc123"))
		assertFalse(ApkMirrorChallengeBroker.containsClearance(""))
		assertFalse(ApkMirrorChallengeBroker.containsClearance("foo=1; bar=2"))
		assertFalse(ApkMirrorChallengeBroker.containsClearance("xcf_clearance=abc123"))
		assertFalse(ApkMirrorChallengeBroker.containsClearance("cf_clearance="))
	}
}