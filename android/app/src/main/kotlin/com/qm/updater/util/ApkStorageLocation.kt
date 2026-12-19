package com.qm.updater.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import com.qm.updater.R
import com.qm.updater.prefs.Prefs
import java.io.File

/**
 * 安装包缓存的存放位置。
 *
 * 支持四种位置：
 *  - 应用私有目录：filesDir/apk-cache，默认，不需要任何存储权限；
 *  - 应用外部目录：Android/data/<pkg>/files/apk-cache，不需要额外权限，USB / 文件管理器可见；
 *  - 公共下载目录：内部存储/Download/QM Updater，需要“所有文件访问权限”（Android 10 及以下为存储读写权限）；
 *  - 自定义目录：系统文件夹选择器选取的本地目录，同样需要公共存储权限。
 *
 * 真正操作文件仍统一走 [File]：Root / Shizuku 安装会直接 `cp` 缓存路径，
 * 普通安装通过 `inputStream()` 读取，都能直接消费本地路径，不需要为 SAF 单独改造安装链路。
 */
class ApkStorageLocation(
	private val context: Context,
	private val prefs: Prefs
) {

	enum class Mode(val id: Int) {
		PRIVATE(0),
		APP_EXTERNAL(1),
		PUBLIC_DOWNLOADS(2),
		CUSTOM(3);

		companion object {
			fun fromId(id: Int): Mode = entries.firstOrNull { it.id == id } ?: PRIVATE
		}
	}

	enum class Permission {
		NONE,
		ALL_FILES,
		WRITE_EXTERNAL
	}

	fun configuredMode(): Mode = Mode.fromId(prefs.apkCacheStorageMode.get())

	/** 当前配置对应的目录；配置不完整（例如自定义目录为空）时返回 null。 */
	fun targetDir(mode: Mode, customPath: String): File? = when (mode) {
		Mode.PRIVATE -> defaultDir()
		Mode.APP_EXTERNAL -> appExternalDir()
		Mode.PUBLIC_DOWNLOADS -> publicDownloadsDir()
		Mode.CUSTOM -> customPath.trim().takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isAbsolute }
	}

	fun targetDir(mode: Mode): File? = targetDir(mode, prefs.apkCacheCustomPath.get())

	/**
	 * 当前实际生效的缓存目录。
	 *
	 * 外部存储被卸载、权限被撤销时回落到应用私有目录，保证下载与缓存功能不中断；
	 * 配置本身保持不变，用户重新授权后自动恢复。
	 */
	fun currentDir(): File {
		val configured = targetDir(configuredMode())?.takeIf { isMounted(it) && hasPermission(it) }
		val dir = configured ?: defaultDir()
		if (!dir.exists()) runCatching { dir.mkdirs() }
		return dir
	}

	fun defaultDir(): File = File(context.filesDir, "apk-cache")

	fun appExternalDir(): File? = context.getExternalFilesDir(null)?.let { File(it, "apk-cache") }

	fun publicDownloadsDir(): File =
		File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), APP_FOLDER)

	/** 该目录需要哪种权限；应用自有目录永远不需要额外权限。 */
	fun permissionFor(dir: File): Permission {
		if (isAppOwned(dir)) return Permission.NONE
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			Permission.ALL_FILES
		} else {
			Permission.WRITE_EXTERNAL
		}
	}

	fun hasPermission(dir: File): Boolean = when (permissionFor(dir)) {
		Permission.NONE -> true
		Permission.ALL_FILES -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
		Permission.WRITE_EXTERNAL -> ContextCompat.checkSelfPermission(
			context,
			Manifest.permission.WRITE_EXTERNAL_STORAGE
		) == PackageManager.PERMISSION_GRANTED
	}

	fun isAppOwned(dir: File): Boolean {
		val path = canonicalPath(dir)
		return appOwnedRoots().any { base -> isUnder(path, canonicalPath(File(base))) }
	}

	/** 把系统的文件夹选择结果（tree URI）映射成本地 [File]；只接受本机外部存储提供方。 */
	fun resolveTreeUri(uri: Uri): File? {
		if (uri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
		val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
		val split = docId.indexOf(':')
		if (split <= 0) return null
		val volumeId = docId.substring(0, split)
		val relative = docId.substring(split + 1).trim('/')
		val base = if (volumeId.equals("primary", ignoreCase = true)) {
			Environment.getExternalStorageDirectory()
		} else {
			File("/storage", volumeId).takeIf { it.isDirectory }
		} ?: return null
		return if (relative.isEmpty()) base else File(base, relative)
	}

	/** 展示用路径：外部存储前缀本地化，应用私有目录去掉冗长的 /data/user/0 前缀。 */
	fun displayPath(dir: File): String {
		val path = dir.absolutePath
		val primary = Environment.getExternalStorageDirectory()?.absolutePath
		val privateBase = listOf(context.filesDir.absolutePath, context.cacheDir.absolutePath)
			.firstOrNull { isUnder(path, it) }
		val externalBase = (context.getExternalFilesDirs(null).filterNotNull() + context.externalCacheDirs.filterNotNull())
			.map { it.absolutePath }
			.firstOrNull { isUnder(path, it) }
		return when {
			privateBase != null -> joinDisplay(
				context.getString(R.string.apk_storage_prefix_private),
				relativeTo(path, privateBase)
			)
			externalBase != null -> joinDisplay(
				context.getString(R.string.apk_storage_prefix_app_external),
				relativeTo(path, externalBase)
			)
			primary != null && isUnder(path, primary) -> joinDisplay(
				context.getString(R.string.apk_storage_prefix_internal),
				relativeTo(path, primary)
			)
			else -> path
		}
	}

	private fun joinDisplay(prefix: String, relative: String): String =
		if (relative.isEmpty()) prefix else "$prefix/$relative"

	private fun appOwnedRoots(): List<String> = buildList {
		add(context.filesDir.absolutePath)
		add(context.cacheDir.absolutePath)
		context.getExternalFilesDirs(null).filterNotNull().forEach { add(it.absolutePath) }
		context.externalCacheDirs.filterNotNull().forEach { add(it.absolutePath) }
	}

	private fun isMounted(dir: File): Boolean {
		if (isAppOwned(dir)) return true
		val path = dir.absolutePath
		val primary = Environment.getExternalStorageDirectory()?.absolutePath
		if (primary != null && isUnder(path, primary)) {
			return Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED
		}
		val normalized = path.trimEnd('/')
		if (normalized.startsWith("/storage/")) {
			val volume = normalized.removePrefix("/storage/").substringBefore('/')
			if (volume.isNotEmpty() && volume != "emulated" && volume != "self") {
				return Environment.getExternalStorageState(File("/storage", volume)) == Environment.MEDIA_MOUNTED
			}
		}
		return true
	}

	companion object {
		const val APP_FOLDER = "QM Updater"
		private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

		/** 确认目录可创建且真的能写入（权限不足 / 只读挂载 / 路径冲突都会在这里暴露）。 */
		fun isWritableDir(dir: File): Boolean {
			if (!dir.exists() && !dir.mkdirs()) return false
			if (!dir.isDirectory) return false
			val probe = File(dir, ".qm-write-test-${System.nanoTime()}")
			return runCatching {
				probe.outputStream().use { it.write(1) }
				true
			}.getOrDefault(false).also { runCatching { probe.delete() } }
		}

		private fun canonicalPath(file: File): String =
			runCatching { file.canonicalPath }.getOrDefault(file.absolutePath).trimEnd('/')

		private fun isUnder(path: String, base: String): Boolean {
			val normalizedBase = base.trimEnd('/')
			return path == normalizedBase || path.startsWith("$normalizedBase/")
		}

		private fun relativeTo(path: String, base: String): String =
			path.removePrefix(base.trimEnd('/')).trimStart('/')
	}
}