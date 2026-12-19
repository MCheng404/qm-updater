package com.qm.updater.viewmodel

import androidx.lifecycle.viewModelScope
import com.qm.updater.data.ui.ApkMirrorSource
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.UpdateScan
import com.qm.updater.data.ui.UpdatesUiState
import com.qm.updater.data.ui.removeId
import com.qm.updater.data.ui.setInstallFlags
import com.qm.updater.data.ui.setIsInstalling
import com.qm.updater.data.ui.setProgress
import com.qm.updater.prefs.IgnoredAppsStore
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.UpdatesRepository
import com.qm.updater.util.ApkCache
import com.qm.updater.util.Badger
import com.qm.updater.util.Downloader
import com.qm.updater.util.InstallLog
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.SnackBar
import com.qm.updater.util.Stringer
import com.qm.updater.util.UpdatesNotification
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext


class UpdatesViewModel(
	private val updatesRepository: UpdatesRepository,
	downloader: Downloader,
	installer: SessionInstaller,
	private val prefs: Prefs,
	private val badger: Badger,
	snackBar: SnackBar,
	stringer: Stringer,
	installLog: InstallLog,
	notification: UpdatesNotification,
	cache: ApkCache,
	private val ignoredStore: IgnoredAppsStore
) : InstallViewModel(downloader, installer, prefs, snackBar, stringer, installLog, notification, cache) {

	private val mutex = Mutex()
	private val state = MutableStateFlow<UpdatesUiState>(UpdatesUiState.Loading)
	private val refreshing = MutableStateFlow(false)

	/**
	 * 进度回调节流，避免每个 8 KB 数据块都重组整个列表。
	 *
	 * 按 id 分桶：原实现用一对全局的「上次时间/上次进度」，「全部安装」串行跑时勉强能用，
	 * 但只要有两个条目同时在下载（不同 id 互不排斥），A 的进度就会把 B 的节流窗口顶掉，
	 * 导致 B 的进度条长时间不刷新。
	 */
	private val lastProgressAt = java.util.concurrent.ConcurrentHashMap<Int, Long>()
	private val lastProgressValue = java.util.concurrent.ConcurrentHashMap<Int, Long>()

	fun state(): StateFlow<UpdatesUiState> = state

	/** 下拉刷新动画的状态；首个结果到达即结束，不必等所有源跑完。 */
	fun refreshing(): StateFlow<Boolean> = refreshing.asStateFlow()

	fun refresh(load: Boolean = true) = viewModelScope.launch(Dispatchers.IO) {
		mutex.withLock {
			refreshing.value = true
			try {
				if (load) state.value = UpdatesUiState.Loading
				badger.changeUpdatesBadge("")
				// 渐进式扫描：多个源往往在很短时间内连续返回结果。合并/限频 UI 更新
				// （约 9fps），避免冷启动时连续触发整页玻璃列表重组与布局造成掉帧；
				// 每个源的新结果都会合并为最新一份，最终状态不会丢失。
				updatesRepository.updates().conflate().collect { scan ->
					setSuccess(scan)
					// 渐进式扫描：第一批结果到手就可以收起刷新动画
					refreshing.value = false
					delay(110)
				}
			} finally {
				refreshing.value = false
			}
		}
	}

	/**
	 * 全部安装。
	 *
	 * 按顺序逐个安装：SessionInstaller 内部串行，且未 Root 时每个包都要等用户确认，
	 * 并行触发会造成多个安装会话互相干扰。
	 *
	 * 每个条目都注册自己的 [InstallViewModel] 任务句柄并加入去重集合，
	 * 这样安装过程中用户仍可单独「取消」当前条目 —— 原实现直接在一个大协程里循环，
	 * 导致取消按钮找不到对应 Job，点了没反应。
	 */
	fun installAll() = viewModelScope.launch(Dispatchers.IO) {
		val targets = state.value.updates()
			.toList()
			.filter { it.source != ApkMirrorSource && !it.isInstalling }
		if (targets.size > 1) installLog.beginBatch(targets.size)
		for (update in targets) {
			val id = update.id
			if (!markInFlight(id)) continue
			pausedIds.remove(id)
			// beginInstall 会同步驱动列表状态与前台服务，按约定回到主线程执行
			withContext(Dispatchers.Main.immediate) { beginInstall(update) }
			val itemJob = launch(start = CoroutineStart.LAZY) {
				try {
					performInstall(update)
				} finally {
					clearInFlight(id)
					installJobs.remove(id)
				}
			}
			installJobs[id] = itemJob
			itemJob.start()
			itemJob.join()
		}
	}

	/** 忽略某个应用前是否需要二次确认（与应用页共用同一个设置项）。 */
	fun confirmIgnore(): Boolean = prefs.confirmIgnore.get()

	/**
	 * 忽略应用（包名级）。
	 *
	 * 写入共享的 [IgnoredAppsStore]，使「已忽略的应用」页面与设置摘要立即显示该应用；
	 * 同时把当前列表里该包名下的全部更新条目移除并同步角标。
	 */
	fun ignoreApp(packageName: String) = viewModelScope.launch(Dispatchers.IO) {
		ignoredStore.add(packageName)
		val remaining = state.value.updates().filterNot { it.packageName == packageName }
		setLocalUpdates(remaining)
	}

	override fun onInstallingChanged(id: Int, installing: Boolean) {
		state.value = UpdatesUiState.Success(
			state.value.mutableUpdates().setIsInstalling(id, installing),
			state.value.scannedAppCount(),
			state.value.systemAppsIncluded()
		)
	}

	override fun onPausedChanged(id: Int, paused: Boolean) {
		state.value = UpdatesUiState.Success(
			state.value.mutableUpdates().setInstallFlags(id, paused = paused),
			state.value.scannedAppCount(),
			state.value.systemAppsIncluded()
		)
	}

	override fun onDownloadingChanged(id: Int, downloading: Boolean) {
		state.value = UpdatesUiState.Success(
			state.value.mutableUpdates().setInstallFlags(id, downloading = downloading),
			state.value.scannedAppCount(),
			state.value.systemAppsIncluded()
		)
	}

	override fun onInstallProgress(progress: AppInstallProgress) {
		// 节流：最多每 200 ms 且进度至少前进 1% 才刷新一次 UI
		val now = System.currentTimeMillis()
		val total = state.value.updates().firstOrNull { it.id == progress.id }?.total ?: 0L
		val value = progress.progress ?: 0L
		val previousAt = lastProgressAt[progress.id] ?: 0L
		val previousValue = lastProgressValue[progress.id] ?: 0L
		val advancedEnough = total <= 0L ||
			value - previousValue > total / 100 ||
			value >= total
		if (now - previousAt < 200L && !advancedEnough) return
		lastProgressAt[progress.id] = now
		lastProgressValue[progress.id] = value
		state.value = UpdatesUiState.Success(state.value.mutableUpdates().setProgress(progress), state.value.scannedAppCount(), state.value.systemAppsIncluded())
	}

	override fun onInstalled(id: Int) {
		lastProgressAt.remove(id)
		lastProgressValue.remove(id)
		setLocalUpdates(state.value.mutableUpdates().removeId(id))
	}

	override fun onInstallFailed(id: Int) {
		lastProgressAt.remove(id)
		lastProgressValue.remove(id)
		state.value = UpdatesUiState.Success(state.value.mutableUpdates().setIsInstalling(id, false), state.value.scannedAppCount(), state.value.systemAppsIncluded())
	}

	private fun setSuccess(scan: UpdateScan) {
		val filtered = filterIgnored(scan.updates)
		state.value = UpdatesUiState.Success(filtered, scan.scannedApps, scan.systemAppsIncluded)
		// 角标必须是「归并后的应用数」——界面上一行是一个应用，
		// 若按来源条目数计数，会出现角标 14 而列表只有 12 条的不一致（实测）。
		badger.changeUpdatesBadge(filtered.map { it.packageName }.distinct().size.toString())
	}

	/** 本地增删（忽略应用、安装成功移除）时保留本轮扫描到的应用数。 */
	private fun setLocalUpdates(updates: List<AppUpdate>) {
		val filtered = filterIgnored(updates)
		state.value = UpdatesUiState.Success(
			filtered,
			state.value.scannedAppCount(),
			state.value.systemAppsIncluded()
		)
		badger.changeUpdatesBadge(filtered.map { it.packageName }.distinct().size.toString())
	}

	/**
	 * 过滤掉已忽略的内容：
	 *  - 包名级忽略列表（[IgnoredAppsStore]）：忽略后即使本轮渐进扫描还在吐结果，也不会把该应用重新带回列表；
	 *  - 旧版按更新 id 记录的忽略项（[Prefs.ignoredVersions]）：保留向后兼容，避免升级后旧忽略失效。
	 */
	private fun filterIgnored(updates: List<AppUpdate>): List<AppUpdate> {
		val ignoredVersions = prefs.ignoredVersions.get()
		val ignoredPackages = ignoredStore.snapshot().toSet()
		return updates.filter { it.packageName !in ignoredPackages && !ignoredVersions.contains(it.id) }
	}
}
