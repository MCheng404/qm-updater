package com.qm.updater.repository

import android.util.Log
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.OfficialSource
import com.qm.updater.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.util.Locale

/**
 * 跨源搜索（现代化重写）。
 *
 * 相比旧实现的改进：
 *  1. **查询规范化**（[SearchQuery]）：Unicode NFKC、大小写折叠、空白折叠，
 *     并把查询拆成包名 / 分词 / 紧凑形式多个视图，全角字符、多余空格都能正确命中。
 *  2. **结构化并发**：每个来源在独立协程中并行执行，单独计时超时（互不阻塞），
 *     collector 取消时自动取消全部子任务，不再依赖 `merge()` + 槽位数组。
 *  3. **增量聚合器**（[SearchAggregator]）：谁先回来谁先展示；跨源按包名去重时
 *     依次比较版本号 → 是否带 SHA-256 摘要 → 来源可信度；仅当结果真正变化才重新发射。
 *  4. **更细的相关度排序**（[SearchQuery.relevance]）：精确包名 / 精确名称 / 前缀 /
 *     包名分段 / 词首 / 包含 / 全词命中 / 子序列模糊匹配，逐级降权。
 *  5. **短期结果缓存**：相同查询 + 相同来源组合在短时间内再次搜索时先秒出缓存结果，
 *     随后仍会拉取网络并用新结果覆盖（离线/弱网回退也受益）。
 */
class SearchRepository(
    private val apkMirrorRepository: ApkMirrorRepository,
    private val fdroidRepository: FdroidRepository,
    private val izzyRepository: FdroidRepository,
    private val aptoideRepository: AptoideRepository,
    private val gitHubRepository: GitHubRepository,
    private val apkPureRepository: ApkPureRepository,
    private val gitLabRepository: GitLabRepository,
    private val playRepository: PlayRepository,
    private val officialSiteRepository: OfficialSiteRepository,
    private val prefs: Prefs,
    private val extensionRepository: SourceExtensionRepository
) {

    companion object {
        private const val TAG = "SearchRepository"
        private const val SOURCE_DEADLINE_MS = 25_000L
        private const val CACHE_CAPACITY = 16
    }

    /** 近期查询结果缓存（LRU，按「规范化查询 + 启用的来源集合」区分）。 */
    private val cache = object : LinkedHashMap<String, List<AppUpdate>>(CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<AppUpdate>>?): Boolean =
            size > CACHE_CAPACITY
    }

    private data class SourceTask(val name: String, val flow: Flow<Result<List<AppUpdate>>>)

    private data class SourceOutcome(val name: String, val result: Result<List<AppUpdate>>)

    fun search(text: String): Flow<Result<List<AppUpdate>>> = channelFlow {
        val query = SearchQuery.parse(text)
        if (query.isBlank) {
            send(Result.success(emptyList()))
            return@channelFlow
        }

        val tasks = buildList {
            if (prefs.useApkMirror.get()) add(SourceTask("ApkMirror", apkMirrorRepository.search(query.raw)))
            if (prefs.useFdroid.get()) add(SourceTask("F-Droid", fdroidRepository.search(query.raw)))
            if (prefs.useIzzy.get()) add(SourceTask("IzzyOnDroid", izzyRepository.search(query.raw)))
            if (prefs.useAptoide.get()) add(SourceTask("Aptoide", aptoideRepository.search(query.raw)))
            if (prefs.useGitHub.get()) add(SourceTask("GitHub", gitHubRepository.search(query.raw)))
            if (prefs.useApkPure.get()) add(SourceTask("APKPure", apkPureRepository.search(query.raw)))
            if (prefs.useGitLab.get()) add(SourceTask("GitLab", gitLabRepository.search(query.raw)))
            if (prefs.usePlay.get()) add(SourceTask("Play", playRepository.search(query.raw)))
            if (prefs.useOfficial.get()) add(SourceTask("Official", officialSiteRepository.search(query.raw)))
            // 扩展源结果同样并行参与搜索；任务名带 updatedAt，刷新扩展后自动错开缓存。
            extensionRepository.extensions().value
                .filter { it.enabled }
                .forEach { extension ->
                    add(
                        SourceTask(
                            "Ext:${extension.id}@${extension.updatedAt}",
                            extensionRepository.search(extension, query.raw)
                        )
                    )
                }
        }

        if (tasks.isEmpty()) {
            send(Result.success(emptyList()))
            return@channelFlow
        }

        val cacheKey = query.normalized + "|" + tasks.joinToString(",") { it.name }
        synchronized(cache) { cache[cacheKey] }?.let { cached ->
            // 缓存命中：先把上次的结果立即交给界面，随后继续网络刷新
            send(Result.success(cached))
        }

        val aggregator = SearchAggregator(query, tasks.size)
        val outcomes = Channel<SourceOutcome>(Channel.UNLIMITED)

        tasks.forEach { task ->
            launch(Dispatchers.IO) {
                val result = try {
                    withTimeoutOrNull(SOURCE_DEADLINE_MS) { task.flow.collectLatestResult() }
                        ?: run {
                            Log.w(TAG, "源 ${task.name} 超时（${SOURCE_DEADLINE_MS}ms），已跳过。")
                            Result.success(emptyList())
                        }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Log.e(TAG, "源 ${task.name} 异常，已跳过。", t)
                    Result.failure(t)
                }
                outcomes.send(SourceOutcome(task.name, result))
            }
        }

        repeat(tasks.size) {
            val outcome = outcomes.receive()
            val emission = aggregator.record(outcome.name, outcome.result) ?: return@repeat
            when (emission) {
                is SearchEmission.Results -> {
                    if (emission.settled) {
                        synchronized(cache) { cache[cacheKey] = emission.updates }
                    }
                    send(Result.success(emission.updates))
                }

                is SearchEmission.Error -> send(Result.failure(emission.cause))
            }
        }
    }.catch {
        // channelFlow 内部已逐源捕获异常；能走到这里的是下游/未知异常
        Log.e(TAG, "搜索失败。", it)
        emit(Result.failure(it))
    }
}

