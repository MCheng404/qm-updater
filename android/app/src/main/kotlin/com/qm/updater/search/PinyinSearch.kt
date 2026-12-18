package com.qm.updater.search

import net.sourceforge.pinyin4j.PinyinHelper
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 中文应用名的拼音投影（pinyin4j）。
 *
 * 把「微信」投影为全拼 `weixin` 与首字母 `wx`，让本地搜索、更新列表搜索支持拼音输入；
 * 多音字最多保留两个读音并组合成少量变体（上限 [MAX_VARIANTS]），例如「重庆」同时匹配
 * `zhongqing` / `chongqing`。结果按名称缓存，逐键输入时不会重复查字典。
 */
internal object PinyinSearch {

	private const val MAX_VARIANTS = 8

	private val FORMAT = HanyuPinyinOutputFormat().apply {
		caseType = HanyuPinyinCaseType.LOWERCASE
		toneType = HanyuPinyinToneType.WITHOUT_TONE
		vCharType = HanyuPinyinVCharType.WITH_V
	}

	private val charCache = ConcurrentHashMap<Char, List<String>>()
	private val nameCache = ConcurrentHashMap<String, PinyinProjection>()

	data class PinyinProjection(
		/** 去声调的全拼变体（不含空格），如 weixin / chongqing。 */
		val fulls: List<String>,
		/** 每个汉字首字母组成的缩写，如 wx / cq。 */
		val initials: List<String>
	)

	/** 生成名称的拼音投影；名称不含汉字时返回 null。 */
	fun projection(normalizedName: String): PinyinProjection? {
		if (normalizedName.isEmpty() || !normalizedName.any(::isCjk)) return null
		nameCache[normalizedName]?.let { return it }
		val computed = buildProjection(normalizedName)
		// 简单限容，避免 App 列表频繁刷新时缓存无限增长
		if (nameCache.size >= 1024) nameCache.clear()
		nameCache[normalizedName] = computed
		return computed
	}

	private fun buildProjection(normalized: String): PinyinProjection {
		// 每个状态同时维护全拼和首字母缩写，从前往后逐字扩展
		var states = listOf("" to "")
		for (ch in normalized) {
			val readings: List<String> = when {
				isCjk(ch) -> pronunciations(ch)
				ch.isWhitespace() -> continue
				ch.isLetterOrDigit() -> listOf(ch.toString())
				else -> continue
			}
			val next = ArrayList<Pair<String, String>>(states.size * readings.size)
			for ((full, initials) in states) {
				for (reading in readings) {
					if (next.size >= MAX_VARIANTS) break
					next += (full + reading) to (initials + reading.first())
				}
			}
			states = next
			if (states.isEmpty()) break
		}
		val fulls = states.map { it.first }.filter { it.isNotEmpty() }.distinct()
		val initials = states.map { it.second }.filter { it.isNotEmpty() }.distinct()
		return PinyinProjection(fulls = fulls, initials = initials)
	}

	private fun pronunciations(ch: Char): List<String> = charCache.getOrPut(ch) {
		runCatching {
			PinyinHelper.toHanyuPinyinStringArray(ch, FORMAT)
				?.filter { it.isNotBlank() }
				?.distinct()
				?.take(2)
				.orEmpty()
		}.getOrDefault(emptyList()).ifEmpty { listOf(ch.toString()) }
	}

	private fun isCjk(ch: Char): Boolean =
		ch in '\u4e00'..'\u9fff' || ch in '\u3400'..'\u4dbf'
}