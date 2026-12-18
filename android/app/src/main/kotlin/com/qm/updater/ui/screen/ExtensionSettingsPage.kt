package com.qm.updater.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.extension.BuiltinExtensions
import com.qm.updater.data.extension.InstalledSourceExtension
import com.qm.updater.data.extension.SourceExtensionParser
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiButton
import com.qm.updater.ui.frontend.UiCard
import com.qm.updater.ui.frontend.UiDivider
import com.qm.updater.ui.frontend.UiIcon
import com.qm.updater.ui.frontend.UiInlineIconButton
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitch
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.viewmodel.SettingsViewModel

private const val EXTENSION_WIKI_URL = "https://github.com/MCheng404/qm-updater/wiki/Source-Extensions"

/**
 * 扩展设置：用户/开发者可手写声明式 JSON 清单，或粘贴 URL 拉取远程清单，
 * 安装后与内置源一起参与应用搜索与更新检查。
 *
 * 页面结构（自上而下）：
 * 1. 概览卡片：已安装 / 已启用 / 远程来源统计；
 * 2. 已安装扩展：每项一张独立卡片（图标、描述、版本与来源标签、开关、刷新/删除操作），空状态为独立卡片；
 * 3. 添加扩展：从 URL 拉取卡片 + 手写 JSON 卡片；
 * 4. 操作错误卡片（按需出现）；
 * 5. 文档入口卡片与说明。
 *
 * 清单只描述 HTTP 端点与 JSON 字段路径，不执行任何代码；编写规范见 GitHub Wiki。
 */
@Composable
fun ExtensionSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val extensions by vm.extensions().collectAsStateWithLifecycle()
    val operation by vm.extensionOperation().collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val remoteLabel = stringResource(R.string.extension_source_remote)
    val localLabel = stringResource(R.string.extensions_source_local)
    val builtinLabel = stringResource(R.string.extension_source_builtin)
    val hiddenBuiltinCount = BuiltinExtensions.all.count { builtin ->
        extensions.none { it.id == builtin.id }
    }

    SettingsSubPage(title = stringResource(R.string.settings_extensions), onBack = onBack) { pad ->
        LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
            item(key = "extensions-overview") {
                ExtensionOverviewCard(
                    installed = extensions.size,
                    enabled = extensions.count { it.enabled },
                    remote = extensions.count { it.sourceUrl.isNotBlank() }
                )
            }

            item(key = "extensions-installed-title") {
                UiSectionTitle(stringResource(R.string.extensions_installed))
            }

            if (extensions.isEmpty()) {
                item(key = "extensions-empty") {
                    ExtensionEmptyCard()
                }
            } else {
                items(extensions, key = { "extension-${it.id}" }) { extension ->
                    ExtensionCard(
                        extension = extension,
                        remoteLabel = remoteLabel,
                        localLabel = localLabel,
                        builtinLabel = builtinLabel,
                        operation = operation,
                        onEnabledChange = { enabled -> vm.setExtensionEnabled(extension.id, enabled) },
                        onRefresh = { vm.refreshExtension(extension.id) },
                        onRemove = { vm.removeExtension(extension.id) }
                    )
                }
            }

            if (hiddenBuiltinCount > 0) {
                item(key = "extensions-restore-builtin") {
                    UiCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        UiArrowRow(
                            title = stringResource(R.string.extensions_builtin_restore_title),
                            summary = stringResource(
                                R.string.extensions_builtin_restore_summary,
                                hiddenBuiltinCount
                            ),
                            onClick = vm::restoreBuiltinExtensions
                        )
                    }
                }
            }

            item(key = "extensions-cloud-cookies") {
                UiSectionTitle(stringResource(R.string.cloud_cookies_title))
                CloudCookieCard(
                    initialQuark = vm.cloudCookieQuark(),
                    initialBaidu = vm.cloudCookieBaidu(),
                    initialPan123 = vm.cloudCookiePan123(),
                    onSave = vm::saveCloudCookies
                )
            }

            item(key = "extensions-add-title") {
                UiSectionTitle(stringResource(R.string.extensions_add_title))
            }

            item(key = "extensions-url-form") {
                ExtensionUrlCard(
                    busy = operation.busy,
                    pulling = operation.busy && operation.busyId == SettingsViewModel.PULL_BUSY_ID,
                    onInput = vm::clearExtensionError,
                    onPull = vm::pullExtension
                )
            }

            item(key = "extensions-json-form") {
                ExtensionJsonCard(
                    busy = operation.busy,
                    onInput = vm::clearExtensionError,
                    onSave = vm::saveExtensionJson
                )
                UiNote(stringResource(R.string.extensions_json_help))
            }

            operation.error?.let { error ->
                item(key = "extensions-error") {
                    ExtensionErrorCard(error)
                }
            }

            item(key = "extensions-docs") {
                UiSectionTitle(stringResource(R.string.extensions_docs_title))
                ExtensionDocsCard(
                    onClick = { runCatching { uriHandler.openUri(EXTENSION_WIKI_URL) } }
                )
                UiNote(stringResource(R.string.extensions_docs_note))
                UiNote(stringResource(R.string.extensions_advanced_note))
            }
        }
    }
}

