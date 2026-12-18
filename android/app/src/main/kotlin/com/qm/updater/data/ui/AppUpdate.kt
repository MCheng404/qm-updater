package com.qm.updater.data.ui

import android.net.Uri
import androidx.compose.runtime.Immutable

/**
 * 一条可安装更新。
 *
 * @Immutable：所有字段都是 val（更新通过 copy 生成新实例，列表从不原地修改），
 * Compose 编译器因此把 List<AppUpdate> 推断为稳定类型，列表项可跳过值未变的重组。
 */
@Immutable
data class AppUpdate(
	val name: String,
	val packageName: String,
	val version: String,
	val oldVersion: String,
	val versionCode: Long,
	val oldVersionCode: Long,
	val source: Source,
	val iconUri: Uri = Uri.EMPTY,
	val link: Link = Link.Empty,
	val whatsNew: String = "",
	/**
	 * 远端声明的 APK 文件 SHA-256（十六进制小写）。
	 *
	 * 同步自 AppMarket 的更新逻辑：应用宝 / F-Droid 的更新详情都带文件摘要，
	 * 下载完成后由 [com.qm.updater.util.Downloader] 校验，不一致直接判失败，
	 * 避免 CDN 返回错误页面或镜像被替换的文件被静默安装。空串表示来源未提供摘要。
	 */
	val sha256: String = "",
	/**
	 * 官网官方源站点首页地址（仅 [OfficialSource] 条目非空），用于展示来源、下载后回填元数据缓存。
	 */
	val officialUrl: String = "",
	/**
	 * 官网条目的 APK 元数据（真实包名 / 版本名 / versionCode / 签名）需等下载完成后解析。
	 * 此时 [version] 可能为空（UI 显示「待下载识别」），[packageName] 可能是 `official.` 开头的占位包名。
	 */
	val metadataPending: Boolean = false,
	/**
	 * 额外搜索关键词（空格分隔，如官网源的站点别名 / 域名）；仅在搜索相关度排序时参与匹配。
	 */
	val searchKeywords: String = "",
	val isInstalling: Boolean = false,
	/** 下载已被用户暂停：卡片保留进度并显示「继续」按钮。 */
	val paused: Boolean = false,
	/** 当前处于下载阶段（可以暂停/继续）；进入安装阶段后为 false，只允许取消。 */
	val downloading: Boolean = false,
	val total: Long = 0L,
	val progress: Long = 0L,
	/**
	 * 列表与下载状态使用的稳定标识。
	 *
	 * 同一来源的多个「占位包名」结果（例如内置扩展抓取的文章列表）包名、版本号、版本名都相同，
	 * 仅按 `source + packageName + versionCode + version` 计算会得到完全相同的 id，导致
	 * Compose LazyColumn key 重复直接崩溃，也会让进度/暂停状态串到别的条目上。
	 * 因此把条目专属的 [officialUrl] 与 [name] 一并纳入计算。
	 */
	val id: Int = computeUpdateId(source.name, packageName, versionCode, version, officialUrl, name)
)

/** 计算 [AppUpdate.id]；独立成纯函数便于在 JVM 单测中覆盖占位包名条目的唯一性。 */
internal fun computeUpdateId(
	sourceName: String,
	packageName: String,
	versionCode: Long,
	version: String,
	officialUrl: String,
	name: String
): Int = "$sourceName.$packageName.$versionCode.$version.$officialUrl.$name".hashCode()

fun List<AppUpdate>.indexOf(id: Int) = indexOfFirst { it.id == id }

fun MutableList<AppUpdate>.setIsInstalling(id: Int, b: Boolean): List<AppUpdate> {
	val index = this.indexOf(id)
	if (index != -1) {
		this[index] = if (b) {
			this[index].copy(isInstalling = true)
		} else {
			// 结束（成功/失败/取消）时把暂停与下载阶段标记一起复位
			this[index].copy(isInstalling = false, paused = false, downloading = false)
		}
	}
	return this
}

/** 更新安装态细分标记；传 null 表示该项保持不变。 */
fun MutableList<AppUpdate>.setInstallFlags(
	id: Int,
	paused: Boolean? = null,
	downloading: Boolean? = null
): List<AppUpdate> {
	val index = this.indexOf(id)
	if (index != -1) {
		val item = this[index]
		this[index] = item.copy(
			paused = paused ?: item.paused,
			downloading = downloading ?: item.downloading
		)
	}
	return this
}

fun MutableList<AppUpdate>.removeId(id: Int): List<AppUpdate> {
	val index = this.indexOf(id)
	if (index != -1) this.removeAt(index)
	return this
}

fun MutableList<AppUpdate>.setProgress(progress: AppInstallProgress): MutableList<AppUpdate> {
	val index = this.indexOf(progress.id)
	if (index != -1) {
		progress.progress?.let { this[index] = this[index].copy(progress = it) }
		progress.total?.let { this[index] = this[index].copy(total = it) }
	}
	return this
}
