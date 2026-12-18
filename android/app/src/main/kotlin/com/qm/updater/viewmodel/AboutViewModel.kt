package com.qm.updater.viewmodel

import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.UriHandler
import androidx.lifecycle.viewModelScope
import com.qm.updater.R
import com.qm.updater.data.ui.AppInstallProgress
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.GitHubRepository
import com.qm.updater.repository.ReferenceDescriptionRepository
import com.qm.updater.repository.SelfUpdateCheckResult
import com.qm.updater.util.ApkCache
import com.qm.updater.util.Downloader
import com.qm.updater.util.InstallLog
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.SnackBar
import com.qm.updater.util.Stringer
import com.qm.updater.util.UpdatesNotification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 应用自身版本检查 / 更新弹窗的状态机阶段。 */
enum class SelfUpdatePhase {
	IDLE,
	CHECKING,
	UP_TO_DATE,
	AVAILABLE,
	NO_COMPATIBLE_ASSET,
	FAILED
}

/**
 * 应用自身更新状态（关于页「检查版本 / 更新版本」与全局更新悬浮弹窗共用）。
 *
 * 与更新页的 AppUpdate 列表分开维护：自身更新走同一个 [InstallViewModel] 下载安装通道，
 * 但界面需要一个独立的弹窗状态，包含版本日志、下载进度以及暂停/继续/取消。
 */
@Immutable
data class SelfUpdateState(
	val phase: SelfUpdatePhase = SelfUpdatePhase.IDLE,
	val latestVersion: String = "",
	val update: AppUpdate? = null,
	val error: String? = null,
	val dialogVisible: Boolean = false,
	val installing: Boolean = false,
	val downloading: Boolean = false,
	val paused: Boolean = false,
	val progress: Long = 0L,
	val total: Long = 0L
)

