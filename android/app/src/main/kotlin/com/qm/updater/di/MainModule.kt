package com.qm.updater.di

import androidx.work.WorkManager
import com.qm.updater.BuildConfig
import com.qm.updater.domain.AppIdentity
import com.qm.updater.data.ui.FdroidSource
import com.qm.updater.data.ui.IzzySource
import com.qm.updater.prefs.IgnoredAppsStore
import com.qm.updater.prefs.Prefs
import com.qm.updater.prefs.SharedPreferencesStorage
import com.qm.updater.repository.ApkMirrorRepository
import com.qm.updater.repository.ApkPureRepository
import com.qm.updater.repository.AppchinaRepository
import com.qm.updater.repository.AppsRepository
import com.qm.updater.repository.AptoideRepository
import com.qm.updater.repository.Box7723Repository
import com.qm.updater.repository.CoolapkRepository
import com.qm.updater.repository.FdroidRepository
import com.qm.updater.repository.LsposedRepository
import com.qm.updater.repository.OfficialSiteRepository
import com.qm.updater.repository.GitHubRepository
import com.qm.updater.repository.GitHubReleaseFallback
import com.qm.updater.repository.GitLabRepository
import com.qm.updater.repository.PlayRepository
import com.qm.updater.repository.ReferenceDescriptionRepository
import com.qm.updater.repository.SearchRepository
import com.qm.updater.repository.SourceExtensionRepository
import com.qm.updater.repository.SourceExtensionStore
import com.qm.updater.repository.TencentRepository
import com.qm.updater.repository.VivoRepository
import com.qm.updater.repository.XiaomiRepository
import com.qm.updater.repository.UpdatesRepository
import com.qm.updater.service.ApkMirrorService
import com.qm.updater.service.ApkPureService
import com.qm.updater.service.AptoideService
import com.qm.updater.service.FdroidService
import com.qm.updater.service.GitHubService
import com.qm.updater.service.TencentService
import com.qm.updater.service.VivoService
import com.qm.updater.service.XiaomiService
import com.qm.updater.util.net.XiaomiWebDetail
import com.qm.updater.service.GitLabService
import com.qm.updater.util.ApkCache
import com.qm.updater.util.ApkStorageLocation
import com.qm.updater.util.Badger
import com.qm.updater.util.Clipboard
import com.qm.updater.util.Downloader
import com.qm.updater.util.InstallLog
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.mcp.McpBridge
import com.qm.updater.util.mcp.McpBridgeImpl
import com.qm.updater.util.mcp.McpServer
import com.qm.updater.util.SnackBar
import com.qm.updater.util.Stringer
import com.qm.updater.util.Themer
import com.qm.updater.util.UpdatesNotification
import com.qm.updater.util.addUserAgentInterceptor
import com.qm.updater.util.net.MirrorInterceptor
import com.qm.updater.util.net.ProxyConfig
import com.qm.updater.util.net.MirrorResolver
import com.qm.updater.util.net.NetworkDiagnostics
import com.qm.updater.util.net.SecureDns
import com.qm.updater.util.play.PlayHttpClient
import com.qm.updater.viewmodel.AboutViewModel
import com.qm.updater.viewmodel.AppsViewModel
import com.qm.updater.viewmodel.MainViewModel
import com.qm.updater.viewmodel.SearchViewModel
import com.qm.updater.viewmodel.SettingsViewModel
import com.qm.updater.viewmodel.UpdatesViewModel
import com.google.gson.GsonBuilder
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit


