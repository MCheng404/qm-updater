package com.qm.updater.util

import android.util.Log
import com.qm.updater.prefs.Prefs

/**
 * 一次性配置迁移。
 *
 * 背景：偏好项是持久化的，新增的「默认值」对**已经装过本应用的用户不会生效**。
 * 实测：设备上残留 `githubProxyId=0`（直连），导致 GitHub 源持续被 403 限流，
 * 而代码里把默认值改成镜像也救不回来。
 *
 * 因此用一个自增的 configVersion 做一次性迁移；迁移只覆盖"旧默认值"，
 * 用户之后仍可在设置里自由改回直连，且不会被再次覆盖。
 */
object Migrations {

    private const val TAG = "Migrations"

    /** 当前配置版本。每次需要新的迁移时 +1 并补一条分支。 */
    private const val CURRENT_VERSION = 2

    fun run(prefs: Prefs) {
        val stored = runCatching { prefs.configVersion.get() }.getOrDefault(0)
        if (stored >= CURRENT_VERSION) return

        // 只有全部迁移都成功才推进 configVersion。
        // 原实现无论成败都把版本推到最新，导致某条迁移失败后永远不会再重试。
        var allSucceeded = true

        if (stored < 2) {
            // v2：主题去掉「动态取色 / 纯黑 AMOLED」，动态取色独立为强调色来源。
            // 旧主题 3（跟随系统动态取色）→ 主题跟随系统 + 强调色来源跟随系统；
            // 旧主题 4（AMOLED 纯黑）→ 主题深色；
            // 曾自定义过强调色的用户保留自定义来源，其余新默认从当前应用背景取色。
            val result = runCatching {
                val legacyTheme = prefs.theme.get()
                val legacyAccent = prefs.accentColor.get()
                when (legacyTheme) {
                    3 -> {
                        prefs.theme.put(0)
                        prefs.accentSource.put(1)
                    }
                    4 -> {
                        prefs.theme.put(1)
                        if (legacyAccent != 0xFF3482FF.toInt()) prefs.accentSource.put(2)
                    }
                    else -> if (legacyAccent != 0xFF3482FF.toInt()) prefs.accentSource.put(2)
                }
            }
            result.onFailure {
                allSucceeded = false
                Log.e(TAG, "迁移 v2 失败，将在下次启动重试。", it)
            }
            if (result.isSuccess) Log.i(TAG, "已应用配置迁移 v2：主题与强调色来源拆分。")
        }

        if (stored < 1) {
            // v1：国内线路默认生效。
            // 0 号选项是「直连官方」，属于历史默认值；迁移到 1 号（已实测可用）：
            //   · F-Droid  -> 1 = 清华 TUNA 镜像
            //   · GitHub   -> 1 = gh-proxy.org（实测支持 API；历史上 1 号曾指向已失效的 ghproxy.net）
            val result = runCatching {
                prefs.fdroidMirrorId.put(1)
                prefs.githubProxyId.put(1)
            }
            result.onFailure {
                allSucceeded = false
                Log.e(TAG, "迁移 v1 失败，将在下次启动重试。", it)
            }
            if (result.isSuccess) Log.i(TAG, "已应用配置迁移 v1：F-Droid 与 GitHub 默认线路切换为国内可用镜像。")
        }

        if (allSucceeded) {
            runCatching { prefs.configVersion.put(CURRENT_VERSION) }
                .onFailure { Log.e(TAG, "写入配置版本失败。", it) }
        }
    }
}
