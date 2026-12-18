package com.qm.updater.data.extension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionRequestValuesTest {

	@Test
	fun `keeps base values untouched when device info is disabled`() {
		val base = mapOf("query" to "com.example.app")
		val result = mergeExtensionRequestValues(
			baseValues = base,
			deviceValues = mapOf("deviceModel" to "Pixel"),
			includeDeviceInfo = false
		)

		assertSame(base, result)
		assertFalse(result.containsKey("deviceModel"))
	}

	@Test
	fun `merges device placeholders while keeping query values authoritative`() {
		val base = mapOf("query" to "com.example.app", "deviceModel" to "query-value")
		val device = mapOf(
			"deviceManufacturer" to "Xiaomi",
			"deviceModel" to "25102RKBEC",
			"device" to "haotian"
		)
		val result = mergeExtensionRequestValues(base, device, includeDeviceInfo = true)

		assertEquals("com.example.app", result["query"])
		assertEquals("query-value", result["deviceModel"])
		assertEquals("Xiaomi", result["deviceManufacturer"])
		assertEquals("haotian", result["device"])
		assertTrue(base.keys.containsAll(result.keys.minus(device.keys)))
		assertEquals(2, base.size)
	}
}