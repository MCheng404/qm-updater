package com.qm.updater.util

import android.content.Context
import android.os.Build
import com.qm.updater.R
import com.qm.updater.adb.AdbManager
import com.qm.updater.application.App
import com.qm.updater.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * 顶栏左上角显示的安装通道标识（只显示一个，按实际可用优先级取最高的一档）。
 *
 * 正常状态：ROOT / SHIZUKU / ADB；异常状态（权限掉了 / 通道断了 / 没有系统安装权限）：
 * 同一位置显示对应的提醒，避免用户点安装时才知道权限失效。
 */
enum class InstallAccessKind {
	ROOT,
	SHIZUKU,
	ADB,
	ROOT_UNAVAILABLE,
	SHIZUKU_UNAUTHORIZED,
	ADB_OFFLINE,
	PERMISSION_MISSING;

	/** 是否需要提示性的警告色。 */
	val isWarning: Boolean
		get() = this != ROOT && this != SHIZUKU && this != ADB
}

/**
 * 安装通道状态的进程内观察者：主界面在启动 / 回到前台 / 安装设置变化时刷新，
 * 所有 [UiPage] 通过 CompositionLocal 读取同一份状态，不必各自轮询。
 */
object InstallAccessMonitor {

	private val state = MutableStateFlow<InstallAccessKind?>(null)

	fun state(): StateFlow<InstallAccessKind?> = state.asStateFlow()

	fun clear() {
		state.value = null
	}

	suspend fun refresh(prefs: Prefs, context: Context = App.instance) {
		state.value = detect(prefs, context.applicationContext)
	}

	/**
	 * 探测当前生效的安装通道 / 权限状态；返回 null 表示「系统安装可用且没有静默通道」无需显示。
	 * 顺序对齐 [silentBackend]：root → Shizuku → 自研 ADB → 系统安装会话权限。
	 */
	suspend fun detect(prefs: Prefs, context: Context): InstallAccessKind? = withContext(Dispatchers.IO) {
		val mode = prefs.installMode.get()
		val sessionPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
			runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)

		if (mode == InstallMode.SESSION) {
			return@withContext if (sessionPermission) null else InstallAccessKind.PERMISSION_MISSING
		}

		val root = RootShell.isAvailable()
		val shizukuRunning = ShizukuShell.isRunning()
		val shizukuGranted = shizukuRunning && ShizukuShell.hasPermission()
		val adbPaired = AdbManager.isPaired(context)
		val adbEnabled = adbPaired && WirelessDebugging.isEnabled(context)
		// 强制 ADB 模式即使关闭了「启用 Shizuku」也会在无配对时回落到 Shizuku（见 silentBackend）
		val shizukuAllowed = prefs.useShizuku.get() || mode == InstallMode.ADB

		when (mode) {
			InstallMode.ROOT -> when {
				root -> InstallAccessKind.ROOT
				else -> InstallAccessKind.ROOT_UNAVAILABLE
			}

			InstallMode.ADB -> when {
				adbEnabled -> InstallAccessKind.ADB
				shizukuAllowed && shizukuGranted -> InstallAccessKind.SHIZUKU
				shizukuAllowed && shizukuRunning -> InstallAccessKind.SHIZUKU_UNAUTHORIZED
				adbPaired -> InstallAccessKind.ADB_OFFLINE
				!sessionPermission -> InstallAccessKind.PERMISSION_MISSING
				else -> InstallAccessKind.ADB_OFFLINE
			}

			else -> when {
				root -> InstallAccessKind.ROOT
				shizukuAllowed && shizukuGranted -> InstallAccessKind.SHIZUKU
				shizukuAllowed && shizukuRunning -> InstallAccessKind.SHIZUKU_UNAUTHORIZED
				adbEnabled -> InstallAccessKind.ADB
				adbPaired -> InstallAccessKind.ADB_OFFLINE
				!sessionPermission -> InstallAccessKind.PERMISSION_MISSING
				else -> null
			}
		}
	}

	/** 对应文案资源；warning 状态使用提醒文案。 */
	fun labelRes(kind: InstallAccessKind): Int = when (kind) {
		InstallAccessKind.ROOT -> R.string.install_badge_root
		InstallAccessKind.SHIZUKU -> R.string.install_badge_shizuku
		InstallAccessKind.ADB -> R.string.install_badge_adb
		InstallAccessKind.ROOT_UNAVAILABLE -> R.string.install_badge_root_unavailable
		InstallAccessKind.SHIZUKU_UNAUTHORIZED -> R.string.install_badge_shizuku_unauthorized
		InstallAccessKind.ADB_OFFLINE -> R.string.install_badge_adb_offline
		InstallAccessKind.PERMISSION_MISSING -> R.string.install_badge_permission_missing
	}
}