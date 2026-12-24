package com.qm.updater.repository

import androidx.core.net.toUri
import com.app.market.data.remote.box7723.Box7723Api
import com.app.market.domain.model.market.MarketAppInfo
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Box7723Source
import com.qm.updater.data.ui.Link
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.util.AppLog
import com.qm.updater.util.filterVersionTag
import io.github.g00fy2.versioncompare.Version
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
import kotlin.time.Clock

/**
 * 7723 游戏盒来源（协议实现同步自 peacegm365/AppMarket 的 Box7723Api）。
 *
 * 7723 没有独立更新接口，列表项也只带占位包名，必须进入详情页解析真实包名与版本。
 * 因此搜索/更新都严格限量、限并发并设置软截止时间；主要覆盖游戏类应用。
 */
class Box7723Repository internal constructor(
    private val api: Box7723Api,
    private val prefs: Prefs
) {
    companion object {
        private const val TAG = "Box7723Repository"
        private const val SEARCH_LIMIT = 6
        private const val UPDATE_LIMIT = 100
        private const val CONCURRENCY = 6
        private const val CHECK_BUDGET_MS = 10_000L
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
                AppLog.log(TAG, "7723 搜索失败：${it.message}")
                emptyList()
            }
            .filter { it.displayName.isNotBlank() }
            .take(SEARCH_LIMIT)
        if (hits.isEmpty()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val gate = Semaphore(3)
        val found = coroutineScope {
            hits.map { item ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        runCatching {
                            val detail = api.appDetail(item.appId).app
                            if (!isRealPackage(detail.packageName) || detail.displayName.isBlank()) {
                                return@runCatching null
                            }
                            val meta = api.downloadMeta(detail)
                            if (meta.url.isBlank()) return@runCatching null
                            AppUpdate(
                                name = meta.displayName.ifBlank { detail.displayName },
                                packageName = detail.packageName,
                                version = meta.versionName.ifBlank { detail.versionName },
                                oldVersion = "?",
                                versionCode = 1L,
                                oldVersionCode = 0L,
                                source = Box7723Source,
                                iconUri = meta.icon.ifBlank { detail.icon }.toUri(),
                                link = Link.Url(meta.url, size = meta.size),
                                whatsNew = detail.changeLog
                            )
                        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }
        AppLog.log(TAG, "7723 搜索：候选 ${hits.size} 个，命中 ${found.size} 个")
        emit(Result.success(found))
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "7723 搜索失败：${it.message}")
        emit(Result.success(emptyList()))
    }

    fun updates(apps: List<AppInstalled>) = flow {
        if (!prefs.useBox7723.get()) {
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
        val gate = Semaphore(CONCURRENCY)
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
        AppLog.log(TAG, "7723：查询 ${targets.size} 个应用，命中 ${found.size} 个，失败 $failed 个" +
            errors.entries.maxByOrNull { it.value }?.let { "（主要错误：${it.key} ×${it.value}）" }.orEmpty())
        emit(found)
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "7723 更新检查失败：${it.message}")
        emit(emptyList())
    }

    private suspend fun checkOne(local: AppInstalled, deadline: Long): AppUpdate? {
        // 7723 的搜索索引只有应用名，不索引包名；用包名搜会返回无关热门游戏。
        // 先按本机显示名搜索候选，再进详情页核对真实包名。
        val keyword = local.name.trim().ifBlank { local.packageName }
        val candidates = api.search(keyword, 0).items.take(10)
        for (item in candidates) {
            if (Clock.System.now().toEpochMilliseconds() > deadline) return null
            val detail = runCatching { api.appDetail(item.appId).app }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: continue
            if (!detail.packageName.equals(local.packageName, ignoreCase = true)) continue
            if (!isNewerVersion(detail.versionName, local.version)) return null
            val meta = runCatching { api.downloadMeta(detail) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return null
            if (meta.url.isBlank()) return null
            return AppUpdate(
                name = detail.displayName.ifBlank { local.name },
                packageName = local.packageName,
                version = detail.versionName,
                oldVersion = local.version,
                versionCode = local.versionCode + 1,
                oldVersionCode = local.versionCode,
                source = Box7723Source,
                iconUri = local.iconUri,
                link = Link.Url(meta.url, size = meta.size),
                whatsNew = detail.changeLog
            )
        }
        return null
    }

    private fun isRealPackage(packageName: String): Boolean {
        val pkg = packageName.trim()
        return pkg.contains('.') && !pkg.startsWith("com.box7723.app")
    }

    private fun isNewerVersion(remote: String, local: String): Boolean {
        if (remote.isBlank()) return false
        if (local.isBlank() || local == "?") return true
        return runCatching {
            Version(filterVersionTag(remote)) > Version(filterVersionTag(local))
        }.getOrDefault(false)
    }
}