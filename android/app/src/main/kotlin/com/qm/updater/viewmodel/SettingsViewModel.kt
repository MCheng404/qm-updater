package com.qm.updater.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.qm.updater.data.extension.InstalledSourceExtension
import com.qm.updater.data.official.encodeOfficialCustomSite
import com.qm.updater.data.official.normalizeOfficialUrl
import com.qm.updater.data.official.parseOfficialCustomSites
import com.qm.updater.data.ui.BuiltInSource
import com.qm.updater.data.ui.SettingsSnapshot
import com.qm.updater.data.ui.SettingsUiState
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.AppsRepository
import com.qm.updater.repository.SourceExtensionRepository
import com.qm.updater.service.GitHubRateLimitService
import com.qm.updater.ui.frontend.AppearanceLimits
import com.qm.updater.util.ApkCache
import com.qm.updater.util.ApkStorageLocation
import com.qm.updater.util.AppLog
import com.qm.updater.util.Clipboard
import com.qm.updater.util.RootShell
import com.qm.updater.util.ShizukuShell
import com.qm.updater.util.SnackBar
import com.qm.updater.util.Stringer
import com.qm.updater.util.Themer
import com.qm.updater.util.mcp.McpServer
import com.qm.updater.util.mcp.McpState
import com.qm.updater.util.net.MirrorResolver
import com.qm.updater.util.net.NetworkDiagnostics
import com.qm.updater.util.net.NodeRefresher
import com.qm.updater.worker.UpdatesWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File


