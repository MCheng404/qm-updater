package com.qm.updater.data.extension

/** 声明式扩展源（schema 1）的端点配置。 */
data class ExtensionEndpoint(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
    /** 返回 JSON 中列表所在的路径；为空时根数组、根对象都按条目解析。 */
    val items: String = ""
)

/** 返回条目 JSON 字段路径映射；空串表示不读取该字段。 */
data class ExtensionFieldMapping(
    val name: String = "",
    val packageName: String = "",
    val version: String = "",
    val versionCode: String = "",
    val downloadUrl: String = "",
    val sha256: String = "",
    val size: String = "",
    val whatsNew: String = "",
    val icon: String = "",
    val referer: String = ""
)

/** 扩展源清单。纯声明式数据，不包含任何可执行代码。 */
data class SourceExtensionManifest(
    val schema: Int = 1,
    val id: String,
    val name: String,
    val description: String = "",
    val version: String = "1.0.0",
    val author: String = "",
    val homepage: String = "",
    val referer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val catalog: ExtensionEndpoint? = null,
    val search: ExtensionEndpoint? = null,
    val lookup: ExtensionEndpoint? = null,
    val fields: ExtensionFieldMapping = ExtensionFieldMapping()
)

/** 已安装的扩展源；[sourceUrl] 非空表示从远程清单拉取，可刷新；[builtin] 为应用内置示例，可启停但不可删除。 */
data class InstalledSourceExtension(
    val manifest: SourceExtensionManifest,
    val enabled: Boolean = true,
    val sourceUrl: String = "",
    val installedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val builtin: Boolean = false
) {
    val id: String get() = manifest.id
}