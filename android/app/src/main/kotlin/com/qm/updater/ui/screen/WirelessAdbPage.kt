package com.qm.updater.ui.screen

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.qm.updater.R
import com.qm.updater.adb.AdbDiscovery
import com.qm.updater.adb.AdbManager
import com.qm.updater.adb.AdbPairingService
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiArrowRow
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiText
import com.qm.updater.ui.frontend.UiTextButton
import com.qm.updater.ui.frontend.UiTextField
import com.qm.updater.ui.frontend.UiTextStyle
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.util.WirelessDebugging
import com.qm.updater.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 无线调试 ADB（应用自研协议，与 Shizuku 完全独立）。
 *
 * 流程：
 *  1. 打开系统「无线调试」→「使用配对码配对设备」，系统弹窗显示 6 位配对码与 IP:端口；
 *  2. 本页通过 mDNS 自动发现 `_adb-tls-pairing._tcp` 填入地址/端口（也可手动输入），
 *     填入配对码后点击「开始配对」：应用用自己生成的 RSA 密钥完成 TLS 1.3 + SPAKE2 配对，
 *     设备把应用公钥写入授权列表；
 *  3. 配对成功后通过 `_adb-tls-connect._tcp` 发现连接端口并保存；之后安装方式选择
 *     「无线 ADB」或自动模式下即可静默安装（自研 ADB 通道）。
 */
