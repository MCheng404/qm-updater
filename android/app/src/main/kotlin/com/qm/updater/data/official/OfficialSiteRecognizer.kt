package com.qm.updater.data.official

import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.search.SearchText
import java.net.URI

/**
 * 官网识别中心：
 * - 关键词/别名/包名/域名的相关度打分（替代原来的单一 matchesQuery）
 * - 主机匹配（预设站点别名里的域名也参与）
 * - 官网页面解析适配器识别
 *
 * 所有方法均为纯函数，不触碰网络与 Android API，可单独做单元测试。
 */
object OfficialSiteRecognizer {

	const val MAX_KEYWORD_MATCHES = 3

	/** 关键词命中站点打分；0 表示不命中。 */
	fun score(site: OfficialSite, rawQuery: String): Int = score(site, SearchQuery.parse(rawQuery))

	fun score(site: OfficialSite, query: SearchQuery): Int {
		if (query.isBlank) return 0
		val q = query.normalized
		val compact = query.compact
		var best = 0

		fun consider(value: Int) {
			if (value > best) best = value
		}

		fun scoreTerm(
			rawTerm: String,
			exactWeight: Int,
			prefixWeight: Int,
			containsWeight: Int = 0
		) {
			val term = SearchText.normalize(rawTerm)
			if (term.isEmpty()) return
			val termCompact = term.filterNot { it.isWhitespace() }
			when {
				term == q || (termCompact.isNotEmpty() && termCompact == compact) ->
					consider(exactWeight)

				(q.length >= 2 && term.startsWith(q)) ||
					(compact.length >= 2 && termCompact.startsWith(compact)) ->
					consider(prefixWeight)

				containsWeight > 0 && canContainMatch(q) &&
					(term.contains(q) || (compact.length >= 2 && termCompact.contains(compact))) ->
					consider(containsWeight)
			}
		}

		// 1) 包名：精确 > 前缀 > 包含（查询足够长时才做包含，避免 "qq" 命中所有含 qq 的包）
		val pkg = SearchText.normalize(site.packageName).replace(" ", "")
		if (pkg.isNotEmpty()) {
			when {
				pkg == q || pkg == compact -> consider(1200)
				q.length >= 3 && pkg.startsWith(q) -> consider(920)
				q.length >= 4 && pkg.contains(q) -> consider(760)
			}
		}

		// 2) 域名 / URL：只做精确与前缀，不做包含（weixin.qq.com 不应在搜索 "qq" 时命中）
		if (site.host.isNotBlank()) scoreTerm(site.host, 1150, 880)
		if (site.url.isNotBlank()) scoreTerm(site.url, 1100, 850)
		if (query.intent == SearchIntent.URL) {
			val normalizedQuery = normalizeOfficialUrl(query.raw)
			if (normalizedQuery != null && normalizeOfficialUrl(site.url)?.trimEnd('/') == normalizedQuery.trimEnd('/')) {
				consider(1180)
			}
		}

		// 3) 展示名 / 别名 / 站点 id
		scoreTerm(site.displayName, 1100, 930, 700)
		for (alias in site.aliases) scoreTerm(alias, 1000, 860, 700)
		scoreTerm(site.id, 980, 830)

		return best
	}

	/** 按相关度返回关键词命中的预设/自定义站点（最多 [limit] 个，稳定排序）。 */
	fun matchKeywordSites(sites: List<OfficialSite>, rawQuery: String, limit: Int = MAX_KEYWORD_MATCHES): List<OfficialSite> {
		val query = SearchQuery.parse(rawQuery)
		if (query.isBlank) return emptyList()
		return sites.asSequence()
			.map { site -> site to score(site, query) }
			.filter { it.second > 0 }
			.sortedWith(
				compareByDescending<Pair<OfficialSite, Int>> { it.second }
					.thenBy { it.first.id }
			)
			.take(limit)
			.map { it.first }
			.toList()
	}