/** 关于页「开源引用」描述加载 + 应用自身版本检查/更新。 */
class AboutViewModel(
	private val references: ReferenceDescriptionRepository,
	private val github: GitHubRepository,
	private val stringer: Stringer,
	downloader: Downloader,
	installer: SessionInstaller,
	prefs: Prefs,
	private val snackBar: SnackBar,
	installLog: InstallLog,
	notification: UpdatesNotification,
	cache: ApkCache
) : InstallViewModel(downloader, installer, prefs, snackBar, stringer, installLog, notification, cache) {

	companion object {
		private const val TAG = "AboutViewModel"
	}

	private val selfUpdate = MutableStateFlow(SelfUpdateState())
	private var checkJob: Job? = null
	private var autoChecked = false

	/** 进度刷新节流，避免每个 8 KB 分块都触发弹窗重组与 Markdown 重排。 */
	private var lastProgressAt = 0L
	private var lastProgressValue = 0L

	fun referenceDescriptions(): StateFlow<Map<String, String>> = references.descriptions()

	/** 进入关于页时触发；缓存新鲜时内部直接跳过网络请求。 */
	fun refreshReferenceDescriptions() {
		viewModelScope.launch {
			try {
				references.refresh()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.w(TAG, "刷新引用仓库描述失败：${e.message ?: e.javaClass.simpleName}")
			}
		}
	}

	fun selfUpdateState(): StateFlow<SelfUpdateState> = selfUpdate.asStateFlow()

	/** 启动时自动检查一次；只在完成引导后触发，且每个进程只检查一次。 */
	fun autoCheckSelfUpdate() {
		if (autoChecked) return
		autoChecked = true
		checkSelfUpdate(notify = false, openDialogIfAvailable = true)
	}

	/**
	 * 检查自身新版本。
	 *
	 * @param notify 手动检查时用 Snackbar 反馈结果；启动静默检查不打扰用户。
	 * @param openDialogIfAvailable 发现新版本时是否自动打开悬浮更新弹窗。
	 */
	fun checkSelfUpdate(notify: Boolean = true, openDialogIfAvailable: Boolean = true) {
		val current = selfUpdate.value
		if (current.phase == SelfUpdatePhase.CHECKING || current.installing) return
		checkJob?.cancel()
		selfUpdate.value = current.copy(
			phase = SelfUpdatePhase.CHECKING,
			error = null,
			update = null,
			latestVersion = "",
			dialogVisible = false
		)
		checkJob = viewModelScope.launch {
			try {
				when (val result = github.checkSelfUpdate()) {
					is SelfUpdateCheckResult.Available -> {
						selfUpdate.value = selfUpdate.value.copy(
							phase = SelfUpdatePhase.AVAILABLE,
							latestVersion = result.latestVersion,
							update = result.update,
							error = null,
							dialogVisible = openDialogIfAvailable
						)
						if (notify) {
							snackBar.snackBar(
								viewModelScope,
								stringer.get(R.string.self_update_found, result.latestVersion)
							)
						}
					}

					is SelfUpdateCheckResult.UpToDate -> {
						selfUpdate.value = selfUpdate.value.copy(
							phase = SelfUpdatePhase.UP_TO_DATE,
							latestVersion = result.latestVersion,
							update = null,
							error = null,
							dialogVisible = false
						)
						if (notify) {
							snackBar.snackBar(
								viewModelScope,
								stringer.get(R.string.self_update_up_to_date, result.latestVersion)
							)
						}
					}

					is SelfUpdateCheckResult.NoCompatibleAsset -> {
						selfUpdate.value = selfUpdate.value.copy(
							phase = SelfUpdatePhase.NO_COMPATIBLE_ASSET,
							latestVersion = result.latestVersion,
							update = null,
							error = null,
							dialogVisible = false
						)
						if (notify) {
							snackBar.snackBar(
								viewModelScope,
								stringer.get(R.string.self_update_no_asset, result.latestVersion)
							)
						}
					}
				}
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.w(TAG, "检查应用自身更新失败：${e.message ?: e.javaClass.simpleName}")
				val message = e.message ?: e.javaClass.simpleName
				selfUpdate.value = selfUpdate.value.copy(
					phase = SelfUpdatePhase.FAILED,
					update = null,
					error = message,
					dialogVisible = false
				)
				if (notify) {
					snackBar.snackBar(
						viewModelScope,
						stringer.get(R.string.self_update_failed, message)
					)
				}
			}
		}
	}

	/** 关于页「更新版本」：已有候选则直接打开弹窗，否则先检查再打开。 */
	fun openSelfUpdateDialog() {
		val current = selfUpdate.value
		when {
			current.update != null -> selfUpdate.value = current.copy(dialogVisible = true)
			current.phase == SelfUpdatePhase.CHECKING || current.installing -> Unit
			else -> checkSelfUpdate(notify = true, openDialogIfAvailable = true)
		}
	}

	fun dismissSelfUpdateDialog() {
		if (!selfUpdate.value.dialogVisible) return
		selfUpdate.value = selfUpdate.value.copy(dialogVisible = false)
	}

	/** 开始或继续下载/安装；暂停后再次调用会从保留的分段文件续传。 */
	fun startOrResumeSelfUpdate(uriHandler: UriHandler) {
		val current = selfUpdate.value
		val update = current.update ?: return
		if (current.installing && !current.paused) return
		install(update, uriHandler)
	}

	fun pauseSelfUpdate() {
		val update = selfUpdate.value.update ?: return
		if (!selfUpdate.value.downloading) return
		pauseInstall(update.id)
	}

	fun cancelSelfUpdate() {
		val update = selfUpdate.value.update ?: return
		cancelInstall(update.id)
	}

	// ---------- InstallViewModel 回调（只追踪当前自身更新条目） ----------

	private fun isSelfUpdateId(id: Int): Boolean = selfUpdate.value.update?.id == id

	override fun onInstallingChanged(id: Int, installing: Boolean) {
		if (!isSelfUpdateId(id)) return
		val current = selfUpdate.value
		selfUpdate.value = current.copy(
			installing = installing,
			downloading = if (installing) current.downloading else false,
			paused = if (installing) current.paused else false,
			progress = if (installing) current.progress else 0L,
			total = if (installing) current.total else 0L
		)
	}

	override fun onPausedChanged(id: Int, paused: Boolean) {
		if (!isSelfUpdateId(id)) return
		selfUpdate.value = selfUpdate.value.copy(paused = paused)
	}

	override fun onDownloadingChanged(id: Int, downloading: Boolean) {
		if (!isSelfUpdateId(id)) return
		selfUpdate.value = selfUpdate.value.copy(downloading = downloading)
	}

	override fun onInstallProgress(progress: AppInstallProgress) {
		if (!isSelfUpdateId(progress.id)) return
		val current = selfUpdate.value
		val now = System.currentTimeMillis()
		val newValue = progress.progress ?: current.progress
		val total = current.total
		val advancedEnough = total <= 0L ||
			newValue - lastProgressValue > total / 100 ||
			newValue >= total
		if (now - lastProgressAt < 200L && !advancedEnough) return
		lastProgressAt = now
		lastProgressValue = newValue
		selfUpdate.value = current.copy(
			progress = progress.progress ?: current.progress,
			total = progress.total ?: current.total
		)
	}

	override fun onInstalled(id: Int) {
		if (!isSelfUpdateId(id)) return
		val current = selfUpdate.value
		val version = current.update?.version ?: current.latestVersion
		selfUpdate.value = current.copy(
			phase = SelfUpdatePhase.UP_TO_DATE,
			latestVersion = version,
			update = null,
			dialogVisible = false,
			installing = false,
			downloading = false,
			paused = false,
			progress = 0L,
			total = 0L,
			error = null
		)
	}

	override fun onInstallFailed(id: Int) {
		if (!isSelfUpdateId(id)) return
		selfUpdate.value = selfUpdate.value.copy(
			installing = false,
			downloading = false,
			paused = false,
			progress = 0L,
			total = 0L
		)
	}
}