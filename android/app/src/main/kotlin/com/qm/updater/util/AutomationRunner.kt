package com.qm.updater.util

import android.content.Context
import android.util.Log
import com.qm.updater.R
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.ApkMirrorSource
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.OfficialSource
import com.qm.updater.data.ui.UpdateScan
import com.qm.updater.domain.AppGrouping
import com.qm.updater.prefs.IgnoredAppsStore
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.OfficialResolvedInfo
import com.qm.updater.repository.OfficialResolvedStore
import com.qm.updater.repository.UpdatesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 安卓端定时自动化执行器。
 *
 * 由 [com.qm.updater.worker.UpdatesWorker] 在后台调用，按 [Prefs.alarmAction] 执行：
 *  - 0 仅检查并通知（列出可更新应用）；
 *  - 1 自动下载到安装包缓存（下次打开应用点击更新可直接安装）；
 *  - 2 自动下载并安装：有 Root / Shizuku / 无线 ADB 静默通道时直接安装，
 *    没有静默通道时自动降级为下载并通知（后台无法替用户点系统安装确认框）。
 *
 * 结果写回 Prefs（lastAlarm*）供设置页「上次运行」展示；失败不会抛给 WorkManager，
 * 由 Worker 决定是否重试。
 */
object AutomationRunner {

    private const val TAG = "AutomationRunner"

    /**
     * 周期任务与「立即运行」使用不同的 unique work 名，可能同时被系统调度。
     * 同一个进程内串行执行，避免两轮自动化同时下载/安装同一批应用。
     */
    private val runLock = Mutex()

    data class Result(
        val found: Int,
        val downloaded: Int,
        val installed: Int,
        val failed: Int,
        val message: String = ""
    )

    private data class Prepared(
        val update: AppUpdate,
        val files: List<File>,
        val fromCache: Boolean
    )

