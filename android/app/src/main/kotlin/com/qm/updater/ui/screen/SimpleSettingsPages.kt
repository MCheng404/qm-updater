package com.qm.updater.ui.screen

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.AppearanceLimits
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.BackgroundStyle
import com.qm.updater.ui.frontend.DynamicWallpaper
import com.qm.updater.ui.frontend.DynamicWallpaperStyle
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDropdownRow
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiNote
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSliderRow
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.effective
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.theme.AccentSource
import com.qm.updater.ui.theme.ThemePref
import com.qm.updater.ui.theme.isDarkTheme
import com.qm.updater.viewmodel.SettingsViewModel
import kotlin.math.roundToInt

/**
 * 更新过滤。
 *
 * 原本「过滤」和「更新范围」是两个平铺分组，其实是一件事的两面：
 * 都是决定「哪些应用/哪些版本出现在更新列表里」。合并成一页后，
 * 用户不必先判断某个开关属于哪一组。
 */
@Composable
fun FilterSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
	val s = vm.state().collectAsStateWithLifecycle().value

	SettingsSubPage(title = stringResource(R.string.settings_filter), onBack = onBack) { pad ->
		LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
			item {
				UiSectionTitle(stringResource(R.string.sources_group_version))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.ignore_alpha),
						checked = s.ignoreAlpha,
						onCheckedChange = vm::setIgnoreAlpha
					)
					UiSwitchRow(
						title = stringResource(R.string.ignore_beta),
						checked = s.ignoreBeta,
						onCheckedChange = vm::setIgnoreBeta
					)
					UiSwitchRow(
						title = stringResource(R.string.ignore_preRelease),
						checked = s.ignorePreRelease,
						onCheckedChange = vm::setIgnorePreRelease
					)
				}
			}

			item {
				UiSectionTitle(stringResource(R.string.settings_group_app_type))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.update_system_apps),
						summary = stringResource(R.string.update_system_apps_summary),
						checked = s.updateSystemApps,
						onCheckedChange = vm::setUpdateSystemApps
					)
					UiSwitchRow(
						title = stringResource(R.string.update_store_apps),
						summary = stringResource(R.string.update_store_apps_summary),
						checked = s.updateStoreApps,
						onCheckedChange = vm::setUpdateStoreApps
					)
					UiSwitchRow(
						title = stringResource(R.string.use_safe_stores),
						summary = stringResource(R.string.use_safe_stores_summary),
						checked = s.useSafeStores,
						onCheckedChange = vm::setUseSafeStores
					)
				}
			}
		}
	}
}

/**
 * 外观。
 *
 * 主题、文本动画，以及**双前端架构**的界面风格切换：
 *  - Miuix：经典 MIUI 风格（全部机型可用）；
 *  - Liquid Glass：Glasmio + AndroidLiquidGlass(backdrop) 的毛玻璃/折射材质（Android 12+）。
 * 切换即时生效并持久化到 Prefs.uiFrontend，下一次启动保持选择。
 */
