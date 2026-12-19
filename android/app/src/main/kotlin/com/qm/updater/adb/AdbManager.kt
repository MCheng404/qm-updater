package com.qm.updater.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.qm.updater.application.App
import com.qm.updater.util.ExecResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 自研无线 ADB 的管理入口：配对、连接端点持久化、执行命令、安装包推送。
 *
 * 与 Shizuku 完全独立：这里用的是应用自己生成的密钥 + 自己实现的 ADB 协议，
 * 只要设备通过「无线调试 → 使用配对码配对设备」配对过一次，之后连上 Wi-Fi 并打开无线调试即可直接安装。
 */
object AdbManager {

    private const val TAG = "AdbManager"
    private const val PREFS = "adb_self_state"
    private const val KEY_HOST = "host"
    private const val KEY_PORT = "port"
    private const val KEY_GUID = "guid"

    data class Endpoint(val host: String, val port: Int)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 无需 Context 的便捷重载（安装通道调用）。 */
    private fun prefs() = prefs(App.instance)

    fun endpoint(context: Context = App.instance): Endpoint? {
        val p = prefs(context)
        val host = p.getString(KEY_HOST, null)?.takeIf { it.isNotBlank() } ?: return null
        val port = p.getInt(KEY_PORT, 0)
        if (port <= 0) return null
        return Endpoint(host, port)
    }

    fun isPaired(context: Context = App.instance): Boolean = endpoint(context) != null

    fun deviceGuid(context: Context = App.instance): String = prefs(context).getString(KEY_GUID, "") ?: ""

    fun saveEndpoint(context: Context, host: String, port: Int, guid: String) {
        prefs(context).edit()
            .putString(KEY_HOST, host)
            .putInt(KEY_PORT, port)
            .putString(KEY_GUID, guid.ifBlank { deviceGuid(context) })
            .apply()
        Log.i(TAG, "已保存 ADB 连接端点 $host:$port")
    }

    fun forget(context: Context = App.instance) {
        prefs(context).edit().remove(KEY_HOST).remove(KEY_PORT).remove(KEY_GUID).apply()
    }

    /**
     * 用配对码与设备配对（阻塞，需切到 IO 线程）。
     * 成功只代表设备已记录本应用公钥；连接端点仍需通过 mDNS 发现 `_adb-tls-connect._tcp` 后写入。
     */
    suspend fun pair(context: Context, host: String, port: Int, pairingCode: String): AdbPairing.Result =
        withContext(Dispatchers.IO) {
            val key = AdbKey.get(context)
            AdbPairing.pair(host.trim(), port, pairingCode.trim(), key)
        }

    /** 建立一次连接（调用方负责 close）。 */
    fun connect(host: String, port: Int, timeoutMs: Int = 8000): AdbConnection =
        AdbConnection.connect(host, port, AdbKey.get(App.instance), timeoutMs)

    /**
     * 优先连接已保存端点；连接失败（例如重启/重开无线调试后端口发生漂移）时通过 mDNS
     * 重新发现 `_adb-tls-connect._tcp` 并刷新保存的端点。
     */
    suspend fun connectPreferred(timeoutMs: Int = 8000): AdbConnection = withContext(Dispatchers.IO) {
        val saved = endpoint()
        var lastError: Throwable? = null
        if (saved != null) {
            try {
                return@withContext connect(saved.host, saved.port, minOf(timeoutMs, 5000))
            } catch (e: AdbConnection.Companion.UnauthorizedException) {
                throw e
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                lastError = t
                Log.w(TAG, "保存的 ADB 端点 ${saved.host}:${saved.port} 不可用，尝试 mDNS 重新发现", t)
            }
        }
        val discovered = discoverConnectEndpoint(5000)
            ?: throw (lastError ?: IOException("未发现无线调试连接端口：请确认无线调试已开启并在同一局域网"))
        val connection = connect(discovered.host, discovered.port, timeoutMs)
        saveEndpoint(App.instance, discovered.host, discovered.port, deviceGuid(App.instance))
        connection
    }

