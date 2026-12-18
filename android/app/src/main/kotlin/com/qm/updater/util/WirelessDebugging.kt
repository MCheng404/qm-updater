package com.qm.updater.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * 无线调试（Android 11+）的状态读取与页面跳转。
 *
 * ## 为什么需要「候选组件」这一层
 * 系统**没有**公开指向「无线调试」页面的 intent action：官方文档只教用户
 * 设置 → 开发者选项 → 无线调试 一路点进去。AOSP 里的页面是
 * `com.android.settings.Settings$WirelessDebuggingActivity`，部分厂商换成了
 * 自己的 Activity 名，而 MIUI / HyperOS 干脆把入口做进了开发者选项列表里
 * （在真机上用 `dumpsys package com.android.settings` 只能看到
 * `Settings$DevelopmentSettingsActivity`）。
 *
 * 所以这里按「能直达就直达」的顺序探测：逐个显式组件尝试，失败退到开发者选项，
 * 再失败退到设置首页，并把最终落点告诉界面，让界面能提示用户下一步点哪里。
 */
object WirelessDebugging {

    /** Settings.Global 中的开关键；AOSP 自 Android 11 起使用该键。 */
    private const val KEY_ADB_WIFI_ENABLED = "adb_wifi_enabled"

    /** 无线调试总开关是否打开（读 Settings.Global，不需要任何权限）。 */
    fun isEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, KEY_ADB_WIFI_ENABLED, 0) == 1
    }.getOrDefault(false)

    /** 开发者选项是否已解锁。 */
    fun isDeveloperOptionsEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }.getOrDefault(false)

    /** 打开无线调试相关设置页。 */
    fun open(context: Context): Level {
        val candidates = listOf(
            // AOSP / Pixel / 多数类原生
            ComponentName("com.android.settings", "com.android.settings.Settings\$WirelessDebuggingActivity"),
            ComponentName("com.android.settings", "com.android.settings.development.WirelessDebuggingActivity"),
            // Android 11 早期版本用的名字
            ComponentName("com.android.settings", "com.android.settings.wifi.debugging.WifiDebuggingActivity"),
            // Google 版 Settings 的部分机型
            ComponentName("com.google.android.settings", "com.google.android.settings.development.wireless.WirelessDebuggingActivity")
        )
        candidates.forEach { component ->
            if (start(context, Intent().setComponent(component))) return Level.WIRELESS
        }
        if (start(context, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))) return Level.DEVELOPER
        if (start(context, Intent(Settings.ACTION_SETTINGS))) return Level.SETTINGS
        return Level.FAILED
    }

    private fun start(context: Context, intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // 先 resolveActivity 过滤：显式组件不存在时直接 startActivity 会抛
        // ActivityNotFoundException，部分 ROM 上还会闪一下空白转场。
        if (context.packageManager.resolveActivity(intent, 0) == null) return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** 实际落点，界面据此给出「还得自己点两下」的提示。 */
    enum class Level { WIRELESS, DEVELOPER, SETTINGS, FAILED }
}