@Composable
fun AppearanceSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
	val s = vm.state().collectAsStateWithLifecycle().value
	val context = LocalContext.current
	// 背景图片选择器：OpenDocument + 持久化读权限，重启后仍能读取同一张图片
	val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
		if (uri != null) {
			runCatching {
				context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
			}.onFailure { Log.w("Appearance", "无法持久化背景图片访问权限: $uri", it) }
			vm.setBackgroundImageUri(uri.toString())
			vm.setBackgroundStyle(BackgroundStyle.IMAGE)
		}
	}

	SettingsSubPage(title = stringResource(R.string.settings_ui), onBack = onBack) { pad ->
		LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
			item {
				UiSectionTitle(stringResource(R.string.ui_frontend_group))
				FrontendStyleSelector(
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = 12.dp, vertical = 4.dp),
					selected = UiFrontend.fromId(s.uiFrontend),
					onSelect = { vm.setUiFrontend(it.id) }
				)
				if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
					UiNote(stringResource(R.string.ui_frontend_unsupported))
				}
			}

			item {
				UiSectionTitle(stringResource(R.string.ui_group_style))
				val accentSource = AccentSource.normalize(s.accentSource)
				UiGroup {
					UiDropdownRow(
						title = stringResource(R.string.theme),
						items = listOf(
							stringResource(R.string.theme_system),
							stringResource(R.string.theme_dark),
							stringResource(R.string.theme_light)
						),
						selectedIndex = ThemePref.normalize(s.theme),
						onSelectedIndexChange = vm::setTheme
					)
					UiSwitchRow(
						title = stringResource(R.string.play_text_animations),
						checked = s.playTextAnimations,
						onCheckedChange = vm::setPlayTextAnimations
					)
					// GPU 加速：Haze 模糊底栏 + RenderEffect 壁纸柔化（仅 Android 12+ 生效）
					UiSwitchRow(
						title = stringResource(R.string.gpu_acceleration),
						summary = stringResource(R.string.gpu_acceleration_summary),
						checked = s.gpuAcceleration && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
						enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
						onCheckedChange = vm::setGpuAcceleration
					)
					// 动态取色独立成「强调色来源」：默认从当前应用背景取色，也可跟随系统或自定义。
					UiDropdownRow(
						title = stringResource(R.string.accent_source_title),
						summary = stringResource(R.string.accent_source_summary),
						items = listOf(
							stringResource(R.string.accent_source_background),
							stringResource(R.string.accent_source_system),
							stringResource(R.string.accent_source_custom)
						),
						selectedIndex = accentSource,
						onSelectedIndexChange = vm::setAccentSource
					)
					if (accentSource == AccentSource.CUSTOM) {
						ColorPickerRow(
							title = stringResource(R.string.appearance_accent_color_title),
							selectedColor = s.accentColor,
							presets = ACCENT_COLOR_PRESETS,
							onPick = vm::setAccentColor
						)
					}
					// 字体缩放：拖动时只更新本地预览值，松手后再写入偏好。
					// 直接写入会在每次拖动时改变全局 Density，导致滑块自身被重新布局而「断触」。
					var fontScalePreview by remember(s.fontScale) {
						mutableFloatStateOf(s.fontScale.toFloat())
					}
					UiSliderRow(
						title = stringResource(R.string.appearance_font_scale),
						summary = stringResource(R.string.appearance_percent_value, fontScalePreview.roundToInt()),
						value = fontScalePreview.coerceIn(
							AppearanceLimits.FONT_SCALE_MIN.toFloat(),
							AppearanceLimits.FONT_SCALE_MAX.toFloat()
						),
						onValueChange = { fontScalePreview = it },
						onValueChangeFinished = { vm.setFontScale(fontScalePreview.roundToInt()) },
						valueRange = AppearanceLimits.FONT_SCALE_MIN.toFloat()..AppearanceLimits.FONT_SCALE_MAX.toFloat()
					)
					UiSliderRow(
						title = stringResource(R.string.appearance_icon_corner),
						summary = stringResource(R.string.appearance_percent_value, s.appIconCorner),
						value = s.appIconCorner.toFloat().coerceIn(
							AppearanceLimits.APP_ICON_CORNER_MIN.toFloat(),
							AppearanceLimits.APP_ICON_CORNER_MAX.toFloat()
						),
						onValueChange = { vm.setAppIconCorner(it.roundToInt()) },
						valueRange = AppearanceLimits.APP_ICON_CORNER_MIN.toFloat()..AppearanceLimits.APP_ICON_CORNER_MAX.toFloat()
					)
				}
				UiNote(stringResource(R.string.accent_source_note))
				if (accentSource == AccentSource.SYSTEM && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
					UiNote(stringResource(R.string.theme_dynamic_fallback_note))
				}
				if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
					UiNote(stringResource(R.string.gpu_acceleration_unsupported))
				}
			}

			// 滑动风格：经典（系统）/ iOS 橡皮筋回弹（默认）/ 自定义物理参数
			item {
				UiSectionTitle(stringResource(R.string.scroll_style_group))
				UiGroup {
					UiDropdownRow(
						title = stringResource(R.string.scroll_style),
						summary = stringResource(R.string.scroll_style_summary),
						items = listOf(
							stringResource(R.string.scroll_style_classic),
							stringResource(R.string.scroll_style_ios),
							stringResource(R.string.scroll_style_custom)
						),
						selectedIndex = s.scrollStyle.coerceIn(0, 2),
						onSelectedIndexChange = vm::setScrollStyle
					)
					if (s.scrollStyle == 2) {
						UiSliderRow(
							title = stringResource(R.string.scroll_resistance),
							summary = stringResource(R.string.appearance_percent_value, s.scrollBounceResistance),
							value = s.scrollBounceResistance.toFloat().coerceIn(
								AppearanceLimits.SCROLL_RESISTANCE_MIN.toFloat(),
								AppearanceLimits.SCROLL_RESISTANCE_MAX.toFloat()
							),
							onValueChange = { vm.setScrollBounceResistance(it.roundToInt()) },
							valueRange = AppearanceLimits.SCROLL_RESISTANCE_MIN.toFloat()..AppearanceLimits.SCROLL_RESISTANCE_MAX.toFloat()
						)
						UiSliderRow(
							title = stringResource(R.string.scroll_max_fraction),
							summary = stringResource(R.string.appearance_percent_value, s.scrollBounceMaxFraction),
							value = s.scrollBounceMaxFraction.toFloat().coerceIn(
								AppearanceLimits.SCROLL_MAX_FRACTION_MIN.toFloat(),
								AppearanceLimits.SCROLL_MAX_FRACTION_MAX.toFloat()
							),
							onValueChange = { vm.setScrollBounceMaxFraction(it.roundToInt()) },
							valueRange = AppearanceLimits.SCROLL_MAX_FRACTION_MIN.toFloat()..AppearanceLimits.SCROLL_MAX_FRACTION_MAX.toFloat()
						)
						UiSliderRow(
							title = stringResource(R.string.scroll_stiffness),
							summary = stringResource(R.string.scroll_stiffness_value, s.scrollBounceStiffness),
							value = s.scrollBounceStiffness.toFloat().coerceIn(
								AppearanceLimits.SCROLL_STIFFNESS_MIN.toFloat(),
								AppearanceLimits.SCROLL_STIFFNESS_MAX.toFloat()
							),
							onValueChange = { vm.setScrollBounceStiffness(it.roundToInt()) },
							valueRange = AppearanceLimits.SCROLL_STIFFNESS_MIN.toFloat()..AppearanceLimits.SCROLL_STIFFNESS_MAX.toFloat()
						)
						UiSliderRow(
							title = stringResource(R.string.scroll_fling_bounce),
							summary = stringResource(R.string.appearance_percent_value, s.scrollFlingBounce),
							value = s.scrollFlingBounce.toFloat().coerceIn(
								AppearanceLimits.SCROLL_FLING_BOUNCE_MIN.toFloat(),
								AppearanceLimits.SCROLL_FLING_BOUNCE_MAX.toFloat()
							),
							onValueChange = { vm.setScrollFlingBounce(it.roundToInt()) },
							valueRange = AppearanceLimits.SCROLL_FLING_BOUNCE_MIN.toFloat()..AppearanceLimits.SCROLL_FLING_BOUNCE_MAX.toFloat()
						)
					}
				}
				UiNote(stringResource(R.string.scroll_style_note))
			}

			// 界面切换：主界面左右滑动切换手势 + 切换动画风格
			item {
				UiSectionTitle(stringResource(R.string.tab_switch_group))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.tab_swipe_enabled),
						summary = stringResource(R.string.tab_swipe_enabled_summary),
						checked = s.tabSwipeEnabled,
						onCheckedChange = vm::setTabSwipeEnabled
					)
					UiDropdownRow(
						title = stringResource(R.string.tab_switch_style),
						summary = stringResource(R.string.tab_switch_style_summary),
						items = listOf(
							stringResource(R.string.tab_switch_style_follow),
							stringResource(R.string.tab_switch_style_slide),
							stringResource(R.string.tab_switch_style_fade_scale),
							stringResource(R.string.tab_switch_style_stack)
						),
						selectedIndex = s.tabSwitchStyle.coerceIn(0, 3),
						onSelectedIndexChange = vm::setTabSwitchStyle
					)
				}
				UiNote(stringResource(R.string.tab_switch_note))
			}

			// 显示与流畅度：最高刷新率显示模式
			item {
				UiSectionTitle(stringResource(R.string.display_group))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.high_refresh_rate),
						summary = stringResource(R.string.high_refresh_rate_summary),
						checked = s.highRefreshRate,
						onCheckedChange = vm::setHighRefreshRate
					)
					UiSwitchRow(
						title = stringResource(R.string.appearance_install_badge),
						summary = stringResource(R.string.appearance_install_badge_summary),
						checked = s.showInstallBadge,
						onCheckedChange = vm::setShowInstallBadge
					)
				}
				UiNote(stringResource(R.string.high_refresh_rate_note))
			}

			// 预测性返回：动画风格、退出方向与强度（默认跟随当前前端）
			item {
				UiSectionTitle(stringResource(R.string.predictive_back_group))
				UiGroup {
					UiDropdownRow(
						title = stringResource(R.string.predictive_back_style),
						summary = stringResource(R.string.predictive_back_style_summary),
						items = listOf(
							stringResource(R.string.predictive_back_style_follow),
							stringResource(R.string.predictive_back_style_aosp),
							stringResource(R.string.predictive_back_style_miuix),
							stringResource(R.string.predictive_back_style_release)
						),
						selectedIndex = s.predictiveBackStyle.coerceIn(0, 3),
						onSelectedIndexChange = vm::setPredictiveBackStyle
					)
					UiDropdownRow(
						title = stringResource(R.string.predictive_back_direction),
						summary = stringResource(R.string.predictive_back_direction_summary),
						items = listOf(
							stringResource(R.string.predictive_back_direction_follow),
							stringResource(R.string.predictive_back_direction_left),
							stringResource(R.string.predictive_back_direction_right)
						),
						selectedIndex = s.predictiveBackDirection.coerceIn(0, 2),
						onSelectedIndexChange = vm::setPredictiveBackDirection
					)
					UiSliderRow(
						title = stringResource(R.string.predictive_back_intensity),
						summary = stringResource(R.string.appearance_percent_value, s.predictiveBackIntensity),
						value = s.predictiveBackIntensity.toFloat().coerceIn(
							AppearanceLimits.PREDICTIVE_INTENSITY_MIN.toFloat(),
							AppearanceLimits.PREDICTIVE_INTENSITY_MAX.toFloat()
						),
						onValueChange = { vm.setPredictiveBackIntensity(it.roundToInt()) },
						valueRange = AppearanceLimits.PREDICTIVE_INTENSITY_MIN.toFloat()..AppearanceLimits.PREDICTIVE_INTENSITY_MAX.toFloat()
					)
				}
				UiNote(stringResource(R.string.predictive_back_note))
			}

			// 模糊与遮罩：Miuix 顶栏 / 底栏的 Haze 参数（原硬编码 26/28dp、0.72、0.6）
			item {
				UiSectionTitle(stringResource(R.string.ui_group_blur))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.content_card_blur_title),
						summary = stringResource(R.string.content_card_blur_summary),
						checked = s.contentCardBlur,
						onCheckedChange = vm::setContentCardBlur
					)
					UiSliderRow(
						title = stringResource(R.string.blur_top_bar_radius),
						summary = stringResource(R.string.blur_radius_value, s.topBarBlurRadius),
						value = s.topBarBlurRadius.toFloat().coerceIn(
							AppearanceLimits.BLUR_RADIUS_MIN.toFloat(),
							AppearanceLimits.BLUR_RADIUS_MAX.toFloat()
						),
						onValueChange = { vm.setTopBarBlurRadius(it.roundToInt()) },
						valueRange = AppearanceLimits.BLUR_RADIUS_MIN.toFloat()..AppearanceLimits.BLUR_RADIUS_MAX.toFloat()
					)
					UiSliderRow(
						title = stringResource(R.string.blur_dock_radius),
						summary = stringResource(R.string.blur_radius_value, s.dockBlurRadius),
						value = s.dockBlurRadius.toFloat().coerceIn(
							AppearanceLimits.BLUR_RADIUS_MIN.toFloat(),
							AppearanceLimits.BLUR_RADIUS_MAX.toFloat()
						),
						onValueChange = { vm.setDockBlurRadius(it.roundToInt()) },
						valueRange = AppearanceLimits.BLUR_RADIUS_MIN.toFloat()..AppearanceLimits.BLUR_RADIUS_MAX.toFloat()
					)
					UiSliderRow(
						title = stringResource(R.string.blur_tint_alpha),
						summary = stringResource(R.string.appearance_percent_value, s.blurTintAlpha),
						value = s.blurTintAlpha.toFloat().coerceIn(
							AppearanceLimits.BLUR_TINT_MIN.toFloat(),
							AppearanceLimits.BLUR_TINT_MAX.toFloat()
						),
						onValueChange = { vm.setBlurTintAlpha(it.roundToInt()) },
						valueRange = AppearanceLimits.BLUR_TINT_MIN.toFloat()..AppearanceLimits.BLUR_TINT_MAX.toFloat()
					)
					UiDropdownRow(
						title = stringResource(R.string.blur_quality),
						items = listOf(
							stringResource(R.string.blur_quality_low),
							stringResource(R.string.blur_quality_balanced),
							stringResource(R.string.blur_quality_high)
						),
						selectedIndex = s.blurQuality.coerceIn(0, AppearanceLimits.BLUR_QUALITY_MAX),
						onSelectedIndexChange = vm::setBlurQuality
					)
				}
				UiNote(stringResource(R.string.blur_note))
			}

			// 液态玻璃：Liquid Glass 前端的玻璃卡片底色强度
			item {
				UiSectionTitle(stringResource(R.string.ui_group_glass))
				UiGroup {
					UiSliderRow(
						title = stringResource(R.string.glass_card_intensity),
						summary = stringResource(R.string.appearance_percent_value, s.glassCardIntensity),
						value = s.glassCardIntensity.toFloat().coerceIn(
							AppearanceLimits.GLASS_INTENSITY_MIN.toFloat(),
							AppearanceLimits.GLASS_INTENSITY_MAX.toFloat()
						),
						onValueChange = { vm.setGlassCardIntensity(it.roundToInt()) },
						valueRange = AppearanceLimits.GLASS_INTENSITY_MIN.toFloat()..AppearanceLimits.GLASS_INTENSITY_MAX.toFloat()
					)
				}
				UiNote(stringResource(R.string.glass_note))
			}

			// 启动默认界面：下次冷启动时由 MainViewModel.getStartRoute() 读取
			item {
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
						selectedIndex = s.startScreen.coerceIn(0, 4),
						onSelectedIndexChange = vm::setStartScreen
					)
					UiSwitchRow(
						title = stringResource(R.string.floating_bottom_bar),
						summary = stringResource(R.string.floating_bottom_bar_summary),
						checked = if (UiFrontend.fromId(s.uiFrontend).effective() == UiFrontend.LIQUID_GLASS) {
							true
						} else {
							s.floatingBottomBar
						},
						// Liquid Glass 始终为悬浮底栏；该开关只控制 Miuix 前端
						enabled = UiFrontend.fromId(s.uiFrontend).effective() != UiFrontend.LIQUID_GLASS,
						onCheckedChange = vm::setFloatingBottomBar
					)
					val floatingBarActive = UiFrontend.fromId(s.uiFrontend).effective() == UiFrontend.LIQUID_GLASS ||
						s.floatingBottomBar
					UiSwitchRow(
						title = stringResource(R.string.dock_search_button),
						summary = stringResource(
							if (floatingBarActive) R.string.dock_search_button_summary else R.string.dock_search_button_requires_floating
						),
						checked = floatingBarActive && s.dockSearchButton,
						enabled = floatingBarActive,
						onCheckedChange = vm::setDockSearchButton
					)
					UiDropdownRow(
						title = stringResource(R.string.install_banner_position),
						summary = stringResource(R.string.install_banner_position_summary),
						items = listOf(
							stringResource(R.string.install_banner_position_bottom),
							stringResource(R.string.install_banner_position_top)
						),
						selectedIndex = s.installBannerPosition.coerceIn(
							com.qm.updater.data.ui.InstallBannerPosition.BOTTOM,
							com.qm.updater.data.ui.InstallBannerPosition.MAX
						),
						onSelectedIndexChange = vm::setInstallBannerPosition
					)
				}
			}

			// 更新列表：多来源应用的来源展示方式
			item {
				UiSectionTitle(stringResource(R.string.update_list_group))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.update_sources_always_expanded),
						summary = stringResource(R.string.update_sources_always_expanded_summary),
						checked = s.updateSourcesAlwaysExpanded,
						onCheckedChange = vm::setUpdateSourcesAlwaysExpanded
					)
					UiSwitchRow(
						title = stringResource(R.string.hide_old_update_sources),
						summary = stringResource(R.string.hide_old_update_sources_summary),
						checked = s.hideOldUpdateSources,
						onCheckedChange = vm::setHideOldUpdateSources
					)
					UiSwitchRow(
						title = stringResource(R.string.update_all_button_enabled),
						summary = stringResource(R.string.update_all_button_enabled_summary),
						checked = s.updateAllButtonEnabled,
						onCheckedChange = vm::setUpdateAllButtonEnabled
					)
					UiDropdownRow(
						title = stringResource(R.string.update_all_button_position),
						summary = stringResource(R.string.update_all_button_position_summary),
						items = listOf(
							stringResource(R.string.update_all_position_list_top),
							stringResource(R.string.update_all_position_floating),
							stringResource(R.string.update_all_position_top_bar)
						),
						selectedIndex = s.updateAllButtonPosition.coerceIn(
							com.qm.updater.data.ui.UpdateAllButtonPosition.MIN,
							com.qm.updater.data.ui.UpdateAllButtonPosition.MAX
						),
						enabled = s.updateAllButtonEnabled,
						onSelectedIndexChange = vm::setUpdateAllButtonPosition
					)
				}
				UiNote(stringResource(R.string.update_all_button_note))
			}

			// 界面背景与透明度：两套前端通用（动态壁纸 / 纯色 / 图片 + 图片遮罩 + 卡片不透明度）
			item {
				UiSectionTitle(stringResource(R.string.background_group))
				UiGroup {
					UiDropdownRow(
						title = stringResource(R.string.background_style),
						items = listOf(
							stringResource(R.string.background_style_default),
							stringResource(R.string.background_style_solid),
							stringResource(R.string.background_style_image)
						),
						selectedIndex = s.backgroundStyle.coerceIn(0, 2),
						onSelectedIndexChange = { index ->
							vm.setBackgroundStyle(index)
							if (index == BackgroundStyle.IMAGE && s.backgroundImageUri.isBlank()) {
								runCatching { pickImage.launch(arrayOf("image/*")) }
							}
						}
					)

					if (s.backgroundStyle == BackgroundStyle.SOLID) {
						ColorPickerRow(
							title = stringResource(R.string.background_color_title),
							selectedColor = s.backgroundSolidColor,
							presets = BACKGROUND_COLOR_PRESETS,
							onPick = vm::setBackgroundSolidColor
						)
					}

					if (s.backgroundStyle == BackgroundStyle.IMAGE) {
						UiArrowRow(
							title = stringResource(R.string.background_pick_image),
							summary = s.backgroundImageUri.ifBlank { stringResource(R.string.background_no_image) },
							onClick = { runCatching { pickImage.launch(arrayOf("image/*")) } }
						)
						if (s.backgroundImageUri.isNotBlank()) {
							UiArrowRow(
								title = stringResource(R.string.background_clear_image),
								summary = stringResource(R.string.background_clear_image_summary),
								onClick = {
									vm.setBackgroundImageUri("")
									vm.setBackgroundStyle(BackgroundStyle.DEFAULT)
								}
							)
						}
						UiSliderRow(
							title = stringResource(R.string.background_dim),
							summary = stringResource(R.string.background_dim_value, s.backgroundDim),
							value = s.backgroundDim.toFloat().coerceIn(0f, 100f),
							onValueChange = { vm.setBackgroundDim(it.roundToInt()) },
							valueRange = 0f..100f
						)
					}

					UiSliderRow(
						title = stringResource(R.string.card_opacity),
						summary = stringResource(R.string.card_opacity_value, s.cardOpacity),
						value = s.cardOpacity.toFloat().coerceIn(30f, 100f),
						onValueChange = { vm.setCardOpacity(it.roundToInt()) },
						valueRange = 30f..100f
					)
				}
				UiNote(stringResource(R.string.background_note))
			}

			// 动态壁纸：仅在背景样式为「动态壁纸」时展示 5 种风格与强度/柔化设置
			if (s.backgroundStyle != BackgroundStyle.SOLID && s.backgroundStyle != BackgroundStyle.IMAGE ||
				s.backgroundStyle == BackgroundStyle.IMAGE && s.backgroundImageUri.isBlank()
			) {
				item {
					UiSectionTitle(stringResource(R.string.dynamic_wallpaper_group))
					DynamicWallpaperPicker(
						selected = DynamicWallpaperStyle.normalize(s.backgroundDynamicStyle),
						dark = isDarkTheme(s.theme),
						onSelect = vm::setBackgroundDynamicStyle
					)
					Spacer(Modifier.height(10.dp))
					UiGroup {
						UiSliderRow(
							title = stringResource(R.string.wallpaper_intensity),
							summary = stringResource(R.string.appearance_percent_value, s.wallpaperIntensity),
							value = s.wallpaperIntensity.toFloat().coerceIn(
								AppearanceLimits.WALLPAPER_INTENSITY_MIN.toFloat(),
								AppearanceLimits.WALLPAPER_INTENSITY_MAX.toFloat()
							),
							onValueChange = { vm.setWallpaperIntensity(it.roundToInt()) },
							valueRange = AppearanceLimits.WALLPAPER_INTENSITY_MIN.toFloat()..AppearanceLimits.WALLPAPER_INTENSITY_MAX.toFloat()
						)
						UiSliderRow(
							title = stringResource(R.string.wallpaper_blur_radius),
							summary = stringResource(R.string.wallpaper_softness_value, s.wallpaperBlurRadius),
							value = s.wallpaperBlurRadius.toFloat().coerceIn(
								AppearanceLimits.WALLPAPER_BLUR_MIN.toFloat(),
								AppearanceLimits.WALLPAPER_BLUR_MAX.toFloat()
							),
							onValueChange = { vm.setWallpaperBlurRadius(it.roundToInt()) },
							valueRange = AppearanceLimits.WALLPAPER_BLUR_MIN.toFloat()..AppearanceLimits.WALLPAPER_BLUR_MAX.toFloat()
						)
					}
					UiNote(stringResource(R.string.dynamic_wallpaper_note))
				}
			}
		}
	}
}

