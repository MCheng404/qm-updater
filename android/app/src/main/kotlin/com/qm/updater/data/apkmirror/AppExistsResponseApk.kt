package com.qm.updater.data.apkmirror

import com.qm.updater.data.ui.ApkMirrorSource
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.google.gson.annotations.SerializedName

data class AppExistsResponseApk(
	@SerializedName("version_code") val versionCode: Long = 0,
	val link: String = "",
	@SerializedName("publish_date") val publishDate: String? = null,
	val arches: List<String> = emptyList(),
	val dpis: List<String>? = null,
	@SerializedName("download_types") val downloadTypes: List<String> = emptyList(),
	val minapi: String = "0",
	val description: String? = null,
	val capabilities: List<String>? = null,
	@SerializedName("signatures-sha1")
	val signaturesSha1: List<String>? = emptyList(),
	@SerializedName("signatures-sha256")
	val signaturesSha256: List<String>? = emptyList()
)

fun AppExistsResponseApk.toAppUpdate(app: AppInstalled, release: AppExistsResponseRelease): AppUpdate {
	val url = "https://www.apkmirror.com$link"
	val isBundle = downloadTypes.any { it.equals("bundle", true) } &&
		downloadTypes.none { it.equals("apk", true) }
	return AppUpdate(
		app.name,
		app.packageName,
		release.version,
		app.version,
		versionCode,
		app.versionCode,
		ApkMirrorSource,
		app.iconUri,
		if (isBundle) Link.Xapk(url) else Link.Url(url),
		release.whatsNew.orEmpty()
	)
}