/** 顶部概览卡片：图标 + 启用情况 + 统计标签。 */
@Composable
private fun ExtensionOverviewCard(installed: Int, enabled: Int, remote: Int) {
    val colors = frontendColors()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(colors.accentContainer),
                contentAlignment = Alignment.Center
            ) {
                UiIcon(
                    imageVector = Icons.Rounded.Extension,
                    contentDescription = null,
                    tint = colors.primary,
                    size = 22.dp
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                UiText(
                    text = stringResource(R.string.extensions_overview_title),
                    style = UiTextStyle.Label,
                    color = colors.onCardContainer
                )
                UiText(
                    text = stringResource(R.string.extensions_summary, enabled, installed),
                    style = UiTextStyle.Tiny,
                    color = colors.secondaryText
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ExtensionStatPill(
                text = stringResource(R.string.extensions_stat_installed, installed),
                highlighted = false
            )
            ExtensionStatPill(
                text = stringResource(R.string.extensions_stat_enabled, enabled),
                highlighted = enabled > 0
            )
            if (remote > 0) {
                ExtensionStatPill(
                    text = stringResource(R.string.extensions_stat_remote, remote),
                    highlighted = false
                )
            }
        }
    }
}

@Composable
private fun ExtensionStatPill(text: String, highlighted: Boolean) {
    val colors = frontendColors()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (highlighted) colors.accentContainer else colors.chipContainer)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        UiText(
            text = text,
            style = UiTextStyle.Tiny,
            color = if (highlighted) colors.primary else colors.onChipContainer
        )
    }
}

