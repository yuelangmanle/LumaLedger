package com.example.sync

import com.example.ai.CustomLocalRule
import com.example.ai.LearnedCorrectionRule
import com.example.data.CustomCategorySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DualPhoneSyncEngineTest {

    @Test
    fun multiChannelPairingTicketRoundTripAndOpticalTags() {
        val original = SyncPairingTicket(
            deviceId = "a1b2c3d4e5f60718",
            deviceName = "Xiaomi 15 Ultra",
            hostIp = "192.168.31.88",
            port = 39482,
            pin = "482910",
            p2pAddress = "aa:bb:cc:dd:ee:01",
            p2pName = "Xiaomi15-P2P",
            p2pPort = 39485,
            btAddress = "11:22:33:44:55:66",
            btName = "Xiaomi 15 BT",
            preferredTransport = SyncTransportChannel.WIFI_DIRECT,
            allowFallback = true
        )
        val uri = original.toUriString()
        val parsedUri = SyncPairingTicket.parseFromUriOrText(uri)
        assertNotNull(parsedUri)
        assertEquals("a1b2c3d4e5f60718", parsedUri!!.deviceId)
        assertEquals("Xiaomi 15 Ultra", parsedUri.deviceName)
        assertEquals("192.168.31.88", parsedUri.hostIp)
        assertEquals(39482, parsedUri.port)
        assertEquals("482910", parsedUri.pin)
        assertEquals("aa:bb:cc:dd:ee:01", parsedUri.p2pAddress)
        assertEquals("Xiaomi15-P2P", parsedUri.p2pName)
        assertEquals(39485, parsedUri.p2pPort)
        assertEquals("11:22:33:44:55:66", parsedUri.btAddress)
        assertEquals("Xiaomi 15 BT", parsedUri.btName)
        assertEquals(SyncTransportChannel.WIFI_DIRECT, parsedUri.preferredTransport)
        assertTrue(parsedUri.allowFallback)
        assertTrue(parsedUri.supportsChannel(SyncTransportChannel.LAN_WIFI))
        assertTrue(parsedUri.supportsChannel(SyncTransportChannel.WIFI_DIRECT))
        assertTrue(parsedUri.supportsChannel(SyncTransportChannel.BLUETOOTH))

        // Optical LAN tag
        val opticalLan = original.toCompactOpticalTag()
        assertEquals("LUMA 192.168.31.88:39482 #482910", opticalLan)
        val parsedLan = SyncPairingTicket.parseFromUriOrText("识别结果：\n$opticalLan\n其他文字")
        assertNotNull(parsedLan)
        assertEquals("192.168.31.88", parsedLan!!.hostIp)
        assertEquals("482910", parsedLan.pin)

        // Optical Bluetooth & Wi-Fi Direct tags
        val parsedBt = SyncPairingTicket.parseFromUriOrText("LUMA BT:Pixel9Pro #654321")
        assertNotNull(parsedBt)
        assertEquals("Pixel9Pro", parsedBt!!.btName)
        assertEquals("654321", parsedBt.pin)
        assertEquals(SyncTransportChannel.BLUETOOTH, parsedBt.preferredTransport)

        val parsedP2p = SyncPairingTicket.parseFromUriOrText("LUMA P2P:FindX8 #112233")
        assertNotNull(parsedP2p)
        assertEquals("FindX8", parsedP2p!!.p2pName)
        assertEquals("112233", parsedP2p.pin)
        assertEquals(SyncTransportChannel.WIFI_DIRECT, parsedP2p.preferredTransport)
    }

    @Test
    fun qrCodeGeneratorProducesValidMatrixForMultiChannelTicket() {
        val uri = SyncPairingTicket(
            deviceId = "deadbeef12345678",
            deviceName = "Pixel 9 Pro",
            hostIp = "192.168.1.42",
            port = 39482,
            pin = "905312",
            btName = "Pixel9Pro",
            preferredTransport = SyncTransportChannel.LAN_WIFI,
            allowFallback = true
        ).toUriString()

        val matrix = LumaQrCodeGenerator.encode(uri)
        assertNotNull("QR matrix should encode v2 multi-channel pairing URI", matrix)
        val qr = matrix!!
        assertTrue("QR dimension must be >= 21 and 4*v+17", qr.size >= 21 && (qr.size - 17) % 4 == 0)
        assertTrue(qr.get(0, 0))
        assertTrue(qr.get(6, 0))
        assertTrue(qr.get(0, 6))
        assertTrue(qr.get(3, 3))
        assertTrue(qr.get(qr.size - 1, 0))
        assertTrue(qr.get(0, qr.size - 1))
    }

    @Test
    fun trustedDeviceMergesSameDeviceAcrossLanWifiDirectAndBluetooth() {
        // Day 1: Connect over LAN Wi-Fi
        val afterLan = TrustedSyncDevice.mergeIntoList(
            existing = emptyList(),
            incomingId = "dev_xiaomi_15_abc",
            incomingName = "Xiaomi 15",
            channel = SyncTransportChannel.LAN_WIFI,
            lanIp = "192.168.31.10",
            lanPort = 39482,
            nowMs = 1_000L
        )
        assertEquals(1, afterLan.size)
        assertEquals(1, afterLan.first().syncCount)
        assertEquals(listOf("LAN_WIFI"), afterLan.first().usedChannels)

        // Day 2: Same phone connects via Bluetooth offline -> MUST merge into ONE record
        val afterBt = TrustedSyncDevice.mergeIntoList(
            existing = afterLan,
            incomingId = "dev_xiaomi_15_abc",
            incomingName = "Xiaomi 15 Pro",
            channel = SyncTransportChannel.BLUETOOTH,
            btName = "Xiaomi15BT",
            btAddress = "AA:BB:CC:11:22:33",
            nowMs = 2_000L
        )
        assertEquals(1, afterBt.size)
        assertEquals(2, afterBt.first().syncCount)
        assertEquals("192.168.31.10", afterBt.first().lastLanIp)
        assertEquals("Xiaomi15BT", afterBt.first().lastBtName)
        assertEquals(listOf("LAN_WIFI", "BLUETOOTH"), afterBt.first().usedChannels)

        // Day 3: Same phone connects via Wi-Fi Direct -> STILL ONE record with all 3 channels
        val afterP2p = TrustedSyncDevice.mergeIntoList(
            existing = afterBt,
            incomingId = "dev_xiaomi_15_abc",
            incomingName = "Xiaomi 15 Pro",
            channel = SyncTransportChannel.WIFI_DIRECT,
            p2pName = "DIRECT-Xiaomi15",
            p2pAddress = "02:AA:BB:CC:DD:EE",
            nowMs = 3_000L
        )
        assertEquals(1, afterP2p.size)
        assertEquals(3, afterP2p.first().syncCount)
        assertEquals(listOf("LAN_WIFI", "BLUETOOTH", "WIFI_DIRECT"), afterP2p.first().usedChannels)

        // Serialization round-trip
        val json = TrustedSyncDevice.serializeList(afterP2p)
        val restored = TrustedSyncDevice.deserializeList(json)
        assertEquals(1, restored.size)
        assertEquals(afterP2p.first(), restored.first())
    }

    @Test
    fun realLoopbackSocketBidirectionalExchangeAndDeduplication() {
        val pin = "739204"
        val baseTs = 1_733_700_000_000L
        val sharedTx = makeTx("EXPENSE", 42.0, baseTs, "food", "微信零钱", "瑞幸生椰拿铁")
        val phoneAOnly = makeTx("EXPENSE", 99.0, baseTs + 300_000L, "shopping", "支付宝", "盒马买菜")
        val phoneBOnly = makeTx("INCOME", 1800.0, baseTs + 600_000L, "salary", "招商银行", "兼职收入")

        val snapA = SyncSnapshotPayload(
            deviceName = "Phone A",
            ledgers = listOf(SyncLedgerDto("日常账本", 0xFF1F2430, "book", "CNY", true)),
            accounts = listOf(
                SyncAccountDto("微信零钱", "WECHAT", 500.0, 0xFF22A06B, "wallet", false),
                SyncAccountDto("支付宝", "ALIPAY", 800.0, 0xFF1677FF, "wallet", false)
            ),
            transactions = listOf(sharedTx, phoneAOnly)
        )
        val snapB = SyncSnapshotPayload(
            deviceName = "Phone B",
            ledgers = listOf(SyncLedgerDto("日常账本", 0xFF1F2430, "book", "CNY", true)),
            accounts = listOf(
                SyncAccountDto("微信零钱", "WECHAT", 500.0, 0xFF22A06B, "wallet", false),
                SyncAccountDto("招商银行", "BANK", 6000.0, 0xFFCC3333, "bank", false)
            ),
            transactions = listOf(sharedTx, phoneBOnly)
        )

        val server = ServerSocket(0)
        val port = server.localPort
        val hostReceived = AtomicReference<Pair<SyncFramedChannel.PeerHelloInfo, SyncSnapshotPayload>>()
        val hostError = AtomicReference<Throwable>()
        val doneLatch = CountDownLatch(1)

        val hostThread = Thread {
            try {
                server.use { ss ->
                    ss.soTimeout = 5_000
                    ss.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
                        val (peerHello, remoteBytes) = ch.exchangeSnapshots(
                            localBytes = SyncPayloadCodec.encodeSnapshotGzip(snapA),
                            localDeviceName = "Phone A",
                            isHost = true,
                            localDeviceId = "device_id_aaa111"
                        )
                        hostReceived.set(peerHello to SyncPayloadCodec.decodeSnapshotGzip(remoteBytes))
                    }
                }
            } catch (t: Throwable) {
                hostError.set(t)
            } finally {
                doneLatch.countDown()
            }
        }
        hostThread.start()

        val clientReceived = Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            sock.soTimeout = 5_000
            val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
            val (peerHello, remoteBytes) = ch.exchangeSnapshots(
                localBytes = SyncPayloadCodec.encodeSnapshotGzip(snapB),
                localDeviceName = "Phone B",
                isHost = false,
                localDeviceId = "device_id_bbb222"
            )
            peerHello to SyncPayloadCodec.decodeSnapshotGzip(remoteBytes)
        }

        assertTrue("Host exchange thread must finish cleanly", doneLatch.await(5, TimeUnit.SECONDS))
        assertEquals(null, hostError.get())

        val (hostPeerInfo, hostRemoteSnap) = hostReceived.get()
        assertEquals("device_id_bbb222", hostPeerInfo.deviceId)
        assertEquals("Phone B", hostPeerInfo.deviceName)
        assertEquals("device_id_aaa111", clientReceived.first.deviceId)
        assertEquals("Phone A", clientReceived.first.deviceName)

        // Verify symmetric dedup on both sides over real exchanged payloads
        val diffOnA = SyncDiffEngine.computeDiff(snapA, hostRemoteSnap, "LAN Loopback", SyncScopeOptions())
        assertEquals(1, diffOnA.exactDuplicateTxCount)
        assertEquals(1, diffOnA.newTransactions.size)
        assertEquals(1800.0, diffOnA.newTransactions.first().amountCny, 0.001)

        val diffOnB = SyncDiffEngine.computeDiff(snapB, clientReceived.second, "LAN Loopback", SyncScopeOptions())
        assertEquals(1, diffOnB.exactDuplicateTxCount)
        assertEquals(1, diffOnB.newTransactions.size)
        assertEquals(99.0, diffOnB.newTransactions.first().amountCny, 0.001)
    }

    @Test
    fun realLoopbackSocketRejectsWrongPinImmediately() {
        val server = ServerSocket(0)
        val port = server.localPort
        val hostException = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)

        Thread {
            try {
                server.use { ss ->
                    ss.soTimeout = 5_000
                    ss.accept().use { sock ->
                        val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), "111222")
                        ch.readClientHello()
                    }
                }
            } catch (t: Throwable) {
                hostException.set(t)
            } finally {
                latch.countDown()
            }
        }.start()

        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            sock.soTimeout = 3_000
            val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), "999888")
            try {
                ch.clientSendHelloAndAwaitReply("client_1", "BadPinPhone")
            } catch (_: Exception) {
                // Expected either SecurityException or EOF after host closes socket
            }
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertTrue(
            "Host must throw SecurityException on mismatched 6-digit PIN",
            hostException.get() is SecurityException
        )
    }

    @Test
    fun realLoopbackZeroLeakStrangerRejectionSendsZeroLedgerBytes() {
        val pin = "556677"
        val server = ServerSocket(0)
        val port = server.localPort
        val hostSentSnapshot = AtomicReference(false)
        val latch = CountDownLatch(1)

        Thread {
            try {
                server.use { ss ->
                    ss.soTimeout = 5_000
                    ss.accept().use { sock ->
                        val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
                        val peerHello = ch.readClientHello()
                        val isTrusted = peerHello.deviceId == "trusted_only_id"
                        if (!isTrusted) {
                            ch.sendRejected("对端开启了「仅限已信任设备」保护，已拦截陌生连接")
                        } else {
                            hostSentSnapshot.set(true)
                        }
                    }
                }
            } finally {
                latch.countDown()
            }
        }.start()

        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            sock.soTimeout = 3_000
            val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
            try {
                ch.clientSendHelloAndAwaitReply("stranger_999999", "Unknown Phone")
                fail("Stranger client MUST receive SecurityException from FRAME_REJECTED")
            } catch (se: SecurityException) {
                assertTrue(se.message.orEmpty().contains("仅限已信任设备"))
            }
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertFalse("Host must NEVER transmit snapshot bytes to rejected stranger", hostSentSnapshot.get())
    }

    @Test
    fun failoverChainAndDeadPortAutomaticFallbackSucceeds() {
        // 1. Verify deterministic failover priority chains
        assertEquals(
            listOf(SyncTransportChannel.LAN_WIFI, SyncTransportChannel.WIFI_DIRECT, SyncTransportChannel.BLUETOOTH),
            SyncTransportChannel.LAN_WIFI.buildFailoverChain(allowFallback = true)
        )
        assertEquals(
            listOf(SyncTransportChannel.BLUETOOTH),
            SyncTransportChannel.BLUETOOTH.buildFailoverChain(allowFallback = false)
        )

        // 2. Real socket failover: closed port #1 fails immediately -> automatic fallback to live port #2 succeeds!
        val deadPort = ServerSocket(0).use { it.localPort } // Closed immediately -> guaranteed connection refused
        val liveServer = ServerSocket(0)
        val livePort = liveServer.localPort
        val pin = "246810"
        val payload = SyncPayloadCodec.encodeSnapshotGzip(SyncSnapshotPayload(deviceName = "Fallback Host"))
        val latch = CountDownLatch(1)

        Thread {
            try {
                liveServer.use { ss ->
                    ss.soTimeout = 5_000
                    ss.accept().use { sock ->
                        val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
                        ch.exchangeSnapshots(payload, "Fallback Host", isHost = true, localDeviceId = "host_fb_1")
                    }
                }
            } finally {
                latch.countDown()
            }
        }.start()

        val candidatePorts = listOf(deadPort, livePort)
        var connectedPort = -1
        var remoteHostName = ""
        for (p in candidatePorts) {
            try {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", p), 800)
                    sock.soTimeout = 4_000
                    val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
                    val (peer, bytes) = ch.exchangeSnapshots(payload, "Client Phone", isHost = false, localDeviceId = "cli_fb_1")
                    connectedPort = p
                    remoteHostName = SyncPayloadCodec.decodeSnapshotGzip(bytes).deviceName
                    assertEquals("host_fb_1", peer.deviceId)
                }
                break
            } catch (_: Exception) {
                // Expected on deadPort; automatically falls over to livePort
            }
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals("Client must automatically fail over from dead port to live fallback port", livePort, connectedPort)
        assertEquals("Fallback Host", remoteHostName)
    }

    @Test
    fun diffEngineDeduplicatesExactAndFuzzyTransactionsAndComputesAccountDeltas() {
        val baseTs = 1_733_700_000_000L

        val txExactLocal = makeTx(
            type = "EXPENSE", amount = 38.50, ts = baseTs,
            categoryId = "food", accountName = "微信零钱", note = "星巴克拿铁"
        )
        val txFuzzyLocal = makeTx(
            type = "EXPENSE", amount = 62.00, ts = baseTs + 600_000L,
            categoryId = "food", accountName = "支付宝", note = "麦当劳双人套餐"
        )
        val txLocalOnly = makeTx(
            type = "INCOME", amount = 500.00, ts = baseTs + 1_200_000L,
            categoryId = "salary", accountName = "招商银行", note = "报销打款"
        )

        val localSnapshot = SyncSnapshotPayload(
            deviceName = "Phone A",
            ledgers = listOf(SyncLedgerDto("日常账本", 0xFF1F2430, "book", "CNY", true)),
            accounts = listOf(
                SyncAccountDto("微信零钱", "WECHAT", 1000.0, 0xFF22A06B, "wallet", false),
                SyncAccountDto("支付宝", "ALIPAY", 2000.0, 0xFF1677FF, "wallet", false)
            ),
            transactions = listOf(txExactLocal, txFuzzyLocal, txLocalOnly),
            customCategories = listOf(CustomCategorySpec("custom_1", "咖啡豆", "EXPENSE", "coffee", 0xFF8B5E3C)),
            customTags = listOf("加班餐")
        )

        val txExactRemote = txExactLocal.copy()
        val txFuzzyRemote = makeTx(
            type = "EXPENSE", amount = 62.00, ts = baseTs + 645_000L,
            categoryId = "food", accountName = "支付宝", note = "麦当劳"
        )
        val txNewOnExisting = makeTx(
            type = "EXPENSE", amount = 128.00, ts = baseTs + 2_400_000L,
            categoryId = "shopping", accountName = "微信零钱", note = "山姆会员店采购"
        )
        val txNewOnPeerAccount = makeTx(
            type = "EXPENSE", amount = 250.00, ts = baseTs + 3_000_000L,
            categoryId = "transport", accountName = "信用卡A", note = "高铁票"
        )

        val remoteSnapshot = SyncSnapshotPayload(
            deviceName = "Phone B",
            ledgers = listOf(
                SyncLedgerDto("日常账本", 0xFF1F2430, "book", "CNY", true),
                SyncLedgerDto("旅行账本", 0xFF3E68A8, "flight", "CNY", false)
            ),
            accounts = listOf(
                SyncAccountDto("微信零钱", "WECHAT", 872.0, 0xFF22A06B, "wallet", false),
                SyncAccountDto("信用卡A", "CREDIT_CARD", 250.0, 0xFFD9534F, "credit_card", true)
            ),
            transactions = listOf(txExactRemote, txFuzzyRemote, txNewOnExisting, txNewOnPeerAccount),
            customCategories = listOf(
                CustomCategorySpec("custom_1", "咖啡豆", "EXPENSE", "coffee", 0xFF8B5E3C),
                CustomCategorySpec("custom_2", "露营装备", "EXPENSE", "star", 0xFF2F855A)
            ),
            customTags = listOf("加班餐", "差旅"),
            customRules = listOf(
                CustomLocalRule(
                    id = "r_1",
                    name = "山姆超市",
                    keywords = listOf("山姆"),
                    targetType = "EXPENSE",
                    targetCategoryId = "shopping"
                )
            ),
            learnedRules = listOf(
                LearnedCorrectionRule(
                    pattern = "瑞幸",
                    preferredType = "EXPENSE",
                    preferredCategoryId = "coffee"
                )
            )
        )

        val diff = SyncDiffEngine.computeDiff(
            local = localSnapshot,
            remote = remoteSnapshot,
            transportLabel = "测试通道",
            scope = SyncScopeOptions(includeCategoriesAndTags = true, includeRulesAndMemory = true)
        )

        assertEquals(1, diff.exactDuplicateTxCount)
        assertEquals(1, diff.fuzzyDuplicateTxCount)
        assertEquals(2, diff.newTransactions.size)
        assertEquals(1, diff.peerExpectedNewTxCount)
        assertEquals(1, diff.newLedgers.size)
        assertEquals("旅行账本", diff.newLedgers.first().name)
        assertEquals(1, diff.newAccounts.size)
        assertEquals("信用卡A", diff.newAccounts.first().name)
        assertEquals(1, diff.mergedExistingAccountCount)

        val wechatDiff = diff.accountDiffs.first { it.accountName == "微信零钱" }
        assertEquals(-128.0, wechatDiff.incrementalDeltaCny, 0.001)
        assertEquals(1, wechatDiff.newTxCount)

        assertEquals(1, diff.newCustomCategories.size)
        assertEquals("露营装备", diff.newCustomCategories.first().name)
        assertEquals(listOf("差旅"), diff.newCustomTags)
        assertEquals(1, diff.newCustomRules.size)
        assertEquals(1, diff.newLearnedRules.size)

        val coreOnlyDiff = SyncDiffEngine.computeDiff(
            local = localSnapshot,
            remote = remoteSnapshot,
            transportLabel = "测试通道",
            scope = SyncScopeOptions(includeCategoriesAndTags = false, includeRulesAndMemory = false)
        )
        assertEquals(0, coreOnlyDiff.totalOptionalExtrasCount)
    }

    @Test
    fun nfcChunkedApduTransfersLongMultiChannelTicketWithin125ByteLimitAndDetectsIdlePeer() {
        val longTicket = SyncPairingTicket(
            deviceId = "a1b2c3d4e5f60718",
            deviceName = "Xiaomi 15 Ultra Pro Max",
            hostIp = "192.168.137.188",
            port = 39482,
            pin = "847291",
            p2pAddress = "aa:bb:cc:dd:ee:01",
            p2pName = "DIRECT-Xiaomi15Ultra",
            p2pSsid = "DIRECT-XY-LumaSyncHost2026",
            p2pPass = "p2pPassphrase998877",
            p2pPort = 39485,
            btAddress = "11:22:33:44:55:66",
            btName = "Xiaomi-15-Ultra-BT",
            preferredTransport = SyncTransportChannel.WIFI_DIRECT,
            allowFallback = true
        )
        val uri = longTicket.toUriString()
        assertTrue("Multi-channel URI should exceed 240B to exercise multi-chunk HCE", uri.toByteArray(Charsets.UTF_8).size > 240)

        val apduSizes = mutableListOf<Int>()
        val outcome = LumaNfcHceService.readChunkedUriViaTransceive { cmd ->
            val resp = LumaNfcHceService.handleCommandApduBytes(cmd, uri)
            apduSizes.add(resp.size)
            resp
        }
        assertTrue("Expected at least 3 APDU chunks for >240B URI", apduSizes.size >= 3)
        assertTrue("Every HCE APDU response MUST be <= 125 bytes (was $apduSizes)", apduSizes.all { it <= 125 })
        assertTrue(outcome is LumaNfcHceService.ReadOutcome.TicketUri)
        val receivedUri = (outcome as LumaNfcHceService.ReadOutcome.TicketUri).uri
        assertEquals(uri, receivedUri)

        val parsed = SyncPairingTicket.parseFromUriOrText(receivedUri)
        assertNotNull(parsed)
        assertEquals("DIRECT-XY-LumaSyncHost2026", parsed!!.p2pSsid)
        assertEquals("p2pPassphrase998877", parsed.p2pPass)
        assertEquals("847291", parsed.pin)

        // When peer phone is not in Host mode (empty activeUri), HCE replies 6A82 -> PeerNotBroadcasting
        val idleOutcome = LumaNfcHceService.readChunkedUriViaTransceive { cmd ->
            LumaNfcHceService.handleCommandApduBytes(cmd, "")
        }
        assertEquals(LumaNfcHceService.ReadOutcome.PeerNotBroadcasting, idleOutcome)
    }

    @Test
    fun udpLanBeaconAndMaskedMacFilteringWorkReliably() {
        val packet = NearFieldSyncEngine.encodeUdpBeaconPayload(
            SyncPairingTicket(
                deviceId = "pixel9pro_dev_01",
                deviceName = "Pixel 9 Pro",
                hostIp = "192.168.31.66",
                port = 39482,
                pin = "123456"
            )
        )
        val raw = String(packet, Charsets.UTF_8)

        // Self-IP packets must be filtered out
        val ignoredSelf = NearFieldSyncEngine.parseUdpBeaconPacket(
            raw = raw,
            senderIp = "192.168.31.66",
            localIp = "192.168.31.66"
        )
        assertEquals(null, ignoredSelf)

        // Remote peer packet must parse cleanly
        val peer = NearFieldSyncEngine.parseUdpBeaconPacket(
            raw = raw,
            senderIp = "192.168.31.66",
            localIp = "192.168.31.22"
        )
        assertNotNull(peer)
        assertEquals("Pixel 9 Pro", peer!!.displayName)
        assertEquals("192.168.31.66", peer.hostAddress)
        assertEquals(39482, peer.port)

        // Masked Android privacy MACs must be rejected
        assertFalse(SyncPairingTicket.isValidHardwareMac("02:00:00:00:00:00"))
        assertFalse(SyncPairingTicket.isValidHardwareMac("00:00:00:00:00:00"))
        assertTrue(SyncPairingTicket.isValidHardwareMac("AA:BB:CC:DD:EE:01"))

        val ticketWithMaskedMac = SyncPairingTicket(
            deviceName = "MaskedPhone",
            hostIp = "192.168.1.9",
            pin = "123456",
            p2pAddress = "02:00:00:00:00:00",
            btAddress = "02:00:00:00:00:00",
            p2pSsid = "DIRECT-LUMA-HOST",
            p2pPass = "pass123456"
        )
        val roundTripped = SyncPairingTicket.parseFromUriOrText(ticketWithMaskedMac.toUriString())
        assertNotNull(roundTripped)
        assertEquals("", roundTripped!!.p2pAddress)
        assertEquals("", roundTripped.btAddress)
        assertEquals("DIRECT-LUMA-HOST", roundTripped.p2pSsid)
        assertEquals("pass123456", roundTripped.p2pPass)
    }

    @Test
    fun realLoopbackChunkedStreamEmitsMonotonicSendAndReceiveProgress() {
        val pin = "618293"
        // Build a large >16KB uncompressed/high-entropy payload so gzip output spans multiple 4KB chunks
        val bigPayload = ByteArray(20_000) { idx -> ((idx * 73 + (idx / 7) * 19) and 0xFF).toByte() }
        val server = ServerSocket(0)
        val port = server.localPort
        val hostSendUpdates = mutableListOf<Long>()
        val hostRecvUpdates = mutableListOf<Long>()
        val clientSendUpdates = mutableListOf<Long>()
        val clientRecvUpdates = mutableListOf<Long>()
        val hostError = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)

        Thread {
            try {
                server.use { ss ->
                    ss.soTimeout = 5_000
                    ss.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
                        val (_, received) = ch.exchangeSnapshots(
                            localBytes = bigPayload,
                            localDeviceName = "ChunkHost",
                            isHost = true,
                            localDeviceId = "chunk_host_1",
                            onProgress = { dir, done, _ ->
                                if (dir == SyncTransferDirection.SENDING) hostSendUpdates.add(done)
                                if (dir == SyncTransferDirection.RECEIVING) hostRecvUpdates.add(done)
                            }
                        )
                        assertEquals(bigPayload.size, received.size)
                    }
                }
            } catch (t: Throwable) {
                hostError.set(t)
            } finally {
                latch.countDown()
            }
        }.start()

        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            sock.soTimeout = 5_000
            val ch = SyncFramedChannel(sock.getInputStream(), sock.getOutputStream(), pin)
            val (_, received) = ch.exchangeSnapshots(
                localBytes = bigPayload,
                localDeviceName = "ChunkClient",
                isHost = false,
                localDeviceId = "chunk_client_1",
                onProgress = { dir, done, _ ->
                    if (dir == SyncTransferDirection.SENDING) clientSendUpdates.add(done)
                    if (dir == SyncTransferDirection.RECEIVING) clientRecvUpdates.add(done)
                }
            )
            assertEquals(bigPayload.size, received.size)
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(null, hostError.get())
        assertTrue("Host must emit multiple 4KB SENDING ticks (got ${hostSendUpdates.size})", hostSendUpdates.size >= 5)
        assertTrue("Host must emit multiple 4KB RECEIVING ticks (got ${hostRecvUpdates.size})", hostRecvUpdates.size >= 5)
        assertTrue("Client must emit multiple 4KB SENDING ticks (got ${clientSendUpdates.size})", clientSendUpdates.size >= 5)
        assertTrue("Client must emit multiple 4KB RECEIVING ticks (got ${clientRecvUpdates.size})", clientRecvUpdates.size >= 5)
        // Protocol v2 wraps snapshot bytes in AES-256-GCM: 4B "LGC2" + 12B IV + 16B GCM auth tag = +32 bytes on the wire
        val expectedWireBytes = bigPayload.size.toLong() + 32L
        assertEquals(expectedWireBytes, clientSendUpdates.last())
        assertEquals(expectedWireBytes, clientRecvUpdates.last())
        assertEquals(clientSendUpdates.sorted(), clientSendUpdates)
        assertEquals(clientRecvUpdates.sorted(), clientRecvUpdates)
    }

    private fun makeTx(
        type: String,
        amount: Double,
        ts: Long,
        categoryId: String,
        accountName: String,
        note: String
    ): SyncTxDto {
        val hash = SyncFingerprint.exactTxHash(
            type = type,
            amountCny = amount,
            currencyCode = "CNY",
            timestampMs = ts,
            categoryId = categoryId,
            accountName = accountName,
            targetAccountName = "",
            note = note
        )
        return SyncTxDto(
            syncHash = hash,
            ledgerName = "日常账本",
            accountName = accountName,
            targetAccountName = "",
            type = type,
            amountCny = amount,
            originalAmount = amount,
            currencyCode = "CNY",
            exchangeRate = 1.0,
            categoryId = categoryId,
            note = note,
            timestamp = ts,
            entrySource = "MANUAL",
            reimburseStatus = "NONE",
            splitAmount = 0.0,
            tagsCsv = "",
            refundTargetHash = "",
            refundedAmountCny = 0.0
        )
    }
}
