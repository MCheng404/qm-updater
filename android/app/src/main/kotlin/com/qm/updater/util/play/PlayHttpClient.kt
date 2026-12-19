package com.qm.updater.util.play

import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.net.HttpEngine
import com.qm.updater.util.net.SecureDns
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * gplayapi 4.x 的 HTTP 传输层：只负责构建并持有 [OkHttpClient]，
 * 再包装为库要求的 [HttpEngine]。超时、缓存、代理等配置仍由应用掌控。
 */
class PlayHttpClient(
    cache: Cache,
    dns: SecureDns
) {
    private val okHttpClient = OkHttpClient.Builder()
        .dns(dns)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .cache(cache)
        .build()

    /** 库请求实际使用的 HTTP 引擎。 */
    val engine: HttpEngine = OkHttpEngine(okHttpClient)
}