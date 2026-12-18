package com.qm.updater.ui.activity

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.qm.updater.R
import com.qm.updater.download.ApkMirrorChallengeBroker
import com.qm.updater.download.CloudflareClearance

/**
 * 应用内 Cloudflare 人机认证页。
 *
 * APKMirror 触发 Cloudflare 挑战时由 [ApkMirrorChallengeBroker] 启动：WebView 加载下载页，
 * 用户可手动完成 Turnstile/托管挑战；检测到 `cf_clearance` 且页面不再是挑战页后，把
 * Cookie 与 WebView 实际 UA 交回协调器，下载任务自动继续，无需跳转外部浏览器。
 *
 * 实现参考 Mihon 的 WebView Cloudflare 拦截器与 web-to-app 的 WebView 兼容处理（见 Broker 注释）。
 */
class CloudflareChallengeActivity : ComponentActivity() {

	companion object {
		private const val COOKIE_URL = "https://www.apkmirror.com/"
		private const val PROBE_INTERVAL_MS = 700L
		private const val PROBE_JS =
			"(function(){try{return (document.title||'')+'\\n'+((document.body&&document.body.innerText)?document.body.innerText.slice(0,800):'');}catch(e){return '';}})()"

		private val CHALLENGE_PHRASES = listOf(
			"just a moment",
			"verify you are human",
			"verifying you are human",
			"checking your browser",
			"attention required",
			"enable javascript and cookies"
		)
	}

