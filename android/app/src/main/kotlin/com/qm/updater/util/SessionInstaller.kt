package com.qm.updater.util

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_MUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import com.qm.updater.BuildConfig
import com.qm.updater.R
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.AppInstallStatus
import com.qm.updater.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.minutes

/**
 * APK 安装器。
 *
 * === 相对上游的修复 ===
 *
 * 【P0】用户取消确认框后永久卡死
 *   上游把「终结信号」寄托在 `PendingIntent` 广播上：只有 STATUS_SUCCESS / STATUS_FAILURE
 *   才 resume 协程并释放锁。但 PackageInstaller 在用户点「取消」时**不会**发送终结广播，
 *   只回调 `SessionCallback.onFinished(sessionId, false)`，而上游的 onFinished 里什么也没做。
 *   结果：continuation 永不 resume → ViewModel 中 isInstalling 永为 true（一直转圈），
 *   且安装互斥锁永不释放 → 之后所有安装都卡在 lock() 上，安装确认界面再也拉不起来。
 *
 *   修复：以 `onFinished` 作为权威终结信号、状态广播作为补充，两者汇聚到同一个幂等的
 *   `finishWith()`；并额外增加「会话看门狗」（会话消失即视为终结），消除全部挂死路径。
 *
 * 【P0】缺失的 EXTRA_STATUS 被误判为 STATUS_SUCCESS
 *   `Bundle.getInt(key)` 在 key 不存在时返回 0，而 `PackageInstaller.STATUS_SUCCESS == 0`。
 *   上游没做 containsKey 判断，任何缺少该 extra 的广播都会被当成「安装成功」。
 *
 * 【P1】root 安装读取应用私有目录必然失败（见 RootInstaller）
 *
 * 【P1】xapk 安装：未忽略大小写、未把 base.apk 排前、未支持 root、异常路径下临时文件泄漏。
 */
