package com.example.sync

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
import android.net.NetworkInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

@Immutable
data class DiscoveredSyncPeer(
    val id: String,
    val displayName: String,
    val transport: SyncTransportMode,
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
    val transportLabel: String,
    private val closeable: Closeable
) : Closeable {
    override fun close() {
        runCatching { closeable.close() }
    }
}

/**
 * Multi-transport near-field engine unifying:
 *  1. LAN Wi-Fi (NSD `_lumasync._tcp.` auto-discovery + high-speed TCP Socket)
 *  2. Wi-Fi Direct (`WifiP2pManager` routerless P2P group negotiation + TCP Socket)
 *  3. Bluetooth Classic RFCOMM (100% offline fallback outdoors)
 */
class NearFieldSyncEngine(private val context: Context) {

    private var lanServerSocket: ServerSocket? = null
    private var nsdManager: NsdManager? = null
    private var nsdRegListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null

    private var p2pManager: WifiP2pManager? = null
    private var p2pChannel: WifiP2pManager.Channel? = null
    private var p2pReceiver: BroadcastReceiver? = null
    private var p2pServerSocket: ServerSocket? = null

    private var btServerSocket: BluetoothServerSocket? = null
    private var btDiscoveryReceiver: BroadcastReceiver? = null

    // ---------------- 1. LAN Wi-Fi (NSD + TCP) ----------------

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

