package com.qm.updater.repository

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.qm.updater.data.extension.InstalledSourceExtension
import com.qm.updater.data.extension.SourceExtensionManifest
import com.qm.updater.data.extension.SourceExtensionParser
import com.qm.updater.prefs.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 扩展源本地存储：偏好里只保存已校验清单的 JSON 字符串，读取时重新用
 * [SourceExtensionParser] 校验，避免偏好损坏/旧版本数据绕过构造器校验。
 */
class SourceExtensionStore(
    private val prefs: Prefs,
    private val gson: Gson
) {

    private val lock = Any()
    private val state = MutableStateFlow(load())

    fun extensions(): StateFlow<List<InstalledSourceExtension>> = state.asStateFlow()

    fun enabledExtensions(): List<InstalledSourceExtension> = state.value.filter { it.enabled }

    /**
     * 新增或按 id 更新扩展源。
     * 更新时保留原有启用状态、安装时间；[sourceUrl] 为空时保留原远程地址（手动编辑远程扩展不清掉刷新来源）。
     */
    fun upsert(manifest: SourceExtensionManifest, sourceUrl: String = ""): InstalledSourceExtension =
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val current = state.value.toMutableList()
            val index = current.indexOfFirst { it.id == manifest.id }
            val existing = current.getOrNull(index)
            val merged = InstalledSourceExtension(
                manifest = manifest,
                enabled = existing?.enabled ?: true,
                sourceUrl = sourceUrl.ifBlank { existing?.sourceUrl.orEmpty() },
                installedAt = existing?.installedAt?.takeIf { it > 0L } ?: now,
                updatedAt = now
            )
            if (index >= 0) current[index] = merged else current.add(merged)
            persist(current)
            state.value = current
            merged
        }

    fun setEnabled(id: String, enabled: Boolean): Boolean = synchronized(lock) {
        val current = state.value.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return@synchronized false
        if (current[index].enabled != enabled) {
            current[index] = current[index].copy(enabled = enabled)
            persist(current)
            state.value = current
        }
        true
    }

    fun remove(id: String): Boolean = synchronized(lock) {
        val current = state.value.toList()
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return@synchronized false
        persist(next)
        state.value = next
        true
    }

    private fun load(): List<InstalledSourceExtension> {
        val raw = runCatching { prefs.sourceExtensions.get() }.getOrDefault("").trim()
        if (raw.isEmpty()) return emptyList()
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() as? JsonArray ?: return emptyList()
        return root.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val manifestJson = obj.string("manifestJson")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val manifest = SourceExtensionParser.parse(manifestJson).getOrNull() ?: return@mapNotNull null
            InstalledSourceExtension(
                manifest = manifest,
                enabled = obj.boolean("enabled") ?: true,
                sourceUrl = obj.string("sourceUrl").orEmpty(),
                installedAt = obj.long("installedAt") ?: 0L,
                updatedAt = obj.long("updatedAt") ?: 0L
            )
        }.distinctBy { it.id }
    }

    private fun persist(list: List<InstalledSourceExtension>) {
        val array = JsonArray()
        list.forEach { extension ->
            array.add(JsonObject().apply {
                addProperty("manifestJson", gson.toJson(extension.manifest))
                addProperty("enabled", extension.enabled)
                addProperty("sourceUrl", extension.sourceUrl)
                addProperty("installedAt", extension.installedAt)
                addProperty("updatedAt", extension.updatedAt)
            })
        }
        prefs.sourceExtensions.put(array.toString())
    }

    private fun JsonObject.string(key: String): String? {
        val element = get(key) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        return runCatching { element.asString }.getOrNull()
    }

    private fun JsonObject.boolean(key: String): Boolean? {
        val element = get(key) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        return runCatching { element.asBoolean }.getOrNull()
    }

    private fun JsonObject.long(key: String): Long? {
        val element = get(key) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        return runCatching { element.asLong }.getOrNull()
    }
}