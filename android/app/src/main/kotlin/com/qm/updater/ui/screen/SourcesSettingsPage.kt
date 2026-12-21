package com.qm.updater.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.official.OfficialSite
import com.qm.updater.data.official.OfficialSitePresets
import com.qm.updater.data.official.parseOfficialCustomSites
import com.qm.updater.data.ui.BuiltInSource
import com.qm.updater.data.ui.SourceCategory
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDropdownRow
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiInlineIconButton
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.frontendColors
import io.github.neoruaa.glasmio.core.LocalGlassColors
import com.qm.updater.util.play.PlayRegions
import com.qm.updater.viewmodel.SettingsViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 更新来源。
 *
 * 开关按「国内 / 国外」分成两张卡，并单独提供「官网直链」管理区：
 * - 内置主动适配：微信、哔哩哔哩、QQ、QQ 音乐、网易云音乐、腾讯视频、爱奇艺、百度地图、支付宝、斗鱼、WPS、迅雷、抖音、美团、高德、酷安、通义、元宝、TIM、DeepSeek、淘宝等；
 * - 自定义官网以独立卡片呈现（名称 / 官网地址 / 包名），删除走独立图标按钮避免误触；
 * - 添加表单使用独立卡片 + 主按钮 + 错误提示，通用解析器会自动查找页面中的 APK 直链，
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

			if (s.useGitHub) {
				item(key = "github-settings") {
					UiSectionTitle(stringResource(R.string.github_settings_group))
					UiGroup {
						UiSwitchRow(
							title = stringResource(R.string.github_use_releases),
							summary = stringResource(R.string.github_use_releases_summary),
							checked = s.githubUseReleases,
							onCheckedChange = vm::setGithubUseReleases
						)
						UiSwitchRow(
							title = stringResource(R.string.github_use_workflows),
							summary = stringResource(R.string.github_use_workflows_summary),
							checked = s.githubUseWorkflows,
							onCheckedChange = vm::setGithubUseWorkflows
						)
					}
					UiNote(
						stringResource(
							if (s.githubUseReleases || s.githubUseWorkflows) R.string.github_channels_note
							else R.string.github_channels_disabled_note
						)
					)
				}
			}
			if (s.useGitHub || s.searchUseGitHub) {
				item(key = "github-token") {
					val tokenColors = frontendColors()
					UiSectionTitle(stringResource(R.string.github_token_title))
					UiGroup {
						var tokenInput by remember(s.githubToken) { mutableStateOf(s.githubToken) }
						UiTextField(
							value = tokenInput,
							onValueChange = { tokenInput = it },
							label = stringResource(R.string.github_token_hint),
							modifier = Modifier
								.fillMaxWidth()
								.padding(horizontal = 12.dp, vertical = 4.dp)
						)
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.padding(horizontal = 12.dp, vertical = 6.dp),
							horizontalArrangement = Arrangement.spacedBy(8.dp)
						) {
							UiButton(
								onClick = { vm.setGithubToken(tokenInput.trim()) },
								modifier = Modifier.weight(1f)
							) {
								UiText(
									text = stringResource(R.string.github_token_save),
									style = UiTextStyle.Label,
									color = tokenColors.onPrimary
								)
							}
							if (s.githubToken.isNotBlank()) {
								UiButton(
									onClick = {
										tokenInput = ""
										vm.setGithubToken("")
									},
									modifier = Modifier.weight(1f)
								) {
									UiText(
										text = stringResource(R.string.github_token_clear),
										style = UiTextStyle.Label,
										color = tokenColors.onPrimary
									)
								}
							}
						}
					}
					UiNote(stringResource(R.string.github_token_summary) + "\n" + stringResource(R.string.github_auth_note))
					Spacer(Modifier.height(6.dp))
					GitHubRateLimitCard(vm, s.githubToken)
				}
			}

			if (s.useApkMirror) {
				item(key = "apkmirror-settings") {
					UiSectionTitle(stringResource(R.string.apkmirror_settings_group))
					UiGroup {
						UiDropdownRow(
							title = stringResource(R.string.apkmirror_mode),
							summary = stringResource(R.string.apkmirror_mode_summary),
							items = listOf(
								stringResource(R.string.apkmirror_mode_direct_fallback),
								stringResource(R.string.apkmirror_mode_direct_only),
								stringResource(R.string.apkmirror_mode_web)
							),
							selectedIndex = s.apkMirrorMode.coerceIn(0, 2),
							onSelectedIndexChange = vm::setApkMirrorMode
						)
					}
					UiNote(stringResource(R.string.apkmirror_mode_note))
				}
			}

			if (s.usePlay) {
				item(key = "play-settings") {
					val codes = PlayRegions.selectableCodes
					val displayLocale = LocalConfiguration.current.locales[0]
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

			// 官网直链：内置适配概览卡片（标签流）
			item(key = "official-builtin") {
				val builtinNames = OfficialSitePresets.all.map { site ->
					if (site.displayNameRes != 0) stringResource(site.displayNameRes) else site.displayName
				}
				UiSectionTitle(stringResource(R.string.official_sites_group))
				OfficialPresetsCard(builtinNames)
			}

			// 自定义官网：每个站点一张独立卡片，删除按钮单独放置
			val customSites = parseOfficialCustomSites(s.officialCustomSites)
			if (customSites.isNotEmpty()) {
				item(key = "official-custom") {
					UiSectionTitle(stringResource(R.string.official_sites_custom_group))
					Column(
						modifier = Modifier
							.fillMaxWidth()
							.padding(horizontal = 12.dp, vertical = 4.dp),
						verticalArrangement = Arrangement.spacedBy(8.dp)
					) {
						customSites.forEach { site ->
							CustomOfficialSiteCard(
								site = site,
								onRemove = { vm.removeOfficialCustomSite(site.url) }
							)
						}
					}
				}
			}

			// 添加自定义官网：独立表单卡片
			item(key = "official-add") {
				UiSectionTitle(stringResource(R.string.official_sites_add_group))
				OfficialSiteAddForm { name, packageName, url ->
					vm.addOfficialCustomSite(name, packageName, url)
				}
				Spacer(Modifier.height(8.dp))
				UiNote(stringResource(R.string.official_sites_note))
			}
		}
	}
}

