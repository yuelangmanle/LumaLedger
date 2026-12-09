package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.FinanceCatalog
import com.example.sync.AccountBalanceMergePolicy
import com.example.sync.DiscoveredSyncPeer
import com.example.sync.DualPhoneSyncCoordinator
import com.example.sync.DualPhoneSyncPhase
import com.example.sync.DualPhoneSyncUiState
import com.example.sync.LumaNfcController
import com.example.sync.LumaQrCodeGenerator
import com.example.sync.SyncCommitSummary
import com.example.sync.SyncDiffReport
import com.example.sync.SyncPairingTicket
import com.example.sync.SyncScopeOptions
import com.example.sync.SyncTransportMode
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaTextField
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Dual-Phone Near-Field Bidirectional Sync & Smart Deduplication Hub.
 * Supports NFC Tap-to-Pair (HCE Type 4 + ReaderMode), Wi-Fi LAN NSD, Wi-Fi Direct P2P,
 * Bluetooth Classic RFCOMM, pure-Kotlin QR code + 6-digit PIN, and CameraX + ML Kit optical scan.
 */
@Composable
fun DualPhoneSyncScreen(
    activity: Activity,
    syncState: DualPhoneSyncUiState,
    coordinator: DualPhoneSyncCoordinator,
    onShowToast: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val nfcStatus = remember(syncState.phase, syncState.mode) { LumaNfcController.checkStatus(context) }

    var scannerDialogOpen by remember { mutableStateOf(false) }
    var manualConnectDialogOpen by remember { mutableStateOf(false) }
    var pinPromptPeer by remember { mutableStateOf<DiscoveredSyncPeer?>(null) }
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    BackHandler {
        coordinator.stopActiveTransports()
        onDismiss()
    }

    // Lifecycle-scoped NFC HCE Host broadcast & ReaderMode (zero idle drain)
    DisposableEffect(syncState.phase, syncState.mode, syncState.activeTicket) {
        val ticket = syncState.activeTicket
        val hostingNfc = syncState.phase == DualPhoneSyncPhase.HOSTING && ticket != null
        val readingNfc = syncState.mode == SyncTransportMode.NFC_LAN &&
            (syncState.phase == DualPhoneSyncPhase.IDLE || syncState.phase == DualPhoneSyncPhase.DISCOVERING)

        if (hostingNfc && ticket != null) {
            LumaNfcController.disableReaderMode(activity)
            LumaNfcController.enableHostTapBroadcast(activity, ticket.toUriString())
        } else if (readingNfc && nfcStatus.hasNfcHardware && nfcStatus.isNfcEnabled) {
            LumaNfcController.disableHostTapBroadcast(activity)
            LumaNfcController.enableReaderMode(activity) { incomingTicket ->
                onShowToast("NFC 碰一碰成功，正在建立加密同步通道…", false)
                coordinator.connectWithTicket(incomingTicket, sourceLabel = "NFC 碰一碰")
            }
        } else {
            LumaNfcController.disableHostTapBroadcast(activity)
            LumaNfcController.disableReaderMode(activity)
        }

        onDispose {
            LumaNfcController.disableHostTapBroadcast(activity)
            LumaNfcController.disableReaderMode(activity)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scannerDialogOpen = true
        } else {
            onShowToast("未授予相机权限，可使用「粘贴口令」或「手动输入」连接", true)
        }
    }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            pendingPermissionAction?.invoke()
        } else {
            onShowToast("缺少近场连接所需的系统权限，请在系统设置中开启后重试", true)
        }
        pendingPermissionAction = null
    }

    fun runWithPermissions(permissions: Array<String>, action: () -> Unit) {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingPermissionAction = action
            multiPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    fun wifiDirectPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun bluetoothPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun launchOpticalScanner() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scannerDialogOpen = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun pasteAndConnectClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        val ticket = SyncPairingTicket.parseFromUriOrText(text)
        if (ticket != null) {
            coordinator.connectWithTicket(ticket, sourceLabel = "剪贴板口令")
        } else {
            onShowToast("剪贴板中未找到光羽配对口令，请先在另一台手机点击「复制配对口令」", true)
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LumaAmbientBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = navBottom + 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Header
            item {
                LumaModalHeader(
                    eyebrow = "DUAL-PHONE SYNC",
                    title = "双机近场同步中心",
                    subtitle = "本机：${syncState.localDeviceName}" +
                        if (syncState.localLanIp.isNotBlank()) " · LAN ${syncState.localLanIp}" else " · 未连局域网",
                    onDismiss = {
                        coordinator.stopActiveTransports()
                        onDismiss()
                    }
                )
            }

            // 2. Sync Scope Options Card
            item {
                SyncScopeCard(
                    scope = syncState.scopeOptions,
                    enabled = syncState.phase != DualPhoneSyncPhase.COMMITTING &&
                        syncState.phase != DualPhoneSyncPhase.EXCHANGING,
                    onUpdateScope = coordinator::updateScopeOptions
                )
            }

            // 3. 4-Transport Mode Selector (hidden only during Diff Preview / Commit / Completed)
            if (syncState.phase != DualPhoneSyncPhase.DIFF_PREVIEW &&
                syncState.phase != DualPhoneSyncPhase.COMMITTING &&
                syncState.phase != DualPhoneSyncPhase.COMPLETED
            ) {
                item {
                    TransportModeSelector(
                        selected = syncState.mode,
                        onSelect = { mode ->
                            coordinator.selectMode(mode)
                        }
                    )
                }
            }

            // 4. Phase-Driven Workspace
            when (syncState.phase) {
                DualPhoneSyncPhase.DIFF_PREVIEW -> {
                    val diff = syncState.diffReport
                    if (diff != null) {
                        item {
                            SyncDiffPreviewSection(
                                diff = diff,
                                balancePolicy = syncState.balancePolicy,
                                onSelectBalancePolicy = coordinator::updateBalancePolicy,
                                onConfirmMerge = coordinator::confirmAndApplyMerge,
                                onCancel = coordinator::resetToIdle
                            )
                        }
                    }
                }

                DualPhoneSyncPhase.COMPLETED -> {
                    val summary = syncState.commitSummary
                    if (summary != null) {
                        item {
                            SyncCompletedSection(
                                summary = summary,
                                onBackToLedger = {
                                    coordinator.resetToIdle()
                                    onDismiss()
                                },
                                onSyncAgain = coordinator::resetToIdle
                            )
                        }
                    }
                }

                DualPhoneSyncPhase.CONNECTING,
                DualPhoneSyncPhase.EXCHANGING,
                DualPhoneSyncPhase.COMMITTING -> {
                    item {
                        SyncInProgressCard(
                            phase = syncState.phase,
                            statusMessage = syncState.statusMessage,
                            onCancel = if (syncState.phase != DualPhoneSyncPhase.COMMITTING) {
                                coordinator::resetToIdle
                            } else null
                        )
                    }
                }

                DualPhoneSyncPhase.ERROR -> {
                    item {
                        SyncErrorCard(
                            errorMessage = syncState.errorMessage ?: "同步连接中断",
                            onReset = coordinator::resetToIdle
                        )
                    }
                }

                DualPhoneSyncPhase.IDLE,
                DualPhoneSyncPhase.HOSTING,
                DualPhoneSyncPhase.DISCOVERING -> {
                    // Active QR + NFC Host Ticket Card
                    if (syncState.phase == DualPhoneSyncPhase.HOSTING && syncState.activeTicket != null) {
                        item {
                            HostingTicketCard(
                                ticket = syncState.activeTicket,
                                nfcStatus = nfcStatus,
                                onCopyTicket = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(
                                        ClipData.newPlainText("LumaSyncTicket", syncState.activeTicket.toUriString())
                                    )
                                    onShowToast("已复制安全配对口令，可在另一台手机粘贴直连", false)
                                },
                                onStopHosting = coordinator::resetToIdle
                            )
                        }
                    } else if (syncState.phase == DualPhoneSyncPhase.HOSTING && syncState.mode == SyncTransportMode.BLUETOOTH) {
                        item {
                            ActiveRadarStatusCard(
                                title = "蓝牙离线接收服务已就绪",
                                subtitle = syncState.statusMessage,
                                accentColor = luma.sapphire,
                                onStop = coordinator::resetToIdle
                            )
                        }
                    }

                    // Mode-specific primary controls
                    item {
                        TransportActionCard(
                            syncState = syncState,
                            nfcStatus = nfcStatus,
                            onOpenNfcSettings = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                            },
                            onStartNfcOrLanHost = coordinator::startLanOrNfcHosting,
                            onStartLanDiscovery = coordinator::startLanDiscovery,
                            onStartWifiDirect = {
                                runWithPermissions(wifiDirectPermissions()) {
                                    coordinator.startWifiDirectDiscovery()
                                }
                            },
                            onStartBluetoothHost = {
                                runWithPermissions(bluetoothPermissions()) {
                                    coordinator.startBluetoothHosting()
                                }
                            },
                            onStartBluetoothScan = {
                                runWithPermissions(bluetoothPermissions()) {
                                    coordinator.startBluetoothScan()
                                }
                            },
                            onOpenOpticalScanner = ::launchOpticalScanner,
                            onPasteTicket = ::pasteAndConnectClipboard,
                            onOpenManualInput = { manualConnectDialogOpen = true }
                        )
                    }

                    // Discovered peers list
                    if (syncState.phase == DualPhoneSyncPhase.DISCOVERING || syncState.discoveredPeers.isNotEmpty()) {
                        item {
                            DiscoveredPeersCard(
                                isScanning = syncState.phase == DualPhoneSyncPhase.DISCOVERING,
                                statusMessage = syncState.statusMessage,
                                peers = syncState.discoveredPeers,
                                onStopScan = coordinator::resetToIdle,
                                onPeerClick = { peer ->
                                    when (peer.transport) {
                                        SyncTransportMode.LAN_WIFI, SyncTransportMode.NFC_LAN -> {
                                            pinPromptPeer = peer
                                        }
                                        SyncTransportMode.WIFI_DIRECT -> {
                                            coordinator.connectWifiDirectPeer(peer)
                                        }
                                        SyncTransportMode.BLUETOOTH -> {
                                            coordinator.connectBluetoothPeer(peer)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Full-screen CameraX + ML Kit Optical Scanner
    if (scannerDialogOpen) {
        DualPhoneOpticalScannerDialog(
            onTicketDetected = { ticket ->
                scannerDialogOpen = false
                coordinator.connectWithTicket(ticket, sourceLabel = "光学识码")
            },
            onRequestManualInput = { manualConnectDialogOpen = true },
            onDismiss = { scannerDialogOpen = false }
        )
    }

    // 6-digit PIN prompt when connecting to an NSD-discovered LAN peer
    pinPromptPeer?.let { targetPeer ->
        var pinInput by remember(targetPeer.id) { mutableStateOf("") }
        val pinValid = pinInput.filter { it.isDigit() }.length == 6
        LumaGlassDialog(
            title = "输入「${targetPeer.displayName}」的 6 位配对码",
            onDismiss = { pinPromptPeer = null },
            eyebrow = "SECURITY PIN",
            subtitle = "地址 ${targetPeer.hostAddress}:${targetPeer.port} · HMAC-SHA256 双向校验",
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = { pinPromptPeer = null }
                )
                LumaPrimaryButton(
                    text = "立即同步",
                    enabled = pinValid,
                    onClick = {
                        val p = pinPromptPeer
                        pinPromptPeer = null
                        if (p != null) {
                            coordinator.connectLanPeerWithPin(p, pinInput)
                        }
                    }
                )
            }
        ) {
            LumaTextField(
                value = pinInput,
                onValueChange = { raw -> pinInput = raw.filter { ch -> ch.isDigit() }.take(6) },
                label = "6 位数字安全配对码",
                placeholder = "查看另一台手机屏幕上的 6 位数字",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_lan_pin_input")
            )
        }
    }

    // Manual IP + Port + 6-digit PIN / Paste dialog
    if (manualConnectDialogOpen) {
        var ipInput by remember { mutableStateOf("") }
        var portInput by remember { mutableStateOf(SyncPairingTicket.DEFAULT_LAN_PORT.toString()) }
        var pinInput by remember { mutableStateOf("") }
        val manualValid = ipInput.trim().count { it == '.' } == 3 &&
            pinInput.filter { it.isDigit() }.length == 6
        LumaGlassDialog(
            title = "手动局域网配对连接",
            onDismiss = { manualConnectDialogOpen = false },
            eyebrow = "MANUAL PAIRING",
            subtitle = "输入主机手机显示的局域网 IP 与 6 位安全配对码",
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = { manualConnectDialogOpen = false }
                )
                LumaPrimaryButton(
                    text = "建立连接",
                    enabled = manualValid,
                    onClick = {
                        val cleanIp = ipInput.trim()
                        val cleanPort = portInput.toIntOrNull()?.takeIf { it in 1024..65535 }
                            ?: SyncPairingTicket.DEFAULT_LAN_PORT
                        val cleanPin = pinInput.filter { it.isDigit() }
                        manualConnectDialogOpen = false
                        coordinator.connectWithTicket(
                            SyncPairingTicket(
                                deviceName = "手动配对设备",
                                hostIp = cleanIp,
                                port = cleanPort,
                                pin = cleanPin,
                                modeHint = "LAN"
                            ),
                            sourceLabel = "手动 IP 配对"
                        )
                    }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LumaTextField(
                    value = ipInput,
                    onValueChange = { raw -> ipInput = raw.trim() },
                    label = "对端手机局域网 IP",
                    placeholder = "例如 192.168.1.108",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LumaTextField(
                        value = portInput,
                        onValueChange = { raw -> portInput = raw.filter { ch -> ch.isDigit() }.take(5) },
                        label = "端口",
                        placeholder = "39482",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.42f)
                    )
                    LumaTextField(
                        value = pinInput,
                        onValueChange = { raw -> pinInput = raw.filter { ch -> ch.isDigit() }.take(6) },
                        label = "6 位安全码",
                        placeholder = "123456",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.58f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncScopeCard(
    scope: SyncScopeOptions,
    enabled: Boolean,
    onUpdateScope: (SyncScopeOptions) -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "本次同步数据范围",
                style = MaterialTheme.typography.titleSmall,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(luma.incomeGreen.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "必选：账单 · 账户 · 账本",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.incomeGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text("自定义分类与常用标签", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                Text("同名自动去重，不覆盖已有设置", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
            }
            Switch(
                checked = scope.includeCategoriesAndTags,
                enabled = enabled,
                onCheckedChange = { onUpdateScope(scope.copy(includeCategoriesAndTags = it)) }
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 6.dp),
            thickness = 0.5.dp,
            color = luma.hairline
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text("本地规则工坊与自学习记忆", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                Text("双机共享自动分类偏好与自定义规则", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
            }
            Switch(
                checked = scope.includeRulesAndMemory,
                enabled = enabled,
                onCheckedChange = { onUpdateScope(scope.copy(includeRulesAndMemory = it)) }
            )
        }
    }
}

@Composable
private fun TransportModeSelector(
    selected: SyncTransportMode,
    onSelect: (SyncTransportMode) -> Unit
) {
    val luma = LocalLumaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .lumaLiquidGlass(
                shape = RoundedCornerShape(20.dp),
                elevation = 4.dp,
                tintAlpha = if (luma.isDark) 0.56f else 0.72f
            )
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SyncTransportMode.entries.forEach { mode ->
            val active = mode == selected
            val icon: ImageVector = when (mode) {
                SyncTransportMode.NFC_LAN -> LumaIcons.Nfc
                SyncTransportMode.LAN_WIFI -> LumaIcons.Wifi
                SyncTransportMode.WIFI_DIRECT -> LumaIcons.Sensors
                SyncTransportMode.BLUETOOTH -> LumaIcons.Bluetooth
            }
            val shortTitle = when (mode) {
                SyncTransportMode.NFC_LAN -> "碰一碰"
                SyncTransportMode.LAN_WIFI -> "局域网"
                SyncTransportMode.WIFI_DIRECT -> "Wi-Fi直连"
                SyncTransportMode.BLUETOOTH -> "蓝牙"
            }
            val interaction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .lumaTactilePress(interaction, pressedScale = 0.95f)
                    .clip(RoundedCornerShape(15.dp))
                    .background(
                        if (active) luma.sapphire.copy(alpha = if (luma.isDark) 0.28f else 0.16f)
                        else Color.Transparent
                    )
                    .border(
                        width = if (active) 1.dp else 0.dp,
                        color = if (active) luma.sapphire.copy(alpha = 0.52f) else Color.Transparent,
                        shape = RoundedCornerShape(15.dp)
                    )
                    .clickable(interactionSource = interaction, indication = null) { onSelect(mode) }
                    .padding(vertical = 9.dp, horizontal = 4.dp)
                    .testTag("sync_mode_${mode.name.lowercase(Locale.US)}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = shortTitle,
                    tint = if (active) luma.sapphire else luma.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = shortTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) luma.textPrimary else luma.textSecondary,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HostingTicketCard(
    ticket: SyncPairingTicket,
    nfcStatus: LumaNfcController.NfcHardwareStatus,
    onCopyTicket: () -> Unit,
    onStopHosting: () -> Unit
) {
    val luma = LocalLumaColors.current
    val qrMatrix = remember(ticket) { LumaQrCodeGenerator.encode(ticket.toUriString()) }

    val pulseTransition = rememberInfiniteTransition(label = "syncHostPulse")
    val pulseRadius by pulseTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseRadius"
    )

    LumaGlassCard(contentPadding = 16.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = luma.incomeGreen.copy(alpha = (1f - pulseRadius) * 0.55f),
                            radius = size.minDimension * 0.5f * pulseRadius,
                            style = Stroke(width = 2.dp.toPx())
                        )
                        drawCircle(
                            color = luma.incomeGreen,
                            radius = 3.5.dp.toPx()
                        )
                    }
                }
                Text(
                    text = if (nfcStatus.hasNfcHardware && nfcStatus.isNfcEnabled) {
                        "等待连接 · 轻触两机背部 NFC 或扫描下方二维码"
                    } else {
                        "等待连接 · 用另一台手机扫码或输入 6 位安全码"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = luma.incomeGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Crisp white quiet-zone QR Code card + optical OCR line
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White)
                    .border(1.dp, Color.Black.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (qrMatrix != null) {
                        Canvas(modifier = Modifier.size(188.dp)) {
                            val n = qrMatrix.size
                            val cell = size.width / n.toFloat()
                            for (y in 0 until n) {
                                for (x in 0 until n) {
                                    if (qrMatrix.get(x, y)) {
                                        drawRect(
                                            color = Color(0xFF111318),
                                            topLeft = Offset(x * cell, y * cell),
                                            size = Size(cell + 0.5f, cell + 0.5f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        text = ticket.toCompactOpticalTag(),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        ),
                        color = Color(0xFF111318)
                    )
                }
            }

            // Big 6-digit PIN badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.champagne.copy(alpha = if (luma.isDark) 0.16f else 0.12f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("6 位加密配对码", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                    Text(
                        text = ticket.pin.chunked(3).joinToString("  "),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = luma.textPrimary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("局域网端口", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                    Text(
                        text = if (ticket.hostIp.isNotBlank()) "${ticket.hostIp}:${ticket.port}" else "未检测到 Wi-Fi",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = luma.textPrimary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "复制配对口令",
                    icon = LumaIcons.ContentCopy,
                    onClick = onCopyTicket,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sync_copy_ticket_btn")
                )
                LumaFrostedButton(
                    text = "停止等待",
                    icon = LumaIcons.Close,
                    onClick = onStopHosting,
                    modifier = Modifier
                        .weight(0.72f)
                        .testTag("sync_stop_hosting_btn")
                )
            }
        }
    }
}

@Composable
private fun ActiveRadarStatusCard(
    title: String,
    subtitle: String,
    accentColor: Color,
    onStop: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 16.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.4.dp,
                color = accentColor
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = luma.textPrimary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
            }
            LumaFrostedButton(
                text = "停止",
                onClick = onStop,
                horizontalPadding = 12.dp
            )
        }
    }
}

@Composable
private fun TransportActionCard(
    syncState: DualPhoneSyncUiState,
    nfcStatus: LumaNfcController.NfcHardwareStatus,
    onOpenNfcSettings: () -> Unit,
    onStartNfcOrLanHost: () -> Unit,
    onStartLanDiscovery: () -> Unit,
    onStartWifiDirect: () -> Unit,
    onStartBluetoothHost: () -> Unit,
    onStartBluetoothScan: () -> Unit,
    onOpenOpticalScanner: () -> Unit,
    onPasteTicket: () -> Unit,
    onOpenManualInput: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 16.dp) {
        Text(
            text = syncState.mode.label,
            style = MaterialTheme.typography.titleMedium,
            color = luma.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = syncState.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = luma.textSecondary
        )
        Spacer(Modifier.height(14.dp))

        when (syncState.mode) {
            SyncTransportMode.NFC_LAN -> {
                if (nfcStatus.hasNfcHardware && !nfcStatus.isNfcEnabled) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.warningAmber.copy(alpha = 0.14f))
                            .clickable(onClick = onOpenNfcSettings)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "本机 NFC 尚未开启，点此去系统开启即可碰一碰",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.warningAmber,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(LumaIcons.ChevronRight, contentDescription = null, tint = luma.warningAmber, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                }
                LumaPrimaryButton(
                    text = if (syncState.phase == DualPhoneSyncPhase.HOSTING) "刷新二维码与 6 位安全码" else "开启等待碰一碰 / 展示二维码",
                    icon = LumaIcons.QrCode,
                    onClick = onStartNfcOrLanHost,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_start_nfc_host_btn")
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaFrostedButton(
                        text = "扫码直连",
                        icon = LumaIcons.QrCodeScanner,
                        horizontalPadding = 10.dp,
                        onClick = onOpenOpticalScanner,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_open_scanner_btn")
                    )
                    LumaFrostedButton(
                        text = "粘贴口令",
                        icon = LumaIcons.ContentCopy,
                        horizontalPadding = 10.dp,
                        onClick = onPasteTicket,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_paste_ticket_btn")
                    )
                    LumaFrostedButton(
                        text = "输 IP",
                        icon = LumaIcons.Edit,
                        horizontalPadding = 10.dp,
                        onClick = onOpenManualInput,
                        modifier = Modifier
                            .weight(0.78f)
                            .testTag("sync_manual_ip_btn")
                    )
                }
            }

            SyncTransportMode.LAN_WIFI -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaPrimaryButton(
                        text = "本机等待被发现",
                        icon = LumaIcons.Wifi,
                        onClick = onStartNfcOrLanHost,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_lan_host_btn")
                    )
                    LumaFrostedButton(
                        text = "搜索附近手机",
                        icon = LumaIcons.Search,
                        onClick = onStartLanDiscovery,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_lan_scan_btn")
                    )
                }
            }

            SyncTransportMode.WIFI_DIRECT -> {
                LumaPrimaryButton(
                    text = "搜索附近 Wi-Fi 直连手机（免路由器）",
                    icon = LumaIcons.Sensors,
                    onClick = onStartWifiDirect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_wifi_direct_scan_btn")
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "提示：两台手机同时切到「Wi-Fi直连」并点击搜索，任选一台点击对端名称即可无路由直连。",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textTertiary
                )
            }

            SyncTransportMode.BLUETOOTH -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaPrimaryButton(
                        text = "开启蓝牙等待连接",
                        icon = LumaIcons.Bluetooth,
                        onClick = onStartBluetoothHost,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_bt_host_btn")
                    )
                    LumaFrostedButton(
                        text = "扫描蓝牙手机",
                        icon = LumaIcons.Search,
                        onClick = onStartBluetoothScan,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_bt_scan_btn")
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoveredPeersCard(
    isScanning: Boolean,
    statusMessage: String,
    peers: List<DiscoveredSyncPeer>,
    onStopScan: () -> Unit,
    onPeerClick: (DiscoveredSyncPeer) -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = luma.sapphire
                    )
                }
                Text(
                    text = "附近可连接设备 (${peers.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (isScanning) {
                Text(
                    text = "停止搜索",
                    style = MaterialTheme.typography.labelMedium,
                    color = luma.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onStopScan)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (peers.isEmpty()) {
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            peers.forEachIndexed { idx, peer ->
                if (idx > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 6.dp),
                        thickness = 0.5.dp,
                        color = luma.hairline
                    )
                }
                val rowInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lumaTactilePress(rowInteraction, pressedScale = 0.98f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(interactionSource = rowInteraction, indication = null) { onPeerClick(peer) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(luma.sapphire.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.Smartphone,
                            contentDescription = null,
                            tint = luma.sapphire,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = peer.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = peer.detailHint.ifBlank { peer.transport.subtitle },
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(luma.sapphire.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "连接",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.sapphire,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncDiffPreviewSection(
    diff: SyncDiffReport,
    balancePolicy: AccountBalanceMergePolicy,
    onSelectBalancePolicy: (AccountBalanceMergePolicy) -> Unit,
    onConfirmMerge: () -> Unit,
    onCancel: () -> Unit
) {
    val luma = LocalLumaColors.current
    var showDetails by remember { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Overview Metric Card
        LumaGlassCard(contentPadding = 16.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "双向同步差异预览",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "对端：${diff.peerDeviceName} · ${diff.transportLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "已安全校验",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.incomeGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 2x2 KPI grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DiffStatTile(
                    label = "本机将新增账单",
                    value = "+${diff.newTransactions.size} 笔",
                    accent = luma.sapphire,
                    modifier = Modifier.weight(1f)
                )
                DiffStatTile(
                    label = "智能去重跳过",
                    value = "${diff.totalDuplicateTxCount} 笔",
                    subLabel = "精确 ${diff.exactDuplicateTxCount} · 防重 ${diff.fuzzyDuplicateTxCount}",
                    accent = luma.incomeGreen,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DiffStatTile(
                    label = "账户合并 / 新增",
                    value = "${diff.mergedExistingAccountCount} / +${diff.newAccountCount}",
                    subLabel = if (diff.newLedgers.isNotEmpty()) "另新增 ${diff.newLedgers.size} 个账本" else "账本已对齐",
                    accent = luma.champagne,
                    modifier = Modifier.weight(1f)
                )
                DiffStatTile(
                    label = "对端预计新增",
                    value = "+${diff.peerExpectedNewTxCount} 笔",
                    subLabel = if (diff.totalOptionalExtrasCount > 0) "附带 ${diff.totalOptionalExtrasCount} 项分类/规则" else "双向增量互补",
                    accent = luma.textPrimary,
                    modifier = Modifier.weight(1f)
                )
            }

            if (!diff.hasAnyLocalChanges) {
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "太棒了！本机与「${diff.peerDeviceName}」的账单和账户已完全一致，无需重复写入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = luma.incomeGreen
                    )
                }
            }
        }

        // Account Balance Merge Policy Card
        if (diff.mergedExistingAccountCount > 0) {
            LumaGlassCard(contentPadding = 14.dp) {
                Text(
                    text = "同名账户余额合并策略",
                    style = MaterialTheme.typography.titleSmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                AccountBalanceMergePolicy.entries.forEach { policy ->
                    val chosen = policy == balancePolicy
                    val interaction = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .lumaTactilePress(interaction, pressedScale = 0.985f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (chosen) luma.sapphire.copy(alpha = if (luma.isDark) 0.20f else 0.12f)
                                else luma.glassSurface.copy(alpha = 0.45f)
                            )
                            .border(
                                width = if (chosen) 1.dp else 0.6.dp,
                                color = if (chosen) luma.sapphire.copy(alpha = 0.6f) else luma.hairline,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable(interactionSource = interaction, indication = null) {
                                onSelectBalancePolicy(policy)
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (chosen) 5.dp else 1.5.dp,
                                    color = if (chosen) luma.sapphire else luma.textTertiary,
                                    shape = CircleShape
                                )
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = policy.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = policy.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // Expandable Transaction & Account Delta Preview
        if (diff.newTransactions.isNotEmpty() || diff.accountDiffs.isNotEmpty()) {
            LumaGlassCard(contentPadding = 14.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDetails = !showDetails },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showDetails) "收起新增明细与账户变动预览" else "展开查看前 ${minOf(10, diff.newTransactions.size)} 笔新增账单与账户变动",
                        style = MaterialTheme.typography.labelLarge,
                        color = luma.sapphire,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = LumaIcons.ChevronRight,
                        contentDescription = null,
                        tint = luma.sapphire,
                        modifier = Modifier.size(18.dp)
                    )
                }
                AnimatedVisibility(visible = showDetails) {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (diff.accountDiffs.isNotEmpty()) {
                            Text("账户对齐明细", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                            diff.accountDiffs.forEach { acc ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (acc.isNewAccount) "新增 · ${acc.accountName}" else "合并 · ${acc.accountName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = luma.textPrimary
                                    )
                                    val deltaLabel = when {
                                        acc.isNewAccount -> "初始 ¥${String.format(Locale.US, "%.2f", acc.peerBalance)}"
                                        balancePolicy == AccountBalanceMergePolicy.KEEP_EXISTING_BALANCES -> "余额不变 (+${acc.newTxCount}笔)"
                                        abs(acc.incrementalDeltaCny) < 0.005 -> "净变动 ¥0.00 (+${acc.newTxCount}笔)"
                                        else -> {
                                            val sign = if (acc.incrementalDeltaCny >= 0) "+" else "-"
                                            "自动调账 $sign¥${String.format(Locale.US, "%.2f", abs(acc.incrementalDeltaCny))}"
                                        }
                                    }
                                    Text(
                                        text = deltaLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                        }

                        if (diff.newTransactions.isNotEmpty()) {
                            Text("新增账单预览（前 10 笔）", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                            diff.newTransactions.take(10).forEach { tx ->
                                val catName = FinanceCatalog.findCategory(tx.categoryId).name
                                val sign = when (tx.type) {
                                    "INCOME" -> "+"
                                    "TRANSFER" -> "⇄"
                                    else -> "-"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = tx.note.ifBlank { catName },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = luma.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${timeFmt.format(Date(tx.timestamp))} · $catName" +
                                                if (tx.accountName.isNotBlank()) " · ${tx.accountName}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "$sign¥${String.format(Locale.US, "%.2f", tx.amountCny)}",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = if (tx.type == "INCOME") luma.incomeGreen else luma.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Primary & Secondary CTAs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LumaFrostedButton(
                text = "取消本次同步",
                onClick = onCancel,
                modifier = Modifier
                    .weight(0.75f)
                    .testTag("sync_cancel_merge_btn")
            )
            LumaPrimaryButton(
                text = if (diff.hasAnyLocalChanges) "确认双向合并" else "完成并关闭",
                icon = LumaIcons.DoneAll,
                onClick = onConfirmMerge,
                modifier = Modifier
                    .weight(1.25f)
                    .testTag("sync_confirm_merge_btn")
            )
        }
    }
}

@Composable
private fun DiffStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    subLabel: String? = null
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = if (luma.isDark) 0.14f else 0.09f))
            .border(0.7.dp, accent.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = accent
        )
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SyncInProgressCard(
    phase: DualPhoneSyncPhase,
    statusMessage: String,
    onCancel: (() -> Unit)?
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 20.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(34.dp),
                strokeWidth = 3.dp,
                color = luma.sapphire
            )
            Text(
                text = when (phase) {
                    DualPhoneSyncPhase.CONNECTING -> "正在建立近场加密通道…"
                    DualPhoneSyncPhase.EXCHANGING -> "正在双向传输快照并计算去重差异…"
                    DualPhoneSyncPhase.COMMITTING -> "正在原子写入本地账本…"
                    else -> "处理中…"
                },
                style = MaterialTheme.typography.titleSmall,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary,
                textAlign = TextAlign.Center
            )
            if (onCancel != null) {
                LumaFrostedButton(
                    text = "取消连接",
                    onClick = onCancel,
                    horizontalPadding = 18.dp
                )
            }
        }
    }
}

@Composable
private fun SyncCompletedSection(
    summary: SyncCommitSummary,
    onBackToLedger: () -> Unit,
    onSyncAgain: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 20.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(luma.incomeGreen.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = LumaIcons.CheckCircleOutline,
                    contentDescription = null,
                    tint = luma.incomeGreen,
                    modifier = Modifier.size(30.dp)
                )
            }
            Text(
                text = "双机增量同步已完成",
                style = MaterialTheme.typography.titleMedium,
                color = luma.textPrimary,
                fontWeight = FontWeight.Bold
            )
            val extrasCount = summary.importedCategoryCount + summary.importedTagCount +
                summary.importedRuleCount + summary.importedLearnedCount
            Text(
                text = "已与「${summary.peerDeviceName}」完成去重合并：新增 ${summary.importedTxCount} 笔账单，" +
                    "智能去重跳过 ${summary.skippedDuplicateCount} 笔，合并 ${summary.mergedAccountCount} 个账户，" +
                    "新增 ${summary.createdAccountCount} 个账户" +
                    if (extrasCount > 0) "，同步 $extrasCount 项分类/规则。" else "。",
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "继续同步",
                    onClick = onSyncAgain,
                    modifier = Modifier.weight(0.8f)
                )
                LumaPrimaryButton(
                    text = "返回账本查看",
                    onClick = onBackToLedger,
                    modifier = Modifier
                        .weight(1.2f)
                        .testTag("sync_done_return_btn")
                )
            }
        }
    }
}

@Composable
private fun SyncErrorCard(
    errorMessage: String,
    onReset: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 18.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = LumaIcons.WarningAmber,
                contentDescription = null,
                tint = luma.warningAmber,
                modifier = Modifier.size(30.dp)
            )
            Text(
                text = "本次近场同步未完成",
                style = MaterialTheme.typography.titleSmall,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary,
                textAlign = TextAlign.Center
            )
            LumaPrimaryButton(
                text = "返回重试",
                onClick = onReset,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_error_retry_btn")
            )
        }
    }
}
