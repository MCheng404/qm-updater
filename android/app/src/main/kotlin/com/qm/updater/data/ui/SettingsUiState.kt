package com.qm.updater.data.ui

import androidx.compose.runtime.Immutable

/**
 * 设置页的一次性快照。
 *
 * 上游用「`fun getX()` / `fun setX()`」成对暴露偏好项，但读取发生在组合期，
 * 偏好变化不会触发重组（开关点一下不会变）。这里改为不可变快照 + StateFlow，
 * 任何一项变化都会让界面正确刷新。
 *
 * 标注 @Immutable：全部字段为 val 基本类型/不可变 String，Compose 可跳过值未变化的重组。
 */
@Immutable
data class SettingsSnapshot(
	// 更新来源
	val useApkMirror: Boolean = false,
	val apkMirrorMode: Int = 0,
	val useGitHub: Boolean = true,
	val githubToken: String = "",
	val githubUseReleases: Boolean = true,
	val githubUseWorkflows: Boolean = true,
	val useGitLab: Boolean = true,
	val useFdroid: Boolean = true,
	val useIzzy: Boolean = true,
	val useAptoide: Boolean = true,
	val useApkPure: Boolean = true,
	val useTencent: Boolean = false,
	val useXiaomi: Boolean = false,
	val useVivo: Boolean = false,
	val useCoolapk: Boolean = false,
	val useAppchina: Boolean = false,
	val useBox7723: Boolean = false,
	val useLsposed: Boolean = false,
	val usePlay: Boolean = false,
	/** 官网官方源（直接从软件官网解析最新 APK，下载后自动识别包名/版本/签名）。 */
	val useOfficial: Boolean = true,

	// 搜索源（独立于更新来源）
	val searchEnabled: Boolean = true,
	val searchUseOfficial: Boolean = true,
	val searchUseGitHub: Boolean = true,
	val searchUseFdroid: Boolean = true,
	val searchUseIzzy: Boolean = true,
	val searchUseAptoide: Boolean = true,
	val searchUseApkPure: Boolean = true,
	val searchUseGitLab: Boolean = true,
	val searchUseApkMirror: Boolean = false,
	val searchUsePlay: Boolean = false,
	val searchUseTencent: Boolean = false,
	val searchUseVivo: Boolean = false,
	val searchUseXiaomi: Boolean = false,
	val searchUseCoolapk: Boolean = false,
	val searchUseAppchina: Boolean = false,
	val searchUseBox7723: Boolean = false,
	val searchUseLsposed: Boolean = false,
	val searchFilterAds: Boolean = true,
	val searchFilterQuickGames: Boolean = true,
	val searchFilterReservation: Boolean = true,
	/** 自定义官网列表（每行 `名称|包名|地址`）。 */
	val officialCustomSites: String = "",

	// 过滤
	val ignoreAlpha: Boolean = true,
	val ignoreBeta: Boolean = true,
	val ignorePreRelease: Boolean = true,
	val useSafeStores: Boolean = true,
	val excludeSystem: Boolean = true,
	val excludeDisabled: Boolean = true,
	val excludeStore: Boolean = false,

	// 更新扫描范围
	val updateSystemApps: Boolean = false,
	val updateStoreApps: Boolean = true,

	// 安装
	val installMode: Int = 0,
	val fakePlayInstaller: Boolean = true,

	// 界面
	val theme: Int = 0,
	/** 界面前端：0 = Miuix，1 = Liquid Glass。 */
	val uiFrontend: Int = 0,
	val androidTvUi: Boolean = true,
	val playTextAnimations: Boolean = true,
	/** GPU 加速（Android 12+，RenderEffect / Haze 硬件模糊）。 */
	val gpuAcceleration: Boolean = true,
	/** 启动应用时默认进入的主界面：0 = 上次停留，1 = 应用，2 = 应用页搜索，3 = 更新，4 = 设置。 */
	val startScreen: Int = 0,
	/** Miuix 前端是否使用浮动胶囊底栏（Liquid Glass 始终悬浮）。 */
	val floatingBottomBar: Boolean = true,
	/** 底栏右侧独立搜索按钮（iOS 风格，仅悬浮底栏可用，默认关闭）。 */
	val dockSearchButton: Boolean = false,
	/** 下载/安装全局通知栏位置：0 = 底部（默认），1 = 顶部。 */
	val installBannerPosition: Int = 0,
	/** 更新卡片中的来源列表是否始终展开（默认折叠为展开按钮）。 */
	val updateSourcesAlwaysExpanded: Boolean = false,
	/** 更新卡片只显示最新版本的来源（隐藏旧版本来源，默认开启）。 */
	val hideOldUpdateSources: Boolean = true,
	/** 更新页显示「一键更新全部应用」入口（默认开启）。 */
	val updateAllButtonEnabled: Boolean = true,
	/** 一键更新按钮位置：0 = 列表顶部（默认），1 = 右下角悬浮，2 = 顶栏右侧。 */
	val updateAllButtonPosition: Int = 0,
	/** 顶栏显示当前安装通道标识（Root / Shizuku / ADB，权限丢失时显示提醒）。 */
	val showInstallBadge: Boolean = true,
	/** 主界面左右滑动切换界面手势（默认开启）。 */
	val tabSwipeEnabled: Boolean = true,
	/** 主界面切换动画风格：0 跟随风格 / 1 滑动平移 / 2 淡入缩放 / 3 层叠视差。 */
	val tabSwitchStyle: Int = 0,
	/** 首次启动引导设置是否已完成（设置页可重新打开向导）。 */
	val onboardingCompleted: Boolean = false,
	/** 界面背景样式：0 = 动态壁纸（默认），1 = 纯色，2 = 自定义图片。 */
	val backgroundStyle: Int = 0,
	/** 动态壁纸风格：0 极光流云 / 1 星云漫游 / 2 潮汐波纹 / 3 暮色流霞 / 4 浮光掠影。 */
	val backgroundDynamicStyle: Int = 0,
	/** 纯色背景 ARGB。 */
	val backgroundSolidColor: Int = 0xFF0F172A.toInt(),
	/** 自定义背景图片 URI（空串表示未选择）。 */
	val backgroundImageUri: String = "",
	/** 图片背景暗色遮罩浓度（0..100）。 */
	val backgroundDim: Int = 30,
	/** 卡片与面板不透明度（30..100）。 */
	val cardOpacity: Int = 100,
	/** 内容卡片是否应用背景磨砂模糊（默认开启）。 */
	val contentCardBlur: Boolean = true,
	/** 主题强调色 ARGB（默认 HyperOS 品牌蓝；强调色来源为自定义时生效）。 */
	val accentColor: Int = 0xFF3482FF.toInt(),
	/** 强调色来源：0 = 当前应用背景（默认），1 = 系统壁纸，2 = 自定义。 */
	val accentSource: Int = 0,
	/** 应用内字体缩放百分比（80..140，默认 100）。 */
	val fontScale: Int = 100,
	/** Miuix 顶栏模糊半径（dp，2..40）。 */
	val topBarBlurRadius: Int = 26,
	/** Miuix 底栏模糊半径（dp，2..40）。 */
	val dockBlurRadius: Int = 28,
	/** 模糊遮罩浓度（20..100%）。 */
	val blurTintAlpha: Int = 72,
	/** Haze 模糊质量：0 省电 / 1 均衡 / 2 高清。 */
	val blurQuality: Int = 1,
	/** Liquid Glass 卡片底色浓度（50..150%）。 */
	val glassCardIntensity: Int = 100,
	/** 极光壁纸色斑强度（0..150%）。 */
	val wallpaperIntensity: Int = 100,
	/** 极光壁纸模糊半径（dp，0..100）。 */
	val wallpaperBlurRadius: Int = 64,
	/** 应用图标圆角占比（10..50%）。 */
	val appIconCorner: Int = 28,
	/** 预测性返回动画风格：0 跟随风格 / 1 AOSP / 2 Miuix / 3 释放。 */
	val predictiveBackStyle: Int = 0,
	/** 页面退出方向：0 跟随手势 / 1 始终向左 / 2 始终向右。 */
	val predictiveBackDirection: Int = 0,
	/** 预测性返回动画强度百分比（50..150）。 */
	val predictiveBackIntensity: Int = 100,
	/** 全局滚动风格：0 经典 / 1 iOS（默认）/ 2 自定义。 */
	val scrollStyle: Int = 1,
	/** 自定义滑动：边缘阻尼百分比（20..90）。 */
	val scrollBounceResistance: Int = 56,
	/** 自定义滑动：最大回弹幅度百分比（8..40）。 */
	val scrollBounceMaxFraction: Int = 22,
	/** 自定义滑动：回弹刚度（180..900）。 */
	val scrollBounceStiffness: Int = 420,
	/** 自定义滑动：惯性回弹力度百分比（0..15）。 */
	val scrollFlingBounce: Int = 6,
	/** 高刷新率模式：自动选择屏幕支持的最高刷新率。 */
	val highRefreshRate: Boolean = true,
	/** Play 商店请求地区代码（空串 = 跟随系统区域）。 */
	val playRegion: String = "",

	// 下载加速
	val downloadMultiThread: Boolean = true,
	val downloadThreads: Int = 4,
	/** 是否保留已下载的安装包（命中缓存可跳过重复下载）。 */
	val apkCacheEnabled: Boolean = true,
	/** 安装包缓存上限（MB）。 */
	val apkCacheLimitMb: Int = 1024,
	/** 安装包存放位置模式（0 应用私有 / 1 应用外部 / 2 公共下载 / 3 自定义）。 */
	val apkCacheStorageMode: Int = 0,
	/** 自定义安装包目录绝对路径。 */
	val apkCacheCustomPath: String = "",
	/** 当前实际生效的保存位置（展示用）。 */
	val apkCacheDirDisplay: String = "",

	// 定时检查 / 自动更新
	val enableAlarm: Boolean = false,
	val alarmHour: Int = 12,
	val alarmFrequency: Int = 0,
	val alarmAction: Int = 0,
	val alarmWifiOnly: Boolean = true,
	val alarmChargingOnly: Boolean = false,
	val lastAlarmRunAt: Long = 0L,
	val lastAlarmFound: Int = 0,
	val lastAlarmDownloaded: Int = 0,
	val lastAlarmInstalled: Int = 0,
	val lastAlarmFailed: Int = 0,
	val lastAlarmMessage: String = "",

	// 国内网络
	/** 安全干净 DNS：通过 DoH 加密解析域名，默认开启。 */
	val secureDnsEnabled: Boolean = true,
	val useChinaMirror: Boolean = true,
	val fdroidMirrorId: Int = 0,
	val fdroidCustomUrl: String = "",
	val izzyMirrorId: Int = 0,
	val izzyCustomUrl: String = "",
	val githubProxyId: Int = 0,
	val githubCustomProxy: String = "",
	val githubProxyDownloads: Boolean = true,

	// MCP 服务（让 PC 上的 AI Agent 远程控制更新器）
	val useShizuku: Boolean = true,
	val confirmIgnore: Boolean = true,

	val proxyEnabled: Boolean = false,
	val proxyType: Int = 0,
	val proxyHost: String = "",
	val proxyPort: Int = 0,

	val mcpEnabled: Boolean = false,
	val mcpPort: Int = 8765,
	val mcpToken: String = "",
	val mcpAllowLan: Boolean = false,

	// 开发者模式
	val developerMode: Boolean = false,
	val extensionDeviceInfo: Boolean = false
)

sealed class SettingsUiState {
	object Settings : SettingsUiState()
	object About : SettingsUiState()
}
