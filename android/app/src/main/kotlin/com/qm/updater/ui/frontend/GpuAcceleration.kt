package com.qm.updater.ui.frontend

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

/**
 * 界面 GPU 加速层。
 *
 * 第三方库（GitHub 现成方案）：
 *  - Haze 2.3.0（chrisbanes/haze，引入见 app/build.gradle.kts）：Miuix 前端底部导航栏的背景模糊，
 *    Android 12+ 走 RenderEffect / RenderNode（GPU），Android 17 可走原生 Backdrop；见 [UiScaffold]。
 *
 * 本文件补齐库未覆盖的部分（自写轻量实现，全部走 GPU RenderNode，不分配 CPU 位图）：
 *  - [gpuBlur]：Android 12+（API 31）用 [RenderEffect.createBlurEffect] 把节点渲染为离屏 GPU 层做高斯模糊；
 *    低版本或用户关闭 GPU 加速时原样绘制（零开销，不引入 RenderScript 等软件模糊）。
 */
val LocalGpuAcceleration = compositionLocalOf { true }

/** 系统是否提供 RenderEffect 硬件路径（Android 12 / API 31+）。 */
fun isGpuRenderEffectSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** 同时满足「用户开启 GPU 加速」与「系统提供 RenderEffect」。 */
fun gpuAccelerationActive(enabled: Boolean): Boolean = enabled && isGpuRenderEffectSupported()

/**
 * GPU RenderEffect 高斯模糊：在 RenderNode 层上用 [RenderEffect.createBlurEffect] 处理，
 * 由 HWUI / RenderThread 在 GPU 上执行；静态内容按层缓存，不会被每帧重算。
 *
 * @param radius 模糊半径；仅在 API 31+ 且 [enabled] 为 true 时生效
 */
fun Modifier.gpuBlur(radius: Dp, enabled: Boolean = true): Modifier {
	if (!enabled || !isGpuRenderEffectSupported()) return this
	return this.graphicsLayer {
		val r = radius.toPx().coerceAtLeast(0.01f)
		// DECAL：层外按透明处理，模糊后边缘自然淡出，不会出现边缘颜色拉丝
		renderEffect = RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL).asComposeRenderEffect()
	}
}