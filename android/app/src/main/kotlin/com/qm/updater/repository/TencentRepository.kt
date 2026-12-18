package com.qm.updater.repository

import android.util.Log
import com.qm.updater.data.tencent.TencentRequest
import com.qm.updater.data.tencent.TencentResponse
import com.qm.updater.data.tencent.parseTencentSearchPage
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.TencentSource
import com.qm.updater.prefs.Prefs
import com.qm.updater.service.TencentService
import com.qm.updater.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import androidx.core.net.toUri

/**
 * 腾讯应用宝来源。
 *
 * === 为什么必须限流限量 ===
 * 应用宝只提供**逐包**查询接口（实测逗号拼接会返回空记录），没有批量接口。
 * 一次完整扫描有 180+ 个应用，若不加限制就是 180+ 次请求 ——
 * 既慢（并发过高反而被限），又是对公益接口的不礼貌使用。
 * 因此这里：单请求 8 秒超时、并发上限 4、总量上限 80 个应用。
 * 代价是「不是所有应用都会被应用宝覆盖」，这是刻意的取舍，不是疏漏。
 */
class TencentRepository(
    private val service: TencentService,
    private val prefs: Prefs
) {

    companion object {
        private const val TAG = "TencentRepository"

        /** 单次扫描最多查询多少个应用。 */
        private const val MAX_QUERIES = 80

        /** 并发上限。 */
        private const val CONCURRENCY = 4

        private const val PER_REQUEST_TIMEOUT_MS = 8_000L
        private const val SEARCH_TIMEOUT_MS = 12_000L
        private const val SEARCH_MAX_QUERIES = 8

        /** sj.qq.com 搜索页要求桌面浏览器 UA（移动 UA 会返回不兼容页面）。 */
        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }

    fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank || query.intent == SearchIntent.URL) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val html = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            runCatching {
                val url = "https://sj.qq.com/search?q=" + java.net.URLEncoder.encode(query.raw, "UTF-8")
                service.searchPage(url, BROWSER_UA).use { it.string() }
            }.getOrNull()
        } ?: run {
            Log.w(TAG, "应用宝搜索页超时或失败。")
            emit(Result.success(emptyList()))
            return@flow
        }
        val hits = parseTencentSearchPage(
            html = html,
            filterQuickGames = prefs.searchFilterQuickGames.get(),
            filterReservation = prefs.searchFilterReservation.get()
        ).take(SEARCH_MAX_QUERIES)
        if (hits.isEmpty()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val semaphore = Semaphore(CONCURRENCY)
        val found = coroutineScope {
            hits.map { hit ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val local = AppInstalled(
                            name = hit.name,
                            packageName = hit.packageName,
                            version = "?",
                            versionCode = 0L,
                            iconUri = (if (hit.icon.isBlank()) "".toUri() else hit.icon.toUri())
                        )
                        val response = withTimeoutOrNull(PER_REQUEST_TIMEOUT_MS) {
                            runCatching { service.info(TencentRequest(hit.packageName)) }.getOrNull()
                        }
                        response?.let { toUpdate(local, it) }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        AppLog.log(TAG, "应用宝搜索：候选 " + hits.size + " 个，命中 " + found.size + " 个")
        emit(Result.success(found))
    }.flowOn(Dispatchers.IO).catch {
        Log.e(TAG, "应用宝搜索失败。", it)
        emit(Result.success(emptyList()))
    }

    fun updates(apps: List<AppInstalled>) = flow {
        if (!prefs.useTencent.get()) {
            emit(emptyList())
            return@flow
        }

        val targets = apps.take(MAX_QUERIES)
        val semaphore = Semaphore(CONCURRENCY)

        val found = coroutineScope {
            targets.map { app ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val response = withTimeoutOrNull(PER_REQUEST_TIMEOUT_MS) {
                            runCatching { service.info(TencentRequest(app.packageName)) }.getOrNull()
                        }
                        response?.let { toUpdate(app, it) }
                    }
                }
            }.awaitAll().filterNotNull()
        }

        AppLog.log(TAG, "应用宝：查询 " + targets.size + " 个应用，命中 " + found.size + " 个")
        emit(found)
    }.flowOn(Dispatchers.IO).catch {
        Log.e(TAG, "应用宝查询失败。", it)
        emit(emptyList())
    }

    private fun toUpdate(app: AppInstalled, response: TencentResponse): AppUpdate? {
        if (response.ret != 0) return null
        val record = response.records?.get(app.packageName) ?: return null
        val apk = record.apk ?: return null
        if (apk.versionName.isBlank() || apk.url.isBlank()) return null
        // 已下架 / 暂不提供下载：AppMarket 以 info.online_status == "0" 判定不可下载，同步这一判定
        if (record.info?.onlineStatus == "0") return null
        // 版本护栏：只保留确实更高的版本（应用宝的 version_code 也可能与厂商自带方案不一致，
        // 因此版本号与 versionCode 都要过一遍）
        if (apk.versionCode <= app.versionCode) return null

        // 签名校验（同步自 AppMarket TencentApi.isUpdateFor）：
        // 远端返回了签名指纹且本机也能读到签名时，两者必须一致，否则不推荐 ——
        // 用不同签名的包覆盖安装必然失败，还会让用户白等一次下载。
        val remoteSigner = apk.signatureSha256.trim().lowercase()
        val localSigner = app.signatureSha256.trim().lowercase()
        if (remoteSigner.isNotEmpty() && localSigner.isNotEmpty() && remoteSigner != localSigner) {
            AppLog.log(TAG, "跳过 " + app.packageName + "：应用宝签名与本机不一致")
            return null
        }

        return AppUpdate(
            name = record.info?.name.orEmpty().ifBlank { app.name },
            packageName = app.packageName,
            version = apk.versionName,
            oldVersion = app.version,
            versionCode = apk.versionCode,
            oldVersionCode = app.versionCode,
            source = TencentSource,
            iconUri = app.iconUri,
            link = Link.Url(apk.url),
            // 下载完成后由 Downloader 校验文件 SHA-256
            sha256 = apk.sha256.trim().lowercase()
        )
    }
}
