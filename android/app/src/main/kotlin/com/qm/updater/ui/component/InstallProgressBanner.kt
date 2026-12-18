package com.qm.updater.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.ui.ActiveInstallState
import com.qm.updater.data.ui.InstallBannerPhase
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.ApkCache
import kotlin.math.roundToInt

/**
 * 全局下载/安装通知栏宿主：负责出现/收起动画并保留最后一条状态用于滑出；
 * 由底栏上方（底部）或状态栏下方（顶部）两种位置复用。
 */
@Composable
fun InstallProgressBannerHost(
	activeInstall: ActiveInstallState?,
	slideFromBottom: Boolean,
	modifier: Modifier = Modifier
) {
	var lastInstall by remember { mutableStateOf<ActiveInstallState?>(null) }
	LaunchedEffect(activeInstall) {
		if (activeInstall != null) lastInstall = activeInstall
	}
	val offset: (Int) -> Int = { if (slideFromBottom) it / 3 else -it / 3 }
	AnimatedVisibility(
		visible = activeInstall != null,
		enter = fadeIn(tween(180)) +
			slideInVertically(tween(260, easing = FastOutSlowInEasing)) { offset(it) },
		exit = fadeOut(tween(140)) +
			slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { offset(it) },
		modifier = modifier
	) {
		(activeInstall ?: lastInstall)?.let { InstallProgressBanner(it) }
	}
}

/**
 * 全局下载/安装通知栏：应用图标 + 应用名 + 版本 + 阶段/大小/百分比 + 进度条。
 * 总大小未知或处于安装阶段时显示不定进度条；暂停态给出明确标记；
 * 完成 / 失败 / 取消后由宿主平滑收起。
 */
@Composable
fun InstallProgressBanner(
	state: ActiveInstallState,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val phase = state.phase
	val fraction = state.fraction
	val animatedFraction by animateFloatAsState(
		targetValue = fraction ?: 0f,
		animationSpec = tween(220),
		label = "installBannerProgress"
	)
	val percent = fraction?.let { (animatedFraction * 100f).roundToInt().coerceIn(0, 100) }
	val appName = state.appName.ifBlank { stringResource(R.string.install_banner_unknown_app) }
	val statusText = when (phase) {
		InstallBannerPhase.PAUSED -> if (percent != null) {
			stringResource(R.string.install_banner_paused, percent)
		} else {
			stringResource(R.string.install_banner_paused_unknown)
		}

		InstallBannerPhase.INSTALLING -> stringResource(R.string.download_card_hint_installing)

		InstallBannerPhase.DOWNLOADING -> when {
			fraction != null && percent != null -> stringResource(
				R.string.download_card_hint_downloading,
				percent,
				ApkCache.format(state.progress),
				ApkCache.format(state.total)
			)

			state.progress > 0L -> stringResource(
				R.string.download_card_hint_downloading_unknown,
				ApkCache.format(state.progress)
			)

			else -> stringResource(R.string.download_card_hint_connecting)
		}
	}
	val barColor = if (phase == InstallBannerPhase.PAUSED) colors.secondaryText else colors.primary

	Box(
		modifier = modifier
			.fillMaxWidth()
			.widthIn(max = 500.dp)
			.padding(horizontal = 16.dp, vertical = 4.dp),
		contentAlignment = Alignment.Center
	) {
		UiCard(
			modifier = Modifier.fillMaxWidth(),
			contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically
			) {
				AppIcon(
					packageName = state.packageName,
					iconUri = state.iconUri,
					size = 38.dp
				)
				Spacer(Modifier.width(10.dp))
				Column(modifier = Modifier.weight(1f)) {
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically
					) {
						UiText(
							text = appName,
							style = UiTextStyle.Label,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.weight(1f)
						)
						if (percent != null && phase != InstallBannerPhase.INSTALLING) {
							Spacer(Modifier.width(8.dp))
							UiText(
								text = stringResource(R.string.install_banner_percent, percent),
								style = UiTextStyle.Label,
								color = colors.primary
							)
						}
					}
					if (state.version.isNotBlank()) {
						UiText(
							text = stringResource(R.string.download_card_updating_version, state.version),
							style = UiTextStyle.Tiny,
							color = colors.secondaryText,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis
						)
					}
					UiText(
						text = statusText,
						style = UiTextStyle.Caption,
						color = if (phase == InstallBannerPhase.PAUSED) colors.primary else colors.secondaryText,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
				}
			}
			Spacer(Modifier.height(8.dp))
			val barModifier = Modifier
				.fillMaxWidth()
				.height(5.dp)
				.clip(RoundedCornerShape(50))
			if (phase == InstallBannerPhase.INSTALLING || fraction == null) {
				LinearProgressIndicator(
					modifier = barModifier,
					color = barColor,
					trackColor = colors.divider
				)
			} else {
				LinearProgressIndicator(
					progress = { animatedFraction.coerceIn(0f, 1f) },
					modifier = barModifier,
					color = barColor,
					trackColor = colors.divider
				)
			}
		}
	}
}