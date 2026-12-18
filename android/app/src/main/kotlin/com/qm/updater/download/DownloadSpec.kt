package com.qm.updater.download

import java.security.MessageDigest

/**
 * 一次下载请求的不可变描述。
 *
 * 与旧实现（`Downloader.download(url, onProgress, referer, expectedSha256, foreground)` 的一长串
 * 位置参数）相比，这里把「要下什么」与「怎么下」拆开：调用方只描述需求，
 * 引擎内部按 [connections] / 服务器能力自行决定分段还是单流。
 */
data class DownloadSpec(
	val url: String,
	val referer: String = "",
	val expectedSha256: String = "",
	/** 期望的连接数。1 = 强制单流；>1 也要服务器支持 Range 才真正并行。 */
	val connections: Int = DEFAULT_CONNECTIONS,
	/** 前台（用户可感知，可占用更多并发配额）还是后台（MCP/静默安装）。 */
	val foreground: Boolean = true,
	/** 下载最终直链时需要额外携带的请求头（网盘解析后的 Referer / Cookie 等）。 */
	val headers: Map<String, String> = emptyMap(),
	/** 稳定键（网盘直链会过期，续传键仍使用原始分享页地址）。为空时退回 [url]。 */
	val cacheKey: String = "",
) {

	/**
	 * 断点续传与分段文件的命名键：URL 的摘要。
	 *
	 * 不能用完整 URL 做文件名（长度超限、含 `/` `?` 等非法字符），也不能用 hashCode
	 * （32 位碰撞概率在几十个下载项上虽低，但碰撞意味着污染别人的半成品文件）。
	 */
	val key: String by lazy { urlKey(cacheKey.ifBlank { url }) }

	/** 续传分段校验使用的稳定身份：网盘直链刷新后仍能复用半成品。 */
	val identity: String get() = cacheKey.ifBlank { url }

	companion object {
		const val DEFAULT_CONNECTIONS = 4

		fun urlKey(url: String): String {
			val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
			return buildString(24) {
				for (i in 0 until 12) append("%02x".format(digest[i]))
			}
		}
	}
}

/** 下载阶段。UI 只需要知道「在连 / 在下 / 在校验 / 结束」。 */
enum class DownloadPhase { CONNECTING, DOWNLOADING, VERIFYING, COMPLETED, FAILED }

/**
 * 对外暴露的进度快照。
 *
 * 比旧的 `(written, total)` 二元组多了阶段、实际连接数、瞬时速度——
 * 通知栏与安装卡片需要这些信息才能给出「12.3 MB/s · 4 线程」这类可读反馈。
 */
data class DownloadProgress(
	val phase: DownloadPhase,
	val bytes: Long,
	val total: Long,
	val connections: Int = 0,
	val bytesPerSecond: Long = 0L,
) {
	/** 0f..1f；总长未知时返回 0f，调用方应据此显示不定进度。 */
	val fraction: Float
		get() = if (total > 0L) (bytes.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * 下载失败的**结构化**原因。
 *
 * 旧实现把 OkHttp / Ktor / Yukitoki 三类异常各自翻译成字符串再抛出，丢了语义，
 * 导致「能不能重试」「是不是磁盘满了」这类判断只能在 UI 层靠字符串匹配。
 * 这里先归一化成类型，再由 [com.qm.updater.util.DownloadMessages] 统一渲染文案。
 */
sealed interface DownloadError {

	/** 服务器回了非 2xx。 */
	data class Http(val code: Int, val reason: String) : DownloadError

	/** 连接失败 / 读到一半断开 / DNS / TLS。 */
	data class Network(val detail: String) : DownloadError

	/** 超时（连接或读取）。 */
	data class Timeout(val detail: String) : DownloadError

	/** SHA-256 与来源声明的值不一致。 */
	data class Checksum(val expected: String) : DownloadError

	/** 落盘字节数与声明长度不符（被截断）。 */
	data class Size(val expected: Long, val actual: Long) : DownloadError

	/** 磁盘空间不足。 */
	data class NoSpace(val needed: Long, val usable: Long) : DownloadError

	/** 服务器返回空内容 / 0 字节文件。 */
	data object Empty : DownloadError

	/** 其它意外错误（保留原始类名便于日志定位）。 */
	data class Unknown(val detail: String) : DownloadError
}