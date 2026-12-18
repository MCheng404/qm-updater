package com.qm.updater.util

import com.qm.updater.R
import com.qm.updater.adb.AdbManager
import com.qm.updater.application.App
import com.qm.updater.prefs.Prefs
import java.io.File

/**
 * 安装方式。
 *
 * AUTO：有静默通道就用静默安装，否则走系统安装会话（每次需手动确认）
 * SESSION：始终走系统 PackageInstaller（需要用户确认，兼容性最好）
 * ROOT：始终走 su + pm install（完全静默，不可用时直接失败）
 * ADB：始终走无线调试 / Shizuku 提供的 shell（adbd 身份）执行 pm install，未连接直接失败
 */
object InstallMode {
    const val AUTO = 0
    const val SESSION = 1
    const val ROOT = 2
    const val ADB = 3
}

/** 当前可用的静默安装通道。 */
enum class SilentBackend {
    /** su + pm install。能力最全。 */
    ROOT,

    /** Shizuku（shell 身份）+ pm install。没有 root 时的替代方案。 */
    SHIZUKU,

    /** 应用自研无线 ADB 协议（自己的密钥 + 自己实现配对/传输/sync 推送 + pm install）。 */
    ADB,

    /** 无静默通道，只能走系统安装会话。 */
    NONE
}

/**
 * 选出当前应使用的静默安装通道。
 *
 * AUTO 模式的判定顺序是 **root → Shizuku → 自研无线 ADB → 无**：
 * root 能力更全，所以优先；其次用户启用且正在运行的 Shizuku；
 * 最后是应用自己的无线 ADB 通道（已完成配对且无线调试开关打开时）。
 *
 * 强制 ADB 模式：优先用自研无线 ADB（与 Shizuku 完全独立），没有配对信息时才回落到 Shizuku。
 */
suspend fun Prefs.silentBackend(): SilentBackend = when (installMode.get()) {
    InstallMode.ROOT -> SilentBackend.ROOT
    InstallMode.SESSION -> SilentBackend.NONE
    InstallMode.ADB -> when {
        AdbManager.isPaired() -> SilentBackend.ADB
        ShizukuShell.isRunning() -> SilentBackend.SHIZUKU
        else -> SilentBackend.NONE
    }
    else -> when {
        RootShell.isAvailable() -> SilentBackend.ROOT
        useShizuku.get() && ShizukuShell.isRunning() -> SilentBackend.SHIZUKU
        AdbManager.isPaired() && WirelessDebugging.isEnabled(App.instance) -> SilentBackend.ADB
        else -> SilentBackend.NONE
    }
}

/** 是否有静默安装通道可用。 */
suspend fun Prefs.canSilentInstall(): Boolean = silentBackend() != SilentBackend.NONE

/** 兼容旧调用点：是否走 root 通道。 */
suspend fun Prefs.isRootInstall(): Boolean = silentBackend() == SilentBackend.ROOT

/**
 * 用当前可用的静默通道安装。
 *
 * 两条通道共用 [RootInstaller] 里同一份「暂存 → pm install → 会话式分卷安装」实现，
 * 只有执行命令的方式不同。
 */
suspend fun Prefs.silentInstall(
    apks: List<File>,
    allowDowngrade: Boolean = false,
    grantPermissions: Boolean = false
): RootInstaller.Result {
    // 伪装 Play 安装来源：开启时把 installer 记为 com.android.vending
    val installer = if (fakePlayInstaller.get()) RootInstaller.PLAY_INSTALLER else null
    return when (silentBackend()) {
        SilentBackend.ROOT ->
            if (!RootShell.isAvailable()) {
                RootInstaller.Result(false, App.instance.getString(R.string.install_error_no_root))
            } else {
                RootInstaller.install(apks, allowDowngrade, grantPermissions, installer)
            }

        SilentBackend.SHIZUKU ->
            RootInstaller.installViaShizuku(apks, allowDowngrade, grantPermissions, installer)

        SilentBackend.ADB ->
            RootInstaller.installViaAdb(apks, allowDowngrade, grantPermissions, installer)

        SilentBackend.NONE -> {
            val msg = when (installMode.get()) {
                InstallMode.ADB -> R.string.install_error_no_adb
                InstallMode.ROOT -> R.string.install_error_no_root
                else -> R.string.install_error_no_silent_backend
            }
            RootInstaller.Result(false, App.instance.getString(msg))
        }
    }
}
