package com.qm.updater.repository

import com.qm.updater.data.github.GitHubReleaseAsset

/**
 * 从 GitHub Release 资产中选择与当前设备 ABI 最匹配的 APK。
 *
 * 发布包约定命名：`<name>-universal.apk`、`<name>-arm64-v8a.apk`、
 * `<name>-armeabi-v7a.apk`、`<name>-x86_64.apk`、`<name>-x86.apk`；
 * 同时兼容旧版单包（无 ABI 后缀）以及 `arm64` / `armv7` / `x64` 等简写。
 */
internal object ApkAbiSelector {

    private val ARM64_TAGS = listOf("arm64-v8a", "arm64v8", "arm64", "aarch64", "armv8")
    private val ARMV7_TAGS = listOf("armeabi-v7a", "armeabi", "armv7")
    private val X86_64_TAGS = listOf("x86_64", "x64")

    /**
     * @param supportedAbis 按优先级排列的设备 ABI（通常为 `Build.SUPPORTED_ABIS`）
     * @param extra 可选的额外资产过滤正则
     */
    fun select(
        assets: List<GitHubReleaseAsset>,
        supportedAbis: List<String>,
        extra: Regex? = null,
    ): GitHubReleaseAsset? {
        val apks = assets.filter { asset ->
            val url = asset.browser_download_url
            url.substringBefore('?').endsWith(".apk", ignoreCase = true) &&
                (extra == null || url.matches(extra))
        }
        if (apks.isEmpty()) return null

        val byAbi = apks.groupBy { abiTag(it.browser_download_url) }
        supportedAbis.forEach { abi ->
            byAbi[abi]?.maxByOrNull { it.size }?.let { return it }
        }
        byAbi["universal"]?.maxByOrNull { it.size }?.let { return it }
        // 旧版发布只有一个不带 ABI 后缀的 APK，按通用包处理。
        byAbi[null]?.maxByOrNull { it.size }?.let { return it }
        return null
    }

    /** 从资产文件名识别 ABI 标签；无法识别时返回 null（视为通用/历史单包）。 */
    internal fun abiTag(url: String): String? {
        val name = url.substringBefore('?').substringAfterLast('/').lowercase()
        if (!name.endsWith(".apk")) return null
        if (name.contains("universal")) return "universal"
        if (ARM64_TAGS.any { name.contains(it) }) return "arm64-v8a"
        if (ARMV7_TAGS.any { name.contains(it) } || name.contains("arm")) return "armeabi-v7a"
        if (X86_64_TAGS.any { name.contains(it) }) return "x86_64"
        if (name.contains("x86")) return "x86"
        return null
    }
}