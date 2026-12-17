package com.qm.updater.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.extension.InstalledSourceExtension
import com.qm.updater.data.extension.SourceExtensionParser
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.viewmodel.SettingsViewModel

private const val EXTENSION_WIKI_URL = "https://github.com/MCheng404/qm-updater/wiki/Source-Extensions"

/**
 * 扩展设置：用户/开发者可手写声明式 JSON 清单，或粘贴 URL 拉取远程清单，
 * 安装后与内置源一起参与应用搜索与更新检查。
 *
 * 清单只描述 HTTP 端点与 JSON 字段路径，不执行任何代码；编写规范见 GitHub Wiki。
 */
@Composable
fun ExtensionSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val extensions by vm.extensions().collectAsStateWithLifecycle()
    val operation by vm.extensionOperation().collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val remoteLabel = stringResource(R.string.extension_source_remote)

    SettingsSubPage(title = stringResource(R.string.settings_extensions), onBack = onBack) { pad ->
        LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
            item {
                UiSectionTitle(stringResource(R.string.extensions_installed))
                if (extensions.isEmpty()) {
                    UiNote(stringResource(R.string.extensions_empty))
                }
            }

            extensions.forEach { extension ->
                item(key = "extension-${extension.id}") {
                    ExtensionRow(
                        extension = extension,
                        remoteLabel = remoteLabel,
                        operation = operation,
                        onEnabledChange = { enabled -> vm.setExtensionEnabled(extension.id, enabled) },
                        onRefresh = { vm.refreshExtension(extension.id) },
                        onRemove = { vm.removeExtension(extension.id) }
                    )
                }
            }

            item {
                UiSectionTitle(stringResource(R.string.extensions_add_title))
            }

            item {
                UiSectionTitle(stringResource(R.string.extensions_url_group))
                ExtensionUrlForm(
                    busy = operation.busy,
                    pulling = operation.busy && operation.busyId == SettingsViewModel.PULL_BUSY_ID,
                    onInput = vm::clearExtensionError,
                    onPull = vm::pullExtension
                )
            }

            item {
                UiSectionTitle(stringResource(R.string.extensions_json_group))
                ExtensionJsonForm(
                    busy = operation.busy,
                    onInput = vm::clearExtensionError,
                    onSave = vm::saveExtensionJson
                )
                UiNote(stringResource(R.string.extensions_json_help))
                operation.error?.let { error -> ExtensionErrorNote(error) }
            }

            item {
                UiSectionTitle(stringResource(R.string.extensions_docs_title))
                UiNote(stringResource(R.string.extensions_docs_note))
                UiGroup {
                    UiArrowRow(
                        title = stringResource(R.string.extensions_wiki_title),
                        summary = stringResource(R.string.extensions_wiki_summary),
                        onClick = {
                            runCatching { uriHandler.openUri(EXTENSION_WIKI_URL) }
                        }
                    )
                }
                UiNote(stringResource(R.string.extensions_advanced_note))
            }
        }
    }
}

@Composable
private fun ExtensionRow(
    extension: InstalledSourceExtension,
    remoteLabel: String,
    operation: SettingsViewModel.ExtensionOperation,
    onEnabledChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onRemove: () -> Unit
) {
    val summary = buildString {
        if (extension.manifest.description.isNotBlank()) {
            append(extension.manifest.description).append('\n')
        }
        append(extension.manifest.id).append(" · v").append(extension.manifest.version)
        if (extension.sourceUrl.isNotBlank()) append(" · ").append(remoteLabel)
    }
    val refreshing = operation.busy && operation.busyId == extension.id
    UiGroup {
        UiSwitchRow(
            title = extension.manifest.name,
            summary = summary,
            checked = extension.enabled,
            enabled = !operation.busy,
            onCheckedChange = onEnabledChange
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (extension.sourceUrl.isNotBlank()) {
                UiTextButton(
                    text = stringResource(
                        if (refreshing) R.string.extension_refreshing else R.string.extension_refresh
                    ),
                    onClick = onRefresh,
                    enabled = !operation.busy
                )
            }
            UiTextButton(
                text = stringResource(R.string.extension_remove),
                onClick = onRemove,
                enabled = !operation.busy
            )
        }
    }
}

@Composable
private fun ExtensionUrlForm(
    busy: Boolean,
    pulling: Boolean,
    onInput: () -> Unit,
    onPull: (String) -> Unit
) {
    var url by rememberSaveable { mutableStateOf("") }
    UiGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
            UiTextButton(
                text = stringResource(
                    if (pulling) R.string.extensions_pulling else R.string.extensions_pull
                ),
                onClick = { onPull(url.trim()) },
                enabled = !busy && url.isNotBlank()
            )
        }
    }
}

@Composable
private fun ExtensionJsonForm(
    busy: Boolean,
    onInput: () -> Unit,
    onSave: (String) -> Boolean
) {
    var json by rememberSaveable { mutableStateOf("") }
    UiGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UiTextField(
                value = json,
                onValueChange = {
                    json = it
                    onInput()
                },
                label = stringResource(R.string.extensions_json_label),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 132.dp, max = 260.dp),
                singleLine = false
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UiTextButton(
                    text = stringResource(R.string.extensions_json_example),
                    onClick = {
                        json = SourceExtensionParser.exampleJson()
                        onInput()
                    },
                    enabled = !busy
                )
                UiTextButton(
                    text = stringResource(R.string.extensions_json_save),
                    onClick = {
                        if (onSave(json)) json = ""
                    },
                    enabled = !busy && json.isNotBlank()
                )
            }
        }
    }
}

@Composable
private fun ExtensionErrorNote(text: String) {
    UiText(
        text = text,
        style = UiTextStyle.Tiny,
        color = frontendColors().error,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 26.dp, vertical = 4.dp)
    )
}
