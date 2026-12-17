package com.qm.updater.data.extension

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

/**
 * 轻量 JSON 路径读取工具（纯函数，便于单元测试）。
 *
 * 支持：
 *  - 点号路径：`data.apps`
 *  - 数组下标：`assets[0].browser_download_url`
 *  - 对象键下标：`data["download-url"]`
 *  - `$` / `.` 前缀会被忽略
 */
internal object JsonPaths {

    private val SEGMENT = Regex("^([^\\[]*)(?:\\[(\\d+)\\])?$")
    private val QUOTED_SEGMENT = Regex("^([^\\[]*)\\[\\\"(.*?)\\\"\\]$")

    fun resolve(root: JsonElement, path: String): JsonElement? {
        val trimmed = path.trim().removePrefix("$").trimStart('.')
        if (trimmed.isEmpty()) return root.takeUnless { it.isJsonNull }
        var current: JsonElement = root
        for (rawPart in trimmed.split('.')) {
            if (rawPart.isEmpty()) continue
            val part = rawPart
            if (part.startsWith("[")) {
                // 数组下标直接接在根上（如 "[0].name"）
                val indexed = parseIndexed(part)
                if (indexed != null) {
                    current = indexArray(current, indexed.second) ?: return null
                } else {
                    return null
                }
                continue
            }
            val quoted = QUOTED_SEGMENT.matchEntire(part)
            if (quoted != null) {
                val key = quoted.groupValues[1]
                if (key.isNotEmpty()) {
                    current = (current as? JsonObject)?.get(key) ?: return null
                }
                current = (current as? JsonObject)?.get(quoted.groupValues[2]) ?: return null
                continue
            }
            val indexed = SEGMENT.matchEntire(part)
            if (indexed != null) {
                val key = indexed.groupValues[1]
                if (key.isNotEmpty()) {
                    current = (current as? JsonObject)?.get(key) ?: return null
                }
                val indexRaw = indexed.groupValues[2]
                if (indexRaw.isNotEmpty()) {
                    current = indexArray(current, indexRaw.toIntOrNull() ?: return null) ?: return null
                }
                continue
            }
            return null
        }
        return current.takeUnless { it.isJsonNull }
    }

    fun string(root: JsonElement, path: String): String? {
        if (path.isBlank()) return null
        val element = resolve(root, path) ?: return null
        return when (element) {
            is JsonPrimitive -> runCatching { element.asString }.getOrNull()
            else -> null
        }
    }

    fun long(root: JsonElement, path: String): Long? {
        if (path.isBlank()) return null
        val element = resolve(root, path) ?: return null
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.asString.trim().toLongOrNull()
    }

    private fun parseIndexed(part: String): Pair<String, Int>? {
        val match = Regex("^\\[(\\d+)\\]$").matchEntire(part) ?: return null
        return "" to (match.groupValues[1].toIntOrNull() ?: return null)
    }

    private fun indexArray(element: JsonElement, index: Int): JsonElement? {
        val array = element as? JsonArray ?: return null
        if (index !in 0 until array.size()) return null
        return array[index]
    }
}