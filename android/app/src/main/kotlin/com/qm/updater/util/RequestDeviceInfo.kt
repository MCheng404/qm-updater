package com.qm.updater.util

import android.content.Context
import android.os.Build
import com.qm.updater.BuildConfig
import com.qm.updater.domain.AppIdentity
import com.qm.updater.domain.RequestDeviceProfile
import java.util.Locale
import java.util.TimeZone

/** 从当前运行环境读取自定义源请求可用的设备信息。 */
class RequestDeviceInfo(private val context: Context) {

	fun current(): RequestDeviceProfile {
		val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
		return RequestDeviceProfile(
			manufacturer = Build.MANUFACTURER.orEmpty(),
			model = Build.MODEL.orEmpty(),
			device = Build.DEVICE.orEmpty(),
			androidVersion = Build.VERSION.RELEASE.orEmpty(),
			sdkInt = Build.VERSION.SDK_INT,
			abi = supportedAbis.firstOrNull().orEmpty(),
			supportedAbis = supportedAbis,
			appVersion = BuildConfig.VERSION_NAME,
			appVersionCode = BuildConfig.VERSION_CODE.toLong(),
			packageName = context.packageName,
			userAgent = AppIdentity.userAgent(BuildConfig.VERSION_NAME),
			locale = Locale.getDefault().toLanguageTag(),
			timeZone = TimeZone.getDefault().id
		)
	}
}