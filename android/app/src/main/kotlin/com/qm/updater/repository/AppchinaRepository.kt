package com.qm.updater.repository

import androidx.core.net.toUri
import com.app.market.data.remote.appchina.AppchinaApi
import com.app.market.domain.exception.MarketException
import com.app.market.domain.model.market.MarketAppInfo
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.AppchinaSource
import com.qm.updater.data.ui.Link
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.util.AppLog
import io.github.g00fy2.versioncompare.Version
import com.qm.updater.util.filterVersionTag
import kotlinx.coroutines.CancellationException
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
import kotlin.time.Clock

/**
 * 应用汇来源（协议实现同步自 peacegm365/AppMarket 的 AppchinaApi）。
 *
 * 应用汇没有批量更新接口，只能按包名逐个搜索再读取详情页解析直链：
 * 因此沿用 AppMarket 的「限流并发 + 软截止时间」策略，超时的条目直接跳过，
 * 保证不会拖垮整轮更新扫描。
 */
class AppchinaRepository internal constructor(
    private val api: AppchinaApi,
    private val prefs: Prefs
) {
    companion object {
        private const val TAG = "AppchinaRepository"
        private const val SEARCH_LIMIT = 8
        private const val UPDATE_LIMIT = 120
        private const val SEARCH_CONCURRENCY = 3
        private const val UPDATE_CONCURRENCY = 12
        private const val CHECK_BUDGET_MS = 12_000L
    }

    fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank || query.intent == SearchIntent.URL) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val hits = runCatching { api.search(query.raw, 0).items }
            .onFailure { if (it is CancellationException) throw it }
            .getOrElse {
                AppLog.log(TAG, "应用汇搜索失败：${it.message}")
                emptyList()
            }
            .filter { it.packageName.isNotBlank() && it.displayName.isNotBlank() && !it.isAd }
            .take(SEARCH_LIMIT)
        if (hits.isEmpty()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val semaphore = Semaphore(SEARCH_CONCURRENCY)
        val found = coroutineScope {
            hits.map { item ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val meta = runCatching { api.downloadMeta(item) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull() ?: return@withPermit null
                        if (meta.packageName.isBlank() || meta.url.isBlank()) return@withPermit null
                        AppUpdate(
                            name = meta.displayName.ifBlank { item.displayName },
                            packageName = meta.packageName,
                            version = meta.versionName.ifBlank {
                                meta.versionCode.takeIf { it > 0L }?.toString() ?: "?"
                            },
                            oldVersion = "?",
                            versionCode = meta.versionCode,
                            oldVersionCode = 0L,
                            source = AppchinaSource,
                            iconUri = meta.icon.ifBlank { item.icon }.toUri(),
                            link = Link.Url(meta.url, size = meta.size),
                            whatsNew = meta.changeLog
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }
        AppLog.log(TAG, "应用汇搜索：候选 ${hits.size} 个，命中 ${found.size} 个")
        emit(Result.success(found))
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "应用汇搜索失败：${it.message}")
        emit(Result.success(emptyList()))
    }

    fun updates(apps: List<AppInstalled>) = flow {
        if (!prefs.useAppchina.get()) {
            emit(emptyList())
            return@flow
        }
        val targets = apps.filter { !it.ignored && it.packageName.isNotBlank() }
            .let { list -> (list.filterNot { it.isSystem } + list.filter { it.isSystem }).take(UPDATE_LIMIT) }
        if (targets.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        val deadline = Clock.System.now().toEpochMilliseconds() + CHECK_BUDGET_MS
        val gate = Semaphore(UPDATE_CONCURRENCY)
        val errors = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val found = coroutineScope {
            targets.map { local ->
                async(Dispatchers.IO) {
                    if (Clock.System.now().toEpochMilliseconds() > deadline) return@async null
                    gate.withPermit {
                        if (Clock.System.now().toEpochMilliseconds() > deadline) return@withPermit null
                        runCatching { checkOne(local, deadline) }
                            .onFailure {
                                if (it is CancellationException) throw it
                                val key = (it.message ?: it::class.simpleName ?: "未知错误").take(80)
                                errors.merge(key, 1, Int::plus)
                            }
                            .getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val failed = errors.values.sum()
        AppLog.log(TAG, "应用汇：查询 ${targets.size} 个应用，命中 ${found.size} 个，失败 $failed 个" +
            errors.entries.maxByOrNull { it.value }?.let { "（主要错误：${it.key} ×${it.value}）" }.orEmpty())
        emit(found)
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "应用汇更新检查失败：${it.message}")
        emit(emptyList())
    }

    private suspend fun checkOne(local: AppInstalled, deadline: Long): AppUpdate? {
        val candidate = api.search(local.packageName, 0).items.firstOrNull {
            !it.isAd && it.packageName.equals(local.packageName, ignoreCase = true)
        } ?: return null
        if (candidate.versionCode > 0L && candidate.versionCode <= local.versionCode) return null
        if (Clock.System.now().toEpochMilliseconds() > deadline) return null
        // 详情页同时给出真实版本名、versionCode、更新日志与下载直链。
        val meta = runCatching { api.downloadMeta(candidate) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull() ?: return null
        if (meta.url.isBlank() || meta.packageName.isBlank()) return null
        if (!meta.packageName.equals(local.packageName, ignoreCase = true)) return null
        if (meta.versionCode > 0L && meta.versionCode <= local.versionCode) {
            val versionName = meta.versionName.trim()
            val newer = versionName.isNotEmpty() && runCatching {
                Version(filterVersionTag(versionName)) > Version(filterVersionTag(local.version))
            }.getOrDefault(false)
            if (!newer) return null
        }
        return AppUpdate(
            name = meta.displayName.ifBlank { local.name },
            packageName = local.packageName,
            version = meta.versionName.ifBlank { meta.versionCode.toString() },
            oldVersion = local.version,
            versionCode = maxOf(meta.versionCode, local.versionCode + 1),
            oldVersionCode = local.versionCode,
            source = AppchinaSource,
            iconUri = local.iconUri,
            link = Link.Url(meta.url, size = meta.size),
            whatsNew = meta.changeLog
        )
    }
}