package com.qm.updater.util

import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Shizuku 通道。
 *
 * ## 为什么用 `Shizuku.newProcess()` 而不是自己写 UserService + AIDL
 * `newProcess()` 返回的是一个**远程 Process** —— 同样有 `waitFor`、输入输出流、
 * `exitValue`、`destroy`，接口与本地 `Process` 一致。因此 [RootInstaller] 里那套
 * 已经踩坑调通的「暂存 → pm install → 会话式分卷安装」逻辑可以原样复用，
 * 只是把命令执行器换掉。不必引入自定义 IPC，也少一处无法在本机验证的代码。
 *
 * ## 能力边界（务必清楚）
 * Shizuku 以 **shell(uid 2000)** 或 root 身份执行命令，因此 `pm install` 可用 ——
 * 这正是没有 root 时想要静默安装的诉求。但它**不能**做只有 root 能做的事，
 * 例如读取 `/data/adb`、改动系统分区。本项目只用它执行 `pm install*`，不越界。
 */
object ShizukuShell {

    private const val TAG = "ShizukuShell"

    /** Shizuku 的包名。 */
    const val PACKAGE = "moe.shizuku.privileged.api"

    /** 是否已安装 Shizuku。 */
    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    }.getOrDefault(false)

    /**
     * 打开 Shizuku 主界面。
     *
     * 「通过无线调试启动」的配对流程只有 Shizuku 自己知道：它会常驻一条通知，
     * 让用户把系统弹出的 6 位配对码填进**通知栏**。所以这里只能把用户送到它的
     * 主界面，剩下的配对动作交给它自己完成。
     */
    fun openApp(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    /** 命令执行超时。与 RootShell 同量级，避免卡住安装流程。 */
    private const val EXEC_TIMEOUT_SECONDS = 60L

    /** Shizuku 是否已安装、已启动、且本应用已获得它的授权。 */
    fun isRunning(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.getBinder()?.isBinderAlive == true
    }.onFailure {
        Log.w(TAG, "查询 Shizuku 状态失败。", it)
    }.getOrDefault(false)

    /** 供界面展示，例如「v13.1.5」。未运行时返回空串。 */
    fun version(): String = if (isRunning()) runCatching { Shizuku.getVersion().toString() }.getOrDefault("") else ""

    /**
     * Shizuku 服务在运行且本应用已获得授权。
     *
     * [isRunning] 只检查 binder 存活，无法发现用户在 Shizuku 管理器里撤销授权：
     * 此时 binder 仍然活着，但 [exec] 会因无权限抛异常。顶栏安装通道标识与安装预检用它区分
     * 「正常可用」和「权限掉了」。
     */
    fun hasPermission(): Boolean = runCatching {
        isRunning() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    }.onFailure {
        Log.w(TAG, "查询 Shizuku 授权状态失败。", it)
    }.getOrDefault(false)

    /**
     * 跳转到 Shizuku 管理器。
     * 未安装时返回 false，调用方据此提示用户自行安装。
     */
    fun openManager(context: Context): Boolean {
        val intent = Intent("moe.shizuku.privileged.api.manager.action.application_details")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    /**
     * 以 Shizuku 身份执行一条 shell 命令。
     *
     * 返回结构与 [RootShell.exec] 一致，便于两处代码互换使用。
     */
    suspend fun exec(command: String): ExecResult = withContext(Dispatchers.IO) {
        if (!isRunning()) {
            return@withContext ExecResult(false, -1, "", "Shizuku 未运行")
        }
        runCatching {
            // 第三参数 dir 传 "/"：Shizuku 以 shell 身份运行，工作目录给个一定存在的路径
            val process = Shizuku.newProcess(arrayOf("/system/bin/sh", "-c", command), null, "/")
            var output = ""
            var errorOutput = ""
            // 与 RootShell 同样的坑：stdout/stderr 都必须在独立线程读，否则进程迟迟不退出时
            // waitFor 的超时永远等不到执行；stderr 管道写满还会让远端进程阻塞在写错误上。
            val reader = Thread {
                output = runCatching {
                    process.inputStream.bufferedReader().use { it.readText() }
                }.getOrDefault("")
            }.apply { isDaemon = true }
            val stderrDrain = Thread {
                // 原来这里读完就丢，`pm install` 的失败原因（如 INSTALL_FAILED_*）正好写在
                // stderr 里，结果界面上只剩一句笼统的失败提示。
                errorOutput = runCatching {
                    process.errorStream.bufferedReader().use { it.readText() }
                }.getOrDefault("")
            }.apply { isDaemon = true }
            reader.start()
            stderrDrain.start()

            val finished = process.waitFor(EXEC_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                process.destroy()
                reader.join(300)
                stderrDrain.join(300)
            } else {
                reader.join(1000)
                stderrDrain.join(300)
            }
            val code = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1
            ExecResult(code == 0, code, output.trim(), errorOutput.trim())
        }.getOrElse {
            Log.w(TAG, "Shizuku 执行命令失败。", it)
            ExecResult(false, -1, "", it.message ?: it.javaClass.simpleName)
        }
    }
}
