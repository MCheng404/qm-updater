package com.qm.updater.util.net

import android.util.Log
import com.google.gson.JsonParser
import com.qm.updater.prefs.Prefs
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 安全干净 DNS：通过 DNS-over-HTTPS（DoH）解析域名，减少运营商劫持与 DNS 污染。
 *
 * 设计取舍：
 *  - 只依赖两个公共 JSON DoH 端点（Cloudflare / Google），直接用 IP 建连，避免解析 DoH 域名本身又依赖系统 DNS；
 *  - 先查 A，再查 AAAA，兼容纯 IPv6 网络，又不让每次解析都多等一轮 RTT；
 *  - 所有失败（网络不可用、DoH 被阻断、返回异常）都自动回退系统 DNS，保证网络可用性优先；
 *  - 结果做短缓存（2 分钟）减少重复请求；IP 字面量、localhost、.local 与单标签内网主机直接交给系统解析。
 *
 * 开关每次查询时实时读取 [Prefs.secureDnsEnabled]，切换后无需重启应用。
 */
class SecureDns(private val prefs: Prefs) : Dns {

	companion object {
		private const val TAG = "SecureDns"
		private const val CACHE_TTL_MS = 2 * 60 * 1000L
		private const val FALLBACK_CACHE_TTL_MS = 15 * 1000L
		private const val MAX_CACHE_ENTRIES = 512

		private const val TYPE_A = 1
		private const val TYPE_AAAA = 28
	}

	private data class CacheEntry(val addresses: List<InetAddress>, val expiresAtMs: Long)

	private data class Endpoint(val baseUrl: String, val accept: String)

	private val endpoints = listOf(
		Endpoint("https://1.1.1.1/dns-query", "application/dns-json"),
		Endpoint("https://8.8.8.8/resolve", "application/json")
	)

	private val cache = ConcurrentHashMap<String, CacheEntry>()
	private val locks = ConcurrentHashMap<String, Any>()

	/** DoH 传输自身使用系统解析器，避免递归调用；若用户配置了应用内代理则一并沿用。 */
	private val client: OkHttpClient by lazy {
		OkHttpClient.Builder()
			.connectTimeout(2500, TimeUnit.MILLISECONDS)
			.readTimeout(3000, TimeUnit.MILLISECONDS)
			.callTimeout(4, TimeUnit.SECONDS)
			.retryOnConnectionFailure(false)
			.apply { ProxyConfig.from(prefs)?.let { proxy(it) } }
			.build()
	}

	override fun lookup(hostname: String): List<InetAddress> {
		if (!prefs.secureDnsEnabled.get()) return Dns.SYSTEM.lookup(hostname)
		val host = hostname.lowercase(Locale.ROOT).trimEnd('.')
		if (host.isEmpty() || shouldUseSystem(host)) return Dns.SYSTEM.lookup(hostname)

		cache[host]?.takeIf { it.addresses.isNotEmpty() && it.expiresAtMs > System.currentTimeMillis() }
			?.let { return it.addresses }

		val lock = locks.computeIfAbsent(host) { Any() }
		synchronized(lock) {
			cache[host]?.takeIf { it.addresses.isNotEmpty() && it.expiresAtMs > System.currentTimeMillis() }
				?.let { return it.addresses }

			val resolved = resolveViaDoh(host)
			if (resolved.isNotEmpty()) {
				putCache(host, resolved, CACHE_TTL_MS)
				return resolved
			}

			// DoH 全部失败：回退系统 DNS，并只做短缓存，网络恢复后尽快重新尝试 DoH。
			Log.w(TAG, "DoH 解析失败，回退系统 DNS：$host")
			val fallback = runCatching { Dns.SYSTEM.lookup(hostname) }
				.getOrElse { throw UnknownHostException("Unable to resolve host \"$hostname\"") }
			if (fallback.isNotEmpty()) putCache(host, fallback, FALLBACK_CACHE_TTL_MS)
			return fallback
		}
	}