/** 收集一个来源的流并取最后一次发射（部分来源会先给缓存再给网络结果）。 */
private suspend fun Flow<Result<List<AppUpdate>>>.collectLatestResult(): Result<List<AppUpdate>> {
    var latest: Result<List<AppUpdate>>? = null
    collect { latest = it }
    return latest ?: Result.success(emptyList())
}

/** 搜索查询的规范化表示与相关度评分（纯函数，便于单元测试）。 */
internal class SearchQuery private constructor(
    /** 用户原始输入（trim 后），用于请求各来源接口。 */
    val raw: String,
    /** NFKC + 小写 + 空白折叠后的规范形式。 */
    val normalized: String,
    /** 去掉全部空白后的紧凑形式，用于比对包名。 */
    val compact: String,
    /** 按空格与常见分隔符切出的词元。 */
    val tokens: List<String>,
    /** 输入看起来是否像一个 Android 包名（如 com.tencent.mm）。 */
    val packageLike: Boolean
) {
    val isBlank: Boolean get() = normalized.isEmpty()

    fun relevance(update: AppUpdate): Int =
        relevance(update.name, update.packageName, update.searchKeywords)

    /**
     * 通用相关度评分：已安装应用、更新列表、在线来源结果共用同一套匹配规则，
     * 保证不同搜索范围下的排序与命中行为一致。
     */
    fun relevance(name: String, packageName: String, keywords: String = ""): Int {
        if (isBlank) return 0
        val pkg = packageName.lowercase(Locale.ROOT)
        val nameLower = name.lowercase(Locale.ROOT)
        val keywordsLower = keywords.lowercase(Locale.ROOT)
        val n = normalized
        val c = compact

        // 1. 精确命中
        if (pkg == c || pkg == n) return 1200
        if (nameLower == n) return 1100
        if (keywordsLower.isNotBlank()) {
            val keywordTerms = keywordsLower.split(' ', '|', ',', ';').filter { it.isNotEmpty() }
            if (keywordTerms.any { it == n || it == c }) return 1080
        }
        // 2. 前缀命中
        if (pkg.startsWith(c)) return 1000
        if (nameLower.startsWith(n)) return 900
        // 3. 包名分段 / 名称词首
        val pkgSegments = pkg.split('.')
        if (pkgSegments.any { it == c }) return 880
        if (pkgSegments.any { it.startsWith(c) }) return 850
        val nameWords = nameLower.split(' ', '-', '_', '.', '(', ')', '·').filter { it.isNotEmpty() }
        if (nameWords.any { it.startsWith(n) }) return 800
        // 4. 包含命中
        if (pkg.contains(c)) return 700
        if (nameLower.contains(n)) return 650
        if (keywordsLower.isNotBlank() && keywordsLower.contains(n)) return 640
        // 5. 多词元命中：全部命中 > 部分命中
        // 忽略单字符词元，避免 "7.1.0" 这类版本号里的 "0" 命中所有含 0 的条目造成噪声。
        val meaningfulTokens = tokens.filter { it.length >= 2 }
        if (meaningfulTokens.size > 1) {
            val haystack = "$nameLower $pkg $keywordsLower"
            val matched = meaningfulTokens.count { haystack.contains(it) }
            if (matched == meaningfulTokens.size) return 600
            if (matched > 0) return 300 + matched * 40
        }
        // 6. 子序列模糊匹配（仅 >= 3 字符，避免大量噪声）
        if (n.length >= 3 && (isSubsequence(n, nameLower) || isSubsequence(c, pkg) || isSubsequence(n, keywordsLower))) return 200
        return 0
    }

    companion object {
        private val PACKAGE_LIKE = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
        private val WHITESPACE = Regex("\\s+")
        private val TOKEN_SPLIT = Regex("[\\s._\\-/:]+")

        fun parse(text: String): SearchQuery {
            val raw = text.trim()
            if (raw.isEmpty()) return SearchQuery(raw, "", "", emptyList(), false)
            val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC)
                .lowercase(Locale.ROOT)
                .replace(WHITESPACE, " ")
                .trim()
            val compact = normalized.filterNot { it.isWhitespace() }
            val tokens = normalized.split(TOKEN_SPLIT)
                .filter { it.isNotBlank() }
                .distinct()
                .take(8)
            return SearchQuery(raw, normalized, compact, tokens, PACKAGE_LIKE.matches(compact))
        }

        private fun isSubsequence(needle: String, haystack: String): Boolean {
            if (needle.isEmpty()) return true
            var i = 0
            for (ch in haystack) {
                if (ch == needle[i] && ++i == needle.length) return true
            }
            return false
        }
    }
}

