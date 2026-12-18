package com.qm.updater.prefs

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsTest {

	private class MemoryStorage(initial: Map<String, Any?> = emptyMap()) : PreferenceStorage {
		val values: MutableMap<String, Any?> = initial.toMutableMap()

		override fun read(key: String): Any? = values[key]

		override fun write(key: String, value: Any?) {
			if (value == null) values.remove(key) else values[key] = value
		}
	}

	@Test
	fun `defaults keep the existing configuration contract`() {
		val prefs = Prefs(MemoryStorage())

		assertTrue(prefs.useGitHub.get())
		assertTrue(prefs.useFdroid.get())
		assertTrue(prefs.useOfficial.get())
		assertFalse(prefs.useApkMirror.get())
		assertFalse(prefs.usePlay.get())
		assertFalse(prefs.useTencent.get())
		assertTrue(prefs.gpuAcceleration.get())
		assertEquals(4, prefs.downloadThreads.get())
		assertEquals(8765, prefs.mcpPort.get())
		assertFalse(prefs.developerMode.get())
		assertFalse(prefs.extensionDeviceInfo.get())
		assertEquals(emptyList<String>(), prefs.ignoredApps.get())
		assertEquals(0xFF3482FF.toInt(), prefs.accentColor.get())
		assertEquals(100, prefs.fontScale.get())
		assertEquals(26, prefs.topBarBlurRadius.get())
		assertEquals(28, prefs.dockBlurRadius.get())
		assertEquals(72, prefs.blurTintAlpha.get())
		assertEquals(1, prefs.blurQuality.get())
		assertEquals(100, prefs.glassCardIntensity.get())
		assertEquals(100, prefs.wallpaperIntensity.get())
		assertEquals(64, prefs.wallpaperBlurRadius.get())
		assertEquals(28, prefs.appIconCorner.get())
	}

	@Test
	fun `reads legacy KryptoPrefs string values`() {
		val storage = MemoryStorage(
			mapOf(
				"usePlay" to "true",
				"useApkMirror" to "false",
				"downloadThreads" to "6",
				"lastPlayCheck" to "1700000000000",
				"lastTab" to "updates",
				"gpuAcceleration" to "not-a-bool",
				"backgroundDim" to "broken"
			)
		)
		val prefs = Prefs(storage)

		assertTrue(prefs.usePlay.get())
		assertFalse(prefs.useApkMirror.get())
		assertEquals(6, prefs.downloadThreads.get())
		assertEquals(1700000000000L, prefs.lastPlayCheck.get())
		assertEquals("updates", prefs.lastTab.get())
		// 损坏或未知值回落到默认值，而不是崩溃
		assertTrue(prefs.gpuAcceleration.get())
		assertEquals(30, prefs.backgroundDim.get())
	}

	@Test
	fun `writes native scalar types and round trips json preferences`() {
		val storage = MemoryStorage()
		val prefs = Prefs(storage, Gson())

		prefs.downloadThreads.put(8)
		prefs.lastPlayCheck.put(42L)
		prefs.usePlay.put(true)
		prefs.ignoredApps.put(listOf("com.example.a", "com.example.b"))
		prefs.ignoredVersions.put(listOf(5, 9))

		assertEquals(8, storage.values["downloadThreads"])
		assertEquals(42L, storage.values["lastPlayCheck"])
		assertEquals(true, storage.values["usePlay"])
		assertTrue(storage.values["ignoredApps"] is String)

		val reloaded = Prefs(storage, Gson())
		assertEquals(8, reloaded.downloadThreads.get())
		assertEquals(42L, reloaded.lastPlayCheck.get())
		assertTrue(reloaded.usePlay.get())
		assertEquals(listOf("com.example.a", "com.example.b"), reloaded.ignoredApps.get())
		assertEquals(listOf(5, 9), reloaded.ignoredVersions.get())
	}

	@Test
	fun `malformed json falls back to default value`() {
		val storage = MemoryStorage(
			mapOf(
				"ignoredApps" to "{not-json",
				"ignoredVersions" to "[1, \"oops\"]",
				"githubNodesRemote" to ""
			)
		)
		val prefs = Prefs(storage, Gson())

		assertEquals(emptyList<String>(), prefs.ignoredApps.get())
		assertEquals(emptyList<Int>(), prefs.ignoredVersions.get())
		assertEquals(emptyList<String>(), prefs.githubNodesRemote.get())
	}
}