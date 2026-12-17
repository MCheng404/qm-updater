package com.qm.updater.data.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.ui.graphics.vector.ImageVector
import com.qm.updater.R

/**
 * 底部导航的三个主页面。
 *
 * 搜索已合并进「应用」与「更新」页面，不再占用独立标签：
 *  - 应用页：搜索已安装应用 + 在线来源；
 *  - 更新页：过滤当前更新列表。
 * 底栏右侧可选显示独立搜索按钮（默认关闭，见设置 → 外观）。
 *
 * 图标使用 Material 矢量图标（`Icons.Rounded.*`）而不是 Miuix 图标：
 * 双前端架构下 Miuix 与 Liquid Glass 共用同一份导航数据，Material 图标两边都能直接渲染。
 */
sealed class Screen(
	val route: String,
	@StringRes val resourceId: Int,
	val icon: ImageVector
) {
	data object Apps : Screen("apps", R.string.tab_apps, Icons.Rounded.GridView)
	data object Updates : Screen("updates", R.string.tab_updates, Icons.Rounded.SystemUpdate)
	data object Settings : Screen("settings", R.string.tab_settings, Icons.Rounded.Settings)
}

/**
 * 启动默认界面偏好（设置 → 外观 → 启动与导航）。
 *
 * [LAST] 保持原有行为（回到上次停留的标签页）；其余值固定映射到一个主界面。
 * [SEARCH] 继续保留旧偏好值：搜索没有独立页面，改为打开「应用」页并自动展开搜索。
 * 只在冷启动创建 NavHost 时读取一次，切换后下一次启动生效。
 */
object StartScreen {
	const val LAST = 0
	const val APPS = 1
	const val SEARCH = 2
	const val UPDATES = 3
	const val SETTINGS = 4

	const val MAX = SETTINGS

	/** 旧版独立搜索页的路由，仅用于读取历史 lastTab 偏好并迁移。 */
	const val LEGACY_SEARCH_ROUTE = "search"

	/** 偏好值 → 路由；[LAST] 或非法值返回 null（由调用方回落到 lastTab）。 */
	fun routeOf(value: Int): String? = when (value) {
		APPS -> Screen.Apps.route
		// 搜索页已合并到应用页：路由仍指向应用页，由 shouldStartWithSearch 负责展开搜索。
		SEARCH -> Screen.Apps.route
		UPDATES -> Screen.Updates.route
		SETTINGS -> Screen.Settings.route
		else -> null
	}

	/** 该启动偏好是否应自动展开搜索面板。 */
	fun opensSearch(value: Int): Boolean = value == SEARCH

	val allRoutes: Set<String> = setOf(
		Screen.Apps.route, Screen.Updates.route, Screen.Settings.route
	)
}