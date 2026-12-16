package com.example.sync

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Exclusive LumaLedger BLE Discovery, GATT Endpoint Metadata, and Ultra-Close Proximity ("磁吸碰一碰") Engine.
 *
 * Solves THREE real-device problems simultaneously:
 *  1. Zero Junk Bluetooth Devices: Scans strictly with `ScanFilter.setServiceUuid(LUMA_BLE_SERVICE_UUID)`,
 *     so ONLY nearby phones actively running LumaLedger Sync appear (zero headphones, watches, cars, sensors).
 *  2. Zero Duplicate / Random-MAC Failures: Reads the peer's stable `deviceId`, real Bluetooth Classic name/MAC,
 *     LAN IP/Port, Wi-Fi Direct SSID/Passphrase, and `pinHash` via a 150ms unauthenticated GATT read (zero pairing
 *     popup, and NEVER exposes plaintext PIN!).
 *  3. HyperOS / OEM eSE-Proof "碰一碰" Proximity Trigger: Tracks consecutive high-RSSI packets (`RSSI >= -48 dBm`,
 *     i.e. phones touching back-to-back < 4cm apart) and fires `onUltraCloseProximity` even if the OEM's hardware
 *     transit card intercepts 13.56MHz NFC!
 */
class LumaBleDiscoveryEngine(private val context: Context) {

    @Volatile
    private var hostMetadataBytes: ByteArray = ByteArray(0)
    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var advertiseCallback: AdvertiseCallback? = null

    private var scanner: BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null
    private val isScanning = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var powerSaveStepDownRunnable: Runnable? = null

    // Cache GATT-resolved peers keyed by BLE MAC (and live BluetoothDevice handles for direct BLE L2CAP CoC)
    private val resolvedByMac = ConcurrentHashMap<String, Pair<String, DiscoveredSyncPeer>>()
    private val cachedDevicesByDid = ConcurrentHashMap<String, BluetoothDevice>()
    private val cachedDevicesByMac = ConcurrentHashMap<String, BluetoothDevice>()
    private val pendingGattMacs = ConcurrentHashMap.newKeySet<String>()
    private val closeProximityHits = ConcurrentHashMap<String, Pair<Long, Int>>()
    private val lastProximityTriggerMs = ConcurrentHashMap<String, Long>()

    fun getCachedBluetoothDevice(deviceId: String, bleAddress: String): BluetoothDevice? {
        val cleanDid = deviceId.trim()
        if (cleanDid.isNotBlank()) {
            cachedDevicesByDid[cleanDid]?.let { return it }
        }
        val cleanMac = bleAddress.trim()
        if (cleanMac.isNotBlank()) {
            cachedDevicesByMac[cleanMac]?.let { return it }
        }
        return null
    }

    private fun bluetoothManager(): BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private fun bluetoothAdapter(): BluetoothAdapter? = bluetoothManager()?.adapter

