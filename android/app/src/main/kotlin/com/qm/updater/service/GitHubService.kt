package com.qm.updater.service

import com.qm.updater.data.github.GitHubArtifactsResponse
import com.qm.updater.data.github.GitHubRateLimitResponse
import com.qm.updater.data.github.GitHubRelease
import com.qm.updater.data.github.GitHubRepositoryInfo
import com.qm.updater.data.github.GitHubWorkflowRunDetail
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface GitHubService {

    /** 当前凭据的 REST API 每小时配额（`/rate_limit` 自身不计入配额）。 */
    @GET("/rate_limit")
    suspend fun getRateLimit(): GitHubRateLimitResponse

    @GET("/repos/{user}/{repo}/releases")
    suspend fun getReleases(
        @Path("user") user: String,
        @Path("repo") repo: String
    ): List<GitHubRelease>

    /** 仓库 Actions 构建产物（公开仓库可匿名读取列表，下载是否成功见 Downloader 的回退策略）。 */
    @GET("/repos/{user}/{repo}/actions/artifacts")
    suspend fun getArtifacts(
        @Path("user") user: String,
        @Path("repo") repo: String,
        @Query("per_page") perPage: Int = 50
    ): GitHubArtifactsResponse

    /** 工作流运行详情（仅用于读取 check_suite_id，生成 nightly.link 免登录下载链接）。 */
    @GET("/repos/{user}/{repo}/actions/runs/{runId}")
    suspend fun getWorkflowRun(
        @Path("user") user: String,
        @Path("repo") repo: String,
        @Path("runId") runId: Long
    ): GitHubWorkflowRunDetail

    /** 仓库元数据（用于关于页拉取仓库原始 description）。 */
    @GET("/repos/{user}/{repo}")
    suspend fun getRepository(
        @Path("user") user: String,
        @Path("repo") repo: String
    ): GitHubRepositoryInfo

}
