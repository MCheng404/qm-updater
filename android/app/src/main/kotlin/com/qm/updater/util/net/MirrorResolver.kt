package com.qm.updater.util.net

import android.os.SystemClock
import android.util.Log
import com.qm.updater.prefs.Prefs
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 把「官方地址」解析为当前镜像配置下的「实际请求地址」。
 *
 * 设计要点：镜像切换发生在**网络层**而不是各个 Repository / Service 里，
 * 这样 Retrofit 接口、Downloader、Coil 图片加载三条链路自动统一生效，
 * 新增数据源时也无需再关心镜像逻辑。
 */
class MirrorResolver(private val prefs: Prefs) {

    companion object {
        private const val TAG = "MirrorResolver"
        const val OFFICIAL_FDROID = "https://f-droid.org/repo/"
        const val OFFICIAL_IZZY = "https://apt.izzysoft.de/fdroid/repo/"
        private const val API_HOST = "api.github.com"
    }

    init {
        // 启动时把上次刷新缓存的 GitHub 节点恢复进内存，使远程节点跨进程重启生效。
        // 放在这里而非 DI/App：镜像解析器在 Koin 构建时即创建，prefs 此时已就绪，且本文件归属后端独占。
        NodeRefresher.applyCached(prefs)
    }

    fun resolve(url: String): String {
        // 先按主机名快速排除：绝大多数请求（图片、第三方源）不属于任何镜像域，
        // 没必要为它们读取偏好项。
        val isFdroid = url.startsWith(OFFICIAL_FDROID)
        val isIzzy = url.startsWith(OFFICIAL_IZZY)
        val host = if (!isFdroid && !isIzzy) hostOf(url) else null
        val isGithub = host != null && host in Mirrors.GITHUB_HOSTS
        if (!isFdroid && !isIzzy && !isGithub) return url

        if (!prefs.useChinaMirror.get()) return url

        return runCatching {
            when {
                isFdroid -> fdroidBase().takeIf { it.isNotEmpty() }
                    ?.let { it + url.removePrefix(OFFICIAL_FDROID) } ?: url

                isIzzy -> izzyBase().takeIf { it.isNotEmpty() }
                    ?.let { it + url.removePrefix(OFFICIAL_IZZY) } ?: url

                else -> {
                    // 附件下载可以被单独关闭（有些线路只擅长小请求）
                    if (host != API_HOST && !prefs.githubProxyDownloads.get()) return@runCatching url
                    githubPrefix().takeIf { it.isNotEmpty() }?.let { it + url } ?: url
                }
            }
        }.getOrElse {
            Log.w(TAG, "镜像地址解析失败，回退直连: $url", it)
            url
        }
    }

    /**
     * 备用 GitHub 加速前缀候选列表（最多 [limit] 条，按优先级排序）。
     *
     * 顺序：先试 [Mirrors.PREFERRED_GITHUB_PREFIXES]（实测支持 API 的线路），
     * 再补充当前节点表里的其它线路；统一排除当前已经试过的 [currentResolved]。
     * 节点质量参差不齐，只试一条等于把「换线路」变成抽奖，因此这里一次给出多条候选。
     */
    fun failoverGithubPrefixes(currentResolved: String, limit: Int): List<String> {
        val seen = LinkedHashSet<String>()
        fun add(raw: String) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed == Mirrors.CUSTOM) return
            val prefix = normalize(trimmed)
            // 当前请求已经由该前缀改写（或它就是直连地址）时跳过，避免原样重放坏线路
            if (currentResolved.startsWith(prefix)) return
            seen.add(prefix)
        }
        Mirrors.PREFERRED_GITHUB_PREFIXES.forEach(::add)
        Mirrors.githubProxies.forEach { add(it.value) }
        return seen.take(limit.coerceAtLeast(0))
    }

    /** 当前生效的 GitHub 加速前缀；无则返回空串。 */
    fun githubPrefix(): String = normalize(selected(Mirrors.githubProxies, prefs.githubProxyId.get()) {
        prefs.githubCustomProxy.get()
    })

    /** 当前生效的 F-Droid 仓库根地址；使用官方源时返回空串（表示无需改写）。 */
    fun fdroidBase(): String = normalize(
        selected(Mirrors.fdroidMirrors, prefs.fdroidMirrorId.get()) { prefs.fdroidCustomUrl.get() }
    ).takeIf { it.isNotEmpty() && it != OFFICIAL_FDROID }.orEmpty()

    /** 当前生效的 IzzyOnDroid 仓库根地址；官方源返回空串。 */
    fun izzyBase(): String = normalize(
        selected(Mirrors.izzyMirrors, prefs.izzyMirrorId.get()) { prefs.izzyCustomUrl.get() }
    ).takeIf { it.isNotEmpty() && it != OFFICIAL_IZZY }.orEmpty()

    private fun selected(options: List<MirrorOption>, index: Int, custom: () -> String): String {
        val option = options.getOrNull(index) ?: return ""
        return if (option.value == Mirrors.CUSTOM) custom().trim() else option.value
    }

    private fun normalize(value: String): String = when {
        value.isEmpty() -> ""
        value.endsWith("/") -> value
        else -> "$value/"
    }

    private fun hostOf(url: String): String? = runCatching {
        url.substringAfter("://").substringBefore('/').substringBefore(':')
    }.getOrNull()
}

