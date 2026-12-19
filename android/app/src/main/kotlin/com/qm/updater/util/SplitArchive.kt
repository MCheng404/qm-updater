package com.qm.updater.util

import android.content.Context
import android.os.Build
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.abs

/**
 * 分卷安装包格式：APKMirror 的 `.apkm`、APKPure 的 `.xapk`、bundletool 的 `.apks`
 * 以及普通的分卷 ZIP。它们本质上都是含 `base.apk` + 多个 `split*.apk` 的 ZIP。
 */
enum class SplitArchiveFormat(val label: String) {
    APKM("APKM"),
    XAPK("XAPK"),
    APKS("APKS"),
    GENERIC("分卷包")
}

data class SplitDeviceProfile(
    val abis: List<String>,
    val densityDpi: Int,
    val languages: List<String>
) {
    companion object {
        fun current(context: Context): SplitDeviceProfile {
            val config = context.resources.configuration
            val locales = config.locales
            val languages = buildList {
                for (i in 0 until locales.size()) {
                    val lang = runCatching { locales.get(i).language }.getOrNull()
                    if (!lang.isNullOrBlank()) add(lang)
                }
                if (isEmpty()) {
                    val fallback = Locale.getDefault().language
                    if (fallback.isNotBlank()) add(fallback)
                }
            }.distinct()
            val density = config.densityDpi.takeIf { it > 0 }
                ?: context.resources.displayMetrics.densityDpi
            return SplitDeviceProfile(
                abis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
                densityDpi = density,
                languages = languages
            )
        }
    }
}

data class SplitArchiveMetadata(
    val packageName: String? = null,
    val versionCode: Long? = null,
    val versionName: String? = null,
    val appName: String? = null
)

data class SplitZipEntry(
    val name: String,
    val size: Long,
    val isDirectory: Boolean = false
)

data class SplitArchiveApk(
    val entryName: String,
    val size: Long,
    val isBase: Boolean
)

data class SplitArchivePlan(
    val format: SplitArchiveFormat,
    val selected: List<SplitArchiveApk>,
    val skipped: List<SplitArchiveApk>,
    val metadata: SplitArchiveMetadata,
    val totalApkCount: Int
) {
    val totalBytes: Long get() = selected.sumOf { it.size }
}

class SplitArchiveException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * 纯逻辑的 APK 分卷选择器（不依赖 Android 运行时，方便单测）。
 *
 * 一个 APKM/XAPK 里可能同时打包 arm64_v8a / armeabi_v7a / x86_64、多个 DPI、
 * 二十多种语言以及动态功能模块的配置 split。全部安装不仅浪费空间，还会因为
 * 同配置 split 冲突导致安装失败，所以按当前设备的 ABI / DPI / 语言各挑一份，
 * 功能模块本体和它的对应配置 split 则一起保留。
 */
object SplitArchiveSelector {
    private val ABI_ALIASES = mapOf(
        "armeabi_v7a" to "armeabi_v7a",
        "armeabi" to "armeabi_v7a",
        "arm64_v8a" to "arm64_v8a",
        "arm64" to "arm64_v8a",
        "x86" to "x86",
        "x86_64" to "x86_64",
        "mips" to "mips",
        "mips64" to "mips64",
        "riscv64" to "riscv64"
    )

    private val DENSITY_BUCKETS = mapOf(
        "ldpi" to 120,
        "mdpi" to 160,
        "tvdpi" to 213,
        "hdpi" to 240,
        "xhdpi" to 320,
        "xxhdpi" to 480,
        "xxxhdpi" to 640
    )

    private val LEGACY_LANGUAGE_ALIASES = mapOf(
        "in" to "id",
        "iw" to "he",
        "ji" to "yi"
    )

    private val DPI_REGEX = Regex("^(\\d{2,4})dpi$")
    private const val CONFIG_PREFIX = "config."
    internal const val ROOT_ANDROID_MANIFEST = "androidmanifest.xml"