    suspend fun run(
        context: Context,
        prefs: Prefs,
        repository: UpdatesRepository,
        downloader: Downloader,
        cache: ApkCache,
        installer: SessionInstaller,
        ignoredStore: IgnoredAppsStore,
        notification: UpdatesNotification
    ): Result = runLock.withLock {
        val action = prefs.alarmAction.get().coerceIn(0, 2)
        val now = System.currentTimeMillis()
        var found = 0
        var downloaded = 0
        var installed = 0
        var failed = 0
        var message = ""
        try {
            val scan = repository.updates().lastOrNull() ?: UpdateScan(emptyList(), 0)
            val ignoredPackages = ignoredStore.snapshot().toSet()
            val ignoredVersions = prefs.ignoredVersions.get().toSet()
            val grouped = scan.updates
                .filter { it.packageName !in ignoredPackages && it.id !in ignoredVersions }
                .groupBy { it.packageName }
                .values
                .mapNotNull { candidates -> AppGrouping.recommended(candidates) }
                .sortedBy { it.name.ifBlank { it.packageName }.lowercase() }
            found = grouped.size
            if (found == 0) {
                notification.cancelUpdateNotification()
                persist(prefs, now, found, 0, 0, 0, "")
                return Result(0, 0, 0, 0)
            }

            if (action == 0) {
                notification.showUpdateNotification(
                    found,
                    grouped.take(10).map { item ->
                        "${item.name.ifBlank { item.packageName }} ${item.oldVersion} → ${item.version}"
                    }
                )
                persist(prefs, now, found, 0, 0, 0, "")
                return Result(found, 0, 0, 0)
            }

            val silentAvailable = prefs.canSilentInstall()
            val fallbackNoSilent = action == 2 && !silentAvailable
            val effectiveAction = if (fallbackNoSilent) 1 else action
            if (effectiveAction == 1 && !prefs.apkCacheEnabled.get()) {
                // 跳过自动下载：缓存被关闭时下载完的文件无法保留，降级为通知更符合预期
                message = context.getString(R.string.automation_msg_cache_disabled)
                notification.showUpdateNotification(
                    found,
                    grouped.take(10).map { "${it.name.ifBlank { it.packageName }} ${it.oldVersion} → ${it.version}" }
                )
                persist(prefs, now, found, 0, 0, 0, message)
                return Result(found, 0, 0, 0, message)
            }

            val prepared = ArrayList<Prepared>()
            var skipped = 0
            grouped.forEachIndexed { index, update ->
                // APKMirror 直链可能触发 Cloudflare 人机认证、空链接无法下载：留给前台手动处理
                if (update.source == ApkMirrorSource || update.link is Link.Empty) {
                    skipped++
                    return@forEachIndexed
                }
                notification.showAutomationProgress(
                    index + 1, found, update.name.ifBlank { update.packageName }, 0L, -1L
                )
                try {
                    val item = downloadForUpdate(context, prefs, update, downloader, cache, notification, index + 1, found)
                    if (effectiveAction == 1) {
                        if (item.fromCache) {
                            downloaded++
                        } else {
                            // 缓存关闭/写入失败：自动下载无法复用，清理临时文件并按失败计
                            item.files.forEach { runCatching { it.delete() } }
                            failed++
                        }
                    } else {
                        downloaded++
                        prepared += item
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    failed++
                    Log.w(TAG, "自动下载失败：${update.packageName} ${update.version} · ${t.message}", t)
                    AppLog.log(TAG, "自动下载失败：${update.packageName} · ${t.message ?: t.javaClass.simpleName}")
                }
            }

            if (effectiveAction == 2) {
                prepared.forEachIndexed { index, item ->
                    val update = item.update
                    val displayName = update.name.ifBlank { update.packageName }
                    notification.showAutomationProgress(index + 1, prepared.size, displayName, 0L, -1L)
                    var success = false
                    var detail = ""
                    try {
                        withContext(Dispatchers.IO) {
                            val files = item.files
                            if (files.size == 1 && !SplitArchiveReader.isSplitArchive(files.first())) {
                                val file = files.first()
                                val effectivePackage = resolveOfficialIfNeeded(prefs, installer, update, file)
                                if (effectivePackage.isBlank()) {
                                    // 官网条目解析后的真实包名，仅用于校验，静默安装直接传文件
                                }
                                val result = prefs.silentInstall(listOf(file))
                                success = result.success
                                detail = result.message
                            } else if (files.size == 1) {
                                val file = files.first()
                                success = installer.installXapk(
                                    update.id,
                                    update.packageName,
                                    file.inputStream(),
                                    file.length(),
                                    displayName
                                )
                            } else {
                                val result = prefs.silentInstall(files)
                                success = result.success
                                detail = result.message
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (t: Throwable) {
                        success = false
                        detail = t.message ?: t.javaClass.simpleName
                        Log.w(TAG, "自动安装失败：${update.packageName} · $detail", t)
                    } finally {
                        if (!item.fromCache) item.files.forEach { runCatching { it.delete() } }
                    }
                    if (success) {
                        installed++
                        AppLog.log(TAG, "自动安装成功：${update.packageName} ${update.version}")
                    } else {
                        failed++
                        AppLog.log(TAG, "自动安装失败：${update.packageName} · ${detail.ifBlank { "未知原因" }}")
                    }
                }
            }

            val summary = buildString {
                append(context.getString(R.string.notification_auto_done_summary, found, downloaded, installed))
                if (failed > 0) append(context.getString(R.string.notification_auto_failed_suffix, failed))
                if (skipped > 0) append(context.getString(R.string.notification_auto_manual_suffix, skipped))
            }
            val fullMessage = buildString {
                append(summary)
                if (fallbackNoSilent) {
                    append("\n")
                    append(context.getString(R.string.automation_msg_no_silent))
                }
                if (effectiveAction == 2 && prepared.isEmpty() && skipped > 0) {
                    append("\n")
                    append(context.getString(R.string.automation_msg_all_manual))
                }
            }
            if (failed > 0) {
                notification.finishAutomation(
                    context.getString(R.string.notification_auto_done_with_failure),
                    fullMessage
                )
            } else {
                notification.finishAutomation(
                    context.getString(R.string.notification_auto_done_title),
                    fullMessage
                )
            }
            persist(prefs, now, found, downloaded, installed, failed, fullMessage)
            return Result(found, downloaded, installed, failed, fullMessage)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.e(TAG, "自动化任务失败", t)
            message = t.message ?: t.javaClass.simpleName
            persist(prefs, now, found, downloaded, installed, failed + 1, message)
            throw t
        }
    }

    private suspend fun downloadForUpdate(
        context: Context,
        prefs: Prefs,
        update: AppUpdate,
        downloader: Downloader,
        cache: ApkCache,
        notification: UpdatesNotification,
        order: Int,
        total: Int
    ): Prepared {
        val displayName = update.name.ifBlank { update.packageName }
        val cacheKey = if (prefs.apkCacheEnabled.get()) cacheKeyFor(update, cache) else null
        when (val link = update.link) {
            Link.Empty -> throw IllegalStateException(context.getString(R.string.no_download_link))

            is Link.Url -> {
                val cached = cacheKey?.let { cache.find(it) }?.takeIf { it.files.size == 1 }
                if (cached != null) {
                    notification.showAutomationProgress(order, total, displayName, cached.bytes, cached.bytes)
                    return Prepared(update, cached.files, fromCache = true)
                }
                val file = downloader.download(
                    link.link,
                    onProgress = throttledProgress(notification, order, total, displayName),
                    referer = link.referer,
                    expectedSha256 = update.sha256,
                    foreground = false
                )
                val entry = cacheKey?.let { cache.store(it, listOf(file)) }
                return Prepared(update, entry?.files ?: listOf(file), fromCache = entry != null)
            }

            is Link.Xapk -> {
                val cached = cacheKey?.let { cache.find(it) }?.takeIf { it.files.size == 1 }
                if (cached != null) {
                    notification.showAutomationProgress(order, total, displayName, cached.bytes, cached.bytes)
                    return Prepared(update, cached.files, fromCache = true)
                }
                val file = downloader.download(
                    link.link,
                    onProgress = throttledProgress(notification, order, total, displayName),
                    referer = link.referer,
                    foreground = false,
                    preferApkMirrorBundle = true
                )
                val entry = cacheKey?.let { cache.store(it, listOf(file)) }
                return Prepared(update, entry?.files ?: listOf(file), fromCache = entry != null)
            }

            is Link.Play -> {
                val files = link.getInstallFiles()
                    .sortedByDescending { it.name.contains("base", ignoreCase = true) }
                if (files.isEmpty()) throw IllegalStateException(context.getString(R.string.no_download_link))
                val cached = cacheKey?.let { cache.find(it) }?.takeIf { it.files.size == files.size }
                if (cached != null) {
                    notification.showAutomationProgress(order, total, displayName, cached.bytes, cached.bytes)
                    return Prepared(update, cached.files, fromCache = true)
                }
                val completed = ArrayList<File>()
                val allBytes = files.sumOf { it.size }
                val downloaded = try {
                    files.mapIndexed { index, installFile ->
                        val doneBefore = files.take(index).sumOf { it.size }
                        val file = downloader.download(
                            installFile.url,
                            onProgress = { w, t ->
                                if (allBytes > 0L) {
                                    notification.showAutomationProgress(order, total, displayName, doneBefore + w, allBytes)
                                } else {
                                    notification.showAutomationProgress(order, total, displayName, w, t)
                                }
                            },
                            foreground = false
                        )
                        completed += file
                        file
                    }
                } catch (t: Throwable) {
                    completed.forEach { runCatching { it.delete() } }
                    throw t
                }
                val entry = cacheKey?.let { cache.store(it, downloaded) }
                return Prepared(update, entry?.files ?: downloaded, fromCache = entry != null)
            }
        }
    }

    private fun throttledProgress(
        notification: UpdatesNotification,
        order: Int,
        total: Int,
        displayName: String
    ): (Long, Long) -> Unit {
        var lastAt = 0L
        var lastPercent = -1
        return { written, bytesTotal ->
            val now = System.currentTimeMillis()
            val pct = if (bytesTotal > 0L) ((written * 100) / bytesTotal).toInt() else -1
            if (now - lastAt >= 250L || written >= bytesTotal || pct != lastPercent) {
                lastAt = now
                lastPercent = pct
                notification.showAutomationProgress(order, total, displayName, written, bytesTotal)
            }
        }
    }

    /** 与 InstallViewModel 的缓存键规则保持一致（包名 + versionCode，缺失时回退 URL 摘要）。 */
    private fun cacheKeyFor(update: AppUpdate, cache: ApkCache): String? {
        val (url, pkgOrBlank) = when (val link = update.link) {
            is Link.Url -> link.link to update.packageName
            is Link.Xapk -> link.link to update.packageName
            is Link.Play -> "" to update.packageName
            Link.Empty -> return null
        }
        if (url.isBlank() && pkgOrBlank.isBlank()) return null
        return cache.keyFor(update.packageName, update.versionCode, url)
    }

    /** 官网源 APK 下载后解析真实包名/版本/签名并回填缓存；与界面安装路径保持一致。 */
    private fun resolveOfficialIfNeeded(
        prefs: Prefs,
        installer: SessionInstaller,
        update: AppUpdate,
        file: File
    ): String {
        if (update.source != OfficialSource && !update.metadataPending) return update.packageName
        val info = installer.inspectApk(file) ?: throw IllegalStateException("官网下载的文件不是有效的 APK")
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
        return info.packageName
    }

    private fun persist(
        prefs: Prefs,
        at: Long,
        found: Int,
        downloaded: Int,
        installed: Int,
        failed: Int,
        message: String
    ) {
        prefs.lastAlarmRunAt.put(at)
        prefs.lastAlarmFound.put(found)
        prefs.lastAlarmDownloaded.put(downloaded)
        prefs.lastAlarmInstalled.put(installed)
        prefs.lastAlarmFailed.put(failed)
        prefs.lastAlarmMessage.put(message)
        AppLog.log(
            TAG,
            "自动化完成：发现 $found，下载 $downloaded，安装 $installed，失败 $failed" +
                if (message.isNotBlank()) " · $message" else ""
        )
    }
}