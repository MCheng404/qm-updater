package com.qm.updater.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDialog
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.mcp.McpState
import com.qm.updater.viewmodel.SettingsViewModel

/**
 * MCP 服务页（Miuix / Liquid Glass 双前端共用）。
 *
 * 布局拆成四块，全部走统一的 Ui* 组件层，浅色 / 深色 / 动态取色 / 自定义背景
 * 与两套前端下都保持一致：
 *  1. 运行状态 Hero 卡片：图标 + 状态 + 监听地址 / 错误原文；
 *  2. 服务配置分组：启用、端口、局域网开关、访问令牌；
 *  3. 连接信息：MCP 端点与 ADB 转发命令，整卡点击即可复制；
 *  4. 可用工具：一眼说明电脑端 AI 可以做什么。
 */
@Composable
fun McpSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
	val s = vm.state().collectAsStateWithLifecycle().value
	val mcp by vm.mcpState().collectAsStateWithLifecycle()

	// 端口用本地文本态：只有落进合法范围才提交，避免「每次按键都重绑服务」的抖动；
	// 非法或输入中途的片段不写预存、也不重启。
	var portText by remember(s.mcpPort) { mutableStateOf(s.mcpPort.toString()) }
	var showToken by remember { mutableStateOf(false) }

	SettingsSubPage(title = stringResource(R.string.mcp_service), onBack = onBack) { pad ->
		LazyColumn(
			modifier = Modifier,
			state = LocalSettingsListState.current,
			contentPadding = pad,
			verticalArrangement = Arrangement.spacedBy(2.dp)
		) {
			item {
				McpStatusHero(
					state = mcp,
					port = s.mcpPort,
					enabled = s.mcpEnabled,
					lan = s.mcpAllowLan
				)
			}

			item {
				UiSectionTitle(stringResource(R.string.settings_group_mcp))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.mcp_enable),
						summary = stringResource(R.string.mcp_enable_summary),
						checked = s.mcpEnabled,
						onCheckedChange = vm::setMcpEnabled
					)
					UiTextField(
						value = portText,
						onValueChange = { input ->
							val cleaned = input.filter { it.isDigit() }.take(5)
							portText = cleaned
							val v = cleaned.toIntOrNull()
							// 合法即提交；4 位以上仍非法（如 70000）才提示，避免输入途中反复刷 snackbar
							if (v != null && v in 1024..65535) {
								vm.setMcpPort(v)
							} else if (v != null && cleaned.length >= 4) {
								vm.notifyMcpPortInvalid()
							}
						},
						modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
						label = stringResource(R.string.mcp_port),
						enabled = s.mcpEnabled,
						singleLine = true,
						keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
					)
					UiSwitchRow(
						title = stringResource(R.string.mcp_allow_lan),
						summary = stringResource(R.string.mcp_allow_lan_summary),
						checked = s.mcpAllowLan,
						enabled = s.mcpEnabled,
						onCheckedChange = vm::setMcpAllowLan
					)
					UiArrowRow(
						title = stringResource(R.string.mcp_token),
						summary = if (s.mcpToken.isBlank()) {
							stringResource(R.string.mcp_token_unset)
						} else {
							maskToken(s.mcpToken)
						},
						onClick = { showToken = true }
					)
				}
			}

			item {
				UiSectionTitle(stringResource(R.string.mcp_connection_group))
				val endpoint = "http://127.0.0.1:${s.mcpPort}/mcp"
				val adbCmd = "adb forward tcp:${s.mcpPort} tcp:${s.mcpPort}"
				Column(
					modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
					verticalArrangement = Arrangement.spacedBy(8.dp)
				) {
					McpCopyCard(
						label = stringResource(R.string.mcp_endpoint_label),
						value = endpoint,
						hint = stringResource(R.string.mcp_endpoint_hint),
						enabled = s.mcpEnabled,
						onCopy = { vm.copyToClipboard(endpoint) }
					)
					McpCopyCard(
						label = stringResource(R.string.mcp_adb_command_label),
						value = adbCmd,
						hint = stringResource(R.string.mcp_adb_command_hint),
						enabled = s.mcpEnabled,
						onCopy = { vm.copyToClipboard(adbCmd) }
					)
				}
				UiNote(
					if (s.mcpAllowLan) {
						stringResource(R.string.mcp_lan_token_hint)
					} else {
						stringResource(R.string.mcp_connection_note)
					}
				)
			}

			item {
				UiSectionTitle(stringResource(R.string.mcp_capabilities_group))
				UiCard(
					modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
					contentPadding = PaddingValues(6.dp)
				) {
					McpCapabilityRow(
						title = stringResource(R.string.mcp_capability_updates_title),
						summary = stringResource(R.string.mcp_capability_updates_summary)
					)
					McpCapabilityRow(
						title = stringResource(R.string.mcp_capability_install_title),
						summary = stringResource(R.string.mcp_capability_install_summary)
					)
					McpCapabilityRow(
						title = stringResource(R.string.mcp_capability_diagnostics_title),
						summary = stringResource(R.string.mcp_capability_diagnostics_summary)
					)
				}
			}
		}
	}

	if (showToken) {
		McpTokenDialog(
			token = s.mcpToken,
			onDismiss = { showToken = false },
			onCopy = { vm.copyToClipboard(s.mcpToken) },
			onRegenerate = { vm.regenerateMcpToken() }
		)
	}
}

