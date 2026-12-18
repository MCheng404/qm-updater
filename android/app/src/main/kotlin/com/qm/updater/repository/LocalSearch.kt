package com.qm.updater.repository

import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.search.SearchQuery

/** 本地搜索的候选字段（名称 / 包名 / 额外关键词）。 */
internal data class SearchCandidate(
	val name: String,
	val packageName: String,
	val keywords: String = ""
)

/**
 * 本地搜索（应用页 / 更新页共用）。
 *
 * 与在线跨源搜索共用 [SearchQuery] 的规范化与相关度评分：
 *  - 支持名称、包名、版本、来源、官网域名等字段；
 *  - 全角 / 大小写 / 多余空格自动归一；
 *  - 按相关度降序排列（完全匹配 > 前缀 > 包名分段 > 包含 > 多词命中 > 子序列模糊）；
 *  - 空查询原样返回传入列表，保持界面默认排序。
 */
internal object LocalSearch {

	fun installedApps(apps: List<AppInstalled>, rawQuery: String): List<AppInstalled> =
		rank(
			items = apps,
			rawQuery = rawQuery,
			toCandidate = { app ->
				SearchCandidate(
					name = app.name,
					packageName = app.packageName,
					keywords = "${app.version} ${if (app.ignored) "ignored" else ""}"
				)
			},
			tieBreak = Comparator { a, b ->
				val byName = a.name.ifEmpty { a.packageName }
					.compareTo(b.name.ifEmpty { b.packageName }, ignoreCase = true)
				if (byName != 0) byName else a.packageName.compareTo(b.packageName)
			}
		)

	fun updates(updates: List<AppUpdate>, rawQuery: String): List<AppUpdate> =
		rank(
			items = updates,
			rawQuery = rawQuery,
			toCandidate = { update ->
				SearchCandidate(
					name = update.name,
					packageName = update.packageName,
					keywords = listOf(
						update.version,
						update.source.name,
						update.officialUrl,
						update.whatsNew,
						update.searchKeywords
					).joinToString(" ")
				)
			}
		)

	/**
	 * 通用相关度排序：空查询保持原顺序；有查询时按分数降序，同分按 [tieBreak] / 原始顺序稳定排列。
	 */
	fun <T> rank(
		items: List<T>,
		rawQuery: String,
		toCandidate: (T) -> SearchCandidate,
		tieBreak: Comparator<T>? = null
	): List<T> {
		val query = SearchQuery.parse(rawQuery)
		if (query.isBlank) return items
		val scored = items.mapIndexedNotNull { index, item ->
			val candidate = toCandidate(item)
			val score = query.relevance(candidate.name, candidate.packageName, candidate.keywords)
			if (score > 0) Ranked(item, score, index) else null
		}
		val comparator = compareByDescending<Ranked<T>> { it.score }
		val ordered = if (tieBreak != null) {
			comparator.thenComparing({ it.item }, tieBreak).thenBy { it.index }
		} else {
			comparator.thenBy { it.index }
		}
		return scored.sortedWith(ordered).map { it.item }
	}

	private data class Ranked<T>(val item: T, val score: Int, val index: Int)
}