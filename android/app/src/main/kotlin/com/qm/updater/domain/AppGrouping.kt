package com.qm.updater.domain

import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.util.filterVersionTag
import io.github.g00fy2.versioncompare.Version

/**
 * 「同一个应用有多个来源候选」的业务规则。**唯一真相来源。**
 *
 * === 为什么要单独抽一层 ===
 * 之前这套规则被实现了两遍，而且**两遍不一致**：
 *  · 界面侧 `ui/component/UpdateGroup.kt` 用三级比较器
 *    （versionCode → 版本号 → 来源优先级）；
 *  · MCP 侧 `util/mcp/McpBridgeImpl.kt` 只按 `versionCode` 选推荐来源。
 * 结果就是同一个应用，**界面显示的推荐来源和 MCP 报告的推荐来源可能对不上** ——
 * 同一份数据有两个解释，任何"以界面为准"的排查都会被 MCP 的输出带偏。
 *
 * 这一层是纯 Kotlin（不依赖 Android 与 UI 框架），界面与 MCP 都可以直接用。
 * 以后调整推荐规则只改这里一处。
 */
object AppGrouping {

    /**
     * 来源推荐优先级，数值越小越靠前。
     *
     * 大致按「签名可信度 + 版本权威性」排序：官方仓库 / 源码发布 > 厂商商店 > 第三方聚合站。
     *
     * 注意：不在表中的来源会取到 [Int.MAX_VALUE]（排在最后），所以**新增来源时必须补进来**——
     * 之前加「腾讯应用宝」时就漏了，导致它即使版本最新也不会被选为推荐来源。
     */
    val SOURCE_PRIORITY: List<String> = listOf(
        "GitHub",
        "F-Droid (Main)",
        "F-Droid (Izzy)",
        "GitLab",
        "Tencent MyApp",
        "Xiaomi Store",
        "vivo App Store",
        "OPPO Software Store",
        "Honor App Market",
        "Huawei AppGallery",
        "Samsung Galaxy Store",
        "TapTap",
        "Coolapk",
        "Appchina",
        "7723 Game",
        "LSPosed Module Repo",
        "Play",
        "Aptoide",
        "ApkPure",
        "ApkMirror"
    )

    private fun priorityOf(sourceName: String): Int =
        SOURCE_PRIORITY.indexOf(sourceName).let { if (it < 0) Int.MAX_VALUE else it }

    /**
     * 候选排序：先比 versionCode（数值最可靠），再比版本号，最后比来源优先级。
     * 排第一的即为默认选中项。
     */
    val CANDIDATE_ORDER: Comparator<AppUpdate> =
        compareByDescending<AppUpdate> { it.versionCode }
            .thenByDescending { runCatching { Version(filterVersionTag(it.version)) }.getOrNull() }
            .thenBy { priorityOf(it.source.name) }

    /** 这组候选里应该默认选哪个（推荐来源）。候选为空时返回 null。 */
    fun recommended(candidates: List<AppUpdate>): AppUpdate? =
        candidates.minWithOrNull(CANDIDATE_ORDER)

    /**
     * 只保留与推荐候选同一版本的来源，隐藏旧版本来源。
     *
     * 版本号优先用 versionCode 判断；没有 versionCode 的条目（例如官网源尚未解析）
     * 回退到归一化版本名比较。无法判断时保留全部，避免误隐藏唯一来源。
     */
    fun latestVersionCandidates(candidates: List<AppUpdate>): List<AppUpdate> {
        if (candidates.size <= 1) return candidates
        val best = recommended(candidates) ?: return candidates
        if (best.versionCode > 0L) {
            val same = candidates.filter { it.versionCode == best.versionCode }
            return same.ifEmpty { listOf(best) }
        }
        val bestName = normalizedVersionName(best.version)
        if (bestName.isEmpty()) return candidates
        val same = candidates.filter { normalizedVersionName(it.version) == bestName }
        return same.ifEmpty { listOf(best) }
    }

    private fun normalizedVersionName(raw: String): String =
        runCatching { Version(filterVersionTag(raw)).toString() }
            .getOrDefault(filterVersionTag(raw).trim().lowercase())

    /**
     * 把平铺的更新列表归并成「一个应用一组」，每组内部按推荐度排序，组间按应用名排序。
     */
    fun group(updates: List<AppUpdate>): List<List<AppUpdate>> = updates
        .groupBy { it.packageName }
        .values
        .map { candidates -> candidates.sortedWith(CANDIDATE_ORDER) }
        .sortedWith(
            compareBy(String.CASE_INSENSITIVE_ORDER) { group ->
                group.first().name.ifEmpty { group.first().packageName }
            }
        )

    /**
     * 「一键更新全部应用」要处理的条目（每个应用最多一个）。
     *
     * - 同一应用的多个来源必须归并：之前直接按平铺列表全部安装，会在同一包名上
     *   并行启动多个来源的安装任务，既重复计数又可能互相覆盖安装；
     * - 正在安装/暂停的组直接跳过，避免与用户手动触发的任务抢同一个包；
     * - 推荐来源链接为空时，顺延选择同组里下一个可直接下载的来源；
     *   整组都没有可用链接时跳过（例如源解析失败）。
     */
    fun oneClickTargets(updates: List<AppUpdate>): List<AppUpdate> =
        group(updates).mapNotNull { candidates ->
            if (candidates.any { it.isInstalling }) return@mapNotNull null
            candidates.firstOrNull { it.link !is Link.Empty }
        }
}
