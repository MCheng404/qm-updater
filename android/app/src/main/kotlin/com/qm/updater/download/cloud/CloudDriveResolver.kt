package com.qm.updater.download.cloud

import com.qm.updater.prefs.Prefs
import com.qm.updater.util.AppLog
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * 国内网盘分享链接 → 直链的统一入口。
 *
 * - 传入普通网盘分享链接时按域名分发给对应解析器；
 * - 传入内置扩展抓到的文章页地址（gndown / osssr）时，先提取页面中的全部网盘链接，
 *   再按「蓝奏 → 城通 → 夸克 → 123 → 百度」的优先级逐个尝试，任一成功即返回。
 */
class CloudDriveResolver(
	private val client: OkHttpClient,
	private val prefs: Prefs
) {
	private val http = CloudHttp(client)
	private val lanzou = LanzouResolver(http)
	private val ctfile = CtfileResolver(http)
	private val quark = QuarkResolver(http)
	private val pan123 = Pan123Resolver(http)
	private val baidu = BaiduResolver(http)

	private data class Cached(val target: CloudDownloadTarget, val at: Long)
	private val cache = ConcurrentHashMap<String, Cached>()

	fun isSupported(url: String): Boolean = isArticleUrl(url) || CloudArticleParser.isCloudUrl(url)

	fun isArticleUrl(url: String): Boolean {
		val host = runCatching { URI(url.trim()).host }.getOrNull()?.lowercase() ?: return false
		return host.endsWith("gndown.com") || host.endsWith("osssr.com")
	}

	suspend fun resolve(url: String): CloudDownloadTarget {
		val clean = url.trim()
		cache[clean]?.let { cached ->
			if (System.currentTimeMillis() - cached.at < 90_000L) return cached.target
			cache.remove(clean)
		}
		val config = CloudDriveConfig(
			quarkCookie = prefs.cloudCookieQuark.get(),
			baiduCookie = prefs.cloudCookieBaidu.get(),
			pan123Cookie = prefs.cloudCookiePan123.get()
		)
		val candidates = if (isArticleUrl(clean)) {
			val response = http.get(clean, mapOf("User-Agent" to CLOUD_DESKTOP_UA))
			if (!response.successful) throw CloudDriveException("文章页打开失败（HTTP ${response.code}）")
			CloudArticleParser.candidates(response.body, response.finalUrl.ifBlank { clean })
		} else {
			listOf(clean)
		}
		if (candidates.isEmpty()) throw CloudDriveException("未在文章页找到支持的网盘下载链接")
		val ordered = candidates.mapNotNull { candidate ->
			CloudArticleParser.providerFor(candidate)?.let { it to candidate }
		}.sortedByDescending { (provider, _) -> cloudPriority(provider) }
		if (ordered.isEmpty()) throw CloudDriveException("不支持的网盘链接")

		var lastError: CloudDriveException? = null
		for ((provider, candidate) in ordered) {
			try {
				val target = resolveProvider(provider, candidate, config)
				cache[clean] = Cached(target, System.currentTimeMillis())
				AppLog.log(TAG, "网盘直链解析成功 ${provider.label} <- $clean")
				return target
			} catch (e: CloudDriveException) {
				lastError = e
				AppLog.log(TAG, "网盘直链解析失败 ${provider.label}: ${e.message}")
			} catch (cancelled: CancellationException) {
				// 用户取消下载时必须立即中断，不能当作「该网盘失败」继续尝试下一个候选
				throw cancelled
			} catch (e: Exception) {
				lastError = CloudDriveException("${provider.label}解析失败：${e.message ?: "未知错误"}", e)
				AppLog.log(TAG, "网盘直链解析异常 ${provider.label}: ${e.message}")
			}
		}
		throw lastError ?: CloudDriveException("网盘直链解析失败")
	}

	private suspend fun resolveProvider(
		provider: CloudProvider,
		url: String,
		config: CloudDriveConfig
	): CloudDownloadTarget = when (provider) {
		CloudProvider.LANZOU -> lanzou.resolve(url, config)
		CloudProvider.CTFILE -> ctfile.resolve(url, config)
		CloudProvider.QUARK -> quark.resolve(url, config)
		CloudProvider.PAN123 -> pan123.resolve(url, config)
		CloudProvider.BAIDU -> baidu.resolve(url, config)
		CloudProvider.UNKNOWN -> throw CloudDriveException("不支持的网盘链接")
	}

	companion object {
		private const val TAG = "CloudDriveResolver"
	}
}