package com.qm.updater.data.extension

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.util.Locale

/**
 * 扩展源清单解析与校验（纯逻辑，无 Android 依赖，可直接单测）。
 *
 * 所有错误都会以带具体原因的 [IllegalArgumentException] 抛出，界面据此提示用户。
 */
object SourceExtensionParser {

    const val CURRENT_SCHEMA = 1
    const val MAX_MANIFEST_BYTES = 256 * 1024
    const val MAX_DESCRIPTION_LENGTH = 240
    const val MAX_NAME_LENGTH = 48
    const val MAX_HEADERS = 32
    const val MAX_PATH_LENGTH = 200

    private val ID_REGEX = Regex("^[a-z0-9][a-z0-9._-]{1,31}$")
    private val PLACEHOLDER_REGEX = Regex("\\{([a-zA-Z]+)\\}")
    private val KNOWN_PLACEHOLDERS = setOf("query", "packageName", "package", "version", "versionCode")
    private val VALID_METHODS = setOf("GET", "POST")
    private val HEADER_NAME_REGEX = Regex("^[A-Za-z0-9-]+$")
    private val GITHUB_BLOB_URL = Regex(
        "^https?://github\\.com/([^/]+)/([^/]+)/(?:blob|raw)/([^?#]+)(?:\\?.*)?$",
        RegexOption.IGNORE_CASE
    )

