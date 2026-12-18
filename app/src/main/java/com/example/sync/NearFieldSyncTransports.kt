package com.example.sync

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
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
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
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
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Immutable
data class DiscoveredSyncPeer(
    val id: String,
    val deviceId: String = "",
    val displayName: String,
    val channel: SyncTransportChannel,
    val availableChannels: Set<SyncTransportChannel> = setOf(channel),
    val hostAddress: String = "",
    val port: Int = SyncPairingTicket.DEFAULT_LAN_PORT,
    val btAddress: String = "",
    val btName: String = "",
    val bleAddress: String = "",
    val bleL2capPsm: Int = 0,
    val p2pDeviceAddress: String = "",
    val p2pName: String = "",
    val p2pSsid: String = "",
    val p2pPass: String = "",
    val p2pPort: Int = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
    val pinHash: String = "",
    val rssi: Int = -100,
    val isLumaVerified: Boolean = true,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val detailHint: String = ""
) {
    fun matchesSixDigitPin(pin: String): Boolean {
        if (pinHash.isBlank() || deviceId.isBlank()) return false
        return SyncFingerprint.pinMatchToken(pin, deviceId).equals(pinHash, ignoreCase = true)
    }

    fun toPairingTicket(
        pin: String,
        preferredChannel: SyncTransportChannel,
        allowFallback: Boolean = true
    ): SyncPairingTicket {
        val resolvedPreferred = if (preferredChannel in availableChannels) preferredChannel else channel
        return SyncPairingTicket(
            deviceId = deviceId,
            deviceName = displayName,
            hostIp = hostAddress,
            port = port,
            pin = pin,
            p2pAddress = p2pDeviceAddress,
            p2pName = p2pName.ifBlank { displayName },
            p2pPort = p2pPort,
            p2pSsid = p2pSsid,
            p2pPass = p2pPass,
            btAddress = btAddress,
            btName = btName.ifBlank { displayName },
            bleAddress = bleAddress,
            bleL2capPsm = bleL2capPsm,
            preferredTransport = resolvedPreferred,
            allowFallback = allowFallback
        )
    }

    companion object {
        /**
         * Strictly deduplicates and merges multi-channel discoveries (LAN + Wi-Fi Direct + BLE + Bonded Phone)
         * into ONE unified card per physical phone.
         */
        fun mergeIntoList(
            existing: List<DiscoveredSyncPeer>,
            incoming: DiscoveredSyncPeer
        ): List<DiscoveredSyncPeer> {
            val cleanDid = incoming.deviceId.trim()
            val cleanPh = incoming.pinHash.trim()
            val cleanIp = incoming.hostAddress.trim()
            val cleanBt = incoming.btAddress.trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
            val cleanP2p = incoming.p2pDeviceAddress.trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
            val normName = SyncFingerprint.normalizeKey(incoming.displayName)

            val matchIdx = existing.indexOfFirst { p ->
                (cleanDid.isNotBlank() && p.deviceId.equals(cleanDid, ignoreCase = true)) ||
                    (cleanPh.isNotBlank() && p.pinHash.equals(cleanPh, ignoreCase = true)) ||
                    (cleanIp.isNotBlank() && p.hostAddress == cleanIp && p.port == incoming.port) ||
                    (cleanBt.isNotBlank() && p.btAddress.equals(cleanBt, ignoreCase = true)) ||
                    (cleanP2p.isNotBlank() && p.p2pDeviceAddress.equals(cleanP2p, ignoreCase = true)) ||
                    (normName.isNotBlank() &&
                        SyncFingerprint.normalizeKey(p.displayName) == normName &&
                        (cleanDid.isBlank() || p.deviceId.isBlank() || p.deviceId.equals(cleanDid, ignoreCase = true)))
            }

            val updated = existing.toMutableList()
            if (matchIdx >= 0) {
                val prev = updated[matchIdx]
                val mergedChannels = linkedSetOf<SyncTransportChannel>().apply {
                    addAll(prev.availableChannels)
                    addAll(incoming.availableChannels)
                    add(prev.channel)
                    add(incoming.channel)
                }
                val mergedIp = incoming.hostAddress.ifBlank { prev.hostAddress }
                val mergedPort = if (incoming.hostAddress.isNotBlank()) incoming.port else prev.port
                val mergedBtMac = cleanBt.ifBlank { prev.btAddress }
                val mergedBtName = incoming.btName.ifBlank { prev.btName }
                val mergedBleAddr = incoming.bleAddress.ifBlank { prev.bleAddress }
                val mergedBlePsm = if (incoming.bleL2capPsm > 0) incoming.bleL2capPsm else prev.bleL2capPsm
                val mergedP2pMac = cleanP2p.ifBlank { prev.p2pDeviceAddress }
                val mergedP2pName = incoming.p2pName.ifBlank { prev.p2pName }
                val mergedP2pSsid = incoming.p2pSsid.ifBlank { prev.p2pSsid }
                val mergedP2pPass = incoming.p2pPass.ifBlank { prev.p2pPass }
                val mergedP2pPort = if (incoming.p2pSsid.isNotBlank() || incoming.p2pDeviceAddress.isNotBlank()) {
                    incoming.p2pPort
                } else prev.p2pPort
                val mergedDid = cleanDid.ifBlank { prev.deviceId }
                val mergedPh = cleanPh.ifBlank { prev.pinHash }
                val mergedRssi = if (incoming.rssi > -100) incoming.rssi else prev.rssi
                val mergedVerified = prev.isLumaVerified || incoming.isLumaVerified
                val bestChannel = when {
                    mergedIp.isNotBlank() && SyncTransportChannel.LAN_WIFI in mergedChannels -> SyncTransportChannel.LAN_WIFI
                    (mergedP2pSsid.isNotBlank() || mergedP2pMac.isNotBlank()) &&
                        SyncTransportChannel.WIFI_DIRECT in mergedChannels -> SyncTransportChannel.WIFI_DIRECT
                    else -> SyncTransportChannel.BLUETOOTH
                }
                val mergedName = when {
                    incoming.isLumaVerified && incoming.displayName.isNotBlank() &&
                        incoming.displayName != "附近光羽手机" -> incoming.displayName
                    prev.displayName.isNotBlank() -> prev.displayName
                    else -> incoming.displayName
                }
                updated[matchIdx] = prev.copy(
                    id = mergedDid.ifBlank { prev.id },
                    deviceId = mergedDid,
                    displayName = mergedName,
                    channel = bestChannel,
                    availableChannels = mergedChannels,
                    hostAddress = mergedIp,
                    port = mergedPort,
                    btAddress = mergedBtMac,
                    btName = mergedBtName,
                    bleAddress = mergedBleAddr,
                    bleL2capPsm = mergedBlePsm,
                    p2pDeviceAddress = mergedP2pMac,
                    p2pName = mergedP2pName,
                    p2pSsid = mergedP2pSsid,
                    p2pPass = mergedP2pPass,
                    p2pPort = mergedP2pPort,
                    pinHash = mergedPh,
                    rssi = mergedRssi,
                    isLumaVerified = mergedVerified,
                    lastSeenMs = maxOf(prev.lastSeenMs, incoming.lastSeenMs),
                    detailHint = buildUnifiedHint(mergedChannels, mergedIp, mergedVerified, mergedRssi)
                )
            } else {
                val chSet = linkedSetOf<SyncTransportChannel>().apply {
                    addAll(incoming.availableChannels)
                    add(incoming.channel)
                }
                updated.add(
                    incoming.copy(
                        id = cleanDid.ifBlank { incoming.id },
                        availableChannels = chSet,
                        detailHint = incoming.detailHint.ifBlank {
                            buildUnifiedHint(chSet, incoming.hostAddress, incoming.isLumaVerified, incoming.rssi)
                        }
                    )
                )
            }
            return updated.sortedWith(
                compareByDescending<DiscoveredSyncPeer> { it.isLumaVerified }
                    .thenByDescending { it.pinHash.isNotBlank() }
                    .thenByDescending { it.availableChannels.size }
                    .thenByDescending { it.lastSeenMs }
            )
        }

        private fun buildUnifiedHint(
            channels: Set<SyncTransportChannel>,
            ip: String,
            verified: Boolean,
            rssi: Int
        ): String {
            val chSummary = channels.joinToString(" · ") { it.shortLabel }
            return when {
                !verified -> "已配对蓝牙手机（备用）"
                rssi >= -48 -> "极近贴靠 · $chSummary"
                ip.isNotBlank() -> "光羽在线 · $chSummary ($ip)"
                else -> "光羽在线 · $chSummary"
            }
        }
    }
}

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
    val bluetoothAdvertisePermitted: Boolean,
    val bluetoothName: String,
    val bluetoothAddress: String
)

