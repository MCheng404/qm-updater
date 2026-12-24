package com.qm.updater.repository

import androidx.core.net.toUri
import com.app.market.data.remote.coolapk.CoolapkApi
import com.app.market.data.remote.coolapk.CoolapkAppRecord
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.CoolapkSource
import com.qm.updater.data.ui.Link
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * 酷安来源（协议实现同步自 peacegm365/AppMarket 的 CoolapkApi）。
 *
 * 搜索/更新检查只返回应用记录，安装直链需要再按 appId/包名/versionCode 换取，
 * 因此结果会限制数量与并发，避免对酷安接口造成瞬时压力。
 */
class CoolapkRepository internal constructor(
    private val api: CoolapkApi,
    private val prefs: Prefs
) {
    companion object {
        private const val TAG = "CoolapkRepository"
        private const val SEARCH_LIMIT = 10
        private const val UPDATE_LIMIT = 200
        private const val CONCURRENCY = 4
        private const val REQUEST_TIMEOUT_MS = 12_000L
    }

    fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank || query.intent == SearchIntent.URL) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val hits = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
            retryIo { api.search(query.raw, 1) }
        }.orEmpty().filter { isValidRecord(it) }.take(SEARCH_LIMIT)
        if (hits.isEmpty()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val semaphore = Semaphore(CONCURRENCY)
        val found = coroutineScope {
            hits.map { record ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val url = resolveDownloadUrl(record) ?: return@withPermit null
                        AppUpdate(
                            name = record.displayName,
                            packageName = record.packageName,
                            version = record.versionName.ifBlank { record.versionCode.toString() },
                            oldVersion = "?",
                            versionCode = record.versionCode,
                            oldVersionCode = 0L,
                            source = CoolapkSource,
                            iconUri = normalizedIcon(record.icon).toUri(),
                            link = Link.Url(url, size = record.apkSize),
                            whatsNew = record.changeLog
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }
        AppLog.log(TAG, "酷安搜索：候选 ${hits.size} 个，命中 ${found.size} 个")
        emit(Result.success(found))
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "酷安搜索失败：${it.message}")
        emit(Result.success(emptyList()))
    }

    fun updates(apps: List<AppInstalled>) = flow {
        if (!prefs.useCoolapk.get()) {
            emit(emptyList())
            return@flow
        }
        val targets = apps.filter { !it.ignored && it.packageName.isNotBlank() }
            .let { list -> (list.filterNot { it.isSystem } + list.filter { it.isSystem }).take(UPDATE_LIMIT) }
        if (targets.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        val installed = targets.associate {
            it.packageName.lowercase(Locale.ROOT) to (it.versionCode to "0")
        }
        val remote = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
            retryIo { api.checkUpdates(installed) }
        }.orEmpty()
        val hits = targets.mapNotNull { local ->
            val record = remote[local.packageName.lowercase(Locale.ROOT)]
                ?: remote.entries.firstOrNull { it.key.equals(local.packageName, ignoreCase = true) }?.value
                ?: return@mapNotNull null
            if (!isValidRecord(record) || record.versionCode <= local.versionCode) return@mapNotNull null
            local to record
        }
        val semaphore = Semaphore(CONCURRENCY)
        val found = coroutineScope {
            hits.map { (local, record) ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val url = resolveDownloadUrl(record) ?: return@withPermit null
                        AppUpdate(
                            name = record.displayName.ifBlank { local.name },
                            packageName = local.packageName,
                            version = record.versionName.ifBlank { record.versionCode.toString() },
                            oldVersion = local.version,
                            versionCode = record.versionCode,
                            oldVersionCode = local.versionCode,
                            source = CoolapkSource,
                            iconUri = local.iconUri,
                            link = Link.Url(url, size = record.apkSize),
                            whatsNew = record.changeLog
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }
        AppLog.log(TAG, "酷安：查询 ${targets.size} 个应用，命中 ${found.size} 个")
        emit(found)
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "酷安更新检查失败：${it.message}")
        emit(emptyList())
    }

    private fun isValidRecord(record: CoolapkAppRecord): Boolean =
        record.packageName.isNotBlank() && record.versionCode > 0L && record.displayName.isNotBlank()

    private suspend fun resolveDownloadUrl(record: CoolapkAppRecord): String? {
        val url = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
            runCatching {
                retryIo { api.downloadUrl(record.appId, record.packageName, record.versionCode) }
            }.getOrNull()
        }.orEmpty().trim()
        if (url.isBlank()) return null
        return if (url.startsWith("http://")) url.replaceFirst("http://", "https://") else url
    }

    /** AppMarket 约定：pp.myapp.com 升 https，coolapk 自家图片域名可能只有 http。 */
    private fun normalizedIcon(url: String): String = when {
        url.startsWith("http://pp.myapp.com/") -> "https://" + url.removePrefix("http://")
        url.startsWith("//") -> "https:$url"
        else -> url
    }

    private suspend fun <T> retryIo(block: suspend () -> T): T {
        var last: Throwable? = null
        repeat(3) { index ->
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                last = t
                if (index < 2) delay(1_000L * (index + 1))
            }
        }
        throw last ?: IllegalStateException("酷安请求失败")
    }
}