package com.qm.updater.repository

import androidx.core.net.toUri
import com.app.market.data.remote.lsposed.LsposedApi
import com.app.market.data.remote.lsposed.LsposedAsset
import com.app.market.data.remote.lsposed.LsposedModule
import com.app.market.data.remote.lsposed.LsposedRelease
import com.app.market.data.remote.lsposed.latestStableRelease
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.LsposedSource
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
 * LSPosed 模块仓库来源（协议实现同步自 peacegm365/AppMarket 的 LsposedApi）。
 *
 * 仓库索引里模块名就是包名，搜索只需过滤索引；更新检查按已安装包名直查模块 JSON，
 * 取最新正式版（非草稿/非预发布且含 APK 附件）。不下载 APK 来解析 versionCode，
 * 只按 release tag 的版本名判断是否更高，避免更新扫描因下载模块 APK 而超时。
 */
class LsposedRepository internal constructor(
    private val api: LsposedApi,
    private val prefs: Prefs
) {
    companion object {
        private const val TAG = "LsposedRepository"
        private const val SEARCH_LIMIT = 10
        private const val UPDATE_LIMIT = 80
        private const val CONCURRENCY = 6
        private const val CHECK_BUDGET_MS = 9_000L
    }

    fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank || query.intent == SearchIntent.URL) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val needle = query.raw.trim().lowercase()
        val index = runCatching { api.searchIndex() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrElse {
                AppLog.log(TAG, "LSPosed 索引读取失败：${it.message}")
                emptyList()
            }
        val matches = index.mapNotNull { entry ->
            val haystack = listOf(entry.name, entry.description, entry.summary, entry.readmeExcerpt)
                .joinToString(" ").lowercase()
            if (needle !in haystack) return@mapNotNull null
            val score = when {
                entry.name.lowercase() == needle -> 4
                entry.name.lowercase().contains(needle) -> 3
                entry.description.lowercase().contains(needle) -> 2
                else -> 1
            }
            entry to score
        }.sortedWith(compareByDescending<Pair<com.app.market.data.remote.lsposed.LsposedSearchEntry, Int>> { it.second }
            .thenBy { it.first.name })
            .take(SEARCH_LIMIT)
        if (matches.isEmpty()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val gate = Semaphore(4)
        val found = coroutineScope {
            matches.map { (entry, _) ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        runCatching {
                            val module = api.module(entry.name) ?: return@runCatching null
                            val release = module.latestStableRelease() ?: return@runCatching null
                            val asset = pickApk(release) ?: return@runCatching null
                            val version = versionFromTag(release.tagName.ifBlank { release.name })
                            if (version.isBlank()) return@runCatching null
                            AppUpdate(
                                name = entry.name,
                                packageName = entry.name,
                                version = version,
                                oldVersion = "?",
                                versionCode = parsedVersionCode(version),
                                oldVersionCode = 0L,
                                source = LsposedSource,
                                iconUri = "".toUri(),
                                link = Link.Url(asset.preferredUrl, size = asset.size),
                                whatsNew = releaseSummary(release, module),
                                officialUrl = module.homepageUrl ?: module.sourceUrl.orEmpty()
                            )
                        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }
        AppLog.log(TAG, "LSPosed 搜索：候选 ${matches.size} 个，命中 ${found.size} 个")
        emit(Result.success(found))
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "LSPosed 搜索失败：${it.message}")
        emit(Result.success(emptyList()))
    }

    fun updates(apps: List<AppInstalled>) = flow {
        if (!prefs.useLsposed.get()) {
            emit(emptyList())
            return@flow
        }
        val targets = apps.filter { !it.ignored && it.packageName.isNotBlank() }
            .let { list -> (list.filterNot { it.isSystem } + list.filter { it.isSystem }).take(UPDATE_LIMIT) }
        if (targets.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        val repositoryPackages = runCatching { api.searchIndex().mapTo(HashSet()) { it.name } }
            .onFailure { if (it is CancellationException) throw it }
            .getOrElse {
                AppLog.log(TAG, "LSPosed 索引读取失败：${it.message}")
                emptySet()
            }
        val modules = targets.filter { it.packageName in repositoryPackages }
        if (modules.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        val deadline = Clock.System.now().toEpochMilliseconds() + CHECK_BUDGET_MS
        val gate = Semaphore(CONCURRENCY)
        val found = coroutineScope {
            modules.map { local ->
                async(Dispatchers.IO) {
                    if (Clock.System.now().toEpochMilliseconds() > deadline) return@async null
                    gate.withPermit {
                        if (Clock.System.now().toEpochMilliseconds() > deadline) return@withPermit null
                        runCatching { checkOne(local) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }
        AppLog.log(TAG, "LSPosed：查询 ${modules.size} 个模块，命中 ${found.size} 个")
        emit(found)
    }.flowOn(Dispatchers.IO).catch {
        if (it is CancellationException) throw it
        AppLog.log(TAG, "LSPosed 更新检查失败：${it.message}")
        emit(emptyList())
    }

    private suspend fun checkOne(local: AppInstalled): AppUpdate? {
        val module = api.module(local.packageName) ?: return null
        val release = module.latestStableRelease() ?: return null
        val asset = pickApk(release) ?: return null
        val version = versionFromTag(release.tagName.ifBlank { release.name })
        if (version.isBlank() || !isNewer(version, local.version)) return null
        return AppUpdate(
            name = local.name,
            packageName = local.packageName,
            version = version,
            oldVersion = local.version,
            versionCode = local.versionCode + 1,
            oldVersionCode = local.versionCode,
            source = LsposedSource,
            iconUri = local.iconUri,
            link = Link.Url(asset.preferredUrl, size = asset.size),
            whatsNew = releaseSummary(release, module),
            officialUrl = module.homepageUrl ?: module.sourceUrl.orEmpty()
        )
    }

    private fun pickApk(release: LsposedRelease): LsposedAsset? {
        val usable = release.releaseAssets.filter { it.isApk && it.preferredUrl.startsWith("http") }
        if (usable.isEmpty()) return null
        return usable.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
            ?: usable.firstOrNull { !it.name.contains("x86", ignoreCase = true) }
            ?: usable.first()
    }

    private fun versionFromTag(raw: String): String {
        val tag = raw.trim().removePrefix("release/").removePrefix("v").removePrefix("V")
        return tag.trim()
    }

    private fun parsedVersionCode(version: String): Long {
        val digits = version.filter { it.isDigit() }.take(9)
        return digits.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
    }

    private fun isNewer(remote: String, local: String): Boolean {
        if (local.isBlank() || local == "?") return true
        return runCatching {
            Version(filterVersionTag(remote)) > Version(filterVersionTag(local))
        }.getOrDefault(false)
    }

    private fun releaseSummary(release: LsposedRelease, module: LsposedModule): String =
        stripHtml(release.descriptionHTML).ifBlank { module.summary.ifBlank { module.description } }

    private fun stripHtml(raw: String): String =
        raw.replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
}