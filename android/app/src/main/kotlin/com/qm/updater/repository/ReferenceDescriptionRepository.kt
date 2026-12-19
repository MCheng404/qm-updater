package com.qm.updater.repository

import android.util.Log
import com.qm.updater.data.references.BUNDLED_REPOSITORY_DESCRIPTIONS
import com.qm.updater.data.references.ReferenceCatalog
import com.qm.updater.data.references.RepositoryCoordinate
import com.qm.updater.data.references.RepositoryHost
import com.qm.updater.data.references.parseGitHubHtmlDescription
import com.qm.updater.prefs.Prefs
import com.qm.updater.service.GitHubService
import com.qm.updater.service.GitLabService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 关于页开源引用的仓库描述仓库。
 *
 * 行为：
 *  1. 首次进入直接展示内置原文快照（离线也可用），随后从 GitHub / GitLab 拉取最新仓库 description；
 *  2. 拉取结果保持原文（仅去首尾空白），不做翻译；
 *  3. 成功后写入偏好缓存并按 [CACHE_TTL_MS] 过期，同一仓库只请求一次；
 *  4. GitHub API 被限流/不可用时回退到仓库公开网页的 meta description（由共享 OkHttp 镜像线路承载）。
 */
class ReferenceDescriptionRepository(
	private val github: GitHubService,
	private val gitlab: GitLabService,
	client: OkHttpClient,
	private val prefs: Prefs,
	private val clock: () -> Long = System::currentTimeMillis
) {

	companion object {
		private const val TAG = "ReferenceDescriptions"
		internal const val CACHE_TTL_MS = 24 * 60 * 60 * 1000L
		private const val MAX_CONCURRENCY = 4
		private const val HTML_TIMEOUT_SECONDS = 8L
	}

	// 懒加载：引用描述只在「关于」页用到，冷启动创建 AboutViewModel 时无需解析 JSON / 创建新客户端
	private val htmlClient by lazy {
		client.newBuilder()
			.callTimeout(HTML_TIMEOUT_SECONDS, TimeUnit.SECONDS)
			.build()
	}

	private val mutex = Mutex()
	private val state by lazy { MutableStateFlow(mergeWithSnapshot(prefs.referenceDescriptions.get())) }

	fun descriptions(): StateFlow<Map<String, String>> = state.asStateFlow()

	/**
	 * 刷新所有引用仓库的描述。过期判断与并发请求均受互斥锁保护，
	 * 多次进入关于页不会重复发起同一批请求。
	 */
	suspend fun refresh(force: Boolean = false) {
		mutex.withLock {
			val now = clock()
			val cached = prefs.referenceDescriptions.get()
			val refreshedAt = prefs.referenceDescriptionsRefreshedAt.get()
			val stillFresh = refreshedAt > 0 && now - refreshedAt in 0 until CACHE_TTL_MS
			if (!force && stillFresh) {
				state.value = mergeWithSnapshot(cached)
				return
			}

			val repositories = ReferenceCatalog.repositories
			if (repositories.isEmpty()) return

			val semaphore = Semaphore(MAX_CONCURRENCY)
			val results: List<Pair<RepositoryCoordinate, String?>> = coroutineScope {
				repositories.map { repository ->
					async(Dispatchers.IO) {
						semaphore.withPermit {
							repository to fetchSafely(repository)
						}
					}
				}.awaitAll()
			}

			val merged = cached.toMutableMap()
			var succeeded = 0
			val failed = mutableListOf<String>()
			for ((repository, description) in results) {
				if (description != null) {
					merged[repository.key] = description
					succeeded++
				} else {
					failed += repository.key
				}
			}

			if (succeeded > 0) {
				prefs.referenceDescriptions.put(merged.toMap())
				prefs.referenceDescriptionsRefreshedAt.put(now)
				state.value = mergeWithSnapshot(merged)
			} else {
				state.value = mergeWithSnapshot(cached)
			}
			if (failed.isNotEmpty()) {
				Log.w(TAG, "以下仓库描述拉取失败（${failed.size}/${repositories.size}）：${failed.joinToString()}")
			}
		}
	}

	private fun mergeWithSnapshot(cached: Map<String, String>): Map<String, String> =
		BUNDLED_REPOSITORY_DESCRIPTIONS + cached

	private suspend fun fetchSafely(repository: RepositoryCoordinate): String? = try {
		fetchDescription(repository)
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		Log.w(TAG, "拉取 ${repository.key} 描述失败：${e.message ?: e.javaClass.simpleName}")
		null
	}

	private suspend fun fetchDescription(repository: RepositoryCoordinate): String? =
		when (repository.host) {
			RepositoryHost.GITHUB -> fetchGitHub(repository)
			RepositoryHost.GITLAB -> fetchGitLab(repository)
		}

	private suspend fun fetchGitHub(repository: RepositoryCoordinate): String? {
		val api = runCatching { github.getRepository(repository.owner, repository.repo) }
		api.getOrNull()?.let { info ->
			// description 为 null 代表仓库未填写描述，属于成功结果（空串），无需再抓网页
			return info.description?.trim().orEmpty()
		}
		val error = api.exceptionOrNull()
		if (error is CancellationException) throw error
		Log.w(TAG, "GitHub API 获取 ${repository.key} 失败，回退网页解析：${error?.message ?: "unknown"}")
		return fetchGitHubHtml(repository)
	}

	private suspend fun fetchGitLab(repository: RepositoryCoordinate): String? {
		val project = gitlab.getProject(repository.owner, repository.repo)
		return project.description?.trim().orEmpty()
	}

	private suspend fun fetchGitHubHtml(repository: RepositoryCoordinate): String? =
		withContext(Dispatchers.IO) {
			val request = Request.Builder()
				.url(repository.webUrl)
				.header("Accept", "text/html,application/xhtml+xml")
				.build()
			htmlClient.newCall(request).execute().use { response ->
				if (!response.isSuccessful) {
					throw IOException("HTTP ${response.code}")
				}
				val html = response.body.string()
				parseGitHubHtmlDescription(html, repository.owner, repository.repo)
					?: throw IOException("页面中未找到仓库 description")
			}
		}
}