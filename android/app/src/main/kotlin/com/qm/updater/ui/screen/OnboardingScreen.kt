package com.qm.updater.ui.screen

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.ui.SettingsSnapshot
import com.qm.updater.ui.component.AppIcon
import com.qm.updater.ui.frontend.AppBackdropLayer
import com.qm.updater.ui.frontend.AppBackgroundLayer
import com.qm.updater.ui.frontend.LocalUiBackground
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDropdownRow
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSliderRow
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.theme.LocalPureBlackTheme
import com.qm.updater.ui.theme.PureBlack
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.theme.ThemePref
import com.qm.updater.util.ShizukuShell
import com.qm.updater.ui.theme.isDarkTheme
import com.qm.updater.ui.theme.isPureBlackTheme
import com.qm.updater.viewmodel.SettingsViewModel
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val STEP_WELCOME = 0
private const val STEP_UI = 1
private const val STEP_SOURCES = 2
private const val STEP_INSTALL = 3
private const val STEP_PERMISSIONS = 4
private const val STEP_DONE = 5
private const val STEP_COUNT = 6

/**
 * 首次启动 / 设置页重新进入的引导设置向导。
 *
 * 设计目标：
 *  - 新安装第一次启动时自动显示，完成或跳过后写入 onboardingCompleted，后续不再打扰；
 *  - 设置 → 引导设置 可随时重新打开；
 *  - 所有配置项都直接复用现有 SettingsViewModel 写入偏好，切换前端/主题时即时预览，双前端共用同一套页面。
 */
@Composable
fun OnboardingScreen(
	viewModel: SettingsViewModel,
	theme: Int,
	canDismiss: Boolean,
	step: Int,
	onStepChange: (Int) -> Unit,
	onFinish: () -> Unit,
	onDismiss: () -> Unit
) {
	val state by viewModel.state().collectAsStateWithLifecycle()
	val scrollState = rememberScrollState()

	BackHandler {
		when {
			step > STEP_WELCOME -> onStepChange(step - 1)
			canDismiss -> onDismiss()
		}
	}
	LaunchedEffect(step) { scrollState.scrollTo(0) }

	Box(Modifier.fillMaxSize()) {
		OnboardingBackdrop(theme = theme)

		Column(
			modifier = Modifier
				.fillMaxSize()
				.statusBarsPadding()
				.navigationBarsPadding()
		) {
			OnboardingTopBar(
				step = step,
				canDismiss = canDismiss,
				onSkip = onFinish,
				onDismiss = onDismiss
			)

			Column(
				modifier = Modifier
					.weight(1f)
					.fillMaxWidth()
					.verticalScroll(scrollState)
					.padding(bottom = 8.dp)
			) {
				// 向导步骤切换：前进时新页从右侧轻推入、旧页向左淡出；返回反向播放
				AnimatedContent(
					targetState = step,
					transitionSpec = {
						val forward = targetState > initialState
						// 前进：新页从右侧推入并淡入，旧页向左侧轻微退出并快速淡出；
						// 返回时方向取反。「新页位移 / 旧页位移 = 3:1」，形成推进-让位层次，
						// 又不会因为两张卡片同时大幅位移而糊在一起。
						val enter = slideInHorizontally(
							animationSpec = tween(320, easing = FastOutSlowInEasing)
						) { width -> if (forward) width / 4 else -width / 4 } +
							fadeIn(animationSpec = tween(240, delayMillis = 20))
						val exit = slideOutHorizontally(
							animationSpec = tween(260, easing = FastOutSlowInEasing)
						) { width -> if (forward) -width / 12 else width / 12 } +
							fadeOut(animationSpec = tween(160))
						(enter togetherWith exit).using(SizeTransform(clip = false))
					},
					label = "onboardingStep"
				) { currentStep ->
					// AnimatedContent 的 content 是「一屏只放一个」的布局：直接并列写多个
					// 兄弟组件会被**叠放在同一个位置**（这就是引导页看起来糊在一起的原因）。
					// 统一包一层 Column，各 section 才会按正常顺序纵向排开。
					Column(modifier = Modifier.fillMaxWidth()) {
						when (currentStep) {
							STEP_WELCOME -> WelcomeStep()
							STEP_UI -> UiStep(viewModel, state)
							STEP_SOURCES -> SourcesStep(viewModel, state)
							STEP_INSTALL -> InstallStep(viewModel, state)
							STEP_PERMISSIONS -> PermissionsStep()
							STEP_DONE -> DoneStep(state)
						}
					}
				}
			}

			OnboardingBottomBar(
				step = step,
				canDismiss = canDismiss,
				onPrevious = { if (step > STEP_WELCOME) onStepChange(step - 1) },
				onNext = {
					when {
						step == STEP_DONE -> onFinish()
						step < STEP_DONE -> onStepChange(step + 1)
					}
				},
				onSkipDefault = onFinish
			)
		}
	}
}

