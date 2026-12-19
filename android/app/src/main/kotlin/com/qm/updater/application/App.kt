package com.qm.updater.application

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import android.util.Log
import com.qm.updater.BuildConfig
import com.qm.updater.di.mainModule
import com.qm.updater.prefs.Prefs
import com.qm.updater.util.AppLog
import com.qm.updater.util.mcp.McpServer
import com.qm.updater.util.Migrations
import com.topjohnwu.superuser.Shell
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.context.startKoin
import org.koin.core.logger.Level

class App : Application(), SingletonImageLoader.Factory, KoinComponent {

	companion object {
		lateinit var instance: App
			private set
	}

	override fun onCreate() {
		super.onCreate()
		instance = this

		// 初始化持久化业务日志（载入上次日志、开启轮转写入），供开发者设置导出排查。
		runCatching { AppLog.init(this) }
			.onFailure { Log.w("App", "日志系统初始化失败", it) }
		AppLog.log(
			"App",
			"应用启动 v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
				"Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}) · " +
				android.os.Build.SUPPORTED_ABIS.joinToString("/")
		)

		// 注入后台下载/安装前台服务所需的应用上下文（无界面的 MCP 安装也能拉起 FGS）。
		com.qm.updater.util.InstallForegroundController.attach(this)

		// 超时单位是秒。上游设为 10 秒，而 `pm install` 安装大 APK 很容易超过 10 秒，
		// 会被 libsu 直接掐断并返回失败。这里改为 0（不设超时），由上层协程控制等待时长。
		Shell.setDefaultBuilder(Shell.Builder.create().setTimeout(0))

		startKoin {
			androidLogger(Level.ERROR)
			androidContext(this@App)
			modules(mainModule)
		}

		// 一次性配置迁移：让新增的国内镜像默认值对老用户也生效
		runCatching { Migrations.run(get()) }
			.onFailure { Log.e("App", "配置迁移失败。", it) }

		// 装/卸/更新应用后让应用清单缓存失效。
		// 用广播而不是在每个安装调用点手写 invalidate()：安装路径有多条
		// （Root 静默 / 会话安装 / MCP 远程安装），漏掉任何一条都会读到过期清单。
		registerPackageWatcher()

		// 非首帧关键路径（CPU 拓扑预热、内嵌 MCP 服务）放到后台线程：
		// 冷启动时主线程要尽快完成 Koin 图创建与首屏组合，避免被 sysfs 读写 / 线程池初始化拖慢。
		Thread({
			runCatching { com.qm.updater.util.sched.QmScheduler.warmUp() }
				.onFailure { Log.w("App", "线程调度器预热失败", it) }
			// 内嵌 MCP 服务：仅在用户开启时启动。
			// 端口/绑定地址/令牌都由服务自己读偏好决定，这里不传参——
			// 否则会出现「设置页改了端口、服务还在用旧端口」的不一致。
			runCatching {
				if (get<Prefs>().mcpEnabled.get()) get<McpServer>().start()
			}.onFailure { Log.e("App", "MCP 服务启动失败。", it) }
		}, "qm-init-bg").apply { isDaemon = true }.start()
	}

	/**
	 * 监听应用的安装/卸载/更新，失效应用清单缓存。
	 *
	 * 用广播而不是在每个安装调用点手写 invalidate()：安装路径有多条
	 * （Root 静默安装 / 系统会话安装 / MCP 远程安装），漏掉任何一条都会读到过期清单。
	 */
	private fun registerPackageWatcher() {
		val filter = android.content.IntentFilter().apply {
			addAction(android.content.Intent.ACTION_PACKAGE_ADDED)
			addAction(android.content.Intent.ACTION_PACKAGE_REMOVED)
			addAction(android.content.Intent.ACTION_PACKAGE_REPLACED)
			addAction(android.content.Intent.ACTION_PACKAGE_CHANGED)
			addDataScheme("package")
		}
		runCatching {
			androidx.core.content.ContextCompat.registerReceiver(
				this,
				object : android.content.BroadcastReceiver() {
					override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
						runCatching {
							val pkg = intent?.data?.schemeSpecificPart
							if (!pkg.isNullOrBlank()) {
								com.qm.updater.ui.component.evictInstalledIconCache(this@App, pkg)
							}
						}.onFailure { Log.w("App", "图标缓存失效失败", it) }
						runCatching { get<com.qm.updater.repository.AppsRepository>().invalidate() }
							.onFailure { Log.w("App", "应用清单缓存失效失败", it) }
					}
				},
				filter,
				androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
			)
		}.onFailure { Log.w("App", "注册包变化监听失败（缓存仍会按 TTL 过期）", it) }
	}

	override fun newImageLoader(context: PlatformContext) = ImageLoader
		.Builder(this)
		.components { add(OkHttpNetworkFetcherFactory(callFactory = { get<OkHttpClient>() })) }
		//.logger(DebugLogger())
		.build()

}