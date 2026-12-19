package com.qm.updater.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SplitArchiveSelectorTest {

    private val arm64Phone = SplitDeviceProfile(
        abis = listOf("arm64-v8a", "armeabi-v7a", "armeabi"),
        densityDpi = 440,
        languages = listOf("zh")
    )

    private fun entry(name: String, size: Long = 100L) =
        SplitZipEntry(name = name, size = size, isDirectory = false)

    @Test
    fun `detects apkm xapk apks and generic archive formats`() {
        assertEquals(
            SplitArchiveFormat.APKM,
            SplitArchiveSelector.detectFormat(listOf("META-INF/MANIFEST.MF", "info.json", "base.apk"))
        )
        assertEquals(
            SplitArchiveFormat.XAPK,
            SplitArchiveSelector.detectFormat(listOf("manifest.json", "com.foo.apk"))
        )
        assertEquals(
            SplitArchiveFormat.APKS,
            SplitArchiveSelector.detectFormat(listOf("toc.pb", "splits/base-master.apk"))
        )
        assertEquals(
            SplitArchiveFormat.GENERIC,
            SplitArchiveSelector.detectFormat(listOf("base.apk", "split_config.arm64_v8a.apk"))
        )
        assertEquals(
            SplitArchiveFormat.APKM,
            SplitArchiveSelector.detectFormat(listOf("base.apk"), "app.apkm")
        )
    }

    @Test
    fun `apkm selects matching abi density and language and keeps base first`() {
        val entries = listOf(
            entry("split_config.arm64_v8a.apk", 300),
            entry("split_config.armeabi_v7a.apk", 200),
            entry("split_config.x86_64.apk", 250),
            entry("split_config.xhdpi.apk", 120),
            entry("split_config.xxhdpi.apk", 180),
            entry("split_config.xxxhdpi.apk", 220),
            entry("split_config.zh.apk", 40),
            entry("split_config.en.apk", 35),
            entry("split_config.fr.apk", 30),
            entry("split_phonesky_data_loader.apk", 90),
            entry("split_phonesky_data_loader.config.arm64_v8a.apk", 60),
            entry("split_phonesky_data_loader.config.armeabi_v7a.apk", 50),
            entry("base.apk", 1000)
        )
        val plan = SplitArchiveSelector.select(SplitArchiveFormat.APKM, entries, arm64Phone)
        val selected = plan.selected.map { it.entryName }
        val skipped = plan.skipped.map { it.entryName }

        assertEquals("base.apk", selected.first())
        assertTrue(plan.selected.first().isBase)
        assertTrue(selected.containsAll(listOf(
            "split_config.arm64_v8a.apk",
            "split_config.xxhdpi.apk",
            "split_config.zh.apk",
            "split_phonesky_data_loader.apk",
            "split_phonesky_data_loader.config.arm64_v8a.apk"
        )))
        assertTrue(skipped.containsAll(listOf(
            "split_config.armeabi_v7a.apk",
            "split_config.x86_64.apk",
            "split_config.xhdpi.apk",
            "split_config.xxxhdpi.apk",
            "split_config.en.apk",
            "split_config.fr.apk",
            "split_phonesky_data_loader.config.armeabi_v7a.apk"
        )))
        assertEquals(entries.size, plan.totalApkCount)
        assertEquals(plan.selected.sumOf { it.size }, plan.totalBytes)
    }

    @Test
    fun `falls back to english language and closest density when locale unavailable`() {
        val entries = listOf(
            entry("base.apk", 500),
            entry("split_config.armeabi_v7a.apk", 100),
            entry("split_config.hdpi.apk", 80),
            entry("split_config.xxhdpi.apk", 120),
            entry("split_config.fr.apk", 20),
            entry("split_config.en.apk", 25)
        )
        val profile = SplitDeviceProfile(
            abis = listOf("arm64-v8a", "armeabi-v7a"),
            densityDpi = 300,
            languages = listOf("de")
        )
        val selected = SplitArchiveSelector.select(SplitArchiveFormat.APKM, entries, profile)
            .selected.map { it.entryName }
        assertTrue("armeabi_v7a 是设备可用的第二 ABI，应回退选择", selected.contains("split_config.armeabi_v7a.apk"))
        assertTrue("缺少设备语言时应回退英语 split", selected.contains("split_config.en.apk"))
        assertFalse(selected.contains("split_config.fr.apk"))

        val separate = listOf(
            entry("base.apk", 500),
            entry("split_config.mdpi.apk", 60),
            entry("split_config.hdpi.apk", 90)
        )
        val nearest = SplitArchiveSelector.select(
            SplitArchiveFormat.APKM,
            separate,
            SplitDeviceProfile(listOf("arm64-v8a"), 300, listOf("zh"))
        ).selected.map { it.entryName }
        assertTrue("300dpi 应选择距离更近的 hdpi(240)", nearest.contains("split_config.hdpi.apk"))
        assertFalse(nearest.contains("split_config.mdpi.apk"))
    }

    @Test
    fun `xapk manifest hints identify base and splits`() {
        val manifestJson = """
            {
              "xapk_version": 2,
              "package_name": "com.demo.app",
              "name": "Demo",
              "version_code": "42",
              "version_name": "1.2.3",
              "split_apks": [
                {"file": "com.demo.app.apk", "id": "base"},
                {"file": "config.arm64_v8a.apk", "id": "config.arm64_v8a"},
                {"file": "config.armeabi_v7a.apk", "id": "config.armeabi_v7a"},
                {"file": "config.xxhdpi.apk", "id": "config.xxhdpi"},
                {"file": "config.zh.apk", "id": "config.zh"}
              ]
            }
        """.trimIndent()
        val manifest = SplitArchiveMetadataParser.parseXapkManifest(manifestJson)
        assertNotNull(manifest)
        assertEquals("com.demo.app", manifest!!.metadata.packageName)
        assertEquals(42L, manifest.metadata.versionCode)
        assertEquals("1.2.3", manifest.metadata.versionName)
        assertEquals("Demo", manifest.metadata.appName)
        assertTrue(manifest.splitHints.containsKey("config.arm64_v8a.apk"))

        val entries = listOf(
            entry("config.arm64_v8a.apk", 90),
            entry("config.armeabi_v7a.apk", 70),
            entry("config.xxhdpi.apk", 50),
            entry("config.zh.apk", 20),
            entry("com.demo.app.apk", 800)
        )
        val plan = SplitArchiveSelector.select(
            SplitArchiveFormat.XAPK,
            entries,
            arm64Phone,
            manifest.splitHints
        )
        val selected = plan.selected.map { it.entryName }
        assertEquals("com.demo.app.apk", selected.first())
        assertTrue(plan.selected.first().isBase)
        assertTrue(selected.containsAll(listOf(
            "config.arm64_v8a.apk", "config.xxhdpi.apk", "config.zh.apk"
        )))
        assertFalse(selected.contains("config.armeabi_v7a.apk"))
    }

    @Test
    fun `apkm info json metadata is parsed`() {
        val metadata = SplitArchiveMetadataParser.parseApkmInfo(
            """
            {
              "apkm_version": "3",
              "pname": "com.google.android.youtube",
              "versioncode": "1550884352",
              "release_version": "20.10.38",
              "app_name": "YouTube",
              "arches": ["arm64_v8a"],
              "dpis": ["480dpi"],
              "languages": ["en", "zh"]
            }
            """.trimIndent()
        )
        assertEquals("com.google.android.youtube", metadata.packageName)
        assertEquals(1550884352L, metadata.versionCode)
        assertEquals("20.10.38", metadata.versionName)
        assertEquals("YouTube", metadata.appName)
    }

    @Test
    fun `reader reads apkm plan extracts selected splits and distinguishes normal apk`() {
        val tempDir = kotlin.io.path.createTempDirectory("split-archive-test").toFile()
        try {
            val apkm = File(tempDir, "demo.apkm")
            ZipOutputStream(apkm.outputStream()).use { zip ->
                fun put(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                put("info.json", """{"pname":"com.demo","versioncode":"7","release_version":"1.0.7","app_name":"Demo"}""")
                put("base.apk", "BASE-CONTENT")
                put("split_config.arm64_v8a.apk", "ARM64-CONTENT")
                put("split_config.armeabi_v7a.apk", "V7A-CONTENT")
                put("split_config.xxhdpi.apk", "XXHDPI-CONTENT")
                put("split_config.zh.apk", "ZH-CONTENT")
                put("split_config.fr.apk", "FR-CONTENT")
            }
            assertTrue(SplitArchiveReader.isSplitArchive(apkm))

            val plan = SplitArchiveReader.readPlan(apkm, arm64Phone)
            assertEquals(SplitArchiveFormat.APKM, plan.format)
            assertEquals("com.demo", plan.metadata.packageName)
            assertEquals(7L, plan.metadata.versionCode)
            assertEquals(4, plan.selected.size)
            assertEquals("base.apk", plan.selected.first().entryName)

            val outDir = File(tempDir, "out")
            val files = SplitArchiveReader.extract(apkm, plan, outDir, "split-test")
            assertEquals(plan.selected.size, files.size)
            assertEquals("BASE-CONTENT", files.first().readText())
            assertEquals("ARM64-CONTENT", files[1].readText())
            assertTrue(files.all { it.length() > 0L })

            val plainApk = File(tempDir, "plain.apk")
            ZipOutputStream(plainApk.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zip.write(byteArrayOf(1, 2, 3))
                zip.closeEntry()
            }
            assertFalse(SplitArchiveReader.isSplitArchive(plainApk))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `single apk with nested assets manifest json is not treated as split archive`() {
        val tempDir = kotlin.io.path.createTempDirectory("single-apk-marker-test").toFile()
        try {
            val apk = File(tempDir, "app.apk")
            ZipOutputStream(apk.outputStream()).use { zip ->
                fun put(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                put("AndroidManifest.xml", "MANIFEST")
                put("classes.dex", "DEX")
                put("assets/unicon-v2/manifest.json", """{"name":"unicon"}""")
                put("assets/err_info.json", "{}")
                put("assets/plugin/info.json", "{}")
                put("assets/splits/toc.pb", "pb")
            }
            val names = listOf(
                "AndroidManifest.xml",
                "classes.dex",
                "assets/unicon-v2/manifest.json",
                "assets/plugin/info.json",
                "assets/splits/toc.pb"
            )
            assertEquals(SplitArchiveFormat.GENERIC, SplitArchiveSelector.detectFormat(names))
            assertFalse(SplitArchiveReader.isSplitArchive(apk))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `wrapped xapk container under a single folder is still detected and parsed`() {
        val tempDir = kotlin.io.path.createTempDirectory("wrapped-xapk-test").toFile()
        try {
            val xapk = File(tempDir, "wrapped.xapk")
            ZipOutputStream(xapk.outputStream()).use { zip ->
                fun put(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                put("Demo/manifest.json", """{"package_name":"com.demo","version_code":"9","version_name":"1.0.9"}""")
                put("Demo/com.demo.apk", "BASE-CONTENT")
                put("Demo/config.arm64_v8a.apk", "ARM64-CONTENT")
            }
            assertTrue(SplitArchiveReader.isSplitArchive(xapk))
            val plan = SplitArchiveReader.readPlan(xapk, arm64Phone)
            assertEquals(SplitArchiveFormat.XAPK, plan.format)
            assertEquals("com.demo", plan.metadata.packageName)
            assertEquals("Demo/com.demo.apk", plan.selected.first().entryName)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `placeholder package names do not fail split archive package matching`() {
        assertTrue(isPlaceholderInstallPackage(""))
        assertTrue(isPlaceholderInstallPackage("official.demo"))
        assertTrue(isPlaceholderInstallPackage("apkmirror.unknown.instagram"))
        assertTrue(isPlaceholderInstallPackage("unknown.foo"))
        assertTrue(isPlaceholderInstallPackage("placeholder.bar"))
        assertFalse(isPlaceholderInstallPackage("com.instagram.android"))
    }
}