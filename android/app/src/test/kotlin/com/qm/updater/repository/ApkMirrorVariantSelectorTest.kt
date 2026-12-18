package com.qm.updater.repository

import com.qm.updater.data.apkmirror.AppExistsResponseApk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkMirrorVariantSelectorTest {

    @Test
    fun `prefers standalone apk over bundle for same version`() {
        assertTrue(apkMirrorTypeScore(listOf("apk")) > apkMirrorTypeScore(listOf("bundle")))
        assertEquals(apkMirrorTypeScore(listOf("apk")), apkMirrorTypeScore(listOf("apk", "bundle")))
        assertEquals(apkMirrorTypeScore(listOf("bundle")), apkMirrorTypeScore(emptyList()))
    }

    @Test
    fun `prefers exact primary abi and avoids 32 bit on arm64 device`() {
        val arm64 = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        val v7a = apkMirrorAbiScore(listOf("armeabi-v7a"), arm64)
        val arm64Only = apkMirrorAbiScore(listOf("arm64-v8a"), arm64)
        val multi = apkMirrorAbiScore(listOf("arm64-v8a", "armeabi-v7a"), arm64)
        val universal = apkMirrorAbiScore(listOf("universal"), arm64)
        assertTrue(arm64Only > multi)
        assertTrue(multi > v7a)
        assertTrue(v7a > universal)
    }

    @Test
    fun `prefers dpi range covering device density`() {
        val desc480to640 = "(arm64-v8a) (480-640dpi) (Android 10+)"
        val desc120to480 = "(universal) (120-480dpi) (Android 12L+)"
        val descExact480 = "(arm64-v8a) (480dpi) (Android 10+)"
        val density = 560
        val range480to640 = apkMirrorDpiScore(desc480to640, listOf("480", "640"), density)
        val range120to480 = apkMirrorDpiScore(desc120to480, listOf("120", "160", "213", "240", "320", "480"), density)
        val nodpi = apkMirrorDpiScore("(nodpi)", listOf("nodpi"), density)
        assertTrue(range480to640 > range120to480)
        assertTrue(range120to480 > nodpi)

        // 480dpi 设备上精确 480dpi 比范围包更精确
        assertTrue(
            apkMirrorDpiScore(descExact480, listOf("480"), 480) >
                apkMirrorDpiScore(desc480to640, listOf("480", "640"), 480)
        )
    }

    @Test
    fun `selects standalone universal apk instead of first bundle variant`() {
        // 复刻 APKMirror YouTube 变体列表顺序：Bundle 120-480 排在 Bundle 480-640 与 APK 之前
        val variants = listOf(
            AppExistsResponseApk(
                versionCode = 1751431800,
                link = "/apk/google-inc/youtube/youtube-21-51-367-release/youtube-21-51-367-3-android-apk-download/",
                downloadTypes = listOf("bundle"),
                arches = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64"),
                dpis = listOf("120", "160", "213", "240", "320", "480"),
                description = "(universal) (120-480dpi) (Android 12L+)"
            ),
            AppExistsResponseApk(
                versionCode = 1751431800,
                link = "/apk/google-inc/youtube/youtube-21-51-367-release/youtube-21-51-367-2-android-apk-download/",
                downloadTypes = listOf("bundle"),
                arches = listOf("arm64-v8a"),
                dpis = listOf("480", "640"),
                description = "(arm64-v8a) (480-640dpi) (Android 10+)"
            ),
            AppExistsResponseApk(
                versionCode = 1751431800,
                link = "/apk/google-inc/youtube/youtube-21-51-367-release/youtube-21-51-367-android-apk-download/",
                downloadTypes = listOf("apk"),
                arches = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64"),
                dpis = listOf("nodpi"),
                description = "(universal) (nodpi) (Android 10+)"
            )
        )
        val supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        val best = variants.maxWithOrNull(
            compareBy<AppExistsResponseApk> { it.versionCode }
                .thenBy { apkMirrorTypeScore(it.downloadTypes) }
                .thenBy { apkMirrorAbiScore(it.arches, supportedAbis) }
                .thenBy { apkMirrorDpiScore(it.description, it.dpis, 560) }
        )
        assertEquals("/apk/google-inc/youtube/youtube-21-51-367-release/youtube-21-51-367-android-apk-download/", best?.link)
    }
}