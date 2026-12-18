package com.qm.updater.ui.screen

import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.BuildConfig
import com.qm.updater.R
import com.qm.updater.data.references.ProjectReference
import com.qm.updater.data.references.ReferenceCatalog
import com.qm.updater.data.references.resolveReferenceDescriptions
import com.qm.updater.ui.component.AppIcon
import com.qm.updater.ui.component.InstalledSignatureInfo
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.component.copyPlainText
import com.qm.updater.ui.component.readInstalledSignatureInfo
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.viewmodel.AboutViewModel
import com.qm.updater.viewmodel.SelfUpdatePhase
import com.qm.updater.viewmodel.SelfUpdateState
import com.qm.updater.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 关于页（双前端共用）。
 *
 * 结构按信息优先级排列：
 *  1. 顶部品牌卡：应用图标、名称、版本 / 当前前端 / 许可证标签，以及项目主页与许可入口；
 *  2. 应用信息与签名：版本、包名（均可点击复制）、本应用签名 SHA-256；
 *  3. 项目与链接：项目主页、GPL-3.0 许可；
 *  4. 开发者模式开关：开启后显示开发者设置入口；
 *  5. 全部开源引用：目录集中维护，仓库描述实时拉取并保持原文，逐项可点击。
 */
@Composable
fun AboutSettingsPage(
	viewModel: SettingsViewModel,
	aboutViewModel: AboutViewModel,
	onBack: () -> Unit,
	onOpenDeveloper: () -> Unit = {}
) {
	val context = LocalContext.current
	val settings = viewModel.state().collectAsStateWithLifecycle().value
	val referenceDescriptions by aboutViewModel.referenceDescriptions().collectAsStateWithLifecycle()
	val selfUpdate by aboutViewModel.selfUpdateState().collectAsStateWithLifecycle()
	LaunchedEffect(aboutViewModel) {
		aboutViewModel.refreshReferenceDescriptions()
	}
	val signatureState by produceState<Pair<Boolean, InstalledSignatureInfo?>>(initialValue = false to null) {
		val info = withContext(Dispatchers.IO) {
			readInstalledSignatureInfo(context, context.packageName)
		}
		value = true to info
	}
	val frontend = LocalUiFrontend.current

	SettingsSubPage(title = stringResource(R.string.about), onBack = onBack) { pad ->
		LazyColumn(
			modifier = Modifier.fillMaxSize(),
			state = LocalSettingsListState.current,
			contentPadding = PaddingValues(
				top = pad.calculateTopPadding(),
				bottom = pad.calculateBottomPadding() + 16.dp
			)
		) {
			item(key = "about-hero") {
				AboutHeroCard(
					frontend = frontend,
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = 12.dp, vertical = 8.dp)
				)
			}

			item(key = "about-info") {
				UiSectionTitle(stringResource(R.string.about_section_app_info))
				UiGroup {
					AboutInfoRow(
						label = stringResource(R.string.about_version),
						value = versionText(),
						onClick = { copyPlainText(context, "Version", versionText()) }
					)
					AboutInfoRow(
						label = stringResource(R.string.about_package),
						value = context.packageName,
						onClick = { copyPlainText(context, "Package", context.packageName) },
						showDivider = false
					)
				}
			}

			item(key = "about-update") {
				UiSectionTitle(stringResource(R.string.about_section_update))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.about_check_version),
						summary = checkVersionSummary(selfUpdate),
						enabled = selfUpdate.phase != SelfUpdatePhase.CHECKING && !selfUpdate.installing,
						leading = {
							UiIcon(
								imageVector = Icons.Rounded.Refresh,
								contentDescription = null,
								tint = frontendColors().primary,
								size = 20.dp
							)
						},
						onClick = { aboutViewModel.checkSelfUpdate() }
					)
					UiArrowRow(
						title = stringResource(R.string.about_update_version),
						summary = updateVersionSummary(selfUpdate),
						enabled = selfUpdate.phase != SelfUpdatePhase.CHECKING,
						leading = {
							UiIcon(
								imageVector = Icons.Rounded.Download,
								contentDescription = null,
								tint = frontendColors().primary,
								size = 20.dp
							)
						},
						onClick = { aboutViewModel.openSelfUpdateDialog() }
					)
				}
			}

			item(key = "about-signature") {
				UiSectionTitle(stringResource(R.string.about_signature))
				AboutSignatureCard(loaded = signatureState.first, info = signatureState.second)
			}

			item(key = "about-links") {
				UiSectionTitle(stringResource(R.string.about_section_links))
				UiGroup {
					UiArrowRow(
						title = stringResource(R.string.about_project),
						summary = PROJECT_URL,
						onClick = { openUrl(context, PROJECT_URL) }
					)
					UiArrowRow(
						title = stringResource(R.string.about_author_coolapk),
						summary = AUTHOR_COOLAPK_URL,
						onClick = { openUrl(context, AUTHOR_COOLAPK_URL) }
					)
					UiArrowRow(
						title = stringResource(R.string.about_codeberg),
						summary = CODEBERG_URL,
						onClick = { openUrl(context, CODEBERG_URL) }
					)
					UiArrowRow(
						title = stringResource(R.string.about_codeberg_repo),
						summary = CODEBERG_REPO_URL,
						onClick = { openUrl(context, CODEBERG_REPO_URL) }
					)
					UiArrowRow(
						title = stringResource(R.string.about_license),
						summary = "GPL-3.0",
						onClick = { openUrl(context, LICENSE_URL) }
					)
				}
			}

			item(key = "about-developer") {
				UiSectionTitle(stringResource(R.string.settings_group_developer))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.developer_mode),
						summary = stringResource(R.string.developer_mode_summary),
						checked = settings.developerMode,
						onCheckedChange = viewModel::setDeveloperMode
					)
					if (settings.developerMode) {
						UiArrowRow(
							title = stringResource(R.string.developer_settings),
							summary = stringResource(R.string.developer_settings_summary),
							onClick = onOpenDeveloper
						)
					}
				}
			}

			item(key = "about-refs-header") {
				UiSectionTitle(stringResource(R.string.about_section_refs))
				UiText(
					text = stringResource(R.string.about_refs_summary, ReferenceCatalog.total),
					style = UiTextStyle.Tiny,
					color = frontendColors().secondaryText,
					modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 6.dp)
				)
			}
			ReferenceCatalog.sections.forEach { section ->
				item(key = "about-refs-${section.group.name.lowercase()}") {
					AboutRefGroup(
						title = stringResource(section.group.titleRes),
						refs = section.references,
						descriptions = referenceDescriptions
					)
				}
			}

			item(key = "about-footer") {
				UiText(
					text = stringResource(R.string.about_based_on),
					style = UiTextStyle.Tiny,
					color = frontendColors().secondaryText,
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = 24.dp, vertical = 20.dp)
				)
			}
		}
	}
}

