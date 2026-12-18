package com.qm.updater.download.cloud

import java.io.IOException

/** 网盘直链解析后的下载目标：最终 URL + 下载时必须携带的请求头。 */
data class CloudDownloadTarget(
	val url: String,
	val headers: Map<String, String> = emptyMap(),
	val size: Long = 0L,
	val provider: CloudProvider = CloudProvider.UNKNOWN
)

enum class CloudProvider(val label: String) {
	LANZOU("蓝奏云"),
	CTFILE("城通网盘"),
	QUARK("夸克网盘"),
	PAN123("123 云盘"),
	BAIDU("百度网盘"),
	UNKNOWN("网盘")
}

/** 可选的网盘登录 Cookie：夸克 / 百度 / 123 云盘在部分资源上要求登录后下载。 */
data class CloudDriveConfig(
	val quarkCookie: String = "",
	val baiduCookie: String = "",
	val pan123Cookie: String = ""
)

/** 网盘解析失败；message 直接面向用户展示。 */
class CloudDriveException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal const val CLOUD_DESKTOP_UA =
	"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

internal const val CLOUD_QUARK_UA =
	"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
		"quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch"