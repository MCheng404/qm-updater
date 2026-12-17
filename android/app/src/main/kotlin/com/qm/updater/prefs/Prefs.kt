package com.qm.updater.prefs

import com.qm.updater.data.ui.Screen
import com.aurora.gplayapi.data.models.AuthData
import com.kryptoprefs.context.KryptoContext
import com.kryptoprefs.gson.json
import com.kryptoprefs.preferences.KryptoPrefs


class Prefs(
	prefs: KryptoPrefs,
	isAndroidTv: Boolean
): KryptoContext(prefs) {
	val ignoredApps = json("ignoredApps", emptyList<String>(), true)
	val ignoredVersions = json("ignoredVersions", emptyList<Int>(), true)
	val excludeSystem = boolean("excludeSystem", defValue = true, backed = true)
	val excludeDisabled = boolean("excludeDisabled", defValue = true, backed = true)
	val excludeStore = boolean("excludeStore", defValue = false, backed = true)
	val playTextAnimations = boolean("playTextAnimations", defValue = true, backed = true)
	val ignoreAlpha = boolean("ignoreAlpha", defValue = true, backed = true)
	val ignoreBeta = boolean("ignoreBeta", defValue = true, backed = true)
	val ignorePreRelease = boolean("ignorePreRelease", defValue = true, backed = true)
	val useSafeStores = boolean("useSafeStores", defValue = true, backed = true)
	val useApkMirror = boolean("useApkMirror", defValue = false, backed = true)
	val useGitHub = boolean("useGitHub", defValue = true, backed = true)
	val useGitLab = boolean("useGitLab", defValue = true, backed = true)
	val useFdroid = boolean("useFdroid", defValue = true, backed = true)
	val useIzzy = boolean("useIzzy", defValue = true, backed = true)
	val useAptoide = boolean("useAptoide", defValue = true, backed = true)
	val useApkPure = boolean("useApkPure", defValue = true, backed = true)
	val usePlay = boolean("usePlay", defValue = false, backed = true)

	/** 腾讯应用宝。逐包查询、限流限量，详见 TencentRepository。 */
	val useTencent = boolean("useTencent", defValue = false, backed = true)

	/**
	 * 小米应用商店。**默认关闭**：该源目前只能查版本、拿不到下载地址（需 xmsf 设备身份），
	 * 开启后条目只能看不能装。默认关是刻意的，避免用户误以为"开了就能更新"。
	 */
	val useXiaomi = boolean("useXiaomi", defValue = false, backed = true)

	/**
	 * 小米商店的 OAID。**按应用分发**，只能由应用自己反射 `com.android.id.impl.IdProviderImpl` 取得；
	 * 取不到时回落为一个基于随机种子的稳定值（非硬件标识）。
	 */
	val xiaomiOaId = string("xiaomiOaId", defValue = "", backed = true)

	/** 小米服务端下发的加密设备上下文（dctx），换取下载地址与 miuiApp 通道时需要。 */
	val xiaomiDctx = string("xiaomiDctx", defValue = "", backed = true)

	/**
	 * vivo 应用商店。**默认关闭**：该源是当前唯一无需签名、无需设备身份，
	 * 且能拿到可直接下载的 https 地址的国产商店，但同样存在「商店未收录」的情况，
	 * 故按需开启。
	 */
	val useVivo = boolean("useVivo", defValue = false, backed = true)

	/**
	 * 官网官方源。直接从软件官网页面解析最新 APK 直链（如 weixin.qq.com / app.bilibili.com），
	 * 支持下载后回填包名/版本/签名，默认开启。
	 */
	val useOfficial = boolean("useOfficial", defValue = true, backed = true)

	/** 用户/开发者声明式扩展源（JSON 数组，由 SourceExtensionStore 维护）。 */
	val sourceExtensions = string("sourceExtensions", defValue = "", backed = true)

	/** 自定义官网列表：每行 `名称|包名|地址`（包名可留空，下载 APK 后自动解析）。 */
	val officialCustomSites = string("officialCustomSites", defValue = "", backed = true)

	/** 官网 APK 下载后解析出的元数据缓存（用于更新扫描比对）。 */
	val officialResolvedMetadata = string("officialResolvedMetadata", defValue = "", backed = true)

	/** 是否允许在无 root 时改用 Shizuku 做静默安装。 */
	val useShizuku = boolean("useShizuku", defValue = true, backed = true)

	/**
	 * 静默安装时伪装安装来源为 Google Play（pm install -i com.android.vending）。
	 * 解决部分 app「请在 Google Play 中安装/更新」的来源校验；仅 Root / Shizuku 通道生效。
	 */
	val fakePlayInstaller = boolean("fakePlayInstaller", defValue = true, backed = true)

	/** 小米商店回传的「不收录系统包」哈希，下次请求原样带回以激活 miuiApp。 */
	val xiaomiInvalidSystemHash = string("xiaomiInvalidSystemHash", defValue = "", backed = true)

	/** 忽略应用前是否二次确认。可在设置里关闭。 */
	val confirmIgnore = boolean("confirmIgnore", defValue = true, backed = true)
	val enableAlarm = boolean("enableAlarm", defValue = false, backed = true)
	val alarmHour = int("alarmHour", defValue = 12, backed = true)
	val alarmFrequency = int("alarmFrequency", 0, backed = true)
	val androidTvUi = boolean("androidTvUi", defValue = true, backed = true)

	/**
	 * 安装方式：见 [com.qm.updater.util.InstallMode]。
	 * 取代上游的布尔开关 rootInstall / newInstaller —— 那套双路径实现里，
	 * 老路径依赖 Activity 的 ActivityResultLauncher，用户取消时会把安装锁永久占住。
	 */
	val installMode = int("installMode", defValue = 0, backed = true)

	val theme = int("theme", defValue = 0, backed = true)

	/**
	 * 界面前端（双前端架构）：0 = Miuix（HyperOS 风格），1 = Liquid Glass（液态玻璃）。
	 * 见 [com.qm.updater.ui.frontend.UiFrontend]。低版本设备（< Android 12）即使选了 1 也会自动回落 Miuix。
	 */
	val uiFrontend = int("uiFrontend", defValue = 0, backed = true)

/**
 * GPU 加速开关（设置→外观）：开启后使用 RenderEffect / Haze 等硬件加速渲染效果
 * （Miuix 前端底部导航栏 GPU 模糊、Liquid Glass 壁纸 RenderEffect 柔化）。
 * 仅 Android 12+ 生效；关闭后全部回落到普通绘制，老设备或发热明显时可关。
 */
val gpuAcceleration = boolean("gpuAcceleration", defValue = true, backed = true)

	val lastTab = string("lastTab", defValue = Screen.Updates.route, backed = true)

	/** 首次启动引导设置是否已完成；新安装默认 false，完成后写入 true。 */
	val onboardingCompleted = boolean("onboardingCompleted", defValue = false, backed = true)

	/**
	 * 启动应用时默认进入的主界面：0 = 上次停留的界面，1 = 应用，2 = 应用页搜索，3 = 更新，4 = 设置。
	 * 见 [com.qm.updater.data.ui.StartScreen]；仅在冷启动创建 NavHost 时决定 startDestination。
	 */
	val startScreen = int("startScreen", defValue = 0, backed = true)

	/**
	 * Miuix 前端使用浮动胶囊底栏（官方 FloatingNavigationBar）。默认开启。
	 * Liquid Glass 前端始终使用悬浮底栏，不受此项影响。
	 */
	val floatingBottomBar = boolean("floatingBottomBar", defValue = true, backed = true)

	/**
	 * 底栏右侧独立搜索按钮（iOS 风格）。默认关闭；仅悬浮底栏类型可用：
	 * 开启后在底栏右侧显示独立圆形搜索按钮，点击后在当前页面（应用 / 更新）展开搜索。
	 */
	val dockSearchButton = boolean("dockSearchButton", defValue = false, backed = true)

	/**
	 * 更新页多来源应用的来源列表是否始终展开。
	 * 默认关闭：折叠为「共 N 个来源」展开按钮，点击后展开完整来源列表；
	 * 开启后所有多来源更新卡片的来源列表直接展开。
	 */
	val updateSourcesAlwaysExpanded = boolean("updateSourcesAlwaysExpanded", defValue = false, backed = true)

	// ---------- 下载加速 ----------
	//
	// 后端下载引擎：Yukitoki Download Manager（HTTP Range 多线程分段；服务器不支持时自动回退单流）。
	// 默认开启并分配 4 线程；前台安装（高优先级）与后台 MCP/静默安装（低优先级）共用同一引擎。

	/** 是否启用多线程分段下载加速（默认开启）。关闭后回退单线程流式下载。 */
	val downloadMultiThread = boolean("downloadMultiThread", defValue = true, backed = true)

	/** 单文件最大分段线程数（2..8，默认 4）。 */
	val downloadThreads = int("downloadThreads", defValue = 4, backed = true)

	// ---------- 自定义背景与透明度 ----------

	/** 背景样式：0 = 前端默认（Miuix 纯色主题底 / Liquid Glass 极光壁纸），1 = 纯色，2 = 自定义图片。 */
	val backgroundStyle = int("backgroundStyle", defValue = 0, backed = true)

	/** 纯色背景 ARGB（默认深空蓝黑 #0F172A）。 */
	val backgroundSolidColor = int("backgroundSolidColor", defValue = 0xFF0F172A.toInt(), backed = true)

	/** 自定义背景图片的持久化 content:// URI（空串表示未选择）。 */
	val backgroundImageUri = string("backgroundImageUri", defValue = "", backed = true)

	/** 图片背景的暗色遮罩浓度（0..100，默认 30），保证前景文字可读。 */
	val backgroundDim = int("backgroundDim", defValue = 30, backed = true)

	/** 卡片 / 设置面板不透明度（30..100，默认 100）。值越低背景越透出来。 */
	val cardOpacity = int("cardOpacity", defValue = 100, backed = true)
	val playAuthData = json("playAuthData", AuthData("", ""), true)
	val lastPlayCheck = long("lastPlayCheck", 0L, true)

	// ---------- 更新扫描范围 ----------
	//
	// 注意与「应用」页那三个展示过滤（excludeSystem / excludeDisabled / excludeStore）的区别：
	// 那三个只管「应用」页显示什么，不决定为哪些应用检查更新（早期把两者混在一起，
	// 导致排除商店应用后「更新」页永远为空）。这里才是真正的扫描范围。

	/** 是否把系统应用纳入更新检查。默认关闭：侧载更新系统应用风险较高。 */
	val updateSystemApps = boolean("updateSystemApps", defValue = false, backed = true)

	/** 是否把「由应用商店安装」的应用纳入更新检查。默认开启。 */
	val updateStoreApps = boolean("updateStoreApps", defValue = true, backed = true)

	// ---------- 内嵌 MCP 服务 ----------
	//
	// 用途：让 PC 上的 AI Agent 通过 MCP 远程控制本应用（触发扫描、读待更新列表、执行安装、读日志）。
	// 默认关闭；默认只监听回环地址，PC 侧配合 `adb forward` 访问。

	/** 是否启用内嵌 MCP 服务。 */
	// ---------- 代理 ----------
	//
	// 统一在 OkHttp 层生效，因此 Retrofit / Downloader / Coil 自动全部走代理。

	/** 是否启用自定义代理。 */
	val proxyEnabled = boolean("proxyEnabled", defValue = false, backed = true)

	/** 代理类型：0 = HTTP，1 = SOCKS。见 ProxyConfig。 */
	val proxyType = int("proxyType", defValue = 0, backed = true)

	val proxyHost = string("proxyHost", defValue = "", backed = true)

	val proxyPort = int("proxyPort", defValue = 0, backed = true)

	val mcpEnabled = boolean("mcpEnabled", defValue = false, backed = true)

	/** 监听端口。范围校验在 McpServer 内做（1024–65535）。 */
	val mcpPort = int("mcpPort", defValue = 8765, backed = true)

	/** 访问令牌。为空时由 McpServer 在启动时生成并写回。 */
	val mcpToken = string("mcpToken", defValue = "", backed = true)

	/** 是否允许局域网访问。开启后必须携带令牌，且会绑定 0.0.0.0。 */
	val mcpAllowLan = boolean("mcpAllowLan", defValue = false, backed = true)

	/** 配置迁移版本号，见 [com.qm.updater.util.Migrations]。 */
	val configVersion = int("configVersion", defValue = 0, backed = true)

	// ---------- 国内网络优化 ----------

	/** 是否启用国内镜像/加速（关闭则全部直连上游）。 */
	val useChinaMirror = boolean("useChinaMirror", defValue = true, backed = true)

	/** F-Droid 索引与 APK 的来源：见 Mirrors.fdroidMirrors。默认 1 = 清华 TUNA（已实测最快）。 */
	val fdroidMirrorId = int("fdroidMirrorId", defValue = 1, backed = true)

	/** 自定义 F-Droid 仓库地址（fdroidMirrorId = 自定义时生效）。 */
	val fdroidCustomUrl = string("fdroidCustomUrl", defValue = "", backed = true)

	/** IzzyOnDroid 仓库来源：见 Mirrors.izzyMirrors。 */
	val izzyMirrorId = int("izzyMirrorId", defValue = 0, backed = true)

	/** 自定义 IzzyOnDroid 仓库地址。 */
	val izzyCustomUrl = string("izzyCustomUrl", defValue = "", backed = true)

	/** GitHub 加速前缀：见 Mirrors.githubProxies。默认 1 = gh-proxy.org（实测支持 API，已置顶）。 */
	val githubProxyId = int("githubProxyId", defValue = 1, backed = true)

	/** 自定义 GitHub 加速前缀，例如 https://gh-proxy.org/ 。 */
	val githubCustomProxy = string("githubCustomProxy", defValue = "", backed = true)

	/** 是否用加速前缀代理 GitHub Release 附件下载（API 元数据走镜像站点）。 */
	val githubProxyDownloads = boolean("githubProxyDownloads", defValue = true, backed = true)

	/**
	 * 远程刷新得到的 GitHub 加速节点前缀清单（已校验、https）。
	 * 由 NodeRefresher 写入，启动时通过 MirrorResolver 恢复进内存；
	 * 网络不通时回退到 Mirrors 内置的 78 条兜底清单。
	 */
	val githubNodesRemote = json("githubNodesRemote", emptyList<String>(), true)
}