data class BluetoothHostStartResult(
    val started: Boolean,
    val l2capPsm: Int = 0
)

/**
 * Production-hardened v5.0.0 multi-transport engine:
 *  1. Strict Wi-Fi/Hotspot LAN IP allowlist (zero cellular CGNAT `rmnet*` or VPN `tun*` false IPs!).
 *  2. Exclusive Luma-Only Discovery across ALL 3 transports:
 *     - LAN: UDP Beacon v3 + NSD (`_lumasync._tcp.`) with `deviceId` + `pinHash`
 *     - BLE: `LumaBleDiscoveryEngine` (exclusive 128-bit UUID + GATT metadata + RSSI touch trigger)
 *     - Wi-Fi Direct: DNS-SD (`_lumaledger._tcp`) + deterministic Android 10+ custom Group Owner SSID/Pass!
 *  3. P2P socket routing fix: waits up to 2.4s for `192.168.49.x` interface and NEVER misroutes onto `wlan0`.
 *  4. Bonded Bluetooth fallback strictly filtered to Classic Phone class (`Major.PHONE`), zero junk/duplicates.
 */
class NearFieldSyncEngine(private val context: Context) {

    val bleEngine = LumaBleDiscoveryEngine(context)

    private var lanServerSocket: ServerSocket? = null
    private var udpBeaconSocket: DatagramSocket? = null
    private var udpDiscoverySocket: DatagramSocket? = null
    private val udpBeaconRunning = AtomicBoolean(false)
    private val udpDiscoveryRunning = AtomicBoolean(false)
    @Volatile
    private var udpBeaconPayloadBytes: ByteArray = ByteArray(0)
    private var multicastLock: WifiManager.MulticastLock? = null
    private var nsdManager: NsdManager? = null
    private var nsdRegListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null

    private var p2pManager: WifiP2pManager? = null
    private var p2pChannel: WifiP2pManager.Channel? = null
    private var p2pReceiver: BroadcastReceiver? = null
    private var p2pServerSocket: ServerSocket? = null
    private var p2pLocalService: WifiP2pDnsSdServiceInfo? = null
    private var p2pServiceRequest: WifiP2pDnsSdServiceRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var btServerSocket: BluetoothServerSocket? = null
    private var bleL2capServerSocket: BluetoothServerSocket? = null

