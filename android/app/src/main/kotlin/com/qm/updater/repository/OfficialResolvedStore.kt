package com.qm.updater.repository

import com.qm.updater.data.official.hostOf
import com.qm.updater.prefs.Prefs

/** 官网 APK 下载后解析出的元数据。 */
data class OfficialResolvedInfo(
	val packageName: String,
	val versionName: String,
	val versionCode: Long,
	val signatureSha256: String,
	val appName: String,
	val resolvedAt: Long,
	/** 下载得到的 APK 文件大小（字节），用于对不含版本号的官网 latest 链接做更新指纹比对。 */
	val apkSize: Long = 0L
)

/**
 * 官网 APK 元数据缓存（持久化在 [Prefs.officialResolvedMetadata]）。
 *
 * 官网页面往往只给「最新 APK 的下载地址」而不写版本号（如哔哩哔哩），
 * 下载完成后由安装流程解析真实包名/版本/签名并写回这里，
 * 之后更新扫描就能用缓存版本与已安装版本比较，避免每次扫描都误报或漏报。
 */
class OfficialResolvedStore(private val prefs: Prefs) {

	companion object {
		private const val MAX_ENTRIES = 40

		/** 缓存键：官网规范域名（内置站点的子域名/别名映射到同一键，如 bilibili.com → app.bilibili.com）。 */
		fun keyFor(siteUrl: String?): String {
			if (siteUrl.isNullOrBlank()) return ""
			val host = hostOf(siteUrl).ifBlank { siteUrl.trim().lowercase() }
			return when {
				host.endsWith("weixin.qq.com") || host.endsWith("wechat.com") -> "weixin.qq.com"
				host.endsWith("bilibili.com") -> "app.bilibili.com"
				else -> host
			}
		}
	}

	private fun sanitize(value: String): String =
		value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

	private fun readEntries(): LinkedHashMap<String, OfficialResolvedInfo> {
		val map = LinkedHashMap<String, OfficialResolvedInfo>()
		prefs.officialResolvedMetadata.get().lineSequence().forEach { line ->
			if (line.isBlank()) return@forEach
			val parts = line.split('\t')
			if (parts.size < 7) return@forEach
			val key = parts[0]
			val pkg = parts[1]
			if (key.isBlank() || pkg.isBlank()) return@forEach
			val versionCode = parts[3].toLongOrNull() ?: return@forEach
			val resolvedAt = parts[6].toLongOrNull() ?: 0L
			map[key] = OfficialResolvedInfo(
				packageName = pkg,
				versionName = parts[2],
				versionCode = versionCode,
				signatureSha256 = parts[4],
				appName = parts[5],
				resolvedAt = resolvedAt,
				apkSize = parts.getOrNull(7)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
			)
		}
		return map
	}

	fun get(siteUrl: String?): OfficialResolvedInfo? {
		val key = keyFor(siteUrl)
		if (key.isBlank()) return null
		return readEntries()[key]
	}

	fun put(siteUrl: String?, info: OfficialResolvedInfo) {
		val key = keyFor(siteUrl)
		if (key.isBlank()) return
		val map = readEntries()
		map.remove(key)
		map[key] = info
		while (map.size > MAX_ENTRIES) {
			val eldest = map.keys.firstOrNull() ?: break
			map.remove(eldest)
		}
		val encoded = map.entries.joinToString("\n") { (k, v) ->
			listOf(
				sanitize(k),
				sanitize(v.packageName),
				sanitize(v.versionName),
				v.versionCode.toString(),
				sanitize(v.signatureSha256),
				sanitize(v.appName),
				v.resolvedAt.toString(),
				v.apkSize.toString()
			).joinToString("\t")
		}
		runCatching { prefs.officialResolvedMetadata.put(encoded) }
	}
}