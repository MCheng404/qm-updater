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
class ApkCache(private val rootProvider: () -> File, private val limitMb: () -> Long) {

	/** 兼容直接传固定目录的调用方（单测 / 旧构造）；运行时缓存目录由 [rootProvider] 动态提供。 */
	constructor(root: File, limitMb: () -> Long) : this({ root }, limitMb)

	data class Entry(val files: List<File>, val bytes: Long, val savedAt: Long)

	private fun root(): File = rootProvider()

	/** 当前实际使用的缓存根目录（随“保存位置”设置变化）。 */
	fun currentRoot(): File = rootProvider()

	private fun dirFor(key: String) = File(root(), key)

	/** 只把带 manifest.txt 的目录当作缓存条目，避免误删用户自定义目录里的其他文件。 */
	private fun cacheEntries(dir: File): List<File> =
		dir.listFiles()?.filter {
			it.isDirectory &&
				!it.name.startsWith(MIGRATE_PREFIX) &&
				!it.name.startsWith(STORE_PREFIX) &&
				File(it, MANIFEST).isFile
		}.orEmpty()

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
	@Synchronized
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
	 * 优先用 `renameTo`：下载临时目录与缓存在同一文件系统内时是原子重命名，省掉一次几十 /
	 * 上百 MB 的拷贝。自定义到公共目录 / 外部存储后可能跨文件系统，此时自动回退到复制；
	 * 复制成功后再删源文件，任一步失败都会回滚，避免把刚下载好的安装包弄丢。
	 */
	@Synchronized
	fun store(key: String, files: List<File>): Entry? {
		if (files.isEmpty() || files.any { !it.isFile || it.length() <= 0L }) return null
		val rootDir = root()
		val finalDir = File(rootDir, key)
		if (finalDir.exists() && !File(finalDir, MANIFEST).isFile && !finalDir.listFiles().isNullOrEmpty()) {
			// 目标目录若已被用户的其他文件占用（没有缓存清单），不要动它。
			return null
		}
		if (!rootDir.exists() && !rootDir.mkdirs()) return null
		// 清理上次写入被中断留下的临时目录（属于本应用缓存，不影响其他文件）
		rootDir.listFiles()
			?.filter { it.isDirectory && it.name.startsWith(STORE_PREFIX) }
			?.forEach { runCatching { it.deleteRecursively() } }
		val staging = File(rootDir, "$STORE_PREFIX$key-${System.nanoTime()}")
		if (!staging.mkdirs()) return null
		// 已搬走的「源文件 → 临时缓存文件」映射：任一步失败时要把它们搬回原位，
		// 否则调用方拿到的还是原始路径，而文件已经被 rename 走了（多分卷时尤其致命）。
		val movedPairs = ArrayList<Pair<File, File>>(files.size)
		fun rollbackSources() {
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
		}
		files.forEachIndexed { index, source ->
			val target = File(staging, "part-$index.apk")
			val ok = runCatching { source.renameTo(target) }.getOrDefault(false) ||
				runCatching {
					source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
					source.delete()
					true
				}.getOrDefault(false)
			if (!ok) {
				rollbackSources()
				runCatching { staging.deleteRecursively() }
				return null
			}
			movedPairs += source to target
		}
		val bytes = movedPairs.sumOf { it.second.length() }
		val stamp = System.currentTimeMillis()
		val manifestOk = runCatching {
			File(staging, MANIFEST).writeText(
				buildString {
					appendLine("count=${movedPairs.size}")
					appendLine("bytes=$bytes")
					appendLine("time=$stamp")
				}
			)
			File(staging, MANIFEST).isFile && File(staging, MANIFEST).length() > 0L
		}.getOrDefault(false)
		if (!manifestOk) {
			rollbackSources()
			runCatching { staging.deleteRecursively() }
			return null
		}
		if (finalDir.exists() && !runCatching { finalDir.deleteRecursively() }.getOrDefault(false)) {
			rollbackSources()
			runCatching { staging.deleteRecursively() }
			return null
		}
		// staging 与 finalDir 在同一目录下，renameTo 是原子发布；极端文件系统下回退复制。
		val published = runCatching { staging.renameTo(finalDir) }.getOrDefault(false) ||
			runCatching {
				staging.copyRecursively(finalDir, overwrite = true)
				true
			}.getOrDefault(false)
		if (!published) {
			runCatching { finalDir.deleteRecursively() }
			rollbackSources()
			runCatching { staging.deleteRecursively() }
			return null
		}
		runCatching { if (staging.exists()) staging.deleteRecursively() }
		// 显式刷新目录 mtime：部分文件系统对「写文件」不更新父目录时间，
		// 淘汰顺序会因此失真。
		runCatching { finalDir.setLastModified(stamp) }
		val moved = movedPairs.indices.map { File(finalDir, "part-$it.apk") }
		trim()
		return Entry(moved, bytes, stamp)
	}

