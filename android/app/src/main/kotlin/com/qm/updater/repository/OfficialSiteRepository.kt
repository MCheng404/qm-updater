package com.qm.updater.repository

import android.os.Build
import android.util.Log
import com.google.gson.JsonParser
import com.qm.updater.R
import com.qm.updater.data.official.OfficialAdapters
import com.qm.updater.data.official.OfficialSite
import com.qm.updater.data.official.OfficialSitePresets
import com.qm.updater.data.official.OfficialSiteRecognizer
import com.qm.updater.data.official.hostOf
import com.qm.updater.data.official.normalizeOfficialUrl
import com.qm.updater.data.official.parseOfficialCustomSites
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.OfficialSource
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.util.Stringer
import com.qm.updater.util.filterVersionTag
import io.github.g00fy2.versioncompare.Version
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okio.Buffer
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 官网解析出的一条可下载 APK。 */
data class OfficialDownload(
	val url: String,
	val referer: String,
	val fileName: String = "",
	val version: String = "",
	val versionCode: Long = 0L,
	val size: Long = 0L,
	val score: Int = 0
)

/**
 * 官网官方源。
 *
 * 设计要点：
 * 1. **主动适配**：内置常用软件官网适配——微信（weixin.qq.com SSR payload）、哔哩哔哩（app.bilibili.com
 *    latest 链接）、QQ（mobileConfig.json 配置，按 ABI 选 x64/x32）、网易云音乐（latest2 接口直链跳转）、
 *    QQ音乐（下载页 data-type=4 Android Phone 签名直链 + 版本文案）、腾讯视频（Wuji 下载配置接口）、
 *    爱奇艺（appstore 页面主客户端链接）、百度地图（官网客户端页 + 跳转路径版本）、斗鱼（客户端页主包）、
 *    WPS Office（官网页面脚本内的 moffice APK）、迅雷（手机官网 OfficialSite_MobileThunder1 直链）、
 *    抖音（官网短链 302）、美团（group/64|32 入口）、高德地图（JSONP 正式版配置）、酷安（首页动态下载入口）、
 *    通义（qrCodeConfig 接口）、腾讯元宝（官方 CDN 固定渠道）、TIM / DeepSeek / 淘宝（官方 CDN 直链）；
 *    UC 浏览器 / 夸克 / 网易邮箱大师等静态直链官网走通用解析（Jsoup + 正则扫描 `<a href>`、meta refresh、内联 script/JSON 中
 *    JSON 转义的 `\/` 直链，必要时跟随同域「下载/安卓」子页面）。
 * 2. **下载前信息缺失适配**：下载前拿不到包名/版本/签名时，返回 [AppUpdate.metadataPending] = true 的条目，
 *    包名用 `official.<host>` 占位，版本留空由 UI 显示「待下载识别」；下载完成后由安装流程用
 *    [com.qm.updater.util.ApkInspector] 解析真实元数据并回填 [OfficialResolvedStore]。
 * 3. **更新检测**：版本号可解析的官网（微信 / 通用文件名带版本）直接比较版本；只给 latest 链接的官网
 *    需要等首次下载解析并缓存元数据，之后通过 HEAD 的 Content-Length 指纹变化判断官网是否换了新包。
 */
