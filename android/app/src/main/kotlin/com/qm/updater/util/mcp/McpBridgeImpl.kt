package com.qm.updater.util.mcp

import android.content.Context
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.BuiltInSource
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.OfficialSource
import com.qm.updater.data.ui.UpdateScan
import com.qm.updater.domain.AppGrouping
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.OfficialResolvedInfo
import com.qm.updater.repository.OfficialResolvedStore
import com.qm.updater.repository.UpdatesRepository
import com.qm.updater.util.ApkInspector
import com.qm.updater.util.AppLog
import com.qm.updater.util.canSilentInstall
import com.qm.updater.util.silentInstall
import com.qm.updater.util.Downloader
import com.qm.updater.util.InstallForegroundController
import com.qm.updater.util.RootInstaller
import com.qm.updater.util.RootShell
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.SplitArchiveReader
import com.qm.updater.util.isRootInstall
import com.qm.updater.util.isSystemApp
import com.qm.updater.util.filterVersionTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * [McpBridge] 的数据层实现。
 *
 * 这里刻意**不复用 ViewModel**：ViewModel 的生命周期绑在界面上，而 MCP 服务可能在
 * 没有任何界面时运行（后台被 Agent 调用）。因此直接依赖仓库与安装原语，
 * 安装分支的判断逻辑与 `InstallViewModel` 保持一致（Root 优先 → 否则走系统安装会话）。
 */