@Composable
private fun checkVersionSummary(state: SelfUpdateState): String {
	val latest = state.latestVersion.ifBlank { BuildConfig.VERSION_NAME }
	return when (state.phase) {
		SelfUpdatePhase.IDLE -> stringResource(R.string.about_check_version_summary)
		SelfUpdatePhase.CHECKING -> stringResource(R.string.about_check_version_checking)
		SelfUpdatePhase.UP_TO_DATE -> stringResource(R.string.about_check_version_up_to_date, latest)
		SelfUpdatePhase.AVAILABLE -> stringResource(
			R.string.about_check_version_available,
			state.update?.version?.ifBlank { latest } ?: latest
		)
		SelfUpdatePhase.NO_COMPATIBLE_ASSET -> stringResource(R.string.about_check_version_no_asset, latest)
		SelfUpdatePhase.FAILED -> stringResource(R.string.about_check_version_failed)
	}
}

@Composable
private fun updateVersionSummary(state: SelfUpdateState): String {
	val version = state.update?.version?.ifBlank { state.latestVersion }
		?: state.latestVersion.ifBlank { BuildConfig.VERSION_NAME }
	return when {
		state.installing && state.paused -> stringResource(R.string.about_update_version_paused, version)
		state.installing -> stringResource(R.string.about_update_version_installing, version)
		state.update != null -> stringResource(R.string.about_update_version_available, version)
		state.phase == SelfUpdatePhase.CHECKING -> stringResource(R.string.about_update_version_checking)
		state.phase == SelfUpdatePhase.UP_TO_DATE -> stringResource(R.string.about_update_version_up_to_date)
		else -> stringResource(R.string.about_update_version_summary)
	}
}

