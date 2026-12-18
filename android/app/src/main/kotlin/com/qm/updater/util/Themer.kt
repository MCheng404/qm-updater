package com.qm.updater.util

import com.qm.updater.prefs.Prefs
import com.qm.updater.ui.theme.ThemePref
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 主题状态。
 *
 * 上游只保存「深色/浅色」布尔值，无法表达「跟随系统」；
 * 改用 Miuix 后直接持有主题偏好值（0 跟随系统 / 1 深色 / 2 浅色）。
 */
class Themer(private val prefs: Prefs) {

    private val theme = MutableStateFlow(ThemePref.normalize(prefs.theme.get()))

    fun flow() = theme

    fun setTheme(value: Int) {
        val normalized = ThemePref.normalize(value)
        theme.value = normalized
        prefs.theme.put(normalized)
    }
}
