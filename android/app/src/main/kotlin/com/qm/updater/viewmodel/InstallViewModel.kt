package com.qm.updater.viewmodel

import android.util.Log
import androidx.compose.ui.platform.UriHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qm.updater.R
import com.qm.updater.data.ui.ApkMirrorSource
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.AppInstallStatus
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.OfficialSource
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.OfficialResolvedInfo
import com.qm.updater.repository.OfficialResolvedStore
import com.qm.updater.util.Downloader
import com.qm.updater.util.InstallForegroundController
import com.qm.updater.util.InstallLog
import com.qm.updater.util.RootInstaller
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.SnackBar
import com.qm.updater.util.Stringer
import com.qm.updater.util.UpdatesNotification
import com.qm.updater.util.canSilentInstall
import com.qm.updater.util.silentInstall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File


/**
 * 安装流程基类。
 *
 * 与上游的差异：
 *  - 删除了 `installer.finish()` 这套「手动解锁」机制。上游的安装互斥锁需要在
 *    Activity 的 onActivityResult 里被动解锁，用户中途取消就永久锁死；现在互斥由
 *    SessionInstaller 内部用 Mutex + 超时保证，ViewModel 不再参与。
 *  - 所有失败统一收敛到 [InstallLog] 的 status 流（包括下载异常），
 *    UI 因此总能拿到失败原因，而不是「什么都没发生」。
 *  - 安装方式由 [Prefs.installMode] 决定，AUTO 会在有 Root 时走静默安装。
 */
