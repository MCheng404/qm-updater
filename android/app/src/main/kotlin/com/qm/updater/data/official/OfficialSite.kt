package com.qm.updater.data.official

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.qm.updater.R
import com.qm.updater.search.SearchQuery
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
	const val DOUYIN = "douyin"
	const val MEITUAN = "meituan"
	const val AMAP = "amap"
	const val COOLAPK = "coolapk"
	const val TONGYI = "tongyi"
	const val YUANBAO = "yuanbao"
	const val TIM = "tim"
	const val DEEPSEEK = "deepseek"
	const val TAOBAO = "taobao"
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

	val douyin = OfficialSite(
		id = "douyin",
		displayName = "抖音",
		url = "https://www.douyin.com/downloadpage",
		packageName = "com.ss.android.ugc.aweme",
		aliases = listOf("抖音", "抖音短视频", "douyin", "douyin.com", "ugapk.com", "com.ss.android.ugc.aweme"),
		adapter = OfficialAdapters.DOUYIN,
		displayNameRes = R.string.official_site_name_douyin
	)

	val meituan = OfficialSite(
		id = "meituan",
		displayName = "美团",
		url = "https://dd.meituan.com/mobile/download/v2/group/auto/waputm_seoapp",
		packageName = "com.sankuai.meituan",
		aliases = listOf("美团", "meituan", "meituan.com", "dd.meituan.com", "v.meituan.net", "com.sankuai.meituan"),
		adapter = OfficialAdapters.MEITUAN,
		displayNameRes = R.string.official_site_name_meituan
	)

	val amap = OfficialSite(
		id = "amap",
		displayName = "高德地图",
		url = "https://www.amap.com/",
		packageName = "com.autonavi.minimap",
		aliases = listOf("高德地图", "高德", "amap", "autonavi", "amap.com", "autonavi.com", "com.autonavi.minimap"),
		adapter = OfficialAdapters.AMAP,
		displayNameRes = R.string.official_site_name_amap
	)

	val ucBrowser = OfficialSite(
		id = "uc-browser",
		displayName = "UC浏览器",
		url = "https://download.uc.cn/download/ucbrowser?ch=uc@gw_dl",
		packageName = "com.UCMobile",
		aliases = listOf("UC浏览器", "UC", "UC Browser", "uc浏览器", "uc.cn", "download.uc.cn", "umcdn.uc.cn", "com.UCMobile"),
		adapter = OfficialAdapters.GENERIC,
		displayNameRes = R.string.official_site_name_uc
	)

	val quark = OfficialSite(
		id = "quark",
		displayName = "夸克",
		url = "https://download.quark.cn/download/quark?ch=kk@store_guanwang",
		packageName = "com.quark.browser",
		aliases = listOf("夸克", "夸克浏览器", "quark", "quark.cn", "download.quark.cn", "umcdn.uc.cn", "com.quark.browser"),
		adapter = OfficialAdapters.GENERIC,
		displayNameRes = R.string.official_site_name_quark
	)

	val neteaseMail = OfficialSite(
		id = "netease-mail",
		displayName = "网易邮箱大师",
		url = "https://u.163.com/androidds",
		packageName = "com.netease.mobimail",
		aliases = listOf("网易邮箱大师", "邮箱大师", "网易邮箱", "Mail Master", "mailmaster", "u.163.com", "res.126.net", "com.netease.mobimail"),
		adapter = OfficialAdapters.GENERIC,
		displayNameRes = R.string.official_site_name_netease_mail
	)

	val tim = OfficialSite(
		id = "tim",
		displayName = "TIM",
		url = "https://tim.qq.com/",
		packageName = "com.tencent.tim",
		aliases = listOf("TIM", "tim", "腾讯TIM", "tim.qq.com", "sqdd.myapp.com", "com.tencent.tim"),
		adapter = OfficialAdapters.TIM,
		displayNameRes = R.string.official_site_name_tim
	)

	val coolapk = OfficialSite(
		id = "coolapk",
		displayName = "酷安",
		url = "https://www.coolapk.com/",
		packageName = "com.coolapk.market",
		aliases = listOf("酷安", "酷安网", "coolapk", "coolapk.com", "dl.coolapk.com", "com.coolapk.market"),
		adapter = OfficialAdapters.COOLAPK,
		displayNameRes = R.string.official_site_name_coolapk
	)

	val tongyi = OfficialSite(
		id = "tongyi",
		displayName = "通义",
		url = "https://tongyi.aliyun.com/",
		packageName = "com.aliyun.tongyi",
		aliases = listOf("通义", "通义千问", "千问", "tongyi", "qianwen", "tongyi.aliyun.com", "api.tongyi.com", "com.aliyun.tongyi"),
		adapter = OfficialAdapters.TONGYI,
		displayNameRes = R.string.official_site_name_tongyi
	)

	val yuanbao = OfficialSite(
		id = "yuanbao",
		displayName = "腾讯元宝",
		url = "https://yuanbao.tencent.com/",
		packageName = "com.tencent.hunyuan.app.chat",
		aliases = listOf("腾讯元宝", "元宝", "yuanbao", "hunyuan", "yuanbao.tencent.com", "com.tencent.hunyuan.app.chat"),
		adapter = OfficialAdapters.YUANBAO,
		displayNameRes = R.string.official_site_name_yuanbao
	)

	val deepseek = OfficialSite(
		id = "deepseek",
		displayName = "DeepSeek",
		url = "https://www.deepseek.com/",
		packageName = "com.deepseek.chat",
		aliases = listOf("DeepSeek", "deepseek", "深度求索", "deepseek.com", "download.deepseek.com", "com.deepseek.chat"),
		adapter = OfficialAdapters.DEEPSEEK,
		displayNameRes = R.string.official_site_name_deepseek
	)

	val taobao = OfficialSite(
		id = "taobao",
		displayName = "淘宝",
		url = "https://www.taobao.com/",
		packageName = "com.taobao.taobao",
		aliases = listOf("淘宝", "手机淘宝", "淘宝网", "taobao", "taobao.com", "download.alicdn.com", "com.taobao.taobao"),
		adapter = OfficialAdapters.TAOBAO,
		displayNameRes = R.string.official_site_name_taobao
	)

	val all: List<OfficialSite> = listOf(
		weixin, bilibili, qq, qqMusic, neteaseMusic, tencentVideo,
		iqiyi, baiduMap, alipay, douyu, wps, xunlei,
		douyin, meituan, amap, ucBrowser, quark, neteaseMail, tim,
		coolapk, tongyi, yuanbao, deepseek, taobao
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

/** 用户输入是否像一个网址/域名（而不是应用名关键词或 Android 包名）。 */
fun looksLikeOfficialUrl(text: String): Boolean = SearchQuery.looksLikeUrl(text)

/** 关键词是否能命中站点（名称/别名/包名/域名，由 [OfficialSiteRecognizer] 统一打分）。 */
fun OfficialSite.matchesQuery(query: String): Boolean = OfficialSiteRecognizer.score(this, query) > 0