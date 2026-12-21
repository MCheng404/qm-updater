package com.qm.updater.adb

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.qm.updater.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 通知栏输入配对码的无线 ADB 配对服务（思路对齐 Shizuku 的 AdbPairingService）。
 *
 * 为什么用通知：
 *  - Android 11+ 的「使用配对码配对设备」弹窗在离开设置界面后很多机型会直接失效/刷新配对码；
 *  - 本服务在前台运行并用 mDNS 监听 `_adb-tls-pairing._tcp`，发现配对端口后立刻发一条带
 *    [RemoteInput] 的直接回复通知，用户只需下拉通知栏输入 6 位配对码并发送，系统配对弹窗
 *    可以一直保持打开；
 *  - 配对成功后自动继续监听 `_adb-tls-connect._tcp` 并把连接端点写入 [AdbManager]，
 *    回到应用即可直接测试连接 / 静默安装。
 *
 * 前台服务类型为 `shortService`（配对流程只持续数秒到几十秒）。
 */
class AdbPairingService : Service() {

    companion object {
        private const val TAG = "AdbPairingService"
        const val CHANNEL_ID = "adb_pairing"
        private const val NOTIFICATION_ID = 0x6101

        private const val ACTION_START = "com.qm.updater.adb.action.PAIR_START"
        private const val ACTION_STOP = "com.qm.updater.adb.action.PAIR_STOP"
        private const val ACTION_REPLY = "com.qm.updater.adb.action.PAIR_REPLY"

        private const val EXTRA_HOST = "host"
        private const val EXTRA_PORT = "port"
        private const val KEY_REPLY = "adb_pairing_code"

        private const val REQUEST_STOP = 6100
        private const val REQUEST_RETRY = 6101
        private const val REQUEST_REPLY_BASE = 6200

        private const val LOOPBACK = "127.0.0.1"

        /** 启动通知栏配对：立即进入前台并开始搜索配对服务。 */
        fun start(context: Context) {
            val intent = Intent(context, AdbPairingService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { Log.w(TAG, "启动配对服务失败", it) }
        }

        /** 停止搜索并移除通知。 */
        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, AdbPairingService::class.java).setAction(ACTION_STOP))
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var pairingHandle: AutoCloseable? = null

