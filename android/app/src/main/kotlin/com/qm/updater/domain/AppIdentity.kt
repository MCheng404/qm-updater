package com.qm.updater.domain

/** 应用对外的统一身份信息，避免在各网络层散落旧项目名称。 */
object AppIdentity {
	const val NAME = "QM Updater"
	const val USER_AGENT_PREFIX = "QMUpdater/"
	const val PROJECT_OWNER = "MCheng404"
	const val PROJECT_REPO = "qm-updater"

	fun userAgent(version: String): String = "$USER_AGENT_PREFIX$version"
}