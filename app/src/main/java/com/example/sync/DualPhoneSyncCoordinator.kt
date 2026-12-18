package com.example.sync

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.data.FinanceRepository
import com.example.data.LocalSecureStore
import com.example.media.MediaVaultManager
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
    val isIncomingHostRequest: Boolean,
    val verificationCode: String = ""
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
    val localCustomApiCount: Int = 0,
    val localLanIp: String = "",
    val bluetoothReady: Boolean = false,
    val bluetoothAdvertiseReady: Boolean = false,
    val wifiDirectReady: Boolean = false,
    val isRadarActive: Boolean = false,
    val activeHostingChannels: List<SyncTransportChannel> = emptyList(),
    val activeTicket: SyncPairingTicket? = null,
    val activeFailoverNote: String? = null,
    val activeConnectedChannel: SyncTransportChannel? = null,
    val transferProgress: SyncTransferProgress? = null,
    val nfcProximityHint: String? = null,
    val proximityDetectedPeer: DiscoveredSyncPeer? = null,
    val handshakeEventId: Long = 0L,
    val handshakeTriggerLabel: String = "",
    val discoveredPeers: List<DiscoveredSyncPeer> = emptyList(),
    val trustedDevices: List<TrustedSyncDevice> = emptyList(),
    val strictTrustedOnlyMode: Boolean = false,
    val pendingStranger: PendingStrangerApproval? = null,
    val importIncomingApiProfiles: Boolean = true,
    val importIncomingApiRouting: Boolean = false,
    val importIncomingMediaAttachments: Boolean = true,
    val statusMessage: String = "一台点击「作为主机发起同步」，另一台停在此页轻贴背部即可握手",
    val diffReport: SyncDiffReport? = null,
    val commitSummary: SyncCommitSummary? = null,
    val errorMessage: String? = null
) {
    val failoverChain: List<SyncTransportChannel>
        get() = preferredTransport.buildFailoverChain(autoFallbackEnabled)

    val localShortFingerprint: String
        get() = localDeviceId.take(6).uppercase(Locale.ROOT)

    val verifiedLumaPeers: List<DiscoveredSyncPeer>
        get() = discoveredPeers.filter { it.isLumaVerified }

    val fallbackBondedPhonePeers: List<DiscoveredSyncPeer>
        get() = discoveredPeers.filter { !it.isLumaVerified }

    fun isPeerTrusted(peer: DiscoveredSyncPeer): Boolean {
        return trustedDevices.any { d ->
            (peer.deviceId.isNotBlank() && d.deviceId.equals(peer.deviceId, ignoreCase = true)) ||
                (peer.btAddress.isNotBlank() && d.lastBtAddress.equals(peer.btAddress, ignoreCase = true)) ||
                (peer.p2pDeviceAddress.isNotBlank() && d.lastP2pAddress.equals(peer.p2pDeviceAddress, ignoreCase = true))
        }
    }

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
 * Unified Dual-Phone Sync Coordinator (v5.0.0):
 *  - Exclusive Luma-Only Multi-Channel Radar (LAN UDP/NSD + BLE Exclusive UUID + Wi-Fi Direct DNS-SD)
 *    with strict `deviceId` deduplication across all transports.
 *  - Direct 6-Digit PIN Auto-Match: typing a 6-digit PIN directly locates the exact nearby Luma phone
 *    via `pinHash` and connects immediately with automatic multi-channel failover — zero IP typing!
 *  - Dual-Engine "碰一碰": Hardened Android 15/HyperOS NFC HCE + BLE Ultra-Close Proximity (`RSSI >= -48 dBm`)
 *    magnetic detection so even phones with hardware transit cards connect effortlessly.
 *  - Wire-level AES-256-GCM + HMAC-SHA256 end-to-end encryption with live throughput telemetry.
 */
class DualPhoneSyncCoordinator(
    private val context: Context,
    private val financeRepo: FinanceRepository,
    private val secureStore: LocalSecureStore,
    private val mediaVaultManager: MediaVaultManager,
    private val scope: CoroutineScope,
    private val onSyncCommitted: (SyncCommitSummary) -> Unit
) {
    private val transport = NearFieldSyncEngine(context)
    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<DualPhoneSyncUiState> = _state.asStateFlow()

    private var activeExchangeJob: Job? = null
    private var pinLookupJob: Job? = null
    private var idleRadioTimeoutJob: Job? = null
    private var resumeRadarOnForeground: Boolean = false
    private var hostConnectionClaimed = AtomicBoolean(false)
    private val commitInProgress = AtomicBoolean(false)
    private var pendingHostApprovalDeferred: CompletableDeferred<Boolean>? = null
    private var pendingClientApprovalTicket: Pair<SyncPairingTicket, String>? = null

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
        scope.launch {
            secureStore.preferencesFlow.collect { prefs ->
                val count = prefs.apiProfiles.count { !it.isBuiltIn && it.baseUrl.isNotBlank() }
                _state.update { it.copy(localCustomApiCount = count) }
            }
        }
    }

    private fun buildInitialState(): DualPhoneSyncUiState {
        val hw = transport.inspectHardwareAvailability()
        val smartDefaultChannel = when {
            hw.localLanIp.isNotBlank() -> SyncTransportChannel.LAN_WIFI
            hw.wifiDirectPermitted -> SyncTransportChannel.WIFI_DIRECT
            hw.bluetoothEnabled && hw.bluetoothPermitted -> SyncTransportChannel.BLUETOOTH
            else -> SyncTransportChannel.LAN_WIFI
        }
        return DualPhoneSyncUiState(
            preferredTransport = smartDefaultChannel,
            localLanIp = hw.localLanIp,
            bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
            bluetoothAdvertiseReady = hw.bluetoothEnabled && hw.bluetoothAdvertisePermitted,
            wifiDirectReady = hw.wifiDirectPermitted
        )
    }

    fun createBluetoothDiscoverableIntent(): Intent =
        transport.createBluetoothDiscoverableIntent(300)

    fun reportNfcProximityHint(message: String) {
        _state.update {
            it.copy(
                handshakeEventId = System.currentTimeMillis(),
                nfcProximityHint = message
            )
        }
    }

    fun dismissProximityBanner() {
        _state.update { it.copy(proximityDetectedPeer = null, nfcProximityHint = null) }
    }

    private fun isDeviceTrusted(
        deviceId: String = "",
        btAddress: String = "",
        p2pAddress: String = ""
    ): Boolean {
        val cleanId = deviceId.trim()
        val cleanBt = btAddress.trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
        val cleanP2p = p2pAddress.trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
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
                    nfcProximityHint = null,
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
                bluetoothAdvertiseReady = hw.bluetoothEnabled && hw.bluetoothAdvertisePermitted,
                wifiDirectReady = hw.wifiDirectPermitted,
                nfcProximityHint = null,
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
        val safe = if (options.hasAnySelected) options else options.copy(includeLedgerData = true)
        _state.update { it.copy(scopeOptions = safe) }
    }

    fun updateBalancePolicy(policy: AccountBalanceMergePolicy) {
        _state.update { it.copy(balancePolicy = policy) }
    }

    fun setImportIncomingApiProfiles(enabled: Boolean) {
        _state.update { it.copy(importIncomingApiProfiles = enabled) }
    }

    fun setImportIncomingApiRouting(enabled: Boolean) {
        _state.update { it.copy(importIncomingApiRouting = enabled) }
    }

    fun setImportIncomingMediaAttachments(enabled: Boolean) {
        _state.update { it.copy(importIncomingMediaAttachments = enabled) }
    }

    private fun clearMediaStagingDir() {
        runCatching {
            val dir = mediaVaultManager.syncStagingDir()
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    fun refreshLocalNetwork() {
        val hw = transport.inspectHardwareAvailability()
        _state.update { st ->
            val nextPref = if (st.phase == DualPhoneSyncPhase.IDLE &&
                st.preferredTransport == SyncTransportChannel.LAN_WIFI &&
                hw.localLanIp.isBlank()
            ) {
                when {
                    hw.wifiDirectPermitted -> SyncTransportChannel.WIFI_DIRECT
                    hw.bluetoothEnabled && hw.bluetoothPermitted -> SyncTransportChannel.BLUETOOTH
                    else -> st.preferredTransport
                }
            } else st.preferredTransport
            st.copy(
                preferredTransport = nextPref,
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                bluetoothAdvertiseReady = hw.bluetoothEnabled && hw.bluetoothAdvertisePermitted,
                wifiDirectReady = hw.wifiDirectPermitted
            )
        }
    }

    // ---------------- Unified Passive/Active Luma-Only Multi-Channel Radar ----------------

    /**
     * Starts exclusive Luma-Only discovery across ALL 3 transports simultaneously
     * (LAN UDP/NSD + Exclusive Luma BLE UUID + Wi-Fi Direct DNS-SD).
     * Never lists earbuds, watches, cars, printers, or duplicates!
     */
    fun ensureUnifiedNearbyRadarRunning(forceRestart: Boolean = false) {
        val st = _state.value
        if (st.phase != DualPhoneSyncPhase.IDLE && st.phase != DualPhoneSyncPhase.DISCOVERING) return
        if (st.isRadarActive && !forceRestart) return

        val hw = transport.inspectHardwareAvailability()
        val localDid = st.localDeviceId
        if (forceRestart) {
            transport.stopLanDiscovery()
            transport.bleEngine.stopScanning()
            transport.stopWifiDirect()
        }

        // Keep bonded Classic-PHONE-only devices strictly as secondary fallback (never headphones/watches!)
        val bondedPhones = transport.listBondedBluetoothPhonesOnly()
        _state.update { curr ->
            var merged = if (forceRestart) emptyList() else curr.discoveredPeers.filter { it.isLumaVerified }
            bondedPhones.forEach { bp -> merged = DiscoveredSyncPeer.mergeIntoList(merged, bp) }
            curr.copy(
                isRadarActive = true,
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                bluetoothAdvertiseReady = hw.bluetoothEnabled && hw.bluetoothAdvertisePermitted,
                wifiDirectReady = hw.wifiDirectPermitted,
                discoveredPeers = merged
            )
        }

        fun onLumaPeerFound(peer: DiscoveredSyncPeer) {
            _state.update { curr ->
                val updated = DiscoveredSyncPeer.mergeIntoList(curr.discoveredPeers, peer)
                curr.copy(discoveredPeers = updated)
            }
        }

        // 1. LAN UDP Broadcast + NSD (only if on Wi-Fi / Hotspot)
        if (hw.localLanIp.isNotBlank()) {
            transport.startLanDiscovery(
                localIp = hw.localLanIp,
                localDeviceId = localDid,
                onPeerFound = ::onLumaPeerFound,
                onPeerLost = { lostName ->
                    _state.update { curr ->
                        curr.copy(discoveredPeers = curr.discoveredPeers.filterNot {
                            it.displayName == lostName && it.availableChannels == setOf(SyncTransportChannel.LAN_WIFI)
                        })
                    }
                }
            )
        }

        // 2. Exclusive Luma BLE UUID Scanner + Ultra-Close Proximity ("磁吸碰一碰")
        if (hw.bluetoothEnabled && hw.bluetoothPermitted) {
            transport.bleEngine.startScanning(
                localDeviceId = localDid,
                onPeerDiscovered = ::onLumaPeerFound,
                onUltraCloseProximity = { closePeer ->
                    val phase = _state.value.phase
                    if (phase == DualPhoneSyncPhase.IDLE || phase == DualPhoneSyncPhase.DISCOVERING) {
                        _state.update { curr ->
                            curr.copy(
                                proximityDetectedPeer = closePeer,
                                handshakeEventId = System.currentTimeMillis(),
                                handshakeTriggerLabel = "磁吸贴近 · ${closePeer.displayName}"
                            )
                        }
                    }
                }
            )
        }

        // 3. Exclusive Luma Wi-Fi Direct DNS-SD Discovery (`_lumaledger._tcp`)
        if (hw.wifiDirectPermitted) {
            transport.startWifiDirectLumaDiscovery(
                localDeviceId = localDid,
                onPeerFound = ::onLumaPeerFound,
                onStatusMessage = { }
            )
        }
        scheduleIdleRadioAutoStop("附近雷达已自动休眠省电，点击「刷新」可重新扫描")
    }

    fun stopNearbyRadar() {
        idleRadioTimeoutJob?.cancel()
        transport.stopLanDiscovery()
        transport.bleEngine.stopScanning()
        if (_state.value.phase != DualPhoneSyncPhase.HOSTING &&
            _state.value.phase != DualPhoneSyncPhase.CONNECTING &&
            _state.value.phase != DualPhoneSyncPhase.EXCHANGING
        ) {
            transport.stopWifiDirect()
        }
        _state.update { it.copy(isRadarActive = false) }
    }

    /**
     * Immediately stops all BLE/LAN/Wi-Fi Direct/Multicast radios when the Activity enters background (`ON_STOP`),
     * preventing severe background battery drain if the user presses Home or locks the screen.
     */
    fun pauseForBackground() {
        val phase = _state.value.phase
        if (phase == DualPhoneSyncPhase.EXCHANGING || phase == DualPhoneSyncPhase.COMMITTING) {
            return // Let active encrypted transfer finish cleanly
        }
        resumeRadarOnForeground = _state.value.isRadarActive || phase == DualPhoneSyncPhase.IDLE
        idleRadioTimeoutJob?.cancel()
        pinLookupJob?.cancel()
        if (phase == DualPhoneSyncPhase.HOSTING) {
            stopActiveTransports()
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.IDLE,
                    activeHostingChannels = emptyList(),
                    activeTicket = null,
                    statusMessage = "进入后台已自动关闭主机广播以省电，可重新点击「发起同步」"
                )
            }
        } else {
            stopNearbyRadar()
        }
    }

    fun resumeFromForeground() {
        if (resumeRadarOnForeground && _state.value.phase == DualPhoneSyncPhase.IDLE) {
            resumeRadarOnForeground = false
            ensureUnifiedNearbyRadarRunning()
        }
    }

    private fun scheduleIdleRadioAutoStop(timeoutMessage: String) {
        idleRadioTimeoutJob?.cancel()
        idleRadioTimeoutJob = scope.launch {
            delay(IDLE_RADIO_TIMEOUT_MS)
            val phase = _state.value.phase
            if (phase == DualPhoneSyncPhase.IDLE && _state.value.isRadarActive) {
                stopNearbyRadar()
                _state.update { it.copy(statusMessage = timeoutMessage) }
            } else if (phase == DualPhoneSyncPhase.HOSTING) {
                stopActiveTransports()
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.IDLE,
                        activeHostingChannels = emptyList(),
                        activeTicket = null,
                        statusMessage = "主机广播已超过 5 分钟自动停止省电，需要时可再次发起"
                    )
                }
            }
        }
    }

    // ---------------- Direct 6-Digit PIN or Full Ticket Connect (ZERO IP / ZERO List Click!) ----------------

    /**
     * Accepts ANY user input:
     *  - A 6-digit pairing PIN (e.g. `482910`): automatically searches all live discovered Luma phones
     *    across LAN + BLE + Wi-Fi Direct via `pinHash` and connects directly!
     *  - A full `luma://sync?v=2&...` URI or optical `LUMA ...` tag: parses & connects immediately!
     */
    fun connectByDirectInput(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            _state.update { it.copy(errorMessage = "请输入 6 位安全口令，或粘贴完整配对链接") }
            return
        }
        // 1. Full URI or optical tag?
        SyncPairingTicket.parseFromUriOrText(trimmed)?.let { ticket ->
            connectWithTicket(ticket, sourceLabel = "口令直连", bypassStrangerGate = !_state.value.strictTrustedOnlyMode)
            return
        }
        // 2. Pure 6-digit PIN -> Auto-match nearby Luma Host!
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length == 6) {
            connectByDirectSixDigitPin(digits)
            return
        }
        _state.update { it.copy(errorMessage = "请输入对方显示的 6 位数字口令，或粘贴完整的 luma://sync 配对口令") }
    }

    /**
     * Connects directly using ONLY the 6-digit PIN shown on the Host phone!
     * Matches `SyncFingerprint.pinMatchToken(pin, peer.deviceId)` across LAN UDP, BLE GATT, and Wi-Fi Direct DNS-SD.
     */
    fun connectByDirectSixDigitPin(pin: String) {
        val cleanPin = pin.filter { it.isDigit() }
        if (cleanPin.length != 6) {
            _state.update { it.copy(errorMessage = "请输入完整的 6 位数字配对口令") }
            return
        }
        pinLookupJob?.cancel()
        ensureUnifiedNearbyRadarRunning()

        // Fast-path: check already-discovered peers immediately!
        val immediate = _state.value.discoveredPeers.firstOrNull { it.matchesSixDigitPin(cleanPin) }
        if (immediate != null) {
            connectDiscoveredPeerWithPin(immediate, cleanPin, sourceLabel = "6位口令直连")
            return
        }

        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.CONNECTING,
                errorMessage = null,
                transferProgress = SyncTransferProgress(
                    direction = SyncTransferDirection.CONNECTING,
                    channel = it.preferredTransport,
                    peerName = "正在按口令 #$cleanPin 定位附近光羽手机"
                ),
                statusMessage = "正在通过局域网 / 蓝牙 / Wi-Fi直连自动匹配口令 #$cleanPin …"
            )
        }

        pinLookupJob = scope.launch {
            var matched: DiscoveredSyncPeer? = null
            repeat(18) { // Up to 4.5s active match window
                delay(250L)
                matched = _state.value.discoveredPeers.firstOrNull { it.matchesSixDigitPin(cleanPin) }
                if (matched != null) return@repeat
            }
            val found = matched
            if (found != null) {
                connectDiscoveredPeerWithPin(found, cleanPin, sourceLabel = "6位口令直连")
            } else {
                // Single live verified Luma peer nearby? Try connecting directly even if pinHash wasn't in NSD!
                val singleVerified = _state.value.verifiedLumaPeers.singleOrNull()
                if (singleVerified != null) {
                    connectDiscoveredPeerWithPin(singleVerified, cleanPin, sourceLabel = "6位口令直连")
                } else {
                    _state.update {
                        it.copy(
                            phase = DualPhoneSyncPhase.IDLE,
                            transferProgress = null,
                            errorMessage = "未匹配到口令 #$cleanPin 对应的附近光羽主机。请确认对方已点击「发起同步（作为主机）」，或直接扫码连接。"
                        )
                    }
                    ensureUnifiedNearbyRadarRunning()
                }
            }
        }
    }

    /**
     * 1-Tap Direct Connect to any discovered nearby Luma phone — ZERO 6-digit PIN typing needed!
     * Uses Protocol v3 Ephemeral ECDH P-256 + AES-256-GCM + 4-digit SAS verification:
     *  - Previously trusted devices connect and transfer with ZERO prompts.
     *  - New devices show a crisp 1-tap Host confirmation with a matching 4-digit verification code.
     */
    fun connectDiscoveredPeerDirectly(
        peer: DiscoveredSyncPeer,
        sourceLabel: String = "附近光羽一键直连"
    ) {
        val ticket = peer.toPairingTicket(
            pin = "", // Blank PIN activates Protocol v3 Direct ECDH P-256 handshake
            preferredChannel = _state.value.preferredTransport,
            allowFallback = _state.value.autoFallbackEnabled
        )
        connectWithTicket(
            ticket = ticket,
            sourceLabel = sourceLabel,
            bypassStrangerGate = !_state.value.strictTrustedOnlyMode
        )
    }

    fun connectDiscoveredPeerWithPin(
        peer: DiscoveredSyncPeer,
        pin: String,
        sourceLabel: String = "附近光羽直连"
    ) {
        val cleanPin = pin.filter { it.isDigit() }
        if (cleanPin.length != 6) {
            _state.update { it.copy(errorMessage = "请输入对方手机显示的 6 位安全配对码") }
            return
        }
        val ticket = peer.toPairingTicket(
            pin = cleanPin,
            preferredChannel = _state.value.preferredTransport,
            allowFallback = _state.value.autoFallbackEnabled
        )
        connectWithTicket(
            ticket = ticket,
            sourceLabel = sourceLabel,
            bypassStrangerGate = !_state.value.strictTrustedOnlyMode
        )
    }

    // ---------------- Multi-Channel Host Mode (LAN + Wi-Fi Direct + BT + BLE GATT + NFC HCE) ----------------

    fun startUnifiedHosting() {
        pinLookupJob?.cancel()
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
        val pinHash = SyncFingerprint.pinMatchToken(pin, localDeviceId)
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
        var bleL2capPsm = 0
        val startupErrors = mutableListOf<String>()

        fun handleIncomingClient(conn: SyncStreamConnection) {
            if (!hostConnectionClaimed.compareAndSet(false, true)) {
                conn.close()
                return
            }
            _state.update {
                it.copy(
                    handshakeEventId = System.currentTimeMillis(),
                    handshakeTriggerLabel = "已接入 ${conn.channel.label}",
                    nfcProximityHint = null,
                    proximityDetectedPeer = null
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

        // Seed ticket so LAN UDP Beacon & BLE GATT have deviceId + pinHash right from ms 0
        val seedTicket = SyncPairingTicket(
            deviceId = localDeviceId,
            deviceName = deviceName,
            hostIp = hw.localLanIp,
            port = lanPort,
            pin = pin,
            btAddress = hw.bluetoothAddress,
            btName = hw.bluetoothName.ifBlank { deviceName },
            preferredTransport = pref,
            allowFallback = allowFallback
        )

        // 1. LAN Wi-Fi listener (TCP + UDP Broadcast Beacon v3 + NSD)
        if (SyncTransportChannel.LAN_WIFI in chain) {
            if (hw.localLanIp.isNotBlank()) {
                runCatching {
                    lanPort = transport.startLanHostServer(
                        preferredPort = SyncPairingTicket.DEFAULT_LAN_PORT,
                        ticket = seedTicket,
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
                startupErrors += "当前未连接 Wi-Fi 或热点"
            }
        }

        // 2. Wi-Fi Direct listener (deterministic Android 10+ Group Owner + DNS-SD `_lumaledger._tcp`)
        if (SyncTransportChannel.WIFI_DIRECT in chain) {
            if (hw.wifiDirectPermitted) {
                runCatching {
                    val boundP2p = transport.startWifiDirectHostServer(
                        preferredPort = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
                        deviceId = localDeviceId,
                        deviceName = deviceName,
                        pinHash = pinHash,
                        onDeviceIdentity = { identity ->
                            val currentTicket = _state.value.activeTicket ?: return@startWifiDirectHostServer
                            val updated = currentTicket.copy(
                                p2pName = identity.deviceName.ifBlank { currentTicket.p2pName },
                                p2pAddress = identity.deviceAddress.ifBlank { currentTicket.p2pAddress },
                                p2pSsid = identity.groupSsid.ifBlank { currentTicket.p2pSsid },
                                p2pPass = identity.groupPassphrase.ifBlank { currentTicket.p2pPass }
                            )
                            // Lock-free in-place metadata updates (NEVER tears down HCE!)
                            LumaNfcController.updateHostTicketUri(updated.toUriString())
                            transport.updateLanHostBeaconTicket(updated)
                            transport.bleEngine.updateHostTicketMetadata(updated)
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

        // 3. Dual-Stack Bluetooth listener (BLE L2CAP CoC primary + Classic RFCOMM fallback)
        if (SyncTransportChannel.BLUETOOTH in chain) {
            if (hw.bluetoothEnabled && hw.bluetoothPermitted) {
                val btRes = transport.startBluetoothHostServer(
                    onClientConnected = ::handleIncomingClient,
                    onError = { err ->
                        if (_state.value.phase == DualPhoneSyncPhase.HOSTING && activeChannels.size <= 1) {
                            _state.update { it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err) }
                        }
                    }
                )
                if (btRes.started) {
                    btName = hw.bluetoothName.ifBlank { deviceName }
                    btAddr = hw.bluetoothAddress
                    bleL2capPsm = btRes.l2capPsm
                    activeChannels += SyncTransportChannel.BLUETOOTH
                }
            } else if (pref == SyncTransportChannel.BLUETOOTH) {
                startupErrors += if (!hw.bluetoothEnabled) "系统蓝牙未开启" else "尚未授予蓝牙权限"
            }
        }

        if (activeChannels.isEmpty()) {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.ERROR,
                    isRadarActive = false,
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
            bleL2capPsm = bleL2capPsm,
            preferredTransport = effectivePref,
            allowFallback = allowFallback
        )

        LumaNfcController.updateHostTicketUri(ticket.toUriString())
        transport.updateLanHostBeaconTicket(ticket)
        // 4. Always start Exclusive Luma BLE Advertising + GATT Metadata Server (includes BLE L2CAP PSM!)
        if (hw.bluetoothEnabled && hw.bluetoothAdvertisePermitted) {
            transport.bleEngine.startHostAdvertisingAndGatt(ticket)
        }
        scheduleIdleRadioAutoStop("主机广播已超过 5 分钟自动停止省电")

        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.HOSTING,
                isRadarActive = false,
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                bluetoothAdvertiseReady = hw.bluetoothEnabled && hw.bluetoothAdvertisePermitted,
                wifiDirectReady = hw.wifiDirectPermitted,
                activeHostingChannels = activeChannels,
                activeTicket = ticket,
                activeFailoverNote = null,
                transferProgress = null,
                nfcProximityHint = null,
                proximityDetectedPeer = null,
                pendingStranger = null,
                errorMessage = null,
                diffReport = null,
                commitSummary = null,
                statusMessage = hostingGuidanceFor(it.triggerMethod, activeChannels)
            )
        }
    }

    // ---------------- Client Multi-Channel Connection with Auto-Failover ----------------

    fun connectWithTicket(
        ticket: SyncPairingTicket,
        sourceLabel: String = "配对连接",
        bypassStrangerGate: Boolean = false
    ) {
        pinLookupJob?.cancel()
        clearPendingApprovals()
        stopActiveTransports()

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
                    nfcProximityHint = null,
                    proximityDetectedPeer = null,
                    pendingStranger = PendingStrangerApproval(
                        deviceId = ticket.deviceId,
                        deviceName = ticket.deviceName,
                        channel = ticket.preferredTransport,
                        sourceLabel = sourceLabel,
                        isIncomingHostRequest = false
                    ),
                    errorMessage = null,
                    statusMessage = "识别到未保存的陌生光羽设备「${ticket.deviceName}」，请确认信任后再建立加密连接"
                )
            }
            return
        }

        val hw = transport.inspectHardwareAvailability()
        val localPref = _state.value.preferredTransport
        val allowFallback = _state.value.autoFallbackEnabled && ticket.allowFallback

        // Skip LAN if this phone has no Wi-Fi/Hotspot IP at all (avoid 5s cellular NAT timeout!)
        fun isChannelViableLocally(ch: SyncTransportChannel): Boolean = when (ch) {
            SyncTransportChannel.LAN_WIFI -> ticket.supportsChannel(ch) && (hw.localLanIp.isNotBlank() || !allowFallback)
            SyncTransportChannel.WIFI_DIRECT -> ticket.supportsChannel(ch) && hw.wifiDirectPermitted
            SyncTransportChannel.BLUETOOTH -> ticket.supportsChannel(ch) && hw.bluetoothEnabled && hw.bluetoothPermitted
        }

        val desiredOrder = buildList {
            localPref.buildFailoverChain(allowFallback).forEach { ch ->
                if (isChannelViableLocally(ch) && ch !in this) add(ch)
            }
            if (allowFallback) {
                ticket.preferredTransport.buildFailoverChain(true).forEach { ch ->
                    if (isChannelViableLocally(ch) && ch !in this) add(ch)
                }
                // Last-resort: include any channel supported by ticket if none passed local heuristic
                if (isEmpty()) {
                    ticket.preferredTransport.buildFailoverChain(true).forEach { ch ->
                        if (ticket.supportsChannel(ch) && ch !in this) add(ch)
                    }
                }
            }
        }

        if (desiredOrder.isEmpty()) {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.ERROR,
                    errorMessage = "对方提供的配对票据中没有与本机「${localPref.label}」匹配的可用通道，请开启「自动兜底切换」或检查 Wi-Fi/蓝牙状态。"
                )
            }
            return
        }

        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.CONNECTING,
                isRadarActive = false,
                handshakeEventId = System.currentTimeMillis(),
                handshakeTriggerLabel = sourceLabel,
                activeFailoverNote = null,
                nfcProximityHint = null,
                proximityDetectedPeer = null,
                pendingStranger = null,
                transferProgress = SyncTransferProgress(
                    direction = SyncTransferDirection.CONNECTING,
                    channel = desiredOrder.first(),
                    peerName = ticket.deviceName
                ),
                errorMessage = null,
                diffReport = null,
                commitSummary = null,
                statusMessage = "$sourceLabel · 正在通过「${desiredOrder.first().label}」连接「${ticket.deviceName}」…"
            )
        }

        activeExchangeJob?.cancel()
        activeExchangeJob = scope.launch {
            val failureReasons = mutableListOf<String>()
            var connected: SyncStreamConnection? = null

            for ((idx, channel) in desiredOrder.withIndex()) {
                if (idx > 0) {
                    val prev = desiredOrder[idx - 1]
                    val failoverText = "${prev.shortLabel}未连通 → 自动切换至「${channel.label}」兜底直连…"
                    _state.update {
                        it.copy(
                            activeFailoverNote = failoverText,
                            transferProgress = SyncTransferProgress(
                                direction = SyncTransferDirection.CONNECTING,
                                channel = channel,
                                peerName = ticket.deviceName
                            ),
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
                                p2pSsid = ticket.p2pSsid,
                                p2pPass = ticket.p2pPass,
                                onStatus = { msg -> _state.update { it.copy(statusMessage = msg) } }
                            )
                        }
                        SyncTransportChannel.BLUETOOTH -> {
                            transport.connectBluetoothByTicket(
                                btAddress = ticket.btAddress,
                                btName = ticket.btName,
                                fallbackDeviceName = ticket.deviceName,
                                bleAddress = ticket.bleAddress,
                                bleL2capPsm = ticket.bleL2capPsm,
                                deviceId = ticket.deviceId,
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
                        transferProgress = null,
                        errorMessage = "所有通道均未能连通：${failureReasons.joinToString("；")}。请确认对方正处于「等待同步」状态。"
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
                    transferProgress = null,
                    errorMessage = null,
                    statusMessage = "已拒绝陌生设备「${pending.deviceName}」的同步连接"
                )
            }
            ensureUnifiedNearbyRadarRunning()
        }
    }

    private fun clearPendingApprovals() {
        pendingHostApprovalDeferred?.complete(false)
        pendingHostApprovalDeferred = null
        pendingClientApprovalTicket = null
    }

    // ---------------- Unified AES-256-GCM + HMAC-SHA256 Bidirectional Exchange ----------------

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
                    isRadarActive = false,
                    activeConnectedChannel = connection.channel,
                    transferProgress = SyncTransferProgress(
                        direction = SyncTransferDirection.HANDSHAKING,
                        channel = connection.channel,
                        peerName = connection.peerLabel,
                        isEndToEndEncrypted = true
                    ),
                    pendingStranger = null,
                    errorMessage = null,
                    statusMessage = "已通过「${connection.channel.label}」连上 ${connection.peerLabel}，正在协商 AES-256-GCM 会话密钥…"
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
                var activePeerName = connection.peerLabel

                var dirStartMs = System.currentTimeMillis()
                var lastDir: SyncTransferDirection? = null

                fun publishProgress(dir: SyncTransferDirection, bytes: Long, total: Long) {
                    val now = System.currentTimeMillis()
                    if (dir != lastDir) {
                        lastDir = dir
                        dirStartMs = now
                    }
                    val elapsedMs = (now - dirStartMs).coerceAtLeast(1L)
                    val speed = if (bytes > 0L) (bytes * 1000L) / elapsedMs else 0L
                    _state.update { st ->
                        st.copy(
                            transferProgress = SyncTransferProgress(
                                direction = dir,
                                bytesTransferred = bytes,
                                totalBytes = total,
                                speedBytesPerSec = speed,
                                channel = connection.channel,
                                peerName = activePeerName,
                                isEndToEndEncrypted = true
                            ),
                            statusMessage = when (dir) {
                                SyncTransferDirection.SENDING -> "AES-256-GCM 端到端加密 · 正在向「$activePeerName」高速发送本机账单…"
                                SyncTransferDirection.RECEIVING -> "AES-256-GCM 端到端加密 · 正在接收「$activePeerName」发来的账单…"
                                SyncTransferDirection.DIFFING -> "双端密文传输完成，正在智能比对并去重账单…"
                                else -> st.statusMessage
                            }
                        )
                    }
                }

                var stagedMediaCount = 0
                var stagedMediaBytes = 0L
                val (peerHello, remoteSnapshot, localSnapshot, computedDiff) = connection.use { conn ->
                    val channel = SyncFramedChannel(conn.inputStream, conn.outputStream, pin)

                    val (hello, decodedRemote, localSnap) = if (isHost) {
                        val hello = withContext(Dispatchers.IO) { channel.readClientHello() }
                        activePeerName = hello.deviceName.ifBlank { conn.peerLabel }
                        val trusted = isDeviceTrusted(deviceId = hello.deviceId)

                        // Protocol v3 Direct ECDH: complete P-256 key agreement immediately so BOTH phones display
                        // the identical 4-digit SAS verification code before any data is exchanged!
                        val sasCode = if (hello.isDirectEcdh) {
                            withContext(Dispatchers.IO) {
                                channel.hostCompleteEcdhKeyAgreement(localDeviceId, localDeviceName)
                            }
                        } else ""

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
                                        sourceLabel = if (hello.isDirectEcdh) "附近光羽手机一键直连请求" else "收到外部设备同步请求",
                                        isIncomingHostRequest = true,
                                        verificationCode = sasCode
                                    ),
                                    statusMessage = if (sasCode.isNotBlank()) {
                                        "设备「${hello.deviceName}」请求直连（安全核对码 $sasCode），点击允许即开始加密同步"
                                    } else {
                                        "陌生设备「${hello.deviceName}」请求同步账本，确认信任后才会传输数据"
                                    }
                                )
                            }
                            val approved = approval.await()
                            pendingHostApprovalDeferred = null
                            if (!approved) {
                                withContext(Dispatchers.IO) {
                                    channel.sendRejected("对端用户拒绝了本次同步请求")
                                }
                                throw UserRejectedStrangerException("已拒绝设备「${hello.deviceName}」的同步请求")
                            }
                        }

                        _state.update {
                            it.copy(
                                phase = DualPhoneSyncPhase.EXCHANGING,
                                pendingStranger = null,
                                transferProgress = SyncTransferProgress(
                                    direction = SyncTransferDirection.RECEIVING,
                                    channel = conn.channel,
                                    peerName = activePeerName,
                                    isEndToEndEncrypted = true
                                ),
                                statusMessage = "校验通过 · 正在接收「$activePeerName」发来的加密账单…"
                            )
                        }
                        val localSnap = financeRepo.buildSyncSnapshot(localDeviceName, scopeOpts)
                        val localBytes = withContext(Dispatchers.Default) {
                            SyncPayloadCodec.encodeSnapshotGzip(localSnap)
                        }
                        val tStart = System.currentTimeMillis()
                        val remoteBytes = withContext(Dispatchers.IO) {
                            if (hello.isDirectEcdh) {
                                channel.hostSendEcdhApproved()
                            } else {
                                channel.sendHelloReply(localDeviceId, localDeviceName)
                            }
                            if (localSnap.includeApiProfiles && !channel.isSessionEncrypted) {
                                channel.sendRejected("对端版本不支持 AES-256-GCM 端到端加密，已中止 API 密钥传输")
                                throw SecurityException("对端版本过低不支持 AES-256-GCM 加密，已拒绝明文发送 API 密钥")
                            }
                            channel.hostExchangeSnapshotAfterHello(localBytes) { dir, transferred, total ->
                                publishProgress(dir, transferred, total)
                            }
                        }
                        val decodedRemote = SyncPayloadCodec.decodeSnapshotGzip(remoteBytes)
                        if (decodedRemote.includeApiProfiles && !channel.isSessionEncrypted) {
                            throw SecurityException("检测到未加密的 API 配置快照，出于安全原因已拒绝接收")
                        }
                        val elapsed = System.currentTimeMillis() - tStart
                        if (elapsed < 600L) delay(600L - elapsed)
                        Triple(hello, decodedRemote, localSnap)
                    } else {
                        val hello = withContext(Dispatchers.IO) {
                            if (pin.isBlank()) {
                                channel.clientDirectEcdhHandshakeAndAwaitApproval(
                                    localDeviceId = localDeviceId,
                                    localDeviceName = localDeviceName,
                                    onVerificationCodeReady = { code, hostInfo ->
                                        activePeerName = hostInfo.deviceName.ifBlank { activePeerName }
                                        _state.update { st ->
                                            st.copy(
                                                statusMessage = "已加密握手 · 安全核对码 $code（等待「$activePeerName」点按允许，已信任设备自动秒过）"
                                            )
                                        }
                                    }
                                )
                            } else {
                                channel.clientSendHelloAndAwaitReply(localDeviceId, localDeviceName)
                            }
                        }
                        activePeerName = hello.deviceName.ifBlank { conn.peerLabel }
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
                                transferProgress = SyncTransferProgress(
                                    direction = SyncTransferDirection.SENDING,
                                    channel = conn.channel,
                                    peerName = activePeerName,
                                    isEndToEndEncrypted = true
                                ),
                                statusMessage = "校验通过 · 正在向「$activePeerName」发送加密快照…"
                            )
                        }
                        val localSnap = financeRepo.buildSyncSnapshot(localDeviceName, scopeOpts)
                        if (localSnap.includeApiProfiles && !channel.isSessionEncrypted) {
                            withContext(Dispatchers.IO) {
                                channel.sendRejected("主机版本不支持 AES-256-GCM 端到端加密，已中止 API 密钥传输")
                            }
                            throw SecurityException("对端主机不支持 AES-256-GCM 端到端加密，已拒绝明文发送 API 密钥")
                        }
                        val localBytes = withContext(Dispatchers.Default) {
                            SyncPayloadCodec.encodeSnapshotGzip(localSnap)
                        }
                        val tStart = System.currentTimeMillis()
                        val remoteBytes = withContext(Dispatchers.IO) {
                            channel.clientExchangeSnapshotAfterHello(localBytes) { dir, transferred, total ->
                                publishProgress(dir, transferred, total)
                            }
                        }
                        val decodedRemote = SyncPayloadCodec.decodeSnapshotGzip(remoteBytes)
                        if (decodedRemote.includeApiProfiles && !channel.isSessionEncrypted) {
                            throw SecurityException("检测到未加密的 API 配置快照，出于安全原因已拒绝接收")
                        }
                        val elapsed = System.currentTimeMillis() - tStart
                        if (elapsed < 600L) delay(600L - elapsed)
                        Triple(hello, decodedRemote, localSnap)
                    }

                    // Zero-leak local dedup while socket is open so Protocol v3 only streams missing media files!
                    val localSnapForDiff = if (decodedRemote.includeApiProfiles && !localSnap.includeApiProfiles) {
                        localSnap.copy(apiProfiles = secureStore.exportCustomApiProfilesForEncryptedSync())
                    } else {
                        localSnap
                    }
                    val initialDiff = withContext(Dispatchers.Default) {
                        SyncDiffEngine.computeDiff(
                            local = localSnapForDiff,
                            remote = decodedRemote,
                            transportLabel = conn.transportLabel,
                            scope = scopeOpts
                        )
                    }

                    // Protocol v3 Encrypted Bidirectional Media Exchange (Photos / Live Photos / Videos / Voice Memos)
                    val bothSupportMediaV3 = localSnap.protocolVersion >= 3 &&
                        decodedRemote.protocolVersion >= 3 &&
                        (localSnap.includeMediaAttachments || decodedRemote.includeMediaAttachments)

                    if (bothSupportMediaV3) {
                        clearMediaStagingDir()
                        val stagingDir = mediaVaultManager.syncStagingDir()
                        val localAttachmentsByName = if (localSnap.includeMediaAttachments) {
                            financeRepo.getAllAttachmentsByVaultFileName()
                        } else emptyMap()
                        val wantsIncomingMedia = _state.value.importIncomingMediaAttachments
                        val wantedFileNames = if (wantsIncomingMedia) {
                            initialDiff.incomingMediaFiles.map { it.vaultFileName }
                        } else emptyList()
                        val expectedIncomingBytes = if (wantsIncomingMedia) {
                            initialDiff.incomingMediaTotalBytes
                        } else 0L

                        suspend fun resolveFilesForPeer(requested: List<String>): Map<String, java.io.File> {
                            if (requested.isEmpty() || !localSnap.includeMediaAttachments) return emptyMap()
                            val map = LinkedHashMap<String, java.io.File>(requested.size)
                            for (fn in requested) {
                                val att = localAttachmentsByName[fn] ?: continue
                                val f = mediaVaultManager.resolveReadableFile(att)
                                if (f != null && f.exists() && f.length() > 0L) {
                                    map[fn] = f
                                }
                            }
                            return map
                        }

                        if (isHost) {
                            val clientRequested = withContext(Dispatchers.IO) { channel.readMediaFileRequest() }
                            if (clientRequested.isNotEmpty()) {
                                _state.update {
                                    it.copy(statusMessage = "正在加密发送随笔影音附件（${clientRequested.size} 份）…")
                                }
                            }
                            val hostFilesToSend = resolveFilesForPeer(clientRequested)
                            withContext(Dispatchers.IO) {
                                channel.sendMediaFiles(clientRequested, { hostFilesToSend[it] }) { sent, total, _ ->
                                    publishProgress(SyncTransferDirection.SENDING, sent, total)
                                }
                            }
                            if (wantedFileNames.isNotEmpty()) {
                                _state.update {
                                    it.copy(statusMessage = "正在加密接收对端随笔影音附件（${wantedFileNames.size} 份）…")
                                }
                            }
                            val (recFiles, recBytes) = withContext(Dispatchers.IO) {
                                channel.sendMediaFileRequest(wantedFileNames)
                                channel.receiveMediaFiles(stagingDir, expectedIncomingBytes) { rec, total, _ ->
                                    publishProgress(SyncTransferDirection.RECEIVING, rec, total)
                                }
                            }
                            stagedMediaCount = recFiles
                            stagedMediaBytes = recBytes
                        } else {
                            if (wantedFileNames.isNotEmpty()) {
                                _state.update {
                                    it.copy(statusMessage = "正在加密接收对端随笔影音附件（${wantedFileNames.size} 份）…")
                                }
                            }
                            val (recFiles, recBytes) = withContext(Dispatchers.IO) {
                                channel.sendMediaFileRequest(wantedFileNames)
                                channel.receiveMediaFiles(stagingDir, expectedIncomingBytes) { rec, total, _ ->
                                    publishProgress(SyncTransferDirection.RECEIVING, rec, total)
                                }
                            }
                            stagedMediaCount = recFiles
                            stagedMediaBytes = recBytes
                            val hostRequested = withContext(Dispatchers.IO) { channel.readMediaFileRequest() }
                            if (hostRequested.isNotEmpty()) {
                                _state.update {
                                    it.copy(statusMessage = "正在加密发送随笔影音附件（${hostRequested.size} 份）…")
                                }
                            }
                            val clientFilesToSend = resolveFilesForPeer(hostRequested)
                            withContext(Dispatchers.IO) {
                                channel.sendMediaFiles(hostRequested, { clientFilesToSend[it] }) { sent, total, _ ->
                                    publishProgress(SyncTransferDirection.SENDING, sent, total)
                                }
                            }
                        }
                    }

                    val enrichedDiff = initialDiff.copy(
                        stagedMediaCount = stagedMediaCount,
                        stagedMediaBytes = stagedMediaBytes
                    )
                    ExchangeResult(hello, decodedRemote, localSnap, enrichedDiff)
                }

                publishProgress(SyncTransferDirection.DIFFING, 100L, 100L)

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

                val diff = computedDiff

                stopActiveTransports()
                hostConnectionClaimed.set(false)
                _state.update { prev ->
                    val shouldAutoAlign = diff.hasBalanceBaselineMismatch && (
                        prev.balancePolicy == AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES ||
                            (diff.newTransactions.isEmpty() && prev.balancePolicy == AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA) ||
                            diff.accountDiffs.any {
                                it.hasBaselineMismatch &&
                                    kotlin.math.abs(it.localBalance ?: 0.0) < 0.01 &&
                                    kotlin.math.abs(it.peerBalance) >= 0.01
                            }
                        )
                    val resolvedPolicy = if (shouldAutoAlign) {
                        AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES
                    } else {
                        prev.balancePolicy
                    }
                    prev.copy(
                        phase = DualPhoneSyncPhase.DIFF_PREVIEW,
                        diffReport = diff,
                        balancePolicy = resolvedPolicy,
                        importIncomingApiProfiles = diff.hasApiChanges,
                        importIncomingApiRouting = false,
                        transferProgress = SyncTransferProgress(
                            direction = SyncTransferDirection.COMPLETED,
                            bytesTransferred = 100L,
                            totalBytes = 100L,
                            channel = connection.channel,
                            peerName = resolvedPeerName,
                            isEndToEndEncrypted = true
                        ),
                        pendingStranger = null,
                        activeFailoverNote = null,
                        errorMessage = null,
                        statusMessage = when {
                            diff.hasBalanceBaselineMismatch ->
                                "检测到双机同名账户存在 ${diff.mismatchedAccountBalanceCount} 项初始余额差额，已默认推荐「对齐对端余额」保持双机完全一致"
                            diff.memoryUpdates.isNotEmpty() || diff.stagedMediaCount > 0 ->
                                "已完成端到端密文传输与最新随笔冲突仲裁，请核对下方差异与影音附件后确认合并"
                            else ->
                                "端到端密文传输与去重比对完成，请核对下方差异预览后确认合并"
                        }
                    )
                }
            } catch (rejected: UserRejectedStrangerException) {
                hostConnectionClaimed.set(false)
                if (isHost && _state.value.activeTicket != null) {
                    _state.update {
                        it.copy(
                            phase = DualPhoneSyncPhase.HOSTING,
                            pendingStranger = null,
                            transferProgress = null,
                            errorMessage = null,
                            statusMessage = rejected.message ?: "已拒绝陌生设备，继续等待可信设备接入"
                        )
                    }
                } else {
                    stopActiveTransports()
                    _state.update {
                        it.copy(
                            phase = DualPhoneSyncPhase.IDLE,
                            pendingStranger = null,
                            transferProgress = null,
                            activeTicket = null,
                            activeHostingChannels = emptyList(),
                            errorMessage = null,
                            statusMessage = rejected.message ?: "已拒绝陌生设备同步请求"
                        )
                    }
                    ensureUnifiedNearbyRadarRunning()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Bidirectional exchange failed", e)
                hostConnectionClaimed.set(false)
                stopActiveTransports()
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
                        pendingStranger = null,
                        transferProgress = null,
                        errorMessage = e.localizedMessage ?: "数据交换中断，请重试"
                    )
                }
            }
        }
    }

    fun confirmAndApplyMerge() {
        val snap = _state.value
        val diff = snap.diffReport ?: return
        if (snap.phase != DualPhoneSyncPhase.DIFF_PREVIEW) return
        if (!commitInProgress.compareAndSet(false, true)) return
        val policy = snap.balancePolicy
        val importApi = snap.importIncomingApiProfiles
        val importApiRouting = snap.importIncomingApiRouting
        val importMedia = snap.importIncomingMediaAttachments
        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.COMMITTING,
                statusMessage = when {
                    diff.hasApiChanges && !diff.hasLedgerChanges ->
                        "正在使用本机 Keystore 重新加密写入 AI API 配置…"
                    importMedia && diff.stagedMediaCount > 0 ->
                        "正在导入 ${diff.stagedMediaCount} 份随笔影音并原子合并账单…"
                    else ->
                        "正在原子写入去重账单、账户余额与配置…"
                }
            )
        }
        scope.launch {
            try {
                val summary = financeRepo.applySyncMerge(
                    diff = diff,
                    balancePolicy = policy,
                    importApiProfiles = importApi,
                    importApiRoutingAndPool = importApi && importApiRouting,
                    importMediaAttachments = importMedia,
                    mediaVaultManager = mediaVaultManager,
                    stagedMediaDir = mediaVaultManager.syncStagingDir()
                )
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.COMPLETED,
                        commitSummary = summary,
                        diffReport = null,
                        statusMessage = "双机增量同步已完成"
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
            } finally {
                clearMediaStagingDir()
                commitInProgress.set(false)
            }
        }
    }

    fun resetToIdle() {
        pinLookupJob?.cancel()
        clearPendingApprovals()
        clearMediaStagingDir()
        hostConnectionClaimed.set(false)
        commitInProgress.set(false)
        activeExchangeJob?.cancel()
        stopActiveTransports()
        val hw = transport.inspectHardwareAvailability()
        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.IDLE,
                isRadarActive = false,
                activeHostingChannels = emptyList(),
                activeTicket = null,
                activeFailoverNote = null,
                activeConnectedChannel = null,
                transferProgress = null,
                nfcProximityHint = null,
                proximityDetectedPeer = null,
                pendingStranger = null,
                discoveredPeers = emptyList(),
                diffReport = null,
                commitSummary = null,
                errorMessage = null,
                localLanIp = hw.localLanIp,
                bluetoothReady = hw.bluetoothEnabled && hw.bluetoothPermitted,
                bluetoothAdvertiseReady = hw.bluetoothEnabled && hw.bluetoothAdvertisePermitted,
                wifiDirectReady = hw.wifiDirectPermitted,
                statusMessage = idleGuidanceFor(it.triggerMethod, it.preferredTransport)
            )
        }
        ensureUnifiedNearbyRadarRunning()
    }

    fun stopActiveTransports() {
        idleRadioTimeoutJob?.cancel()
        LumaNfcController.updateHostTicketUri("")
        transport.stopAll()
        _state.update { it.copy(isRadarActive = false) }
    }

    fun shutdown() {
        idleRadioTimeoutJob?.cancel()
        pinLookupJob?.cancel()
        clearPendingApprovals()
        activeExchangeJob?.cancel()
        stopActiveTransports()
    }

    private fun idleGuidanceFor(trigger: SyncTriggerMethod, channel: SyncTransportChannel): String = when (trigger) {
        SyncTriggerMethod.NFC_TAP ->
            "一台点「发起同步（作为主机）」，另一台停在此页轻贴背部即可双引擎感应握手（NFC + 蓝牙磁吸）"
        SyncTriggerMethod.QR_CODE ->
            "展示本机同步二维码供对方扫一扫，或直接打开相机扫描对方二维码秒连"
        SyncTriggerMethod.CODE_OR_IP ->
            "点击下方附近光羽手机即可免口令一键直连，也可直接输入 6 位口令秒连"
    }

    private fun hostingGuidanceFor(
        trigger: SyncTriggerMethod,
        activeChannels: List<SyncTransportChannel>
    ): String {
        val channelSummary = activeChannels.joinToString(" → ") { it.shortLabel }
        return when (trigger) {
            SyncTriggerMethod.NFC_TAP ->
                "主机广播已开启（底层：$channelSummary）· 另一台打开此页轻贴背部约 0.5 秒，或点附近设备一键直连"
            SyncTriggerMethod.QR_CODE ->
                "全通道同步二维码已就绪（底层：$channelSummary）· 另一台直接扫一扫即可加密直传"
            SyncTriggerMethod.CODE_OR_IP ->
                "主机已就绪（底层：$channelSummary）· 另一台点击附近列表即可免口令直连，或输 6 位码"
        }
    }

    private data class ExchangeResult(
        val peerHello: SyncFramedChannel.PeerHelloInfo,
        val remoteSnapshot: SyncSnapshotPayload,
        val localSnapshot: SyncSnapshotPayload,
        val computedDiff: SyncDiffReport
    )

    private class UserRejectedStrangerException(message: String) : Exception(message)

    companion object {
        private const val TAG = "DualPhoneSyncCoord"
        private const val IDLE_RADIO_TIMEOUT_MS = 5 * 60 * 1000L
    }
}
