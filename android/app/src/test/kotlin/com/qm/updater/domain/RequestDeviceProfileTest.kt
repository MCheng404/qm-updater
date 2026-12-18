package com.qm.updater.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestDeviceProfileTest {

	private val profile = RequestDeviceProfile(
		manufacturer = "Xiaomi",
		model = "25102RKBEC",
		device = "haotian",
		androidVersion = "16",
		sdkInt = 36,
		abi = "arm64-v8a",
		supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
		appVersion = "2.5.3",
		appVersionCode = 20503L,
		packageName = "com.qm.updater",
		userAgent = "QMUpdater/2.5.3",
		locale = "zh-CN",
		timeZone = "Asia/Shanghai"
	)

	@Test
	fun `placeholders expose all documented device fields`() {
		val values = profile.placeholders()

		assertEquals(12, values.size)
		assertEquals("Xiaomi", values["deviceManufacturer"])
		assertEquals("25102RKBEC", values["deviceModel"])
		assertEquals("haotian", values["device"])
		assertEquals("16", values["androidVersion"])
		assertEquals("36", values["sdkInt"])
		assertEquals("arm64-v8a", values["abi"])
		assertEquals("2.5.3", values["appVersion"])
		assertEquals("20503", values["appVersionCode"])
		assertEquals("com.qm.updater", values["appPackage"])
		assertEquals("QMUpdater/2.5.3", values["userAgent"])
		assertEquals("zh-CN", values["locale"])
		assertEquals("Asia/Shanghai", values["timeZone"])
	}

	@Test
	fun `text snapshot includes all values and placeholder list`() {
		val text = profile.asText()

		assertTrue(text.contains("manufacturer=Xiaomi"))
		assertTrue(text.contains("model=25102RKBEC"))
		assertTrue(text.contains("sdkInt=36"))
		assertTrue(text.contains("supportedAbis=arm64-v8a,armeabi-v7a"))
		assertTrue(text.contains("appVersionCode=20503"))
		assertTrue(text.contains("placeholders={deviceManufacturer},{deviceModel}"))
	}
}