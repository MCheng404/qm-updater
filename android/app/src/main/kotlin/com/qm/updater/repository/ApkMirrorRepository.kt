package com.qm.updater.repository

import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import com.qm.updater.data.apkmirror.AppExistsRequest
import com.qm.updater.data.apkmirror.AppExistsResponseApk
import com.qm.updater.data.apkmirror.AppExistsResponseData
import com.qm.updater.data.apkmirror.toAppUpdate
import com.qm.updater.data.ui.ApkMirrorSource
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.getApp
import com.qm.updater.data.ui.getPackageNames
import com.qm.updater.data.ui.getSignature
import com.qm.updater.data.ui.getVersionCode
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchQuery
import com.qm.updater.service.ApkMirrorService
import com.qm.updater.util.combine
import com.qm.updater.util.isAndroidTv
import com.qm.updater.util.orFalse
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import org.jsoup.Jsoup


class ApkMirrorRepository(
    private val service: ApkMirrorService,
    private val prefs: Prefs,
    packageManager: PackageManager
) {

    /**
     * 兜底用的模糊架构关键字。
     *
     * 注意：这个值只用于「这个变体是否可能与本机兼容」的粗判，
     * **不决定挑哪个变体** —— 真正的变体选择见 [abiScore]。
     * 原来的判断顺序把 32 位放在 64 位之前（先查 armeabi-v7a 再查 arm64-v8a），
     * 在 arm64 设备上两者都会命中，于是永远落到 32 位分支。
     */
    private companion object {
        const val TAG = "ApkMirrorRepository"
    }

    private val arch = when {
        Build.SUPPORTED_ABIS.any { it.contains("x86_64") } -> "x86"
        Build.SUPPORTED_ABIS.any { it.contains("x86") } -> "x86"
        Build.SUPPORTED_ABIS.any { it.contains("arm64") } -> "arm"
        else -> "arm"
    }

    private val isAndroidTV = packageManager.isAndroidTv()
    private val api = Build.VERSION.SDK_INT
    private val supportedAbis = Build.SUPPORTED_ABIS.toList()
    private val densityDpi = Resources.getSystem().displayMetrics.densityDpi

    private fun abiScore(apk: AppExistsResponseApk): Int =
        apkMirrorAbiScore(apk.arches, supportedAbis)

    private fun dpiScore(apk: AppExistsResponseApk): Int =
        apkMirrorDpiScore(apk.description, apk.dpis, densityDpi)

    suspend fun updates(apps: List<AppInstalled>) = flow {
        apps.chunked(100)
            .map { appExists(it.getPackageNames()) }
            .combine { all -> emit(parseUpdates(all.flatMap { it }, apps)) }
            .collect()
    }

    suspend fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val baseUrl = "https://www.apkmirror.com"
        val encoded = java.net.URLEncoder.encode(query.raw, "UTF-8").replace("+", "%20")
        val doc = Jsoup.connect("$baseUrl/?post_type=app_release&searchtype=app&s=$encoded")
            .userAgent("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .timeout(15_000)
            .get()
        // 逐行解析，不依赖多个选择器数组下标对齐；任何一行缺字段只跳过该行，不影响其它结果
        val result = doc.select("div.appRow").mapNotNull { row ->
            val titleLink = row.selectFirst("h5.appRowTitle a[title]")
                ?: row.selectFirst("h5.appRowTitle a")
                ?: return@mapNotNull null
            val title = titleLink.attr("title").trim().ifBlank { titleLink.text().trim() }
            val href = titleLink.attr("href").trim()
            if (title.isBlank() || href.isBlank()) return@mapNotNull null

            val developer = row.selectFirst("a.byDeveloper")?.text()?.trim().orEmpty()
            val slug = href.substringBefore('?').trimEnd('/').substringAfterLast('/')
                .replace(Regex("[^A-Za-z0-9._-]"), "-")
                .ifBlank { Integer.toHexString((href + title).hashCode()) }
            val iconSrc = row.selectFirst("img")?.attr("src").orEmpty().trim()
            val iconUri = if (iconSrc.isBlank()) {
                "".toUri()
            } else {
                val absolute = when {
                    iconSrc.startsWith("http", true) -> iconSrc
                    iconSrc.startsWith("//") -> "https:$iconSrc"
                    else -> "$baseUrl$iconSrc"
                }
                absolute.replace("=32", "=128").toUri()
            }
            val link = when {
                href.startsWith("http", true) -> href
                href.startsWith("//") -> "https:$href"
                href.startsWith("/") -> "$baseUrl$href"
                else -> "$baseUrl/$href"
            }
            AppUpdate(
                name = title,
                packageName = "apkmirror.unknown.${slug.lowercase()}",
                version = "?",
                oldVersion = "?",
                versionCode = 0L,
                oldVersionCode = 0L,
                source = ApkMirrorSource,
                link = Link.Url(link),
                iconUri = iconUri,
                searchKeywords = "$developer ${slug.replace('-', ' ')}"
            )
        }.distinctBy { it.packageName }
        emit(Result.success(result))
    }.catch {
        emit(Result.failure(it))
        Log.e("ApkMirrorRepository", "Error searching.", it)
    }

    private fun appExists(apps: List<String>) = flow {
        emit(service.appExists(AppExistsRequest(apps, buildIgnoreList())).data)
    }.catch {
        emit(emptyList())
        Log.e("ApkMirrorRepository", "Error getting updates.", it)
    }

    private fun parseUpdates(updates: List<AppExistsResponseData>, apps: List<AppInstalled>)
    = updates
        .filter { it.exists == true }
        .mapNotNull { data ->
            data.apks
                .asSequence()
                .filter { filterSignature(it, apps.getSignature(data.pname))}
                .filter { filterArch(it) }
                .filter { it.versionCode > apps.getVersionCode(data.pname) }
                .filter { filterMinApi(it) }
                .filter { filterAndroidTv(it) }
                .filter { filterWearOS(it) }
                // 先比版本号；同版本时：单文件 APK > Bundle > 更匹配本机主 ABI > 更匹配屏幕密度。
                // 同一发布的 arm64-v8a / armeabi-v7a、APK / Bundle、多个 dpi 变体
                // versionCode 相同，不能只按列表顺序取第一个，否则很容易下载到错误变体。
                .maxWithOrNull(
                    compareBy<AppExistsResponseApk> { it.versionCode }
                        .thenBy { apkMirrorTypeScore(it.downloadTypes) }
                        .thenBy { abiScore(it) }
                        .thenBy { dpiScore(it) }
                )
                ?.also {
                    Log.i(
                        TAG,
                        "选中变体 " + data.pname + " v" + it.versionCode +
                            " types=" + it.downloadTypes +
                            " arches=" + it.arches +
                            " desc=" + it.description +
                            " 本机ABI=" + supportedAbis +
                            " dpi=" + densityDpi +
                            " link=" + it.link
                    )
                }
                ?.let { apk -> apps.getApp(data.pname)?.let { installed -> apk.toAppUpdate(installed, data.release) } }
        }

    private fun filterSignature(apk: AppExistsResponseApk, signature: String?) = when {
        apk.signaturesSha1.isNullOrEmpty() -> true
        apk.signaturesSha1.contains(signature) -> true
        else -> false
    }

    /**
     * 这个变体是否与本机 ABI 兼容。
     *
     * 最后一档兜底不能写成 `a.contains(arch)` —— 那样 "armeabi-v7a".contains("arm") 为真，
     * 在**只支持 arm64-v8a 的设备**上会把纯 32 位变体当兼容放行，结果下载到装不上的包
     * （实测 Edge Canary 只有 armeabi-v7a 变体时就被选中了）。
     * 这里改为只接受**通用关键字**（如 "arm" / "x86"），本机没有的具体 ABI 一律不算兼容。
     */
    private fun filterArch(app: AppExistsResponseApk) = when {
        app.arches.isEmpty() -> true
        app.arches.any { it.equals("universal", true) || it.equals("noarch", true) } -> true
        app.arches.any { a -> supportedAbis.any { it.equals(a, ignoreCase = true) } } -> true
        app.arches.any { a -> a.equals(arch, ignoreCase = true) } -> true
        else -> false
    }

    private fun filterAndroidTv(apk: AppExistsResponseApk): Boolean {
        if (!isAndroidTV) {
            // Filter out standalone AndroidTV apps if we are not an AndroidTV device
            if(apk.capabilities?.contains("leanback_standalone").orFalse()) {
                return false
            }
        } else {
            // Filter out apps that don't have leanback if we are an AndroidTV device
            return (apk.capabilities?.contains("leanback_standalone").orFalse()
                    || apk.capabilities?.contains("leanback").orFalse())
        }
        return true
    }

    private fun filterWearOS(apk: AppExistsResponseApk): Boolean {
        // For the moment filter out all standalone Wear OS apps
        if (apk.capabilities?.contains("wear_standalone").orFalse()) {
            return false
        }
        return true
    }

    private fun filterMinApi(apk: AppExistsResponseApk) = runCatching {
        when {
            apk.minapi.toInt() > api -> false
            else -> true
        }
    }.getOrDefault(true)

    private fun buildIgnoreList() = mutableListOf<String>().apply {
        if (prefs.ignoreAlpha.get()) add("alpha")
        if (prefs.ignoreBeta.get()) add("beta")
    }

}

