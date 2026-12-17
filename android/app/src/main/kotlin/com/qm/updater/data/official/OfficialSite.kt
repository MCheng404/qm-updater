package com.qm.updater.data.official

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.qm.updater.R
import java.net.URI

/** 官网页面解析适配器标识。 */
object OfficialAdapters {
	const val GENERIC = "generic"
	const val WEIXIN = "weixin"
	const val BILIBILI = "bilibili"
	const val QQ = "qq"
	const val NETEASE_MUSIC = "netease-music"
	const val QQ_MUSIC = "qq-music"
	const val TENCENT_VIDEO = "tencent-video"
	const val IQIYI = "iqiyi"
	const val BAIDU_MAP = "baidu-map"
	const val DOUYU = "douyu"
	const val WPS = "wps"
	const val XUNLEI = "xunlei"
}

/**
 * 一个可解析的官方网站。
 *
 * - [packageName] 非空时可在「更新」页与已安装应用按包名匹配；
 * - 为空时（例如用户只填了官网地址）包名、版本与签名都需要在 APK 下载后解析，
 *   条目会使用 [syntheticPackageFor] 生成 `official.` 前缀的占位包名。
 */
@Immutable
data class OfficialSite(
	val id: String,
	val displayName: String,
	val url: String,
	val packageName: String = "",
	val aliases: List<String> = emptyList(),
	val adapter: String = OfficialAdapters.GENERIC,
	val custom: Boolean = false,
	@StringRes val displayNameRes: Int = 0
) {
	val host: String get() = hostOf(url)

	/** 用于展示/搜索/去重的包名：未知时返回占位包名。 */
	val effectivePackageName: String
		get() = packageName.ifBlank { syntheticPackageFor(url) }
}

/** 内置主动适配的官网。 */
object OfficialSitePresets {
	val weixin = OfficialSite(
		id = "weixin",
		displayName = "微信",
		url = "https://weixin.qq.com/",
		packageName = "com.tencent.mm",
		aliases = listOf("微信", "wechat", "weixin", "com.tencent.mm", "weixin.qq.com"),
		adapter = OfficialAdapters.WEIXIN,
		displayNameRes = R.string.official_site_name_weixin
	)

	val bilibili = OfficialSite(
		id = "bilibili",
		displayName = "哔哩哔哩",
		url = "https://app.bilibili.com/",
		packageName = "tv.danmaku.bili",
		aliases = listOf("哔哩哔哩", "bilibili", "b站", "tv.danmaku.bili", "app.bilibili.com", "bilibili.com"),
		adapter = OfficialAdapters.BILIBILI,
		displayNameRes = R.string.official_site_name_bilibili
	)

	val qq = OfficialSite(
		id = "qq",
		displayName = "QQ",
		url = "https://im.qq.com/",
		packageName = "com.tencent.mobileqq",
		aliases = listOf("QQ", "qq", "手机QQ", "腾讯QQ", "im.qq.com", "com.tencent.mobileqq"),
		adapter = OfficialAdapters.QQ,
		displayNameRes = R.string.official_site_name_qq
	)

	val qqMusic = OfficialSite(
		id = "qq-music",
		displayName = "QQ音乐",
		url = "https://y.qq.com/download/",
		packageName = "com.tencent.qqmusic",
		aliases = listOf("QQ音乐", "qqmusic", "qq music", "y.qq.com", "com.tencent.qqmusic"),
		adapter = OfficialAdapters.QQ_MUSIC,
		displayNameRes = R.string.official_site_name_qq_music
	)

	val neteaseMusic = OfficialSite(
		id = "netease-music",
		displayName = "网易云音乐",
		url = "https://music.163.com/api/android/download/latest2",
		packageName = "com.netease.cloudmusic",
		aliases = listOf("网易云音乐", "网易云", "netease", "cloudmusic", "music.163.com", "com.netease.cloudmusic"),
		adapter = OfficialAdapters.NETEASE_MUSIC,
		displayNameRes = R.string.official_site_name_netease_music
	)

