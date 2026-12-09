package com.example.sync

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Immutable
data class DiscoveredSyncPeer(
    val id: String,
    val displayName: String,
    val channel: SyncTransportChannel,
    val hostAddress: String = "",
    val port: Int = SyncPairingTicket.DEFAULT_LAN_PORT,
    val btAddress: String = "",
    val p2pDeviceAddress: String = "",
    val detailHint: String = ""
)

class SyncStreamConnection(
    val inputStream: InputStream,
    val outputStream: OutputStream,
    val peerLabel: String,
    val channel: SyncTransportChannel,
    val transportLabel: String,
    private val closeable: Closeable
) : Closeable {
    override fun close() {
        runCatching { closeable.close() }
    }
}

data class LocalHardwareAvailability(
    val localLanIp: String,
    val wifiDirectPermitted: Boolean,
    val bluetoothEnabled: Boolean,
    val bluetoothPermitted: Boolean,
    val bluetoothName: String,
    val bluetoothAddress: String
)

/**
 * Production-hardened multi-transport engine supporting concurrent multi-channel hosting
 * and deterministic automatic failover across:
 *  1. LAN Wi-Fi (NSD `_lumasync._tcp.` + MulticastLock + SO_REUSEADDR TCP Socket)
 *  2. Wi-Fi Direct (`WifiP2pManager` routerless Group Owner / Peer connect + TCP Socket)
 *  3. Bluetooth Classic RFCOMM (Insecure RFCOMM zero-pairing-friction + Secure fallback,
 *     with device-name discovery when Android masks MAC as 02:00:00:00:00:00)
 */
class NearFieldSyncEngine(private val context: Context) {

    private var lanServerSocket: ServerSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var nsdManager: NsdManager? = null
    private var nsdRegListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null

    private var p2pManager: WifiP2pManager? = null
    private var p2pChannel: WifiP2pManager.Channel? = null
    private var p2pReceiver: BroadcastReceiver? = null
    private var p2pServerSocket: ServerSocket? = null

    private var btServerSocket: BluetoothServerSocket? = null
    private var btDiscoveryReceiver: BroadcastReceiver? = null

    fun inspectHardwareAvailability(): LocalHardwareAvailability {
        val ip = detectLocalLanIpv4()
        val p2pPerm = hasWifiDirectPermission()
        val btPerm = hasBluetoothPermission()
        val adapter = bluetoothAdapter()
        val btEnabled = adapter?.isEnabled == true
        var btName = ""
        var btAddr = ""
        if (btEnabled && btPerm) {
            runCatching {
                @SuppressLint("MissingPermission")
                val name = adapter?.name.orEmpty().trim()
                btName = name
            }
            runCatching {
                @SuppressLint("MissingPermission")
                val mac = adapter?.address.orEmpty().trim()
                if (mac.isNotBlank() && mac != SyncPairingTicket.INVALID_BT_MAC) {
                    btAddr = mac
                }
            }
        }
        return LocalHardwareAvailability(
            localLanIp = ip,
            wifiDirectPermitted = p2pPerm,
            bluetoothEnabled = btEnabled,
            bluetoothPermitted = btPerm,
            bluetoothName = btName,
            bluetoothAddress = btAddr
        )
    }

    fun hasWifiDirectPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    // ---------------- 1. LAN Wi-Fi (NSD + MulticastLock + TCP) ----------------