	private var requestId: String = ""
	private var pageUrl: String = ""
	private var completed = false
	private var webView: WebView? = null
	private lateinit var statusView: TextView
	private val handler = Handler(Looper.getMainLooper())
	private val pollRunnable = object : Runnable {
		override fun run() {
			if (completed) return
			webView?.let { view -> checkSolved(view) }
			handler.postDelayed(this, PROBE_INTERVAL_MS)
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		requestId = intent.getStringExtra(ApkMirrorChallengeBroker.EXTRA_REQUEST_ID).orEmpty()
		pageUrl = intent.getStringExtra(ApkMirrorChallengeBroker.EXTRA_PAGE_URL).orEmpty()
		if (requestId.isBlank() || pageUrl.isBlank()) {
			finish()
			return
		}
		WindowCompat.setDecorFitsSystemWindows(window, false)
		buildUi()
		startWebView()
		onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() {
				cancelAndFinish()
			}
		})
	}

	private fun dp(value: Int): Int = TypedValue.applyDimension(
		TypedValue.COMPLEX_UNIT_DIP,
		value.toFloat(),
		resources.displayMetrics
	).toInt()

	@SuppressLint("SetTextI18n")
	private fun buildUi() {
		val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
			Configuration.UI_MODE_NIGHT_YES
		val background = if (dark) Color.rgb(18, 18, 20) else Color.rgb(249, 249, 252)
		val surface = if (dark) Color.rgb(30, 30, 34) else Color.WHITE
		val primaryText = if (dark) Color.rgb(244, 244, 247) else Color.rgb(24, 24, 28)
		val secondaryText = if (dark) Color.rgb(166, 166, 176) else Color.rgb(108, 108, 118)
		val accent = if (dark) Color.rgb(138, 180, 255) else Color.rgb(38, 110, 255)

		val root = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setBackgroundColor(background)
		}
		WindowInsetsControllerCompat(window, root).isAppearanceLightStatusBars = !dark

		val topBar = LinearLayout(this).apply {
			orientation = LinearLayout.HORIZONTAL
			gravity = Gravity.CENTER_VERTICAL
			setBackgroundColor(surface)
			setPadding(dp(18), 0, dp(10), 0)
			minimumHeight = dp(56)
		}
		val title = TextView(this).apply {
			text = getString(R.string.cloudflare_verify_title)
			setTextColor(primaryText)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
			setTypeface(typeface, Typeface.BOLD)
			layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
		}
		val cancel = TextView(this).apply {
			text = getString(R.string.cloudflare_verify_cancel)
			setTextColor(accent)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
			setPadding(dp(14), dp(10), dp(14), dp(10))
			contentDescription = text
			setOnClickListener { cancelAndFinish() }
		}
		topBar.addView(title)
		topBar.addView(cancel)

		val hint = TextView(this).apply {
			text = getString(R.string.cloudflare_verify_hint)
			setTextColor(secondaryText)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
			setPadding(dp(18), dp(10), dp(18), dp(8))
		}

		statusView = TextView(this).apply {
			text = getString(R.string.cloudflare_verify_waiting)
			setTextColor(secondaryText)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
			setPadding(dp(18), dp(8), dp(18), dp(10))
		}

		val web = WebView(this).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				0,
				1f
			)
			setBackgroundColor(surface)
		}
		webView = web

		root.addView(topBar)
		root.addView(hint)
		root.addView(web)
		root.addView(statusView)
		setContentView(root)

		ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
			val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
			view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
			insets
		}
	}

	@SuppressLint("SetJavaScriptEnabled")
	private fun startWebView() {
		val web = webView ?: return
		val cookies = CookieManager.getInstance()
		cookies.setAcceptCookie(true)
		cookies.setAcceptThirdPartyCookies(web, true)

		val defaultUa = runCatching { WebSettings.getDefaultUserAgent(this) }
			.getOrElse { web.settings.userAgentString.orEmpty() }
		val userAgent = ApkMirrorChallengeBroker.sanitizeUserAgent(defaultUa)
			.ifBlank { ApkMirrorDirectResolverFallbackUserAgent }

		web.settings.apply {
			javaScriptEnabled = true
			domStorageEnabled = true
			javaScriptCanOpenWindowsAutomatically = true
			setSupportMultipleWindows(false)
			loadWithOverviewMode = true
			useWideViewPort = true
			builtInZoomControls = true
			displayZoomControls = false
			mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
			userAgentString = userAgent
		}
		web.webChromeClient = WebChromeClient()
		web.webViewClient = object : WebViewClient() {
			override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
				val uri = request.url
				val host = uri.host?.lowercase().orEmpty()
				val allowed = host.endsWith("apkmirror.com") || host.endsWith("cloudflare.com")
				return !allowed
			}

			override fun onPageFinished(view: WebView, url: String) {
				if (completed) return
				checkSolved(view)
				handler.removeCallbacks(pollRunnable)
				handler.postDelayed(pollRunnable, PROBE_INTERVAL_MS)
			}

			override fun onReceivedHttpError(
				view: WebView?,
				request: WebResourceRequest?,
				errorResponse: WebResourceResponse?
			) {
				// 403 挑战页由 WebView 内的 Cloudflare 脚本自行处理，这里只记录不中断。
			}

			override fun onReceivedError(
				view: WebView?,
				request: WebResourceRequest?,
				error: WebResourceError?
			) {
				if (request?.isForMainFrame == true && !completed) {
					statusView.text = getString(R.string.cloudflare_verify_error)
				}
			}

			override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
				// 与 Mihon 相同：WebView 渲染进程崩溃时不拖垮整个应用，按验证失败结束。
				if (!completed) {
					completed = true
					ApkMirrorChallengeBroker.complete(requestId, null)
				}
				finish()
				return true
			}
		}
		web.loadUrl(pageUrl)
	}

	private fun checkSolved(view: WebView) {
		if (completed) return
		val cookieManager = CookieManager.getInstance()
		val cookies = cookieManager.getCookie(COOKIE_URL).orEmpty()
			.ifBlank { cookieManager.getCookie(pageUrl).orEmpty() }
		if (!ApkMirrorChallengeBroker.containsClearance(cookies)) return
		val currentUrl = view.url.orEmpty()
		if (currentUrl.contains("/cdn-cgi/challenge-platform", ignoreCase = true) ||
			currentUrl.contains("__cf_chl", ignoreCase = true)
		) {
			return
		}
		view.evaluateJavascript(PROBE_JS) { raw ->
			if (completed) return@evaluateJavascript
			val isChallenge = CHALLENGE_PHRASES.any { raw.contains(it, ignoreCase = true) }
			if (!isChallenge) {
				val ua = view.settings.userAgentString.orEmpty()
				finishWithClearance(CloudflareClearance(cookies, ua, pageUrl))
			}
		}
	}

	private fun finishWithClearance(clearance: CloudflareClearance) {
		if (completed) return
		completed = true
		handler.removeCallbacks(pollRunnable)
		ApkMirrorChallengeBroker.rememberUserAgent(this, clearance.userAgent)
		statusView.text = getString(R.string.cloudflare_verify_success)
		ApkMirrorChallengeBroker.complete(requestId, clearance)
		handler.postDelayed({ finish() }, 220L)
	}

	private fun cancelAndFinish() {
		if (!completed) {
			completed = true
			handler.removeCallbacks(pollRunnable)
			ApkMirrorChallengeBroker.complete(requestId, null)
		}
		finish()
	}

	override fun onDestroy() {
		handler.removeCallbacks(pollRunnable)
		if (!completed) {
			completed = true
			ApkMirrorChallengeBroker.complete(requestId, null)
		}
		webView?.let { view ->
			view.stopLoading()
			(view.parent as? ViewGroup)?.removeView(view)
			view.destroy()
		}
		webView = null
		super.onDestroy()
	}
}

/** 极端情况下默认 UA 为空时的兜底（正常设备不会走到这里）。 */
private const val ApkMirrorDirectResolverFallbackUserAgent =
	"Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"