    @Volatile
    private var lastFoundPort: Int = -1

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.adb_pairing_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.adb_pairing_channel_desc)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setAllowBubbles(false)
                }
            }
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (!startForegroundCompat(buildSearchingNotification())) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startSearch()
            }

            ACTION_STOP -> {
                stopSearch()
                stopForegroundCompatRemove()
                stopSelf()
            }

            ACTION_REPLY -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_REPLY)
                    ?.toString()
                    ?.filter { it.isDigit() }
                    .orEmpty()
                val port = intent.getIntExtra(EXTRA_PORT, -1)
                val host = intent.getStringExtra(EXTRA_HOST) ?: LOOPBACK
                if (!startForegroundCompat(buildWorkingNotification())) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                when {
                    port <= 0 -> {
                        // 端口信息丢失（极少数进程重建场景）：重新搜索
                        notify(buildSearchingNotification())
                        startSearch()
                    }

                    code.length < 6 -> {
                        notify(buildInputNotification(host, port, invalid = true))
                    }

                    else -> {
                        stopSearch()
                        startPair(host, port, code)
                    }
                }
            }

            else -> return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopSearch()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Android 15+ 对 `shortService` 有约 3 分钟的运行上限。
     * 超过上限时系统回调 onTimeout；若不主动停止，系统会判定 ANR 并强制结束进程。
     */
    override fun onTimeout(startId: Int) {
        handleTimeout()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout()
    }

    private fun handleTimeout() {
        Log.w(TAG, "shortService 运行超时，自动结束配对服务")
        stopSearch()
        runCatching { scope.cancel() }
        stopForegroundCompatRemove()
        stopSelf()
    }

    // ---- 搜索配对服务 ----

    private fun startSearch() {
        if (pairingHandle != null) return
        pairingHandle = AdbDiscovery.discover(applicationContext, AdbDiscovery.SERVICE_PAIRING) { _, port ->
            if (port <= 0) return@discover
            mainHandler.post {
                if (pairingHandle == null) return@post
                if (port == lastFoundPort) return@post
                lastFoundPort = port
                Log.i(TAG, "发现配对服务端口 $port")
                // 本机回环连接，避免局域网 IP 防火墙/AP 隔离干扰
                notify(buildInputNotification(LOOPBACK, port, invalid = false))
            }
        }
    }

    private fun stopSearch() {
        runCatching { pairingHandle?.close() }
        pairingHandle = null
        lastFoundPort = -1
    }

    // ---- 配对与保存连接端点 ----

    private fun startPair(host: String, port: Int, code: String) {
        scope.launch {
            val result = runCatching { AdbManager.pair(applicationContext, host, port, code) }
                .getOrElse { AdbPairing.Result(false, "", it.message ?: it.javaClass.simpleName) }
            Log.i(TAG, "配对结果 success=${result.success} error=${result.error}")
            if (result.success) {
                val saved = waitAndSaveConnectEndpoint(result.deviceGuid)
                mainHandler.post {
                    stopForegroundCompatRemove()
                    notify(buildSuccessNotification(saved))
                    stopSelf()
                }
            } else {
                mainHandler.post {
                    stopForegroundCompatRemove()
                    notify(buildFailedNotification(result.error))
                    stopSelf()
                }
            }
        }
    }

    /** 配对成功后自动监听 `_adb-tls-connect._tcp`（最多 12 秒）并保存连接端点。 */
    private suspend fun waitAndSaveConnectEndpoint(guid: String): Boolean = withContext(Dispatchers.IO) {
        val found = CompletableDeferred<Pair<String, Int>>()
        val handle = AdbDiscovery.discover(applicationContext, AdbDiscovery.SERVICE_CONNECT) { host, port ->
            if (port > 0) found.complete(host to port)
        }
        try {
            val endpoint = withTimeoutOrNull(12_000) { found.await() } ?: return@withContext false
            AdbManager.saveEndpoint(applicationContext, endpoint.first, endpoint.second, guid)
            true
        } finally {
            runCatching { handle.close() }
        }
    }

    // ---- 通知 ----

    private fun buildSearchingNotification(): Notification {
        val text = getString(R.string.adb_pairing_searching_text)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(getString(R.string.adb_pairing_searching_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.adb_pairing_action_stop), stopPendingIntent())
            .build()
    }

    private fun buildInputNotification(host: String, port: Int, invalid: Boolean): Notification {
        val text = getString(
            if (invalid) R.string.adb_pairing_input_invalid else R.string.adb_pairing_found_text
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(getString(R.string.adb_pairing_found_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .addAction(replyAction(host, port))
            .addAction(0, getString(R.string.adb_pairing_action_stop), stopPendingIntent())
            .build()
    }

    private fun buildWorkingNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(getString(R.string.adb_pairing_working_title))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun buildSuccessNotification(saved: Boolean): Notification {
        val text = getString(
            if (saved) R.string.adb_pairing_success_text else R.string.adb_pairing_success_text_no_endpoint
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(getString(R.string.adb_pairing_success_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .build()
    }

    private fun buildFailedNotification(error: String): Notification {
        val detail = error.ifBlank { getString(R.string.adb_pairing_fail_text) }
        val text = getString(R.string.adb_pairing_fail_text)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_install)
            .setContentTitle(getString(R.string.adb_pairing_fail_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .addAction(0, getString(R.string.adb_pairing_action_retry), retryPendingIntent())
            .setSubText(detail.takeIf { it != text })
            .build()
    }

    private fun replyAction(host: String, port: Int): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_REPLY)
            .setLabel(getString(R.string.adb_pairing_input_label))
            .build()
        return NotificationCompat.Action.Builder(
            0,
            getString(R.string.adb_pairing_action_input),
            replyPendingIntent(host, port)
        )
            .addRemoteInput(remoteInput)
            .build()
    }

    private fun replyPendingIntent(host: String, port: Int): PendingIntent {
        val intent = Intent(this, AdbPairingService::class.java)
            .setAction(ACTION_REPLY)
            .putExtra(EXTRA_HOST, host)
            .putExtra(EXTRA_PORT, port)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val requestCode = REQUEST_REPLY_BASE + (port % 1000)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, requestCode, intent, flags)
        } else {
            PendingIntent.getService(this, requestCode, intent, flags)
        }
    }

    private fun stopPendingIntent(): PendingIntent {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, AdbPairingService::class.java).setAction(ACTION_STOP),
            flags
        )
    }

    private fun retryPendingIntent(): PendingIntent {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val intent = Intent(this, AdbPairingService::class.java).setAction(ACTION_START)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, REQUEST_RETRY, intent, flags)
        } else {
            PendingIntent.getService(this, REQUEST_RETRY, intent, flags)
        }
    }

    private fun notify(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "发送配对通知失败", it) }
    }

    private fun startForegroundCompat(notification: Notification): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrElse {
            Log.w(TAG, "startForeground 失败，降级为普通通知", it)
            notify(notification)
            false
        }
    }

    private fun stopForegroundCompatRemove() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }
}