@Composable
fun WirelessAdbPage(vm: SettingsViewModel, onBack: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val unusedVm = vm
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = frontendColors()
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var developerOptions by remember { mutableStateOf(WirelessDebugging.isDeveloperOptionsEnabled(context)) }
    var wirelessEnabled by remember { mutableStateOf(WirelessDebugging.isEnabled(context)) }
    var endpoint by remember { mutableStateOf(AdbManager.endpoint(context)) }
    var pairHost by rememberSaveable { mutableStateOf("") }
    var pairPort by rememberSaveable { mutableStateOf("") }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var pairFound by remember { mutableStateOf<String?>(null) }
    var connectFound by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf("") }
    var discoverNonce by remember { mutableStateOf(0) }

    var localNetworkGranted by remember { mutableStateOf(hasLocalNetworkPermission(context)) }
    var requestedLocalNetwork by rememberSaveable { mutableStateOf(false) }
    var notificationsAllowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    var wantNotificationPairing by remember { mutableStateOf(false) }

    fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    // 通知权限（Android 13+）回调：授权后由下方 LaunchedEffect 自动继续启动配对服务
    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsAllowed = granted || NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (!notificationsAllowed) {
            toast(context, R.string.wireless_adb_notify_permission)
            wantNotificationPairing = false
        }
    }

    // Android 17 (targetSdk 37) 的本地网络权限：NsdManager/mDNS 发现无线调试配对服务所必需
    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val ok = granted || hasLocalNetworkPermission(context)
        localNetworkGranted = ok
        if (!ok) {
            wantNotificationPairing = false
            toast(context, R.string.wireless_adb_local_network_denied)
        }
    }

    LaunchedEffect(Unit) {
        if (!localNetworkGranted && !requestedLocalNetwork) {
            requestedLocalNetwork = true
            localNetworkPermission()?.let { localNetworkPermissionLauncher.launch(it) }
        }
    }

    // 两档权限都满足后启动通知栏配对服务
    LaunchedEffect(localNetworkGranted, notificationsAllowed, wantNotificationPairing) {
        if (!wantNotificationPairing) return@LaunchedEffect
        if (!localNetworkGranted) return@LaunchedEffect
        if (!notificationsAllowed) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                toast(context, R.string.wireless_adb_notify_permission)
                wantNotificationPairing = false
            }
            return@LaunchedEffect
        }
        wantNotificationPairing = false
        AdbPairingService.start(context)
        toast(context, R.string.wireless_adb_notify_started)
    }

    fun startNotificationPairing() {
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (!localNetworkGranted && !hasLocalNetworkPermission(context)) {
            val permission = localNetworkPermission()
            if (permission != null) {
                wantNotificationPairing = true
                localNetworkPermissionLauncher.launch(permission)
                return
            }
            localNetworkGranted = true
        }
        localNetworkGranted = true
        wantNotificationPairing = true
    }

    DisposableEffect(lifecycleOwner, discoverNonce, localNetworkGranted) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                developerOptions = WirelessDebugging.isDeveloperOptionsEnabled(context)
                wirelessEnabled = WirelessDebugging.isEnabled(context)
                endpoint = AdbManager.endpoint(context)
                notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
                if (!localNetworkGranted && hasLocalNetworkPermission(context)) {
                    localNetworkGranted = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        // 持续发现配对服务：只在系统配对弹窗打开期间存在（无本地网络权限时不发起，避免系统弹窗）
        val pairingHandle = if (localNetworkGranted) {
            AdbDiscovery.discover(context, AdbDiscovery.SERVICE_PAIRING) { host, port ->
                post {
                    pairHost = host
                    pairPort = port.toString()
                    pairFound = "$host:$port"
                }
            }
        } else {
            null
        }
        // 持续发现连接服务：配对完成后设备开始广播，用于保存连接端口
        val connectHandle = if (localNetworkGranted) {
            AdbDiscovery.discover(context, AdbDiscovery.SERVICE_CONNECT) { host, port ->
                post {
                    connectFound = "$host:$port"
                    if (AdbManager.isPaired(context)) {
                        AdbManager.saveEndpoint(context, host, port, AdbManager.deviceGuid(context))
                        endpoint = AdbManager.endpoint(context)
                    }
                }
            }
        } else {
            null
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pairingHandle?.close()
            connectHandle?.close()
        }
    }

    SettingsSubPage(title = stringResource(R.string.wireless_adb_title), onBack = onBack) { pad ->
        LazyColumn(
            modifier = Modifier,
            state = LocalSettingsListState.current,
            contentPadding = pad
        ) {
            item {
                UiSectionTitle(stringResource(R.string.wireless_adb_status_title))
                UiGroup {
                    UiArrowRow(
                        title = stringResource(R.string.wireless_adb_self_title),
                        summary = if (endpoint != null) {
                            stringResource(R.string.wireless_adb_paired_at, endpoint!!.host, endpoint!!.port)
                        } else {
                            stringResource(R.string.wireless_adb_unpaired)
                        },
                        onClick = {}
                    )
                    UiArrowRow(
                        title = stringResource(R.string.wireless_adb_dev_options),
                        summary = stringResource(if (developerOptions) R.string.wireless_adb_enabled else R.string.wireless_adb_disabled),
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                        }
                    )
                    UiArrowRow(
                        title = stringResource(R.string.wireless_adb_wireless_debugging),
                        summary = stringResource(if (wirelessEnabled) R.string.wireless_adb_enabled else R.string.wireless_adb_disabled),
                        onClick = {
                            when (WirelessDebugging.open(context)) {
                                WirelessDebugging.Level.WIRELESS -> toast(context, R.string.wireless_adb_open_result_wireless)
                                WirelessDebugging.Level.DEVELOPER -> toast(context, R.string.wireless_adb_open_result_developer)
                                WirelessDebugging.Level.SETTINGS -> toast(context, R.string.wireless_adb_open_result_settings)
                                WirelessDebugging.Level.FAILED -> toast(context, R.string.wireless_adb_open_failed)
                            }
                        }
                    )
                }
                UiNote(stringResource(R.string.wireless_adb_self_note))
            }

            item {
                UiSectionTitle(stringResource(R.string.wireless_adb_pair_section))
                UiGroup {
                    UiArrowRow(
                        title = stringResource(R.string.wireless_adb_notify_title),
                        summary = stringResource(R.string.wireless_adb_notify_summary),
                        onClick = { startNotificationPairing() }
                    )
                }
                UiGroup {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        UiTextField(
                            value = pairHost,
                            onValueChange = { pairHost = it.trim() },
                            label = stringResource(R.string.wireless_adb_pair_host),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        )
                        UiTextField(
                            value = pairPort,
                            onValueChange = { value -> pairPort = value.filter { it.isDigit() }.take(5) },
                            label = stringResource(R.string.wireless_adb_pair_port),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        UiTextField(
                            value = pairCode,
                            onValueChange = { value -> pairCode = value.filter { it.isLetterOrDigit() }.take(8) },
                            label = stringResource(R.string.wireless_adb_pair_code),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                        )
                        UiText(
                            text = pairFound?.let { stringResource(R.string.wireless_adb_discovered, it) }
                                ?: stringResource(R.string.wireless_adb_not_discovered),
                            style = UiTextStyle.Tiny,
                            color = if (pairFound != null) colors.primary else colors.secondaryText
                        )
                        UiTextButton(
                            text = if (busy) stringResource(R.string.wireless_adb_busy) else stringResource(R.string.wireless_adb_pair_action),
                            enabled = !busy,
                            onClick = {
                                val port = pairPort.toIntOrNull()
                                if (pairHost.isBlank() || port == null || port !in 1..65535) {
                                    toast(context, R.string.wireless_adb_pair_invalid)
                                    return@UiTextButton
                                }
                                if (pairCode.isBlank()) {
                                    toast(context, R.string.wireless_adb_pair_code_missing)
                                    return@UiTextButton
                                }
                                busy = true
                                status = ""
                                scope.launch {
                                    val result = AdbManager.pair(context, pairHost, port, pairCode)
                                    busy = false
                                    if (result.success) {
                                        status = resources.getString(R.string.wireless_adb_pair_success)
                                        // 配对完成后重新启动一次发现，尽快拿到连接端口
                                        discoverNonce++
                                    } else {
                                        status = resources.getString(R.string.wireless_adb_pair_fail, result.error)
                                    }
                                }
                            }
                        )
                    }
                }
                UiNote(stringResource(R.string.wireless_adb_pairing_hint))
                if (status.isNotBlank()) {
                    UiNote(status)
                }
            }

            item {
                UiSectionTitle(stringResource(R.string.wireless_adb_connect_section))
                UiGroup {
                    UiArrowRow(
                        title = stringResource(R.string.wireless_adb_connect_endpoint),
                        summary = connectFound?.let { stringResource(R.string.wireless_adb_discovered, it) }
                            ?: stringResource(R.string.wireless_adb_not_discovered),
                        onClick = { discoverNonce++ }
                    )
                    UiArrowRow(
                        title = if (busy) stringResource(R.string.wireless_adb_busy) else stringResource(R.string.wireless_adb_test),
                        summary = testResult.ifBlank { stringResource(R.string.wireless_adb_test_summary) },
                        onClick = {
                            if (busy) return@UiArrowRow
                            busy = true
                            testResult = ""
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { AdbManager.test() }
                                busy = false
                                testResult = result
                            }
                        }
                    )
                    if (endpoint != null) {
                        UiArrowRow(
                            title = stringResource(R.string.wireless_adb_forget),
                            summary = stringResource(R.string.wireless_adb_forget_summary),
                            onClick = {
                                AdbManager.forget(context)
                                endpoint = null
                                testResult = ""
                                toast(context, R.string.wireless_adb_forgotten)
                            }
                        )
                    }
                }
                UiNote(stringResource(R.string.wireless_adb_connect_note))
            }

            item {
                UiSectionTitle(stringResource(R.string.wireless_adb_steps_title))
                UiGroup {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        UiText(text = stringResource(R.string.wireless_adb_self_step_1), style = UiTextStyle.Caption, color = colors.onSurface)
                        UiText(text = stringResource(R.string.wireless_adb_self_step_2), style = UiTextStyle.Caption, color = colors.onSurface)
                        UiText(text = stringResource(R.string.wireless_adb_self_step_3), style = UiTextStyle.Caption, color = colors.onSurface)
                        UiText(text = stringResource(R.string.wireless_adb_self_step_4), style = UiTextStyle.Caption, color = colors.onSurface)
                    }
                }
            }
        }
    }
}

private fun toast(context: android.content.Context, resId: Int) {
    Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
}

private const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
private const val PERMISSION_NEARBY_WIFI_DEVICES = "android.permission.NEARBY_WIFI_DEVICES"

private fun localNetworkPermission(): String? = when {
    Build.VERSION.SDK_INT >= 37 -> PERMISSION_ACCESS_LOCAL_NETWORK
    Build.VERSION.SDK_INT >= 36 -> PERMISSION_NEARBY_WIFI_DEVICES
    else -> null
}

private fun hasLocalNetworkPermission(context: Context): Boolean {
    val permission = localNetworkPermission() ?: return true
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}