val mainModule = module {

	single { GsonBuilder().create() }

	// 1 GB 缓存对这类应用过大，且会造成存储告警；降到 128 MB
	single { Cache(androidContext().cacheDir, 128L * 1024 * 1024) }

	single {
		HttpLoggingInterceptor().apply {
			// 上游固定用 BODY 级别：会把每个请求/响应体写进 logcat，
			// 既有隐私问题（APK 二进制流）也显著拖慢扫描。仅 debug 打 BASIC。
			level = if (BuildConfig.DEBUG) {
				HttpLoggingInterceptor.Level.BASIC
			} else {
				HttpLoggingInterceptor.Level.NONE
			}
		}
	}

	// 安全干净 DNS：所有业务 OkHttp 客户端共享同一份解析缓存与开关状态
	single { SecureDns(get()) }

	// 镜像解析器：把官方地址改写为当前配置的国内线路
	single { MirrorResolver(get()) }

	/**
	 * 应用主 HTTP 客户端。
	 * 注意 MirrorInterceptor 的位置——它把所有官方域名透明改写为镜像/加速地址，
	 * 因此 Retrofit 接口、Downloader、Coil 三条链路自动统一生效。
	 */
	single {
		OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newNetworkDispatcher())
			.dns(get<SecureDns>())
			.cache(get())
			.addInterceptor(MirrorInterceptor(get()))
			.addUserAgentInterceptor(AppIdentity.userAgent(BuildConfig.VERSION_NAME))
			.connectTimeout(20, TimeUnit.SECONDS)
			.readTimeout(60, TimeUnit.SECONDS)
			// 代理在 OkHttp 层设置：Retrofit / Downloader / Coil 三条链路自动全部生效
			.apply { ProxyConfig.from(get()).let { if (it != null) proxy(it) } }
			.build()
	}

	/** 裸客户端：网络诊断专用，绝不能被镜像截器改写，否则测的不是真实线路。 */
	single(named("plain")) {
		OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newLightDispatcher())
			.dns(get<SecureDns>())
			.addUserAgentInterceptor(AppIdentity.userAgent(BuildConfig.VERSION_NAME))
			.connectTimeout(8, TimeUnit.SECONDS)
			// 诊断也要走代理：否则测出来的是「直连时哪条线路快」，与用户实际使用不符
			.apply { ProxyConfig.from(get()).let { if (it != null) proxy(it) } }
			.build()
	}

	single { NetworkDiagnostics(get(named("plain"))) }

	single {
		Retrofit.Builder()
			.client(get())
			.baseUrl("https://www.apkmirror.com")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(ApkMirrorService::class.java)
	}

	single {
		val prefs = get<Prefs>()
		// 顺序很重要：先附加 Token（仅 api.github.com），再交给镜像拦截器；
		// 镜像拦截器改写线路时会主动移除 Authorization，避免令牌泄露给第三方加速节点。
		val client = OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newNetworkDispatcher())
			.dns(get<SecureDns>())
			.cache(get())
			.addInterceptor(
				com.qm.updater.service.GitHubAuthInterceptor {
					prefs.githubToken.get()
				}
			)
			.addInterceptor(MirrorInterceptor(prefs))
			.addUserAgentInterceptor(AppIdentity.userAgent(BuildConfig.VERSION_NAME))
			.connectTimeout(20, TimeUnit.SECONDS)
			.readTimeout(60, TimeUnit.SECONDS)
			.callTimeout(30, TimeUnit.SECONDS)
			.apply { ProxyConfig.from(prefs).let { if (it != null) proxy(it) } }
			.build()
		Retrofit.Builder()
			.client(client)
			.baseUrl("https://api.github.com")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(GitHubService::class.java)
	}

	// 配额查询专用轻量客户端：不走镜像、不带缓存、短超时，保存密钥后快速返回结果或失败。
	single {
		val prefs = get<Prefs>()
		val client = OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newNetworkDispatcher())
			.dns(get<SecureDns>())
			.addInterceptor(
				com.qm.updater.service.GitHubAuthInterceptor {
					prefs.githubToken.get()
				}
			)
			.addUserAgentInterceptor(AppIdentity.userAgent(BuildConfig.VERSION_NAME))
			.connectTimeout(5, TimeUnit.SECONDS)
			.readTimeout(8, TimeUnit.SECONDS)
			.callTimeout(12, TimeUnit.SECONDS)
			.retryOnConnectionFailure(true)
			.apply { ProxyConfig.from(prefs).let { if (it != null) proxy(it) } }
			.build()
		Retrofit.Builder()
			.client(client)
			.baseUrl("https://api.github.com")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(com.qm.updater.service.GitHubRateLimitService::class.java)
	}

	single {
		Retrofit.Builder()
			.client(get())
			.baseUrl("https://upage.html5.qq.com")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(TencentService::class.java)
	}

	single { TencentRepository(get(), get()) }

	// 小米应用商店：baseUrl 固定为 updateinfo 主机，注意该端点只接受 POST
	//
	// **必须用独立客户端**，不能用共享的那个：共享客户端挂着
	// 小米应用商店须使用独立客户端：默认客户端会统一写入 QMUpdater User-Agent，
	// 而小米服务端靠 UA 里的 `Build/<Build.ID>` 判定设备身份；UA 一旦被覆盖，
	// miuiApp（MIUI 系统应用）通道就不返回数据，表现为时钟/录音机这类自带应用查不到更新。
	single {
		val client = OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newLightDispatcher())
			.dns(get<SecureDns>())
			.cache(get())
			.addInterceptor(MirrorInterceptor(get()))
			.addUserAgentInterceptor(XiaomiRepository.xiaomiUserAgent())
			.build()

		Retrofit.Builder()
			.client(client)
			.baseUrl("https://updateinfo.market.xiaomi.com")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(XiaomiService::class.java)
	}

	single { XiaomiRepository(androidContext(), get(), get(), get()) }

	// 小米商店网页版详情页解析（客户端下载端点被 downloadCtl 管控，网页版是另一条通路）
	single { XiaomiWebDetail(get()) }

	// vivo 应用商店：端点只接受 POST + form-urlencoded，User-Agent 由请求头单独指定
	single {
		Retrofit.Builder()
			.client(get())
			.baseUrl("https://update.appstore.vivo.com.cn/")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(VivoService::class.java)
	}

	single { VivoRepository(androidContext(), get(), get(), get()) }

	single {
		Retrofit.Builder()
			.client(get())
			.baseUrl("https://gitlab.com")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(GitLabService::class.java)
	}

	// baseUrl 保持不变：实际仓库地址由 MirrorInterceptor 按用户选择改写
	single {
		Retrofit.Builder()
			.client(get())
			.baseUrl(MirrorResolver.OFFICIAL_FDROID)
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(FdroidService::class.java)
	}

	single {
		val client = OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newLightDispatcher())
			.dns(get<SecureDns>())
			.cache(get())
			.addInterceptor(MirrorInterceptor(get()))
			.addUserAgentInterceptor(AptoideRepository.UserAgent)
			.build()

		Retrofit.Builder()
			.client(client)
			.baseUrl("https://ws75.aptoide.com/api/7/")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(AptoideService::class.java)
	}

	single {
		Retrofit.Builder()
			.client(get())
			.baseUrl("https://tapi.pureapk.com/")
			.addConverterFactory(GsonConverterFactory.create(get()))
			.build()
			.create(ApkPureService::class.java)
	}

	single {
		val client = OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newLightDispatcher())
			.dns(get<SecureDns>())
			.followRedirects(true)
			.cache(get())
			.addInterceptor(MirrorInterceptor(get()))
			.build()
		val auroraClient = OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newLightDispatcher())
			.dns(get<SecureDns>())
			.followRedirects(true)
			.cache(get())
			.addUserAgentInterceptor(
				"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
			)
			.build()
		val apkPureClient = OkHttpClient.Builder()
			.dispatcher(com.qm.updater.util.sched.QmScheduler.newLightDispatcher())
			.dns(get<SecureDns>())
			.followRedirects(true)
			.cache(get())
			.addUserAgentInterceptor("APKPure/3.19.39 (Aegon)")
			.build()
		val dir = File(androidContext().cacheDir, "downloads").apply { mkdirs() }
		Downloader(client, apkPureClient, auroraClient, dir, get(), get(), androidContext())
	}

	// 安装包缓存：目录由“保存位置”设置决定（默认应用私有 filesDir/apk-cache，避免 cacheDir 被系统清理）
	single {
		val location = ApkStorageLocation(androidContext(), get())
		val prefs = get<Prefs>()
		ApkCache({ location.currentDir() }) { prefs.apkCacheLimitMb.get().toLong() }
	}

	single { ApkMirrorRepository(get(), get(), androidContext().packageManager) }

	single { AppsRepository(androidContext(), get()) }

	single { GitHubReleaseFallback(get()) }

	single { GitHubRepository(get(), get(), get()) }

	single { GitLabRepository(get(), get()) }

	single { ApkPureRepository(get(), get(), get()) }

	single { AptoideRepository(androidContext(), get(), get()) }

	single { PlayRepository(get(), get()) }

	// F-Droid 索引（约 14 MB）落到磁盘缓存，避免每次刷新都重新下载
	single(named("fdroidIndexDir")) { File(androidContext().cacheDir, "fdroid").apply { mkdirs() } }

	single(named("main")) {
		FdroidRepository(get(), MirrorResolver.OFFICIAL_FDROID, FdroidSource, get(), get(named("fdroidIndexDir")))
	}

	single(named("izzy")) {
		FdroidRepository(get(), MirrorResolver.OFFICIAL_IZZY, IzzySource, get(), get(named("fdroidIndexDir")))
	}

	// AppMarket 同步来源（酷安 / 应用汇 / 7723 / LSPosed）使用的 Ktor 客户端
	single(named("marketJson")) {
		kotlinx.serialization.json.Json {
			ignoreUnknownKeys = true
			isLenient = true
			explicitNulls = false
		}
	}
	single(named("marketClient")) {
		io.ktor.client.HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
			// 移动网络经 CDN/EdgeOne 时 HTTP/2 复用连接偶发返回空响应体或重置连接，
			// 这几个第三方协议接口改用 HTTP/1.1 与浏览器/curl 行为保持一致。
			engine {
				config {
					protocols(listOf(okhttp3.Protocol.HTTP_1_1))
				}
			}
			install(io.ktor.client.plugins.HttpTimeout) {
				requestTimeoutMillis = 15_000
				connectTimeoutMillis = 8_000
				socketTimeoutMillis = 15_000
			}
		}
	}
	single { com.app.market.data.remote.coolapk.CoolapkApi(get(named("marketClient")), get(named("marketJson"))) }
	single { com.app.market.data.remote.appchina.AppchinaApi(get(named("marketClient"))) }
	single { com.app.market.data.remote.box7723.Box7723Api(get(named("marketClient"))) }
	single { com.app.market.data.remote.lsposed.LsposedApi(get(named("marketClient"))) }
	single { CoolapkRepository(get(), get()) }
	single { AppchinaRepository(get(), get()) }
	single { Box7723Repository(get(), get()) }
	single { LsposedRepository(get(), get()) }

	single { OfficialSiteRepository(get(), get(), get()) }

	single { SourceExtensionStore(get(), get()) }

	single { com.qm.updater.util.RequestDeviceInfo(androidContext()) }

	single { SourceExtensionRepository(get(), get(), get(), get()) }

	single {
		UpdatesRepository(
			appsRepository = get(),
			apkMirrorRepository = get(),
			gitHubRepository = get(),
			fdroidRepository = get(named("main")),
			izzyRepository = get(named("izzy")),
			aptoideRepository = get(),
			apkPureRepository = get(),
			gitLabRepository = get(),
			playRepository = get(),
			tencentRepository = get(),
			xiaomiRepository = get(),
			vivoRepository = get(),
			coolapkRepository = get(),
			appchinaRepository = get(),
			box7723Repository = get(),
			lsposedRepository = get(),
			officialSiteRepository = get(),
			prefs = get(),
			extensionRepository = get()
		)
	}

	single { SearchRepository(
		apkMirrorRepository = get(),
		fdroidRepository = get(named("main")),
		izzyRepository = get(named("izzy")),
		aptoideRepository = get(),
		gitHubRepository = get(),
		apkPureRepository = get(),
		gitLabRepository = get(),
		playRepository = get(),
		tencentRepository = get(),
		vivoRepository = get(),
		xiaomiRepository = get(),
		coolapkRepository = get(),
		appchinaRepository = get(),
		box7723Repository = get(),
		lsposedRepository = get(),
		officialSiteRepository = get(),
		prefs = get(),
		extensionRepository = get(),
		appsRepository = get()
	) }

	single { Prefs(SharedPreferencesStorage.create(androidContext()), get()) }

	single { ReferenceDescriptionRepository(get(), get(), get(), get()) }

	single { UpdatesNotification(androidContext()) }

	single { Clipboard(androidContext()) }

	single { SessionInstaller(androidContext(), get(), get()) }

	single { SnackBar() }

	single { Badger() }

	single { Themer(get()) }

	single { Stringer(androidContext()) }

	single { InstallLog() }

	// 「已忽略的应用」唯一数据源：应用页、更新页、设置摘要与忽略页共用同一份可观察状态。
	single { IgnoredAppsStore(get()) }

	// ---------- 内嵌 MCP 服务 ----------
	// 对外只暴露 McpBridge 接口：服务端（协议层）不直接依赖仓库与安装器，
	// 这样协议代码可以喂假实现单独测试。
	single<McpBridge> { McpBridgeImpl(androidContext(), get(), get(), get(), get()) }

	single { McpServer(androidContext(), get(), get(), get()) }

	single { PlayHttpClient(get(), get()) }

	viewModel { MainViewModel(get(), get(), get()) }

	viewModel { AboutViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }

	viewModel { AppsViewModel(get(), get(), get(), get()) }

	viewModel { UpdatesViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }

	viewModel { SearchViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get()) }

	viewModel { SettingsViewModel(get(), get(), get(), androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }

}
