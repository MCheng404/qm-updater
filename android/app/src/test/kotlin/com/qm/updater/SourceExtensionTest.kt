package com.qm.updater

import com.google.gson.JsonParser
import com.qm.updater.data.extension.JsonPaths
import com.qm.updater.data.extension.SourceExtensionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceExtensionTest {

    @Test
    fun exampleManifestIsValid() {
        val result = SourceExtensionParser.parse(SourceExtensionParser.exampleJson())
        assertTrue(result.isSuccess)
        val manifest = result.getOrThrow()
        assertEquals(1, manifest.schema)
        assertEquals("example-catalog", manifest.id)
        assertNotNull(manifest.catalog)
        assertNotNull(manifest.search)
        assertNotNull(manifest.lookup)
        assertEquals("packageName", manifest.fields.packageName)
        assertEquals("downloadUrl", manifest.fields.downloadUrl)
    }

    @Test
    fun minimalStringEndpointIsAccepted() {
        val json = """
            {
              "schema": 1,
              "id": "demo-source",
              "name": "Demo Source",
              "catalog": "https://example.com/apps.json",
              "fields": {
                "packageName": "pkg",
                "version": "ver",
                "downloadUrl": "url"
              }
            }
        """.trimIndent()
        val manifest = SourceExtensionParser.parse(json).getOrThrow()
        assertEquals("GET", manifest.catalog?.method)
        assertEquals("https://example.com/apps.json", manifest.catalog?.url)
        assertNull(manifest.search)
        assertNull(manifest.lookup)
    }

    @Test
    fun invalidManifestsAreRejected() {
        fun failWith(mutate: (MutableMap<String, Any>) -> Unit): Result<com.qm.updater.data.extension.SourceExtensionManifest> {
            val base = mutableMapOf<String, Any>(
                "schema" to 1,
                "id" to "valid-id",
                "name" to "Valid name",
                "catalog" to "https://example.com/apps.json",
                "fields" to mapOf("packageName" to "pkg", "version" to "ver", "downloadUrl" to "url")
            )
            mutate(base)
            val gson = com.google.gson.Gson()
            return SourceExtensionParser.parse(gson.toJson(base))
        }

        assertTrue(failWith { it.remove("schema") }.isFailure)
        assertTrue(failWith { it["schema"] = 2 }.isFailure)
        assertTrue(failWith { it["id"] = "Bad ID" }.isFailure)
        assertTrue(failWith { it["id"] = "a" }.isFailure)
        assertTrue(failWith { it.remove("name") }.isFailure)
        assertTrue(failWith { it.remove("catalog"); }.isFailure)
        assertTrue(failWith { it["catalog"] = "ftp://example.com/apps.json" }.isFailure)
        assertTrue(failWith { it["catalog"] = "https://example.com/{unknown}" }.isFailure)
        assertTrue(failWith { it["fields"] = mapOf("packageName" to "pkg", "version" to "ver") }.isFailure)
        assertTrue(failWith { it["search"] = mapOf("url" to "https://example.com/s", "method" to "DELETE") }.isFailure)
    }

    @Test
    fun githubBlobUrlNormalizesToRaw() {
        assertEquals(
            "https://raw.githubusercontent.com/MCheng404/qm-updater/main/docs/Source-Extensions.md",
            SourceExtensionParser.normalizeManifestUrl(
                "https://github.com/MCheng404/qm-updater/blob/main/docs/Source-Extensions.md"
            )
        )
        assertEquals(
            "https://raw.githubusercontent.com/MCheng404/qm-updater/main/ext.json",
            SourceExtensionParser.normalizeManifestUrl(
                "https://github.com/MCheng404/qm-updater/raw/main/ext.json?plain=1"
            )
        )
        assertEquals(
            "https://example.com/ext.json",
            SourceExtensionParser.normalizeManifestUrl("https://example.com/ext.json")
        )
        assertNull(SourceExtensionParser.normalizeManifestUrl("ftp://example.com/ext.json"))
        assertNull(SourceExtensionParser.normalizeManifestUrl("not a url"))
    }

    @Test
    fun jsonPathsResolveNestedFields() {
        val root = JsonParser.parseString(
            """
            {
              "data": {
                "assets": [
                  {"browser_download_url": "https://example.com/a.apk", "size": 12345},
                  {"browser_download_url": "https://example.com/b.apk", "size": "678"}
                ],
                "app-name": "Demo"
              },
              "items": [1, 2, 3]
            }
            """.trimIndent()
        )
        assertEquals(
            "https://example.com/a.apk",
            JsonPaths.string(root, "data.assets[0].browser_download_url")
        )
        assertEquals(
            "https://example.com/b.apk",
            JsonPaths.string(root, "data.assets[1].browser_download_url")
        )
        assertEquals(12345L, JsonPaths.long(root, "data.assets[0].size"))
        assertEquals(678L, JsonPaths.long(root, "data.assets[1].size"))
        assertEquals("Demo", JsonPaths.string(root, "data[\"app-name\"]"))
        assertEquals("2", JsonPaths.string(root, "items[1]"))
        assertNull(JsonPaths.string(root, "data.assets[5].browser_download_url"))
        assertNull(JsonPaths.string(root, ""))
        assertNull(JsonPaths.string(root, "data.missing.value"))
    }

    @Test
    fun headerValidationRejectsLineBreaks() {
        val json = """
            {
              "schema": 1,
              "id": "header-test",
              "name": "Header Test",
              "headers": {"X-Test": "line1\nline2"},
              "catalog": "https://example.com/apps.json",
              "fields": {"packageName": "pkg", "version": "ver", "downloadUrl": "url"}
            }
        """.trimIndent()
        assertFalse(SourceExtensionParser.parse(json).isSuccess)
    }
}