/**
 * 向导的整屏背景：必须盖住下层主界面。
 *  - Miuix：自定义背景时铺 AppBackgroundLayer，否则铺主题 surface；
 *  - Liquid Glass：铺可被玻璃采样的壁纸/自定义背景（与主界面同一套 AppBackdropLayer）。
 */
@Composable
private fun OnboardingBackdrop(theme: Int) {
	when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> {
			if (LocalUiBackground.current.isCustom) {
				AppBackgroundLayer(Modifier.fillMaxSize())
			} else {
				val pureBlack = LocalPureBlackTheme.current
				val surface = if (pureBlack) PureBlack else MiuixTheme.colorScheme.surface
				Box(Modifier.fillMaxSize().background(surface))
			}
		}

		UiFrontend.LIQUID_GLASS -> {
			AppBackdropLayer(
				dark = isDarkTheme(theme),
				pureBlack = isPureBlackTheme(theme),
				modifier = Modifier.fillMaxSize()
			)
		}
	}
}

@Composable
private fun OnboardingTopBar(
	step: Int,
	canDismiss: Boolean,
	onSkip: () -> Unit,
	onDismiss: () -> Unit
) {
	val colors = frontendColors()
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.height(48.dp)
			.padding(horizontal = 20.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Row(
			modifier = Modifier.weight(1f),
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			repeat(STEP_COUNT) { index ->
				val active = index == step
				// 进度胶囊：宽度用带回弹的弹簧过渡，颜色渐变动画，切换步骤时「游标」
				// 从左上角平滑滑到下一个位置，而不是硬切。
				val pillWidth by animateDpAsState(
					targetValue = if (active) 24.dp else 7.dp,
					animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
					label = "onboardingPillWidth"
				)
				val pillColor by animateColorAsState(
					targetValue = when {
						active -> colors.primary
						index < step -> colors.primary.copy(alpha = 0.45f)
						else -> colors.divider
					},
					animationSpec = tween(220, easing = FastOutSlowInEasing),
					label = "onboardingPillColor"
				)
				Box(
					modifier = Modifier
						.height(7.dp)
						.width(pillWidth)
						.clip(CircleShape)
						.background(pillColor)
				)
			}
		}

		if (canDismiss) {
			OnboardingLinkText(stringResource(R.string.onboarding_close), onDismiss)
		} else if (step < STEP_DONE) {
			OnboardingLinkText(stringResource(R.string.onboarding_skip), onSkip)
		}
	}
}

@Composable
private fun OnboardingLinkText(text: String, onClick: () -> Unit) {
	val colors = frontendColors()
	Box(
		modifier = Modifier
			.height(40.dp)
			.clip(RoundedCornerShape(999.dp))
			.clickable(
				interactionSource = null,
				indication = null,
				role = Role.Button,
				onClick = onClick
			)
			.padding(horizontal = 10.dp),
		contentAlignment = Alignment.Center
	) {
		UiText(text = text, style = UiTextStyle.Label, color = colors.primary, maxLines = 1)
	}
}

