package com.qm.updater.util

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.qm.updater.R
import java.util.Collections

/**
 * 下载 / 安装期间的前台服务（`dataSync` 类型）。
 *
 * 职责：
 *  - 后台（含 MCP 远程触发）下载、安装期间保持进程不被系统回收；
 *  - 持有一条低优先级、不可清除的进度通知，任务结束后及时移除，避免通知泄漏。
 *
 * 并发：内部用 [activeIds] 记录当前在跑的安装项；全部结束后才 `stopForeground` + `stopSelf`，
 * 避免并发安装时一个任务结束就把另一个的前台身份摘掉。
 *
 * 关键约束（修复取消下载闪退）：
 *  - `Context.startForegroundService()` 启动的每一次 `onStartCommand` 最终都必须调用
 *    `startForeground()`，否则系统 5 秒后会抛 `ForegroundServiceDidNotStartInTimeException` 崩溃。
 *    之前 `ACTION_STOP` 直接 `stopSelf()` 而不 `startForeground()`，用户取消下载/暂停后取消时
 *    控制器发来 STOP，服务（或新拉起的空服务）没有进入前台，就直接触发该崩溃。
 *    现在无论 START / PROGRESS / STOP，进入时都会先确保前台身份，再按需收尾。
 *  - 被 `START_NOT_STICKY` 启动：进程被杀后不自动重建，避免半完成的安装被重复拉起；
 *  - 通知渠道复用现有 `notification_channel_id`，不新增渠道。
 */
class InstallForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.qm.updater.action.INSTALL_START"
        const val ACTION_PROGRESS = "com.qm.updater.action.INSTALL_PROGRESS"
        const val ACTION_STOP = "com.qm.updater.action.INSTALL_STOP"

        const val EXTRA_ID = "id"
        const val EXTRA_NAME = "name"
        const val EXTRA_WRITTEN = "written"
        const val EXTRA_TOTAL = "total"

        private const val NOTIF_ID = 2001
    }

    private val activeIds = Collections.synchronizedSet(LinkedHashSet<Int>())

    @Volatile
    private var foregroundStarted: Boolean = false

    @Volatile
    private var lastName: String = ""

    @Volatile
    private var lastWritten: Long = 0L

    @Volatile
    private var lastTotal: Long = -1L

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getIntExtra(EXTRA_ID, 0) ?: 0
        when (intent?.action) {
            ACTION_START -> {
                activeIds.add(id)
                lastName = intent.getStringExtra(EXTRA_NAME).orEmpty()
                lastWritten = 0L
                lastTotal = -1L
                ensureForeground()
                notify(buildNotification())
            }
            ACTION_PROGRESS -> {
                activeIds.add(id)
                lastWritten = intent.getLongExtra(EXTRA_WRITTEN, 0L)
                lastTotal = intent.getLongExtra(EXTRA_TOTAL, -1L)
                ensureForeground()
                notify(buildNotification())
            }
            ACTION_STOP -> {
                activeIds.remove(id)
                // 即使是停止指令也必须先进入前台（它可能由 startForegroundService 拉起），
                // 否则系统会判定前台服务启动超时并杀掉进程。
                ensureForeground()
                if (activeIds.isEmpty()) {
                    stopSelfAndRemoveNotification()
                } else {
                    notify(buildNotification())
                }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    /** 本服务只由内部拉起做前台保活，不提供绑定接口。 */
    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureForeground() {
        if (!foregroundStarted) {
            startForeground(NOTIF_ID, buildNotification())
            foregroundStarted = true
        }
    }

    private fun buildNotification(): Notification {
        val channelId = getString(R.string.notification_channel_id)
        val pct = if (lastTotal > 0) {
            ((lastWritten * 100) / lastTotal).coerceIn(0L, 100L).toInt()
        } else {
            -1
        }
        val text = if (pct >= 0) {
            getString(R.string.notification_progress_pct, lastName, pct)
        } else {
            getString(R.string.notification_progress_unknown, lastName)
        }
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(getString(R.string.notification_update_title))
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .apply {
                if (lastTotal > 0) setProgress(100, pct, false) else setProgress(0, 0, true)
            }
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun notify(notification: Notification) {
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, notification) }
    }

    private fun stopSelfAndRemoveNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        foregroundStarted = false
        stopSelf()
    }

    override fun onDestroy() {
        activeIds.clear()
        foregroundStarted = false
        super.onDestroy()
    }

    /**
     * Android 15+ 的 dataSync 前台服务有 6 小时上限；超时回调里主动收尾，
     * 避免系统按 ANR 处理。实际下载/安装不会持续这么久，这里只是生命周期兜底。
     */
    override fun onTimeout(startId: Int) {
        stopSelfAndRemoveNotification()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelfAndRemoveNotification()
    }
}