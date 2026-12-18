package com.qm.updater.util

import com.qm.updater.R
import com.qm.updater.download.DownloadError

/**
 * 把引擎产出的结构化 [DownloadError] 渲染成本地化文案。
 *
 * 放在 util 层的原因：引擎本身不持有 `Context`，而文案必须走 Android 资源
 * （22 个语种）。这样引擎可单测、可复用，文案又完全跟随系统语言。
 */
class DownloadMessages(private val stringer: Stringer) {

	fun describe(error: DownloadError): String = when (error) {
		is DownloadError.Http -> stringer.get(R.string.download_error_http, error.code, error.reason)
		is DownloadError.Network -> stringer.get(R.string.download_error_network, error.detail)
		is DownloadError.Timeout -> stringer.get(R.string.download_error_timeout, error.detail)
		is DownloadError.Checksum -> stringer.get(R.string.download_error_checksum)
		is DownloadError.Size -> stringer.get(R.string.download_error_size, error.expected, error.actual)
		is DownloadError.NoSpace -> stringer.get(R.string.download_error_no_space)
		DownloadError.Empty -> stringer.get(R.string.download_error_empty)
		is DownloadError.Unknown -> stringer.get(R.string.download_error_failed, error.detail)
	}
}