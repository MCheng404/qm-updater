package com.qm.updater.search

import info.debatty.java.stringsimilarity.JaroWinkler
import java.net.URI
import java.net.URLDecoder
import java.text.Normalizer
import java.util.Locale

/**
 * 搜索输入的语义类型。
 *
 * 识别在解析阶段一次完成，后续本地过滤、远端源路由、官网匹配都复用同一个结果，
 * 避免各页面/仓库各自写一套 contains / URL 判断导致行为不一致。
 */
enum class SearchIntent {
	/** http(s) 链接、带路径的网址，或带常见顶级域的域名。 */
	URL,

	/** Android 包名（com.tencent.mm / tv.danmaku.bili / cn.wps.moffice_eng）。 */
	PACKAGE,

	/** 普通关键词：应用名、别名、版本号、来源名等。 */
	KEYWORD
}

/**
 * 归一化后的搜索词，以及基于它的相关度打分。
 *
 * 纯 JVM 实现（不依赖 Android / Compose），便于单元测试，也可被本地搜索、
 * 在线来源、官网识别和扩展来源共用。
 */
class SearchQuery private constructor(
	val raw: String,
	val normalized: String,
	val compact: String,
	val tokens: List<String>,
	val intent: SearchIntent,
	/** 应用商店链接中可直接识别的包名（如 Google Play / F-Droid / 小米商店详情页）。 */
	val storePackage: String? = null
) {
	val isBlank: Boolean get() = normalized.isEmpty()
	val packageLike: Boolean get() = intent == SearchIntent.PACKAGE
	val urlLike: Boolean get() = intent == SearchIntent.URL

	/**
	 * 计算候选应用与当前查询的相关度，0 表示不匹配。
	 *
	 * 档位设计（从高到低）：
	 * - 包名精确/前缀、名称精确/紧凑精确、关键词精确
	 * - 名称前缀、中文名称的拼音全拼/首字母（pinyin4j）、单词首字母缩写、包名分段、名称包含
	 * - 拼音包含、关键词/来源包含、多词元命中
	 * - Jaro-Winkler 拼写容错（java-string-similarity，处理字母顺序写错）与子序列模糊匹配
	 * - 多词元部分命中（只要命中至少一个词元就返回正值，保持本地搜索“宽进”）
	 */
	fun relevance(name: String, packageName: String, keywords: String = ""): Int {
		if (isBlank) return 0
		val nameLower = SearchText.normalize(name)
		val nameCompact = SearchText.compact(nameLower)
		val pkgLower = SearchText.normalize(packageName).replace(" ", "")
		val keywordsLower = SearchText.normalize(keywords)
		// 纯字母/数字查询才参与拼音投影匹配，中文查询不查拼音
		val latinCompact = compact.takeIf { q -> q.isNotEmpty() && q.all { it in 'a'..'z' || it in '0'..'9' } }
		val pinyin = latinCompact?.let { PinyinSearch.projection(nameLower) }

		if (pkgLower.isNotEmpty()) {
			if (pkgLower == normalized || pkgLower == compact) return 1200
		}
		if (nameLower == normalized) return 1100
		if (nameCompact.isNotEmpty() && nameCompact == compact) return 1090

		val keywordTerms = splitKeywords(keywordsLower)
		if (keywordTerms.any { it == normalized || it == compact }) return 1080

		if (pkgLower.isNotEmpty()) {
			if (pkgLower.startsWith(compact) || pkgLower.startsWith(normalized)) return 1000
			val segments = pkgLower.split('.')
			if (segments.any { it == normalized || it == compact }) return 970
			if (segments.any { it.startsWith(normalized) || it.startsWith(compact) }) return 940
		}

		if (nameLower.startsWith(normalized)) return 900
		if (nameCompact.isNotEmpty() && compact.isNotEmpty() && nameCompact.startsWith(compact)) return 895

		// 中文名称的拼音：全拼精确 > 首字母精确 > 全拼前缀 > 首字母前缀
		if (pinyin != null) {
			if (pinyin.fulls.any { it == latinCompact }) return 890
			if (pinyin.initials.any { it == latinCompact }) return 880
			if (pinyin.fulls.any { it.startsWith(latinCompact.orEmpty()) }) return 860
			if (pinyin.initials.any { it.startsWith(latinCompact.orEmpty()) }) return 840
		}

		val nameWords = splitNameWords(nameLower)
		val initials = nameWords.mapNotNull { it.firstOrNull() }.joinToString("")
		if (initials.length >= 2 && compact.length >= 2 &&
			compact.all { it.isLetter() } && initials.startsWith(compact)
		) {
			return 830
		}
		if (nameWords.any { it.startsWith(normalized) }) return 800
		if (nameLower.contains(normalized)) return 650
		if (nameCompact.isNotEmpty() && compact.length >= 2 && nameCompact.contains(compact)) return 640
		if (pinyin != null && pinyin.fulls.any { it.contains(latinCompact.orEmpty()) }) return 635
		if (keywordsLower.isNotEmpty() && keywordsLower.contains(normalized)) return 640
		if (keywordTerms.any { it.length >= 2 && it.startsWith(normalized) }) return 620

		val meaningfulTokens = tokens.filter { it.length >= 2 && it !in STOP_WORDS }
		if (meaningfulTokens.size > 1) {
			val haystack = "$nameLower $pkgLower $keywordsLower"
			val matched = meaningfulTokens.count { token ->
				haystack.contains(token) || tokenMatchesNameParts(token, nameWords, initials, tokens)
			}
			if (matched == meaningfulTokens.size) return 600
			if (matched > 0) return 300 + matched * 40
		}

		// 容错匹配：字母顺序写错（如 telegram -> telegarm）无法被子序列命中，
		// 交给 Jaro-Winkler 相似度兜底，分数落在 500..600，低于包含匹配。
		val typoScore = typoSimilarity(nameCompact, pinyin, latinCompact)
		if (typoScore > 0) return maxOf(typoScore, subsequenceScore(nameCompact, pinyin, keywordsLower, pkgLower))

		// 模糊子序列：拉丁词至少 3 个字符，CJK 至少 2 个字符，防止过短输入误召回。
		// 只拿查询去匹配候选字段，绝不能把查询本身放进候选列表（否则任意条目都会命中）。
		return subsequenceScore(nameCompact, pinyin, keywordsLower, pkgLower)
	}

	private fun subsequenceScore(
		nameCompact: String,
		pinyin: PinyinSearch.PinyinProjection?,
		keywordsLower: String,
		pkgLower: String
	): Int {
		val fuzzyNeedle = compact
		val fuzzyMin = if (normalized.any { it.isCjk() }) 2 else 3
		if (fuzzyNeedle.length < fuzzyMin) return 0
		if (isSubsequence(fuzzyNeedle, nameCompact)) return 420
		if (pinyin != null && pinyin.fulls.any { isSubsequence(fuzzyNeedle, it) }) return 400
		if (keywordsLower.isNotEmpty() && isSubsequence(fuzzyNeedle, keywordsLower.filterNot { it.isWhitespace() })) return 420
		if (pkgLower.isNotEmpty() && isSubsequence(fuzzyNeedle, pkgLower)) return 300
		return 0
	}

	/** 名称 / 拼音全拼的 Jaro-Winkler 拼写容错评分；不达到阈值返回 0。 */
	private fun typoSimilarity(
		nameCompact: String,
		pinyin: PinyinSearch.PinyinProjection?,
		latinCompact: String?
	): Int {
		if (compact.length < 4) return 0
		var best = 0.0
		if (nameCompact.length >= 4 &&
			kotlin.math.abs(compact.length - nameCompact.length) <= maxOf(2, compact.length / 2)
		) {
			best = maxOf(best, JARO_WINKLER.similarity(compact, nameCompact))
		}
		if (pinyin != null && latinCompact != null) {
			for (full in pinyin.fulls) {
				if (full.length < 4 ||
					kotlin.math.abs(latinCompact.length - full.length) > maxOf(2, latinCompact.length / 2)
				) {
					continue
				}
				best = maxOf(best, JARO_WINKLER.similarity(latinCompact, full))
			}
		}
		if (best < TYPO_THRESHOLD) return 0
		val normalizedScore = ((best - TYPO_THRESHOLD) / (1.0 - TYPO_THRESHOLD)).coerceIn(0.0, 1.0)
		return (500 + normalizedScore * 100).toInt()
	}

	/** 兼容旧调用：给 AppUpdate 打分。 */
	fun relevance(name: String, packageName: String, keywords: List<String>): Int =
		relevance(name, packageName, keywords.joinToString(" "))

	private fun tokenMatchesNameParts(
		token: String,
		nameWords: List<String>,
		initials: String,
		allTokens: List<String>
	): Boolean {
		if (nameWords.any { it.startsWith(token) || it == token }) return true
		// "vs code" 中的 vs 对应 Visual Studio 的首字母缩写前缀
		if (token.length >= 2 && initials.startsWith(token)) {
			val otherTokensMatched = allTokens.any { other ->
				other != token && nameWords.any { it.startsWith(other) || initials.startsWith(other) }
			}
			if (otherTokensMatched) return true
		}
		return false
	}

	private fun splitKeywords(text: String): List<String> {
		if (text.isEmpty()) return emptyList()
		return text.split(' ', '|', ',', ';', '/', '\n')
			.map { SearchText.normalize(it) }
			.filter { it.isNotEmpty() }
	}

	private fun splitNameWords(nameLower: String): List<String> {
		if (nameLower.isEmpty()) return emptyList()
		return nameLower.split(Regex("[\\s\\-_./:：·|,，+()（）\\[\\]【】]+"))
			.filter { it.isNotEmpty() }
	}

	private fun isSubsequence(needle: String, haystack: String): Boolean {
		if (needle.isEmpty()) return false
		var i = 0
		for (c in haystack) {
			if (c == needle[i]) {
				i++
				if (i == needle.length) return true
			}
		}
		return false
	}

	private fun Char.isCjk(): Boolean =
		this in '\u4e00'..'\u9fff' || this in '\u3400'..'\u4dbf'

	companion object {
		private val STOP_WORDS = setOf("the", "of", "for", "and", "or", "to", "in", "on", "a", "an")

		/** Jaro-Winkler 拼写容错阈值：低于 0.88 的相似度噪声过大，不召回。 */
		private const val TYPO_THRESHOLD = 0.88
		private val JARO_WINKLER = JaroWinkler()

		private val URL_BODY = Regex(
			"^(?:https?://)?[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+(?::\\d+)?(?:[/?#].*)?$",
			RegexOption.IGNORE_CASE
		)
		private val PACKAGE_NAME = Regex("^[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+$")
		private val TOKEN_SPLIT = Regex("[\\s.,，、/\\-_|:：;；()（）\\[\\]【】]+")

		/**
		 * 常见顶级域，用于区分裸域名与包名。
		 * 只有在“看起来像 host 且顶级域命中”时才判定为 URL，避免把
		 * `air.tv.douyu.android` 这类以 .android 结尾的包名误判成网址。
		 */
		private val DOMAIN_SUFFIXES = setOf(
			"com", "cn", "net", "org", "io", "tv", "me", "app", "dev", "ai", "co",
			"info", "biz", "xyz", "top", "site", "online", "shop", "store", "tech",
			"pro", "club", "cc", "hk", "tw", "jp", "kr", "uk", "de", "fr", "us",
			"ru", "in", "eu", "edu", "gov", "mil", "int", "mobi", "name", "asia",
			"link", "live", "fun", "icu", "vip", "work", "art", "design", "cloud",
			"games", "page", "wiki", "world", "zone", "today", "life", "news", "media",
			"pub", "run", "gg", "fm", "im", "so", "ly", "to", "la", "sh", "ac"
		)

		/** 这些前缀基本不可能是真实网站主域，却非常常见于 Android 包名。 */
		private val HARD_PACKAGE_PREFIXES = listOf("com.", "org.", "net.", "cn.", "io.", "me.")

		fun parse(rawQuery: String): SearchQuery {
			val trimmed = rawQuery.trim()
			val normalized = SearchText.normalize(trimmed)
			val compact = normalized.filterNot { it.isWhitespace() }
			val tokens = normalized.split(TOKEN_SPLIT)
				.map { it.trim() }
				.filter { it.isNotEmpty() }
				.distinct()
			val intent = detectIntent(trimmed)
			val storePackage = if (intent == SearchIntent.URL) extractStorePackage(trimmed) else null
			return SearchQuery(trimmed, normalized, compact, tokens, intent, storePackage)
		}

		private val STORE_HOSTS = setOf("play.google.com", "app.mi.com", "f-droid.org", "apkpure.com")
		private val PACKAGE_QUERY_KEYS = setOf("id", "package", "packagename", "pkg")

		/** 从常见应用商店详情页链接里提取包名；识别不出来时返回 null，仍按普通 URL 处理。 */
		private fun extractStorePackage(raw: String): String? {
			val candidate = if (raw.contains("://")) raw else "https://$raw"
			val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
			val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return null
			if (host !in STORE_HOSTS) return null
			if (host == "f-droid.org") {
				val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
				val index = segments.indexOf("packages")
				if (index >= 0 && index + 1 < segments.size) {
					val pkg = segments[index + 1]
					if (looksLikePackage(pkg)) return pkg.lowercase(Locale.ROOT)
				}
			}
			if (host == "apkpure.com") {
				val pkg = uri.path.orEmpty().split('/').lastOrNull { looksLikePackage(it) }
				if (pkg != null) return pkg.lowercase(Locale.ROOT)
			}
			val rawQuery = uri.rawQuery ?: return null
			for (pair in rawQuery.split('&')) {
				val key = pair.substringBefore('=').lowercase(Locale.ROOT)
				if (key !in PACKAGE_QUERY_KEYS) continue
				val value = runCatching {
					URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
				}.getOrNull().orEmpty().trim()
				if (looksLikePackage(value)) return value.lowercase(Locale.ROOT)
			}
			return null
		}

		fun looksLikeUrl(input: String): Boolean {
			val raw = input.trim()
			if (raw.isEmpty() || raw.any { it.isWhitespace() }) return false
			if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
				return raw.length > "https://".length
			}
			if (!URL_BODY.matches(raw)) return false
			val lower = raw.lowercase(Locale.ROOT)
			if (HARD_PACKAGE_PREFIXES.any { lower.startsWith(it) } && raw.none { it == '/' || it == '?' || it == '#' }) {
				return false
			}
			val host = raw.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
			val last = host.substringAfterLast('.', "").lowercase(Locale.ROOT)
			return last in DOMAIN_SUFFIXES
		}

		fun looksLikePackage(input: String): Boolean {
			val raw = input.trim()
			if (raw.isEmpty() || raw.any { it.isWhitespace() }) return false
			val lower = raw.lowercase(Locale.ROOT)
			if (!PACKAGE_NAME.matches(lower)) return false
			if (raw.contains("://") || raw.contains('/') || raw.contains('?')) return false
			// 域名优先级：非硬包名前缀且顶级域可识别时视为域名
			if (!HARD_PACKAGE_PREFIXES.any { lower.startsWith(it) }) {
				val last = lower.substringAfterLast('.')
				if (last in DOMAIN_SUFFIXES) return false
			}
			return true
		}

		private fun detectIntent(raw: String): SearchIntent = when {
			looksLikeUrl(raw) -> SearchIntent.URL
			looksLikePackage(raw) -> SearchIntent.PACKAGE
			else -> SearchIntent.KEYWORD
		}
	}
}

/** 文本归一化工具，供搜索、官网识别和各来源共用。 */
object SearchText {
	/** NFKC（全角→半角）+ 小写 + 空白折叠，并去除常见重音符号便于英文缩写匹配。 */
	fun normalize(input: String): String {
		if (input.isEmpty()) return ""
		val nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC)
		val folded = foldDiacritics(nfkc)
		return folded.lowercase(Locale.ROOT)
			.replace(Regex("\\s+"), " ")
			.trim()
	}

	fun compact(input: String): String = normalize(input).filterNot { it.isWhitespace() }

	private fun foldDiacritics(input: String): String {
		val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
		val sb = StringBuilder(decomposed.length)
		for (c in decomposed) {
			if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
		}
		return sb.toString()
	}
}