package com.qm.updater.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.qm.updater.R

/**
 * 偏好存储的最小存储抽象。
 *
 * 生产环境使用 [SharedPreferencesStorage]；单元测试可注入内存实现，
 * 不依赖 Android framework 也能覆盖旧数据兼容与读写逻辑。
 */
interface PreferenceStorage {
	fun read(key: String): Any?
	fun write(key: String, value: Any?)
}

/**
 * 自有偏好存储实现：固定文件名 + 系统 SharedPreferences。
 *
 * 旧版本通过 KryptoPrefs 的 nocrypt 模式落盘：所有标量值都被保存为字符串，
 * 且文件名取自本地化的 app_name（中文环境为「一键更新」）。这里一次性把旧文件内容
 * 复制到固定文件 `qm_updater_preferences`，类型读取层同时兼容字符串旧值，
 * 用户升级后不会丢失任何配置。
 */
class SharedPreferencesStorage private constructor(
	private val sharedPreferences: SharedPreferences
) : PreferenceStorage {

	/**
	 * 键值快照缓存。
	 *
	 * `SharedPreferences.getAll()` **每次调用都会复制整张表**（本项目约 120 个键），
	 * 而偏好读取发生在拦截器（每个 HTTP 请求）、下载流程、Compose 重组等极高频路径上，
	 * 原实现每次 read 都复制一遍，属于白白的主线程开销。
	 *
	 * 这里缓存一份快照，并用系统的变更监听在任意写入后失效（自己的写入同样会触发），
	 * 于是「读多写少」场景下基本只有第一次会复制。
	 */
	@Volatile
	private var snapshot: Map<String, Any?>? = null

	private val changeListener =
		SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> snapshot = null }

	init {
		runCatching { sharedPreferences.registerOnSharedPreferenceChangeListener(changeListener) }
	}

	override fun read(key: String): Any? {
		snapshot?.let { return it[key] }
		val fresh = runCatching { sharedPreferences.all }.getOrNull() ?: return null
		snapshot = fresh
		return fresh[key]
	}

	override fun write(key: String, value: Any?) {
		sharedPreferences.edit {
			when (value) {
				null -> remove(key)
				is Boolean -> putBoolean(key, value)
				is Int -> putInt(key, value)
				is Long -> putLong(key, value)
				is Float -> putFloat(key, value)
				is String -> putString(key, value)
				else -> error("Unsupported preference type: ${value::class.java.name}")
			}
		}
		// 写入是异步落盘的，变更监听可能稍后才回调；这里立即失效，避免读到旧值。
		snapshot = null
	}

	companion object {
		const val STORE_NAME = "qm_updater_preferences"
		private const val MIGRATION_MARKER = "__qm_prefs_migrated_v1"

		/** 旧版 app_name 在各语言下可能出现过的 SharedPreferences 文件名。 */
		private val LEGACY_NAMES = setOf("QM Updater", "一键更新", "一鍵更新")

		fun create(context: Context): SharedPreferencesStorage {
			val current = context.getSharedPreferences(STORE_NAME, Context.MODE_PRIVATE)
			if (!current.getBoolean(MIGRATION_MARKER, false)) {
				migrateLegacy(context, current)
				current.edit { putBoolean(MIGRATION_MARKER, true) }
			}
			return SharedPreferencesStorage(current)
		}

		private fun migrateLegacy(context: Context, current: SharedPreferences) {
			val sources = LinkedHashSet(LEGACY_NAMES).apply {
				add(context.getString(R.string.app_name))
				remove(STORE_NAME)
			}
			val editor = current.edit()
			for (name in sources) {
				val legacy = context.getSharedPreferences(name, Context.MODE_PRIVATE)
				val entries = legacy.all
				if (entries.isEmpty()) continue
				for ((key, value) in entries) {
					if (current.contains(key)) continue
					when (value) {
						is Boolean -> editor.putBoolean(key, value)
						is Int -> editor.putInt(key, value)
						is Long -> editor.putLong(key, value)
						is Float -> editor.putFloat(key, value)
						is String -> editor.putString(key, value)
						is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
					}
				}
			}
			editor.apply()
		}
	}
}