/**
 * 应用镜像解析的 OkHttp 拦截器。
 *
 * 除了改写地址，还负责 GitHub 线路的自动容错：
 *  · GitHub API 未认证配额只有 60 次/小时/IP，移动网络共享出口经常直接 403；部分公益节点
 *    也只代理网页/附件，不转发 api.github.com。这里在 403/408/429/5xx **或网络异常** 时
 *    按优先级自动换线路（先直连，再实测可用的 API 节点），不再只是死等一条线路。
 *  · 附件下载、raw 等 GitHub 主机同样支持一次直连兜底和若干节点重试；若用户关闭了
 *    「加速 GitHub 附件下载」，则不做任何代理故障转移。
 *  · API 所有线路都失败后进入 60 秒冷却：后续仓库的 API 请求不再逐个重演多线路超时，
 *    直接交给 GitHubRepository 回退到无需 API 配额的 Releases Atom/HTML 通道。
 */
class MirrorInterceptor(private val prefs: Prefs) : Interceptor {

    companion object {
        private const val TAG = "MirrorInterceptor"
        private const val API_HOST = "api.github.com"

        /** API 候选线路最多再试 4 条；附件/raw 最多再试 2 条，避免下载请求等待过久。 */
        private const val MAX_API_FAILOVER = 4
        private const val MAX_ASSET_FAILOVER = 2

        /** API 全线路失败后的冷却时间。 */
        private const val API_FAIL_FAST_MS = 60_000L

        /** 多个 client 实例（主客户端/下载/小米/Aptoide）共享同一个冷却窗口。 */
        @Volatile
        private var apiFailFastUntil = 0L
    }

    private val resolver = MirrorResolver(prefs)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val original = request.url.toString()
        val host = request.url.host
        val isGithub = host in Mirrors.GITHUB_HOSTS
        // `/rate_limit` 必须直连 api.github.com 才能携带 Authorization 查询到令牌配额；
        // 公益镜像会剥离 Authorization，返回的只是匿名 60 次/小时，不能用于展示密钥额度。
        val rateLimitRequest = isGithub && host == API_HOST && request.url.encodedPath == "/rate_limit"
        // 携带 Authorization 的请求（已配置 GitHub Token）必须直连 api.github.com：
        // 镜像节点会剥离 Authorization，走镜像只会白白失败/回退，反而让配置密钥和更新检查变慢。
        val authenticated = request.header("Authorization") != null
        val mirrorEnabled = prefs.useChinaMirror.get() && !rateLimitRequest && !authenticated
        val apiRequest = isGithub && host == API_HOST
        val allowGithubRouting = isGithub && mirrorEnabled &&
            (apiRequest || prefs.githubProxyDownloads.get())
        val resolved = if (mirrorEnabled) resolver.resolve(original) else original

        var lastFailure: Response? = null
        var lastError: IOException? = null
        val triedUrls = LinkedHashSet<String>()
        val startedAt = SystemClock.elapsedRealtime()
        // 单条线路连接/读取超时收紧：失败线路尽快换路，而不是每条都卡 20s/60s。
        val failoverBudgetMs = if (apiRequest) 14_000L else 18_000L
        val attemptConnectSec = 8
        val attemptReadSec = if (apiRequest) 10 else 25

