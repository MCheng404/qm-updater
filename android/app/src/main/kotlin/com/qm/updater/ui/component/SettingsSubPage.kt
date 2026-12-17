package com.qm.updater.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qm.updater.ui.frontend.LocalBottomOverlayInset
import com.qm.updater.ui.frontend.UiTopBar

/**
 * 设置二级页面骨架（双前端共用）。
 *
 * 只做两件事：画一条带返回按钮的 [UiTopBar]（Miuix 下是 SmallTopAppBar，
 * Liquid Glass 下是玻璃返回圆钮 + 大标题），再把剩余区域交给页面内容。
 * 返回行为与顶栏样式都收敛在这一处，9 个二级页不必各写一遍。
 *
 * 底部内边距取 [LocalBottomOverlayInset]：Miuix 前端开启 GPU 模糊底栏时，滚动内容可以延伸到底栏之下，
 * 但最后一项必须留出底栏高度，否则会被悬浮底栏永久遮挡；其余情况为 0.dp，保持原布局。
 */
@Composable
fun SettingsSubPage(
	title: String,
	onBack: () -> Unit,
	modifier: Modifier = Modifier,
	content: @Composable (PaddingValues) -> Unit
) {
	Column(modifier = modifier.fillMaxSize()) {
		UiTopBar(title = title, onBack = onBack)
		content(PaddingValues(bottom = LocalBottomOverlayInset.current))
	}
}