@Composable
private fun WelcomeStep() {
	val context = LocalContext.current
	val colors = frontendColors()
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 20.dp, vertical = 12.dp),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(12.dp)
	) {
		Spacer(Modifier.height(4.dp))
		AppIcon(packageName = context.packageName, size = 78.dp)
		UiText(
			text = stringResource(R.string.onboarding_welcome_title, stringResource(R.string.about_brand)),
			style = UiTextStyle.Title,
			textAlign = TextAlign.Center
		)
		UiText(
			text = stringResource(R.string.onboarding_welcome_subtitle),
			style = UiTextStyle.Sub,
			color = colors.secondaryText,
			textAlign = TextAlign.Center,
			modifier = Modifier.padding(horizontal = 8.dp)
		)
		Spacer(Modifier.height(2.dp))
		UiCard(modifier = Modifier.fillMaxWidth()) {
			Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
				FeatureRow(
					icon = Icons.Rounded.Palette,
					title = stringResource(R.string.onboarding_feature_ui_title),
					summary = stringResource(R.string.onboarding_feature_ui_summary)
				)
				FeatureRow(
					icon = Icons.Rounded.CloudDownload,
					title = stringResource(R.string.onboarding_feature_sources_title),
					summary = stringResource(R.string.onboarding_feature_sources_summary)
				)
				FeatureRow(
					icon = Icons.Rounded.Bolt,
					title = stringResource(R.string.onboarding_feature_install_title),
					summary = stringResource(R.string.onboarding_feature_install_summary)
				)
			}
		}
	}
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, summary: String) {
	val colors = frontendColors()
	Row(verticalAlignment = Alignment.Top) {
		Box(
			modifier = Modifier
				.size(38.dp)
				.clip(CircleShape)
				.background(colors.primary.copy(alpha = 0.12f)),
			contentAlignment = Alignment.Center
		) {
			UiIcon(imageVector = icon, contentDescription = null, tint = colors.primary, size = 20.dp)
		}
		Spacer(Modifier.width(12.dp))
		Column(
			modifier = Modifier.weight(1f),
			verticalArrangement = Arrangement.spacedBy(2.dp)
		) {
			UiText(text = title, style = UiTextStyle.Body)
			UiText(text = summary, style = UiTextStyle.Caption, color = colors.secondaryText)
		}
	}
}

@Composable
private fun StepHeader(title: String, summary: String) {
	val colors = frontendColors()
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 24.dp, vertical = 6.dp),
		verticalArrangement = Arrangement.spacedBy(4.dp)
	) {
		UiText(text = title, style = UiTextStyle.Title)
		UiText(text = summary, style = UiTextStyle.Caption, color = colors.secondaryText)
	}
}

@Composable
private fun UiStep(viewModel: SettingsViewModel, state: SettingsSnapshot) {
	val supportsGpu = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
	StepHeader(
		title = stringResource(R.string.onboarding_step_ui_title),
		summary = stringResource(R.string.onboarding_step_ui_summary)
	)

	UiSectionTitle(stringResource(R.string.ui_frontend_group))
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 12.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp)
	) {
		UiFrontend.entries.forEach { frontend ->
			UiFrontendOption(
				frontend = frontend,
				selected = UiFrontend.fromId(state.uiFrontend) == frontend,
				supported = frontend.supported,
				onSelect = { viewModel.setUiFrontend(frontend.id) }
			)
		}
	}
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
		UiNote(stringResource(R.string.ui_frontend_unsupported))
	}

	UiSectionTitle(stringResource(R.string.ui_group_style))
	UiGroup {
		UiDropdownRow(
			title = stringResource(R.string.theme),
			items = listOf(
				stringResource(R.string.theme_system),
				stringResource(R.string.theme_dark),
				stringResource(R.string.theme_light),
				stringResource(R.string.theme_dynamic),
				stringResource(R.string.theme_dark_pure)
			),
			selectedIndex = state.theme.coerceIn(ThemePref.SYSTEM, ThemePref.DARK_PURE),
			onSelectedIndexChange = viewModel::setTheme
		)
		UiSwitchRow(
			title = stringResource(R.string.gpu_acceleration),
			summary = stringResource(R.string.gpu_acceleration_summary),
			checked = state.gpuAcceleration && supportsGpu,
			enabled = supportsGpu,
			onCheckedChange = viewModel::setGpuAcceleration
		)
	}
	if (!supportsGpu) {
		UiNote(stringResource(R.string.gpu_acceleration_unsupported))
	}

	UiSectionTitle(stringResource(R.string.start_screen_group))
	UiGroup {
		UiDropdownRow(
			title = stringResource(R.string.start_screen),
			summary = stringResource(R.string.start_screen_summary),
			items = listOf(
				stringResource(R.string.start_screen_last),
				stringResource(R.string.start_screen_apps),
				stringResource(R.string.start_screen_search),
				stringResource(R.string.start_screen_updates),
				stringResource(R.string.start_screen_settings)
			),
			selectedIndex = state.startScreen.coerceIn(0, 4),
			onSelectedIndexChange = viewModel::setStartScreen
		)
	}
}