    fun detectLocalLanIpv4(): String {
        val candidates = mutableListOf<Pair<Int, String>>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                val name = nif.name.lowercase()
                val priority = when {
                    name.startsWith("wlan") -> 100
                    name.startsWith("ap") || name.startsWith("swlan") -> 95
                    name.startsWith("eth") -> 80
                    name.startsWith("p2p") -> 60
                    else -> 20
                }
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.isNotBlank()) candidates += priority to ip
                    }
                }
            }
        }
        return candidates.maxByOrNull { it.first }?.second.orEmpty()
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wm?.createMulticastLock("LumaLedgerNsdLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }

    fun startLanHostServer(
        preferredPort: Int = SyncPairingTicket.DEFAULT_LAN_PORT,
        deviceName: String,
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): Int {
        stopLanHost()
        val server = bindReusableServerSocket(preferredPort)
        lanServerSocket = server
        val boundPort = server.localPort
        acquireMulticastLock()
        registerNsdService(deviceName, boundPort)

        Thread({
            try {
                while (!server.isClosed) {
                    val client = server.accept()
                    client.tcpNoDelay = true
                    client.soTimeout = 60_000
                    val peerIp = client.inetAddress?.hostAddress.orEmpty()
                    onClientConnected(
                        SyncStreamConnection(
                            inputStream = client.getInputStream(),
                            outputStream = client.getOutputStream(),
                            peerLabel = peerIp.ifBlank { "局域网设备" },
                            channel = SyncTransportChannel.LAN_WIFI,
                            transportLabel = "Wi-Fi 局域网高速通道",
                            closeable = client
                        )
                    )
                    break
                }
            } catch (e: Exception) {
                if (!server.isClosed) {
                    onError("局域网监听中断：${e.message}")
                }
            }
        }, "LumaLanHostAccept").start()

        return boundPort
    }

    suspend fun connectLanTcp(
        hostIp: String,
        port: Int,
        peerLabel: String,
        channel: SyncTransportChannel = SyncTransportChannel.LAN_WIFI,
        transportLabel: String = "Wi-Fi 局域网高速通道",
        connectTimeoutMs: Int = 4_500
    ): SyncStreamConnection = withContext(Dispatchers.IO) {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(hostIp, port), connectTimeoutMs)
        socket.soTimeout = 60_000
        SyncStreamConnection(
            inputStream = socket.getInputStream(),
            outputStream = socket.getOutputStream(),
            peerLabel = peerLabel.ifBlank { hostIp },
            channel = channel,
            transportLabel = transportLabel,
            closeable = socket
        )
    }

    private fun bindReusableServerSocket(preferredPort: Int): ServerSocket {
        return try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(preferredPort))
            }
        } catch (_: Exception) {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(0))
            }
        }
    }

    private fun registerNsdService(deviceName: String, port: Int) {
        val mgr = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = mgr
        val info = NsdServiceInfo().apply {
            serviceName = "Luma-${deviceName.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fa5_-]"), "").take(16)}"
            serviceType = NSD_SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Log.d(TAG, "NSD registered: ${serviceInfo.serviceName}:${serviceInfo.port}")
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        nsdRegListener = listener
        runCatching { mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun startLanDiscovery(
        localIp: String,
        onPeerFound: (DiscoveredSyncPeer) -> Unit,
        onPeerLost: (String) -> Unit
    ) {
        stopLanDiscovery()
        acquireMulticastLock()
        val mgr = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = mgr
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_lumasync")) return
                @Suppress("DEPRECATION")
                runCatching {
                    mgr.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val ip = info.host?.hostAddress.orEmpty()
                            if (ip.isBlank() || ip == localIp) return
                            val cleanName = info.serviceName.removePrefix("Luma-").ifBlank { "附近光羽手机" }
                            onPeerFound(
                                DiscoveredSyncPeer(
                                    id = "lan_$ip:${info.port}",
                                    displayName = cleanName,
                                    channel = SyncTransportChannel.LAN_WIFI,
                                    hostAddress = ip,
                                    port = info.port,
                                    detailHint = "局域网 $ip:${info.port}"
                                )
                            )
                        }
                    })
                }
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                onPeerLost(serviceInfo.serviceName)
            }
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        nsdDiscoveryListener = listener
        runCatching { mgr.discoverServices(NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopLanDiscovery() {
        nsdDiscoveryListener?.let { l ->
            runCatching { nsdManager?.stopServiceDiscovery(l) }
        }
        nsdDiscoveryListener = null
        if (lanServerSocket == null) releaseMulticastLock()
    }

    fun stopLanHost() {
        nsdRegListener?.let { l ->
            runCatching { nsdManager?.unregisterService(l) }
        }
        nsdRegListener = null
        runCatching { lanServerSocket?.close() }
        lanServerSocket = null
        if (nsdDiscoveryListener == null) releaseMulticastLock()
    }

    // ---------------- 2. Wi-Fi Direct (Routerless Wi-Fi P2P) ----------------

    /**
     * Starts Wi-Fi Direct Group Owner host mode + opens TCP server on [p2pPort].
     * Emits this device's P2P name & address via [onDeviceIdentity] so they can be embedded
     * directly into the live NFC / QR / Code pairing ticket.
     */
    @SuppressLint("MissingPermission")
    fun startWifiDirectHostServer(
        preferredPort: Int = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
        onDeviceIdentity: (p2pName: String, p2pAddress: String) -> Unit,
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): Int? {
        if (!hasWifiDirectPermission()) return null
        stopWifiDirect()
        val mgr = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return null
        val ch = mgr.initialize(context, Looper.getMainLooper(), null)
        p2pManager = mgr
        p2pChannel = ch

        val server = bindReusableServerSocket(preferredPort)
        p2pServerSocket = server
        val boundPort = server.localPort

        Thread({
            try {
                while (!server.isClosed) {
                    val client = server.accept()
                    client.tcpNoDelay = true
                    client.soTimeout = 60_000
                    onClientConnected(
                        SyncStreamConnection(
                            inputStream = client.getInputStream(),
                            outputStream = client.getOutputStream(),
                            peerLabel = "Wi-Fi 直连手机",
                            channel = SyncTransportChannel.WIFI_DIRECT,
                            transportLabel = "Wi-Fi 直连点对点通道",
                            closeable = client
                        )
                    )
                    break
                }
            } catch (e: Exception) {
                if (!server.isClosed) {
                    onError("Wi-Fi 直连监听中断：${e.message}")
                }
            }
        }, "LumaP2pHostAccept").start()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                        val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE, WifiP2pDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                        }
                        if (dev != null) {
                            onDeviceIdentity(dev.deviceName.orEmpty(), dev.deviceAddress.orEmpty())
                        }
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        mgr.requestGroupInfo(ch) { grp ->
                            grp?.owner?.let { owner ->
                                onDeviceIdentity(owner.deviceName.orEmpty(), owner.deviceAddress.orEmpty())
                            }
                        }
                    }
                }
            }
        }
        p2pReceiver = receiver
        registerP2pReceiver(receiver)

        // Query current identity immediately on API 29+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                mgr.requestDeviceInfo(ch) { dev ->
                    if (dev != null) onDeviceIdentity(dev.deviceName.orEmpty(), dev.deviceAddress.orEmpty())
                }
            }
        }

        // Start discoverable group so peer phone can find & connect without a router
        runCatching {
            mgr.createGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    Log.d(TAG, "Wi-Fi Direct autonomous group ready on port $boundPort")
                }
                override fun onFailure(reason: Int) {
                    // Error 2 (BUSY) often means a group is already active; start discovery as backup
                    Log.w(TAG, "Wi-Fi Direct createGroup reason=$reason, keeping discoverPeers active")
                    runCatching { mgr.discoverPeers(ch, null) }
                }
            })
        }
        return boundPort
    }

    /**
     * Ticket-driven Wi-Fi Direct client connect (used by NFC Tap / QR Scan / Auto-Failover):
     * Discovers the target P2P host by MAC or deviceName, joins the P2P group, and opens TCP!
     */
    @SuppressLint("MissingPermission")
    suspend fun connectWifiDirectByTicket(
        targetP2pAddress: String,
        targetP2pName: String,
        fallbackDeviceName: String,
        p2pPort: Int,
        onStatus: (String) -> Unit
    ): SyncStreamConnection {
        if (!hasWifiDirectPermission()) {
            throw IllegalStateException("未授予附近 Wi-Fi 设备权限，无法启用 Wi-Fi 直连")
        }
        val mgr = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
            ?: throw IllegalStateException("当前设备不支持 Wi-Fi 直连")
        val ch = mgr.initialize(context, Looper.getMainLooper(), null)
        p2pManager = mgr
        p2pChannel = ch

        val targetNames = listOf(targetP2pName, fallbackDeviceName)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }

        val groupInfo: WifiP2pInfo = withTimeout(15_000L) {
            suspendCancellableCoroutine { cont ->
                val connectIssued = AtomicBoolean(false)
                var receiverRef: BroadcastReceiver? = null

                fun cleanupReceiver() {
                    receiverRef?.let { r -> runCatching { context.unregisterReceiver(r) } }
                    receiverRef = null
                    p2pReceiver = null
                }

                fun tryResumeWithInfo(info: WifiP2pInfo?) {
                    if (info != null && info.groupFormed && info.groupOwnerAddress != null && cont.isActive) {
                        cleanupReceiver()
                        cont.resume(info)
                    }
                }

                fun initiateConnect(deviceAddress: String, label: String) {
                    if (!connectIssued.compareAndSet(false, true)) return
                    onStatus("Wi-Fi 直连已定位「$label」，正在建立无路由通道…")
                    val cfg = WifiP2pConfig().apply {
                        this.deviceAddress = deviceAddress
                        this.groupOwnerIntent = 0 // Prefer Host as Group Owner
                    }
                    mgr.connect(ch, cfg, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() = Unit
                        override fun onFailure(reason: Int) {
                            if (cont.isActive) {
                                cleanupReceiver()
                                cont.resumeWithException(IOException("Wi-Fi 直连握手失败（错误码 $reason）"))
                            }
                        }
                    })
                }

                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        when (intent?.action) {
                            WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                                val extraInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo::class.java)
                                } else {
                                    @Suppress("DEPRECATION")
                                    intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
                                }
                                if (extraInfo?.groupFormed == true) {
                                    tryResumeWithInfo(extraInfo)
                                } else {
                                    mgr.requestConnectionInfo(ch) { info -> tryResumeWithInfo(info) }
                                }
                            }
                            WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                                if (connectIssued.get()) return
                                mgr.requestPeers(ch) { list ->
                                    val matched = list.deviceList.firstOrNull { dev ->
                                        val macHit = targetP2pAddress.isNotBlank() &&
                                            dev.deviceAddress.equals(targetP2pAddress, ignoreCase = true)
                                        val devNameNorm = dev.deviceName.orEmpty().trim().lowercase()
                                        val nameHit = devNameNorm.isNotBlank() &&
                                            targetNames.any { devNameNorm == it || devNameNorm.contains(it) || it.contains(devNameNorm) }
                                        macHit || nameHit
                                    }
                                    if (matched != null) {
                                        initiateConnect(matched.deviceAddress, matched.deviceName.ifBlank { "Wi-Fi 直连主机" })
                                    }
                                }
                            }
                        }
                    }
                }
                receiverRef = receiver
                p2pReceiver = receiver
                registerP2pReceiver(receiver)

                cont.invokeOnCancellation {
                    cleanupReceiver()
                    runCatching { mgr.stopPeerDiscovery(ch, null) }
                }

                // Check if already connected to a P2P group first
                mgr.requestConnectionInfo(ch) { existing ->
                    if (existing?.groupFormed == true && existing.groupOwnerAddress != null) {
                        tryResumeWithInfo(existing)
                    } else if (targetP2pAddress.isNotBlank()) {
                        onStatus("正在通过 Wi-Fi 直连呼叫目标主机…")
                        mgr.discoverPeers(ch, null)
                        initiateConnect(targetP2pAddress, targetP2pName.ifBlank { fallbackDeviceName })
                    } else {
                        onStatus("正在扫描 Wi-Fi 直连主机「${targetP2pName.ifBlank { fallbackDeviceName }}」…")
                        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() = Unit
                            override fun onFailure(reason: Int) {
                                if (cont.isActive) {
                                    cleanupReceiver()
                                    cont.resumeWithException(IOException("Wi-Fi 直连扫描不可用（错误码 $reason）"))
                                }
                            }
                        })
                    }
                }
            }
        }

        val ownerIp = groupInfo.groupOwnerAddress?.hostAddress.orEmpty()
        if (ownerIp.isBlank()) throw IOException("未获取到 Wi-Fi 直连主机地址")

        onStatus("Wi-Fi 直连链路已打通（$ownerIp），正在接入同步端口…")
        var lastErr: Exception? = null
        repeat(4) { attempt ->
            try {
                if (attempt > 0) delay(450L)
                return connectLanTcp(
                    hostIp = ownerIp,
                    port = p2pPort,
                    peerLabel = targetP2pName.ifBlank { fallbackDeviceName.ifBlank { "Wi-Fi 直连手机" } },
                    channel = SyncTransportChannel.WIFI_DIRECT,
                    transportLabel = "Wi-Fi 直连点对点通道",
                    connectTimeoutMs = 4_000
                )
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr ?: IOException("Wi-Fi 直连端口接入失败")
    }

    @SuppressLint("MissingPermission")
    fun startWifiDirectDiscovery(
        onPeersUpdated: (List<DiscoveredSyncPeer>) -> Unit,
        onGroupConnected: (WifiP2pInfo) -> Unit,
        onStatusMessage: (String) -> Unit
    ) {
        stopWifiDirect()
        val mgr = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        if (mgr == null) {
            onStatusMessage("当前设备不支持 Wi-Fi 直连")
            return
        }
        val ch = mgr.initialize(context, Looper.getMainLooper(), null)
        p2pManager = mgr
        p2pChannel = ch

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        runCatching {
                            mgr.requestPeers(ch) { peerList ->
                                val mapped = peerList.deviceList.map { dev: WifiP2pDevice ->
                                    DiscoveredSyncPeer(
                                        id = "p2p_${dev.deviceAddress}",
                                        displayName = dev.deviceName.ifBlank { "Wi-Fi 直连设备" },
                                        channel = SyncTransportChannel.WIFI_DIRECT,
                                        p2pDeviceAddress = dev.deviceAddress,
                                        detailHint = when (dev.status) {
                                            WifiP2pDevice.CONNECTED -> "Wi-Fi 直连 · 已连接"
                                            WifiP2pDevice.INVITED -> "Wi-Fi 直连 · 邀请中"
                                            WifiP2pDevice.AVAILABLE -> "Wi-Fi 直连 · 可连接"
                                            else -> "附近 Wi-Fi 直连设备"
                                        }
                                    )
                                }
                                onPeersUpdated(mapped)
                            }
                        }
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        val extraInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
                        }
                        if (extraInfo != null && extraInfo.groupFormed) {
                            onGroupConnected(extraInfo)
                        } else {
                            mgr.requestConnectionInfo(ch) { info ->
                                if (info != null && info.groupFormed) {
                                    onGroupConnected(info)
                                }
                            }
                        }
                    }
                }
            }
        }
        p2pReceiver = receiver
        registerP2pReceiver(receiver)

        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onStatusMessage("正在搜索附近 Wi-Fi 直连设备…")
            }
            override fun onFailure(reason: Int) {
                onStatusMessage("Wi-Fi 直连搜索受限（请确认系统 Wi-Fi 已打开，错误码 $reason）")
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun connectWifiDirectPeer(deviceAddress: String, onResult: (Boolean, String) -> Unit) {
        val mgr = p2pManager
        val ch = p2pChannel
        if (mgr == null || ch == null) {
            onResult(false, "Wi-Fi 直连未就绪")
            return
        }
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
        }
        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onResult(true, "已发送 Wi-Fi 直连邀请，请在另一台手机确认连接…")
            }
            override fun onFailure(reason: Int) {
                onResult(false, "Wi-Fi 直连发起失败（错误码 $reason）")
            }
        })
    }

    fun startWifiDirectGroupOwnerServer(
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ) {
        runCatching { p2pServerSocket?.close() }
        val server = bindReusableServerSocket(SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT)
        p2pServerSocket = server
        Thread({
            try {
                val client = server.accept()
                client.tcpNoDelay = true
                client.soTimeout = 60_000
                onClientConnected(
                    SyncStreamConnection(
                        inputStream = client.getInputStream(),
                        outputStream = client.getOutputStream(),
                        peerLabel = "Wi-Fi 直连手机",
                        channel = SyncTransportChannel.WIFI_DIRECT,
                        transportLabel = "Wi-Fi 直连点对点通道",
                        closeable = client
                    )
                )
            } catch (e: Exception) {
                if (!server.isClosed) onError("Wi-Fi 直连服务端中断：${e.message}")
            }
        }, "LumaP2pHostAccept").start()
    }

    private fun registerP2pReceiver(receiver: BroadcastReceiver) {
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }

    fun stopWifiDirect() {
        runCatching { p2pServerSocket?.close() }
        p2pServerSocket = null
        p2pReceiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        p2pReceiver = null
        val mgr = p2pManager
        val ch = p2pChannel
        if (mgr != null && ch != null) {
            runCatching { mgr.stopPeerDiscovery(ch, null) }
            runCatching { mgr.removeGroup(ch, null) }
        }
        p2pManager = null
        p2pChannel = null
    }

    // ---------------- 3. Bluetooth Classic RFCOMM (Zero-Pairing Insecure + Name Discovery) ----------------

    private fun bluetoothAdapter(): BluetoothAdapter? {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter
    }

    @SuppressLint("MissingPermission")
    fun listBondedBluetoothPeers(): List<DiscoveredSyncPeer> {
        if (!hasBluetoothPermission()) return emptyList()
        val adapter = bluetoothAdapter() ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty().map { dev ->
                DiscoveredSyncPeer(
                    id = "bt_${dev.address}",
                    displayName = dev.name.orEmpty().ifBlank { "已配对蓝牙手机" },
                    channel = SyncTransportChannel.BLUETOOTH,
                    btAddress = dev.address,
                    detailHint = "蓝牙已配对 · ${dev.address}"
                )
            }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothDiscovery(onPeerFound: (DiscoveredSyncPeer) -> Unit) {
        if (!hasBluetoothPermission()) return
        stopBluetoothDiscovery()
        val adapter = bluetoothAdapter() ?: return
        if (!adapter.isEnabled) return

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == BluetoothDevice.ACTION_FOUND) {
                    val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    } ?: return
                    val name = dev.name.orEmpty()
                    if (name.isBlank()) return
                    onPeerFound(
                        DiscoveredSyncPeer(
                            id = "bt_${dev.address}",
                            displayName = name,
                            channel = SyncTransportChannel.BLUETOOTH,
                            btAddress = dev.address,
                            detailHint = "蓝牙发现 · ${dev.address}"
                        )
                    )
                }
            }
        }
        btDiscoveryReceiver = receiver
        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        runCatching {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
            adapter.startDiscovery()
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBluetoothDiscovery() {
        btDiscoveryReceiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        btDiscoveryReceiver = null
        if (hasBluetoothPermission()) {
            runCatching { bluetoothAdapter()?.cancelDiscovery() }
        }
    }

    /**
     * Starts Bluetooth RFCOMM host listener using Insecure RFCOMM first (no system pairing PIN popup;
     * data is still end-to-end authenticated with HMAC-SHA256 using our 6-digit session PIN).
     */
    @SuppressLint("MissingPermission")
    fun startBluetoothHostServer(
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        stopBluetoothHost()
        if (!hasBluetoothPermission()) {
            onError("未授予蓝牙连接权限")
            return false
        }
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            onError("请先开启系统蓝牙")
            return false
        }
        return try {
            val uuid = UUID.fromString(SyncPairingTicket.BT_SERVICE_UUID)
            val server = try {
                adapter.listenUsingInsecureRfcommWithServiceRecord(SyncPairingTicket.BT_SERVICE_NAME, uuid)
            } catch (_: Exception) {
                adapter.listenUsingRfcommWithServiceRecord(SyncPairingTicket.BT_SERVICE_NAME, uuid)
            }
            btServerSocket = server
            Thread({
                try {
                    val socket: BluetoothSocket = server.accept()
                    onClientConnected(
                        SyncStreamConnection(
                            inputStream = socket.inputStream,
                            outputStream = socket.outputStream,
                            peerLabel = socket.remoteDevice?.name.orEmpty().ifBlank { "蓝牙手机" },
                            channel = SyncTransportChannel.BLUETOOTH,
                            transportLabel = "蓝牙离线直传通道",
                            closeable = socket
                        )
                    )
                } catch (e: Exception) {
                    if (btServerSocket != null) {
                        onError("蓝牙等待连接已结束：${e.message}")
                    }
                }
            }, "LumaBtHostAccept").start()
            true
        } catch (e: Exception) {
            onError("启动蓝牙服务失败：${e.message}")
            false
        }
    }

    /**
     * Connects to a Bluetooth peer using ticket details (valid MAC -> bonded name match -> live 9s discovery).
     */
    @SuppressLint("MissingPermission")
    suspend fun connectBluetoothByTicket(
        btAddress: String,
        btName: String,
        fallbackDeviceName: String,
        onStatus: (String) -> Unit
    ): SyncStreamConnection {
        if (!hasBluetoothPermission()) {
            throw IllegalStateException("未授予蓝牙扫描与连接权限")
        }
        val adapter = bluetoothAdapter() ?: throw IllegalStateException("当前设备不支持蓝牙")
        if (!adapter.isEnabled) throw IllegalStateException("请先开启系统蓝牙")

        // 1. Direct MAC connect if real MAC is known
        val cleanMac = btAddress.trim().takeUnless { it == SyncPairingTicket.INVALID_BT_MAC }.orEmpty()
        if (cleanMac.isNotBlank()) {
            onStatus("正在通过蓝牙直连目标设备…")
            return connectBluetoothPeer(cleanMac, btName.ifBlank { fallbackDeviceName })
        }

        val targetNames = listOf(btName, fallbackDeviceName)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
        if (targetNames.isEmpty()) {
            throw IllegalStateException("配对信息缺少蓝牙设备名称")
        }

        // 2. Match among already-bonded devices first (instant!)
        val bondedMatch = adapter.bondedDevices.orEmpty().firstOrNull { dev ->
            val n = dev.name.orEmpty().trim().lowercase()
            n.isNotBlank() && targetNames.any { n == it || n.contains(it) || it.contains(n) }
        }
        if (bondedMatch != null) {
            onStatus("已匹配已配对蓝牙设备「${bondedMatch.name}」，正在建立离线通道…")
            return connectBluetoothPeer(bondedMatch.address, bondedMatch.name.orEmpty())
        }

        // 3. Fast 9-second nearby Bluetooth discovery to resolve MAC from adapter name
        onStatus("正在近场搜索蓝牙主机「${btName.ifBlank { fallbackDeviceName }}」…")
        val discoveredDevice = withTimeout(9_500L) {
            suspendCancellableCoroutine<BluetoothDevice> { cont ->
                var receiverRef: BroadcastReceiver? = null
                fun cleanup() {
                    receiverRef?.let { r -> runCatching { context.unregisterReceiver(r) } }
                    receiverRef = null
                    runCatching { adapter.cancelDiscovery() }
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        if (intent?.action != BluetoothDevice.ACTION_FOUND) return
                        val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        } ?: return
                        val n = dev.name.orEmpty().trim().lowercase()
                        if (n.isNotBlank() && targetNames.any { n == it || n.contains(it) || it.contains(n) }) {
                            if (cont.isActive) {
                                cleanup()
                                cont.resume(dev)
                            }
                        }
                    }
                }
                receiverRef = receiver
                val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    context.registerReceiver(receiver, filter)
                }
                cont.invokeOnCancellation { cleanup() }
                if (adapter.isDiscovering) adapter.cancelDiscovery()
                if (!adapter.startDiscovery() && cont.isActive) {
                    cleanup()
                    cont.resumeWithException(IOException("无法启动附近蓝牙扫描"))
                }
            }
        }
        onStatus("已发现蓝牙主机「${discoveredDevice.name}」，正在建立加密通道…")
        return connectBluetoothPeer(discoveredDevice.address, discoveredDevice.name.orEmpty())
    }

    @SuppressLint("MissingPermission")
    suspend fun connectBluetoothPeer(btAddress: String, peerLabel: String): SyncStreamConnection =
        withContext(Dispatchers.IO) {
            val adapter = bluetoothAdapter() ?: throw IllegalStateException("设备不支持蓝牙")
            if (!adapter.isEnabled) throw IllegalStateException("请先打开系统蓝牙")
            runCatching { adapter.cancelDiscovery() }
            val device = adapter.getRemoteDevice(btAddress)
            val uuid = UUID.fromString(SyncPairingTicket.BT_SERVICE_UUID)

            val socket = try {
                val insecure = device.createInsecureRfcommSocketToServiceRecord(uuid)
                insecure.connect()
                insecure
            } catch (_: Exception) {
                val secure = device.createRfcommSocketToServiceRecord(uuid)
                secure.connect()
                secure
            }
            SyncStreamConnection(
                inputStream = socket.inputStream,
                outputStream = socket.outputStream,
                peerLabel = peerLabel.ifBlank { device.name.orEmpty().ifBlank { btAddress } },
                channel = SyncTransportChannel.BLUETOOTH,
                transportLabel = "蓝牙离线直传通道",
                closeable = socket
            )
        }

    fun stopBluetoothHost() {
        val prev = btServerSocket
        btServerSocket = null
        runCatching { prev?.close() }
    }

    fun stopAll() {
        stopLanDiscovery()
        stopLanHost()
        stopWifiDirect()
        stopBluetoothDiscovery()
        stopBluetoothHost()
        releaseMulticastLock()
    }

    companion object {
        private const val TAG = "NearFieldSyncEngine"
        private const val NSD_SERVICE_TYPE = "_lumasync._tcp."
    }
}
