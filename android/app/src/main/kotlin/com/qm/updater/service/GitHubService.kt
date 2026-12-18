package com.qm.updater.service

import com.qm.updater.data.github.GitHubRelease
import com.qm.updater.data.github.GitHubRepositoryInfo
import retrofit2.http.GET
import retrofit2.http.Path

interface GitHubService {

    @GET("/repos/{user}/{repo}/releases")
    suspend fun getReleases(
        @Path("user") user: String,
        @Path("repo") repo: String
    ): List<GitHubRelease>

    /** 仓库元数据（用于关于页拉取仓库原始 description）。 */
    @GET("/repos/{user}/{repo}")
    suspend fun getRepository(
        @Path("user") user: String,
        @Path("repo") repo: String
    ): GitHubRepositoryInfo

}
