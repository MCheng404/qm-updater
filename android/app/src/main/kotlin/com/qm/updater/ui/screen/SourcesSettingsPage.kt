package com.qm.updater.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.official.OfficialSitePresets
import com.qm.updater.data.official.parseOfficialCustomSites
import com.qm.updater.data.ui.BuiltInSource
import com.qm.updater.data.ui.SourceCategory
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiDropdownRow
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.play.PlayRegions
import com.qm.updater.viewmodel.SettingsViewModel
import java.util.Locale

/**
 * 更新来源。
 *
 * 开关按「国内 / 国外」分成两张卡，并单独提供「官网直链」管理区：
 * - 内置主动适配：微信、哔哩哔哩、QQ、QQ 音乐、网易云音乐、腾讯视频、爱奇艺、百度地图、支付宝、斗鱼、WPS、迅雷；
 * - 支持添加自定义官网（名称 / 包名可留空 / 官网地址），通用解析器会自动查找页面中的 APK 直链，
 *   下载完成后再由安装流程回填真实的包名、版本与签名。
 */
@Composable
fun SourcesSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
	val s = vm.state().collectAsStateWithLifecycle().value

	SettingsSubPage(title = stringResource(R.string.settings_sources), onBack = onBack) { pad ->
		LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
			SourceCategory.entries.forEach { category ->
				item(key = "sources-${category.name}") {
					UiSectionTitle(stringResource(category.titleRes))
					UiGroup {
						BuiltInSource.entries
							.filter { it.category == category }
							.forEach { source ->
								UiSwitchRow(
									title = stringResource(source.titleRes),
									summary = source.summaryRes?.let { stringResource(it) },
									checked = source.isEnabled(s),
									onCheckedChange = { vm.setSourceEnabled(source, it) }
								)
							}
					}
				}
			}

			if (s.usePlay) {
				item(key = "play-settings") {
					val codes = PlayRegions.selectableCodes
					val displayLocale = Locale.getDefault()
					val autoLabel = stringResource(R.string.play_region_auto)
					val labels = codes.map { code ->
						if (code.isEmpty()) autoLabel else PlayRegions.countryName(code, displayLocale)
					}
					UiSectionTitle(stringResource(R.string.play_settings_group))
					UiGroup {
						UiDropdownRow(
							title = stringResource(R.string.play_region),
							summary = stringResource(R.string.play_region_summary),
							items = labels,
							selectedIndex = codes.indexOf(PlayRegions.normalize(s.playRegion)).coerceAtLeast(0),
							onSelectedIndexChange = { index -> vm.setPlayRegion(codes.getOrElse(index) { "" }) }
						)
					}
					UiNote(stringResource(R.string.play_region_note))
				}
			}

			item {
				val customSites = parseOfficialCustomSites(s.officialCustomSites)
				val removeHint = stringResource(R.string.official_site_remove_hint)
				val builtinNames = OfficialSitePresets.all.map { site ->
					if (site.displayNameRes != 0) stringResource(site.displayNameRes) else site.displayName
				}.joinToString(" · ")
				UiSectionTitle(stringResource(R.string.official_sites_group))
				UiNote(stringResource(R.string.official_sites_presets_note))
				UiNote(
					stringResource(
						R.string.official_sites_presets_builtin,
						builtinNames
					)
				)
				if (customSites.isNotEmpty()) {
					UiSectionTitle(stringResource(R.string.official_sites_custom_group))
					UiGroup {
						customSites.forEach { site ->
							val summary = buildString {
								append(site.url)
								if (site.packageName.isNotBlank()) append(" · ").append(site.packageName)
								append(" · ").append(removeHint)
							}
							UiArrowRow(
								title = site.displayName,
								summary = summary,
								onClick = { vm.removeOfficialCustomSite(site.url) }
							)
						}
					}
				}
				UiSectionTitle(stringResource(R.string.official_sites_add_group))
				UiGroup {
					OfficialSiteAddForm { name, packageName, url ->
						vm.addOfficialCustomSite(name, packageName, url)
					}
				}
				UiNote(stringResource(R.string.official_sites_note))
			}
		}
	}
}

@Composable
private fun OfficialSiteAddForm(onAdd: (String, String, String) -> Boolean) {
	var name by rememberSaveable { mutableStateOf("") }
	var packageName by rememberSaveable { mutableStateOf("") }
	var url by rememberSaveable { mutableStateOf("") }
	var invalid by rememberSaveable { mutableStateOf(false) }
	val colors = frontendColors()

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 14.dp, vertical = 10.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp)
	) {
		UiTextField(
			value = url,
			onValueChange = { url = it; invalid = false },
			label = stringResource(R.string.official_site_url),
			modifier = Modifier.fillMaxWidth()
		)
		UiTextField(
			value = name,
			onValueChange = { name = it },
			label = stringResource(R.string.official_site_name),
			modifier = Modifier.fillMaxWidth()
		)
		UiTextField(
			value = packageName,
			onValueChange = { packageName = it },
			label = stringResource(R.string.official_site_package),
			modifier = Modifier.fillMaxWidth()
		)
		if (invalid) {
			UiText(
				text = stringResource(R.string.official_site_invalid_url),
				style = UiTextStyle.Tiny,
				color = colors.error
			)
		}
		UiTextButton(
			text = stringResource(R.string.official_site_add),
			onClick = {
				if (url.isBlank()) {
					invalid = true
				} else if (onAdd(name, packageName, url)) {
					name = ""
					packageName = ""
					url = ""
					invalid = false
				} else {
					invalid = true
				}
			}
		)
	}
}
