package com.qm.updater.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.ReportPageListState
import com.qm.updater.ui.frontend.UiPage

/**
 * 设置二级页面骨架（双前端共用）。
 *
 * 使用 [UiPage]：Miuix 下是页面内 Haze 悬浮模糊顶栏，Liquid Glass 下是
 * GlasmioPinnedPage 透明悬浮顶栏（滚动时渐进模糊、滚动条），返回行为与顶栏样式
 * 都收敛在这一处，9 个二级页不必各写一遍。
 *
 * [LocalSettingsListState] 对外暴露当前二级页的 LazyListState：各页的 LazyColumn
 * 传入该 state 后即可被页面骨架 / 底栏收集滚动进度（用于滚动条与底栏收起）。
 */
@Composable
fun SettingsSubPage(
	title: String,
	onBack: () -> Unit,
	modifier: Modifier = Modifier,
	content: @Composable (PaddingValues) -> Unit
) {
	val listState = rememberLazyListState()
	UiPage(
		title = title,
		onBack = onBack,
		listState = listState,
		modifier = modifier
	) { pad ->
		ReportPageListState(listState)
		CompositionLocalProvider(LocalSettingsListState provides listState) {
			content(
				PaddingValues(
					top = pad.calculateTopPadding(),
					bottom = pad.calculateBottomPadding()
				)
			)
		}
	}
}