    /** 通过 mDNS 找到当前无线调试连接端点（需已授予本地网络/附近设备权限）。 */
    suspend fun discoverConnectEndpoint(timeoutMs: Long = 5000): Endpoint? = withTimeoutOrNull(timeoutMs) {
        val deferred = CompletableDeferred<Endpoint>()
        var handle: AutoCloseable? = null
        handle = AdbDiscovery.discover(App.instance, AdbDiscovery.SERVICE_CONNECT) { host, port ->
            deferred.complete(Endpoint(host, port))
        }
        try {
            deferred.await()
        } finally {
            runCatching { handle?.close() }
        }
    }

    /** 单次命令执行：自动建立/关闭连接；失败返回 success=false 并带错误说明。 */
    suspend fun exec(command: String, timeoutMs: Int = 8000): ExecResult = withContext(Dispatchers.IO) {
        var connection: AdbConnection? = null
        try {
            connection = connectPreferred(timeoutMs)
            connection.shell(command)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.w(TAG, "ADB 命令失败：$command", e)
            ExecResult(false, 1, "", e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching { connection?.close() }
        }
    }

    /** 连通性自检：执行 `id` 并返回可读结果。 */
    suspend fun test(): String {
        if (!isPaired()) return "未配对：请先完成一次配对码配对"
        val result = exec("id && getprop ro.product.model")
        val ep = endpoint()
        return if (result.success) {
            result.stdout.trim().ifBlank { "ok" }
        } else {
            "连接 ${ep?.host ?: "?"}:${ep?.port ?: 0} 失败：${result.stderr.ifBlank { result.stdout }}"
        }
    }
}

/**
 * 无线调试 mDNS 发现（Android 11+）。
 *
 * adbd 通过 DNS-SD 广播两类服务：
 *  - `_adb-tls-pairing._tcp`：仅在系统「使用配对码配对设备」弹窗打开期间存在，用于配对；
 *  - `_adb-tls-connect._tcp`：无线调试开启期间一直存在，用于正式连接。
 */
object AdbDiscovery {

    private const val TAG = "AdbDiscovery"
    const val SERVICE_CONNECT = "_adb-tls-connect._tcp"
    const val SERVICE_PAIRING = "_adb-tls-pairing._tcp"

    /** 开始发现服务；找到后回调 (host, port)。返回句柄，关闭即停止发现。 */
    fun discover(context: Context, serviceType: String, onFound: (String, Int) -> Unit): AutoCloseable {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.w(TAG, "mDNS 无线调试发现需要 Android 11+")
            return AutoCloseable { }
        }
        return DiscoveryHandle(context, serviceType, onFound).also { it.start() }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private class DiscoveryHandle(
        context: Context,
        private val serviceType: String,
        private val onFound: (String, Int) -> Unit
    ) : AutoCloseable {
        private val nsd: NsdManager? = context.getSystemService(NsdManager::class.java)
        private val active = AtomicBoolean(false)
        private val stopped = AtomicBoolean(false)

        private val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                // close() 可能发生在 onDiscoveryStarted 回调之前（active 仍为 false）。
                // 此时必须立刻停止发现，否则 NsdManager 会一直运行到进程结束。
                if (stopped.get()) {
                    runCatching { nsd?.stopServiceDiscovery(this) }
                    return
                }
                active.set(true)
                if (stopped.get()) stop()
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (stopped.get()) return
                runCatching {
                    @Suppress("DEPRECATION")
                    nsd?.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            Log.w(TAG, "resolve failed: $errorCode")
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            if (stopped.get()) return
                            val host = serviceInfo.host?.hostAddress ?: return
                            val port = serviceInfo.port
                            if (port > 0) {
                                Log.i(TAG, "发现 $serviceType -> $host:$port")
                                onFound(host, port)
                            }
                        }
                    })
                }.onFailure { Log.w(TAG, "resolveService 调用失败", it) }
            }

            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(serviceType: String) {
                active.set(false)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "startDiscovery failed: $errorCode")
                stop()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "stopDiscovery failed: $errorCode")
            }
        }

        fun start() {
            val manager = nsd ?: return
            runCatching { manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener) }
                .onFailure { Log.w(TAG, "discoverServices 调用失败", it) }
        }

        private fun stop() {
            if (active.compareAndSet(true, false)) {
                runCatching { nsd?.stopServiceDiscovery(listener) }
            }
        }

        override fun close() {
            stopped.set(true)
            stop()
        }
    }
}