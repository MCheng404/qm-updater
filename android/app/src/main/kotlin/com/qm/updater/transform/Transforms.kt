package com.qm.updater.transform

import android.content.Context
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.util.getSignatureSha1
import com.qm.updater.util.getSignatureSha256
import com.qm.updater.util.name


@Suppress("DEPRECATION")
fun PackageInfo.toAppInstalled(
	context: Context,
	ignored: List<String>,
	signatureSha1: String? = null,
	signatureSha256: String? = null
) = AppInstalled(
	name(context),
	packageName,
	versionName.orEmpty(),
	if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong(),
	iconUri(packageName, applicationInfo?.icon ?: 0),
	ignored.contains(packageName),
	signatureSha1 ?: getSignatureSha1(),
	signatureSha256 ?: getSignatureSha256(),
	isSystem = ((applicationInfo?.flags ?: 0) and
		(android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
)

fun iconUri(packageName: String, id: Int): Uri = "android.resource://$packageName/$id".toUri()