/** 动态壁纸的 5 种风格：id 对应 [DynamicWallpaperStyle]，预览为静态相位实时绘制。 */
private data class DynamicWallpaperOption(
	val id: Int,
	val nameRes: Int,
	val descRes: Int
)

private val DYNAMIC_WALLPAPER_OPTIONS = listOf(
	DynamicWallpaperOption(DynamicWallpaperStyle.AURORA, R.string.dynamic_wallpaper_aurora, R.string.dynamic_wallpaper_aurora_desc),
	DynamicWallpaperOption(DynamicWallpaperStyle.NEBULA, R.string.dynamic_wallpaper_nebula, R.string.dynamic_wallpaper_nebula_desc),
	DynamicWallpaperOption(DynamicWallpaperStyle.TIDE, R.string.dynamic_wallpaper_tide, R.string.dynamic_wallpaper_tide_desc),
	DynamicWallpaperOption(DynamicWallpaperStyle.SUNSET, R.string.dynamic_wallpaper_sunset, R.string.dynamic_wallpaper_sunset_desc),
	DynamicWallpaperOption(DynamicWallpaperStyle.BOKEH, R.string.dynamic_wallpaper_bokeh, R.string.dynamic_wallpaper_bokeh_desc)
)

@Composable
private fun DynamicWallpaperPicker(
	selected: Int,
	dark: Boolean,
	onSelect: (Int) -> Unit
) {
	val colors = frontendColors()
	LazyRow(
		modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
		horizontalArrangement = Arrangement.spacedBy(10.dp)
	) {
		items(DYNAMIC_WALLPAPER_OPTIONS, key = { it.id }) { option ->
			val isSelected = selected == option.id
			val shape = RoundedCornerShape(18.dp)
			val borderColor = if (isSelected) colors.primary else colors.divider.copy(alpha = 0.42f)
			Column(
				modifier = Modifier
					.width(150.dp)
					.clip(shape)
					.background(colors.cardContainer.copy(alpha = if (isSelected) 0.96f else 0.80f))
					.border(if (isSelected) 2.dp else 1.dp, borderColor, shape)
					.clickable { onSelect(option.id) }
					.padding(8.dp)
			) {
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.height(90.dp)
						.clip(RoundedCornerShape(12.dp))
				) {
					DynamicWallpaper(
						styleId = option.id,
						dark = dark,
						modifier = Modifier.fillMaxSize(),
						animated = false,
						previewPhase = 0.16f + option.id * 0.19f
					)
					if (isSelected) {
						Box(
							modifier = Modifier
								.align(Alignment.TopEnd)
								.padding(6.dp)
								.size(22.dp)
								.clip(CircleShape)
								.background(colors.primary),
							contentAlignment = Alignment.Center
						) {
							UiIcon(
								imageVector = Icons.Rounded.Check,
								contentDescription = null,
								tint = colors.onPrimary,
								size = 14.dp
							)
						}
					}
				}
				Spacer(Modifier.height(8.dp))
				UiText(
					text = stringResource(option.nameRes),
					style = UiTextStyle.Label,
					color = if (isSelected) colors.primary else colors.onCardContainer,
					maxLines = 1
				)
				Spacer(Modifier.height(2.dp))
				UiText(
					text = stringResource(option.descRes),
					style = UiTextStyle.Tiny,
					color = colors.secondaryText,
					maxLines = 1
				)
			}
		}
	}
}

