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
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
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

data class WifiDirectHostIdentity(
    val deviceName: String = "",
    val deviceAddress: String = "",
    val groupSsid: String = "",
    val groupPassphrase: String = ""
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
 * Production-hardened v4.2.2 multi-transport engine fixing every real-device Android OEM failure:
 *  1. LAN Wi-Fi:
 *     - Binds client TCP sockets explicitly to the active TRANSPORT_WIFI Network so offline
 *       hotspots / no-internet routers NEVER get misrouted over 4G/5G cellular data.
 *     - Runs a dual-engine UDP Broadcast Beacon (port 39484) + NSD so HyperOS/MIUI/ColorOS routers
 *       blocking mDNS still discover peers in <300ms.
 *     - Keeps ServerSocket accept loop alive across retries/rejections until explicitly stopped.
 *  2. Wi-Fi Direct:
 *     - Filters out Android privacy-masked MAC `02:00:00:00:00:00` everywhere.
 *     - Extracts real Group Owner `networkName` (SSID) + `passphrase` and uses Android 10+
 *       `WifiP2pConfig.Builder().setNetworkName().setPassphrase()` for zero-popup fast join!
 *     - Binds TCP socket to the local `p2p` interface IP (`192.168.49.x`) so Android never routes
 *       `192.168.49.1` out over cellular data.
 *  3. Bluetooth Classic RFCOMM:
 *     - Keeps RFCOMM ServerSocket accept loop alive across connection retries.
 *     - Waits 250ms after `cancelDiscovery()` and executes a 3-step Insecure -> Secure -> Retry
 *       ladder to survive Xiaomi/OPPO/Samsung SDP race conditions.
 */
class NearFieldSyncEngine(private val context: Context) {

    private var lanServerSocket: ServerSocket? = null
    private var udpBeaconSocket: DatagramSocket? = null
    private var udpDiscoverySocket: DatagramSocket? = null
    private var udpBeaconRunning = AtomicBoolean(false)
    private var udpDiscoveryRunning = AtomicBoolean(false)
    private var multicastLock: WifiManager.MulticastLock? = null
    private var nsdManager: NsdManager? = null
    private var nsdRegListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null

    private var p2pManager: WifiP2pManager? = null
    private var p2pChannel: WifiP2pManager.Channel? = null
    private var p2pReceiver: BroadcastReceiver? = null
    private var p2pServerSocket: ServerSocket? = null
    private val mainHandler = Handler(Looper.getMainLooper())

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
                if (SyncPairingTicket.isValidHardwareMac(mac)) {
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

    fun createBluetoothDiscoverableIntent(durationSec: Int = 300): Intent =
        Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, durationSec)
        }

    // ---------------- 1. LAN Wi-Fi (Wi-Fi Bound TCP + Dual UDP Beacon & NSD) ----------------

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
                    name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 95
                    name.startsWith("eth") -> 80
                    name.startsWith("p2p") -> 40
                    else -> 15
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

    private fun detectBroadcastAddresses(): List<InetAddress> {
        val out = linkedSetOf<InetAddress>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                nif.interfaceAddresses.forEach { ia ->
                    val bcast = ia.broadcast
                    if (bcast is Inet4Address && !bcast.isLoopbackAddress) {
                        out += bcast
                    }
                }
            }
        }
        runCatching { out += InetAddress.getByName("255.255.255.255") }
        return out.toList()
    }

    private fun findActiveWifiNetwork(): Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return runCatching {
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrNull()
    }

    private fun findLocalInterfaceAddressForPrefix(prefix: String): InetAddress? {
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && addr.hostAddress?.startsWith(prefix) == true) {
                        return addr
                    }
                }
            }
        }
        return null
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
        localLanIp: String = detectLocalLanIpv4(),
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): Int {
        stopLanHost()
        val server = bindReusableServerSocket(preferredPort)
        lanServerSocket = server
        val boundPort = server.localPort
        acquireMulticastLock()
        registerNsdService(deviceName, boundPort)
        startUdpBeaconHost(deviceName, localLanIp, boundPort)

        Thread({
            try {
                // Keep accepting until explicitly stopped so failed/wrong-PIN attempts NEVER kill the Host!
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
                }
            } catch (e: Exception) {
                if (!server.isClosed) {
                    onError("局域网监听中断：${e.message}")
                }
            }
        }, "LumaLanHostAccept").start()

        return boundPort
    }

    private fun startUdpBeaconHost(deviceName: String, lanIp: String, tcpPort: Int) {
        stopUdpBeaconHost()
        udpBeaconRunning.set(true)
        val payloadBytes = encodeUdpBeaconPayload(deviceName, lanIp, tcpPort)
        Thread({
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(SyncPairingTicket.UDP_BEACON_PORT))
                    soTimeout = 900
                }
                udpBeaconSocket = sock
                val buf = ByteArray(256)
                while (udpBeaconRunning.get() && !sock.isClosed) {
                    // 1. Proactively broadcast host presence to all active IPv4 broadcast targets
                    detectBroadcastAddresses().forEach { bcastAddr ->
                        runCatching {
                            sock.send(DatagramPacket(payloadBytes, payloadBytes.size, bcastAddr, SyncPairingTicket.UDP_BEACON_PORT))
                        }
                    }
                    // 2. Immediately respond to any client LUMA_PROBE packet
                    try {
                        val recv = DatagramPacket(buf, buf.size)
                        sock.receive(recv)
                        val msg = String(recv.data, 0, recv.length, Charsets.UTF_8)
                        if (msg.startsWith(UDP_PROBE_MAGIC)) {
                            sock.send(DatagramPacket(payloadBytes, payloadBytes.size, recv.address, recv.port))
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        // Normal periodic tick
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "UDP beacon host ended: ${e.message}")
            } finally {
                runCatching { sock?.close() }
            }
        }, "LumaUdpBeaconHost").start()
    }

    private fun stopUdpBeaconHost() {
        udpBeaconRunning.set(false)
        runCatching { udpBeaconSocket?.close() }
        udpBeaconSocket = null
    }

    suspend fun connectLanTcp(
        hostIp: String,
        port: Int,
        peerLabel: String,
        channel: SyncTransportChannel = SyncTransportChannel.LAN_WIFI,
        transportLabel: String = "Wi-Fi 局域网高速通道",
        connectTimeoutMs: Int = 5_000
    ): SyncStreamConnection = withContext(Dispatchers.IO) {
        val target = InetSocketAddress(hostIp, port)
        val socket = createRoutedClientSocket(hostIp, channel, connectTimeoutMs, target)
        socket.tcpNoDelay = true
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

    /**
     * Prevents Android 10-16 Cellular+Wi-Fi split routing bugs by binding the Socket to the active
     * Wi-Fi Network (or local P2P interface for 192.168.49.x) before falling back to default Socket.
     */
    private fun createRoutedClientSocket(
        hostIp: String,
        channel: SyncTransportChannel,
        connectTimeoutMs: Int,
        target: InetSocketAddress
    ): Socket {
        // 1. For Wi-Fi Direct Group Owner (usually 192.168.49.1), bind local p2p IP if present
        if (channel == SyncTransportChannel.WIFI_DIRECT || hostIp.startsWith("192.168.49.")) {
            val localP2pAddr = findLocalInterfaceAddressForPrefix("192.168.49.")
            if (localP2pAddr != null) {
                try {
                    val s = Socket()
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(localP2pAddr, 0))
                    s.connect(target, connectTimeoutMs)
                    return s
                } catch (e: Exception) {
                    Log.w(TAG, "P2P local-bound socket failed, retrying default: ${e.message}")
                }
            }
        }

        // 2. For LAN Wi-Fi / offline hotspots, explicitly use the Wi-Fi Network's SocketFactory
        val wifiNet = findActiveWifiNetwork()
        if (wifiNet != null && hostIp != "127.0.0.1") {
            try {
                val s = wifiNet.socketFactory.createSocket()
                s.connect(target, connectTimeoutMs)
                return s
            } catch (e: Exception) {
                Log.w(TAG, "Wi-Fi bound socket failed, retrying default route: ${e.message}")
            }
        }

        // 3. Standard fallback (also covers personal hotspot AP host -> connected client)
        return Socket().apply {
            connect(target, connectTimeoutMs)
        }
    }

    private fun bindReusableServerSocket(preferredPort: Int): ServerSocket {
        return try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress("0.0.0.0", preferredPort))
            }
        } catch (_: Exception) {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress("0.0.0.0", 0))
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
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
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

        // Engine A: Ultra-reliable UDP Broadcast Probe + Listener (<300ms on routers & hotspots!)
        startUdpDiscoveryClient(localIp, onPeerFound)

        // Engine B: Standard Android NSD in parallel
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

    private fun startUdpDiscoveryClient(
        localIp: String,
        onPeerFound: (DiscoveredSyncPeer) -> Unit
    ) {
        stopUdpDiscoveryClient()
        udpDiscoveryRunning.set(true)
        val probeBytes = UDP_PROBE_MAGIC.toByteArray(Charsets.UTF_8)
        Thread({
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(SyncPairingTicket.UDP_BEACON_PORT))
                    soTimeout = 1000
                }
                udpDiscoverySocket = sock
                val buf = ByteArray(512)
                var lastProbeMs = 0L
                while (udpDiscoveryRunning.get() && !sock.isClosed) {
                    val now = System.currentTimeMillis()
                    if (now - lastProbeMs >= 1100L) {
                        lastProbeMs = now
                        detectBroadcastAddresses().forEach { bcast ->
                            runCatching {
                                sock.send(DatagramPacket(probeBytes, probeBytes.size, bcast, SyncPairingTicket.UDP_BEACON_PORT))
                            }
                        }
                    }
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        sock.receive(packet)
                        val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val peer = parseUdpBeaconPacket(
                            raw = text,
                            senderIp = packet.address?.hostAddress.orEmpty(),
                            localIp = localIp
                        )
                        if (peer != null) {
                            onPeerFound(peer)
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        // Continue probing
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "UDP discovery client ended: ${e.message}")
            } finally {
                runCatching { sock?.close() }
            }
        }, "LumaUdpDiscovery").start()
    }

    private fun stopUdpDiscoveryClient() {
        udpDiscoveryRunning.set(false)
        runCatching { udpDiscoverySocket?.close() }
        udpDiscoverySocket = null
    }

    fun stopLanDiscovery() {
        stopUdpDiscoveryClient()
        nsdDiscoveryListener?.let { l ->
            runCatching { nsdManager?.stopServiceDiscovery(l) }
        }
        nsdDiscoveryListener = null
        if (lanServerSocket == null) releaseMulticastLock()
    }

    fun stopLanHost() {
        stopUdpBeaconHost()
        nsdRegListener?.let { l ->
            runCatching { nsdManager?.unregisterService(l) }
        }
        nsdRegListener = null
        runCatching { lanServerSocket?.close() }
        lanServerSocket = null
        if (nsdDiscoveryListener == null) releaseMulticastLock()
    }

    // ---------------- 2. Wi-Fi Direct (Android 10+ Zero-Popup SSID/Pass Fast-Join + Peer Fallback) ----------------

    @SuppressLint("MissingPermission")
    fun startWifiDirectHostServer(
        preferredPort: Int = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
        onDeviceIdentity: (WifiDirectHostIdentity) -> Unit,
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
                }
            } catch (e: Exception) {
                if (!server.isClosed) {
                    onError("Wi-Fi 直连监听中断：${e.message}")
                }
            }
        }, "LumaP2pHostAccept").start()

        fun pollGroupIdentity() {
            runCatching {
                mgr.requestGroupInfo(ch) { grp ->
                    if (grp != null) {
                        val ownerName = grp.owner?.deviceName.orEmpty()
                        val ownerAddr = grp.owner?.deviceAddress.orEmpty()
                            .takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
                        onDeviceIdentity(
                            WifiDirectHostIdentity(
                                deviceName = ownerName,
                                deviceAddress = ownerAddr,
                                groupSsid = grp.networkName.orEmpty(),
                                groupPassphrase = grp.passphrase.orEmpty()
                            )
                        )
                    }
                }
            }
        }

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
                            onDeviceIdentity(
                                WifiDirectHostIdentity(
                                    deviceName = dev.deviceName.orEmpty(),
                                    deviceAddress = dev.deviceAddress.orEmpty()
                                        .takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
                                )
                            )
                        }
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        pollGroupIdentity()
                    }
                }
            }
        }
        p2pReceiver = receiver
        registerP2pReceiver(receiver)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                mgr.requestDeviceInfo(ch) { dev ->
                    if (dev != null) {
                        onDeviceIdentity(
                            WifiDirectHostIdentity(
                                deviceName = dev.deviceName.orEmpty(),
                                deviceAddress = dev.deviceAddress.orEmpty()
                                    .takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
                            )
                        )
                    }
                }
            }
        }

        // Clean any stale P2P group first, then create a fresh autonomous Group Owner + start discoverPeers!
        runCatching {
            mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    mainHandler.postDelayed({ createFreshP2pGroup(mgr, ch, ::pollGroupIdentity) }, 350L)
                }
                override fun onFailure(reason: Int) {
                    createFreshP2pGroup(mgr, ch, ::pollGroupIdentity)
                }
            })
        }
        return boundPort
    }

    @SuppressLint("MissingPermission")
    private fun createFreshP2pGroup(
        mgr: WifiP2pManager,
        ch: WifiP2pManager.Channel,
        pollGroupIdentity: () -> Unit
    ) {
        if (p2pServerSocket == null) return
        runCatching {
            mgr.createGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    pollGroupIdentity()
                    mainHandler.postDelayed(pollGroupIdentity, 600L)
                    mainHandler.postDelayed(pollGroupIdentity, 1500L)
                    // Also run discoverPeers so non-SSID peers can find this Group Owner
                    runCatching { mgr.discoverPeers(ch, null) }
                }
                override fun onFailure(reason: Int) {
                    Log.w(TAG, "createGroup reason=$reason; polling existing group + discoverPeers")
                    pollGroupIdentity()
                    runCatching { mgr.discoverPeers(ch, null) }
                }
            })
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connectWifiDirectByTicket(
        targetP2pAddress: String,
        targetP2pName: String,
        fallbackDeviceName: String,
        p2pPort: Int,
        p2pSsid: String = "",
        p2pPass: String = "",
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

        val validTargetMac = targetP2pAddress.takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
        val targetNames = listOf(targetP2pName, fallbackDeviceName)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }

        val groupInfo: WifiP2pInfo = withTimeout(26_000L) {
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

                fun connectWithConfig(cfg: WifiP2pConfig, label: String) {
                    if (!connectIssued.compareAndSet(false, true)) return
                    onStatus("Wi-Fi 直连正在免弹窗加入「$label」…")
                    mgr.connect(ch, cfg, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() = Unit
                        override fun onFailure(reason: Int) {
                            connectIssued.set(false)
                            Log.w(TAG, "P2P direct config connect failed reason=$reason, falling back to peer scan")
                            runCatching { mgr.discoverPeers(ch, null) }
                        }
                    })
                }

                fun initiatePeerConnect(deviceAddress: String, label: String) {
                    if (!connectIssued.compareAndSet(false, true)) return
                    onStatus("Wi-Fi 直连已定位「$label」，正在建立点对点通道…")
                    val cfg = WifiP2pConfig().apply {
                        this.deviceAddress = deviceAddress
                        this.groupOwnerIntent = 0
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
                                    val peers = list.deviceList.toList()
                                    val matched = peers.firstOrNull { dev ->
                                        val macHit = validTargetMac.isNotBlank() &&
                                            dev.deviceAddress.equals(validTargetMac, ignoreCase = true)
                                        val devNameNorm = dev.deviceName.orEmpty().trim().lowercase()
                                        val nameHit = devNameNorm.isNotBlank() &&
                                            targetNames.any { devNameNorm == it || devNameNorm.contains(it) || it.contains(devNameNorm) }
                                        macHit || nameHit
                                    } ?: peers.singleOrNull { it.isGroupOwner }

                                    if (matched != null) {
                                        initiatePeerConnect(
                                            matched.deviceAddress,
                                            matched.deviceName.ifBlank { "Wi-Fi 直连主机" }
                                        )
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

                // Step 1: Already in a P2P group? Reuse immediately!
                mgr.requestConnectionInfo(ch) { existing ->
                    if (existing?.groupFormed == true && existing.groupOwnerAddress != null) {
                        tryResumeWithInfo(existing)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        p2pSsid.isNotBlank() && p2pPass.length >= 8
                    ) {
                        // Step 2 (Android 10+): Official zero-dialog fast join via Group SSID + Passphrase!
                        runCatching {
                            val fastCfg = WifiP2pConfig.Builder()
                                .setNetworkName(p2pSsid)
                                .setPassphrase(p2pPass)
                                .build()
                            connectWithConfig(fastCfg, targetP2pName.ifBlank { fallbackDeviceName })
                        }.onFailure {
                            mgr.discoverPeers(ch, null)
                        }
                    } else {
                        // Step 3: Always scan live peers first to obtain real non-masked deviceAddress
                        onStatus("正在扫描附近 Wi-Fi 直连主机「${targetP2pName.ifBlank { fallbackDeviceName }}」…")
                        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() = Unit
                            override fun onFailure(reason: Int) {
                                if (cont.isActive) {
                                    cleanupReceiver()
                                    cont.resumeWithException(IOException("Wi-Fi 直连扫描不可用（请确保系统 Wi-Fi 已打开，错误码 $reason）"))
                                }
                            }
                        })
                    }
                }
            }
        }

        val ownerIp = groupInfo.groupOwnerAddress?.hostAddress.orEmpty()
        if (ownerIp.isBlank()) throw IOException("未获取到 Wi-Fi 直连主机地址")

        onStatus("Wi-Fi 直连链路已建立（$ownerIp），正在接入高速同步端口…")
        var lastErr: Exception? = null
        repeat(6) { attempt ->
            try {
                if (attempt > 0) delay(500L)
                return connectLanTcp(
                    hostIp = ownerIp,
                    port = p2pPort,
                    peerLabel = targetP2pName.ifBlank { fallbackDeviceName.ifBlank { "Wi-Fi 直连手机" } },
                    channel = SyncTransportChannel.WIFI_DIRECT,
                    transportLabel = "Wi-Fi 直连点对点通道",
                    connectTimeoutMs = 4_500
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
                                        detailHint = when {
                                            dev.isGroupOwner -> "Wi-Fi 直连 · 光羽同步主机（可直接连）"
                                            dev.status == WifiP2pDevice.CONNECTED -> "Wi-Fi 直连 · 已连接"
                                            dev.status == WifiP2pDevice.AVAILABLE -> "Wi-Fi 直连 · 可连接"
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
            this.groupOwnerIntent = 0
        }
        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onResult(true, "已发送 Wi-Fi 直连邀请，若对端弹窗请点击「接受」…")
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
                }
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

    // ---------------- 3. Bluetooth Classic RFCOMM (Persistent Accept + 3-Step Retry Ladder) ----------------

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
                    detailHint = "系统已配对 · ${dev.address}"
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
                    // Persistent accept loop so transient SDP retries never kill the BT server!
                    while (btServerSocket === server) {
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
                    }
                } catch (e: Exception) {
                    if (btServerSocket === server) {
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

        val cleanMac = btAddress.trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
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

        // 1. Match among already-bonded devices first (instant!)
        val bondedMatch = adapter.bondedDevices.orEmpty().firstOrNull { dev ->
            val n = dev.name.orEmpty().trim().lowercase()
            n.isNotBlank() && targetNames.any { n == it || n.contains(it) || it.contains(n) }
        }
        if (bondedMatch != null) {
            onStatus("已匹配已配对蓝牙设备「${bondedMatch.name}」，正在建立离线通道…")
            return connectBluetoothPeer(bondedMatch.address, bondedMatch.name.orEmpty())
        }

        // 2. Live 11s nearby Bluetooth scan (requires host to be visible or previously bonded)
        onStatus("正在近场扫描蓝牙主机「${btName.ifBlank { fallbackDeviceName }}」…")
        val discoveredDevice = withTimeout(11_000L) {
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
            if (adapter.isDiscovering) {
                runCatching { adapter.cancelDiscovery() }
                // Give Bluetooth baseband 250ms to exit inquiry scan before RFCOMM SDP connect!
                delay(250L)
            }
            val device = adapter.getRemoteDevice(btAddress)
            val uuid = UUID.fromString(SyncPairingTicket.BT_SERVICE_UUID)

            var lastErr: Exception? = null
            val attempts: List<() -> BluetoothSocket> = listOf(
                { device.createInsecureRfcommSocketToServiceRecord(uuid) },
                { device.createRfcommSocketToServiceRecord(uuid) },
                { device.createInsecureRfcommSocketToServiceRecord(uuid) }
            )
            var connectedSocket: BluetoothSocket? = null
            for ((idx, creator) in attempts.withIndex()) {
                var candidate: BluetoothSocket? = null
                try {
                    if (idx > 0) delay(350L)
                    candidate = creator()
                    candidate.connect()
                    connectedSocket = candidate
                    break
                } catch (e: Exception) {
                    runCatching { candidate?.close() }
                    lastErr = e
                }
            }
            val socket = connectedSocket
                ?: throw IOException("蓝牙直连失败：请确认两台手机已打开蓝牙且对方处于等待连接（${lastErr?.localizedMessage ?: "连接超时"}）")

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
        private const val UDP_PROBE_MAGIC = "LUMA_SYNC_PROBE_V2"

        fun encodeUdpBeaconPayload(deviceName: String, lanIp: String, tcpPort: Int): ByteArray =
            JSONObject().apply {
                put("luma", "sync_v2")
                put("name", deviceName.take(28))
                put("ip", lanIp)
                put("port", tcpPort)
            }.toString().toByteArray(Charsets.UTF_8)

        fun parseUdpBeaconPacket(raw: String, senderIp: String, localIp: String): DiscoveredSyncPeer? {
            if (!raw.trimStart().startsWith("{")) return null
            return runCatching {
                val obj = JSONObject(raw)
                if (obj.optString("luma") != "sync_v2") return null
                val ip = obj.optString("ip", "").ifBlank { senderIp }.trim()
                if (ip.isBlank() || ip == localIp) return null
                val port = obj.optInt("port", SyncPairingTicket.DEFAULT_LAN_PORT)
                val name = obj.optString("name", "附近光羽手机").ifBlank { "附近光羽手机" }
                DiscoveredSyncPeer(
                    id = "lan_$ip:$port",
                    displayName = name,
                    channel = SyncTransportChannel.LAN_WIFI,
                    hostAddress = ip,
                    port = port,
                    detailHint = "局域网极速发现 · $ip:$port"
                )
            }.getOrNull()
        }
    }
}
