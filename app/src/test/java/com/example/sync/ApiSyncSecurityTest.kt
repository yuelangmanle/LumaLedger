package com.example.sync

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.LocalSecureStore
import com.example.viewmodel.LumaViewModel
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApiSyncSecurityTest {

    @Test
    fun endpointValidator_enforcesHttpsAndBlocksUnsafeUrls() {
        // Public HTTPS is valid
        val okHttps = ApiSyncEndpointValidator.validate("https://sync.example.com/api/v1/luma", allowPrivateLanHttp = false)
        assertTrue(okHttps.isValid)
        assertTrue(okHttps.isHttps)
        assertFalse(okHttps.isPrivateLan)

        // Public cleartext HTTP is ALWAYS blocked, even when LAN HTTP opt-in is enabled
        val blockedPublicHttp = ApiSyncEndpointValidator.validate("http://sync.example.com/api/v1/luma", allowPrivateLanHttp = true)
        assertFalse(blockedPublicHttp.isValid)
        assertNotNull(blockedPublicHttp.errorMessage)

        // Private LAN HTTP is blocked by default
        val blockedLanDefault = ApiSyncEndpointValidator.validate("http://192.168.1.50:8080/dav/luma.json", allowPrivateLanHttp = false)
        assertFalse(blockedLanDefault.isValid)

        // Private LAN / loopback HTTP is allowed ONLY with explicit opt-in
        val allowedLanOptIn = ApiSyncEndpointValidator.validate("http://192.168.1.50:8080/dav/luma.json", allowPrivateLanHttp = true)
        assertTrue(allowedLanOptIn.isValid)
        assertTrue(allowedLanOptIn.isPrivateLan)
        assertFalse(allowedLanOptIn.isHttps)

        val allowedLoopback = ApiSyncEndpointValidator.validate("http://127.0.0.1:9000/sync", allowPrivateLanHttp = true)
        assertTrue(allowedLoopback.isValid)
        assertTrue(allowedLoopback.isPrivateLan)

        // Cloud instance metadata endpoints are ALWAYS blocked (HTTP and HTTPS)
        assertFalse(ApiSyncEndpointValidator.validate("http://169.254.169.254/latest/meta-data", allowPrivateLanHttp = true).isValid)
        assertFalse(ApiSyncEndpointValidator.validate("https://169.254.169.254/latest/meta-data", allowPrivateLanHttp = true).isValid)
        assertFalse(ApiSyncEndpointValidator.validate("https://metadata.google.internal/computeMetadata/v1/", allowPrivateLanHttp = true).isValid)

        // Embedded URL credentials are ALWAYS blocked
        assertFalse(ApiSyncEndpointValidator.validate("https://admin:s3cr3t@sync.example.com/dav", allowPrivateLanHttp = false).isValid)

        // Non-HTTP schemes and CRLF control characters are blocked
        assertFalse(ApiSyncEndpointValidator.validate("javascript:alert(1)", allowPrivateLanHttp = true).isValid)
        assertFalse(ApiSyncEndpointValidator.validate("file:///etc/passwd", allowPrivateLanHttp = true).isValid)
        assertFalse(ApiSyncEndpointValidator.validate("https://sync.example.com/sync\r\nX-Injected: 1", allowPrivateLanHttp = false).isValid)

        // Custom header name validation prevents header injection
        assertTrue(ApiSyncEndpointValidator.validateCustomHeaderName("X-API-Key"))
        assertTrue(ApiSyncEndpointValidator.validateCustomHeaderName("X_Luma_Token_2"))
        assertFalse(ApiSyncEndpointValidator.validateCustomHeaderName("X-Bad Header"))
        assertFalse(ApiSyncEndpointValidator.validateCustomHeaderName("X-Key\r\nEvil: 1"))
        assertFalse(ApiSyncEndpointValidator.validateCustomHeaderName(""))
    }

    @Test
    fun e2eeCrypto_roundTrip_andTamperProtection() {
        val secretNote = "私密账单：瑞士银行体检报销 8848.50"
        val plainJson = """{"schemaVersion":1,"note":"$secretNote","amount":8848.50}"""
        val passphrase = "LumaZeroKnowledge!2026"

        val envelopeStr = ApiSyncCrypto.encryptSnapshotEnvelope(plainJson, passphrase, "dev-test-1")
        // Plaintext MUST NOT leak inside the encrypted envelope
        assertFalse(envelopeStr.contains(secretNote))
        assertFalse(envelopeStr.contains("8848.50"))

        val envelopeObj = JSONObject(envelopeStr)
        assertEquals(ApiSyncCrypto.E2EE_FORMAT_V1, envelopeObj.getString("format"))
        assertEquals("PBKDF2-HMAC-SHA256", envelopeObj.getString("kdf"))

        // Correct passphrase decrypts identically
        val decrypted = ApiSyncCrypto.decryptSnapshotEnvelope(envelopeObj, passphrase)
        assertEquals(plainJson, decrypted)

        // Wrong passphrase MUST throw SecurityException
        try {
            ApiSyncCrypto.decryptSnapshotEnvelope(envelopeObj, "WrongPassphrase999")
            fail("Expected SecurityException on wrong passphrase")
        } catch (_: SecurityException) {
            // Expected
        }

        // Tampered ciphertext SHA-256 MUST throw SecurityException
        val tamperedSha = JSONObject(envelopeStr).apply {
            put("sha256", "0".repeat(64))
        }
        try {
            ApiSyncCrypto.decryptSnapshotEnvelope(tamperedSha, passphrase)
            fail("Expected SecurityException on tampered SHA-256")
        } catch (_: SecurityException) {
            // Expected
        }
    }

    @Test
    fun hmacSignatures_verifyFreshAndRejectReplayOrTamper() {
        val secret = "luma-hmac-shared-secret-256bit"
        val body = """{"hello":"luma"}""".toByteArray(Charsets.UTF_8)
        val nowSec = 1_750_000_000L
        val nonce = ApiSyncCrypto.randomNonceHex(16)
        val sig = ApiSyncCrypto.computeRequestSignature(
            hmacSecret = secret,
            method = "RESPONSE",
            canonicalPath = "",
            timestampSec = nowSec,
            nonce = nonce,
            bodySha256Hex = ApiSyncCrypto.sha256Hex(body)
        )

        // Fresh valid signature passes
        assertTrue(ApiSyncCrypto.verifyResponseSignature(secret, sig, nowSec, nonce, body, nowSec = nowSec + 45))

        // Replay outside ±300s clock skew window is rejected
        assertFalse(ApiSyncCrypto.verifyResponseSignature(secret, sig, nowSec, nonce, body, nowSec = nowSec + 305))
        assertFalse(ApiSyncCrypto.verifyResponseSignature(secret, sig, nowSec, nonce, body, nowSec = nowSec - 305))

        // Wrong secret or tampered body is rejected
        assertFalse(ApiSyncCrypto.verifyResponseSignature("wrong-secret", sig, nowSec, nonce, body, nowSec = nowSec))
        val tamperedBody = """{"hello":"evil"}""".toByteArray(Charsets.UTF_8)
        assertFalse(ApiSyncCrypto.verifyResponseSignature(secret, sig, nowSec, nonce, tamperedBody, nowSec = nowSec))
    }

    @Test
    fun gzipDecompressBounded_blocksDecompressionBombs() {
        val raw = ByteArray(128 * 1024) { 'A'.code.toByte() }
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(raw) }
        val compressed = baos.toByteArray()

        // Succeeds when within cap
        val ok = ApiSyncCrypto.gzipDecompressBounded(compressed, maxBytes = 256 * 1024)
        assertEquals(raw.size, ok.size)

        // Throws SecurityException when exceeding cap
        try {
            ApiSyncCrypto.gzipDecompressBounded(compressed, maxBytes = 16 * 1024)
            fail("Expected SecurityException for oversized decompressed payload")
        } catch (_: SecurityException) {
            // Expected
        }
    }

    @Test
    fun apiSyncClient_loopbackEndToEnd_e2eeHmacPushPullAndRedirectBlocking() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val secureStore = LocalSecureStore(context)
        val client = ApiSyncClient(secureStore)

        val bearerToken = "tok_live_ultra_secret_987654"
        val hmacSecret = "hmac_key_super_secret_123456"
        val e2eePass = "ZeroKnowledgePass#2026"

        val storedWireBody = AtomicReference<ByteArray?>(null)
        val capturedAuthHeader = AtomicReference<String?>(null)
        val capturedHmacVerified = AtomicReference(false)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/sync") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization")
            capturedAuthHeader.set(auth)
            if (auth != "Bearer $bearerToken") {
                val err = "Unauthorized".toByteArray()
                exchange.sendResponseHeaders(401, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }

            val reqBytes = exchange.requestBody.use { it.readBytes() }
            val ts = exchange.requestHeaders.getFirst("X-Luma-Timestamp")?.toLongOrNull() ?: 0L
            val nonce = exchange.requestHeaders.getFirst("X-Luma-Nonce").orEmpty()
            val sig = exchange.requestHeaders.getFirst("X-Luma-Signature").orEmpty()
            val expectedSig = ApiSyncCrypto.computeRequestSignature(
                hmacSecret = hmacSecret,
                method = exchange.requestMethod,
                canonicalPath = "/sync",
                timestampSec = ts,
                nonce = nonce,
                bodySha256Hex = ApiSyncCrypto.sha256Hex(reqBytes)
            )
            capturedHmacVerified.set(sig == expectedSig)

            when (exchange.requestMethod) {
                "PUT" -> {
                    storedWireBody.set(reqBytes)
                    val resp = """{"ok":true,"revision":"rev-1"}""".toByteArray()
                    exchange.responseHeaders.add("ETag", "\"rev-1\"")
                    exchange.sendResponseHeaders(200, resp.size.toLong())
                    exchange.responseBody.use { it.write(resp) }
                }
                "GET" -> {
                    val saved = storedWireBody.get()
                    if (saved == null) {
                        exchange.sendResponseHeaders(404, -1)
                    } else {
                        val respTs = System.currentTimeMillis() / 1000L
                        val respNonce = ApiSyncCrypto.randomNonceHex(16)
                        val respSig = ApiSyncCrypto.computeRequestSignature(
                            hmacSecret = hmacSecret,
                            method = "RESPONSE",
                            canonicalPath = "",
                            timestampSec = respTs,
                            nonce = respNonce,
                            bodySha256Hex = ApiSyncCrypto.sha256Hex(saved)
                        )
                        exchange.responseHeaders.add("ETag", "\"rev-1\"")
                        exchange.responseHeaders.add("X-Luma-Timestamp", respTs.toString())
                        exchange.responseHeaders.add("X-Luma-Nonce", respNonce)
                        exchange.responseHeaders.add("X-Luma-Signature", respSig)
                        exchange.sendResponseHeaders(200, saved.size.toLong())
                        exchange.responseBody.use { it.write(saved) }
                    }
                }
                else -> exchange.sendResponseHeaders(405, -1)
            }
        }

        server.createContext("/redirect") { exchange ->
            exchange.responseHeaders.add("Location", "https://evil.example.com/steal-token")
            exchange.sendResponseHeaders(302, -1)
        }

        server.start()
        try {
            val baseConfig = ApiSyncConfig(
                enabled = true,
                protocol = ApiSyncProtocol.REST_JSON,
                endpointUrl = "http://127.0.0.1:$port/sync",
                writeMethod = ApiSyncHttpWriteMethod.PUT,
                authMode = ApiSyncAuthMode.BEARER_TOKEN,
                encryptedAuthToken = secureStore.encryptSecret(bearerToken),
                encryptedHmacSecret = secureStore.encryptSecret(hmacSecret),
                encryptedE2eePassphrase = secureStore.encryptSecret(e2eePass),
                allowPrivateLanHttp = true,
                verifyServerHmacWhenPresent = true
            )

            // 1. Initial pull on empty backend returns remoteExists = false
            val initialPull = client.pullRemoteSnapshot(baseConfig)
            assertFalse(initialPull.remoteExists)
            assertEquals("Bearer $bearerToken", capturedAuthHeader.get())
            assertTrue("GET request HMAC signature must match", capturedHmacVerified.get())

            // 2. Push E2EE encrypted snapshot
            val samplePayload = SyncSnapshotPayload(
                deviceName = "Pixel 9",
                exportedAt = System.currentTimeMillis(),
                ledgers = listOf(
                    SyncLedgerDto(
                        name = "日常账本",
                        accentHex = 0xFF9A7B4F,
                        iconKey = "daily",
                        defaultCurrency = "CNY",
                        isDefault = true
                    )
                ),
                accounts = listOf(
                    SyncAccountDto(
                        name = "微信钱包",
                        type = "WECHAT",
                        balance = 1200.0,
                        accentHex = 0xFF4A7C59,
                        iconKey = "wechat",
                        isLiability = false
                    )
                ),
                transactions = listOf(
                    SyncTxDto(
                        syncHash = SyncFingerprint.exactTxHash(
                            type = "EXPENSE",
                            amountCny = 42.5,
                            currencyCode = "CNY",
                            timestampMs = 1_750_000_000_000L,
                            categoryId = "food",
                            accountName = "微信钱包",
                            targetAccountName = "",
                            note = "极密私房牛肉面"
                        ),
                        ledgerName = "日常账本",
                        accountName = "微信钱包",
                        targetAccountName = "",
                        type = "EXPENSE",
                        amountCny = 42.5,
                        originalAmount = 42.5,
                        currencyCode = "CNY",
                        exchangeRate = 1.0,
                        categoryId = "food",
                        note = "极密私房牛肉面",
                        timestamp = 1_750_000_000_000L,
                        entrySource = "MANUAL",
                        reimburseStatus = "NONE",
                        splitAmount = 0.0,
                        tagsCsv = "",
                        refundTargetHash = "",
                        refundedAmountCny = 0.0
                    )
                )
            )
            val pushRes = client.pushLocalSnapshot(baseConfig, samplePayload)
            assertTrue(pushRes.encrypted)
            assertEquals("rev-1", pushRes.revision)
            assertTrue("PUT request HMAC signature must match", capturedHmacVerified.get())

            // Verify server stored opaque E2EE ciphertext (zero plaintext leakage!)
            val wireText = String(storedWireBody.get()!!, Charsets.UTF_8)
            assertTrue(wireText.contains(ApiSyncCrypto.E2EE_FORMAT_V1))
            assertFalse("Sensitive transaction note must never appear in wire payload", wireText.contains("极密私房牛肉面"))

            // 3. Pull back and verify mutual HMAC + E2EE decryption round-trip
            val pulled = client.pullRemoteSnapshot(baseConfig)
            assertTrue(pulled.remoteExists)
            assertTrue(pulled.wasEncrypted)
            assertEquals("rev-1", pulled.revision)
            assertEquals(1, pulled.payload?.transactions?.size)
            assertEquals("极密私房牛肉面", pulled.payload?.transactions?.first()?.note)
            assertEquals(42.5, pulled.payload?.transactions?.first()?.amountCny ?: 0.0, 0.001)

            // 4. Verify HTTP 302 redirect is strictly blocked (no token leakage!)
            val redirectConfig = baseConfig.copy(endpointUrl = "http://127.0.0.1:$port/redirect")
            try {
                client.pullRemoteSnapshot(redirectConfig)
                fail("Expected SecurityException when server returns HTTP 302 redirect")
            } catch (e: SecurityException) {
                assertTrue(e.message.orEmpty().contains("重定向"))
            }

            // 5. Verify HTTP 401 never leaks secret token in exception text
            val badAuthConfig = baseConfig.copy(encryptedAuthToken = secureStore.encryptSecret("wrong_tok_xyz"))
            try {
                client.pullRemoteSnapshot(badAuthConfig)
                fail("Expected SecurityException on HTTP 401")
            } catch (e: SecurityException) {
                assertFalse(e.message.orEmpty().contains("wrong_tok_xyz"))
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun oneSentenceParse_blankGuard_localParseAndCancelLifecycle() = runBlocking {
        val app: Application = ApplicationProvider.getApplicationContext()
        val vm = LumaViewModel(app)
        vm.openQuickEntry(com.example.viewmodel.QuickEntryTab.AI_SINGLE)

        // Blank input does not lock isParsing and emits a helpful warning toast
        vm.parseNaturalLanguage("   ", forceAi = true)
        assertFalse(vm.aiState.value.isParsing)
        assertNotNull(vm.toast.value)

        // Local fast parse finishes cleanly in foreground sheet and clears isParsing + live hint metadata
        vm.parseNaturalLanguageLocalOnly("微信花了35买瑞幸 #下午茶")
        var waited = 0
        while (vm.aiState.value.isParsing && waited < 3000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            delay(30)
            waited += 30
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(vm.aiState.value.isParsing)
        assertEquals(0L, vm.aiState.value.parseStartedAtMs)
        assertTrue((vm.aiState.value.parseResult?.drafts?.size ?: 0) >= 1)

        // Calling cancelActiveParse resets parsing state cleanly at any time
        vm.cancelActiveParse()
        assertFalse(vm.aiState.value.isParsing)
        assertEquals("", vm.aiState.value.parseEngineHint)
    }
}
