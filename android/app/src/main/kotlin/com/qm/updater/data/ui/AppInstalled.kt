package com.qm.updater.data.ui

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.qm.updater.data.aptoide.ApksData
import com.qm.updater.util.toSha1Aptoide

/** 已安装应用；@Immutable 让 LazyColumn 中的 InstalledCard 可跳过无变化项的重组。 */
@Immutable
data class AppInstalled(
	val name: String,
	val packageName: String,
	val version: String,
	val versionCode: Long,
	val iconUri: Uri = Uri.EMPTY,
	val ignored: Boolean = false,
	val signature: String = "",
	val signatureSha256: String = "",
	/** 是否为系统应用（含预装后被更新覆盖的应用），仅用于让按包名查询的来源优先覆盖用户应用。 */
	val isSystem: Boolean = false
)

fun List<AppInstalled>.getApp(packageName: String) = find { packageName == it.packageName }

fun List<AppInstalled>.getVersionCode(packageName: String) = getApp(packageName)
	?.versionCode
	?: 0L

fun List<AppInstalled>.getVersion(packageName: String) = getApp(packageName)
	?.version
	?: ""

fun List<AppInstalled>.getSignature(packageName: String) = getApp(packageName)
	?.signature
	.orEmpty()

fun List<AppInstalled>.getPackageNames() = filter { !it.ignored }.map { it.packageName }

fun AppInstalled.toApksData() = ApksData(
	packageName = packageName,
	vercode = versionCode.toString(),
	signature = signature.toSha1Aptoide(),
	isEnabled = true
)
