package com.qm.updater.prefs

import com.google.gson.Gson
import java.lang.reflect.Type

/** 类型安全的偏好项读写接口。 */
interface Preference<T> {
	val key: String
	fun get(): T
	fun put(value: T)
}

/**
 * 标量偏好项。
 *
 * 解码时兼容旧 KryptoPrefs 写入的纯字符串值（如 `"true"` / `"42"`），
 * 新写入则使用 SharedPreferences 原生类型。
 */
class StoredPreference<T>(
	override val key: String,
	private val storage: PreferenceStorage,
	private val defaultValue: T,
	private val decode: (Any?) -> T,
	private val encode: (T) -> Any?
) : Preference<T> {

	override fun get(): T = decode(storage.read(key))

	override fun put(value: T) {
		storage.write(key, encode(value))
	}
}

/** JSON 偏好项：统一使用 Gson 编解码，空值或损坏内容回落到默认值。 */
class JsonPreference<T>(
	override val key: String,
	private val storage: PreferenceStorage,
	private val gson: Gson,
	private val type: Type,
	private val defaultValue: T
) : Preference<T> {

	override fun get(): T {
		val raw = storage.read(key) as? String ?: return defaultValue
		if (raw.isBlank()) return defaultValue
		return runCatching { gson.fromJson<T>(raw, type) ?: defaultValue }
			.getOrDefault(defaultValue)
	}

	override fun put(value: T) {
		storage.write(key, gson.toJson(value, type))
	}
}

/**
 * 类型化偏好的公共基类。
 *
 * 取代旧版 KryptoPrefs 的 `KryptoContext`：不依赖第三方偏好库，
 * 所有默认值、键名与原实现保持一一对应，调用方仍通过 `prefs.xxx.get()/put()` 访问。
 */
abstract class PreferenceContext(
	protected val storage: PreferenceStorage,
	protected val gson: Gson
) {

	protected fun boolean(key: String, defValue: Boolean): Preference<Boolean> =
		StoredPreference(
			key = key,
			storage = storage,
			defaultValue = defValue,
			decode = { raw ->
				when (raw) {
					is Boolean -> raw
					is String -> raw.toBooleanStrictOrNull() ?: defValue
					else -> defValue
				}
			},
			encode = { it }
		)

	protected fun int(key: String, defValue: Int): Preference<Int> =
		StoredPreference(
			key = key,
			storage = storage,
			defaultValue = defValue,
			decode = { raw ->
				when (raw) {
					is Int -> raw
					is Long -> raw.toInt()
					is String -> raw.toIntOrNull()
					else -> null
				} ?: defValue
			},
			encode = { it }
		)

	protected fun long(key: String, defValue: Long): Preference<Long> =
		StoredPreference(
			key = key,
			storage = storage,
			defaultValue = defValue,
			decode = { raw ->
				when (raw) {
					is Long -> raw
					is Int -> raw.toLong()
					is String -> raw.toLongOrNull()
					else -> null
				} ?: defValue
			},
			encode = { it }
		)

	protected fun string(key: String, defValue: String): Preference<String> =
		StoredPreference(
			key = key,
			storage = storage,
			defaultValue = defValue,
			decode = { raw -> raw as? String ?: defValue },
			encode = { it }
		)

	protected fun <T> json(key: String, defValue: T, type: Type): Preference<T> =
		JsonPreference(key, storage, gson, type, defValue)
}