/** 内置适配站点概览卡片：图标 + 说明 + 标签流列出全部内置站点。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfficialPresetsCard(names: List<String>) {
	val colors = frontendColors()
	UiCard(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 12.dp, vertical = 4.dp),
		contentPadding = PaddingValues(14.dp)
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(12.dp)
		) {
			Box(
				modifier = Modifier
					.size(40.dp)
					.clip(CircleShape)
					.background(colors.accentContainer),
				contentAlignment = Alignment.Center
			) {
				UiIcon(
					imageVector = Icons.Rounded.Language,
					contentDescription = null,
					tint = colors.primary,
					size = 21.dp
				)
			}
			Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
				UiText(
					text = stringResource(R.string.official_sites_group),
					style = UiTextStyle.Label,
					color = colors.onCardContainer
				)
				UiText(
					text = stringResource(R.string.official_sites_presets_note),
					style = UiTextStyle.Tiny,
					color = colors.secondaryText
				)
			}
			Box(
				modifier = Modifier
					.clip(RoundedCornerShape(8.dp))
					.background(colors.chipContainer)
					.padding(horizontal = 8.dp, vertical = 4.dp)
			) {
				UiText(
					text = stringResource(R.string.official_sites_presets_count, names.size),
					style = UiTextStyle.Tiny,
					color = colors.primary
				)
			}
		}
		Spacer(Modifier.height(12.dp))
		FlowRow(
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalArrangement = Arrangement.spacedBy(6.dp)
		) {
			names.forEach { name ->
				Box(
					modifier = Modifier
						.clip(RoundedCornerShape(9.dp))
						.background(colors.chipContainer)
						.padding(horizontal = 9.dp, vertical = 5.dp)
				) {
					UiText(
						text = name,
						style = UiTextStyle.Tiny,
						color = colors.onChipContainer
					)
				}
			}
		}
	}
}

/** 自定义官网卡片：名称 / 地址 / 包名，独立删除按钮避免整行误触删除。 */
@Composable
private fun CustomOfficialSiteCard(site: OfficialSite, onRemove: () -> Unit) {
	val colors = frontendColors()
	UiCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
		// 使用方会在 Column 外层统一加水平 12dp 边距
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(12.dp)
		) {
			Box(
				modifier = Modifier
					.size(40.dp)
					.clip(CircleShape)
					.background(colors.accentContainer),
				contentAlignment = Alignment.Center
			) {
				UiIcon(
					imageVector = Icons.Rounded.Language,
					contentDescription = null,
					tint = colors.primary,
					size = 20.dp
				)
			}
			Column(
				modifier = Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(3.dp)
			) {
				UiText(
					text = site.displayName,
					style = UiTextStyle.Label,
					color = colors.onCardContainer,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(4.dp)
				) {
					UiIcon(
						imageVector = Icons.Rounded.Link,
						contentDescription = null,
						tint = colors.secondaryText,
						size = 13.dp
					)
					UiText(
						text = site.url,
						style = UiTextStyle.Caption,
						color = colors.secondaryText,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
				}
				if (site.packageName.isNotBlank()) {
					Row(
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(4.dp)
					) {
						UiIcon(
							imageVector = Icons.Rounded.Apps,
							contentDescription = null,
							tint = colors.secondaryText,
							size = 13.dp
						)
						UiText(
							text = site.packageName,
							style = UiTextStyle.Caption,
							color = colors.secondaryText,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis
						)
					}
				}
			}
			UiInlineIconButton(onClick = onRemove, size = 40.dp) {
				UiIcon(
					imageVector = Icons.Rounded.DeleteOutline,
					contentDescription = stringResource(R.string.official_site_remove_hint),
					tint = colors.error,
					size = 20.dp
				)
			}
		}
	}
}

