package com.qm.updater.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.qm.updater.R
import com.qm.updater.ui.frontend.LocalUiFrontend
import com.qm.updater.ui.frontend.UiFrontend
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiIconButton
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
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
		Row(
			modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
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
				placeholder = placeholder,
				closeContentDescription = stringResource(R.string.clear_search),
				modifier = Modifier.weight(1f),
				onSearch = {
					glassActive = false
					focusManager.clearFocus()
					onSearch()
				},
				focusRequester = focusRequester
			)
			Spacer(Modifier.width(2.dp))
			UiTextButton(
				text = stringResource(R.string.search_cancel),
				onClick = {
					glassActive = false
					focusManager.clearFocus()
					onCancel()
				}
			)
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
				trailingIcon = if (query.isNotEmpty()) {
					{
						UiIconButton(onClick = { onQueryChange("") }) {
							UiIcon(
								imageVector = Icons.Rounded.Close,
								contentDescription = stringResource(R.string.clear_search),
								tint = colors.secondaryText,
								size = 18.dp
							)
						}
					}
				} else {
					null
				}
			)
			Spacer(Modifier.width(4.dp))
			UiTextButton(
				text = stringResource(R.string.search_cancel),
				onClick = {
					focusManager.clearFocus()
					onCancel()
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