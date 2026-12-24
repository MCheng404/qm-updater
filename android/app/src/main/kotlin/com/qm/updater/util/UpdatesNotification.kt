package com.qm.updater.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.qm.updater.R
import com.qm.updater.ui.activity.MainActivity

class UpdatesNotification(private val context: Context) {

    companion object {
        const val UpdateAction = "updateAction"

        /** 更新发现通知的固定 id。 */
        private const val UPDATE_ID = 42

        /** 定时自动更新进度通知的固定 id。 */
        private const val AUTO_PROGRESS_ID = 43

        /** 进度通知 id 基数：每项安装用 `PROGRESS_BASE + update.id` 区分，避免并发互相覆盖。 */
        private const val PROGRESS_BASE = 1000
    }

    private val notificationManager get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val channelId = context.getString(R.string.notification_channel_id)
    private val channelName = context.getString(R.string.notification_channel_name)
    private val updateTitle = context.getString(R.string.notification_update_title)

    init {
        // 渠道必须一启动就存在：下载前台服务（InstallForegroundService）的 startForeground()
        // 用的也是这个渠道，渠道不存在时系统会抛 RemoteServiceException 直接杀掉进程。
        // 之前渠道只在「发通知时」创建，而通知权限被拒时会提前 return —— 全新安装的设备
        // 一点下载就闪退，正是这个原因。
        runCatching { createNotificationChannel() }
    }

    @SuppressLint("MissingPermission")
    fun showUpdateNotification(num: Int, entries: List<String> = emptyList()) {
        // Intent for the notification click
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            action = UpdateAction
        }
        val content = context.resources.getQuantityString(R.plurals.notification_update_description, num, num)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(updateTitle)
            .setContentText(content)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT + PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
        if (entries.isNotEmpty()) {
            // 展开后列出具体应用，用户不打开应用也能知道哪些更新可用
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(entries.joinToString("\n")))
        }

        createNotificationChannel()
        if (areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(context).notify(UPDATE_ID, builder.build()) }
        }
    }

    /** 移除过期的「发现更新」/自动更新结果通知（例如检查后已无可用更新）。 */
    fun cancelUpdateNotification() {
        runCatching { NotificationManagerCompat.from(context).cancel(UPDATE_ID) }
        runCatching { NotificationManagerCompat.from(context).cancel(AUTO_PROGRESS_ID) }
    }

    /** 定时自动更新进行中的单条汇总进度通知。 */
    @SuppressLint("MissingPermission")
    fun showAutomationProgress(done: Int, total: Int, appName: String, written: Long, totalBytes: Long) {
        if (!areNotificationsEnabled()) return
        createNotificationChannel()
        val pct = if (totalBytes > 0L) ((written * 100) / totalBytes).coerceIn(0L, 100L).toInt() else -1
        val label = appName.ifBlank { context.getString(R.string.install_banner_unknown_app) }
        val text = if (pct >= 0) {
            context.getString(R.string.notification_progress_pct, label, pct)
        } else {
            context.getString(R.string.notification_progress_unknown, label)
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(context.getString(R.string.notification_auto_progress_title, done.coerceAtLeast(1), total.coerceAtLeast(1)))
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        if (totalBytes > 0L) builder.setProgress(100, pct, false) else builder.setProgress(0, 0, true)
        runCatching { NotificationManagerCompat.from(context).notify(AUTO_PROGRESS_ID, builder.build()) }
    }

    /** 结束自动更新进度通知，并展示最终结果摘要（点击可打开应用查看更新列表）。 */
    @SuppressLint("MissingPermission")
    fun finishAutomation(title: String, text: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(AUTO_PROGRESS_ID) }
        if (!areNotificationsEnabled()) return
        createNotificationChannel()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            action = UpdateAction
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT + PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
        runCatching { NotificationManagerCompat.from(context).notify(UPDATE_ID, builder.build()) }
    }

    /**
     * 更新/安装进度通知（下载或安装阶段）。
     *
     * - 同一安装项复用同一通知 id（PROGRESS_BASE + id），多次调用原地更新进度条；
     * - `setOnlyAlertOnce` 保证进度刷新不反复响铃震动；
     * - total <= 0（Content-Length 未知）时显示不定进度条。
     */
    @SuppressLint("MissingPermission")
    fun showProgress(id: Int, appName: String, written: Long, total: Long) {
        if (!areNotificationsEnabled()) return
        createNotificationChannel()
        val pct = if (total > 0) ((written * 100) / total).coerceIn(0L, 100L).toInt() else -1
        val text = if (pct >= 0) {
            context.getString(R.string.notification_progress_pct, appName, pct)
        } else {
            context.getString(R.string.notification_progress_unknown, appName)
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(updateTitle)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        if (total > 0) {
            builder.setProgress(100, pct, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        HyperNotificationHelper.attachProgress(
            context = context,
            builder = builder,
            title = updateTitle,
            content = text,
            appName = appName,
            percent = if (total > 0) pct else null
        )
        // 通知栏更新发生在 viewModelScope 的收集器里，任何异常都会冒泡成应用崩溃，全部兜底。
        runCatching { NotificationManagerCompat.from(context).notify(PROGRESS_BASE + id, builder.build()) }
    }

    /**
     * 收尾一条进度通知：成功时移除，失败时改写为带原因的失败通知。
     * 幂等，可安全重复调用。
     */
    @SuppressLint("MissingPermission")
    fun finishProgress(id: Int, success: Boolean, message: String?) {
        val notificationId = PROGRESS_BASE + id
        if (!areNotificationsEnabled()) return
        // 成功或用户取消（message == null）都直接移除进度通知；
        // 只有带失败原因的失败才改写为失败通知，避免点「取消」后还弹一条「安装失败 · 未知原因」。
        if (success || message == null) {
            runCatching { NotificationManagerCompat.from(context).cancel(notificationId) }
            return
        }
        createNotificationChannel()
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(context.getString(R.string.notification_install_failed))
            .setContentText(message ?: context.getString(R.string.notification_install_failed_unknown))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
        runCatching { NotificationManagerCompat.from(context).notify(notificationId, builder.build()) }
    }

    fun checkNotificationPermission(launcher: ManagedActivityResultLauncher<String, Boolean>) {
        if (Build.VERSION.SDK_INT >= 33) {
            if (!areNotificationsEnabled()) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun areNotificationsEnabled() = NotificationManagerCompat
        .from(context)
        .areNotificationsEnabled()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val channel = NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.notification_channel_description)
                }
                notificationManager.createNotificationChannel(channel)
            }
        }
    }

}
