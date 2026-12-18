package com.qm.updater.data.ui

import com.google.gson.Gson
import com.qm.updater.prefs.PreferenceStorage
import com.qm.updater.prefs.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceCatalogTest {

	private class MemoryStorage : PreferenceStorage {
		private val values = mutableMapOf<String, Any?>()
		override fun read(key: String): Any? = values[key]
		override fun write(key: String, value: Any?) {
			if (value == null) values.remove(key) else values[key] = value
		}
	}

	@Test
	fun `catalog groups domestic and global sources consistently`() {
		val domestic = BuiltInSource.entries.filter { it.category == SourceCategory.DOMESTIC }
		val global = BuiltInSource.entries.filter { it.category == SourceCategory.GLOBAL }

		assertEquals(12, BuiltInSource.entries.size)
		assertEquals(4, domestic.size)
		assertEquals(8, global.size)
		assertEquals(
			listOf(BuiltInSource.OFFICIAL, BuiltInSource.TENCENT, BuiltInSource.VIVO, BuiltInSource.XIAOMI),
			domestic
		)
		assertTrue(BuiltInSource.APKMIRROR in global)
		assertTrue(BuiltInSource.PLAY in global)
		assertEquals(12, BuiltInSource.entries.map { it.source.name }.distinct().size)
	}

	@Test
	fun `catalog toggles persist through prefs and update snapshots`() {
		val prefs = Prefs(MemoryStorage(), Gson())
		val apkMirror = BuiltInSource.APKMIRROR

		assertFalse(apkMirror.isEnabled(prefs))
		apkMirror.setEnabled(prefs, true)
		assertTrue(apkMirror.isEnabled(prefs))
		assertTrue(prefs.useApkMirror.get())

		val snapshot = SettingsSnapshot(useApkMirror = true, useOfficial = false)
		assertTrue(apkMirror.isEnabled(snapshot))
		assertFalse(BuiltInSource.OFFICIAL.isEnabled(snapshot))
		assertEquals(apkMirror, BuiltInSource.bySourceName(apkMirror.source.name))
		assertNotNull(BuiltInSource.bySourceName("github"))
	}
}