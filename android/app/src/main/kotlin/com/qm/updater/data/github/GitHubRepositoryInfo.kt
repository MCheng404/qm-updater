package com.qm.updater.data.github

import com.google.gson.annotations.SerializedName

/** `GET /repos/{owner}/{repo}` 中与本项目相关的字段。 */
data class GitHubRepositoryInfo(
	@SerializedName("description") val description: String? = null
)