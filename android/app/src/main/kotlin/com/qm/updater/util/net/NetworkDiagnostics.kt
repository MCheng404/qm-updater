package com.qm.updater.util.net

import android.os.SystemClock
import androidx.annotation.StringRes
import com.qm.updater.BuildConfig
import com.qm.updater.R
import com.qm.updater.domain.AppIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 线路连通性诊断。
 *
 * 国内网络下「哪个源能用」是随时变化的，写死任何一个地址都会在某天失效。
 * 因此这里把每条线路做成可实测的探针，用户可以在设置里一键跑一遍并据此切换。
 *
 * 注意：诊断必须走**不带镜像拦截器**的裸 client，否则测的就不是真实线路。
 *
 * 本轮优化：
 *  - 复用同一个派生 client（统一 5s callTimeout / 3s connectTimeout / 关闭重试），
 *    不再为每个探针 `newBuilder()` 一份新 client；
 *  - 改用 `enqueue` + `suspendCancellableCoroutine`，协程取消（重测 / 关闭页面）会立刻取消在飞请求；
 *  - 按 URL 去重，避免 GitHub direct 与代理列表里重复地址被并发测两次；
 *  - 新增逐条进度回调 `onProgress(completed, total, result)`，UI 可以边测边显示；
 *  - 细化失败原因（超时 / DNS / 连接 / TLS / 其他），不再只显示异常类名；
 *  - 站点根路径仅将 2xx~4xx 判为连通（5xx 视为源站异常）。
 */
class NetworkDiagnostics(private val plainClient: OkHttpClient) {

    enum class Kind { GITHUB, FDROID, SOURCE }

    data class Probe(
        val label: String,
        val url: String,
        val kind: Kind,
        @StringRes val labelRes: Int = 0
    )

    data class Result(
        val label: String,
        val ok: Boolean,
        val millis: Long,
        val detail: String,
        val kind: Kind,
        /** 该结果对应的下拉选项下标；-1 表示不可作为线路切换目标。 */
        val optionIndex: Int = -1,
        @StringRes val labelRes: Int = 0,
        @StringRes val detailRes: Int = 0
    )

    companion object {
        /** 单个探针的超时：超过 5 秒还没响应的线路本来也不值得选。 */
        private const val PROBE_TIMEOUT_MS = 5_000L
        private const val CONNECT_TIMEOUT_MS = 3_000L
        private val UA = AppIdentity.userAgent(BuildConfig.VERSION_NAME)

        /** 并发上限：限制同时最多 16 个探针在飞，其余排队。 */
        private const val MAX_CONCURRENCY = 16

        private const val GITHUB_API = "https://api.github.com/repos/MCheng404/qm-updater/releases/latest"

        private val SOURCES = listOf(
            Probe("F-Droid", "https://f-droid.org/repo/index-v1.jar", Kind.FDROID, R.string.probe_fdroid_official),
            Probe("APKPure", "https://tapi.pureapk.com/", Kind.SOURCE),
            Probe("Aptoide", "https://ws75.aptoide.com/api/7/", Kind.SOURCE),
            Probe("APKMirror", "https://www.apkmirror.com/", Kind.SOURCE),
            Probe("GitLab", "https://gitlab.com/api/v4/projects", Kind.SOURCE),
            Probe("Tencent MyApp", "https://upage.html5.qq.com/wechat-apkinfo", Kind.SOURCE, R.string.probe_tencent),
            Probe("GitHub direct", GITHUB_API, Kind.GITHUB, R.string.probe_github_direct)
        )
    }

