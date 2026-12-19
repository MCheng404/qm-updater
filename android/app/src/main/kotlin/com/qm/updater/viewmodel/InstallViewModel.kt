package com.qm.updater.viewmodel

import android.util.Log
import androidx.compose.ui.platform.UriHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qm.updater.R
import com.qm.updater.data.github.GitHubArtifactUrl
import com.qm.updater.data.ui.ApkMirrorSource
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.AppInstallStatus
import com.qm.updater.data.ui.GitHubSource
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.OfficialSource
import com.qm.updater.download.ApkMirrorChallengeException
import com.qm.updater.download.ApkMirrorResolveException
import com.qm.updater.download.DownloadControl
import com.qm.updater.download.DownloadPausedException
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.OfficialResolvedInfo
import com.qm.updater.repository.OfficialResolvedStore
import com.qm.updater.util.ApkCache
import com.qm.updater.util.AppLog
import com.qm.updater.util.Downloader
import com.qm.updater.util.InstallForegroundController
import com.qm.updater.util.InstallLog
import com.qm.updater.util.InstallMode
import com.qm.updater.util.RootInstaller
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.SnackBar
import com.qm.updater.util.SplitArchiveReader
import com.qm.updater.util.Stringer
import com.qm.updater.util.UpdatesNotification
import com.qm.updater.util.canSilentInstall
import com.qm.updater.util.silentInstall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private val notification: UpdatesNotification,
    private val cache: ApkCache
) : ViewModel() {

    companion object {
        private const val TAG = "InstallViewModel"
    }

    init {
        subscribeToInstallStatus()
        subscribeToInstallProgress { onInstallProgress(it) }
    }

    /**
     * 点击下载/安装的入口。
     *
     * 这里做三件「必须发生在点击那一瞬间」的事，任何一件挪到 IO 线程里都会让用户
     * 觉得按钮没反应：
     *  1. **去重**：同一应用的第二次点击直接给出提示，不再起第二个协程（重复下载既费流量，
     *     两个下载器还会抢同一份缓存目录）。
     *  2. **同步状态**：卡片立刻切成「安装中」、底栏全局进度条立即出现、前台服务先起来，
     *     保证用户点完切后台也不会被系统回收掉这次任务。
     *  3. 然后才切到 IO 做预检与下载；预检失败（无静默通道 / 缺安装权限）也会走统一的
     *     失败出口把上面这些状态收回来，不会卡在「安装中」。
     *
     * ApkMirror 默认优先在后台解析直链并直接下载安装；只有遇到 Cloudflare 人机认证时
     * 才回退到浏览器打开下载页。设置为「始终打开网页」时仍直接交给浏览器。
     */
    fun install(update: AppUpdate, uriHandler: UriHandler) {
        val id = update.id
        if (update.source == ApkMirrorSource && prefs.apkMirrorMode.get() == 2) {
            // 交给浏览器打开下载页：链接异常或没有可处理的 Activity 时不能因此崩溃。
            runCatching { linkUrl(update.link)?.let { uriHandler.openUri(it) } }
                .onFailure { Log.w(TAG, "打开 APKMirror 网页失败：${it.message}") }
            return
        }
        val displayName = update.name.ifBlank { update.packageName }
        if (!inFlight.add(id)) {
            snackBar.snackBar(viewModelScope, stringer.get(R.string.install_already_running, displayName))
            return
        }
        // 记录发起安装时的 UriHandler：APKMirror 直链失败需要回退浏览器时在主线程调用。
        if (update.source == ApkMirrorSource) {
            pendingUriHandlers[id] = uriHandler
        }
        // 暂停后点「继续」走的是同一条路径：inFlight 已在暂停时释放、.parts 半成品保留，
        // 重新发起下载会自动从断点续传；beginInstall 里会复位暂停标记。
        pausedIds.remove(id)
        beginInstall(update)
        // 使用 LAZY 启动，先把 Job 注册进 installJobs 再开始执行，
        // 避免协程在赋值前就结束导致 installJobs 残留已完成句柄的竞态。
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                performInstall(update)
            } finally {
                inFlight.remove(id)
                installJobs.remove(id)
                pendingUriHandlers.remove(id)
            }
        }
        installJobs[id] = job
        job.start()
    }

    /** 正在下载/安装的 update id，用于点击去重；安装结束（含失败/取消）后移除。 */
    private val inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    /** 每个进行中任务的协程句柄，用于「取消」时真正打断下载/等待。 */
    protected val installJobs = java.util.concurrent.ConcurrentHashMap<Int, kotlinx.coroutines.Job>()

    /** 每次下载尝试的暂停开关；进入安装阶段后移除（暂停只对下载阶段有意义）。 */
    private val controls = java.util.concurrent.ConcurrentHashMap<Int, DownloadControl>()

    /** 已暂停（半成品保留）的 update id。 */
    protected val pausedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    /** APKMirror 直链下载触发人机认证时，用于回退打开下载页的 UriHandler。 */
    private val pendingUriHandlers = java.util.concurrent.ConcurrentHashMap<Int, UriHandler>()

    /** 供子类在顺序安装时登记去重集合。 */
    protected fun markInFlight(id: Int): Boolean = inFlight.add(id)
    protected fun clearInFlight(id: Int) { inFlight.remove(id) }

    /**
     * 暂停下载：只置位暂停标记，引擎在下一个读写检查点抛出 [DownloadPausedException]，
     * 保留 `.parts` 分段文件并让任务自然结束。安装阶段（已下载完）调用无效。
     */
    fun pauseInstall(id: Int) {
        if (pausedIds.contains(id)) return
        controls[id]?.pause()
    }

    /** 暂停后继续：与重新点击安装等价，会从保留的分段文件续传。 */
    fun isPaused(id: Int): Boolean = pausedIds.contains(id)

    /**
     * 取消下载/安装。
     *
     * 与暂停的区别：取消会取消协程 -> 引擎 catch 到 CancellationException 后清掉 `.parts`
     * 与临时文件，并走统一状态出口把卡片、通知、前台服务全部复位。
     * 暂停态（协程已结束）下取消则直接本地复位，不产生任何下载残留。
     */
    fun cancelInstall(id: Int) {
        val job = installJobs.remove(id)
        if (job != null) {
            job.cancel()
            return
        }
        // 暂停态或已收尾：没有运行中的协程，直接复位界面状态
        pausedIds.remove(id)
        inFlight.remove(id)
        controls.remove(id)
        val name = installingNames.remove(id)
        installLog.clearActive(id)
        InstallForegroundController.stop(id)
        installLog.emitStatus(AppInstallStatus(false, id, snack = false, message = null))
        if (!name.isNullOrBlank()) {
            snackBar.snackBar(viewModelScope, stringer.get(R.string.install_cancel_done, name))
        }
    }

    /**
     * 同步的开始标记：必须在点击回调（主线程）里直接调用。
     *
     * 顺序也是刻意的：先写名字，再开全局进度条，再推进度 0%，最后通知列表 ——
     * 这样即便第一条进度帧马上被下一帧覆盖，UI 也不会出现「没有名字的进度条」。
     */
    protected fun beginInstall(update: AppUpdate) {
        val displayName = update.name.ifBlank { update.packageName }
        // 整段在点击回调（主线程）里同步执行，任何异常都不能冒泡成崩溃：
        // 之前「别人一点下载就闪退」有一部分就是这里的状态/前台服务初始化抛异常导致的。
        runCatching {
            installingNames[update.id] = displayName
            installLog.markStarted(
                id = update.id,
                appName = displayName,
                packageName = update.packageName,
                iconUri = update.iconUri,
                version = update.version
            )
            installLog.emitProgress(AppInstallProgress(update.id, 0L, null))
            controls[update.id] = DownloadControl()
            onInstallingChanged(update.id, true)
            onPausedChanged(update.id, false)
            onDownloadingChanged(update.id, true)
            InstallForegroundController.start(update.id, displayName)
        }.onFailure { Log.e(TAG, "初始化安装状态失败：${update.packageName}", it) }
    }

    /** 下载阶段结束（或直接命中缓存）进入安装阶段：此后不再允许暂停，只能取消。 */
    private fun markInstallStage(id: Int) {
        controls.remove(id)
        installLog.markInstalling(id)
        onDownloadingChanged(id, false)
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
        try {
            installLink(update)
        } catch (paused: DownloadPausedException) {
            // 暂停不是失败：半成品已保留，卡片也保持「进行中」状态，只是换成「继续」按钮。
            pausedIds.add(update.id)
            controls.remove(update.id)
            InstallForegroundController.stop(update.id)
            installLog.markPaused(update.id, true)
            onPausedChanged(update.id, true)
            onDownloadingChanged(update.id, true)
        } catch (cancelled: CancellationException) {
            // 用户点了「取消」：清掉进行中记录，并广播一条不弹失败提示的状态让 UI 复位。
            // 页面正常退出导致的取消同样走这里，重复调用 clearActive/stop 都是幂等的。
            pausedIds.remove(update.id)
            controls.remove(update.id)
            installLog.clearActive(update.id)
            InstallForegroundController.stop(update.id)
            installLog.emitStatus(AppInstallStatus(false, update.id, snack = false, message = null))
            throw cancelled
        } catch (challenge: ApkMirrorChallengeException) {
            Log.w(TAG, "ApkMirror 触发人机认证：${update.packageName}")
            pausedIds.remove(update.id)
            controls.remove(update.id)
            installLog.clearActive(update.id)
            InstallForegroundController.stop(update.id)
            // 先让界面复位（不弹失败条），再按设置决定是否在浏览器打开原下载页。
            installLog.emitStatus(AppInstallStatus(false, update.id, snack = false, message = null))
            val webUrl = linkUrl(update.link)
            val fallbackToWeb = prefs.apkMirrorMode.get() == 0 && !webUrl.isNullOrBlank()
            if (fallbackToWeb) {
                val handler = pendingUriHandlers[update.id]
                withContext(Dispatchers.Main) {
                    runCatching { handler?.openUri(webUrl!!) }
                }
                snackBar.snackBar(viewModelScope, stringer.get(R.string.apkmirror_opening_web))
            } else {
                installLog.emitStatus(
                    AppInstallStatus(
                        success = false,
                        id = update.id,
                        snack = true,
                        message = stringer.get(R.string.apkmirror_cloudflare_blocked)
                    )
                )
            }
        } catch (resolve: ApkMirrorResolveException) {
            Log.w(TAG, "ApkMirror 直链解析失败：${resolve.message}")
            pausedIds.remove(update.id)
            controls.remove(update.id)
            installLog.clearActive(update.id)
            InstallForegroundController.stop(update.id)
            installLog.emitStatus(
                AppInstallStatus(
                    success = false,
                    id = update.id,
                    snack = true,
                    message = stringer.get(R.string.apkmirror_resolve_failed)
                )
            )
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
    private suspend fun resolveOfficialApkIfNeeded(update: AppUpdate, file: File): String {
        if (update.source != OfficialSource && !update.metadataPending) return update.packageName
        // APK 解包与签名校验属于 CPU 密集型任务，绑定超大核/大核线程池
        val info = withContext(com.qm.updater.util.sched.QmScheduler.heavyDispatcher) {
            installer.inspectApk(file)
        } ?: throw IllegalStateException(stringer.get(R.string.official_invalid_apk))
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
        preflight(update)
        val displayName = installingNames[update.id] ?: update.name.ifBlank { update.packageName }
        val cacheKey = cacheKeyFor(update)
        val control = controls[update.id]
        when (val link = update.link) {
            Link.Empty -> throw IllegalStateException(stringer.get(R.string.no_download_link))

            is Link.Url -> {
                val cached = cacheKey?.let { cache.find(it) }
                val apks: List<File>
                var fromCache = false
                if (cached != null) {
                    apks = cached.files
                    fromCache = true
                    AppLog.log(TAG, "命中安装包缓存：${update.packageName} ${update.version} (${cached.files.size} 个文件)")
                    notifyDownloadProgress(update, cached.bytes, cached.bytes)
                } else {
                    val file = downloader.download(
                        link.link,
                        onProgress = { w, t -> notifyDownloadProgress(update, w, t) },
                        referer = link.referer,
                        // 来源提供摘要时校验文件完整性（应用宝 / F-Droid），不一致直接判安装失败
                        expectedSha256 = update.sha256,
                        foreground = true,
                        control = control
                    )
                    val entry = cacheOrKeep(cacheKey, listOf(file))
                    apks = entry?.files ?: listOf(file)
                    fromCache = entry != null
                }
                // 工作流渠道成功下载后记录产物 ID，避免版本号无法比较时反复提示同一 CI 构建。
                if (update.source == GitHubSource) {
                    GitHubArtifactUrl.parse(link.link)?.let { ref ->
                        prefs.markGithubWorkflowArtifactInstalled(update.packageName, ref.artifactId)
                    }
                }
                markInstallStage(update.id)
                try {
                    val file = apks.first()
                    val splitArchive = withContext(Dispatchers.IO) {
                        SplitArchiveReader.isSplitArchive(file)
                    }
                    if (splitArchive) {
                        // 下载地址返回的是 APKM / XAPK / 分卷 ZIP（例如直接链接到 .apkm），
                        // 不能按单 APK 解析，统一交给分卷安装管线。
                        AppLog.log(TAG, "检测到分卷安装包容器：${update.packageName} ${update.version}")
                        installer.installXapk(update.id, update.packageName, file.inputStream(), file.length(), displayName)
                    } else if (prefs.canSilentInstall()) {
                        // 官网源：安装前解析 APK 的真实包名/版本/签名并校验包名提示，回填元数据缓存
                        resolveOfficialApkIfNeeded(update, file)
                        val result = prefs.silentInstall(listOf(file))
                        installLog.emitStatus(
                            AppInstallStatus(result.success, update.id, true, result.message.takeIf { !result.success })
                        )
                    } else {
                        requireInstallPermission()
                        val effectivePackage = resolveOfficialApkIfNeeded(update, file)
                        file.inputStream().use { stream ->
                            installer.install(update.id, effectivePackage, stream, file.length(), displayName)
                        }
                    }
                } finally {
                    if (!fromCache) apks.forEach { runCatching { it.delete() } }
                }
            }

            is Link.Xapk -> {
                val cached = cacheKey?.let { cache.find(it) }
                val apks: List<File>
                var fromCache = false
                if (cached != null) {
                    apks = cached.files
                    fromCache = true
                    notifyDownloadProgress(update, cached.bytes, cached.bytes)
                } else {
                    val file = downloader.download(
                        link.link,
                        onProgress = { w, t -> notifyDownloadProgress(update, w, t) },
                        referer = link.referer,
                        foreground = true,
                        control = control,
                        preferApkMirrorBundle = true
                    )
                    val entry = cacheOrKeep(cacheKey, listOf(file))
                    apks = entry?.files ?: listOf(file)
                    fromCache = entry != null
                }
                markInstallStage(update.id)
                try {
                    val file = apks.first()
                    val splitArchive = withContext(Dispatchers.IO) {
                        SplitArchiveReader.isSplitArchive(file)
                    }
                    if (splitArchive) {
                        // 没有静默通道时也走系统会话安装：installXapk 内部会解包并按 base 在前的顺序提交
                        installer.installXapk(update.id, update.packageName, file.inputStream(), file.length(), displayName)
                    } else {
                        // 来源标记为分卷（APKMirror Bundle），但直链实际落到单 APK（页面同时提供普通 APK
                        // 按钮、或命中了旧版本单 APK 缓存）时，直接按普通 APK 安装，避免交给分卷解析器报错。
                        AppLog.log(TAG, "分卷链接实际下载到单 APK，按普通 APK 安装：${update.packageName} ${update.version}")
                        if (prefs.canSilentInstall()) {
                            val result = prefs.silentInstall(listOf(file))
                            installLog.emitStatus(
                                AppInstallStatus(result.success, update.id, true, result.message.takeIf { !result.success })
                            )
                        } else {
                            requireInstallPermission()
                            val effectivePackage = resolveOfficialApkIfNeeded(update, file)
                            file.inputStream().use { stream ->
                                installer.install(update.id, effectivePackage, stream, file.length(), displayName)
                            }
                        }
                    }
                } finally {
                    if (!fromCache) apks.forEach { runCatching { it.delete() } }
                }
            }

            is Link.Play -> {
                // base.apk 必须排在首位：部分 ROM 对分卷顺序敏感，顺序错了会直接 INSTALL_FAILED_INVALID_APK
                val files = link.getInstallFiles()
                    .sortedByDescending { it.name.contains("base", ignoreCase = true) }
                if (files.isEmpty()) throw IllegalStateException(stringer.get(R.string.no_download_link))

                // 缓存里分卷数量必须和本次一致才复用：不同版本 / 不同 ABI 切分数量会变，
                // 数量对不上就重下，否则会拿旧 split 拼出一个半残的安装包。
                val cached = cacheKey?.let { cache.find(it) }?.takeIf { it.files.size == files.size }
                val apks: List<File>
                var fromCache = false
                if (cached != null) {
                    apks = cached.files
                    fromCache = true
                    notifyDownloadProgress(update, cached.bytes, cached.bytes)
                } else {
                    // 多分卷逐个下载：任一分卷暂停/取消/失败时，已经下完的前几个分卷文件要删掉，
                    // 否则会在缓存目录里留下永远没人清理的孤儿文件（半成品分段由 PartStore 保留供续传）。
                    val completed = mutableListOf<File>()
                    val downloaded = try {
                        files.mapIndexed { index, installFile ->
                            val file = downloader.download(
                                installFile.url,
                                onProgress = { w, t ->
                                    // 多分卷进度按「已完成分卷字节 + 当前分卷已写字节 / 总分卷字节」汇总
                                    val doneBefore = files.take(index).sumOf { it.size }
                                    val allBytes = files.sumOf { it.size }
                                    if (allBytes > 0L) {
                                        notifyDownloadProgress(update, doneBefore + w, allBytes)
                                    } else {
                                        notifyDownloadProgress(update, w, t)
                                    }
                                },
                                foreground = true,
                                control = control
                            )
                            completed += file
                            file
                        }
                    } catch (t: Throwable) {
                        completed.forEach { runCatching { it.delete() } }
                        throw t
                    }
                    val entry = cacheOrKeep(cacheKey, downloaded)
                    apks = entry?.files ?: downloaded
                    fromCache = entry != null
                }
                markInstallStage(update.id)
                try {
                    if (prefs.canSilentInstall()) {
                        val result = prefs.silentInstall(apks)
                        installLog.emitStatus(
                            AppInstallStatus(result.success, update.id, true, result.message.takeIf { !result.success })
                        )
                    } else {
                        requireInstallPermission()
                        val size = apks.sumOf { it.length() }.takeIf { it > 0L } ?: files.sumOf { it.size }
                        val streams = apks.map { it.inputStream() }
                        try {
                            installer.install(update.id, update.packageName, streams, size, displayName)
                        } finally {
                            streams.forEach { runCatching { it.close() } }
                        }
                    }
                } finally {
                    if (!fromCache) apks.forEach { runCatching { it.delete() } }
                }
            }
        }
    }

    /**
     * 下载前的快速预检。
     *
     * 这些条件原来是在**下载完成之后**才检查的：用户等几分钟下完 100 MB，才被告知
     * 「没给安装权限」或「ADB 没连上」，既费流量又费时间。这里把它们提到最前面，
     * 不满足条件立刻失败，由统一状态出口把进度条收起来。
     */
    private suspend fun preflight(update: AppUpdate) {
        if (update.link is Link.Empty) throw IllegalStateException(stringer.get(R.string.no_download_link))
        val silent = prefs.canSilentInstall()
        if (!silent) {
            when (prefs.installMode.get()) {
                InstallMode.ADB -> throw IllegalStateException(stringer.get(R.string.install_error_no_adb))
                InstallMode.ROOT -> throw IllegalStateException(stringer.get(R.string.install_error_no_root))
            }
            // 会话安装需要「安装未知应用」：checkPermission 会顺手把系统设置页拉起来
            if (!installer.checkPermission()) {
                throw IllegalStateException(stringer.get(R.string.need_install_permission))
            }
        }
    }

    /**
     * 缓存键。
     *
     * 官方源条目的包名可能是 `official.` 占位、versionCode 为 0，这时 keyFor 会自动
     * 退回 URL 摘要 —— 同一链接重复下载仍能命中。
     */
    private fun cacheKeyFor(update: AppUpdate): String? {
        if (!prefs.apkCacheEnabled.get()) return null
        val url = when (val link = update.link) {
            is Link.Url -> link.link
            is Link.Xapk -> link.link
            is Link.Play -> ""
            Link.Empty -> ""
        }
        if (url.isBlank() && update.packageName.isBlank()) return null
        return cache.keyFor(update.packageName, update.versionCode, url)
    }

    /** 可交给浏览器打开的下载页地址（APK 直链与分卷包都保留原始下载页）。 */
    private fun linkUrl(link: Link): String? = when (link) {
        is Link.Url -> link.link
        is Link.Xapk -> link.link
        else -> null
    }

    /** 把下载结果放进缓存；失败则保持原路径（调用方按未命中处理并负责删除）。 */
    private fun cacheOrKeep(key: String?, files: List<File>): ApkCache.Entry? {
        if (key == null || !prefs.apkCacheEnabled.get()) return null
        return cache.store(key, files)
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
        // UpdatesViewModel 与 SearchViewModel 都继承自 InstallViewModel 并同时订阅同一条
        // 事件总线。只有发起该次安装的 ViewModel（installingNames 中有记录）才应弹提示，
        // 否则一次安装会弹出两条文案（另一条还会丢失应用名）。
        val appName = installingNames.remove(status.id)
        if (status.snack && appName != null) {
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
    }
        // 事件总线在 viewModelScope 里收集：收集器抛异常 = 应用崩溃，必须兜底。
        .catch { Log.e(TAG, "处理安装结束事件失败", it) }
        .launchIn(viewModelScope)

    override fun onCleared() {
        // 页面销毁（Activity finish / 进程内重建）时主动打断下载与安装等待，避免协程悬挂。
        installJobs.values.forEach { it.cancel() }
        installJobs.clear()
        controls.clear()
        super.onCleared()
    }

    private fun subscribeToInstallProgress(block: (AppInstallProgress) -> Unit) =
        installLog.progress().onEach { p ->
            // 安装阶段进度（系统会话写入 / Root 暂存）也同步到通知栏
            notification.showProgress(p.id, installingNames[p.id].orEmpty(), p.progress ?: 0L, p.total ?: -1L)
            block(p)
        }
        // 同上：通知栏 / 卡片进度回调抛异常不能让整个应用崩溃。
        .catch { Log.e(TAG, "处理安装进度事件失败", it) }
        .launchIn(viewModelScope)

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

    /** 暂停状态变化；子类据此在卡片上切换「暂停 / 继续」图标。 */
    protected abstract fun onPausedChanged(id: Int, paused: Boolean)

    /** 是否处于下载阶段（可暂停）；进入安装阶段后子类隐藏暂停按钮。 */
    protected abstract fun onDownloadingChanged(id: Int, downloading: Boolean)

    protected abstract fun onInstallProgress(progress: AppInstallProgress)

    /** 安装成功；默认实现是从列表中移除该项。 */
    protected abstract fun onInstalled(id: Int)

    /** 安装失败或取消。 */
    protected abstract fun onInstallFailed(id: Int)
}
