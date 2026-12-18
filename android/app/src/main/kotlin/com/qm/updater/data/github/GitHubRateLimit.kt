package com.qm.updater.data.github

/** GitHub REST API `/rate_limit` 返回结构（只取核心配额）。 */
data class GitHubRateLimitResponse(
	val resources: GitHubRateLimitResources? = null,
	val rate: GitHubRateLimitCore? = null
)

data class GitHubRateLimitResources(
	val core: GitHubRateLimitCore? = null
)

data class GitHubRateLimitCore(
	val limit: Int = 0,
	val remaining: Int = 0,
	val reset: Long = 0L,
	val used: Int? = null,
	val resource: String? = null
)