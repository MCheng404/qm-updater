package com.qm.updater.ui.component

import androidx.compose.runtime.Immutable
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.domain.AppGrouping

/**
 * 同一应用的多个来源候选归并为一组。
 *
 * === 为什么需要它 ===
 * 上游把每个来源的结果平铺成一个列表项，于是「同一个应用在 3 个来源都有更新」会显示成
 * 3 条独立记录（各自带自己的版本号和来源图标），列表又长又乱，用户还得自己判断该选哪条。
 * AppUpdate.id 里包含来源名，所以它们在列表里天然是不同条目。
 *
 * 这里按包名归并：一个应用只占一行，多个来源作为该行下的可切换选项。
 *
 * === 规则去哪了 ===
 * 归并与「推荐哪个来源」的规则已抽到 [AppGrouping]（domain 层）。
 * 此前 UI 与 MCP 各写了一套且规则不一致，会导致同一应用在两边显示的推荐来源不同。
 */

/**
 * 列表项级别的不可变分组。
 *
 * Compose 会把普通 `List<T>` 视为不稳定类型：下载进度每刷新一次，`groupByPackage` 都会生成
 * 新的列表实例，即使绝大多数应用的候选内容完全没变，也会让所有可见的 `UpdateGroupCard`
 * 重新组合（连带每张卡片的 Haze 模糊层一起重算）。包一层 @Immutable 数据类后，稳定参数按
 * 结构相等比较，内容未变的应用卡片可以直接跳过重组，只重绘正在下载的那一张。
 */
@Immutable
data class UpdateGroup(val candidates: List<AppUpdate>) {
	val packageName: String get() = candidates.first().packageName
}

/** 把平铺的更新列表归并成「一个应用一组」，每组内部按推荐度排序。 */
fun List<AppUpdate>.groupByPackage(onlyLatestVersion: Boolean = false): List<UpdateGroup> =
	AppGrouping.group(this).map { candidates ->
		UpdateGroup(if (onlyLatestVersion) AppGrouping.latestVersionCandidates(candidates) else candidates)
	}
