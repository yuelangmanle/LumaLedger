package com.example.sync

import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.data.FinanceRepository
import com.example.data.LocalSecureStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class ApiSyncProtocol(val label: String, val subtitle: String) {
    REST_JSON("标准 REST API", "GET 拉取 / PUT(或 POST) 推送 JSON 快照，适配自建后端、Worker、FastAPI"),
    WEBDAV_FILE("WebDAV 云盘文件", "单文件同步，适配坚果云、Nextcloud、NAS、Alist 等标准 WebDAV");

    companion object {
        fun fromKey(raw: String?): ApiSyncProtocol =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: REST_JSON
    }
}

enum class ApiSyncAuthMode(val label: String, val subtitle: String) {
    BEARER_TOKEN("Bearer Token", "Authorization: Bearer <令牌>"),
    CUSTOM_HEADER("自定义请求头", "如 X-API-Key: <密钥>"),
    BASIC_AUTH("Basic 账号密码", "WebDAV / 基础鉴权（Base64）");

    companion object {
        fun fromKey(raw: String?): ApiSyncAuthMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BEARER_TOKEN
    }
}

enum class ApiSyncHttpWriteMethod(val label: String) {
    PUT("PUT"),
    POST("POST");

    companion object {
        fun fromKey(raw: String?): ApiSyncHttpWriteMethod =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PUT
    }
}

/**
 * Persistent configuration for Custom REST / WebDAV API Sync.
 * Sensitive fields (`encryptedAuthToken`, `encryptedBasicPassword`, `encryptedHmacSecret`, `encryptedE2eePassphrase`)
 * are ALWAYS stored encrypted via AndroidKeyStore AES-256-GCM inside [LocalSecureStore] and never logged.
 */
@Immutable
data class ApiSyncConfig(
    val enabled: Boolean = false,
    val protocol: ApiSyncProtocol = ApiSyncProtocol.REST_JSON,
    val endpointUrl: String = "",
    val writeMethod: ApiSyncHttpWriteMethod = ApiSyncHttpWriteMethod.PUT,
    val authMode: ApiSyncAuthMode = ApiSyncAuthMode.BEARER_TOKEN,
    val customHeaderName: String = "X-API-Key",
    val basicUsername: String = "",
    val encryptedAuthToken: String = "",
    val encryptedBasicPassword: String = "",
    val encryptedHmacSecret: String = "",
    val encryptedE2eePassphrase: String = "",
    val allowPrivateLanHttp: Boolean = false,
    val verifyServerHmacWhenPresent: Boolean = true,
    val includeCategoriesAndTags: Boolean = true,
    val includeRulesAndMemory: Boolean = true,
    val balancePolicy: AccountBalanceMergePolicy = AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA,
    val lastSyncedAtMs: Long = 0L,
    val lastRemoteRevision: String = "",
    val lastSyncSummary: String = ""
) {
    val isConfigured: Boolean
        get() = endpointUrl.isNotBlank() && when (authMode) {
            ApiSyncAuthMode.BASIC_AUTH -> basicUsername.isNotBlank() && encryptedBasicPassword.isNotBlank()
            ApiSyncAuthMode.BEARER_TOKEN, ApiSyncAuthMode.CUSTOM_HEADER -> encryptedAuthToken.isNotBlank()
        }

    val hasE2eeEnabled: Boolean get() = encryptedE2eePassphrase.isNotBlank()
    val hasHmacEnabled: Boolean get() = encryptedHmacSecret.isNotBlank()
}

data class ApiSyncEndpointValidation(
    val isValid: Boolean,
    val normalizedUrl: String = "",
    val isHttps: Boolean = false,
    val isPrivateLan: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Strict endpoint security validator:
 * - Enforces HTTPS (`https://`) for all public internet endpoints.
 * - Blocks dangerous schemes (`file:`, `javascript:`, `content:`, etc.), embedded URL credentials (`user:pass@host`),
 *   control characters/CR-LF header injection, and cloud link-local metadata endpoints (`169.254.169.254`).
 * - Permits cleartext `http://` ONLY when [allowPrivateLanHttp] is explicitly enabled AND the host is a private RFC1918
 *   LAN or loopback IP literal (for local home NAS / Docker self-hosting).
 */
object ApiSyncEndpointValidator {
    private val IPV4_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun validate(rawUrl: String, allowPrivateLanHttp: Boolean): ApiSyncEndpointValidation {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return ApiSyncEndpointValidation(false, errorMessage = "请输入同步接口地址（推荐 https:// 开头）")
        }
        if (trimmed.any { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) {
            return ApiSyncEndpointValidation(false, errorMessage = "接口地址包含非法控制字符")
        }
        val parsed: HttpUrl = trimmed.toHttpUrlOrNull()
            ?: return ApiSyncEndpointValidation(false, errorMessage = "接口 URL 格式无效，仅支持 HTTPS/HTTP 地址")

        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return ApiSyncEndpointValidation(
                false,
                errorMessage = "出于安全考虑，禁止在 URL 中直接拼接账号密码，请使用下方加密鉴权栏填写"
            )
        }
        if (parsed.fragment != null) {
            return ApiSyncEndpointValidation(false, errorMessage = "同步接口地址不应包含 # 片段标识")
        }

        val host = parsed.host.lowercase(Locale.ROOT)
        if (host.isBlank()) {
            return ApiSyncEndpointValidation(false, errorMessage = "接口缺少有效主机域名或 IP")
        }
        // Always block cloud instance metadata IP (169.254.0.0/16)
        if (host.startsWith("169.254.") || host == "metadata.google.internal") {
            return ApiSyncEndpointValidation(false, errorMessage = "已拦截保留链路本地地址（169.254.x.x）")
        }

        val isPrivateLan = isPrivateLanOrLoopbackHost(host)
        val isHttps = parsed.isHttps

        if (!isHttps) {
            if (!allowPrivateLanHttp) {
                return ApiSyncEndpointValidation(
                    false,
                    isHttps = false,
                    isPrivateLan = isPrivateLan,
                    errorMessage = if (isPrivateLan) {
                        "默认强制 HTTPS 加密传输；若为内网自建 NAS/Docker，请开启下方「允许局域网内网 HTTP」开关"
                    } else {
                        "公网接口必须使用 HTTPS（TLS 加密）以防令牌和账单泄露"
                    }
                )
            }
            if (!isPrivateLan) {
                return ApiSyncEndpointValidation(
                    false,
                    isHttps = false,
                    isPrivateLan = false,
                    errorMessage = "公网域名或公网 IP 严禁使用明文 HTTP，请改用 HTTPS"
                )
            }
        }

        return ApiSyncEndpointValidation(
            isValid = true,
            normalizedUrl = parsed.toString(),
            isHttps = isHttps,
            isPrivateLan = isPrivateLan
        )
    }

    fun isPrivateLanOrLoopbackHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase(Locale.ROOT).removeSurrounding("[", "]")
        if (host == "localhost" || host == "::1" || host.endsWith(".local") || host.endsWith(".lan")) {
            return true
        }
        val m = IPV4_REGEX.matchEntire(host) ?: return false
        val a = m.groupValues[1].toIntOrNull() ?: return false
        val b = m.groupValues[2].toIntOrNull() ?: return false
        val c = m.groupValues[3].toIntOrNull() ?: return false
        val d = m.groupValues[4].toIntOrNull() ?: return false
        if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
        return when {
            a == 127 -> true // 127.0.0.0/8 loopback
            a == 10 -> true // 10.0.0.0/8 RFC1918
            a == 192 && b == 168 -> true // 192.168.0.0/16 RFC1918
            a == 172 && b in 16..31 -> true // 172.16.0.0/12 RFC1918
            else -> false
        }
    }

    fun validateCustomHeaderName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > 64) return false
        return trimmed.all { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' }
    }
}

