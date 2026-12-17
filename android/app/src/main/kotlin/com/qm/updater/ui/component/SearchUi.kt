package com.qm.updater.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiIconButton
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioSearchBar
import kotlinx.coroutines.delay

/** 输入停顿多久后才发起在线搜索（每次输入重置计时器，避免打满所有源接口）。 */
const val SEARCH_DEBOUNCE_MS = 400L

/** 在线搜索的最小查询长度；应用 / 更新本地过滤则从第 1 个字符即刻生效。 */
const val MIN_SEARCH_QUERY_LENGTH = 2

/**
 * 双前端共用的页面内搜索栏（应用页 / 更新页共用）。
 *
 *  - Miuix：UiTextField + 清空按钮 + 取消；
 *  - Liquid Glass：GlasmioSearchBar + 取消。
 * 每次展开 / [focusRequestKey] 变化时自动请求焦点并弹出键盘，行为与系统搜索一致。
 */
@Composable
fun UiSearchBar(
	query: String,
	onQueryChange: (String) -> Unit,
	placeholder: String,
	onSearch: () -> Unit,
	onCancel: () -> Unit,
	modifier: Modifier = Modifier,
	focusRequestKey: Long = 0L
) {
	val focusRequester = remember { FocusRequester() }
	val focusManager = LocalFocusManager.current

	LaunchedEffect(focusRequestKey) {
		delay(120)
		runCatching { focusRequester.requestFocus() }
	}

	// 搜索栏已展开时，系统返回键直接退出搜索（与取消按钮等价）
	BackHandler(onBack = onCancel)

	if (LocalUiFrontend.current == UiFrontend.LIQUID_GLASS) {
		var glassQuery by remember {
			mutableStateOf(TextFieldValue(query, selection = TextRange(query.length)))
		}
		var glassActive by remember { mutableStateOf(true) }
		LaunchedEffect(query) {
			if (glassQuery.text != query) {
				glassQuery = TextFieldValue(query, selection = TextRange(query.length))
			}
		}
		LaunchedEffect(focusRequestKey) { glassActive = true }
		val glassColors = LocalGlassColors.current
		// 只保留 Glasmio 搜索条自带的关闭按钮与系统返回键，不再在外部重复放「取消」。
		// 占位提示不交给 GlasmioSearchBar：其内部 Text 未限制行数，长文案会折成两行撑破搜索框；
		// 这里清空库内占位并在输入框文本起始位置叠加一行省略号提示，保持单行对齐。
		Box(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
			GlasmioSearchBar(
				query = glassQuery,
				onQueryChange = { next ->
					glassQuery = next
					onQueryChange(next.text)
				},
				active = glassActive,
				onActiveChange = { glassActive = it },
				onClose = {
					glassActive = false
					focusManager.clearFocus()
					onCancel()
				},
				placeholder = "",
				closeContentDescription = stringResource(R.string.search_close),
				modifier = Modifier.fillMaxWidth(),
				onSearch = {
					glassActive = false
					focusManager.clearFocus()
					onSearch()
				},
				focusRequester = focusRequester
			)
			if (glassQuery.text.isEmpty()) {
				Text(
					text = placeholder,
					style = IosTypography.body,
					color = glassColors.tertiaryContent,
					fontWeight = FontWeight.Medium,
					maxLines = 1,
					softWrap = false,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier
						.align(Alignment.CenterStart)
						// 与 GlasmioSearchBar 内部输入区对齐：左侧 11dp + 图标 20dp + 间距 4dp；
						// 右侧避开 10dp 内边距与 56dp 关闭按钮区域。
						.padding(start = 35.dp, end = 66.dp)
				)
			}
		}
	} else {
		val colors = frontendColors()
		Row(
			modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			UiTextField(
				value = query,
				onValueChange = onQueryChange,
				modifier = Modifier.weight(1f).focusRequester(focusRequester),
				label = placeholder,
				singleLine = true,
				keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
				keyboardActions = KeyboardActions(onSearch = {
					focusManager.clearFocus()
					onSearch()
				}),
				// 输入框尾部只保留一个关闭按钮：点击即清空查询并退出搜索，
				// 避免顶栏搜索图标、输入框清除按钮、外部「取消」同时出现。
				trailingIcon = {
					UiIconButton(onClick = {
						focusManager.clearFocus()
						onCancel()
					}) {
						UiIcon(
							imageVector = Icons.Rounded.Close,
							contentDescription = stringResource(R.string.search_close),
							tint = colors.secondaryText,
							size = 18.dp
						)
					}
				}
			)
		}
	}
}

/** 搜索结果分段标题（已安装应用 / 在线结果等）。 */
@Composable
fun SearchSectionHeader(label: String, count: Int) {
	val colors = frontendColors()
	Row(
		modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		UiText(text = label, style = UiTextStyle.Sub, color = colors.primary)
		Spacer(Modifier.width(6.dp))
		UiText(text = count.toString(), style = UiTextStyle.Caption, color = colors.secondaryText)
	}
}

/** 在线搜索状态提示（加载中显示小旋转指示器，失败时显示说明文字）。 */
@Composable
fun SearchStatusNote(text: String, loading: Boolean = false) {
	val colors = frontendColors()
	Row(
		modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(8.dp)
	) {
		if (loading) {
			CircularProgressIndicator(
				modifier = Modifier.size(16.dp),
				color = colors.primary,
				strokeWidth = 2.dp
			)
		}
		UiText(text = text, style = UiTextStyle.Caption, color = colors.secondaryText)
	}
}