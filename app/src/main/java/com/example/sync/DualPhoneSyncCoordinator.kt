package com.example.sync

import android.content.Context
import android.net.wifi.p2p.WifiP2pInfo
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.data.FinanceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DualPhoneSyncPhase {
    IDLE,
    HOSTING,
    DISCOVERING,
    CONNECTING,
    EXCHANGING,
    DIFF_PREVIEW,
    COMMITTING,
    COMPLETED,
    ERROR
}

@Immutable
data class DualPhoneSyncUiState(
    val mode: SyncTransportMode = SyncTransportMode.NFC_LAN,
    val phase: DualPhoneSyncPhase = DualPhoneSyncPhase.IDLE,
    val scopeOptions: SyncScopeOptions = SyncScopeOptions(),
    val balancePolicy: AccountBalanceMergePolicy = AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA,
    val localDeviceName: String = defaultDeviceLabel(),
    val localLanIp: String = "",
    val activeTicket: SyncPairingTicket? = null,
    val discoveredPeers: List<DiscoveredSyncPeer> = emptyList(),
    val statusMessage: String = "选择连接方式，即可与另一台光羽手机双向去重同步",
    val diffReport: SyncDiffReport? = null,
    val commitSummary: SyncCommitSummary? = null,
    val errorMessage: String? = null
) {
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
 * Stateful coordinator for Dual-Phone Near-Field Bidirectional Sync.
 * Owns the unified transport engine, authenticated snapshot exchange, visual diff computation,
 * and atomic merge handoff to [FinanceRepository].
 */
class DualPhoneSyncCoordinator(
    private val context: Context,
    private val financeRepo: FinanceRepository,
    private val scope: CoroutineScope,
    private val onSyncCommitted: (SyncCommitSummary) -> Unit
) {
    private val transport = NearFieldSyncEngine(context)
    private val _state = MutableStateFlow(
        DualPhoneSyncUiState(localLanIp = transport.detectLocalLanIpv4())
    )
    val state: StateFlow<DualPhoneSyncUiState> = _state.asStateFlow()

    private var activeExchangeJob: Job? = null

    fun selectMode(mode: SyncTransportMode) {
        stopActiveTransports()
        val ip = transport.detectLocalLanIpv4()
        _state.update {
            it.copy(
                mode = mode,
                phase = DualPhoneSyncPhase.IDLE,
                localLanIp = ip,
                activeTicket = null,
                discoveredPeers = emptyList(),
                errorMessage = null,
                statusMessage = when (mode) {
                    SyncTransportMode.NFC_LAN ->
                        "点击「开启等待碰一碰」后，另一台手机轻触背部或扫二维码即可秒连"
                    SyncTransportMode.LAN_WIFI ->
                        "两台手机连接同一 Wi-Fi 或热点后，可自动发现附近光羽设备"
                    SyncTransportMode.WIFI_DIRECT ->
                        "无需路由器，户外直接通过 Wi-Fi 点对点直连传输"
                    SyncTransportMode.BLUETOOTH ->
                        "完全无网络时，通过蓝牙点对点离线互传全部账单与账户"
                }
            )
        }
    }

    fun updateScopeOptions(options: SyncScopeOptions) {
        _state.update { it.copy(scopeOptions = options) }
    }

    fun updateBalancePolicy(policy: AccountBalanceMergePolicy) {
        _state.update { it.copy(balancePolicy = policy) }
    }

    fun refreshLocalNetwork() {
        val ip = transport.detectLocalLanIpv4()
        _state.update { it.copy(localLanIp = ip) }
    }

    /**
     * Starts Hosting mode (LAN TCP + NSD + NFC HCE ticket + QR/6-digit PIN).
     * When the peer connects, automatically runs bidirectional exchange and moves to DIFF_PREVIEW.
     */
    fun startLanOrNfcHosting() {
        stopActiveTransports()
        val ip = transport.detectLocalLanIpv4()
        val pin = SyncPairingTicket.generateSixDigitPin()
        val deviceName = _state.value.localDeviceName
        val port = try {
            transport.startLanHostServer(
                preferredPort = SyncPairingTicket.DEFAULT_LAN_PORT,
                deviceName = deviceName,
                onClientConnected = { conn ->
                    runBidirectionalExchange(conn, pin = pin, isHost = true)
                },
                onError = { err ->
                    if (_state.value.phase == DualPhoneSyncPhase.HOSTING) {
                        _state.update {
                            it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err)
                        }
                    }
                }
            )
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.ERROR,
                    errorMessage = "启动局域网接收服务失败：${e.localizedMessage}"
                )
            }
            return
        }

        val ticket = SyncPairingTicket(
            deviceName = deviceName,
            hostIp = ip,
            port = port,
            pin = pin,
            modeHint = if (ip.isNotBlank()) "LAN" else "BT"
        )
        LumaNfcHceService.activeTicketUri = ticket.toUriString()

        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.HOSTING,
                localLanIp = ip,
                activeTicket = ticket,
                errorMessage = null,
                diffReport = null,
                commitSummary = null,
                statusMessage = if (ip.isNotBlank()) {
                    "本机已就绪 · 轻触 NFC、扫码或在另一台手机局域网列表选择「$deviceName」"
                } else {
                    "当前未检测到局域网 Wi-Fi IP，建议开启手机热点或切换至 Wi-Fi 直连 / 蓝牙模式"
                }
            )
        }
    }

    fun startLanDiscovery() {
        stopActiveTransports()
        val ip = transport.detectLocalLanIpv4()
        _state.update {
            it.copy(
                mode = SyncTransportMode.LAN_WIFI,
                phase = DualPhoneSyncPhase.DISCOVERING,
                localLanIp = ip,
                discoveredPeers = emptyList(),
                errorMessage = null,
                statusMessage = "正在搜索同一局域网内等待连接的光羽手机…"
            )
        }
        transport.startLanDiscovery(
            localIp = ip,
            onPeerFound = { peer ->
                _state.update { st ->
                    val updated = (st.discoveredPeers.filterNot { it.id == peer.id } + peer)
                    st.copy(
                        discoveredPeers = updated,
                        statusMessage = "已发现 ${updated.size} 台附近光羽手机，点击即可连接"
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

    /**
     * Connects to a peer using a Pairing Ticket obtained from NFC tap, QR scan, DeepLink, or paste.
     */
    fun connectWithTicket(ticket: SyncPairingTicket, sourceLabel: String = "配对连接") {
        stopActiveTransports()
        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.CONNECTING,
                errorMessage = null,
                diffReport = null,
                commitSummary = null,
                statusMessage = "$sourceLabel：正在安全连接「${ticket.deviceName}」…"
            )
        }
        activeExchangeJob?.cancel()
        activeExchangeJob = scope.launch {
            try {
                val conn = when {
                    ticket.hostIp.isNotBlank() -> transport.connectLanTcp(
                        hostIp = ticket.hostIp,
                        port = ticket.port,
                        peerLabel = ticket.deviceName,
                        transportLabel = "$sourceLabel · Wi-Fi 局域网"
                    )
                    ticket.btAddress.isNotBlank() -> transport.connectBluetoothPeer(
                        btAddress = ticket.btAddress,
                        peerLabel = ticket.deviceName
                    )
                    else -> throw IllegalArgumentException("配对信息中缺少可用的连接地址")
                }
                runBidirectionalExchange(conn, pin = ticket.pin, isHost = false)
            } catch (e: Exception) {
                Log.w(TAG, "connectWithTicket failed", e)
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
                        errorMessage = "连接失败：${e.localizedMessage ?: "请确认两台手机处于同一 Wi-Fi/热点且对端已开启等待连接"}"
                    )
                }
            }
        }
    }

    fun connectLanPeerWithPin(peer: DiscoveredSyncPeer, pin: String) {
        val cleanPin = pin.filter { it.isDigit() }
        if (cleanPin.length != 6) {
            _state.update { it.copy(errorMessage = "请输入对端手机显示的 6 位安全配对码") }
            return
        }
        connectWithTicket(
            SyncPairingTicket(
                deviceName = peer.displayName,
                hostIp = peer.hostAddress,
                port = peer.port,
                pin = cleanPin,
                modeHint = "LAN"
            ),
            sourceLabel = "局域网直连"
        )
    }

    // ---------------- Wi-Fi Direct ----------------

    fun startWifiDirectDiscovery() {
        stopActiveTransports()
        _state.update {
            it.copy(
                mode = SyncTransportMode.WIFI_DIRECT,
                phase = DualPhoneSyncPhase.DISCOVERING,
                discoveredPeers = emptyList(),
                errorMessage = null,
                statusMessage = "正在搜索附近 Wi-Fi 直连设备…"
            )
        }
        transport.startWifiDirectDiscovery(
            onPeersUpdated = { peers ->
                _state.update { st ->
                    st.copy(
                        discoveredPeers = peers,
                        statusMessage = if (peers.isEmpty()) {
                            "暂未发现 Wi-Fi 直连设备，请确保两台手机都打开了本页 Wi-Fi 直连"
                        } else {
                            "发现 ${peers.size} 台附近设备，点击发起无路由点对点直连"
                        }
                    )
                }
            },
            onGroupConnected = { info -> handleWifiDirectGroupFormed(info) },
            onStatusMessage = { msg -> _state.update { it.copy(statusMessage = msg) } }
        )
    }

    fun connectWifiDirectPeer(peer: DiscoveredSyncPeer) {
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

    private fun handleWifiDirectGroupFormed(info: WifiP2pInfo) {
        if (_state.value.phase == DualPhoneSyncPhase.EXCHANGING ||
            _state.value.phase == DualPhoneSyncPhase.DIFF_PREVIEW
        ) return

        val groupOwnerIp = info.groupOwnerAddress?.hostAddress.orEmpty()
        if (info.isGroupOwner) {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.CONNECTING,
                    statusMessage = "Wi-Fi 直连通道已建立（主机），等待对端握手…"
                )
            }
            transport.startWifiDirectGroupOwnerServer(
                onClientConnected = { conn ->
                    runBidirectionalExchange(conn, pin = P2P_SHARED_SESSION_KEY, isHost = true)
                },
                onError = { err ->
                    _state.update { it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err) }
                }
            )
        } else if (groupOwnerIp.isNotBlank()) {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.CONNECTING,
                    statusMessage = "Wi-Fi 直连通道已建立，正在接入主机 $groupOwnerIp…"
                )
            }
            activeExchangeJob?.cancel()
            activeExchangeJob = scope.launch {
                try {
                    // Brief settle delay so Group Owner ServerSocket binds first
                    kotlinx.coroutines.delay(550L)
                    val conn = transport.connectLanTcp(
                        hostIp = groupOwnerIp,
                        port = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
                        peerLabel = "Wi-Fi 直连主机",
                        transportLabel = "Wi-Fi 直连点对点通道"
                    )
                    runBidirectionalExchange(conn, pin = P2P_SHARED_SESSION_KEY, isHost = false)
                } catch (e: Exception) {
                    _state.update {
                        it.copy(
                            phase = DualPhoneSyncPhase.ERROR,
                            errorMessage = "Wi-Fi 直连数据通道连接失败：${e.localizedMessage}"
                        )
                    }
                }
            }
        }
    }

    // ---------------- Bluetooth RFCOMM ----------------

    fun startBluetoothHosting() {
        stopActiveTransports()
        val ok = transport.startBluetoothHostServer(
            onClientConnected = { conn ->
                runBidirectionalExchange(conn, pin = P2P_SHARED_SESSION_KEY, isHost = true)
            },
            onError = { err ->
                if (_state.value.phase == DualPhoneSyncPhase.HOSTING) {
                    _state.update { it.copy(phase = DualPhoneSyncPhase.ERROR, errorMessage = err) }
                }
            }
        )
        if (ok) {
            _state.update {
                it.copy(
                    mode = SyncTransportMode.BLUETOOTH,
                    phase = DualPhoneSyncPhase.HOSTING,
                    errorMessage = null,
                    statusMessage = "蓝牙离线服务已开启 · 在另一台手机选择本机名称即可免流量互传"
                )
            }
        }
    }

    fun startBluetoothScan() {
        stopActiveTransports()
        val bonded = transport.listBondedBluetoothPeers()
        _state.update {
            it.copy(
                mode = SyncTransportMode.BLUETOOTH,
                phase = DualPhoneSyncPhase.DISCOVERING,
                discoveredPeers = bonded,
                errorMessage = null,
                statusMessage = if (bonded.isNotEmpty()) {
                    "已列出 ${bonded.size} 台已配对设备，正在继续扫描附近蓝牙手机…"
                } else {
                    "正在扫描附近蓝牙手机（建议两台手机先在系统蓝牙中配对更稳定）…"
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

    fun connectBluetoothPeer(peer: DiscoveredSyncPeer) {
        stopActiveTransports()
        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.CONNECTING,
                errorMessage = null,
                statusMessage = "正在通过蓝牙连接「${peer.displayName}」…"
            )
        }
        activeExchangeJob?.cancel()
        activeExchangeJob = scope.launch {
            try {
                val conn = transport.connectBluetoothPeer(peer.btAddress, peer.displayName)
                runBidirectionalExchange(conn, pin = P2P_SHARED_SESSION_KEY, isHost = false)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
                        errorMessage = "蓝牙连接失败：请确认对端已点击「开启蓝牙等待连接」（${e.localizedMessage}）"
                    )
                }
            }
        }
    }

    // ---------------- Unified Bidirectional Snapshot Exchange & Diff ----------------

    private fun runBidirectionalExchange(
        connection: SyncStreamConnection,
        pin: String,
        isHost: Boolean
    ) {
        activeExchangeJob?.cancel()
        activeExchangeJob = scope.launch {
            _state.update {
                it.copy(
                    phase = DualPhoneSyncPhase.EXCHANGING,
                    errorMessage = null,
                    statusMessage = "已连接 ${connection.peerLabel}，正在双向加密交换快照并计算去重差异…"
                )
            }
            try {
                val scopeOpts = _state.value.scopeOptions
                val localDeviceName = _state.value.localDeviceName
                val localSnapshot = financeRepo.buildSyncSnapshot(localDeviceName, scopeOpts)
                val localBytes = withContext(Dispatchers.Default) {
                    SyncPayloadCodec.encodeSnapshotGzip(localSnapshot)
                }

                val remoteSnapshot = withContext(Dispatchers.IO) {
                    connection.use { conn ->
                        val channel = SyncFramedChannel(conn.inputStream, conn.outputStream, pin)
                        if (isHost) {
                            // Host reads peer snapshot first, then sends its own snapshot
                            val incoming = channel.readFrame()
                            if (incoming.type != SyncFramedChannel.FRAME_SNAPSHOT) {
                                throw IllegalStateException("对端协议帧类型异常")
                            }
                            channel.writeFrame(SyncFramedChannel.FRAME_SNAPSHOT, localBytes)
                            // Wait for peer ACK to ensure clean flush before closing
                            runCatching { channel.readFrame() }
                            SyncPayloadCodec.decodeSnapshotGzip(incoming.payload)
                        } else {
                            // Client sends snapshot first, then reads host snapshot and sends ACK
                            channel.writeFrame(SyncFramedChannel.FRAME_SNAPSHOT, localBytes)
                            val incoming = channel.readFrame()
                            if (incoming.type != SyncFramedChannel.FRAME_SNAPSHOT) {
                                throw IllegalStateException("主机协议帧类型异常")
                            }
                            runCatching { channel.writeFrame(SyncFramedChannel.FRAME_ACK_OK, byteArrayOf(1)) }
                            SyncPayloadCodec.decodeSnapshotGzip(incoming.payload)
                        }
                    }
                }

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
                        errorMessage = null,
                        statusMessage = "快照校验通过，请核对下方去重差异预览后确认合并"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Bidirectional exchange failed", e)
                stopActiveTransports()
                _state.update {
                    it.copy(
                        phase = DualPhoneSyncPhase.ERROR,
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
        activeExchangeJob?.cancel()
        stopActiveTransports()
        _state.update {
            it.copy(
                phase = DualPhoneSyncPhase.IDLE,
                activeTicket = null,
                discoveredPeers = emptyList(),
                diffReport = null,
                commitSummary = null,
                errorMessage = null,
                localLanIp = transport.detectLocalLanIpv4(),
                statusMessage = "已就绪 · 选择连接方式开始双机双向去重同步"
            )
        }
    }

    fun stopActiveTransports() {
        LumaNfcHceService.activeTicketUri = ""
        transport.stopAll()
    }

    fun shutdown() {
        activeExchangeJob?.cancel()
        stopActiveTransports()
    }

    companion object {
        private const val TAG = "DualPhoneSyncCoord"
        private const val P2P_SHARED_SESSION_KEY = "LUMA_P2P_AUTH"
    }
}
