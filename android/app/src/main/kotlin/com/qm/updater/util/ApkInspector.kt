package com.qm.updater.util

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.io.File
import java.util.zip.ZipFile

/** 从 APK 文件（未安装）解析出的真实元数据。 */
data class ApkArchiveInfo(
	val packageName: String,
	val versionName: String,
	val versionCode: Long,
	val appName: String,
	val signatureSha256: String
)

/**
 * 离线 APK 元数据解析器。
 *
 * 官网直链源在下载完成前通常拿不到真实的包名/版本/签名（甚至链接里只有 `iBiliPlayer-bili.apk`），
 * 这里用系统 [PackageManager.getPackageArchiveInfo] 在安装前读出来：
 * - API 28+ 优先 `GET_SIGNING_CERTIFICATES`，为空/失败时退回旧版 `GET_SIGNATURES`；
 * - 签名沿用 [getSignature] 取原始字节后自算 SHA-256（v2/v3 签名在 API 28+ 才有 signingInfo）。
 */
class ApkInspector(context: Context) {

	private val appContext = context.applicationContext

	companion object {
		/**
		 * 预检文件是否真的像 APK/ZIP 容器：先看魔数，再确认 ZIP 内含 `AndroidManifest.xml`。
		 * 下载到 HTML 错误页、空文件或损坏包时快速返回 null，不再交给系统解析器抛模糊异常。
		 */
		internal fun isApkContainer(file: File): Boolean {
			if (!file.isFile || file.length() < 4L) return false
			val magicOk = runCatching {
				file.inputStream().use { stream ->
					val header = ByteArray(4)
					if (stream.read(header) != 4) return@use false
					header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte() &&
						(header[2] == 3.toByte() || header[2] == 5.toByte() || header[2] == 7.toByte()) &&
						(header[3] == 4.toByte() || header[3] == 6.toByte() || header[3] == 8.toByte())
				}
			}.getOrDefault(false)
			if (!magicOk) return false
			return runCatching {
				ZipFile(file).use { zip -> zip.getEntry("AndroidManifest.xml") != null }
			}.getOrDefault(false)
		}
	}

	fun inspect(file: File): ApkArchiveInfo? {
		if (!isApkContainer(file)) {
			Log.w("ApkInspector", "跳过非 APK 容器：${file.name}")
			return null
		}
		val path = file.absolutePath
		val pm = appContext.packageManager
		val info = readArchiveInfo(pm, path) ?: return null
		val packageName = info.packageName.takeIf { it.isNotBlank() } ?: return null
		val appInfo = info.applicationInfo ?: return null
		// 某些 ROM 上 getApplicationLabel 需要 sourceDir 指向 APK 才能加载资源
		appInfo.sourceDir = path
		appInfo.publicSourceDir = path

		val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
			.getOrNull()
			?.takeIf { it.isNotBlank() }
			?: packageName

		var signature = signingBytes(info)
		if (signature.isEmpty() && Build.VERSION.SDK_INT >= 28) {
			// GET_SIGNING_CERTIFICATES 在部分 ROM 的 archive 解析里不填充 signingInfo，退回 GET_SIGNATURES 直接读 signatures 字段
			val legacy = archiveInfo(pm, path, @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES)
			if (legacy != null) signature = signingBytes(legacy)
		}

		val versionCode = if (Build.VERSION.SDK_INT >= 28) {
			info.longVersionCode
		} else {
			@Suppress("DEPRECATION")
			info.versionCode.toLong()
		}
		val versionName = info.versionName.orEmpty().takeUnless { it == "?" }.orEmpty()
		Log.i(
			"ApkInspector",
			"解析 APK 元数据：$packageName $versionName ($versionCode) 签名=" +
				if (signature.isEmpty()) "未知" else signature.toSha256().take(16) + "…"
		)
		return ApkArchiveInfo(
			packageName = packageName,
			versionName = versionName,
			versionCode = versionCode,
			appName = label,
			signatureSha256 = if (signature.isEmpty()) "" else signature.toSha256()
		)
	}

	/** 读取 APK 签名证书原始字节：API 28+ 优先 signingInfo，空/旧解析结果则回退 signatures 字段。 */
	private fun signingBytes(info: PackageInfo): ByteArray {
		if (Build.VERSION.SDK_INT >= 28) {
			val signingInfo = info.signingInfo
			val current = signingInfo?.apkContentsSigners
			if (current != null && current.isNotEmpty()) {
				runCatching { current[0].toByteArray() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
			}
			val history = signingInfo?.signingCertificateHistory
			if (history != null && history.isNotEmpty()) {
				runCatching { history.last().toByteArray() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
			}
		}
		@Suppress("DEPRECATION")
		val legacy = info.signatures
		if (legacy != null && legacy.isNotEmpty()) {
			return runCatching { legacy[0].toByteArray() }.getOrNull() ?: ByteArray(0)
		}
		return ByteArray(0)
	}

	private fun readArchiveInfo(pm: PackageManager, path: String): PackageInfo? {
		val flags = if (Build.VERSION.SDK_INT >= 28) {
			PackageManager.GET_SIGNING_CERTIFICATES
		} else {
			@Suppress("DEPRECATION")
			PackageManager.GET_SIGNATURES
		}
		archiveInfo(pm, path, flags)?.let { return it }
		// 某些 ROM 对首选 flag 返回 null，换另一组再尝试
		val fallback = if (Build.VERSION.SDK_INT >= 28) {
			@Suppress("DEPRECATION")
			PackageManager.GET_SIGNATURES
		} else {
			0
		}
		if (fallback != 0) archiveInfo(pm, path, fallback)?.let { return it }
		return archiveInfo(pm, path, 0)
	}

	private fun archiveInfo(pm: PackageManager, path: String, flags: Int): PackageInfo? =
		runCatching { pm.getPackageArchiveInfo(path, flags) }.getOrNull()
}