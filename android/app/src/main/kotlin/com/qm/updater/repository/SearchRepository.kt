package com.qm.updater.repository

import android.util.Log
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.OfficialSource
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.search.SearchText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * 跨源搜索（完整重构）。
 *
 * 管线：输入识别（[SearchQuery] → URL / 包名 / 关键词，商店链接自动转包名）→ 按意图路由来源 →
 * 每源独立协程并行 + 超时 → 增量聚合去重（[SearchAggregator]）→ LRU + TTL 缓存。
 *
 * 关键改进：
 *  1. 输入识别统一收口到 [SearchQuery]，各来源/官网/本地过滤共用同一份归一化与意图。
 *  2. URL 查询只走官网源与扩展源，避免把网址原样发给所有应用商店造成无意义请求与超时。
 *  3. 去重不再只看 `packageName`：使用稳定身份键（真实包名+名称；占位包名按来源+名称隔离），
 *     来源优先级按任务名显式映射（F-Droid (Main) / IzzyOnDroid / Tencent 等不再落到 0）。
 *  4. 来源结果顺序与网络到达顺序无关，保证同一组结果稳定排序。
 *  5. 缓存带 5 分钟 TTL；过期结果不会先闪一下再刷新。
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
	private val tencentRepository: TencentRepository,
	private val vivoRepository: VivoRepository,
	private val xiaomiRepository: XiaomiRepository,
	private val coolapkRepository: CoolapkRepository,
	private val appchinaRepository: AppchinaRepository,
	private val box7723Repository: Box7723Repository,
	private val lsposedRepository: LsposedRepository,
	private val officialSiteRepository: OfficialSiteRepository,
	private val prefs: Prefs,
	private val extensionRepository: SourceExtensionRepository,
	private val appsRepository: AppsRepository
) {

	companion object {
		private const val TAG = "SearchRepository"
		private const val SOURCE_DEADLINE_MS = 25_000L
		private const val CACHE_CAPACITY = 16
		private const val CACHE_TTL_MS = 5 * 60 * 1000L
	}

	private data class CacheEntry(val updates: List<AppUpdate>, val at: Long)

	/** 近期查询结果缓存（LRU，按「规范化查询 + 意图 + 启用的来源集合」区分，带 TTL）。 */
	private val cache = object : LinkedHashMap<String, CacheEntry>(CACHE_CAPACITY, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
			size > CACHE_CAPACITY
	}

	private data class SourceTask(val name: String, val flow: Flow<Result<List<AppUpdate>>>)

	private data class SourceOutcome(val name: String, val result: Result<List<AppUpdate>>)

	fun search(text: String): Flow<Result<List<AppUpdate>>> = channelFlow {
		val parsed = SearchQuery.parse(text)
		if (parsed.isBlank) {
			send(Result.success(emptyList()))
			return@channelFlow
		}
		// 应用商店详情页链接（Play / F-Droid / 小米 / APKPure）直接识别为包名查询，
		// 避免把整段网址丢给各商店导致全部无结果。
		val query = parsed.storePackage?.let { SearchQuery.parse(it) } ?: parsed

		// 搜索源总开关：关闭后不发起任何在线查询（含扩展源）。
		if (!prefs.searchEnabled.get()) {
			send(Result.success(emptyList()))
			return@channelFlow
		}

		val tasks = buildList {
			if (query.intent == SearchIntent.URL) {
				// 网址/域名：只有官网源能解析页面直链；扩展源仍允许自行处理任意输入。
				if (prefs.searchUseOfficial.get()) {
					add(SourceTask("Official", officialSiteRepository.search(query.raw)))
				}
			} else {
				if (prefs.searchUseApkMirror.get()) add(SourceTask("ApkMirror", apkMirrorRepository.search(query.raw)))
				if (prefs.searchUseFdroid.get()) add(SourceTask("F-Droid", fdroidRepository.search(query.raw)))
				if (prefs.searchUseIzzy.get()) add(SourceTask("IzzyOnDroid", izzyRepository.search(query.raw)))
				if (prefs.searchUseAptoide.get()) add(SourceTask("Aptoide", aptoideRepository.search(query.raw)))
				if (prefs.searchUseGitHub.get()) add(SourceTask("GitHub", gitHubRepository.search(query.raw)))
				if (prefs.searchUseApkPure.get()) add(SourceTask("APKPure", apkPureRepository.search(query.raw)))
				if (prefs.searchUseGitLab.get()) add(SourceTask("GitLab", gitLabRepository.search(query.raw)))
				if (prefs.searchUsePlay.get()) add(SourceTask("Play", playRepository.search(query.raw)))
				if (prefs.searchUseTencent.get()) add(SourceTask("Tencent", tencentRepository.search(query.raw)))
				if (prefs.searchUseVivo.get()) add(SourceTask("Vivo", vivoRepository.search(query.raw)))
				if (prefs.searchUseXiaomi.get()) add(SourceTask("Xiaomi", xiaomiRepository.search(query.raw)))
				if (prefs.searchUseCoolapk.get()) add(SourceTask("Coolapk", coolapkRepository.search(query.raw)))
				if (prefs.searchUseAppchina.get()) add(SourceTask("Appchina", appchinaRepository.search(query.raw)))
				if (prefs.searchUseBox7723.get()) add(SourceTask("7723", box7723Repository.search(query.raw)))
				if (prefs.searchUseLsposed.get()) add(SourceTask("LSPosed", lsposedRepository.search(query.raw)))
				if (prefs.searchUseOfficial.get()) add(SourceTask("Official", officialSiteRepository.search(query.raw)))
			}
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

		val cacheKey = query.normalized + "|" + query.intent.name + "|" + tasks.joinToString(",") { it.name }
		// 已安装版本索引：在线来源只给远端版本，按包名回填本机版本后才能展示「旧版本 → 新版本」。
		// 应用清单本身有 60s TTL 缓存，这里额外只读一次，不会追加跨进程查询。
		val installed = withContext(Dispatchers.IO) {
			runCatching { appsRepository.installedVersions() }.getOrDefault(emptyMap())
		}
		val now = System.currentTimeMillis()
		val cached = synchronized(cache) {
			val entry = cache[cacheKey] ?: return@synchronized null
			if (now - entry.at <= CACHE_TTL_MS) entry.updates else {
				cache.remove(cacheKey)
				null
			}
		}
		if (cached != null) {
			// 缓存命中：先把未过期结果立即交给界面，随后继续网络刷新
			send(Result.success(backfillInstalled(cached, installed)))
		}

		val aggregator = SearchAggregator(query, tasks.map { it.name })
		val outcomes = Channel<SourceOutcome>(Channel.UNLIMITED)

		tasks.forEach { task ->
			launch(Dispatchers.IO) {
				var sent = false
				try {
					val result = try {
						withTimeoutOrNull(SOURCE_DEADLINE_MS) { task.flow.collectLatestResult() }
							?: run {
								Log.w(TAG, "源 ${task.name} 超时（${SOURCE_DEADLINE_MS}ms），已跳过。")
								Result.success(emptyList())
							}
					} catch (cancelled: CancellationException) {
						// 只有父协程真的被取消才向上抛；源内部自带超时等「外来」取消
						// 必须当作该源失败处理，否则这个任务永远不会回填槽位。
						if (!isActive) throw cancelled
						Log.w(TAG, "源 ${task.name} 被取消，已跳过。", cancelled)
						Result.failure(cancelled)
					} catch (t: Throwable) {
						Log.e(TAG, "源 ${task.name} 异常，已跳过。", t)
						Result.failure(t)
					}
					outcomes.send(SourceOutcome(task.name, result))
					sent = true
				} finally {
					// 每个任务必须**恰好**回填一个槽位：少一个，下面的 repeat() 就会永远
					// 等在 receive() 上，搜索永远停在 Loading、searchJob 也永不结束。
					if (!sent) {
						runCatching {
							outcomes.send(
								SourceOutcome(
									task.name,
									Result.failure(CancellationException("源 ${task.name} 未返回结果"))
								)
							)
						}
					}
				}
			}
		}

		repeat(tasks.size) {
			val outcome = outcomes.receive()
			val emission = aggregator.record(outcome.name, outcome.result) ?: return@repeat
			when (emission) {
				is SearchEmission.Results -> {
					val updates = backfillInstalled(emission.updates, installed)
					if (emission.settled) {
						synchronized(cache) { cache[cacheKey] = CacheEntry(updates, System.currentTimeMillis()) }
					}
					send(Result.success(updates))
				}

				is SearchEmission.Error -> send(Result.failure(emission.cause))
			}
		}
	}.catch {
		// channelFlow 内部已逐源捕获异常；能走到这里的是下游/未知异常
		Log.e(TAG, "搜索失败。", it)
		emit(Result.failure(it))
	}

	/**
	 * 用本机已安装版本回填在线搜索结果的「旧版本」字段。
	 *
	 * 在线来源（APKPure / Aptoide / F-Droid 等）在搜索阶段只拿到远端版本，构造
	 * [AppUpdate] 时把 `oldVersion` 写成了占位符 `?`（或空串）。这里按包名查本机
	 * 已安装应用，把真实版本名与 versionCode 填回去；未安装的应用（或包名只是
	 * 占位符的条目）保持原样。
	 */
	private fun backfillInstalled(
		updates: List<AppUpdate>,
		installed: Map<String, AppsRepository.InstalledVersion>
	): List<AppUpdate> {
		if (installed.isEmpty()) return updates
		var changed = false
		val result = updates.map { update ->
			val local = installed[update.packageName] ?: return@map update
			val missingOld = update.oldVersion.isBlank() || update.oldVersion == "?"
			if (!missingOld) return@map update
			changed = true
			update.copy(
				oldVersion = local.version.ifBlank { "?" },
				oldVersionCode = local.versionCode
			)
		}
		return if (changed) result else updates
	}
}

/** 收集一个来源的流并取最后一次发射（部分来源会先给缓存再给网络结果）。 */
private suspend fun Flow<Result<List<AppUpdate>>>.collectLatestResult(): Result<List<AppUpdate>> {
	var latest: Result<List<AppUpdate>>? = null
	collect { latest = it }
	return latest ?: Result.success(emptyList())
}

private sealed interface SearchEmission {
	data class Results(val updates: List<AppUpdate>, val settled: Boolean) : SearchEmission
	data class Error(val cause: Throwable) : SearchEmission
}

/**
 * 搜索结果身份识别。
 *
 * 真实包名作为主键，同一应用在不同来源的展示名略有差异时也能合并；
 * 占位包名（空包名、`official.` 占位、商店列表里的非包名项）按来源 + 名称/官网隔离，
 * 防止多个未知包名的条目被错误折叠成一个。
 */
internal object SearchIdentity {
	fun isPlaceholderPackage(packageName: String): Boolean {
		val pkg = packageName.trim()
		if (pkg.isEmpty()) return true
		val lower = pkg.lowercase(Locale.ROOT)
		if (lower.startsWith("official.")) return true
		if (lower == "unknown" || lower == "null" || lower == "apk" || lower == "app") return true
		if (lower.startsWith("unknown.") || lower.startsWith("apkmirror.") || lower.startsWith("placeholder.")) return true
		// 包名里带空格/斜杠/开发者名等明显不是合法包名的内容
		if (pkg.any { it.isWhitespace() } || pkg.contains('/') || pkg.contains('\\')) return true
		return !PACKAGE_REGEX.matches(pkg)
	}

	fun identityOf(update: AppUpdate): String {
		val pkg = update.packageName.trim()
		val nameKey = SearchText.compact(update.name)
		return if (!isPlaceholderPackage(pkg)) {
			"pkg:" + pkg.lowercase(Locale.ROOT)
		} else {
			val sourceKey = update.source.name
			val anchor = update.officialUrl.trim().ifEmpty { nameKey.ifEmpty { update.id.toString() } }
			"placeholder:$sourceKey|$anchor"
		}
	}

	private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+$")
}

/** 来源可信度：显式覆盖所有内置任务名（含 F-Droid (Main) / IzzyOnDroid / 国内源 / 扩展源），不再依赖模糊的 lowercase 相等。 */
internal object SearchSourcePriority {
	private val exact = mapOf(
		"official" to 100,
		"official site" to 100,
		"github" to 90,
		"f-droid" to 80,
		"f-droid (main)" to 80,
		"fdroid" to 80,
		"izzyondroid" to 70,
		"izzy" to 70,
		"f-droid (izzy)" to 70,
		"play" to 60,
		"aptoide" to 50,
		"apkpure" to 40,
		"gitlab" to 30,
		"tencent myapp" to 25,
		"xiaomi store" to 24,
		"vivo app store" to 23,
		"tencent" to 25,
		"xiaomi" to 24,
		"vivo" to 23,
		"coolapk" to 22,
		"appchina" to 21,
		"7723" to 18,
		"lsposed" to 35,
		"apkmirror" to 20
	)

	fun of(sourceName: String): Int {
		val key = sourceName.trim().lowercase(Locale.ROOT)
		exact[key]?.let { return it }
		if (key.startsWith("ext:")) return 5
		return 10
	}

	fun isOfficial(sourceName: String): Boolean =
		sourceName.equals(OfficialSource.name, ignoreCase = true) || sourceName.equals("Official", ignoreCase = true)
}

/**
 * 增量结果聚合器：每收到一个来源的结果就重新合并、去重、排序；
 * 结果与上次相同则不产生发射，避免无意义的 UI 刷新。
 */
private class SearchAggregator(
	private val query: SearchQuery,
	sourceNames: Collection<String>
) {
	private val bySource = HashMap<String, List<AppUpdate>>(sourceNames.size)
	private val orderedSources = sourceNames.sortedWith(
		compareByDescending<String> { SearchSourcePriority.of(it) }.thenBy { it }
	)
	/** 去重后的来源数：同名任务只占一个槽位，否则 settled 永远为 false，结果与缓存都不会落定。 */
	private val expectedSources = sourceNames.toSet().size
	private var firstError: Throwable? = null
	private var lastEmitted: List<AppUpdate>? = null

	fun record(sourceName: String, result: Result<List<AppUpdate>>): SearchEmission? {
		result.onSuccess { bySource[sourceName] = it }.onFailure { error ->
			if (firstError == null) firstError = error
			bySource[sourceName] = emptyList()
		}
		val settled = bySource.size >= expectedSources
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
		// 按来源优先级从高到低合并，保证去重结果与来源回调顺序无关
		for (sourceName in orderedSources) {
			val list = bySource[sourceName] ?: continue
			for (candidate in list) {
				val key = SearchIdentity.identityOf(candidate)
				val current = best[key]
				if (current == null || isBetter(candidate, current)) {
					best[key] = candidate
				}
			}
		}
		return best.values.sortedWith(
			compareByDescending<AppUpdate> { query.relevance(it.name, it.packageName, it.searchKeywords) }
				.thenByDescending { it.versionCode }
				.thenByDescending { it.sha256.isNotBlank() }
				.thenByDescending { SearchSourcePriority.of(it.source.name) }
				.thenBy { it.name.lowercase(Locale.ROOT) }
				.thenBy { it.packageName.lowercase(Locale.ROOT) }
		)
	}

	private fun isBetter(candidate: AppUpdate, current: AppUpdate): Boolean {
		// 官网直链来自软件官方页面，可信度高于第三方镜像/商店；同包名时优先保留官网条目
		val candidateOfficial = SearchSourcePriority.isOfficial(candidate.source.name)
		val currentOfficial = SearchSourcePriority.isOfficial(current.source.name)
		if (candidateOfficial != currentOfficial) return candidateOfficial
		return when {
			candidate.versionCode != current.versionCode -> candidate.versionCode > current.versionCode
			candidate.sha256.isNotBlank() != current.sha256.isNotBlank() -> candidate.sha256.isNotBlank()
			else -> SearchSourcePriority.of(candidate.source.name) > SearchSourcePriority.of(current.source.name)
		}
	}
}