/** 空状态卡片：插画式图标 + 标题 + 说明。 */
@Composable
private fun ExtensionEmptyCard() {
    val colors = frontendColors()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 22.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(colors.accentContainer),
                contentAlignment = Alignment.Center
            ) {
                UiIcon(
                    imageVector = Icons.Rounded.Extension,
                    contentDescription = null,
                    tint = colors.primary,
                    size = 27.dp
                )
            }
            UiText(
                text = stringResource(R.string.extensions_empty_title),
                style = UiTextStyle.Label,
                color = colors.onCardContainer
            )
            UiText(
                text = stringResource(R.string.extensions_empty),
                style = UiTextStyle.Tiny,
                color = colors.secondaryText,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** 已安装扩展卡片：图标 / 名称 / 描述 / 版本与来源标签 / 开关 + 操作行。 */
@Composable
private fun ExtensionCard(
    extension: InstalledSourceExtension,
    remoteLabel: String,
    localLabel: String,
    builtinLabel: String,
    operation: SettingsViewModel.ExtensionOperation,
    onEnabledChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = frontendColors()
    val refreshing = operation.busy && operation.busyId == extension.id
    val isBuiltin = extension.builtin
    val isRemote = extension.sourceUrl.isNotBlank()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.accentContainer),
                contentAlignment = Alignment.Center
            ) {
                UiIcon(
                    imageVector = when {
                        isBuiltin -> Icons.Rounded.AutoAwesome
                        isRemote -> Icons.Rounded.CloudDownload
                        else -> Icons.Rounded.Code
                    },
                    contentDescription = null,
                    tint = colors.primary,
                    size = 20.dp
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                UiText(
                    text = extension.manifest.name,
                    style = UiTextStyle.Label,
                    color = colors.onCardContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (extension.manifest.description.isNotBlank()) {
                    UiText(
                        text = extension.manifest.description,
                        style = UiTextStyle.Caption,
                        color = colors.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExtensionTagPill(text = "v${extension.manifest.version}")
                    when {
                        isBuiltin -> ExtensionTagPill(
                            text = builtinLabel,
                            icon = Icons.Rounded.AutoAwesome,
                            tint = colors.primary
                        )
                        else -> ExtensionTagPill(
                            text = if (isRemote) remoteLabel else localLabel,
                            icon = if (isRemote) Icons.Rounded.CloudDownload else Icons.Rounded.Code,
                            tint = if (isRemote) colors.primary else colors.secondaryText
                        )
                    }
                }
                UiText(
                    text = extension.manifest.id,
                    style = UiTextStyle.Tiny,
                    color = colors.secondaryText.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            UiSwitch(
                checked = extension.enabled,
                onCheckedChange = onEnabledChange,
                enabled = !operation.busy
            )
        }
        UiDivider(modifier = Modifier.padding(horizontal = 14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isRemote && !isBuiltin) {
                ExtensionActionChip(
                    icon = Icons.Rounded.Refresh,
                    text = stringResource(
                        if (refreshing) R.string.extension_refreshing else R.string.extension_refresh
                    ),
                    onClick = onRefresh,
                    enabled = !operation.busy
                )
            }
            Spacer(Modifier.weight(1f))
            UiInlineIconButton(onClick = onRemove, enabled = !operation.busy, size = 40.dp) {
                UiIcon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.extension_remove),
                    tint = if (operation.busy) colors.secondaryText else colors.error,
                    size = 20.dp
                )
            }
        }
    }
}

/** 网盘直链解析的可选 Cookie 配置卡片。 */
@Composable
private fun CloudCookieCard(
    initialQuark: String,
    initialBaidu: String,
    initialPan123: String,
    onSave: (String, String, String) -> Unit
) {
    var quark by rememberSaveable { mutableStateOf(initialQuark) }
    var baidu by rememberSaveable { mutableStateOf(initialBaidu) }
    var pan123 by rememberSaveable { mutableStateOf(initialPan123) }
    val colors = frontendColors()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        ExtensionFormHeader(
            icon = Icons.Rounded.CloudDownload,
            title = stringResource(R.string.cloud_cookies_title),
            hint = stringResource(R.string.cloud_cookies_hint)
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UiTextField(
                value = quark,
                onValueChange = { quark = it },
                label = stringResource(R.string.cloud_cookie_quark),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            UiTextField(
                value = baidu,
                onValueChange = { baidu = it },
                label = stringResource(R.string.cloud_cookie_baidu),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            UiTextField(
                value = pan123,
                onValueChange = { pan123 = it },
                label = stringResource(R.string.cloud_cookie_pan123),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            UiButton(
                onClick = { onSave(quark, baidu, pan123) },
                modifier = Modifier.fillMaxWidth()
            ) {
                UiText(
                    text = stringResource(R.string.cloud_cookies_save),
                    style = UiTextStyle.Label,
                    color = colors.onPrimary
                )
            }
        }
    }
}

@Composable
private fun ExtensionTagPill(
    text: String,
    icon: ImageVector? = null,
    tint: Color? = null
) {
    val colors = frontendColors()
    val fg = tint ?: colors.onChipContainer
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(colors.chipContainer)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            UiIcon(imageVector = icon, contentDescription = null, tint = fg, size = 12.dp)
        }
        UiText(text = text, style = UiTextStyle.Tiny, color = fg)
    }
}

@Composable
private fun ExtensionActionChip(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val colors = frontendColors()
    val fg = if (enabled) colors.primary else colors.secondaryText
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) colors.chipContainer else colors.chipContainer.copy(alpha = 0.45f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        UiIcon(imageVector = icon, contentDescription = null, tint = fg, size = 15.dp)
        UiText(text = text, style = UiTextStyle.Tiny, color = fg)
    }
}