/** 添加自定义官网表单卡片：输入框 + 错误提示 + 全宽主按钮。 */
@Composable
private fun OfficialSiteAddForm(onAdd: (String, String, String) -> Boolean) {
	var name by rememberSaveable { mutableStateOf("") }
	var packageName by rememberSaveable { mutableStateOf("") }
	var url by rememberSaveable { mutableStateOf("") }
	var invalid by rememberSaveable { mutableStateOf(false) }
	val colors = frontendColors()

	UiCard(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 12.dp, vertical = 4.dp),
		contentPadding = PaddingValues(14.dp)
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(10.dp)
		) {
			Box(
				modifier = Modifier
					.size(34.dp)
					.clip(CircleShape)
					.background(colors.accentContainer),
				contentAlignment = Alignment.Center
			) {
				UiIcon(
					imageVector = Icons.Rounded.Add,
					contentDescription = null,
					tint = colors.primary,
					size = 18.dp
				)
			}
			Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
				UiText(
					text = stringResource(R.string.official_site_form_title),
					style = UiTextStyle.Label,
					color = colors.onCardContainer
				)
				UiText(
					text = stringResource(R.string.official_site_form_hint),
					style = UiTextStyle.Tiny,
					color = colors.secondaryText
				)
			}
		}
		Spacer(Modifier.height(12.dp))
		Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(10.dp))
						.background(colors.error.copy(alpha = 0.10f))
						.padding(horizontal = 10.dp, vertical = 8.dp),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(6.dp)
				) {
					UiIcon(
						imageVector = Icons.Rounded.ErrorOutline,
						contentDescription = null,
						tint = colors.error,
						size = 15.dp
					)
					UiText(
						text = stringResource(R.string.official_site_invalid_url),
						style = UiTextStyle.Tiny,
						color = colors.error
					)
				}
			}
			Spacer(Modifier.height(2.dp))
			UiButton(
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
				},
				modifier = Modifier.fillMaxWidth()
			) {
				UiText(
					text = stringResource(R.string.official_site_add),
					style = UiTextStyle.Label,
					color = colors.onPrimary
				)
			}
		}
	}
}

/**
 * GitHub REST API 每小时配额卡片。
 *
 * 进入页面、保存/清除 Token 时立即查询 `/rate_limit`；之后按配额的 reset 时间自动刷新，
 * 最多每小时刷新一次。`used` 反映当前小时窗口内已访问次数（重置后由 GitHub 重新计数）。
 */