/** 主题强调色预设：HyperOS 品牌蓝（默认）+ 常用色相 + 灰阶。 */
private val ACCENT_COLOR_PRESETS = listOf(
	AppearanceLimits.ACCENT_COLOR_DEFAULT,
	0xFF2196F3.toInt(), 0xFF00BCD4.toInt(), 0xFF009688.toInt(), 0xFF4CAF50.toInt(),
	0xFF8BC34A.toInt(), 0xFF7C4DFF.toInt(), 0xFF9C27B0.toInt(), 0xFFE91E63.toInt(),
	0xFFFF5722.toInt(), 0xFFFF9800.toInt(), 0xFFFFC107.toInt(), 0xFF3F51B5.toInt(),
	0xFF607D8B.toInt(), 0xFF9E9E9E.toInt(), 0xFF37474F.toInt()
)

/** 纯色背景预设色板（覆盖深色 / 浅色主题常用底色）+ 自定义 #RRGGBB / #AARRGGBB 输入。 */
private val BACKGROUND_COLOR_PRESETS = listOf(
	0xFF0F172A.toInt(), 0xFF111827.toInt(), 0xFF1E293B.toInt(), 0xFF312E81.toInt(),
	0xFF3B0764.toInt(), 0xFF0B2027.toInt(), 0xFF000000.toInt(), 0xFF334155.toInt(),
	0xFFF8FAFC.toInt(), 0xFFFEF3C7.toInt(), 0xFFE0F2FE.toInt(), 0xFFEDE9FE.toInt(),
	0xFFDCFCE7.toInt(), 0xFFFCE7F3.toInt(), 0xFFFFFFFF.toInt()
)