	val tencentVideo = OfficialSite(
		id = "tencent-video",
		displayName = "腾讯视频",
		url = "https://v.qq.com/download.html",
		packageName = "com.tencent.qqlive",
		aliases = listOf("腾讯视频", "Tencent Video", "qqlive", "v.qq.com", "com.tencent.qqlive"),
		adapter = OfficialAdapters.TENCENT_VIDEO,
		displayNameRes = R.string.official_site_name_tencent_video
	)

	val iqiyi = OfficialSite(
		id = "iqiyi",
		displayName = "爱奇艺",
		url = "https://www.iqiyi.com/appstore.html",
		packageName = "com.qiyi.video",
		aliases = listOf("爱奇艺", "奇艺", "iqiyi", "iqiyi.com", "com.qiyi.video"),
		adapter = OfficialAdapters.IQIYI,
		displayNameRes = R.string.official_site_name_iqiyi
	)

	val baiduMap = OfficialSite(
		id = "baidu-map",
		displayName = "百度地图",
		url = "https://map.baidu.com/zt/client/index/",
		packageName = "com.baidu.BaiduMap",
		aliases = listOf("百度地图", "baidumap", "baidu map", "map.baidu.com", "com.baidu.baidumap"),
		adapter = OfficialAdapters.BAIDU_MAP,
		displayNameRes = R.string.official_site_name_baidu_map
	)

	val alipay = OfficialSite(
		id = "alipay",
		displayName = "支付宝",
		url = "https://render.alipay.com/p/s/download",
		packageName = "com.eg.android.AlipayGphone",
		aliases = listOf("支付宝", "alipay", "alipay.com", "com.eg.android.alipaygphone"),
		adapter = OfficialAdapters.GENERIC,
		displayNameRes = R.string.official_site_name_alipay
	)

	val douyu = OfficialSite(
		id = "douyu",
		displayName = "斗鱼",
		url = "https://www.douyu.com/client",
		packageName = "air.tv.douyu.android",
		aliases = listOf("斗鱼", "斗鱼直播", "douyu", "douyu.com", "air.tv.douyu.android"),
		adapter = OfficialAdapters.DOUYU,
		displayNameRes = R.string.official_site_name_douyu
	)

	val wps = OfficialSite(
		id = "wps",
		displayName = "WPS Office",
		url = "https://www.wps.cn/product/wpsandroid",
		packageName = "cn.wps.moffice_eng",
		aliases = listOf("WPS", "WPS Office", "wps office", "金山办公", "wps.cn", "cn.wps.moffice_eng"),
		adapter = OfficialAdapters.WPS,
		displayNameRes = R.string.official_site_name_wps
	)

	val xunlei = OfficialSite(
		id = "xunlei",
		displayName = "迅雷",
		url = "https://mobile.xunlei.com/",
		packageName = "com.xunlei.downloadprovider",
		aliases = listOf("迅雷", "手机迅雷", "xunlei", "xunlei.com", "mobile.xunlei.com", "com.xunlei.downloadprovider"),
		adapter = OfficialAdapters.XUNLEI,
		displayNameRes = R.string.official_site_name_xunlei
	)

	val all: List<OfficialSite> = listOf(
		weixin, bilibili, qq, qqMusic, neteaseMusic, tencentVideo,
		iqiyi, baiduMap, alipay, douyu, wps, xunlei
	)
}

/** 规范官网地址：必须为 http/https 且带有合法域名；缺省补 https://，空路径补 `/`。 */
fun normalizeOfficialUrl(input: String): String? {
	val trimmed = input.trim()
	if (trimmed.isEmpty()) return null
	val raw = if (trimmed.contains("://")) trimmed else "https://$trimmed"
	val safe = raw.replace(" ", "%20")
	val uri = runCatching { URI(safe) }.getOrNull() ?: return null
	val scheme = uri.scheme?.lowercase() ?: return null
	if (scheme != "http" && scheme != "https") return null
	val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
	if (host.isBlank() || !host.contains('.')) return null
	val port = if (uri.port > 0) ":${uri.port}" else ""
	val path = uri.rawPath?.takeIf { it.isNotBlank() } ?: "/"
	val query = uri.rawQuery?.let { "?$it" } ?: ""
	return "$scheme://$host$port$path$query"
}

