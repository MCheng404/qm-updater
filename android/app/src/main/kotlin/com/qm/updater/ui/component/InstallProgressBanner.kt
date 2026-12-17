package com.qm.updater.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.data.ui.ActiveInstallState
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import kotlin.math.roundToInt

/**
 * 底栏上方的全局安装进度条：显示「正在更新 应用名 + 百分比」与横向进度条。
 * 总大小未知时显示不定进度条；安装完成 / 失败 / 取消后由底部导航栏一起隐藏。
 */
@Composable
fun InstallProgressBanner(
	state: ActiveInstallState,
	modifier: Modifier = Modifier
) {
	val colors = frontendColors()
	val fraction = state.fraction
	val animatedFraction by animateFloatAsState(
		targetValue = fraction ?: 0f,
		animationSpec = tween(220),
		label = "installBannerProgress"
	)
	val appName = state.appName.ifBlank { stringResource(R.string.install_banner_unknown_app) }
	val title = stringResource(R.string.install_banner_updating, appName)

	Box(
		modifier = modifier
			.fillMaxWidth()
			.widthIn(max = 460.dp)
			.padding(horizontal = 20.dp, vertical = 4.dp),
		contentAlignment = Alignment.Center
	) {
		UiCard(
			modifier = Modifier.fillMaxWidth(),
			contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically
			) {
				UiText(
					text = title,
					style = UiTextStyle.Label,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f)
				)
				if (fraction != null) {
					Spacer(Modifier.width(8.dp))
					UiText(
						text = stringResource(
							R.string.install_banner_percent,
							(animatedFraction * 100f).roundToInt().coerceIn(0, 100)
						),
						style = UiTextStyle.Caption,
						color = colors.primary
					)
				}
			}
			Spacer(Modifier.height(8.dp))
			val barModifier = Modifier
				.fillMaxWidth()
				.height(4.dp)
				.clip(RoundedCornerShape(50))
			if (fraction != null) {
				LinearProgressIndicator(
					progress = { animatedFraction.coerceIn(0f, 1f) },
					modifier = barModifier,
					color = colors.primary,
					trackColor = colors.divider
				)
			} else {
				LinearProgressIndicator(
					modifier = barModifier,
					color = colors.primary,
					trackColor = colors.divider
				)
			}
		}
	}
}