@Composable
private fun SourcesStep(viewModel: SettingsViewModel, state: SettingsSnapshot) {
	StepHeader(
		title = stringResource(R.string.onboarding_step_sources_title),
		summary = stringResource(R.string.onboarding_step_sources_summary)
	)
	UiGroup {
		UiSwitchRow(
			title = stringResource(R.string.source_official),
			checked = state.useOfficial,
			onCheckedChange = viewModel::setUseOfficial
		)
		UiSwitchRow(
			title = stringResource(R.string.source_github),
			summary = stringResource(R.string.onboarding_source_github_summary),
			checked = state.useGitHub,
			onCheckedChange = viewModel::setUseGitHub
		)
		UiSwitchRow(
			title = stringResource(R.string.source_fdroid),
			summary = stringResource(R.string.onboarding_source_fdroid_summary),
			checked = state.useFdroid,
			onCheckedChange = viewModel::setUseFdroid
		)
		UiSwitchRow(
			title = stringResource(R.string.source_tencent),
			checked = state.useTencent,
			onCheckedChange = viewModel::setUseTencent
		)
		UiSwitchRow(
			title = stringResource(R.string.source_xiaomi),
			checked = state.useXiaomi,
			onCheckedChange = viewModel::setUseXiaomi
		)
		UiSwitchRow(
			title = stringResource(R.string.source_vivo),
			checked = state.useVivo,
			onCheckedChange = viewModel::setUseVivo
		)
	}
	UiNote(stringResource(R.string.onboarding_more_sources_note))
}

@Composable
private fun InstallStep(viewModel: SettingsViewModel, state: SettingsSnapshot) {
	StepHeader(
		title = stringResource(R.string.onboarding_step_install_title),
		summary = stringResource(R.string.onboarding_step_install_summary)
	)

	UiSectionTitle(stringResource(R.string.settings_group_install_mode))
	UiGroup {
		UiDropdownRow(
			title = stringResource(R.string.settings_install_mode),
			summary = stringResource(R.string.settings_install_mode_summary),
			items = listOf(
				stringResource(R.string.install_mode_auto),
				stringResource(R.string.install_mode_session),
				stringResource(R.string.install_mode_root),
				stringResource(R.string.install_mode_adb)
			),
			selectedIndex = state.installMode.coerceIn(0, 3),
			onSelectedIndexChange = viewModel::setInstallMode
		)
	}
	UiNote(stringResource(R.string.install_mode_note))

	UiSectionTitle(stringResource(R.string.settings_group_network))
	UiGroup {
		UiSwitchRow(
			title = stringResource(R.string.use_china_mirror),
			summary = stringResource(R.string.use_china_mirror_summary),
			checked = state.useChinaMirror,
			onCheckedChange = viewModel::setUseChinaMirror
		)
	}

	UiSectionTitle(stringResource(R.string.settings_group_download))
	UiGroup {
		UiSwitchRow(
			title = stringResource(R.string.download_multithread),
			summary = stringResource(R.string.download_multithread_summary),
			checked = state.downloadMultiThread,
			onCheckedChange = viewModel::setDownloadMultithread
		)
		UiSliderRow(
			title = stringResource(R.string.download_threads),
			summary = pluralStringResource(R.plurals.download_threads_value, state.downloadThreads, state.downloadThreads),
			value = state.downloadThreads.coerceIn(2, 8).toFloat(),
			onValueChange = { viewModel.setDownloadThreads(it.roundToInt()) },
			valueRange = 2f..8f,
			steps = 5,
			enabled = state.downloadMultiThread
		)
	}
	UiNote(stringResource(R.string.onboarding_download_note))
}

