package com.qm.updater.data.github

/** GitHub Actions artifacts 列表响应（`GET /repos/{owner}/{repo}/actions/artifacts`）。 */
data class GitHubArtifactsResponse(
    val total_count: Int = 0,
    val artifacts: List<GitHubWorkflowArtifact> = emptyList()
)

/**
 * 单个 GitHub Actions 构建产物。
 *
 * 注意 GitHub 的 artifacts 接口不返回 run_number / 展示标题，只带关联的 workflow_run
 * （id、head_branch、head_sha）；渠道版本标签因此优先从分支名中的版本号解析，
 * 解析不到时回退为 `CI <sha7>`。
 */
data class GitHubWorkflowArtifact(
    val id: Long = 0L,
    val name: String = "",
    val size_in_bytes: Long = 0L,
    val expired: Boolean = false,
    val created_at: String = "",
    val archive_download_url: String = "",
    val workflow_run: GitHubWorkflowRun? = null
)

data class GitHubWorkflowRun(
    val id: Long = 0L,
    val head_branch: String = "",
    val head_sha: String = ""
)

/** 工作流运行详情（仅取 check_suite_id，用于生成 nightly.link 的 suites 免登录下载地址）。 */
data class GitHubWorkflowRunDetail(
    val id: Long = 0L,
    val check_suite_id: Long = 0L
)

/** 从 workflow 产物链接解析出的仓库、产物、运行与 check suite ID。 */
data class GitHubArtifactRef(
    val owner: String,
    val repo: String,
    val artifactId: Long,
    val runId: Long? = null,
    val suiteId: Long? = null
)

/**
 * GitHub Actions 产物链接工具。
 *
 * 下载链接形如：
 * `https://api.github.com/repos/{owner}/{repo}/actions/artifacts/{id}/zip#run={runId}`
 * fragment 中的 `run=` 由本应用附加，便于 API 直链需要认证/限流时构造 nightly.link 回退地址。
 */
object GitHubArtifactUrl {
    private val API_PATTERN = Regex(
        """^https?://api\.github\.com/repos/([^/]+)/([^/]+)/actions/artifacts/(\d+)/zip(?:#.*)?$""",
        RegexOption.IGNORE_CASE
    )

    fun build(
        owner: String,
        repo: String,
        artifactId: Long,
        runId: Long?,
        suiteId: Long? = null
    ): String {
        val base = "https://api.github.com/repos/$owner/$repo/actions/artifacts/$artifactId/zip"
        val fragment = buildList {
            if (runId != null && runId > 0L) add("run=$runId")
            if (suiteId != null && suiteId > 0L) add("suite=$suiteId")
        }.joinToString("&")
        return if (fragment.isNotEmpty()) "$base#$fragment" else base
    }

    fun parse(url: String): GitHubArtifactRef? {
        val trimmed = url.trim()
        val match = API_PATTERN.matchEntire(trimmed) ?: return null
        val fragment = trimmed.substringAfter('#', "")
        val params = fragment.split('&').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx) to part.substring(idx + 1)
        }.toMap()
        return GitHubArtifactRef(
            owner = match.groupValues[1],
            repo = match.groupValues[2],
            artifactId = match.groupValues[3].toLongOrNull() ?: return null,
            runId = params["run"]?.toLongOrNull()?.takeIf { it > 0L },
            suiteId = params["suite"]?.toLongOrNull()?.takeIf { it > 0L }
        )
    }

    fun isArtifactUrl(url: String): Boolean = parse(url) != null

    /** 去掉仅用于本地回退路由的 fragment，得到真正发给 GitHub API 的地址。 */
    fun directUrl(url: String): String = url.substringBefore('#')

    /**
     * nightly.link 免登录下载地址。
     * GitHub API 的产物下载接口要求 token，公开仓库匿名下载实际不可用；
     * 优先使用 suites 形式（实测可用），缺失 check suite ID 时退回 run 形式。
     */
    fun nightlyUrl(ref: GitHubArtifactRef): String? {
        ref.suiteId?.let {
            return "https://nightly.link/${ref.owner}/${ref.repo}/suites/$it/artifacts/${ref.artifactId}"
        }
        val runId = ref.runId ?: return null
        return "https://nightly.link/${ref.owner}/${ref.repo}/actions/runs/$runId/artifacts/${ref.artifactId}"
    }

    /** 依次尝试的下载地址：nightly.link 免登录代理优先，GitHub API 直链作为兜底。 */
    fun candidateUrls(url: String): List<String> {
        val ref = parse(url) ?: return listOf(url)
        return listOfNotNull(nightlyUrl(ref), directUrl(url)).distinct()
    }
}