@Composable
private fun McpStatusHero(
	state: McpState,
	port: Int,
	enabled: Boolean,
	lan: Boolean
) {
	val colors = frontendColors()
	val hasError = state.error != null
	val running = state.running && !hasError
	val statusColor = when {
		hasError -> colors.error
		running -> colors.primary
		else -> colors.secondaryText
	}
	val statusIcon = when {
		hasError -> Icons.Rounded.Warning
		running -> Icons.Rounded.CheckCircle
		else -> Icons.Rounded.Cloud
	}
	val title = when {
		hasError -> stringResource(R.string.mcp_status_error)
		running -> stringResource(R.string.mcp_status_running)
		else -> stringResource(R.string.mcp_status_stopped)
	}
	val detail = when {
		hasError -> state.error.orEmpty()
		running -> stringResource(R.string.mcp_running_summary, state.boundAddress, state.port)
		enabled -> stringResource(R.string.mcp_starting_summary, port)
		else -> stringResource(R.string.mcp_stopped_summary)
	}

	UiCard(
		modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
		contentPadding = PaddingValues(16.dp)
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(14.dp)
		) {
			Box(
				modifier = Modifier
					.size(48.dp)
					.clip(CircleShape)
					.background(statusColor.copy(alpha = 0.14f)),
				contentAlignment = Alignment.Center
			) {
				UiIcon(
					imageVector = statusIcon,
					contentDescription = null,
					tint = statusColor,
					size = 26.dp
				)
			}
			Column(
				modifier = Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(2.dp)
			) {
				UiText(
					text = title,
					style = UiTextStyle.Heading,
					color = if (hasError) colors.error else colors.onSurface,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				UiText(
					text = detail,
					style = UiTextStyle.Caption,
					color = if (hasError) colors.error else colors.secondaryText
				)
			}
			if (running && lan) {
				Box(
					modifier = Modifier
						.clip(RoundedCornerShape(50))
						.background(colors.primary.copy(alpha = 0.14f))
						.padding(horizontal = 10.dp, vertical = 4.dp)
				) {
					UiText(
						text = stringResource(R.string.mcp_lan_badge),
						style = UiTextStyle.Tiny,
						color = colors.primary,
						maxLines = 1
					)
				}
			}
		}
	}
}

