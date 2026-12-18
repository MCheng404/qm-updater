package com.qm.updater.repository

import android.util.Log
import androidx.core.net.toUri
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Link
import com.qm.updater.data.ui.PlayFile
import com.qm.updater.data.ui.PlaySource
import com.qm.updater.data.ui.getPackageNames
import com.qm.updater.data.ui.getVersion
import com.qm.updater.data.ui.getVersionCode
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.util.play.PlayHttpClient
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.session.DefaultPlaySessions
import com.aurora.gplayapi.web.WebPlayClient
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import java.util.Locale

/**
 * Google Play 来源适配（gplayapi 4.x）。
 *
 * 详情、更新检查与投递解析走匿名会话的 [PlayClient]；搜索走无需账号的
 * [WebPlayClient]（play.google.com batchexecute），因此不再依赖 Aurora 的授权端点，
 * 也不需要持久化账号 Cookie。
 */
class PlayRepository(
    private val playHttpClient: PlayHttpClient
) {
    private val engine = playHttpClient.engine
    private val playClient = PlayClient(
        engine = engine,
        sessions = DefaultPlaySessions(
            engine = engine,
            device = { DeviceRegistry.default },
            locale = { Locale.getDefault() }
        )
    )
    private val webClient = WebPlayClient(
        engine = engine,
        locale = { Locale.getDefault() }
    )

    suspend fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val updates = if (query.intent == SearchIntent.PACKAGE) {
            val app = runCatching {
                playClient.apps.details(query.compact)
            }.getOrNull()
            if (app != null && app.packageName.isNotBlank()) {
                listOf(app.toAppUpdate(::getInstallFiles))
            } else {
                // 包名识别误判（例如 node.js / 非商店包名）时回退普通关键词搜索
                keywordSearch(query.raw)
            }
        } else {
            keywordSearch(query.raw)
        }
        emit(Result.success(updates))
    }.catch {
        emit(Result.failure(it))
        Log.e("PlayRepository", "Error searching for $text.", it)
    }

    private suspend fun keywordSearch(keyword: String): List<AppUpdate> {
        // 网页搜索只返回包名与展示字段，不含 versionCode；用匿名 Play 会话补全详情后
        // 才能按版本检查更新并解析安装文件。
        val packageNames = webClient.search.results(keyword)
            .clusters
            .flatMap { it.apps }
            .map { it.packageName }
            .filter { it.isNotBlank() }
            .distinct()
        if (packageNames.isEmpty()) return emptyList()
        val order = packageNames.withIndex().associate { (index, pkg) -> pkg to index }
        return playClient.apps.details(packageNames.take(15))
            .filter { it.packageName in order }
            .sortedBy { order[it.packageName] ?: Int.MAX_VALUE }
            .distinctBy { it.packageName }
            .take(10)
            .map { it.toAppUpdate(::getInstallFiles) }
    }

    suspend fun updates(apps: List<AppInstalled>) = flow {
        if (apps.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        val details = playClient.apps.details(apps.getPackageNames())
        val updates = details
            .filter { it.versionCode > apps.getVersionCode(it.packageName) }
            .map {
                it.toAppUpdate(
                    ::getInstallFiles,
                    apps.getVersion(it.packageName),
                    apps.getVersionCode(it.packageName)
                )
            }
        emit(updates)
    }.catch {
        emit(emptyList())
        Log.e("PlayRepository", "Error looking for updates.", it)
    }

    private suspend fun getInstallFiles(app: App): List<PlayFile> =
        playClient.delivery.resolve(
            packageName = app.packageName,
            versionCode = app.versionCode,
            offerType = app.offerType.takeIf { it != 0 } ?: 1
        )
            .filter { it.type == AppFile.Type.BASE || it.type == AppFile.Type.SPLIT }
            .filter { it.url.isNotBlank() }
            .map { PlayFile(url = it.url, name = it.name, size = it.size) }
}

fun App.toAppUpdate(
    getInstallFiles: suspend (App) -> List<PlayFile>,
    oldVersion: String = "",
    oldVersionCode: Long = 0L
) = AppUpdate(
    displayName,
    packageName,
    versionName,
    oldVersion,
    versionCode,
    oldVersionCode,
    PlaySource,
    iconArtwork.url.toUri(),
    Link.Play { getInstallFiles(this) },
    whatsNew = changes
)