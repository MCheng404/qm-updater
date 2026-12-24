package com.qm.updater.util

import android.net.Uri
import com.qm.updater.R
import com.qm.updater.application.App
import com.qm.updater.data.ui.ActiveInstallState
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.AppInstallStatus
import com.qm.updater.data.ui.InstallBannerPhase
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
 *
 * === 多应用并行下载 ===
 * 之前全局进度条只保存「最后一次 markStarted 的那个应用」的快照，并行下载 A/B 两个应用时，
 * B 开始后 A 的进度事件就会被丢弃（id 不匹配直接 return），A 安装完成后还会把 B 的进度条清空。
 * 现在用 [tasks] 表跟踪每个进行中的应用并汇总成一份 [ActiveInstallState]：
 *  - 单应用时行为与原来一致；
 *  - 多应用时按任务表实时计算总进度、总应用数、已完成数与聚合阶段，任意任务结束/暂停都不会
 *    影响仍在跑的其他任务；迷你胶囊的「已完成/总数」和展开横幅的多应用文案都从这里取数。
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

    /** 当前正在安装的主应用 id（最近启动且尚未结束的应用）；无安装时为 0。 */
    @Volatile
    var currentInstallId: Int = 0
        private set

    private val activeInstall = MutableStateFlow<ActiveInstallState?>(null)

    /**
     * 会话计数（总应用数 / 已完成数）与每个进行中任务的状态。
     * 所有读写都必须持有 [sessionLock]。
     */
    private val sessionLock = Any()
    private val sessionActiveIds = LinkedHashSet<Int>()
    private var sessionTotal = 0
    private var sessionCompleted = 0
    private var primaryId = 0

    private data class Task(
        val id: Int,
        val appName: String,
        val packageName: String,
        val iconUri: Uri,
        val version: String,
        val progress: Long = 0L,
        val total: Long = 0L,
        val phase: InstallBannerPhase = InstallBannerPhase.DOWNLOADING
    )

    private val tasks = LinkedHashMap<Int, Task>()

    /** 安装 id → 包名，emitStatus 移除 tasks 后仍可供各页面按包名清理同源候选。 */
    private val packages = java.util.concurrent.ConcurrentHashMap<Int, String>()

    fun packageFor(id: Int): String? = packages[id]?.takeIf { it.isNotBlank() }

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
     * 登记后迷你胶囊显示 已完成/总数，直到所有条目收尾（或全部取消）后自动复位。
     */
    fun beginBatch(total: Int) {
        if (total <= 1) return
        synchronized(sessionLock) {
            sessionActiveIds.clear()
            tasks.clear()
            primaryId = 0
            sessionTotal = total
            sessionCompleted = 0
            publishLocked()
        }
    }

    /** 开始一次安装（下载前调用），驱动全局下载通知栏出现。 */
    fun markStarted(
        id: Int,
        appName: String,
        packageName: String = "",
        iconUri: Uri = Uri.EMPTY,
        version: String = ""
    ) {
        if (packageName.isNotBlank()) packages[id] = packageName
        synchronized(sessionLock) {
            currentInstallId = id
            sessionActiveIds.add(id)
            // 没有显式批量登记时（用户手动连续点多个应用），按并发在跑的条目数累计总数
            val expected = sessionCompleted + sessionActiveIds.size
            if (sessionTotal < expected) sessionTotal = expected
            tasks[id] = Task(
                id = id,
                appName = appName.ifBlank { App.instance.getString(R.string.install_banner_unknown_app) },
                packageName = packageName,
                iconUri = iconUri,
                version = version
            )
            primaryId = id
            publishLocked()
        }
    }

    /** 下载完成进入安装阶段。 */
    fun markInstalling(id: Int) {
        synchronized(sessionLock) {
            val task = tasks[id] ?: return
            val total = if (task.total > 0L) task.total else task.progress
            tasks[id] = task.copy(
                total = total,
                phase = InstallBannerPhase.INSTALLING
            )
            publishLocked()
        }
    }

    /** 暂停 / 继续下载时刷新通知栏阶段。 */
    fun markPaused(id: Int, paused: Boolean) {
        synchronized(sessionLock) {
            val task = tasks[id] ?: return
            tasks[id] = task.copy(
                phase = if (paused) InstallBannerPhase.PAUSED else InstallBannerPhase.DOWNLOADING
            )
            publishLocked()
        }
    }

    fun emitStatus(newStatus: AppInstallStatus) {
        synchronized(sessionLock) {
            tasks.remove(newStatus.id)
            if (sessionActiveIds.remove(newStatus.id)) sessionCompleted += 1
            if (primaryId == newStatus.id) {
                primaryId = tasks.keys.lastOrNull() ?: 0
            }
            currentInstallId = tasks.keys.lastOrNull() ?: 0
            // 会话内所有条目都已收尾（含失败/取消）→ 复位，下一次单应用安装恢复显示百分比
            if (sessionActiveIds.isEmpty() && sessionCompleted >= sessionTotal) {
                sessionTotal = 0
                sessionCompleted = 0
            }
            publishLocked()
        }
        status.tryEmit(newStatus)
    }

    /** 由 SessionInstaller 在拉起确认界面时标记当前安装目标。 */
    fun markCurrentInstall(id: Int) {
        currentInstallId = id
    }

    fun emitProgress(newProgress: AppInstallProgress) {
        progress.tryEmit(newProgress)
        synchronized(sessionLock) {
            val task = tasks[newProgress.id] ?: return
            // 安装阶段会持续上报写入进度，此时用真实总量替换兜底值
            val total = newProgress.total?.takeIf { it > 0L } ?: task.total
            tasks[newProgress.id] = task.copy(
                progress = newProgress.progress ?: task.progress,
                total = total
            )
            publishLocked()
        }
    }

    /** 安装协程被取消/失败时清理全局进度条，避免残留。 */
    fun clearActive(id: Int) {
        synchronized(sessionLock) {
            tasks.remove(id)
            if (primaryId == id) {
                primaryId = tasks.keys.lastOrNull() ?: 0
            }
            publishLocked()
        }
    }

    /**
     * 把任务表汇总成一份 [ActiveInstallState]。
     *
     * 字节进度只汇总「已知总大小」的任务；全部大小未知时 total=0 走不定进度条。
     * 阶段优先级：只要有任务在下载 → DOWNLOADING；否则有任务在安装 → INSTALLING；全部暂停 → PAUSED。
     */
    private fun publishLocked() {
        if (tasks.isEmpty()) {
            activeInstall.value = null
            return
        }
        val list = tasks.values.toList()
        val primary = tasks[primaryId] ?: list.last()
        val known = list.filter { it.total > 0L }
        val totalBytes = known.sumOf { it.total }
        val progressBytes = if (known.isNotEmpty()) {
            known.sumOf { it.progress.coerceIn(0L, it.total) }
        } else {
            list.sumOf { it.progress.coerceAtLeast(0L) }
        }
        val phase = when {
            list.any { it.phase == InstallBannerPhase.DOWNLOADING } -> InstallBannerPhase.DOWNLOADING
            list.any { it.phase == InstallBannerPhase.INSTALLING } -> InstallBannerPhase.INSTALLING
            else -> InstallBannerPhase.PAUSED
        }
        val totalApps = sessionTotal.coerceAtLeast(sessionCompleted + list.size).coerceAtLeast(1)
        activeInstall.value = ActiveInstallState(
            id = primary.id,
            appName = primary.appName,
            progress = progressBytes,
            total = totalBytes,
            packageName = primary.packageName,
            iconUri = primary.iconUri,
            version = primary.version,
            phase = phase,
            totalApps = totalApps,
            completedApps = sessionCompleted
        )
    }
}