@Composable
private fun ColorPickerRow(
	title: String,
	selectedColor: Int,
	presets: List<Int>,
	onPick: (Int) -> Unit
) {
	val colors = frontendColors()
	var hex by remember(selectedColor) { mutableStateOf("#%06X".format(selectedColor and 0xFFFFFF)) }
	var invalid by remember(selectedColor) { mutableStateOf(false) }

	Column(
		modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp)
	) {
		UiText(text = title, style = UiTextStyle.Body)
		LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			items(presets) { argb ->
				val selected = (selectedColor and 0xFFFFFF) == (argb and 0xFFFFFF)
				Box(
					modifier = Modifier
						.size(34.dp)
						.clip(CircleShape)
						.background(Color(argb))
						.border(
							width = if (selected) 2.dp else 1.dp,
							color = if (selected) colors.primary else colors.divider,
							shape = CircleShape
						)
						.clickable {
							invalid = false
							onPick(argb)
						}
				)
			}
		}
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(8.dp)
		) {
			UiTextField(
				value = hex,
				onValueChange = { hex = it; invalid = false },
				modifier = Modifier.weight(1f),
				label = stringResource(R.string.background_color_custom)
			)
			UiTextButton(
				text = stringResource(R.string.background_color_apply),
				onClick = {
					val parsed = parseHexColor(hex)
					if (parsed == null) {
						invalid = true
					} else {
						invalid = false
						onPick(parsed)
					}
				}
			)
		}
		if (invalid) {
			UiText(
				text = stringResource(R.string.background_color_invalid),
				style = UiTextStyle.Tiny,
				color = colors.error
			)
		}
	}
}

