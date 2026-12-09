package com.example.sync

import android.content.Context
import android.net.wifi.p2p.WifiP2pInfo
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.data.FinanceRepository
import com.example.data.LocalSecureStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class DualPhoneSyncPhase {
    IDLE,
    HOSTING,
    DISCOVERING,
    CONNECTING,
    STRANGER_APPROVAL,
    EXCHANGING,
    DIFF_PREVIEW,
    COMMITTING,
    COMPLETED,
    ERROR
}

@Immutable
data class PendingStrangerApproval(
    val deviceId: String,
    val deviceName: String,
    val channel: SyncTransportChannel,
    val sourceLabel: String,
    val isIncomingHostRequest: Boolean
) {
    val shortFingerprint: String
        get() = deviceId.take(6).uppercase(Locale.ROOT).ifBlank { "未知指纹" }
}

@Immutable
data class DualPhoneSyncUiState(
    val triggerMethod: SyncTriggerMethod = SyncTriggerMethod.NFC_TAP,
    val preferredTransport: SyncTransportChannel = SyncTransportChannel.LAN_WIFI,
    val autoFallbackEnabled: Boolean = true,
    val phase: DualPhoneSyncPhase = DualPhoneSyncPhase.IDLE,
    val scopeOptions: SyncScopeOptions = SyncScopeOptions(),
    val balancePolicy: AccountBalanceMergePolicy = AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA,
    val localDeviceId: String = "",
    val localDeviceName: String = defaultDeviceLabel(),
    val localLanIp: String = "",
    val bluetoothReady: Boolean = false,
    val wifiDirectReady: Boolean = false,
    val activeHostingChannels: List<SyncTransportChannel> = emptyList(),
    val activeTicket: SyncPairingTicket? = null,
    val activeFailoverNote: String? = null,
    val activeConnectedChannel: SyncTransportChannel? = null,
    val handshakeEventId: Long = 0L,
    val handshakeTriggerLabel: String = "",
    val discoveredPeers: List<DiscoveredSyncPeer> = emptyList(),
    val trustedDevices: List<TrustedSyncDevice> = emptyList(),
    val strictTrustedOnlyMode: Boolean = false,
    val pendingStranger: PendingStrangerApproval? = null,
    val statusMessage: String = "NFC 碰一碰仅在当前页面生效，绝不误触地铁或门禁卡；轻触另一台光羽手机背部即可直接握手传输",
    val diffReport: SyncDiffReport? = null,
    val commitSummary: SyncCommitSummary? = null,
    val errorMessage: String? = null
) {
    val failoverChain: List<SyncTransportChannel>
        get() = preferredTransport.buildFailoverChain(autoFallbackEnabled)

    val localShortFingerprint: String
        get() = localDeviceId.take(6).uppercase(Locale.ROOT)

    companion object {
        fun defaultDeviceLabel(): String {
            val brand = Build.BRAND.orEmpty().replaceFirstChar { it.uppercase() }
            val model = Build.MODEL.orEmpty()
            return if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model".trim()
                .ifBlank { "光羽手机" }
        }
    }
}

/**
 * Stateful coordinator separating Pairing Triggers (In-App NFC Tap / QR Code / Code & Discovery)
 * from Underlying Data Transports (LAN Wi-Fi / Wi-Fi Direct / Bluetooth) with:
 *  - Concurrent multi-channel hosting sharing ONE 6-digit HMAC session PIN
 *  - Deterministic client-side automatic failover along the user's chosen channel chain
 *  - Zero-leak stranger gating (rejects or requires explicit user consent BEFORE sending any ledger bytes)
 *  - Persistent trusted devices with automatic cross-transport identity merging by stable deviceId
 */
