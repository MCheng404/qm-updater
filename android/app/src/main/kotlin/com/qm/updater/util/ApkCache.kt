package com.qm.updater.util

import com.qm.updater.download.DownloadSpec
import java.io.File
import java.util.Locale

/**
 * 安装包缓存。
 *
 * 解决的实际问题：下载完的 APK 目前生命周期只有「下载 → 安装 → 立刻 delete」，
 * 用户切走应用、进程被系统回收、系统安装器还在等确认时，文件就没了 —— 只能重下。
 * 100 MB 的包在弱网下重下几分钟，体验非常差。
 *
 * 设计取舍：
 *  - **落 filesDir 而不是 cacheDir**：cacheDir 会被系统在低存储时清空，
 *    而这里存的正是「用户主动下载、可能马上要装」的数据；
 *  - **一个版本一个目录**：分卷（Play / XAPK）是多文件，目录天然容纳；
 *  - **元信息用文本清单**：字段少，避免再引一个序列化器（也避开 R8 裁剪字段的风险）；
 *  - **超限按「最久未使用」淘汰**：不设 TTL，用户常用的包自然留得住；
 *  - **命中即跳过下载**：安装前先按 key 查，查到直接进安装流程。
 */
class ApkCache(private val root: File, private val limitMb: () -> Long) {

	data class Entry(val files: List<File>, val bytes: Long, val savedAt: Long)

	private fun dirFor(key: String) = File(root, key)

	/**
	 * 缓存键：**包名 + versionCode** 是天然的唯一标识；拿不到版本号时退回 URL 摘要。
	 *
	 * 不能用「包名」单独做键：那样新版本会复用旧包，装上去版本号不变，
	 * 反而让用户以为更新没生效。
	 */
	fun keyFor(packageName: String, versionCode: Long, url: String): String {
		val base = if (packageName.isNotBlank() && versionCode > 0L) {
			"${packageName}-$versionCode"
		} else {
			"url-" + DownloadSpec.urlKey(url).take(16)
		}
		return base.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)
	}

	/** 查缓存；清单损坏、文件缺失、大小为 0 都视为未命中。 */
	fun find(key: String): Entry? {
		val dir = dirFor(key)
		val manifest = File(dir, MANIFEST)
		if (!manifest.isFile) return null
		val fields = runCatching {
			manifest.readLines()
				.mapNotNull { line ->
					val at = line.indexOf('=')
					if (at <= 0) null else line.substring(0, at) to line.substring(at + 1)
				}
				.toMap()
		}.getOrNull() ?: return null
		val count = fields["count"]?.toIntOrNull() ?: return null
		val savedAt = fields["time"]?.toLongOrNull() ?: 0L
		if (count <= 0) return null
		val files = (0 until count).map { File(dir, "part-$it.apk") }
		if (files.any { !it.isFile || it.length() <= 0L }) {
			// 半残缓存：直接清掉，避免每次安装都白查一遍
			runCatching { dir.deleteRecursively() }
			return null
		}
		// 命中即视为「最近使用」：目录 mtime 就是这里的 LRU 时钟，
		// 不刷新的话常用包会被当成老包先淘汰掉。
		runCatching { dir.setLastModified(System.currentTimeMillis()) }
		return Entry(files, files.sumOf { it.length() }, savedAt)
	}

	/**
	 * 把刚下载完的文件移进缓存。
	 *
	 * 用 `renameTo` 而不是复制：两者都在应用私有目录，同一文件系统内的重命名是原子的，
	 * 也省掉一次几十 / 上百 MB 的拷贝。跨文件系统（极少数机型）时才回退到复制。
	 */
	fun store(key: String, files: List<File>): Entry? {
		if (files.isEmpty() || files.any { !it.isFile || it.length() <= 0L }) return null
		val dir = dirFor(key)
		runCatching { dir.deleteRecursively() }
		if (!dir.mkdirs()) return null
		val moved = ArrayList<File>(files.size)
		// 已搬走的「源文件 → 缓存文件」映射：任一步失败时要把它们搬回原位，
		// 否则调用方拿到的还是原始路径，而文件已经被 rename 走了（多分卷时尤其致命）。
		val movedPairs = ArrayList<Pair<File, File>>(files.size)
		files.forEachIndexed { index, source ->
			val target = File(dir, "part-$index.apk")
			val ok = runCatching { source.renameTo(target) }.getOrDefault(false) ||
				runCatching {
					source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
					source.delete()
					true
				}.getOrDefault(false)
			if (!ok) {
				// 回滚：把已经搬走的文件还原，保证调用方手里的原始路径仍然可用，
				// 避免「缓存写入失败」连带把刚下载好的安装包弄丢。
				movedPairs.forEach { (original, cached) ->
					runCatching {
						if (!original.exists() && cached.isFile) {
							if (!cached.renameTo(original)) {
								cached.inputStream().use { input ->
									original.outputStream().use { output -> input.copyTo(output) }
								}
								cached.delete()
							}
						}
					}
				}
				runCatching { dir.deleteRecursively() }
				return null
			}
			moved += target
			movedPairs += source to target
		}
		val bytes = moved.sumOf { it.length() }
		runCatching {
			File(dir, MANIFEST).writeText(
				buildString {
					appendLine("count=${moved.size}")
					appendLine("bytes=$bytes")
					appendLine("time=${System.currentTimeMillis()}")
				}
			)
		}
		// 显式刷新目录 mtime：部分文件系统对「写文件」不更新父目录时间，
		// 淘汰顺序会因此失真。
		runCatching { dir.setLastModified(System.currentTimeMillis()) }
		trim()
		return Entry(moved, bytes, System.currentTimeMillis())
	}

	/** 只保留最近使用、且总量不超过上限。 */
	fun trim() {
		val limit = limitMb().coerceIn(128L, 8192L) * 1024 * 1024
		val dirs = root.listFiles()?.filter { it.isDirectory } ?: return
		var total = dirs.sumOf { dirSize(it) }
		if (total <= limit) return
		dirs.sortedBy { it.lastModified() }.forEach { dir ->
			if (total <= limit) return@forEach
			val size = dirSize(dir)
			val deleted = runCatching { dir.deleteRecursively() }.getOrDefault(false)
			// 原实现只删不扣减 total，导致只要超限一次就把所有缓存目录清空。
			if (deleted) total -= size
		}
	}

	fun usage(): Long = root.listFiles()?.filter { it.isDirectory }?.sumOf { dirSize(it) } ?: 0L

	/** 清空缓存，返回释放的字节数。 */
	fun clear(): Long {
		val freed = usage()
		root.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
		return freed
	}

	private fun dirSize(dir: File): Long =
		dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

	companion object {
		private const val MANIFEST = "manifest.txt"

		/** 人类可读的大小（设置页展示用）。 */
		fun format(bytes: Long): String = when {
			bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", bytes / 1024.0 / 1024 / 1024)
			bytes >= 1024L * 1024 -> String.format(Locale.US, "%.0f MB", bytes / 1024.0 / 1024)
			bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
			else -> "$bytes B"
		}
	}
}