fun hostOf(url: String): String =
	runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("").removePrefix("www.")

/** 未知包名时的占位包名（始终以 `official.` 开头，便于 UI 与安装流程识别）。 */
fun syntheticPackageFor(url: String): String {
	val host = hostOf(url).ifBlank { "site" }
	return "official." + host.replace(Regex("[^a-z0-9.]"), ".")
}

fun isSyntheticOfficialPackage(packageName: String): Boolean = packageName.startsWith("official.")

/** 解析偏好项中保存的自定义官网（每行 `名称|包名|地址`）。 */
fun parseOfficialCustomSites(raw: String): List<OfficialSite> =
	raw.lineSequence().mapNotNull { line ->
		val trimmed = line.trim()
		if (trimmed.isEmpty()) return@mapNotNull null
		val parts = trimmed.split('|')
		if (parts.size < 3) return@mapNotNull null
		val url = normalizeOfficialUrl(parts.last()) ?: return@mapNotNull null
		val packageName = parts[1].trim()
		val name = parts[0].trim().ifBlank { hostOf(url).ifBlank { url } }
		OfficialSite(
			id = "custom-" + Integer.toHexString(url.hashCode()),
			displayName = name,
			url = url,
			packageName = packageName,
			aliases = listOf(name, packageName, hostOf(url), url).filter { it.isNotBlank() },
			adapter = OfficialAdapters.GENERIC,
			custom = true
		)
	}.distinctBy { it.url }.toList()

/** 编码一行自定义官网配置；名称/包名中的分隔符与换行会被清理。 */
fun encodeOfficialCustomSite(name: String, packageName: String, url: String): String {
	val normalized = normalizeOfficialUrl(url) ?: url.trim()
	val cleanName = name.replace('|', ' ').replace('\n', ' ').trim()
	val cleanPkg = packageName.replace('|', ' ').replace('\n', ' ').trim()
	return "$cleanName|$cleanPkg|$normalized"
}

private val urlLikeRegex = Regex(
	"^(?:https?://)?[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+(:\\d+)?([/?#].*)?$",
	RegexOption.IGNORE_CASE
)

private val commonDomainSuffixes = setOf(
	"com", "cn", "net", "org", "io", "app", "me", "cc", "tv", "co", "gov", "edu",
	"info", "biz", "xyz", "top", "site", "dev", "ai", "hk", "tw", "jp", "uk", "de", "ru", "mobi"
)

private val packageNamePrefixes = listOf("com.", "org.", "net.", "cn.", "io.", "tv.", "app.", "me.")

/**
 * 用户输入是否像一个网址/域名（而不是应用名关键词）。
 *
 * 注意区分 Android 包名（如 `com.tencent.mm` / `tv.danmaku.bili`）与域名：
 * 包名同样由点分隔，但以 `com.` 等开头且末尾通常不是常见域名后缀，这类输入不应当作官网地址去抓取。
 */
fun looksLikeOfficialUrl(text: String): Boolean {
	val t = text.trim()
	if (t.isEmpty() || t.contains(' ')) return false
	if (t.startsWith("http://", true) || t.startsWith("https://", true)) return true
	if (!urlLikeRegex.matches(t)) return false
	val hostPart = t.substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
	val lastSegment = hostPart.substringAfterLast('.')
	if (packageNamePrefixes.any { hostPart.startsWith(it) } && lastSegment !in commonDomainSuffixes) return false
	return true
}

/** 关键词是否能命中站点（名称/别名/包名/域名；支持前缀匹配，如「哔哩」→「哔哩哔哩」）。 */
fun OfficialSite.matchesQuery(query: String): Boolean {
	val q = query.trim().lowercase()
	if (q.isEmpty()) return false
	val terms = buildList {
		add(displayName)
		add(id)
		add(host)
		add(url)
		if (packageName.isNotBlank()) add(packageName)
		addAll(aliases)
	}.map { it.trim().lowercase() }.filter { it.isNotBlank() }
	return terms.any { term ->
		term == q || (q.length >= 2 && term.startsWith(q))
	}
}