class DualPhoneSyncCoordinator(
    private val context: Context,
    private val financeRepo: FinanceRepository,
    private val secureStore: LocalSecureStore,
    private val scope: CoroutineScope,
    private val onSyncCommitted: (SyncCommitSummary) -> Unit
) {
    private val transport = NearFieldSyncEngine(context)
    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<DualPhoneSyncUiState> = _state.asStateFlow()

    private var activeExchangeJob: Job? = null
    private var hostConnectionClaimed = AtomicBoolean(false)
    private var pendingHostApprovalDeferred: CompletableDeferred<Boolean>? = null
    private var pendingClientApprovalTicket: Pair<SyncPairingTicket, String>? = null
    private var pendingManualPeerPin: String = ""

    init {
        scope.launch {
            val id = secureStore.getOrCreateLocalSyncDeviceId()
            _state.update { it.copy(localDeviceId = id) }
        }
        scope.launch {
            secureStore.trustedSyncDevicesFlow.collect { list ->
                _state.update { it.copy(trustedDevices = list) }
            }
        }
        scope.launch {
            secureStore.strictTrustedOnlyFlow.collect { strict ->
                _state.update { it.copy(strictTrustedOnlyMode = strict) }
            }
        }
    }

    private fun buildInitialState(): DualPhoneSyncUiState {
        val hw = transport.inspectHardwareAvailability()
        return DualPhoneSyncUiState(
            localLanIp = hw.localLanIp,
            bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
            wifiDirectReady = hw.wifiDirectPermitted
        )
    }

    private fun isDeviceTrusted(
        deviceId: String = "",
        btAddress: String = "",
        p2pAddress: String = ""
    ): Boolean {
        val cleanId = deviceId.trim()
        val cleanBt = btAddress.trim().takeUnless { it == SyncPairingTicket.INVALID_BT_MAC }.orEmpty()
        val cleanP2p = p2pAddress.trim()
        if (cleanId.isBlank() && cleanBt.isBlank() && cleanP2p.isBlank()) return false
        return _state.value.trustedDevices.any { d ->
            (cleanId.isNotBlank() && d.deviceId.equals(cleanId, ignoreCase = true)) ||
                (cleanBt.isNotBlank() && d.lastBtAddress.equals(cleanBt, ignoreCase = true)) ||
                (cleanP2p.isNotBlank() && d.lastP2pAddress.equals(cleanP2p, ignoreCase = true))
        }
    }

    fun selectTriggerMethod(method: SyncTriggerMethod) {
        val currentPhase = _state.value.phase
        if (currentPhase == DualPhoneSyncPhase.HOSTING) {
            _state.update {
                it.copy(
                    triggerMethod = method,
                    statusMessage = hostingGuidanceFor(method, it.activeHostingChannels)
                )
            }
            return
        }
        val hw = transport.inspectHardwareAvailability()
        _state.update {
            it.copy(
                triggerMethod = method,
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                wifiDirectReady = hw.wifiDirectPermitted,
                errorMessage = null,
                statusMessage = idleGuidanceFor(method, it.preferredTransport)
            )
        }
    }

    fun selectPreferredTransport(channel: SyncTransportChannel) {
        val wasHosting = _state.value.phase == DualPhoneSyncPhase.HOSTING
        _state.update {
            it.copy(
                preferredTransport = channel,
                errorMessage = null,
                statusMessage = idleGuidanceFor(it.triggerMethod, channel)
            )
        }
        if (wasHosting) {
            startUnifiedHosting()
        }
    }

    fun setAutoFallbackEnabled(enabled: Boolean) {
        val wasHosting = _state.value.phase == DualPhoneSyncPhase.HOSTING
        _state.update { it.copy(autoFallbackEnabled = enabled) }
        if (wasHosting) {
            startUnifiedHosting()
        }
    }

    fun setStrictTrustedOnlyMode(enabled: Boolean) {
        scope.launch {
            secureStore.setStrictTrustedOnlyMode(enabled)
        }
    }

    fun removeTrustedDevice(deviceId: String) {
        scope.launch {
            secureStore.removeTrustedSyncDevice(deviceId)
        }
    }

    fun updateScopeOptions(options: SyncScopeOptions) {
        _state.update { it.copy(scopeOptions = options) }
    }

    fun updateBalancePolicy(policy: AccountBalanceMergePolicy) {
        _state.update { it.copy(balancePolicy = policy) }
    }

    fun refreshLocalNetwork() {
        val hw = transport.inspectHardwareAvailability()
        _state.update {
            it.copy(
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                wifiDirectReady = hw.wifiDirectPermitted
            )
        }
    }

    /**
     * Starts unified multi-channel Hosting for ANY trigger (In-App NFC Tap, QR Code, or Copyable Ticket):
     * Binds the user's preferred underlying channel first, and when [autoFallbackEnabled] is true,
     * concurrently opens available fallback listeners sharing the EXACT SAME 6-digit HMAC session PIN!
     */
    fun startUnifiedHosting() {
        clearPendingApprovals()
        stopActiveTransports()
        hostConnectionClaimed = AtomicBoolean(false)

        scope.launch {
            val localId = _state.value.localDeviceId.ifBlank {
                secureStore.getOrCreateLocalSyncDeviceId().also { id ->
                    _state.update { it.copy(localDeviceId = id) }
                }
            }
            launchUnifiedHostingWithId(localId)
        }
    }

    private fun launchUnifiedHostingWithId(localDeviceId: String) {
        val hw = transport.inspectHardwareAvailability()
        val pin = SyncPairingTicket.generateSixDigitPin()
        val deviceName = _state.value.localDeviceName
        val pref = _state.value.preferredTransport
        val allowFallback = _state.value.autoFallbackEnabled
        val chain = pref.buildFailoverChain(allowFallback)

        val activeChannels = mutableListOf<SyncTransportChannel>()
        var lanPort = SyncPairingTicket.DEFAULT_LAN_PORT
        var lanIp = ""
        var p2pPort = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT
        var p2pName = ""
        var p2pAddr = ""
        var btName = ""
        var btAddr = ""
        val startupErrors = mutableListOf<String>()

        fun handleIncomingClient(conn: SyncStreamConnection) {
            if (!hostConnectionClaimed.compareAndSet(false, true)) {
                conn.close()
                return
            }
            _state.update {
                it.copy(
                    handshakeEventId = System.currentTimeMillis(),
                    handshakeTriggerLabel = "已接入 ${conn.channel.label}"
                )
            }
            runBidirectionalExchange(
                connection = conn,
                pin = pin,
                isHost = true,
                sourceTicket = null,
                approvedStrangerThisSession = false
            )
        }

        // 1. LAN Wi-Fi listener
        if (SyncTransportChannel.LAN_WIFI in chain) {
            if (hw.localLanIp.isNotBlank()) {
                runCatching {
                    lanPort = transport.startLanHostServer(
                        preferredPort = SyncPairingTicket.DEFAULT_LAN_PORT,
                        deviceName = deviceName,
                        onClientConnected = ::handleIncomingClient,
                        onError = { err ->
                            if (_state.value.phase == DualPhoneSyncPhase.HOSTING && activeChannels.size <= 1) {
                                _state.update { it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err) }
                            }
                        }
                    )
                    lanIp = hw.localLanIp
                    activeChannels += SyncTransportChannel.LAN_WIFI
                }.onFailure { startupErrors += "局域网：${it.localizedMessage}" }
            } else if (pref == SyncTransportChannel.LAN_WIFI) {
                startupErrors += "当前未连接 Wi-Fi 或手机热点"
            }
        }

        // 2. Wi-Fi Direct listener
        if (SyncTransportChannel.WIFI_DIRECT in chain) {
            if (hw.wifiDirectPermitted) {
                runCatching {
                    val boundP2p = transport.startWifiDirectHostServer(
                        preferredPort = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
                        onDeviceIdentity = { name, addr ->
                            val currentTicket = _state.value.activeTicket ?: return@startWifiDirectHostServer
                            val updated = currentTicket.copy(
                                p2pName = name.ifBlank { currentTicket.p2pName },
                                p2pAddress = addr.ifBlank { currentTicket.p2pAddress }
                            )
                            LumaNfcHceService.activeTicketUri = updated.toUriString()
                            _state.update { it.copy(activeTicket = updated) }
                        },
                        onClientConnected = ::handleIncomingClient,
                        onError = { err ->
                            if (_state.value.phase == DualPhoneSyncPhase.HOSTING && activeChannels.size <= 1) {
                                _state.update { it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err) }
                            }
                        }
                    )
                    if (boundP2p != null) {
                        p2pPort = boundP2p
                        p2pName = deviceName
                        activeChannels += SyncTransportChannel.WIFI_DIRECT
                    }
                }.onFailure { startupErrors += "Wi-Fi 直连：${it.localizedMessage}" }
            } else if (pref == SyncTransportChannel.WIFI_DIRECT) {
                startupErrors += "尚未授予附近 Wi-Fi 设备权限"
            }
        }

        // 3. Bluetooth RFCOMM listener
        if (SyncTransportChannel.BLUETOOTH in chain) {
            if (hw.bluetoothEnabled && hw.bluetoothPermitted) {
                val ok = transport.startBluetoothHostServer(
                    onClientConnected = ::handleIncomingClient,
                    onError = { err ->
                        if (_state.value.phase == DualPhoneSyncPhase.HOSTING && activeChannels.size <= 1) {
                            _state.update { it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err) }
                        }
                    }
                )
                if (ok) {
                    btName = hw.bluetoothName.ifBlank { deviceName }
                    btAddr = hw.bluetoothAddress
                    activeChannels += SyncTransportChannel.BLUETOOTH
                }
            } else if (pref == SyncTransportChannel.BLUETOOTH) {
                startupErrors += if (!hw.bluetoothEnabled) "系统蓝牙未开启" else "尚未授予蓝牙连接权限"
            }
        }

        if (activeChannels.isEmpty()) {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.ERROR,
                    activeHostingChannels = emptyList(),
                    activeTicket = null,
                    errorMessage = buildString {
                        append("未能启动任何可用传输通道。")
                        if (startupErrors.isNotEmpty()) {
                            append(startupErrors.joinToString("；"))
                            append("。")
                        }
                        append("请连接 Wi-Fi/热点，或开启蓝牙 / 授予 Wi-Fi 直连权限后重试。")
                    }
                )
            }
            return
        }

        val effectivePref = if (pref in activeChannels) pref else activeChannels.first()
        val ticket = SyncPairingTicket(
            deviceId = localDeviceId,
            deviceName = deviceName,
            hostIp = lanIp,
            port = lanPort,
            pin = pin,
            p2pAddress = p2pAddr,
            p2pName = p2pName,
            p2pPort = p2pPort,
            btAddress = btAddr,
            btName = btName,
            preferredTransport = effectivePref,
            allowFallback = allowFallback
        )
        LumaNfcHceService.activeTicketUri = ticket.toUriString()

        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.HOSTING,
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                wifiDirectReady = hw.wifiDirectPermitted,
                activeHostingChannels = activeChannels,
                activeTicket = ticket,
                activeFailoverNote = null,
                pendingStranger = null,
                errorMessage = null,
                diffReport = null,
                commitSummary = null,
                statusMessage = hostingGuidanceFor(it.triggerMethod, activeChannels)
            )
        }
    }

    /**
     * Connects to a Host using a Pairing Ticket obtained from In-App NFC Tap, QR Scan, Clipboard Paste, or Manual IP.
     * Enforces Zero-Leak Stranger Protection before initiating any connection, then executes deterministic
     * multi-channel automatic failover along the user's selected transport chain!
     */
    fun connectWithTicket(
        ticket: SyncPairingTicket,
        sourceLabel: String = "配对连接",
        bypassStrangerGate: Boolean = false
    ) {
        clearPendingApprovals()
        stopActiveTransports()

        // Zero-leak stranger check BEFORE touching any socket (unless already trusted or just approved)
        val alreadyTrusted = isDeviceTrusted(
            deviceId = ticket.deviceId,
            btAddress = ticket.btAddress,
            p2pAddress = ticket.p2pAddress
        )
        if (!alreadyTrusted && !bypassStrangerGate) {
            if (_state.value.strictTrustedOnlyMode) {
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
                        pendingStranger = null,
                        errorMessage = "已拦截陌生设备「${ticket.deviceName}」：当前开启了「仅限已信任设备」保护，如需首次配对请先关闭该开关。"
                    )
                }
                return
            }
            pendingClientApprovalTicket = ticket to sourceLabel
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.STRANGER_APPROVAL,
                    handshakeEventId = System.currentTimeMillis(),
                    handshakeTriggerLabel = "检测到陌生设备",
                    pendingStranger = PendingStrangerApproval(
                        deviceId = ticket.deviceId,
                        deviceName = ticket.deviceName,
                        channel = ticket.preferredTransport,
                        sourceLabel = sourceLabel,
                        isIncomingHostRequest = false
                    ),
                    errorMessage = null,
                    statusMessage = "识别到未保存的陌生光羽设备「${ticket.deviceName}」，请确认信任后再建立同步连接"
                )
            }
            return
        }

        val localPref = _state.value.preferredTransport
        val allowFallback = _state.value.autoFallbackEnabled && ticket.allowFallback

        val desiredOrder = buildList {
            val baseChain = localPref.buildFailoverChain(allowFallback)
            baseChain.forEach { ch ->
                if (ticket.supportsChannel(ch) && ch !in this) add(ch)
            }
            if (allowFallback) {
                ticket.preferredTransport.buildFailoverChain(true).forEach { ch ->
                    if (ticket.supportsChannel(ch) && ch !in this) add(ch)
                }
            }
        }

        if (desiredOrder.isEmpty()) {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.ERROR,
                    errorMessage = "对方提供的配对信息中没有与「${localPref.label}」匹配的可用通道，请开启「自动兜底切换」或调整底层传输通道。"
                )
            }
            return
        }

        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.CONNECTING,
                handshakeEventId = System.currentTimeMillis(),
                handshakeTriggerLabel = sourceLabel,
                activeFailoverNote = null,
                pendingStranger = null,
                errorMessage = null,
                diffReport = null,
                commitSummary = null,
                statusMessage = "$sourceLabel 成功 · 正在通过「${desiredOrder.first().label}」连接「${ticket.deviceName}」…"
            )
        }

        activeExchangeJob?.cancel()
        activeExchangeJob = scope.launch {
            val failureReasons = mutableListOf<String>()
            var connected: SyncStreamConnection? = null

            for ((idx, channel) in desiredOrder.withIndex()) {
                if (idx > 0) {
                    val prev = desiredOrder[idx - 1]
                    val failoverText = "${prev.shortLabel}未连通 → 自动切换至「${channel.label}」兜底连接…"
                    _state.update {
                        it.copy(
                            activeFailoverNote = failoverText,
                            statusMessage = failoverText
                        )
                    }
                }
                try {
                    connected = when (channel) {
                        SyncTransportChannel.LAN_WIFI -> {
                            transport.connectLanTcp(
                                hostIp = ticket.hostIp,
                                port = ticket.port,
                                peerLabel = ticket.deviceName,
                                channel = SyncTransportChannel.LAN_WIFI,
                                transportLabel = "$sourceLabel · 局域网 Wi-Fi"
                            )
                        }
                        SyncTransportChannel.WIFI_DIRECT -> {
                            transport.connectWifiDirectByTicket(
                                targetP2pAddress = ticket.p2pAddress,
                                targetP2pName = ticket.p2pName,
                                fallbackDeviceName = ticket.deviceName,
                                p2pPort = ticket.p2pPort,
                                onStatus = { msg -> _state.update { it.copy(statusMessage = msg) } }
                            )
                        }
                        SyncTransportChannel.BLUETOOTH -> {
                            transport.connectBluetoothByTicket(
                                btAddress = ticket.btAddress,
                                btName = ticket.btName,
                                fallbackDeviceName = ticket.deviceName,
                                onStatus = { msg -> _state.update { it.copy(statusMessage = msg) } }
                            )
                        }
                    }
                    break
                } catch (e: Exception) {
                    Log.w(TAG, "Channel ${channel.name} connect attempt failed: ${e.message}")
                    failureReasons += "${channel.shortLabel}（${e.localizedMessage ?: "不可达"}）"
                }
            }

            val liveConn = connected
            if (liveConn != null) {
                runBidirectionalExchange(
                    connection = liveConn,
                    pin = ticket.pin,
                    isHost = false,
                    sourceTicket = ticket,
                    approvedStrangerThisSession = alreadyTrusted || bypassStrangerGate
                )
            } else {
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
                        activeFailoverNote = null,
                        errorMessage = "所有通道均未能连通：${failureReasons.joinToString("；")}。请确认对方正处于「等待连接」状态。"
                    )
                }
            }
        }
    }

    fun approveStrangerConnection() {
        val pending = _state.value.pendingStranger ?: return
        if (pending.isIncomingHostRequest) {
            pendingHostApprovalDeferred?.complete(true)
        } else {
            val queued = pendingClientApprovalTicket
            pendingClientApprovalTicket = null
            if (queued != null) {
                connectWithTicket(queued.first, queued.second, bypassStrangerGate = true)
            }
        }
    }

    fun rejectStrangerConnection() {
        val pending = _state.value.pendingStranger ?: return
        if (pending.isIncomingHostRequest) {
            pendingHostApprovalDeferred?.complete(false)
        } else {
            pendingClientApprovalTicket = null
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.IDLE,
                    pendingStranger = null,
                    errorMessage = null,
                    statusMessage = "已拒绝陌生设备「${pending.deviceName}」的同步连接"
                )
            }
        }
    }

    private fun clearPendingApprovals() {
        pendingHostApprovalDeferred?.complete(false)
        pendingHostApprovalDeferred = null
        pendingClientApprovalTicket = null
    }

    // ---------------- Optional Direct Nearby Peer Discovery ----------------

    fun startNearbyDiscovery(channel: SyncTransportChannel = _state.value.preferredTransport) {
        clearPendingApprovals()
        stopActiveTransports()
        val hw = transport.inspectHardwareAvailability()
        _state.update {
            it.copy(
                preferredTransport = channel,
                phase = DualPhoneSyncPhase.DISCOVERING,
                localLanIp = hw.localLanIp,
                discoveredPeers = emptyList(),
                pendingStranger = null,
                errorMessage = null,
                statusMessage = when (channel) {
                    SyncTransportChannel.LAN_WIFI -> "正在搜索同一 Wi-Fi / 热点下等待连接的光羽手机…"
                    SyncTransportChannel.WIFI_DIRECT -> "正在搜索附近 Wi-Fi 直连设备…"
                    SyncTransportChannel.BLUETOOTH -> "正在列出已配对设备并扫描附近蓝牙手机…"
                }
            )
        }

        when (channel) {
            SyncTransportChannel.LAN_WIFI -> {
                transport.startLanDiscovery(
                    localIp = hw.localLanIp,
                    onPeerFound = { peer ->
                        _state.update { st ->
                            val updated = st.discoveredPeers.filterNot { it.id == peer.id } + peer
                            st.copy(
                                discoveredPeers = updated,
                                statusMessage = "已发现 ${updated.size} 台局域网光羽手机，点击输入 6 位码连接"
                            )
                        }
                    },
                    onPeerLost = { lostName ->
                        _state.update { st ->
                            st.copy(discoveredPeers = st.discoveredPeers.filterNot { it.displayName == lostName })
                        }
                    }
                )
            }
            SyncTransportChannel.WIFI_DIRECT -> {
                transport.startWifiDirectDiscovery(
                    onPeersUpdated = { peers ->
                        _state.update { st ->
                            st.copy(
                                discoveredPeers = peers,
                                statusMessage = if (peers.isEmpty()) {
                                    "暂未发现 Wi-Fi 直连设备，请确认另一台手机也打开了同步中心"
                                } else {
                                    "发现 ${peers.size} 台附近设备，点击输入 6 位安全码发起无路由直连"
                                }
                            )
                        }
                    },
                    onGroupConnected = { info -> handleManualWifiDirectGroupFormed(info) },
                    onStatusMessage = { msg -> _state.update { it.copy(statusMessage = msg) } }
                )
            }
            SyncTransportChannel.BLUETOOTH -> {
                val bonded = transport.listBondedBluetoothPeers()
                _state.update {
                    it.copy(
                        discoveredPeers = bonded,
                        statusMessage = if (bonded.isNotEmpty()) {
                            "已列出 ${bonded.size} 台已配对设备，正在继续扫描附近蓝牙手机…"
                        } else {
                            "正在扫描附近蓝牙手机，点击即可输入对方 6 位码离线直连…"
                        }
                    )
                }
                transport.startBluetoothDiscovery { peer ->
                    _state.update { st ->
                        val merged = st.discoveredPeers.filterNot { it.id == peer.id } + peer
                        st.copy(discoveredPeers = merged)
                    }
                }
            }
        }
    }

    fun connectDiscoveredPeerWithPin(peer: DiscoveredSyncPeer, pin: String) {
        val cleanPin = pin.filter { it.isDigit() }
        if (cleanPin.length != 6) {
            _state.update { it.copy(errorMessage = "请输入对端手机显示的 6 位安全配对码") }
            return
        }
        when (peer.channel) {
            SyncTransportChannel.LAN_WIFI -> {
                connectWithTicket(
                    SyncPairingTicket(
                        deviceName = peer.displayName,
                        hostIp = peer.hostAddress,
                        port = peer.port,
                        pin = cleanPin,
                        preferredTransport = SyncTransportChannel.LAN_WIFI,
                        allowFallback = false
                    ),
                    sourceLabel = "附近局域网发现",
                    bypassStrangerGate = ! _state.value.strictTrustedOnlyMode
                )
            }
            SyncTransportChannel.WIFI_DIRECT -> {
                pendingManualPeerPin = cleanPin
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.CONNECTING,
                        errorMessage = null,
                        statusMessage = "正在与「${peer.displayName}」建立 Wi-Fi 直连…"
                    )
                }
                transport.connectWifiDirectPeer(peer.p2pDeviceAddress) { ok, msg ->
                    _state.update {
                        if (ok) it.copy(statusMessage = msg)
                        else it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = msg)
                    }
                }
            }
            SyncTransportChannel.BLUETOOTH -> {
                connectWithTicket(
                    SyncPairingTicket(
                        deviceName = peer.displayName,
                        pin = cleanPin,
                        btAddress = peer.btAddress,
                        btName = peer.displayName,
                        preferredTransport = SyncTransportChannel.BLUETOOTH,
                        allowFallback = false
                    ),
                    sourceLabel = "附近蓝牙发现",
                    bypassStrangerGate = ! _state.value.strictTrustedOnlyMode
                )
            }
        }
    }

    private fun handleManualWifiDirectGroupFormed(info: WifiP2pInfo) {
        if (_state.value.phase == DualPhoneSyncPhase.EXCHANGING ||
            _state.value.phase == DualPhoneSyncPhase.DIFF_PREVIEW
        ) return
        val pin = pendingManualPeerPin.takeIf { it.length == 6 } ?: return
        val groupOwnerIp = info.groupOwnerAddress?.hostAddress.orEmpty()
        if (info.isGroupOwner) {
            transport.startWifiDirectGroupOwnerServer(
                onClientConnected = { conn ->
                    runBidirectionalExchange(conn, pin = pin, isHost = true, sourceTicket = null, approvedStrangerThisSession = false)
                },
                onError = { err -> _state.update { it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err) } }
            )
        } else if (groupOwnerIp.isNotBlank()) {
            activeExchangeJob?.cancel()
            activeExchangeJob = scope.launch {
                try {
                    delay(500L)
                    val conn = transport.connectLanTcp(
                        hostIp = groupOwnerIp,
                        port = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
                        peerLabel = "Wi-Fi 直连主机",
                        channel = SyncTransportChannel.WIFI_DIRECT,
                        transportLabel = "Wi-Fi 直连点对点通道"
                    )
                    runBidirectionalExchange(conn, pin = pin, isHost = false, sourceTicket = null, approvedStrangerThisSession = true)
                } catch (e: Exception) {
                    _state.update {
                        it.copy(
                            phase = DualPhoneSyncPhase.ERROR,
                            errorMessage = "Wi-Fi 直连接入失败：${e.localizedMessage}"
                        )
                    }
                }
            }
        }
    }

    // ---------------- Unified Authenticated 2-Phase Zero-Leak Exchange ----------------

    private fun runBidirectionalExchange(
        connection: SyncStreamConnection,
        pin: String,
        isHost: Boolean,
        sourceTicket: SyncPairingTicket?,
        approvedStrangerThisSession: Boolean
    ) {
        activeExchangeJob?.cancel()
        activeExchangeJob = scope.launch {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.EXCHANGING,
                    activeConnectedChannel = connection.channel,
                    pendingStranger = null,
                    errorMessage = null,
                    statusMessage = "已通过「${connection.channel.label}」连上 ${connection.peerLabel}，正在校验设备指纹与安全码…"
                )
            }
            try {
                val localDeviceId = _state.value.localDeviceId.ifBlank {
                    secureStore.getOrCreateLocalSyncDeviceId().also { id ->
                        _state.update { st -> st.copy(localDeviceId = id) }
                    }
                }
                val localDeviceName = _state.value.localDeviceName
                val scopeOpts = _state.value.scopeOptions

                val (peerHello, remoteSnapshot, localSnapshot) = connection.use { conn ->
                    val channel = SyncFramedChannel(conn.inputStream, conn.outputStream, pin)

                    if (isHost) {
                        val hello = withContext(Dispatchers.IO) { channel.readClientHello() }
                        val trusted = isDeviceTrusted(deviceId = hello.deviceId)
                        if (!trusted) {
                            if (_state.value.strictTrustedOnlyMode) {
                                withContext(Dispatchers.IO) {
                                    channel.sendRejected("对端开启了「仅限已信任设备」保护，已拒绝陌生设备连接")
                                }
                                throw SecurityException("已拦截陌生设备「${hello.deviceName}」的同步请求（仅限已信任设备模式）")
                            }
                            val approval = CompletableDeferred<Boolean>()
                            pendingHostApprovalDeferred = approval
                            _state.update {
                                it.copy(
                                    phase = DualPhoneSyncPhase.STRANGER_APPROVAL,
                                    pendingStranger = PendingStrangerApproval(
                                        deviceId = hello.deviceId,
                                        deviceName = hello.deviceName,
                                        channel = conn.channel,
                                        sourceLabel = "收到外部设备同步请求",
                                        isIncomingHostRequest = true
                                    ),
                                    statusMessage = "陌生设备「${hello.deviceName}」请求同步账本，确认信任后才会传输数据"
                                )
                            }
                            val approved = approval.await()
                            pendingHostApprovalDeferred = null
                            if (!approved) {
                                withContext(Dispatchers.IO) {
                                    channel.sendRejected("对端用户拒绝了本次陌生设备同步请求")
                                }
                                throw UserRejectedStrangerException("已拒绝陌生设备「${hello.deviceName}」的同步请求")
                            }
                        }

                        _state.update {
                            it.copy(
                                phase = DualPhoneSyncPhase.EXCHANGING,
                                pendingStranger = null,
                                statusMessage = "设备信任校验通过 · 正在加密互传双向增量快照…"
                            )
                        }
                        val localSnap = financeRepo.buildSyncSnapshot(localDeviceName, scopeOpts)
                        val localBytes = withContext(Dispatchers.Default) {
                            SyncPayloadCodec.encodeSnapshotGzip(localSnap)
                        }
                        val remoteBytes = withContext(Dispatchers.IO) {
                            channel.sendHelloReply(localDeviceId, localDeviceName)
                            channel.hostExchangeSnapshotAfterHello(localBytes)
                        }
                        Triple(hello, SyncPayloadCodec.decodeSnapshotGzip(remoteBytes), localSnap)
                    } else {
                        val hello = withContext(Dispatchers.IO) {
                            channel.clientSendHelloAndAwaitReply(localDeviceId, localDeviceName)
                        }
                        val trusted = isDeviceTrusted(deviceId = hello.deviceId)
                        if (!trusted && !approvedStrangerThisSession && _state.value.strictTrustedOnlyMode) {
                            withContext(Dispatchers.IO) {
                                channel.sendRejected("对端开启了「仅限已信任设备」保护，已中止连接")
                            }
                            throw SecurityException("已拦截陌生主机「${hello.deviceName}」（仅限已信任设备模式）")
                        }
                        _state.update {
                            it.copy(
                                phase = DualPhoneSyncPhase.EXCHANGING,
                                pendingStranger = null,
                                statusMessage = "主机安全校验通过 · 正在加密互传双向增量快照…"
                            )
                        }
                        val localSnap = financeRepo.buildSyncSnapshot(localDeviceName, scopeOpts)
                        val localBytes = withContext(Dispatchers.Default) {
                            SyncPayloadCodec.encodeSnapshotGzip(localSnap)
                        }
                        val remoteBytes = withContext(Dispatchers.IO) {
                            channel.clientExchangeSnapshotAfterHello(localBytes)
                        }
                        Triple(hello, SyncPayloadCodec.decodeSnapshotGzip(remoteBytes), localSnap)
                    }
                }

                // Persist & unify trusted peer identity across LAN / Wi-Fi Direct / Bluetooth!
                val resolvedPeerName = peerHello.deviceName.ifBlank { remoteSnapshot.deviceName }
                val resolvedLanIp = when {
                    sourceTicket != null && sourceTicket.hostIp.isNotBlank() -> sourceTicket.hostIp
                    connection.channel == SyncTransportChannel.LAN_WIFI &&
                        connection.peerLabel.count { it == '.' } == 3 -> connection.peerLabel
                    else -> ""
                }
                secureStore.upsertTrustedSyncDevice(
                    deviceId = peerHello.deviceId.ifBlank { sourceTicket?.deviceId.orEmpty() },
                    displayName = resolvedPeerName,
                    channel = connection.channel,
                    lanIp = resolvedLanIp,
                    lanPort = sourceTicket?.port ?: SyncPairingTicket.DEFAULT_LAN_PORT,
                    p2pName = sourceTicket?.p2pName.orEmpty(),
                    p2pAddress = sourceTicket?.p2pAddress.orEmpty(),
                    btName = sourceTicket?.btName.orEmpty(),
                    btAddress = sourceTicket?.btAddress.orEmpty()
                )

                val diff = withContext(Dispatchers.Default) {
                    SyncDiffEngine.computeDiff(
                        local = localSnapshot,
                        remote = remoteSnapshot,
                        transportLabel = connection.transportLabel,
                        scope = scopeOpts
                    )
                }

                stopActiveTransports()
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.DIFF_PREVIEW,
                        diffReport = diff,
                        pendingStranger = null,
                        activeFailoverNote = null,
                        errorMessage = null,
                        statusMessage = "HMAC 校验与信任认证已通过，请核对下方去重差异预览后确认合并"
                    )
                }
            } catch (rejected: UserRejectedStrangerException) {
                stopActiveTransports()
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.IDLE,
                        pendingStranger = null,
                        activeTicket = null,
                        activeHostingChannels = emptyList(),
                        errorMessage = null,
                        statusMessage = rejected.message ?: "已拒绝陌生设备同步请求"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Bidirectional exchange failed", e)
                stopActiveTransports()
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
                        pendingStranger = null,
                        errorMessage = e.localizedMessage ?: "数据交换中断，请重试"
                    )
                }
            }
        }
    }

    fun confirmAndApplyMerge() {
        val diff = _state.value.diffReport ?: return
        if (_state.value.phase == DualPhoneSyncPhase.COMMITTING) return
        val policy = _state.value.balancePolicy
        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.COMMITTING,
                statusMessage = "正在原子写入去重账单并同步账户余额…"
            )
        }
        scope.launch {
            try {
                val summary = financeRepo.applySyncMerge(diff, policy)
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.COMPLETED,
                        commitSummary = summary,
                        statusMessage = "双向增量同步已完成"
                    )
                }
                onSyncCommitted(summary)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
                        errorMessage = "本地合并写入失败：${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun resetToIdle() {
        clearPendingApprovals()
        activeExchangeJob?.cancel()
        stopActiveTransports()
        val hw = transport.inspectHardwareAvailability()
        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.IDLE,
                activeHostingChannels = emptyList(),
                activeTicket = null,
                activeFailoverNote = null,
                activeConnectedChannel = null,
                pendingStranger = null,
                discoveredPeers = emptyList(),
                diffReport = null,
                commitSummary = null,
                errorMessage = null,
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                wifiDirectReady = hw.wifiDirectPermitted,
                statusMessage = idleGuidanceFor(it.triggerMethod, it.preferredTransport)
            )
        }
    }

    fun stopActiveTransports() {
        LumaNfcHceService.activeTicketUri = ""
        transport.stopAll()
    }

    fun shutdown() {
        clearPendingApprovals()
        activeExchangeJob?.cancel()
        stopActiveTransports()
    }

    private fun idleGuidanceFor(trigger: SyncTriggerMethod, channel: SyncTransportChannel): String = when (trigger) {
        SyncTriggerMethod.NFC_TAP ->
            "NFC 碰一碰仅在应用内生效，绝不误触地铁/门禁卡；轻触另一台光羽主机背部即可秒连，优先走「${channel.label}」"
        SyncTriggerMethod.QR_CODE ->
            "展示本机二维码供对方扫描，或直接相机扫描对方同步码；底层优先走「${channel.label}」"
        SyncTriggerMethod.CODE_OR_IP ->
            "粘贴加密口令、手动输入 IP + 6 位码，或按底层通道直接搜索附近光羽手机；优先走「${channel.label}」"
    }

    private fun hostingGuidanceFor(
        trigger: SyncTriggerMethod,
        activeChannels: List<SyncTransportChannel>
    ): String {
        val channelSummary = activeChannels.joinToString(" → ") { it.shortLabel }
        return when (trigger) {
            SyncTriggerMethod.NFC_TAP ->
                "应用内 NFC 专属广播已就绪（底层：$channelSummary）· 轻贴另一台光羽手机背部即可直连"
            SyncTriggerMethod.QR_CODE ->
                "同步二维码已生成（底层：$channelSummary）· 用另一台手机扫一扫即可开始安全传输"
            SyncTriggerMethod.CODE_OR_IP ->
                "安全口令与直连监听已就绪（底层：$channelSummary）· 复制口令或输入 6 位码即可直连"
        }
    }

    private class UserRejectedStrangerException(message: String) : Exception(message)

    companion object {
        private const val TAG = "DualPhoneSyncCoord"
    }
}
