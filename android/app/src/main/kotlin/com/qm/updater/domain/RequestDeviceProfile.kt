package com.qm.updater.domain

/**
 * 可注入到自定义源请求模板中的设备与客户端信息。
 *
 * 仅在开发者模式中显式开启「自定义源请求携带设备信息」后才会提供给扩展源。
 * 全部字段都是设备型号、系统版本、应用版本等非敏感环境信息，不包含 IMEI、OAID、
 * Android ID 等持久硬件标识。
 */
data class RequestDeviceProfile(
	val manufacturer: String,
	val model: String,
	val device: String,
	val androidVersion: String,
	val sdkInt: Int,
	val abi: String,
	val supportedAbis: List<String>,
	val appVersion: String,
	val appVersionCode: Long,
	val packageName: String,
	val userAgent: String,
	val locale: String,
	val timeZone: String
) {

	/** 自定义源模板可用的占位符表（不含花括号）。 */
	fun placeholders(): Map<String, String> = linkedMapOf(
		"deviceManufacturer" to manufacturer,
		"deviceModel" to model,
		"device" to device,
		"androidVersion" to androidVersion,
		"sdkInt" to sdkInt.toString(),
		"abi" to abi,
		"appVersion" to appVersion,
		"appVersionCode" to appVersionCode.toString(),
		"appPackage" to packageName,
		"userAgent" to userAgent,
		"locale" to locale,
		"timeZone" to timeZone
	)

	/** 便于复制到 issue / 调试记录的纯文本快照。 */
	fun asText(): String = buildString {
		appendLine("manufacturer=$manufacturer")
		appendLine("model=$model")
		appendLine("device=$device")
		appendLine("androidVersion=$androidVersion")
		appendLine("sdkInt=$sdkInt")
		appendLine("abi=$abi")
		appendLine("supportedAbis=${supportedAbis.joinToString(",")}")
		appendLine("appVersion=$appVersion")
		appendLine("appVersionCode=$appVersionCode")
		appendLine("packageName=$packageName")
		appendLine("userAgent=$userAgent")
		appendLine("locale=$locale")
		appendLine("timeZone=$timeZone")
		append("placeholders=")
		append(placeholders().keys.joinToString(",") { "{$it}" })
	}
}