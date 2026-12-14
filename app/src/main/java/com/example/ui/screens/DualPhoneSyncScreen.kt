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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.sync.DiscoveredSyncPeer
import com.example.sync.DualPhoneSyncCoordinator
import com.example.sync.DualPhoneSyncPhase
import com.example.sync.DualPhoneSyncUiState
import com.example.sync.LumaNfcController
import com.example.sync.SyncPairingTicket
import com.example.sync.SyncTransferDirection
import com.example.sync.SyncTransferProgress
import com.example.sync.SyncTransportChannel
import com.example.sync.SyncTriggerMethod
import com.example.sync.TrustedSyncDevice
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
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

/**
 * Dual-Phone Near-Field Bidirectional Sync & Smart Deduplication Hub (v4.2.1):
 * Cleanly separates:
 *  - Pairing Trigger Layer (default In-App NFC Tap | QR Code Scan | Pairing Code & Discovery)
 *  - Underlying Transport Layer (LAN Wi-Fi | Wi-Fi Direct | Bluetooth + Automatic Failover)
 *  - Zero-Leak Stranger Protection + Persistent Trusted Devices with Cross-Transport Identity Merging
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
    val nfcStatus = remember(syncState.phase, syncState.triggerMethod) {
        LumaNfcController.checkStatus(context)
    }

    var opticalScannerOpen by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf("") }
    var manualPin by remember { mutableStateOf("") }
    var pendingPeerForPin by remember { mutableStateOf<DiscoveredSyncPeer?>(null) }
    var peerPinInput by remember { mutableStateOf("") }
    var pendingChannelActionAfterPerm by remember { mutableStateOf<(() -> Unit)?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) opticalScannerOpen = true
        else onShowToast("未授予相机权限，可使用粘贴口令或相册识图", true)
    }

    val p2pPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        coordinator.refreshLocalNetwork()
        if (result.values.any { it }) {
            pendingChannelActionAfterPerm?.invoke()
            pendingChannelActionAfterPerm = null
        } else {
            onShowToast("未授予附近 Wi-Fi 设备权限，将继续优先使用局域网或蓝牙通道", true)
            pendingChannelActionAfterPerm = null
        }
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        coordinator.refreshLocalNetwork()
        if (result.values.all { it }) {
            pendingChannelActionAfterPerm?.invoke()
            pendingChannelActionAfterPerm = null
        } else {
            onShowToast("未授予蓝牙连接/扫描权限，无法使用蓝牙离线通道", true)
            pendingChannelActionAfterPerm = null
        }
    }

    val btDiscoverableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode > 0) {
            onShowToast("已开启蓝牙可被发现（${res.resultCode}秒），另一台未配对手机现在可直接搜索到本机", false)
        } else {
            onShowToast("未开启蓝牙可见，若两台手机尚未配对建议先开启或在系统蓝牙中配对", true)
        }
    }

    fun requestChannelPermissionIfNeeded(channel: SyncTransportChannel, onGranted: () -> Unit) {
        when (channel) {
            SyncTransportChannel.LAN_WIFI -> onGranted()
            SyncTransportChannel.WIFI_DIRECT -> {
                val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
                } else {
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                }
                val ok = perms.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
                if (ok) onGranted()
                else {
                    pendingChannelActionAfterPerm = onGranted
                    p2pPermissionLauncher.launch(perms)
                }
            }
            SyncTransportChannel.BLUETOOTH -> {
                val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                } else {
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                }
                val ok = perms.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
                if (ok) onGranted()
                else {
                    pendingChannelActionAfterPerm = onGranted
                    btPermissionLauncher.launch(perms)
                }
            }
        }
    }

    fun launchOpticalScanner() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) opticalScannerOpen = true
        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    fun copyTicketToClipboard(ticket: SyncPairingTicket) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("LumaSyncTicket", ticket.toUriString()))
        onShowToast("已复制加密配对口令，可在另一台手机粘贴一键直连", false)
    }

    fun pasteAndConnectClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val ticket = SyncPairingTicket.parseFromUriOrText(text)
        if (ticket == null) {
            onShowToast("剪贴板未检测到有效光羽配对口令（需包含 luma://sync 或 LUMA ... #6位码）", true)
        } else {
            coordinator.connectWithTicket(ticket, sourceLabel = "口令粘贴")
        }
    }

    // Strictly In-App NFC Lifecycle Binding:
    //  - HOSTING -> Foreground Private-AID HCE only (zero collision with transit/door cards)
    //  - IDLE / DISCOVERING -> Silent ReaderMode (FLAG_READER_NO_PLATFORM_SOUNDS)
    //  - onDispose -> Fully releases BOTH HCE & ReaderMode immediately!
    DisposableEffect(syncState.phase, syncState.activeTicket?.toUriString(), nfcStatus.isNfcEnabled) {
        val ticketUri = syncState.activeTicket?.toUriString().orEmpty()
        if (nfcStatus.isNfcEnabled) {
            if (syncState.phase == DualPhoneSyncPhase.HOSTING && ticketUri.isNotBlank()) {
                LumaNfcController.disableReaderMode(activity)
                LumaNfcController.enableHostTapBroadcast(activity, ticketUri)
            } else if (syncState.phase == DualPhoneSyncPhase.IDLE ||
                syncState.phase == DualPhoneSyncPhase.DISCOVERING
            ) {
                LumaNfcController.disableHostTapBroadcast(activity)
                LumaNfcController.enableReaderMode(
                    activity = activity,
                    onTicketReceived = { ticket ->
                        coordinator.connectWithTicket(ticket, sourceLabel = "NFC 碰一碰")
                    },
                    onProximityNotice = { notice ->
                        coordinator.reportNfcProximityHint(notice)
                        onShowToast(notice, true)
                    }
                )
            }
        }
        onDispose {
            LumaNfcController.disableHostTapBroadcast(activity)
            LumaNfcController.disableReaderMode(activity)
        }
    }

    BackHandler {
        if (opticalScannerOpen) {
            opticalScannerOpen = false
        } else {
            coordinator.stopActiveTransports()
            onDismiss()
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val inBlockingPhase = syncState.phase == DualPhoneSyncPhase.STRANGER_APPROVAL ||
        syncState.phase == DualPhoneSyncPhase.CONNECTING ||
        syncState.phase == DualPhoneSyncPhase.EXCHANGING ||
        syncState.phase == DualPhoneSyncPhase.DIFF_PREVIEW ||
        syncState.phase == DualPhoneSyncPhase.COMMITTING ||
        syncState.phase == DualPhoneSyncPhase.COMPLETED

    LumaAmbientBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            LumaModalHeader(
                eyebrow = "DUAL-PHONE SYNC",
                title = "双机同步与去重互传",
                subtitle = if (syncState.localShortFingerprint.isNotBlank()) {
                    "本机指纹 #${syncState.localShortFingerprint} · 仅应用内触发防误触"
                } else {
                    "应用内 NFC 碰一碰 · 信任设备保护 · 自动兜底"
                },
                onDismiss = {
                    coordinator.stopActiveTransports()
                    onDismiss()
                }
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = navBottom + 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. High-priority active flow cards
                if (syncState.phase == DualPhoneSyncPhase.STRANGER_APPROVAL && syncState.pendingStranger != null) {
                    item(key = "stranger_approval") {
                        StrangerApprovalGuardCard(
                            pending = syncState.pendingStranger,
                            onApprove = coordinator::approveStrangerConnection,
                            onReject = coordinator::rejectStrangerConnection
                        )
                    }
                }

                if (syncState.phase == DualPhoneSyncPhase.CONNECTING ||
                    syncState.phase == DualPhoneSyncPhase.EXCHANGING ||
                    syncState.phase == DualPhoneSyncPhase.COMMITTING
                ) {
                    item(key = "live_progress") {
                        LiveSyncProgressCard(
                            syncState = syncState,
                            onCancel = coordinator::resetToIdle
                        )
                    }
                }

                if (syncState.phase == DualPhoneSyncPhase.DIFF_PREVIEW && syncState.diffReport != null) {
                    item(key = "diff_preview") {
                        SyncDiffPreviewCard(
                            diff = syncState.diffReport,
                            balancePolicy = syncState.balancePolicy,
                            onSelectPolicy = coordinator::updateBalancePolicy,
                            onConfirmMerge = coordinator::confirmAndApplyMerge,
                            onCancel = coordinator::resetToIdle
                        )
                    }
                }

                if (syncState.phase == DualPhoneSyncPhase.COMPLETED && syncState.commitSummary != null) {
                    item(key = "completed_summary") {
                        SyncCompletedSummaryCard(
                            summary = syncState.commitSummary,
                            onSyncAgain = coordinator::resetToIdle,
                            onDone = {
                                coordinator.resetToIdle()
                                onDismiss()
                            }
                        )
                    }
                }

                if (syncState.phase == DualPhoneSyncPhase.ERROR && !syncState.errorMessage.isNullOrBlank()) {
                    item(key = "error_card") {
                        LumaGlassCard(contentPadding = 16.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = LumaIcons.ErrorOutline,
                                        contentDescription = "错误",
                                        tint = luma.expenseCoral,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "同步未完成",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = luma.expenseCoral,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = syncState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.textPrimary
                                )
                                LumaFrostedButton(
                                    text = "返回重试",
                                    onClick = coordinator::resetToIdle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sync_error_retry_btn")
                                )
                            }
                        }
                    }
                }

                // 2. Main Interactive Hub (Trigger Tabs + Hero + Transport Channel + Trusted Devices + Scope)
                if (!inBlockingPhase) {
                    item(key = "trigger_tabs") {
                        TriggerMethodTabBar(
                            selected = syncState.triggerMethod,
                            onSelect = coordinator::selectTriggerMethod
                        )
                    }

                    item(key = "trigger_hero") {
                        when (syncState.triggerMethod) {
                            SyncTriggerMethod.NFC_TAP -> NfcTriggerHeroCard(
                                syncState = syncState,
                                nfcStatus = nfcStatus,
                                onStartHosting = coordinator::startUnifiedHosting,
                                onStopHosting = coordinator::resetToIdle,
                                onCopyTicket = { syncState.activeTicket?.let(::copyTicketToClipboard) },
                                onOpenSystemNfcSettings = {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                                }
                            )
                            SyncTriggerMethod.QR_CODE -> QrTriggerHeroCard(
                                syncState = syncState,
                                onStartHosting = coordinator::startUnifiedHosting,
                                onStopHosting = coordinator::resetToIdle,
                                onScanQr = ::launchOpticalScanner,
                                onCopyTicket = { syncState.activeTicket?.let(::copyTicketToClipboard) }
                            )
                            SyncTriggerMethod.CODE_OR_IP -> CodeAndDiscoveryHeroCard(
                                syncState = syncState,
                                manualIp = manualIp,
                                onManualIpChange = { manualIp = it },
                                manualPin = manualPin,
                                onManualPinChange = { manualPin = it },
                                onStartHosting = coordinator::startUnifiedHosting,
                                onStopHosting = coordinator::resetToIdle,
                                onCopyTicket = { syncState.activeTicket?.let(::copyTicketToClipboard) },
                                onPasteClipboard = ::pasteAndConnectClipboard,
                                onStartDiscovery = {
                                    requestChannelPermissionIfNeeded(syncState.preferredTransport) {
                                        coordinator.startNearbyDiscovery(syncState.preferredTransport)
                                    }
                                },
                                onPeerSelected = { peer ->
                                    pendingPeerForPin = peer
                                    peerPinInput = ""
                                },
                                onManualConnect = {
                                    val cleanIp = manualIp.trim()
                                    val cleanPin = manualPin.filter { it.isDigit() }
                                    if (cleanIp.isBlank() || cleanPin.length != 6) {
                                        onShowToast("请填写对方局域网 IP 和 6 位安全配对码", true)
                                    } else {
                                        coordinator.connectWithTicket(
                                            SyncPairingTicket(
                                                deviceName = "手动输入主机",
                                                hostIp = cleanIp,
                                                pin = cleanPin,
                                                preferredTransport = SyncTransportChannel.LAN_WIFI,
                                                allowFallback = false
                                            ),
                                            sourceLabel = "手动 IP 直连"
                                        )
                                    }
                                }
                            )
                        }
                    }

                    item(key = "transport_selector") {
                        UnderlyingTransportCard(
                            syncState = syncState,
                            onSelectChannel = { ch ->
                                requestChannelPermissionIfNeeded(ch) {
                                    coordinator.selectPreferredTransport(ch)
                                }
                            },
                            onToggleAutoFallback = coordinator::setAutoFallbackEnabled,
                            onRequestBluetoothDiscoverable = {
                                requestChannelPermissionIfNeeded(SyncTransportChannel.BLUETOOTH) {
                                    runCatching {
                                        btDiscoverableLauncher.launch(coordinator.createBluetoothDiscoverableIntent())
                                    }.onFailure {
                                        onShowToast("无法唤起系统蓝牙可见弹窗：${it.message}", true)
                                    }
                                }
                            }
                        )
                    }

                    item(key = "trusted_devices") {
                        TrustedDevicesCard(
                            trustedDevices = syncState.trustedDevices,
                            strictTrustedOnlyMode = syncState.strictTrustedOnlyMode,
                            onToggleStrictMode = coordinator::setStrictTrustedOnlyMode,
                            onRemoveDevice = coordinator::removeTrustedDevice
                        )
                    }

                    item(key = "sync_scope") {
                        SyncScopeSettingsCard(
                            scopeOptions = syncState.scopeOptions,
                            enabled = syncState.phase == DualPhoneSyncPhase.IDLE ||
                                syncState.phase == DualPhoneSyncPhase.HOSTING,
                            onChange = coordinator::updateScopeOptions
                        )
                    }
                }
            }
        }
    }

    if (opticalScannerOpen) {
        DualPhoneOpticalScannerDialog(
            onTicketDetected = { ticket ->
                opticalScannerOpen = false
                coordinator.connectWithTicket(ticket, sourceLabel = "相机扫码直连")
            },
            onRequestManualInput = {
                opticalScannerOpen = false
                coordinator.selectTriggerMethod(SyncTriggerMethod.CODE_OR_IP)
            },
            onDismiss = { opticalScannerOpen = false }
        )
    }

    pendingPeerForPin?.let { peer ->
        PeerPinConnectDialog(
            peer = peer,
            pin = peerPinInput,
            onPinChange = { peerPinInput = it },
            onConnect = {
                val pin = peerPinInput
                pendingPeerForPin = null
                coordinator.connectDiscoveredPeerWithPin(peer, pin)
            },
            onDismiss = { pendingPeerForPin = null }
        )
    }
}

@Composable
private fun TriggerMethodTabBar(
    selected: SyncTriggerMethod,
    onSelect: (SyncTriggerMethod) -> Unit
) {
    val luma = LocalLumaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .lumaLiquidGlass(shape = RoundedCornerShape(20.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        SyncTriggerMethod.entries.forEach { method ->
            val isSelected = selected == method
            val icon = when (method) {
                SyncTriggerMethod.NFC_TAP -> LumaIcons.Nfc
                SyncTriggerMethod.QR_CODE -> LumaIcons.QrCodeScanner
                SyncTriggerMethod.CODE_OR_IP -> LumaIcons.Search
            }
            val label = when (method) {
                SyncTriggerMethod.NFC_TAP -> "NFC 碰一碰"
                SyncTriggerMethod.QR_CODE -> "二维码扫码"
                SyncTriggerMethod.CODE_OR_IP -> "口令 / 发现"
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .lumaTactilePress(onClick = { onSelect(method) })
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (isSelected) luma.champagne.copy(alpha = 0.20f) else Color.Transparent)
                    .border(
                        width = if (isSelected) 1.dp else 0.dp,
                        color = if (isSelected) luma.champagne.copy(alpha = 0.65f) else Color.Transparent,
                        shape = RoundedCornerShape(15.dp)
                    )
                    .padding(vertical = 10.dp, horizontal = 6.dp)
                    .testTag("sync_trigger_${method.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (isSelected) luma.champagne else luma.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) luma.textPrimary else luma.textSecondary,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun NfcTriggerHeroCard(
    syncState: DualPhoneSyncUiState,
    nfcStatus: LumaNfcController.NfcHardwareStatus,
    onStartHosting: () -> Unit,
    onStopHosting: () -> Unit,
    onCopyTicket: () -> Unit,
    onOpenSystemNfcSettings: () -> Unit
) {
    val luma = LocalLumaColors.current
    val isHosting = syncState.phase == DualPhoneSyncPhase.HOSTING
    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NfcMagneticTapStage(
                isHosting = isHosting,
                isConnecting = syncState.phase == DualPhoneSyncPhase.CONNECTING,
                nfcAvailable = nfcStatus.hasNfcHardware,
                nfcEnabled = nfcStatus.isNfcEnabled,
                handshakeEventId = syncState.handshakeEventId,
                activeChannels = syncState.activeHostingChannels
            )

            // Explicit NFC Role Pill so user always knows which phone is Emitter vs Reader
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isHosting) luma.incomeGreen.copy(alpha = 0.13f)
                        else luma.champagne.copy(alpha = 0.12f)
                    )
                    .border(
                        width = 0.8.dp,
                        color = if (isHosting) luma.incomeGreen.copy(alpha = 0.38f)
                        else luma.champagne.copy(alpha = 0.34f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isHosting) luma.incomeGreen else luma.champagne)
                )
                Text(
                    text = if (isHosting) {
                        "当前角色：发射主机（120B分片 HCE 广播中）· 请用另一台未点主机的手机背部轻贴"
                    } else {
                        "当前角色：感应接收端（Reader 已就绪）· 请另一台先点下方「作为主机」，再背靠背轻贴 1 秒"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isHosting) luma.incomeGreen else luma.champagne,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (!syncState.nfcProximityHint.isNullOrBlank() && !isHosting) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.expenseCoral.copy(alpha = 0.12f))
                        .border(0.8.dp, luma.expenseCoral.copy(alpha = 0.38f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = syncState.nfcProximityHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.expenseCoral,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Text(
                text = syncState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary
            )

            if (nfcStatus.hasNfcHardware && !nfcStatus.isNfcEnabled) {
                LumaFrostedButton(
                    text = "前往系统设置开启 NFC",
                    icon = LumaIcons.Nfc,
                    onClick = onOpenSystemNfcSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_open_nfc_settings_btn")
                )
            }

            if (isHosting && syncState.activeTicket != null) {
                SixDigitPinDisplayStrip(pin = syncState.activeTicket.pin)
                PairingTicketSheenBanner(
                    ticketText = syncState.activeTicket.toUriString(),
                    onCopy = onCopyTicket
                )
                LumaFrostedButton(
                    text = "停止等待碰一碰",
                    icon = LumaIcons.Close,
                    onClick = onStopHosting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_stop_hosting_btn")
                )
            } else {
                LumaPrimaryButton(
                    text = "开启等待碰一碰（作为主机）",
                    onClick = onStartHosting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_start_nfc_host_btn")
                )
            }
        }
    }
}

@Composable
private fun QrTriggerHeroCard(
    syncState: DualPhoneSyncUiState,
    onStartHosting: () -> Unit,
    onStopHosting: () -> Unit,
    onScanQr: () -> Unit,
    onCopyTicket: () -> Unit
) {
    val luma = LocalLumaColors.current
    val isHosting = syncState.phase == DualPhoneSyncPhase.HOSTING && syncState.activeTicket != null
    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isHosting && syncState.activeTicket != null) {
                AnimatedQrPairingCard(
                    ticket = syncState.activeTicket,
                    onCopyTicket = onCopyTicket
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaFrostedButton(
                        text = "停止展示",
                        icon = LumaIcons.Close,
                        onClick = onStopHosting,
                        modifier = Modifier.weight(1f)
                    )
                    LumaFrostedButton(
                        text = "改用相机扫码",
                        icon = LumaIcons.QrCodeScanner,
                        onClick = onScanQr,
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("sync_qr_open_scanner_btn")
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(luma.champagne.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.QrCode,
                            contentDescription = "二维码直连",
                            tint = luma.champagne,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "二维码极速扫码直连",
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "一台展示同步码，另一台点相机扫描；自动携带全部可用底层通道与自动兜底配置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaPrimaryButton(
                        text = "展示本机二维码",
                        onClick = onStartHosting,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_qr_show_host_btn")
                    )
                    LumaFrostedButton(
                        text = "相机扫码直连",
                        icon = LumaIcons.QrCodeScanner,
                        onClick = onScanQr,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_qr_scan_btn")
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeAndDiscoveryHeroCard(
    syncState: DualPhoneSyncUiState,
    manualIp: String,
    onManualIpChange: (String) -> Unit,
    manualPin: String,
    onManualPinChange: (String) -> Unit,
    onStartHosting: () -> Unit,
    onStopHosting: () -> Unit,
    onCopyTicket: () -> Unit,
    onPasteClipboard: () -> Unit,
    onStartDiscovery: () -> Unit,
    onPeerSelected: (DiscoveredSyncPeer) -> Unit,
    onManualConnect: () -> Unit
) {
    val luma = LocalLumaColors.current
    val isHosting = syncState.phase == DualPhoneSyncPhase.HOSTING && syncState.activeTicket != null
    val isDiscovering = syncState.phase == DualPhoneSyncPhase.DISCOVERING

    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isHosting && syncState.activeTicket != null) {
                SixDigitPinDisplayStrip(pin = syncState.activeTicket.pin)
                PairingTicketSheenBanner(
                    ticketText = syncState.activeTicket.toUriString(),
                    onCopy = onCopyTicket
                )
                LumaFrostedButton(
                    text = "停止监听",
                    icon = LumaIcons.Close,
                    onClick = onStopHosting,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaPrimaryButton(
                        text = "生成口令等待连入",
                        onClick = onStartHosting,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_code_host_btn")
                    )
                    LumaFrostedButton(
                        text = "粘贴口令直连",
                        icon = LumaIcons.ContentCopy,
                        onClick = onPasteClipboard,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_paste_ticket_btn")
                    )
                }
            }

            LumaFrostedButton(
                text = if (isDiscovering) {
                    "正在按「${syncState.preferredTransport.shortLabel}」搜索附近光羽手机…"
                } else {
                    "直接搜索附近设备（当前通道：${syncState.preferredTransport.shortLabel}）"
                },
                icon = LumaIcons.Search,
                onClick = onStartDiscovery,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_discover_nearby_btn")
            )

            if (isDiscovering) {
                if (syncState.discoveredPeers.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = luma.champagne
                        )
                        Text(
                            text = syncState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                    }
                } else {
                    syncState.discoveredPeers.forEach { peer ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .lumaTactilePress(onClick = { onPeerSelected(peer) })
                                .clip(RoundedCornerShape(14.dp))
                                .background(luma.glassSurface.copy(alpha = 0.72f))
                                .border(0.8.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = peer.detailHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                            Text(
                                text = "输入6位码",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.champagne,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = luma.hairline)
            Text(
                text = "手动输入局域网 IP 与 6 位安全码",
                style = MaterialTheme.typography.labelLarge,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            LumaTextField(
                value = manualIp,
                onValueChange = onManualIpChange,
                label = "对方局域网 IP（例如 192.168.1.8）",
                modifier = Modifier.testTag("sync_manual_ip_input")
            )
            SegmentedSixDigitPinField(
                value = manualPin,
                onValueChange = onManualPinChange,
                testTagName = "sync_manual_pin_input"
            )
            LumaFrostedButton(
                text = "立即校验并连接",
                icon = LumaIcons.Sync,
                onClick = onManualConnect,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_manual_connect_btn")
            )
        }
    }
}

@Composable
private fun UnderlyingTransportCard(
    syncState: DualPhoneSyncUiState,
    onSelectChannel: (SyncTransportChannel) -> Unit,
    onToggleAutoFallback: (Boolean) -> Unit,
    onRequestBluetoothDiscoverable: () -> Unit
) {
    val luma = LocalLumaColors.current
    val p2pFastJoinReady = syncState.activeTicket?.p2pSsid?.isNotBlank() == true
    val showBtDiscoverableHelper = syncState.preferredTransport == SyncTransportChannel.BLUETOOTH ||
        SyncTransportChannel.BLUETOOTH in syncState.activeHostingChannels

    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "底层传输通道与自动兜底",
                        style = MaterialTheme.typography.titleSmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "碰一碰 / 扫码 / 口令触发后，由以下选定通道承载加密数据",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncTransportChannel.entries.forEach { channel ->
                    val selected = syncState.preferredTransport == channel
                    val (icon, readyHint, readyOk) = when (channel) {
                        SyncTransportChannel.LAN_WIFI -> Triple(
                            LumaIcons.Wifi,
                            syncState.localLanIp.ifBlank { "未连Wi-Fi" },
                            syncState.localLanIp.isNotBlank()
                        )
                        SyncTransportChannel.WIFI_DIRECT -> Triple(
                            LumaIcons.Sensors,
                            if (p2pFastJoinReady) "免弹窗就绪"
                            else if (syncState.wifiDirectReady) "已就绪" else "点此授权",
                            syncState.wifiDirectReady
                        )
                        SyncTransportChannel.BLUETOOTH -> Triple(
                            LumaIcons.Bluetooth,
                            if (syncState.bluetoothReady) "已就绪" else "待开启",
                            syncState.bluetoothReady
                        )
                    }
                    TransportChannelChip(
                        icon = icon,
                        title = channel.shortLabel,
                        subtitle = readyHint,
                        readyOk = readyOk,
                        selected = selected,
                        onClick = { onSelectChannel(channel) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_channel_${channel.name.lowercase()}")
                    )
                }
            }

            if (p2pFastJoinReady) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(luma.incomeGreen)
                    )
                    Text(
                        text = "Wi-Fi 直连群组热点已创建，对端扫码/碰一碰可免系统确认弹窗极速接入",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.incomeGreen
                    )
                }
            }

            if (showBtDiscoverableHelper) {
                LumaFrostedButton(
                    text = "开启蓝牙可被发现（300秒 · 未配对手机必点）",
                    icon = LumaIcons.Bluetooth,
                    onClick = onRequestBluetoothDiscoverable,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_bt_discoverable_btn")
                )
            }

            HorizontalDivider(color = luma.hairline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "主通道不通自动兜底切换",
                        style = MaterialTheme.typography.bodyMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "当前顺序：" + syncState.failoverChain.joinToString(" → ") { it.shortLabel },
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne
                    )
                }
                Switch(
                    checked = syncState.autoFallbackEnabled,
                    onCheckedChange = onToggleAutoFallback,
                    modifier = Modifier.testTag("sync_auto_fallback_switch")
                )
            }
        }
    }
}

@Composable
private fun TransportChannelChip(
    icon: ImageVector,
    title: String,
    subtitle: String,
    readyOk: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .lumaTactilePress(onClick = onClick)
            .clip(RoundedCornerShape(15.dp))
            .background(
                if (selected) luma.champagne.copy(alpha = 0.16f)
                else luma.glassSurface.copy(alpha = 0.64f)
            )
            .border(
                width = if (selected) 1.2.dp else 0.7.dp,
                color = if (selected) luma.champagne else luma.glassBorderSubtle,
                shape = RoundedCornerShape(15.dp)
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (selected) luma.champagne else luma.textSecondary,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) luma.textPrimary else luma.textSecondary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (readyOk) luma.incomeGreen else luma.textTertiary.copy(alpha = 0.55f))
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TrustedDevicesCard(
    trustedDevices: List<TrustedSyncDevice>,
    strictTrustedOnlyMode: Boolean,
    onToggleStrictMode: (Boolean) -> Unit,
    onRemoveDevice: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }

    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "已信任设备与防陌生人触发",
                        style = MaterialTheme.typography.titleSmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "不同通道连接同一台手机会自动合并保存为同一设备",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.14f))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${trustedDevices.size} 台已保存",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.incomeGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "仅限已信任设备（自动拦截陌生手机）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (strictTrustedOnlyMode) {
                            "严格模式：未保存的陌生设备碰一碰/扫码将直接拦截，绝不泄露数据"
                        } else {
                            "默认模式：已保存设备秒连，陌生设备首次连接必须弹窗手动信任确认"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
                Switch(
                    checked = strictTrustedOnlyMode,
                    onCheckedChange = onToggleStrictMode,
                    modifier = Modifier.testTag("sync_strict_trusted_switch")
                )
            }

            HorizontalDivider(color = luma.hairline)

            if (trustedDevices.isEmpty()) {
                Text(
                    text = "暂无已保存设备。两台手机完成首次双向同步后，将自动记住对方稳定指纹；后续无论通过局域网、Wi-Fi 直连还是蓝牙互传，都会合并归档到同一台设备记录下。",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary
                )
            } else {
                trustedDevices.forEach { dev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(luma.glassSurface.copy(alpha = 0.68f))
                            .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = LumaIcons.Smartphone,
                                    contentDescription = dev.displayName,
                                    tint = luma.champagne,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = dev.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "#${dev.shortFingerprint}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = luma.champagne
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                dev.usedChannels.forEach { code ->
                                    val ch = SyncTransportChannel.fromCode(code)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(luma.incomeGreen.copy(alpha = 0.14f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = ch.shortLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.incomeGreen
                                        )
                                    }
                                }
                                Text(
                                    text = "同步 ${dev.syncCount} 次 · ${dateFmt.format(Date(dev.lastSyncAt))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onRemoveDevice(dev.deviceId) }
                                .testTag("sync_remove_trusted_${dev.shortFingerprint}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = LumaIcons.DeleteOutline,
                                contentDescription = "移除已信任设备",
                                tint = luma.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSyncProgressCard(
    syncState: DualPhoneSyncUiState,
    onCancel: () -> Unit
) {
    val effectiveProgress = syncState.transferProgress ?: SyncTransferProgress(
        direction = when (syncState.phase) {
            DualPhoneSyncPhase.CONNECTING -> SyncTransferDirection.CONNECTING
            DualPhoneSyncPhase.EXCHANGING -> SyncTransferDirection.HANDSHAKING
            DualPhoneSyncPhase.COMMITTING -> SyncTransferDirection.DIFFING
            else -> SyncTransferDirection.COMPLETED
        },
        channel = syncState.activeConnectedChannel ?: syncState.preferredTransport,
        peerName = syncState.diffReport?.peerDeviceName.orEmpty()
    )

    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SyncTransferBeamStage(
                progress = effectiveProgress,
                localDeviceName = syncState.localDeviceName,
                statusMessage = syncState.statusMessage,
                activeFailoverNote = syncState.activeFailoverNote
            )

            if (syncState.phase != DualPhoneSyncPhase.COMMITTING) {
                LumaFrostedButton(
                    text = "取消当前传输",
                    icon = LumaIcons.Close,
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_cancel_transfer_btn")
                )
            }
        }
    }
}