/** 下载类型偏好：同一版本同时提供单文件 APK 与 Bundle 时优先 APK，避免把分卷包当普通 APK 安装。 */
internal fun apkMirrorTypeScore(downloadTypes: List<String>): Int = when {
    downloadTypes.any { it.equals("apk", ignoreCase = true) } -> 2
    downloadTypes.any { it.equals("bundle", ignoreCase = true) } -> 1
    else -> 1
}

/**
 * 架构匹配分，数字越大越优先。`supportedAbis` 按系统优先级排列（arm64 设备首位为 arm64-v8a）。
 * 明确的单架构匹配 > 包含主 ABI 的多架构包 > 仅匹配次选 ABI > universal/noarch/未知。
 */
internal fun apkMirrorAbiScore(arches: List<String>, supportedAbis: List<String>): Int {
    if (arches.isEmpty()) return 0
    if (arches.any { it.equals("universal", true) || it.equals("noarch", true) }) return 0
    val primary = supportedAbis.firstOrNull() ?: return 0
    if (arches.any { it.equals(primary, ignoreCase = true) }) {
        return if (arches.size == 1) 100 else 90
    }
    supportedAbis.forEachIndexed { index, abi ->
        if (index > 0 && arches.any { it.equals(abi, ignoreCase = true) }) {
            return (60 - (index - 1) * 10).coerceAtLeast(10)
        }
    }
    return 5
}

