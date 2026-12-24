package com.qm.updater.data.ui

import androidx.compose.runtime.Immutable
import com.qm.updater.R


/** 更新来源描述；全局只读单例，@Immutable 供 Compose 稳定推断。 */
@Immutable
data class Source(
    val name: String,
    val resourceId: Int
)

val ApkMirrorSource = Source("ApkMirror", R.drawable.ic_apkmirror)
val GitHubSource = Source("GitHub", R.drawable.ic_github)
val FdroidSource = Source("F-Droid (Main)", R.drawable.ic_fdroid)
val IzzySource = Source("F-Droid (Izzy)", R.drawable.ic_izzy)
val AptoideSource = Source("Aptoide", R.drawable.ic_aptoide)
val ApkPureSource = Source("ApkPure", R.drawable.ic_apkpure)
val GitLabSource = Source("GitLab", R.drawable.ic_gitlab)
val PlaySource = Source("Play", R.drawable.ic_play)
val TencentSource = Source("Tencent MyApp", R.drawable.ic_tencent)
val XiaomiSource = Source("Xiaomi Store", R.drawable.ic_xiaomi)
val VivoSource = Source("vivo App Store", R.drawable.ic_vivo)

// 以下来源同步自 peacegm365/AppMarket（保留其原始协议实现，仅适配到 QM 的搜索/更新模型）。
val CoolapkSource = Source("Coolapk", R.drawable.ic_coolapk)
val AppchinaSource = Source("Appchina", R.drawable.ic_appchina)
val Box7723Source = Source("7723 Game", R.drawable.ic_7723)
val LsposedSource = Source("LSPosed Module Repo", R.drawable.ic_lsposed)

/** 官网官方源：直接从软件官方网站解析最新 APK 直链（如 weixin.qq.com / app.bilibili.com）。 */
val OfficialSource = Source("Official Site", R.drawable.ic_official)

/** 用户/开发者扩展源默认图标；每个扩展源用扩展名作为 [Source.name]。 */
val ExtensionSourceIcon = R.drawable.ic_extension