    /**
     * 判断某个条目是否为「容器级」元数据标记。
     *
     * 单 APK 内部的 `assets/.../manifest.json`、`assets/err_info.json` 等资源文件
     * 经常与 APKM/XAPK 的根目录元数据同名；如果只看 basename 后缀，会把普通 APK
     * 误判成分卷容器，随后解包时因找不到 `.apk` 条目而报「没有可安装的 APK」。
     * 因此这里只接受两种位置：
     *  - 压缩包根目录（`manifest.json` / `info.json` / `toc.pb`）；
     *  - 单层包装目录，且该目录下确实存在 `.apk` 条目（`Demo/manifest.json` + `Demo/base.apk`）。
     */
    internal fun isContainerMarker(
        path: String,
        marker: String,
        normalizedNames: Collection<String>
    ): Boolean {
        val normalized = normalizeEntryPath(path)
        val parent = when {
            normalized == marker -> ""
            normalized.endsWith("/$marker") -> normalized.removeSuffix("/$marker")
            else -> return false
        }
        if (parent.isEmpty()) return true
        if ('/' in parent) return false
        val prefix = "$parent/"
        return normalizedNames.any { it.startsWith(prefix) && it.endsWith(".apk") }
    }

    internal fun hasContainerMarker(normalizedNames: Collection<String>, marker: String): Boolean =
        normalizedNames.any { isContainerMarker(it, marker, normalizedNames) }

    private fun isSingleApkEntries(normalizedNames: Collection<String>): Boolean =
        normalizedNames.any { it == ROOT_ANDROID_MANIFEST }

    private sealed interface Qualifier {
        data class Abi(val value: String) : Qualifier
        data class Density(val dpi: Int) : Qualifier
        data class Language(val lang: String) : Qualifier
        data object Unknown : Qualifier
    }

    private enum class RoleKind { BASE, FEATURE, CONFIG, UNKNOWN }

    private data class Role(
        val kind: RoleKind,
        val module: String? = null,
        val qualifier: Qualifier? = null
    )

    private data class ClassifiedEntry(
        val entry: SplitZipEntry,
        val role: Role
    )

    internal fun normalizeEntryPath(path: String): String =
        path.replace('\\', '/').trimStart('/').lowercase(Locale.ROOT)