	/**
	 * 把旧目录中的缓存条目迁移到新目录，并在全部复制成功后才执行 [commit]。
	 *
	 * 采用「先完整复制到临时目录 → 校验后落位 → 提交配置 → 再清理旧条目」的两阶段流程：
	 *  - 迁移中途进程被杀 / 失败时旧目录和旧配置完好，不会出现「文件丢了但位置没切」；
	 *  - 只操作带 manifest.txt 的缓存条目，用户自定义目录里的其他文件不会被牵连；
	 *  - 新目录已有同名且更新的条目时保留新目录那份，跳过旧条目。
	 */
	@Synchronized
	fun migrateTo(newRoot: File, commit: () -> Unit = {}): Boolean {
		val oldRoot = rootProvider()
		if (oldRoot.absolutePath == newRoot.absolutePath) {
			commit()
			return true
		}
		if (!isWritableDir(newRoot)) return false
		// 清理上次迁移被中断留下的临时目录
		newRoot.listFiles()
			?.filter { it.isDirectory && it.name.startsWith(MIGRATE_PREFIX) }
			?.forEach { runCatching { it.deleteRecursively() } }
		val entries = cacheEntries(oldRoot)
		if (entries.isEmpty()) {
			commit()
			return true
		}
		val createdTargets = ArrayList<File>()
		val movedOld = ArrayList<File>()
		fun abort(): Boolean {
			createdTargets.forEach { runCatching { it.deleteRecursively() } }
			return false
		}
		for (child in entries) {
			val target = File(newRoot, child.name)
			val childMtime = child.lastModified()
			if (target.exists()) {
				if (!File(target, MANIFEST).isFile) return abort()
				if (target.lastModified() >= childMtime) {
					// 新目录已有更新的同名缓存，旧条目提交后直接清理即可。
					movedOld += child
					continue
				}
				if (!runCatching { target.deleteRecursively() }.getOrDefault(false)) return abort()
			}
			val staging = File(newRoot, "$MIGRATE_PREFIX${child.name}-${System.nanoTime()}")
			val copied = runCatching {
				child.copyRecursively(staging, overwrite = false)
				true
			}.getOrDefault(false)
			if (!copied) {
				runCatching { staging.deleteRecursively() }
				return abort()
			}
			val placed = runCatching { staging.renameTo(target) }.getOrDefault(false) ||
				runCatching {
					staging.copyRecursively(target, overwrite = true)
					staging.deleteRecursively()
					true
				}.getOrDefault(false)
			if (!placed) {
				runCatching { staging.deleteRecursively() }
				runCatching { target.deleteRecursively() }
				return abort()
			}
			runCatching { target.setLastModified(childMtime) }
			createdTargets += target
			movedOld += child
		}
		commit()
		// 配置已生效，清理旧目录里已迁移的缓存条目（不碰其他文件）。
		movedOld.forEach { runCatching { it.deleteRecursively() } }
		runCatching { if (oldRoot.listFiles().isNullOrEmpty()) oldRoot.delete() }
		return true
	}

	/** 只保留最近使用、且总量不超过上限。 */
	@Synchronized
	fun trim() {
		val limit = limitMb().coerceIn(128L, 8192L) * 1024 * 1024
		val dirs = cacheEntries(root())
		if (dirs.isEmpty()) return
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

	@Synchronized
	fun usage(): Long = cacheEntries(root()).sumOf { dirSize(it) }

	/** 清空缓存，返回释放的字节数；只删除缓存条目，保留目录里的其他文件。 */
	@Synchronized
	fun clear(): Long {
		val entries = cacheEntries(root())
		val freed = entries.sumOf { dirSize(it) }
		entries.forEach { runCatching { it.deleteRecursively() } }
		return freed
	}

	private fun dirSize(dir: File): Long =
		dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

	private fun isWritableDir(dir: File): Boolean {
		if (!dir.exists() && !dir.mkdirs()) return false
		if (!dir.isDirectory) return false
		val probe = File(dir, ".qm-write-test-${System.nanoTime()}")
		return runCatching {
			probe.outputStream().use { it.write(1) }
			true
		}.getOrDefault(false).also { runCatching { probe.delete() } }
	}

	companion object {
		private const val MANIFEST = "manifest.txt"
		private const val MIGRATE_PREFIX = ".qm-migrate-"
		private const val STORE_PREFIX = ".qm-store-"

		/** 人类可读的大小（设置页展示用）。 */
		fun format(bytes: Long): String = when {
			bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", bytes / 1024.0 / 1024 / 1024)
			bytes >= 1024L * 1024 -> String.format(Locale.US, "%.0f MB", bytes / 1024.0 / 1024)
			bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
			else -> "$bytes B"
		}
	}
}