/** 解析 #RRGGBB 或 #AARRGGBB；格式非法返回 null。 */
private fun parseHexColor(text: String): Int? {
	val raw = text.trim().removePrefix("#")
	if (raw.length != 6 && raw.length != 8) return null
	if (!raw.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
	val value = raw.toLong(16).toInt()
	return if (raw.length == 6) (0xFF000000.toInt() or value) else value
}

/**
 * 界面风格选择：并排对比卡片 + 手绘风格预览 + 弹性选中反馈。
 *
 * 设计目标：
 *  - 把两套前端最核心的材质差异（HyperOS 实体卡片 / Liquid Glass 折射玻璃）直接画成
 *    微型界面预览，用户不用点进去才知道区别；
 *  - 选中态由边框、微抬升、缩放、勾选徽标共同表达，切换时使用弹簧动画，避免列表行的单调；
 *  - 仍复用 [UiCard]，因此两套前端下卡片的材质与设置页其余内容保持一致。
 */
@Composable
internal fun FrontendStyleSelector(
	selected: UiFrontend,
	onSelect: (UiFrontend) -> Unit,
	modifier: Modifier = Modifier
) {
	val active = selected.effective()
	Row(
		modifier = modifier.height(IntrinsicSize.Max),
		horizontalArrangement = Arrangement.spacedBy(10.dp)
	) {
		UiFrontend.entries.forEach { frontend ->
			FrontendStyleCard(
				frontend = frontend,
				selected = active == frontend,
				supported = frontend.supported,
				onSelect = { onSelect(frontend) },
				modifier = Modifier
					.weight(1f)
					.fillMaxHeight()
			)
		}
	}
}

@Composable
private fun FrontendStyleCard(
	frontend: UiFrontend,
	selected: Boolean,
	supported: Boolean,
	onSelect: () -> Unit,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val title = when (frontend) {
		UiFrontend.MIUIX -> stringResource(R.string.ui_frontend_miuix_title)
		UiFrontend.LIQUID_GLASS -> stringResource(R.string.ui_frontend_glass_title)
	}
	val summary = when (frontend) {
		UiFrontend.MIUIX -> stringResource(R.string.ui_frontend_miuix_summary)
		UiFrontend.LIQUID_GLASS -> stringResource(R.string.ui_frontend_glass_summary)
	}
	val currentLabel = stringResource(R.string.ui_frontend_current)
	val interaction = remember { MutableInteractionSource() }
	val pressed by interaction.collectIsPressedAsState()
	val selection by animateFloatAsState(
		targetValue = if (selected) 1f else 0f,
		animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
		label = "frontendCardSelection"
	)
	val pressScale by animateFloatAsState(
		targetValue = if (pressed && supported) 0.96f else 1f,
		animationSpec = spring(dampingRatio = 0.72f, stiffness = 650f),
		label = "frontendCardPress"
	)
	val badgeScale by animateFloatAsState(
		targetValue = if (selected) 1f else 0.55f,
		animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f),
		label = "frontendCardBadgeScale"
	)
	val badgeAlpha by animateFloatAsState(
		targetValue = if (selected) 1f else 0f,
		animationSpec = spring(dampingRatio = 0.9f, stiffness = 500f),
		label = "frontendCardBadgeAlpha"
	)

	val shape = RoundedCornerShape(24.dp)
	val borderColor = lerp(colors.divider.copy(alpha = 0.55f), colors.primary, selection)
	val borderWidth = 1.dp + 0.5.dp * selection
	val cardScale = pressScale * (0.985f + 0.015f * selection)
	val cardAlpha = if (supported) 1f else 0.55f

	Box(
		modifier = modifier
			.graphicsLayer {
				scaleX = cardScale
				scaleY = cardScale
				alpha = cardAlpha
			}
			.shadow(
				elevation = 1.dp + 8.dp * selection,
				shape = shape,
				ambientColor = colors.primary.copy(alpha = 0.28f * selection),
				spotColor = colors.primary.copy(alpha = 0.34f * selection)
			)
			.clip(shape)
			.clickable(
				interactionSource = interaction,
				indication = null,
				enabled = supported,
				onClickLabel = title,
				role = Role.RadioButton,
				onClick = onSelect
			)
			.semantics { this.selected = selected }
	) {
		UiCard(
			modifier = Modifier
				.fillMaxWidth()
				.fillMaxHeight(),
			contentPadding = PaddingValues(10.dp)
		) {
			Box(
				modifier = Modifier
					.fillMaxWidth()
					.height(104.dp)
					.clip(RoundedCornerShape(17.dp))
			) {
				FrontendStylePreview(
					frontend = frontend,
					modifier = Modifier.fillMaxSize()
				)
				if (!supported) {
					Box(
						modifier = Modifier
							.matchParentSize()
							.background(Color.Black.copy(alpha = 0.34f)),
						contentAlignment = Alignment.Center
					) {
						Box(
							modifier = Modifier
								.size(34.dp)
								.clip(CircleShape)
								.background(Color.White.copy(alpha = 0.18f)),
							contentAlignment = Alignment.Center
						) {
							UiIcon(
								imageVector = Icons.Rounded.Lock,
								contentDescription = stringResource(R.string.ui_frontend_unsupported),
								tint = Color.White,
								size = 17.dp
							)
						}
					}
				}
				if (badgeAlpha > 0.01f) {
					Box(
						modifier = Modifier
							.align(Alignment.TopEnd)
							.padding(8.dp)
							.size(24.dp)
							.graphicsLayer {
								alpha = badgeAlpha
								scaleX = badgeScale
								scaleY = badgeScale
							}
							.shadow(4.dp, CircleShape)
							.clip(CircleShape)
							.background(colors.primary)
							.border(1.5.dp, Color.White.copy(alpha = 0.86f), CircleShape),
						contentAlignment = Alignment.Center
					) {
						UiIcon(
							imageVector = Icons.Rounded.Check,
							contentDescription = currentLabel,
							tint = colors.onPrimary,
							size = 14.dp
						)
					}
				}
			}
			Spacer(Modifier.height(9.dp))
			UiText(
				text = title,
				style = UiTextStyle.Sub,
				color = if (selected) colors.primary else colors.onSurface,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			Spacer(Modifier.height(3.dp))
			UiText(
				text = summary,
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				maxLines = 4,
				overflow = TextOverflow.Ellipsis
			)
		}
		// 选中描边覆盖在卡片最上层，避免被卡片材质遮挡。
		Box(
			modifier = Modifier
				.matchParentSize()
				.clip(shape)
				.border(borderWidth, borderColor, shape)
		)
	}
}

@Composable
private fun FrontendStylePreview(frontend: UiFrontend, modifier: Modifier = Modifier) {
	val colors = frontendColors()
	val dark = colors.background.luminance() < 0.5f
	val accent = colors.primary
	Canvas(modifier = modifier) {
		when (frontend) {
			UiFrontend.MIUIX -> drawMiuixStylePreview(dark, accent)
			UiFrontend.LIQUID_GLASS -> drawGlassStylePreview(dark, accent)
		}
	}
}

/** Miuix / HyperOS：浅色底、实体圆角卡片、强调色胶囊开关与悬浮胶囊底栏。 */
private fun DrawScope.drawMiuixStylePreview(dark: Boolean, accent: Color) {
	val w = size.width
	val h = size.height
	val bgTop = if (dark) Color(0xFF19191C) else Color(0xFFF7F8FB)
	val bgBottom = if (dark) Color(0xFF0F0F12) else Color(0xFFEBEDF2)
	drawRect(
		brush = Brush.linearGradient(
			colors = listOf(bgTop, bgBottom),
			start = Offset.Zero,
			end = Offset(w, h)
		)
	)
	drawCircle(
		brush = Brush.radialGradient(
			colors = listOf(accent.copy(alpha = if (dark) 0.20f else 0.14f), Color.Transparent),
			center = Offset(w * 0.10f, h * 0.04f),
			radius = w * 0.62f
		),
		radius = w * 0.62f,
		center = Offset(w * 0.10f, h * 0.04f)
	)

	val card = if (dark) Color(0xFF252529) else Color.White
	val cardBorder = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
	val subtle = if (dark) Color.White.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.14f)
	val strong = if (dark) Color.White.copy(alpha = 0.74f) else Color.Black.copy(alpha = 0.72f)
	val strokeWidth = w * 0.007f

	// 顶部标题占位
	drawRoundRect(
		color = strong,
		topLeft = Offset(w * 0.08f, h * 0.085f),
		size = Size(w * 0.27f, h * 0.034f),
		cornerRadius = CornerRadius(h * 0.017f, h * 0.017f)
	)
	drawRoundRect(
		color = subtle,
		topLeft = Offset(w * 0.38f, h * 0.091f),
		size = Size(w * 0.16f, h * 0.024f),
		cornerRadius = CornerRadius(h * 0.012f, h * 0.012f)
	)

	// 主列表卡片
	val cx = w * 0.07f
	val cy = h * 0.19f
	val cw = w * 0.86f
	val ch = h * 0.50f
	val cardRadius = CornerRadius(h * 0.09f, h * 0.09f)
	drawRoundRect(
		color = card,
		topLeft = Offset(cx, cy),
		size = Size(cw, ch),
		cornerRadius = cardRadius
	)
	drawRoundRect(
		color = cardBorder,
		topLeft = Offset(cx, cy),
		size = Size(cw, ch),
		cornerRadius = cardRadius,
		style = Stroke(width = strokeWidth)
	)

	val iconSize = ch * 0.22f
	val lineHeights = listOf(0.34f, 0.43f, 0.29f)
	for (i in 0..2) {
		val rowCenter = cy + ch * (0.20f + i * 0.30f)
		val iconLeft = cx + cw * 0.075f
		drawRoundRect(
			color = if (i == 0) accent.copy(alpha = 0.90f) else subtle,
			topLeft = Offset(iconLeft, rowCenter - iconSize / 2f),
			size = Size(iconSize, iconSize),
			cornerRadius = CornerRadius(iconSize * 0.28f, iconSize * 0.28f)
		)
		val textLeft = iconLeft + iconSize + cw * 0.055f
		val lineHeight = iconSize * 0.20f
		drawRoundRect(
			color = strong.copy(alpha = if (i == 0) 0.92f else 0.68f),
			topLeft = Offset(textLeft, rowCenter - iconSize * 0.28f),
			size = Size(cw * lineHeights[i], lineHeight),
			cornerRadius = CornerRadius(lineHeight / 2f, lineHeight / 2f)
		)
		drawRoundRect(
			color = subtle,
			topLeft = Offset(textLeft, rowCenter + iconSize * 0.05f),
			size = Size(cw * lineHeights[i] * 0.62f, lineHeight * 0.82f),
			cornerRadius = CornerRadius(lineHeight / 2f, lineHeight / 2f)
		)

		val pillWidth = cw * 0.15f
		val pillHeight = iconSize * 0.56f
		val pillLeft = cx + cw * 0.925f - pillWidth
		val pillTop = rowCenter - pillHeight / 2f
		drawRoundRect(
			color = when (i) {
				0 -> accent.copy(alpha = 0.92f)
				1 -> subtle
				else -> accent.copy(alpha = 0.32f)
			},
			topLeft = Offset(pillLeft, pillTop),
			size = Size(pillWidth, pillHeight),
			cornerRadius = CornerRadius(pillHeight / 2f, pillHeight / 2f)
		)
		if (i == 0) {
			drawCircle(
				color = Color.White.copy(alpha = 0.92f),
				radius = pillHeight * 0.34f,
				center = Offset(pillLeft + pillWidth - pillHeight * 0.5f, pillTop + pillHeight / 2f)
			)
		}
	}

	// 底部悬浮胶囊底栏
	val dockWidth = w * 0.62f
	val dockHeight = h * 0.155f
	val dockLeft = (w - dockWidth) / 2f
	val dockTop = h * 0.79f
	val dockRadius = CornerRadius(dockHeight / 2f, dockHeight / 2f)
	drawRoundRect(
		color = card,
		topLeft = Offset(dockLeft, dockTop),
		size = Size(dockWidth, dockHeight),
		cornerRadius = dockRadius
	)
	drawRoundRect(
		color = cardBorder,
		topLeft = Offset(dockLeft, dockTop),
		size = Size(dockWidth, dockHeight),
		cornerRadius = dockRadius,
		style = Stroke(width = strokeWidth)
	)
	val slotWidth = dockWidth / 3f
	drawRoundRect(
		color = accent.copy(alpha = if (dark) 0.24f else 0.14f),
		topLeft = Offset(dockLeft + slotWidth * 0.18f, dockTop + dockHeight * 0.18f),
		size = Size(slotWidth * 0.64f, dockHeight * 0.64f),
		cornerRadius = CornerRadius(dockHeight / 2f, dockHeight / 2f)
	)
	drawCircle(
		color = accent,
		radius = dockHeight * 0.13f,
		center = Offset(dockLeft + slotWidth * 0.50f, dockTop + dockHeight * 0.50f)
	)
	for (i in 1..2) {
		drawCircle(
			color = strong.copy(alpha = 0.52f),
			radius = dockHeight * 0.11f,
			center = Offset(dockLeft + slotWidth * (0.50f + i), dockTop + dockHeight * 0.50f)
		)
	}
}