/**
 * 权限步骤：把「装应用」真正需要的几项系统开关一次性摆出来。
 *
 * 都是在引导页当场可完成的动作，返回本页时（ON_RESUME）自动刷新状态，
 * 用户不需要自己去找设置入口。
 */
@Composable
private fun PermissionsStep() {
	val context = LocalContext.current
	val lifecycleOwner = LocalLifecycleOwner.current
	var notifications by remember { mutableStateOf(hasNotificationPermission(context)) }
	var unknownApps by remember { mutableStateOf(canInstallUnknownApps(context)) }
	var battery by remember { mutableStateOf(isIgnoringBattery(context)) }
	// Shizuku 状态查询会触发 Binder IPC，放到 IO 线程异步刷新，避免组合阶段卡顿
	var adb by remember { mutableStateOf(false) }
	val scope = rememberCoroutineScope()

	fun refreshAdbAsync() {
		scope.launch {
			val running = withContext(Dispatchers.IO) { ShizukuShell.isRunning() }
			adb = running
		}
	}
	LaunchedEffect(Unit) { refreshAdbAsync() }

	val notificationLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.RequestPermission()
	) { granted -> notifications = granted }

	DisposableEffect(lifecycleOwner) {
		val observer = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) {
				notifications = hasNotificationPermission(context)
				unknownApps = canInstallUnknownApps(context)
				battery = isIgnoringBattery(context)
				refreshAdbAsync()
			}
		}
		lifecycleOwner.lifecycle.addObserver(observer)
		onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
	}

	StepHeader(
		title = stringResource(R.string.onboarding_step_permissions_title),
		summary = stringResource(R.string.onboarding_step_permissions_summary)
	)

	UiCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
		Column {
			PermissionRow(
				title = stringResource(R.string.onboarding_perm_notifications),
				summary = stringResource(R.string.onboarding_perm_notifications_summary),
				granted = notifications,
				actionLabel = stringResource(R.string.onboarding_perm_action),
				showDivider = true,
				onAction = {
					if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
						notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
					} else {
						notifications = true
					}
				}
			)
			PermissionRow(
				title = stringResource(R.string.onboarding_perm_install),
				summary = stringResource(R.string.onboarding_perm_install_summary),
				granted = unknownApps,
				actionLabel = stringResource(R.string.onboarding_perm_action),
				showDivider = true,
				onAction = {
					runCatching {
						context.startActivity(
							Intent(
								Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
								Uri.parse("package:${context.packageName}")
							)
						)
					}
				}
			)
			PermissionRow(
				title = stringResource(R.string.onboarding_perm_battery),
				summary = stringResource(R.string.onboarding_perm_battery_summary),
				granted = battery,
				actionLabel = stringResource(R.string.onboarding_perm_action),
				showDivider = true,
				onAction = {
					val ok = runCatching {
						context.startActivity(
							Intent(
								Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
								Uri.parse("package:${context.packageName}")
							)
						)
					}.isSuccess
					if (!ok) {
						runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
					}
				}
			)
			PermissionRow(
				title = stringResource(R.string.onboarding_perm_adb),
				summary = stringResource(R.string.onboarding_perm_adb_summary),
				granted = adb,
				actionLabel = stringResource(R.string.onboarding_perm_open_adb),
				showDivider = false,
				onAction = {
					val opened = ShizukuShell.openManager(context)
					if (!opened) {
						runCatching {
							context.startActivity(
								Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))
							)
						}
					}
				}
			)
		}
	}
	UiNote(stringResource(R.string.onboarding_perm_note))
}

@Composable
private fun PermissionRow(
	title: String,
	summary: String,
	granted: Boolean,
	actionLabel: String,
	showDivider: Boolean,
	onAction: () -> Unit
) {
	val colors = frontendColors()
	Column {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(vertical = 10.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			Column(
				modifier = Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(2.dp)
			) {
				UiText(text = title, style = UiTextStyle.Body)
				UiText(text = summary, style = UiTextStyle.Caption, color = colors.secondaryText)
			}
			Spacer(Modifier.width(12.dp))
			if (granted) {
				UiText(
					text = stringResource(R.string.onboarding_perm_granted),
					style = UiTextStyle.Caption,
					color = colors.primary,
					maxLines = 1
				)
			} else {
				Box(
					modifier = Modifier
						.height(32.dp)
						.clip(RoundedCornerShape(999.dp))
						.clickable(
							interactionSource = null,
							indication = null,
							role = Role.Button,
							onClick = onAction
						)
						.padding(horizontal = 10.dp),
					contentAlignment = Alignment.Center
				) {
					UiText(
						text = actionLabel,
						style = UiTextStyle.Caption,
						color = colors.primary,
						maxLines = 1
					)
				}
			}
		}
		if (showDivider) {
			HorizontalDivider(color = colors.divider)
		}
	}
}