	private fun putCache(host: String, addresses: List<InetAddress>, ttlMs: Long) {
		if (cache.size >= MAX_CACHE_ENTRIES) {
			val now = System.currentTimeMillis()
			cache.entries.removeIf { it.value.expiresAtMs <= now }
			if (cache.size >= MAX_CACHE_ENTRIES) cache.clear()
		}
		cache[host] = CacheEntry(addresses, System.currentTimeMillis() + ttlMs)
	}

	/** 本机地址、IP 字面量、局域网 / mDNS 名称、无点内网主机名都交给系统 DNS。 */
	private fun shouldUseSystem(host: String): Boolean {
		if (!host.contains('.')) return true
		if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
		return isIpLiteral(host)
	}

	private fun resolveViaDoh(host: String): List<InetAddress> {
		val ipv4 = queryType(host, "A", TYPE_A)
		if (ipv4.isNotEmpty()) return ipv4
		return queryType(host, "AAAA", TYPE_AAAA)
	}

	private fun queryType(host: String, typeName: String, recordType: Int): List<InetAddress> {
		for (endpoint in endpoints) {
			val result = runCatching { queryEndpoint(endpoint, host, typeName, recordType) }
				.onFailure { Log.d(TAG, "DoH 端点不可用：${endpoint.baseUrl}（${it.message ?: it.javaClass.simpleName}）") }
				.getOrNull()
			if (result != null) return result
		}
		return emptyList()
	}

	/** 返回 null 表示该端点请求失败（继续试下一个）；返回空列表表示解析成功但无记录。 */
	private fun queryEndpoint(
		endpoint: Endpoint,
		host: String,
		typeName: String,
		recordType: Int
	): List<InetAddress>? {
		val url = endpoint.baseUrl.toHttpUrl().newBuilder()
			.addQueryParameter("name", host)
			.addQueryParameter("type", typeName)
			.build()
		val request = Request.Builder()
			.url(url)
			.header("Accept", endpoint.accept)
			.header("User-Agent", "QM-Updater-DoH")
			.build()
		client.newCall(request).execute().use { response ->
			if (!response.isSuccessful) return null
			val body = response.body?.string()?.takeIf { it.isNotBlank() } ?: return null
			return parseDohJson(body, recordType)
		}
	}

	/** 解析 Google/Cloudflare 通用的 DoH JSON 响应；SERVFAIL 抛异常以触发回退下一个端点。 */
	private fun parseDohJson(body: String, recordType: Int): List<InetAddress> {
		val root = JsonParser.parseString(body).asJsonObject
		when (root.get("Status")?.asInt ?: 0) {
			0 -> Unit
			3 -> return emptyList() // NXDOMAIN
			else -> throw IOException("DoH status=${root.get("Status")?.asInt}")
		}
		val answers = root.getAsJsonArray("Answer") ?: return emptyList()
		val result = ArrayList<InetAddress>(answers.size())
		for (element in answers) {
			val obj = runCatching { element.asJsonObject }.getOrNull() ?: continue
			if (obj.get("type")?.asInt != recordType) continue
			val data = runCatching { obj.get("data")?.asString }.getOrNull()?.trim().orEmpty()
			if (!isIpLiteral(data)) continue
			runCatching { InetAddress.getByName(data) }.getOrNull()?.let(result::add)
		}
		return result.distinctBy { it.hostAddress }
	}

	private fun isIpLiteral(value: String): Boolean {
		if (value.isEmpty()) return false
		if (value.contains(':')) {
			// IPv6 字面量至少包含一个冒号，并且只允许十六进制、冒号和点（IPv4 映射）
			return value.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
		}
		val parts = value.split('.')
		if (parts.size != 4) return false
		return parts.all { part -> part.isNotEmpty() && part.all(Char::isDigit) && part.toIntOrNull() in 0..255 }
	}
}