package com.qm.updater.prefs

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 「已忽略的应用」单一数据源。
 *
 * 应用页、更新页（忽略按钮 / 二次确认）、设置页摘要与「已忽略的应用」页面共用同一个
 * 进程内状态：任一入口写入 [Prefs.ignoredApps] 后，所有收集者立即收到新列表，
 * 不再出现「更新页忽略了某个应用，但『已忽略的应用』页面里看不到」的分裂问题。
 */
class IgnoredAppsStore(private val prefs: Prefs) {

	private val state = MutableStateFlow(prefs.ignoredApps.get())

	/** 当前被忽略的应用包名列表（只读可观察）。 */
	val packages: StateFlow<List<String>> = state.asStateFlow()

	/** 当前快照（同步读取，供扫描前判定使用）。 */
	fun snapshot(): List<String> = state.value

	/** 以偏好存储为准重新读取（供下拉刷新等场景同步外部改动）。 */
	@Synchronized
	fun reload(): List<String> {
		val latest = prefs.ignoredApps.get()
		state.value = latest
		return latest
	}

	/** 加入忽略列表（已存在则保持原样，不切换）。 */
	@Synchronized
	fun add(packageName: String): List<String> {
		val current = state.value
		if (packageName.isBlank() || current.contains(packageName)) return current
		return persist(current + packageName)
	}

	/** 从忽略列表移除。 */
	@Synchronized
	fun remove(packageName: String): List<String> {
		val current = state.value
		if (!current.contains(packageName)) return current
		return persist(current.filterNot { it == packageName })
	}

	/** 切换忽略状态（应用页忽略按钮使用）。 */
	@Synchronized
	fun toggle(packageName: String): List<String> =
		if (state.value.contains(packageName)) remove(packageName) else add(packageName)

	private fun persist(updated: List<String>): List<String> {
		prefs.ignoredApps.put(updated)
		state.value = updated
		return updated
	}
}