private fun hasNotificationPermission(context: Context): Boolean =
	Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
		context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun canInstallUnknownApps(context: Context): Boolean =
	context.packageManager.canRequestPackageInstalls()

private fun isIgnoringBattery(context: Context): Boolean = runCatching {
	val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
	pm.isIgnoringBatteryOptimizations(context.packageName)
}.getOrDefault(false)
@Composable
private fun DoneStep(state: SettingsSnapshot) {
	val colors = frontendColors()
	val frontendLabel = stringResource(
		when (UiFrontend.fromId(state.uiFrontend)) {
			UiFrontend.MIUIX -> R.string.ui_frontend_miuix_title
			UiFrontend.LIQUID_GLASS -> R.string.ui_frontend_glass_title
		}
	)
	val themeLabel = stringResource(
		when (state.theme) {
			1 -> R.string.theme_dark
			2 -> R.string.theme_light
			3 -> R.string.theme_dynamic
			4 -> R.string.theme_dark_pure
			else -> R.string.theme_system
		}
	)
	val startLabel = stringResource(
		when (state.startScreen) {
			1 -> R.string.start_screen_apps
			2 -> R.string.start_screen_search
			3 -> R.string.start_screen_updates
			4 -> R.string.start_screen_settings
			else -> R.string.start_screen_last
		}
	)
	val installLabel = stringResource(
		when (state.installMode) {
			1 -> R.string.install_mode_session
			2 -> R.string.install_mode_root
			3 -> R.string.install_mode_adb
			else -> R.string.install_mode_auto
		}
	)
	val downloadLabel = if (state.downloadMultiThread) {
		stringResource(R.string.onboarding_download_enabled, state.downloadThreads)
	} else {
		stringResource(R.string.onboarding_download_disabled)
	}
	val networkLabel = stringResource(
		if (state.useChinaMirror) R.string.onboarding_network_on else R.string.onboarding_network_off
	)
	val enabledSources = listOf(
		state.useApkMirror, state.useGitHub, state.useGitLab, state.useFdroid,
		state.useIzzy, state.useAptoide, state.useApkPure, state.useVivo,
		state.useXiaomi, state.useTencent, state.usePlay, state.useOfficial
	).count { it }

	Column(
		modifier = Modifier.fillMaxWidth(),
		horizontalAlignment = Alignment.CenterHorizontally
	) {
		Spacer(Modifier.height(6.dp))
		Box(
			modifier = Modifier
				.size(72.dp)
				.clip(CircleShape)
				.background(colors.primary.copy(alpha = 0.14f)),
			contentAlignment = Alignment.Center
		) {
			UiIcon(
				imageVector = Icons.Rounded.Check,
				contentDescription = null,
				tint = colors.primary,
				size = 36.dp
			)
		}
		Spacer(Modifier.height(12.dp))
		UiText(
			text = stringResource(R.string.onboarding_step_done_title),
			style = UiTextStyle.Title,
			textAlign = TextAlign.Center
		)
		Spacer(Modifier.height(4.dp))
		UiText(
			text = stringResource(R.string.onboarding_step_done_summary),
			style = UiTextStyle.Caption,
			color = colors.secondaryText,
			textAlign = TextAlign.Center,
			modifier = Modifier.padding(horizontal = 32.dp)
		)

		UiSectionTitle(stringResource(R.string.onboarding_summary_title))
		UiCard(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = 12.dp)
		) {
			Column {
				SummaryRow(
					label = stringResource(R.string.ui_frontend_group),
					value = "$frontendLabel · $themeLabel",
					showDivider = true
				)
				SummaryRow(
					label = stringResource(R.string.start_screen),
					value = startLabel,
					showDivider = true
				)
				SummaryRow(
					label = stringResource(R.string.settings_install_mode),
					value = installLabel,
					showDivider = true
				)
				SummaryRow(
					label = stringResource(R.string.settings_group_download),
					value = downloadLabel,
					showDivider = true
				)
				SummaryRow(
					label = stringResource(R.string.use_china_mirror),
					value = networkLabel,
					showDivider = true
				)
				SummaryRow(
					label = stringResource(R.string.onboarding_summary_sources),
					value = pluralStringResource(R.plurals.onboarding_summary_sources_value, enabledSources, enabledSources),
					showDivider = false
				)
			}
		}
		UiText(
			text = stringResource(R.string.onboarding_complete_hint),
			style = UiTextStyle.Tiny,
			color = colors.secondaryText,
			textAlign = TextAlign.Center,
			modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)
		)
	}
}

