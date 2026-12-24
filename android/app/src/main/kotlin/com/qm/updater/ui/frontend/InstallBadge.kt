package com.qm.updater.ui.frontend

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.prefs.Prefs
import com.qm.updater.util.InstallAccessKind
import com.qm.updater.util.InstallAccessMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** 顶栏状态标签的结构化数据（安装通道 + 当前状态文案），供 [InstallBadgeHeader] 绘制胶囊。 */
@Immutable
data class InstallAccessBadge(
	val kind: InstallAccessKind,
	val label: String
) {
	val isWarning: Boolean get() = kind.isWarning
}

/**
 * 顶栏状态标签：由 [ProvideInstallAccessBadgeText] 注入当前安装通道（Root / Shizuku / ADB）
 * 或权限失效提醒；[InstallBadgeHeader] 在顶栏下方绘制带状态点/警告色与动画的胶囊标签。
 */
val LocalInstallBadge = compositionLocalOf<InstallAccessBadge?> { null }

/** 点击顶栏状态标签时触发（跳转到安装设置）；为空时标签不可点击。 */
val LocalInstallBadgeClick = compositionLocalOf<(() -> Unit)?> { null }

/**
 * 观察安装通道状态并隔离徽标状态的订阅范围。
 *
 * 状态变化时只重组这一层包裹与读取 [LocalInstallBadge] 的页面顶栏区域，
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
	onClick: (() -> Unit)? = null,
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

	val currentKind = kind
	val label = if (!enabled || currentKind == null) {
		null
	} else {
		stringResource(InstallAccessMonitor.labelRes(currentKind))
	}
	val badge = if (!enabled || currentKind == null || label == null) {
		null
	} else {
		InstallAccessBadge(currentKind, label)
	}
	CompositionLocalProvider(
		LocalInstallBadge provides badge,
		LocalInstallBadgeClick provides onClick
	) { content() }
}

/**
 * 顶栏下方的安装状态标签区域。
 *
 * 固定放在页面顶栏 header 槽位最上方（双前端同一套布局），避免依赖各前端顶栏 subtitle
 * 只能传纯文本的限制；显示/隐藏带展开收起与淡入淡出动画，状态切换时颜色和文案平滑过渡。
 */
@Composable
fun InstallBadgeHeader(modifier: Modifier = Modifier) {
	val badge = LocalInstallBadge.current
	val onClick = LocalInstallBadgeClick.current
	// 退出动画期间 badge 已经变为 null，用 lastBadge 保留最后一帧内容
	var lastBadge by remember { mutableStateOf<InstallAccessBadge?>(null) }
	if (badge != null) lastBadge = badge

	AnimatedVisibility(
		visible = badge != null,
		enter = fadeIn(tween(200)) +
			expandVertically(tween(230), expandFrom = Alignment.Top) +
			slideInVertically(tween(240)) { -it / 2 },
		exit = fadeOut(tween(130)) +
			shrinkVertically(tween(180), shrinkTowards = Alignment.Top) +
			slideOutVertically(tween(180)) { -it / 2 }
	) {
		val shown = badge ?: lastBadge
		if (shown != null) {
			Row(
				modifier = modifier
					.fillMaxWidth()
					.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 3.dp),
				horizontalArrangement = Arrangement.Center,
				verticalAlignment = Alignment.CenterVertically
			) {
				InstallStatusChip(badge = shown, onClick = onClick)
			}
		}
	}
}

@Composable
private fun InstallStatusChip(badge: InstallAccessBadge, onClick: (() -> Unit)?) {
	val colors = frontendColors()
	// 浅色模式用深琥珀保证文字对比度，深色模式用亮琥珀避免刺眼
	val warningTone = if (colors.surface.luminance() > 0.5f) Color(0xFFB45309) else Color(0xFFFBBF24)
	val tone by animateColorAsState(
		targetValue = if (badge.isWarning) warningTone else colors.primary,
		animationSpec = tween(220),
		label = "installBadgeTone"
	)
	val container by animateColorAsState(
		targetValue = tone.copy(alpha = 0.12f),
		animationSpec = tween(220),
		label = "installBadgeContainer"
	)
	val border by animateColorAsState(
		targetValue = tone.copy(alpha = 0.30f),
		animationSpec = tween(220),
		label = "installBadgeBorder"
	)
	val shape = RoundedCornerShape(50)
	Row(
		modifier = Modifier
			.clip(shape)
			.background(container)
			.border(0.8.dp, border, shape)
			.then(if (onClick != null) Modifier.clickable(onClickLabel = badge.label, onClick = onClick) else Modifier)
			.padding(horizontal = 9.dp, vertical = 4.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		if (badge.isWarning) {
			UiIcon(
				imageVector = Icons.Rounded.Warning,
				contentDescription = null,
				tint = tone,
				size = 13.dp
			)
		} else {
			Box(
				Modifier
					.size(7.dp)
					.clip(RoundedCornerShape(50))
					.background(tone)
			)
		}
		Spacer(Modifier.width(5.dp))
		AnimatedContent(
			targetState = badge.label,
			transitionSpec = {
				(fadeIn(tween(180)) + scaleIn(initialScale = 0.92f)) togetherWith
					(fadeOut(tween(120)) + scaleOut(targetScale = 0.96f))
			},
			label = "installBadgeLabel"
		) { text ->
			UiText(
				text = text,
				style = UiTextStyle.Tiny,
				color = tone,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
		}
		if (onClick != null) {
			Spacer(Modifier.width(2.dp))
			UiIcon(
				imageVector = Icons.Rounded.ChevronRight,
				contentDescription = null,
				tint = tone.copy(alpha = 0.72f),
				size = 14.dp
			)
		}
	}
}