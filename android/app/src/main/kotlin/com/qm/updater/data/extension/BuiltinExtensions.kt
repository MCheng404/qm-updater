package com.qm.updater.data.extension

/**
 * 应用内置的扩展源示例。
 *
 * 它们默认关闭，列表与启用状态由 [com.qm.updater.repository.SourceExtensionStore] 维护，
 * 用户可以像普通扩展一样删除并随时从扩展设置恢复；
 * 抓取逻辑由 [com.qm.updater.repository.BuiltinExtensionRunner] 原生实现（HTML 解析 +
 * 下载时交给国内网盘直链解析器），同时演示扩展源可以覆盖分类页、搜索页和文章链接三种输入。
 */
object BuiltinExtensions {

	const val GNDOWN_ID = "builtin.gndown"
	const val OSSSR_ID = "builtin.osssr"

	val all: List<InstalledSourceExtension> = listOf(
		InstalledSourceExtension(
			manifest = SourceExtensionManifest(
				id = GNDOWN_ID,
				name = "GnDown 安卓应用",
				description = "内置示例源（默认关闭）：抓取 GnDown「安卓应用」分类与站内搜索，下载时自动解析文章里的夸克 / 城通 / 百度 / 蓝奏 / 123 网盘链接。",
				version = "1.0.0",
				author = "QM Updater",
				homepage = "https://www.gndown.com/",
				referer = "https://www.gndown.com/",
				catalog = ExtensionEndpoint(url = "https://www.gndown.com/category/anzhuoruanjian/anzhuoyingyong"),
				search = ExtensionEndpoint(url = "https://www.gndown.com/?s={query}"),
				fields = dummyFields()
			),
			enabled = false,
			builtin = true
		),
		InstalledSourceExtension(
			manifest = SourceExtensionManifest(
				id = OSSSR_ID,
				name = "OSSSR Android",
				description = "内置示例源（默认关闭）：抓取 OSSSR「Android」分类与站内搜索，下载时自动解析文章里的夸克 / 蓝奏 / 123 / 城通网盘链接。",
				version = "1.0.0",
				author = "QM Updater",
				homepage = "https://www.osssr.com/",
				referer = "https://www.osssr.com/",
				catalog = ExtensionEndpoint(url = "https://www.osssr.com/category/android"),
				search = ExtensionEndpoint(url = "https://www.osssr.com/?s={query}"),
				fields = dummyFields()
			),
			enabled = false,
			builtin = true
		)
	)

	private fun dummyFields() = ExtensionFieldMapping(
		name = "name",
		packageName = "packageName",
		version = "version",
		downloadUrl = "downloadUrl"
	)
}