@Composable
private fun AboutHeroCard(frontend: UiFrontend, modifier: Modifier = Modifier) {
	val context = LocalContext.current
	val colors = frontendColors()
	val frontendLabel = when (frontend) {
		UiFrontend.MIUIX -> stringResource(R.string.ui_frontend_miuix_title)
		UiFrontend.LIQUID_GLASS -> stringResource(R.string.ui_frontend_glass_title)
	}

	UiCard(
		modifier = modifier,
		contentPadding = PaddingValues(18.dp)
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			AppIcon(
				packageName = context.packageName,
				size = 64.dp
			)
			Spacer(Modifier.width(14.dp))
			Column(modifier = Modifier.weight(1f)) {
				UiText(
					text = stringResource(R.string.about_brand),
					style = UiTextStyle.Title,
					color = colors.onSurface
				)
				UiText(
					text = stringResource(R.string.about_tagline),
					style = UiTextStyle.Caption,
					color = colors.secondaryText,
					modifier = Modifier.padding(top = 2.dp)
				)
			}
		}

		Row(
			modifier = Modifier.padding(top = 14.dp),
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			AboutChip(versionText(), emphasis = true)
			AboutChip(frontendLabel)
			AboutChip("GPL-3.0")
		}

		UiText(
			text = stringResource(R.string.about_description),
			style = UiTextStyle.Caption,
			color = colors.secondaryText,
			modifier = Modifier.padding(top = 12.dp)
		)

		Row(
			modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
			horizontalArrangement = Arrangement.spacedBy(10.dp)
		) {
			AboutActionButton(
				text = stringResource(R.string.about_project),
				onClick = { openUrl(context, PROJECT_URL) },
				modifier = Modifier.weight(1f)
			)
			AboutActionButton(
				text = stringResource(R.string.about_license),
				onClick = { openUrl(context, LICENSE_URL) },
				modifier = Modifier.weight(1f)
			)
		}
	}
}

/** 关于页顶部的轻量胶囊操作按钮：两套前端下都使用强调色文字 + 淡强调色底，避免白字看不清。 */
@Composable
private fun AboutActionButton(
	text: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val shape = RoundedCornerShape(999.dp)
	Box(
		modifier = modifier
			.heightIn(min = 44.dp)
			.clip(shape)
			.background(colors.primary.copy(alpha = 0.12f))
			.border(1.dp, colors.primary.copy(alpha = 0.24f), shape)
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
			color = colors.primary,
			maxLines = 2,
			textAlign = TextAlign.Center,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
		)
	}
}

@Composable
private fun AboutChip(text: String, emphasis: Boolean = false) {
	val colors = frontendColors()
	Box(
		modifier = Modifier
			.clip(RoundedCornerShape(999.dp))
			.background(if (emphasis) colors.primary.copy(alpha = 0.14f) else colors.cardContainer)
			.padding(horizontal = 9.dp, vertical = 4.dp)
	) {
		UiText(
			text = text,
			style = UiTextStyle.Tiny,
			color = if (emphasis) colors.primary else colors.secondaryText,
			maxLines = 1
		)
	}
}

@Composable
private fun AboutInfoRow(
	label: String,
	value: String,
	onClick: (() -> Unit)? = null,
	showDivider: Boolean = true
) {
	val colors = frontendColors()
	Column(modifier = Modifier.fillMaxWidth()) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
				.padding(horizontal = 16.dp, vertical = 13.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			UiText(
				text = label,
				style = UiTextStyle.Caption,
				color = colors.secondaryText
			)
			Spacer(Modifier.width(16.dp))
			UiText(
				text = value,
				style = UiTextStyle.Caption,
				color = colors.onSurface,
				modifier = Modifier.weight(1f),
				textAlign = androidx.compose.ui.text.style.TextAlign.End,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			if (onClick != null) {
				Icon(
					imageVector = Icons.Rounded.ContentCopy,
					contentDescription = stringResource(R.string.copy_to_clipboard),
					tint = colors.secondaryText,
					modifier = Modifier.padding(start = 8.dp).size(16.dp)
				)
			}
		}
		if (showDivider) {
			HorizontalDivider(
				modifier = Modifier.padding(start = 16.dp),
				thickness = 0.5.dp,
				color = colors.divider
			)
		}
	}
}

