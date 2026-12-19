package com.qm.updater.prefs

import org.junit.Assert.assertEquals
import org.junit.Test

class IgnoredAppsStoreTest {

	private class MemoryStorage(initial: Map<String, Any?> = emptyMap()) : PreferenceStorage {
		val values: MutableMap<String, Any?> = initial.toMutableMap()

		override fun read(key: String): Any? = values[key]

		override fun write(key: String, value: Any?) {
			if (value == null) values.remove(key) else values[key] = value
		}
	}

	@Test
	fun `add is idempotent and publishes to shared state and prefs`() {
		val prefs = Prefs(MemoryStorage())
		val store = IgnoredAppsStore(prefs)

		store.add("com.example.a")
		store.add("com.example.a")

		assertEquals(listOf("com.example.a"), store.packages.value)
		assertEquals(listOf("com.example.a"), prefs.ignoredApps.get())
	}

	@Test
	fun `toggle adds then removes and keeps prefs in sync`() {
		val prefs = Prefs(MemoryStorage())
		val store = IgnoredAppsStore(prefs)

		store.toggle("com.example.b")
		assertEquals(listOf("com.example.b"), store.snapshot())

		store.toggle("com.example.b")
		assertEquals(emptyList<String>(), store.packages.value)
		assertEquals(emptyList<String>(), prefs.ignoredApps.get())
	}

	@Test
	fun `remove drops the package and reload picks up external writes`() {
		val storage = MemoryStorage()
		val prefs = Prefs(storage)
		val store = IgnoredAppsStore(prefs)

		store.add("com.example.a")
		store.add("com.example.c")
		store.remove("com.example.a")
		assertEquals(listOf("com.example.c"), store.packages.value)

		prefs.ignoredApps.put(listOf("com.example.x"))
		assertEquals(listOf("com.example.x"), store.reload())
		assertEquals(listOf("com.example.x"), store.packages.value)
	}
}