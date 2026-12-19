package com.qm.updater.ui.frontend

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState

/**
 * 内容卡片模糊采样层。
 *
 * 由页面背景层通过 `hazeSource` 提供，内容卡片 [UiCard] 在自身范围内消费，
 * 因而只会模糊卡片背后的壁纸/背景，不会把列表中的其他卡片或文字卷进采样层。
 * 关闭「内容卡片模糊」或未开启 GPU 加速 / 低于 Android 12 时提供 null，卡片零额外开销。
 */
val LocalContentCardHaze = compositionLocalOf<HazeState?> { null }

/** 创建当前页可用的内容卡片模糊采样状态；不可用（设置关闭或系统不支持）时返回 null。 */
@Composable
fun rememberContentCardBlurSource(): HazeState? {
	val appearance = LocalAppearanceConfig.current
	val gpuEnabled = LocalGpuAcceleration.current
	val state = rememberHazeState()
	return remember(appearance.contentCardBlur, gpuEnabled) {
		if (appearance.contentCardBlur && gpuAccelerationActive(gpuEnabled)) state else null
	}
}