@Composable
private fun SummaryRow(label: String, value: String, showDivider: Boolean) {
	val colors = frontendColors()
	Column {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(vertical = 11.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			UiText(
				text = label,
				style = UiTextStyle.Caption,
				color = colors.secondaryText,
				modifier = Modifier.weight(1f)
			)
			Spacer(Modifier.width(12.dp))
			UiText(
				text = value,
				style = UiTextStyle.Caption,
				color = colors.onSurface,
				textAlign = TextAlign.End,
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1.4f)
			)
		}
		if (showDivider) {
			HorizontalDivider(color = colors.divider)
		}
	}
}

@Composable
private fun OnboardingBottomBar(
	step: Int,
	canDismiss: Boolean,
	onPrevious: () -> Unit,
	onNext: () -> Unit,
	onSkipDefault: () -> Unit
) {
	val colors = frontendColors()
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 20.dp, vertical = 10.dp),
		verticalArrangement = Arrangement.spacedBy(6.dp)
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.spacedBy(10.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			if (step > STEP_WELCOME) {
				OnboardingSecondaryButton(
					text = stringResource(R.string.onboarding_previous),
					onClick = onPrevious,
					modifier = Modifier.weight(0.42f)
				)
			}
			OnboardingPrimaryButton(
				text = stringResource(
					when (step) {
						STEP_WELCOME -> R.string.onboarding_start
						STEP_DONE -> R.string.onboarding_finish
						else -> R.string.onboarding_next
					}
				),
				onClick = onNext,
				modifier = Modifier.weight(1f)
			)
		}

		if (step == STEP_WELCOME && !canDismiss) {
			Box(
				modifier = Modifier
					.fillMaxWidth()
					.height(36.dp)
					.clip(RoundedCornerShape(999.dp))
					.clickable(
						interactionSource = null,
						indication = null,
						role = Role.Button,
						onClick = onSkipDefault
					),
				contentAlignment = Alignment.Center
			) {
				UiText(
					text = stringResource(R.string.onboarding_skip_default),
					style = UiTextStyle.Caption,
					color = colors.secondaryText,
					maxLines = 1
				)
			}
		}
	}
}

@Composable
private fun OnboardingPrimaryButton(
	text: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val shape = RoundedCornerShape(999.dp)
	Box(
		modifier = modifier
			.height(50.dp)
			.clip(shape)
			.background(colors.primary)
			.clickable(
				interactionSource = null,
				indication = null,
				role = Role.Button,
				onClick = onClick
			),
		contentAlignment = Alignment.Center
	) {
		UiText(
			text = text,
			style = UiTextStyle.Label,
			color = colors.onPrimary,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis
		)
	}
}

@Composable
private fun OnboardingSecondaryButton(
	text: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val shape = RoundedCornerShape(999.dp)
	Box(
		modifier = modifier
			.height(50.dp)
			.clip(shape)
			.background(colors.cardContainer.copy(alpha = 0.72f))
			.border(1.dp, colors.divider, shape)
			.clickable(
				interactionSource = null,
				indication = null,
				role = Role.Button,
				onClick = onClick
			),
		contentAlignment = Alignment.Center
	) {
		UiText(
			text = text,
			style = UiTextStyle.Label,
			color = colors.onSurface,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis
		)
	}
}