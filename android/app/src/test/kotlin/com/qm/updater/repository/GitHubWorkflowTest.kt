package com.qm.updater.repository

import com.qm.updater.data.github.GitHubArtifactUrl
import com.qm.updater.data.github.GitHubWorkflowArtifact
import com.qm.updater.data.github.GitHubWorkflowRun
import com.qm.updater.data.github.GitHubWorkflowSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubWorkflowTest {

    private fun artifact(
        id: Long = 100L,
        name: String = "android-artifacts",
        size: Long = 12_000_000L,
        expired: Boolean = false,
        createdAt: String = "2026-12-18T10:00:00Z",
        branch: String = "main",
        sha: String = "a979968df91fdfbd23b3eb85de9421b89a44bd50",
        runId: Long = 50337818852L
    ) = GitHubWorkflowArtifact(
        id = id,
        name = name,
        size_in_bytes = size,
        expired = expired,
        created_at = createdAt,
        archive_download_url = "https://api.github.com/repos/MCheng404/qm-updater/actions/artifacts/$id/zip",
        workflow_run = GitHubWorkflowRun(runId, branch, sha)
    )

    @Test
    fun `artifact url round trips with workflow run fallback`() {
        val url = GitHubArtifactUrl.build("MCheng404", "qm-updater", 17245192486L, 50337818852L, 136040013843L)
        assertTrue(GitHubArtifactUrl.isArtifactUrl(url))
        val ref = GitHubArtifactUrl.parse(url)
        assertNotNull(ref)
        assertEquals("MCheng404", ref!!.owner)
        assertEquals("qm-updater", ref.repo)
        assertEquals(17245192486L, ref.artifactId)
        assertEquals(50337818852L, ref.runId)
        assertEquals(136040013843L, ref.suiteId)

        val candidates = GitHubArtifactUrl.candidateUrls(url)
        assertEquals(2, candidates.size)
        assertEquals(
            "https://nightly.link/MCheng404/qm-updater/suites/136040013843/artifacts/17245192486",
            candidates[0]
        )
        assertEquals(
            "https://api.github.com/repos/MCheng404/qm-updater/actions/artifacts/17245192486/zip",
            candidates[1]
        )
        // 缺少 suite ID 时退回 run 形式
        val runOnly = GitHubArtifactUrl.build("MCheng404", "qm-updater", 17245192486L, 50337818852L)
        assertEquals(
            "https://nightly.link/MCheng404/qm-updater/actions/runs/50337818852/artifacts/17245192486",
            GitHubArtifactUrl.nightlyUrl(GitHubArtifactUrl.parse(runOnly)!!)
        )
        // 普通 Release 附件不应被误判为 Actions 产物
        assertFalse(GitHubArtifactUrl.isArtifactUrl("https://github.com/foo/bar/releases/download/v1/app.apk"))
    }

    @Test
    fun `selector prefers android apk artifacts and ignores desktop or expired ones`() {
        assertTrue(GitHubWorkflowSelector.nameScore("android-artifacts") > 0)
        assertTrue(GitHubWorkflowSelector.nameScore("app-arm64-v8a-apk") > GitHubWorkflowSelector.nameScore("android-artifacts"))
        assertEquals(0, GitHubWorkflowSelector.nameScore("desktop-artifacts"))
        assertEquals(0, GitHubWorkflowSelector.nameScore("linux-build"))
        assertEquals(0, GitHubWorkflowSelector.nameScore("source-code"))

        val selected = GitHubWorkflowSelector.selectArtifact(
            listOf(
                artifact(id = 1, name = "desktop-artifacts"),
                artifact(id = 2, name = "android-artifacts", expired = true),
                artifact(id = 3, name = "android-artifacts", createdAt = "2026-12-17T09:00:00Z"),
                artifact(id = 4, name = "android-artifacts", createdAt = "2026-12-18T09:00:00Z"),
                artifact(id = 5, name = "release-apk", createdAt = "2026-12-16T09:00:00Z")
            )
        )
        assertNotNull(selected)
        // apk 命名得分更高，即使创建时间更早也优先选它
        assertEquals(5L, selected!!.id)
    }

    @Test
    fun `version label derives from version branch otherwise uses short sha`() {
        assertEquals("2.5.7", GitHubWorkflowSelector.releaseVersion(artifact(branch = "v2.5.7")))
        assertEquals("2.5.7", GitHubWorkflowSelector.releaseVersion(artifact(branch = "app-v2.5.7")))
        assertNull(GitHubWorkflowSelector.releaseVersion(artifact(branch = "main")))
        assertEquals("CI a979968", GitHubWorkflowSelector.versionLabel(artifact(branch = "main")))
        assertEquals("CI a979968", GitHubWorkflowSelector.versionLabel(artifact(branch = "refactor/vue-frontend")))
        assertEquals("2.5.7", GitHubWorkflowSelector.versionLabel(artifact(branch = "v2.5.7")))
    }
}