class OfficialSiteRepository(
	private val client: OkHttpClient,
	private val prefs: Prefs,
	private val stringer: Stringer
) {

	companion object {
		private const val TAG = "OfficialSiteRepository"
		private const val MAX_HTML_BYTES = 4L * 1024 * 1024
		private const val RESOLVE_TIMEOUT_MS = 25_000L
		private const val CACHE_TTL_MS = 10 * 60_000L
		private const val MAX_SEARCH_SITES = 3
		private const val MAX_TEXT_BYTES = 3L * 1024 * 1024
		private const val QQ_MOBILE_CONFIG_URL =
			"https://qq-web.cdn-go.cn/im.qq.com_new/latest/rainbow/mobileConfig.json"
		private const val TENCENT_VIDEO_CONFIG_URL =
			"https://cache.wuji.qq.com/x/api/wuji_cache/object?appid=vqqcom&schemaid=downloadpage_config" +
				"&schemakey=5dbbd3491a7342ad9bd2ed9bc098484a&filter=isShow%3Dtrue"
		private const val NETEASE_MUSIC_API_URL = "https://music.163.com/api/android/download/latest2"
		private const val DOUYIN_ARM64_URL = "https://ugapk.com/mGFG"
		private const val DOUYIN_ARM32_URL = "https://s.toutiao.com/UsMYE/"
		private const val MEITUAN_ENTRY_URL = "https://dd.meituan.com/appupdate/download/simple/group/"
		private const val AMAP_RELEASE_URL =
			"https://mapdownload.autonavi.com/apps/apps/amap-official/amap-official/mobile_and.json"
		private const val COOLAPK_FALLBACK_URL =
			"https://dl.coolapk.com/down?pn=com.coolapk.market&id=NDU5OQ&h=46bb9d98&from=from-web"
		private const val TONGYI_CONFIG_URL = "https://api.tongyi.com/qianwen/qrCodeConfig"
		private const val YUANBAO_APK_URL =
			"https://cdn-hybrid-prod.hunyuan.tencent.com/Android/business/yuanbao-release-prod-signed-5040.apk"
		private const val TIM_APK_URL = "https://sqdd.myapp.com/myapp/qqteam/tim/down/tim.apk"
		private const val DEEPSEEK_APK_URL = "https://download.deepseek.com/apk/deepseek.apk"
		private const val TAOBAO_APK_URL = "https://download.alicdn.com/wireless/taobao4android/latest/702757.apk"
	}

	private data class CacheEntry(val download: OfficialDownload, val at: Long)

	private data class RawCandidate(
		val url: String,
		val referer: String,
		val fileName: String = "",
		val version: String = "",
		val versionCode: Long = 0L,
		val score: Int = 0
	)

	private data class PageFetch(
		val finalUrl: String,
		val contentType: String,
		val html: String?,
		val size: Long,
		val fileName: String,
		val directApk: Boolean
	)

	private data class Probe(
		val finalUrl: String,
		val size: Long,
		val fileName: String,
		val version: String
	)

	private val cache = ConcurrentHashMap<String, CacheEntry>()
	private val resolvedStore = OfficialResolvedStore(prefs)

	private val arm64Device: Boolean by lazy {
		Build.SUPPORTED_ABIS.any { it.contains("arm64", ignoreCase = true) }
	}

	// ------------------------------------------------------------------ 搜索

	fun search(text: String): Flow<Result<List<AppUpdate>>> = flow {
		if (!prefs.useOfficial.get()) {
			emit(Result.success(emptyList()))
			return@flow
		}
		val sites = matchSites(text)
		if (sites.isEmpty()) {
			emit(Result.success(emptyList()))
			return@flow
		}
		val pairs: List<Pair<OfficialSite, OfficialDownload>> = coroutineScope {
			sites.take(MAX_SEARCH_SITES).map { site ->
				async(Dispatchers.IO) {
					val download = runCatching {
						withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { resolve(site) }
					}.getOrNull()
					if (download == null) null else site to download
				}
			}.awaitAll().filterNotNull()
		}
		emit(Result.success(pairs.map { (site, download) -> toSearchUpdate(site, download) }))
	}.flowOn(Dispatchers.IO).catch {
		Log.e(TAG, "官网搜索失败，已跳过。", it)
		emit(Result.success(emptyList()))
	}

	private fun localizedSiteName(site: OfficialSite): String = when {
		site.displayNameRes != 0 -> stringer.get(site.displayNameRes)
		site.displayName.isNotBlank() -> site.displayName
		else -> stringer.get(R.string.official_site_default_name)
	}

	private fun toSearchUpdate(site: OfficialSite, download: OfficialDownload): AppUpdate {
		val pending = site.packageName.isBlank() || download.version.isBlank() || download.versionCode <= 0L
		return AppUpdate(
			name = localizedSiteName(site).ifBlank { site.host.ifBlank { stringer.get(R.string.official_site_default_name) } },
			packageName = site.effectivePackageName,
			version = download.version,
			oldVersion = "",
			versionCode = download.versionCode,
			oldVersionCode = 0L,
			source = OfficialSource,
			link = Link.Url(download.url, size = download.size, referer = download.referer),
			officialUrl = site.url,
			metadataPending = pending,
			searchKeywords = siteKeywords(site)
		)
	}

	private fun siteKeywords(site: OfficialSite): String = buildList {
		add(site.displayName)
		add(site.packageName)
		add(site.host)
		add(site.url)
		add(site.id)
		addAll(site.aliases)
	}.filter { it.isNotBlank() }.distinct().joinToString(" ")

	// ------------------------------------------------------------------ 更新扫描

	fun updates(apps: List<AppInstalled>): Flow<List<AppUpdate>> = flow {
		if (!prefs.useOfficial.get()) {
			emit(emptyList())
			return@flow
		}
		val byPackage = apps.associateBy { it.packageName }
		val sites = allSites().filter { it.packageName.isNotBlank() && byPackage.containsKey(it.packageName) }
		if (sites.isEmpty()) {
			emit(emptyList())
			return@flow
		}
		val found: List<AppUpdate> = coroutineScope {
			sites.mapNotNull { site ->
				val installed = byPackage[site.packageName] ?: return@mapNotNull null
				async(Dispatchers.IO) {
					val download = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { resolve(site) } ?: return@async null
					toUpdateCandidate(site, download, installed)
				}
			}.awaitAll().filterNotNull()
		}
		emit(found)
	}.flowOn(Dispatchers.IO).catch {
		Log.e(TAG, "官网更新检查失败，已跳过。", it)
		emit(emptyList())
	}

	private fun toUpdateCandidate(
		site: OfficialSite,
		download: OfficialDownload,
		installed: AppInstalled
	): AppUpdate? {
		val resolved = resolvedStore.get(site.url)?.takeIf { it.packageName == installed.packageName }
		val versionFromSite = download.version
		val codeFromSite = download.versionCode
		val versionless = versionFromSite.isBlank() && codeFromSite <= 0L

		if (versionless) {
			// 链接不含版本号（如 bilibili latest）：依赖下载后回填的缓存做比对
			if (resolved == null) return null
			val fingerprintChanged = resolved.apkSize > 0L && download.size > 0L && resolved.apkSize != download.size
			if (fingerprintChanged) {
				// 官网 CDN 上的包已变化：发一条待解析更新，下载后自动识别新版本
				return AppUpdate(
					name = installed.name.ifBlank { localizedSiteName(site) },
					packageName = installed.packageName,
					version = "",
					oldVersion = installed.version,
					versionCode = 0L,
					oldVersionCode = installed.versionCode,
					source = OfficialSource,
					iconUri = installed.iconUri,
					link = Link.Url(download.url, size = download.size, referer = download.referer),
					officialUrl = site.url,
					metadataPending = true
				)
			}
			if (!isNewerVersion(resolved.versionName, installed.version, resolved.versionCode, installed.versionCode)) {
				return null
			}
			return AppUpdate(
				name = installed.name.ifBlank { localizedSiteName(site) },
				packageName = installed.packageName,
				version = resolved.versionName.ifBlank { "?" },
				oldVersion = installed.version,
				versionCode = resolved.versionCode,
				oldVersionCode = installed.versionCode,
				source = OfficialSource,
				iconUri = installed.iconUri,
				link = Link.Url(download.url, size = download.size, referer = download.referer),
				officialUrl = site.url,
				metadataPending = resolved.versionName.isBlank() || resolved.versionCode <= 0L
			)
		}

		val versionName = versionFromSite.ifBlank { resolved?.versionName.orEmpty() }
		val versionCode = if (codeFromSite > 0L) codeFromSite else resolved?.versionCode ?: 0L
		if (versionName.isBlank() && versionCode <= 0L) return null
		if (!isNewerVersion(versionName, installed.version, versionCode, installed.versionCode)) return null
		return AppUpdate(
			name = installed.name.ifBlank { localizedSiteName(site) },
			packageName = installed.packageName,
			version = versionName,
			oldVersion = installed.version,
			versionCode = versionCode,
			oldVersionCode = installed.versionCode,
			source = OfficialSource,
			iconUri = installed.iconUri,
			link = Link.Url(download.url, size = download.size, referer = download.referer),
			officialUrl = site.url,
			metadataPending = versionName.isBlank() || versionCode <= 0L
		)
	}

	private fun isNewerVersion(newName: String, oldName: String, newCode: Long, oldCode: Long): Boolean {
		val cmp = compareVersionLoose(newName, oldName)
		if (cmp > 0) return true
		if (cmp < 0) return false
		if (newCode > 0L && oldCode > 0L) return newCode > oldCode
		return false
	}

	private fun compareVersionLoose(current: String, old: String): Int {
		if (current.isBlank() || old.isBlank() || old == "?") return 0
		return runCatching {
			Version(filterVersionTag(current)).compareTo(Version(filterVersionTag(old)))
		}.getOrDefault(0)
	}

	// ------------------------------------------------------------------ 站点匹配

	private fun allSites(): List<OfficialSite> =
		OfficialSitePresets.all + parseOfficialCustomSites(prefs.officialCustomSites.get())

	private fun matchSites(text: String): List<OfficialSite> {
		val raw = text.trim()
		if (raw.isEmpty()) return emptyList()
		val query = SearchQuery.parse(raw)
		val all = allSites()

		// 1) 明确是网址/域名：命中预设站点则复用其适配器，否则即时构造通用站点（支持自定义未知官网）
		if (query.intent == SearchIntent.URL) {
			val normalized = normalizeOfficialUrl(raw) ?: return emptyList()
			val host = hostOf(normalized)
			val sameHost = all.firstOrNull { OfficialSiteRecognizer.hostMatches(it, host) }
			val exact = all.firstOrNull { site ->
				OfficialSiteRecognizer.hostMatches(site, host) &&
					(normalizeOfficialUrl(site.url)?.trimEnd('/') == normalized.trimEnd('/') ||
						OfficialSiteRecognizer.isRootPath(normalized))
			}
			if (exact != null) return listOf(exact)
			// 同域但指定了具体页面（如 https://weixin.qq.com/download）：保留用户给的地址，复用已知站点的名称/包名/适配器
			val adhoc = OfficialSite(
				id = "adhoc-" + Integer.toHexString(normalized.hashCode()),
				displayName = sameHost?.takeIf { it.displayNameRes != 0 || it.displayName.isNotBlank() }
					?.let { localizedSiteName(it) } ?: host.ifBlank { raw },
				url = normalized,
				packageName = sameHost?.packageName.orEmpty(),
				aliases = sameHost?.aliases.orEmpty(),
				adapter = sameHost?.adapter?.takeIf { it != OfficialAdapters.GENERIC }
					?: OfficialSiteRecognizer.detectAdapter(host)
			)
			return listOf(adhoc)
		}

		// 2) 关键词/包名：按相关度命中名称、别名、包名、域名（支持前缀与 CJK 包含）
		return OfficialSiteRecognizer.matchKeywordSites(all, raw, MAX_SEARCH_SITES)
	}

	// ------------------------------------------------------------------ 页面解析

	private fun resolve(site: OfficialSite): OfficialDownload? {
		val normalizedUrl = normalizeOfficialUrl(site.url) ?: return null
		val cacheKey = normalizedUrl + "|" + arm64Device
		val cached = cache[cacheKey]
		val now = System.currentTimeMillis()
		if (cached != null && now - cached.at < CACHE_TTL_MS) return cached.download
		val download = resolveFresh(site.copy(url = normalizedUrl)) ?: return null
		cache[cacheKey] = CacheEntry(download, now)
		return download
	}

	private fun resolveFresh(site: OfficialSite): OfficialDownload? {
		val adapter = adapterFor(site)
		// 接口/配置驱动的主动适配：不依赖官网页面 HTML，直接请求官方配置/接口
		val apiPool = when (adapter) {
			OfficialAdapters.QQ -> resolveQqCandidates(site)
			OfficialAdapters.TENCENT_VIDEO -> resolveTencentVideoCandidates(site)
			OfficialAdapters.NETEASE_MUSIC -> resolveNeteaseMusicCandidates(site)
			OfficialAdapters.DOUYIN -> resolveDouyinCandidates(site)
			OfficialAdapters.MEITUAN -> resolveMeituanCandidates(site)
			OfficialAdapters.AMAP -> resolveAmapCandidates(site)
			OfficialAdapters.TIM -> resolveTimCandidates(site)
			OfficialAdapters.TONGYI -> resolveTongyiCandidates(site)
			OfficialAdapters.YUANBAO -> resolveYuanbaoCandidates(site)
			OfficialAdapters.DEEPSEEK -> resolveDeepSeekCandidates(site)
			OfficialAdapters.TAOBAO -> resolveTaobaoCandidates(site)
			else -> emptyList()
		}
		if (apiPool.isNotEmpty()) return materialize(site, apiPool)

		val page = loadPage(site.url) ?: run {
			Log.w(TAG, "官网页面加载失败：${site.url}")
			return null
		}
		if (page.directApk) {
			val name = page.fileName.ifBlank { fileNameFromUrl(page.finalUrl) }
			val candidate = RawCandidate(page.finalUrl, site.url, name, extractVersionFromName(name), 0L, 60)
			return materialize(site, listOf(candidate))
		}
		val html = page.html ?: return null
		var pool = when (adapter) {
			OfficialAdapters.WEIXIN -> resolveWeixinCandidates(html, page.finalUrl)
			OfficialAdapters.BILIBILI -> resolveBilibiliCandidates(html, page.finalUrl)
			OfficialAdapters.QQ_MUSIC -> resolveQqMusicCandidates(html, page.finalUrl)
			OfficialAdapters.IQIYI -> resolveIqiyiCandidates(html, page.finalUrl)
			OfficialAdapters.BAIDU_MAP -> resolveBaiduMapCandidates(html, page.finalUrl)
			OfficialAdapters.DOUYU -> resolveDouyuCandidates(html, page.finalUrl)
			OfficialAdapters.WPS -> resolveWpsCandidates(html, page.finalUrl)
			OfficialAdapters.XUNLEI -> resolveXunleiCandidates(html, page.finalUrl)
			OfficialAdapters.COOLAPK -> resolveCoolapkCandidates(html, page.finalUrl)
			else -> extractGenericCandidates(html, page.finalUrl)
		}
		if (pool.isEmpty() && adapter != OfficialAdapters.GENERIC) {
			pool = extractGenericCandidates(html, page.finalUrl)
		}

		if (pool.isEmpty()) {
			// 通用主动适配：跟随同域「下载 / 安卓 / APK」子页面（最多 3 个）
			for (sub in candidatePages(html, page.finalUrl).take(3)) {
				val subPage = loadPage(sub) ?: continue
				if (subPage.directApk) {
					val name = subPage.fileName.ifBlank { fileNameFromUrl(subPage.finalUrl) }
					pool = listOf(RawCandidate(subPage.finalUrl, page.finalUrl, name, extractVersionFromName(name), 0L, 70))
				} else {
					val subHtml = subPage.html ?: continue
					val subAdapter = adapterFor(site.copy(url = subPage.finalUrl))
					pool = when (subAdapter) {
						OfficialAdapters.WEIXIN -> resolveWeixinCandidates(subHtml, subPage.finalUrl)
						OfficialAdapters.BILIBILI -> resolveBilibiliCandidates(subHtml, subPage.finalUrl)
						else -> extractGenericCandidates(subHtml, subPage.finalUrl)
					}
					if (pool.isEmpty()) pool = extractGenericCandidates(subHtml, subPage.finalUrl)
				}
				if (pool.isNotEmpty()) break
			}
		}

		if (pool.isEmpty()) {
			Log.w(TAG, "官网页面未解析到 APK 直链：${site.url} (adapter=$adapter)")
			return null
		}
		return materialize(site, pool)
	}

	private fun adapterFor(site: OfficialSite): String = OfficialSiteRecognizer.adapterFor(site)

	/** 微信官网：从 Nuxt/SSR payload 或 DOM 中提取 `weixin<版本>android<versionCode>...apk` 链接。 */
	private fun resolveWeixinCandidates(html: String, pageUrl: String): List<RawCandidate> {
		val urls = extractAllApkUrls(html, pageUrl)
		return urls.mapNotNull { url ->
			val fileName = fileNameFromUrl(url)
			val match = Regex("(?i)weixin(\\d{3,6})android(\\d+)").find(fileName) ?: return@mapNotNull null
			val isArm64 = fileName.contains("arm64", ignoreCase = true)
			// 32 位设备不能装 arm64 包：直接过滤掉 arm64 候选
			if (isArm64 && !arm64Device) return@mapNotNull null
			val versionName = formatWeixinVersion(match.groupValues[1])
			val versionCode = match.groupValues[2].toLongOrNull() ?: 0L
			val abiScore = when {
				isArm64 && arm64Device -> 10
				fileName.contains("x86", ignoreCase = true) && !arm64Device -> -2
				else -> 4
			}
			val score = (versionCode.coerceAtMost(100_000L).toInt() * 10) + abiScore
			RawCandidate(url, pageUrl, fileName, versionName, versionCode, score)
		}.sortedByDescending { it.score }
	}

	private fun formatWeixinVersion(digits: String): String {
		val d = digits.trimStart('0').ifEmpty { "0" }
		return when {
			d.length <= 2 -> d
			d.length == 3 -> "${d[0]}.${d.substring(1)}"
			else -> "${d[0]}.${d[1]}.${d.substring(2)}"
		}
	}

	/** 哔哩哔哩官网：只给 latest 链接；按 ABI 选 android64（arm64 设备）或通用包，排除 TV/HD 变体。 */
	private fun resolveBilibiliCandidates(html: String, pageUrl: String): List<RawCandidate> {
		val urls = extractAllApkUrls(html, pageUrl)
		return urls.mapNotNull { url ->
			val fileName = fileNameFromUrl(url)
			if (!fileName.equals("iBiliPlayer-bili.apk", ignoreCase = true)) return@mapNotNull null
			val path = runCatching { URI(url).path?.lowercase().orEmpty() }.getOrDefault(url.lowercase())
			if (path.contains("/android_tv") || path.contains("/android_hd") || path.contains("car") ||
				path.contains("watch") || path.contains("pad")
			) return@mapNotNull null
			val is64 = path.contains("android64")
			if (is64 && !arm64Device) return@mapNotNull null
			val score = when {
				is64 && arm64Device -> 100
				path.endsWith("/latest/ibiliplayer-bili.apk") -> 80
				else -> 50
			}
			RawCandidate(url, pageUrl, fileName, score = score)
		}.sortedByDescending { it.score }
	}

	/** QQ 官网：请求 mobileConfig.json（主 CDN + 备用域名），arm64 选 x64Link，否则 x32Link。 */
	private fun resolveQqCandidates(site: OfficialSite): List<RawCandidate> {
		val body = fetchText(QQ_MOBILE_CONFIG_URL) ?: return emptyList()
		val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return emptyList()
		val android = runCatching { root.getAsJsonObject("android") }.getOrNull() ?: return emptyList()
		val jsonVersion = android.get("version")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
		val link = android.get(if (arm64Device) "x64Link" else "x32Link")
			?.takeIf { !it.isJsonNull }?.asString.orEmpty()
		if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) return emptyList()
		val fileName = fileNameFromUrl(link)
		val version = extractVersionFromName(fileName).ifBlank { jsonVersion }
		val code = Regex("(?i)_(\\d{8,})(?:_|\\.)").find(fileName)?.groupValues?.get(1)?.toLongOrNull()
			?: Regex("(?i)^(?:\\d+\\.){3}(\\d+)_").find(fileName)?.groupValues?.get(1)?.toLongOrNull()
			?: 0L
		return listOf(RawCandidate(link, site.url, fileName, version, code, 90))
	}

	/** 腾讯视频官网：Wuji 下载配置接口，取 app=Android 的 downloadLink / version。 */
	private fun resolveTencentVideoCandidates(site: OfficialSite): List<RawCandidate> {
		val body = fetchText(TENCENT_VIDEO_CONFIG_URL) ?: return emptyList()
		val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return emptyList()
		if (!root.has("data") || !root.get("data").isJsonArray) return emptyList()
		val data = root.getAsJsonArray("data")
		for (el in data) {
			val obj = runCatching { el.asJsonObject }.getOrNull() ?: continue
			val app = obj.get("app")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
			if (!app.equals("Android", ignoreCase = true)) continue
			val link = obj.get("downloadLink")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
			if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) continue
			val fileName = fileNameFromUrl(link)
			val version = obj.get("version")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
				.ifBlank { extractVersionFromName(fileName) }
			val code = Regex("(?i)_(\\d+)\\.apk(?:$|\\?)").find(fileName)?.groupValues?.get(1)?.toLongOrNull()
				?: Regex("(?i)V\\d+(?:\\.\\d+)*\\.(\\d+)_").find(fileName)?.groupValues?.get(1)?.toLongOrNull()
				?: 0L
			return listOf(RawCandidate(link, site.url, fileName, version, code, 95))
		}
		return emptyList()
	}

	/** 网易云音乐：latest2 接口直接 302 到 CDN APK，文件名含版本名与 versionCode。 */
	private fun resolveNeteaseMusicCandidates(site: OfficialSite): List<RawCandidate> {
		val page = fetchPage(NETEASE_MUSIC_API_URL) ?: return emptyList()
		if (!page.directApk) return emptyList()
		val fileName = page.fileName.ifBlank { fileNameFromUrl(page.finalUrl) }
		val match = Regex("(?i)official_(\\d+(?:\\.\\d+){2})[0-9.]*?_(\\d+)\\.apk").find(fileName)
		val version = match?.groupValues?.get(1).orEmpty().ifBlank { extractVersionFromName(fileName) }
		val code = match?.groupValues?.get(2)?.toLongOrNull() ?: 0L
		return listOf(RawCandidate(page.finalUrl, site.url, fileName, version, code, 95))
	}

	/** QQ 音乐：只取 Android Phone（data-type=4）的 QQMusic<build>.apk 签名跳转链接，版本取页面文案。 */
	private fun resolveQqMusicCandidates(html: String, pageUrl: String): List<RawCandidate> {
		val version = Regex("QQ音乐Android Phone 最新版[:：]\\s*([0-9.]+)\\s*版")
			.find(html)?.groupValues?.get(1).orEmpty()
		val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return emptyList()
		val out = LinkedHashMap<String, RawCandidate>()
		for (a in doc.select("a[href]")) {
			val href = a.attr("href")
			if (!href.contains("QQMusic", ignoreCase = true) || !href.contains(".apk", ignoreCase = true)) continue
			val decoded = runCatching { URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)
			val fileName = Regex("(?i)QQMusic\\d+\\.apk").find(decoded)?.value ?: continue
			val abs = resolveUrl(pageUrl, href.replace("&amp;", "&")) ?: continue
			val score = if (a.attr("data-type") == "4") 100 else 80
			if (!out.containsKey(abs)) out[abs] = RawCandidate(abs, pageUrl, fileName, version, 0L, score)
		}
		if (out.isEmpty()) {
			for (url in extractAllApkUrls(html, pageUrl)) {
				if (!url.contains("QQMusic", ignoreCase = true)) continue
				val decoded = runCatching { URLDecoder.decode(url, "UTF-8") }.getOrDefault(url)
				val fileName = Regex("(?i)QQMusic\\d+\\.apk").find(decoded)?.value ?: fileNameFromUrl(url)
				if (!out.containsKey(url)) out[url] = RawCandidate(url, pageUrl, fileName, version, 0L, 80)
			}
		}
		return out.values.sortedByDescending { it.score }
	}

	/** 爱奇艺：只取手机主客户端 universal_iqiyi.apk，排除极速版 / TV / 儿童 / 播播机等变体。 */
	private fun resolveIqiyiCandidates(html: String, pageUrl: String): List<RawCandidate> =
		extractAllApkUrls(html, pageUrl).mapNotNull { url ->
			val path = runCatching { URI(url).path?.lowercase().orEmpty() }.getOrDefault(url.lowercase())
			if (!path.endsWith("/universal_iqiyi.apk")) return@mapNotNull null
			RawCandidate(url, pageUrl, "universal_iqiyi.apk", "", 0L, 100)
		}

	/** 百度地图：取官网页面中的 baidumap_AndroidPhone 直链；版本号在 HEAD 跳转后的路径里再解析。 */
	private fun resolveBaiduMapCandidates(html: String, pageUrl: String): List<RawCandidate> =
		extractAllApkUrls(html, pageUrl).mapNotNull { url ->
			val fileName = fileNameFromUrl(url)
			val lower = fileName.lowercase()
			if (!lower.contains("baidumap") && !lower.contains("baidu_map")) return@mapNotNull null
			RawCandidate(url, pageUrl, fileName, "", 0L, 90)
		}

	/** 斗鱼：只取手机主包 app_douyu_<版本>_<versionCode>_market.apk，排除 HD / 其他工具包。 */
	private fun resolveDouyuCandidates(html: String, pageUrl: String): List<RawCandidate> {
		val pattern = Regex("(?i)app_douyu_(\\d+(?:\\.\\d+)+)_(\\d+)_market\\.apk")
		return extractAllApkUrls(html, pageUrl).mapNotNull { url ->
			val fileName = fileNameFromUrl(url)
			val match = pattern.find(fileName) ?: return@mapNotNull null
			RawCandidate(url, pageUrl, fileName, match.groupValues[1], match.groupValues[2].toLongOrNull() ?: 0L, 95)
		}.sortedByDescending { it.score }
	}

	/** WPS Office：页面 HTML 不含直链，扫描页面脚本（official.*.js 等）里的 moffice_*.apk。 */
	private fun resolveWpsCandidates(html: String, pageUrl: String): List<RawCandidate> {
		val scripts = Regex("(?i)<script[^>]+src=[\"']([^\"']+)[\"']").findAll(html).mapNotNull { m ->
			resolveUrl(pageUrl, m.groupValues[1])
		}.filter { url ->
			url.contains(".js", ignoreCase = true) &&
				!url.contains("googletagmanager", ignoreCase = true) &&
				!url.contains("google-analytics", ignoreCase = true) &&
				!url.contains("hm.baidu", ignoreCase = true)
		}.distinct().sortedByDescending { url ->
			if (url.contains("official", ignoreCase = true) || url.contains("product", ignoreCase = true)) 1 else 0
		}.take(4).toList()
		val out = LinkedHashMap<String, RawCandidate>()
		for (script in scripts) {
			val js = fetchText(script, referer = pageUrl, maxBytes = MAX_TEXT_BYTES) ?: continue
			val normalized = normalizeHtml(js)
			for (m in Regex("(?i)https?://[^\\s\"'<>\\\\]+\\.apk(?:\\?[^\\s\"'<>\\\\]*)?").findAll(normalized)) {
				val url = m.value.trimEnd('"', '\'', ',', ';', ')', ']', '}', '.')
				val fileName = fileNameFromUrl(url)
				val lower = fileName.lowercase()
				if (!lower.startsWith("moffice_") && !lower.contains("wps")) continue
				if (lower.contains("x86") || lower.contains("mips")) continue
				val version = extractVersionFromName(fileName)
				val is64 = fileName.contains("_64", ignoreCase = true) || fileName.contains("arm64", ignoreCase = true)
				val score = 90 + if (is64 == arm64Device) 10 else 0
				if (!out.containsKey(url)) out[url] = RawCandidate(url, pageUrl, fileName, version, 0L, score)
			}
			if (out.isNotEmpty()) break
		}
		return out.values.sortedByDescending { it.score }
	}

	/** 迅雷：手机官网页面中的 OfficialSite_MobileThunder1.apk（并升级为 https 直链）。 */
	private fun resolveXunleiCandidates(html: String, pageUrl: String): List<RawCandidate> =
		extractAllApkUrls(html, pageUrl).mapNotNull { raw ->
			val fileName = fileNameFromUrl(raw)
			val score = when {
				fileName.equals("OfficialSite_MobileThunder1.apk", ignoreCase = true) -> 100
				fileName.equals("OfficialSite_MobileThunder2.apk", ignoreCase = true) -> 90
				else -> return@mapNotNull null
			}
			val url = if (raw.startsWith("http://", true) && hostOf(raw).endsWith("sandai.net")) {
				"https://" + raw.removePrefix("http://")
			} else {
				raw
			}
			RawCandidate(url, pageUrl, fileName, "", 0L, score)
		}.sortedByDescending { it.score }

	/** 抖音官网：下载页脚本给出 arm64 / arm32 两条短链，短链会 302 到当前最新版本 APK。 */
	private fun resolveDouyinCandidates(site: OfficialSite): List<RawCandidate> {
		val link = if (arm64Device) DOUYIN_ARM64_URL else DOUYIN_ARM32_URL
		return listOf(RawCandidate(link, site.url, "", "", 0L, 95))
	}

	/** 美团官网：下载入口按 ABI 走 group/64 或 group/32，最终 302 到 v.meituan.net 的当前版本包。 */
	private fun resolveMeituanCandidates(site: OfficialSite): List<RawCandidate> {
		val group = if (arm64Device) "64" else "32"
		val link = "$MEITUAN_ENTRY_URL$group?channel=waputm_seoapp&subchannel="
		return listOf(RawCandidate(link, site.url, "meituan.apk", "", 0L, 95))
	}

	/** 高德地图官网：JSONP 配置里的 release 字段（正式版，忽略 patch 尝鲜版），按 ABI 选 url / url32。 */
	private fun resolveAmapCandidates(site: OfficialSite): List<RawCandidate> {
		val body = fetchText(AMAP_RELEASE_URL, site.url) ?: return emptyList()
		val json = body.trim()
			.removePrefix("getData(")
			.let { if (it.endsWith(")")) it.dropLast(1) else it }
		val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return emptyList()
		val android = runCatching { root.getAsJsonObject("Android") }.getOrNull() ?: return emptyList()
		val release = runCatching { android.getAsJsonObject("release") }.getOrNull() ?: return emptyList()
		fun field(name: String): String =
			release.get(name)?.takeIf { !it.isJsonNull }?.asString.orEmpty()
		val primary = field(if (arm64Device) "url" else "url32")
		val fallback = field(if (arm64Device) "url32" else "url")
		val link = upgradeToHttps(primary.ifBlank { fallback })
		if (!link.startsWith("https://", true)) return emptyList()
		val fileName = fileNameFromUrl(link)
		val version = Regex("(?i)Amap_V(\\d+(?:\\.\\d+){2,3})_")
			.find(fileName)?.groupValues?.get(1).orEmpty().ifBlank { field("version") }
		return listOf(RawCandidate(link, site.url, fileName, version, 0L, 98))
	}

	/** 酷安官网：首页 a.web-download-android 指向动态下载入口，会 302 到带版本号和 versionCode 的 CDN 文件名。 */
	private fun resolveCoolapkCandidates(html: String, pageUrl: String): List<RawCandidate> {
		val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull()
		val fromDom = doc?.selectFirst("a.web-download-android[href]")?.attr("href")?.trim().orEmpty()
			.ifBlank { doc?.selectFirst("a[href*=dl.coolapk.com]")?.attr("href")?.trim().orEmpty() }
		val fromRegex = Regex("https?://dl\\.coolapk\\.com/down\\?[^\"'\\s<>]+")
			.find(html)?.value.orEmpty()
		val href = fromDom.ifBlank { fromRegex }.ifBlank { COOLAPK_FALLBACK_URL }
		val abs = resolveUrl(pageUrl, href) ?: return emptyList()
		return listOf(RawCandidate(abs, pageUrl, "", "", 0L, 100))
	}

	/** 通义官网：POST qrCodeConfig 接口取 data.android.downloadUrl（阿里云 CDN 直链，升级为 https）。 */
	private fun resolveTongyiCandidates(site: OfficialSite): List<RawCandidate> {
		val body = fetchTextPost(TONGYI_CONFIG_URL, site.url) ?: return emptyList()
		val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return emptyList()
		val data = runCatching { root.getAsJsonObject("data") }.getOrNull() ?: return emptyList()
		val android = runCatching { data.getAsJsonObject("android") }.getOrNull() ?: return emptyList()
		val link = upgradeToHttps(android.get("downloadUrl")?.takeIf { !it.isJsonNull }?.asString.orEmpty())
		if (!link.startsWith("https://", true)) return emptyList()
		val fileName = fileNameFromUrl(link)
		return listOf(RawCandidate(link, site.url, fileName, "", 0L, 95))
	}

	/** 腾讯元宝：官网下载页默认 Android 渠道 5040，CDN 路径固定、内容随发布更新。 */
	private fun resolveYuanbaoCandidates(site: OfficialSite): List<RawCandidate> =
		listOf(RawCandidate(YUANBAO_APK_URL, site.url, "yuanbao.apk", "", 0L, 95))

	/** TIM 官网：腾讯应用分发 CDN 上的官方直链（im.qq.com/tim 实际复用 QQ 页面，不能拿 QQ 配置代替）。 */
	private fun resolveTimCandidates(site: OfficialSite): List<RawCandidate> =
		listOf(RawCandidate(TIM_APK_URL, site.url, "tim.apk", "", 0L, 95))

	/** DeepSeek 官网：download.deepseek.com/apk/deepseek.apk 为官方直链。 */
	private fun resolveDeepSeekCandidates(site: OfficialSite): List<RawCandidate> =
		listOf(RawCandidate(DEEPSEEK_APK_URL, site.url, "deepseek.apk", "", 0L, 95))

	/** 淘宝官网：阿里 CDN 的 taobao4android/latest 稳定直链（文件名是渠道编号，版本由下载后 APK 元数据识别）。 */
	private fun resolveTaobaoCandidates(site: OfficialSite): List<RawCandidate> =
		listOf(RawCandidate(TAOBAO_APK_URL, site.url, "702757.apk", "", 0L, 95))

	private fun upgradeToHttps(url: String): String =
		if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url

	private fun extractGenericCandidates(html: String, pageUrl: String): List<RawCandidate> =
		extractAllApkUrls(html, pageUrl).mapNotNull { url ->
			val fileName = fileNameFromUrl(url)
			val version = extractVersionFromName(fileName)
			RawCandidate(url, pageUrl, fileName, version, 0L, scoreFor(fileName, version))
		}.sortedByDescending { it.score }

	private fun scoreFor(fileName: String, version: String): Int {
		var score = 0
		if (version.isNotBlank()) score += 20
		val lower = fileName.lowercase()
		if (lower.contains("arm64") || lower.contains("aarch64")) {
			score += if (arm64Device) 10 else -8
		}
		if (lower.contains("x86") && !arm64Device) score -= 2
		if (listOf("tv", "pad", "hd", "watch", "car", "iot").any { lower.contains(it) }) score -= 25
		return score
	}

	private fun extractAllApkUrls(html: String, baseUrl: String): List<String> {
		val normalized = normalizeHtml(html)
		val results = LinkedHashSet<String>()
		// 1) 绝对地址（含 JSON 转义还原后的 SSR payload、JS 字符串）
		Regex("(?i)https?://[^\\s\"'<>\\\\]+\\.apk(?:\\?[^\\s\"'<>\\\\]*)?")
			.findAll(normalized)
			.forEach { addCleanUrl(results, it.value, baseUrl) }
		// 2) 引号内的相对/协议相对路径
		Regex("[\"']([^\"'\\s<>]+?\\.apk(?:\\?[^\"'\\s<>]*)?)[\"']", RegexOption.IGNORE_CASE)
			.findAll(normalized)
			.forEach { match ->
				val resolved = resolveUrl(baseUrl, match.groupValues[1])
				if (resolved != null) addCleanUrl(results, resolved, baseUrl)
			}
		// 3) DOM 锚点
		runCatching { Jsoup.parse(html, baseUrl) }.getOrNull()?.let { doc ->
			doc.select("a[href], area[href], source[src]").forEach { el ->
				val raw = el.attr("href").ifBlank { el.attr("src") }
				if (raw.contains(".apk", ignoreCase = true)) {
					val resolved = resolveUrl(baseUrl, raw) ?: el.absUrl("href").takeIf { it.isNotBlank() }
					if (resolved != null) addCleanUrl(results, resolved, baseUrl)
				}
			}
		}
		return results.filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
	}

	private fun normalizeHtml(html: String): String = html
		.replace("\\/", "/")
		.replace("\\u002F", "/")
		.replace("\\u002f", "/")
		.replace("\\u0026", "&")
		.replace("&amp;", "&")

	private fun addCleanUrl(out: MutableSet<String>, raw: String, baseUrl: String) {
		var cleaned = raw.trim().trimEnd('"', '\'', ',', ';', ')', ']', '}', '.')
		cleaned = cleaned.replace("&amp;", "&")
		if (cleaned.isBlank()) return
		val resolved = if (cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true)) {
			cleaned
		} else {
			resolveUrl(baseUrl, cleaned) ?: return
		}
		if (resolved.substringBefore('?').endsWith(".apk", ignoreCase = true) ||
			resolved.contains(".apk?", ignoreCase = true)
		) {
			out.add(resolved)
		}
	}

	private fun resolveUrl(baseUrl: String, ref: String): String? {
		var cleaned = ref.trim().replace("&amp;", "&")
		if (cleaned.isBlank()) return null
		if (cleaned.startsWith("//")) cleaned = "https:$cleaned"
		val base = baseUrl.toHttpUrlOrNull() ?: return cleaned.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
		return runCatching { base.resolve(cleaned)?.toString() }.getOrNull()
	}

	private fun candidatePages(html: String, pageUrl: String): List<String> {
		val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return emptyList()
		val baseHost = hostOf(pageUrl)
		val keywords = listOf("download", "android", "apk", "安卓", "下载", "手机版")
		val excluded = listOf("ios", "iphone", "ipad", "mac", "windows", "win32", "linux", "exe", "dmg", "msi", "xapk", "windowsphone")
		val out = LinkedHashSet<String>()
		for (a in doc.select("a[href]")) {
			val rawHref = a.attr("href").trim()
			if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) continue
			if (rawHref.substringBefore('?').endsWith(".apk", ignoreCase = true)) continue
			val abs = resolveUrl(pageUrl, rawHref) ?: continue
			if (hostOf(abs) != baseHost) continue
			if (abs == pageUrl || out.contains(abs)) continue
			val text = (a.text() + " " + a.attr("title") + " " + rawHref).lowercase()
			if (excluded.any { text.contains(it) }) continue
			if (keywords.any { text.contains(it) }) {
				out.add(abs)
				if (out.size >= 4) break
			}
		}
		return out.toList()
	}

	// ------------------------------------------------------------------ 网络抓取与探测

	private fun requestBuilder(url: String, referer: String = ""): Request.Builder {
		// 官网页面/直链必须拿最新结果，跳过 OkHttp 磁盘缓存，避免更新扫描读到旧页面
		val builder = Request.Builder().url(url).cacheControl(CacheControl.FORCE_NETWORK)
		if (referer.isNotBlank()) builder.header("Referer", referer)
		return builder
	}

	private fun fetchPage(url: String): PageFetch? {
		val cleanUrl = url.substringBefore('#')
		if (cleanUrl.substringBefore('?').endsWith(".apk", ignoreCase = true)) {
			return PageFetch(cleanUrl, "", null, 0L, fileNameFromUrl(cleanUrl), true)
		}
		val request = requestBuilder(cleanUrl)
			.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
			.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
			.build()
		val call = client.newCall(request)
		call.timeout().timeout(15, TimeUnit.SECONDS)
		call.execute().use { response ->
			if (!response.isSuccessful) return null
			val finalUrl = response.request.url.toString()
			val contentType = response.header("Content-Type").orEmpty().lowercase()
			val dispositionName = parseContentDisposition(response.header("Content-Disposition"))
			val direct = finalUrl.substringBefore('?').endsWith(".apk", ignoreCase = true) ||
				contentType.contains("android.package-archive") ||
				dispositionName.substringBefore('?').endsWith(".apk", ignoreCase = true)
			val contentLength = response.header("Content-Length")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
			if (direct) {
				return PageFetch(finalUrl, contentType, null, contentLength, dispositionName, true)
			}
			val body = response.body ?: return null
			// 不能直接 body.string()（分块/未知长度响应会把整个包读进内存，可能 OOM），
			// 也不能用 source().readUtf8(limit)（字节数不足时抛 EOFException）。
			val (html, _) = body.readTextCapped(MAX_HTML_BYTES)
			return PageFetch(finalUrl, contentType, html, 0L, dispositionName, false)
		}
	}

	/** 请求 JSON/JS 等文本资源（官网配置接口、WPS 页面脚本等），限制最大读取字节数。 */
	private fun fetchText(
		url: String,
		referer: String = "",
		maxBytes: Long = MAX_TEXT_BYTES
	): String? {
		val request = requestBuilder(url, referer)
			.header("Accept", "text/html,application/json,application/javascript,*/*;q=0.8")
			.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
			.build()
		val call = client.newCall(request)
		call.timeout().timeout(12, TimeUnit.SECONDS)
		call.execute().use { response ->
			if (!response.isSuccessful) return null
			val body = response.body ?: return null
			val length = body.contentLength()
			if (length > maxBytes) return null
			val (text, oversize) = body.readTextCapped(maxBytes)
			if (oversize) return null
			return text
		}
	}

	/** 以空 JSON 体发起 POST 请求并读取文本（通义下载配置接口等）。 */
	private fun fetchTextPost(
		url: String,
		referer: String = "",
		body: String = "{}",
		maxBytes: Long = MAX_TEXT_BYTES
	): String? {
		val builder = Request.Builder()
			.url(url)
			.cacheControl(CacheControl.FORCE_NETWORK)
			.post(body.toRequestBody("application/json".toMediaType()))
			.header("Accept", "application/json,*/*;q=0.8")
			.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
		if (referer.isNotBlank()) builder.header("Referer", referer)
		val call = client.newCall(builder.build())
		call.timeout().timeout(12, TimeUnit.SECONDS)
		call.execute().use { response ->
			if (!response.isSuccessful) return null
			val responseBody = response.body ?: return null
			val length = responseBody.contentLength()
			if (length > maxBytes) return null
			val (text, oversize) = responseBody.readTextCapped(maxBytes)
			if (oversize) return null
			return text
		}
	}

	/**
	 * 最多读取 [maxBytes] 字节并按响应字符集解码，返回「文本（超长时截断到上限）」与「是否超出上限」。
	 *
	 * 适用于 Content-Length 缺失的响应（分块传输，或 OkHttp 透明解压 gzip 后移除了该头）：
	 * `source().readUtf8(limit)` 会要求恰好读满 limit 字节，短于上限的响应直接抛 EOFException，
	 * 导致 QQ / 腾讯视频 / WPS 等依赖接口或脚本抓取的官网源整源异常。
	 */
	private fun ResponseBody.readTextCapped(maxBytes: Long): Pair<String, Boolean> {
		val source = source()
		val buffer = Buffer()
		val cap = maxBytes + 1
		while (buffer.size < cap) {
			val read = source.read(buffer, cap - buffer.size)
			if (read == -1L) break
		}
		val oversize = buffer.size > maxBytes
		val charset = contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
		val text = buffer.readString(minOf(buffer.size, maxBytes), charset)
		return text to oversize
	}

	private fun loadPage(url: String, depth: Int = 0): PageFetch? {
		val page = fetchPage(url) ?: return null
		if (page.directApk || page.html == null || depth >= 2) return page
		// 只有「小页面且完全没有 .apk 痕迹」才尝试客户端跳转，避免误抓 SPA/SSR 页面里的无关 location 赋值
		if (page.html.length > 30_000 || page.html.contains(".apk", ignoreCase = true)) return page
		val redirect = findClientRedirect(page.html, page.finalUrl)
		if (redirect != null && redirect != page.finalUrl) {
			loadPage(redirect, depth + 1)?.let { return it }
		}
		return page
	}

	private fun findClientRedirect(html: String, pageUrl: String): String? {
		val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull()
		val meta = doc?.select("meta[http-equiv=refresh]")?.firstOrNull()?.attr("content")
		if (!meta.isNullOrBlank()) {
			Regex("(?i)url\\s*=\\s*['\"]?([^'\">;\\s]+)").find(meta)?.groupValues?.get(1)?.let { target ->
				resolveUrl(pageUrl, target)?.let { if (it != pageUrl) return it }
			}
		}
		val patterns = listOf(
			Regex("(?i)location\\.replace\\(\\s*[\"']([^\"']+)[\"']\\s*\\)"),
			Regex("(?i)location(?:\\.href)?\\s*=\\s*[\"']([^\"']+)[\"']")
		)
		for (pattern in patterns) {
			val target = pattern.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: continue
			if (target.contains("javascript:", ignoreCase = true)) continue
			val resolved = resolveUrl(pageUrl, target) ?: continue
			if (resolved != pageUrl) return resolved
		}
		return null
	}

	private fun materialize(site: OfficialSite, candidates: List<RawCandidate>): OfficialDownload? {
		val sorted = candidates.distinctBy { it.url }.sortedByDescending { it.score }
		for (raw in sorted.take(6)) {
			val referer = raw.referer.ifBlank { site.url }
			val probe = runCatching { probeApk(raw.url, referer) }.getOrNull() ?: continue
			var fileName = raw.fileName.ifBlank { probe.fileName.ifBlank { fileNameFromUrl(probe.finalUrl) } }
			val adapter = adapterFor(site)
			var versionCode = raw.versionCode
			when (adapter) {
				OfficialAdapters.MEITUAN -> {
					val apkSegment = runCatching { URI(probe.finalUrl).path.orEmpty() }.getOrDefault("")
						.split('/').firstOrNull { it.endsWith(".apk", ignoreCase = true) }
					if (!apkSegment.isNullOrBlank()) fileName = apkSegment
					val code = Regex("(?i)/group-(\\d+)__").find(probe.finalUrl)?.groupValues?.get(1)?.toLongOrNull()
						?: Regex("(?i)^group-(\\d+)__").find(apkSegment.orEmpty())?.groupValues?.get(1)?.toLongOrNull()
						?: 0L
					if (code > 0L) versionCode = code
				}
				OfficialAdapters.DOUYIN -> {
					if (versionCode <= 0L) {
						versionCode = Regex("(?i)_v\\d+_(\\d+)_").find(fileName)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
					}
				}
				OfficialAdapters.COOLAPK -> {
					val match = Regex("(?i)CoolApk-(\\d+(?:\\.\\d+)+)-(\\d+)-").find(fileName)
					if (match != null) {
						versionCode = match.groupValues[2].toLongOrNull() ?: versionCode
					}
				}
			}
			var version = raw.version.ifBlank { probe.version.ifBlank { extractVersionFromName(fileName) } }
			if (version.isBlank() && adapter == OfficialAdapters.MEITUAN) {
				version = formatMeituanVersion(versionCode)
			}
			if (version.isBlank() && adapter == OfficialAdapters.BAIDU_MAP) {
				version = Regex("(?i)/AndroidPhone/([0-9.]+)/").find(probe.finalUrl)?.groupValues?.get(1).orEmpty()
			}
			// 签名跳转/短链类入口（QQ 音乐 / 百度地图 / 爱奇艺 / 抖音 / 美团 / 酷安）优先保留原始入口，
			// 下载时由服务端重新签发或跳转到最新包，避免探测阶段拿到的带签名参数地址稍后过期。
			val downloadUrl = when (adapter) {
				OfficialAdapters.QQ_MUSIC, OfficialAdapters.BAIDU_MAP, OfficialAdapters.IQIYI,
				OfficialAdapters.DOUYIN, OfficialAdapters.MEITUAN, OfficialAdapters.COOLAPK -> raw.url
				else -> probe.finalUrl
			}
			return OfficialDownload(
				url = downloadUrl,
				referer = referer,
				fileName = fileName,
				version = version,
				versionCode = versionCode,
				size = probe.size,
				score = raw.score
			)
		}
		// 反盗链 CDN 可能拒绝 HEAD/Range（403/405）；仍把第一个 .apk 直链交给下载器携带 Referer 重试
		val fallback = sorted.firstOrNull { it.url.substringBefore('?').endsWith(".apk", ignoreCase = true) } ?: return null
		val fileName = fallback.fileName.ifBlank { fileNameFromUrl(fallback.url) }
		Log.w(TAG, "官网直链探测失败，保底使用：${fallback.url}")
		return OfficialDownload(
			url = fallback.url,
			referer = fallback.referer.ifBlank { site.url },
			fileName = fileName,
			version = fallback.version.ifBlank { extractVersionFromName(fileName) },
			versionCode = fallback.versionCode,
			size = 0L,
			score = fallback.score
		)
	}

	private fun probeApk(url: String, referer: String): Probe? {
		headProbe(url, referer)?.let { return it }
		return rangeProbe(url, referer)
	}

	private fun headProbe(url: String, referer: String): Probe? {
		val request = requestBuilder(url, referer).header("Accept", "*/*").head().build()
		val call = client.newCall(request)
		call.timeout().timeout(10, TimeUnit.SECONDS)
		call.execute().use { response ->
			if (!response.isSuccessful) return null
			val contentType = response.header("Content-Type").orEmpty().lowercase()
			if (isHtmlType(contentType)) return null
			val finalUrl = response.request.url.toString()
			val fileName = parseContentDisposition(response.header("Content-Disposition"))
				.ifBlank { fileNameFromUrl(finalUrl) }
			val size = response.header("Content-Length")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
			return Probe(finalUrl, size, fileName, extractVersionFromName(fileName))
		}
	}

	private fun rangeProbe(url: String, referer: String): Probe? {
		val request = requestBuilder(url, referer)
			.header("Accept", "*/*")
			.header("Range", "bytes=0-0")
			.build()
		val call = client.newCall(request)
		call.timeout().timeout(10, TimeUnit.SECONDS)
		call.execute().use { response ->
			if (!response.isSuccessful) return null
			val contentType = response.header("Content-Type").orEmpty().lowercase()
			if (isHtmlType(contentType)) return null
			val finalUrl = response.request.url.toString()
			val fileName = parseContentDisposition(response.header("Content-Disposition"))
				.ifBlank { fileNameFromUrl(finalUrl) }
			val totalFromRange = response.header("Content-Range")
				?.substringAfterLast('/')
				?.trim()
				?.takeIf { it != "*" }
				?.toLongOrNull()
			val size = totalFromRange ?: if (response.code == 206) {
				0L
			} else {
				response.header("Content-Length")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
			}
			return Probe(finalUrl, size, fileName, extractVersionFromName(fileName))
		}
	}

	private fun isHtmlType(contentType: String): Boolean =
		contentType.contains("text/html") || contentType.contains("application/xhtml")

	private fun parseContentDisposition(header: String?): String {
		if (header.isNullOrBlank()) return ""
		val star = Regex("(?i)filename\\*=([^;]+)").find(header)?.groupValues?.get(1)?.trim()?.trim('"')
		if (!star.isNullOrBlank()) {
			val encoded = if (star.contains("''")) star.substringAfter("''") else star
			return runCatching { URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8") }.getOrDefault(encoded)
		}
		val plain = Regex("(?i)filename=\"?([^\";]+)\"?").find(header)?.groupValues?.get(1)?.trim() ?: return ""
		return runCatching { URLDecoder.decode(plain.replace("+", "%2B"), "UTF-8") }.getOrDefault(plain)
	}

	private fun fileNameFromUrl(url: String): String {
		val path = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
		return runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)
	}

	private val versionInName = Regex("(?i)(?:^|[^a-z0-9])v?(\\d{1,2}(?:\\.\\d{1,4}){1,3})(?:[^0-9]|$)")

	private fun extractVersionFromName(name: String): String {
		val stem = name.replace(Regex("(?i)\\.(apk|xapk|apks)$"), "")
		return versionInName.find(stem)?.groupValues?.get(1)?.trim('.') ?: ""
	}

	/** 美团 versionCode 为 10 位数字：12 0071 0402 -> 12.71.402。 */
	private fun formatMeituanVersion(code: Long): String {
		val digits = code.toString()
		if (digits.length != 10) return ""
		val major = digits.substring(0, 2)
		val minor = digits.substring(2, 6).trimStart('0').ifEmpty { "0" }
		val patch = digits.substring(6).trimStart('0').ifEmpty { "0" }
		return "$major.$minor.$patch"
	}
}