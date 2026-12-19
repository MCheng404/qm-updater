package com.qm.updater.repository

import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import android.util.Log
import com.qm.updater.BuildConfig
import com.qm.updater.R
import com.qm.updater.application.App
import com.qm.updater.data.github.GitHubApp
import com.qm.updater.data.github.GitHubApps
import com.qm.updater.data.github.GitHubArtifactUrl
import com.qm.updater.data.github.GitHubRelease
import com.qm.updater.data.github.GitHubReleaseAsset
import com.qm.updater.data.github.GitHubWorkflowArtifact
import com.qm.updater.data.github.GitHubWorkflowSelector
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.GitHubSource
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.getApp
import com.qm.updater.domain.AppIdentity
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchQuery
import com.qm.updater.service.GitHubService
import com.qm.updater.util.filterVersionTag
import io.github.g00fy2.versioncompare.Version
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.timeout
import kotlinx.coroutines.TimeoutCancellationException
import retrofit2.HttpException
import kotlin.time.Duration.Companion.milliseconds


/** 应用自身更新检查结果（与「已安装应用列表」的更新扫描分离，用于关于页与启动弹窗）。 */
sealed interface SelfUpdateCheckResult {
    data class Available(val update: AppUpdate, val latestVersion: String) : SelfUpdateCheckResult
    data class UpToDate(val latestVersion: String) : SelfUpdateCheckResult
    data class NoCompatibleAsset(val latestVersion: String) : SelfUpdateCheckResult
}