    private fun normalizeToken(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace('-', '_')

    private fun canonicalAbi(raw: String): String? = ABI_ALIASES[normalizeToken(raw)]

    private fun normalizeDeviceAbi(raw: String): String =
        canonicalAbi(raw) ?: normalizeToken(raw)

    private fun normalizeLanguage(raw: String): String {
        val base = normalizeToken(raw).substringBefore('_')
        return LEGACY_LANGUAGE_ALIASES[base] ?: base
    }

    private fun parseDensity(token: String): Int? {
        val normalized = normalizeToken(token)
        DENSITY_BUCKETS[normalized]?.let { return it }
        return DPI_REGEX.matchEntire(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun parseLanguage(token: String): String? {
        val normalized = normalizeToken(token).removePrefix("b+")
        val base = normalized.substringBefore('+').substringBefore('_')
        if (base.length !in 2..3) return null
        if (!base.all { it in 'a'..'z' }) return null
        return LEGACY_LANGUAGE_ALIASES[base] ?: base
    }

    private fun parseQualifier(raw: String): Qualifier {
        val token = normalizeToken(raw)
        canonicalAbi(token)?.let { return Qualifier.Abi(it) }
        parseDensity(token)?.let { return Qualifier.Density(it) }
        parseLanguage(token)?.let { return Qualifier.Language(it) }
        return Qualifier.Unknown
    }

    private fun classifyOne(raw: String): Role? {
        var stem = raw.trim().lowercase(Locale.ROOT).removeSuffix(".apk")
        if (stem.isEmpty()) return null
        if (stem == "base" || stem == "base_master" || stem == "base-master") {
            return Role(RoleKind.BASE)
        }

        val hadSplitPrefix = stem.startsWith("split_")
        if (hadSplitPrefix) stem = stem.removePrefix("split_")

        if (stem.startsWith(CONFIG_PREFIX)) {
            val qualifier = stem.removePrefix(CONFIG_PREFIX)
            if (qualifier.isNotEmpty()) {
                return Role(RoleKind.CONFIG, null, parseQualifier(qualifier))
            }
        }
        // APKM / XAPK 动态功能模块配置：split_<module>.config.<qualifier> 或
        // <module>.config.<qualifier>。
        val configMarker = ".config."
        val markerAt = stem.indexOf(configMarker)
        if (markerAt > 0) {
            val module = stem.substring(0, markerAt)
            val qualifier = stem.substring(markerAt + configMarker.length)
            if (qualifier.isNotEmpty()) {
                return Role(RoleKind.CONFIG, module, parseQualifier(qualifier))
            }
        }
        // bundletool APKS：base-master / feature-master。
        if (stem.endsWith("-master") || stem.endsWith("_master")) {
            val module = stem.removeSuffix("-master").removeSuffix("_master")
            return if (module == "base") Role(RoleKind.BASE) else Role(RoleKind.FEATURE, module)
        }
        // bundletool APKS：base-arm64_v8a / base-xxhdpi / feature-zh。
        val dashAt = stem.indexOf('-')
        if (dashAt > 0) {
            val module = stem.substring(0, dashAt)
            val qualifier = stem.substring(dashAt + 1)
            val parsed = parseQualifier(qualifier)
            if (parsed !is Qualifier.Unknown) {
                return Role(
                    RoleKind.CONFIG,
                    module.takeUnless { it == "base" },
                    parsed
                )
            }
        }
        if (hadSplitPrefix) return Role(RoleKind.FEATURE, stem)
        return null
    }

    private fun classify(stem: String, hint: String?): Role {
        val candidates = listOfNotNull(
            hint?.trim()?.takeIf { it.isNotEmpty() },
            stem.takeIf { it.isNotEmpty() }
        )
        for (candidate in candidates) {
            val role = classifyOne(candidate)
            if (role != null) return role
        }
        return Role(RoleKind.UNKNOWN)
    }

    fun detectFormat(entryNames: Collection<String>, fileName: String? = null): SplitArchiveFormat {
        val normalized = entryNames.map { normalizeEntryPath(it) }
        // 根目录带 AndroidManifest.xml 的是普通单 APK，而不是分卷容器；
        // 即便内部 assets 含有同名 manifest.json 也不能当成 XAPK。
        if (isSingleApkEntries(normalized)) return SplitArchiveFormat.GENERIC
        if (hasContainerMarker(normalized, "info.json")) return SplitArchiveFormat.APKM
        if (hasContainerMarker(normalized, "manifest.json")) return SplitArchiveFormat.XAPK
        if (hasContainerMarker(normalized, "toc.pb")) return SplitArchiveFormat.APKS
        val lowerName = fileName?.lowercase(Locale.ROOT).orEmpty()
        return when {
            lowerName.endsWith(".apkm") -> SplitArchiveFormat.APKM
            lowerName.endsWith(".xapk") -> SplitArchiveFormat.XAPK
            lowerName.endsWith(".apks") -> SplitArchiveFormat.APKS
            else -> SplitArchiveFormat.GENERIC
        }
    }

    fun select(
        format: SplitArchiveFormat,
        entries: List<SplitZipEntry>,
        profile: SplitDeviceProfile,
        splitHints: Map<String, String> = emptyMap()
    ): SplitArchivePlan {
        val apkEntries = entries.filter {
            !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true)
        }
        if (apkEntries.isEmpty()) {
            return SplitArchivePlan(format, emptyList(), emptyList(), SplitArchiveMetadata(), 0)
        }
        val normalizedHints = splitHints.mapKeys { normalizeEntryPath(it.key) }
        val classified = apkEntries.map { entry ->
            val normalized = normalizeEntryPath(entry.name)
            val basename = normalized.substringAfterLast('/')
            val hint = normalizedHints[normalized] ?: normalizedHints[basename]
            val stem = basename.removeSuffix(".apk")
            ClassifiedEntry(entry, classify(stem, hint))
        }

        // XAPK 的 base.apk 有时直接以包名命名（如 com.example.app.apk），且 manifest 里
        // 没有 split_apks 列表；此时把体积最大的非配置 APK 视作 base 并排到最前。
        val hasExplicitBase = classified.any { it.role.kind == RoleKind.BASE }
        val fallbackBase = if (hasExplicitBase) {
            null
        } else {
            classified.filter { it.role.kind != RoleKind.CONFIG }.maxByOrNull { it.entry.size }
        }
        val normalizedRoles = classified.map { item ->
            if (fallbackBase != null && item === fallbackBase) {
                item.copy(role = Role(RoleKind.BASE))
            } else {
                item
            }
        }

        val configItems = normalizedRoles.filter { it.role.kind == RoleKind.CONFIG }

        val availableAbis = configItems.mapNotNull {
            (it.role.qualifier as? Qualifier.Abi)?.value
        }.distinct()
        val preferredAbis = profile.abis.map { normalizeDeviceAbi(it) }.distinct()
        val chosenAbi = preferredAbis.firstOrNull { it in availableAbis }

        val availableDensities = configItems.mapNotNull {
            (it.role.qualifier as? Qualifier.Density)?.dpi
        }.distinct()
        val chosenDensity = if (profile.densityDpi > 0 && availableDensities.isNotEmpty()) {
            availableDensities.minWithOrNull(
                compareBy<Int> { abs(it - profile.densityDpi) }.thenByDescending { it }
            )
        } else {
            null
        }

        val availableLanguages = configItems.mapNotNull {
            (it.role.qualifier as? Qualifier.Language)?.lang
        }.toSet()
        val deviceLanguages = profile.languages.map { normalizeLanguage(it) }.toSet()
        val matchingLanguages = availableLanguages.filter { it in deviceLanguages }.toSet()
        val chosenLanguages = if (matchingLanguages.isNotEmpty()) {
            matchingLanguages
        } else if ("en" in availableLanguages) {
            setOf("en")
        } else {
            emptySet()
        }

        val selected = mutableListOf<SplitArchiveApk>()
        val skipped = mutableListOf<SplitArchiveApk>()
        normalizedRoles.forEach { item ->
            val keep = when (item.role.kind) {
                RoleKind.BASE, RoleKind.FEATURE, RoleKind.UNKNOWN -> true
                RoleKind.CONFIG -> when (val q = item.role.qualifier) {
                    is Qualifier.Abi -> chosenAbi != null && q.value == chosenAbi
                    is Qualifier.Density -> chosenDensity != null && q.dpi == chosenDensity
                    is Qualifier.Language -> q.lang in chosenLanguages
                    Qualifier.Unknown, null -> true
                }
            }
            val apk = SplitArchiveApk(
                entryName = item.entry.name,
                size = item.entry.size,
                isBase = item.role.kind == RoleKind.BASE
            )
            if (keep) selected += apk else skipped += apk
        }

        // base 永远排最前，其余保持压缩包内顺序（稳定排序）。
        val ordered = selected.sortedWith(compareBy { if (it.isBase) 0 else 1 })
        return SplitArchivePlan(
            format = format,
            selected = ordered,
            skipped = skipped,
            metadata = SplitArchiveMetadata(),
            totalApkCount = apkEntries.size
        )
    }
}

data class XapkManifest(
    val metadata: SplitArchiveMetadata,
    val splitHints: Map<String, String>
)

object SplitArchiveMetadataParser {
    private fun JsonObject.string(key: String): String? {
        val value = get(key) ?: return null
        if (value.isJsonNull || !value.isJsonPrimitive) return null
        return runCatching { value.asString }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun parseApkmInfo(json: String): SplitArchiveMetadata = runCatching {
        val obj = JsonParser.parseString(json).asJsonObject
        SplitArchiveMetadata(
            packageName = obj.string("pname"),
            versionCode = obj.string("versioncode")?.toLongOrNull(),
            versionName = obj.string("version_name") ?: obj.string("release_version"),
            appName = obj.string("app_name") ?: obj.string("apk_title")
        )
    }.getOrDefault(SplitArchiveMetadata())

    fun parseXapkManifest(json: String): XapkManifest? = runCatching {
        val obj = JsonParser.parseString(json).asJsonObject
        val hints = mutableMapOf<String, String>()
        val splitArray = obj.get("split_apks")?.takeIf { it.isJsonArray }?.asJsonArray
        splitArray?.forEach { element ->
            if (element != null && element.isJsonObject) {
                val item = element.asJsonObject
                val file = item.string("file") ?: item.string("path") ?: item.string("name")
                val id = item.string("id") ?: item.string("split_id")
                if (file != null && id != null) {
                    hints[SplitArchiveSelector.normalizeEntryPath(file)] = id
                }
            }
        }
        XapkManifest(
            metadata = SplitArchiveMetadata(
                packageName = obj.string("package_name") ?: obj.string("package"),
                versionCode = obj.string("version_code")?.toLongOrNull(),
                versionName = obj.string("version_name"),
                appName = obj.string("name") ?: obj.string("app_name")
            ),
            splitHints = hints
        )
    }.getOrNull()
}

/**
 * ZIP 读取与选择结果落盘。不要在主线程直接调用，调用方应切到 IO 调度器。
 */
object SplitArchiveReader {
    private const val MAX_METADATA_JSON_BYTES = 2L * 1024 * 1024

    /** 判断一个已下载文件是单 APK 还是含分卷的安装包容器（APKM / XAPK / APKS / 分卷 ZIP）。 */
    fun isSplitArchive(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            ZipFile(file).use { zip ->
                val names = zip.entries().asSequence()
                    .filter { !it.isDirectory }
                    .map { it.name }
                    .toList()
                val normalized = names.map { SplitArchiveSelector.normalizeEntryPath(it) }
                // 普通 APK 自身就是一个 ZIP：根目录有 AndroidManifest.xml，
                // 优先按单 APK 处理，避免被 assets 里同名的 manifest.json / info.json 误判。
                if (normalized.any { it == SplitArchiveSelector.ROOT_ANDROID_MANIFEST }) {
                    return@use false
                }
                val hasMarker = SplitArchiveSelector.hasContainerMarker(normalized, "info.json") ||
                    SplitArchiveSelector.hasContainerMarker(normalized, "manifest.json") ||
                    SplitArchiveSelector.hasContainerMarker(normalized, "toc.pb")
                if (hasMarker) return@use true
                val apkNames = names.filter { it.endsWith(".apk", ignoreCase = true) }
                if (apkNames.size < 2) return@use false
                val baseNames = apkNames.map {
                    it.substringAfterLast('/').lowercase(Locale.ROOT)
                }
                baseNames.any { it == "base.apk" } ||
                    baseNames.any {
                        it.startsWith("split_") || it.startsWith("config.") ||
                            it.contains(".config.") || it.contains("-master.apk")
                    }
            }
        }.getOrDefault(false)
    }

    fun readPlan(archive: File, profile: SplitDeviceProfile): SplitArchivePlan {
        try {
            ZipFile(archive).use { zip ->
                val allEntries = zip.entries().asSequence()
                    .map { SplitZipEntry(it.name, it.size, it.isDirectory) }
                    .toList()
                val fileEntries = allEntries.filter { !it.isDirectory }
                val format = SplitArchiveSelector.detectFormat(fileEntries.map { it.name }, archive.name)
                var metadata = SplitArchiveMetadata()
                var splitHints = emptyMap<String, String>()

                when (format) {
                    SplitArchiveFormat.APKM -> {
                        findEntry(fileEntries, "info.json")?.let { entry ->
                            readEntryText(zip, entry)?.let { text ->
                                metadata = SplitArchiveMetadataParser.parseApkmInfo(text)
                            }
                        }
                    }
                    SplitArchiveFormat.XAPK -> {
                        findEntry(fileEntries, "manifest.json")?.let { entry ->
                            readEntryText(zip, entry)?.let { text ->
                                SplitArchiveMetadataParser.parseXapkManifest(text)?.let { manifest ->
                                    metadata = manifest.metadata
                                    splitHints = manifest.splitHints
                                }
                            }
                        }
                    }
                    else -> Unit
                }

                val plan = SplitArchiveSelector.select(format, allEntries, profile, splitHints)
                    .copy(metadata = metadata)
                if (plan.selected.isEmpty()) {
                    throw SplitArchiveException("压缩包内没有可安装的 APK")
                }
                if (plan.selected.none { it.isBase }) {
                    throw SplitArchiveException("分卷包缺少 base APK")
                }
                return plan
            }
        } catch (e: SplitArchiveException) {
            throw e
        } catch (e: Exception) {
            throw SplitArchiveException(
                "分卷包解析失败：${e.message ?: e.javaClass.simpleName}",
                e
            )
        }
    }

    fun extract(
        archive: File,
        plan: SplitArchivePlan,
        outDir: File,
        namePrefix: String
    ): List<File> {
        if (!outDir.exists()) outDir.mkdirs()
        val result = ArrayList<File>(plan.selected.size)
        try {
            ZipFile(archive).use { zip ->
                val zipEntries = zip.entries().asSequence().associateBy { it.name }
                plan.selected.forEachIndexed { index, apk ->
                    val entry = zipEntries[apk.entryName]
                        ?: throw SplitArchiveException("分卷包缺少条目：${apk.entryName}")
                    val out = File(outDir, "$namePrefix-$index.apk")
                    try {
                        zip.getInputStream(entry).use { input ->
                            out.outputStream().use { output -> input.copyTo(output) }
                        }
                    } catch (e: Exception) {
                        runCatching { out.delete() }
                        throw e
                    }
                    if (!out.isFile || out.length() <= 0L) {
                        runCatching { out.delete() }
                        throw SplitArchiveException("分卷提取失败：${apk.entryName}")
                    }
                    result += out
                }
            }
            return result
        } catch (e: Throwable) {
            result.forEach { runCatching { it.delete() } }
            throw if (e is SplitArchiveException) {
                e
            } else {
                SplitArchiveException(
                    "分卷包解压失败：${e.message ?: e.javaClass.simpleName}",
                    e
                )
            }
        }
    }

    private fun findEntry(entries: List<SplitZipEntry>, basename: String): SplitZipEntry? {
        val normalizedNames = entries.map { SplitArchiveSelector.normalizeEntryPath(it.name) }
        return entries
            .filter { SplitArchiveSelector.isContainerMarker(it.name, basename, normalizedNames) }
            .minByOrNull { SplitArchiveSelector.normalizeEntryPath(it.name).count { ch -> ch == '/' } }
    }

    private fun readEntryText(zip: ZipFile, entry: SplitZipEntry): String? {
        if (entry.size > MAX_METADATA_JSON_BYTES) return null
        val zipEntry = zip.getEntry(entry.name) ?: return null
        return runCatching {
            zip.getInputStream(zipEntry).bufferedReader(Charsets.UTF_8).use { reader ->
                val builder = StringBuilder()
                val buffer = CharArray(4096)
                var total = 0
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_METADATA_JSON_BYTES) return@use null
                    builder.append(buffer, 0, read)
                }
                builder.toString()
            }
        }.getOrNull()
    }
}