    fun hasBleScanPermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBleAdvertisePermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    /**
     * Starts Luma-exclusive BLE Advertisement + GATT Endpoint Server while Hosting.
     * Note: Plaintext `pin` is NEVER put into BLE advertising or GATT — only `pinHash` is exposed!
     */
    @SuppressLint("MissingPermission")
    fun startHostAdvertisingAndGatt(ticket: SyncPairingTicket): Boolean {
        stopHostAdvertisingAndGatt()
        val adapter = bluetoothAdapter() ?: return false
        if (!adapter.isEnabled || !hasBleAdvertisePermission()) return false

        updateHostTicketMetadata(ticket)

        // 1. Start GATT Server serving full multi-channel endpoint JSON (long-read offset supported!)
        val mgr = bluetoothManager() ?: return false
        val serverCallback = object : BluetoothGattServerCallback() {
            override fun onCharacteristicReadRequest(
                device: BluetoothDevice,
                requestId: Int,
                offset: Int,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid == CHAR_ENDPOINT_UUID) {
                    val data = hostMetadataBytes
                    if (offset >= data.size) {
                        runCatching {
                            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, ByteArray(0))
                        }
                    } else {
                        val slice = data.copyOfRange(offset, data.size)
                        runCatching {
                            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
                        }
                    }
                } else {
                    runCatching {
                        gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null)
                    }
                }
            }
        }

        val server = runCatching { mgr.openGattServer(context, serverCallback) }.getOrNull()
        if (server != null) {
            val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            val char = BluetoothGattCharacteristic(
                CHAR_ENDPOINT_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
            service.addCharacteristic(char)
            runCatching { server.addService(service) }
            gattServer = server
        }

        // 2. Start BLE Advertising with Luma's exclusive 128-bit Service UUID + 10-byte Service Data
        val adv = runCatching { adapter.bluetoothLeAdvertiser }.getOrNull() ?: return false
        advertiser = adv
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        val advData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(SERVICE_PARCEL_UUID)
            .build()

        val pinHash = SyncFingerprint.pinMatchToken(ticket.pin, ticket.deviceId)
        val serviceDataBytes = encodeCompactServiceData(
            deviceId = ticket.deviceId,
            pinHash = pinHash,
            channelFlags = computeChannelFlags(ticket),
            l2capPsm = ticket.bleL2capPsm
        )
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceData(SERVICE_DATA_PARCEL_UUID, serviceDataBytes)
            .build()

        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                Log.d(TAG, "Luma BLE Host advertising active (did=${ticket.deviceId.take(6)}, ph=$pinHash)")
            }

            override fun onStartFailure(errorCode: Int) {
                Log.w(TAG, "Luma BLE advertise failed code=$errorCode")
            }
        }
        advertiseCallback = cb
        return runCatching {
            adv.startAdvertising(settings, advData, scanResponse, cb)
            true
        }.getOrDefault(false)
    }

    fun updateHostTicketMetadata(ticket: SyncPairingTicket) {
        hostMetadataBytes = encodeGattMetadataJson(ticket).toByteArray(Charsets.UTF_8)
    }

    @SuppressLint("MissingPermission")
    fun stopHostAdvertisingAndGatt() {
        advertiseCallback?.let { cb ->
            runCatching { advertiser?.stopAdvertising(cb) }
        }
        advertiseCallback = null
        advertiser = null
        runCatching { gattServer?.close() }
        gattServer = null
        hostMetadataBytes = ByteArray(0)
    }

    /**
     * Starts exclusive Luma-only BLE scanning.
     * - Emits deduplicated [DiscoveredSyncPeer] via [onPeerDiscovered].
     * - Emits [onUltraCloseProximity] when a Luma Host is physically touched back-to-back (`RSSI >= -48 dBm`).
     */
    @SuppressLint("MissingPermission")
    fun startScanning(
        localDeviceId: String,
        onPeerDiscovered: (DiscoveredSyncPeer) -> Unit,
        onUltraCloseProximity: (DiscoveredSyncPeer) -> Unit
    ): Boolean {
        stopScanning()
        val adapter = bluetoothAdapter() ?: return false
        if (!adapter.isEnabled || !hasBleScanPermission()) return false
        val leScanner = runCatching { adapter.bluetoothLeScanner }.getOrNull() ?: return false
        scanner = leScanner
        resolvedByMac.clear()
        pendingGattMacs.clear()
        closeProximityHits.clear()

        val localDidHashHex = SyncFingerprint.bytesToHex(SyncFingerprint.deviceIdHash4Bytes(localDeviceId))
        val filter = ScanFilter.Builder()
            .setServiceUuid(SERVICE_PARCEL_UUID)
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result, localDeviceId, localDidHashHex, onPeerDiscovered, onUltraCloseProximity)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach {
                    handleScanResult(it, localDeviceId, localDidHashHex, onPeerDiscovered, onUltraCloseProximity)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "Luma BLE scan failed code=$errorCode")
            }
        }
        scanCallback = cb
        return runCatching {
            leScanner.startScan(listOf(filter), settings, cb)
            isScanning.set(true)
            // Battery optimization: step down from LOW_LATENCY to BALANCED after 12s while keeping discovery live
            val stepDown = Runnable {
                if (isScanning.get() && scanCallback === cb) {
                    runCatching {
                        leScanner.stopScan(cb)
                        val balanced = ScanSettings.Builder()
                            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
                            .build()
                        leScanner.startScan(listOf(filter), balanced, cb)
                    }
                }
            }
            powerSaveStepDownRunnable = stepDown
            mainHandler.postDelayed(stepDown, 12_000L)
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(
        result: ScanResult,
        localDeviceId: String,
        localDidHashHex: String,
        onPeerDiscovered: (DiscoveredSyncPeer) -> Unit,
        onUltraCloseProximity: (DiscoveredSyncPeer) -> Unit
    ) {
        val device = result.device ?: return
        val mac = device.address ?: return
        cachedDevicesByMac[mac] = device
        val rssi = result.rssi
        val record = result.scanRecord
        val serviceData = record?.getServiceData(SERVICE_DATA_PARCEL_UUID)
        val parsedSvc = serviceData?.let { decodeCompactServiceData(it) }
        if (parsedSvc != null && parsedSvc.didHashHex.equals(localDidHashHex, ignoreCase = true)) {
            return // Ignore own loopback if any
        }
        val advPinHash = parsedSvc?.pinHashHex.orEmpty()
        val advPsm = parsedSvc?.l2capPsm ?: 0

        val cached = resolvedByMac[mac]
        if (cached != null && (advPinHash.isBlank() || cached.first == advPinHash)) {
            val updated = cached.second.copy(
                bleAddress = mac,
                bleL2capPsm = if (advPsm > 0) advPsm else cached.second.bleL2capPsm,
                availableChannels = if (advPsm > 0) {
                    cached.second.availableChannels + SyncTransportChannel.BLUETOOTH
                } else {
                    cached.second.availableChannels
                },
                rssi = rssi,
                lastSeenMs = System.currentTimeMillis()
            )
            resolvedByMac[mac] = cached.first to updated
            if (updated.deviceId.isNotBlank()) cachedDevicesByDid[updated.deviceId] = device
            onPeerDiscovered(updated)
            checkUltraCloseProximity(updated, rssi, onUltraCloseProximity)
            return
        }

        // Fetch full endpoint metadata once via fast BLE GATT read (no pairing prompt!)
        if (!pendingGattMacs.add(mac)) return
        readEndpointFromGatt(
            device = device,
            rssi = rssi,
            fallbackPinHash = advPinHash,
            localDeviceId = localDeviceId,
            onResolved = { peer ->
                pendingGattMacs.remove(mac)
                if (peer != null) {
                    val effectivePsm = if (peer.bleL2capPsm > 0) peer.bleL2capPsm else advPsm
                    val withBle = peer.copy(
                        bleAddress = mac,
                        bleL2capPsm = effectivePsm,
                        availableChannels = if (effectivePsm > 0) {
                            peer.availableChannels + SyncTransportChannel.BLUETOOTH
                        } else {
                            peer.availableChannels
                        }
                    )
                    resolvedByMac[mac] = (withBle.pinHash.ifBlank { advPinHash }) to withBle
                    if (withBle.deviceId.isNotBlank()) cachedDevicesByDid[withBle.deviceId] = device
                    onPeerDiscovered(withBle)
                    checkUltraCloseProximity(withBle, rssi, onUltraCloseProximity)
                }
            }
        )
    }

    /**
     * Fast targeted BLE lookup (typically ~100ms, ZERO GATT round-trip!) that obtains the Host's
     * fresh live BLE RPA [BluetoothDevice] and dynamic BLE L2CAP PSM directly from Luma's 12-byte
     * BLE ScanResponse Service Data. Works seamlessly even when the user connected via QR, NFC,
     * LAN discovery, or after Android rotated the Host's BLE Resolvable Private Address!
     */
    @SuppressLint("MissingPermission")
    suspend fun locateLiveBleHostDevice(
        targetDeviceId: String,
        knownPsm: Int = 0,
        timeoutMs: Long = 4_200L
    ): Pair<BluetoothDevice, Int>? {
        val adapter = bluetoothAdapter() ?: return null
        if (!adapter.isEnabled || !hasBleScanPermission()) return null
        val leScanner = runCatching { adapter.bluetoothLeScanner }.getOrNull() ?: return null
        val targetDidHash = targetDeviceId.trim().takeIf { it.isNotBlank() }?.let {
            SyncFingerprint.bytesToHex(SyncFingerprint.deviceIdHash4Bytes(it))
        }

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Pair<BluetoothDevice, Int>?> { cont ->
                val done = AtomicBoolean(false)
                var cbRef: ScanCallback? = null
                fun cleanup() {
                    cbRef?.let { c -> runCatching { leScanner.stopScan(c) } }
                    cbRef = null
                }

                val cb = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        if (done.get()) return
                        val dev = result.device ?: return
                        val svcData = result.scanRecord?.getServiceData(SERVICE_DATA_PARCEL_UUID)
                        val parsed = svcData?.let { decodeCompactServiceData(it) }
                        val didMatches = targetDidHash == null ||
                            parsed == null ||
                            parsed.didHashHex.equals(targetDidHash, ignoreCase = true)
                        if (!didMatches) return

                        val resolvedPsm = when {
                            (parsed?.l2capPsm ?: 0) > 0 -> parsed!!.l2capPsm
                            knownPsm > 0 -> knownPsm
                            else -> 0
                        }
                        if (resolvedPsm <= 0) return

                        if (done.compareAndSet(false, true)) {
                            cleanup()
                            val mac = dev.address.orEmpty()
                            if (mac.isNotBlank()) cachedDevicesByMac[mac] = dev
                            if (targetDeviceId.isNotBlank()) cachedDevicesByDid[targetDeviceId.trim()] = dev
                            if (cont.isActive) cont.resume(dev to resolvedPsm)
                        }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        if (done.compareAndSet(false, true)) {
                            cleanup()
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                cbRef = cb
                cont.invokeOnCancellation { cleanup() }
                val filter = ScanFilter.Builder().setServiceUuid(SERVICE_PARCEL_UUID).build()
                val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
                runCatching {
                    leScanner.startScan(listOf(filter), settings, cb)
                }.onFailure {
                    if (done.compareAndSet(false, true) && cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private fun checkUltraCloseProximity(
        peer: DiscoveredSyncPeer,
        rssi: Int,
        onUltraCloseProximity: (DiscoveredSyncPeer) -> Unit
    ) {
        if (rssi < ULTRA_CLOSE_RSSI_THRESHOLD) return
        val key = peer.deviceId.ifBlank { peer.id }
        val now = System.currentTimeMillis()
        val lastFired = lastProximityTriggerMs[key] ?: 0L
        if (now - lastFired < PROXIMITY_COOLDOWN_MS) return

        val prev = closeProximityHits[key]
        val hits = if (prev != null && now - prev.first <= 2_200L) prev.second + 1 else 1
        closeProximityHits[key] = now to hits
        if (hits >= 2) {
            closeProximityHits.remove(key)
            lastProximityTriggerMs[key] = now
            onUltraCloseProximity(peer)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readEndpointFromGatt(
        device: BluetoothDevice,
        rssi: Int,
        fallbackPinHash: String,
        localDeviceId: String,
        onResolved: (DiscoveredSyncPeer?) -> Unit
    ) {
        val completed = AtomicBoolean(false)
        val servicesStarted = AtomicBoolean(false)
        val bleMac = device.address.orEmpty()
        var gattRef: BluetoothGatt? = null
        var timeoutRunnable: Runnable? = null
        var mtuFallbackRunnable: Runnable? = null

        fun finish(gatt: BluetoothGatt?, peer: DiscoveredSyncPeer?) {
            if (completed.compareAndSet(false, true)) {
                timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                mtuFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                runCatching { (gatt ?: gattRef)?.disconnect() }
                runCatching { (gatt ?: gattRef)?.close() }
                gattRef = null
                onResolved(peer)
            }
        }

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finish(gatt, null)
                    return
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    val requested = runCatching { gatt.requestMtu(247) }.getOrDefault(false)
                    if (!requested) {
                        if (servicesStarted.compareAndSet(false, true)) {
                            runCatching { gatt.discoverServices() }.onFailure { finish(gatt, null) }
                        }
                    } else {
                        // HyperOS/Qualcomm guard: if onMtuChanged stalls, proceed to discoverServices after 650ms
                        val fallback = Runnable {
                            if (!completed.get() && servicesStarted.compareAndSet(false, true)) {
                                runCatching { gatt.discoverServices() }.onFailure { finish(gatt, null) }
                            }
                        }
                        mtuFallbackRunnable = fallback
                        mainHandler.postDelayed(fallback, 650L)
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    finish(gatt, null)
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                mtuFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                if (servicesStarted.compareAndSet(false, true)) {
                    runCatching { gatt.discoverServices() }.onFailure { finish(gatt, null) }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finish(gatt, null)
                    return
                }
                val svc = gatt.getService(SERVICE_UUID)
                val ch = svc?.getCharacteristic(CHAR_ENDPOINT_UUID)
                if (ch == null) {
                    finish(gatt, null)
                    return
                }
                runCatching { gatt.readCharacteristic(ch) }.onFailure { finish(gatt, null) }
            }

            @Deprecated("Used on API < 33")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    @Suppress("DEPRECATION")
                    val bytes = characteristic.value ?: ByteArray(0)
                    finish(gatt, parseGattMetadataJson(String(bytes, Charsets.UTF_8), rssi, fallbackPinHash, localDeviceId, bleMac))
                } else {
                    finish(gatt, null)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    finish(gatt, parseGattMetadataJson(String(value, Charsets.UTF_8), rssi, fallbackPinHash, localDeviceId, bleMac))
                } else {
                    finish(gatt, null)
                }
            }
        }

        val timeout = Runnable { finish(gattRef, null) }
        timeoutRunnable = timeout
        mainHandler.postDelayed(timeout, 3_500L)

        try {
            gattRef = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, false, gattCallback)
            }
        } catch (e: Exception) {
            Log.d(TAG, "GATT connect failed: ${e.message}")
            finish(null, null)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        powerSaveStepDownRunnable?.let { mainHandler.removeCallbacks(it) }
        powerSaveStepDownRunnable = null
        if (isScanning.getAndSet(false)) {
            scanCallback?.let { cb ->
                runCatching { scanner?.stopScan(cb) }
            }
        }
        scanCallback = null
        scanner = null
        pendingGattMacs.clear()
        closeProximityHits.clear()
    }

    fun stopAll() {
        stopScanning()
        stopHostAdvertisingAndGatt()
    }

    data class CompactServiceData(
        val version: Int,
        val channelFlags: Int,
        val didHashHex: String,
        val pinHashHex: String,
        val l2capPsm: Int = 0
    )

    companion object {
        private const val TAG = "LumaBleDiscovery"
        private const val ULTRA_CLOSE_RSSI_THRESHOLD = -48
        private const val PROXIMITY_COOLDOWN_MS = 4_500L

        val SERVICE_UUID: UUID = UUID.fromString("9a7b4f00-4c55-4d41-5359-4e4300000001")
        val CHAR_ENDPOINT_UUID: UUID = UUID.fromString("9a7b4f00-4c55-4d41-5359-4e4300000002")
        val SERVICE_PARCEL_UUID: ParcelUuid = ParcelUuid(SERVICE_UUID)
        // Compact 16-bit Service Data UUID so scanResponse fits easily inside 31-byte BLE packet limit!
        val SERVICE_DATA_PARCEL_UUID: ParcelUuid = ParcelUuid.fromString("00004C4D-0000-1000-8000-00805F9B34FB")

        private const val FLAG_LAN = 1
        private const val FLAG_P2P = 2
        private const val FLAG_BT = 4

        private fun computeChannelFlags(ticket: SyncPairingTicket): Int {
            var flags = 0
            if (ticket.hostIp.isNotBlank()) flags = flags or FLAG_LAN
            if (ticket.p2pSsid.isNotBlank() || ticket.p2pName.isNotBlank()) flags = flags or FLAG_P2P
            if (ticket.bleL2capPsm > 0 || SyncPairingTicket.isValidHardwareMac(ticket.btAddress) || ticket.btName.isNotBlank()) {
                flags = flags or FLAG_BT
            }
            return flags
        }

        fun encodeCompactServiceData(
            deviceId: String,
            pinHash: String,
            channelFlags: Int,
            l2capPsm: Int = 0
        ): ByteArray {
            val out = ByteArrayOutputStream(12)
            out.write(2) // protocol version 2 (backward compatible with 10-byte v1)
            out.write(channelFlags and 0xFF)
            out.write(SyncFingerprint.deviceIdHash4Bytes(deviceId))
            out.write(SyncFingerprint.hexTo4Bytes(pinHash))
            val safePsm = l2capPsm.coerceIn(0, 0xFFFF)
            out.write((safePsm ushr 8) and 0xFF)
            out.write(safePsm and 0xFF)
            return out.toByteArray()
        }

        fun decodeCompactServiceData(bytes: ByteArray): CompactServiceData? {
            if (bytes.size < 10) return null
            val psm = if (bytes.size >= 12) {
                ((bytes[10].toInt() and 0xFF) shl 8) or (bytes[11].toInt() and 0xFF)
            } else {
                0
            }
            return CompactServiceData(
                version = bytes[0].toInt() and 0xFF,
                channelFlags = bytes[1].toInt() and 0xFF,
                didHashHex = SyncFingerprint.bytesToHex(bytes, 2, 4),
                pinHashHex = SyncFingerprint.bytesToHex(bytes, 6, 4),
                l2capPsm = psm
            )
        }

        fun encodeGattMetadataJson(ticket: SyncPairingTicket): String = JSONObject().apply {
            put("v", 3)
            put("did", ticket.deviceId.take(24))
            put("name", ticket.deviceName.take(24))
            put("ph", SyncFingerprint.pinMatchToken(ticket.pin, ticket.deviceId))
            if (ticket.hostIp.isNotBlank()) {
                put("ip", ticket.hostIp)
                put("port", ticket.port)
            }
            if (ticket.p2pSsid.isNotBlank() && ticket.p2pPass.isNotBlank()) {
                put("ps", ticket.p2pSsid.take(36))
                put("pp", ticket.p2pPass.take(32))
            }
            if (ticket.p2pName.isNotBlank()) put("p2pn", ticket.p2pName.take(24))
            if (ticket.p2pPort != SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT) put("p2pp", ticket.p2pPort)
            if (SyncPairingTicket.isValidHardwareMac(ticket.btAddress)) put("bt", ticket.btAddress)
            if (ticket.btName.isNotBlank()) put("btn", ticket.btName.take(24))
            if (ticket.bleL2capPsm > 0) put("psm", ticket.bleL2capPsm)
            put("pref", when (ticket.preferredTransport) {
                SyncTransportChannel.LAN_WIFI -> "LAN"
                SyncTransportChannel.WIFI_DIRECT -> "P2P"
                SyncTransportChannel.BLUETOOTH -> "BT"
            })
        }.toString()

        fun parseGattMetadataJson(
            raw: String,
            rssi: Int,
            fallbackPinHash: String,
            localDeviceId: String,
            bleAddress: String = ""
        ): DiscoveredSyncPeer? {
            if (!raw.trimStart().startsWith("{")) return null
            return runCatching {
                val obj = JSONObject(raw)
                val did = obj.optString("did", "").trim()
                if (did.isNotBlank() && did.equals(localDeviceId, ignoreCase = true)) return null
                val name = obj.optString("name", "附近光羽手机").ifBlank { "附近光羽手机" }
                val ip = obj.optString("ip", "").trim()
                val port = obj.optInt("port", SyncPairingTicket.DEFAULT_LAN_PORT)
                val ps = obj.optString("ps", "").trim()
                val pp = obj.optString("pp", "").trim()
                val p2pn = obj.optString("p2pn", "").trim()
                val p2pp = obj.optInt("p2pp", SyncPairingTicket.DEFAULT_WIFI_DIRECT_PORT)
                val bt = obj.optString("bt", "").trim().takeIf { SyncPairingTicket.isValidHardwareMac(it) }.orEmpty()
                val btn = obj.optString("btn", "").trim()
                val psm = obj.optInt("psm", 0).coerceAtLeast(0)
                val ph = obj.optString("ph", "").trim().ifBlank { fallbackPinHash }

                val channels = linkedSetOf<SyncTransportChannel>()
                if (ip.isNotBlank()) channels += SyncTransportChannel.LAN_WIFI
                if (ps.isNotBlank() || p2pn.isNotBlank()) channels += SyncTransportChannel.WIFI_DIRECT
                channels += SyncTransportChannel.BLUETOOTH

                val preferred = SyncTransportChannel.fromCode(obj.optString("pref", ""))
                val bestChannel = if (preferred in channels) preferred else channels.first()
                DiscoveredSyncPeer(
                    id = did.ifBlank { "ble_${SyncFingerprint.normalizeKey(name)}" },
                    deviceId = did,
                    displayName = name,
                    channel = bestChannel,
                    availableChannels = channels,
                    hostAddress = ip,
                    port = port,
                    btAddress = bt,
                    btName = btn.ifBlank { name },
                    bleAddress = bleAddress,
                    bleL2capPsm = psm,
                    p2pName = p2pn,
                    p2pSsid = ps,
                    p2pPass = pp,
                    p2pPort = p2pp,
                    pinHash = ph,
                    rssi = rssi,
                    isLumaVerified = true,
                    detailHint = buildChannelSummaryHint(channels, ip, rssi)
                )
            }.getOrNull()
        }

        private fun buildChannelSummaryHint(
            channels: Set<SyncTransportChannel>,
            ip: String,
            rssi: Int
        ): String {
            val chNames = channels.joinToString(" · ") { it.shortLabel }
            val dist = if (rssi >= ULTRA_CLOSE_RSSI_THRESHOLD) "极近贴靠" else "附近光羽手机"
            return if (ip.isNotBlank()) "$dist · $chNames ($ip)" else "$dist · $chNames"
        }
    }
}
