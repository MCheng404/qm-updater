package com.qm.updater.download.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class CloudResponse(
	val code: Int,
	val body: String,
	val headers: Map<String, List<String>>,
	val finalUrl: String
) {
	val successful: Boolean get() = code in 200..299

	fun header(name: String): String? =
		headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

	fun headerValues(name: String): List<String> =
		headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()
}

/** 网盘解析内部使用的轻量 HTTP 封装（OkHttp + 协程取消 + 大小上限）。 */
internal class CloudHttp(private val client: OkHttpClient) {

	/** 网盘接口响应（token / 临时直链）不进入 OkHttp 磁盘缓存，避免拿到过期凭证。 */
	private val noCacheClient: OkHttpClient by lazy { client.newBuilder().cache(null).build() }

	private val jsonType = "application/json; charset=utf-8".toMediaType()
	private val formType = "application/x-www-form-urlencoded".toMediaType()

	suspend fun get(
		url: String,
		headers: Map<String, String> = emptyMap(),
		maxBytes: Int = 4 * 1024 * 1024
	): CloudResponse = execute(Request.Builder().url(url).applyHeaders(headers).get().build(), maxBytes)

	/** 不自动跟随重定向的 GET：用于需要逐跳收集 Set-Cookie 的站点（百度分享页）。 */
	suspend fun getNoRedirect(
		url: String,
		headers: Map<String, String> = emptyMap(),
		maxBytes: Int = 4 * 1024 * 1024
	): CloudResponse {
		val redirectless = noCacheClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
		return execute(
			Request.Builder().url(url).applyHeaders(headers).get().build(),
			maxBytes,
			redirectless
		)
	}

	suspend fun postJson(
		url: String,
		json: String,
		headers: Map<String, String> = emptyMap(),
		maxBytes: Int = 4 * 1024 * 1024
	): CloudResponse = execute(
		Request.Builder().url(url).applyHeaders(headers).post(json.toRequestBody(jsonType)).build(),
		maxBytes
	)

	suspend fun postForm(
		url: String,
		fields: Map<String, String>,
		headers: Map<String, String> = emptyMap(),
		maxBytes: Int = 4 * 1024 * 1024
	): CloudResponse {
		val body: RequestBody = fields.entries.joinToString("&") { (k, v) ->
			"${encode(k)}=${encode(v)}"
		}.toRequestBody(formType)
		return execute(Request.Builder().url(url).applyHeaders(headers).post(body).build(), maxBytes)
	}

	private fun Request.Builder.applyHeaders(headers: Map<String, String>): Request.Builder = apply {
		headers.forEach { (name, value) ->
			runCatching { header(name, value) }
		}
	}

	private suspend fun execute(
		request: Request,
		maxBytes: Int,
		activeClient: OkHttpClient = noCacheClient
	): CloudResponse {
		val response = activeClient.newCall(request).await()
		response.use { resp ->
			val body = withContext(Dispatchers.IO) {
				val stream = resp.body?.byteStream() ?: return@withContext ""
				stream.use { it.readLimitedUtf8(maxBytes) }
			}
			return CloudResponse(
				code = resp.code,
				body = body,
				headers = resp.headers.toMultimap(),
				finalUrl = resp.request.url.toString()
			)
		}
	}

	private fun InputStream.readLimitedUtf8(limit: Int): String {
		val out = ByteArrayOutputStream()
		val buffer = ByteArray(8192)
		var total = 0
		while (true) {
			val read = read(buffer)
			if (read < 0) break
			total += read
			if (total > limit) throw IOException("响应过大")
			out.write(buffer, 0, read)
		}
		return out.toString(Charsets.UTF_8.name())
	}

	private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
		continuation.invokeOnCancellation { runCatching { cancel() } }
		enqueue(object : Callback {
			override fun onFailure(call: Call, e: IOException) {
				if (continuation.isActive) continuation.resumeWithException(e)
			}

			override fun onResponse(call: Call, response: Response) {
				if (continuation.isActive) continuation.resume(response) else response.close()
			}
		})
	}

	private fun encode(value: String): String = buildString(value.length) {
		val bytes = value.toByteArray(Charsets.UTF_8)
		for (byte in bytes) {
			val c = byte.toInt() and 0xFF
			when {
				c == ' '.code -> append('+')
				c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code -> append(c.toChar())
				c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code -> append(c.toChar())
				else -> append('%').append("%02X".format(c))
			}
		}
	}
}

internal fun Map<String, String>.withCookie(cookie: String): Map<String, String> {
	if (cookie.isBlank()) return this
	val result = LinkedHashMap(this)
	result["Cookie"] = cookie.trim()
	return result
}