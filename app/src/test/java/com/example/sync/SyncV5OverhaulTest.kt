package com.example.sync

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import com.example.ai.ApiProfile
import com.example.ai.CloudModelPoolConfig
import com.example.ai.CloudPoolStrategy
import com.example.ai.ScenarioRouting
import com.example.data.LocalSecureStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SyncV5OverhaulTest {

    @Test
    fun pureKotlinQrDecoderRoundTripsFullMultiChannelTicketFromMatrixAndRotatedNoisyBitmaps() {
        val original = SyncPairingTicket(
            deviceId = "a1b2c3d4e5f60718",
            deviceName = "Xiaomi 15",
            hostIp = "192.168.31.88",
            port = 39482,
            pin = "482910",
            p2pSsid = "DIRECT-LM-XIAOMI",
            p2pPass = "LumaSync88",
            p2pPort = 39485,
            btAddress = "11:22:33:44:55:66",
            btName = "Xiaomi15",
            preferredTransport = SyncTransportChannel.LAN_WIFI,
            allowFallback = true
        )
        val uri = original.toUriString()
        val qr = LumaQrCodeGenerator.encode(uri)
        assertNotNull("QR matrix must encode multi-channel v2 URI", qr)

        // 1. Direct matrix decode
        val decodedDirect = LumaQrCodeDecoder.decodeMatrix(qr!!)
        assertEquals(uri, decodedDirect)

        // 2. Render to crisp Android Bitmap (with quiet zone) -> decode
        val crispBitmap = renderQrBitmap(qr, scale = 8, quietModules = 4)
        val decodedCrisp = LumaQrCodeDecoder.decodeBitmap(crispBitmap)
        assertEquals(uri, decodedCrisp)
        val parsedTicket = SyncPairingTicket.parseFromUriOrText(decodedCrisp!!)
        assertNotNull(parsedTicket)
        assertEquals("482910", parsedTicket!!.pin)
        assertEquals("DIRECT-LM-XIAOMI", parsedTicket.p2pSsid)
        assertEquals("LumaSync88", parsedTicket.p2pPass)
        assertEquals("11:22:33:44:55:66", parsedTicket.btAddress)

        // 3. Rotate 90° and 180° -> decoder must still locate finder patterns & decode
        val rotated90 = rotateBitmap(crispBitmap, 90f)
        assertEquals(uri, LumaQrCodeDecoder.decodeBitmap(rotated90))
        val rotated180 = rotateBitmap(crispBitmap, 180f)
        assertEquals(uri, LumaQrCodeDecoder.decodeBitmap(rotated180))

        // 4. Add realistic low-contrast lighting + minor dust speckles -> RS error correction recovers cleanly
        val noisyBitmap = renderQrBitmap(qr, scale = 8, quietModules = 4, darkColor = Color.rgb(38, 42, 48), lightColor = Color.rgb(230, 226, 218))
        // Corrupt a few interior pixels to exercise Reed-Solomon error correction
        for (k in 0 until 6) {
            noisyBitmap.setPixel(noisyBitmap.width / 2 + k * 8, noisyBitmap.height / 2, Color.rgb(230, 226, 218))
        }
        assertEquals(uri, LumaQrCodeDecoder.decodeBitmap(noisyBitmap))
    }

    @Test
    fun reedSolomonDecoderCorrectsMultipleCorruptedBytesInPlace() {
        val data = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x50, 0x60, 0x70, 0x80.toByte(), 0x90.toByte())
        val ecCount = 8 // Can correct up to 4 arbitrary byte errors
        val ec = computeRsEc(data, ecCount)
        val codeword = data + ec
        val original = codeword.copyOf()

        // Inject 4 distinct byte errors (maximum t = ecCount / 2)
        codeword[1] = (codeword[1].toInt() xor 0xAB).toByte()
        codeword[4] = (codeword[4].toInt() xor 0x55).toByte()
        codeword[7] = (codeword[7].toInt() xor 0xFF).toByte()
        codeword[12] = (codeword[12].toInt() xor 0x19).toByte()

        assertTrue("RS decoder must correct 4 errors with 8 EC bytes", LumaQrCodeDecoder.rsCorrectInPlace(codeword, ecCount))
        assertTrue("Corrected codeword must match original byte-for-byte", codeword.contentEquals(original))
    }

    @Test
    fun lanInterfaceFilterRejectsCellularVpnAndP2pAndPrefersWifiOrHotspot() {
        val mixed = listOf(
            "rmnet_data0" to "100.64.12.34",
            "ccmni0" to "10.22.33.44",
            "tun0" to "10.8.0.2",
            "p2p-wlan0-0" to "192.168.49.1",
            "wlan0" to "192.168.31.105"
        )
        assertEquals("192.168.31.105", NearFieldSyncEngine.selectBestLanIpv4(mixed))

        val cellularAndVpnOnly = listOf(
            "rmnet_data1" to "10.11.12.13",
            "tun0" to "172.16.0.5",
            "p2p-wlan0-0" to "192.168.49.1"
        )
        assertEquals("", NearFieldSyncEngine.selectBestLanIpv4(cellularAndVpnOnly))

        val hotspotOnly = listOf(
            "rmnet_data0" to "100.88.1.2",
            "swlan0" to "192.168.43.1"
        )
        assertEquals("192.168.43.1", NearFieldSyncEngine.selectBestLanIpv4(hotspotOnly))
    }

    @Test
    fun multiChannelLumaRadarDeduplicatesSamePhoneAndMatchesDirectSixDigitPin() {
        val deviceId = "device_xiaomi_15_ultra"
        val pin = "593827"
        val pinHash = SyncFingerprint.pinMatchToken(pin, deviceId)
        assertEquals(8, pinHash.length)

        val lanPeer = DiscoveredSyncPeer(
            id = "lan:$deviceId",
            deviceId = deviceId,
            displayName = "Xiaomi 15",
            channel = SyncTransportChannel.LAN_WIFI,
            availableChannels = setOf(SyncTransportChannel.LAN_WIFI),
            hostAddress = "192.168.31.99",
            port = 39482,
            pinHash = pinHash,
            isLumaVerified = true
        )
        val blePeer = DiscoveredSyncPeer(
            id = "ble:$deviceId",
            deviceId = deviceId,
            displayName = "Xiaomi 15",
            channel = SyncTransportChannel.BLUETOOTH,
            availableChannels = setOf(SyncTransportChannel.BLUETOOTH),
            btAddress = "AA:BB:CC:DD:EE:11",
            btName = "Xiaomi 15 BT",
            pinHash = pinHash,
            rssi = -42,
            isLumaVerified = true
        )
        val p2pPeer = DiscoveredSyncPeer(
            id = "p2p:$deviceId",
            deviceId = deviceId,
            displayName = "Xiaomi 15",
            channel = SyncTransportChannel.WIFI_DIRECT,
            availableChannels = setOf(SyncTransportChannel.WIFI_DIRECT),
            p2pSsid = "DIRECT-LM-X15",
            p2pPass = "Pass123456",
            pinHash = pinHash,
            isLumaVerified = true
        )

        var list = emptyList<DiscoveredSyncPeer>()
        list = DiscoveredSyncPeer.mergeIntoList(list, lanPeer)
        list = DiscoveredSyncPeer.mergeIntoList(list, blePeer)
        list = DiscoveredSyncPeer.mergeIntoList(list, p2pPeer)

        assertEquals("All 3 channels of the same phone must merge into ONE peer card", 1, list.size)
        val unified = list.first()
        assertEquals(
            setOf(SyncTransportChannel.LAN_WIFI, SyncTransportChannel.BLUETOOTH, SyncTransportChannel.WIFI_DIRECT),
            unified.availableChannels
        )
        assertEquals("192.168.31.99", unified.hostAddress)
        assertEquals("AA:BB:CC:DD:EE:11", unified.btAddress)
        assertEquals("DIRECT-LM-X15", unified.p2pSsid)

        // Direct 6-digit PIN matching via pinHash
        assertTrue(unified.matchesSixDigitPin("593827"))
        assertFalse(unified.matchesSixDigitPin("111111"))
    }

    @Test
    fun bleServiceDataAndGattMetadataNeverExposePlaintextPin() {
        val ticket = SyncPairingTicket(
            deviceId = "redmi_k80_pro_01",
            deviceName = "Redmi K80 Pro",
            hostIp = "192.168.1.55",
            port = 39482,
            pin = "774411",
            p2pSsid = "DIRECT-LM-K80",
            p2pPass = "SecPass99",
            btAddress = "12:34:56:78:9A:BC",
            btName = "RedmiK80"
        )
        val pinHash = SyncFingerprint.pinMatchToken(ticket.pin, ticket.deviceId)
        val compact = LumaBleDiscoveryEngine.encodeCompactServiceData(ticket.deviceId, pinHash, 0x07)
        val parsedCompact = LumaBleDiscoveryEngine.decodeCompactServiceData(compact)
        assertNotNull(parsedCompact)
        assertEquals(pinHash, parsedCompact!!.pinHashHex)
        assertEquals(0x07, parsedCompact.channelFlags)

        val gattJson = LumaBleDiscoveryEngine.encodeGattMetadataJson(ticket)
        assertFalse("GATT metadata must NEVER broadcast plaintext 6-digit PIN!", gattJson.contains("774411"))
        assertTrue("GATT metadata should contain non-reversible pinHash", gattJson.contains(pinHash))

        val parsedPeer = LumaBleDiscoveryEngine.parseGattMetadataJson(
            raw = gattJson,
            rssi = -44,
            fallbackPinHash = pinHash,
            localDeviceId = "other_device"
        )
        assertNotNull(parsedPeer)
        assertTrue(parsedPeer!!.isLumaVerified)
        assertTrue(parsedPeer.matchesSixDigitPin("774411"))
        assertFalse(parsedPeer.matchesSixDigitPin("000000"))
        assertEquals("192.168.1.55", parsedPeer.hostAddress)
        assertEquals("DIRECT-LM-K80", parsedPeer.p2pSsid)
    }

    @Test
    fun protocolV2WireChannelEncryptsApiKeysWithAes256GcmAndRejectsTampering() {
        val pin = "829104"
        val secretApiKey = "sk-live-super-secret-deepseek-99887766"
        val snapWithApi = SyncSnapshotPayload(
            protocolVersion = 2,
            deviceName = "Phone A",
            includeLedgerData = false,
            includeCategoriesAndTags = false,
            includeRulesAndMemory = false,
            includeApiProfiles = true,
            apiProfiles = listOf(
                SyncApiProfileDto(
                    id = "prof_deepseek",
                    name = "DeepSeek 官方",
                    baseUrl = "https://api.deepseek.com/v1",
                    modelName = "deepseek-chat",
                    models = listOf("deepseek-chat", "deepseek-reasoner"),
                    rawApiKey = secretApiKey
                )
            )
        )
        val wireCapture = ByteArrayOutputStream()
        val server = ServerSocket(0)
        val port = server.localPort
        val hostReceived = AtomicReference<SyncSnapshotPayload>()
        val hostEncrypted = AtomicReference(false)
        val hostErr = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)

        Thread {
            try {
                server.use { ss ->
                    ss.soTimeout = 5_000
                    ss.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
                        val (_, bytes) = ch.exchangeSnapshots(
                            localBytes = SyncPayloadCodec.encodeSnapshotGzip(SyncSnapshotPayload(deviceName = "Phone B")),
                            localDeviceName = "Phone B",
                            isHost = true,
                            localDeviceId = "host_e2ee_01"
                        )
                        hostEncrypted.set(ch.isSessionEncrypted)
                        hostReceived.set(SyncPayloadCodec.decodeSnapshotGzip(bytes))
                    }
                }
            } catch (t: Throwable) {
                hostErr.set(t)
            } finally {
                latch.countDown()
            }
        }.start()

        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            sock.soTimeout = 5_000
            val teeOut = object : FilterOutputStream(sock.getOutputStream()) {
                override fun write(b: Int) {
                    wireCapture.write(b)
                    out.write(b)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    wireCapture.write(b, off, len)
                    out.write(b, off, len)
                }
            }
            val ch = SyncFramedChannel(sock.getInputStream(), teeOut, pin)
            ch.exchangeSnapshots(
                localBytes = SyncPayloadCodec.encodeSnapshotGzip(snapWithApi),
                localDeviceName = "Phone A",
                isHost = false,
                localDeviceId = "client_e2ee_02"
            )
            assertTrue("Client channel must negotiate AES-256-GCM", ch.isSessionEncrypted)
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(null, hostErr.get())
        assertTrue("Host channel must negotiate AES-256-GCM", hostEncrypted.get())

        val wireString = String(wireCapture.toByteArray(), Charsets.ISO_8859_1)
        assertFalse("Raw secret API key MUST NOT appear on wire", wireString.contains(secretApiKey))
        assertFalse("BaseURL MUST NOT appear in plaintext on wire", wireString.contains("api.deepseek.com"))
        assertTrue("Wire frame must contain LGC2 AES-GCM marker", wireString.contains("LGC2"))

        val received = hostReceived.get()
        assertNotNull(received)
        assertTrue(received.includeApiProfiles)
        assertEquals(1, received.apiProfiles.size)
        assertEquals(secretApiKey, received.apiProfiles.first().rawApiKey)
    }

    @Test
    fun p2pApiProfileSyncDiffsDeduplicatesAndReEncryptsUnderReceivingKeystore() = runBlocking {
        val localExisting = SyncApiProfileDto(
            id = "p_same",
            name = "OpenAI 中转",
            baseUrl = "https://relay.example.com/v1/",
            modelName = "gpt-4o",
            models = listOf("gpt-4o"),
            rawApiKey = "sk-old-11112222"
        )
        val localIdentical = SyncApiProfileDto(
            id = "p_identical",
            name = "智谱 GLM",
            baseUrl = "https://open.bigmodel.cn/api/paas/v4",
            modelName = "glm-4.5v",
            models = listOf("glm-4.5v"),
            rawApiKey = "zhipu-key-99990000"
        )

        val remoteUpdated = SyncApiProfileDto(
            id = "remote_id_1",
            name = "OpenAI 中转",
            baseUrl = "https://relay.example.com/v1",
            modelName = "gpt-4.1",
            models = listOf("gpt-4.1", "gpt-4o"),
            rawApiKey = "sk-new-99998888"
        )
        val remoteNew = SyncApiProfileDto(
            id = "remote_id_2",
            name = "DeepSeek 直连",
            baseUrl = "https://api.deepseek.com/v1",
            modelName = "deepseek-chat",
            models = listOf("deepseek-chat", "deepseek-reasoner"),
            rawApiKey = "sk-ds-1234567890"
        )

        val localSnap = SyncSnapshotPayload(
            deviceName = "Phone B",
            includeLedgerData = false,
            includeApiProfiles = false,
            apiProfiles = listOf(localExisting, localIdentical)
        )
        val remoteSnap = SyncSnapshotPayload(
            deviceName = "Phone A",
            includeLedgerData = true,
            ledgers = listOf(SyncLedgerDto("不应导入的账本", 0xFF000000, "book", "CNY", false)),
            includeApiProfiles = true,
            apiProfiles = listOf(localIdentical, remoteUpdated, remoteNew),
            apiRouting = ScenarioRouting(
                advisorProfileId = ApiProfile.cloudModelRouteId("remote_id_2", "deepseek-chat"),
                batchParseProfileId = ApiProfile.cloudModelRouteId("remote_id_1", "gpt-4.1")
            ),
            cloudModelPool = CloudModelPoolConfig(
                enabled = true,
                strategy = CloudPoolStrategy.FAILOVER,
                routeIds = listOf(
                    ApiProfile.cloudModelRouteId("remote_id_2", "deepseek-chat"),
                    ApiProfile.cloudModelRouteId("remote_id_1", "gpt-4.1")
                )
            )
        )

        // API-only scope on receiving phone must ignore unrelated remote ledgers while still diffing incoming APIs!
        val diff = SyncDiffEngine.computeDiff(
            local = localSnap,
            remote = remoteSnap,
            transportLabel = "测试加密直连",
            scope = SyncScopeOptions.apiOnly()
        )
        assertEquals("API-only scope must not import remote ledgers", 0, diff.newLedgers.size)
        assertEquals("Identical API profile must be deduplicated & skipped", 1, diff.duplicateApiProfileCount)
        assertEquals(1, diff.newApiProfileCount)
        assertEquals(1, diff.updateApiProfileCount)
        assertEquals("sk-d••••7890", remoteNew.maskedApiKey)

        // Persist through LocalSecureStore -> verify local Keystore re-encryption & routing ID remap
        val store = LocalSecureStore(RuntimeEnvironment.getApplication())
        store.saveCustomProfile(
            ApiProfile(
                id = localExisting.id,
                name = localExisting.name,
                engineType = com.example.ai.AiEngineType.CUSTOM_CLOUD_API,
                baseUrl = localExisting.baseUrl,
                modelName = localExisting.modelName,
                models = localExisting.models
            ),
            rawApiKeyInput = localExisting.rawApiKey
        )

        val (added, updated) = store.mergeSyncedApiProfiles(
            diffs = diff.apiProfileDiffs,
            incomingRouting = diff.incomingApiRouting,
            incomingPool = diff.incomingCloudModelPool,
            applyRoutingAndPool = true
        )
        assertEquals(1, added)
        assertEquals(1, updated)

        val exportedAfter = store.exportCustomApiProfilesForEncryptedSync()
        val mergedRelay = exportedAfter.firstOrNull { it.id == "p_same" }
        assertNotNull(mergedRelay)
        assertEquals("sk-new-99998888", mergedRelay!!.rawApiKey)
        assertTrue(mergedRelay.effectiveModels.containsAll(listOf("gpt-4o", "gpt-4.1")))

        val addedDs = exportedAfter.firstOrNull { it.baseUrl.contains("deepseek.com") }
        assertNotNull(addedDs)
        assertEquals("sk-ds-1234567890", addedDs!!.rawApiKey)

        val prefsAfter = store.getPreferencesOnce()
        assertEquals(
            ApiProfile.cloudModelRouteId("p_same", "gpt-4.1"),
            prefsAfter.routing.batchParseProfileId
        )
        assertTrue(prefsAfter.cloudModelPool.enabled)
        assertTrue(prefsAfter.cloudModelPool.routeIds.contains(ApiProfile.cloudModelRouteId("p_same", "gpt-4.1")))
    }

    @Test
    fun protocolV3DirectEcdhHandshakeEncryptsWithoutPinAndProducesMatchingFourDigitSas() {
        val secretApiKey = "sk-ecdh-direct-secret-key-2026"
        val snapWithApi = SyncSnapshotPayload(
            protocolVersion = 2,
            deviceName = "Redmi K80",
            includeLedgerData = false,
            includeApiProfiles = true,
            apiProfiles = listOf(
                SyncApiProfileDto(
                    id = "prof_ecdh",
                    name = "直连加密节点",
                    baseUrl = "https://api.example.com/v1",
                    modelName = "gpt-4o-mini",
                    models = listOf("gpt-4o-mini"),
                    rawApiKey = secretApiKey
                )
            )
        )
        val wireCapture = ByteArrayOutputStream()
        val server = ServerSocket(0)
        val port = server.localPort
        val hostSas = AtomicReference<String>()
        val clientSas = AtomicReference<String>()
        val hostReceived = AtomicReference<SyncSnapshotPayload>()
        val hostEncrypted = AtomicReference(false)
        val hostErr = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)

        Thread {
            try {
                server.use { ss ->
                    ss.soTimeout = 5_000
                    ss.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), sessionPin = "")
                        val peer = ch.readClientHello()
                        assertTrue("Host must detect Direct ECDH hello", peer.isDirectEcdh)
                        assertEquals("client_ecdh_02", peer.deviceId)
                        val sas = ch.hostCompleteEcdhKeyAgreement(
                            localDeviceId = "host_ecdh_01",
                            localDeviceName = "Xiaomi 15 Host"
                        )
                        assertEquals(4, sas.length)
                        hostSas.set(sas)
                        ch.hostSendEcdhApproved()
                        val bytes = ch.hostExchangeSnapshotAfterHello(
                            localBytes = SyncPayloadCodec.encodeSnapshotGzip(SyncSnapshotPayload(deviceName = "Xiaomi 15 Host"))
                        )
                        hostEncrypted.set(ch.isSessionEncrypted)
                        hostReceived.set(SyncPayloadCodec.decodeSnapshotGzip(bytes))
                    }
                }
            } catch (t: Throwable) {
                hostErr.set(t)
            } finally {
                latch.countDown()
            }
        }.start()

        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            sock.soTimeout = 5_000
            val teeOut = object : FilterOutputStream(sock.getOutputStream()) {
                override fun write(b: Int) {
                    wireCapture.write(b)
                    out.write(b)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    wireCapture.write(b, off, len)
                    out.write(b, off, len)
                }
            }
            val ch = SyncFramedChannel(sock.getInputStream(), teeOut, sessionPin = "")
            val hostPeer = ch.clientDirectEcdhHandshakeAndAwaitApproval(
                localDeviceId = "client_ecdh_02",
                localDeviceName = "Redmi K80",
                onVerificationCodeReady = { code, _ -> clientSas.set(code) }
            )
            assertEquals("host_ecdh_01", hostPeer.deviceId)
            ch.clientExchangeSnapshotAfterHello(
                localBytes = SyncPayloadCodec.encodeSnapshotGzip(snapWithApi)
            )
            assertTrue("Direct ECDH client must negotiate AES-256-GCM", ch.isSessionEncrypted)
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(null, hostErr.get())
        assertTrue("Direct ECDH host must negotiate AES-256-GCM", hostEncrypted.get())
        assertNotNull(hostSas.get())
        assertEquals("Both phones MUST derive identical 4-digit ECDH SAS code", hostSas.get(), clientSas.get())

        val wireString = String(wireCapture.toByteArray(), Charsets.ISO_8859_1)
        assertFalse("Raw API key MUST NOT leak in plaintext over Direct ECDH", wireString.contains(secretApiKey))
        assertTrue("Direct ECDH frame must carry LGC2 AES-GCM header", wireString.contains("LGC2"))
        assertEquals(secretApiKey, hostReceived.get().apiProfiles.first().rawApiKey)
    }

    @Test
    fun bleL2capPsmTicketAndGattMetadataRoundTripWithoutClassicMac() {
        val qrOrNfcTicket = SyncPairingTicket(
            deviceId = "hyperos_l2cap_01",
            deviceName = "Xiaomi 15 Pro",
            hostIp = "",
            port = 0,
            pin = "482910",
            btAddress = "",
            btName = "Xiaomi15Pro",
            bleAddress = "64:A2:F9:11:22:33",
            bleL2capPsm = 145,
            preferredTransport = SyncTransportChannel.BLUETOOTH
        )
        assertTrue("BLE L2CAP ticket must support BLUETOOTH even without Classic MAC", qrOrNfcTicket.supportsChannel(SyncTransportChannel.BLUETOOTH))
        assertTrue(qrOrNfcTicket.hasAnyEndpoint())
        assertFalse(qrOrNfcTicket.isDirectEcdhTicket)

        val uri = qrOrNfcTicket.toUriString()
        val parsed = SyncPairingTicket.parseFromUriOrText(uri)
        assertNotNull(parsed)
        assertEquals(145, parsed!!.bleL2capPsm)
        assertEquals("64:A2:F9:11:22:33", parsed.bleAddress)
        assertTrue(parsed.supportsChannel(SyncTransportChannel.BLUETOOTH))

        val gattJson = LumaBleDiscoveryEngine.encodeGattMetadataJson(qrOrNfcTicket)
        val peer = LumaBleDiscoveryEngine.parseGattMetadataJson(
            raw = gattJson,
            rssi = -46,
            fallbackPinHash = "",
            localDeviceId = "other_phone",
            bleAddress = "64:A2:F9:11:22:33"
        )
        assertNotNull(peer)
        assertEquals(145, peer!!.bleL2capPsm)
        assertEquals("64:A2:F9:11:22:33", peer.bleAddress)
        assertTrue(SyncTransportChannel.BLUETOOTH in peer.availableChannels)

        val directTicket = peer.toPairingTicket(pin = "", preferredChannel = SyncTransportChannel.BLUETOOTH)
        assertEquals(145, directTicket.bleL2capPsm)
        assertEquals("64:A2:F9:11:22:33", directTicket.bleAddress)
        assertTrue(directTicket.supportsChannel(SyncTransportChannel.BLUETOOTH))
        assertTrue(directTicket.isDirectEcdhTicket)

        // Verify 12-byte BLE ScanResponse ServiceData carries l2capPsm directly (zero GATT needed!)
        val pinHash = SyncFingerprint.pinMatchToken(qrOrNfcTicket.pin, qrOrNfcTicket.deviceId)
        val svcData = LumaBleDiscoveryEngine.encodeCompactServiceData(
            deviceId = qrOrNfcTicket.deviceId,
            pinHash = pinHash,
            channelFlags = 0x04,
            l2capPsm = 145
        )
        assertEquals(12, svcData.size)
        val parsedSvc = LumaBleDiscoveryEngine.decodeCompactServiceData(svcData)
        assertNotNull(parsedSvc)
        assertEquals(145, parsedSvc!!.l2capPsm)

        // Verify LAN UDP Beacon also carries BLE L2CAP PSM for cross-channel fallback
        val udpRaw = String(NearFieldSyncEngine.encodeUdpBeaconPayload(qrOrNfcTicket.copy(hostIp = "192.168.31.10", port = 39482)), Charsets.UTF_8)
        val udpPeer = NearFieldSyncEngine.parseUdpBeaconPacket(udpRaw, "192.168.31.10", "192.168.31.20", "other_phone")
        assertNotNull(udpPeer)
        assertEquals(145, udpPeer!!.bleL2capPsm)
        assertTrue(SyncTransportChannel.BLUETOOTH in udpPeer.availableChannels)
    }

    @Test
    fun smartTaggingEngineAutoAppliesMealTagsByTimeAndRespectsExplicitMealOrGrocery() {
        fun timeAt(hour: Int, minute: Int): Long {
            val cal = java.util.Calendar.getInstance()
            cal.set(2026, java.util.Calendar.DECEMBER, 15, hour, minute, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }

        assertEquals("早餐", com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(timeAt(7, 30)))
        assertEquals("早餐", com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(timeAt(10, 29)))
        assertEquals("午餐", com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(timeAt(10, 30)))
        assertEquals("午餐", com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(timeAt(15, 59)))
        assertEquals("晚餐", com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(timeAt(16, 0)))
        assertEquals("晚餐", com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(timeAt(19, 45)))
        assertEquals("晚餐", com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(timeAt(1, 15)))

        // Generic food bill without explicit time word -> picks meal tag from timestamp
        val lunchTags = com.example.ai.SmartTaggingEngine.inferTags(
            rawText = "沙县小吃 18元",
            categoryId = "food",
            type = "EXPENSE",
            timestampMillis = timeAt(12, 15)
        )
        assertTrue("Expected 午餐 in $lunchTags", "午餐" in lunchTags)

        val breakfastBlankNote = com.example.ai.SmartTaggingEngine.inferTags(
            rawText = "",
            categoryId = "food",
            type = "EXPENSE",
            timestampMillis = timeAt(8, 10)
        )
        assertTrue("Expected 早餐 in $breakfastBlankNote", "早餐" in breakfastBlankNote)

        // Explicit meal word ("昨晚吃火锅") recorded next morning at 08:00 -> keeps 晚餐, never adds 早餐!
        val explicitDinnerAtMorning = com.example.ai.SmartTaggingEngine.inferTags(
            rawText = "昨晚吃火锅 128元",
            categoryId = "food",
            type = "EXPENSE",
            timestampMillis = timeAt(8, 0)
        )
        assertTrue("晚餐" in explicitDinnerAtMorning)
        assertFalse("早餐" in explicitDinnerAtMorning)

        // Grocery-only bill -> must NOT auto-attach meal tag
        val groceryTags = com.example.ai.SmartTaggingEngine.inferTags(
            rawText = "叮咚买菜 45元",
            categoryId = "food",
            type = "EXPENSE",
            timestampMillis = timeAt(12, 0)
        )
        assertTrue("买菜" in groceryTags)
        assertFalse("午餐" in groceryTags)
    }

    private fun renderQrBitmap(
        qr: LumaQrCodeGenerator.QrMatrix,
        scale: Int,
        quietModules: Int,
        darkColor: Int = Color.BLACK,
        lightColor: Int = Color.WHITE
    ): Bitmap {
        val totalModules = qr.size + quietModules * 2
        val dim = totalModules * scale
        val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(lightColor)
        for (my in 0 until qr.size) {
            for (mx in 0 until qr.size) {
                if (qr.get(mx, my)) {
                    val x0 = (mx + quietModules) * scale
                    val y0 = (my + quietModules) * scale
                    for (dy in 0 until scale) {
                        for (dx in 0 until scale) {
                            bmp.setPixel(x0 + dx, y0 + dy, darkColor)
                        }
                    }
                }
            }
        }
        return bmp
    }

    private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap {
        val w = src.width
        val h = src.height
        val deg = ((degrees.toInt() % 360) + 360) % 360
        val outW = if (deg == 90 || deg == 270) h else w
        val outH = if (deg == 90 || deg == 270) w else h
        val dst = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val p = src.getPixel(x, y)
                when (deg) {
                    90 -> dst.setPixel(h - 1 - y, x, p)
                    180 -> dst.setPixel(w - 1 - x, h - 1 - y, p)
                    270 -> dst.setPixel(y, w - 1 - x, p)
                    else -> dst.setPixel(x, y, p)
                }
            }
        }
        return dst
    }

    private fun computeRsEc(data: ByteArray, ecCount: Int): ByteArray {
        val exp = IntArray(512)
        val log = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if (x >= 256) x = x xor 0x11D
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
        fun mul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]

        var gen = intArrayOf(1)
        for (i in 0 until ecCount) {
            val next = IntArray(gen.size + 1)
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor mul(gen[j], exp[i])
            }
            gen = next
        }
        val rem = IntArray(ecCount)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecCount - 1)
            rem[ecCount - 1] = 0
            for (j in 0 until ecCount) {
                rem[j] = rem[j] xor mul(gen[j + 1], factor)
            }
        }
        return ByteArray(ecCount) { rem[it].toByte() }
    }
}
