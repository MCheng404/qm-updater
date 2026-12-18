package com.qm.updater.data.extension

/**
 * 合并自定义源模板的请求占位符。
 *
 * 查询/包名等基础占位符优先级高于设备信息，避免扩展清单中的业务变量被覆盖。
 */
fun mergeExtensionRequestValues(
	baseValues: Map<String, String>,
	deviceValues: Map<String, String>,
	includeDeviceInfo: Boolean
): Map<String, String> {
	if (!includeDeviceInfo) return baseValues
	return LinkedHashMap<String, String>(deviceValues.size + baseValues.size).apply {
		putAll(deviceValues)
		putAll(baseValues)
	}
}