class McpBridgeImpl(
    private val context: Context,
    private val updatesRepository: UpdatesRepository,
    private val downloader: Downloader,
    private val installer: SessionInstaller,
    private val prefs: Prefs
) : McpBridge {

    /** 串行化扫描：Agent 可能连续调 list_updates 与 scan_updates，没必要跑两遍。 */
    private val scanMutex = Mutex()

    /** 最近一次扫描得到的候选，按包名索引 —— install 需要从中取出真正的 Link。 */
    private val lastCandidates = ConcurrentHashMap<String, List<AppUpdate>>()

    override suspend fun listUpdates(): McpListResult {
        val scan = runScan()
        val groups = scan.updates.groupBy { it.packageName }
        val items = groups.map { (pkg, candidates) ->
            // 推荐来源交给 domain 层判定，与界面用完全相同的规则。
            // 此前这里自成一套（只按 versionCode + 版本名，与界面的三级比较器不同），
            // 会导致同一个应用「界面推荐的来源」与「MCP 报告的推荐来源」对不上。
            val best = AppGrouping.recommended(candidates) ?: candidates.first()
            McpAppUpdate(
                name = best.name.ifEmpty { pkg },
                packageName = pkg,
                installedVersion = best.oldVersion.ifEmpty { "?" },
                targetVersion = best.version,
                sources = candidates.map { it.source.name }.distinct(),
                recommendedSource = best.source.name,
                systemApp = context.isSystemApp(pkg)
            )
        }.sortedBy { it.name.lowercase() }

        AppLog.log("McpBridge", "list_updates：检查 " + scan.scannedApps + " 个应用，发现 " + items.size + " 个可更新")
        return McpListResult(scan.scannedApps, items.size, items)
    }

    override suspend fun scanUpdates(): McpScanSummary {
        val scan = runScan()
        val grouped = scan.updates.map { it.packageName }.distinct().size
        AppLog.log("McpBridge", "scan_updates：检查 " + scan.scannedApps + " 个应用，发现 " + grouped + " 个可更新")
        return McpScanSummary(scan.scannedApps, grouped)
    }

    private suspend fun runScan(): UpdateScan = scanMutex.withLock {
        // 取最后一次发射：扫描是渐进式 emit，只有最后一次才包含全部来源的结果
        val result = updatesRepository.updates().lastOrNull()
            ?: UpdateScan(emptyList(), 0)
        lastCandidates.clear()
        result.updates.groupBy { it.packageName }.forEach { (pkg, list) ->
            lastCandidates[pkg] = list
        }
        result
    }

    override suspend fun install(packageName: String, source: String?): McpInstallResult {
        val candidates = lastCandidates[packageName]
            ?: runScan().let { lastCandidates[packageName] }
            ?: return McpInstallResult(false, "未在待更新列表中找到该应用：$packageName。请先调用 list_updates。")

        val target = if (source.isNullOrBlank()) {
            // 与 list_updates 报告的 recommendedSource 保持同一判定规则
            AppGrouping.recommended(candidates) ?: candidates.first()
        } else {
            candidates.firstOrNull { it.source.name.equals(source, ignoreCase = true) }
                ?: return McpInstallResult(
                    false,
                    "来源 $source 对 $packageName 不可用。可用来源：" +
                        candidates.joinToString("、") { it.source.name }
                )
        }

        AppLog.log("McpBridge", "install：$packageName → " + target.version + "（来源 " + target.source.name + "）")
        // 无界面场景也要拉起前台服务，避免后台下载/安装被系统回收；结束后按 id 释放。
        InstallForegroundController.start(target.id, target.name)
        return try {
            installLink(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            AppLog.log("McpBridge", "install 失败：$packageName · " + (t.message ?: t.javaClass.simpleName))
            McpInstallResult(false, t.message ?: t.javaClass.simpleName)
        } finally {
            InstallForegroundController.stop(target.id)
        }
    }

    /** 与 InstallViewModel 的分支保持一致：Root 优先，否则走系统安装会话。 */
    private suspend fun installLink(update: AppUpdate): McpInstallResult = when (val link = update.link) {
        Link.Empty -> McpInstallResult(false, "该来源没有提供下载地址")

        is Link.Url -> if (prefs.canSilentInstall()) {
            // 后台安装：同样走多线程分段加速，但使用低优先级，不抢占前台交互式安装
            val file = downloader.download(link.link, referer = link.referer, expectedSha256 = update.sha256, foreground = false)
            try {
                val splitArchive = withContext(Dispatchers.IO) { SplitArchiveReader.isSplitArchive(file) }
                if (splitArchive) {
                    val ok = installer.installXapk(
                        update.id,
                        update.packageName,
                        file.inputStream(),
                        file.length(),
                        update.name
                    )
                    McpInstallResult(ok, if (ok) "分卷包安装成功" else "分卷包安装失败，详情见设备上的提示")
                } else {
                    resolveOfficialPackageIfNeeded(update, file)
                    val result = prefs.silentInstall(listOf(file))
                    McpInstallResult(result.success, if (result.success) "Root 静默安装成功" else result.message)
                }
            } finally {
                runCatching { file.delete() }
            }
        } else {
            if (!installer.checkPermission()) {
                // 无界面场景下只能明确告知，让 Agent/用户去授权
                return McpInstallResult(false, "缺少「安装未知应用」权限，请在设备上授予后重试")
            }
            val ok = downloader.withDownloadedFile(
                url = link.link,
                referer = link.referer,
                expectedSha256 = update.sha256,
                foreground = false
            ) { file ->
                val splitArchive = withContext(Dispatchers.IO) { SplitArchiveReader.isSplitArchive(file) }
                if (splitArchive) {
                    installer.installXapk(
                        update.id,
                        update.packageName,
                        file.inputStream(),
                        file.length(),
                        update.name
                    )
                } else {
                    val effectivePackage = resolveOfficialPackageIfNeeded(update, file)
                    file.inputStream().use { stream ->
                        installer.install(update.id, effectivePackage, stream, file.length(), update.name)
                    }
                }
            }
            McpInstallResult(ok, if (ok) "安装成功" else "安装被取消或失败，详情见设备上的提示")
        }

        is Link.Xapk -> {
            if (!prefs.canSilentInstall() && !installer.checkPermission()) {
                return McpInstallResult(false, "缺少「安装未知应用」权限，请在设备上授予后重试")
            }
            var singleFallback = false
            // 不论有没有静默通道都走 installXapk：内部先解包，静默可用则 pm install，
            // 否则按 base 在前的顺序交给系统安装会话（以前无 root 时这里直接失败）。
            // 来源标记为 Bundle 时要求 APKMirror 解析器优先 Bundle 按钮；若实际只拿到单 APK
            // （页面同时给出普通 APK 按钮或旧缓存），按普通 APK 安装，避免分卷解析器报错。
            val ok = downloader.withDownloadedFile(
                url = link.link,
                referer = link.referer,
                foreground = false,
                preferApkMirrorBundle = true
            ) { file ->
                val splitArchive = withContext(Dispatchers.IO) { SplitArchiveReader.isSplitArchive(file) }
                if (splitArchive) {
                    installer.installXapk(update.id, update.packageName, file.inputStream(), file.length(), update.name)
                } else {
                    singleFallback = true
                    AppLog.log("McpBridge", "分卷链接实际下载到单 APK，按普通 APK 安装：${update.packageName} ${update.version}")
                    if (prefs.canSilentInstall()) {
                        val result = prefs.silentInstall(listOf(file))
                        if (!result.success) {
                            throw IllegalStateException(result.message.takeIf { it.isNotBlank() } ?: "静默安装失败")
                        }
                        true
                    } else {
                        val effectivePackage = resolveOfficialPackageIfNeeded(update, file)
                        file.inputStream().use { stream ->
                            installer.install(update.id, effectivePackage, stream, file.length(), update.name)
                        }
                    }
                }
            }
            McpInstallResult(
                ok,
                when {
                    !ok -> "分卷包安装失败，详情见设备上的提示"
                    singleFallback -> "安装成功"
                    else -> "分卷包（xapk/apkm）安装成功"
                }
            )
        }

        is Link.Play -> {
            val files = link.getInstallFiles()
                .sortedByDescending { it.name.contains("base", ignoreCase = true) }
            if (files.isEmpty()) return McpInstallResult(false, "Play 来源未返回任何安装文件")
            if (prefs.canSilentInstall()) {
                // 与界面侧保持一致：有静默通道就静默装，不弹系统安装器
                val apks = files.map { downloader.download(it.url, foreground = false) }
                val result = try {
                    prefs.silentInstall(apks)
                } finally {
                    apks.forEach { runCatching { it.delete() } }
                }
                return McpInstallResult(
                    result.success,
                    if (result.success) "静默安装成功" else result.message
                )
            }
            if (!installer.checkPermission()) {
                return McpInstallResult(false, "缺少「安装未知应用」权限，请在设备上授予后重试")
            }
            val apks = files.map { downloader.download(it.url, foreground = false) }
            val ok = try {
                val size = apks.sumOf { it.length() }.takeIf { it > 0L } ?: files.sumOf { it.size }
                val streams = apks.map { it.inputStream() }
                try {
                    installer.install(update.id, update.packageName, streams, size, update.name)
                } finally {
                    streams.forEach { runCatching { it.close() } }
                }
            } finally {
                apks.forEach { runCatching { it.delete() } }
            }
            McpInstallResult(ok, if (ok) "安装成功" else "安装被取消或失败")
        }
    }

    /** 后台安装官网源 APK 时同样解析真实包名/版本/签名并回填缓存，返回真实包名。 */
    private fun resolveOfficialPackageIfNeeded(update: AppUpdate, file: File): String {
        if (update.source != OfficialSource && !update.metadataPending) return update.packageName
        val info = ApkInspector(context).inspect(file)
            ?: throw IllegalStateException("官网下载的文件不是有效的 APK")
        val expected = update.packageName.takeUnless { it.isBlank() || isSyntheticOfficialPackage(it) }.orEmpty()
        if (expected.isNotBlank() && expected != info.packageName) {
            throw IllegalStateException("官网 APK 包名不匹配：期望 $expected，实际 ${info.packageName}")
        }
        OfficialResolvedStore(prefs).put(
            update.officialUrl,
            OfficialResolvedInfo(
                packageName = info.packageName,
                versionName = info.versionName,
                versionCode = info.versionCode,
                signatureSha256 = info.signatureSha256,
                appName = info.appName,
                resolvedAt = System.currentTimeMillis(),
                apkSize = file.length()
            )
        )
        AppLog.log(
            "McpBridge",
            "官网 APK 元数据解析完成：" + info.packageName + " " + info.versionName + " (" + info.versionCode + ")"
        )
        return info.packageName
    }

    // ------------------------------------------------------------------ 来源开关

    /**
     * 来源名 → 偏好项。名称与 `data/ui/Source.kt` 里定义的一致 ——
     * MCP 对外暴露的就是这些名字（list_updates 的 sources 字段也用它们）。
     */
    private fun sourceToggles(): List<Triple<String, () -> Boolean, (Boolean) -> Unit>> =
        BuiltInSource.entries.map { source ->
            Triple(
                source.source.name,
                { source.isEnabled(prefs) },
                { enabled -> source.setEnabled(prefs, enabled) }
            )
        }

    override fun sources(): List<McpSource> =
        sourceToggles().map { McpSource(it.first, it.second()) }

    override fun setSourceEnabled(name: String, enabled: Boolean): Boolean {
        val entry = sourceToggles().firstOrNull { it.first.equals(name, ignoreCase = true) }
            ?: return false
        entry.third(enabled)
        AppLog.log("McpBridge", "来源 " + entry.first + (if (enabled) " 已启用" else " 已停用"))
        return true
    }

    override suspend fun rootStatus(): McpRootStatus {
        val available = RootShell.isAvailable(force = true)
        val probe = RootShell.lastProbe
        // 把探测原始输出一并交给 Agent —— 失败原因（未授权 / 无 su / 拿到的 shell 不是 root）
        // 只有从这里才看得出来，比只回一个 false 有用得多
        val detail = if (probe == null) {
            "（尚未探测）"
        } else {
            "via=" + probe.via +
                "; stdout=" + probe.stdout.trim() +
                "; stderr=" + probe.stderr.trim() +
                (probe.error?.let { "; error=" + it } ?: "")
        }
        AppLog.log("McpBridge", "rootStatus：available=" + available + " · " + detail)
        return McpRootStatus(available, detail)
    }

    override fun recentLogs(limit: Int): List<String> = AppLog.recent(limit)
}
