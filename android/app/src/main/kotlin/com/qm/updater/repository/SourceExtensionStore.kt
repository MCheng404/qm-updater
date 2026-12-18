package com.qm.updater.repository

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.qm.updater.data.extension.BuiltinExtensions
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
            require(existing?.builtin != true) { "Builtin extension cannot be modified" }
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
        if (current[index].builtin) {
            if (current[index].enabled != enabled) {
                current[index] = current[index].copy(enabled = enabled)
                persistBuiltinEnabled(current)
                state.value = current
            }
            return@synchronized true
        }
        if (current[index].enabled != enabled) {
            current[index] = current[index].copy(enabled = enabled)
            persist(current)
            state.value = current
        }
        true
    }

    fun remove(id: String): Boolean = synchronized(lock) {
        val current = state.value.toList()
        val target = current.firstOrNull { it.id == id } ?: return@synchronized false
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return@synchronized false
        if (target.builtin) {
            // 内置示例也允许删除：记住已删除的 id，避免下次启动又被重新注入；
            // 同时清掉启用记录，恢复后默认保持关闭。
            val removed = runCatching { prefs.builtinExtensionsRemoved.get() }
                .getOrDefault("")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
                .apply { add(id) }
            prefs.builtinExtensionsRemoved.put(removed.joinToString(","))
            persistBuiltinEnabled(next)
        } else {
            persist(next)
        }
        state.value = next
        true
    }

    /** 恢复所有被删除的内置示例（默认重新以关闭状态出现）。 */
    fun restoreBuiltins(): Boolean = synchronized(lock) {
        val removed = runCatching { prefs.builtinExtensionsRemoved.get() }.getOrDefault("").trim()
        if (removed.isEmpty()) return@synchronized false
        prefs.builtinExtensionsRemoved.put("")
        state.value = load()
        true
    }

    private fun load(): List<InstalledSourceExtension> {
        val enabledBuiltinIds = runCatching { prefs.builtinExtensionsEnabled.get() }
            .getOrDefault("").split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val removedBuiltinIds = runCatching { prefs.builtinExtensionsRemoved.get() }
            .getOrDefault("").split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val builtins = BuiltinExtensions.all
            .filterNot { it.id in removedBuiltinIds }
            .map { it.copy(enabled = it.id in enabledBuiltinIds) }
        val builtinIds = builtins.mapTo(HashSet()) { it.id }
        val raw = runCatching { prefs.sourceExtensions.get() }.getOrDefault("").trim()
        val userExtensions = if (raw.isEmpty()) {
            emptyList()
        } else {
            val root = runCatching { JsonParser.parseString(raw) }.getOrNull() as? JsonArray ?: JsonArray()
            root.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val manifestJson = obj.string("manifestJson")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val manifest = SourceExtensionParser.parse(manifestJson).getOrNull() ?: return@mapNotNull null
                if (manifest.id in builtinIds) return@mapNotNull null
                InstalledSourceExtension(
                    manifest = manifest,
                    enabled = obj.boolean("enabled") ?: true,
                    sourceUrl = obj.string("sourceUrl").orEmpty(),
                    installedAt = obj.long("installedAt") ?: 0L,
                    updatedAt = obj.long("updatedAt") ?: 0L
                )
            }.distinctBy { it.id }
        }
        return builtins + userExtensions
    }

    private fun persist(list: List<InstalledSourceExtension>) {
        val array = JsonArray()
        list.filterNot { it.builtin }.forEach { extension ->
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

    private fun persistBuiltinEnabled(list: List<InstalledSourceExtension>) {
        val enabled = list.filter { it.builtin && it.enabled }.map { it.id }
        prefs.builtinExtensionsEnabled.put(enabled.joinToString(","))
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