package com.qm.updater.download

import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import com.qm.updater.ui.activity.CloudflareChallengeActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 通过 WebView 完成 Cloudflare 挑战后拿到的凭据。
 *
 * Cloudflare 的 `cf_clearance` 绑定 IP 与 User-Agent，因此这里同时保存 WebView 实际使用的
 * User-Agent，后续 OkHttp 请求必须携带同一 UA 与 Cookie 才能通过校验。
 */
data class CloudflareClearance(
	val cookieHeader: String,
	val userAgent: String,
	val pageUrl: String
)

/**
 * APKMirror Cloudflare 人机认证协调器。
 *
 * 设计参考（思路借鉴，独立实现）：
 *  - Mihon（Apache-2.0）：WebView 加载被挑战页面，检测 `cf-mitigated: challenge`，
 *    等待 Cloudflare 写入 `cf_clearance` 后取出 Cookie 重放请求，并处理 WebView 渲染进程崩溃；
 *    https://github.com/mihonapp/mihon
 *  - web-to-app（Unlicense）：去掉 WebView User-Agent 中的 `; wv` 标记并开启第三方 Cookie，
 *    让 Cloudflare 将内置 WebView 视为普通移动浏览器；
 *    https://github.com/shiaho777/web-to-app
 */
object ApkMirrorChallengeBroker {
	const val EXTRA_REQUEST_ID = "com.qm.updater.extra.CF_REQUEST_ID"
	const val EXTRA_PAGE_URL = "com.qm.updater.extra.CF_PAGE_URL"

	private const val PREFS_NAME = "apk_mirror_challenge"
	private const val KEY_WEBVIEW_UA = "webview_ua"
	private const val COOKIE_URL = "https://www.apkmirror.com/"

	private val pending = ConcurrentHashMap<String, CompletableDeferred<CloudflareClearance?>>()

	/** 读取上一次 WebView 验证成功后保存的 Cookie 与 UA；没有有效 `cf_clearance` 时返回 null。 */
	fun cachedClearance(context: Context): CloudflareClearance? {
		val app = context.applicationContext
		val ua = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
			.getString(KEY_WEBVIEW_UA, null)
			?.takeIf { it.isNotBlank() }
			?: return null
		val cookies = runCatching { CookieManager.getInstance().getCookie(COOKIE_URL) }.getOrNull()
			.orEmpty()
		if (!containsClearance(cookies)) return null
		return CloudflareClearance(cookies, ua, COOKIE_URL)
	}

	fun containsClearance(cookies: String?): Boolean =
		cookies?.split(';')?.any { raw ->
			val part = raw.trim()
			part.startsWith("cf_clearance=") && part.substringAfter('=').isNotBlank()
		} == true

	/**
	 * 启动应用内验证页并挂起等待结果；用户取消、页面失败或返回时得到 null。
	 * 取消协程会同步移除挂起项，Activity 随后完成也不会泄漏。
	 */
	suspend fun solve(context: Context, pageUrl: String): CloudflareClearance? {
		val app = context.applicationContext
		val id = UUID.randomUUID().toString()
		val deferred = CompletableDeferred<CloudflareClearance?>()
		pending[id] = deferred
		val intent = Intent(app, CloudflareChallengeActivity::class.java)
			.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
			.putExtra(EXTRA_REQUEST_ID, id)
			.putExtra(EXTRA_PAGE_URL, pageUrl)
		return try {
			withContext(Dispatchers.Main) { app.startActivity(intent) }
			deferred.await()
		} catch (cancelled: CancellationException) {
			pending.remove(id)
			throw cancelled
		} catch (_: Exception) {
			// 设备没有可用的 WebView / Activity 无法启动：交给上层回退外部浏览器。
			null
		} finally {
			pending.remove(id)
		}
	}

	fun complete(requestId: String, clearance: CloudflareClearance?) {
		pending[requestId]?.complete(clearance)
	}

	/** 记住验证成功时的 WebView UA，供后续 APKMirror 请求复用同一个 cf_clearance。 */
	fun rememberUserAgent(context: Context, userAgent: String) {
		if (userAgent.isBlank()) return
		context.applicationContext
			.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
			.edit()
			.putString(KEY_WEBVIEW_UA, userAgent)
			.apply()
	}

	/** 去掉 Android WebView 默认 UA 里的 `; wv` 标记，避免被 Cloudflare 直接识别为内嵌 WebView。 */
	fun sanitizeUserAgent(raw: String): String =
		raw.replace("; wv)", ")")
			.replace(";wv)", ")")
			.replace(" wv)", ")")
			.trim()
}