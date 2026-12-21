package com.qm.updater.repository

import android.net.Uri
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.qm.updater.data.extension.BuiltinExtensions
import com.qm.updater.data.extension.ExtensionEndpoint
import com.qm.updater.data.extension.InstalledSourceExtension
import com.qm.updater.data.extension.JsonPaths
import com.qm.updater.data.extension.SourceExtensionParser
import com.qm.updater.data.extension.mergeExtensionRequestValues
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.ExtensionSourceIcon
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.Source
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchQuery
import com.qm.updater.util.RequestDeviceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 声明式扩展源的拉取、管理与运行时执行。
 *
 * - 管理：从 URL 拉取清单/校验/刷新、从 JSON 保存、启用/删除；
 * - 运行时：把扩展的 catalog / search / lookup 端点结果映射为 [AppUpdate]，
 *   供搜索和更新检查与内置源并行使用。
 *
 * 安全约束：只做 HTTP + JSON 字段映射，不执行扩展提供的任何代码；
 * 响应体上限 5 MB，模板只支持固定占位符。
 */
class SourceExtensionRepository(
	private val client: OkHttpClient,
	private val store: SourceExtensionStore,
	private val prefs: Prefs,
	private val deviceInfo: RequestDeviceInfo
) {

    companion object {
        private const val TAG = "SourceExtensionRepository"
        private const val MAX_RESPONSE_BYTES = 5 * 1024 * 1024
        private const val CATALOG_TTL_MS = 10 * 60 * 1000L
        private const val MAX_CATALOG_ITEMS = 1000
        private const val MAX_SEARCH_RESULTS = 120
        private const val LOOKUP_CONCURRENCY = 6
        private const val LOOKUP_PER_REQUEST_TIMEOUT_MS = 12_000L
        private val PLACEHOLDER = Regex("\\{([a-zA-Z]+)\\}")
        private val SHA256 = Regex("^[0-9a-fA-F]{64}$")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private data class CachedCatalog(val fetchedAt: Long, val items: List<ExtensionItem>)

    private data class ExtensionItem(
        val packageName: String,
        val name: String,
        val version: String,
        val versionCode: Long,
        val downloadUrl: String,
        val sha256: String,
        val size: Long,
        val whatsNew: String,
        val iconUrl: String?,
        val referer: String
    )

    private val catalogCache = ConcurrentHashMap<String, CachedCatalog>()
    private val builtinRunner by lazy { BuiltinExtensionRunner(client) }
    private val builtinIds = BuiltinExtensions.all.mapTo(HashSet()) { it.id }

    fun extensions(): StateFlow<List<InstalledSourceExtension>> = store.extensions()

    // ---------------- 管理 ----------------

    fun installFromJson(rawJson: String): Result<InstalledSourceExtension> =
        SourceExtensionParser.parse(rawJson).mapCatching { manifest ->
            require(manifest.id !in builtinIds) { "Builtin extension id is reserved: ${manifest.id}" }
            store.upsert(manifest)
        }

    suspend fun installFromUrl(rawUrl: String): Result<InstalledSourceExtension> = runCatching {
        val url = SourceExtensionParser.normalizeManifestUrl(rawUrl)
            ?: throw IllegalArgumentException("Invalid HTTP(S) URL")
        val text = fetchText(url, "GET", emptyMap(), "")
        val parsed = SourceExtensionParser.parse(text).getOrThrow()
        require(parsed.id !in builtinIds) { "Builtin extension id is reserved: ${parsed.id}" }
        store.upsert(parsed, sourceUrl = url)
    }

    suspend fun refresh(id: String): Result<InstalledSourceExtension> = runCatching {
        val existing = store.extensions().value.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("Extension not found")
        require(!existing.builtin) { "Builtin extension cannot be refreshed" }
        val url = existing.sourceUrl.trim()
        if (url.isEmpty()) throw IllegalArgumentException("Extension has no remote URL")
        val text = fetchText(url, "GET", emptyMap(), "")
        val parsed = SourceExtensionParser.parse(text).getOrThrow()
        require(parsed.id == id) { "Extension id changed: ${parsed.id}" }
        store.upsert(parsed, sourceUrl = url)
    }

    fun setEnabled(id: String, enabled: Boolean): Boolean = store.setEnabled(id, enabled)

    fun remove(id: String): Boolean {
        catalogCache.keys.filter { it.startsWith("$id@") }.forEach { catalogCache.remove(it) }
        return store.remove(id)
    }

    /** 恢复被删除的内置扩展示例。 */
    fun restoreBuiltins(): Boolean = store.restoreBuiltins()

    // ---------------- 运行时：更新检查 ----------------

    fun updates(extension: InstalledSourceExtension, apps: List<AppInstalled>): Flow<List<AppUpdate>> = flow {
        emit(fetchUpdates(extension, apps))
    }.flowOn(Dispatchers.IO).catch { error ->
        if (error is CancellationException) throw error
        Log.w(TAG, "扩展源 ${extension.id} 更新检查失败，已跳过。", error)
        emit(emptyList())
    }

    // ---------------- 运行时：搜索 ----------------

    fun search(extension: InstalledSourceExtension, rawQuery: String): Flow<Result<List<AppUpdate>>> = flow {
        emit(Result.success(fetchSearch(extension, rawQuery)))
    }.flowOn(Dispatchers.IO).catch { error ->
        if (error is CancellationException) throw error
        Log.w(TAG, "扩展源 ${extension.id} 搜索失败，已跳过。", error)
        emit(Result.failure(error))
    }

    private suspend fun fetchUpdates(
        extension: InstalledSourceExtension,
        apps: List<AppInstalled>
    ): List<AppUpdate> {
        if (extension.builtin) return emptyList()
        if (apps.isEmpty()) return emptyList()
        val manifest = extension.manifest
        val installedByPackage = apps.associateBy { it.packageName }
        val items = when {
            manifest.catalog != null -> {
                try {
                    catalogItems(extension)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    if (manifest.lookup == null) throw error
                    Log.w(TAG, "扩展源 ${extension.id} catalog 失败，改用 lookup。", error)
                    lookupItems(extension, apps)
                }
            }

            manifest.lookup != null -> lookupItems(extension, apps)
            else -> emptyList()
        }
        return items.filter { it.version.isNotBlank() && it.packageName in installedByPackage }
            .groupBy { it.packageName }
            .mapNotNull { (packageName, candidates) ->
                val installed = installedByPackage[packageName] ?: return@mapNotNull null
                val best = candidates.maxWithOrNull(
                    compareBy<ExtensionItem> { it.versionCode }.thenBy { it.version }
                ) ?: return@mapNotNull null
                toAppUpdate(best, installed, extension)
            }
    }

    private suspend fun catalogItems(extension: InstalledSourceExtension): List<ExtensionItem> {
        val endpoint = extension.manifest.catalog ?: error("No catalog endpoint")
        val cacheKey = "${extension.id}@${extension.updatedAt}@${extension.manifest.version}"
        val now = System.currentTimeMillis()
        catalogCache[cacheKey]?.let { cached ->
            if (now - cached.fetchedAt in 0 until CATALOG_TTL_MS) return cached.items
        }
        val items = fetchAndParse(extension, endpoint, emptyMap()).take(MAX_CATALOG_ITEMS)
        catalogCache[cacheKey] = CachedCatalog(now, items)
        return items
    }

    private suspend fun lookupItems(
        extension: InstalledSourceExtension,
        apps: List<AppInstalled>
    ): List<ExtensionItem> {
        val lookup = extension.manifest.lookup ?: return emptyList()
        val semaphore = Semaphore(LOOKUP_CONCURRENCY)
        val packageNames = apps.mapTo(HashSet()) { it.packageName }
        return coroutineScope {
            apps.map { app ->
                async {
                    val items = withTimeoutOrNull(LOOKUP_PER_REQUEST_TIMEOUT_MS) {
                        semaphore.withPermit {
                            try {
                                fetchAndParse(extension, lookup, lookupValues(app))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Throwable) {
                                Log.d(TAG, "扩展源 ${extension.id} lookup ${app.packageName} 失败。", error)
                                emptyList()
                            }
                        }
                    }
                    items.orEmpty()
                }
            }.awaitAll().flatten()
        }.filter { it.packageName in packageNames }
            .distinctBy { it.packageName + "|" + it.version + "|" + it.versionCode }
    }

    private suspend fun fetchSearch(extension: InstalledSourceExtension, rawQuery: String): List<AppUpdate> {
        val query = SearchQuery.parse(rawQuery)
        if (query.isBlank) return emptyList()
        if (extension.builtin) return builtinRunner.search(extension, query).take(MAX_SEARCH_RESULTS)
        val manifest = extension.manifest
        return when {
            manifest.search != null -> {
                val values = searchValues(query.raw)
                fetchAndParse(extension, manifest.search, values)
                    .mapNotNull { toAppUpdate(it, null, extension) }
                    .take(MAX_SEARCH_RESULTS)
            }

            manifest.catalog != null -> {
                val items = catalogItems(extension)
                items.mapNotNull { item ->
                    val score = query.relevance(item.name, item.packageName)
                    if (score <= 0) null else score to item
                }.sortedByDescending { it.first }
                    .take(MAX_SEARCH_RESULTS)
                    .mapNotNull { toAppUpdate(it.second, null, extension) }
            }

            manifest.lookup != null -> {
                val values = searchValues(query.raw, packageNameValue = query.raw)
                fetchAndParse(extension, manifest.lookup, values)
                    .mapNotNull { toAppUpdate(it, null, extension) }
                    .take(MAX_SEARCH_RESULTS)
            }

            else -> emptyList()
        }
    }

    private fun lookupValues(app: AppInstalled): Map<String, String> = mapOf(
        "query" to app.packageName,
        "packageName" to app.packageName,
        "package" to app.packageName,
        "version" to app.version,
        "versionCode" to app.versionCode.toString()
    )

    private fun searchValues(rawQuery: String, packageNameValue: String = rawQuery): Map<String, String> = mapOf(
        "query" to rawQuery,
        "packageName" to packageNameValue,
        "package" to packageNameValue,
        "version" to "",
        "versionCode" to ""
    )

    private suspend fun fetchAndParse(
        extension: InstalledSourceExtension,
        endpoint: ExtensionEndpoint,
        values: Map<String, String>
    ): List<ExtensionItem> {
        val values = resolveRequestValues(values)
        val requestUrl = expandTemplate(endpoint.url, values, encodeForUrl = true)
		val headers = LinkedHashMap<String, String>()
		extension.manifest.headers.forEach { (name, value) ->
			headers[name] = expandHeaderTemplate(value, values)
		}
		endpoint.headers.forEach { (name, value) ->
			headers[name] = expandHeaderTemplate(value, values)
		}
		val body = if (endpoint.method == "POST") {
			expandTemplate(endpoint.body, values, encodeForUrl = false)
		} else {
			""
		}
		val text = fetchText(requestUrl, endpoint.method, headers, body)
		return parseItems(extension, endpoint, text, requestUrl)
	}

	/** 开发者模式下按开关向自定义源请求注入设备信息占位符。 */
	private fun resolveRequestValues(baseValues: Map<String, String>): Map<String, String> {
		val includeDeviceInfo = prefs.developerMode.get() && prefs.extensionDeviceInfo.get()
		if (!includeDeviceInfo) return baseValues
		return mergeExtensionRequestValues(baseValues, deviceInfo.current().placeholders(), true)
	}

	private fun expandHeaderTemplate(template: String, values: Map<String, String>): String =
		PLACEHOLDER.replace(template) { match ->
			values[match.groupValues[1]]
				?.replace("\r", "")
				?.replace("\n", "")
				?: match.value
		}

    private suspend fun fetchText(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String
    ): String {
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) -> builder.header(name, value) }
        if (headers.keys.none { it.equals("Accept", ignoreCase = true) }) {
            builder.header("Accept", "application/json")
        }
        if (method == "POST") {
            builder.post(body.toRequestBody(JSON_MEDIA_TYPE))
        } else {
            builder.get()
        }
        val response = client.newCall(builder.build()).await()
        response.use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val responseBody = resp.body ?: throw IOException("Empty response body")
            val length = responseBody.contentLength()
            if (length > MAX_RESPONSE_BYTES) throw IOException("Response too large")
            return withContext(Dispatchers.IO) {
                responseBody.byteStream().readLimitedUtf8(MAX_RESPONSE_BYTES)
            }
        }
    }

    private fun parseItems(
        extension: InstalledSourceExtension,
        endpoint: ExtensionEndpoint,
        responseText: String,
        requestUrl: String
    ): List<ExtensionItem> {
        val root = runCatching { JsonParser.parseString(responseText) }.getOrElse {
            throw IOException("Response is not valid JSON")
        }
        val node = if (endpoint.items.isBlank()) {
            root
        } else {
            JsonPaths.resolve(root, endpoint.items) ?: return emptyList()
        }
        val objects: List<JsonObject> = when {
            node is JsonArray -> node.filterIsInstance<JsonObject>()
            node is JsonObject -> listOf(node)
            else -> emptyList()
        }
        val fields = extension.manifest.fields
        return objects.mapNotNull { item ->
            val packageName = JsonPaths.string(item, fields.packageName)?.trim().orEmpty()
            val version = JsonPaths.string(item, fields.version)?.trim().orEmpty()
            val rawDownloadUrl = JsonPaths.string(item, fields.downloadUrl)?.trim().orEmpty()
            if (packageName.isEmpty() || version.isEmpty() || rawDownloadUrl.isEmpty()) return@mapNotNull null
            val downloadUrl = resolveUrl(rawDownloadUrl, requestUrl, extension.manifest.homepage) ?: return@mapNotNull null
            val name = JsonPaths.string(item, fields.name)?.trim().orEmpty().ifEmpty { packageName }.take(120)
            val versionCode = JsonPaths.long(item, fields.versionCode)?.takeIf { it > 0L } ?: 0L
            val rawSha = JsonPaths.string(item, fields.sha256)?.trim()?.takeIf { SHA256.matches(it) }
            val sha256 = rawSha?.lowercase(Locale.ROOT).orEmpty()
            val size = JsonPaths.long(item, fields.size)?.takeIf { it > 0L } ?: 0L
            val whatsNew = JsonPaths.string(item, fields.whatsNew)?.trim().orEmpty().take(4000)
            val iconUrl = JsonPaths.string(item, fields.icon)?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { resolveUrl(it, requestUrl, extension.manifest.homepage) }
            val rawReferer = JsonPaths.string(item, fields.referer)?.trim()?.takeIf { it.isNotEmpty() }
                ?: extension.manifest.referer
            val referer = if (rawReferer.isBlank()) {
                ""
            } else {
                resolveUrl(rawReferer, requestUrl, extension.manifest.homepage).orEmpty()
            }
            ExtensionItem(
                packageName = packageName,
                name = name,
                version = version,
                versionCode = versionCode,
                downloadUrl = downloadUrl,
                sha256 = sha256,
                size = size,
                whatsNew = whatsNew,
                iconUrl = iconUrl,
                referer = referer
            )
        }.distinctBy { it.packageName + "|" + it.version + "|" + it.versionCode + "|" + it.downloadUrl }
    }

    private fun toAppUpdate(
        item: ExtensionItem,
        installed: AppInstalled?,
        extension: InstalledSourceExtension
    ): AppUpdate = AppUpdate(
        name = item.name,
        packageName = item.packageName,
        version = item.version,
        oldVersion = installed?.version.orEmpty(),
        versionCode = item.versionCode,
        oldVersionCode = installed?.versionCode ?: 0L,
        source = Source(extension.manifest.name, ExtensionSourceIcon),
        iconUri = item.iconUrl?.let { Uri.parse(it) } ?: Uri.EMPTY,
        link = Link.Url(item.downloadUrl, item.size, item.referer),
        whatsNew = item.whatsNew,
        sha256 = item.sha256,
        metadataPending = false
    )

    private fun expandTemplate(template: String, values: Map<String, String>, encodeForUrl: Boolean): String =
        PLACEHOLDER.replace(template) { match ->
            val value = values[match.groupValues[1]]
            if (value == null) {
                match.value
            } else if (encodeForUrl) {
                encodeUrlComponent(value)
            } else {
                jsonEscape(value)
            }
        }

    private fun encodeUrlComponent(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun jsonEscape(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch.code < 0x20) {
                    append(String.format(Locale.ROOT, "\\u%04x", ch.code))
                } else {
                    append(ch)
                }
            }
        }
    }

    private fun resolveUrl(raw: String, baseUrl: String, homepage: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val absolute = runCatching { URI(value) }.getOrNull()
        if (absolute?.isAbsolute == true) {
            val scheme = absolute.scheme?.lowercase(Locale.ROOT)
            return value.takeIf { (scheme == "http" || scheme == "https") && !absolute.host.isNullOrBlank() }
        }
        val base = baseUrl.trim().ifEmpty { homepage.trim() }
        if (base.isEmpty()) return null
        val resolved = runCatching { URI(base).resolve(value).toString() }.getOrNull() ?: return null
        val scheme = runCatching { URI(resolved).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        return resolved.takeIf { scheme == "http" || scheme == "https" }
    }

    private fun InputStream.readLimitedUtf8(limit: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw IOException("Response too large")
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }
}