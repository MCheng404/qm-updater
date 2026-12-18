package com.qm.updater.data.gitlab

import com.google.gson.annotations.SerializedName

/** `GET /api/v4/projects/{path}` 中与本项目相关的字段。 */
data class GitLabProject(
	@SerializedName("description") val description: String? = null
)