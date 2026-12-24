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
import com.qm.updater.domain.AppGrouping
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
import kotlinx.coroutines.joinAll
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
	private val batchRunning = MutableStateFlow(false)
	private val batchTotal = MutableStateFlow(0)
	private var batchJob: kotlinx.coroutines.Job? = null

	/**
	 * 进度回调节流，避免每个 8 KB 数据块都重组整个列表。
	 *
	 * 按 id 分桶：原实现用一对全局的「上次时间/上次进度」，「全部安装」串行跑时勉强能用，
	 * 但只要有两个条目同时在下载（不同 id 互不排斥），A 的进度就会把 B 的节流窗口顶掉，
	 * 导致 B 的进度条长时间不刷新。
	 */
	private val lastProgressAt = java.util.concurrent.ConcurrentHashMap<Int, Long>()
	private val lastProgressValue = java.util.concurrent.ConcurrentHashMap<Int, Long>()

	/** 保护 state 的读改写：渐进扫描在 IO 线程写状态，安装回调在主线程写状态。 */
	private val stateLock = Any()

	/** 本轮扫描期间已安装成功的包名：迟到的旧扫描快照不得把已更新应用重新塞回列表。 */
	private val installedDuringScan = HashSet<String>()

	fun state(): StateFlow<UpdatesUiState> = state

	/** 下拉刷新动画的状态；首个结果到达即结束，不必等所有源跑完。 */
	fun refreshing(): StateFlow<Boolean> = refreshing.asStateFlow()

	/** 一键更新批量会话是否正在进行（用于按钮切换进度/取消态与显隐动画）。 */
	fun batchRunning(): StateFlow<Boolean> = batchRunning.asStateFlow()

	/** 当前一键更新会话的目标应用数（进入批量会话瞬间即可展示 0/N，不等首个任务开始）。 */
	fun batchTotal(): StateFlow<Int> = batchTotal.asStateFlow()

	fun refresh(load: Boolean = true) = viewModelScope.launch(Dispatchers.IO) {
		mutex.withLock {
			refreshing.value = true
			try {
				synchronized(stateLock) { installedDuringScan.clear() }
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
	 * 全部安装（并行下载 + 串行安装管线）。
	 *
	 * 之前是一个接一个 `performInstall` 串行执行：前一个应用还在下载/等系统确认时，
	 * 后面的应用连下载都不会开始，多应用更新总耗时等于逐个耗时相加。
	 *
	 * 现在所有条目同时启动：
	 *  - 下载阶段受 [Downloader] 内部并发门限制（同时最多两个文件，各自多线程分段），
	 *    前一个下完进入安装阶段后释放下载槽位，后面的立即开始下载；
	 *  - 安装阶段由 SessionInstaller 的会话锁与 RootInstaller 的全局安装锁串行化，
	 *    不会出现多个安装确认框/多个 pm install 相互抢会话；
	 *  - 每个条目仍各自登记协程句柄与去重集合，暂停/继续/取消互不影响；
	 *  - 全局进度条由 InstallLog 汇总多任务进度与「已完成/总数」。
	 */
	fun installAll() {
		// compareAndSet 同步占位：即使快速双击/两个入口同时触发，也只会启动一轮批量更新
		if (!batchRunning.compareAndSet(expect = false, update = true)) return
		batchJob = viewModelScope.launch(Dispatchers.IO) {
			try {
				// 按应用归并后每个包最多选一个推荐来源；正在安装/暂停的组不参与本次批量。
				val targets = AppGrouping.oneClickTargets(state.value.updates())
				if (targets.isEmpty()) return@launch
				// 先把候选 id 全部登记去重，再按真正拿到的任务数登记批量会话：
				// 若先按候选数 beginBatch，碰到已被其他入口占用的 id 时总数会偏大，
				// 会话永远凑不满「已完成 >= 总数」，迷你胶囊的计数会残留到下一次安装。
				val claimed = targets.filter { markInFlight(it.id) }
				if (claimed.isEmpty()) return@launch
				batchTotal.value = claimed.size
				if (claimed.size > 1) installLog.beginBatch(claimed.size)
				val jobs = ArrayList<kotlinx.coroutines.Job>(claimed.size)
				for (update in claimed) {
					val id = update.id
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
					jobs += itemJob
				}
				jobs.joinAll()
			} finally {
				batchJob = null
				batchRunning.value = false
				batchTotal.value = 0
			}
		}
	}

	/**
	 * 取消当前一键更新会话中的全部任务（含已暂停、正在等待安装确认的应用）。
	 * 与单个取消一样：清理半成品并让卡片恢复可更新状态。
	 */
	fun cancelBatch() = viewModelScope.launch {
		// 取消批量父协程会级联取消仍在下载/安装的子任务（各自 catch CancellationException 复位状态）
		batchJob?.cancel()
		// 已暂停的任务协程早已自然结束，不在父协程子任务里，需要逐个走取消复位
		pausedIds.toList().forEach { cancelInstall(it) }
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
		synchronized(stateLock) {
			state.value = UpdatesUiState.Success(
				state.value.mutableUpdates().setIsInstalling(id, installing),
				state.value.scannedAppCount(),
				state.value.systemAppsIncluded()
			)
		}
	}

	override fun onPausedChanged(id: Int, paused: Boolean) {
		synchronized(stateLock) {
			state.value = UpdatesUiState.Success(
				state.value.mutableUpdates().setInstallFlags(id, paused = paused),
				state.value.scannedAppCount(),
				state.value.systemAppsIncluded()
			)
		}
	}

	override fun onDownloadingChanged(id: Int, downloading: Boolean) {
		synchronized(stateLock) {
			state.value = UpdatesUiState.Success(
				state.value.mutableUpdates().setInstallFlags(id, downloading = downloading),
				state.value.scannedAppCount(),
				state.value.systemAppsIncluded()
			)
		}
	}

	override fun onInstallProgress(progress: AppInstallProgress) {
		// 节流：最多每 200 ms 且进度至少前进 1% 才刷新一次 UI
		val now = System.currentTimeMillis()
		synchronized(stateLock) {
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
			state.value = UpdatesUiState.Success(
				state.value.mutableUpdates().setProgress(progress),
				state.value.scannedAppCount(),
				state.value.systemAppsIncluded()
			)
		}
	}

	override fun onInstalled(id: Int) {
		lastProgressAt.remove(id)
		lastProgressValue.remove(id)
		synchronized(stateLock) {
			// 从本页启动时能直接找到 id；从「应用/搜索」页启动时 id 不同，
			// 通过 InstallLog 记录的包名仍然能定位并清理同包名的所有候选。
			val installed = state.value.updates().firstOrNull { it.id == id }
			val packageName = installed?.packageName ?: installLog.packageFor(id)
			if (!packageName.isNullOrBlank()) installedDuringScan.add(packageName)
			val remaining = state.value.mutableUpdates().filterNot { item ->
				item.id == id || (!packageName.isNullOrBlank() && item.packageName == packageName)
			}
			setLocalUpdatesLocked(remaining)
		}
	}

	override fun onInstallFailed(id: Int) {
		lastProgressAt.remove(id)
		lastProgressValue.remove(id)
		synchronized(stateLock) {
			state.value = UpdatesUiState.Success(
				state.value.mutableUpdates().setIsInstalling(id, false),
				state.value.scannedAppCount(),
				state.value.systemAppsIncluded()
			)
		}
	}

	private fun setSuccess(scan: UpdateScan) {
		synchronized(stateLock) {
			val merged = mergeScanWithLocalInstallState(scan.updates)
			val filtered = filterIgnored(merged)
			state.value = UpdatesUiState.Success(filtered, scan.scannedApps, scan.systemAppsIncluded)
			// 角标必须是「归并后的应用数」——界面上一行是一个应用，
			// 若按来源条目数计数，会出现角标 14 而列表只有 12 条的不一致（实测）。
			badger.changeUpdatesBadge(filtered.map { it.packageName }.distinct().size.toString())
		}
	}

	/**
	 * 把迟到的渐进扫描结果与本地安装状态合并。
	 *
	 * 渐进扫描在用户开始下载后仍可能继续吐出旧快照：如果直接替换列表，
	 * 正在下载/暂停的条目会瞬间退回普通更新卡片（多任务时表现为「下载卡片退化」），
	 * 已安装完成的条目也会在安装回调之后被旧快照重新加回列表并永久残留。
	 *
	 * 因此：正在安装/暂停的包整组保留本地条目（含原 id、链接与进度），
	 * 已在本轮扫描期间安装成功的包从旧快照中剔除。
	 */
	private fun mergeScanWithLocalInstallState(incoming: List<AppUpdate>): List<AppUpdate> =
		mergeScanWithLocalState(incoming, state.value.updates(), installedDuringScan)

	/** 本地增删（忽略应用、安装成功移除）时保留本轮扫描到的应用数。 */
	private fun setLocalUpdates(updates: List<AppUpdate>) {
		synchronized(stateLock) { setLocalUpdatesLocked(updates) }
	}

	private fun setLocalUpdatesLocked(updates: List<AppUpdate>) {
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

/**
 * 渐进扫描与本地安装态的纯合并逻辑（独立成顶层函数以便单元测试）。
 *
 * - 正在安装 / 暂停 / 下载中的包：整组保留本地条目（保留原 id、链接与进度），防止扫描快照把
 *   下载卡片「退化」回普通更新卡片，也防止多任务时其它条目的状态被抹掉；
 * - 已在本轮扫描期间安装成功的包：即使旧快照里仍有该应用，也从结果中剔除，避免下载卡片残留。
 */
internal fun mergeScanWithLocalState(
	incoming: List<AppUpdate>,
	current: List<AppUpdate>,
	installedPackages: Set<String>
): List<AppUpdate> {
	val active = current.filter { it.isInstalling || it.paused || it.downloading }
	if (active.isEmpty() && installedPackages.isEmpty()) return incoming
	val activePackages = active.mapTo(HashSet()) { it.packageName }
	val result = ArrayList<AppUpdate>(incoming.size + active.size)
	for (item in incoming) {
		if (item.packageName in installedPackages || item.packageName in activePackages) continue
		result.add(item)
	}
	result.addAll(active.filter { it.packageName !in installedPackages })
	return result
}