@Composable
private fun GitHubRateLimitCard(vm: SettingsViewModel, token: String) {
	val state by vm.githubRateLimit().collectAsStateWithLifecycle()
	val colors = frontendColors()
	val errorMessage = state.error

	// 只在首次进入页面时刷新一次；保存/清除 Token 由 SettingsViewModel.setGithubToken 主动刷新，
	// 避免 token 状态变化时这里再次触发导致同一请求发出两次、额度卡片等待翻倍。
	LaunchedEffect(Unit) {
		vm.refreshGithubRateLimit()
	}
	LaunchedEffect(token, state.updatedAtMs, state.resetEpochSec, state.error) {
		if (state.updatedAtMs <= 0L || state.error != null) return@LaunchedEffect
		val untilReset = if (state.resetEpochSec > 0L) {
			state.resetEpochSec * 1000L - System.currentTimeMillis() + 1_500L
		} else {
			3_600_000L
		}
		delay(untilReset.coerceIn(5_000L, 3_600_000L))
		vm.refreshGithubRateLimit()
	}

	val isGlass = LocalUiFrontend.current == UiFrontend.LIQUID_GLASS

	UiGroup(modifier = Modifier.padding(top = 6.dp)) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = 14.dp, vertical = 12.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp)
		) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Column(modifier = Modifier.weight(1f)) {
					UiText(
						text = stringResource(R.string.github_rate_limit_title),
						style = UiTextStyle.Label,
						color = colors.onSurface
					)
					UiText(
						text = stringResource(
							if (token.isNotBlank()) R.string.github_rate_limit_auth_token
							else R.string.github_rate_limit_auth_anonymous
						),
						style = UiTextStyle.Caption,
						color = colors.secondaryText
					)
				}
				UiTextButton(
					text = stringResource(
						if (state.loading) R.string.github_rate_limit_refreshing
						else R.string.github_rate_limit_refresh
					),
					onClick = { vm.refreshGithubRateLimit() },
					enabled = !state.loading
				)
			}

			when {
				state.limit > 0 -> {
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.spacedBy(8.dp)
					) {
						RateLimitStat(state.used, stringResource(R.string.github_rate_limit_used), colors.onSurface)
						RateLimitStat(
							state.remaining,
							stringResource(R.string.github_rate_limit_remaining),
							if (state.remaining == 0) colors.error else colors.primary
						)
						RateLimitStat(state.limit, stringResource(R.string.github_rate_limit_limit), colors.onSurface)
					}
					val fraction = (state.used.toFloat() / state.limit.toFloat()).coerceIn(0f, 1f)
					val animatedFraction by animateFloatAsState(
						targetValue = fraction,
						animationSpec = tween(durationMillis = 420),
						label = "githubRateProgress"
					)
					Box(
						modifier = Modifier
							.fillMaxWidth()
							.height(7.dp)
							.clip(RoundedCornerShape(99.dp))
							.background(colors.divider.copy(alpha = if (isGlass) 0.28f else 0.55f))
					) {
						Box(
							modifier = Modifier
								.fillMaxWidth(animatedFraction)
								.height(7.dp)
								.clip(RoundedCornerShape(99.dp))
								.then(
									if (isGlass) {
										Modifier.background(
											Brush.horizontalGradient(
												listOf(
													colors.primary.copy(alpha = 0.72f),
													colors.primary
												)
											)
										)
									} else {
										Modifier.background(colors.primary)
									}
								)
						)
					}
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.spacedBy(10.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						if (state.resetEpochSec > 0L) {
							UiText(
								text = stringResource(
									R.string.github_rate_limit_reset,
									formatLocalTime(state.resetEpochSec * 1000L, "HH:mm")
								),
								style = UiTextStyle.Caption,
								color = colors.secondaryText,
								modifier = Modifier.weight(1f)
							)
						}
						if (state.updatedAtMs > 0L) {
							UiText(
								text = stringResource(
									R.string.github_rate_limit_updated,
									formatLocalTime(state.updatedAtMs, "HH:mm:ss")
								),
								style = UiTextStyle.Caption,
								color = colors.secondaryText
							)
						}
					}
					if (errorMessage != null) {
						RateLimitErrorBox(errorMessage)
					}
				}
				errorMessage != null -> {
					RateLimitErrorBox(errorMessage)
				}
				else -> {
					UiText(
						text = stringResource(R.string.github_rate_limit_loading),
						style = UiTextStyle.Caption,
						color = colors.secondaryText
					)
				}
			}
		}
	}
}

@Composable
private fun RowScope.RateLimitStat(value: Int, label: String, accent: Color) {
	val colors = frontendColors()
	val tileShape = RoundedCornerShape(15.dp)
	val baseTile = when (LocalUiFrontend.current) {
		UiFrontend.MIUIX -> Modifier
			.weight(1f)
			.clip(tileShape)
			.background(colors.chipContainer)

		UiFrontend.LIQUID_GLASS -> {
			val glass = LocalGlassColors.current
			Modifier
				.weight(1f)
				.clip(tileShape)
				.background(Color.White.copy(alpha = if (glass.isDark) 0.07f else 0.28f))
				.border(
					width = 0.8.dp,
					color = Color.White.copy(alpha = if (glass.isDark) 0.14f else 0.5f),
					shape = tileShape
				)
		}
	}
	Column(
		modifier = baseTile.padding(vertical = 10.dp, horizontal = 6.dp),
		horizontalAlignment = Alignment.CenterHorizontally
	) {
		UiText(
			text = value.toString(),
			style = UiTextStyle.Heading,
			color = accent,
			maxLines = 1
		)
		UiText(
			text = label,
			style = UiTextStyle.Tiny,
			color = colors.secondaryText,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis
		)
	}
}

@Composable
private fun RateLimitErrorBox(message: String) {
	val colors = frontendColors()
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(12.dp))
			.background(colors.error.copy(alpha = 0.09f))
			.padding(horizontal = 10.dp, vertical = 8.dp)
	) {
		UiText(
			text = stringResource(R.string.github_rate_limit_error, message),
			style = UiTextStyle.Caption,
			color = colors.error
		)
	}
}

private fun formatLocalTime(ms: Long, pattern: String): String =
	SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ms))