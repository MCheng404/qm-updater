package com.qm.updater.util

import android.util.Log
import com.qm.updater.R
import com.qm.updater.adb.AdbManager
import com.qm.updater.application.App
import com.qm.updater.util.RootShell.quote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 基于 root（su）的静默安装。
 *
 * 上游实现为一行 `pm install -r <app 私有 cache 路径>`，在国内 ROM + 现代 Android 上几乎必然失败，
 * 原因是 `pm install` 实际由 system_server 执行，而 system_server 受 SELinux 限制，
 * **无法读取应用私有目录**（/data/user/0/<pkg>/cache/...）。典型报错：
 *   Failure [INSTALL_FAILED_INVALID_URI: Failed to open ... Permission denied]
 *
 * 正确做法：先把 APK 复制到 /data/local/tmp（644），再执行 pm install，最后清理。
 * 多个 APK（split / xapk）走 `pm install-multiple`。
 */
object RootInstaller {

    private const val TAG = "RootInstaller"
    /** 从 `pm install-create` 的 "Success: created install session [123456]" 里取出会话号。 */
    private val SESSION_ID = Regex("""\[(\d+)\]""")

    private const val STAGING_DIR = "/data/local/tmp"

    /**
     * 全局串行化静默安装（Root / Shizuku / 自研 ADB 三条通道共用）。
     *
     * 多应用并行下载时，各应用下载完成后会同时进入安装阶段；如果两个 pm install
     * 同时跑，会互相抢占 installd 会话与 /data/local/tmp 暂存槽位，表现为随机失败。
     * 只锁安装阶段：下载、解包等耗时步骤仍在锁外并行执行。
     */
    private val installLock = Mutex()

    data class Result(val success: Boolean, val message: String = "")

    /**
     * 伪装安装来源（installer）包名。
     *
     * `pm install -i <pkg>` 会把安装来源记录为 <pkg>。这里传 Google Play 的包名，
     * 让「更新后要回到 Play 渠道」的 app（getInstallerPackageName()==com.android.vending）
     * 认为更新包来自 Play 商店，从而避免「请在 Google Play 中安装/更新」类拦截。
     *
     * 边界（务必如实告知用户）：
     * - 只改 PackageManager 记录的来源标签，**不能**绕过 Play Integrity / SafetyNet
     *   或 app 内嵌 Play Core 更新校验（那些需要 Play 服务认证，伪装无解）。
     * - 仅 Root / Shizuku 的 pm install 通道可指定；系统会话安装（非静默）由系统
     *   记录调用方包名，无法伪装。
     */
    const val PLAY_INSTALLER = "com.android.vending"

    suspend fun install(
        apk: File,
        allowDowngrade: Boolean = false,
        grantPermissions: Boolean = false,
        installerPackage: String? = null
    ) = install(listOf(apk), allowDowngrade, grantPermissions, installerPackage)

    /**
     * 走 Shizuku 的同一套安装逻辑。
     *
     * 之所以把执行器参数化而不是复制一份：分卷会话式安装那段逻辑（install-create →
     * install-write → install-commit，以及任一步失败要 install-abandon）是踩过坑才写对的，
     * 复制两份必然随时间走偏。这里只换「怎么执行命令」，安装流程本身保持唯一一份。
     */
    suspend fun installViaShizuku(
        apks: List<File>,
        allowDowngrade: Boolean = false,
        grantPermissions: Boolean = false,
        installerPackage: String? = null
    ) = installWith(ShizukuShell::exec, apks, allowDowngrade, grantPermissions, installerPackage)