/** Liquid Glass：彩色流体背景、半透明高光玻璃卡片与描边玻璃胶囊底栏。 */
private fun DrawScope.drawGlassStylePreview(dark: Boolean, accent: Color) {
	val w = size.width
	val h = size.height
	val c1 = if (dark) Color(0xFF3A4DDA) else Color(0xFF76A9FF)
	val c2 = if (dark) Color(0xFF8448D4) else Color(0xFFC28BFF)
	val c3 = if (dark) Color(0xFFBC4782) else Color(0xFFFF9CC4)
	val c4 = if (dark) Color(0xFF147B86) else Color(0xFF68E0D0)
	drawRect(
		brush = Brush.linearGradient(
			colors = listOf(c1, c2, c3),
			start = Offset(0f, h),
			end = Offset(w, 0f)
		)
	)
	drawCircle(
		brush = Brush.radialGradient(
			colors = listOf(c4.copy(alpha = 0.86f), Color.Transparent),
			center = Offset(w * 0.78f, h * 0.12f),
			radius = w * 0.62f
		),
		radius = w * 0.62f,
		center = Offset(w * 0.78f, h * 0.12f)
	)
	drawCircle(
		brush = Brush.radialGradient(
			colors = listOf(Color.White.copy(alpha = 0.42f), Color.Transparent),
			center = Offset(w * 0.18f, h * 0.82f),
			radius = w * 0.52f
		),
		radius = w * 0.52f,
		center = Offset(w * 0.18f, h * 0.82f)
	)

	val glassFill = Color.White.copy(alpha = if (dark) 0.20f else 0.30f)
	val glassHighlight = Color.White.copy(alpha = if (dark) 0.38f else 0.62f)
	val glassStroke = Color.White.copy(alpha = if (dark) 0.38f else 0.66f)
	val strong = Color.White.copy(alpha = if (dark) 0.78f else 0.88f)
	val subtle = Color.White.copy(alpha = if (dark) 0.30f else 0.42f)
	val strokeWidth = w * 0.008f

	// 顶部标题占位
	drawRoundRect(
		color = strong,
		topLeft = Offset(w * 0.08f, h * 0.085f),
		size = Size(w * 0.27f, h * 0.034f),
		cornerRadius = CornerRadius(h * 0.017f, h * 0.017f)
	)
	drawRoundRect(
		color = subtle,
		topLeft = Offset(w * 0.38f, h * 0.091f),
		size = Size(w * 0.16f, h * 0.024f),
		cornerRadius = CornerRadius(h * 0.012f, h * 0.012f)
	)

	// 主玻璃卡片
	val cx = w * 0.07f
	val cy = h * 0.19f
	val cw = w * 0.86f
	val ch = h * 0.50f
	val cardRadius = CornerRadius(h * 0.10f, h * 0.10f)
	drawRoundRect(
		brush = Brush.linearGradient(
			colors = listOf(glassFill, glassHighlight.copy(alpha = glassFill.alpha * 0.55f)),
			start = Offset(cx, cy),
			end = Offset(cx + cw, cy + ch)
		),
		topLeft = Offset(cx, cy),
		size = Size(cw, ch),
		cornerRadius = cardRadius
	)
	drawRoundRect(
		color = glassStroke,
		topLeft = Offset(cx, cy),
		size = Size(cw, ch),
		cornerRadius = cardRadius,
		style = Stroke(width = strokeWidth)
	)
	drawLine(
		color = Color.White.copy(alpha = 0.52f),
		start = Offset(cx + cw * 0.08f, cy + ch * 0.10f),
		end = Offset(cx + cw * 0.40f, cy + ch * 0.10f),
		strokeWidth = w * 0.008f,
		cap = StrokeCap.Round
	)

	val iconSize = ch * 0.22f
	val lineHeights = listOf(0.34f, 0.43f, 0.29f)
	for (i in 0..2) {
		val rowCenter = cy + ch * (0.20f + i * 0.30f)
		val iconLeft = cx + cw * 0.075f
		drawRoundRect(
			color = if (i == 0) accent.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.22f),
			topLeft = Offset(iconLeft, rowCenter - iconSize / 2f),
			size = Size(iconSize, iconSize),
			cornerRadius = CornerRadius(iconSize * 0.28f, iconSize * 0.28f)
		)
		val textLeft = iconLeft + iconSize + cw * 0.055f
		val lineHeight = iconSize * 0.20f
		drawRoundRect(
			color = strong.copy(alpha = if (i == 0) 0.94f else 0.72f),
			topLeft = Offset(textLeft, rowCenter - iconSize * 0.28f),
			size = Size(cw * lineHeights[i], lineHeight),
			cornerRadius = CornerRadius(lineHeight / 2f, lineHeight / 2f)
		)
		drawRoundRect(
			color = subtle,
			topLeft = Offset(textLeft, rowCenter + iconSize * 0.05f),
			size = Size(cw * lineHeights[i] * 0.62f, lineHeight * 0.82f),
			cornerRadius = CornerRadius(lineHeight / 2f, lineHeight / 2f)
		)

		val pillWidth = cw * 0.15f
		val pillHeight = iconSize * 0.56f
		val pillLeft = cx + cw * 0.925f - pillWidth
		val pillTop = rowCenter - pillHeight / 2f
		val pillRadius = CornerRadius(pillHeight / 2f, pillHeight / 2f)
		drawRoundRect(
			color = if (i == 0) accent.copy(alpha = 0.86f) else Color.White.copy(alpha = 0.16f),
			topLeft = Offset(pillLeft, pillTop),
			size = Size(pillWidth, pillHeight),
			cornerRadius = pillRadius
		)
		if (i != 0) {
			drawRoundRect(
				color = Color.White.copy(alpha = 0.26f),
				topLeft = Offset(pillLeft, pillTop),
				size = Size(pillWidth, pillHeight),
				cornerRadius = pillRadius,
				style = Stroke(width = w * 0.006f)
			)
		} else {
			drawCircle(
				color = Color.White.copy(alpha = 0.94f),
				radius = pillHeight * 0.34f,
				center = Offset(pillLeft + pillWidth - pillHeight * 0.5f, pillTop + pillHeight / 2f)
			)
		}
	}

	// 底部悬浮玻璃胶囊
	val dockWidth = w * 0.64f
	val dockHeight = h * 0.155f
	val dockLeft = (w - dockWidth) / 2f
	val dockTop = h * 0.79f
	val dockRadius = CornerRadius(dockHeight / 2f, dockHeight / 2f)
	drawRoundRect(
		brush = Brush.linearGradient(
			colors = listOf(
				Color.White.copy(alpha = if (dark) 0.30f else 0.40f),
				Color.White.copy(alpha = if (dark) 0.12f else 0.18f)
			),
			start = Offset(dockLeft, dockTop),
			end = Offset(dockLeft + dockWidth, dockTop + dockHeight)
		),
		topLeft = Offset(dockLeft, dockTop),
		size = Size(dockWidth, dockHeight),
		cornerRadius = dockRadius
	)
	drawRoundRect(
		color = glassStroke,
		topLeft = Offset(dockLeft, dockTop),
		size = Size(dockWidth, dockHeight),
		cornerRadius = dockRadius,
		style = Stroke(width = strokeWidth)
	)
	val slotWidth = dockWidth / 3f
	drawRoundRect(
		color = Color.White.copy(alpha = 0.16f),
		topLeft = Offset(dockLeft + slotWidth * 0.18f, dockTop + dockHeight * 0.18f),
		size = Size(slotWidth * 0.64f, dockHeight * 0.64f),
		cornerRadius = CornerRadius(dockHeight / 2f, dockHeight / 2f)
	)
	drawCircle(
		color = accent,
		radius = dockHeight * 0.13f,
		center = Offset(dockLeft + slotWidth * 0.50f, dockTop + dockHeight * 0.50f)
	)
	for (i in 1..2) {
		drawCircle(
			color = Color.White.copy(alpha = 0.62f),
			radius = dockHeight * 0.11f,
			center = Offset(dockLeft + slotWidth * (0.50f + i), dockTop + dockHeight * 0.50f)
		)
	}

	// 右上角斜向高光，强调玻璃折射感
	drawLine(
		color = Color.White.copy(alpha = 0.34f),
		start = Offset(w * 0.84f, h * 0.04f),
		end = Offset(w * 0.97f, h * 0.16f),
		strokeWidth = w * 0.018f,
		cap = StrokeCap.Round
	)
}

