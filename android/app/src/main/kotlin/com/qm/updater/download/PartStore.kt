package com.qm.updater.download

import java.io.File

/**
 * 半成品文件仓库：一个 URL 一个目录。
 *
 * 目录结构：
 * ```
 * <root>/<urlKey>/
 *   meta.txt          声明总长 / 连接数 / ETag，用于判断上次的半成品还能不能续
 *   seg-000.bin ...    分段下载的每段独立落盘
 *   stream.bin         单流下载（或服务器不支持 Range）时的续传文件
 * ```
 *
 * 为什么分段要「一段一个文件」而不是共用一个 RandomAccessFile：
 *  - 共用文件在中断后无法区分「哪些区间已经写完」，续传只能整段重来；
 *  - 独立文件天然可续——每段只需看自己的长度；
 *  - 也避免多线程争用同一个 FileChannel 的 seek/position（旧实现竞态来源之一）。
 * 代价是最后要拼接一次，纯磁盘顺序写，比重新下载便宜得多。
 */
class PartStore(private val root: File, private val key: String) {

	val dir = File(root, key)

	fun ensureDir(): File {
		if (!dir.exists()) dir.mkdirs()
		return dir
	}

	fun segmentFile(index: Int): File = File(ensureDir(), "seg-%03d.bin".format(index))

	fun streamFile(): File = File(ensureDir(), "stream.bin")

	private fun metaFile(): File = File(dir, "meta.txt")

	/** 读上次的元信息；缺失或损坏一律当作没有（宁可重下，不要用错的长度续传）。 */
	fun readMeta(): PartMeta? {
		val file = metaFile()
		if (!file.isFile) return null
		val fields = runCatching {
			file.readLines()
				.mapNotNull { line ->
					val at = line.indexOf('=')
					if (at <= 0) null else line.substring(0, at) to line.substring(at + 1)
				}
				.toMap()
		}.getOrNull() ?: return null
		val total = fields["total"]?.toLongOrNull() ?: return null
		if (total <= 0L) return null
		return PartMeta(
			url = fields["url"].orEmpty(),
			total = total,
			segments = fields["segments"]?.toIntOrNull() ?: 1,
			etag = fields["etag"].orEmpty(),
			stamp = fields["stamp"]?.toLongOrNull() ?: 0L,
		).takeIf { it.url.isNotEmpty() }
	}

	/**
	 * 原子写：先写临时文件再 rename，避免进程被杀时留下半个文件。
	 *
	 * 用 `key=value` 纯文本而不是 JSON：这份元信息只有四五个字段，
	 * 引 Gson 只为了它会把 `PartMeta` 暴露给 R8 的字段裁剪风险（release 包重命名后
	 * 反序列化静默失败，表现为「续传永远从头开始」），不值当。
	 */
	fun writeMeta(meta: PartMeta) {
		ensureDir()
		val target = metaFile()
		val temp = File(dir, "meta.tmp")
		runCatching {
			temp.writeText(
				buildString {
					appendLine("v1")
					appendLine("url=${meta.url}")
					appendLine("total=${meta.total}")
					appendLine("segments=${meta.segments}")
					appendLine("etag=${meta.etag}")
					appendLine("stamp=${meta.stamp}")
				}
			)
			if (target.exists()) target.delete()
			temp.renameTo(target)
		}
	}

	/** 清空整个工作目录（成功收尾或彻底失败后调用）。 */
	fun clear() {
		runCatching { dir.deleteRecursively() }
	}

	/** 是否有可续传的半成品。 */
	fun hasPartial(): Boolean = dir.isDirectory && (dir.listFiles()?.any { it.name.endsWith(".bin") } == true)

	data class PartMeta(
		val url: String,
		val total: Long,
		val segments: Int,
		val etag: String = "",
		val stamp: Long = System.currentTimeMillis(),
	)

	companion object {
		/** 超过这个时间的半成品视为过期（来源已变、用户也不记得了），启动时清理。 */
		const val STALE_MS: Long = 3L * 24 * 60 * 60 * 1000

		/**
		 * 清掉过期的工作目录。只在 `Dispatchers.IO` 上调；失败静默——
		 * 缓存清理永远不该影响下载本身。
		 */
		fun sweepStale(root: File, now: Long = System.currentTimeMillis()) {
			val dirs = root.listFiles() ?: return
			for (dir in dirs) {
				if (!dir.isDirectory) continue
				val newest = dir.listFiles()?.maxOfOrNull { it.lastModified() } ?: dir.lastModified()
				if (now - newest > STALE_MS) runCatching { dir.deleteRecursively() }
			}
		}
	}
}