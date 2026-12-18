package com.qm.updater.repository

import com.qm.updater.data.github.GitHubReleaseAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApkAbiSelectorTest {

    private fun apk(name: String, size: Long = 100L) =
        GitHubReleaseAsset(size, "https://github.com/o/r/releases/download/v1/$name")

    private val releaseAssets = listOf(
        apk("qm-updater-2.6.0-universal.apk", 500),
        apk("qm-updater-2.6.0-arm64-v8a.apk", 200),
        apk("qm-updater-2.6.0-armeabi-v7a.apk", 180),
        apk("qm-updater-2.6.0-x86_64.apk", 210),
        apk("qm-updater-2.6.0-x86.apk", 190),
    )

    @Test
    fun arm64DeviceSelectsArm64SplitInsteadOfUniversal() {
        val selected = ApkAbiSelector.select(
            releaseAssets,
            listOf("arm64-v8a", "armeabi-v7a", "armeabi"),
        )
        assertEquals("qm-updater-2.6.0-arm64-v8a.apk", selected?.fileName())
    }

    @Test
    fun armv7DeviceSelectsArmeabiV7aSplit() {
        val selected = ApkAbiSelector.select(
            releaseAssets,
            listOf("armeabi-v7a", "armeabi"),
        )
        assertEquals("qm-updater-2.6.0-armeabi-v7a.apk", selected?.fileName())
    }

    @Test
    fun x86DevicesDoNotCrossMatchX86AndX8664() {
        val x86 = ApkAbiSelector.select(releaseAssets, listOf("x86"))
        val x86_64 = ApkAbiSelector.select(releaseAssets, listOf("x86_64", "x86"))
        assertEquals("qm-updater-2.6.0-x86.apk", x86?.fileName())
        assertEquals("qm-updater-2.6.0-x86_64.apk", x86_64?.fileName())
    }

    @Test
    fun unknownAbiFallsBackToUniversal() {
        val selected = ApkAbiSelector.select(releaseAssets, listOf("mips64"))
        assertEquals("qm-updater-2.6.0-universal.apk", selected?.fileName())
    }

    @Test
    fun legacyUntaggedApkIsTreatedAsUniversal() {
        val legacy = listOf(apk("qm-updater-2.5.2.apk", 400))
        val selected = ApkAbiSelector.select(legacy, listOf("arm64-v8a"))
        assertEquals("qm-updater-2.5.2.apk", selected?.fileName())
    }

    @Test
    fun noCompatibleAssetReturnsNullInsteadOfWrongAbi() {
        val selected = ApkAbiSelector.select(
            releaseAssets.filterNot { it.fileName().contains("universal") },
            listOf("mips64"),
        )
        assertNull(selected)
    }

    @Test
    fun shorthandAbiNamesAreRecognized() {
        val assets = listOf(
            apk("demo-arm64v8.apk", 200),
            apk("demo-armv7.apk", 180),
            apk("demo-x64.apk", 210),
        )
        assertEquals("demo-arm64v8.apk", ApkAbiSelector.select(assets, listOf("arm64-v8a"))?.fileName())
        assertEquals("demo-armv7.apk", ApkAbiSelector.select(assets, listOf("armeabi-v7a"))?.fileName())
        assertEquals("demo-x64.apk", ApkAbiSelector.select(assets, listOf("x86_64"))?.fileName())
    }

    @Test
    fun extraRegexStillFiltersAssets() {
        val selected = ApkAbiSelector.select(
            releaseAssets,
            listOf("x86_64"),
            extra = Regex(".*x86_64\\.apk$"),
        )
        assertEquals("qm-updater-2.6.0-x86_64.apk", selected?.fileName())
    }

    private fun GitHubReleaseAsset.fileName() = browser_download_url.substringAfterLast('/')
}