@Composable
private fun AboutSignatureCard(loaded: Boolean, info: InstalledSignatureInfo?) {
	val context = LocalContext.current
	val colors = frontendColors()
	val sha256 = info?.signatureSha256.orEmpty()

	UiCard(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 12.dp, vertical = 4.dp),
		contentPadding = PaddingValues(16.dp)
	) {
		when {
			!loaded -> UiText(
				text = stringResource(R.string.signature_loading),
				style = UiTextStyle.Caption,
				color = colors.secondaryText
			)

			sha256.isBlank() -> UiText(
				text = stringResource(R.string.about_signature_unavailable),
				style = UiTextStyle.Caption,
				color = colors.secondaryText
			)

			else -> {
				UiText(
					text = sha256,
					style = UiTextStyle.Caption,
					color = colors.onSurface
				)
				Box(
					modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
					contentAlignment = Alignment.CenterEnd
				) {
					UiTextButton(
						text = stringResource(R.string.copy_to_clipboard),
						onClick = { copyPlainText(context, "SHA-256", sha256) }
					)
				}
			}
		}
	}
}

@Composable
private fun AboutRefGroup(
	title: String,
	refs: List<ProjectReference>,
	descriptions: Map<String, String>
) {
	val resolved = resolveReferenceDescriptions(refs, descriptions)
	UiSectionTitle(title)
	UiGroup {
		refs.forEachIndexed { index, ref ->
			AboutRefRow(
				ref = ref,
				description = resolved[ref.id].orEmpty(),
				showDivider = index < refs.lastIndex
			)
		}
	}
}

@Composable
private fun AboutRefRow(ref: ProjectReference, description: String, showDivider: Boolean) {
	val context = LocalContext.current
	val colors = frontendColors()
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clickable { openUrl(context, ref.url) }
	) {
		Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				UiText(
					text = if (ref.nameRes != 0) stringResource(ref.nameRes) else ref.name,
					style = UiTextStyle.Sub,
					color = colors.onSurface,
					modifier = Modifier.weight(1f)
				)
				Spacer(Modifier.width(8.dp))
				UiText(
					text = "↗",
					style = UiTextStyle.Tiny,
					color = colors.primary
				)
			}
			if (description.isNotBlank()) {
				UiText(
					text = description,
					style = UiTextStyle.Tiny,
					color = colors.secondaryText,
					modifier = Modifier.padding(top = 2.dp)
				)
			}
			UiText(
				text = ref.url.removePrefix("https://").removePrefix("http://"),
				style = UiTextStyle.Tiny,
				color = colors.primary,
				modifier = Modifier.padding(top = 3.dp),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
		}
		if (showDivider) {
			HorizontalDivider(
				modifier = Modifier.padding(start = 16.dp),
				thickness = 0.5.dp,
				color = colors.divider
			)
		}
	}
}

internal const val PROJECT_URL = "https://github.com/MCheng404/qm-updater"
internal const val AUTHOR_COOLAPK_URL = "https://www.coolapk.com/u/22414815"
internal const val CODEBERG_URL = "https://codeberg.org/MCheng404"
internal const val CODEBERG_REPO_URL = "https://codeberg.org/MCheng404/qm-updater"
private const val LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

internal fun versionText(): String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

private fun openUrl(context: android.content.Context, url: String) {
	runCatching {
		context.startActivity(
			Intent(Intent.ACTION_VIEW, url.toUri())
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		)
	}.onLogFailure(url)
}

private fun Result<*>.onLogFailure(url: String) {
	onFailure { Log.w("AboutLink", "无法打开链接: $url", it) }
}