/**
 * Cryptographic primitives for Bank-Grade API Sync:
 * - Zero-Knowledge E2EE Envelope (`luma-e2ee-v1`): GZIP + PBKDF2-HMAC-SHA256 (120,000 iters) + AES-256-GCM (128-bit tag + AAD)
 * - Mutual Request/Response HMAC-SHA256 Signatures with 128-bit nonce + ±300s anti-replay window
 * - Bounded GZIP decompression (32 MB hard cap) against decompression bombs
 */
object ApiSyncCrypto {
    const val E2EE_FORMAT_V1 = "luma-e2ee-v1"
    private const val E2EE_AAD = "LUMA-API-SYNC-V1"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    const val MAX_WIRE_BYTES = 16 * 1024 * 1024 // 16 MB
    const val MAX_DECOMPRESSED_BYTES = 32 * 1024 * 1024 // 32 MB
    const val MAX_CLOCK_SKEW_SECONDS = 300L

    private val secureRandom = SecureRandom()
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    fun randomNonceHex(byteLen: Int = 16): String {
        val bytes = ByteArray(byteLen)
        secureRandom.nextBytes(bytes)
        return bytesToHex(bytes)
    }

    fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return bytesToHex(digest)
    }

    fun computeRequestSignature(
        hmacSecret: String,
        method: String,
        canonicalPath: String,
        timestampSec: Long,
        nonce: String,
        bodySha256Hex: String
    ): String {
        val canonical = "${method.uppercase(Locale.ROOT)}\n$canonicalPath\n$timestampSec\n$nonce\n${bodySha256Hex.lowercase(Locale.ROOT)}"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(hmacSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return bytesToHex(mac.doFinal(canonical.toByteArray(Charsets.UTF_8)))
    }

    fun verifyResponseSignature(
        hmacSecret: String,
        providedSignatureHex: String,
        timestampSec: Long,
        nonce: String,
        bodyBytes: ByteArray,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): Boolean {
        if (hmacSecret.isBlank() || providedSignatureHex.isBlank() || nonce.length < 8) return false
        if (kotlin.math.abs(nowSec - timestampSec) > MAX_CLOCK_SKEW_SECONDS) return false
        val bodyHash = sha256Hex(bodyBytes)
        val expected = computeRequestSignature(
            hmacSecret = hmacSecret,
            method = "RESPONSE",
            canonicalPath = "",
            timestampSec = timestampSec,
            nonce = nonce,
            bodySha256Hex = bodyHash
        )
        val expectedBytes = expected.toByteArray(Charsets.US_ASCII)
        val actualBytes = providedSignatureHex.trim().lowercase(Locale.ROOT).toByteArray(Charsets.US_ASCII)
        return expectedBytes.size == actualBytes.size && MessageDigest.isEqual(expectedBytes, actualBytes)
    }

    /**
     * Encrypts UTF-8 JSON plaintext into a zero-knowledge `luma-e2ee-v1` JSON envelope.
     * The server sees ONLY opaque ciphertext + PBKDF2 metadata and cannot inspect any bills or accounts.
     */
    fun encryptSnapshotEnvelope(plaintextJson: String, passphrase: String, deviceId: String): String {
        require(passphrase.length >= 6) { "端到端加密口令至少需要 6 位字符" }
        val compressed = gzipCompress(plaintextJson.toByteArray(Charsets.UTF_8))
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveAes256Key(passphrase, salt, PBKDF2_ITERATIONS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(E2EE_AAD.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(compressed)

        return JSONObject().apply {
            put("format", E2EE_FORMAT_V1)
            put("kdf", "PBKDF2-HMAC-SHA256")
            put("iter", PBKDF2_ITERATIONS)
            put("deviceId", deviceId)
            put("encryptedAt", System.currentTimeMillis())
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            put("sha256", sha256Hex(ciphertext))
        }.toString()
    }

    /**
     * Decrypts a `luma-e2ee-v1` JSON envelope back into the raw [SyncSnapshotPayload] JSON string.
     * Throws [SecurityException] on wrong passphrase, tampered ciphertext, or invalid KDF bounds.
     */
    fun decryptSnapshotEnvelope(envelopeJson: JSONObject, passphrase: String): String {
        if (passphrase.isBlank()) {
            throw SecurityException("远端数据已启用端到端加密（E2EE），请先填写正确的加密口令后再同步")
        }
        val format = envelopeJson.optString("format", "")
        if (format != E2EE_FORMAT_V1) {
            throw SecurityException("不支持的远端加密封包格式：$format")
        }
        val iterations = envelopeJson.optInt("iter", PBKDF2_ITERATIONS)
        if (iterations !in 60_000..600_000) {
            throw SecurityException("远端加密参数异常（KDF 迭代次数越界）")
        }
        val salt = runCatching { Base64.decode(envelopeJson.getString("salt"), Base64.NO_WRAP) }
            .getOrElse { throw SecurityException("远端加密盐值损坏") }
        val iv = runCatching { Base64.decode(envelopeJson.getString("iv"), Base64.NO_WRAP) }
            .getOrElse { throw SecurityException("远端加密 IV 损坏") }
        val ciphertext = runCatching { Base64.decode(envelopeJson.getString("ciphertext"), Base64.NO_WRAP) }
            .getOrElse { throw SecurityException("远端密文编码损坏") }
        if (salt.size < 16 || iv.size != IV_BYTES || ciphertext.size < 17) {
            throw SecurityException("远端密文长度校验未通过")
        }
        val declaredHash = envelopeJson.optString("sha256", "").trim().lowercase(Locale.ROOT)
        if (declaredHash.isNotEmpty()) {
            val actualHash = sha256Hex(ciphertext)
            if (!MessageDigest.isEqual(declaredHash.toByteArray(Charsets.US_ASCII), actualHash.toByteArray(Charsets.US_ASCII))) {
                throw SecurityException("远端密文 SHA-256 完整性校验失败，数据可能被篡改或截断")
            }
        }
        val key = deriveAes256Key(passphrase, salt, iterations)
        val compressed = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.updateAAD(E2EE_AAD.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw SecurityException("端到端解密失败：加密口令不正确或数据已被篡改")
        }
        val plainBytes = gzipDecompressBounded(compressed, MAX_DECOMPRESSED_BYTES)
        return String(plainBytes, Charsets.UTF_8)
    }

    fun gzipCompress(raw: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream(raw.size / 3 + 64)
        GZIPOutputStream(baos).use { it.write(raw) }
        return baos.toByteArray()
    }

    fun gzipDecompressBounded(compressed: ByteArray, maxBytes: Int = MAX_DECOMPRESSED_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gz ->
            while (true) {
                val n = gz.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw SecurityException("远端压缩数据超过安全解压上限（${maxBytes / (1024 * 1024)}MB），已中止解析")
                }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun deriveAes256Key(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(chars)
    }
}

data class ApiSyncConnectionCheckResult(
    val reachable: Boolean,
    val latencyMs: Long,
    val httpStatus: Int,
    val remoteExists: Boolean,
    val remoteEncrypted: Boolean,
    val remoteTxCount: Int,
    val remoteRevision: String,
    val message: String
)

data class ApiSyncPullResult(
    val remoteExists: Boolean,
    val payload: SyncSnapshotPayload?,
    val revision: String,
    val wasEncrypted: Boolean,
    val httpStatus: Int,
    val latencyMs: Long
)

data class ApiSyncPushResult(
    val revision: String,
    val bytesSent: Int,
    val encrypted: Boolean,
    val httpStatus: Int,
    val latencyMs: Long
)

/**
 * Hardened OkHttp client for Custom REST & WebDAV API Sync:
 * - Enforces Modern TLS 1.2+ for HTTPS (cleartext allowed ONLY when endpoint validator approves private LAN IP)
 * - Disables HTTP redirects (`followRedirects = false`) to guarantee tokens/signatures never leak cross-origin
 * - Signs requests with timestamp + nonce + SHA-256 + optional HMAC-SHA256
 * - Scrubs all secrets from exception messages
 */
class ApiSyncClient(
    private val secureStore: LocalSecureStore
) {
    private val secureClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
        .build()

    suspend fun testConnection(config: ApiSyncConfig): ApiSyncConnectionCheckResult = withContext(Dispatchers.IO) {
        val pulled = pullRemoteSnapshot(config)
        val statusMsg = when {
            !pulled.remoteExists -> "连接与鉴权通过（远端尚未初始化快照，可执行首次推送，耗时 ${pulled.latencyMs}ms）"
            pulled.wasEncrypted -> "HTTPS + E2EE 端到端解密校验通过！远端含 ${pulled.payload?.transactions?.size ?: 0} 笔账单（${pulled.latencyMs}ms）"
            else -> "连接与鉴权校验通过！远端含 ${pulled.payload?.transactions?.size ?: 0} 笔账单（${pulled.latencyMs}ms）"
        }
        ApiSyncConnectionCheckResult(
            reachable = true,
            latencyMs = pulled.latencyMs,
            httpStatus = pulled.httpStatus,
            remoteExists = pulled.remoteExists,
            remoteEncrypted = pulled.wasEncrypted,
            remoteTxCount = pulled.payload?.transactions?.size ?: 0,
            remoteRevision = pulled.revision,
            message = statusMsg
        )
    }

    suspend fun pullRemoteSnapshot(config: ApiSyncConfig): ApiSyncPullResult = withContext(Dispatchers.IO) {
        val validation = ApiSyncEndpointValidator.validate(config.endpointUrl, config.allowPrivateLanHttp)
        if (!validation.isValid) {
            throw SecurityException(validation.errorMessage ?: "接口地址未通过安全校验")
        }
        val url = validation.normalizedUrl.toHttpUrlOrNull()
            ?: throw SecurityException("无法解析同步接口地址")

        val deviceId = secureStore.getOrCreateLocalSyncDeviceId()
        val hmacSecret = secureStore.decryptSecret(config.encryptedHmacSecret)
        val e2eePassphrase = secureStore.decryptSecret(config.encryptedE2eePassphrase)

        val requestBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
        attachAuthAndSecurityHeaders(
            builder = requestBuilder,
            config = config,
            method = "GET",
            url = url,
            deviceId = deviceId,
            hmacSecret = hmacSecret,
            bodyBytes = ByteArray(0)
        )

        val startMs = System.currentTimeMillis()
        val response = try {
            secureClient.newCall(requestBuilder.build()).execute()
        } catch (e: IOException) {
            throw IOException("连接同步 API 失败：${sanitizeError(e.localizedMessage, config)}")
        }
        response.use { resp ->
            val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val code = resp.code
            if (code in 300..399) {
                throw SecurityException("接口返回重定向 ($code)，为防止令牌跨站泄露已自动拦截，请直接填写最终 HTTPS 地址")
            }
            if (code == 401 || code == 403) {
                throw SecurityException("API 鉴权失败 (HTTP $code)，请检查令牌、请求头或账号密码是否正确")
            }
            if (code == 404 || code == 204) {
                return@withContext ApiSyncPullResult(
                    remoteExists = false,
                    payload = null,
                    revision = "",
                    wasEncrypted = false,
                    httpStatus = code,
                    latencyMs = latencyMs
                )
            }
            if (code !in 200..299) {
                throw IOException("同步 API 返回异常状态码 HTTP $code")
            }

            val rawBytes = readBoundedResponseBytes(resp)
            if (rawBytes.isEmpty()) {
                return@withContext ApiSyncPullResult(
                    remoteExists = false,
                    payload = null,
                    revision = resp.header("ETag").orEmpty().trim('"'),
                    wasEncrypted = false,
                    httpStatus = code,
                    latencyMs = latencyMs
                )
            }

            // Optional mutual HMAC response verification when server includes X-Luma-Signature
            val serverSig = resp.header("X-Luma-Signature").orEmpty()
            if (config.verifyServerHmacWhenPresent && hmacSecret.isNotBlank() && serverSig.isNotBlank()) {
                val ts = resp.header("X-Luma-Timestamp")?.toLongOrNull() ?: 0L
                val nonce = resp.header("X-Luma-Nonce").orEmpty()
                if (!ApiSyncCrypto.verifyResponseSignature(hmacSecret, serverSig, ts, nonce, rawBytes)) {
                    throw SecurityException("服务端响应 HMAC-SHA256 签名或时间戳校验失败，已拒绝不受信任的数据")
                }
            }

            val text = String(rawBytes, Charsets.UTF_8).trim()
            if (text.isEmpty() || text == "{}" || text == "null") {
                return@withContext ApiSyncPullResult(
                    remoteExists = false,
                    payload = null,
                    revision = resp.header("ETag").orEmpty().trim('"'),
                    wasEncrypted = false,
                    httpStatus = code,
                    latencyMs = latencyMs
                )
            }

            val root = runCatching { JSONObject(text) }
                .getOrElse { throw IOException("远端响应不是有效的 JSON 快照") }
            val headerRevision = resp.header("ETag").orEmpty().trim('"')
                .ifBlank { resp.header("X-Luma-Revision").orEmpty() }
                .ifBlank { root.optString("revision", "") }

            // Unwrap optional `{ "data": ... }` wrapper used by common REST backends
            val dataObj: JSONObject = root.optJSONObject("data") ?: root
            val isEncrypted = dataObj.optString("format", "") == ApiSyncCrypto.E2EE_FORMAT_V1
            val snapshotJson = if (isEncrypted) {
                ApiSyncCrypto.decryptSnapshotEnvelope(dataObj, e2eePassphrase)
            } else {
                dataObj.toString()
            }

            val payload = SyncPayloadCodec.decodeSnapshotJson(snapshotJson)
            ApiSyncPullResult(
                remoteExists = true,
                payload = payload,
                revision = headerRevision,
                wasEncrypted = isEncrypted,
                httpStatus = code,
                latencyMs = latencyMs
            )
        }
    }

    suspend fun pushLocalSnapshot(
        config: ApiSyncConfig,
        payload: SyncSnapshotPayload,
        baseRevision: String = ""
    ): ApiSyncPushResult = withContext(Dispatchers.IO) {
        val validation = ApiSyncEndpointValidator.validate(config.endpointUrl, config.allowPrivateLanHttp)
        if (!validation.isValid) {
            throw SecurityException(validation.errorMessage ?: "接口地址未通过安全校验")
        }
        val url = validation.normalizedUrl.toHttpUrlOrNull()
            ?: throw SecurityException("无法解析同步接口地址")

        val deviceId = secureStore.getOrCreateLocalSyncDeviceId()
        val hmacSecret = secureStore.decryptSecret(config.encryptedHmacSecret)
        val e2eePassphrase = secureStore.decryptSecret(config.encryptedE2eePassphrase)

        val plainSnapshotJson = SyncPayloadCodec.encodeSnapshotJson(payload)
        val encrypted = e2eePassphrase.isNotBlank()
        val bodyJson = if (encrypted) {
            ApiSyncCrypto.encryptSnapshotEnvelope(plainSnapshotJson, e2eePassphrase, deviceId)
        } else {
            plainSnapshotJson
        }
        val bodyBytes = bodyJson.toByteArray(Charsets.UTF_8)
        if (bodyBytes.size > ApiSyncCrypto.MAX_WIRE_BYTES) {
            throw IOException("同步快照体积超过 16MB 安全上限")
        }

        val effectiveMethod = if (config.protocol == ApiSyncProtocol.WEBDAV_FILE) {
            "PUT"
        } else {
            config.writeMethod.name
        }
        val reqBody = bodyBytes.toRequestBody("application/json; charset=utf-8".toMediaType())
        val requestBuilder = Request.Builder()
            .url(url)
            .method(effectiveMethod, reqBody)
            .header("Accept", "application/json")
            .header("X-Luma-Encrypted", if (encrypted) "e2ee-v1" else "none")
        if (baseRevision.isNotBlank()) {
            requestBuilder.header("X-Luma-Base-Revision", baseRevision)
            if (config.protocol == ApiSyncProtocol.WEBDAV_FILE) {
                requestBuilder.header("If-Match", "\"${baseRevision.trim('"')}\"")
            }
        }

        attachAuthAndSecurityHeaders(
            builder = requestBuilder,
            config = config,
            method = effectiveMethod,
            url = url,
            deviceId = deviceId,
            hmacSecret = hmacSecret,
            bodyBytes = bodyBytes
        )

        val startMs = System.currentTimeMillis()
        val response = try {
            secureClient.newCall(requestBuilder.build()).execute()
        } catch (e: IOException) {
            throw IOException("推送快照至 API 失败：${sanitizeError(e.localizedMessage, config)}")
        }
        response.use { resp ->
            val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val code = resp.code
            if (code in 300..399) {
                throw SecurityException("推送接口返回重定向 ($code)，为防止令牌跨站泄露已自动拦截")
            }
            if (code == 401 || code == 403) {
                throw SecurityException("推送鉴权失败 (HTTP $code)，请检查写入权限与密钥配置")
            }
            if (code == 409 || code == 412) {
                throw IOException("远端数据已被其他设备更新（版本冲突 HTTP $code），请重新点击「双向安全同步」合并差异后再推送")
            }
            if (code !in 200..299) {
                throw IOException("推送快照失败：服务端返回 HTTP $code")
            }

            val respBytes = runCatching { readBoundedResponseBytes(resp) }.getOrDefault(ByteArray(0))
            val bodyRev = runCatching {
                if (respBytes.isNotEmpty()) JSONObject(String(respBytes, Charsets.UTF_8)).optString("revision", "") else ""
            }.getOrDefault("")
            val newRev = resp.header("ETag").orEmpty().trim('"')
                .ifBlank { resp.header("X-Luma-Revision").orEmpty() }
                .ifBlank { bodyRev }
                .ifBlank { ApiSyncCrypto.sha256Hex(bodyBytes).take(16) }

            ApiSyncPushResult(
                revision = newRev,
                bytesSent = bodyBytes.size,
                encrypted = encrypted,
                httpStatus = code,
                latencyMs = latencyMs
            )
        }
    }

    private fun attachAuthAndSecurityHeaders(
        builder: Request.Builder,
        config: ApiSyncConfig,
        method: String,
        url: HttpUrl,
        deviceId: String,
        hmacSecret: String,
        bodyBytes: ByteArray
    ) {
        val timestampSec = System.currentTimeMillis() / 1000L
        val nonce = ApiSyncCrypto.randomNonceHex(16)
        val bodySha256 = ApiSyncCrypto.sha256Hex(bodyBytes)

        when (config.authMode) {
            ApiSyncAuthMode.BEARER_TOKEN -> {
                val token = secureStore.decryptSecret(config.encryptedAuthToken).trim()
                if (token.isNotEmpty()) {
                    builder.header("Authorization", "Bearer $token")
                }
            }
            ApiSyncAuthMode.CUSTOM_HEADER -> {
                val token = secureStore.decryptSecret(config.encryptedAuthToken).trim()
                val headerName = config.customHeaderName.trim().ifBlank { "X-API-Key" }
                if (!ApiSyncEndpointValidator.validateCustomHeaderName(headerName)) {
                    throw SecurityException("自定义鉴权请求头名称非法，仅允许字母、数字与短横线")
                }
                if (token.isNotEmpty()) {
                    builder.header(headerName, token)
                }
            }
            ApiSyncAuthMode.BASIC_AUTH -> {
                val password = secureStore.decryptSecret(config.encryptedBasicPassword)
                val user = config.basicUsername.trim()
                if (user.isNotEmpty() || password.isNotEmpty()) {
                    val encoded = Base64.encodeToString("$user:$password".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    builder.header("Authorization", "Basic $encoded")
                }
            }
        }

        builder.header("X-Luma-Sync-Protocol", "1")
        builder.header("X-Luma-Device-Id", deviceId)
        builder.header("X-Luma-Timestamp", timestampSec.toString())
        builder.header("X-Luma-Nonce", nonce)
        builder.header("X-Luma-Payload-Sha256", bodySha256)

        if (hmacSecret.isNotBlank()) {
            val sig = ApiSyncCrypto.computeRequestSignature(
                hmacSecret = hmacSecret,
                method = method,
                canonicalPath = url.encodedPath,
                timestampSec = timestampSec,
                nonce = nonce,
                bodySha256Hex = bodySha256
            )
            builder.header("X-Luma-Signature", sig)
        }
    }

    private fun readBoundedResponseBytes(resp: okhttp3.Response): ByteArray {
        val body = resp.body ?: return ByteArray(0)
        val contentLength = body.contentLength()
        if (contentLength > ApiSyncCrypto.MAX_WIRE_BYTES) {
            throw SecurityException("远端响应体积超过 16MB 安全上限，已中止下载")
        }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        body.byteStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > ApiSyncCrypto.MAX_WIRE_BYTES) {
                    throw SecurityException("远端响应数据流超过 16MB 安全上限，已中止下载")
                }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun sanitizeError(raw: String?, config: ApiSyncConfig): String {
        var msg = raw.orEmpty().ifBlank { "网络不可达或连接超时" }
        val secrets = listOf(
            secureStore.decryptSecret(config.encryptedAuthToken),
            secureStore.decryptSecret(config.encryptedBasicPassword),
            secureStore.decryptSecret(config.encryptedHmacSecret),
            secureStore.decryptSecret(config.encryptedE2eePassphrase)
        ).filter { it.length >= 4 }
        secrets.forEach { secret -> msg = msg.replace(secret, "[REDACTED]") }
        return msg.take(220)
    }
}

enum class ApiSyncPhase {
    IDLE,
    TESTING,
    PULLING,
    DIFF_PREVIEW,
    COMMITTING,
    COMPLETED,
    ERROR
}

@Immutable
data class ApiSyncUiState(
    val config: ApiSyncConfig = ApiSyncConfig(),
    val phase: ApiSyncPhase = ApiSyncPhase.IDLE,
    val statusHeadline: String = "未开始同步",
    val statusDetail: String = "支持标准 REST API 与 WebDAV，全程 HTTPS + Keystore 加密存储 + 可选端到端加密",
    val checkResult: ApiSyncConnectionCheckResult? = null,
    val diffReport: SyncDiffReport? = null,
    val pendingRemoteRevision: String = "",
    val pendingPushAfterMerge: Boolean = true,
    val pendingRemoteWasEmpty: Boolean = false,
    val commitSummary: SyncCommitSummary? = null,
    val lastPushResult: ApiSyncPushResult? = null,
    val errorMessage: String? = null
) {
    val isBusy: Boolean
        get() = phase == ApiSyncPhase.TESTING || phase == ApiSyncPhase.PULLING || phase == ApiSyncPhase.COMMITTING
}

/**
 * Coordinates end-to-end API Sync lifecycle with safe preview-before-write diffing
 * and atomic double-tap commit protection.
 */
class ApiSyncCoordinator(
    private val financeRepo: FinanceRepository,
    private val secureStore: LocalSecureStore,
    private val scope: CoroutineScope,
    private val onSyncCommitted: (SyncCommitSummary) -> Unit = {}
) {
    private val client = ApiSyncClient(secureStore)
    private val commitGuard = AtomicBoolean(false)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(ApiSyncUiState())
    val state: StateFlow<ApiSyncUiState> = _state.asStateFlow()

    init {
        scope.launch {
            secureStore.apiSyncConfigFlow.collect { cfg ->
                _state.update { it.copy(config = cfg) }
            }
        }
    }

    fun reloadConfig() {
        scope.launch {
            val cfg = secureStore.getApiSyncConfigOnce()
            _state.update { it.copy(config = cfg) }
        }
    }

    fun clearPreviewOrError() {
        activeJob?.cancel()
        _state.update {
            it.copy(
                phase = ApiSyncPhase.IDLE,
                diffReport = null,
                errorMessage = null,
                statusHeadline = "就绪",
                statusDetail = "可随时测试连接或发起双向安全同步"
            )
        }
    }

    fun saveConfig(
        protocol: ApiSyncProtocol,
        endpointUrl: String,
        writeMethod: ApiSyncHttpWriteMethod,
        authMode: ApiSyncAuthMode,
        customHeaderName: String,
        basicUsername: String,
        newAuthTokenPlain: String?,
        newBasicPasswordPlain: String?,
        newHmacSecretPlain: String?,
        newE2eePassphrasePlain: String?,
        clearHmacSecret: Boolean,
        clearE2eePassphrase: Boolean,
        allowPrivateLanHttp: Boolean,
        verifyServerHmacWhenPresent: Boolean,
        includeCategoriesAndTags: Boolean,
        includeRulesAndMemory: Boolean,
        balancePolicy: AccountBalanceMergePolicy,
        onResult: (Boolean, String) -> Unit
    ) {
        val validation = ApiSyncEndpointValidator.validate(endpointUrl, allowPrivateLanHttp)
        if (!validation.isValid) {
            onResult(false, validation.errorMessage ?: "接口地址校验未通过")
            return
        }
        if (authMode == ApiSyncAuthMode.CUSTOM_HEADER && !ApiSyncEndpointValidator.validateCustomHeaderName(customHeaderName)) {
            onResult(false, "自定义请求头名称非法（仅支持字母、数字、短横线、下划线）")
            return
        }
        if (!clearE2eePassphrase && !newE2eePassphrasePlain.isNullOrEmpty() && newE2eePassphrasePlain.length < 6) {
            onResult(false, "端到端加密口令至少需要 6 位字符以保证抗暴力破解强度")
            return
        }
        scope.launch {
            val prev = secureStore.getApiSyncConfigOnce()
            val updated = prev.copy(
                enabled = true,
                protocol = protocol,
                endpointUrl = validation.normalizedUrl,
                writeMethod = writeMethod,
                authMode = authMode,
                customHeaderName = customHeaderName.trim().ifBlank { "X-API-Key" },
                basicUsername = basicUsername.trim(),
                encryptedAuthToken = when {
                    newAuthTokenPlain == null -> prev.encryptedAuthToken
                    newAuthTokenPlain.isBlank() -> ""
                    else -> secureStore.encryptSecret(newAuthTokenPlain.trim())
                },
                encryptedBasicPassword = when {
                    newBasicPasswordPlain == null -> prev.encryptedBasicPassword
                    newBasicPasswordPlain.isBlank() -> ""
                    else -> secureStore.encryptSecret(newBasicPasswordPlain)
                },
                encryptedHmacSecret = when {
                    clearHmacSecret -> ""
                    newHmacSecretPlain.isNullOrBlank() -> prev.encryptedHmacSecret
                    else -> secureStore.encryptSecret(newHmacSecretPlain.trim())
                },
                encryptedE2eePassphrase = when {
                    clearE2eePassphrase -> ""
                    newE2eePassphrasePlain.isNullOrBlank() -> prev.encryptedE2eePassphrase
                    else -> secureStore.encryptSecret(newE2eePassphrasePlain)
                },
                allowPrivateLanHttp = allowPrivateLanHttp,
                verifyServerHmacWhenPresent = verifyServerHmacWhenPresent,
                includeCategoriesAndTags = includeCategoriesAndTags,
                includeRulesAndMemory = includeRulesAndMemory,
                balancePolicy = balancePolicy
            )
            secureStore.saveApiSyncConfig(updated)
            _state.update {
                it.copy(
                    config = updated,
                    errorMessage = null,
                    statusHeadline = "配置已加密保存",
                    statusDetail = "凭证已使用 Android Keystore 硬件加密落盘"
                )
            }
            onResult(true, "API 同步配置已通过 Android Keystore 加密保存")
        }
    }

    fun testConnection() {
        activeJob?.cancel()
        activeJob = scope.launch {
            val cfg = secureStore.getApiSyncConfigOnce()
            _state.update {
                it.copy(
                    phase = ApiSyncPhase.TESTING,
                    checkResult = null,
                    errorMessage = null,
                    statusHeadline = "正在验证 TLS 通道与鉴权…",
                    statusDetail = "校验接口可达性、凭证权限与端到端解密能力"
                )
            }
            try {
                val res = client.testConnection(cfg)
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.IDLE,
                        checkResult = res,
                        errorMessage = null,
                        statusHeadline = "安全连通性校验通过",
                        statusDetail = res.message
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "API connection test failed: ${e.message}")
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.ERROR,
                        errorMessage = e.message ?: "连接测试失败",
                        statusHeadline = "连接校验未通过",
                        statusDetail = e.message ?: "请检查接口地址、鉴权与加密口令"
                    )
                }
            }
        }
    }

    /**
     * Pulls remote snapshot, decrypts E2EE if encrypted, runs O(N+M) deduplication diff against local DB,
     * and pauses on [ApiSyncPhase.DIFF_PREVIEW] so the user sees exact additions & skipped duplicates before writing.
     */
    fun startSyncPreview(pushAfterMerge: Boolean) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val cfg = secureStore.getApiSyncConfigOnce()
            _state.update {
                it.copy(
                    phase = ApiSyncPhase.PULLING,
                    diffReport = null,
                    commitSummary = null,
                    lastPushResult = null,
                    errorMessage = null,
                    pendingPushAfterMerge = pushAfterMerge,
                    statusHeadline = "正在安全拉取远端快照并计算去重差异…",
                    statusDetail = "下载密文 → 校验完整性 → O(N+M) 双层去重比对"
                )
            }
            try {
                val syncScope = SyncScopeOptions(
                    includeCategoriesAndTags = cfg.includeCategoriesAndTags,
                    includeRulesAndMemory = cfg.includeRulesAndMemory
                )
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android 设备" }
                val pulled = client.pullRemoteSnapshot(cfg)
                val localPayload = financeRepo.buildSyncSnapshot(deviceName, syncScope)

                val remotePayload = pulled.payload ?: SyncSnapshotPayload(
                    deviceName = "远端云端库（尚未初始化）"
                )
                val diff = withContext(Dispatchers.Default) {
                    SyncDiffEngine.computeDiff(
                        local = localPayload,
                        remote = remotePayload,
                        transportLabel = if (cfg.hasE2eeEnabled) "${cfg.protocol.label} · E2EE" else cfg.protocol.label,
                        scope = syncScope
                    )
                }
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.DIFF_PREVIEW,
                        diffReport = diff,
                        pendingRemoteRevision = pulled.revision,
                        pendingRemoteWasEmpty = !pulled.remoteExists,
                        statusHeadline = if (!pulled.remoteExists) {
                            "远端尚无数据，准备首次推送 ${localPayload.transactions.size} 笔本机账单"
                        } else {
                            "差异分析完成：本机将新增 ${diff.newTransactions.size} 笔，自动去重 ${diff.totalDuplicateTxCount} 笔"
                        },
                        statusDetail = "确认后将原子写入本地数据库" + if (pushAfterMerge) "并同步回推合并后的最新快照" else ""
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "API pull preview failed: ${e.message}")
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.ERROR,
                        errorMessage = e.message ?: "拉取远端差异失败",
                        statusHeadline = "拉取同步失败",
                        statusDetail = e.message ?: "请检查网络与接口配置"
                    )
                }
            }
        }
    }

    fun confirmAndCommitPreview(balancePolicy: AccountBalanceMergePolicy) {
        if (!commitGuard.compareAndSet(false, true)) return
        val snap = _state.value
        val diff = snap.diffReport
        if (snap.phase != ApiSyncPhase.DIFF_PREVIEW || diff == null) {
            commitGuard.set(false)
            return
        }
        activeJob = scope.launch {
            try {
                val cfg = secureStore.getApiSyncConfigOnce()
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.COMMITTING,
                        errorMessage = null,
                        statusHeadline = "正在原子合并本地账本…",
                        statusDetail = if (snap.pendingPushAfterMerge) "写入完成后将自动加密推送合并快照" else "正在写入本地 Room 数据库"
                    )
                }
                val summary = if (!snap.pendingRemoteWasEmpty && diff.hasAnyLocalChanges) {
                    financeRepo.applySyncMerge(diff, balancePolicy)
                } else {
                    SyncCommitSummary(
                        importedTxCount = 0,
                        skippedDuplicateCount = diff.totalDuplicateTxCount,
                        createdAccountCount = 0,
                        mergedAccountCount = 0,
                        createdLedgerCount = 0,
                        importedCategoryCount = 0,
                        importedTagCount = 0,
                        importedRuleCount = 0,
                        importedLearnedCount = 0,
                        peerDeviceName = cfg.protocol.label
                    )
                }

                var pushRes: ApiSyncPushResult? = null
                if (snap.pendingPushAfterMerge) {
                    _state.update {
                        it.copy(
                            statusHeadline = if (cfg.hasE2eeEnabled) "正在 AES-256-GCM 加密并推送合并快照…" else "正在推送合并快照至 API…",
                            statusDetail = "附带 SHA-256 完整性校验与防重放时间戳"
                        )
                    }
                    val syncScope = SyncScopeOptions(
                        includeCategoriesAndTags = cfg.includeCategoriesAndTags,
                        includeRulesAndMemory = cfg.includeRulesAndMemory
                    )
                    val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android 设备" }
                    val mergedPayload = financeRepo.buildSyncSnapshot(deviceName, syncScope)
                    pushRes = client.pushLocalSnapshot(cfg, mergedPayload, baseRevision = snap.pendingRemoteRevision)
                }

                val summaryText = buildString {
                    append("合并 +${summary.importedTxCount} 笔")
                    if (summary.skippedDuplicateCount > 0) append(" · 去重 ${summary.skippedDuplicateCount} 笔")
                    if (summary.importedCheckInDaysCount > 0) append(" · 连续记录 +${summary.importedCheckInDaysCount} 天")
                    if (pushRes != null) append(" · 已推送 ${pushRes.bytesSent / 1024}KB")
                    if (pushRes?.encrypted == true) append(" (E2EE)")
                }
                secureStore.recordApiSyncResult(
                    syncedAtMs = System.currentTimeMillis(),
                    revision = pushRes?.revision ?: snap.pendingRemoteRevision,
                    summary = summaryText
                )

                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.COMPLETED,
                        diffReport = null,
                        commitSummary = summary,
                        lastPushResult = pushRes,
                        statusHeadline = if (snap.pendingPushAfterMerge) "双向 API 同步已完成" else "远端差异已安全合并至本机",
                        statusDetail = summaryText
                    )
                }
                onSyncCommitted(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "API commit/push failed: ${e.message}")
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.ERROR,
                        errorMessage = e.message ?: "提交同步失败",
                        statusHeadline = "同步提交未完成",
                        statusDetail = e.message ?: "请稍后重试"
                    )
                }
            } finally {
                commitGuard.set(false)
            }
        }
    }

    fun pushDirectSnapshot() {
        activeJob?.cancel()
        activeJob = scope.launch {
            val cfg = secureStore.getApiSyncConfigOnce()
            _state.update {
                it.copy(
                    phase = ApiSyncPhase.COMMITTING,
                    diffReport = null,
                    errorMessage = null,
                    statusHeadline = if (cfg.hasE2eeEnabled) "正在 AES-256-GCM 加密并上传本机快照…" else "正在上传本机快照至 API…",
                    statusDetail = "使用安全请求头与完整性校验传输"
                )
            }
            try {
                val syncScope = SyncScopeOptions(
                    includeCategoriesAndTags = cfg.includeCategoriesAndTags,
                    includeRulesAndMemory = cfg.includeRulesAndMemory
                )
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android 设备" }
                val payload = financeRepo.buildSyncSnapshot(deviceName, syncScope)
                val pushRes = client.pushLocalSnapshot(cfg, payload)
                val summaryText = "直接推送 ${payload.transactions.size} 笔 (${pushRes.bytesSent / 1024}KB)" +
                    if (pushRes.encrypted) " · E2EE" else ""
                secureStore.recordApiSyncResult(
                    syncedAtMs = System.currentTimeMillis(),
                    revision = pushRes.revision,
                    summary = summaryText
                )
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.COMPLETED,
                        lastPushResult = pushRes,
                        statusHeadline = "本机快照已安全推送至 API",
                        statusDetail = "$summaryText · 耗时 ${pushRes.latencyMs}ms"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "API direct push failed: ${e.message}")
                _state.update {
                    it.copy(
                        phase = ApiSyncPhase.ERROR,
                        errorMessage = e.message ?: "推送失败",
                        statusHeadline = "推送至 API 失败",
                        statusDetail = e.message ?: "请检查网络与接口写入权限"
                    )
                }
            }
        }
    }

    companion object {
        private const val TAG = "ApiSyncCoordinator"

        const val PROTOCOL_SPEC_TEMPLATE = """
文文拾光 (ww.folio) REST / WebDAV 安全同步协议 (v1)
1. 鉴权请求头（永不放进 URL 参数）：
   - Bearer 模式: Authorization: Bearer <TOKEN>
   - 自定义头模式: <Custom-Header>: <KEY>
   - WebDAV Basic: Authorization: Basic base64(user:pass)
2. 防重放与完整性请求头：
   - X-Luma-Device-Id: 16位设备指纹
   - X-Luma-Timestamp: Unix 秒级时间戳（允许 ±300s）
   - X-Luma-Nonce: 32位随机十六进制数
   - X-Luma-Payload-Sha256: 请求体 SHA-256（GET 为空串哈希）
   - X-Luma-Signature (配置 HMAC 密钥时):
     HMAC-SHA256(secret, "<METHOD>\n<PATH>\n<TS>\n<NONCE>\n<BODY_SHA256>")
3. 接口契约：
   - GET <endpoint>: 返回 200 JSON 快照（或 {"revision":"...","data":{...}}），首次无数据返回 404/204
   - PUT / POST <endpoint>: 接收 JSON 快照（可选 E2EE 密文格式 luma-e2ee-v1），建议返回 ETag 或 {"revision":"..."}
        """
    }
}