/** 可整卡点击复制的连接信息卡（端点 / ADB 命令）。 */
@Composable
private fun McpCopyCard(
	label: String,
	value: String,
	hint: String,
	enabled: Boolean,
	onCopy: () -> Unit
) {
	val colors = frontendColors()
	UiCard(
		modifier = Modifier.fillMaxWidth(),
		onClick = if (enabled) onCopy else null,
		contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(10.dp)
		) {
			Column(
				modifier = Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(4.dp)
			) {
				UiText(
					text = label,
					style = UiTextStyle.Caption,
					color = colors.secondaryText
				)
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(10.dp))
						.background(colors.chipContainer.copy(alpha = if (enabled) 0.72f else 0.4f))
						.padding(horizontal = 10.dp, vertical = 8.dp)
				) {
					Text(
						text = value,
						color = if (enabled) colors.onChipContainer else colors.secondaryText,
						fontSize = 12.sp,
						fontFamily = FontFamily.Monospace,
						maxLines = 2,
						overflow = TextOverflow.Ellipsis
					)
				}
				UiText(
					text = hint,
					style = UiTextStyle.Tiny,
					color = colors.secondaryText
				)
			}
			Box(
				modifier = Modifier
					.clip(RoundedCornerShape(50))
					.background(
						if (enabled) colors.primary.copy(alpha = 0.14f)
						else colors.secondaryText.copy(alpha = 0.10f)
					)
					.padding(horizontal = 10.dp, vertical = 6.dp)
			) {
				UiText(
					text = stringResource(R.string.mcp_copy),
					style = UiTextStyle.Tiny,
					color = if (enabled) colors.primary else colors.secondaryText
				)
			}
		}
	}
}

@Composable
private fun McpCapabilityRow(title: String, summary: String) {
	val colors = frontendColors()
	Row(
		modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
		verticalAlignment = Alignment.Top,
		horizontalArrangement = Arrangement.spacedBy(10.dp)
	) {
		Box(
			modifier = Modifier
				.padding(top = 2.dp)
				.size(22.dp)
				.clip(CircleShape)
				.background(colors.primary.copy(alpha = 0.14f)),
			contentAlignment = Alignment.Center
		) {
			UiIcon(
				imageVector = Icons.Rounded.CheckCircle,
				contentDescription = null,
				tint = colors.primary,
				size = 14.dp
			)
		}
		Column(
			modifier = Modifier.weight(1f),
			verticalArrangement = Arrangement.spacedBy(2.dp)
		) {
			UiText(text = title, style = UiTextStyle.Body, color = colors.onSurface)
			UiText(text = summary, style = UiTextStyle.Caption, color = colors.secondaryText)
		}
	}
}

/**
 * 令牌打码：只保留首尾各 2 位。
 *
 * 中间**不按原长度铺满圆点** —— 原实现是 `•`.repeat(len-4)，64 位令牌会变成
 * 60 个连续的「•」。这些字符没有断行机会，在 summary 里会整段折行，
 * 实测把一张卡片撑成 4 行。改成固定 8 个点，宽度可控，信息量足够
 * （用户只需确认「令牌已设置」+ 首尾字符）。
 */
private fun maskToken(token: String): String = when {
	token.isEmpty() -> ""
	token.length <= 6 -> "•".repeat(token.length)
	else -> token.take(2) + "••••••••" + token.takeLast(2)
}

@Composable
private fun McpTokenDialog(
	token: String,
	onDismiss: () -> Unit,
	onCopy: () -> Unit,
	onRegenerate: () -> Unit
) {
	val colors = frontendColors()
	UiDialog(
		title = stringResource(R.string.mcp_token_dialog_title),
		summary = stringResource(R.string.mcp_token_dialog_summary),
		onDismissRequest = onDismiss
	) {
		Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.clip(RoundedCornerShape(12.dp))
					.background(colors.chipContainer.copy(alpha = 0.72f))
					.padding(horizontal = 12.dp, vertical = 10.dp),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(8.dp)
			) {
				UiIcon(
					imageVector = Icons.Rounded.Lock,
					contentDescription = null,
					tint = colors.primary,
					size = 16.dp
				)
				Text(
					text = token.ifBlank { stringResource(R.string.mcp_token_unset) },
					modifier = Modifier.weight(1f),
					color = colors.onChipContainer,
					fontSize = 12.sp,
					fontFamily = FontFamily.Monospace
				)
			}
			Row(
				modifier = Modifier.fillMaxWidth(),
				horizontalArrangement = Arrangement.spacedBy(10.dp)
			) {
				UiTextButton(
					text = stringResource(R.string.mcp_token_copy),
					onClick = onCopy,
					enabled = token.isNotBlank()
				)
				UiTextButton(
					text = stringResource(R.string.mcp_token_regenerate),
					onClick = onRegenerate
				)
			}
			UiButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
				UiText(
					text = stringResource(R.string.close),
					style = UiTextStyle.Label,
					color = colors.onPrimary
				)
			}
		}
	}
}