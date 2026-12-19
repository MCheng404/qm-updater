package com.qm.updater.viewmodel

import androidx.lifecycle.viewModelScope
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.SearchUiState
import com.qm.updater.data.ui.removeId
import com.qm.updater.data.ui.setInstallFlags
import com.qm.updater.data.ui.setIsInstalling
import com.qm.updater.data.ui.setProgress
import com.qm.updater.repository.SearchRepository
import com.qm.updater.util.Downloader
import com.qm.updater.util.InstallLog
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.SnackBar
import com.qm.updater.util.ApkCache
import com.qm.updater.util.Stringer
import com.qm.updater.util.UpdatesNotification
import com.qm.updater.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch


class SearchViewModel(
	private val searchRepository: SearchRepository,
	downloader: Downloader,
	installer: SessionInstaller,
	prefs: Prefs,
	snackBar: SnackBar,
	stringer: Stringer,
	installLog: InstallLog,
	notification: UpdatesNotification,
	cache: ApkCache
) : InstallViewModel(downloader, installer, prefs, snackBar, stringer, installLog, notification, cache) {

	private val state = MutableStateFlow<SearchUiState>(SearchUiState.Empty)
	private var searchJob: Job? = null
	private var activeQuery: String = ""

	/**
	 * 请求令牌：界面线程递增、IO 协程读取。
	 *
	 * 必须 @Volatile —— 否则 IO 线程可能读到旧值，迟到的旧查询结果会覆盖新查询的结果。
	 */
	@Volatile
	private var requestToken: Long = 0L

	fun state(): StateFlow<SearchUiState> = state

	/**
	 * 立即清空搜索结果并取消进行中的请求（输入防抖期间也要清掉旧查询结果，
	 * 避免界面短暂显示与当前关键词不匹配的在线条目）。
	 */
	fun clear() {
		cancelActiveSearch()
		activeQuery = ""
		requestToken++
		state.value = SearchUiState.Empty
	}

	/**
	 * 提交搜索（现代化重写）。
	 *
	 *  - 新请求立即取消旧请求（`Job.cancel()` + 递增 token 双重保护），
	 *    旧查询的迟到结果不可能覆盖新结果；
	 *  - 相同查询已完成或正在进行时不重复发请求（防抖定时器与软键盘搜索键同时触发时只发一次）；
	 *  - [force] 为 true 时（用户按键盘「搜索」键）即使结果已存在也强制刷新。
	 */
	fun search(text: String, force: Boolean = false) {
		val query = text.trim()
		if (query.isEmpty()) {
			clear()
			return
		}
		if (!force && query == activeQuery && state.value != SearchUiState.Error) return

		cancelActiveSearch()
		activeQuery = query
		val token = ++requestToken
		state.value = SearchUiState.Loading

		searchJob = viewModelScope.launch(Dispatchers.IO) {
			searchRepository.search(query).collect { result ->
				if (token != requestToken) return@collect
				result.onSuccess { apps ->
					state.value = SearchUiState.Success(apps)
				}.onFailure {
					state.value = SearchUiState.Error
				}
			}
		}
	}

	private fun cancelActiveSearch() {
		searchJob?.cancel()
		searchJob = null
	}

	override fun onInstallingChanged(id: Int, installing: Boolean) {
		state.value = SearchUiState.Success(
			state.value.mutableUpdates().setIsInstalling(id, installing)
		)
	}

	override fun onPausedChanged(id: Int, paused: Boolean) {
		state.value = SearchUiState.Success(
			state.value.mutableUpdates().setInstallFlags(id, paused = paused)
		)
	}

	override fun onDownloadingChanged(id: Int, downloading: Boolean) {
		state.value = SearchUiState.Success(
			state.value.mutableUpdates().setInstallFlags(id, downloading = downloading)
		)
	}

	override fun onInstallProgress(progress: AppInstallProgress) {
		state.value = SearchUiState.Success(state.value.mutableUpdates().setProgress(progress))
	}

	override fun onInstalled(id: Int) {
		state.value = SearchUiState.Success(state.value.mutableUpdates().removeId(id))
	}

	override fun onInstallFailed(id: Int) {
		state.value = SearchUiState.Success(state.value.mutableUpdates().setIsInstalling(id, false))
	}
}