package com.qm.updater.ui.screen

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.theme.ThemePref
import com.qm.updater.ui.theme.isDarkTheme
import com.qm.updater.ui.theme.isPureBlackTheme
import com.qm.updater.viewmodel.SettingsViewModel
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val STEP_WELCOME = 0
private const val STEP_UI = 1
private const val STEP_SOURCES = 2
private const val STEP_INSTALL = 3
private const val STEP_DONE = 4
private const val STEP_COUNT = 5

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
						(
							slideInHorizontally(tween(280)) { width -> if (forward) width / 3 else -width / 3 } +
								fadeIn(tween(220))
							) togetherWith (
							slideOutHorizontally(tween(220)) { width -> if (forward) -width / 4 else width / 4 } +
								fadeOut(tween(180))
							)
					},
					label = "onboardingStep"
				) { currentStep ->
					when (currentStep) {
						STEP_WELCOME -> WelcomeStep()
						STEP_UI -> UiStep(viewModel, state)
						STEP_SOURCES -> SourcesStep(viewModel, state)
						STEP_INSTALL -> InstallStep(viewModel, state)
						STEP_DONE -> DoneStep(state)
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
				Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface))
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
				Box(
					modifier = Modifier
						.height(7.dp)
						.width(if (active) 22.dp else 7.dp)
						.clip(CircleShape)
						.background(
							when {
								active -> colors.primary
								index < step -> colors.primary.copy(alpha = 0.45f)
								else -> colors.divider
							}
						)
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
			text = stringResource(R.string.onboarding_welcome_title, stringResource(R.string.app_name)),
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
			summary = stringResource(R.string.onboarding_source_official_summary),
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
			summary = stringResource(R.string.onboarding_source_tencent_summary),
			checked = state.useTencent,
			onCheckedChange = viewModel::setUseTencent
		)
		UiSwitchRow(
			title = stringResource(R.string.source_xiaomi),
			summary = stringResource(R.string.onboarding_source_xiaomi_summary),
			checked = state.useXiaomi,
			onCheckedChange = viewModel::setUseXiaomi
		)
		UiSwitchRow(
			title = stringResource(R.string.source_vivo),
			summary = stringResource(R.string.onboarding_source_vivo_summary),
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
				stringResource(R.string.install_mode_root)
			),
			selectedIndex = state.installMode.coerceIn(0, 2),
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