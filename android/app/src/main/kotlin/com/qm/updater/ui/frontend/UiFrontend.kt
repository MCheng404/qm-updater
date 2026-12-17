package com.qm.updater.ui.frontend

import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 双前端架构。
 *
 * 应用的全部界面只写一份业务逻辑与页面骨架，皮肤层（主题、组件、导航栏、卡片、开关…）
 * 由 [LocalUiFrontend] 决定走哪一套实现：
 *
 *  - [MIUIX]        HyperOS 风格前端（Miuix 0.9.5-rc06），默认，所有版本可用；
 *  - [LIQUID_GLASS] 液态玻璃前端（Glasmio 0.1.7 + AndroidLiquidGlass/backdrop 2.0.2
 *                   + androidx graphics-shapes 1.1.0），要求 Android 12+（API 31）。
 *
 * 切换入口在「设置 → 外观 → 界面风格」，写入 [com.qm.updater.prefs.Prefs.uiFrontend]，
 * 点击即整棵树重组，无需重启 Activity。
 */
enum class UiFrontend(val id: Int) {
	MIUIX(0),
	LIQUID_GLASS(1);

	/** 当前设备能否渲染该前端（Glasmio 要求 API 31+）。 */
	val supported: Boolean
		get() = this != LIQUID_GLASS || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

	companion object {
		const val DEFAULT_ID = 0

		fun fromId(id: Int): UiFrontend = entries.firstOrNull { it.id == id } ?: MIUIX
	}
}

/** 当前设备上实际生效的前端：不支持的组合自动回落 [UiFrontend.MIUIX]，避免低版本设备崩溃。 */
fun UiFrontend.effective(): UiFrontend = if (supported) this else UiFrontend.MIUIX

/** 皮肤层所在前端的 CompositionLocal；所有 `Ui*` 组件据此分叉。 */
val LocalUiFrontend = staticCompositionLocalOf { UiFrontend.MIUIX }