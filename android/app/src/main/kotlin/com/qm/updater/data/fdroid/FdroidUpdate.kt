package com.qm.updater.data.fdroid

import androidx.core.net.toUri
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.Source

data class FdroidUpdate(
    val apk: FdroidPackage,
    val app: FdroidApp
)

fun FdroidUpdate.toAppUpdate(current: AppInstalled?, source: Source, url: String) = AppUpdate(
    app.localized["en-US"]?.name ?: app.name,
    app.packageName,
    apk.versionName,
    current?.version ?: "?",
    apk.versionCode,
    current?.versionCode ?: 0L,
    source,
    if(app.icon.isEmpty())
        "https://f-droid.org/assets/ic_repo_app_default.png".toUri()
    else
        "${url}icons-640/${app.icon}".toUri(),
    Link.Url("$url${apk.apkName}"),
    if (current != null) app.localized["en-US"]?.whatsNew.orEmpty() else app.localized["en-US"]?.summary.orEmpty(),
    // 索引里的 APK 摘要（index-v1 的 hash 字段，默认算法为 sha256）；下载完成后由 Downloader 校验
    apk.hash.takeIf { apk.hashType.isBlank() || apk.hashType.equals("sha256", ignoreCase = true) }.orEmpty()
)
