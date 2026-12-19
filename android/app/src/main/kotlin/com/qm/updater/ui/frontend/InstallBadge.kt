package com.qm.updater.ui.frontend

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.prefs.Prefs
import com.qm.updater.util.InstallAccessMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * 顶栏左上角（标题下方的 subtitle 位置）显示的安装通道标识文本：
 * Root / Shizuku / ADB，权限丢失时显示对应提醒。为空表示不显示。
 *
 * 双前端（Miuix SmallTopAppBar subtitle / Liquid Glass GlasmioPinnedPage subtitle）
 * 都原生支持这一位置，因此无需为两套悬浮顶栏各写一遍徽标布局。
 */
val LocalInstallBadgeText: ProvidableCompositionLocal<String?> = compositionLocalOf { null }

/**
 * 观察安装通道状态并隔离徽标状态的订阅范围。
 *
 * 状态变化时只重组这一层包裹与读取 [LocalInstallBadgeText] 的页面顶栏，
 * 不再让 MainScreen 整棵树（包括玻璃容器、底栏、手势层）跟着重组/布局。
 *
 * 在首次启用、安装模式 / Shizuku 开关变化、以及回到前台（ON_RESUME）时刷新，
 * 覆盖「用户去系统设置撤销安装权限 / 在 Shizuku 里取消授权后返回应用」的场景。
 */
@Composable
fun ProvideInstallAccessBadgeText(
	enabled: Boolean,
	installMode: Int,
	useShizuku: Boolean,
	content: @Composable () -> Unit
) {
	val context = LocalContext.current
	val prefs = koinInject<Prefs>()
	val kind by InstallAccessMonitor.state().collectAsStateWithLifecycle()
	val lifecycleOwner = LocalLifecycleOwner.current
	val scope = rememberCoroutineScope()

	LaunchedEffect(enabled, installMode, useShizuku) {
		if (enabled) {
			// 首帧后再探测：复用启动扫描里已缓存的 su 可用性结果，避免冷启动同时发起多次 root 探测
			delay(650)
			InstallAccessMonitor.refresh(prefs, context)
		} else {
			InstallAccessMonitor.clear()
		}
	}
	DisposableEffect(enabled, lifecycleOwner) {
		if (!enabled) return@DisposableEffect onDispose {}
		val observer = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) {
				scope.launch { InstallAccessMonitor.refresh(prefs, context) }
			}
		}
		lifecycleOwner.lifecycle.addObserver(observer)
		onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
	}

	val text = if (!enabled) {
		null
	} else {
		kind?.let { stringResource(InstallAccessMonitor.labelRes(it)) }
	}
	CompositionLocalProvider(LocalInstallBadgeText provides text) { content() }
}