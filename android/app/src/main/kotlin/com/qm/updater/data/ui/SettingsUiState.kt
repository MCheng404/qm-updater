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
	val useGitHub: Boolean = true,
	val useGitLab: Boolean = true,
	val useFdroid: Boolean = true,
	val useIzzy: Boolean = true,
	val useAptoide: Boolean = true,
	val useApkPure: Boolean = true,
	val useTencent: Boolean = false,
	val useXiaomi: Boolean = false,
	val useVivo: Boolean = false,
	val usePlay: Boolean = false,
	/** 官网官方源（直接从软件官网解析最新 APK，下载后自动识别包名/版本/签名）。 */
	val useOfficial: Boolean = true,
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
	/** 更新卡片中的来源列表是否始终展开（默认折叠为展开按钮）。 */
	val updateSourcesAlwaysExpanded: Boolean = false,
	/** 首次启动引导设置是否已完成（设置页可重新打开向导）。 */
	val onboardingCompleted: Boolean = false,
	/** 界面背景样式：0 = 默认，1 = 纯色，2 = 自定义图片。 */
	val backgroundStyle: Int = 0,
	/** 纯色背景 ARGB。 */
	val backgroundSolidColor: Int = 0xFF0F172A.toInt(),
	/** 自定义背景图片 URI（空串表示未选择）。 */
	val backgroundImageUri: String = "",
	/** 图片背景暗色遮罩浓度（0..100）。 */
	val backgroundDim: Int = 30,
	/** 卡片与面板不透明度（30..100）。 */
	val cardOpacity: Int = 100,
	/** 主题强调色 ARGB（默认 HyperOS 品牌蓝）。 */
	val accentColor: Int = 0xFF3482FF.toInt(),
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

	// 下载加速
	val downloadMultiThread: Boolean = true,
	val downloadThreads: Int = 4,

	// 定时检查
	val enableAlarm: Boolean = false,
	val alarmHour: Int = 12,
	val alarmFrequency: Int = 0,

	// 国内网络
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