private sealed interface SearchEmission {
    data class Results(val updates: List<AppUpdate>, val settled: Boolean) : SearchEmission
    data class Error(val cause: Throwable) : SearchEmission
}

/**
 * 增量结果聚合器：每收到一个来源的结果就重新合并、去重、排序；
 * 结果与上次相同则不产生发射，避免无意义的 UI 刷新。
 */
private class SearchAggregator(
    private val query: SearchQuery,
    private val sourceCount: Int
) {
    private val bySource = HashMap<String, List<AppUpdate>>(sourceCount)
    private var firstError: Throwable? = null
    private var lastEmitted: List<AppUpdate>? = null

    fun record(sourceName: String, result: Result<List<AppUpdate>>): SearchEmission? {
        result.onSuccess { bySource[sourceName] = it }.onFailure { error ->
            if (firstError == null) firstError = error
            bySource[sourceName] = emptyList()
        }
        val settled = bySource.size == sourceCount
        val merged = merge()

        if (merged.isEmpty()) {
            if (settled) {
                val error = firstError
                return if (error != null) SearchEmission.Error(error) else SearchEmission.Results(emptyList(), true)
            }
            return null
        }
        if (merged == lastEmitted) return null
        lastEmitted = merged
        return SearchEmission.Results(merged, settled)
    }

    private fun merge(): List<AppUpdate> {
        val best = LinkedHashMap<String, AppUpdate>()
        for (list in bySource.values) {
            for (candidate in list) {
                val current = best[candidate.packageName]
                if (current == null || isBetter(candidate, current)) {
                    best[candidate.packageName] = candidate
                }
            }
        }
        return best.values.sortedWith(
            compareByDescending<AppUpdate> { query.relevance(it) }
                .thenByDescending { it.versionCode }
                .thenByDescending { it.sha256.isNotBlank() }
                .thenByDescending { sourcePriority(it.source.name) }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.packageName }
        )
    }

    private fun isBetter(candidate: AppUpdate, current: AppUpdate): Boolean {
        // 官网直链来自软件官方页面，可信度高于第三方镜像/商店；同包名时优先保留官网条目
        val candidateOfficial = candidate.source.name == OfficialSource.name
        val currentOfficial = current.source.name == OfficialSource.name
        if (candidateOfficial != currentOfficial) return candidateOfficial
        return when {
            candidate.versionCode != current.versionCode -> candidate.versionCode > current.versionCode
            candidate.sha256.isNotBlank() != current.sha256.isNotBlank() -> candidate.sha256.isNotBlank()
            else -> sourcePriority(candidate.source.name) > sourcePriority(current.source.name)
        }
    }

    private fun sourcePriority(sourceName: String): Int = when (sourceName.lowercase(Locale.ROOT)) {
        "official site" -> 9
        "github" -> 8
        "f-droid" -> 7
        "izzyondroid", "izzy" -> 6
        "play" -> 5
        "aptoide" -> 4
        "apkpure" -> 3
        "gitlab" -> 2
        "apkmirror" -> 1
        else -> 0
    }
}