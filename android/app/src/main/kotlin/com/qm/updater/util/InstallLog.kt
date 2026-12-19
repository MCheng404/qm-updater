package com.qm.updater.util

import com.qm.updater.R
import com.qm.updater.application.App
import com.qm.updater.data.ui.ActiveInstallState
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.AppInstallStatus
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 安装事件总线。
 *
 * === 相对上游的修复 ===
 * 上游写的是 `MutableSharedFlow<T>(100)`。`MutableSharedFlow` 的**第一个位置参数是 replay 而非
 * 缓冲区大小**，因此它实际语义是「缓存最近 100 条并重放给每个新订阅者」。
 * ViewModel 在 init 中订阅时会收到一批历史事件，从而对早已结束的安装再次触发
 * finish/cancel 回调（出现莫名的状态跳变与重复 unlock）。
 *
 * 改为 replay=0 + 显式缓冲 + DROP_OLDEST：新订阅者只收到订阅之后的事件，且发射方永不阻塞。
 */
class InstallLog {

    private val status = MutableSharedFlow<AppInstallStatus>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val progress = MutableSharedFlow<AppInstallProgress>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** 当前正在安装的应用 id；无安装时为 0。 */
    @Volatile
    var currentInstallId: Int = 0
        private set

    private val activeInstall = MutableStateFlow<ActiveInstallState?>(null)

    /** 会话计数（总应用数 / 已完成数）：所有读写都持有 [sessionLock]。 */
    private val sessionLock = Any()
    private val sessionActiveIds = LinkedHashSet<Int>()
    private var sessionTotal = 0
    private var sessionCompleted = 0

    /** 底栏上方全局进度条使用的当前安装状态；无安装时为 null。 */
    fun activeInstall() = activeInstall.asStateFlow()

    fun status() = status.asSharedFlow()

    fun progress() = progress.asSharedFlow()

    /** 用户在外面取消了安装（例如从通知栏/系统界面返回）。 */
    fun cancelCurrentInstall() {
        val id = currentInstallId
        if (id != 0) emitStatus(AppInstallStatus(false, id, snack = false, message = App.instance.getString(R.string.install_error_cancelled)))
    }

    /**
     * 登记一次「全部安装」批量会话的总应用数。
     *
     * 顺序批量安装时任意时刻只有一个条目在跑，单看当前安装无法知道队列长度；
     * 登记后迷你胶囊可显示 已完成/总数，直到最后一项收尾（或全部取消）后自动复位。
     */
    fun beginBatch(total: Int) {
        if (total <= 1) return
        synchronized(sessionLock) {
            sessionActiveIds.clear()
            sessionTotal = total
            sessionCompleted = 0
        }
    }

    /** 开始一次安装（下载前调用），驱动全局下载通知栏出现。 */
    fun markStarted(
        id: Int,
        appName: String,
        packageName: String = "",
        iconUri: android.net.Uri = android.net.Uri.EMPTY,
        version: String = ""
    ) {
        synchronized(sessionLock) {
            currentInstallId = id
            sessionActiveIds.add(id)
            // 没有显式批量登记时（用户手动连续点多个应用），按并发在跑的条目数累计总数
            val expected = sessionCompleted + sessionActiveIds.size
            if (sessionTotal < expected) sessionTotal = expected
            activeInstall.value = ActiveInstallState(
                id = id,
                appName = appName.ifBlank { App.instance.getString(R.string.install_banner_unknown_app) },
                progress = 0L,
                total = 0L,
                packageName = packageName,
                iconUri = iconUri,
                version = version,
                phase = com.qm.updater.data.ui.InstallBannerPhase.DOWNLOADING,
                totalApps = sessionTotal.coerceAtLeast(1),
                completedApps = sessionCompleted
            )
        }
    }

    /** 下载完成进入安装阶段。 */
    fun markInstalling(id: Int) {
        val current = activeInstall.value
        if (current != null && current.id == id) {
            activeInstall.value = current.copy(
                phase = com.qm.updater.data.ui.InstallBannerPhase.INSTALLING,
                total = if (current.total > 0L) current.total else current.progress
            )
        }
    }

    /** 暂停 / 继续下载时刷新通知栏阶段。 */
    fun markPaused(id: Int, paused: Boolean) {
        val current = activeInstall.value
        if (current != null && current.id == id) {
            activeInstall.value = current.copy(
                phase = if (paused) {
                    com.qm.updater.data.ui.InstallBannerPhase.PAUSED
                } else {
                    com.qm.updater.data.ui.InstallBannerPhase.DOWNLOADING
                }
            )
        }
    }

    fun emitStatus(newStatus: AppInstallStatus) {
        synchronized(sessionLock) {
            if (newStatus.id != 0) currentInstallId = newStatus.id
            if (sessionActiveIds.remove(newStatus.id)) sessionCompleted += 1
            val current = activeInstall.value
            activeInstall.value = when {
                current == null -> null
                current.id == newStatus.id -> null
                // 其它并发任务仍在跑：同步已完成数，迷你胶囊计数即时刷新
                else -> current.copy(completedApps = sessionCompleted)
            }
            // 会话内所有条目都已收尾（含失败/取消）→ 复位，下一次单应用安装恢复显示百分比
            if (sessionActiveIds.isEmpty() && sessionCompleted >= sessionTotal) {
                sessionTotal = 0
                sessionCompleted = 0
            }
        }
        status.tryEmit(newStatus)
    }

    /** 由 SessionInstaller 在拉起确认界面时标记当前安装目标。 */
    fun markCurrentInstall(id: Int) {
        currentInstallId = id
    }

    fun emitProgress(newProgress: AppInstallProgress) {
        progress.tryEmit(newProgress)
        val current = activeInstall.value
        if (current != null && current.id == newProgress.id) {
            val total = newProgress.total?.takeIf { it > 0L } ?: current.total
            activeInstall.value = current.copy(
                progress = newProgress.progress ?: current.progress,
                total = total
            )
        }
    }

    /** 安装协程被取消时清理全局进度条，避免残留。 */
    fun clearActive(id: Int) {
        if (activeInstall.value?.id == id) activeInstall.value = null
    }
}
