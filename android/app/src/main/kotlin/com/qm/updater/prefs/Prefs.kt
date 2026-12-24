package com.qm.updater.prefs

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.qm.updater.data.ui.Screen

class Prefs(
	storage: PreferenceStorage,
	gson: Gson = Gson()
) : PreferenceContext(storage, gson) {

	val ignoredApps = json<List<String>>(
		"ignoredApps",
		emptyList(),
		object : TypeToken<List<String>>() {}.type
	)
	val ignoredVersions = json<List<Int>>(
		"ignoredVersions",
		emptyList(),
		object : TypeToken<List<Int>>() {}.type
	)
	val excludeSystem = boolean("excludeSystem", defValue = true)
	val excludeDisabled = boolean("excludeDisabled", defValue = true)
	val excludeStore = boolean("excludeStore", defValue = false)
	val playTextAnimations = boolean("playTextAnimations", defValue = true)
	val ignoreAlpha = boolean("ignoreAlpha", defValue = true)
	val ignoreBeta = boolean("ignoreBeta", defValue = true)
	val ignorePreRelease = boolean("ignorePreRelease", defValue = true)
	val useSafeStores = boolean("useSafeStores", defValue = true)
	val useApkMirror = boolean("useApkMirror", defValue = false)

	/** APKMirror 下载方式：0 = 优先直链、Cloudflare 认证时打开网页（默认）；1 = 仅直链；2 = 始终打开网页。 */
	val apkMirrorMode = int("apkMirrorMode", defValue = 0)

	val useGitHub = boolean("useGitHub", defValue = true)

	/** GitHub Personal Access Token：为空时保持匿名访问；填写后提升 REST API 限额并支持私有仓库。 */
	val githubToken = string("githubToken", defValue = "")

	/** GitHub 源是否检查发行版（Releases）渠道，默认开启。 */
	val githubUseReleases = boolean("githubUseReleases", defValue = true)

	/** GitHub 源是否检查 Actions 工作流构建产物，默认开启（发行版没有可用更新时的第二渠道）。 */
	val githubUseWorkflows = boolean("githubUseWorkflows", defValue = true)

	/** 已下载过的工作流产物记录：每行 `packageName|artifactId`，避免同一 CI 构建反复提示更新。 */
	val githubWorkflowInstalled = string("githubWorkflowInstalled", defValue = "")

	fun isGithubWorkflowArtifactInstalled(packageName: String, artifactId: Long): Boolean =
		githubWorkflowInstalled.get().lineSequence().any { line ->
			val parts = line.split('|')
			parts.size == 2 && parts[0] == packageName && parts[1].toLongOrNull() == artifactId
		}

	fun markGithubWorkflowArtifactInstalled(packageName: String, artifactId: Long) {
		val kept = githubWorkflowInstalled.get().lineSequence()
			.filter { line ->
				val parts = line.split('|')
				!(parts.size == 2 && parts[0] == packageName && parts[1].toLongOrNull() == artifactId)
			}
			.filter { it.isNotBlank() }
			.toList()
			.takeLast(MAX_WORKFLOW_INSTALL_RECORDS - 1)
		githubWorkflowInstalled.put((kept + "$packageName|$artifactId").joinToString("\n"))
	}
	val useGitLab = boolean("useGitLab", defValue = true)
	val useFdroid = boolean("useFdroid", defValue = true)
	val useIzzy = boolean("useIzzy", defValue = true)
	val useAptoide = boolean("useAptoide", defValue = true)
	val useApkPure = boolean("useApkPure", defValue = true)
	val usePlay = boolean("usePlay", defValue = false)

	// ---------------- 搜索源（独立于更新来源，可单独开关） ----------------

	/** 搜索源总开关：关闭后在线搜索不发起任何来源请求（扩展源也不参与）。 */
	val searchEnabled = boolean("searchEnabled", defValue = true)

	/** 各搜索源独立开关。默认值沿用历史搜索行为：仅启用原先默认开启的更新来源。 */
	val searchUseOfficial = boolean("searchUseOfficial", defValue = true)
	val searchUseGitHub = boolean("searchUseGitHub", defValue = true)
	val searchUseFdroid = boolean("searchUseFdroid", defValue = true)
	val searchUseIzzy = boolean("searchUseIzzy", defValue = true)
	val searchUseAptoide = boolean("searchUseAptoide", defValue = true)
	val searchUseApkPure = boolean("searchUseApkPure", defValue = true)
	val searchUseGitLab = boolean("searchUseGitLab", defValue = true)
	val searchUseApkMirror = boolean("searchUseApkMirror", defValue = false)
	val searchUsePlay = boolean("searchUsePlay", defValue = false)
	val searchUseTencent = boolean("searchUseTencent", defValue = false)
	val searchUseVivo = boolean("searchUseVivo", defValue = false)
	val searchUseXiaomi = boolean("searchUseXiaomi", defValue = false)
	val searchUseCoolapk = boolean("searchUseCoolapk", defValue = false)
	val searchUseAppchina = boolean("searchUseAppchina", defValue = false)
	val searchUseBox7723 = boolean("searchUseBox7723", defValue = false)
	val searchUseLsposed = boolean("searchUseLsposed", defValue = false)

	/** 搜索过滤（对齐 AppMarket）：过滤广告位、云游戏/桌面游戏与预约应用。 */
	val searchFilterAds = boolean("searchFilterAds", defValue = true)
	val searchFilterQuickGames = boolean("searchFilterQuickGames", defValue = true)
	val searchFilterReservation = boolean("searchFilterReservation", defValue = true)

	/** 腾讯应用宝。逐包查询、限流限量，详见 TencentRepository。 */
	val useTencent = boolean("useTencent", defValue = false)

	/**
	 * 小米应用商店。**默认关闭**：该源目前只能查版本、拿不到下载地址（需 xmsf 设备身份），
	 * 开启后条目只能看不能装。默认关是刻意的，避免用户误以为"开了就能更新"。
	 */
	val useXiaomi = boolean("useXiaomi", defValue = false)

	/**
	 * 小米商店的 OAID。**按应用分发**，只能由应用自己反射 `com.android.id.impl.IdProviderImpl` 取得；
	 * 取不到时回落为一个基于随机种子的稳定值（非硬件标识）。
	 */
	val xiaomiOaId = string("xiaomiOaId", defValue = "")

	/** 小米服务端下发的加密设备上下文（dctx），换取下载地址与 miuiApp 通道时需要。 */
	val xiaomiDctx = string("xiaomiDctx", defValue = "")

	/**
	 * vivo 应用商店。**默认关闭**：该源是当前唯一无需签名、无需设备身份，
	 * 且能拿到可直接下载的 https 地址的国产商店，但同样存在「商店未收录」的情况，
	 * 故按需开启。
	 */
	val useVivo = boolean("useVivo", defValue = false)

	/**
	 * 以下来源同步自 AppMarket（默认关闭，按需开启）：
	 * - 酷安：支持搜索、批量更新检查与直链下载；
	 * - 应用汇 / 7723 游戏盒：无批量更新接口，逐包搜索匹配，请求量较大；
	 * - LSPosed 模块仓库：按模块包名直查仓库 JSON，只推送更高版本。
	 */
	val useCoolapk = boolean("useCoolapk", defValue = false)
	val useAppchina = boolean("useAppchina", defValue = false)
	val useBox7723 = boolean("useBox7723", defValue = false)
	val useLsposed = boolean("useLsposed", defValue = false)

	/**
	 * 官网官方源。直接从软件官网页面解析最新 APK 直链（如 weixin.qq.com / app.bilibili.com），
	 * 支持下载后回填包名/版本/签名，默认开启。
	 */
	val useOfficial = boolean("useOfficial", defValue = true)

	/** 用户/开发者声明式扩展源（JSON 数组，由 SourceExtensionStore 维护）。 */
	val sourceExtensions = string("sourceExtensions", defValue = "")

	/** 内置扩展示例的启用状态（逗号分隔的扩展 id）；默认全部关闭。 */
	val builtinExtensionsEnabled = string("builtinExtensionsEnabled", defValue = "")

	/** 用户主动删除的内置扩展示例 id（逗号分隔）；可通过「恢复内置示例」清空。 */
	val builtinExtensionsRemoved = string("builtinExtensionsRemoved", defValue = "")

	/** 网盘直链解析可选 Cookie：部分资源要求登录后下载。 */
	val cloudCookieQuark = string("cloudCookieQuark", defValue = "")
	val cloudCookieBaidu = string("cloudCookieBaidu", defValue = "")
	val cloudCookiePan123 = string("cloudCookiePan123", defValue = "")

	/** 自定义官网列表：每行 `名称|包名|地址`（包名可留空，下载 APK 后自动解析）。 */
	val officialCustomSites = string("officialCustomSites", defValue = "")

	/** 官网 APK 下载后解析出的元数据缓存（用于更新扫描比对）。 */
	val officialResolvedMetadata = string("officialResolvedMetadata", defValue = "")

	/** 是否允许在无 root 时改用 Shizuku 做静默安装。 */
	val useShizuku = boolean("useShizuku", defValue = true)

	/**
	 * 静默安装时伪装安装来源为 Google Play（pm install -i com.android.vending）。
	 * 解决部分 app「请在 Google Play 中安装/更新」的来源校验；仅 Root / Shizuku 通道生效。
	 */
	val fakePlayInstaller = boolean("fakePlayInstaller", defValue = true)

	/** 小米商店回传的「不收录系统包」哈希，下次请求原样带回以激活 miuiApp。 */
	val xiaomiInvalidSystemHash = string("xiaomiInvalidSystemHash", defValue = "")

	/** 忽略应用前是否二次确认。可在设置里关闭。 */
	val confirmIgnore = boolean("confirmIgnore", defValue = true)
	val enableAlarm = boolean("enableAlarm", defValue = false)
	val alarmHour = int("alarmHour", defValue = 12)
	val alarmFrequency = int("alarmFrequency", defValue = 0)

	/**
	 * 定时任务执行动作：0 = 仅检查并通知（默认）；1 = 自动下载更新包到缓存；
	 * 2 = 自动下载并安装（有静默安装通道时静默安装，否则自动降级为下载并通知）。
	 */
	val alarmAction = int("alarmAction", defValue = 0)

	/** 定时任务是否仅在非计费网络（Wi‑Fi）下执行（默认开启，避免自动下载消耗移动流量）。 */
	val alarmWifiOnly = boolean("alarmWifiOnly", defValue = true)

	/** 定时任务是否仅在充电时执行（默认关闭）。 */
	val alarmChargingOnly = boolean("alarmChargingOnly", defValue = false)

	// 最近一次定时/手动运行的结果统计（由 AutomationRunner 写入，设置页展示）
	val lastAlarmRunAt = long("lastAlarmRunAt", defValue = 0L)
	val lastAlarmFound = int("lastAlarmFound", defValue = 0)
	val lastAlarmDownloaded = int("lastAlarmDownloaded", defValue = 0)
	val lastAlarmInstalled = int("lastAlarmInstalled", defValue = 0)
	val lastAlarmFailed = int("lastAlarmFailed", defValue = 0)
	val lastAlarmMessage = string("lastAlarmMessage", defValue = "")
	val androidTvUi = boolean("androidTvUi", defValue = true)

	/** 安装方式：见 [com.qm.updater.util.InstallMode]。 */
	val installMode = int("installMode", defValue = 0)

	val theme = int("theme", defValue = 0)

	/**
	 * 界面前端（双前端架构）：0 = Miuix（HyperOS 风格），1 = Liquid Glass（液态玻璃）。
	 * 见 [com.qm.updater.ui.frontend.UiFrontend]。低版本设备（< Android 12）即使选了 1 也会自动回落 Miuix。
	 */
	val uiFrontend = int("uiFrontend", defValue = 0)

	/**
	 * GPU 加速开关（设置→外观）：开启后使用 RenderEffect / Haze 等硬件加速渲染效果
	 * （Miuix 前端底部导航栏 GPU 模糊、Liquid Glass 壁纸 RenderEffect 柔化）。
	 * 仅 Android 12+ 生效；关闭后全部回落到普通绘制，老设备或发热明显时可关。
	 */
	val gpuAcceleration = boolean("gpuAcceleration", defValue = true)

	val lastTab = string("lastTab", defValue = Screen.Updates.route)

	/** 首次启动引导设置是否已完成；新安装默认 false，完成后写入 true。 */
	val onboardingCompleted = boolean("onboardingCompleted", defValue = false)

	/**
	 * 启动应用时默认进入的主界面：0 = 上次停留的界面，1 = 应用，2 = 应用页搜索，3 = 更新，4 = 设置。
	 * 见 [com.qm.updater.data.ui.StartScreen]；仅在冷启动创建 NavHost 时决定 startDestination。
	 */
	val startScreen = int("startScreen", defValue = 0)

	/**
	 * Miuix 前端使用浮动胶囊底栏（官方 FloatingNavigationBar）。默认开启。
	 * Liquid Glass 前端始终使用悬浮底栏，不受此项影响。
	 */
	val floatingBottomBar = boolean("floatingBottomBar", defValue = true)

	/**
	 * 底栏右侧独立搜索按钮（iOS 风格）。默认关闭；仅悬浮底栏类型可用：
	 * 开启后在底栏右侧显示独立圆形搜索按钮，点击后在当前页面（应用 / 更新）展开搜索。
	 */
	val dockSearchButton = boolean("dockSearchButton", defValue = false)

	/**
	 * 下载/安装全局通知栏的显示位置：0 = 底部（底栏上方，默认），1 = 顶部（状态栏下方悬浮）。
	 * 见 [com.qm.updater.data.ui.InstallBannerPosition]。
	 */
	val installBannerPosition = int("installBannerPosition", defValue = 0)

	/**
	 * 更新页多来源应用的来源列表是否始终展开。
	 * 默认关闭：折叠为「共 N 个来源」展开按钮，点击后展开完整来源列表；
	 * 开启后所有多来源更新卡片的来源列表直接展开。
	 */
	val updateSourcesAlwaysExpanded = boolean("updateSourcesAlwaysExpanded", defValue = false)

	/**
	 * 更新页同一应用只展示最新版本的来源，隐藏旧版本来源。默认开启。
	 */
	val hideOldUpdateSources = boolean("hideOldUpdateSources", defValue = true)

	/**
	 * 更新页是否显示「一键更新全部应用」入口。默认开启；关闭后列表顶部 / 悬浮 / 顶栏三个位置都不再显示。
	 */
	val updateAllButtonEnabled = boolean("updateAllButtonEnabled", defValue = true)

	/**
	 * 「一键更新全部应用」按钮位置：0 = 更新列表顶部（默认），1 = 右下角悬浮，2 = 顶栏右侧。
	 * 见 [com.qm.updater.data.ui.UpdateAllButtonPosition]。
	 */
	val updateAllButtonPosition = int("updateAllButtonPosition", defValue = 0)

	/**
	 * 顶栏显示当前安装通道标识（Root / Shizuku / ADB，权限丢失时显示提醒）。默认开启，可在外观设置关闭。
	 */
	val showInstallBadge = boolean("showInstallBadge", defValue = true)

	/** 主界面左右滑动切换界面（应用 / 更新 / 设置）手势。默认开启，可在外观设置关闭。 */
	val tabSwipeEnabled = boolean("tabSwipeEnabled", defValue = true)

	/** 主界面切换动画风格：0 = 跟随当前界面风格，1 = 滑动平移，2 = 淡入缩放，3 = 层叠视差。 */
	val tabSwitchStyle = int("tabSwitchStyle", defValue = 0)

	// ---------- 下载加速 ----------
	//
	// 后端下载引擎：自研 OkHttp + 协程实现（HTTP Range 多线程分段；服务器不支持时自动回退单流续传）。
	// 默认开启并分配 4 线程；前台安装（高优先级）与后台 MCP/静默安装（低优先级）共用同一引擎。

	/** 是否启用多线程分段下载加速（默认开启）。关闭后回退单线程流式下载。 */
	val downloadMultiThread = boolean("downloadMultiThread", defValue = true)

	/** 单文件最大分段线程数（2..8，默认 4）。 */
	val downloadThreads = int("downloadThreads", defValue = 4)

	// ---------- 安装包缓存 ----------
	//
	// 下载完成的安装包默认留在 filesDir/apk-cache，安装成功也不立刻删除：
	// 进程被杀、误关应用、系统安装器等待确认时都还能复用，不必重下。
	// 存放位置可在安装设置中切换（应用私有 / 应用外部 / 公共下载目录 / 自定义目录）。

	/** 是否保留已下载的安装包（默认开启）。 */
	val apkCacheEnabled = boolean("apkCacheEnabled", defValue = true)

	/** 缓存上限（MB，默认 1024）。超出后按最久未使用淘汰。 */
	val apkCacheLimitMb = int("apkCacheLimitMb", defValue = 1024)

	/** 安装包存放位置：0 应用私有（默认）/ 1 应用外部 / 2 公共下载目录 / 3 自定义目录。 */
	val apkCacheStorageMode = int("apkCacheStorageMode", defValue = 0)

	/** 自定义安装包目录的绝对路径（仅 apkCacheStorageMode = 3 时生效）。 */
	val apkCacheCustomPath = string("apkCacheCustomPath", defValue = "")

	// ---------- 自定义背景与透明度 ----------

	/** 背景样式：0 = 动态壁纸（默认，代码实时绘制），1 = 纯色，2 = 自定义图片。 */
	val backgroundStyle = int("backgroundStyle", defValue = 0)

	/** 动态壁纸风格：0 极光流云 / 1 星云漫游 / 2 潮汐波纹 / 3 暮色流霞 / 4 浮光掠影（默认 0）。 */
	val backgroundDynamicStyle = int("backgroundDynamicStyle", defValue = 0)

	/** 纯色背景 ARGB（默认深空蓝黑 #0F172A）。 */
	val backgroundSolidColor = int("backgroundSolidColor", defValue = 0xFF0F172A.toInt())

	/** 自定义背景图片的持久化 content:// URI（空串表示未选择）。 */
	val backgroundImageUri = string("backgroundImageUri", defValue = "")

	/** 图片背景的暗色遮罩浓度（0..100，默认 30），保证前景文字可读。 */
	val backgroundDim = int("backgroundDim", defValue = 30)

	/** 卡片 / 设置面板不透明度（30..100，默认 100）。值越低背景越透出来。 */
	val cardOpacity = int("cardOpacity", defValue = 100)

	/** 内容卡片是否应用背景磨砂模糊（默认开启；需开启 GPU 加速且 Android 12+）。 */
	val contentCardBlur = boolean("contentCardBlur", defValue = true)

	// ---------- 外观细节（开放此前硬编码的前端参数） ----------

	/** 主题强调色 ARGB（默认 HyperOS 品牌蓝）；强调色来源为「自定义」时生效。 */
	val accentColor = int("accentColor", defValue = 0xFF3482FF.toInt())

	/**
	 * 强调色来源（动态取色）：0 = 跟随当前应用背景（默认），1 = 跟随系统壁纸，2 = 自定义。
	 * 见 [com.qm.updater.ui.theme.AccentSource]。
	 */
	val accentSource = int("accentSource", defValue = 0)

	/** 应用内字体缩放百分比（80..140，默认 100），在系统字体缩放基础上叠加。 */
	val fontScale = int("fontScale", defValue = 100)

	/** Miuix 顶栏 Haze 模糊半径（dp，2..40，默认 26）。 */
	val topBarBlurRadius = int("topBarBlurRadius", defValue = 26)

	/** Miuix 底栏 Haze 模糊半径（dp，2..40，默认 28）。 */
	val dockBlurRadius = int("dockBlurRadius", defValue = 28)

	/** Miuix Haze 模糊层遮罩浓度（20..100%，默认 72）。 */
	val blurTintAlpha = int("blurTintAlpha", defValue = 72)

	/** Haze 模糊质量：0 = 省电（0.4），1 = 均衡（0.6），2 = 高清（1.0）。 */
	val blurQuality = int("blurQuality", defValue = 1)

	/** Liquid Glass 卡片底色浓度百分比（50..150，默认 100，以原 62%/72% 为基准缩放）。 */
	val glassCardIntensity = int("glassCardIntensity", defValue = 100)

	/** Liquid Glass 极光壁纸色斑强度百分比（0..150，默认 100，以原 alpha 为基准缩放）。 */
	val wallpaperIntensity = int("wallpaperIntensity", defValue = 100)

	/** Liquid Glass 极光壁纸 GPU 高斯模糊半径（dp，0..100，默认 64）。 */
	val wallpaperBlurRadius = int("wallpaperBlurRadius", defValue = 64)

	/** 应用图标连续曲率圆角占比（10..50%，默认 28）。 */
	val appIconCorner = int("appIconCorner", defValue = 28)

	// ---------- 预测性返回 ----------

	/** 预测性返回动画风格：0 = 跟随风格，1 = AOSP，2 = Miuix，3 = 释放。 */
	val predictiveBackStyle = int("predictiveBackStyle", defValue = 0)

	/** 页面退出方向：0 = 跟随手势，1 = 始终向左，2 = 始终向右。 */
	val predictiveBackDirection = int("predictiveBackDirection", defValue = 0)

	/** 预测性返回动画强度百分比（50..150，默认 100）。 */
	val predictiveBackIntensity = int("predictiveBackIntensity", defValue = 100)

	// ---------- 滑动风格 ----------

	/** 全局滚动风格：0 = 经典（系统回弹），1 = iOS 弹性回弹（默认），2 = 自定义。 */
	val scrollStyle = int("scrollStyle", defValue = 1)

	/** 自定义滑动：边缘阻尼百分比（20..90，默认 56）。 */
	val scrollBounceResistance = int("scrollBounceResistance", defValue = 56)

	/** 自定义滑动：最大回弹幅度（视口百分比，8..40，默认 22）。 */
	val scrollBounceMaxFraction = int("scrollBounceMaxFraction", defValue = 22)

	/** 自定义滑动：回弹弹簧刚度（180..900，默认 420）。 */
	val scrollBounceStiffness = int("scrollBounceStiffness", defValue = 420)

	/** 自定义滑动：惯性回弹力度（百分比，0..15，默认 6）。 */
	val scrollFlingBounce = int("scrollFlingBounce", defValue = 6)

	// ---------- 显示刷新率 ----------

	/** 是否启用高刷新率模式：自动选择屏幕支持的最高刷新率显示模式（默认开启）。 */
	val highRefreshRate = boolean("highRefreshRate", defValue = true)

	// ---------- Play 商店 ----------

	/**
	 * Play 商店请求地区（ISO 国家代码，空串 = 跟随系统区域）。
	 * 仅影响匿名请求的 locale / gl，不涉及任何 Google 账号登录。
	 */
	val playRegion = string("playRegion", defValue = "")

	val lastPlayCheck = long("lastPlayCheck", 0L)

	// ---------- 更新扫描范围 ----------
	//
	// 注意与「应用」页那三个展示过滤（excludeSystem / excludeDisabled / excludeStore）的区别：
	// 那三个只管「应用」页显示什么，不决定为哪些应用检查更新（早期把两者混在一起，
	// 导致排除商店应用后「更新」页永远为空）。这里才是真正的扫描范围。

	/** 是否把系统应用纳入更新检查。默认关闭：侧载更新系统应用风险较高。 */
	val updateSystemApps = boolean("updateSystemApps", defValue = false)

	/** 是否把「由应用商店安装」的应用纳入更新检查。默认开启。 */
	val updateStoreApps = boolean("updateStoreApps", defValue = true)

	// ---------- 内嵌 MCP 服务 ----------
	//
	// 用途：让 PC 上的 AI Agent 通过 MCP 远程控制本应用（触发扫描、读待更新列表、执行安装、读日志）。
	// 默认关闭；默认只监听回环地址，PC 侧配合 `adb forward` 访问。

	/** 是否启用内嵌 MCP 服务。 */
	// ---------- 代理 ----------
	//
	// 统一在 OkHttp 层生效，因此 Retrofit / Downloader / Coil 自动全部走代理。

	/** 是否启用自定义代理。 */
	val proxyEnabled = boolean("proxyEnabled", defValue = false)

	/** 代理类型：0 = HTTP，1 = SOCKS。见 ProxyConfig。 */
	val proxyType = int("proxyType", defValue = 0)

	val proxyHost = string("proxyHost", defValue = "")

	val proxyPort = int("proxyPort", defValue = 0)

	val mcpEnabled = boolean("mcpEnabled", defValue = false)

	/** 监听端口。范围校验在 McpServer 内做（1024–65535）。 */
	val mcpPort = int("mcpPort", defValue = 8765)

	/** 访问令牌。为空时由 McpServer 在启动时生成并写回。 */
	val mcpToken = string("mcpToken", defValue = "")

	/** 是否允许局域网访问。开启后必须携带令牌，且会绑定 0.0.0.0。 */
	val mcpAllowLan = boolean("mcpAllowLan", defValue = false)

	/** 配置迁移版本号，见 [com.qm.updater.util.Migrations]。 */
	val configVersion = int("configVersion", defValue = 0)

	// ---------- 开发者模式 ----------

	/** 关于页中的开发者模式开关；开启后显示开发者设置入口。 */
	val developerMode = boolean("developerMode", defValue = false)

	/**
	 * 是否允许声明式扩展源（自定义源）在 URL / 请求头 / 请求体中读取设备信息占位符。
	 * 默认关闭保护隐私；仅在开发者模式开启时生效。
	 */
	val extensionDeviceInfo = boolean("extensionDeviceInfo", defValue = false)

	// ---------- 国内网络优化 ----------

	/**
	 * 是否使用安全干净的 DNS：通过 DNS-over-HTTPS 加密解析域名，
	 * 减少运营商劫持与 DNS 污染；解析失败时自动回退系统 DNS。
	 */
	val secureDnsEnabled = boolean("secureDnsEnabled", defValue = true)

	/** 是否启用国内镜像/加速（关闭则全部直连）。 */
	val useChinaMirror = boolean("useChinaMirror", defValue = true)

	/** F-Droid 索引与 APK 的来源：见 Mirrors.fdroidMirrors。默认 1 = 清华 TUNA（已实测最快）。 */
	val fdroidMirrorId = int("fdroidMirrorId", defValue = 1)

	/** 自定义 F-Droid 仓库地址（fdroidMirrorId = 自定义时生效）。 */
	val fdroidCustomUrl = string("fdroidCustomUrl", defValue = "")

	/** IzzyOnDroid 仓库来源：见 Mirrors.izzyMirrors。 */
	val izzyMirrorId = int("izzyMirrorId", defValue = 0)

	/** 自定义 IzzyOnDroid 仓库地址。 */
	val izzyCustomUrl = string("izzyCustomUrl", defValue = "")

	/** GitHub 加速前缀：见 Mirrors.githubProxies。默认 1 = gh-proxy.org（实测支持 API，已置顶）。 */
	val githubProxyId = int("githubProxyId", defValue = 1)

	/** 自定义 GitHub 加速前缀，例如 https://gh-proxy.org/ 。 */
	val githubCustomProxy = string("githubCustomProxy", defValue = "")

	/** 是否用加速前缀代理 GitHub Release 附件下载（API 元数据走镜像站点）。 */
	val githubProxyDownloads = boolean("githubProxyDownloads", defValue = true)

	/** 远程刷新得到的 GitHub 加速节点前缀清单（已校验、https）。
	 * 由 NodeRefresher 写入，启动时通过 MirrorResolver 恢复进内存；
	 * 网络不通时回退到 Mirrors 内置的 78 条兜底清单。
	 */
	val githubNodesRemote = json<List<String>>(
		"githubNodesRemote",
		emptyList(),
		object : TypeToken<List<String>>() {}.type
	)

	// ---------- 关于页：开源引用仓库描述缓存 ----------

	/** 仓库原始 description 缓存，键为 `host:owner/repo`，原样保存不翻译。 */
	val referenceDescriptions = json<Map<String, String>>(
		"referenceDescriptions",
		emptyMap(),
		object : TypeToken<Map<String, String>>() {}.type
	)

	/** 上次成功拉取仓库描述的时间戳（毫秒）；0 表示尚未成功拉取。 */
	val referenceDescriptionsRefreshedAt = long("referenceDescriptionsRefreshedAt", 0L)

	private companion object {
		const val MAX_WORKFLOW_INSTALL_RECORDS = 200
	}
}