class SettingsViewModel(
	private val prefs: Prefs,
	private val clipboard: Clipboard,
	private val appsRepository: AppsRepository,
	/** 仅用于按需初始化 WorkManager（定时检查更新），避免冷启动时在主线程初始化 WorkManager。 */
	private val context: Context,
	private val themer: Themer,
	private val snackBar: SnackBar,
	private val stringer: Stringer,
	private val diagnostics: NetworkDiagnostics,
	private val resolver: MirrorResolver,
	private val mcpServer: McpServer,
	private val extensionRepository: SourceExtensionRepository,
	private val apkCache: ApkCache,
	private val githubService: GitHubRateLimitService
) : ViewModel() {

	companion object {
		const val PULL_BUSY_ID = "pull"
	}

	/** 扩展设置页的一次性操作状态（拉取/刷新中、最近一次错误）。 */
	data class ExtensionOperation(
		val busy: Boolean = false,
		val busyId: String? = null,
		val error: String? = null
	)

	/** 网络诊断的界面状态。 */
	sealed interface DiagnosticsState {
		data object Idle : DiagnosticsState
		data class Running(
			val completed: Int = 0,
			val total: Int = 0,
			val results: List<NetworkDiagnostics.Result> = emptyList()
		) : DiagnosticsState

		data class Done(
			val results: List<NetworkDiagnostics.Result>,
			val elapsedMs: Long = 0L
		) : DiagnosticsState
	}

	/** GitHub REST API 每小时配额状态（`/rate_limit` 不计入配额）。 */
	data class GithubRateLimitState(
		val loading: Boolean = false,
		val authenticated: Boolean = false,
		val limit: Int = 0,
		val used: Int = 0,
		val remaining: Int = 0,
		val resetEpochSec: Long = 0L,
		val updatedAtMs: Long = 0L,
		val error: String? = null
	)

	/** Root 授权状态；null 表示尚未探测。 */
	sealed interface RootState {
		data object Unknown : RootState
		data object Checking : RootState
		data object Granted : RootState
		data object Denied : RootState
	}

	/** WorkManager 延迟到真正开启/调整定时检查时才初始化。 */
	private val workManager: WorkManager by lazy { WorkManager.getInstance(context.applicationContext) }

	private val storageLocation = ApkStorageLocation(context, prefs)

	private val screenState = MutableStateFlow<SettingsUiState>(SettingsUiState.Settings)
	private val snapshot = MutableStateFlow(readSnapshot())
	private val diagnosticsState = MutableStateFlow<DiagnosticsState>(DiagnosticsState.Idle)
	private val rootState = MutableStateFlow<RootState>(RootState.Unknown)
	private val extensionOperation = MutableStateFlow(ExtensionOperation())
	private val mirrorRevision = MutableStateFlow(0)
	private val githubRateLimitState = MutableStateFlow(GithubRateLimitState())
	private var githubRateLimitJob: Job? = null

	fun state(): StateFlow<SettingsSnapshot> = snapshot.asStateFlow()

	fun screen(): StateFlow<SettingsUiState> = screenState.asStateFlow()

	fun mirrorRevision(): StateFlow<Int> = mirrorRevision.asStateFlow()

	fun diagnostics(): StateFlow<DiagnosticsState> = diagnosticsState.asStateFlow()

	fun root(): StateFlow<RootState> = rootState.asStateFlow()

	fun extensionOperation(): StateFlow<ExtensionOperation> = extensionOperation.asStateFlow()

	fun githubRateLimit(): StateFlow<GithubRateLimitState> = githubRateLimitState.asStateFlow()

	fun extensions(): StateFlow<List<InstalledSourceExtension>> = extensionRepository.extensions()

	fun openAbout() { screenState.value = SettingsUiState.About }

	fun closeAbout() { screenState.value = SettingsUiState.Settings }

	fun refresh() { snapshot.value = readSnapshot() }

	// ---------------- 更新来源 ----------------

	fun setSourceEnabled(source: BuiltInSource, enabled: Boolean) = put {
		source.setEnabled(prefs, enabled)
	}

	fun setUseApkMirror(v: Boolean) = put { prefs.useApkMirror.put(v) }
	fun setApkMirrorMode(v: Int) = put { prefs.apkMirrorMode.put(v.coerceIn(0, 2)) }
	fun setUseGitHub(v: Boolean) = put { prefs.useGitHub.put(v) }
	fun setGithubToken(v: String) {
		put { prefs.githubToken.put(v.trim()) }
		githubRateLimitState.value = GithubRateLimitState()
		refreshGithubRateLimit()
	}

	/** 读取当前 GitHub 凭据的每小时配额（未配置令牌时返回匿名配额；仅点击/进入设置或小时刷新时调用）。 */
	fun refreshGithubRateLimit() {
		githubRateLimitJob?.cancel()
		githubRateLimitJob = viewModelScope.launch(Dispatchers.IO) {
			val previous = githubRateLimitState.value
			val tokenPresent = prefs.githubToken.get().isNotBlank()
			githubRateLimitState.value = previous.copy(loading = true, error = null)
			try {
				val response = githubService.getRateLimit()
				val core = response.resources?.core ?: response.rate
				if (core == null || core.limit <= 0) {
					val now = System.currentTimeMillis()
					githubRateLimitState.value = GithubRateLimitState(
						loading = false,
						authenticated = tokenPresent,
						updatedAtMs = now,
						error = "empty response"
					)
					return@launch
				}
				val remaining = core.remaining.coerceAtLeast(0)
				val used = (core.used ?: (core.limit - remaining)).coerceAtLeast(0)
				githubRateLimitState.value = GithubRateLimitState(
					loading = false,
					authenticated = tokenPresent,
					limit = core.limit,
					used = used,
					remaining = remaining,
					resetEpochSec = core.reset,
					updatedAtMs = System.currentTimeMillis(),
					error = null
				)
				AppLog.log("GitHub", "API 每小时配额：已访问 $used / ${core.limit}，剩余 $remaining")
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (e: Exception) {
				val message = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
				githubRateLimitState.value = previous.copy(
					loading = false,
					authenticated = tokenPresent,
					error = message
				)
				AppLog.log("GitHub", "获取 API 配额失败：$message")
			}
		}
	}
	fun setGithubUseReleases(v: Boolean) = put { prefs.githubUseReleases.put(v) }
	fun setGithubUseWorkflows(v: Boolean) = put { prefs.githubUseWorkflows.put(v) }

	// ---------------- 搜索源 ----------------

	fun setSearchEnabled(v: Boolean) = put { prefs.searchEnabled.put(v) }
	fun setSearchSourceEnabled(source: BuiltInSource, enabled: Boolean) = put {
		source.setSearchEnabled(prefs, enabled)
	}
	fun setSearchFilterAds(v: Boolean) = put { prefs.searchFilterAds.put(v) }
	fun setSearchFilterQuickGames(v: Boolean) = put { prefs.searchFilterQuickGames.put(v) }
	fun setSearchFilterReservation(v: Boolean) = put { prefs.searchFilterReservation.put(v) }
	fun setUseGitLab(v: Boolean) = put { prefs.useGitLab.put(v) }
	fun setUseFdroid(v: Boolean) = put { prefs.useFdroid.put(v) }
	fun setUseIzzy(v: Boolean) = put { prefs.useIzzy.put(v) }
	fun setUseAptoide(v: Boolean) = put { prefs.useAptoide.put(v) }
	fun setUseApkPure(v: Boolean) = put { prefs.useApkPure.put(v) }
	fun setUsePlay(v: Boolean) = put { prefs.usePlay.put(v) }
	fun setUseTencent(v: Boolean) = put { prefs.useTencent.put(v) }
	fun setUseXiaomi(v: Boolean) = put { prefs.useXiaomi.put(v) }
	fun setUseVivo(v: Boolean) = put { prefs.useVivo.put(v) }
	fun setUseOfficial(v: Boolean) = put { prefs.useOfficial.put(v) }

	/** 添加自定义官网；地址非法返回 false。重复地址视为成功（不重复写入）。 */
	fun addOfficialCustomSite(name: String, packageName: String, url: String): Boolean {
		val normalized = normalizeOfficialUrl(url) ?: return false
		val existing = parseOfficialCustomSites(prefs.officialCustomSites.get())
		if (existing.any { it.url == normalized }) return true
		val entry = encodeOfficialCustomSite(name, packageName, normalized)
		put {
			val lines = prefs.officialCustomSites.get().lines().filter { it.isNotBlank() } + entry
			prefs.officialCustomSites.put(lines.joinToString("\n"))
		}
		return true
	}

	/** 移除指定地址的自定义官网（兼容地址格式差异）。 */
	fun removeOfficialCustomSite(url: String) {
		val target = normalizeOfficialUrl(url) ?: url.trim()
		put {
			val kept = prefs.officialCustomSites.get().lines().filter { line ->
				val rawUrl = line.split('|').lastOrNull()?.trim() ?: return@filter true
				normalizeOfficialUrl(rawUrl) != target
			}
			prefs.officialCustomSites.put(kept.joinToString("\n"))
		}
	}

	// ---------------- 扩展设置 ----------------

	fun setExtensionEnabled(id: String, enabled: Boolean) {
		extensionRepository.setEnabled(id, enabled)
	}

	fun cloudCookieQuark(): String = prefs.cloudCookieQuark.get()

	fun cloudCookieBaidu(): String = prefs.cloudCookieBaidu.get()

	fun cloudCookiePan123(): String = prefs.cloudCookiePan123.get()

	/** 保存网盘直链解析使用的登录 Cookie；留空即清除。 */
	fun saveCloudCookies(quark: String, baidu: String, pan123: String) {
		put {
			prefs.cloudCookieQuark.put(quark.trim())
			prefs.cloudCookieBaidu.put(baidu.trim())
			prefs.cloudCookiePan123.put(pan123.trim())
		}
		snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.cloud_cookies_saved))
	}

	fun removeExtension(id: String) {
		if (extensionRepository.remove(id)) {
			extensionOperation.value = ExtensionOperation()
			snackBar.snackBar(
				viewModelScope,
				stringer.get(com.qm.updater.R.string.extensions_removed)
			)
		}
	}

	/** 恢复被删除的内置扩展示例。 */
	fun restoreBuiltinExtensions() {
		if (extensionRepository.restoreBuiltins()) {
			extensionOperation.value = ExtensionOperation()
			snackBar.snackBar(
				viewModelScope,
				stringer.get(com.qm.updater.R.string.extensions_builtin_restored)
			)
		}
	}

	/** 校验并保存手写 JSON 清单；失败时在页面内展示具体原因并返回 false。 */
	fun saveExtensionJson(rawJson: String): Boolean {
		val result = extensionRepository.installFromJson(rawJson)
		return result.fold(
			onSuccess = { extension ->
				extensionOperation.value = ExtensionOperation()
				snackBar.snackBar(
					viewModelScope,
					stringer.get(com.qm.updater.R.string.extensions_saved, extension.manifest.name)
				)
				true
			},
			onFailure = { error ->
				extensionOperation.value = ExtensionOperation(
					error = stringer.get(com.qm.updater.R.string.extension_invalid_json, extensionError(error))
				)
				false
			}
		)
	}

	/** 从 URL 拉取清单并安装/更新；网络操作在 ViewModel 协程中完成，失败时保留原扩展。 */
	fun pullExtension(rawUrl: String) {
		val url = rawUrl.trim()
		if (url.isEmpty()) {
			extensionOperation.value = ExtensionOperation(
				error = stringer.get(com.qm.updater.R.string.extension_url_invalid)
			)
			return
		}
		viewModelScope.launch {
			extensionOperation.value = ExtensionOperation(busy = true, busyId = PULL_BUSY_ID)
			val result = extensionRepository.installFromUrl(url)
			result.fold(
				onSuccess = { extension ->
					extensionOperation.value = ExtensionOperation()
					snackBar.snackBar(
						viewModelScope,
						stringer.get(com.qm.updater.R.string.extensions_pulled, extension.manifest.name)
					)
				},
				onFailure = { error ->
					val message = stringer.get(
						com.qm.updater.R.string.extension_pull_failed,
						extensionError(error)
					)
					extensionOperation.value = ExtensionOperation(error = message)
					snackBar.snackBar(viewModelScope, message)
				}
			)
		}
	}

	/** 按原清单地址刷新远程扩展；返回的 id 不一致时拒绝覆盖。 */
	fun refreshExtension(id: String) {
		viewModelScope.launch {
			extensionOperation.value = ExtensionOperation(busy = true, busyId = id)
			val result = extensionRepository.refresh(id)
			result.fold(
				onSuccess = { extension ->
					extensionOperation.value = ExtensionOperation()
					snackBar.snackBar(
						viewModelScope,
						stringer.get(com.qm.updater.R.string.extensions_refreshed, extension.manifest.name)
					)
				},
				onFailure = { error ->
					val message = stringer.get(
						com.qm.updater.R.string.extension_refresh_failed,
						extensionError(error)
					)
					extensionOperation.value = ExtensionOperation(error = message)
					snackBar.snackBar(viewModelScope, message)
				}
			)
		}
	}

	fun clearExtensionError() {
		if (extensionOperation.value.error != null) {
			extensionOperation.value = extensionOperation.value.copy(error = null)
		}
	}

	private fun extensionError(error: Throwable): String =
		error.message?.takeIf { it.isNotBlank() }
			?: stringer.get(com.qm.updater.R.string.extensions_unknown_error)

	// ---------------- 过滤 ----------------

	fun setIgnoreAlpha(v: Boolean) = put { prefs.ignoreAlpha.put(v) }
	fun setIgnoreBeta(v: Boolean) = put { prefs.ignoreBeta.put(v) }
	fun setIgnorePreRelease(v: Boolean) = put { prefs.ignorePreRelease.put(v) }
	fun setUseSafeStores(v: Boolean) = put { prefs.useSafeStores.put(v) }
	fun setExcludeSystem(v: Boolean) = put { prefs.excludeSystem.put(v) }
	fun setExcludeDisabled(v: Boolean) = put { prefs.excludeDisabled.put(v) }
	fun setExcludeStore(v: Boolean) = put { prefs.excludeStore.put(v) }

	// ---------------- 更新扫描范围 ----------------

	/** 允许更新系统应用。开启后系统应用（含预装后被更新的）会进入更新检查。 */
	fun setUpdateSystemApps(v: Boolean) = put { prefs.updateSystemApps.put(v) }

	/** 是否把应用商店安装的应用纳入更新检查。 */
	fun setUpdateStoreApps(v: Boolean) = put { prefs.updateStoreApps.put(v) }

	// ---------------- 安装 ----------------

	fun setInstallMode(value: Int) = put { prefs.installMode.put(value) }

	/** 静默安装时伪装安装来源为 Google Play（解决「请在 Play 安装/更新」类来源校验）。 */
	fun setFakePlayInstaller(v: Boolean) = put { prefs.fakePlayInstaller.put(v) }

	/** 主动申请一次 Root，用于验证 KernelSU/Magisk 是否放行。 */
	fun requestRoot() = viewModelScope.launch {
		rootState.value = RootState.Checking
		RootShell.invalidate()
		val granted = RootShell.isAvailable(force = true)
		rootState.value = if (granted) RootState.Granted else RootState.Denied
		snackBar.snackBar(
			viewModelScope,
			stringer.get(if (granted) com.qm.updater.R.string.root_granted else com.qm.updater.R.string.root_denied)
		)
	}

	// ---------------- 界面 ----------------

	fun setTheme(value: Int) = put { themer.setTheme(value) }

	/** 切换界面前端（双前端架构）：0 = Miuix，1 = Liquid Glass。 */
	fun setUiFrontend(value: Int) = put { prefs.uiFrontend.put(value.coerceIn(0, 1)) }

	fun setAndroidTvUi(v: Boolean) = put { prefs.androidTvUi.put(v) }
	fun setPlayTextAnimations(v: Boolean) = put { prefs.playTextAnimations.put(v) }

	/** GPU 加速（Haze 模糊底栏 / RenderEffect 壁纸柔化）：即时生效并持久化。 */
	fun setGpuAcceleration(v: Boolean) = put { prefs.gpuAcceleration.put(v) }

	/** 完成首次启动引导设置，之后启动不再自动弹出（仍可从设置重新进入）。 */
	fun completeOnboarding() = put { prefs.onboardingCompleted.put(true) }

	/** 启动应用时默认进入的主界面（0 = 上次停留，1..4 = 固定界面）；下次启动生效。 */
	fun setStartScreen(value: Int) = put { prefs.startScreen.put(value.coerceIn(0, com.qm.updater.data.ui.StartScreen.MAX)) }

	/** Miuix 悬浮底栏：即时生效并持久化，默认开启。 */
	fun setFloatingBottomBar(v: Boolean) = put { prefs.floatingBottomBar.put(v) }

	/** 底栏右侧独立搜索按钮（iOS 风格，仅悬浮底栏可用）：即时生效并持久化，默认关闭。 */
	fun setDockSearchButton(v: Boolean) = put { prefs.dockSearchButton.put(v) }

	/** 下载/安装全局通知栏位置：0 = 底部（默认），1 = 顶部。 */
	fun setInstallBannerPosition(value: Int) = put {
		prefs.installBannerPosition.put(value.coerceIn(com.qm.updater.data.ui.InstallBannerPosition.BOTTOM, com.qm.updater.data.ui.InstallBannerPosition.MAX))
	}

	/** 更新卡片来源列表始终展开：即时生效并持久化，默认关闭。 */
	fun setUpdateSourcesAlwaysExpanded(v: Boolean) = put { prefs.updateSourcesAlwaysExpanded.put(v) }

	/** 只显示最新版本来源、隐藏旧版本来源：默认开启。 */
	fun setHideOldUpdateSources(v: Boolean) = put { prefs.hideOldUpdateSources.put(v) }

	/** 更新页一键更新入口显示/隐藏：即时生效并持久化，默认开启。 */
	fun setUpdateAllButtonEnabled(v: Boolean) = put { prefs.updateAllButtonEnabled.put(v) }

	/** 一键更新按钮位置：0 = 列表顶部，1 = 右下悬浮，2 = 顶栏右侧。 */
	fun setUpdateAllButtonPosition(value: Int) = put {
		prefs.updateAllButtonPosition.put(
			value.coerceIn(
				com.qm.updater.data.ui.UpdateAllButtonPosition.MIN,
				com.qm.updater.data.ui.UpdateAllButtonPosition.MAX
			)
		)
	}

	/** 顶栏显示安装通道标识（Root / Shizuku / ADB 或权限提醒）：默认开启。 */
	fun setShowInstallBadge(v: Boolean) = put { prefs.showInstallBadge.put(v) }

	/** 主界面左右滑动切换界面手势：默认开启。 */
	fun setTabSwipeEnabled(v: Boolean) = put { prefs.tabSwipeEnabled.put(v) }

	/** 主界面切换动画风格：0 跟随风格 / 1 滑动平移 / 2 淡入缩放 / 3 层叠视差。 */
	fun setTabSwitchStyle(value: Int) = put { prefs.tabSwitchStyle.put(value.coerceIn(0, 3)) }

	/** 界面背景样式：0 = 动态壁纸（默认），1 = 纯色，2 = 自定义图片。 */
	fun setBackgroundStyle(value: Int) = put { prefs.backgroundStyle.put(value.coerceIn(0, 2)) }

	/** 动态壁纸风格（0..4）。 */
	fun setBackgroundDynamicStyle(value: Int) = put {
		prefs.backgroundDynamicStyle.put(value.coerceIn(0, 4))
	}

	/** 纯色背景 ARGB 颜色。 */
	fun setBackgroundSolidColor(argb: Int) = put { prefs.backgroundSolidColor.put(argb) }

	/** 自定义背景图片 URI（空串清除图片）。 */
	fun setBackgroundImageUri(uri: String) = put { prefs.backgroundImageUri.put(uri.trim()) }

	/** 图片背景遮罩浓度（0..100）。 */
	fun setBackgroundDim(value: Int) = put { prefs.backgroundDim.put(value.coerceIn(0, 100)) }

	/** 卡片与面板不透明度（30..100）。 */
	fun setCardOpacity(value: Int) = put { prefs.cardOpacity.put(value.coerceIn(30, 100)) }

	/** 内容卡片背景磨砂模糊开关（默认开启）。 */
	fun setContentCardBlur(enabled: Boolean) = put { prefs.contentCardBlur.put(enabled) }

	/** 强调色来源：0 = 当前应用背景（默认），1 = 系统壁纸，2 = 自定义强调色。 */
	fun setAccentSource(value: Int) = put {
		prefs.accentSource.put(com.qm.updater.ui.theme.AccentSource.normalize(value))
	}

	/** 自定义强调色 ARGB（仅在强调色来源为自定义时生效）。 */
	fun setAccentColor(argb: Int) = put {
		prefs.accentSource.put(com.qm.updater.ui.theme.AccentSource.CUSTOM)
		prefs.accentColor.put(argb)
	}

	/** 字体缩放（80..140%）。 */
	fun setFontScale(value: Int) = put {
		prefs.fontScale.put(value.coerceIn(AppearanceLimits.FONT_SCALE_MIN, AppearanceLimits.FONT_SCALE_MAX))
	}

	/** Miuix 顶栏模糊半径（dp）。 */
	fun setTopBarBlurRadius(value: Int) = put {
		prefs.topBarBlurRadius.put(value.coerceIn(AppearanceLimits.BLUR_RADIUS_MIN, AppearanceLimits.BLUR_RADIUS_MAX))
	}

	/** Miuix 底栏模糊半径（dp）。 */
	fun setDockBlurRadius(value: Int) = put {
		prefs.dockBlurRadius.put(value.coerceIn(AppearanceLimits.BLUR_RADIUS_MIN, AppearanceLimits.BLUR_RADIUS_MAX))
	}

	/** 模糊遮罩浓度（20..100%）。 */
	fun setBlurTintAlpha(value: Int) = put {
		prefs.blurTintAlpha.put(value.coerceIn(AppearanceLimits.BLUR_TINT_MIN, AppearanceLimits.BLUR_TINT_MAX))
	}

	/** 模糊质量档位（0 省电 / 1 均衡 / 2 高清）。 */
	fun setBlurQuality(value: Int) = put {
		prefs.blurQuality.put(value.coerceIn(0, AppearanceLimits.BLUR_QUALITY_MAX))
	}

	/** Liquid Glass 卡片底色浓度（50..150%）。 */
	fun setGlassCardIntensity(value: Int) = put {
		prefs.glassCardIntensity.put(value.coerceIn(AppearanceLimits.GLASS_INTENSITY_MIN, AppearanceLimits.GLASS_INTENSITY_MAX))
	}

	/** 极光壁纸强度（0..150%）。 */
	fun setWallpaperIntensity(value: Int) = put {
		prefs.wallpaperIntensity.put(value.coerceIn(AppearanceLimits.WALLPAPER_INTENSITY_MIN, AppearanceLimits.WALLPAPER_INTENSITY_MAX))
	}

	/** 极光壁纸模糊半径（0..100 dp）。 */
	fun setWallpaperBlurRadius(value: Int) = put {
		prefs.wallpaperBlurRadius.put(value.coerceIn(AppearanceLimits.WALLPAPER_BLUR_MIN, AppearanceLimits.WALLPAPER_BLUR_MAX))
	}

	/** 应用图标圆角占比（10..50%）。 */
	fun setAppIconCorner(value: Int) = put {
		prefs.appIconCorner.put(value.coerceIn(AppearanceLimits.APP_ICON_CORNER_MIN, AppearanceLimits.APP_ICON_CORNER_MAX))
	}

	/** 预测性返回动画风格：0 跟随风格 / 1 AOSP / 2 Miuix / 3 释放。 */
	fun setPredictiveBackStyle(value: Int) = put {
		prefs.predictiveBackStyle.put(value.coerceIn(0, 3))
	}

	/** 页面退出方向：0 跟随手势 / 1 始终向左 / 2 始终向右。 */
	fun setPredictiveBackDirection(value: Int) = put {
		prefs.predictiveBackDirection.put(value.coerceIn(0, 2))
	}

	/** 预测性返回动画强度（50..150%）。 */
	fun setPredictiveBackIntensity(value: Int) = put {
		prefs.predictiveBackIntensity.put(value.coerceIn(AppearanceLimits.PREDICTIVE_INTENSITY_MIN, AppearanceLimits.PREDICTIVE_INTENSITY_MAX))
	}

	/** 全局滚动风格：0 经典 / 1 iOS / 2 自定义。 */
	fun setScrollStyle(value: Int) = put { prefs.scrollStyle.put(value.coerceIn(0, 2)) }

	/** 自定义滑动：边缘阻尼百分比（20..90）。 */
	fun setScrollBounceResistance(value: Int) = put {
		prefs.scrollBounceResistance.put(
			value.coerceIn(AppearanceLimits.SCROLL_RESISTANCE_MIN, AppearanceLimits.SCROLL_RESISTANCE_MAX)
		)
	}

	/** 自定义滑动：最大回弹幅度百分比（8..40）。 */
	fun setScrollBounceMaxFraction(value: Int) = put {
		prefs.scrollBounceMaxFraction.put(
			value.coerceIn(AppearanceLimits.SCROLL_MAX_FRACTION_MIN, AppearanceLimits.SCROLL_MAX_FRACTION_MAX)
		)
	}

	/** 自定义滑动：回弹刚度（180..900）。 */
	fun setScrollBounceStiffness(value: Int) = put {
		prefs.scrollBounceStiffness.put(
			value.coerceIn(AppearanceLimits.SCROLL_STIFFNESS_MIN, AppearanceLimits.SCROLL_STIFFNESS_MAX)
		)
	}

	/** 自定义滑动：惯性回弹力度百分比（0..15）。 */
	fun setScrollFlingBounce(value: Int) = put {
		prefs.scrollFlingBounce.put(
			value.coerceIn(AppearanceLimits.SCROLL_FLING_BOUNCE_MIN, AppearanceLimits.SCROLL_FLING_BOUNCE_MAX)
		)
	}

	/** 高刷新率模式：自动选择屏幕支持的最高刷新率显示模式，立即应用到当前窗口。 */
	fun setHighRefreshRate(v: Boolean) {
		put { prefs.highRefreshRate.put(v) }
		com.qm.updater.util.display.RefreshRateController.applyCurrent(v)
	}

	/** Play 商店请求地区代码（空串 = 跟随系统区域）。 */
	fun setPlayRegion(code: String) = put {
		prefs.playRegion.put(com.qm.updater.util.play.PlayRegions.normalize(code))
	}

	// ---------------- 下载加速 ----------------

	/** 多线程分段下载开关（默认开启）。 */
	fun setDownloadMultithread(v: Boolean) = put { prefs.downloadMultiThread.put(v) }

	/** 单文件分段线程数（2..8，默认 4）。 */
	fun setDownloadThreads(value: Int) = put { prefs.downloadThreads.put(value.coerceIn(2, 8)) }

	// ---------------- 安装包缓存 ----------------

	private val cacheUsageBytes = MutableStateFlow(0L)

	/** 缓存占用（字节）。界面订阅它，清理后立即刷新。 */
	fun cacheUsage(): StateFlow<Long> = cacheUsageBytes.asStateFlow()

	/** 重新统计缓存占用；IO 线程执行，避免主线程遍历目录。 */
	fun refreshCacheUsage() = viewModelScope.launch(Dispatchers.IO) {
		cacheUsageBytes.value = runCatching { apkCache.usage() }.getOrDefault(0L)
	}

	fun setApkCacheEnabled(v: Boolean) = put { prefs.apkCacheEnabled.put(v) }

	/** 缓存上限（MB，128..8192）。写入后立刻按新上限淘汰一次。 */
	fun setApkCacheLimit(value: Int) = put {
		prefs.apkCacheLimitMb.put(value.coerceIn(128, 8192))
		viewModelScope.launch(Dispatchers.IO) {
			runCatching { apkCache.trim() }
			cacheUsageBytes.value = runCatching { apkCache.usage() }.getOrDefault(0L)
		}
	}

	/** 清空缓存并提示释放量。 */
	fun clearApkCache() = viewModelScope.launch(Dispatchers.IO) {
		val freed = runCatching { apkCache.clear() }.getOrDefault(0L)
		cacheUsageBytes.value = 0L
		snackBar.snackBar(
			viewModelScope,
			stringer.get(com.qm.updater.R.string.apk_cache_cleared, ApkCache.format(freed))
		)
	}

	// ---------------- 安装包保存位置 ----------------

	fun apkStorageTargetDir(
		modeId: Int,
		customPath: String = prefs.apkCacheCustomPath.get()
	): File? = storageLocation.targetDir(ApkStorageLocation.Mode.fromId(modeId), customPath)

	fun apkStoragePermission(dir: File): ApkStorageLocation.Permission = storageLocation.permissionFor(dir)

	fun apkStoragePermissionGranted(dir: File): Boolean = storageLocation.hasPermission(dir)

	fun formatApkStoragePath(dir: File): String = storageLocation.displayPath(dir)

	fun resolveApkStorageTree(uri: Uri): File? = storageLocation.resolveTreeUri(uri)

	/** 切换安装包保存位置：先迁移已有缓存，成功后写入偏好；失败保留原位置。 */
	fun setApkCacheLocation(modeId: Int, customPath: String) {
		val mode = ApkStorageLocation.Mode.fromId(modeId)
		val path = if (mode == ApkStorageLocation.Mode.CUSTOM) customPath.trim() else prefs.apkCacheCustomPath.get()
		viewModelScope.launch(Dispatchers.IO) {
			val newDir = storageLocation.targetDir(mode, path)
			if (newDir == null) {
				snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.apk_storage_invalid))
				return@launch
			}
			if (!storageLocation.hasPermission(newDir)) {
				snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.apk_storage_permission_denied))
				return@launch
			}
			if (!ApkStorageLocation.isWritableDir(newDir)) {
				snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.apk_storage_not_writable))
				return@launch
			}
			val ok = runCatching {
				apkCache.migrateTo(newDir) {
					prefs.apkCacheStorageMode.put(mode.id)
					if (mode == ApkStorageLocation.Mode.CUSTOM) prefs.apkCacheCustomPath.put(path)
				}
			}.getOrDefault(false)
			if (!ok) {
				snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.apk_storage_migrate_failed))
				return@launch
			}
			runCatching { apkCache.trim() }
			cacheUsageBytes.value = runCatching { apkCache.usage() }.getOrDefault(0L)
			refresh()
			snackBar.snackBar(
				viewModelScope,
				stringer.get(com.qm.updater.R.string.apk_storage_changed, storageLocation.displayPath(newDir))
			)
		}
	}

	// ---------------- 定时检查 ----------------

	fun setEnableAlarm(v: Boolean) = put {
		prefs.enableAlarm.put(v)
		if (v) UpdatesWorker.launch(workManager) else UpdatesWorker.cancel(workManager)
	}

	fun setAlarmHour(v: Int) = put {
		prefs.alarmHour.put(v)
		if (prefs.enableAlarm.get()) UpdatesWorker.launch(workManager)
	}

	fun setAlarmFrequency(v: Int) = put {
		prefs.alarmFrequency.put(v)
		if (prefs.enableAlarm.get()) UpdatesWorker.launch(workManager)
	}

	fun setAlarmAction(v: Int) = put { prefs.alarmAction.put(v.coerceIn(0, 2)) }

	fun setAlarmWifiOnly(v: Boolean) = put {
		prefs.alarmWifiOnly.put(v)
		if (prefs.enableAlarm.get()) UpdatesWorker.launch(workManager)
	}

	fun setAlarmChargingOnly(v: Boolean) = put {
		prefs.alarmChargingOnly.put(v)
		if (prefs.enableAlarm.get()) UpdatesWorker.launch(workManager)
	}

	/** 立即在后台运行一次自动化流程（不受定时时刻与充电约束，仍遵守网络可用要求）。 */
	fun runAlarmNow() {
		UpdatesWorker.runNow(workManager)
		snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.alarm_run_queued))
	}

	/** 重新读取最近一次自动化统计（从后台返回或手动运行后刷新界面）。 */
	fun refreshAlarmStats() = put { }

	// ---------------- 国内网络 ----------------

	/** 安全干净 DNS（DoH）开关，默认开启；无需重启，下一次域名解析即生效。 */
	fun setSecureDnsEnabled(enabled: Boolean) = put { prefs.secureDnsEnabled.put(enabled) }

	fun setUseChinaMirror(v: Boolean) = put { prefs.useChinaMirror.put(v) }
	fun setFdroidMirrorId(v: Int) = put { prefs.fdroidMirrorId.put(v) }
	fun setFdroidCustomUrl(v: String) = put { prefs.fdroidCustomUrl.put(v.trim()) }
	fun setIzzyMirrorId(v: Int) = put { prefs.izzyMirrorId.put(v) }
	fun setIzzyCustomUrl(v: String) = put { prefs.izzyCustomUrl.put(v.trim()) }
	fun setGithubProxyId(v: Int) = put { prefs.githubProxyId.put(v) }
	fun setGithubCustomProxy(v: String) = put { prefs.githubCustomProxy.put(v.trim()) }
	fun setGithubProxyDownloads(v: Boolean) = put { prefs.githubProxyDownloads.put(v) }

	/**
	 * 主动刷新 GitHub 加速节点表：多源回退拉取 → 校验 → 合并优先线路 → 写缓存。
	 * 刷新完成后通知界面重建下拉项，并保持用户原先选中的线路值不因下标变化而漂移。
	 */
	fun refreshGithubNodes() {
		viewModelScope.launch {
			val result = NodeRefresher.refresh(prefs)
			refresh()
			mirrorRevision.value += 1
			if (result.ok) {
				snackBar.snackBar(
					viewModelScope,
					stringer.get(com.qm.updater.R.string.github_nodes_refreshed, result.count)
				)
			} else {
				snackBar.snackBar(
					viewModelScope,
					stringer.get(com.qm.updater.R.string.github_nodes_refresh_failed, result.detail)
				)
			}
		}
	}

	/** 当前实际生效的地址，供设置页展示，让用户确认改写结果符合预期。 */
	fun effectiveGithubPrefix(): String = resolver.githubPrefix().ifEmpty {
		stringer.get(com.qm.updater.R.string.mirror_direct)
	}

	fun effectiveFdroidRepo(): String = resolver.fdroidBase().ifEmpty {
		MirrorResolver.OFFICIAL_FDROID
	}

	/** 逐条实测所有线路（支持边测边展示；重复触发会取消上一轮在飞请求）。 */
	private var diagnosticsJob: Job? = null
	@Volatile
	private var diagnosticsToken: Int = 0

	fun runDiagnostics() {
		val token = ++diagnosticsToken
		diagnosticsJob?.cancel()
		diagnosticsState.value = DiagnosticsState.Running()
		val started = android.os.SystemClock.elapsedRealtime()
		diagnosticsJob = viewModelScope.launch(Dispatchers.IO) {
			try {
				val collected = java.util.Collections.synchronizedList(mutableListOf<NetworkDiagnostics.Result>())
				val results = diagnostics.run(snapshot.value.githubCustomProxy) { completed, total, result ->
					if (token != diagnosticsToken) return@run
					collected.add(result)
					// 每次回调都生成新列表（数据量很小，最多几十条），保证 StateFlow 感知变化
					diagnosticsState.value = DiagnosticsState.Running(
						completed = completed,
						total = total,
						results = synchronized(collected) { collected.toList() }
					)
				}
				if (token == diagnosticsToken) {
					diagnosticsState.value = DiagnosticsState.Done(
						results = results,
						elapsedMs = android.os.SystemClock.elapsedRealtime() - started
					)
				}
			} catch (_: CancellationException) {
				// 被新一轮诊断替换，状态由新任务接管
			} catch (_: Throwable) {
				if (token == diagnosticsToken) {
					diagnosticsState.value = DiagnosticsState.Done(
						results = emptyList(),
						elapsedMs = android.os.SystemClock.elapsedRealtime() - started
					)
				}
			}
		}
	}

	/** 采纳诊断结果：把第一条可用的 GitHub 线路写回配置。 */
	fun applyBestGithubProxy() {
		val state = diagnosticsState.value as? DiagnosticsState.Done ?: return
		val best = state.results
			.filter { it.kind == NetworkDiagnostics.Kind.GITHUB && it.ok && it.optionIndex >= 0 }
			.minByOrNull { it.millis }
		if (best == null) {
			snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.diagnostics_no_working_line))
			return
		}
		prefs.githubProxyId.put(best.optionIndex)
		refresh()
		snackBar.snackBar(viewModelScope, "${diagnosticLabel(best)} · ${best.millis} ms")
	}

	private fun diagnosticLabel(result: NetworkDiagnostics.Result): String =
		if (result.labelRes != 0) stringer.get(result.labelRes) else result.label

	/** 采纳诊断结果：切换 F-Droid 镜像。 */
	/**
	 * 一键把两类线路都调到实测最快的那条。
	 *
	 * 原先需要用户分别点「使用最快 GitHub 线路」与「使用最快 F-Droid 线路」两次 ——
	 * 界面上按钮一多还容易被结果挤下去。现在合并成一个动作，语义也更直白：
	 * 「优化线路」= 两类都调优，不是只调 GitHub。
	 */
	fun applyBestLines() {
		val state = diagnosticsState.value as? DiagnosticsState.Done ?: return

		val bestGithub = state.results
			.filter { it.kind == NetworkDiagnostics.Kind.GITHUB && it.ok && it.optionIndex >= 0 }
			.minByOrNull { it.millis }
		val bestFdroid = state.results
			.filter { it.kind == NetworkDiagnostics.Kind.FDROID && it.ok && it.optionIndex >= 0 }
			.minByOrNull { it.millis }

		if (bestGithub == null && bestFdroid == null) {
			snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.diagnostics_no_working_line))
			return
		}
		bestGithub?.let { prefs.githubProxyId.put(it.optionIndex) }
		bestFdroid?.let { prefs.fdroidMirrorId.put(it.optionIndex) }
		refresh()

		val parts = buildList {
			bestGithub?.let { add("GitHub: " + diagnosticLabel(it) + " " + it.millis + " ms") }
			bestFdroid?.let { add("F-Droid: " + diagnosticLabel(it) + " " + it.millis + " ms") }
		}
		snackBar.snackBar(viewModelScope, parts.joinToString(", "))
	}

	fun applyBestFdroidMirror() {
		val state = diagnosticsState.value as? DiagnosticsState.Done ?: return
		val best = state.results
			.filter { it.kind == NetworkDiagnostics.Kind.FDROID && it.ok && it.optionIndex >= 0 }
			.minByOrNull { it.millis }
		if (best == null) {
			snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.diagnostics_no_working_line))
			return
		}
		prefs.fdroidMirrorId.put(best.optionIndex)
		refresh()
		snackBar.snackBar(viewModelScope, "${diagnosticLabel(best)} · ${best.millis} ms")
	}

	// ---------------- Shizuku ----------------

	fun setUseShizuku(v: Boolean) = put { prefs.useShizuku.put(v) }
	fun setConfirmIgnore(v: Boolean) = put { prefs.confirmIgnore.put(v) }

	/** 当前安装方式是否为「ADB（无线调试）」。 */
	fun isAdbMode(): Boolean = prefs.installMode.get() == com.qm.updater.util.InstallMode.ADB

	/** Shizuku 状态，供设置页展示。 */
	fun shizukuStatus(): String = when {
		!prefs.useShizuku.get() -> stringer.get(com.qm.updater.R.string.shizuku_disabled)
		ShizukuShell.isRunning() ->
			stringer.get(com.qm.updater.R.string.shizuku_running, ShizukuShell.version())
		else -> stringer.get(com.qm.updater.R.string.shizuku_not_running)
	}

	/**
	 * 在 IO 线程查询 Shizuku 是否已安装且正在运行，同时返回展示文案。
	 *
	 * `Shizuku.pingBinder()` 与 PackageManager 查询都属于跨进程调用，不能放在
	 * Compose 组合阶段（每次重组都会触发一次）；由界面在生命周期恢复时异步刷新。
	 */
	suspend fun queryShizuku(context: android.content.Context): Pair<Boolean, String> =
		withContext(Dispatchers.IO) {
			val installed = ShizukuShell.isInstalled(context)
			val running = ShizukuShell.isRunning()
			val status = when {
				!prefs.useShizuku.get() -> stringer.get(com.qm.updater.R.string.shizuku_disabled)
				running -> stringer.get(com.qm.updater.R.string.shizuku_running, ShizukuShell.version())
				else -> stringer.get(com.qm.updater.R.string.shizuku_not_running)
			}
			(installed && running) to status
		}

	/** 打开 Shizuku 管理器；未安装时提示用户自行安装。 */
	fun openShizuku() {
		// SettingsViewModel 没有持有 Context，这里从 Koin 取 Application
		if (!ShizukuShell.openManager(
				org.koin.java.KoinJavaComponent.get(android.app.Application::class.java)
			)
		) {
			snackBar.snackBar(
				viewModelScope,
				stringer.get(com.qm.updater.R.string.shizuku_not_installed)
			)
		}
	}

	// ---------------- 代理 ----------------

	fun setProxyEnabled(v: Boolean) = put { prefs.proxyEnabled.put(v) }
	fun setProxyType(v: Int) = put { prefs.proxyType.put(v) }
	fun setProxyHost(v: String) = put { prefs.proxyHost.put(v.trim()) }

	/** 端口：越界不写入并提示，避免把全部请求打到坏地址上。返回是否已写入。 */
	fun setProxyPort(v: Int): Boolean {
		if (v !in 1..65535) return false
		put { prefs.proxyPort.put(v) }
		return true
	}

	fun notifyProxyPortInvalid() {
		snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.proxy_port_invalid))
	}

	// ---------------- MCP 服务 ----------------

	/** 开关：开启即拉起服务、关闭即停止；start/stop 幂等，重复调用安全。 */
	fun setMcpEnabled(v: Boolean) = put {
		prefs.mcpEnabled.put(v)
		if (v) mcpServer.start() else mcpServer.stop()
	}

	/**
	 * 端口：仅在 1024–65535 内写入并刷新快照，返回 true。
	 * 运行中改端口需重启才生效——直接在这里幂等重启，用户无需手动操作。
	 * 非法值不写入、返回 false（界面据此提示），避免把服务绑到坏端口。
	 */
	fun setMcpPort(v: Int): Boolean {
		if (v !in 1024..65535) return false
		put { prefs.mcpPort.put(v) }
		if (mcpServer.state().value.running) {
			mcpServer.stop()
			mcpServer.start()
		}
		return true
	}

	/** 端口非法时集中发提示，界面拿到 setMcpPort 的 false 后再调它。 */
	fun notifyMcpPortInvalid() {
		snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.mcp_port_invalid))
	}

	/** 允许局域网：改变绑定地址（127.0.0.1 ↔ 0.0.0.0），运行中需重启才生效。 */
	fun setMcpAllowLan(v: Boolean) = put {
		prefs.mcpAllowLan.put(v)
		if (mcpServer.state().value.running) {
			mcpServer.stop()
			mcpServer.start()
		}
	}

	/** 重新生成令牌并刷新快照；服务在跑则重启以用上新令牌（start 幂等）。 */
	fun regenerateMcpToken() {
		mcpServer.regenerateToken()
		if (mcpServer.state().value.running) {
			mcpServer.stop()
			mcpServer.start()
		}
		refresh()
	}

	/** 把后端 McpServer 的实时状态直转界面，运行中/已停止/出错一目了然。 */
	fun mcpState(): StateFlow<McpState> = mcpServer.state()

	// ---------------- 工具 ----------------

	fun setDeveloperMode(v: Boolean) = put { prefs.developerMode.put(v) }

	fun setExtensionDeviceInfo(v: Boolean) = put { prefs.extensionDeviceInfo.put(v) }

	fun copyToClipboard(text: String) {
		clipboard.copy(text)
		snackBar.snackBar(viewModelScope, stringer.get(com.qm.updater.R.string.copied))
	}

	/** 生成已脱敏的完整日志文本（含持久化历史），用于复制或导出文件。 */
	fun buildLogExport(): String = AppLog.exportText(
		listOf(
			prefs.githubToken.get(),
			prefs.mcpToken.get(),
			prefs.cloudCookieQuark.get(),
			prefs.cloudCookieBaidu.get(),
			prefs.cloudCookiePan123.get()
		)
	)

	fun notifyLogExport(ok: Boolean) {
		val res = if (ok) com.qm.updater.R.string.developer_logs_exported
		else com.qm.updater.R.string.developer_logs_export_failed
		snackBar.snackBar(viewModelScope, stringer.get(res))
	}

	fun copyAppList() = viewModelScope.launch(Dispatchers.IO) {
		appsRepository.getApps().first().onSuccess { apps ->
			copyToClipboard(apps.joinToString("\n") { "${it.name} (${it.packageName}) ${it.version}" })
		}
	}

	/** 一次性写入偏好并刷新快照。 */
	private inline fun put(block: () -> Unit) {
		block()
		snapshot.value = readSnapshot()
	}

	private fun readSnapshot() = SettingsSnapshot(
		useApkMirror = prefs.useApkMirror.get(),
		apkMirrorMode = prefs.apkMirrorMode.get().coerceIn(0, 2),
		useGitHub = prefs.useGitHub.get(),
		githubToken = prefs.githubToken.get(),
		githubUseReleases = prefs.githubUseReleases.get(),
		githubUseWorkflows = prefs.githubUseWorkflows.get(),
		useGitLab = prefs.useGitLab.get(),
		useFdroid = prefs.useFdroid.get(),
		useIzzy = prefs.useIzzy.get(),
		useAptoide = prefs.useAptoide.get(),
		useApkPure = prefs.useApkPure.get(),
		useTencent = prefs.useTencent.get(),
		useXiaomi = prefs.useXiaomi.get(),
		useVivo = prefs.useVivo.get(),
		useCoolapk = prefs.useCoolapk.get(),
		useAppchina = prefs.useAppchina.get(),
		useBox7723 = prefs.useBox7723.get(),
		useLsposed = prefs.useLsposed.get(),
		usePlay = prefs.usePlay.get(),
		useOfficial = prefs.useOfficial.get(),
		officialCustomSites = prefs.officialCustomSites.get(),
		searchEnabled = prefs.searchEnabled.get(),
		searchUseOfficial = prefs.searchUseOfficial.get(),
		searchUseGitHub = prefs.searchUseGitHub.get(),
		searchUseFdroid = prefs.searchUseFdroid.get(),
		searchUseIzzy = prefs.searchUseIzzy.get(),
		searchUseAptoide = prefs.searchUseAptoide.get(),
		searchUseApkPure = prefs.searchUseApkPure.get(),
		searchUseGitLab = prefs.searchUseGitLab.get(),
		searchUseApkMirror = prefs.searchUseApkMirror.get(),
		searchUsePlay = prefs.searchUsePlay.get(),
		searchUseTencent = prefs.searchUseTencent.get(),
		searchUseVivo = prefs.searchUseVivo.get(),
		searchUseXiaomi = prefs.searchUseXiaomi.get(),
		searchUseCoolapk = prefs.searchUseCoolapk.get(),
		searchUseAppchina = prefs.searchUseAppchina.get(),
		searchUseBox7723 = prefs.searchUseBox7723.get(),
		searchUseLsposed = prefs.searchUseLsposed.get(),
		searchFilterAds = prefs.searchFilterAds.get(),
		searchFilterQuickGames = prefs.searchFilterQuickGames.get(),
		searchFilterReservation = prefs.searchFilterReservation.get(),
		ignoreAlpha = prefs.ignoreAlpha.get(),
		ignoreBeta = prefs.ignoreBeta.get(),
		ignorePreRelease = prefs.ignorePreRelease.get(),
		useSafeStores = prefs.useSafeStores.get(),
		excludeSystem = prefs.excludeSystem.get(),
		excludeDisabled = prefs.excludeDisabled.get(),
		excludeStore = prefs.excludeStore.get(),
		updateSystemApps = prefs.updateSystemApps.get(),
		updateStoreApps = prefs.updateStoreApps.get(),
		installMode = prefs.installMode.get(),
		fakePlayInstaller = prefs.fakePlayInstaller.get(),
		theme = prefs.theme.get(),
		uiFrontend = prefs.uiFrontend.get(),
		androidTvUi = prefs.androidTvUi.get(),
		playTextAnimations = prefs.playTextAnimations.get(),
		gpuAcceleration = prefs.gpuAcceleration.get(),
		startScreen = prefs.startScreen.get(),
		floatingBottomBar = prefs.floatingBottomBar.get(),
		dockSearchButton = prefs.dockSearchButton.get(),
		installBannerPosition = prefs.installBannerPosition.get(),
		updateSourcesAlwaysExpanded = prefs.updateSourcesAlwaysExpanded.get(),
		hideOldUpdateSources = prefs.hideOldUpdateSources.get(),
		updateAllButtonEnabled = prefs.updateAllButtonEnabled.get(),
		updateAllButtonPosition = prefs.updateAllButtonPosition.get(),
		showInstallBadge = prefs.showInstallBadge.get(),
		tabSwipeEnabled = prefs.tabSwipeEnabled.get(),
		tabSwitchStyle = prefs.tabSwitchStyle.get(),
		onboardingCompleted = prefs.onboardingCompleted.get(),
		backgroundStyle = prefs.backgroundStyle.get(),
		backgroundDynamicStyle = prefs.backgroundDynamicStyle.get(),
		backgroundSolidColor = prefs.backgroundSolidColor.get(),
		backgroundImageUri = prefs.backgroundImageUri.get(),
		backgroundDim = prefs.backgroundDim.get(),
		cardOpacity = prefs.cardOpacity.get(),
		contentCardBlur = prefs.contentCardBlur.get(),
		accentColor = prefs.accentColor.get(),
		accentSource = prefs.accentSource.get(),
		fontScale = prefs.fontScale.get(),
		topBarBlurRadius = prefs.topBarBlurRadius.get(),
		dockBlurRadius = prefs.dockBlurRadius.get(),
		blurTintAlpha = prefs.blurTintAlpha.get(),
		blurQuality = prefs.blurQuality.get(),
		glassCardIntensity = prefs.glassCardIntensity.get(),
		wallpaperIntensity = prefs.wallpaperIntensity.get(),
		wallpaperBlurRadius = prefs.wallpaperBlurRadius.get(),
		appIconCorner = prefs.appIconCorner.get(),
		predictiveBackStyle = prefs.predictiveBackStyle.get(),
		predictiveBackDirection = prefs.predictiveBackDirection.get(),
		predictiveBackIntensity = prefs.predictiveBackIntensity.get(),
		scrollStyle = prefs.scrollStyle.get(),
		scrollBounceResistance = prefs.scrollBounceResistance.get(),
		scrollBounceMaxFraction = prefs.scrollBounceMaxFraction.get(),
		scrollBounceStiffness = prefs.scrollBounceStiffness.get(),
		scrollFlingBounce = prefs.scrollFlingBounce.get(),
		highRefreshRate = prefs.highRefreshRate.get(),
		playRegion = prefs.playRegion.get(),
		downloadMultiThread = prefs.downloadMultiThread.get(),
		downloadThreads = prefs.downloadThreads.get(),
		apkCacheEnabled = prefs.apkCacheEnabled.get(),
		apkCacheLimitMb = prefs.apkCacheLimitMb.get(),
		apkCacheStorageMode = prefs.apkCacheStorageMode.get(),
		apkCacheCustomPath = prefs.apkCacheCustomPath.get(),
		apkCacheDirDisplay = storageLocation.displayPath(storageLocation.currentDir()),
		enableAlarm = prefs.enableAlarm.get(),
		alarmHour = prefs.alarmHour.get(),
		alarmFrequency = prefs.alarmFrequency.get(),
		alarmAction = prefs.alarmAction.get(),
		alarmWifiOnly = prefs.alarmWifiOnly.get(),
		alarmChargingOnly = prefs.alarmChargingOnly.get(),
		lastAlarmRunAt = prefs.lastAlarmRunAt.get(),
		lastAlarmFound = prefs.lastAlarmFound.get(),
		lastAlarmDownloaded = prefs.lastAlarmDownloaded.get(),
		lastAlarmInstalled = prefs.lastAlarmInstalled.get(),
		lastAlarmFailed = prefs.lastAlarmFailed.get(),
		lastAlarmMessage = prefs.lastAlarmMessage.get(),
		secureDnsEnabled = prefs.secureDnsEnabled.get(),
		useChinaMirror = prefs.useChinaMirror.get(),
		fdroidMirrorId = prefs.fdroidMirrorId.get(),
		fdroidCustomUrl = prefs.fdroidCustomUrl.get(),
		izzyMirrorId = prefs.izzyMirrorId.get(),
		izzyCustomUrl = prefs.izzyCustomUrl.get(),
		githubProxyId = prefs.githubProxyId.get(),
		githubCustomProxy = prefs.githubCustomProxy.get(),
		githubProxyDownloads = prefs.githubProxyDownloads.get(),
		useShizuku = prefs.useShizuku.get(),
		confirmIgnore = prefs.confirmIgnore.get(),
		proxyEnabled = prefs.proxyEnabled.get(),
		proxyType = prefs.proxyType.get(),
		proxyHost = prefs.proxyHost.get(),
		proxyPort = prefs.proxyPort.get(),
		mcpEnabled = prefs.mcpEnabled.get(),
		mcpPort = prefs.mcpPort.get(),
		mcpToken = prefs.mcpToken.get(),
		mcpAllowLan = prefs.mcpAllowLan.get(),
		developerMode = prefs.developerMode.get(),
		extensionDeviceInfo = prefs.extensionDeviceInfo.get()
	)
}
