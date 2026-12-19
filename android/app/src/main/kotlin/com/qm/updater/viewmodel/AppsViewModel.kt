package com.qm.updater.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qm.updater.data.ui.AppsUiState
import com.qm.updater.prefs.IgnoredAppsStore
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.AppsRepository
import com.qm.updater.util.Badger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AppsViewModel(
	private val repository: AppsRepository,
	private val prefs: Prefs,
	private val badger: Badger,
	private val ignoredStore: IgnoredAppsStore
) : ViewModel() {

	private val mutex = Mutex()
	private val state = MutableStateFlow<AppsUiState>(buildLoadingState())
	private val refreshing = MutableStateFlow(false)

	init {
		// 忽略列表可能从更新页或「已忽略的应用」页被改动：共享状态变化后刷新已安装列表，
		// 让忽略分组沉底、卡片图标与角标立即同步。
		viewModelScope.launch(Dispatchers.IO) {
			ignoredStore.packages.drop(1).collect { refresh(false) }
		}
	}

	fun state(): StateFlow<AppsUiState> = state

	fun refreshing(): StateFlow<Boolean> = refreshing.asStateFlow()

	/** 当前被忽略的应用包名列表（设置里的「已忽略的应用」页面共享此状态）。 */
	fun ignoredPackages(): StateFlow<List<String>> = ignoredStore.packages

	fun refresh(load: Boolean = true) = viewModelScope.launch(Dispatchers.IO) {
		mutex.withLock {
			refreshing.value = true
			ignoredStore.reload()
			try {
				if (load) state.value = buildLoadingState()
				badger.changeAppsBadge("")
				repository.getApps().collect {
					it.onSuccess { list ->
						// 继承上游的排序：先按名称，再让被忽略的应用沉底
						val apps = list
							.sortedWith(
								compareBy(String.CASE_INSENSITIVE_ORDER) { app ->
									app.name.ifEmpty { app.packageName }
								}
							)
							.sortedBy { it.ignored }
						state.value = AppsUiState.Success(
							apps,
							prefs.excludeSystem.get(),
							prefs.excludeStore.get(),
							prefs.excludeDisabled.get()
						)
						Log.i(
							"AppsViewModel",
							"已加载 " + apps.size + " 个应用（排除系统=" + prefs.excludeSystem.get() +
								", 排除商店=" + prefs.excludeStore.get() + ", 排除停用=" + prefs.excludeDisabled.get() + "）"
						)
						badger.changeAppsBadge(apps.size.toString())
					}.onFailure { ex ->
						state.value = AppsUiState.Error
						badger.changeAppsBadge("!")
						Log.e("AppsViewModel", "读取已安装应用失败。", ex)
					}
				}
			} finally {
				refreshing.value = false
			}
		}
	}

	fun onSystemClick() = toggleFilter { prefs.excludeSystem.put(!prefs.excludeSystem.get()) }

	fun onAppStoreClick() = toggleFilter { prefs.excludeStore.put(!prefs.excludeStore.get()) }

	fun onDisabledClick() = toggleFilter { prefs.excludeDisabled.put(!prefs.excludeDisabled.get()) }

	/** 忽略前是否需要二次确认（设置里可关）。 */
	fun confirmIgnore(): Boolean = prefs.confirmIgnore.get()

	/** 切换应用的忽略状态（写入共享存储，列表刷新由 [ignoredStore] 变更自动驱动）。 */
	fun ignore(packageName: String) = viewModelScope.launch(Dispatchers.IO) {
		ignoredStore.toggle(packageName)
	}

	/** 取消忽略指定应用（供设置里的「已忽略的应用」页面调用）。 */
	fun unignore(packageName: String) = viewModelScope.launch(Dispatchers.IO) {
		ignoredStore.remove(packageName)
	}

	private fun toggleFilter(block: () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
		block()
		refresh(false)
	}

	private fun buildLoadingState() = AppsUiState.Loading(
		prefs.excludeSystem.get(),
		prefs.excludeStore.get(),
		prefs.excludeDisabled.get()
	)
}