private val APK_MIRROR_DPI_RANGE = Regex("""\(\s*(\d+)\s*-\s*(\d+)\s*dpi\s*\)""", RegexOption.IGNORE_CASE)
private val APK_MIRROR_DPI_EXACT = Regex("""\(\s*(\d+)\s*dpi\s*\)""", RegexOption.IGNORE_CASE)

/**
 * 屏幕密度匹配分。APKMirror 的变体描述形如 `(arm64-v8a) (480-640dpi) (Android 10+)`
 * 或 `(480dpi)`，`dpis` 则是离散的 dpi 值列表。nodpi 作为通用兜底给中等分。
 */
internal fun apkMirrorDpiScore(description: String?, dpis: List<String>?, densityDpi: Int): Int {
    val desc = description.orEmpty()
    val dpiList = dpis.orEmpty()
    if (desc.contains("nodpi", ignoreCase = true) || dpiList.any { it.equals("nodpi", ignoreCase = true) }) {
        return 30
    }
    if (densityDpi <= 0) return 20

    val range = APK_MIRROR_DPI_RANGE.find(desc)
    if (range != null) {
        val low = range.groupValues[1].toIntOrNull()
        val high = range.groupValues[2].toIntOrNull()
        if (low != null && high != null && low <= high) {
            if (densityDpi in low..high) {
                // 覆盖当前密度且范围越窄越精确
                return (90 - ((high - low) / 64).coerceAtMost(30)).coerceAtLeast(60)
            }
            val distance = if (densityDpi < low) low - densityDpi else densityDpi - high
            return (60 - distance / 16).coerceAtLeast(10)
        }
    }

    val numericDpis = dpiList.mapNotNull { it.trim().toIntOrNull() }
    val exactFromDesc = APK_MIRROR_DPI_EXACT.find(desc)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val exact = exactFromDesc ?: numericDpis.singleOrNull()
    if (exact != null) {
        if (exact == densityDpi) return 100
        return (70 - kotlin.math.abs(exact - densityDpi) / 16).coerceAtLeast(10)
    }
    if (numericDpis.isNotEmpty()) {
        if (densityDpi in numericDpis) return 95
        val distance = numericDpis.minOf { kotlin.math.abs(it - densityDpi) }
        return (60 - distance / 16).coerceAtLeast(10)
    }
    return 20
}