    /** 复用的诊断 client：保留代理等网络路径，但统一收紧超时并关闭自动重试。 */
    private val probeClient: OkHttpClient by lazy {
        plainClient.newBuilder()
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** 逐条构建探针（含用户自定义线路），按 URL 去重。 */
    private fun buildProbes(customPrefix: String): List<Pair<Probe, Int>> {
        val list = mutableListOf<Pair<Probe, Int>>()
        Mirrors.githubProxies.forEachIndexed { index, option ->
            if (option.value == Mirrors.CUSTOM) {
                if (customPrefix.isNotBlank()) {
                    val prefix = if (customPrefix.endsWith("/")) customPrefix else "$customPrefix/"
                    list += Probe("Custom accelerator", "$prefix$GITHUB_API", Kind.GITHUB, R.string.probe_custom_accel) to index
                }
            } else if (option.value.isNotEmpty()) {
                list += Probe(option.label, "${option.value}$GITHUB_API", Kind.GITHUB, Mirrors.labelResFor(option.value)) to index
            }
        }
        Mirrors.fdroidMirrors.forEachIndexed { index, option ->
            if (option.value == Mirrors.CUSTOM) return@forEachIndexed
            if (option.value.isEmpty()) return@forEachIndexed
            list += Probe(option.label, "${option.value}index-v1.jar", Kind.FDROID, Mirrors.labelResFor(option.value)) to index
        }
        SOURCES.forEach { list += it to -1 }
        return list.distinctBy { it.first.url }
    }

    suspend fun run(
        customGithubPrefix: String,
        onProgress: (completed: Int, total: Int, result: Result) -> Unit = { _, _, _ -> }
    ): List<Result> = coroutineScope {
        val probes = buildProbes(customGithubPrefix)
        val total = probes.size
        val completed = AtomicInteger(0)
        val semaphore = Semaphore(MAX_CONCURRENCY)
        probes
            .map { (probe, index) ->
                async(Dispatchers.IO) {
                    val result = semaphore.withPermit { probe(probe, index) }
                    val done = completed.incrementAndGet()
                    runCatching { onProgress(done, total, result) }
                    result
                }
            }
            .awaitAll()
    }

    private suspend fun probe(probe: Probe, optionIndex: Int): Result {
        val started = SystemClock.elapsedRealtime()
        try {
            val request = Request.Builder()
                .url(probe.url)
                .header("User-Agent", UA)
                // 只取头两个字节：F-Droid 索引有 14 MB，全量拉取会把诊断变成一次下载
                .header("Range", "bytes=0-1")
                .build()

            probeClient.newCall(request).awaitResponse().use { response ->
                val millis = SystemClock.elapsedRealtime() - started
                val code = response.code
                val rateLimited = code == 429 || (code == 403 &&
                    response.header("x-ratelimit-remaining") == "0")
                return when {
                    rateLimited -> Result(
                        probe.label, false, millis,
                        "Rate limited", probe.kind, optionIndex,
                        probe.labelRes, R.string.diagnostics_rate_limited
                    )

                    response.isSuccessful -> Result(
                        probe.label, true, millis, "HTTP $code", probe.kind, optionIndex, probe.labelRes
                    )

                    // 第三方源探测的是站点根路径，返回 404/405 恰恰说明「能连通」；
                    // 5xx 则说明源站异常，不再判为可用。
                    probe.kind == Kind.SOURCE && code in 400..499 -> Result(
                        probe.label, true, millis, "HTTP $code", probe.kind, optionIndex, probe.labelRes
                    )

                    else -> Result(
                        probe.label, false, millis, "HTTP $code", probe.kind, optionIndex, probe.labelRes
                    )
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return Result(
                probe.label, false,
                SystemClock.elapsedRealtime() - started,
                failureDetail(t), probe.kind, optionIndex, probe.labelRes, failureDetailRes(t)
            )
        }
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else runCatching { response.close() }
            }
        })
    }

    private fun failureDetailRes(t: Throwable): Int = when (t) {
        is InterruptedIOException, is SocketTimeoutException -> R.string.diagnostics_timeout
        is UnknownHostException -> R.string.diagnostics_dns_error
        is ConnectException -> R.string.diagnostics_connect_error
        is SSLException -> R.string.diagnostics_tls_error
        else -> R.string.diagnostics_probe_failed
    }

    private fun failureDetail(t: Throwable): String = when (t) {
        is InterruptedIOException -> "timeout"
        else -> t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
    }
}