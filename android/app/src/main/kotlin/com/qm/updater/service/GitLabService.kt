package com.qm.updater.service

import com.qm.updater.data.gitlab.GitLabProject
import com.qm.updater.data.gitlab.GitLabRelease
import retrofit2.http.GET
import retrofit2.http.Path


interface GitLabService {

    @GET("api/v4/projects/{user}%2F{repo}/releases")
    suspend fun getReleases(
        @Path("user") user: String,
        @Path("repo") repo: String
    ): List<GitLabRelease>

    /** 项目元数据（用于关于页拉取仓库原始 description）。 */
    @GET("api/v4/projects/{user}%2F{repo}")
    suspend fun getProject(
        @Path("user") user: String,
        @Path("repo") repo: String
    ): GitLabProject

}