abstract class InstallViewModel(
    private val downloader: Downloader,
    private val installer: SessionInstaller,
    private val prefs: Prefs,
    private val snackBar: SnackBar,
    private val stringer: Stringer,
    protected val installLog: InstallLog,
    private val notification: UpdatesNotification
) : ViewModel() {

    companion object {
        private const val TAG = "InstallViewModel"
    }

    init {
        subscribeToInstallStatus()
        subscribeToInstallProgress { onInstallProgress(it) }
    }

    /**
     * 安装入口。
     * ApkMirror 对下载有 Cloudflare 保护，直接抓取必然失败，因此仍交给浏览器打开。
     */
    fun install(update: AppUpdate, uriHandler: UriHandler) {
        if (update.source == ApkMirrorSource) {
            (update.link as? Link.Url)?.let { uriHandler.openUri(it.link) }
            return
        }
        viewModelScope.launch { performInstall(update) }
    }

    /** 顺序安装的单元：设置安装标记 -> 执行 -> 失败也走统一状态出口。 */
    /**
     * 安装中的 id → 应用名。
     *
     * 用来给安装结果提示填应用名：`install_success` / `install_failure` 两条文案
     * 都带 `%1$s` 占位符，之前取文案时**没有传参**，于是界面上直接显示
     * 字面量「%1$s 已安装」。
     */
    private val installingNames = java.util.concurrent.ConcurrentHashMap<Int, String>()

    protected suspend fun performInstall(update: AppUpdate) = withContext(Dispatchers.IO) {
        val displayName = update.name.ifBlank { update.packageName }
        installingNames[update.id] = displayName
        installLog.markStarted(update.id, displayName)
        InstallForegroundController.start(update.id, displayName)
        onInstallingChanged(update.id, true)
        try {
            installLink(update)
        } catch (cancelled: CancellationException) {
            // 协程被取消（页面退出 / 重复安装）不是失败，不能误报一条失败状态
            installLog.clearActive(update.id)
            InstallForegroundController.stop(update.id)
            throw cancelled
        } catch (t: Throwable) {
            Log.e(TAG, "安装 ${update.packageName} 失败。", t)
            // 统一走 status 流，保证 UI 只在一个地方处理结果
            installLog.emitStatus(
                AppInstallStatus(
                    success = false,
                    id = update.id,
                    snack = true,
                    message = t.message ?: t.javaClass.simpleName
                )
            )
        }
    }

    /**
     * 官网源 APK 下载后元数据解析与回填。
     *
     * - 非官网条目直接返回原包名，零额外开销；
     * - 官网条目始终校验下载文件确实是有效 APK，且真实包名与来源预设（若有）一致；
     * - 真实包名/版本/签名写入 [OfficialResolvedStore]，供签名弹窗、后续更新扫描使用；
     * - 返回可用于 `PackageInstaller.SessionParams.setAppPackageName` 的真实包名。
     */
    private fun resolveOfficialApkIfNeeded(update: AppUpdate, file: File): String {
        if (update.source != OfficialSource && !update.metadataPending) return update.packageName
        val info = installer.inspectApk(file)
            ?: throw IllegalStateException(stringer.get(R.string.official_invalid_apk))
        val expected = update.packageName.takeUnless { it.isBlank() || isSyntheticOfficialPackage(it) }.orEmpty()
        if (expected.isNotBlank() && expected != info.packageName) {
            throw IllegalStateException(
                stringer.get(R.string.official_package_mismatch, expected, info.packageName)
            )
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
        installingNames[update.id] = update.name.ifBlank { info.appName }.ifBlank { info.packageName }
        Log.i(
            TAG,
            "官网 APK 元数据解析完成：${info.packageName} ${info.versionName} (${info.versionCode}) " +
                "包名校验=${expected.ifBlank { "无预设" }} 签名=${info.signatureSha256.take(16)}…"
        )
        return info.packageName
    }

    private suspend fun installLink(update: AppUpdate) {
        when (val link = update.link) {
            Link.Empty -> throw IllegalStateException(stringer.get(R.string.no_download_link))

            is Link.Url -> if (prefs.canSilentInstall()) {
                // 前台安装：多线程分段加速 + 高优先级；校验/下载完成后交给 Root/Shizuku 静默通道
                val file = downloader.download(
                    link.link,
                    onProgress = { w, t -> notifyDownloadProgress(update, w, t) },
                    referer = link.referer,
                    // 来源提供摘要时校验文件完整性（应用宝 / F-Droid），不一致直接判安装失败
                    expectedSha256 = update.sha256,
                    foreground = true
                )
                val result = try {
                    // 官网源：安装前解析 APK 的真实包名/版本/签名并校验包名提示，回填元数据缓存
                    resolveOfficialApkIfNeeded(update, file)
                    prefs.silentInstall(listOf(file))
                } finally {
                    runCatching { file.delete() }
                }
                installLog.emitStatus(
                    AppInstallStatus(result.success, update.id, true, result.message.takeIf { !result.success })
                )
            } else {
                requireInstallPermission()
                // 非静默通道同样先走加速引擎下到缓存文件（含进度通知与 SHA-256 校验），
                // 再以文件流交给系统 PackageInstaller 会话；结束后自动清理临时文件。
                downloader.withDownloadedFile(
                    url = link.link,
                    onProgress = { w, t -> notifyDownloadProgress(update, w, t) },
                    referer = link.referer,
                    expectedSha256 = update.sha256,
                    foreground = true
                ) { file ->
                    val effectivePackage = resolveOfficialApkIfNeeded(update, file)
                    file.inputStream().use { stream ->
                        installer.install(update.id, effectivePackage, stream, file.length())
                    }
                }
            }

            is Link.Xapk -> if (prefs.canSilentInstall()) {
                downloader.withDownloadedFile(
                    url = link.link,
                    onProgress = { w, t -> notifyDownloadProgress(update, w, t) },
                    referer = link.referer,
                    foreground = true
                ) { file ->
                    installer.installXapk(update.id, update.packageName, file.inputStream(), file.length())
                }
            } else {
                throw IllegalStateException(stringer.get(R.string.xapk_requires_root))
            }

            is Link.Play -> {
                val files = link.getInstallFiles()
                if (files.isEmpty()) throw IllegalStateException(stringer.get(R.string.no_download_link))
                if (prefs.canSilentInstall()) {
                    // Play 给的是一组分卷 APK。静默通道同样能装多包
                    // （RootInstaller 的会话式分卷安装），不必再退回系统安装器弹窗。
                    val apks = files.map {
                        downloader.download(
                            it.url,
                            onProgress = { w, t -> notifyDownloadProgress(update, w, t) },
                            foreground = true
                        )
                    }
                    val result = try {
                        prefs.silentInstall(apks)
                    } finally {
                        apks.forEach { runCatching { it.delete() } }
                    }
                    installLog.emitStatus(
                        AppInstallStatus(result.success, update.id, true, result.message.takeIf { !result.success })
                    )
                } else {
                    requireInstallPermission()
                    val apks = files.map {
                        downloader.download(
                            it.url,
                            onProgress = { w, t -> notifyDownloadProgress(update, w, t) },
                            foreground = true
                        )
                    }
                    try {
                        val size = apks.sumOf { it.length() }.takeIf { it > 0L } ?: files.sumOf { it.size }
                        val streams = apks.map { it.inputStream() }
                        try {
                            installer.install(update.id, update.packageName, streams, size)
                        } finally {
                            streams.forEach { runCatching { it.close() } }
                        }
                    } finally {
                        apks.forEach { runCatching { it.delete() } }
                    }
                }
            }
        }
    }

    /** 未授予「安装未知应用」时拉起系统设置页并中断本次安装。 */
    private fun requireInstallPermission() {
        if (!installer.checkPermission()) {
            throw IllegalStateException(stringer.get(R.string.need_install_permission))
        }
    }

    private fun subscribeToInstallStatus() = installLog.status().onEach { status ->
        onInstallingChanged(status.id, false)
        // 收尾进度通知：成功移除，失败改写为带原因的失败通知
        notification.finishProgress(status.id, status.success, status.message)
        // 该安装项结束（成功/失败/取消），释放对应前台服务；并发安装由服务内部按集合计数
        InstallForegroundController.stop(status.id)
        if (status.snack) {
            val appName = installingNames.remove(status.id).orEmpty()
            // 两条文案都含 %1$s，必须传应用名；取不到名字时用不带占位符的兜底文案
            val base = when {
                appName.isBlank() && status.success -> stringer.get(R.string.install_done)
                appName.isBlank() -> stringer.get(R.string.install_failed)
                status.success -> stringer.get(R.string.install_success, appName)
                else -> stringer.get(R.string.install_failure, appName)
            }
            snackBar.snackBar(
                viewModelScope,
                status.message?.let { "$base · $it" } ?: base
            )
        }
        if (status.success) onInstalled(status.id) else onInstallFailed(status.id)
    }.launchIn(viewModelScope)

    private fun subscribeToInstallProgress(block: (AppInstallProgress) -> Unit) =
        installLog.progress().onEach { p ->
            // 安装阶段进度（系统会话写入 / Root 暂存）也同步到通知栏
            notification.showProgress(p.id, installingNames[p.id].orEmpty(), p.progress ?: 0L, p.total ?: -1L)
            block(p)
        }.launchIn(viewModelScope)

    /** 下载阶段进度 → 全局进度条 + 通知栏（未知总大小时显示不定进度条）。 */
    private fun notifyDownloadProgress(update: AppUpdate, written: Long, total: Long) {
        val safeTotal = total.takeIf { it > 0L }
        // 同时驱动列表卡片进度与底栏上方的全局进度条；
        // 通知栏由订阅 installLog.progress() 的 [subscribeToInstallProgress] 统一更新。
        installLog.emitProgress(AppInstallProgress(update.id, written, safeTotal))
        // 同步刷新前台服务通知，避免保活通知一直停在「未知进度」。
        InstallForegroundController.update(update.id, written, total)
    }

    /** 安装标记变化；子类据此更新对应列表项。 */
    protected abstract fun onInstallingChanged(id: Int, installing: Boolean)

    protected abstract fun onInstallProgress(progress: AppInstallProgress)

    /** 安装成功；默认实现是从列表中移除该项。 */
    protected abstract fun onInstalled(id: Int)

    /** 安装失败或取消。 */
    protected abstract fun onInstallFailed(id: Int)
}