        fun attempt(url: String): Response? {
            if (!triedUrls.add(url)) return null
            // 已经尝试过至少一条线路且超出本次请求的故障转移预算：不再无休止串行重试。
            if (triedUrls.size > 1 && SystemClock.elapsedRealtime() - startedAt > failoverBudgetMs) {
                Log.w(TAG, "线路故障转移超时预算已用完，停止继续尝试：$original")
                return null
            }
            // OkHttp 不允许在同一 Call 上带着未关闭的响应发起下一个请求；
            // 进入下一次尝试前先释放上一次的可重试响应，正常响应会直接返回给调用方保持打开。
            lastFailure?.close()
            lastFailure = null
            // 改写为公益镜像/加速地址时必须移除 Authorization：GitHub Token 只允许发往 api.github.com，
// 不能泄露给第三方线路；直连原始地址时仍保留 Token。
            val req = if (url == original) request else request.newBuilder().url(url).removeHeader("Authorization").build()
            val attemptChain = if (isGithub) {
                chain
                    .withConnectTimeout(attemptConnectSec, TimeUnit.SECONDS)
                    .withReadTimeout(attemptReadSec, TimeUnit.SECONDS)
            } else {
                chain
            }
            return try {
                attemptChain.proceed(req)
            } catch (e: IOException) {
                lastError = e
                Log.w(TAG, "线路请求异常（$url）：${e.message ?: e.javaClass.simpleName}")
                null
            }
        }

        fun accept(response: Response?): Response? {
            if (response == null) return null
            if (isRetryable(response.code, isGithub)) {
                lastFailure?.close()
                lastFailure = response
                return null
            }
            if (apiRequest) apiFailFastUntil = 0L
            lastFailure?.close()
            lastFailure = null
            return response
        }

        accept(attempt(resolved))?.let { return it }

        if (!isGithub || !mirrorEnabled) {
            // 非 GitHub 主机（F-Droid/Izzy）或关闭国内镜像：仅做一次原地址兜底，
            // 不把用户明确关闭镜像的请求偷偷转到公益节点。
            if (resolved != original) {
                accept(attempt(original))?.let { return it }
            }
            return lastFailure ?: throw (lastError ?: IOException("Request failed: $original"))
        }

        if (!allowGithubRouting) {
            // GitHub 附件加速被单独关闭：直连失败就原样上报，不触发代理重试。
            return lastFailure ?: throw (lastError ?: IOException("Request failed: $original"))
        }

        // 开启国内加速时先换其它加速线路，最后才尝试直连官方：
        // 国内网络直连 GitHub 经常被重置/丢包，先直连会白等连接超时，拖慢整个故障转移。
        val skipProxyRetry = apiRequest && SystemClock.elapsedRealtime() < apiFailFastUntil
        if (!skipProxyRetry) {
            val limit = if (apiRequest) MAX_API_FAILOVER else MAX_ASSET_FAILOVER
            val candidates = resolver.failoverGithubPrefixes(resolved, limit)
            if (candidates.isNotEmpty()) {
                Log.w(
                    TAG,
                    "GitHub 线路不可用（${lastFailure?.code ?: lastError?.message ?: "网络异常"}），尝试备用线路：" +
                        candidates.joinToString("、")
                )
            }
            for (prefix in candidates) {
                accept(attempt(prefix + original))?.let { return it }
            }
            // 所有加速线路都不可用时再用直连官方兜底（保留 Authorization）。
            if (resolved != original) {
                accept(attempt(original))?.let { return it }
            }
            if (apiRequest) {
                apiFailFastUntil = SystemClock.elapsedRealtime() + API_FAIL_FAST_MS
            }
        }

        return lastFailure ?: throw (lastError ?: IOException("Request failed: $original"))
    }

    /**
     * 该响应是否值得换一条 GitHub 线路重试。
     *
     * 403：未认证限流或节点拒绝转发；408：请求超时；429：代理节点限流；
     * 5xx：GitHub/代理临时故障。404（仓库或 Release 不存在）不重试，避免无意义放大请求。
     */
    private fun isRetryable(code: Int, isGithub: Boolean): Boolean {
        if (!isGithub) return false
        return code == 403 || code == 408 || code == 429 || code in 500..599
    }
}
