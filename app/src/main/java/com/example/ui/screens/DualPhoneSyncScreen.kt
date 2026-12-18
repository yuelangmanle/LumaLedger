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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.sync.DiscoveredSyncPeer
import com.example.sync.DualPhoneSyncCoordinator
import com.example.sync.DualPhoneSyncPhase
import com.example.sync.DualPhoneSyncUiState
import com.example.sync.LumaNfcController
import com.example.sync.SyncPairingTicket
import com.example.sync.SyncScopeOptions
import com.example.sync.SyncTransferDirection
import com.example.sync.SyncTransferProgress
import com.example.sync.SyncTransportChannel
import com.example.sync.SyncTriggerMethod
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.components.lumaImeBottomPadding
import com.example.ui.theme.LocalLumaColors

/**
 * Dual-Phone Near-Field Sync & P2P Encrypted AI API Sync Screen (v5.0.0):
 *  - 100% focused on phone-to-phone local encrypted sync (bills, accounts, ledgers, categories, rules, AND AI API configs!)
 *  - One-tap Sync Content Presets:「账单+账户」|「账单+API」|「仅同步 API」
 *  - Clean 3-trigger UX:「碰一碰」|「扫二维码」|「口令 / 附近」
 *  - Direct 6-digit PIN auto-connect (no IP typing, no mandatory list tap)
 *  - Exclusive Luma-only nearby radar (LAN + BLE UUID + Wi-Fi Direct DNS-SD), strictly deduplicated by deviceId
 *  - Dual-Engine 碰一碰 (Android 15/HyperOS HCE + BLE Ultra-Close Magnetic Proximity)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DualPhoneSyncScreen(
    activity: Activity?,
    syncState: DualPhoneSyncUiState,
    coordinator: DualPhoneSyncCoordinator,
    onShowToast: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current

    var directPinOrLinkInput by remember { mutableStateOf("") }
    var manualIpInput by remember { mutableStateOf("") }
    var manualPinInput by remember { mutableStateOf("") }
    var showAdvancedManual by remember { mutableStateOf(false) }
    var showTransportSettings by remember { mutableStateOf(false) }
    var showOpticalScanner by remember { mutableStateOf(false) }

    var nfcStatus by remember { mutableStateOf(LumaNfcController.checkStatus(context)) }

    val nearbyPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        coordinator.refreshLocalNetwork()
        coordinator.ensureUnifiedNearbyRadarRunning(forceRestart = true)
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showOpticalScanner = true
        else onShowToast("请授予相机权限以扫描同步二维码", true)
    }

    fun requestMissingNearbyPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }.distinct().filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (perms.isNotEmpty()) {
            nearbyPermLauncher.launch(perms.toTypedArray())
        }
    }

    // Auto-request nearby permissions & start exclusive Luma radar once on entry
    LaunchedEffect(Unit) {
        nfcStatus = LumaNfcController.checkStatus(context)
        coordinator.refreshLocalNetwork()
        requestMissingNearbyPermissions()
        if (syncState.phase == DualPhoneSyncPhase.IDLE) {
            coordinator.ensureUnifiedNearbyRadarRunning()
        }
    }

    // Lock-free in-place HCE ticket URI update (NEVER tears down HCE when Wi-Fi Direct SSID arrives!)
    val activeTicketUri = syncState.activeTicket?.toUriString().orEmpty()
    LaunchedEffect(activeTicketUri) {
        if (syncState.phase == DualPhoneSyncPhase.HOSTING && activeTicketUri.isNotBlank()) {
            LumaNfcController.updateHostTicketUri(activeTicketUri)
        }
    }

    // Bind NFC HCE vs ReaderMode strictly on role change (isHosting), NOT on ticket URI updates!
    val isHosting = syncState.phase == DualPhoneSyncPhase.HOSTING
    DisposableEffect(activity, isHosting, nfcStatus.isNfcEnabled) {
        if (activity != null && nfcStatus.isNfcEnabled) {
            if (isHosting) {
                LumaNfcController.enableHostTapBroadcast(activity, activeTicketUri)
            } else {
                LumaNfcController.disableHostTapBroadcast(activity)
                LumaNfcController.enableReaderMode(
                    activity = activity,
                    onTicketReceived = { ticket ->
                        coordinator.connectWithTicket(ticket, sourceLabel = "NFC 碰一碰秒连")
                    },
                    onProximityNotice = { hint ->
                        coordinator.reportNfcProximityHint(hint)
                    }
                )
            }
        }
        onDispose {
            if (activity != null) {
                LumaNfcController.disableReaderMode(activity)
                LumaNfcController.disableHostTapBroadcast(activity)
            }
        }
    }

    // Immediately pause BLE/LAN/Wi-Fi Direct/NFC radios whenever the app enters background (ON_STOP)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    coordinator.pauseForBackground()
                    if (activity != null) {
                        LumaNfcController.disableReaderMode(activity)
                        LumaNfcController.disableHostTapBroadcast(activity)
                    }
                }
                Lifecycle.Event.ON_START -> {
                    coordinator.resumeFromForeground()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (syncState.phase == DualPhoneSyncPhase.HOSTING ||
                syncState.phase == DualPhoneSyncPhase.DISCOVERING ||
                syncState.phase == DualPhoneSyncPhase.IDLE
            ) {
                coordinator.stopActiveTransports()
            }
        }
    }

    val handleDismiss: () -> Unit = {
        coordinator.stopActiveTransports()
        onDismiss()
    }

    BackHandler(onBack = handleDismiss)

    LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .lumaImeBottomPadding()
        ) {
            // Fixed clean header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 6.dp)
            ) {
                LumaModalHeader(
                    eyebrow = "DUAL-PHONE ENCRYPTED SYNC",
                    title = "双机同步与去重互传",
                    subtitle = "本机指纹 #${syncState.localShortFingerprint.ifBlank { "LUMA" }} · 账单与 AI API 端到端加密直传",
                    onDismiss = handleDismiss
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 52.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Live Active Exchange / Connecting Stage (Hyper-Kinetic Liquid Glass Animation)
                if (syncState.phase == DualPhoneSyncPhase.CONNECTING ||
                    syncState.phase == DualPhoneSyncPhase.EXCHANGING
                ) {
                    item {
                        val progress = syncState.transferProgress ?: SyncTransferProgress(
                            direction = SyncTransferDirection.CONNECTING,
                            channel = syncState.preferredTransport,
                            peerName = "对端光羽手机"
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SyncTransferBeamStage(
                                progress = progress,
                                localDeviceName = syncState.localDeviceName
                            )
                            LumaGlassCard {
                                Text(
                                    text = syncState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.textSecondary
                                )
                                syncState.activeFailoverNote?.let { note ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "自动兜底：$note",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                LumaFrostedButton(
                                    text = "取消当前同步",
                                    icon = LumaIcons.Close,
                                    onClick = { coordinator.resetToIdle() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sync_cancel_transfer_btn")
                                )
                            }
                        }
                    }
                }

                // 2. Stranger Approval Security Shield
                if (syncState.phase == DualPhoneSyncPhase.STRANGER_APPROVAL && syncState.pendingStranger != null) {
                    item {
                        DualPhoneStrangerApprovalCard(
                            stranger = syncState.pendingStranger,
                            onApprove = coordinator::approveStrangerConnection,
                            onReject = coordinator::rejectStrangerConnection
                        )
                    }
                }

                // 3. Diff Preview Before Commit (Bills + Accounts + Optional P2P AI API Profiles)
                if ((syncState.phase == DualPhoneSyncPhase.DIFF_PREVIEW ||
                        syncState.phase == DualPhoneSyncPhase.COMMITTING) &&
                    syncState.diffReport != null
                ) {
                    item {
                        DualPhoneDiffPreviewCard(
                            diff = syncState.diffReport,
                            balancePolicy = syncState.balancePolicy,
                            importApiProfiles = syncState.importIncomingApiProfiles,
                            importApiRouting = syncState.importIncomingApiRouting,
                            importMediaAttachments = syncState.importIncomingMediaAttachments,
                            isCommitting = syncState.phase == DualPhoneSyncPhase.COMMITTING,
                            onBalancePolicyChange = coordinator::updateBalancePolicy,
                            onImportApiProfilesChange = coordinator::setImportIncomingApiProfiles,
                            onImportApiRoutingChange = coordinator::setImportIncomingApiRouting,
                            onImportMediaAttachmentsChange = coordinator::setImportIncomingMediaAttachments,
                            onConfirmMerge = coordinator::confirmAndApplyMerge,
                            onCancel = coordinator::resetToIdle
                        )
                    }
                }

                // 4. Completion Summary
                if (syncState.phase == DualPhoneSyncPhase.COMPLETED && syncState.commitSummary != null) {
                    item {
                        DualPhoneCompletedCard(
                            summary = syncState.commitSummary,
                            onDone = coordinator::resetToIdle
                        )
                    }
                }

                // 5. Idle / Hosting / Error Main Interactive Hub
                val showMainHub = syncState.phase == DualPhoneSyncPhase.IDLE ||
                    syncState.phase == DualPhoneSyncPhase.HOSTING ||
                    syncState.phase == DualPhoneSyncPhase.DISCOVERING ||
                    syncState.phase == DualPhoneSyncPhase.ERROR

                if (showMainHub) {
                    // Step 1: Compact "What to Sync" Quick Selector (Bills vs Bills+API vs API-Only + Media Send/Receive toggles)
                    item {
                        SyncContentPresetBar(
                            scope = syncState.scopeOptions,
                            importIncomingMedia = syncState.importIncomingMediaAttachments,
                            localCustomApiCount = syncState.localCustomApiCount,
                            onUpdateScope = coordinator::updateScopeOptions,
                            onToggleImportIncomingMedia = coordinator::setImportIncomingMediaAttachments
                        )
                    }

                    // Step 2: Clean 3-tab Trigger Selector: 碰一碰 | 扫二维码 | 口令 / 附近
                    item {
                        LumaSegmentedControl(
                            items = listOf("碰一碰", "扫二维码", "口令 / 附近"),
                            selectedIndex = SyncTriggerMethod.entries.indexOf(syncState.triggerMethod).coerceAtLeast(0),
                            onSelect = { idx ->
                                coordinator.selectTriggerMethod(SyncTriggerMethod.entries[idx])
                                if (idx == 2 && syncState.phase == DualPhoneSyncPhase.IDLE) {
                                    coordinator.ensureUnifiedNearbyRadarRunning()
                                }
                            }
                        )
                    }

                    // Single, never-duplicated Error Banner (only when errorMessage != null)
                    syncState.errorMessage?.let { err ->
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(luma.expenseCoral.copy(alpha = 0.12f))
                                    .border(0.7.dp, luma.expenseCoral.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                                    .padding(12.dp)
                            ) {
                                Text(err, style = MaterialTheme.typography.labelMedium, color = luma.expenseCoral)
                            }
                        }
                    }

                    // Step 3: Trigger Content Card
                    item {
                        when (syncState.triggerMethod) {
                            SyncTriggerMethod.NFC_TAP -> {
                                NfcTapTriggerSection(
                                    syncState = syncState,
                                    nfcStatus = nfcStatus,
                                    onConnectProximityPeer = { peer ->
                                        coordinator.connectDiscoveredPeerDirectly(peer, "磁吸贴近一键直连")
                                    },
                                    onDismissProximity = coordinator::dismissProximityBanner,
                                    onStartHosting = {
                                        requestMissingNearbyPermissions()
                                        coordinator.startUnifiedHosting()
                                    },
                                    onStopHosting = coordinator::resetToIdle,
                                    onOpenNfcSettings = {
                                        runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                                    }
                                )
                            }

                            SyncTriggerMethod.QR_CODE -> {
                                QrCodeTriggerSection(
                                    syncState = syncState,
                                    onStartHosting = {
                                        requestMissingNearbyPermissions()
                                        coordinator.startUnifiedHosting()
                                    },
                                    onStopHosting = coordinator::resetToIdle,
                                    onOpenScanner = {
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                            showOpticalScanner = true
                                        } else {
                                            cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                        }
                                    },
                                    onCopyTicket = { uri ->
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("LumaSyncTicket", uri))
                                        onShowToast("已复制全通道加密口令", false)
                                    }
                                )
                            }

                            SyncTriggerMethod.CODE_OR_IP -> {
                                CodeAndRadarTriggerSection(
                                    syncState = syncState,
                                    directInput = directPinOrLinkInput,
                                    onDirectInputChange = { directPinOrLinkInput = it },
                                    onConnectDirect = { coordinator.connectByDirectInput(directPinOrLinkInput) },
                                    onPasteClipboard = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                        if (text.isNotBlank()) {
                                            directPinOrLinkInput = text
                                            coordinator.connectByDirectInput(text)
                                        } else {
                                            onShowToast("剪贴板为空", true)
                                        }
                                    },
                                    onStartHosting = {
                                        requestMissingNearbyPermissions()
                                        coordinator.startUnifiedHosting()
                                    },
                                    onStopHosting = coordinator::resetToIdle,
                                    onRefreshRadar = {
                                        requestMissingNearbyPermissions()
                                        coordinator.ensureUnifiedNearbyRadarRunning(forceRestart = true)
                                    },
                                    onDirectConnectPeer = { peer ->
                                        coordinator.connectDiscoveredPeerDirectly(peer, "附近光羽一键直连")
                                    },
                                    showAdvancedManual = showAdvancedManual,
                                    onToggleAdvancedManual = { showAdvancedManual = !showAdvancedManual },
                                    manualIp = manualIpInput,
                                    onManualIpChange = { manualIpInput = it },
                                    manualPin = manualPinInput,
                                    onManualPinChange = { manualPinInput = it.filter { ch -> ch.isDigit() }.take(6) },
                                    onConnectManualIp = {
                                        val ip = manualIpInput.trim()
                                        val pin = manualPinInput.filter { it.isDigit() }
                                        if (ip.isBlank() || pin.length != 6) {
                                            onShowToast("请输入有效的局域网 IP 和 6 位安全码", true)
                                        } else {
                                            coordinator.connectWithTicket(
                                                SyncPairingTicket(
                                                    deviceName = "局域网主机 $ip",
                                                    hostIp = ip,
                                                    pin = pin,
                                                    preferredTransport = SyncTransportChannel.LAN_WIFI,
                                                    allowFallback = false
                                                ),
                                                sourceLabel = "手动 IP 直连",
                                                bypassStrangerGate = !syncState.strictTrustedOnlyMode
                                            )
                                        }
                                    },
                                    onCopyHostPinOrUri = { uri ->
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("LumaSyncTicket", uri))
                                        onShowToast("已复制加密同步口令", false)
                                    }
                                )
                            }
                        }
                    }

                    // Step 4: Compact Collapsible Transport & Fine-Grained Scope Settings Card
                    item {
                        TransportAndScopeSettingsCard(
                            syncState = syncState,
                            expanded = showTransportSettings,
                            onToggleExpand = { showTransportSettings = !showTransportSettings },
                            onSelectChannel = coordinator::selectPreferredTransport,
                            onToggleAutoFallback = coordinator::setAutoFallbackEnabled,
                            onUpdateScope = coordinator::updateScopeOptions
                        )
                    }

                    // Step 5: Trusted Devices (Unified Multi-Channel)
                    item {
                        DualPhoneTrustedDevicesCard(
                            trustedDevices = syncState.trustedDevices,
                            strictTrustedOnly = syncState.strictTrustedOnlyMode,
                            onToggleStrictTrustedOnly = coordinator::setStrictTrustedOnlyMode,
                            onRemoveTrusted = coordinator::removeTrustedDevice
                        )
                    }
                }
            }
        }
    }

    if (showOpticalScanner) {
        DualPhoneOpticalScannerDialog(
            onTicketDetected = { ticket ->
                showOpticalScanner = false
                coordinator.connectWithTicket(ticket, sourceLabel = "二维码直连")
            },
            onSixDigitPinDetected = { pin ->
                showOpticalScanner = false
                directPinOrLinkInput = pin
                coordinator.connectByDirectSixDigitPin(pin)
            },
            onRequestManualInput = {
                showOpticalScanner = false
                coordinator.selectTriggerMethod(SyncTriggerMethod.CODE_OR_IP)
            },
            onDismiss = { showOpticalScanner = false }
        )
    }
}

@Composable
private fun SyncContentPresetBar(
    scope: SyncScopeOptions,
    importIncomingMedia: Boolean,
    localCustomApiCount: Int,
    onUpdateScope: (SyncScopeOptions) -> Unit,
    onToggleImportIncomingMedia: (Boolean) -> Unit
) {
    val luma = LocalLumaColors.current
    val selectedPreset = when {
        scope.isApiOnlyMode -> 2
        scope.includeApiProfiles -> 1
        else -> 0
    }

    LumaGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    imageVector = LumaIcons.AutoAwesome,
                    contentDescription = "选择双机同步内容",
                    tint = luma.champagne,
                    modifier = Modifier.size(16.dp)
                )
                Text("本次双机同步内容", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
            }
            Text(
                text = if (scope.includeApiProfiles) "含 $localCustomApiCount 个 API" else "仅记账数据",
                style = MaterialTheme.typography.labelSmall,
                color = if (scope.includeApiProfiles) luma.incomeGreen else luma.textTertiary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(8.dp))
        LumaSegmentedControl(
            items = listOf("账单与账户", "账单 + API", "仅同步 API"),
            selectedIndex = selectedPreset,
            onSelect = { idx ->
                when (idx) {
                    0 -> onUpdateScope(SyncScopeOptions.ledgerOnly(includeMedia = scope.includeMediaAttachments))
                    1 -> onUpdateScope(SyncScopeOptions.ledgerAndApi(includeMedia = scope.includeMediaAttachments))
                    2 -> onUpdateScope(SyncScopeOptions.apiOnly())
                }
            }
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when (selectedPreset) {
                2 -> "仅在两台手机间加密互传自定义 AI API（接口、密钥与模型列表），不改动双方账单。"
                1 -> "一次连接同步账单、随笔、账户、分类规则与 AI API 配置；全程 AES-256-GCM 端到端加密。"
                else -> "同步账单、生活随笔、账户、账本及连续记录；若双端修改了同一条随笔，自动以最新修改为准。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary
        )
        if (!scope.isApiOnlyMode) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 0.6.dp, color = luma.hairline)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "发送本机图片 / 实况 / 视频 / 录音",
                        style = MaterialTheme.typography.bodySmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "关闭后仅传账单与文字随笔，节省大视频传输时间",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary
                    )
                }
                Switch(
                    checked = scope.includeMediaAttachments,
                    onCheckedChange = { onUpdateScope(scope.copy(includeMediaAttachments = it)) },
                    modifier = Modifier.testTag("sync_send_media_toggle")
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "接收对方图片 / 实况 / 视频 / 录音",
                        style = MaterialTheme.typography.bodySmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "关闭后拒收对端媒体原件，不占用本机存储空间",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary
                    )
                }
                Switch(
                    checked = importIncomingMedia,
                    onCheckedChange = onToggleImportIncomingMedia,
                    modifier = Modifier.testTag("sync_receive_media_toggle")
                )
            }
        }
    }
}

@Composable
private fun NfcTapTriggerSection(
    syncState: DualPhoneSyncUiState,
    nfcStatus: LumaNfcController.NfcHardwareStatus,
    onConnectProximityPeer: (DiscoveredSyncPeer) -> Unit,
    onDismissProximity: () -> Unit,
    onStartHosting: () -> Unit,
    onStopHosting: () -> Unit,
    onOpenNfcSettings: () -> Unit
) {
    val luma = LocalLumaColors.current
    val isHosting = syncState.phase == DualPhoneSyncPhase.HOSTING
    val closePeer = syncState.proximityDetectedPeer

    LumaGlassCard {
        NfcMagneticTapStage(
            isHosting = isHosting,
            isConnecting = false,
            isProximityLocked = closePeer != null,
            handshakeEventId = syncState.handshakeEventId,
            nfcAvailable = nfcStatus.hasNfcHardware,
            nfcEnabled = nfcStatus.isNfcEnabled,
            badgeText = when {
                closePeer != null -> "已磁吸感应到「${closePeer.displayName}」"
                isHosting -> "主机广播中 · 轻贴另一台背部即可握手"
                nfcStatus.isNfcEnabled -> "双引擎待命 · NFC + 蓝牙磁吸感应"
                else -> "蓝牙磁吸感应已就绪（可开启系统 NFC）"
            },
            subtitle = when {
                closePeer != null -> "两机极近贴靠已锁定！点击下方按钮即可免口令加密直传"
                isHosting -> "底层通道：${syncState.activeHostingChannels.joinToString(" → ") { it.shortLabel }}"
                else -> "一台点下方「作为主机」，另一台停在此页背靠背轻贴 0.5 秒"
            }
        )

        // BLE Ultra-Close Magnetic Proximity Card (works even when HyperOS 智闪卡 intercepts NFC!)
        AnimatedVisibility(visible = closePeer != null) {
            if (closePeer != null) {
                val trusted = syncState.isPeerTrusted(closePeer)
                Column(
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.11f))
                        .border(0.8.dp, luma.incomeGreen.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "磁吸锁定：${closePeer.displayName}",
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.incomeGreen,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "忽略",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary,
                            modifier = Modifier.clickable(onClick = onDismissProximity)
                        )
                    }
                    Text(
                        text = if (trusted) {
                            "已信任设备 · 点击立即免口令加密直传"
                        } else {
                            "免输 6 位口令 · 采用 ECDH 端到端加密，对方轻点允许即可互传"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                    LumaPrimaryButton(
                        text = if (trusted) "一键免确认加密直连" else "一键免口令加密直连",
                        icon = LumaIcons.Sync,
                        onClick = { onConnectProximityPeer(closePeer) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_proximity_connect_btn")
                    )
                }
            }
        }

        // Single non-duplicated NFC proximity guidance hint
        syncState.nfcProximityHint?.let { hint ->
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(luma.champagne.copy(alpha = 0.12f))
                    .border(0.6.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Text(hint, style = MaterialTheme.typography.labelSmall, color = luma.textPrimary)
            }
        }

        Spacer(Modifier.height(12.dp))

        if (isHosting && syncState.activeTicket != null) {
            val ticket = syncState.activeTicket
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .border(0.6.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("本机 6 位安全口令（另一台可直接输入或贴近）", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                    Text(
                        text = ticket.pin.chunked(3).joinToString(" "),
                        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum", letterSpacing = 4.sp),
                        color = luma.champagne,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "等待接入…",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.incomeGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(10.dp))
            LumaFrostedButton(
                text = "停止主机等待",
                icon = LumaIcons.Close,
                onClick = onStopHosting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_stop_hosting_btn")
            )
        } else {
            LumaPrimaryButton(
                text = "发起同步（作为主机等待碰一碰）",
                icon = LumaIcons.Sync,
                onClick = onStartHosting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_start_hosting_btn")
            )
            if (nfcStatus.hasNfcHardware && !nfcStatus.isNfcEnabled) {
                Spacer(Modifier.height(8.dp))
                LumaFrostedButton(
                    text = "去系统开启 NFC（也支持蓝牙磁吸直连）",
                    icon = LumaIcons.Tune,
                    onClick = onOpenNfcSettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "提示：若部分小米/华为手机因系统「智闪卡/交通卡」抢占 NFC 弹窗，保持两机贴靠 1 秒即可由蓝牙磁吸自动接管，或切至「扫二维码 / 输6位口令」。",
            style = MaterialTheme.typography.labelSmall,
            color = luma.textTertiary
        )
    }
}

@Composable
private fun QrCodeTriggerSection(
    syncState: DualPhoneSyncUiState,
    onStartHosting: () -> Unit,
    onStopHosting: () -> Unit,
    onOpenScanner: () -> Unit,
    onCopyTicket: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    val isHosting = syncState.phase == DualPhoneSyncPhase.HOSTING && syncState.activeTicket != null

    LumaGlassCard {
        if (isHosting) {
            val ticket = syncState.activeTicket!!
            SyncQrCodeCard(
                payloadUri = ticket.toUriString(),
                pin = ticket.pin,
                opticalTag = ticket.toCompactOpticalTag(),
                channelSummary = syncState.activeHostingChannels.joinToString(" → ") { it.shortLabel }
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LumaFrostedButton(
                    text = "复制完整口令",
                    icon = LumaIcons.ContentCopy,
                    onClick = { onCopyTicket(ticket.toUriString()) },
                    modifier = Modifier.weight(1f)
                )
                LumaFrostedButton(
                    text = "关闭二维码",
                    icon = LumaIcons.Close,
                    onClick = onStopHosting,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Text("全通道加密二维码直连", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "内置离线真二维码解码引擎，一扫同时解析局域网、Wi-Fi 直连与蓝牙离线通道并自动兜底。",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            LumaPrimaryButton(
                text = "打开相机 · 扫对方二维码秒连",
                icon = LumaIcons.QrCodeScanner,
                onClick = onOpenScanner,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_open_qr_scanner_btn")
            )
            Spacer(Modifier.height(8.dp))
            LumaFrostedButton(
                text = "展示本机二维码（作为主机）",
                icon = LumaIcons.QrCode,
                onClick = onStartHosting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_show_qr_host_btn")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodeAndRadarTriggerSection(
    syncState: DualPhoneSyncUiState,
    directInput: String,
    onDirectInputChange: (String) -> Unit,
    onConnectDirect: () -> Unit,
    onPasteClipboard: () -> Unit,
    onStartHosting: () -> Unit,
    onStopHosting: () -> Unit,
    onRefreshRadar: () -> Unit,
    onDirectConnectPeer: (DiscoveredSyncPeer) -> Unit,
    showAdvancedManual: Boolean,
    onToggleAdvancedManual: () -> Unit,
    manualIp: String,
    onManualIpChange: (String) -> Unit,
    manualPin: String,
    onManualPinChange: (String) -> Unit,
    onConnectManualIp: () -> Unit,
    onCopyHostPinOrUri: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    val isHosting = syncState.phase == DualPhoneSyncPhase.HOSTING && syncState.activeTicket != null

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Card A: Exclusive Luma-Only Nearby Radar (1-Tap Direct Connect, ZERO PIN typing!)
        if (!isHosting) {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "附近正在同步的光羽手机（${syncState.verifiedLumaPeers.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.textPrimary
                        )
                        Text(
                            text = "点击设备即可免口令直接加密连接，已过滤非光羽设备并去重",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Text(
                        text = "刷新",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.champagne,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable(onClick = onRefreshRadar)
                            .testTag("sync_refresh_radar_btn")
                    )
                }

                Spacer(Modifier.height(10.dp))
                if (syncState.verifiedLumaPeers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(luma.subtleFill)
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = "暂未发现附近正在等待同步的光羽手机。请先在另一台手机打开本页并点击「发起同步（作为主机）」，雷达将自动显示并支持点击直连。",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        syncState.verifiedLumaPeers.forEach { peer ->
                            DiscoveredLumaPeerRow(
                                peer = peer,
                                isTrusted = syncState.isPeerTrusted(peer),
                                onConnectDirect = { onDirectConnectPeer(peer) }
                            )
                        }
                    }
                }
            }
        }

        // Card B: Direct 6-Digit PIN or Full Link (or Become Host)
        LumaGlassCard {
            if (isHosting) {
                val ticket = syncState.activeTicket!!
                Text("本机主机已开启（另一台可直接点选或输口令）", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.subtleFill)
                        .border(0.7.dp, luma.champagne.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("另一台手机可在「附近光羽手机」直接点击本机，或输入下方 6 位口令", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                        Text(
                            text = ticket.pin.chunked(3).joinToString(" "),
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum", letterSpacing = 5.sp),
                            color = luma.champagne,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LumaFrostedButton(
                        text = "复制口令链接",
                        icon = LumaIcons.ContentCopy,
                        onClick = { onCopyHostPinOrUri(ticket.toUriString()) },
                        modifier = Modifier.weight(1f)
                    )
                    LumaFrostedButton(
                        text = "停止广播",
                        icon = LumaIcons.Close,
                        onClick = onStopHosting,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Text("口令 / 链接快速直连", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "若雷达未发现或跨路由器，也可直接输入 6 位口令或粘贴 luma:// 链接秒连。",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                LumaTextField(
                    value = directInput,
                    onValueChange = onDirectInputChange,
                    label = "6 位安全口令 或 完整配对链接",
                    placeholder = "例如 482910 或 luma://sync?...",
                    modifier = Modifier.testTag("sync_direct_pin_input")
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaPrimaryButton(
                        text = "口令直连",
                        icon = LumaIcons.Sync,
                        enabled = directInput.trim().length >= 6,
                        onClick = onConnectDirect,
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("sync_direct_pin_connect_btn")
                    )
                    LumaFrostedButton(
                        text = "粘贴连接",
                        icon = LumaIcons.ContentCopy,
                        onClick = onPasteClipboard,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                LumaFrostedButton(
                    text = "改为本机发起同步（作为主机被发现）",
                    icon = LumaIcons.Sensors,
                    onClick = onStartHosting,
                    modifier = Modifier.fillMaxWidth()
                )

                // Secondary collapsible fallback: Bonded Classic Phones + Manual LAN IP
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 0.6.dp, color = luma.hairline)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleAdvancedManual),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "备用连接：已配对蓝牙手机（${syncState.fallbackBondedPhonePeers.size}）与手动 IP",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                    Text(
                        text = if (showAdvancedManual) "收起" else "展开",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne
                    )
                }

                AnimatedVisibility(visible = showAdvancedManual) {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        syncState.fallbackBondedPhonePeers.forEach { peer ->
                            DiscoveredLumaPeerRow(
                                peer = peer,
                                isTrusted = syncState.isPeerTrusted(peer),
                                onConnectDirect = { onDirectConnectPeer(peer) }
                            )
                        }
                        LumaTextField(
                            value = manualIp,
                            onValueChange = onManualIpChange,
                            label = "手动输入局域网 IP（可选）",
                            placeholder = "如 192.168.1.8"
                        )
                        LumaTextField(
                            value = manualPin,
                            onValueChange = onManualPinChange,
                            label = "6 位安全码",
                            placeholder = "6 位数字"
                        )
                        LumaFrostedButton(
                            text = "按 IP 直连",
                            icon = LumaIcons.SwapHoriz,
                            onClick = onConnectManualIp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoveredLumaPeerRow(
    peer: DiscoveredSyncPeer,
    isTrusted: Boolean,
    onConnectDirect: () -> Unit
) {
    val luma = LocalLumaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(luma.subtleFill)
            .border(
                width = if (peer.isLumaVerified) 0.8.dp else 0.6.dp,
                color = if (peer.isLumaVerified) luma.incomeGreen.copy(alpha = 0.35f) else luma.hairline,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onConnectDirect)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag("sync_discovered_peer_${peer.id}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (peer.isLumaVerified) luma.incomeGreen else luma.champagne)
                )
                Text(
                    text = peer.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isTrusted) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(luma.incomeGreen.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("已信任", style = MaterialTheme.typography.labelSmall, color = luma.incomeGreen)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                peer.availableChannels.forEach { ch ->
                    val label = if (ch == SyncTransportChannel.BLUETOOTH && peer.bleL2capPsm > 0) {
                        "蓝牙直连"
                    } else ch.shortLabel
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(luma.champagne.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = luma.champagne)
                    }
                }
                if (peer.hostAddress.isNotBlank()) {
                    Text(peer.hostAddress, style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                }
            }
        }
        Spacer(Modifier.size(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (isTrusted) luma.incomeGreen.copy(alpha = 0.16f) else luma.champagne.copy(alpha = 0.16f))
                .border(
                    width = 0.7.dp,
                    color = if (isTrusted) luma.incomeGreen.copy(alpha = 0.45f) else luma.champagne.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp)
                )
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Text(
                text = if (isTrusted) "秒连" else "直连",
                style = MaterialTheme.typography.labelMedium,
                color = if (isTrusted) luma.incomeGreen else luma.champagne,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TransportAndScopeSettingsCard(
    syncState: DualPhoneSyncUiState,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectChannel: (SyncTransportChannel) -> Unit,
    onToggleAutoFallback: (Boolean) -> Unit,
    onUpdateScope: (SyncScopeOptions) -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("底层传输通道与细节开关", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
                Text(
                    text = "首选：${syncState.preferredTransport.shortLabel}" +
                        (if (syncState.autoFallbackEnabled) " · 自动兜底" else " · 仅主通道") +
                        (if (syncState.localLanIp.isNotBlank()) " · Wi-Fi ${syncState.localLanIp}" else " · 未连 Wi-Fi"),
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (expanded) "收起" else "调整",
                style = MaterialTheme.typography.labelMedium,
                color = luma.champagne,
                fontWeight = FontWeight.SemiBold
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SyncTransportChannel.entries.forEach { ch ->
                        val selected = syncState.preferredTransport == ch
                        val readyText = when (ch) {
                            SyncTransportChannel.LAN_WIFI -> syncState.localLanIp.ifBlank { "未连 Wi-Fi" }
                            SyncTransportChannel.WIFI_DIRECT -> if (syncState.wifiDirectReady) "已就绪" else "需权限"
                            SyncTransportChannel.BLUETOOTH -> if (syncState.bluetoothReady) "已就绪" else "未开启"
                        }
                        val ready = when (ch) {
                            SyncTransportChannel.LAN_WIFI -> syncState.localLanIp.isNotBlank()
                            SyncTransportChannel.WIFI_DIRECT -> syncState.wifiDirectReady
                            SyncTransportChannel.BLUETOOTH -> syncState.bluetoothReady
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) luma.champagne.copy(alpha = 0.16f) else luma.subtleFill)
                                .border(
                                    width = if (selected) 1.dp else 0.6.dp,
                                    color = if (selected) luma.champagne else luma.hairline,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectChannel(ch) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = ch.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textPrimary,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = readyText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (ready) luma.incomeGreen else luma.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("主通道不通自动兜底切换", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                        Text(
                            text = "顺序：${syncState.failoverChain.joinToString(" → ") { it.shortLabel }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Switch(checked = syncState.autoFallbackEnabled, onCheckedChange = onToggleAutoFallback)
                }

                HorizontalDivider(thickness = 0.6.dp, color = luma.hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("同步账单、账户与账本", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                    Switch(
                        checked = syncState.scopeOptions.includeLedgerData,
                        onCheckedChange = { onUpdateScope(syncState.scopeOptions.copy(includeLedgerData = it)) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("同步 AI API 节点与加密密钥（${syncState.localCustomApiCount} 个）", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                        Text("仅经 AES-256-GCM 端到端加密，不含云端中转", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                    }
                    Switch(
                        checked = syncState.scopeOptions.includeApiProfiles,
                        onCheckedChange = { onUpdateScope(syncState.scopeOptions.copy(includeApiProfiles = it)) },
                        modifier = Modifier.testTag("sync_scope_api_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("同步自定义分类与常用 #标签", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                    Switch(
                        checked = syncState.scopeOptions.includeCategoriesAndTags,
                        onCheckedChange = { onUpdateScope(syncState.scopeOptions.copy(includeCategoriesAndTags = it)) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("同步本地规则与自学习纠错记忆", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                    Switch(
                        checked = syncState.scopeOptions.includeRulesAndMemory,
                        onCheckedChange = { onUpdateScope(syncState.scopeOptions.copy(includeRulesAndMemory = it)) }
                    )
                }
            }
        }
    }
}