    fun inspectHardwareAvailability(): LocalHardwareAvailability {
        val ip = detectLocalLanIpv4()
        val p2pPerm = hasWifiDirectPermission()
        val btPerm = hasBluetoothPermission()
        val btAdvPerm = bleEngine.hasBleAdvertisePermission()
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
            bluetoothAdvertisePermitted = btAdvPerm,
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

    // ---------------- 1. LAN Wi-Fi (Strict Wi-Fi/Hotspot Allowlist + UDP Beacon v3 + NSD) ----------------

    fun detectLocalLanIpv4(): String {
        val pairs = mutableListOf<Pair<String, String>>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                val name = nif.name.orEmpty()
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.isNotBlank()) pairs += name to ip
                    }
                }
            }
        }
        return selectBestLanIpv4(pairs)
    }

    private fun detectBroadcastAddresses(): List<InetAddress> {
        val out = linkedSetOf<InetAddress>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                if (lanInterfacePriority(nif.name.orEmpty()) <= 0) continue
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
            val candidates = cm.allNetworks.filter { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps != null &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
            // Prefer a Wi-Fi network that actually holds a site-local LAN IPv4 address
            candidates.firstOrNull { net ->
                val lp = cm.getLinkProperties(net)
                lp?.linkAddresses?.any { la ->
                    val addr = la.address
                    addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress
                } == true
            } ?: candidates.firstOrNull()
        }.getOrNull()
    }

    private fun findWifiDirectNetwork(): Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return runCatching {
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) return@firstOrNull false
                val lp = cm.getLinkProperties(net) ?: return@firstOrNull false
                val iface = lp.interfaceName.orEmpty().lowercase(Locale.ROOT)
                val hasP2pIp = lp.linkAddresses.any { la ->
                    la.address is Inet4Address && la.address.hostAddress?.startsWith("192.168.49.") == true
                }
                hasP2pIp || iface.startsWith("p2p")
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
        ticket: SyncPairingTicket,
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): Int {
        stopLanHost()
        val server = bindReusableServerSocket(preferredPort)
        lanServerSocket = server
        val boundPort = server.localPort
        val updatedTicket = ticket.copy(port = boundPort)
        acquireMulticastLock()
        registerNsdService(updatedTicket.deviceName, boundPort)
        startUdpBeaconHost(updatedTicket)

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
                }
            } catch (e: Exception) {
                if (!server.isClosed) {
                    onError("局域网监听中断：${e.message}")
                }
            }
        }, "LumaLanHostAccept").start()

        return boundPort
    }

    fun updateLanHostBeaconTicket(ticket: SyncPairingTicket) {
        udpBeaconPayloadBytes = encodeUdpBeaconPayload(ticket)
    }

    private fun startUdpBeaconHost(ticket: SyncPairingTicket) {
        stopUdpBeaconHost()
        udpBeaconRunning.set(true)
        udpBeaconPayloadBytes = encodeUdpBeaconPayload(ticket)
        Thread({
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(SyncPairingTicket.UDP_BEACON_PORT))
                    soTimeout = 1500
                }
                findActiveWifiNetwork()?.let { wifiNet -> runCatching { wifiNet.bindSocket(sock) } }
                udpBeaconSocket = sock
                val buf = ByteArray(256)
                while (udpBeaconRunning.get() && !sock.isClosed) {
                    val payloadBytes = udpBeaconPayloadBytes
                    if (payloadBytes.isNotEmpty()) {
                        detectBroadcastAddresses().forEach { bcastAddr ->
                            runCatching {
                                sock.send(DatagramPacket(payloadBytes, payloadBytes.size, bcastAddr, SyncPairingTicket.UDP_BEACON_PORT))
                            }
                        }
                    }
                    try {
                        val recv = DatagramPacket(buf, buf.size)
                        sock.receive(recv)
                        val msg = String(recv.data, 0, recv.length, Charsets.UTF_8)
                        if (msg.startsWith(UDP_PROBE_MAGIC)) {
                            val reply = udpBeaconPayloadBytes
                            if (reply.isNotEmpty()) {
                                sock.send(DatagramPacket(reply, reply.size, recv.address, recv.port))
                            }
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        // Normal tick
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
        val maxAttempts = if (channel == SyncTransportChannel.LAN_WIFI) 3 else 1
        var lastError: Exception? = null
        for (attempt in 0 until maxAttempts) {
            try {
                if (attempt > 0) delay(280L * attempt)
                val socket = createRoutedClientSocket(hostIp, channel, connectTimeoutMs, target)
                socket.tcpNoDelay = true
                socket.soTimeout = 60_000
                return@withContext SyncStreamConnection(
                    inputStream = socket.getInputStream(),
                    outputStream = socket.getOutputStream(),
                    peerLabel = peerLabel.ifBlank { hostIp },
                    channel = channel,
                    transportLabel = transportLabel,
                    closeable = socket
                )
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "TCP connect attempt ${attempt + 1}/$maxAttempts to $hostIp:$port failed: ${e.message}")
            }
        }
        throw lastError ?: IOException("无法连接到 $hostIp:$port")
    }

    /**
     * Prevents Android 10–16 VPN (`tun0`) + Cellular split routing bugs AND Wi-Fi Direct `wlan0` misrouting:
     *  - For Wi-Fi Direct (`192.168.49.*`), waits up to 3.6s for the `p2p` interface IP/Network,
     *    binds directly to the non-VPN P2P Network or `192.168.49.x` source address, and NEVER
     *    misroutes onto `wlan0` or `tun0`!
     *  - For LAN Wi-Fi, binds to the non-VPN physical `TRANSPORT_WIFI` Network first, with an explicit
     *    local `wlan0` IPv4 source-bind fallback so active VPN apps (Clash/V2Ray/etc.) cannot swallow LAN packets.
     */
    private suspend fun createRoutedClientSocket(
        hostIp: String,
        channel: SyncTransportChannel,
        connectTimeoutMs: Int,
        target: InetSocketAddress
    ): Socket {
        if (channel == SyncTransportChannel.WIFI_DIRECT || hostIp.startsWith("192.168.49.")) {
            var localP2pAddr = findLocalInterfaceAddressForPrefix("192.168.49.")
            var p2pNet = findWifiDirectNetwork()
            var waited = 0
            while (localP2pAddr == null && p2pNet == null && waited < 3600) {
                delay(200L)
                waited += 200
                localP2pAddr = findLocalInterfaceAddressForPrefix("192.168.49.")
                p2pNet = findWifiDirectNetwork()
            }
            if (p2pNet != null) {
                try {
                    val s = p2pNet.socketFactory.createSocket()
                    s.reuseAddress = true
                    s.connect(target, connectTimeoutMs)
                    return s
                } catch (e: Exception) {
                    Log.w(TAG, "P2P Network socket failed, retrying local-IP bind: ${e.message}")
                }
            }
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
            return Socket().apply { connect(target, connectTimeoutMs) }
        }

        val wifiNet = findActiveWifiNetwork()
        val localLanIp = detectLocalLanIpv4()
        val localLanAddr = if (localLanIp.isNotBlank()) runCatching { InetAddress.getByName(localLanIp) }.getOrNull() else null

        if (wifiNet != null && hostIp != "127.0.0.1") {
            try {
                val s = wifiNet.socketFactory.createSocket()
                s.reuseAddress = true
                if (localLanAddr != null) {
                    runCatching { s.bind(InetSocketAddress(localLanAddr, 0)) }
                }
                s.connect(target, connectTimeoutMs)
                return s
            } catch (e: Exception) {
                Log.w(TAG, "Non-VPN Wi-Fi bound socket failed, retrying local-IP route: ${e.message}")
            }
        }

        if (localLanAddr != null && hostIp != "127.0.0.1") {
            try {
                val s = Socket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(localLanAddr, 0))
                wifiNet?.let { runCatching { it.bindSocket(s) } }
                s.connect(target, connectTimeoutMs)
                return s
            } catch (e: Exception) {
                Log.w(TAG, "Local wlan0-bound socket failed, retrying default route: ${e.message}")
            }
        }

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
        localDeviceId: String,
        onPeerFound: (DiscoveredSyncPeer) -> Unit,
        onPeerLost: (String) -> Unit
    ) {
        stopLanDiscovery()
        acquireMulticastLock()

        startUdpDiscoveryClient(localIp, localDeviceId, onPeerFound)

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
                                    isLumaVerified = true,
                                    detailHint = "光羽在线 · 局域网 ($ip)"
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
        localDeviceId: String,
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
                    soTimeout = 900
                }
                findActiveWifiNetwork()?.let { wifiNet -> runCatching { wifiNet.bindSocket(sock) } }
                udpDiscoverySocket = sock
                val buf = ByteArray(1024)
                var lastProbeMs = 0L
                while (udpDiscoveryRunning.get() && !sock.isClosed) {
                    val now = System.currentTimeMillis()
                    if (now - lastProbeMs >= 1000L) {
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
                            localIp = localIp,
                            localDeviceId = localDeviceId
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

    // ---------------- 2. Wi-Fi Direct (Deterministic Android 10+ Group + Exclusive DNS-SD Luma Discovery) ----------------

    @SuppressLint("MissingPermission")
    fun startWifiDirectHostServer(
        preferredPort: Int = SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT,
        deviceId: String,
        deviceName: String,
        pinHash: String,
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

        val deterministicSsid = "DIRECT-LM-${deviceId.take(4).uppercase(Locale.ROOT).ifBlank { "SYNC" }}"
        val deterministicPass = generateP2pPassphrase()

        fun pollGroupIdentity() {
            runCatching {
                mgr.requestGroupInfo(ch) { grp ->
                    if (grp != null) {
                        val ownerName = grp.owner?.deviceName.orEmpty().ifBlank { deviceName }
                        val ownerAddr = grp.owner?.deviceAddress.orEmpty()
                            .takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
                        onDeviceIdentity(
                            WifiDirectHostIdentity(
                                deviceName = ownerName,
                                deviceAddress = ownerAddr,
                                groupSsid = grp.networkName.orEmpty().ifBlank { deterministicSsid },
                                groupPassphrase = grp.passphrase.orEmpty().ifBlank { deterministicPass }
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
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> pollGroupIdentity()
                }
            }
        }
        p2pReceiver = receiver
        registerP2pReceiver(receiver)

        // Register Exclusive Luma DNS-SD Service so Wi-Fi Direct clients discover ONLY Luma phones!
        val txtRecord = mapOf(
            "did" to deviceId.take(24),
            "name" to deviceName.take(20),
            "ph" to pinHash,
            "port" to boundPort.toString()
        )
        val svcInfo = WifiP2pDnsSdServiceInfo.newInstance("LumaSync", P2P_DNSSD_TYPE, txtRecord)
        p2pLocalService = svcInfo
        runCatching {
            mgr.clearLocalServices(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    runCatching { mgr.addLocalService(ch, svcInfo, null) }
                }
                override fun onFailure(reason: Int) {
                    runCatching { mgr.addLocalService(ch, svcInfo, null) }
                }
            })
        }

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

        // Remove stale group then create deterministic Android 10+ Group Owner (instant SSID/Pass!)
        runCatching {
            mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    mainHandler.postDelayed({
                        createFreshP2pGroup(mgr, ch, deterministicSsid, deterministicPass, deviceName, onDeviceIdentity, ::pollGroupIdentity)
                    }, 300L)
                }
                override fun onFailure(reason: Int) {
                    createFreshP2pGroup(mgr, ch, deterministicSsid, deterministicPass, deviceName, onDeviceIdentity, ::pollGroupIdentity)
                }
            })
        }
        return boundPort
    }

    @SuppressLint("MissingPermission")
    private fun createFreshP2pGroup(
        mgr: WifiP2pManager,
        ch: WifiP2pManager.Channel,
        deterministicSsid: String,
        deterministicPass: String,
        deviceName: String,
        onDeviceIdentity: (WifiDirectHostIdentity) -> Unit,
        pollGroupIdentity: () -> Unit
    ) {
        if (p2pServerSocket == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val customConfig = runCatching {
                WifiP2pConfig.Builder()
                    .setNetworkName(deterministicSsid)
                    .setPassphrase(deterministicPass)
                    .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_2GHZ)
                    .build()
            }.getOrNull()
            if (customConfig != null) {
                runCatching {
                    mgr.createGroup(ch, customConfig, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            onDeviceIdentity(
                                WifiDirectHostIdentity(
                                    deviceName = deviceName,
                                    groupSsid = deterministicSsid,
                                    groupPassphrase = deterministicPass
                                )
                            )
                            pollGroupIdentity()
                            mainHandler.postDelayed(pollGroupIdentity, 700L)
                            mainHandler.postDelayed(pollGroupIdentity, 1600L)
                            runCatching { mgr.discoverPeers(ch, null) }
                        }
                        override fun onFailure(reason: Int) {
                            Log.w(TAG, "Custom createGroup failed ($reason), falling back to default createGroup")
                            createLegacyP2pGroup(mgr, ch, pollGroupIdentity)
                        }
                    })
                }.onFailure { createLegacyP2pGroup(mgr, ch, pollGroupIdentity) }
                return
            }
        }
        createLegacyP2pGroup(mgr, ch, pollGroupIdentity)
    }

    @SuppressLint("MissingPermission")
    private fun createLegacyP2pGroup(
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
                    runCatching { mgr.discoverPeers(ch, null) }
                }
                override fun onFailure(reason: Int) {
                    Log.w(TAG, "Legacy createGroup reason=$reason")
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

        val groupInfo: WifiP2pInfo = withTimeout(28_000L) {
            suspendCancellableCoroutine { cont ->
                val connectIssued = AtomicBoolean(false)
                val peerFallbackTriggered = AtomicBoolean(false)
                var receiverRef: BroadcastReceiver? = null
                var pollRunnableRef: Runnable? = null
                var watchdogRunnableRef: Runnable? = null

                fun cleanupReceiver() {
                    pollRunnableRef?.let { mainHandler.removeCallbacks(it) }
                    pollRunnableRef = null
                    watchdogRunnableRef?.let { mainHandler.removeCallbacks(it) }
                    watchdogRunnableRef = null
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

                fun initiatePeerConnect(deviceAddress: String, label: String) {
                    if (!connectIssued.compareAndSet(false, true)) return
                    onStatus("Wi-Fi 直连已定位「$label」，正在建立点对点通道…")
                    val cfg = WifiP2pConfig().apply {
                        this.deviceAddress = deviceAddress
                        this.groupOwnerIntent = 0
                        this.wps.setup = android.net.wifi.WpsInfo.PBC
                    }
                    mgr.connect(ch, cfg, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() = Unit
                        override fun onFailure(reason: Int) {
                            connectIssued.set(false)
                            Log.w(TAG, "P2P peer MAC connect failed ($reason), retrying discovery")
                            runCatching { mgr.discoverPeers(ch, null) }
                        }
                    })
                }

                fun fallbackToPeerDiscovery(reasonHint: String) {
                    if (!cont.isActive || !peerFallbackTriggered.compareAndSet(false, true)) return
                    Log.w(TAG, "P2P falling back to peer discovery ($reasonHint)")
                    runCatching { mgr.cancelConnect(ch, null) }
                    connectIssued.set(false)
                    onStatus("正在通过 Wi-Fi 直连近场扫描重连目标主机…")
                    mainHandler.postDelayed({
                        if (!cont.isActive) return@postDelayed
                        if (validTargetMac.isNotBlank()) {
                            initiatePeerConnect(validTargetMac, targetP2pName.ifBlank { fallbackDeviceName })
                        }
                        runCatching { mgr.discoverPeers(ch, null) }
                    }, 350L)
                }

                fun connectWithConfig(cfg: WifiP2pConfig, label: String) {
                    if (!connectIssued.compareAndSet(false, true)) return
                    onStatus("Wi-Fi 直连正在免弹窗加入「$label」…")
                    mgr.connect(ch, cfg, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            // Watchdog: if Android OEM silently stalls on SSID join without calling onFailure,
                            // fall back cleanly to MAC / peer-discovery connect after 6.5s!
                            val wd = Runnable { fallbackToPeerDiscovery("ssid_join_timeout") }
                            watchdogRunnableRef = wd
                            mainHandler.postDelayed(wd, 6_500L)
                        }
                        override fun onFailure(reason: Int) {
                            connectIssued.set(false)
                            fallbackToPeerDiscovery("ssid_join_error_$reason")
                        }
                    })
                }

                fun inspectPeerList(peers: List<WifiP2pDevice>) {
                    if (connectIssued.get() || !cont.isActive) return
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
                                mgr.requestPeers(ch) { list -> inspectPeerList(list.deviceList.toList()) }
                            }
                        }
                    }
                }
                receiverRef = receiver
                p2pReceiver = receiver
                registerP2pReceiver(receiver)

                // Active 1.2s poller guarantees groupFormed & peers are detected even when OEM ROMs drop broadcasts!
                val poller = object : Runnable {
                    override fun run() {
                        if (!cont.isActive) return
                        runCatching {
                            mgr.requestConnectionInfo(ch) { info -> tryResumeWithInfo(info) }
                        }
                        if (!connectIssued.get()) {
                            runCatching {
                                mgr.requestPeers(ch) { list -> inspectPeerList(list.deviceList.toList()) }
                            }
                        }
                        mainHandler.postDelayed(this, 1_200L)
                    }
                }
                pollRunnableRef = poller
                mainHandler.postDelayed(poller, 1_200L)

                cont.invokeOnCancellation {
                    cleanupReceiver()
                    runCatching { mgr.stopPeerDiscovery(ch, null) }
                }

                fun beginJoinAttempt() {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        p2pSsid.isNotBlank() && p2pPass.length >= 8
                    ) {
                        runCatching {
                            val fastCfg = WifiP2pConfig.Builder()
                                .setNetworkName(p2pSsid)
                                .setPassphrase(p2pPass)
                                .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_2GHZ)
                                .build()
                            connectWithConfig(fastCfg, targetP2pName.ifBlank { fallbackDeviceName })
                        }.onFailure {
                            fallbackToPeerDiscovery("config_build_error")
                        }
                    } else if (validTargetMac.isNotBlank()) {
                        initiatePeerConnect(validTargetMac, targetP2pName.ifBlank { fallbackDeviceName })
                    } else {
                        onStatus("正在扫描附近光羽 Wi-Fi 直连主机…")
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

                // Clear stale group if we were previously a Group Owner or in a different SSID
                mgr.requestGroupInfo(ch) { grp ->
                    if (grp != null && !grp.isGroupOwner &&
                        (p2pSsid.isBlank() || grp.networkName == p2pSsid)
                    ) {
                        mgr.requestConnectionInfo(ch) { existing ->
                            if (existing?.groupFormed == true && existing.groupOwnerAddress != null) {
                                tryResumeWithInfo(existing)
                            } else {
                                beginJoinAttempt()
                            }
                        }
                    } else if (grp != null) {
                        mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() {
                                mainHandler.postDelayed({ beginJoinAttempt() }, 350L)
                            }
                            override fun onFailure(reason: Int) {
                                beginJoinAttempt()
                            }
                        })
                    } else {
                        beginJoinAttempt()
                    }
                }
            }
        }

        val ownerIp = groupInfo.groupOwnerAddress?.hostAddress.orEmpty()
        if (ownerIp.isBlank()) throw IOException("未获取到 Wi-Fi 直连主机地址")

        onStatus("Wi-Fi 直连链路已建立（$ownerIp），正在接入加密同步端口…")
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

    /**
     * Exclusive Luma-Only Wi-Fi Direct Discovery via DNS-SD (`_lumaledger._tcp`).
     * Never lists nearby TVs, printers, or random non-Luma phones!
     */
    @SuppressLint("MissingPermission")
    fun startWifiDirectLumaDiscovery(
        localDeviceId: String,
        onPeerFound: (DiscoveredSyncPeer) -> Unit,
        onStatusMessage: (String) -> Unit
    ) {
        if (!hasWifiDirectPermission()) return
        stopWifiDirect()
        val mgr = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return
        val ch = mgr.initialize(context, Looper.getMainLooper(), null)
        p2pManager = mgr
        p2pChannel = ch

        val txtListener = WifiP2pManager.DnsSdTxtRecordListener { fullDomainName, record, srcDevice ->
            if (!fullDomainName.contains("_lumaledger", ignoreCase = true)) return@DnsSdTxtRecordListener
            val did = record["did"].orEmpty().trim()
            if (did.isNotBlank() && did.equals(localDeviceId, ignoreCase = true)) return@DnsSdTxtRecordListener
            val name = record["name"].orEmpty().ifBlank { srcDevice.deviceName.orEmpty().ifBlank { "附近光羽手机" } }
            val ph = record["ph"].orEmpty().trim()
            val port = record["port"]?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT
            onPeerFound(
                DiscoveredSyncPeer(
                    id = did.ifBlank { "p2p_${srcDevice.deviceAddress}" },
                    deviceId = did,
                    displayName = name,
                    channel = SyncTransportChannel.WIFI_DIRECT,
                    p2pDeviceAddress = srcDevice.deviceAddress.orEmpty(),
                    p2pName = srcDevice.deviceName.orEmpty().ifBlank { name },
                    p2pPort = port,
                    pinHash = ph,
                    isLumaVerified = true,
                    detailHint = "光羽在线 · Wi-Fi 直连"
                )
            )
        }
        val svcListener = WifiP2pManager.DnsSdServiceResponseListener { _, _, _ -> Unit }
        mgr.setDnsSdResponseListeners(ch, svcListener, txtListener)

        val req = WifiP2pDnsSdServiceRequest.newInstance()
        p2pServiceRequest = req
        runCatching {
            mgr.clearServiceRequests(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    mgr.addServiceRequest(ch, req, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            mgr.discoverServices(ch, object : WifiP2pManager.ActionListener {
                                override fun onSuccess() {
                                    onStatusMessage("正在搜索附近光羽手机（局域网 / Wi-Fi直连 / 蓝牙）…")
                                }
                                override fun onFailure(reason: Int) {
                                    Log.d(TAG, "P2P discoverServices failed: $reason")
                                }
                            })
                        }
                        override fun onFailure(reason: Int) = Unit
                    })
                }
                override fun onFailure(reason: Int) = Unit
            })
        }
    }

    private fun registerP2pReceiver(receiver: BroadcastReceiver) {
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // System Wi-Fi P2P broadcasts require RECEIVER_EXPORTED on HyperOS/ColorOS/OriginOS
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopWifiDirect() {
        runCatching { p2pServerSocket?.close() }
        p2pServerSocket = null
        p2pReceiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        p2pReceiver = null
        val mgr = p2pManager
        val ch = p2pChannel
        if (mgr != null && ch != null) {
            p2pLocalService?.let { svc -> runCatching { mgr.removeLocalService(ch, svc, null) } }
            p2pServiceRequest?.let { req -> runCatching { mgr.removeServiceRequest(ch, req, null) } }
            runCatching { mgr.stopPeerDiscovery(ch, null) }
            runCatching { mgr.removeGroup(ch, null) }
        }
        p2pLocalService = null
        p2pServiceRequest = null
        p2pManager = null
        p2pChannel = null
    }

    // ---------------- 3. Bluetooth Classic RFCOMM (Phone-Only Bonded Fallback + Persistent Accept) ----------------

    private fun bluetoothAdapter(): BluetoothAdapter? {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter
    }

    /**
     * Strictly filtered bonded-phone fallback: returns ONLY Classic Bluetooth PHONES
     * (`Major.PHONE`, excluding BLE-only random addresses, earbuds, watches, cars, speakers),
     * deduplicated by MAC and normalized name.
     */
    @SuppressLint("MissingPermission")
    fun listBondedBluetoothPhonesOnly(): List<DiscoveredSyncPeer> {
        if (!hasBluetoothPermission()) return emptyList()
        val adapter = bluetoothAdapter() ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return runCatching {
            val seenMacs = HashSet<String>()
            val seenNames = HashSet<String>()
            adapter.bondedDevices.orEmpty()
                .filter { dev ->
                    val major = dev.bluetoothClass?.majorDeviceClass
                    val isPhone = major == BluetoothClass.Device.Major.PHONE
                    val isClassicOrDual = dev.type != BluetoothDevice.DEVICE_TYPE_LE
                    isPhone && isClassicOrDual && !dev.name.isNullOrBlank()
                }
                .mapNotNull { dev ->
                    val mac = dev.address.orEmpty().uppercase(Locale.ROOT)
                    val name = dev.name.orEmpty().trim()
                    val norm = SyncFingerprint.normalizeKey(name)
                    if (!seenMacs.add(mac) || (norm.isNotBlank() && !seenNames.add(norm))) {
                        null
                    } else {
                        DiscoveredSyncPeer(
                            id = "bt_$mac",
                            displayName = name,
                            channel = SyncTransportChannel.BLUETOOTH,
                            btAddress = mac,
                            btName = name,
                            isLumaVerified = false,
                            detailHint = "系统已配对手机（备用）"
                        )
                    }
                }
        }.getOrDefault(emptyList())
    }

    /**
     * Dual-Stack Bluetooth Host Server (v5.1.0):
     * 1. Primary (Android 10+ / API 29+): BLE L2CAP Connection-Oriented Channel (`listenUsingInsecureL2capChannel`),
     *    requiring ZERO Classic MAC, ZERO Discoverable popup, and ZERO Bluetooth pairing prompt!
     * 2. Parallel Fallback: Classic Bluetooth RFCOMM (`listenUsingInsecureRfcommWithServiceRecord`) for
     *    already-bonded Classic phones and Android < 10 devices.
     */
    @SuppressLint("MissingPermission")
    fun startBluetoothHostServer(
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): BluetoothHostStartResult {
        stopBluetoothHost()
        if (!hasBluetoothPermission()) {
            onError("未授予蓝牙连接权限")
            return BluetoothHostStartResult(false)
        }
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            onError("请先开启系统蓝牙")
            return BluetoothHostStartResult(false)
        }

        var l2capPsm = 0
        var anyStarted = false

        // 1. BLE L2CAP CoC Server (API 29+): works directly over the BLE RPA already seen by LumaBleDiscoveryEngine!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val l2capServer = adapter.listenUsingInsecureL2capChannel()
                bleL2capServerSocket = l2capServer
                l2capPsm = l2capServer.psm
                anyStarted = true
                Thread({
                    try {
                        while (bleL2capServerSocket === l2capServer) {
                            val socket: BluetoothSocket = l2capServer.accept()
                            onClientConnected(
                                SyncStreamConnection(
                                    inputStream = socket.inputStream,
                                    outputStream = socket.outputStream,
                                    peerLabel = socket.remoteDevice?.name.orEmpty().ifBlank { "附近蓝牙光羽手机" },
                                    channel = SyncTransportChannel.BLUETOOTH,
                                    transportLabel = "蓝牙 BLE L2CAP 高速直传通道",
                                    closeable = socket
                                )
                            )
                        }
                    } catch (e: Exception) {
                        if (bleL2capServerSocket === l2capServer) {
                            Log.d(TAG, "BLE L2CAP host accept ended: ${e.message}")
                        }
                    }
                }, "LumaBleL2capAccept").start()
                Log.d(TAG, "BLE L2CAP CoC host listening on PSM=$l2capPsm")
            }.onFailure { err ->
                Log.w(TAG, "BLE L2CAP server start skipped: ${err.message}")
            }
        }

        // 2. Classic RFCOMM Server (parallel fallback for bonded Classic phones)
        runCatching {
            val uuid = UUID.fromString(SyncPairingTicket.BT_SERVICE_UUID)
            val server = try {
                adapter.listenUsingInsecureRfcommWithServiceRecord(SyncPairingTicket.BT_SERVICE_NAME, uuid)
            } catch (_: Exception) {
                adapter.listenUsingRfcommWithServiceRecord(SyncPairingTicket.BT_SERVICE_NAME, uuid)
            }
            btServerSocket = server
            anyStarted = true
            Thread({
                try {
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
                    if (btServerSocket === server && bleL2capServerSocket == null) {
                        onError("蓝牙等待连接已结束：${e.message}")
                    }
                }
            }, "LumaBtHostAccept").start()
        }.onFailure { err ->
            if (!anyStarted) {
                onError("启动蓝牙服务失败：${err.message}")
            }
        }

        return BluetoothHostStartResult(started = anyStarted, l2capPsm = l2capPsm)
    }

    @SuppressLint("MissingPermission")
    suspend fun connectBluetoothByTicket(
        btAddress: String,
        btName: String,
        fallbackDeviceName: String,
        bleAddress: String = "",
        bleL2capPsm: Int = 0,
        deviceId: String = "",
        onStatus: (String) -> Unit
    ): SyncStreamConnection {
        if (!hasBluetoothPermission()) {
            throw IllegalStateException("未授予蓝牙扫描与连接权限")
        }
        val adapter = bluetoothAdapter() ?: throw IllegalStateException("当前设备不支持蓝牙")
        if (!adapter.isEnabled) throw IllegalStateException("请先开启系统蓝牙")

        // Stop BLE scan before opening a Bluetooth data socket to prevent radio contention on HyperOS/MIUI!
        bleEngine.stopScanning()
        if (adapter.isDiscovering) {
            runCatching { adapter.cancelDiscovery() }
        }

        var l2capError: String? = null

        // 0. PRIMARY (Android 10+ / API 29+): Direct BLE L2CAP CoC stream (ZERO pairing popup, ZERO Classic MAC!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var targetBleDev = bleEngine.getCachedBluetoothDevice(deviceId, bleAddress)
                ?: bleAddress.trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }
                    ?.let { runCatching { adapter.getRemoteDevice(it) }.getOrNull() }
            var targetPsm = bleL2capPsm

            // If connected via QR/NFC/LAN (where Host couldn't know its own BLE RPA) or PSM wasn't cached yet,
            // run a fast ~150ms targeted BLE scan matching Luma Service UUID + didHash to obtain live RPA + PSM!
            if (targetBleDev == null || targetPsm <= 0) {
                onStatus("正在通过蓝牙 BLE 极速定位目标主机…")
                val located = bleEngine.locateLiveBleHostDevice(
                    targetDeviceId = deviceId,
                    knownPsm = targetPsm,
                    timeoutMs = 4_200L
                )
                if (located != null) {
                    targetBleDev = located.first
                    targetPsm = located.second
                }
            }

            if (targetBleDev != null && targetPsm > 0) {
                onStatus("正在通过蓝牙 BLE 高速通道免配对直连「${fallbackDeviceName.ifBlank { btName }}」…")
                try {
                    return connectBleL2capChannel(
                        device = targetBleDev,
                        psm = targetPsm,
                        peerLabel = fallbackDeviceName.ifBlank { btName.ifBlank { "附近蓝牙光羽手机" } }
                    )
                } catch (e: Exception) {
                    l2capError = e.localizedMessage
                    Log.w(TAG, "BLE L2CAP CoC connect failed (psm=$targetPsm): ${e.message}, falling back to Classic RFCOMM")
                }
            }
        }

        val cleanMac = btAddress.trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
        if (cleanMac.isNotBlank()) {
            onStatus("正在通过蓝牙直连目标设备…")
            return connectBluetoothPeer(cleanMac, btName.ifBlank { fallbackDeviceName })
        }

        val targetNames = listOf(btName, fallbackDeviceName)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
        if (targetNames.isEmpty()) {
            throw IllegalStateException(
                if (l2capError != null) "蓝牙 BLE 直连失败（$l2capError）且缺少经典蓝牙名称"
                else "配对信息缺少蓝牙设备名称"
            )
        }

        // 1. Match among already-bonded Classic PHONES first (instant!)
        val bondedMatch = adapter.bondedDevices.orEmpty()
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
            .firstOrNull { dev ->
                val n = dev.name.orEmpty().trim().lowercase()
                n.isNotBlank() && targetNames.any { n == it || n.contains(it) || it.contains(n) }
            }
        if (bondedMatch != null) {
            onStatus("已匹配已配对蓝牙手机「${bondedMatch.name}」，正在建立离线通道…")
            return connectBluetoothPeer(bondedMatch.address, bondedMatch.name.orEmpty())
        }

        // 2. Targeted 6s Classic BR/EDR lookup matching ONLY the exact target phone name
        onStatus("正在近场定位蓝牙主机「${btName.ifBlank { fallbackDeviceName }}」…")
        val discoveredDevice = try {
            withTimeout(6_500L) {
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
                            if (dev.type == BluetoothDevice.DEVICE_TYPE_LE) return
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
        } catch (e: Exception) {
            val detail = l2capError?.let { "BLE 通道：$it；" }.orEmpty()
            throw IOException("${detail}未能连通蓝牙主机（请确认两台手机都已开启蓝牙，且对方处于「发起同步」页面）", e)
        }
        onStatus("已发现蓝牙主机「${discoveredDevice.name}」，正在建立加密通道…")
        return connectBluetoothPeer(discoveredDevice.address, discoveredDevice.name.orEmpty())
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectBleL2capChannel(
        device: BluetoothDevice,
        psm: Int,
        peerLabel: String
    ): SyncStreamConnection = withTimeout(9_500L) {
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw IllegalStateException("Android 10 及以上支持 BLE L2CAP 高速直连")
            }
            // Brief settle delay after stopping BLE scanner to avoid controller busy errors
            delay(160L)
            var lastErr: Exception? = null
            repeat(2) { attempt ->
                var sock: BluetoothSocket? = null
                try {
                    if (attempt > 0) delay(350L)
                    sock = device.createInsecureL2capChannel(psm)
                    sock.connect()
                    return@withContext SyncStreamConnection(
                        inputStream = sock.inputStream,
                        outputStream = sock.outputStream,
                        peerLabel = peerLabel,
                        channel = SyncTransportChannel.BLUETOOTH,
                        transportLabel = "蓝牙 BLE L2CAP 高速直传",
                        closeable = sock
                    )
                } catch (e: Exception) {
                    runCatching { sock?.close() }
                    lastErr = e
                }
            }
            throw IOException("BLE L2CAP 通道握手超时（${lastErr?.localizedMessage ?: "连接被拒绝"}）", lastErr)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connectBluetoothPeer(btAddress: String, peerLabel: String): SyncStreamConnection =
        withContext(Dispatchers.IO) {
            val adapter = bluetoothAdapter() ?: throw IllegalStateException("设备不支持蓝牙")
            if (!adapter.isEnabled) throw IllegalStateException("请先打开系统蓝牙")
            bleEngine.stopScanning()
            if (adapter.isDiscovering) {
                runCatching { adapter.cancelDiscovery() }
                delay(250L)
            }
            val device = adapter.getRemoteDevice(btAddress)
            val uuid = UUID.fromString(SyncPairingTicket.BT_SERVICE_UUID)

            var lastErr: Exception? = null
            val attempts: List<() -> BluetoothSocket> = listOf(
                { device.createInsecureRfcommSocketToServiceRecord(uuid) },
                { device.createRfcommSocketToServiceRecord(uuid) },
                {
                    val method = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
                    method.invoke(device, 1) as BluetoothSocket
                }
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
        val prevL2cap = bleL2capServerSocket
        bleL2capServerSocket = null
        runCatching { prevL2cap?.close() }
    }

    fun stopAll() {
        bleEngine.stopAll()
        stopLanDiscovery()
        stopLanHost()
        stopWifiDirect()
        stopBluetoothHost()
        releaseMulticastLock()
    }

    companion object {
        private const val TAG = "NearFieldSyncEngine"
        private const val NSD_SERVICE_TYPE = "_lumasync._tcp."
        private const val P2P_DNSSD_TYPE = "_lumaledger._tcp"
        private const val UDP_PROBE_MAGIC = "LUMA_SYNC_PROBE_V3"

        private val PASS_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789abcdefghjkmnpqrstuvwxyz"

        fun generateP2pPassphrase(): String {
            val rnd = SecureRandom()
            return buildString(10) {
                repeat(10) { append(PASS_CHARS[rnd.nextInt(PASS_CHARS.length)]) }
            }
        }

        /**
         * Strictly allowlists real Wi-Fi / Hotspot / Ethernet LAN interfaces and rejects
         * cellular CGNAT (`rmnet*`, `ccmni*`, `clat*`), VPN (`tun*`, `tap*`, `ppp*`), and `p2p*`.
         */
        fun lanInterfacePriority(interfaceName: String): Int {
            val n = interfaceName.trim().lowercase(Locale.ROOT)
            if (n.isBlank()) return 0
            if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("clat") ||
                n.startsWith("tun") || n.startsWith("tap") || n.startsWith("ppp") ||
                n.startsWith("p2p") || n.startsWith("dummy") || n.startsWith("v4-") ||
                n.startsWith("lo") || n.startsWith("awdl")
            ) {
                return 0
            }
            return when {
                n.startsWith("wlan") -> 100
                n.startsWith("swlan") || n.startsWith("ap") || n.startsWith("softap") -> 95
                n.startsWith("eth") || n.startsWith("rndis") -> 80
                else -> 0
            }
        }

        fun selectBestLanIpv4(interfaceIpPairs: List<Pair<String, String>>): String {
            return interfaceIpPairs
                .mapNotNull { (iface, ip) ->
                    val prio = lanInterfacePriority(iface)
                    if (prio > 0 && ip.isNotBlank() && !ip.startsWith("192.168.49.")) prio to ip else null
                }
                .maxByOrNull { it.first }
                ?.second
                .orEmpty()
        }

        fun encodeUdpBeaconPayload(ticket: SyncPairingTicket): ByteArray =
            JSONObject().apply {
                put("luma", "sync_v3")
                put("did", ticket.deviceId.take(24))
                put("name", ticket.deviceName.take(28))
                put("ph", SyncFingerprint.pinMatchToken(ticket.pin, ticket.deviceId))
                put("ip", ticket.hostIp)
                put("port", ticket.port)
                if (ticket.p2pSsid.isNotBlank() && ticket.p2pPass.isNotBlank()) {
                    put("ps", ticket.p2pSsid)
                    put("pp", ticket.p2pPass)
                }
                if (ticket.p2pName.isNotBlank()) put("p2pn", ticket.p2pName)
                put("p2pp", ticket.p2pPort)
                if (SyncPairingTicket.isValidHardwareMac(ticket.btAddress)) put("bt", ticket.btAddress)
                if (ticket.btName.isNotBlank()) put("btn", ticket.btName)
                if (ticket.bleL2capPsm > 0) put("psm", ticket.bleL2capPsm)
            }.toString().toByteArray(Charsets.UTF_8)

        fun parseUdpBeaconPacket(
            raw: String,
            senderIp: String,
            localIp: String,
            localDeviceId: String = ""
        ): DiscoveredSyncPeer? {
            if (!raw.trimStart().startsWith("{")) return null
            return runCatching {
                val obj = JSONObject(raw)
                val proto = obj.optString("luma")
                if (proto != "sync_v3" && proto != "sync_v2") return null
                val did = obj.optString("did", "").trim()
                if (did.isNotBlank() && localDeviceId.isNotBlank() && did.equals(localDeviceId, ignoreCase = true)) {
                    return null
                }
                val ip = obj.optString("ip", "").ifBlank { senderIp }.trim()
                if (ip.isBlank() || (localIp.isNotBlank() && ip == localIp)) return null
                val port = obj.optInt("port", SyncPairingTicket.DEFAULT_LAN_PORT)
                val name = obj.optString("name", "附近光羽手机").ifBlank { "附近光羽手机" }
                val ps = obj.optString("ps", "").trim()
                val pp = obj.optString("pp", "").trim()
                val p2pn = obj.optString("p2pn", "").trim()
                val p2pp = obj.optInt("p2pp", SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT)
                val bt = obj.optString("bt", "").trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
                val btn = obj.optString("btn", "").trim()
                val psm = obj.optInt("psm", 0).takeIf { it > 0 } ?: 0
                val ph = obj.optString("ph", "").trim()

                val channels = linkedSetOf(SyncTransportChannel.LAN_WIFI)
                if (ps.isNotBlank() || p2pn.isNotBlank()) channels += SyncTransportChannel.WIFI_DIRECT
                if (psm > 0 || bt.isNotBlank() || btn.isNotBlank()) channels += SyncTransportChannel.BLUETOOTH

                DiscoveredSyncPeer(
                    id = did.ifBlank { "lan_$ip:$port" },
                    deviceId = did,
                    displayName = name,
                    channel = SyncTransportChannel.LAN_WIFI,
                    availableChannels = channels,
                    hostAddress = ip,
                    port = port,
                    btAddress = bt,
                    btName = btn,
                    bleL2capPsm = psm,
                    p2pName = p2pn,
                    p2pSsid = ps,
                    p2pPass = pp,
                    p2pPort = p2pp,
                    pinHash = ph,
                    isLumaVerified = true,
                    detailHint = "光羽在线 · 局域网 ($ip)"
                )
            }.getOrNull()
        }
    }
}