    /**
     * 走应用自研的无线 ADB 通道安装。
     *
     * 与 root/Shizuku 的区别只有两点：
     *  - 命令执行改为通过自研 ADB 连接的 `shell:` 服务；
     *  - APK 暂存（应用私有目录 adb shell 读不到）改为通过 `sync:` 服务把文件推送到
     *    `/data/local/tmp`，而不是 `cp`。
     * 后续的 `pm install` / 会话式分卷安装逻辑与另外两条通道完全一致。
     */
    suspend fun installViaAdb(
        apks: List<File>,
        allowDowngrade: Boolean = false,
        grantPermissions: Boolean = false,
        installerPackage: String? = null
    ): Result {
        val connection = try {
            AdbManager.connectPreferred(8000)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.w(TAG, "连接自研 ADB 失败。", t)
            return Result(false, t.message ?: t.javaClass.simpleName)
        }
        return try {
            installWith(
                exec = { command -> connection.shell(command) },
                apks = apks,
                allowDowngrade = allowDowngrade,
                grantPermissions = grantPermissions,
                installerPackage = installerPackage,
                stageFiles = { files, staged ->
                    var error: ExecResult? = null
                    for (i in files.indices) {
                        val message = connection.push(files[i], staged[i])
                        if (message != null) {
                            error = ExecResult(false, 1, "", message)
                            break
                        }
                    }
                    error
                }
            )
        } finally {
            runCatching { connection.close() }
        }
    }

    /**
     * @param apks 待安装的 APK 文件（可位于应用私有目录）
     * @param allowDowngrade 传 -d，允许版本降级
     * @param grantPermissions 传 -g，安装时授予全部运行时权限
     * @param installerPackage 传 -i <pkg>，把安装来源记录为指定包（如伪装 Play 商店）
     */
    suspend fun install(
        apks: List<File>,
        allowDowngrade: Boolean = false,
        grantPermissions: Boolean = false,
        installerPackage: String? = null
    ): Result = installWith(RootShell::exec, apks, allowDowngrade, grantPermissions, installerPackage)

