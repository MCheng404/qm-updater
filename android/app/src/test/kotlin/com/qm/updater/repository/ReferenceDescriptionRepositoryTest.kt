package com.qm.updater.repository

import com.google.gson.Gson
import com.qm.updater.data.github.GitHubArtifactsResponse
import com.qm.updater.data.github.GitHubRateLimitResponse
import com.qm.updater.data.github.GitHubWorkflowRunDetail
import com.qm.updater.data.github.GitHubRelease
import com.qm.updater.data.github.GitHubRepositoryInfo
import com.qm.updater.data.gitlab.GitLabProject
import com.qm.updater.data.gitlab.GitLabRelease
import com.qm.updater.data.references.ReferenceCatalog
import com.qm.updater.prefs.PreferenceStorage
import com.qm.updater.prefs.Prefs
import com.qm.updater.service.GitHubService
import com.qm.updater.service.GitLabService
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ReferenceDescriptionRepositoryTest {

	private class MemoryStorage : PreferenceStorage {
		val values: MutableMap<String, Any?> = mutableMapOf()
		override fun read(key: String): Any? = values[key]
		override fun write(key: String, value: Any?) {
			if (value == null) values.remove(key) else values[key] = value
		}
	}

	private class FakeGitHubService(
		private val descriptions: Map<String, String?>,
		private val calls: () -> Unit = {}
	) : GitHubService {
		override suspend fun getRateLimit(): GitHubRateLimitResponse = GitHubRateLimitResponse()

		override suspend fun getReleases(user: String, repo: String): List<GitHubRelease> = emptyList()

		override suspend fun getArtifacts(user: String, repo: String, perPage: Int): GitHubArtifactsResponse =
			GitHubArtifactsResponse()

		override suspend fun getWorkflowRun(user: String, repo: String, runId: Long): GitHubWorkflowRunDetail =
			GitHubWorkflowRunDetail()

		override suspend fun getRepository(user: String, repo: String): GitHubRepositoryInfo {
			calls()
			return GitHubRepositoryInfo(descriptions["$user/$repo"])
		}
	}

	@Test
	fun `fetch caches repository descriptions verbatim and respects ttl`() = runBlocking {
		val storage = MemoryStorage()
		val prefs = Prefs(storage, Gson())
		var now = 1_000_000L
		val githubCalls = AtomicInteger()
		val gitlabCalls = AtomicInteger()
		val github = FakeGitHubService(
			descriptions = mapOf(
				"rumboalla/apkupdater" to "APKUpdater is an open source tool",
				"HSSkyBoy/AppMarket" to "开源多源的应用商店"
			)
		) { githubCalls.incrementAndGet() }
		val gitlab = object : GitLabService {
			override suspend fun getReleases(user: String, repo: String): List<GitLabRelease> = emptyList()
			override suspend fun getProject(user: String, repo: String): GitLabProject {
				gitlabCalls.incrementAndGet()
				return GitLabProject(
					if (repo == "fdroidclient") "Android client application"
					else "The F-Droid compatible repo at https://apt.izzysoft.de/fdroid/"
				)
			}
		}
		val repository = ReferenceDescriptionRepository(
			github = github,
			gitlab = gitlab,
			client = OkHttpClient(),
			prefs = prefs,
			clock = { now }
		)

		repository.refresh()

		assertEquals(ReferenceCatalog.repositories.count { it.host.id == "github" }, githubCalls.get())
		assertEquals(ReferenceCatalog.repositories.count { it.host.id == "gitlab" }, gitlabCalls.get())
		val fetched = repository.descriptions().value
		assertEquals("APKUpdater is an open source tool", fetched["github:rumboalla/apkupdater"])
		assertEquals("开源多源的应用商店", fetched["github:hsskyboy/appmarket"])
		assertEquals("Android client application", fetched["gitlab:fdroid/fdroidclient"])
		assertEquals("未返回描述的其他仓库会存储空串而非失败", "", fetched["github:square/okhttp"])
		assertEquals(now, prefs.referenceDescriptionsRefreshedAt.get())
		assertTrue(prefs.referenceDescriptions.get().containsKey("github:rumboalla/apkupdater"))

		val cachedCalls = githubCalls.get()
		now += 60_000L
		repository.refresh()
		assertEquals("TTL 内不重复请求", cachedCalls, githubCalls.get())

		now += ReferenceDescriptionRepository.CACHE_TTL_MS
		repository.refresh()
		assertEquals("过期后重新拉取", cachedCalls * 2, githubCalls.get())
		assertFalse(prefs.referenceDescriptions.get().isEmpty())
	}
}