class GitHubRepository(
    private val service: GitHubService,
    private val prefs: Prefs,
    private val fallback: GitHubReleaseFallback
) {

    companion object {
        private const val TAG = "GitHubRepository"

        /** 自身更新指向本仓库（monorepo：安卓端在 android/ 子目录）。 */
        const val SELF_REPO_OWNER = AppIdentity.PROJECT_OWNER
        const val SELF_REPO_NAME = AppIdentity.PROJECT_REPO

        /** 安卓发布使用的标签前缀，例如 `app-v3.2.0`；当前 CI 也直接使用 `v2.5.0`，两种都兼容。 */
        const val SELF_TAG_PREFIX = "app-v"
        private val SELF_SEMVER_TAG = Regex("^v\\d")

        /** 单个仓库的硬超时。 */
        private const val CHECK_DEADLINE_MS = 20_000L

        /** 单次关键词搜索最多检查的候选仓库数，避免短查询触发大量 release 请求。 */
        private const val MAX_SEARCH_CANDIDATES = 12
    }

    /**
     * 已安装应用的 GitHub 更新检查。
     *
     * === 相对上游的修复 ===
     * 上游这里同样是 `checks.combine { ... }`：必须等**每一个**仓库的请求都返回才 emit，
     * 也就是说任意一个仓库卡住（慢网络、限流重试、仓库已删除）都会让整个 GitHub 源
     * 一条结果都出不来。这与 [UpdatesRepository] 的问题是同一个反模式。
     *
     * 改为并发 + 槽位增量 emit + 单仓库硬超时：某个仓库出问题只影响它自己。
     */
    suspend fun updates(apps: List<AppInstalled>) = flow {
        if (!prefs.githubUseReleases.get() && !prefs.githubUseWorkflows.get()) {
            emit(emptyList())
            return@flow
        }
        val checks = mutableListOf(selfCheck())

        GitHubApps.forEach { app ->
            apps.find { it.packageName == app.packageName }?.let {
                checks.add(checkApp(apps, app.user, app.repo, app.packageName, it.version, app.extra))
            }
        }

        if (checks.isEmpty()) {
            emit(emptyList())
            return@flow
        }

        val slots = arrayOfNulls<List<AppUpdate>>(checks.size)
        checks
            .mapIndexed { index, check ->
                check.withDeadline(CHECK_DEADLINE_MS).map { index to it }
            }
            .merge()
            .collect { (index, updates) ->
                slots[index] = updates
                val merged = slots.filterNotNull().flatten()
                if (merged.isNotEmpty() || slots.all { it != null }) emit(merged)
            }
    }.catch {
        emit(emptyList())
        Log.e(TAG, "获取 release 失败。", it)
    }

    suspend fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val candidates = GitHubApps
            .map { app ->
                val display = app.repo.replace('-', ' ').replace('_', ' ')
                val score = query.relevance(display, app.packageName, "${app.user} ${app.repo}")
                app to score
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<GitHubApp, Int>> { it.second }
                    .thenBy { it.first.repo.lowercase() }
                    .thenBy { it.first.packageName }
            )
            .map { it.first }
            .distinctBy { Triple(it.packageName, it.user.lowercase(), it.repo.lowercase()) }
            .take(MAX_SEARCH_CANDIDATES)
        val checks = candidates.map { app ->
            checkApp(null, app.user, app.repo, app.packageName, "?", null)
        }

        if (checks.isEmpty()) {
            emit(Result.success(emptyList()))
            return@flow
        }

        // 与 updates() 同样的改造：不再等所有仓库，谁先回来谁先显示
        val slots = arrayOfNulls<List<AppUpdate>>(checks.size)
        checks
            .mapIndexed { index, check ->
                check.withDeadline(CHECK_DEADLINE_MS).map { index to it }
            }
            .merge()
            .collect { (index, updates) ->
                slots[index] = updates
                val merged = slots.filterNotNull().flatten()
                if (merged.isNotEmpty() || slots.all { it != null }) emit(Result.success(merged))
            }
    }.catch {
        emit(Result.failure(it))
        Log.e(TAG, "搜索失败。", it)
    }

    /**
     * 主动检查本应用是否有新版本（关于页「检查版本 / 更新版本」与启动更新弹窗使用）。
     *
     * 自身更新查询的是**本项目自己的安卓发布**：`MCheng404/qm-updater`，
     * 兼容 `app-vX.Y.Z` 与当前 CI 使用的 `vX.Y.Z` 标签。发布标签不含 versionCode，
     * 因此按版本名做语义比较；这里不吞异常，并由调用方明确区分「已是最新」「发现新版本」
     * 与「存在新版本但没有适配当前 ABI 的安装包」，以便在界面给出准确反馈。
     */
    suspend fun checkSelfUpdate(): SelfUpdateCheckResult {
        val releases = fetchReleases(SELF_REPO_OWNER, SELF_REPO_NAME)
            .filter { isSelfTag(it.tag_name) }
            .filter { filterPreRelease(it) }
            .filter { findApkAsset(it.assets).isNotEmpty() }
            .mapNotNull { release -> parseSelfVersion(release.tag_name)?.let { release to it } }
        val latest = releases.maxByOrNull { it.second }
            ?: return SelfUpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
        val (release, remoteVersion) = latest
        val current = BuildConfig.VERSION_NAME
        val newer = runCatching { remoteVersion > Version(current) }.getOrDefault(false)
        if (!newer) {
            return SelfUpdateCheckResult.UpToDate(remoteVersion.toString())
        }
        val asset = ApkAbiSelector.select(release.assets, Build.SUPPORTED_ABIS.toList())
            ?: return SelfUpdateCheckResult.NoCompatibleAsset(remoteVersion.toString())
        return SelfUpdateCheckResult.Available(
            update = AppUpdate(
                name = App.instance.getString(R.string.app_name),
                packageName = BuildConfig.APPLICATION_ID,
                version = remoteVersion.toString(),
                oldVersion = current,
                versionCode = 0L,
                oldVersionCode = BuildConfig.VERSION_CODE.toLong(),
                source = GitHubSource,
                link = Link.Url(asset.browser_download_url, asset.size),
                whatsNew = release.body
            ),
            latestVersion = remoteVersion.toString()
        )
    }

    /** 更新扫描流程中的自身条目检查（把自身更新并入更新页列表，异常静默为空）。 */
    private fun selfCheck() = flow {
        val releases = if (!prefs.githubUseReleases.get()) emptyList() else {
            fetchReleases(SELF_REPO_OWNER, SELF_REPO_NAME)
                .filter { isSelfTag(it.tag_name) }
                .filter { filterPreRelease(it) }
                .filter { findApkAsset(it.assets).isNotEmpty() }
        }

        val latest = releases
            .maxByOrNull { parseSelfVersion(it.tag_name) ?: Version("0.0.0") }
        val remoteVersion = latest?.let { parseSelfVersion(it.tag_name) }

        if (latest != null && remoteVersion != null) {
            val current = BuildConfig.VERSION_NAME
            val newer = runCatching { remoteVersion > Version(current) }.getOrDefault(false)
            if (newer) {
                val apkAsset = ApkAbiSelector.select(
                    latest.assets,
                    Build.SUPPORTED_ABIS.toList(),
                )
                if (apkAsset == null || apkAsset.browser_download_url.isBlank()) {
                    // 与 checkSelfUpdate() 的 NoCompatibleAsset 保持一致：更新页里也不列出来，
                    // 否则会多出一条点下去必然失败的空链接条目。
                    Log.w(TAG, "本应用新版本没有适配当前 ABI 的安装包，更新页不列出。")
                    emit(listOf())
                } else {
                    emit(listOf(AppUpdate(
                        name = App.instance.getString(R.string.app_name),
                        packageName = BuildConfig.APPLICATION_ID,
                        version = remoteVersion.toString(),
                        oldVersion = current,
                        // 本项目的发布标签里没有 versionCode，置 0；
                        // 版本护栏以版本名为准，不会因此漏报
                        versionCode = 0L,
                        oldVersionCode = BuildConfig.VERSION_CODE.toLong(),
                        source = GitHubSource,
                        link = Link.Url(apkAsset.browser_download_url, apkAsset.size),
                        whatsNew = latest.body
                    )))
                }
            } else {
                // 没有更新时也要 emit 空列表，后续才能与其它来源合并
                emit(listOf())
            }
        } else {
            // We need to emit empty so it can be combined later
            emit(listOf())
        }
    }.catch {
        emit(emptyList())
        Log.e(TAG, "检查自身更新失败。", it)
    }

    private fun checkApp(
        apps: List<AppInstalled>?,
        user: String,
        repo: String,
        packageName: String,
        currentVersion: String,
        extra: Regex?
    ) = flow {
        val app = apps?.getApp(packageName)
        var emitted = false

        // 渠道 1：发行版（Releases）。存在可用的新发行版时，不再请求工作流渠道。
        if (prefs.githubUseReleases.get()) {
            val releases = try {
                fetchReleases(user, repo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "获取 $user/$repo Releases 失败，尝试工作流渠道。", e)
                emptyList()
            }
                .filter { filterPreRelease(it) }
                .filter { findApkAsset(it.assets).isNotEmpty() }

            val latest = releases.maxByOrNull { release ->
                runCatching { Version(filterVersionTag(release.tag_name)) }.getOrDefault(Version("0.0.0"))
            }
            val latestVersion = latest?.let { runCatching { Version(filterVersionTag(it.tag_name)) }.getOrNull() }

            Log.i(
                TAG,
                "检查 $packageName: 候选 release " + releases.size +
                    (if (latest == null) "" else "，最新 tag=" + latest.tag_name +
                        "，本机=" + currentVersion + "，判定=" + (latestVersion != null && latestVersion > Version(currentVersion)))
            )

            if (latest != null) {
                val newer = if (apps == null) {
                    true
                } else {
                    latestVersion != null && runCatching { latestVersion > Version(currentVersion) }.getOrDefault(false)
                }
                if (newer) {
                    // 没有适配当前 ABI 的安装包时**不要**生成条目：空链接只会让用户点下去
                    // 报一个莫名其妙的下载失败（原来的 `?: GitHubReleaseAsset(0L, "")` 就是这样）。
                    val asset = findApkAssetArch(latest.assets, extra)
                    if (asset == null || asset.browser_download_url.isBlank()) {
                        Log.w(TAG, "$user/$repo 最新 release 没有适配当前 ABI 的 APK，已跳过。")
                    } else {
                        emit(listOf(AppUpdate(
                            name = repo,
                            packageName = packageName,
                            version = latest.tag_name,
                            oldVersion = app?.version ?: "?",
                            versionCode = 0L,
                            oldVersionCode = app?.versionCode ?: 0L,
                            source = GitHubSource,
                            link = Link.Url(asset.browser_download_url, asset.size),
                            whatsNew = latest.body,
                            iconUri = if (apps == null) latest.author.avatar_url.toUri() else Uri.EMPTY
                        )))
                        emitted = true
                    }
                }
            }
        }

        // 渠道 2：Actions 工作流构建产物。没有可用的新发行版时才尝试。
        if (!emitted && prefs.githubUseWorkflows.get()) {
            val artifact = fetchWorkflowArtifact(user, repo)
            if (artifact != null) {
                val run = artifact.workflow_run
                if (run != null) {
                    val releaseVersion = GitHubWorkflowSelector.releaseVersion(artifact)
                    val newer = when {
                        apps == null -> true
                        releaseVersion != null -> runCatching { Version(releaseVersion) > Version(currentVersion) }
                            .getOrDefault(false)
                        else -> !prefs.isGithubWorkflowArtifactInstalled(packageName, artifact.id)
                    }
                    if (newer) {
                        val label = GitHubWorkflowSelector.versionLabel(artifact)
                        val branch = run.head_branch.takeIf { it.isNotBlank() } ?: "HEAD"
                        val sha7 = run.head_sha.take(7)
                        val suiteId = fetchCheckSuiteId(user, repo, run.id)?.takeIf { it > 0L }
                        emit(listOf(AppUpdate(
                            name = repo,
                            packageName = packageName,
                            version = label,
                            oldVersion = app?.version ?: "?",
                            versionCode = 0L,
                            oldVersionCode = app?.versionCode ?: 0L,
                            source = GitHubSource,
                            link = Link.Url(
                                GitHubArtifactUrl.build(user, repo, artifact.id, run.id, suiteId),
                                artifact.size_in_bytes
                            ),
                            whatsNew = "GitHub Actions build · $branch · $sha7",
                            iconUri = Uri.EMPTY
                        )))
                        emitted = true
                    }
                }
            }
        }

        if (!emitted) emit(emptyList())
    }.catch {
        emit(emptyList())
        Log.e(TAG, "检查 $packageName 失败。", it)
    }

    /** 获取仓库最新未过期的安卓工作流产物；接口失败或仓库没有 Actions 产物时静默返回 null。 */
    private suspend fun fetchWorkflowArtifact(user: String, repo: String): GitHubWorkflowArtifact? {
        return try {
            val response = service.getArtifacts(user, repo, perPage = 50)
            GitHubWorkflowSelector.selectArtifact(response.artifacts)?.also {
                Log.i(TAG, "工作流产物：$user/$repo 选中 ${it.name} (#${it.id})")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "获取 $user/$repo Actions 产物失败：${e.message ?: e.javaClass.simpleName}")
            null
        }
    }

    /** 读取工作流运行的 check suite ID；失败时返回 null，由下载器回退到 run 形式地址。 */
    private suspend fun fetchCheckSuiteId(user: String, repo: String, runId: Long): Long? {
        return try {
            service.getWorkflowRun(user, repo, runId).check_suite_id.takeIf { it > 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "获取 $user/$repo 运行 #$runId 详情失败：${e.message ?: e.javaClass.simpleName}")
            null
        }
    }

    /**
     * 优先走 REST API；遇到限流（403/429）、节点不支持 API、网络异常或 5xx 时，
     * 自动回退到无需 API 配额的 Releases Atom + expanded_assets 公开页面。
     * 404 表示仓库/Release 确实不存在，直接返回空列表，不再浪费一次网页请求。
     */
    private suspend fun fetchReleases(user: String, repo: String): List<GitHubRelease> {
        return try {
            service.getReleases(user, repo)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            if (e.code() == 404) return emptyList()
            fallbackReleases(user, repo, e)
        } catch (e: Exception) {
            fallbackReleases(user, repo, e)
        }
    }

    private suspend fun fallbackReleases(user: String, repo: String, cause: Exception): List<GitHubRelease> {
        Log.w(
            TAG,
            "GitHub API 获取 $user/$repo 失败（${cause.message ?: cause.javaClass.simpleName}），回退 Releases Atom/网页通道。"
        )
        return try {
            fallback.getReleases(user, repo).also {
                Log.i(TAG, "Releases 网页回退成功：$user/$repo，共 ${it.size} 条。")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.addSuppressed(cause)
            throw e
        }
    }

    private fun isSelfTag(tag: String): Boolean =
        tag.startsWith(SELF_TAG_PREFIX) || SELF_SEMVER_TAG.containsMatchIn(tag)

    /** 从 `app-v3.2.0` 或 `v2.5.0` 解析出版本对象；标签不匹配时返回 null。 */
    private fun parseSelfVersion(tag: String) = runCatching {
        val normalized = when {
            tag.startsWith(SELF_TAG_PREFIX) -> tag.removePrefix(SELF_TAG_PREFIX)
            tag.startsWith("v") -> tag.removePrefix("v")
            else -> tag
        }
        Version(normalized)
    }.getOrNull()

    private fun filterPreRelease(release: GitHubRelease) = when {
        prefs.ignorePreRelease.get() && release.prerelease -> false
        else -> true
    }

    private fun findApkAsset(assets: List<GitHubReleaseAsset>) = assets
        .filter { it.browser_download_url.endsWith(".apk", true) }
        .maxByOrNull { it.size }
        ?.browser_download_url
        .orEmpty()

    private fun findApkAssetArch(
        assets: List<GitHubReleaseAsset>,
        extra: Regex?
    ): GitHubReleaseAsset? {
        return ApkAbiSelector.select(
            assets = assets,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            extra = extra,
        )
    }

}

/** 给单个仓库检查加硬超时：超时只让该仓库空手而归，不拖累其它仓库。 */
private fun Flow<List<AppUpdate>>.withDeadline(millis: Long) = this
    .timeout(millis.milliseconds)
    .catch { t ->
        if (t !is TimeoutCancellationException) Log.e("GitHubRepository", "仓库检查异常，已跳过。", t)
        emit(emptyList())
    }
