package com.qm.updater.service

import com.qm.updater.data.github.GitHubRateLimitResponse
import retrofit2.http.GET

/**
 * 仅用于设置页 GitHub 每小时配额卡片。
 *
 * 使用独立轻量客户端：不走镜像/故障转移、不带 HTTP 缓存，超时收紧到数秒，
 * 避免保存 Token 或进入设置页时被直连 api.github.com 的慢请求卡住十几秒。
 */
interface GitHubRateLimitService {

    /** `/rate_limit` 自身不计入配额；携带 Token 时返回该 Token 的 5000/小时额度。 */
    @GET("/rate_limit")
    suspend fun getRateLimit(): GitHubRateLimitResponse
}