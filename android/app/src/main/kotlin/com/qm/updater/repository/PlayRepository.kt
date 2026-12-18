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
import com.qm.updater.prefs.Prefs
import com.qm.updater.search.SearchIntent
import com.qm.updater.search.SearchQuery
import com.qm.updater.util.play.PlayBlockReason
import com.qm.updater.util.play.PlayHttpClient
import com.qm.updater.util.play.PlayPolicy
import com.qm.updater.util.play.PlayRegions
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.session.DefaultPlaySessions
import com.aurora.gplayapi.web.WebPlayClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * Google Play 来源适配（gplayapi 4.x）。
 *
 * 详情、更新检查与投递解析走匿名会话的 [PlayClient]；搜索同样无需账号（WebPlayClient +
 * 匿名详情补全）。全程不接入账号登录、不持久化任何 Google 凭据，从根源避免个人账号因
 * 跨地区拉取应用触发风控。
 *
 * 下载前会根据当前商店地区校验 [App.restriction] / [App.inPlayStore]：
 *  - 未在当前地区开放（UNAVAILABLE_COUNTRY / UNAVAILABLE_COUNTRY_OR_CARRIER）直接阻止；
 *  - 已下架 / 封禁 / 未上架同样阻止；
 *  - 所有 Play 请求做轻量节流，减少短时间突发请求。
 */
class PlayRepository(
    private val playHttpClient: PlayHttpClient,
    private val prefs: Prefs
) {
    private val engine = playHttpClient.engine

    private val sessions = DefaultPlaySessions(
        engine = engine,
        device = { DeviceRegistry.default },
        locale = { currentLocale() }
    )
    private val playClient = PlayClient(
        engine = engine,
        sessions = sessions
    )
    private val webClient = WebPlayClient(
        engine = engine,
        locale = { currentLocale() }
    )

    @Volatile
    private var sessionRegion: String? = null

    /** Play 请求节流：避免连续查询/投递触发服务端限流或风控。 */
    private val requestGate = Mutex()
    private var lastRequestAtMs = 0L

    private fun currentLocale(): Locale =
        PlayRegions.localeFor(Locale.getDefault(), prefs.playRegion.get())

    /** 地区设置变化后重建匿名会话，让会话 locale 与界面选择保持一致。 */
    @Synchronized
    private fun syncSessionRegion() {
        val region = PlayRegions.normalize(prefs.playRegion.get())
        if (region != sessionRegion) {
            sessionRegion = region
            runCatching { sessions.invalidateAnonymous() }
                .onFailure { Log.w("PlayRepository", "Failed to reset anonymous Play session.", it) }
        }
    }

    private suspend fun <T> paced(block: suspend () -> T): T = requestGate.withLock {
        val now = System.nanoTime() / 1_000_000L
        val wait = MIN_REQUEST_INTERVAL_MS - (now - lastRequestAtMs)
        if (wait > 0) delay(wait)
        try {
            block()
        } finally {
            lastRequestAtMs = System.nanoTime() / 1_000_000L
        }
    }

    private suspend fun detailsOne(packageName: String): App = paced {
        syncSessionRegion()
        playClient.apps.details(packageName)
    }

    /** 详情批量查询分片执行；某个分片失败不影响其余分片。 */
    private suspend fun detailsBulk(packageNames: List<String>): List<App> {
        if (packageNames.isEmpty()) return emptyList()
        val result = mutableListOf<App>()
        packageNames.chunked(BULK_DETAILS_BATCH).forEach { chunk ->
            runCatching {
                paced {
                    syncSessionRegion()
                    playClient.apps.details(chunk)
                }
            }.onSuccess { result += it }
                .onFailure { Log.e("PlayRepository", "Error loading Play details chunk.", it) }
        }
        return result
    }

    private fun currentRegionLabel(): String =
        PlayRegions.countryLabel(currentLocale())

    suspend fun search(text: String) = flow {
        val query = SearchQuery.parse(text)
        if (query.isBlank) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val updates = if (query.intent == SearchIntent.PACKAGE) {
            val app = runCatching { detailsOne(query.compact) }.getOrNull()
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
        return detailsBulk(packageNames.take(15))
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
        val details = detailsBulk(apps.getPackageNames())
        val skipped = details.filter { PlayPolicy.blockReason(it.restriction, it.inPlayStore) != null }
        if (skipped.isNotEmpty()) {
            Log.i(
                "PlayRepository",
                "Skipped ${skipped.size} Play update(s) unavailable in region ${currentRegionLabel()}: " +
                    skipped.joinToString { "${it.packageName}(${it.restriction})" }
            )
        }
        val updates = details
            .filter { PlayPolicy.blockReason(it.restriction, it.inPlayStore) == null }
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

    /** 地区受限时用公开网页接口列出该应用实际开放的国家/地区，帮助用户切换 Play 地区。 */
    private suspend fun availableCountriesHint(packageName: String): String {
        val countries = runCatching { webClient.apps.availableCountries(packageName) }
            .onFailure { Log.w("PlayRepository", "Failed to load available countries for $packageName.", it) }
            .getOrNull()
            .orEmpty()
        if (countries.isEmpty()) return ""
        val names = countries.take(12).joinToString("、") { it.name.ifBlank { it.code } }
        val suffix = if (countries.size > 12) " 等 ${countries.size} 个地区" else ""
        return "可用地区：$names$suffix"
    }

    private suspend fun getInstallFiles(app: App): List<PlayFile> {
        val region = currentRegionLabel()
        // 安装前重新拉取详情：既让地区可用性校验使用最新的 Play 地区设置，
        // 也避免使用搜索时缓存下来的旧 restriction / versionCode。
        val latest = runCatching { detailsOne(app.packageName) }
            .onFailure { Log.w("PlayRepository", "Falling back to cached details for ${app.packageName}.", it) }
            .getOrDefault(app)
        PlayPolicy.blockReason(latest.restriction, latest.inPlayStore)?.let { reason ->
            val hint = if (reason == PlayBlockReason.REGION) {
                availableCountriesHint(latest.packageName)
            } else {
                ""
            }
            throw IllegalStateException(
                PlayPolicy.blockMessage(latest.displayName, latest.packageName, reason, region, hint)
            )
        }
        val resolved = try {
            paced {
                syncSessionRegion()
                playClient.delivery.resolve(
                    packageName = latest.packageName,
                    versionCode = latest.versionCode,
                    offerType = latest.offerType.takeIf { it != 0 } ?: 1
                )
            }
        } catch (error: PlayException) {
            throw IllegalStateException(PlayPolicy.deliveryErrorMessage(error), error)
        }
        val files = resolved
            .filter { it.type == AppFile.Type.BASE || it.type == AppFile.Type.SPLIT }
            .filter { it.url.isNotBlank() }
            .map { PlayFile(url = it.url, name = it.name, size = it.size) }
        if (files.isEmpty()) {
            throw IllegalStateException("Google Play 没有返回可用的安装文件。")
        }
        return files
    }

    private companion object {
        /** gplayapi 批量详情单次最多 30 个包名，再大容易超时或被限流。 */
        const val BULK_DETAILS_BATCH = 30
        const val MIN_REQUEST_INTERVAL_MS = 250L
    }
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