	/** 主机是否归属于该站点（站点自身 host 或别名里的域名）。 */
	fun hostMatches(site: OfficialSite, rawHost: String): Boolean {
		val host = SearchText.normalize(rawHost).removePrefix("www.")
		if (host.isEmpty()) return false
		if (site.host == host) return true
		return site.aliases.any { alias ->
			val a = alias.trim()
			if (a.isEmpty()) return@any false
			val candidate = when {
				a.contains("://") -> hostOf(a)
				a.contains('.') -> hostOf("https://$a")
				else -> ""
			}
			candidate.isNotEmpty() && candidate == host
		}
	}

	/** 根据主机识别官网解析适配器（域名匹配按标签边界，避免 notweixin.qq.com 误判）。 */
	fun detectAdapter(host: String): String {
		val h = SearchText.normalize(host).removePrefix("www.")
		fun isHost(domain: String): Boolean = h == domain || h.endsWith(".$domain")
		return when {
			isHost("yuanbao.tencent.com") -> OfficialAdapters.YUANBAO
			isHost("tim.qq.com") || isHost("sqdd.myapp.com") -> OfficialAdapters.TIM
			isHost("weixin.qq.com") || isHost("wechat.com") -> OfficialAdapters.WEIXIN
			isHost("bilibili.com") || isHost("hdslb.com") -> OfficialAdapters.BILIBILI
			isHost("y.qq.com") || isHost("qqmusic.com") -> OfficialAdapters.QQ_MUSIC
			isHost("v.qq.com") -> OfficialAdapters.TENCENT_VIDEO
			isHost("im.qq.com") || isHost("qq.com") || isHost("mobile.qq.com") -> OfficialAdapters.QQ
			isHost("music.163.com") -> OfficialAdapters.NETEASE_MUSIC
			isHost("iqiyi.com") -> OfficialAdapters.IQIYI
			isHost("map.baidu.com") || h == "downpack.baidu.com" || h == "downmapapp.baidu.com" -> OfficialAdapters.BAIDU_MAP
			isHost("douyu.com") -> OfficialAdapters.DOUYU
			isHost("wps.cn") || isHost("wpscdn.cn") -> OfficialAdapters.WPS
			isHost("xunlei.com") || isHost("sandai.net") -> OfficialAdapters.XUNLEI
			isHost("douyin.com") || isHost("ugapk.com") || isHost("ugapk.cn") -> OfficialAdapters.DOUYIN
			isHost("meituan.com") || isHost("meituan.net") -> OfficialAdapters.MEITUAN
			isHost("amap.com") || isHost("autonavi.com") || isHost("amap-cdn.com") -> OfficialAdapters.AMAP
			isHost("coolapk.com") || isHost("coolapkmarket.com") -> OfficialAdapters.COOLAPK
			isHost("tongyi.com") || h == "tongyi.aliyun.com" -> OfficialAdapters.TONGYI
			isHost("deepseek.com") -> OfficialAdapters.DEEPSEEK
			isHost("taobao.com") || h == "download.alicdn.com" -> OfficialAdapters.TAOBAO
			else -> OfficialAdapters.GENERIC
		}
	}

	/** 站点适配器：显式配置优先，否则按当前 host 动态识别。 */
	fun adapterFor(site: OfficialSite): String {
		if (site.adapter != OfficialAdapters.GENERIC) return site.adapter
		return detectAdapter(site.host)
	}

	fun isRootPath(url: String): Boolean =
		runCatching { URI(url).rawPath?.let { it.isBlank() || it == "/" } ?: true }.getOrDefault(true)

	private fun canContainMatch(normalizedQuery: String): Boolean =
		if (normalizedQuery.any { it.isCjk() }) normalizedQuery.length >= 2 else normalizedQuery.length >= 3

	private fun Char.isCjk(): Boolean =
		this in '\u4e00'..'\u9fff' || this in '\u3400'..'\u4dbf'
}