/** 从 URL 拉取扩展：独立卡片 + 全宽主按钮。 */
@Composable
private fun ExtensionUrlCard(
    busy: Boolean,
    pulling: Boolean,
    onInput: () -> Unit,
    onPull: (String) -> Unit
) {
    var url by rememberSaveable { mutableStateOf("") }
    val colors = frontendColors()
    val canPull = !busy && url.isNotBlank()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        ExtensionFormHeader(
            icon = Icons.Rounded.Link,
            title = stringResource(R.string.extensions_url_group),
            hint = stringResource(R.string.extensions_url_hint)
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UiTextField(
                value = url,
                onValueChange = {
                    url = it
                    onInput()
                },
                label = stringResource(R.string.extensions_url_label),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            UiButton(
                onClick = { onPull(url.trim()) },
                modifier = Modifier.fillMaxWidth(),
                enabled = canPull
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (pulling) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            color = colors.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        UiIcon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            size = 16.dp
                        )
                    }
                    UiText(
                        text = stringResource(
                            if (pulling) R.string.extensions_pulling else R.string.extensions_pull
                        ),
                        style = UiTextStyle.Label,
                        color = colors.onPrimary
                    )
                }
            }
        }
    }
}

/** 手写 JSON 扩展：独立卡片 + 示例/保存操作行。 */
@Composable
private fun ExtensionJsonCard(
    busy: Boolean,
    onInput: () -> Unit,
    onSave: (String) -> Boolean
) {
    var json by rememberSaveable { mutableStateOf("") }
    val colors = frontendColors()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        ExtensionFormHeader(
            icon = Icons.Rounded.Code,
            title = stringResource(R.string.extensions_json_group),
            hint = stringResource(R.string.extensions_json_hint)
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UiTextField(
                value = json,
                onValueChange = {
                    json = it
                    onInput()
                },
                label = stringResource(R.string.extensions_json_label),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 150.dp, max = 260.dp),
                singleLine = false
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExtensionActionChip(
                    icon = Icons.Rounded.AutoAwesome,
                    text = stringResource(R.string.extensions_json_example),
                    onClick = {
                        json = SourceExtensionParser.exampleJson()
                        onInput()
                    },
                    enabled = !busy
                )
                Spacer(Modifier.weight(1f))
                UiButton(
                    onClick = {
                        if (onSave(json)) json = ""
                    },
                    enabled = !busy && json.isNotBlank()
                ) {
                    UiText(
                        text = stringResource(R.string.extensions_json_save),
                        style = UiTextStyle.Label,
                        color = colors.onPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtensionFormHeader(icon: ImageVector, title: String, hint: String) {
    val colors = frontendColors()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colors.accentContainer),
            contentAlignment = Alignment.Center
        ) {
            UiIcon(imageVector = icon, contentDescription = null, tint = colors.primary, size = 18.dp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            UiText(text = title, style = UiTextStyle.Label, color = colors.onCardContainer)
            UiText(text = hint, style = UiTextStyle.Tiny, color = colors.secondaryText)
        }
    }
}

/** 操作错误卡片：独立高亮错误容器，避免错误信息被表单淹没。 */
@Composable
private fun ExtensionErrorCard(text: String) {
    val colors = frontendColors()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(colors.error.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                UiIcon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = colors.error,
                    size = 17.dp
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                UiText(
                    text = stringResource(R.string.extensions_error_title),
                    style = UiTextStyle.Label,
                    color = colors.error
                )
                UiText(
                    text = text,
                    style = UiTextStyle.Tiny,
                    color = colors.error
                )
            }
        }
    }
}

/** 文档入口卡片：整卡可点击跳转 GitHub Wiki。 */
@Composable
private fun ExtensionDocsCard(onClick: () -> Unit) {
    val colors = frontendColors()
    UiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        onClick = onClick,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.accentContainer),
                contentAlignment = Alignment.Center
            ) {
                UiIcon(
                    imageVector = Icons.Rounded.MenuBook,
                    contentDescription = null,
                    tint = colors.primary,
                    size = 20.dp
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                UiText(
                    text = stringResource(R.string.extensions_wiki_title),
                    style = UiTextStyle.Label,
                    color = colors.onCardContainer
                )
                UiText(
                    text = stringResource(R.string.extensions_wiki_summary),
                    style = UiTextStyle.Tiny,
                    color = colors.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            UiIcon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.secondaryText,
                size = 20.dp
            )
        }
    }
}