    /** 解析并校验清单。 */
    fun parse(raw: String): Result<SourceExtensionManifest> = runCatching {
        require(raw.isNotBlank()) { "Manifest is empty" }
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_MANIFEST_BYTES) { "Manifest is too large" }
        val root = runCatching { JsonParser.parseString(raw) }.getOrElse {
            throw IllegalArgumentException("Manifest is not valid JSON")
        }
        require(root.isJsonObject) { "Manifest must be a JSON object" }
        parseManifest(root.asJsonObject)
    }

    /** 把 GitHub 页面链接（blob/raw）转换为可直接拉取的 raw 链接，并校验 HTTP(S) 绝对地址。 */
    fun normalizeManifestUrl(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty() || input.length > 2048) return null
        val blob = GITHUB_BLOB_URL.matchEntire(input)
        val normalized = if (blob != null) {
            "https://raw.githubusercontent.com/${blob.groupValues[1]}/${blob.groupValues[2]}/${blob.groupValues[3]}"
        } else {
            input
        }
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return normalized
    }

    /** 支持在清单/地址框/文档里一键填入的示例模板。 */
    fun exampleJson(): String = """
        {
          "schema": 1,
          "id": "example-catalog",
          "name": "Example Catalog",
          "description": "Demo declarative APK catalog",
          "version": "1.0.0",
          "author": "Your Name",
          "homepage": "https://example.com",
          "referer": "https://example.com/",
          "catalog": {
            "url": "https://example.com/apps.json",
            "items": "apps"
          },
          "lookup": {
            "url": "https://example.com/app/{packageName}.json"
          },
          "search": {
            "url": "https://example.com/search?q={query}",
            "items": "apps"
          },
          "fields": {
            "name": "name",
            "packageName": "packageName",
            "version": "version",
            "versionCode": "versionCode",
            "downloadUrl": "downloadUrl",
            "sha256": "sha256",
            "size": "size",
            "whatsNew": "whatsNew",
            "icon": "icon"
          }
        }
    """.trimIndent()

    private fun parseManifest(root: JsonObject): SourceExtensionManifest {
        val schema = root.int("schema") ?: throw IllegalArgumentException("Missing or invalid schema")
        require(schema == CURRENT_SCHEMA) { "Unsupported schema: $schema (expected $CURRENT_SCHEMA)" }

        val id = root.string("id")?.trim().orEmpty()
        require(ID_REGEX.matches(id)) { "id must match ${ID_REGEX.pattern}" }

        val name = root.string("name")?.trim().orEmpty()
        require(name.isNotEmpty()) { "name is required" }
        require(name.length <= MAX_NAME_LENGTH) { "name is too long" }

        val description = root.string("description")?.trim().orEmpty()
        require(description.length <= MAX_DESCRIPTION_LENGTH) { "description is too long" }

        val version = root.string("version")?.trim()?.takeIf { it.isNotEmpty() } ?: "1.0.0"
        require(version.length <= 32) { "version is too long" }
        val author = root.string("author")?.trim().orEmpty().take(64)
        val homepage = root.string("homepage")?.trim().orEmpty()
        if (homepage.isNotEmpty()) validateHttpUrl(homepage, "homepage")
        val referer = root.string("referer")?.trim().orEmpty()
        if (referer.isNotEmpty()) validateHttpUrl(referer, "referer")

        val headers = parseHeaders(root.get("headers"), "headers")
        val catalog = parseEndpoint(root.get("catalog"), "catalog")
        val search = parseEndpoint(root.get("search"), "search")
        val lookup = parseEndpoint(root.get("lookup"), "lookup")
        require(catalog != null || search != null || lookup != null) {
            "At least one of catalog, search or lookup is required"
        }

        val fieldsElement = root.get("fields")
        require(fieldsElement != null && fieldsElement.isJsonObject) { "fields object is required" }
        val fields = parseFields(fieldsElement.asJsonObject)

        return SourceExtensionManifest(
            schema = schema,
            id = id,
            name = name,
            description = description,
            version = version,
            author = author,
            homepage = homepage,
            referer = referer,
            headers = headers,
            catalog = catalog,
            search = search,
            lookup = lookup,
            fields = fields
        )
    }

    private fun parseFields(obj: JsonObject): ExtensionFieldMapping {
        fun path(key: String): String {
            val value = obj.string(key)?.trim().orEmpty()
            require(value.length <= MAX_PATH_LENGTH) { "fields.$key is too long" }
            return value
        }
        val fields = ExtensionFieldMapping(
            name = path("name"),
            packageName = path("packageName"),
            version = path("version"),
            versionCode = path("versionCode"),
            downloadUrl = path("downloadUrl"),
            sha256 = path("sha256"),
            size = path("size"),
            whatsNew = path("whatsNew"),
            icon = path("icon"),
            referer = path("referer")
        )
        require(fields.packageName.isNotEmpty()) { "fields.packageName is required" }
        require(fields.version.isNotEmpty()) { "fields.version is required" }
        require(fields.downloadUrl.isNotEmpty()) { "fields.downloadUrl is required" }
        return fields
    }

    private fun parseEndpoint(element: JsonElement?, label: String): ExtensionEndpoint? {
        if (element == null || element.isJsonNull) return null
        if (element.isJsonPrimitive) {
            val url = element.asString.trim()
            validateUrlTemplate(url, label)
            return ExtensionEndpoint(url = url)
        }
        require(element.isJsonObject) { "$label must be a URL string or object" }
        val obj = element.asJsonObject
        val url = obj.string("url")?.trim().orEmpty()
        require(url.isNotEmpty()) { "$label.url is required" }
        validateUrlTemplate(url, "$label.url")

        val method = obj.string("method")?.trim()?.uppercase(Locale.ROOT)?.ifEmpty { "GET" } ?: "GET"
        require(method in VALID_METHODS) { "$label.method must be GET or POST" }

        val headers = parseHeaders(obj.get("headers"), "$label.headers")
        val body = obj.string("body").orEmpty()
        require(body.length <= 65536) { "$label.body is too long" }
        val items = obj.string("items")?.trim().orEmpty()
        require(items.length <= MAX_PATH_LENGTH) { "$label.items path is too long" }

        return ExtensionEndpoint(
            url = url,
            method = method,
            headers = headers,
            body = body,
            items = items
        )
    }

    private fun parseHeaders(element: JsonElement?, label: String): Map<String, String> {
        if (element == null || element.isJsonNull) return emptyMap()
        require(element.isJsonObject) { "$label must be an object of name/value strings" }
        val obj = element.asJsonObject
        require(obj.size() <= MAX_HEADERS) { "$label has too many headers" }
        val result = LinkedHashMap<String, String>()
        for ((key, value) in obj.entrySet()) {
            val name = key.trim()
            require(name.isNotEmpty() && name.length <= 128 && HEADER_NAME_REGEX.matches(name)) {
                "Invalid header name in $label: $name"
            }
            require(value.isJsonPrimitive) { "Header $name in $label must be a string" }
            val headerValue = value.asString.trim()
            require(headerValue.length <= 2048 && '\r' !in headerValue && '\n' !in headerValue) {
                "Invalid value for header $name in $label"
            }
            result[name] = headerValue
        }
        return result
    }

    private fun validateUrlTemplate(template: String, label: String) {
        require(template.isNotBlank()) { "$label is required" }
        require(template.length <= 2048) { "$label is too long" }
        require(template.none { it.isWhitespace() }) { "$label must not contain whitespace" }
        var unknownPlaceholder = false
        PLACEHOLDER_REGEX.findAll(template).forEach { match ->
            if (match.groupValues[1] !in KNOWN_PLACEHOLDERS) unknownPlaceholder = true
        }
        require(!unknownPlaceholder) { "$label contains an unknown placeholder" }
        val probe = PLACEHOLDER_REGEX.replace(template) { match ->
            if (match.groupValues[1] in KNOWN_PLACEHOLDERS) "x" else match.value
        }
        require(!probe.contains('{') && !probe.contains('}')) { "$label contains an invalid placeholder" }
        validateHttpUrl(probe, label)
    }

    private fun validateHttpUrl(url: String, label: String) {
        val uri = runCatching { URI(url) }.getOrNull()
            ?: throw IllegalArgumentException("$label is not a valid URL")
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        require((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
            "$label must be an absolute HTTP(S) URL"
        }
    }

    private fun JsonObject.string(key: String): String? {
        val element = get(key) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        return runCatching { element.asString }.getOrNull()
    }

    private fun JsonObject.int(key: String): Int? {
        val element = get(key) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        return runCatching { element.asString.trim().toInt() }.getOrNull()
    }
}