/**
 * 定时检查。
 *
 * 通知权限仍然只在开关打开的瞬间申请 —— 上游在冷启动就申请，
 * 会直接把用户甩到系统设置页，反而更容易被拒绝。
 */
@Composable
fun AlarmSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
	val s = vm.state().collectAsStateWithLifecycle().value
	val context = LocalContext.current
	val notificationPermission = rememberLauncherForActivityResult(
		ActivityResultContracts.RequestPermission()
	) {}
	// 后台任务完成时页面可能仍在前台：轮询刷新「上次运行」统计，让「立即运行」的结果自动出现。
	LaunchedEffect(Unit) {
		while (isActive) {
			vm.refreshAlarmStats()
			delay(2000)
		}
	}

	val lastRunText = remember(s.lastAlarmRunAt, s.lastAlarmFound, s.lastAlarmDownloaded, s.lastAlarmInstalled, s.lastAlarmFailed, s.lastAlarmMessage) {
		if (s.lastAlarmRunAt <= 0L) {
			context.getString(R.string.alarm_never_run)
		} else {
			val time = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
				.format(java.util.Date(s.lastAlarmRunAt))
			val base = context.getString(
				R.string.alarm_last_run,
				time,
				s.lastAlarmFound,
				s.lastAlarmDownloaded,
				s.lastAlarmInstalled
			)
			val withFailed = if (s.lastAlarmFailed > 0) {
				base + context.getString(R.string.alarm_last_run_failed_suffix, s.lastAlarmFailed)
			} else {
				base
			}
			withFailed + if (s.lastAlarmMessage.isNotBlank()) "\n" + s.lastAlarmMessage else ""
		}
	}

	SettingsSubPage(title = stringResource(R.string.settings_alarm), onBack = onBack) { pad ->
		LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
			item {
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.settings_alarm),
						summary = stringResource(R.string.alarm_switch_summary),
						checked = s.enableAlarm,
						onCheckedChange = { enabled ->
							if (enabled &&
								Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
								ContextCompat.checkSelfPermission(
									context,
									Manifest.permission.POST_NOTIFICATIONS
								) != PackageManager.PERMISSION_GRANTED
							) {
								notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
							}
							vm.setEnableAlarm(enabled)
						}
					)
					UiDropdownRow(
						title = stringResource(R.string.frequency),
						items = listOf(
							stringResource(R.string.settings_alarm_daily),
							stringResource(R.string.settings_alarm_3day),
							stringResource(R.string.settings_alarm_weekly)
						),
						selectedIndex = s.alarmFrequency.coerceIn(0, 2),
						enabled = s.enableAlarm,
						onSelectedIndexChange = { vm.setAlarmFrequency(it) }
					)
					UiSliderRow(
						value = s.alarmHour.toFloat(),
						onValueChange = { vm.setAlarmHour(it.toInt()) },
						title = stringResource(R.string.settings_hour),
						summary = "${s.alarmHour}:00",
						valueRange = 0f..23f,
						steps = 22,
						enabled = s.enableAlarm
					)
					UiDropdownRow(
						title = stringResource(R.string.alarm_action),
						summary = stringResource(R.string.alarm_action_summary),
						items = listOf(
							stringResource(R.string.alarm_action_notify),
							stringResource(R.string.alarm_action_download),
							stringResource(R.string.alarm_action_install)
						),
						selectedIndex = s.alarmAction.coerceIn(0, 2),
						enabled = s.enableAlarm,
						onSelectedIndexChange = { vm.setAlarmAction(it) }
					)
				}
			}

			item {
				UiSectionTitle(stringResource(R.string.alarm_section_conditions))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.alarm_wifi_only),
						summary = stringResource(R.string.alarm_wifi_only_summary),
						checked = s.alarmWifiOnly,
						enabled = s.enableAlarm,
						onCheckedChange = { vm.setAlarmWifiOnly(it) }
					)
					UiSwitchRow(
						title = stringResource(R.string.alarm_charging_only),
						summary = stringResource(R.string.alarm_charging_only_summary),
						checked = s.alarmChargingOnly,
						enabled = s.enableAlarm,
						onCheckedChange = { vm.setAlarmChargingOnly(it) }
					)
				}
			}

			item {
				UiSectionTitle(stringResource(R.string.alarm_section_run))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.alarm_run_now),
						summary = stringResource(R.string.alarm_run_now_summary),
						onClick = { vm.runAlarmNow() }
					)
				}
			}

			item {
				UiNote(lastRunText)
			}
			item {
				UiNote(stringResource(R.string.alarm_action_note))
			}
		}
	}
}