    fun startLanHostServer(
        preferredPort: Int = SyncPairingTicket.DEFAULT_LAN_PORT,
        deviceName: String,
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): Int {
        stopLanHost()
        val server = try {
            ServerSocket(preferredPort)
        } catch (_: Exception) {
            ServerSocket(0)
        }
        lanServerSocket = server
        val boundPort = server.localPort
        registerNsdService(deviceName, boundPort)

        Thread({
            try {
                while (!server.isClosed) {
                    val client = server.accept()
                    client.tcpNoDelay = true
                    client.soTimeout = 25_000
                    val peerIp = client.inetAddress?.hostAddress.orEmpty()
                    onClientConnected(
                        SyncStreamConnection(
                            inputStream = client.getInputStream(),
                            outputStream = client.getOutputStream(),
                            peerLabel = peerIp.ifBlank { "局域网设备" },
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
        transportLabel: String = "Wi-Fi 局域网高速通道"
    ): SyncStreamConnection = withContext(Dispatchers.IO) {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(hostIp, port), 8_000)
        socket.soTimeout = 25_000
        SyncStreamConnection(
            inputStream = socket.getInputStream(),
            outputStream = socket.getOutputStream(),
            peerLabel = peerLabel.ifBlank { hostIp },
            transportLabel = transportLabel,
            closeable = socket
        )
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
                                    transport = SyncTransportMode.LAN_WIFI,
                                    hostAddress = ip,
                                    port = info.port,
                                    detailHint = "$ip:${info.port}"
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
    }

    fun stopLanHost() {
        nsdRegListener?.let { l ->
            runCatching { nsdManager?.unregisterService(l) }
        }
        nsdRegListener = null
        runCatching { lanServerSocket?.close() }
        lanServerSocket = null
    }

    // ---------------- 2. Wi-Fi Direct (Routerless Wi-Fi P2P) ----------------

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
            @Suppress("DEPRECATION")
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        runCatching {
                            mgr.requestPeers(ch) { peerList ->
                                val mapped = peerList.deviceList.map { dev: WifiP2pDevice ->
                                    DiscoveredSyncPeer(
                                        id = "p2p_${dev.deviceAddress}",
                                        displayName = dev.deviceName.ifBlank { "Wi-Fi 直连设备" },
                                        transport = SyncTransportMode.WIFI_DIRECT,
                                        p2pDeviceAddress = dev.deviceAddress,
                                        detailHint = when (dev.status) {
                                            WifiP2pDevice.CONNECTED -> "已连接"
                                            WifiP2pDevice.INVITED -> "邀请中"
                                            WifiP2pDevice.AVAILABLE -> "可直连"
                                            else -> "附近设备"
                                        }
                                    )
                                }
                                onPeersUpdated(mapped)
                            }
                        }
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        val netInfo = intent.getParcelableExtra<NetworkInfo>(WifiP2pManager.EXTRA_NETWORK_INFO)
                        if (netInfo?.isConnected == true) {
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
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }

        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onStatusMessage("正在搜索附近 Wi-Fi 直连设备…")
            }
            override fun onFailure(reason: Int) {
                onStatusMessage("Wi-Fi 直连搜索受限（请确认已打开系统 Wi-Fi，错误码 $reason）")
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
                onResult(true, "已发送 Wi-Fi 直连邀请，等待对端同意…")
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
        val server = ServerSocket(SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT)
        p2pServerSocket = server
        Thread({
            try {
                val client = server.accept()
                client.tcpNoDelay = true
                client.soTimeout = 25_000
                onClientConnected(
                    SyncStreamConnection(
                        inputStream = client.getInputStream(),
                        outputStream = client.getOutputStream(),
                        peerLabel = "Wi-Fi 直连手机",
                        transportLabel = "Wi-Fi 直连点对点通道",
                        closeable = client
                    )
                )
            } catch (e: Exception) {
                if (!server.isClosed) onError("Wi-Fi 直连服务端中断：${e.message}")
            }
        }, "LumaP2pHostAccept").start()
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

    // ---------------- 3. Bluetooth Classic RFCOMM (Offline Fallback) ----------------

    private fun bluetoothAdapter(): BluetoothAdapter? {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter
    }

    @SuppressLint("MissingPermission")
    fun listBondedBluetoothPeers(): List<DiscoveredSyncPeer> {
        val adapter = bluetoothAdapter() ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty().map { dev ->
                DiscoveredSyncPeer(
                    id = "bt_${dev.address}",
                    displayName = dev.name.orEmpty().ifBlank { "已配对蓝牙手机" },
                    transport = SyncTransportMode.BLUETOOTH,
                    btAddress = dev.address,
                    detailHint = "已配对 · ${dev.address}"
                )
            }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothDiscovery(onPeerFound: (DiscoveredSyncPeer) -> Unit) {
        stopBluetoothDiscovery()
        val adapter = bluetoothAdapter() ?: return
        if (!adapter.isEnabled) return

        val receiver = object : BroadcastReceiver() {
            @Suppress("DEPRECATION")
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == BluetoothDevice.ACTION_FOUND) {
                    val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    } ?: return
                    val name = dev.name.orEmpty()
                    if (name.isBlank()) return
                    onPeerFound(
                        DiscoveredSyncPeer(
                            id = "bt_${dev.address}",
                            displayName = name,
                            transport = SyncTransportMode.BLUETOOTH,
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
        runCatching { bluetoothAdapter()?.cancelDiscovery() }
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothHostServer(
        onClientConnected: (SyncStreamConnection) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        stopBluetoothHost()
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            onError("请先开启系统蓝牙")
            return false
        }
        return try {
            val server = adapter.listenUsingRfcommWithServiceRecord(
                SyncPairingTicket.BT_SERVICE_NAME,
                UUID.fromString(SyncPairingTicket.BT_SERVICE_UUID)
            )
            btServerSocket = server
            Thread({
                try {
                    val socket: BluetoothSocket = server.accept()
                    onClientConnected(
                        SyncStreamConnection(
                            inputStream = socket.inputStream,
                            outputStream = socket.outputStream,
                            peerLabel = socket.remoteDevice?.name.orEmpty().ifBlank { "蓝牙手机" },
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

    @SuppressLint("MissingPermission")
    suspend fun connectBluetoothPeer(btAddress: String, peerLabel: String): SyncStreamConnection =
        withContext(Dispatchers.IO) {
            val adapter = bluetoothAdapter() ?: throw IllegalStateException("设备不支持蓝牙")
            if (!adapter.isEnabled) throw IllegalStateException("请先打开系统蓝牙")
            runCatching { adapter.cancelDiscovery() }
            val device = adapter.getRemoteDevice(btAddress)
            val socket = device.createRfcommSocketToServiceRecord(
                UUID.fromString(SyncPairingTicket.BT_SERVICE_UUID)
            )
            socket.connect()
            SyncStreamConnection(
                inputStream = socket.inputStream,
                outputStream = socket.outputStream,
                peerLabel = peerLabel.ifBlank { device.name.orEmpty().ifBlank { btAddress } },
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
    }

    companion object {
        private const val TAG = "NearFieldSyncEngine"
        private const val NSD_SERVICE_TYPE = "_lumasync._tcp."
    }
}
