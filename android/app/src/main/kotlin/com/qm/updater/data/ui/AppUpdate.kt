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
	val total: Long = 0L,
	val progress: Long = 0L,
	val id: Int = "${source.name}.$packageName.$versionCode.$version".hashCode()
)

fun List<AppUpdate>.indexOf(id: Int) = indexOfFirst { it.id == id }

fun MutableList<AppUpdate>.setIsInstalling(id: Int, b: Boolean): List<AppUpdate> {
	val index = this.indexOf(id)
	if (index != -1) {
		this[index] = this[index].copy(isInstalling = b)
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
