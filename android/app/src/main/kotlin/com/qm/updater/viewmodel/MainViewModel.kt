package com.qm.updater.viewmodel

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.qm.updater.data.ui.ActiveInstallState
import com.qm.updater.data.ui.Screen
import com.qm.updater.data.ui.StartScreen
import com.qm.updater.prefs.Prefs
import com.qm.updater.util.InstallLog
import com.qm.updater.util.UpdatesNotification
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch


class MainViewModel(
	private val prefs: Prefs,
	private val installLog: InstallLog,
	private val updatesNotification: UpdatesNotification
) : ViewModel() {

	val screens = listOf(Screen.Apps, Screen.Updates, Screen.Settings)

	/** 仅首次组合时触发首轮刷新；Activity 配置变化重建界面时不会重复发起整轮网络扫描。 */
	private var initialRefreshRequested = false

	/**
	 * 触发一次全量刷新（仅首次有效）。
	 *
	 * 刷新动画不再由这里集中管理——它属于各自列表页（AppsViewModel / UpdatesViewModel），
	 * 这样「更新页先出结果就先收起动画」不必等应用列表也跑完，
	 * 也避免了上游那种「Flow 不结束则下拉动画永远转」的问题。
	 */
	fun refresh(appsViewModel: AppsViewModel, updatesViewModel: UpdatesViewModel) {
		if (initialRefreshRequested) return
		initialRefreshRequested = true
		viewModelScope.launch {
			appsViewModel.refresh(false)
			updatesViewModel.refresh(false)
		}
	}

	/**
	 * 处理来自通知的 Intent。
	 *
	 * 上游这里还负责解析 PackageInstaller 的安装结果广播并据此解锁安装锁——
	 * 那条链路（Activity + ActivityResultLauncher）在用户取消时会把锁永久占住，
	 * 现在安装结果完全由 SessionInstaller 内部通过 SessionCallback 收敛，已整体删除。
	 */
	fun processIntent(
		intent: Intent?,
		updatesViewModel: UpdatesViewModel,
		navController: NavController
	) {
		if (intent?.action == UpdatesNotification.UpdateAction) {
			navigateTo(navController, Screen.Updates.route)
			// 已有列表时不清空为 Loading：刷新期间保留当前内容，只更新刷新指示器
			updatesViewModel.refresh(load = false)
			// 消费掉动作，避免 Activity 因配置变化/重建时重复触发导航与刷新
			intent.action = null
		}
	}

	fun navigateTo(navController: NavController, route: String) = navController.navigate(route) {
		popUpTo(navController.graph.findStartDestination().id) { saveState = true }
		launchSingleTop = true
		restoreState = true
		prefs.lastTab.put(route)
	}

	/**
	 * 上次停留的主界面。
	 *
	 * 旧版本留下的 `search` 路由迁移到「应用」页（搜索会在该页自动展开）；
	 * 其他历史遗留的非法路由回落到「更新」页，避免 NavHost 启动崩溃。
	 */
	fun getLastRoute(): String {
		val last = prefs.lastTab.get()
		if (last == StartScreen.LEGACY_SEARCH_ROUTE) return Screen.Apps.route
		return last.takeIf { it in StartScreen.allRoutes } ?: Screen.Updates.route
	}

	/**
	 * 冷启动的起始界面：优先使用用户在设置中定制的默认界面（启动页偏好），
	 * 选「上次停留的界面」时回落到 [getLastRoute]。
	 */
	fun getStartRoute(): String = StartScreen.routeOf(prefs.startScreen.get()) ?: getLastRoute()

	/**
	 * 冷启动后是否应自动展开搜索面板：
	 *  - 启动界面设为「搜索」（旧偏好值 2，实际落在应用页）；
	 *  - 或启动界面为「上次停留」且上次停留在旧版独立搜索页。
	 */
	fun shouldStartWithSearch(): Boolean {
		val start = prefs.startScreen.get()
		if (StartScreen.opensSearch(start)) return true
		return StartScreen.routeOf(start) == null && prefs.lastTab.get() == StartScreen.LEGACY_SEARCH_ROUTE
	}

	fun cancelCurrentInstall() = installLog.cancelCurrentInstall()

	/** 底栏上方全局安装进度条状态。 */
	fun activeInstall(): StateFlow<ActiveInstallState?> = installLog.activeInstall()

	/** 供设置页在开启定时检查时调用。 */
	fun notificationHelper() = updatesNotification
}