/** GitHub Actions 产物筛选与版本标签规则（纯逻辑，便于单元测试）。 */
object GitHubWorkflowSelector {
    private val SEMVER_BRANCH = Regex("""^(?:app-)?[vV]?\d+(?:\.\d+){1,3}(?:[-+].*)?$""")

    private val NEGATIVE_NAME_WORDS = listOf(
        "desktop", "windows", "win32", "macos", "darwin", "linux", "ios", "iphone", "ipad",
        "source", "sources", "symbol", "symbols", "debug-symbols", "coverage", "screenshot",
        "screenshots", "web", "docs", "documentation", "test-report"
    )

    /**
     * 给产物名称打分：优先 Android APK 相关产物，排除明显的桌面/源码/符号产物。
     * 返回 0 表示不视为安卓安装包候选。
     */
    fun nameScore(name: String): Int {
        val lower = name.lowercase()
        var score = 0
        if (lower.contains("apk")) score += 50
        if (lower.contains("android")) score += 30
        if (lower.contains("mobile") || lower.contains("phone")) score += 15
        if (lower.contains("release")) score += 5
        val negative = NEGATIVE_NAME_WORDS.any { lower.contains(it) }
        if (negative && !lower.contains("apk")) return 0
        if (negative) score -= 20
        // 既没有 apk 也没有 android 的通用产物（如 "dist"、"build"）不作为安卓候选，
        // 避免下载到桌面或源码压缩包。
        if (!lower.contains("apk") && !lower.contains("android")) return 0
        return score.coerceAtLeast(1)
    }

    /**
     * 从 artifacts 列表中选择最合适的未过期安卓产物：
     * 名称评分高者优先，同分取创建时间最新的（ISO-8601 字符串可直接字典序比较）。
     */
    fun selectArtifact(artifacts: List<GitHubWorkflowArtifact>): GitHubWorkflowArtifact? =
        artifacts.asSequence()
            .filter { artifact ->
                !artifact.expired &&
                    artifact.id > 0L &&
                    artifact.size_in_bytes in 1L..MAX_ARTIFACT_BYTES &&
                    artifact.archive_download_url.isNotBlank() &&
                    artifact.workflow_run != null &&
                    nameScore(artifact.name) > 0
            }
            .maxWithOrNull(
                compareBy<GitHubWorkflowArtifact> { nameScore(it.name) }
                    .thenBy { it.created_at }
                    .thenBy { it.id }
            )

    /** 分支名本身就是版本标签（如 `v2.5.7` / `app-v2.5.7`）时解析出版本号，否则返回 null。 */
    fun releaseVersion(artifact: GitHubWorkflowArtifact): String? {
        val branch = artifact.workflow_run?.head_branch?.trim().orEmpty()
        if (!SEMVER_BRANCH.matches(branch)) return null
        return branch.removePrefix("app-").removePrefix("v").removePrefix("V")
    }

    /** 展示用版本标签：可解析出版本号时用版本号，否则用 `CI <sha7>`。 */
    fun versionLabel(artifact: GitHubWorkflowArtifact): String {
        releaseVersion(artifact)?.let { return it }
        val sha = artifact.workflow_run?.head_sha?.take(7).orEmpty()
        return if (sha.isNotEmpty()) "CI $sha" else "CI #${artifact.id}"
    }

    private const val MAX_ARTIFACT_BYTES = 1024L * 1024L * 1024L
}