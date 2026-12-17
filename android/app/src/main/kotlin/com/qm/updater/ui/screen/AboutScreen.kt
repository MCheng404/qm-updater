package com.qm.updater.ui.screen

import android.content.Intent
import android.util.Log
import androidx.annotation.StringRes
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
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
import com.qm.updater.BuildConfig
import com.qm.updater.R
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
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 关于页（双前端共用）。
 *
 * 结构按信息优先级排列：
 *  1. 顶部品牌卡：应用图标、名称、版本 / 当前前端 / 许可证标签，以及项目主页与上游入口；
 *  2. 应用信息与签名：版本、包名（均可点击复制）、本应用签名 SHA-256；
 *  3. 项目与链接：项目主页、上游项目、GPL-3.0 许可；
 *  4. 全部开源引用：界面与设计、构建与运行时、系统接口、上游与参考项目，逐项可点击。
 */
@Composable
fun AboutSettingsPage(onBack: () -> Unit) {
	val context = LocalContext.current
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
						title = stringResource(R.string.about_upstream),
						summary = UPSTREAM_URL,
						onClick = { openUrl(context, UPSTREAM_URL) }
					)
					UiArrowRow(
						title = stringResource(R.string.about_license),
						summary = "GPL-3.0",
						onClick = { openUrl(context, LICENSE_URL) }
					)
				}
			}

			item(key = "about-refs-header") {
				UiSectionTitle(stringResource(R.string.about_section_refs))
				UiText(
					text = stringResource(R.string.about_refs_summary, TOTAL_REFS),
					style = UiTextStyle.Tiny,
					color = frontendColors().secondaryText,
					modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 6.dp)
				)
			}
			item(key = "about-refs-ui") {
				AboutRefGroup(stringResource(R.string.about_refs_ui), UI_REFS)
			}
			item(key = "about-refs-core") {
				AboutRefGroup(stringResource(R.string.about_refs_core), CORE_REFS)
			}
			item(key = "about-refs-system") {
				AboutRefGroup(stringResource(R.string.about_refs_system), SYSTEM_REFS)
			}
			item(key = "about-refs-upstream") {
				AboutRefGroup(stringResource(R.string.about_refs_upstream), UPSTREAM_REFS)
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
				text = stringResource(R.string.about_upstream),
				onClick = { openUrl(context, UPSTREAM_URL) },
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
private fun AboutRefGroup(title: String, refs: List<OssRef>) {
	UiSectionTitle(title)
	UiGroup {
		refs.forEachIndexed { index, ref ->
			AboutRefRow(ref = ref, showDivider = index < refs.lastIndex)
		}
	}
}

@Composable
private fun AboutRefRow(ref: OssRef, showDivider: Boolean) {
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
			UiText(
				text = stringResource(ref.descRes),
				style = UiTextStyle.Tiny,
				color = colors.secondaryText,
				modifier = Modifier.padding(top = 2.dp)
			)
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

/** 一条开源引用：名称 + 用途说明（均走本地化资源），点击打开仓库地址。 */
private data class OssRef(
	val name: String = "",
	@StringRes val nameRes: Int = 0,
	@StringRes val descRes: Int,
	val url: String
)

/** 界面与设计（双前端 + 形变）。 */
private val UI_REFS = listOf(
	OssRef(
		name = "Miuix",
		descRes = R.string.about_ref_miuix_desc,
		url = "https://github.com/compose-miuix-ui/miuix"
	),
	OssRef(
		name = "Glasmio",
		descRes = R.string.about_ref_glasmio_desc,
		url = "https://github.com/NEORUAA/Glasmio"
	),
	OssRef(
		name = "AndroidLiquidGlass (backdrop)",
		descRes = R.string.about_ref_backdrop_desc,
		url = "https://github.com/Kyant0/AndroidLiquidGlass"
	),
	OssRef(
		name = "androidx graphics-shapes",
		descRes = R.string.about_ref_shapes_desc,
		url = "https://github.com/androidx/androidx/tree/androidx-main/graphics/graphics-shapes"
	),
	OssRef(
		name = "Haze",
		descRes = R.string.about_ref_haze_desc,
		url = "https://github.com/chrisbanes/haze"
	),
	OssRef(
		name = "AndroidX ProfileInstaller (Baseline Profile)",
		descRes = R.string.about_ref_baseline_desc,
		url = "https://github.com/androidx/androidx/tree/androidx-main/profileinstaller"
	),
	OssRef(
		name = "Jetpack Compose",
		descRes = R.string.about_ref_compose_desc,
		url = "https://github.com/androidx/androidx"
	),
	OssRef(
		name = "AndroidX",
		descRes = R.string.about_ref_androidx_desc,
		url = "https://github.com/androidx/androidx"
	),
	OssRef(
		name = "Coil 3",
		descRes = R.string.about_ref_coil_desc,
		url = "https://github.com/coil-kt/coil"
	),
	OssRef(
		name = "Koin",
		descRes = R.string.about_ref_koin_desc,
		url = "https://github.com/InsertKoinIO/koin"
	),
	OssRef(
		name = "Retrofit",
		descRes = R.string.about_ref_retrofit_desc,
		url = "https://github.com/square/retrofit"
	),
	OssRef(
		name = "OkHttp",
		descRes = R.string.about_ref_okhttp_desc,
		url = "https://github.com/square/okhttp"
	),
	OssRef(
		name = "Gson",
		descRes = R.string.about_ref_gson_desc,
		url = "https://github.com/google/gson"
	),
	OssRef(
		name = "Jsoup",
		descRes = R.string.about_ref_jsoup_desc,
		url = "https://github.com/jhy/jsoup"
	),
	OssRef(
		name = "versioncompare",
		descRes = R.string.about_ref_versioncompare_desc,
		url = "https://github.com/g00fy2/versioncompare"
	),
	OssRef(
		name = "libsu",
		descRes = R.string.about_ref_libsu_desc,
		url = "https://github.com/topjohnwu/libsu"
	),
	OssRef(
		name = "Shizuku",
		descRes = R.string.about_ref_shizuku_desc,
		url = "https://github.com/RikkaApps/Shizuku"
	),
	OssRef(
		name = "KryptoPrefs",
		descRes = R.string.about_ref_kryptoprefs_desc,
		url = "https://github.com/rumboalla/KryptoPrefs"
	),
	OssRef(
		name = "gplayapi",
		descRes = R.string.about_ref_gplayapi_desc,
		url = "https://github.com/whyorean/gplayapi"
	),
	OssRef(
		name = "JUnit · Espresso · AndroidX Test",
		descRes = R.string.about_ref_tests_desc,
		url = "https://github.com/androidx/androidx"
	)
)

/** 应用程序架构与构建辅助（与界面无直接关系，但同属随包引入的依赖）。 */
private val CORE_REFS = listOf(
	OssRef(
		name = "Yukitoki Download Manager",
		descRes = R.string.about_ref_yukitoki_desc,
		url = "https://github.com/darkryh/yukitoki"
	),
	OssRef(
		name = "Ktor Client",
		descRes = R.string.about_ref_ktor_desc,
		url = "https://github.com/ktorio/ktor"
	),
	OssRef(
		name = "Gradle / Android Gradle Plugin / Kotlin",
		descRes = R.string.about_ref_gradle_desc,
		url = "https://github.com/JetBrains/kotlin"
	),
	OssRef(
		name = "kotlinx.coroutines",
		descRes = R.string.about_ref_coroutines_desc,
		url = "https://github.com/Kotlin/kotlinx.coroutines"
	),
	OssRef(
		name = "Android SDK",
		descRes = R.string.about_ref_android_sdk_desc,
		url = "https://developer.android.com/"
	)
)

/** 运行时与系统接口。 */
private val SYSTEM_REFS = listOf(
	OssRef(
		nameRes = R.string.about_ref_android_pm_name,
		descRes = R.string.about_ref_android_pm_desc,
		url = "https://developer.android.com/reference/android/content/pm/PackageManager"
	),
	OssRef(
		nameRes = R.string.about_ref_android_session_name,
		descRes = R.string.about_ref_android_session_desc,
		url = "https://developer.android.com/reference/android/content/pm/PackageInstaller"
	),
	OssRef(
		name = "WorkManager",
		descRes = R.string.about_ref_workmanager_desc,
		url = "https://developer.android.com/topic/libraries/architecture/workmanager"
	)
)

/** 上游项目与更新逻辑参考。 */
private val UPSTREAM_REFS = listOf(
	OssRef(
		name = "ApkUpdater",
		descRes = R.string.about_ref_apkupdater_desc,
		url = UPSTREAM_URL
	),
	OssRef(
		name = "AppMarket",
		descRes = R.string.about_ref_appmarket_desc,
		url = "https://github.com/HSSkyBoy/AppMarket"
	),
	OssRef(
		name = "F-Droid",
		descRes = R.string.about_ref_fdroid_desc,
		url = "https://f-droid.org/"
	),
	OssRef(
		name = "IzzyOnDroid",
		descRes = R.string.about_ref_izzy_desc,
		url = "https://gitlab.com/IzzyOnDroid/repo"
	)
)

private val TOTAL_REFS = UI_REFS.size + CORE_REFS.size + SYSTEM_REFS.size + UPSTREAM_REFS.size

internal const val UPSTREAM_URL = "https://github.com/rumboalla/apkupdater"
internal const val PROJECT_URL = "https://github.com/MCheng404/qm-updater"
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