    /**
     * 安装流程本体。命令由 [exec] 执行，因此同一套逻辑既能跑在 su 上，也能跑在 Shizuku 上。
     * 注意：这里**不再检查 root 是否可用**，可用性由调用方判断（两条通道的判断方式不同）。
     */
    private suspend fun installWith(
        exec: suspend (String) -> ExecResult,
        apks: List<File>,
        allowDowngrade: Boolean,
        grantPermissions: Boolean,
        installerPackage: String?,
        stageFiles: (suspend (List<File>, List<String>) -> ExecResult?)? = null
    ): Result {
        if (apks.isEmpty()) return Result(false, App.instance.getString(R.string.install_error_no_apk))
        val invalid = apks.firstOrNull { !it.exists() || it.length() == 0L }
        if (invalid != null) return Result(false, App.instance.getString(R.string.install_error_apk_missing, invalid.name))

        val staged = apks.map { "$STAGING_DIR/qm-${randomUUID()}.apk" }
        return installLock.withLock {
        try {
            withContext(Dispatchers.IO) {
                // 1) 暂存到 system_server 可读的公共目录：
                //    root/Shizuku 用 cp，自研 ADB 用 sync 推送（stageFiles 非空时走后者）
                val stageResult: ExecResult? = if (stageFiles != null) {
                    stageFiles(apks, staged)
                } else {
                    val stageCmd = buildString {
                        // set -e 只服务于 cp：暂存失败必须立刻中断。
                        appendLine("set -e")
                        apks.forEachIndexed { i, f ->
                            appendLine("cp ${quote(f.absolutePath)} ${quote(staged[i])}")
                            // chmod 是尽力而为，绝不能让它阻断安装。
                            // 实测（小米 15 / HyperOS / KernelSU）chmod 会间歇性返回 EPERM
                            // （SELinux 策略限制），而暂存文件由 root 创建、installd 以 root 读取，
                            // 权限位本来就非必需 —— 之前这里配合 set -e 会直接让整次安装失败。
                            appendLine("chmod 644 ${quote(staged[i])} 2>/dev/null || true")
                        }
                    }
                    exec(stageCmd).let { if (it.success) null else it }
                }
                if (stageResult != null) {
                    return@withContext Result(false, App.instance.getString(R.string.install_error_stage_failed, (stageResult.stderr.ifBlank { stageResult.stdout }).trim()))
                }

                // 2) 安装到当前前台用户（兼容小米分身等多用户场景）
                val user = currentUserId(exec)
                val flags = buildString {
                    append(" -r")
                    if (allowDowngrade) append(" -d")
                    if (grantPermissions) append(" -g")
                    // 指定安装来源（伪装 Play 等）；仅 root/shell 通道的 pm install 支持
                    if (!installerPackage.isNullOrBlank()) append(" -i ${quote(installerPackage)}")
                }
                val verb = if (staged.size > 1) "install-session" else "install"
                val installResult = if (staged.size == 1) {
                    exec("pm install$flags --user $user ${quote(staged[0])}")
                } else {
                    installSplits(exec, staged, flags, user)
                }
                val output = installResult.stdout
                val errorOutput = installResult.stderr
                // Shizuku 通道是分开读两个流的，而 `pm install` 的失败原因（INSTALL_FAILED_*）
                // 在不少 ROM 上正好写在 stderr 里；root 通道已合并流、ADB 通道不区分，stderr 为空。
                val combined = listOf(output, errorOutput).filter { it.isNotBlank() }.joinToString("\n").trim()
                Log.i(TAG, "pm $verb (user=$user) -> exit=${installResult.exitCode}\n$combined")

                // pm install 在部分 ROM 上即使失败也返回 0，因此不能只看退出码
                val failed = !installResult.success ||
                    combined.contains("Failure", ignoreCase = true) ||
                    !output.contains("Success", ignoreCase = true)

                if (failed) Result(false, combined.ifBlank { App.instance.getString(R.string.install_error_pm_failed_no_output, verb) })
                else Result(true, output)
            }
        } catch (cancelled: CancellationException) {
            // 用户取消：把取消原样抛给调用方（下面的 finally 仍会以 NonCancellable 清理暂存文件），
            // 否则调用方会把「已取消」当成「安装失败」并弹失败提示。
            throw cancelled
        } catch (t: Throwable) {
            Log.e(TAG, "Root 安装异常。", t)
            Result(false, t.message ?: t.javaClass.simpleName)
        } finally {
            // 3) 无论成败都清理暂存文件，避免 /data/local/tmp 堆积。
            //    必须放在 NonCancellable 里：exec 是挂起函数，协程被取消（用户点取消 / 页面退出）时
            //    它会立刻抛 CancellationException，rm 根本不会执行，几十上百 MB 的暂存文件就泄漏了。
            withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { exec("rm -f " + staged.joinToString(" ") { quote(it) }) }
            }
            // 注意：**不要**在这里删除调用方传进来的 APK。
            // 所有调用方（InstallViewModel / McpBridgeImpl / SessionInstaller.installXapk）都自己在
            // finally 里清理；这里再删一次会把「命中缓存」路径下的缓存文件一起删掉，
            // 导致安装包缓存功能在静默安装通道下完全失效（装一次缓存就没了，失败还要重下）。
        }
        }
    }

    /**
     * 多分卷（xapk / apks）的 Root 安装：会话式。
     *
     * 为什么不用 `pm install-multiple`：本机实测（小米 15 / Android 17 / HyperOS）
     * `pm install-multiple` 与 `cmd package install-multiple` **都不存在**，
     * 直接返回 `Unknown command`、退出码 255 —— 也就是上游那条路径在任何情况下都不可能成功，
     * 而它此前只被记为一条日志，外层还会把它当成"已提交"。
     *
     * 正确做法是 PackageInstaller 的会话流程，`pm install-create` 在本机实测可用：
     *   install-create -S <总字节> → install-write -S <单卷字节> <会话> <卷名> <路径> → install-commit
     * 任一步失败都要 install-abandon，否则残留的会话会占住 installd 的槽位。
     */
    private suspend fun installSplits(
        exec: suspend (String) -> ExecResult,
        staged: List<String>,
        flags: String,
        user: Int
    ): ExecResult {
        // /data/local/tmp 暂存文件在部分 SELinux/权限组合下，应用进程侧 File.length() 会读到 0；
        // 因此优先经执行安装的 root/su 通道跑 stat 读真实字节数，读不到再回落本地长度，
        // 两端都拿不到时记 0（未知），避免用错误的 0 去预分配会话/卷大小。
        val remoteSizes = runCatching {
            val r = exec("stat -c %s " + staged.joinToString(" ") { quote(it) })
            if (r.success) StagedSizeResolver.parseStatSizes(r.stdout, staged.size)
            else List(staged.size) { null }
        }.getOrDefault(List(staged.size) { null })
        val sizes = StagedSizeResolver.resolve(
            local = staged.map { File(it).length() },
            remote = remoteSizes
        )
        val total = sizes.sum()
        val create = exec("pm install-create$flags --user $user -S $total")
        val sessionId = SESSION_ID.find(create.stdout)?.groupValues?.get(1)
            ?: return ExecResult(
                false, create.exitCode, create.stdout,
                App.instance.getString(
                    R.string.install_error_create_session,
                    create.stdout.trim().ifBlank { create.stderr.trim() }
                )
            )

        for ((index, path) in staged.withIndex()) {
            val write = exec(
                "pm install-write -S ${sizes[index]} $sessionId split$index.apk ${quote(path)}"
            )
            // 卷名只要在会话内唯一即可，真正的分卷名来自各 APK 的清单
            if (!write.stdout.contains("Success", ignoreCase = true)) {
                exec("pm install-abandon $sessionId")
                return ExecResult(
                    false, write.exitCode, write.stdout,
                    App.instance.getString(
                        R.string.install_error_write_split,
                        index,
                        write.stdout.trim().ifBlank { write.stderr.trim() }
                    )
                )
            }
        }

        val commit = exec("pm install-commit $sessionId")
        // commit 失败时残留会话会占住 installd 槽位，必须主动 abandon；
        // 成功提交的会话已被系统消费，不能再 abandon。
        if (!commit.success || !commit.stdout.contains("Success", ignoreCase = true)) {
            runCatching { exec("pm install-abandon $sessionId") }
        }
        return commit
    }

    /** 读取当前前台用户 id；失败时回退到 0。执行器由调用方传入，两条通道各用各的。 */
    private suspend fun currentUserId(exec: suspend (String) -> ExecResult): Int = runCatching {
        // ExecResult.stdout 是整段字符串（不是行列表），因此这里按行切分后再取第一个整数
        exec("am get-current-user")
            .stdout
            .lineSequence()
            .firstNotNullOfOrNull { it.trim().toIntOrNull() }
    }.getOrNull() ?: 0

    /** 卸载（供后续功能使用）。 */
    suspend fun uninstall(packageName: String, keepData: Boolean = false): Result {
        val k = if (keepData) " -k" else ""
        val r = RootShell.exec("pm uninstall$k ${quote(packageName)}")
        val out = (r.stdout + System.lineSeparator() + r.stderr).trim()
        return Result(r.success && out.contains("Success", true), out)
    }
}

/**
 * 分卷暂存文件大小的解析与决策（纯函数，便于单测）。
 *
 *  - [parseStatSizes]：解析 `stat -c %s file...` 的逐文件输出，每行一个十进制字节数；
 *    命令失败 / 某行非法 / 缺行时对应位置返回 null。
 *  - [resolve]：优先采用 shell 侧读到的真实字节数，其次本地 `File.length()`，都不可用记 0（未知）。
 */
internal object StagedSizeResolver {

    fun parseStatSizes(output: String, expectedCount: Int): List<Long?> {
        val lines = output.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        return (0 until expectedCount).map { i ->
            lines.getOrNull(i)?.toLongOrNull()?.takeIf { it >= 0L }
        }
    }

    fun resolve(local: List<Long>, remote: List<Long?>): List<Long> =
        local.indices.map { i ->
            remote.getOrNull(i)?.takeIf { it > 0L }
                ?: local.getOrElse(i) { 0L }.takeIf { it > 0L }
                ?: 0L
        }
}