class SessionInstaller(
    private val context: Context,
    private val installLog: InstallLog,
    private val prefs: Prefs
) {
    private val apkInspector by lazy { ApkInspector(context) }

    /** 安装前解析离线 APK 的真实包名/版本/签名（官网源等下载前未知元数据的场景）。 */
    fun inspectApk(file: File): ApkArchiveInfo? = apkInspector.inspect(file)
    companion object {
        const val INSTALL_ACTION = "installAction"
        private const val TAG = "SessionInstaller"

        /** 用户确认框最长等待时长，兜底防止未知 ROM 行为把协程挂死。 */
        private val INSTALL_TIMEOUT = 30.minutes

        /** 看门狗轮询间隔。 */
        private const val WATCHDOG_INTERVAL_MS = 1_500L
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /** 串行化会话安装（PackageInstaller 同一时刻只应有一个前台会话）。 */
    private val sessionLock = Mutex()

    /** 僵尸会话清理只执行一次，且放到 IO 线程，避免构造单例时在主线程做 IPC。 */
    private val cleanupDone = java.util.concurrent.atomic.AtomicBoolean(false)

    private suspend fun cleanupStaleSessionsOnce() = withContext(Dispatchers.IO) {
        if (!cleanupDone.compareAndSet(false, true)) return@withContext
        // 清理上次进程遗留的僵尸会话，否则 createSession 可能因配额耗尽而失败
        runCatching {
            val installer = context.packageManager.packageInstaller
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        }
    }

    suspend fun install(
        id: Int,
        packageName: String,
        stream: InputStream,
        size: Long = -1L,
        label: String? = null
    ) = install(id, packageName, listOf(stream), size, label)

    /**
     * 系统会话安装。
     *
     * [label] 是**修复「安装器显示 N/A」的关键**：`SessionParams.setAppLabel` 不设时，
     * 系统安装器（尤其分卷 / 增量安装）拿不到应用名，就直接显示 N/A。
     * 分卷场景不能指望它从 base.apk 里读——写入顺序、时机都不保证。
     */
    suspend fun install(
        id: Int,
        packageName: String,
        streams: List<InputStream>,
        size: Long = -1L,
        label: String? = null
    ): Boolean = sessionLock.withLock {
        withContext(Dispatchers.IO) {
            cleanupStaleSessionsOnce()
            installSession(id, packageName, streams, size, label)
        }
    }

    @SuppressLint("RequestInstallPackagesPolicy")
    private suspend fun installSession(
        id: Int,
        packageName: String,
        streams: List<InputStream>,
        size: Long,
        label: String?
    ): Boolean {
        val packageInstaller = context.packageManager.packageInstaller
        val action = "$INSTALL_ACTION.$id"

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 24) params.setAppPackageName(packageName)
        // 应用名：不设会在系统安装器里显示 N/A（分卷安装几乎必现）
        if (!label.isNullOrBlank()) params.setAppLabel(label)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
        }
        // 显式声明体积，避免部分 ROM 使用默认配额导致大包安装失败
        if (size > 0L) params.setSize(size)

        val currentSessionId = packageInstaller.createSession(params)
        Log.i(TAG, "createSession id=$currentSessionId package=$packageName size=$size")

        val terminal = CompletableDeferred<Boolean>()
        val failureReason = AtomicReference<String?>(null)
        val userActionRequested = CompletableDeferred<Unit>()

        /** 幂等的终结入口：广播与 SessionCallback 谁先到谁生效。 */
        fun finishWith(success: Boolean, reason: String? = null) {
            if (reason != null) failureReason.compareAndSet(null, reason)
            terminal.complete(success)
        }

        // ---- 权威终结信号：会话回调（用户取消时只有这里会收到回调）----
        val callback = object : PackageInstaller.SessionCallback() {
            override fun onCreated(sessionId: Int) {}
            override fun onBadgingChanged(sessionId: Int) {}
            override fun onActiveChanged(sessionId: Int, active: Boolean) {}
            override fun onProgressChanged(sessionId: Int, progress: Float) {}
            override fun onFinished(sessionId: Int, success: Boolean) {
                if (sessionId != currentSessionId) return
                Log.i(TAG, "onFinished session=$sessionId success=$success")
                if (!success) failureReason.compareAndSet(null, context.getString(R.string.install_error_cancelled_or_failed))
                finishWith(success)
            }
        }
        packageInstaller.registerSessionCallback(callback, Handler(Looper.getMainLooper()))

        var receiver: BroadcastReceiver? = null
        var committed = false

        try {
            // ---- 状态广播：负责「拉起用户确认界面」，部分 ROM 也用它回传终结状态 ----
            receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent?) {
                    val extras = intent?.extras ?: return
                    // 关键修复：缺 key 时 getInt 返回 0 == STATUS_SUCCESS，必须显式判断
                    if (!extras.containsKey(PackageInstaller.EXTRA_STATUS)) {
                        Log.w(TAG, "收到缺少 EXTRA_STATUS 的广播，忽略。")
                        return
                    }
                    when (val status = extras.getInt(PackageInstaller.EXTRA_STATUS)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            Log.i(TAG, "STATUS_PENDING_USER_ACTION，准备拉起确认界面")
                            installLog.markCurrentInstall(id)
                            userActionRequested.complete(Unit)
                            val confirm = intent.getInstallIntentExtra()
                            if (confirm == null) {
                                finishWith(false, context.getString(R.string.install_error_no_confirm_intent))
                                return
                            }
                            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(confirm) }.onFailure {
                                // 后台场景会被 Android 10+ 的后台启动限制拦截
                                Log.e(TAG, "拉起安装确认界面失败。", it)
                                finishWith(
                                    false,
                                    context.getString(R.string.install_error_background_blocked)
                                )
                            }
                        }
                        PackageInstaller.STATUS_SUCCESS -> {
                            Log.i(TAG, "STATUS_SUCCESS")
                            finishWith(true)
                        }
                        else -> {
                            val msg = extras.getString(PackageInstaller.EXTRA_STATUS_MESSAGE)
                            Log.w(TAG, "安装失败 status=$status msg=$msg")
                            finishWith(false, msg ?: installStatusToString(status))
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, IntentFilter(action))
            }

            // ---- 写入 APK 流 ----
            installLog.emitProgress(AppInstallProgress(id, 0L, size.takeIf { it > 0 }))
            packageInstaller.openSession(currentSessionId).use { session ->
                var written = 0L
                var lastEmitAt = 0L
                streams.forEachIndexed { index, stream ->
                    // 文件名必须以 .apk 结尾：PackageInstaller 会把非 .apk 的条目当成
                    // 普通资源文件，分卷安装时系统解析不到 split，安装器界面还会退化成 N/A。
                    session.openWrite("$packageName-$index-${randomUUID()}.apk", 0, -1).use { output ->
                        stream.use { input ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                written += read
                                // 写入本身是 8 KB 一次，若每次都回调会让 UI 每帧重组列表；
                                // 这里按 200 ms 节流，并把最终值补齐在循环外。
                                val now = System.currentTimeMillis()
                                if (now - lastEmitAt >= 200L) {
                                    lastEmitAt = now
                                    installLog.emitProgress(AppInstallProgress(id, written))
                                }
                            }
                        }
                        session.fsync(output)
                    }
                }
                installLog.emitProgress(AppInstallProgress(id, written))
                if (written == 0L) {
                    finishWith(false, context.getString(R.string.install_error_empty))
                    return false
                }

                val intent = Intent(action).apply { setPackage(context.packageName) }
                val pending = PendingIntent.getBroadcast(
                    context,
                    currentSessionId,
                    intent,
                    FLAG_UPDATE_CURRENT or FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
                committed = true
                Log.i(TAG, "session $currentSessionId 已 commit，等待系统回执")
            }

            // ---- 等待终结 ----
            val success = withTimeoutOrNull(INSTALL_TIMEOUT) {
                val watchdog = scope.launch {
                    // 只在「需要用户操作」后才启动：用户点取消时部分 ROM 不回调 onFinished，
                    // 此时「会话已消失」即为终结信号。
                    userActionRequested.await()
                    while (isActive && !terminal.isCompleted) {
                        delay(WATCHDOG_INTERVAL_MS)
                        // getSessionInfo() 对「会话不存在」是**返回 null**，只有极少数 ROM 才抛异常。
                        // 原实现只判 isFailure，等于永远检测不到会话消失：在那些用户点取消后
                        // 不回调 onFinished 的 ROM 上，安装会一直挂到 30 分钟超时，期间还会
                        // 占住串行安装锁，导致后续任何应用都装不了。
                        val gone = runCatching { packageInstaller.getSessionInfo(currentSessionId) }
                            .getOrNull() == null
                        if (gone) {
                            delay(2_000)
                            if (!terminal.isCompleted) {
                                Log.w(TAG, "看门狗：会话 $currentSessionId 已消失但无回执，判定为取消")
                                finishWith(false, context.getString(R.string.install_error_cancelled))
                            }
                            break
                        }
                    }
                }
                try {
                    terminal.await()
                } finally {
                    watchdog.cancel()
                }
            } ?: run {
                Log.w(TAG, "安装超时（$INSTALL_TIMEOUT）")
                finishWith(false, context.getString(R.string.install_error_timeout))
                false
            }

            installLog.emitStatus(
                AppInstallStatus(
                    success = success,
                    id = id,
                    snack = true,
                    message = if (success) null else failureReason.get()
                )
            )
            return success
        } catch (cancelled: CancellationException) {
            // 用户取消安装：原样抛出由调用方走取消路径（finally 仍会注销回调并放弃未提交会话），
            // 不能吞成「安装失败」提示。
            throw cancelled
        } catch (t: Throwable) {
            Log.e(TAG, "安装流程异常。", t)
            installLog.emitStatus(
                AppInstallStatus(false, id, true, t.message ?: t.javaClass.simpleName)
            )
            return false
        } finally {
            runCatching { receiver?.let { context.unregisterReceiver(it) } }
            runCatching { packageInstaller.unregisterSessionCallback(callback) }
            if (!committed) runCatching { packageInstaller.abandonSession(currentSessionId) }
        }
    }

    /**
     * 安装 APKM / XAPK / APKS 或普通分卷 ZIP。
     *
     * APKM 与 XAPK 里可能同时包含多个 ABI / DPI / 语言 split：这里解析 info.json /
     * manifest.json 元数据并按当前设备筛选出 base + 一套匹配的配置 split，再交给
     * Root / Shizuku / 自研 ADB 静默通道或系统 PackageInstaller 会话安装。
     * base 必须排在最前。
     *
     * @return 是否安装成功。**必须把结果返回给调用方** —— MCP 的 install_update 依赖它，
     *         此前该函数只 emit 状态、不返回值，调用方只能硬编码"成功"，
     *         于是安装实际失败时也回报成功（实测踩到）。
     */
    suspend fun installXapk(
        id: Int,
        packageName: String,
        stream: InputStream,
        size: Long = -1L,
        label: String? = null
    ): Boolean {
        val archive = File(context.cacheDir, "split-${randomUUID()}.archive")
        val extracted = mutableListOf<File>()
        try {
            withContext(Dispatchers.IO) {
                stream.use { input -> archive.outputStream().use { input.copyTo(it) } }
            }
            val profile = SplitDeviceProfile.current(context)
            val plan = withContext(Dispatchers.IO) {
                SplitArchiveReader.readPlan(archive, profile)
            }

            // 包名校验：APKM 的 info.json / XAPK 的 manifest.json 给出的包名优先；
            // 来源生成的占位包名（官网 official.xxx、APKMirror 搜索 apkmirror.unknown.xxx 等）
            // 不参与比对，否则搜索直链下到 APKM 时会被误判为 official_package_mismatch。
            val expectedPackage = packageName.takeUnless { isPlaceholderInstallPackage(it) }.orEmpty()
            val metadataPackage = plan.metadata.packageName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (expectedPackage.isNotBlank() && metadataPackage != null &&
                !expectedPackage.equals(metadataPackage, ignoreCase = false)
            ) {
                throw IllegalStateException(
                    context.getString(R.string.official_package_mismatch, expectedPackage, metadataPackage)
                )
            }

            AppLog.log(
                TAG,
                "分卷包(${plan.format.label}) 解析：包名=${metadataPackage ?: packageName.ifBlank { "?" }}" +
                    " 版本=${plan.metadata.versionName ?: "?"}(${plan.metadata.versionCode ?: "?"})" +
                    " · 选用 ${plan.selected.size}/${plan.totalApkCount} 个 APK，跳过 ${plan.skipped.size} 个" +
                    plan.skipped.takeIf { it.isNotEmpty() }?.let { skipped ->
                        "（" + skipped.joinToString(", ") {
                            it.entryName.substringAfterLast('/')
                        }.take(180) + "）"
                    }.orEmpty()
            )

            withContext(Dispatchers.IO) {
                extracted.addAll(
                    SplitArchiveReader.extract(
                        archive,
                        plan,
                        context.cacheDir,
                        "split-${randomUUID().toString().take(8)}"
                    )
                )
            }

            var effectivePackage = metadataPackage
                ?: expectedPackage.takeIf { it.isNotBlank() }
            if (effectivePackage.isNullOrBlank()) {
                // 没有 info.json / manifest.json 的普通分卷 ZIP：从 base.apk 解析包名。
                val info = withContext(Dispatchers.IO) { apkInspector.inspect(extracted.first()) }
                effectivePackage = info?.packageName?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException(context.getString(R.string.official_invalid_apk))
            }

            if (prefs.canSilentInstall()) {
                val result = prefs.silentInstall(extracted)
                installLog.emitStatus(
                    AppInstallStatus(result.success, id, true, result.message.takeIf { !result.success })
                )
                if (!result.success) Log.e(TAG, "分卷静默安装失败: ${result.message}")
                return result.success
            } else {
                // 没有静默通道也能装：把选中的分卷按「base 在前」的顺序交给系统安装会话。
                val streams = extracted.map { it.inputStream() }
                val total = extracted.sumOf { it.length() }.takeIf { it > 0L } ?: plan.totalBytes
                return try {
                    install(id, effectivePackage, streams, total, label)
                } finally {
                    streams.forEach { runCatching { it.close() } }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.e(TAG, "分卷包安装异常。", t)
            installLog.emitStatus(
                AppInstallStatus(false, id, true, t.message ?: t.javaClass.simpleName)
            )
            return false
        } finally {
            runCatching { archive.delete() }
            extracted.forEach { runCatching { it.delete() } }
        }
    }

    /** Root 静默安装（单文件）。 */
    suspend fun rootInstall(file: File): Boolean {
        val result = RootInstaller.install(file)
        if (!result.success) Log.e(TAG, "root 安装失败: ${result.message}")
        return result.success
    }

    fun checkPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val uri = "package:${BuildConfig.APPLICATION_ID}".toUri()
                val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri)
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                runCatching { context.startActivity(intent) }
                return false
            }
        }
        return true
    }

    private fun installStatusToString(status: Int) = when (status) {
        PackageInstaller.STATUS_FAILURE -> context.getString(R.string.install_error_failed)
        PackageInstaller.STATUS_FAILURE_BLOCKED -> context.getString(R.string.install_error_blocked)
        PackageInstaller.STATUS_FAILURE_ABORTED -> context.getString(R.string.install_error_aborted)
        PackageInstaller.STATUS_FAILURE_INVALID -> context.getString(R.string.install_error_invalid)
        PackageInstaller.STATUS_FAILURE_CONFLICT -> context.getString(R.string.install_error_conflict)
        PackageInstaller.STATUS_FAILURE_STORAGE -> context.getString(R.string.install_error_storage)
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> context.getString(R.string.install_error_incompatible)
        else -> context.getString(R.string.install_error_unknown, status)
    }

    /** 释放资源（应用退出时调用）。 */
    fun shutdown() = scope.cancel()
}

/**
 * 来源在未解析出真实包名时使用的占位包名（官网 official.xxx、APKMirror/搜索 apkmirror.unknown.xxx、
 * unknown.xxx、placeholder.xxx 等）。分卷安装包元数据里的真实包名应覆盖占位包名，不做不匹配报错。
 */
internal fun isPlaceholderInstallPackage(packageName: String): Boolean {
    val pkg = packageName.trim()
    if (pkg.isEmpty()) return true
    if (isSyntheticOfficialPackage(pkg)) return true
    val lower = pkg.lowercase()
    if (lower == "unknown" || lower == "null" || lower == "apk" || lower == "app") return true
    return lower.startsWith("unknown.") ||
        lower.startsWith("apkmirror.") ||
        lower.startsWith("placeholder.")
}

private fun Intent.getInstallIntentExtra(): Intent? = runCatching {
    if (Build.VERSION.SDK_INT >= 33) {
        getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(Intent.EXTRA_INTENT)
    }
}.getOrNull()
