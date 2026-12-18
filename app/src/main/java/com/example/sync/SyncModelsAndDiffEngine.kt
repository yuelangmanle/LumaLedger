package com.example.sync

import androidx.compose.runtime.Immutable
import com.example.ai.ApiProfile
import com.example.ai.CloudModelPoolConfig
import com.example.ai.CloudPoolStrategy
import com.example.ai.CustomLocalRule
import com.example.ai.LearnedCorrectionRule
import com.example.ai.LocalRuleEngine
import com.example.ai.ScenarioRouting
import com.example.ai.UserLearningEngine
import com.example.data.AccountEntity
import com.example.data.CustomCategorySpec
import com.example.data.LedgerEntity
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import com.example.data.normalizeTagsCsv
import com.example.media.TransactionMediaCodec
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * How the user initiates pairing between two LumaLedger phones (Trigger Layer).
 * Independent of which underlying data transport moves the encrypted snapshot.
 */
enum class SyncTriggerMethod(val label: String, val subtitle: String) {
    NFC_TAP("NFC 碰一碰", "两机轻触背部秒连"),
    QR_CODE("二维码扫码", "展示二维码或相机直扫"),
    CODE_OR_IP("口令 / IP", "粘贴配对口令或手输直连")
}

/**
 * Underlying physical data transport channel selected by the user (Transport Layer).
 * When [autoFallback] is enabled, failure on the preferred channel automatically fails over
 * along the remaining channels in deterministic priority order.
 */
enum class SyncTransportChannel(val label: String, val shortLabel: String, val subtitle: String) {
    LAN_WIFI("局域网 Wi-Fi", "局域网", "同 Wi-Fi / 热点极速直传"),
    WIFI_DIRECT("Wi-Fi 直连", "Wi-Fi直连", "无路由器点对点高速直传"),
    BLUETOOTH("蓝牙离线", "蓝牙", "纯无网户外稳定兜底直传");

    fun buildFailoverChain(allowFallback: Boolean): List<SyncTransportChannel> {
        if (!allowFallback) return listOf(this)
        return when (this) {
            LAN_WIFI -> listOf(LAN_WIFI, WIFI_DIRECT, BLUETOOTH)
            WIFI_DIRECT -> listOf(WIFI_DIRECT, LAN_WIFI, BLUETOOTH)
            BLUETOOTH -> listOf(BLUETOOTH, WIFI_DIRECT, LAN_WIFI)
        }
    }

    companion object {
        fun fromCode(code: String?): SyncTransportChannel = when (code?.uppercase(Locale.ROOT)) {
            "P2P", "WIFI_DIRECT" -> WIFI_DIRECT
            "BT", "BLUETOOTH" -> BLUETOOTH
            else -> LAN_WIFI
        }
    }
}

enum class AccountBalanceMergePolicy(val title: String, val subtitle: String) {
    ALIGN_TO_PEER_BALANCES(
        "对齐对端真实余额（双机完全一致）",
        "以对端余额为基准并自动叠加本机独有未同步流水，彻底消除初始余额/手动校准导致的双机差额"
    ),
    APPLY_INCREMENTAL_DELTA(
        "按新增流水自动调账（推荐）",
        "同名账户按新并入的增量流水自动加减余额，新账户直接保留对端余额"
    ),
    KEEP_EXISTING_BALANCES(
        "仅补流水，不改已有余额",
        "适合本机已手动校准真实余额的场景，只合并流水不改动已有账户余额"
    )
}

@Immutable
data class SyncScopeOptions(
    val includeLedgerData: Boolean = true,
    val includeCategoriesAndTags: Boolean = true,
    val includeRulesAndMemory: Boolean = true,
    val includeApiProfiles: Boolean = false,
    val includeMediaAttachments: Boolean = true
) {
    val hasAnySelected: Boolean
        get() = includeLedgerData || includeCategoriesAndTags || includeRulesAndMemory || includeApiProfiles

    val isApiOnlyMode: Boolean
        get() = includeApiProfiles && !includeLedgerData && !includeCategoriesAndTags && !includeRulesAndMemory

    companion object {
        fun ledgerOnly(includeMedia: Boolean = true) = SyncScopeOptions(
            includeLedgerData = true,
            includeCategoriesAndTags = true,
            includeRulesAndMemory = true,
            includeApiProfiles = false,
            includeMediaAttachments = includeMedia
        )

        fun ledgerAndApi(includeMedia: Boolean = true) = SyncScopeOptions(
            includeLedgerData = true,
            includeCategoriesAndTags = true,
            includeRulesAndMemory = true,
            includeApiProfiles = true,
            includeMediaAttachments = includeMedia
        )

        fun apiOnly() = SyncScopeOptions(
            includeLedgerData = false,
            includeCategoriesAndTags = false,
            includeRulesAndMemory = false,
            includeApiProfiles = true,
            includeMediaAttachments = false
        )
    }
}

object SyncApiKeyMask {
    fun mask(rawKey: String): String {
        val clean = rawKey.trim()
        if (clean.isEmpty()) return "未填密钥"
        if (clean.length <= 8) return "••••${clean.takeLast(2)}"
        return "${clean.take(4)}••••${clean.takeLast(4)}"
    }
}

/**
 * Custom AI API profile DTO transferred strictly inside the Protocol v2 AES-256-GCM
 * encrypted P2P snapshot channel between two LumaLedger phones.
 * Never persisted in plaintext, never logged, and immediately re-encrypted on the
 * receiving device using its own Android Keystore key.
 */
@Immutable
data class SyncApiProfileDto(
    val id: String,
    val name: String,
    val baseUrl: String,
    val modelName: String,
    val models: List<String> = emptyList(),
    val visionModels: Set<String> = emptySet(),
    val providerType: String = "custom",
    val sourceTag: String = ApiProfile.SOURCE_LOCAL,
    val rawApiKey: String = "",
    val enableThinking: Boolean = false,
    val supportsVision: Boolean = false
) {
    val effectiveModels: List<String>
        get() = buildList {
            if (modelName.isNotBlank()) add(modelName.trim())
            models.forEach { m ->
                val clean = m.trim()
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
        }

    val hasApiKey: Boolean get() = rawApiKey.isNotBlank()
    val maskedApiKey: String get() = SyncApiKeyMask.mask(rawApiKey)
    val normalizedBaseUrl: String get() = baseUrl.trim().trimEnd('/').lowercase(Locale.ROOT)
}

enum class SyncApiProfileAction {
    NEW,
    UPDATE_EXISTING
}

@Immutable
data class SyncApiProfileDiffItem(
    val profile: SyncApiProfileDto,
    val action: SyncApiProfileAction,
    val existingLocalProfileId: String? = null,
    val existingLocalName: String? = null,
    val willUpdateKey: Boolean = false,
    val addedModelCount: Int = 0
)

@Immutable
data class TrustedSyncDevice(
    val deviceId: String,
    val displayName: String,
    val lastLanIp: String = "",
    val lastLanPort: Int = SyncPairingTicket.DEFAULT_LAN_PORT,
    val lastP2pName: String = "",
    val lastP2pAddress: String = "",
    val lastBtName: String = "",
    val lastBtAddress: String = "",
    val usedChannels: List<String> = emptyList(),
    val lastSyncAt: Long = System.currentTimeMillis(),
    val syncCount: Int = 1
) {
    val shortFingerprint: String
        get() = deviceId.take(6).uppercase(Locale.ROOT)

    companion object {
        /**
         * Merges an incoming connection record into the persistent trusted device list.
         * Devices that connected over LAN yesterday, Wi-Fi Direct today, and Bluetooth tomorrow
         * are automatically unified into ONE device entry by matching stable [deviceId] first,
         * then falling back to normalized name/BT/P2P identity when legacy tickets lacked a deviceId.
         */
        fun mergeIntoList(
            existing: List<TrustedSyncDevice>,
            incomingId: String,
            incomingName: String,
            channel: SyncTransportChannel,
            lanIp: String = "",
            lanPort: Int = SyncPairingTicket.DEFAULT_LAN_PORT,
            p2pName: String = "",
            p2pAddress: String = "",
            btName: String = "",
            btAddress: String = "",
            nowMs: Long = System.currentTimeMillis()
        ): List<TrustedSyncDevice> {
            val cleanId = incomingId.trim()
            val cleanName = incomingName.trim().ifBlank { "另一台光羽手机" }
            val normName = SyncFingerprint.normalizeKey(cleanName)
            val cleanBtMac = btAddress.trim().takeUnless { it == SyncPairingTicket.INVALID_BT_MAC }.orEmpty()

            val matchIdx = existing.indexOfFirst { d ->
                (cleanId.isNotBlank() && d.deviceId.equals(cleanId, ignoreCase = true)) ||
                    (cleanBtMac.isNotBlank() && d.lastBtAddress.equals(cleanBtMac, ignoreCase = true)) ||
                    (p2pAddress.isNotBlank() && d.lastP2pAddress.equals(p2pAddress, ignoreCase = true)) ||
                    (normName.isNotBlank() && SyncFingerprint.normalizeKey(d.displayName) == normName &&
                        (cleanId.isBlank() || d.deviceId.startsWith("legacy_")))
            }

            val updatedList = existing.toMutableList()
            if (matchIdx >= 0) {
                val prev = updatedList[matchIdx]
                val mergedChannels = (prev.usedChannels + channel.name).distinct()
                val resolvedId = when {
                    cleanId.isNotBlank() && !cleanId.startsWith("legacy_") -> cleanId
                    else -> prev.deviceId
                }
                updatedList[matchIdx] = prev.copy(
                    deviceId = resolvedId,
                    displayName = cleanName.ifBlank { prev.displayName },
                    lastLanIp = lanIp.ifBlank { prev.lastLanIp },
                    lastLanPort = if (lanIp.isNotBlank()) lanPort else prev.lastLanPort,
                    lastP2pName = p2pName.ifBlank { prev.lastP2pName },
                    lastP2pAddress = p2pAddress.ifBlank { prev.lastP2pAddress },
                    lastBtName = btName.ifBlank { prev.lastBtName },
                    lastBtAddress = cleanBtMac.ifBlank { prev.lastBtAddress },
                    usedChannels = mergedChannels,
                    lastSyncAt = nowMs,
                    syncCount = prev.syncCount + 1
                )
            } else {
                val finalId = cleanId.ifBlank { "legacy_${normName.ifBlank { nowMs.toString() }}" }
                updatedList.add(
                    0,
                    TrustedSyncDevice(
                        deviceId = finalId,
                        displayName = cleanName,
                        lastLanIp = lanIp,
                        lastLanPort = lanPort,
                        lastP2pName = p2pName,
                        lastP2pAddress = p2pAddress,
                        lastBtName = btName,
                        lastBtAddress = cleanBtMac,
                        usedChannels = listOf(channel.name),
                        lastSyncAt = nowMs,
                        syncCount = 1
                    )
                )
            }
            return updatedList.sortedByDescending { it.lastSyncAt }.take(20)
        }

        fun serializeList(list: List<TrustedSyncDevice>): String {
            val arr = JSONArray()
            list.forEach { d ->
                arr.put(JSONObject().apply {
                    put("id", d.deviceId)
                    put("name", d.displayName)
                    put("ip", d.lastLanIp)
                    put("port", d.lastLanPort)
                    put("p2pn", d.lastP2pName)
                    put("p2pa", d.lastP2pAddress)
                    put("btn", d.lastBtName)
                    put("bta", d.lastBtAddress)
                    put("ch", JSONArray().apply { d.usedChannels.forEach { put(it) } })
                    put("ts", d.lastSyncAt)
                    put("cnt", d.syncCount)
                })
            }
            return arr.toString()
        }

        fun deserializeList(raw: String?): List<TrustedSyncDevice> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id", "").trim()
                        if (id.isBlank()) continue
                        val chs = mutableListOf<String>()
                        o.optJSONArray("ch")?.let { ca ->
                            for (j in 0 until ca.length()) {
                                val c = ca.optString(j, "").trim()
                                if (c.isNotBlank()) chs += c
                            }
                        }
                        add(
                            TrustedSyncDevice(
                                deviceId = id,
                                displayName = o.optString("name", "已信任手机").ifBlank { "已信任手机" },
                                lastLanIp = o.optString("ip", ""),
                                lastLanPort = o.optInt("port", SyncPairingTicket.DEFAULT_LAN_PORT),
                                lastP2pName = o.optString("p2pn", ""),
                                lastP2pAddress = o.optString("p2pa", ""),
                                lastBtName = o.optString("btn", ""),
                                lastBtAddress = o.optString("bta", ""),
                                usedChannels = chs,
                                lastSyncAt = o.optLong("ts", 0L),
                                syncCount = o.optInt("cnt", 1)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

@Immutable
data class SyncPairingTicket(
    val deviceId: String = "",
    val deviceName: String,
    val hostIp: String = "",
    val port: Int = DEFAULT_LAN_PORT,
    val pin: String = generateSixDigitPin(),
    val p2pAddress: String = "",
    val p2pName: String = "",
    val p2pPort: Int = DEFAULT_WIFI_DIRECT_PORT,
    val p2pSsid: String = "",
    val p2pPass: String = "",
    val btAddress: String = "",
    val btName: String = "",
    val bleAddress: String = "",
    val bleL2capPsm: Int = 0,
    val preferredTransport: SyncTransportChannel = SyncTransportChannel.LAN_WIFI,
    val allowFallback: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    val isDirectEcdhTicket: Boolean
        get() = pin.isBlank()

    fun hasAnyEndpoint(): Boolean =
        hostIp.isNotBlank() || p2pSsid.isNotBlank() || isValidHardwareMac(p2pAddress) || p2pName.isNotBlank() ||
            (bleL2capPsm > 0 && isValidHardwareMac(bleAddress)) ||
            isValidHardwareMac(btAddress) || btName.isNotBlank()

    fun supportsChannel(channel: SyncTransportChannel): Boolean = when (channel) {
        SyncTransportChannel.LAN_WIFI -> hostIp.isNotBlank()
        SyncTransportChannel.WIFI_DIRECT -> p2pSsid.isNotBlank() || isValidHardwareMac(p2pAddress) || p2pName.isNotBlank()
        SyncTransportChannel.BLUETOOTH -> (bleL2capPsm > 0 && isValidHardwareMac(bleAddress)) ||
            isValidHardwareMac(btAddress) || btName.isNotBlank()
    }

    fun toUriString(): String {
        fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
        val prefCode = when (preferredTransport) {
            SyncTransportChannel.LAN_WIFI -> "LAN"
            SyncTransportChannel.WIFI_DIRECT -> "P2P"
            SyncTransportChannel.BLUETOOTH -> "BT"
        }
        val parts = mutableListOf(
            "v=2",
            "name=${enc(deviceName.take(24))}",
            "pin=${enc(pin)}",
            "pref=$prefCode",
            "fb=${if (allowFallback) "1" else "0"}"
        )
        if (deviceId.isNotBlank()) {
            parts += "did=${enc(deviceId.take(24))}"
        }
        if (hostIp.isNotBlank()) {
            parts += "ip=${enc(hostIp)}"
            parts += "port=$port"
        }
        if (isValidHardwareMac(p2pAddress)) {
            parts += "p2p=${enc(p2pAddress)}"
        }
        if (p2pName.isNotBlank()) {
            parts += "p2pn=${enc(p2pName.take(24))}"
        }
        if (p2pSsid.isNotBlank() && p2pPass.isNotBlank()) {
            parts += "ps=${enc(p2pSsid.take(36))}"
            parts += "pp=${enc(p2pPass.take(32))}"
        }
        if (p2pPort != DEFAULT_WIFI_DIRECT_PORT) {
            parts += "p2pp=$p2pPort"
        }
        if (isValidHardwareMac(btAddress)) {
            parts += "bt=${enc(btAddress)}"
        }
        if (btName.isNotBlank()) {
            parts += "btn=${enc(btName.take(24))}"
        }
        if (bleL2capPsm > 0) {
            parts += "psm=$bleL2capPsm"
            if (isValidHardwareMac(bleAddress)) {
                parts += "ba=${enc(bleAddress)}"
            }
        }
        return "luma://sync?${parts.joinToString("&")}"
    }

    /**
     * Compact monospace optical line rendered beneath the QR code so the built-in
     * CameraX + ML Kit OCR scanner can lock on in <150ms without needing extra libraries.
     */
    fun toCompactOpticalTag(): String = when {
        hostIp.isNotBlank() -> "LUMA $hostIp:$port #$pin"
        btName.isNotBlank() -> "LUMA BT:${btName.take(18)} #$pin"
        p2pName.isNotBlank() -> "LUMA P2P:${p2pName.take(18)} #$pin"
        else -> "LUMA PIN #$pin"
    }

    companion object {
        const val DEFAULT_LAN_PORT = 39482
        const val DEFAULT_WIFI_DIRECT_PORT = 39483
        const val UDP_BEACON_PORT = 39484
        const val BT_SERVICE_UUID = "6f3e4b20-9a14-4d6f-8f4e-77a9e6c14201"
        const val BT_SERVICE_NAME = "LumaLedgerSync"
        const val INVALID_BT_MAC = "02:00:00:00:00:00"
        const val ZERO_MAC = "00:00:00:00:00:00"

        fun isValidHardwareMac(mac: String?): Boolean {
            val m = mac?.trim().orEmpty()
            return m.length == 17 &&
                !m.equals(INVALID_BT_MAC, ignoreCase = true) &&
                !m.equals(ZERO_MAC, ignoreCase = true)
        }

        private val OPTICAL_LAN_REGEX = Regex(
            """(?:LUMA\s+)?(\d{1,3}(?:\.\d{1,3}){3})\s*[:：]\s*(\d{2,5})\s*[#＃\s]+(\d{6})""",
            RegexOption.IGNORE_CASE
        )
        private val OPTICAL_BT_REGEX = Regex(
            """LUMA\s+BT\s*[:：]\s*([^\r\n#＃]+?)\s*[#＃]+\s*(\d{6})""",
            RegexOption.IGNORE_CASE
        )
        private val OPTICAL_P2P_REGEX = Regex(
            """LUMA\s+P2P\s*[:：]\s*([^\r\n#＃]+?)\s*[#＃]+\s*(\d{6})""",
            RegexOption.IGNORE_CASE
        )

        private val OPTICAL_PIN_ONLY_REGEX = Regex(
            """LUMA[^\r\n]*[#＃]\s*(\d{6})""",
            RegexOption.IGNORE_CASE
        )

        fun extractOpticalSixDigitPin(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return null
            return OPTICAL_PIN_ONLY_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        }

        fun generateSixDigitPin(): String {
            val rnd = SecureRandom()
            return String.format(Locale.US, "%06d", rnd.nextInt(1_000_000))
        }

        fun parseFromUriOrText(raw: String?): SyncPairingTicket? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return null

            val uriIdx = trimmed.indexOf("luma://sync", ignoreCase = true)
            if (uriIdx >= 0) {
                val uriStr = trimmed.substring(uriIdx).lineSequence().first().trim()
                val query = uriStr.substringAfter("?", "")
                if (query.isNotBlank()) {
                    val map = mutableMapOf<String, String>()
                    query.split("&").forEach { pair ->
                        val eq = pair.indexOf('=')
                        if (eq > 0) {
                            val k = pair.substring(0, eq)
                            val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }
                                .getOrDefault(pair.substring(eq + 1))
                            map[k] = v
                        }
                    }
                    val pin = map["pin"].orEmpty().filter { it.isDigit() }
                    val ip = map["ip"].orEmpty().trim()
                    val p2p = map["p2p"].orEmpty().trim().takeIf { isValidHardwareMac(it) }.orEmpty()
                    val p2pn = map["p2pn"].orEmpty().trim()
                    val ps = map["ps"].orEmpty().trim()
                    val pp = map["pp"].orEmpty().trim()
                    val bt = map["bt"].orEmpty().trim().takeIf { isValidHardwareMac(it) }.orEmpty()
                    val btn = map["btn"].orEmpty().trim()
                    val ba = map["ba"].orEmpty().trim().takeIf { isValidHardwareMac(it) }.orEmpty()
                    val psm = map["psm"]?.toIntOrNull()?.takeIf { it > 0 } ?: 0
                    val hasAny = ip.isNotBlank() || ps.isNotBlank() || p2p.isNotBlank() || p2pn.isNotBlank() ||
                        (psm > 0 && ba.isNotBlank()) || bt.isNotBlank() || btn.isNotBlank()
                    if (pin.length == 6 && hasAny) {
                        val pref = SyncTransportChannel.fromCode(map["pref"] ?: map["mode"])
                        return SyncPairingTicket(
                            deviceId = map["did"].orEmpty().trim(),
                            deviceName = map["name"].orEmpty().ifBlank { "另一台光羽手机" },
                            hostIp = ip,
                            port = map["port"]?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_LAN_PORT,
                            pin = pin,
                            p2pAddress = p2p,
                            p2pName = p2pn,
                            p2pPort = map["p2pp"]?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_WIFI_DIRECT_PORT,
                            p2pSsid = ps,
                            p2pPass = pp,
                            btAddress = bt,
                            btName = btn,
                            bleAddress = ba,
                            bleL2capPsm = psm,
                            preferredTransport = pref,
                            allowFallback = map["fb"] != "0"
                        )
                    }
                }
            }

            // Optical OCR or manual paste fallback: LAN "LUMA 192.168.1.8:39482 #123456"
            OPTICAL_LAN_REGEX.find(trimmed)?.let { match ->
                val ip = match.groupValues[1]
                val port = match.groupValues[2].toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_LAN_PORT
                val pin = match.groupValues[3]
                return SyncPairingTicket(
                    deviceName = "扫码配对设备",
                    hostIp = ip,
                    port = port,
                    pin = pin,
                    preferredTransport = SyncTransportChannel.LAN_WIFI,
                    allowFallback = true
                )
            }

            // Optical OCR fallback: Offline Bluetooth "LUMA BT:Xiaomi15 #123456"
            OPTICAL_BT_REGEX.find(trimmed)?.let { match ->
                val btName = match.groupValues[1].trim()
                val pin = match.groupValues[2]
                if (btName.isNotBlank()) {
                    return SyncPairingTicket(
                        deviceName = btName,
                        pin = pin,
                        btName = btName,
                        preferredTransport = SyncTransportChannel.BLUETOOTH,
                        allowFallback = true
                    )
                }
            }

            // Optical OCR fallback: Wi-Fi Direct "LUMA P2P:Xiaomi15 #123456"
            OPTICAL_P2P_REGEX.find(trimmed)?.let { match ->
                val p2pName = match.groupValues[1].trim()
                val pin = match.groupValues[2]
                if (p2pName.isNotBlank()) {
                    return SyncPairingTicket(
                        deviceName = p2pName,
                        pin = pin,
                        p2pName = p2pName,
                        preferredTransport = SyncTransportChannel.WIFI_DIRECT,
                        allowFallback = true
                    )
                }
            }
            return null
        }
    }
}

@Immutable
data class SyncLedgerDto(
    val name: String,
    val accentHex: Long,
    val iconKey: String,
    val defaultCurrency: String,
    val isDefault: Boolean
)

@Immutable
data class SyncAccountDto(
    val name: String,
    val type: String,
    val balance: Double,
    val accentHex: Long,
    val iconKey: String,
    val isLiability: Boolean
)

@Immutable
data class SyncTxDto(
    val syncHash: String,
    val ledgerName: String,
    val accountName: String, // "" means NO_ACCOUNT_ID
    val targetAccountName: String,
    val type: String,
    val amountCny: Double,
    val originalAmount: Double,
    val currencyCode: String,
    val exchangeRate: Double,
    val categoryId: String,
    val note: String,
    val timestamp: Long,
    val entrySource: String,
    val reimburseStatus: String,
    val splitAmount: Double,
    val tagsCsv: String,
    val refundTargetHash: String,
    val refundedAmountCny: Double,
    val journalBody: String = "",
    val mediaAttachmentsJson: String = "",
    val memoryUpdatedAt: Long = 0L
)

@Immutable
data class SyncMediaFileDescriptor(
    val id: String,
    val vaultFileName: String,
    val kind: String,
    val displayName: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L
)

@Immutable
data class SyncMemoryUpdateDiff(
    val localSyncHash: String,
    val remoteTx: SyncTxDto,
    val localMemoryUpdatedAt: Long,
    val remoteMemoryUpdatedAt: Long,
    val remoteIncludedMedia: Boolean = true
)

@Immutable
data class SyncStreakDto(
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val lastRecordDate: String = "",
    val checkInDates: Set<String> = emptySet(),
    val unlockedBadges: Set<String> = emptySet()
)

data class StreakMergeResult(
    val currentStreak: Int,
    val bestStreak: Int,
    val lastRecordDate: String,
    val mergedCheckInDates: Set<String>,
    val mergedBadges: Set<String>,
    val newlyAddedDatesCount: Int,
    val newlyUnlockedBadges: List<String>
)

/**
 * Pure deterministic continuous check-in streak & badge merge calculator (API 24+ safe).
 * Merges check-in day sets by union (`local ∪ remote ∪ inferredTxDays`) and computes the
 * active continuous streak ending on [todayKey] or [yesterdayKey], ensuring both phones
 * converge on identical continuous recording stats after bidirectional sync.
 */
object StreakMergeCalculator {
    private val DAY_KEY_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")

    fun todayAndYesterdayKeys(nowMs: Long = System.currentTimeMillis()): Pair<String, String> {
        val cal = java.util.Calendar.getInstance(Locale.US).apply { timeInMillis = nowMs }
        val today = formatCalendarDay(cal)
        cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
        val yesterday = formatCalendarDay(cal)
        return today to yesterday
    }

    fun dayKeysFromTimestamps(timestamps: Iterable<Long>, maxDays: Int = 365): Set<String> {
        val cal = java.util.Calendar.getInstance(Locale.US)
        val out = LinkedHashSet<String>()
        for (ts in timestamps) {
            if (ts <= 0L) continue
            cal.timeInMillis = ts
            out.add(formatCalendarDay(cal))
        }
        return out.sortedDescending().take(maxDays).toSet()
    }

    fun computeStreakEndingAtTodayOrYesterday(
        dates: Set<String>,
        todayKey: String,
        yesterdayKey: String
    ): Int {
        val anchor = when {
            todayKey in dates -> todayKey
            yesterdayKey in dates -> yesterdayKey
            else -> return 0
        }
        val cal = parseDayKey(anchor) ?: return 0
        var count = 0
        while (true) {
            val key = formatCalendarDay(cal)
            if (key in dates) {
                count++
                cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
            } else {
                break
            }
        }
        return count
    }

    fun merge(
        localDates: Set<String>,
        localCurrentStreak: Int,
        localBestStreak: Int,
        localLastRecordDate: String,
        localBadges: Set<String>,
        remoteStreak: SyncStreakDto?,
        extraInferredDates: Set<String> = emptySet(),
        todayKey: String,
        yesterdayKey: String
    ): StreakMergeResult {
        val cleanLocalDates = localDates.filterTo(LinkedHashSet()) { DAY_KEY_REGEX.matches(it) }
        val incomingDates = buildSet {
            remoteStreak?.checkInDates?.forEach { if (DAY_KEY_REGEX.matches(it)) add(it) }
            extraInferredDates.forEach { if (DAY_KEY_REGEX.matches(it)) add(it) }
        }
        val combinedSorted = (cleanLocalDates + incomingDates)
            .sortedDescending()
            .take(365)
            .toSet()
        val newlyAddedDatesCount = combinedSorted.count { it !in cleanLocalDates }

        val computedConsecutive = computeStreakEndingAtTodayOrYesterday(
            dates = combinedSorted,
            todayKey = todayKey,
            yesterdayKey = yesterdayKey
        )
        val localStillActiveFallback =
            if (localLastRecordDate == todayKey || localLastRecordDate == yesterdayKey) localCurrentStreak else 0
        val remoteStillActiveFallback =
            if (remoteStreak != null && (remoteStreak.lastRecordDate == todayKey || remoteStreak.lastRecordDate == yesterdayKey)) {
                remoteStreak.currentStreak
            } else 0

        val resolvedCurrent = maxOf(computedConsecutive, localStillActiveFallback, remoteStillActiveFallback)
        val resolvedBest = maxOf(localBestStreak, remoteStreak?.bestStreak ?: 0, resolvedCurrent)
        val resolvedLastDate = listOf(
            localLastRecordDate,
            remoteStreak?.lastRecordDate.orEmpty(),
            combinedSorted.firstOrNull().orEmpty()
        ).filter { DAY_KEY_REGEX.matches(it) }.maxOrNull().orEmpty()

        val mergedBadges = localBadges.toMutableSet()
        val newlyUnlocked = mutableListOf<String>()
        val candidateBadges = buildSet {
            remoteStreak?.unlockedBadges?.forEach { if (it.isNotBlank()) add(it) }
            if (resolvedBest >= 3) add("streak_3")
            if (resolvedBest >= 7) add("streak_7")
        }
        candidateBadges.forEach { badge ->
            if (mergedBadges.add(badge)) newlyUnlocked.add(badge)
        }

        return StreakMergeResult(
            currentStreak = resolvedCurrent,
            bestStreak = resolvedBest,
            lastRecordDate = resolvedLastDate,
            mergedCheckInDates = combinedSorted,
            mergedBadges = mergedBadges,
            newlyAddedDatesCount = newlyAddedDatesCount,
            newlyUnlockedBadges = newlyUnlocked
        )
    }

    private fun parseDayKey(key: String): java.util.Calendar? {
        if (!DAY_KEY_REGEX.matches(key)) return null
        val y = key.substring(0, 4).toIntOrNull() ?: return null
        val m = key.substring(5, 7).toIntOrNull() ?: return null
        val d = key.substring(8, 10).toIntOrNull() ?: return null
        return java.util.Calendar.getInstance(Locale.US).apply {
            clear()
            set(y, m - 1, d, 12, 0, 0)
        }
    }

    private fun formatCalendarDay(cal: java.util.Calendar): String {
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
    }
}

@Immutable
data class SyncSnapshotPayload(
    val protocolVersion: Int = 3,
    val deviceName: String,
    val exportedAt: Long = System.currentTimeMillis(),
    val includeLedgerData: Boolean = true,
    val ledgers: List<SyncLedgerDto> = emptyList(),
    val accounts: List<SyncAccountDto> = emptyList(),
    val transactions: List<SyncTxDto> = emptyList(),
    val includeCategoriesAndTags: Boolean = true,
    val customCategories: List<CustomCategorySpec> = emptyList(),
    val customTags: List<String> = emptyList(),
    val includeRulesAndMemory: Boolean = true,
    val customRules: List<CustomLocalRule> = emptyList(),
    val learnedRules: List<LearnedCorrectionRule> = emptyList(),
    val includeApiProfiles: Boolean = false,
    val apiProfiles: List<SyncApiProfileDto> = emptyList(),
    val apiRouting: ScenarioRouting? = null,
    val cloudModelPool: CloudModelPoolConfig? = null,
    val streakData: SyncStreakDto? = null,
    val includeMediaAttachments: Boolean = false,
    val mediaManifest: List<SyncMediaFileDescriptor> = emptyList()
)

@Immutable
data class SyncAccountDiffItem(
    val accountName: String,
    val isNewAccount: Boolean,
    val isLiability: Boolean,
    val localBalance: Double?,
    val peerBalance: Double,
    val incrementalDeltaCny: Double,
    val newTxCount: Int,
    val localOnlyDeltaCny: Double = 0.0
) {
    /**
     * Exact mathematically converged balance when aligning to peer's baseline:
     * `peerBalance + delta(local-only transactions not yet on peer)`.
     * Ensures BOTH phones converge to the exact same cent after bidirectional sync!
     */
    val alignedTargetBalance: Double
        get() = MoneyMath.roundCents(peerBalance + localOnlyDeltaCny)

    /**
     * True when the two phones' existing same-named account has a different opening/calibrated baseline
     * (i.e. `localBalance + incrementalDelta != peerBalance + localOnlyDelta`).
     */
    val hasBaselineMismatch: Boolean
        get() = !isNewAccount &&
            localBalance != null &&
            abs(MoneyMath.roundCents(localBalance + incrementalDeltaCny) - alignedTargetBalance) >= 0.01
}

@Immutable
data class SyncDiffReport(
    val peerDeviceName: String,
    val transportLabel: String,
    val newLedgers: List<SyncLedgerDto>,
    val newAccounts: List<SyncAccountDto>,
    val accountDiffs: List<SyncAccountDiffItem>,
    val newTransactions: List<SyncTxDto>,
    val exactDuplicateTxCount: Int,
    val fuzzyDuplicateTxCount: Int,
    val peerExpectedNewTxCount: Int,
    val newCustomCategories: List<CustomCategorySpec>,
    val newCustomTags: List<String>,
    val newCustomRules: List<CustomLocalRule>,
    val newLearnedRules: List<LearnedCorrectionRule>,
    val apiProfileDiffs: List<SyncApiProfileDiffItem> = emptyList(),
    val duplicateApiProfileCount: Int = 0,
    val peerExpectedNewApiProfileCount: Int = 0,
    val incomingApiRouting: ScenarioRouting? = null,
    val incomingCloudModelPool: CloudModelPoolConfig? = null,
    val incomingStreakData: SyncStreakDto? = null,
    val newCheckInDatesCount: Int = 0,
    val peerExpectedNewCheckInDatesCount: Int = 0,
    val memoryUpdates: List<SyncMemoryUpdateDiff> = emptyList(),
    val incomingMediaFiles: List<SyncMediaFileDescriptor> = emptyList(),
    val stagedMediaCount: Int = 0,
    val stagedMediaBytes: Long = 0L,
    val peerOfferedMediaCount: Int = 0
) {
    val totalDuplicateTxCount: Int get() = exactDuplicateTxCount + fuzzyDuplicateTxCount
    val mergedExistingAccountCount: Int get() = accountDiffs.count { !it.isNewAccount }
    val mismatchedAccountBalanceCount: Int get() = accountDiffs.count { it.hasBaselineMismatch }
    val hasBalanceBaselineMismatch: Boolean get() = mismatchedAccountBalanceCount > 0
    val newAccountCount: Int get() = newAccounts.size
    val newApiProfileCount: Int get() = apiProfileDiffs.count { it.action == SyncApiProfileAction.NEW }
    val updateApiProfileCount: Int get() = apiProfileDiffs.count { it.action == SyncApiProfileAction.UPDATE_EXISTING }
    val incomingMediaTotalBytes: Long get() = incomingMediaFiles.sumOf { it.sizeBytes.coerceAtLeast(0L) }
    val hasMediaChanges: Boolean get() = incomingMediaFiles.isNotEmpty() || stagedMediaCount > 0
    val hasLedgerChanges: Boolean
        get() = newTransactions.isNotEmpty() || newAccounts.isNotEmpty() || newLedgers.isNotEmpty() || memoryUpdates.isNotEmpty()
    val hasApiChanges: Boolean
        get() = apiProfileDiffs.isNotEmpty() || incomingApiRouting != null ||
            (incomingCloudModelPool != null && incomingCloudModelPool.routeIds.isNotEmpty())
    val hasStreakChanges: Boolean
        get() = newCheckInDatesCount > 0 || (incomingStreakData != null && incomingStreakData.unlockedBadges.isNotEmpty())
    val totalOptionalExtrasCount: Int
        get() = newCustomCategories.size + newCustomTags.size + newCustomRules.size + newLearnedRules.size
    val hasAnyLocalChanges: Boolean
        get() = hasLedgerChanges || hasBalanceBaselineMismatch || totalOptionalExtrasCount > 0 || hasApiChanges || newCheckInDatesCount > 0 || hasMediaChanges
}

@Immutable
data class SyncCommitSummary(
    val importedTxCount: Int,
    val skippedDuplicateCount: Int,
    val createdAccountCount: Int,
    val mergedAccountCount: Int,
    val createdLedgerCount: Int,
    val importedCategoryCount: Int,
    val importedTagCount: Int,
    val importedRuleCount: Int,
    val importedLearnedCount: Int,
    val importedApiProfileCount: Int = 0,
    val updatedApiProfileCount: Int = 0,
    val skippedDuplicateApiCount: Int = 0,
    val importedCheckInDaysCount: Int = 0,
    val syncedCurrentStreak: Int = 0,
    val updatedMemoryCount: Int = 0,
    val importedMediaFileCount: Int = 0,
    val peerDeviceName: String
)

object SyncFingerprint {
    private val SPACE_PUNCT = Regex("""[\s\p{Punct}，。！？、：；（）【】·]+""")
    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private val SHA256_TL = object : ThreadLocal<MessageDigest>() {
        override fun initialValue(): MessageDigest = MessageDigest.getInstance("SHA-256")
    }

    fun normalizeKey(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw.trim().lowercase(Locale.ROOT).replace(SPACE_PUNCT, "")
    }

    /**
     * Non-reversible 8-hex-char pairing match token derived from `(pin, deviceId)`.
     * Advertised over LAN UDP / BLE / Wi-Fi Direct DNS-SD so typing a 6-digit PIN directly
     * auto-matches the exact nearby Luma phone WITHOUT ever broadcasting the plaintext PIN!
     */
    fun pinMatchToken(pin: String, deviceId: String): String {
        val cleanPin = pin.filter { it.isDigit() }
        if (cleanPin.length != 6) return ""
        val md = SHA256_TL.get() ?: MessageDigest.getInstance("SHA-256")
        md.reset()
        val digest = md.digest("LUMA_PIN_MATCH_V1|$cleanPin|${deviceId.trim().lowercase(Locale.ROOT)}".toByteArray(Charsets.UTF_8))
        val hex = CharArray(8)
        for (i in 0 until 4) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = HEX_CHARS[v ushr 4]
            hex[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(hex)
    }

    fun deviceIdHash4Bytes(deviceId: String): ByteArray {
        val md = SHA256_TL.get() ?: MessageDigest.getInstance("SHA-256")
        md.reset()
        return md.digest("LUMA_DID_V1|${deviceId.trim().lowercase(Locale.ROOT)}".toByteArray(Charsets.UTF_8)).copyOf(4)
    }

    fun hexTo4Bytes(hex8: String): ByteArray {
        if (hex8.length < 8) return ByteArray(4)
        return ByteArray(4) { i ->
            hex8.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
    }

    fun bytesToHex(bytes: ByteArray, offset: Int = 0, len: Int = bytes.size - offset): String {
        val safeLen = len.coerceAtLeast(0).coerceAtMost(bytes.size - offset)
        val out = CharArray(safeLen * 2)
        for (i in 0 until safeLen) {
            val v = bytes[offset + i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    fun exactTxHash(
        type: String,
        amountCny: Double,
        currencyCode: String,
        timestampMs: Long,
        categoryId: String,
        accountName: String,
        targetAccountName: String,
        note: String
    ): String {
        val cents = MoneyMath.toCents(amountCny)
        val minuteBucket = Math.floorDiv(timestampMs, 60_000L)
        val canonical = buildString(96) {
            append(type.uppercase(Locale.ROOT))
            append('|').append(cents)
            append('|').append(currencyCode.uppercase(Locale.ROOT))
            append('|').append(minuteBucket)
            append('|').append(categoryId.trim().lowercase(Locale.ROOT))
            append('|').append(normalizeKey(accountName))
            append('|').append(normalizeKey(targetAccountName))
            append('|').append(normalizeKey(note))
        }
        val md = SHA256_TL.get() ?: MessageDigest.getInstance("SHA-256")
        md.reset()
        val digest = md.digest(canonical.toByteArray(Charsets.UTF_8))
        val hex = CharArray(24)
        for (i in 0 until 12) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = HEX_CHARS[v ushr 4]
            hex[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(hex)
    }

    /**
     * Fuzzy same-payment guard for dual-phone auto-capture scenarios:
     * Catches the same payment logged on both phones within ±120 seconds with identical
     * cent-precision amount & type and overlapping note OR matching (category + account).
     */
    fun isFuzzySameTransaction(a: SyncTxDto, b: SyncTxDto): Boolean {
        if (!a.type.equals(b.type, ignoreCase = true)) return false
        if (MoneyMath.toCents(a.amountCny) != MoneyMath.toCents(b.amountCny)) return false
        if (abs(a.timestamp - b.timestamp) > 120_000L) return false

        val noteA = normalizeKey(a.note)
        val noteB = normalizeKey(b.note)
        if (notesFuzzyMatch(noteA, noteB)) return true

        val sameCat = a.categoryId.equals(b.categoryId, ignoreCase = true)
        val accA = normalizeKey(a.accountName)
        val accB = normalizeKey(b.accountName)
        return sameCat && accA.isNotEmpty() && accA == accB
    }

    internal fun notesFuzzyMatch(noteA: String, noteB: String): Boolean = when {
        noteA.isEmpty() && noteB.isEmpty() -> true
        noteA.isEmpty() || noteB.isEmpty() -> false
        noteA == noteB -> true
        noteA.length >= 2 && noteB.contains(noteA) -> true
        noteB.length >= 2 && noteA.contains(noteB) -> true
        else -> false
    }

    fun toSyncTxDtos(
        ledgers: List<LedgerEntity>,
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>
    ): List<SyncTxDto> {
        val ledgerNames = HashMap<Long, String>(ledgers.size * 2)
        var defaultLedgerName = "日常账本"
        ledgers.forEach { l ->
            ledgerNames[l.id] = l.name
            if (l.isDefault) defaultLedgerName = l.name
        }
        val accountNames = HashMap<Long, String>(accounts.size * 2)
        accounts.forEach { a -> accountNames[a.id] = a.name }

        val hashById = HashMap<Long, String>(transactions.size * 2)
        transactions.forEach { tx ->
            val accName = if (tx.accountId <= 0L) "" else accountNames[tx.accountId].orEmpty()
            val targetName = tx.targetAccountId?.let { accountNames[it].orEmpty() }.orEmpty()
            hashById[tx.id] = exactTxHash(
                type = tx.type,
                amountCny = tx.amountCny,
                currencyCode = tx.currencyCode,
                timestampMs = tx.timestamp,
                categoryId = tx.categoryId,
                accountName = accName,
                targetAccountName = targetName,
                note = tx.note
            )
        }
        return transactions.map { tx ->
            val ledgerName = ledgerNames[tx.ledgerId] ?: defaultLedgerName
            val accName = if (tx.accountId <= 0L) "" else accountNames[tx.accountId].orEmpty()
            val targetName = tx.targetAccountId?.let { accountNames[it].orEmpty() }.orEmpty()
            val hash = hashById[tx.id] ?: exactTxHash(
                tx.type, tx.amountCny, tx.currencyCode, tx.timestamp, tx.categoryId, accName, targetName, tx.note
            )
            SyncTxDto(
                syncHash = hash,
                ledgerName = ledgerName,
                accountName = accName,
                targetAccountName = targetName,
                type = tx.type,
                amountCny = MoneyMath.roundCents(tx.amountCny),
                originalAmount = MoneyMath.roundCents(tx.originalAmount),
                currencyCode = tx.currencyCode,
                exchangeRate = tx.exchangeRate,
                categoryId = tx.categoryId,
                note = tx.note,
                timestamp = tx.timestamp,
                entrySource = tx.entrySource,
                reimburseStatus = tx.reimburseStatus,
                splitAmount = MoneyMath.roundCents(tx.splitAmount),
                tagsCsv = normalizeTagsCsv(tx.tagsCsv),
                refundTargetHash = tx.refundTargetTxId?.let { hashById[it].orEmpty() }.orEmpty(),
                refundedAmountCny = MoneyMath.roundCents(tx.refundedAmountCny),
                journalBody = tx.journalBody,
                mediaAttachmentsJson = portableMediaJson(tx.mediaAttachmentsJson),
                memoryUpdatedAt = tx.memoryUpdatedAt
            )
        }
    }

    /**
     * Strips device-local SAF document URIs and local compression rollback backup metadata
     * before placing attachment descriptors onto the wire so the receiving phone imports cleanly.
     */
    fun portableMediaJson(rawJson: String): String {
        if (rawJson.isBlank()) return ""
        val decoded = TransactionMediaCodec.decode(rawJson)
        if (decoded.isEmpty()) return ""
        return TransactionMediaCodec.encode(
            decoded.map { att ->
                att.copy(
                    vaultUriString = "",
                    compressedBackupFileName = "",
                    compressedOriginalSizeBytes = 0L,
                    compressedAtMs = 0L,
                    backupExpiresAtMs = 0L,
                    compressionQualityPct = 0
                )
            }
        )
    }
}

/**
 * Deterministic Latest-Wins conflict resolver for transaction life journals and media attachments.
 * When the same transaction exists on both phones and its journal or media was edited on either phone
 * after a prior sync, the side with the strictly newer [SyncTxDto.memoryUpdatedAt] wins.
 */
object SyncMemoryConflictResolver {
    fun effectiveMemoryTimestamp(tx: SyncTxDto): Long {
        if (tx.memoryUpdatedAt > 0L) return tx.memoryUpdatedAt
        return if (tx.journalBody.isNotBlank() || tx.mediaAttachmentsJson.isNotBlank()) {
            tx.timestamp
        } else {
            0L
        }
    }

    fun mediaSignature(mediaAttachmentsJson: String): String {
        if (mediaAttachmentsJson.isBlank()) return ""
        val items = TransactionMediaCodec.decode(mediaAttachmentsJson)
        if (items.isEmpty()) return ""
        return items
            .sortedBy { "${it.id}|${it.vaultFileName}" }
            .joinToString(";") { "${it.id}|${it.vaultFileName}|${it.kind.name}|${it.sizeBytes}" }
    }

    fun hasMemoryContent(tx: SyncTxDto, checkMedia: Boolean = true): Boolean {
        if (tx.journalBody.isNotBlank()) return true
        if (checkMedia && TransactionMediaCodec.decode(tx.mediaAttachmentsJson).isNotEmpty()) return true
        return false
    }

    fun shouldRemoteWin(
        localTx: SyncTxDto,
        remoteTx: SyncTxDto,
        remoteIncludedMedia: Boolean = true
    ): Boolean {
        val journalDiffers = localTx.journalBody.trim() != remoteTx.journalBody.trim()
        val mediaDiffers = remoteIncludedMedia &&
            mediaSignature(localTx.mediaAttachmentsJson) != mediaSignature(remoteTx.mediaAttachmentsJson)
        if (!journalDiffers && !mediaDiffers) return false

        val localHasContent = hasMemoryContent(localTx, checkMedia = remoteIncludedMedia)
        val remoteHasContent = hasMemoryContent(remoteTx, checkMedia = remoteIncludedMedia)
        val localTs = effectiveMemoryTimestamp(localTx)
        val remoteTs = effectiveMemoryTimestamp(remoteTx)

        // If local has no journal/media at all and remote has content, adopt remote unless local explicitly recorded a newer deletion timestamp
        if (!localHasContent && remoteHasContent && localTx.memoryUpdatedAt == 0L) return true
        return remoteTs > localTs
    }
}

object SyncDiffEngine {
    private const val FUZZY_WINDOW_MS = 120_000L

    private class IndexedFuzzyTx(
        val dto: SyncTxDto,
        val syncHash: String,
        val typeUpper: String,
        val bucketOuterKey: Long,
        val timeBucket: Long,
        val timestamp: Long,
        val normNote: String,
        val normAccount: String,
        val categoryLower: String,
        var consumed: Boolean = false
    ) {
        fun matches(other: IndexedFuzzyTx): Boolean {
            if (bucketOuterKey != other.bucketOuterKey) return false
            if (abs(timestamp - other.timestamp) > FUZZY_WINDOW_MS) return false
            if (typeUpper != other.typeUpper) return false
            if (SyncFingerprint.notesFuzzyMatch(normNote, other.normNote)) return true
            return categoryLower == other.categoryLower &&
                normAccount.isNotEmpty() &&
                normAccount == other.normAccount
        }
    }

    /**
     * O(1) amortized 1-to-1 consumable multiset index for exact hash & ±120s fuzzy matching.
     * Guarantees two legitimate same-minute identical-amount transactions on one phone
     * (e.g., two ¥200.00 transfers/red packets within 60s) NEVER deduplicate against each other!
     */
    private class ConsumableTxMultisetIndex(initialCapacity: Int) {
        private val exactByHash = HashMap<String, MutableList<IndexedFuzzyTx>>(initialCapacity.coerceAtLeast(16))
        private val fuzzyBuckets = HashMap<Long, HashMap<Long, MutableList<IndexedFuzzyTx>>>(initialCapacity.coerceAtLeast(16))

        fun add(tx: IndexedFuzzyTx) {
            exactByHash.getOrPut(tx.syncHash) { ArrayList(1) }.add(tx)
            val byTime = fuzzyBuckets.getOrPut(tx.bucketOuterKey) { HashMap(4) }
            byTime.getOrPut(tx.timeBucket) { ArrayList(2) }.add(tx)
        }

        fun consumeExactMatch(syncHash: String): SyncTxDto? {
            val list = exactByHash[syncHash] ?: return null
            for (i in list.indices) {
                val item = list[i]
                if (!item.consumed) {
                    item.consumed = true
                    return item.dto
                }
            }
            return null
        }

        fun consumeFuzzyMatch(candidate: IndexedFuzzyTx): SyncTxDto? {
            val byTime = fuzzyBuckets[candidate.bucketOuterKey] ?: return null
            val base = candidate.timeBucket
            for (delta in -1L..1L) {
                val list = byTime[base + delta] ?: continue
                for (i in list.indices) {
                    val item = list[i]
                    if (!item.consumed && item.matches(candidate)) {
                        item.consumed = true
                        return item.dto
                    }
                }
            }
            return null
        }
    }

    private fun indexTx(tx: SyncTxDto): IndexedFuzzyTx {
        val typeUpper = tx.type.uppercase(Locale.ROOT)
        val typeCode = when (typeUpper) {
            "EXPENSE" -> 0L
            "INCOME" -> 1L
            "TRANSFER" -> 2L
            "REFUND" -> 3L
            else -> 4L
        }
        val cents = MoneyMath.toCents(tx.amountCny)
        val outerKey = (cents shl 3) or typeCode
        return IndexedFuzzyTx(
            dto = tx,
            syncHash = tx.syncHash,
            typeUpper = typeUpper,
            bucketOuterKey = outerKey,
            timeBucket = Math.floorDiv(tx.timestamp, FUZZY_WINDOW_MS),
            timestamp = tx.timestamp,
            normNote = SyncFingerprint.normalizeKey(tx.note),
            normAccount = SyncFingerprint.normalizeKey(tx.accountName),
            categoryLower = tx.categoryId.trim().lowercase(Locale.ROOT)
        )
    }

    fun computeDiff(
        local: SyncSnapshotPayload,
        remote: SyncSnapshotPayload,
        transportLabel: String,
        scope: SyncScopeOptions
    ): SyncDiffReport {
        val syncLedgerData = scope.includeLedgerData && remote.includeLedgerData

        val localLedgerKeys = local.ledgers.mapTo(HashSet(local.ledgers.size * 2)) { SyncFingerprint.normalizeKey(it.name) }
        val seenNewLedgers = HashSet<String>()
        val newLedgers = if (syncLedgerData) {
            remote.ledgers.filter {
                val k = SyncFingerprint.normalizeKey(it.name)
                k.isNotBlank() && k !in localLedgerKeys && seenNewLedgers.add(k)
            }
        } else emptyList()

        val localAccountsByKey = local.accounts.associateBy { accountKey(it.name, it.isLiability) }
        val seenNewAccounts = HashSet<String>()
        val newAccounts = if (syncLedgerData) {
            remote.accounts.filter {
                val k = accountKey(it.name, it.isLiability)
                k !in localAccountsByKey && seenNewAccounts.add(k)
            }
        } else emptyList()

        // O(N + M) 1-to-1 consumable multiset 2-tier dedup (exact hash pass first, then ±120s fuzzy pass)
        val localIndex = ConsumableTxMultisetIndex(local.transactions.size)
        val localIndexed = ArrayList<Pair<SyncTxDto, IndexedFuzzyTx>>(local.transactions.size)
        local.transactions.forEach { tx ->
            val idx = indexTx(tx)
            localIndexed.add(tx to idx)
            localIndex.add(idx)
        }

        val remoteIndex = ConsumableTxMultisetIndex(remote.transactions.size)
        val remoteValid = ArrayList<Pair<SyncTxDto, IndexedFuzzyTx>>(remote.transactions.size)
        remote.transactions.forEach { rtx ->
            if (rtx.amountCny <= 0.0) return@forEach
            val rIdx = indexTx(rtx)
            remoteValid.add(rtx to rIdx)
            remoteIndex.add(indexTx(rtx))
        }

        val acceptedNewTxs = ArrayList<SyncTxDto>()
        val memoryUpdates = ArrayList<SyncMemoryUpdateDiff>()
        var exactDupes = 0
        var fuzzyDupes = 0

        if (syncLedgerData) {
            // Pass 1: Consume exact hash matches 1-to-1 first so exact matches never lose to fuzzy matches
            val remainingAfterExact = ArrayList<Pair<SyncTxDto, IndexedFuzzyTx>>()
            for (i in remoteValid.indices) {
                val pair = remoteValid[i]
                val matchedLocal = localIndex.consumeExactMatch(pair.first.syncHash)
                if (matchedLocal != null) {
                    exactDupes++
                    if (SyncMemoryConflictResolver.shouldRemoteWin(
                            localTx = matchedLocal,
                            remoteTx = pair.first,
                            remoteIncludedMedia = remote.includeMediaAttachments
                        )
                    ) {
                        memoryUpdates.add(
                            SyncMemoryUpdateDiff(
                                localSyncHash = matchedLocal.syncHash,
                                remoteTx = pair.first,
                                localMemoryUpdatedAt = SyncMemoryConflictResolver.effectiveMemoryTimestamp(matchedLocal),
                                remoteMemoryUpdatedAt = SyncMemoryConflictResolver.effectiveMemoryTimestamp(pair.first),
                                remoteIncludedMedia = remote.includeMediaAttachments
                            )
                        )
                    }
                } else {
                    remainingAfterExact.add(pair)
                }
            }
            // Pass 2: Consume ±120s cross-device fuzzy duplicates 1-to-1 against remaining local items
            for (i in remainingAfterExact.indices) {
                val (rtx, rIdx) = remainingAfterExact[i]
                val matchedLocal = localIndex.consumeFuzzyMatch(rIdx)
                if (matchedLocal != null) {
                    fuzzyDupes++
                    if (SyncMemoryConflictResolver.shouldRemoteWin(
                            localTx = matchedLocal,
                            remoteTx = rtx,
                            remoteIncludedMedia = remote.includeMediaAttachments
                        )
                    ) {
                        memoryUpdates.add(
                            SyncMemoryUpdateDiff(
                                localSyncHash = matchedLocal.syncHash,
                                remoteTx = rtx,
                                localMemoryUpdatedAt = SyncMemoryConflictResolver.effectiveMemoryTimestamp(matchedLocal),
                                remoteMemoryUpdatedAt = SyncMemoryConflictResolver.effectiveMemoryTimestamp(rtx),
                                remoteIncludedMedia = remote.includeMediaAttachments
                            )
                        )
                    }
                } else {
                    acceptedNewTxs.add(rtx)
                }
            }
        }

        // Mirrored 1-to-1 multiset diff for transactions that exist ONLY on local (will be synced to peer)
        val localOnlyTxs = ArrayList<SyncTxDto>()
        if (syncLedgerData) {
            val localRemaining = ArrayList<Pair<SyncTxDto, IndexedFuzzyTx>>()
            for (i in localIndexed.indices) {
                val pair = localIndexed[i]
                if (pair.first.amountCny <= 0.0) continue
                if (remoteIndex.consumeExactMatch(pair.first.syncHash) == null) {
                    localRemaining.add(pair)
                }
            }
            for (i in localRemaining.indices) {
                val (ltx, lIdx) = localRemaining[i]
                if (remoteIndex.consumeFuzzyMatch(lIdx) == null) {
                    localOnlyTxs.add(ltx)
                }
            }
        }
        val peerExpectedNewTx = localOnlyTxs.size

        // Per-account incremental balance delta preview & local-only delta (integer cents)
        val deltaCentsByAccKey = HashMap<String, Long>()
        val countByAccKey = HashMap<String, Int>()
        val localOnlyDeltaCentsByAccKey = HashMap<String, Long>()
        val allKnownAccountsByNormName = HashMap<String, SyncAccountDto>(local.accounts.size + newAccounts.size)
        // Prefer local existing accounts first so merged accounts resolve deterministically
        newAccounts.forEach { allKnownAccountsByNormName[SyncFingerprint.normalizeKey(it.name)] = it }
        local.accounts.forEach { allKnownAccountsByNormName[SyncFingerprint.normalizeKey(it.name)] = it }

        fun addDelta(
            targetMap: HashMap<String, Long>,
            countMap: HashMap<String, Int>?,
            accName: String,
            deltaCents: Long
        ) {
            val norm = SyncFingerprint.normalizeKey(accName)
            if (norm.isBlank() || deltaCents == 0L) return
            val acc = allKnownAccountsByNormName[norm] ?: return
            val key = accountKey(acc.name, acc.isLiability)
            val signed = if (acc.isLiability) -deltaCents else deltaCents
            targetMap[key] = (targetMap[key] ?: 0L) + signed
            if (countMap != null) {
                countMap[key] = (countMap[key] ?: 0) + 1
            }
        }

        acceptedNewTxs.forEach { tx ->
            val cents = MoneyMath.toCents(tx.amountCny)
            when (tx.type.uppercase(Locale.ROOT)) {
                "EXPENSE" -> addDelta(deltaCentsByAccKey, countByAccKey, tx.accountName, -cents)
                "INCOME", "REFUND" -> addDelta(deltaCentsByAccKey, countByAccKey, tx.accountName, cents)
                "TRANSFER" -> {
                    addDelta(deltaCentsByAccKey, countByAccKey, tx.accountName, -cents)
                    addDelta(deltaCentsByAccKey, countByAccKey, tx.targetAccountName, cents)
                }
            }
        }

        localOnlyTxs.forEach { tx ->
            val cents = MoneyMath.toCents(tx.amountCny)
            when (tx.type.uppercase(Locale.ROOT)) {
                "EXPENSE" -> addDelta(localOnlyDeltaCentsByAccKey, null, tx.accountName, -cents)
                "INCOME", "REFUND" -> addDelta(localOnlyDeltaCentsByAccKey, null, tx.accountName, cents)
                "TRANSFER" -> {
                    addDelta(localOnlyDeltaCentsByAccKey, null, tx.accountName, -cents)
                    addDelta(localOnlyDeltaCentsByAccKey, null, tx.targetAccountName, cents)
                }
            }
        }

        val seenRemoteDiffKeys = HashSet<String>()
        val accountDiffs = if (syncLedgerData) {
            remote.accounts.mapNotNull { peerAcc ->
                val key = accountKey(peerAcc.name, peerAcc.isLiability)
                if (!seenRemoteDiffKeys.add(key)) return@mapNotNull null
                val localMatch = localAccountsByKey[key]
                SyncAccountDiffItem(
                    accountName = peerAcc.name,
                    isNewAccount = localMatch == null,
                    isLiability = peerAcc.isLiability,
                    localBalance = localMatch?.balance,
                    peerBalance = peerAcc.balance,
                    incrementalDeltaCny = MoneyMath.fromCents(deltaCentsByAccKey[key] ?: 0L),
                    newTxCount = countByAccKey[key] ?: 0,
                    localOnlyDeltaCny = MoneyMath.fromCents(localOnlyDeltaCentsByAccKey[key] ?: 0L)
                )
            }
        } else emptyList()

        // Optional scopes: Custom Categories & Tags
        val newCustomCategories = if (scope.includeCategoriesAndTags && remote.includeCategoriesAndTags) {
            val localCatIds = local.customCategories.mapTo(HashSet()) { it.id }
            val localCatNames = local.customCategories.mapTo(HashSet()) { "${it.type}:${SyncFingerprint.normalizeKey(it.name)}" }
            remote.customCategories.filter {
                it.id !in localCatIds && "${it.type}:${SyncFingerprint.normalizeKey(it.name)}" !in localCatNames
            }
        } else emptyList()

        val newCustomTags = if (scope.includeCategoriesAndTags && remote.includeCategoriesAndTags) {
            val localTags = local.customTags.mapTo(HashSet()) { SyncFingerprint.normalizeKey(it) }
            remote.customTags.filter { it.isNotBlank() && SyncFingerprint.normalizeKey(it) !in localTags }
        } else emptyList()

        // Optional scopes: Local Custom Rules & Self-Learning Memory
        val newCustomRules = if (scope.includeRulesAndMemory && remote.includeRulesAndMemory) {
            val localRuleIds = local.customRules.mapTo(HashSet()) { it.id }
            val localRuleSigs = local.customRules.mapTo(HashSet()) {
                "${SyncFingerprint.normalizeKey(it.name)}|${it.keywords.sorted().joinToString(",")}"
            }
            remote.customRules.filter { r ->
                val sig = "${SyncFingerprint.normalizeKey(r.name)}|${r.keywords.sorted().joinToString(",")}"
                r.id !in localRuleIds && sig !in localRuleSigs
            }
        } else emptyList()

        val newLearnedRules = if (scope.includeRulesAndMemory && remote.includeRulesAndMemory) {
            val localPatterns = local.learnedRules.associateBy { SyncFingerprint.normalizeKey(it.pattern) }
            remote.learnedRules.filter { r ->
                val existing = localPatterns[SyncFingerprint.normalizeKey(r.pattern)]
                existing == null || r.updatedAt > existing.updatedAt
            }
        } else emptyList()

        // P2P AI API Profiles Sync Diff (always previewed when remote phone sends API profiles,
        // even if receiving user forgot to toggle API sync beforehand — user confirms in Diff Preview!)
        val apiDiffs = mutableListOf<SyncApiProfileDiffItem>()
        var duplicateApiCount = 0
        if (remote.includeApiProfiles && remote.apiProfiles.isNotEmpty()) {
            val localProfiles = local.apiProfiles
            val seenIncomingKeys = HashSet<String>()
            remote.apiProfiles.forEach { incoming ->
                val normUrl = incoming.normalizedBaseUrl
                if (normUrl.isBlank()) return@forEach
                val dedupIncomingKey = "$normUrl|${SyncFingerprint.normalizeKey(incoming.name)}|${incoming.rawApiKey.takeLast(6)}"
                if (!seenIncomingKeys.add(dedupIncomingKey)) return@forEach

                val localMatch = findMatchingLocalApiProfile(localProfiles, incoming)
                if (localMatch == null) {
                    apiDiffs += SyncApiProfileDiffItem(
                        profile = incoming,
                        action = SyncApiProfileAction.NEW,
                        willUpdateKey = incoming.hasApiKey,
                        addedModelCount = incoming.effectiveModels.size
                    )
                } else {
                    val localModelsSet = localMatch.effectiveModels.toSet()
                    val addedModels = incoming.effectiveModels.count { it !in localModelsSet }
                    val addedVision = incoming.visionModels.count { it !in localMatch.visionModels }
                    val keyChanged = incoming.hasApiKey && incoming.rawApiKey != localMatch.rawApiKey
                    val settingsChanged = incoming.enableThinking != localMatch.enableThinking ||
                        (incoming.modelName.isNotBlank() && incoming.modelName != localMatch.modelName)
                    if (addedModels == 0 && addedVision == 0 && !keyChanged && !settingsChanged) {
                        duplicateApiCount++
                    } else {
                        apiDiffs += SyncApiProfileDiffItem(
                            profile = incoming,
                            action = SyncApiProfileAction.UPDATE_EXISTING,
                            existingLocalProfileId = localMatch.id,
                            existingLocalName = localMatch.name,
                            willUpdateKey = keyChanged,
                            addedModelCount = addedModels
                        )
                    }
                }
            }
        }

        val peerExpectedNewApi = if (local.includeApiProfiles && local.apiProfiles.isNotEmpty()) {
            local.apiProfiles.count { lp ->
                lp.normalizedBaseUrl.isNotBlank() && findMatchingLocalApiProfile(remote.apiProfiles, lp) == null
            }
        } else 0

        val incomingRouting = if (remote.includeApiProfiles) remote.apiRouting else null
        val incomingPool = if (remote.includeApiProfiles) remote.cloudModelPool else null

        val localDatesSet = buildSet {
            local.streakData?.checkInDates?.forEach { add(it) }
            if (syncLedgerData) {
                addAll(StreakMergeCalculator.dayKeysFromTimestamps(local.transactions.map { it.timestamp }))
            }
        }
        val remoteDatesSet = buildSet {
            remote.streakData?.checkInDates?.forEach { add(it) }
            if (syncLedgerData) {
                addAll(StreakMergeCalculator.dayKeysFromTimestamps(acceptedNewTxs.map { it.timestamp }))
            }
        }
        val newCheckInDatesCount = remoteDatesSet.count { it !in localDatesSet }
        val peerExpectedNewCheckInDatesCount = localDatesSet.count { it !in remoteDatesSet }

        // Compute incoming media files referenced by accepted new transactions or winning Latest-Wins memory updates
        val localKnownMediaNames = buildSet {
            local.mediaManifest.forEach { if (it.vaultFileName.isNotBlank()) add(it.vaultFileName) }
            local.transactions.forEach { tx ->
                TransactionMediaCodec.decode(tx.mediaAttachmentsJson).forEach { att ->
                    if (att.vaultFileName.isNotBlank()) add(att.vaultFileName)
                }
            }
        }
        val incomingMediaFiles = if (syncLedgerData && remote.includeMediaAttachments) {
            val remoteManifestByName = remote.mediaManifest.associateBy { it.vaultFileName }
            val neededNames = LinkedHashSet<String>()
            val fallbackDescs = LinkedHashMap<String, SyncMediaFileDescriptor>()
            fun collectFromTx(tx: SyncTxDto) {
                TransactionMediaCodec.decode(tx.mediaAttachmentsJson).forEach { att ->
                    val fn = att.vaultFileName.trim()
                    if (fn.isNotBlank() && fn !in localKnownMediaNames) {
                        neededNames.add(fn)
                        if (fn !in fallbackDescs) {
                            fallbackDescs[fn] = SyncMediaFileDescriptor(
                                id = att.id,
                                vaultFileName = fn,
                                kind = att.kind.name,
                                displayName = att.displayName,
                                mimeType = att.mimeType,
                                sizeBytes = att.sizeBytes
                            )
                        }
                    }
                }
            }
            acceptedNewTxs.forEach { collectFromTx(it) }
            memoryUpdates.forEach { if (it.remoteIncludedMedia) collectFromTx(it.remoteTx) }
            neededNames.mapNotNull { fn -> remoteManifestByName[fn] ?: fallbackDescs[fn] }
        } else emptyList()

        return SyncDiffReport(
            peerDeviceName = remote.deviceName,
            transportLabel = transportLabel,
            newLedgers = newLedgers,
            newAccounts = newAccounts,
            accountDiffs = accountDiffs,
            newTransactions = acceptedNewTxs.sortedByDescending { it.timestamp },
            exactDuplicateTxCount = exactDupes,
            fuzzyDuplicateTxCount = fuzzyDupes,
            peerExpectedNewTxCount = if (syncLedgerData) peerExpectedNewTx else 0,
            newCustomCategories = newCustomCategories,
            newCustomTags = newCustomTags,
            newCustomRules = newCustomRules,
            newLearnedRules = newLearnedRules,
            apiProfileDiffs = apiDiffs,
            duplicateApiProfileCount = duplicateApiCount,
            peerExpectedNewApiProfileCount = peerExpectedNewApi,
            incomingApiRouting = incomingRouting,
            incomingCloudModelPool = incomingPool,
            incomingStreakData = remote.streakData,
            newCheckInDatesCount = newCheckInDatesCount,
            peerExpectedNewCheckInDatesCount = peerExpectedNewCheckInDatesCount,
            memoryUpdates = memoryUpdates,
            incomingMediaFiles = incomingMediaFiles,
            peerOfferedMediaCount = if (remote.includeMediaAttachments) remote.mediaManifest.size else 0
        )
    }

    private fun findMatchingLocalApiProfile(
        pool: List<SyncApiProfileDto>,
        target: SyncApiProfileDto
    ): SyncApiProfileDto? {
        if (pool.isEmpty()) return null
        // 1. Exact ID match
        pool.firstOrNull { it.id == target.id }?.let { return it }
        val normUrl = target.normalizedBaseUrl
        val normName = SyncFingerprint.normalizeKey(target.name)
        // 2. Same normalized BaseURL + exact same non-blank API key
        if (target.hasApiKey) {
            pool.firstOrNull {
                it.normalizedBaseUrl == normUrl && it.rawApiKey == target.rawApiKey
            }?.let { return it }
        }
        // 3. Same normalized BaseURL + same normalized name
        pool.firstOrNull {
            it.normalizedBaseUrl == normUrl && SyncFingerprint.normalizeKey(it.name) == normName
        }?.let { return it }
        // 4. Unique normalized BaseURL match when local has only 1 entry for that endpoint
        val sameUrl = pool.filter { it.normalizedBaseUrl == normUrl }
        if (sameUrl.size == 1) return sameUrl.first()
        return null
    }

    fun accountKey(name: String, isLiability: Boolean): String =
        "${SyncFingerprint.normalizeKey(name)}|${if (isLiability) "L" else "A"}"
}

object SyncPayloadCodec {

    fun encodeSnapshotJson(payload: SyncSnapshotPayload): String {
        val root = JSONObject().apply {
            put("v", payload.protocolVersion)
            put("deviceName", payload.deviceName)
            put("exportedAt", payload.exportedAt)
            put("includeLedger", payload.includeLedgerData)
            put("includeCatTags", payload.includeCategoriesAndTags)
            put("includeRules", payload.includeRulesAndMemory)
            put("includeApi", payload.includeApiProfiles)
            put("includeMedia", payload.includeMediaAttachments)

            put("ledgers", JSONArray().apply {
                payload.ledgers.forEach { l ->
                    put(JSONObject().apply {
                        put("name", l.name)
                        put("accentHex", l.accentHex)
                        put("iconKey", l.iconKey)
                        put("defaultCurrency", l.defaultCurrency)
                        put("isDefault", l.isDefault)
                    })
                }
            })

            put("accounts", JSONArray().apply {
                payload.accounts.forEach { a ->
                    put(JSONObject().apply {
                        put("name", a.name)
                        put("type", a.type)
                        put("balance", a.balance)
                        put("accentHex", a.accentHex)
                        put("iconKey", a.iconKey)
                        put("isLiability", a.isLiability)
                    })
                }
            })

            put("transactions", JSONArray().apply {
                payload.transactions.forEach { t ->
                    put(JSONObject().apply {
                        put("h", t.syncHash)
                        put("ln", t.ledgerName)
                        put("an", t.accountName)
                        if (t.targetAccountName.isNotBlank()) put("tan", t.targetAccountName)
                        put("tp", t.type)
                        put("ac", t.amountCny)
                        put("oa", t.originalAmount)
                        put("cc", t.currencyCode)
                        put("er", t.exchangeRate)
                        put("cat", t.categoryId)
                        put("nt", t.note)
                        put("ts", t.timestamp)
                        put("es", t.entrySource)
                        if (t.reimburseStatus != "NONE") put("rs", t.reimburseStatus)
                        if (t.splitAmount != 0.0) put("sa", t.splitAmount)
                        if (t.tagsCsv.isNotBlank()) put("tg", t.tagsCsv)
                        if (t.refundTargetHash.isNotBlank()) put("rth", t.refundTargetHash)
                        if (t.refundedAmountCny != 0.0) put("ra", t.refundedAmountCny)
                        if (t.journalBody.isNotBlank()) put("jb", t.journalBody)
                        if (t.mediaAttachmentsJson.isNotBlank()) put("ma", t.mediaAttachmentsJson)
                        if (t.memoryUpdatedAt > 0L) put("mu", t.memoryUpdatedAt)
                    })
                }
            })

            if (payload.includeMediaAttachments && payload.mediaManifest.isNotEmpty()) {
                put("mediaManifest", JSONArray().apply {
                    payload.mediaManifest.forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id)
                            put("fn", m.vaultFileName)
                            put("k", m.kind)
                            put("dn", m.displayName)
                            put("mt", m.mimeType)
                            put("sz", m.sizeBytes)
                        })
                    }
                })
            }

            payload.streakData?.let { st ->
                put("streak", JSONObject().apply {
                    put("cur", st.currentStreak)
                    put("best", st.bestStreak)
                    put("last", st.lastRecordDate)
                    put("dates", JSONArray(st.checkInDates.sortedDescending()))
                    put("badges", JSONArray(st.unlockedBadges.sorted()))
                })
            }

            if (payload.includeCategoriesAndTags) {
                put("customCategoriesJson", CustomCategorySpec.serializeList(payload.customCategories))
                put("customTags", JSONArray().apply { payload.customTags.forEach { put(it) } })
            }
            if (payload.includeRulesAndMemory) {
                put("customRulesJson", LocalRuleEngine.serializeCustomRules(payload.customRules))
                put("learnedRulesJson", UserLearningEngine.serializeRules(payload.learnedRules))
            }
            if (payload.includeApiProfiles) {
                put("apiProfiles", JSONArray().apply {
                    payload.apiProfiles.forEach { p ->
                        put(JSONObject().apply {
                            put("id", p.id)
                            put("name", p.name)
                            put("baseUrl", p.baseUrl)
                            put("modelName", p.modelName)
                            put("models", JSONArray(p.effectiveModels))
                            put("visionModels", JSONArray(p.visionModels.toList()))
                            put("providerType", p.providerType)
                            put("sourceTag", p.sourceTag)
                            put("rawApiKey", p.rawApiKey)
                            put("enableThinking", p.enableThinking)
                            put("supportsVision", p.supportsVision)
                        })
                    }
                })
                payload.apiRouting?.let { r ->
                    put("apiRouting", JSONObject().apply {
                        put("advisor", r.advisorProfileId)
                        put("batch", r.batchParseProfileId)
                        put("receipt", r.receiptOcrProfileId)
                        put("notify", r.autoNotifyProfileId)
                    })
                }
                payload.cloudModelPool?.let { pool ->
                    put("cloudModelPool", JSONObject().apply {
                        put("enabled", pool.enabled)
                        put("strategy", pool.strategy.name)
                        put("routeIds", JSONArray(pool.routeIds))
                        put("usesPerRoute", JSONObject().apply {
                            pool.usesPerRoute.forEach { (k, v) -> put(k, v) }
                        })
                        put("visionOverrides", JSONObject().apply {
                            pool.visionOverrides.forEach { (k, v) -> put(k, v) }
                        })
                    })
                }
            }
        }
        return root.toString()
    }

    fun encodeSnapshotGzip(payload: SyncSnapshotPayload): ByteArray {
        val rawBytes = encodeSnapshotJson(payload).toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(rawBytes) }
        return out.toByteArray()
    }

    fun decodeSnapshotGzip(compressed: ByteArray): SyncSnapshotPayload {
        val raw = GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
        return decodeSnapshotJson(String(raw, Charsets.UTF_8))
    }

    fun decodeSnapshotJson(json: String): SyncSnapshotPayload {
        val root = JSONObject(json)

        val ledgers = mutableListOf<SyncLedgerDto>()
        root.optJSONArray("ledgers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                ledgers += SyncLedgerDto(
                    name = o.optString("name", "日常账本").ifBlank { "日常账本" },
                    accentHex = o.optLong("accentHex", 0xFF9A7B4F),
                    iconKey = o.optString("iconKey", "daily"),
                    defaultCurrency = o.optString("defaultCurrency", "CNY"),
                    isDefault = o.optBoolean("isDefault", false)
                )
            }
        }

        val accounts = mutableListOf<SyncAccountDto>()
        root.optJSONArray("accounts")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                if (name.isBlank()) continue
                accounts += SyncAccountDto(
                    name = name,
                    type = o.optString("type", "WALLET"),
                    balance = o.optDouble("balance", 0.0),
                    accentHex = o.optLong("accentHex", 0xFF4A7C59),
                    iconKey = o.optString("iconKey", "wallet"),
                    isLiability = o.optBoolean("isLiability", false)
                )
            }
        }

        val transactions = mutableListOf<SyncTxDto>()
        root.optJSONArray("transactions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val type = o.optString("tp", "EXPENSE")
                val amtCny = o.optDouble("ac", 0.0)
                val cc = o.optString("cc", "CNY")
                val ts = o.optLong("ts", System.currentTimeMillis())
                val cat = o.optString("cat", "other_exp")
                val an = o.optString("an", "")
                val tan = o.optString("tan", "")
                val note = o.optString("nt", "")
                val hash = o.optString("h", "").ifBlank {
                    SyncFingerprint.exactTxHash(type, amtCny, cc, ts, cat, an, tan, note)
                }
                transactions += SyncTxDto(
                    syncHash = hash,
                    ledgerName = o.optString("ln", "日常账本").ifBlank { "日常账本" },
                    accountName = an,
                    targetAccountName = tan,
                    type = type,
                    amountCny = amtCny,
                    originalAmount = o.optDouble("oa", amtCny),
                    currencyCode = cc,
                    exchangeRate = o.optDouble("er", 1.0),
                    categoryId = cat,
                    note = note,
                    timestamp = ts,
                    entrySource = o.optString("es", "MANUAL"),
                    reimburseStatus = o.optString("rs", "NONE"),
                    splitAmount = o.optDouble("sa", 0.0),
                    tagsCsv = o.optString("tg", ""),
                    refundTargetHash = o.optString("rth", ""),
                    refundedAmountCny = o.optDouble("ra", 0.0),
                    journalBody = o.optString("jb", ""),
                    mediaAttachmentsJson = o.optString("ma", ""),
                    memoryUpdatedAt = o.optLong("mu", 0L)
                )
            }
        }

        val includeCatTags = root.optBoolean("includeCatTags", false)
        val customCategories = if (includeCatTags) {
            CustomCategorySpec.deserializeList(root.optString("customCategoriesJson", ""))
        } else emptyList()
        val customTags = mutableListOf<String>()
        if (includeCatTags) {
            root.optJSONArray("customTags")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i, "").trim()
                    if (t.isNotBlank()) customTags += t
                }
            }
        }

        val includeRules = root.optBoolean("includeRules", false)
        val customRules = if (includeRules) {
            LocalRuleEngine.deserializeCustomRules(root.optString("customRulesJson", ""))
        } else emptyList()
        val learnedRules = if (includeRules) {
            UserLearningEngine.deserializeRules(root.optString("learnedRulesJson", ""))
        } else emptyList()

        val includeLedger = root.optBoolean("includeLedger", true)
        val includeApi = root.optBoolean("includeApi", false)
        val apiProfiles = mutableListOf<SyncApiProfileDto>()
        if (includeApi) {
            root.optJSONArray("apiProfiles")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("baseUrl", "").trim()
                    if (url.isBlank()) continue
                    val primaryModel = o.optString("modelName", "").trim()
                    val modelsList = buildList {
                        o.optJSONArray("models")?.let { ma ->
                            for (j in 0 until ma.length()) {
                                val m = ma.optString(j, "").trim()
                                if (m.isNotBlank() && m !in this) add(m)
                            }
                        }
                        if (primaryModel.isNotBlank() && primaryModel !in this) add(0, primaryModel)
                    }
                    val visionSet = mutableSetOf<String>()
                    o.optJSONArray("visionModels")?.let { va ->
                        for (j in 0 until va.length()) {
                            val vm = va.optString(j, "").trim()
                            if (vm.isNotBlank()) visionSet.add(vm)
                        }
                    }
                    apiProfiles += SyncApiProfileDto(
                        id = o.optString("id", "").ifBlank { "sync_api_$i" },
                        name = o.optString("name", "同步 API").ifBlank { "同步 API" },
                        baseUrl = url,
                        modelName = primaryModel.ifBlank { modelsList.firstOrNull().orEmpty() },
                        models = modelsList,
                        visionModels = visionSet,
                        providerType = o.optString("providerType", "custom"),
                        sourceTag = o.optString("sourceTag", ApiProfile.SOURCE_LOCAL),
                        rawApiKey = o.optString("rawApiKey", ""),
                        enableThinking = o.optBoolean("enableThinking", false),
                        supportsVision = o.optBoolean("supportsVision", false) || visionSet.isNotEmpty()
                    )
                }
            }
        }
        val apiRouting = if (includeApi) {
            root.optJSONObject("apiRouting")?.let { ro ->
                ScenarioRouting(
                    advisorProfileId = ro.optString("advisor", ApiProfile.BUILTIN_GEMINI_ID),
                    batchParseProfileId = ro.optString("batch", ApiProfile.LOCAL_LLM_ID),
                    receiptOcrProfileId = ro.optString("receipt", ApiProfile.MLKIT_OFFLINE_OCR_ID),
                    autoNotifyProfileId = ro.optString("notify", ApiProfile.LOCAL_LLM_ID)
                )
            }
        } else null
        val cloudPool = if (includeApi) {
            root.optJSONObject("cloudModelPool")?.let { po ->
                val routes = buildList {
                    po.optJSONArray("routeIds")?.let { ra ->
                        for (i in 0 until ra.length()) {
                            val r = ra.optString(i, "").trim()
                            if (r.isNotBlank()) add(r)
                        }
                    }
                }.distinct()
                val uses = mutableMapOf<String, Int>()
                po.optJSONObject("usesPerRoute")?.let { uo ->
                    val keys = uo.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        uses[k] = uo.optInt(k, 1).coerceIn(1, 20)
                    }
                }
                val vis = mutableMapOf<String, Boolean>()
                po.optJSONObject("visionOverrides")?.let { vo ->
                    val keys = vo.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        vis[k] = vo.optBoolean(k, false)
                    }
                }
                CloudModelPoolConfig(
                    enabled = po.optBoolean("enabled", false),
                    strategy = CloudPoolStrategy.fromKey(po.optString("strategy")),
                    routeIds = routes,
                    usesPerRoute = uses,
                    visionOverrides = vis
                )
            }
        } else null

        val streakData = root.optJSONObject("streak")?.let { so ->
            val dates = linkedSetOf<String>()
            so.optJSONArray("dates")?.let { da ->
                for (i in 0 until da.length()) {
                    val d = da.optString(i, "").trim()
                    if (d.isNotBlank()) dates.add(d)
                }
            }
            val badges = linkedSetOf<String>()
            so.optJSONArray("badges")?.let { ba ->
                for (i in 0 until ba.length()) {
                    val b = ba.optString(i, "").trim()
                    if (b.isNotBlank()) badges.add(b)
                }
            }
            SyncStreakDto(
                currentStreak = so.optInt("cur", 0),
                bestStreak = so.optInt("best", 0),
                lastRecordDate = so.optString("last", ""),
                checkInDates = dates,
                unlockedBadges = badges
            )
        }

        val includeMedia = root.optBoolean("includeMedia", false)
        val mediaManifest = mutableListOf<SyncMediaFileDescriptor>()
        if (includeMedia) {
            root.optJSONArray("mediaManifest")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val fn = o.optString("fn", "").trim()
                    if (fn.isBlank()) continue
                    mediaManifest += SyncMediaFileDescriptor(
                        id = o.optString("id", "m_$i"),
                        vaultFileName = fn,
                        kind = o.optString("k", "PHOTO"),
                        displayName = o.optString("dn", ""),
                        mimeType = o.optString("mt", "application/octet-stream"),
                        sizeBytes = o.optLong("sz", 0L)
                    )
                }
            }
        }

        return SyncSnapshotPayload(
            protocolVersion = root.optInt("v", 1),
            deviceName = root.optString("deviceName", "对端光羽设备"),
            exportedAt = root.optLong("exportedAt", System.currentTimeMillis()),
            includeLedgerData = includeLedger,
            ledgers = ledgers,
            accounts = accounts,
            transactions = transactions,
            includeCategoriesAndTags = includeCatTags,
            customCategories = customCategories,
            customTags = customTags,
            includeRulesAndMemory = includeRules,
            customRules = customRules,
            learnedRules = learnedRules,
            includeApiProfiles = includeApi,
            apiProfiles = apiProfiles,
            apiRouting = apiRouting,
            cloudModelPool = cloudPool,
            streakData = streakData,
            includeMediaAttachments = includeMedia,
            mediaManifest = mediaManifest
        )
    }
}

enum class SyncTransferDirection {
    CONNECTING,
    HANDSHAKING,
    SENDING,
    RECEIVING,
    DIFFING,
    COMPLETED
}

@Immutable
data class SyncTransferProgress(
    val direction: SyncTransferDirection = SyncTransferDirection.CONNECTING,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val channel: SyncTransportChannel = SyncTransportChannel.LAN_WIFI,
    val peerName: String = "",
    val isEndToEndEncrypted: Boolean = true
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * End-to-End Encrypted (AES-256-GCM + HMAC-SHA256), length-prefixed 4KB-chunked framed channel
 * shared across LAN TCP, Wi-Fi Direct, and Bluetooth RFCOMM.
 *
 * Security Protocol v2:
 *  - Both sides exchange random 128-bit session nonces inside HMAC-authenticated HELLO frames.
 *  - A unique per-session 256-bit AES key is derived via SHA-256("LUMA_SYNC_AES_V2|pin|cNonce|hNonce").
 *  - Every snapshot payload is encrypted on the wire with AES-256-GCM (fresh 96-bit IV + 128-bit tag
 *    + AAD bound to the session nonces & frame type) on top of outer HMAC-SHA256 frame authentication.
 *  - 4KB chunking prevents Bluetooth L2CAP MTU drops and drives real-time throughput animations.
 */
class SyncFramedChannel(
    inputStream: InputStream,
    outputStream: OutputStream,
    private val sessionPin: String
) {
    private val din = DataInputStream(java.io.BufferedInputStream(inputStream, 32 * 1024))
    private val dout = DataOutputStream(java.io.BufferedOutputStream(outputStream, 32 * 1024))
    private val secureRandom = SecureRandom()

    @Volatile
    private var sessionAesKey: SecretKeySpec? = null
    @Volatile
    private var sessionAadBytes: ByteArray? = null
    @Volatile
    private var dynamicHmacKeyBytes: ByteArray? = null
    @Volatile
    var verificationCode: String = ""
        private set

    val isSessionEncrypted: Boolean
        get() = sessionAesKey != null

    data class Frame(val type: Byte, val payload: ByteArray)

    private fun isEncryptedFrameType(type: Byte): Boolean =
        type == FRAME_SNAPSHOT ||
            type == FRAME_MEDIA_REQUEST ||
            type == FRAME_MEDIA_CHUNK ||
            type == FRAME_MEDIA_DONE

    fun writeFrame(
        type: Byte,
        payload: ByteArray,
        onBytesSent: ((sent: Long, total: Long) -> Unit)? = null
    ) {
        val wirePayload = if (isEncryptedFrameType(type)) encryptSnapshotIfNegotiated(payload) else payload
        val mac = computeHmac(type, wirePayload)
        synchronized(dout) {
            dout.writeInt(MAGIC)
            dout.writeByte(type.toInt())
            dout.writeInt(wirePayload.size)
            dout.write(mac)
            var offset = 0
            val total = wirePayload.size
            if (total == 0) {
                dout.flush()
                onBytesSent?.invoke(0L, 0L)
                return
            }
            while (offset < total) {
                val chunk = minOf(IO_CHUNK_BYTES, total - offset)
                dout.write(wirePayload, offset, chunk)
                dout.flush()
                offset += chunk
                onBytesSent?.invoke(offset.toLong(), total.toLong())
            }
        }
    }

    fun readFrame(
        onBytesReceived: ((received: Long, total: Long) -> Unit)? = null
    ): Frame {
        val magic = din.readInt()
        if (magic != MAGIC) {
            throw IOException("协议校验失败（非光羽同步数据帧）")
        }
        val type = din.readByte()
        val len = din.readInt()
        if (len < 0 || len > MAX_FRAME_BYTES) {
            throw IOException("数据包尺寸异常 ($len bytes)")
        }
        val expectedMac = ByteArray(32)
        din.readFully(expectedMac)
        val wirePayload = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val chunk = minOf(IO_CHUNK_BYTES, len - offset)
            val n = din.read(wirePayload, offset, chunk)
            if (n < 0) throw IOException("连接提前断开（已接收 $offset / $len 字节）")
            offset += n
            onBytesReceived?.invoke(offset.toLong(), len.toLong())
        }
        val actualMac = computeHmac(type, wirePayload)
        if (!MessageDigest.isEqual(expectedMac, actualMac)) {
            throw SecurityException("配对码校验未通过，请确认两台手机的 6 位配对码一致")
        }
        val finalPayload = if (isEncryptedFrameType(type)) decryptSnapshotIfNegotiated(wirePayload) else wirePayload
        return Frame(type, finalPayload)
    }

    data class PeerHelloInfo(
        val deviceId: String,
        val deviceName: String,
        val sessionNonce: String = "",
        val supportsGcm256: Boolean = false,
        val isDirectEcdh: Boolean = false,
        val verificationCode: String = ""
    )

    private var lastClientNonce: String = ""
    private var pendingClientEcdhPubHex: String = ""

    /**
     * Host reads initial client hello. Supports BOTH:
     * - Protocol v2 (`FRAME_HELLO`): 6-digit PIN / QR / NFC pre-shared secret handshake
     * - Protocol v3 (`FRAME_ECDH_HELLO`): 1-tap Direct Connect using ephemeral ECDH P-256 + 4-digit SAS
     */
    fun readClientHello(): PeerHelloInfo {
        val frame = readFrame()
        return when (frame.type) {
            FRAME_HELLO -> {
                val info = parseHelloPayload(frame.payload, isDirectEcdh = false)
                lastClientNonce = info.sessionNonce
                pendingClientEcdhPubHex = ""
                info
            }
            FRAME_ECDH_HELLO -> {
                val obj = runCatching { JSONObject(String(frame.payload, Charsets.UTF_8)) }.getOrNull()
                    ?: throw IOException("直连密钥协商帧格式异常")
                val pubHex = obj.optString("pub", "").trim()
                val cNonce = obj.optString("nonce", "").trim()
                if (pubHex.isBlank() || cNonce.isBlank()) {
                    throw SecurityException("直连 ECDH 公钥或随机数缺失")
                }
                lastClientNonce = cNonce
                pendingClientEcdhPubHex = pubHex
                PeerHelloInfo(
                    deviceId = obj.optString("did", "").trim(),
                    deviceName = obj.optString("name", "附近光羽手机").ifBlank { "附近光羽手机" },
                    sessionNonce = cNonce,
                    supportsGcm256 = true,
                    isDirectEcdh = true
                )
            }
            else -> throw IOException("握手帧异常")
        }
    }

    /**
     * Protocol v3 Direct ECDH (Host side): completes P-256 key agreement immediately,
     * sends Host's ephemeral public key back to Client, activates AES-256-GCM + ECDH HMAC,
     * and returns the 4-digit Short Authentication String (SAS) shown identically on both phones.
     */
    fun hostCompleteEcdhKeyAgreement(localDeviceId: String, localDeviceName: String): String {
        val clientPubBytes = hexToBytes(pendingClientEcdhPubHex)
        val hostKeyPair = generateEcdhKeyPair()
        val sharedSecret = computeEcdhSharedSecret(hostKeyPair, clientPubBytes)
        val hostNonce = generateSessionNonceHex()
        val hostPubHex = SyncFingerprint.bytesToHex(hostKeyPair.public.encoded)
        val replyBytes = JSONObject().apply {
            put("did", localDeviceId)
            put("name", localDeviceName)
            put("nonce", hostNonce)
            put("pub", hostPubHex)
            put("enc", "ecdh_gcm256")
        }.toString().toByteArray(Charsets.UTF_8)
        // Send reply using FRAME_ECDH_HELLO framing before activating post-ECDH dynamic HMAC key
        writeFrame(FRAME_ECDH_HELLO, replyBytes)
        return activateEcdhSessionKeys(sharedSecret, lastClientNonce, hostNonce)
    }

    fun hostSendEcdhApproved() {
        writeFrame(FRAME_ECDH_APPROVED, byteArrayOf(1))
    }

    /**
     * Protocol v3 Direct ECDH (Client side): initiates 1-tap direct connection without a 6-digit PIN.
     * Immediately negotiates AES-256-GCM + 4-digit SAS verification code, notifies [onVerificationCodeReady],
     * and waits for Host approval (instant 0-prompt if already trusted, or 1-tap Host confirmation).
     */
    fun clientDirectEcdhHandshakeAndAwaitApproval(
        localDeviceId: String,
        localDeviceName: String,
        onVerificationCodeReady: ((code: String, hostInfo: PeerHelloInfo) -> Unit)? = null
    ): PeerHelloInfo {
        val clientKeyPair = generateEcdhKeyPair()
        val clientNonce = generateSessionNonceHex()
        val clientPubHex = SyncFingerprint.bytesToHex(clientKeyPair.public.encoded)
        val helloBytes = JSONObject().apply {
            put("did", localDeviceId)
            put("name", localDeviceName)
            put("nonce", clientNonce)
            put("pub", clientPubHex)
            put("enc", "ecdh_gcm256")
        }.toString().toByteArray(Charsets.UTF_8)
        writeFrame(FRAME_ECDH_HELLO, helloBytes)

        val resp = readFrame()
        if (resp.type == FRAME_REJECTED) {
            val msg = String(resp.payload, Charsets.UTF_8).ifBlank { "对端拒绝了连接请求" }
            throw SecurityException(msg)
        }
        if (resp.type != FRAME_ECDH_HELLO) throw IOException("主机直连密钥协商响应异常")
        val obj = JSONObject(String(resp.payload, Charsets.UTF_8))
        val hostPubHex = obj.optString("pub", "").trim()
        val hostNonce = obj.optString("nonce", "").trim()
        if (hostPubHex.isBlank() || hostNonce.isBlank()) {
            throw SecurityException("主机 ECDH 公钥协商数据不完整")
        }
        val sharedSecret = computeEcdhSharedSecret(clientKeyPair, hexToBytes(hostPubHex))
        val sasCode = activateEcdhSessionKeys(sharedSecret, clientNonce, hostNonce)
        val hostInfo = PeerHelloInfo(
            deviceId = obj.optString("did", "").trim(),
            deviceName = obj.optString("name", "附近光羽主机").ifBlank { "附近光羽主机" },
            sessionNonce = hostNonce,
            supportsGcm256 = true,
            isDirectEcdh = true,
            verificationCode = sasCode
        )
        onVerificationCodeReady?.invoke(sasCode, hostInfo)

        val decision = readFrame()
        if (decision.type == FRAME_REJECTED) {
            val msg = String(decision.payload, Charsets.UTF_8).ifBlank { "对端用户拒绝了本次直连请求" }
            throw SecurityException(msg)
        }
        if (decision.type != FRAME_ECDH_APPROVED) {
            throw IOException("主机未确认直连授权")
        }
        return hostInfo
    }

    fun sendHelloReply(localDeviceId: String, localDeviceName: String) {
        val hostNonce = generateSessionNonceHex()
        if (lastClientNonce.isNotBlank()) {
            negotiateSessionAesKey(clientNonce = lastClientNonce, hostNonce = hostNonce)
        }
        writeFrame(FRAME_HELLO, encodeHelloPayload(localDeviceId, localDeviceName, hostNonce))
    }

    fun sendRejected(reason: String) {
        runCatching { writeFrame(FRAME_REJECTED, reason.toByteArray(Charsets.UTF_8)) }
    }

    fun clientSendHelloAndAwaitReply(localDeviceId: String, localDeviceName: String): PeerHelloInfo {
        val clientNonce = generateSessionNonceHex()
        writeFrame(FRAME_HELLO, encodeHelloPayload(localDeviceId, localDeviceName, clientNonce))
        val resp = readFrame()
        if (resp.type == FRAME_REJECTED) {
            val msg = String(resp.payload, Charsets.UTF_8).ifBlank { "对端拒绝了陌生设备连接" }
            throw SecurityException(msg)
        }
        if (resp.type != FRAME_HELLO) throw IOException("主机握手响应异常")
        val hostInfo = parseHelloPayload(resp.payload, isDirectEcdh = false)
        if (hostInfo.supportsGcm256 && hostInfo.sessionNonce.isNotBlank()) {
            negotiateSessionAesKey(clientNonce = clientNonce, hostNonce = hostInfo.sessionNonce)
        }
        return hostInfo
    }

    fun hostExchangeSnapshotAfterHello(
        localBytes: ByteArray,
        onProgress: ((SyncTransferDirection, Long, Long) -> Unit)? = null
    ): ByteArray {
        onProgress?.invoke(SyncTransferDirection.RECEIVING, 0L, 0L)
        val clientSnapshot = readFrame { rec, tot ->
            onProgress?.invoke(SyncTransferDirection.RECEIVING, rec, tot)
        }
        if (clientSnapshot.type == FRAME_REJECTED) {
            val msg = String(clientSnapshot.payload, Charsets.UTF_8).ifBlank { "对端取消了本次同步" }
            throw SecurityException(msg)
        }
        if (clientSnapshot.type != FRAME_SNAPSHOT) throw IOException("对端快照帧类型异常")

        onProgress?.invoke(SyncTransferDirection.SENDING, 0L, localBytes.size.toLong())
        writeFrame(FRAME_SNAPSHOT, localBytes) { sent, tot ->
            onProgress?.invoke(SyncTransferDirection.SENDING, sent, tot)
        }

        val clientAck = readFrame()
        if (clientAck.type != FRAME_ACK_OK) throw IOException("对端未确认接收完成")
        writeFrame(FRAME_ACK_OK, byteArrayOf(1))
        return clientSnapshot.payload
    }

    fun clientExchangeSnapshotAfterHello(
        localBytes: ByteArray,
        onProgress: ((SyncTransferDirection, Long, Long) -> Unit)? = null
    ): ByteArray {
        onProgress?.invoke(SyncTransferDirection.SENDING, 0L, localBytes.size.toLong())
        writeFrame(FRAME_SNAPSHOT, localBytes) { sent, tot ->
            onProgress?.invoke(SyncTransferDirection.SENDING, sent, tot)
        }

        onProgress?.invoke(SyncTransferDirection.RECEIVING, 0L, 0L)
        val hostSnapshot = readFrame { rec, tot ->
            onProgress?.invoke(SyncTransferDirection.RECEIVING, rec, tot)
        }
        if (hostSnapshot.type == FRAME_REJECTED) {
            val msg = String(hostSnapshot.payload, Charsets.UTF_8).ifBlank { "对端拒绝了本次同步" }
            throw SecurityException(msg)
        }
        if (hostSnapshot.type != FRAME_SNAPSHOT) throw IOException("主机快照帧类型异常")

        writeFrame(FRAME_ACK_OK, byteArrayOf(1))
        runCatching { readFrame() }
        return hostSnapshot.payload
    }

    /**
     * Protocol v3 encrypted media file request/stream helpers.
     * Streams binary photos, live photos, videos, and voice memos in bounded 256KB AES-256-GCM frames
     * with strict filename sanitization so neither side ever runs out of memory or traverses directories.
     */
    fun sendMediaFileRequest(fileNames: List<String>) {
        val arr = JSONArray()
        fileNames.distinct().forEach { fn ->
            val safe = sanitizeMediaFileName(fn)
            if (safe.isNotBlank()) arr.put(safe)
        }
        writeFrame(FRAME_MEDIA_REQUEST, arr.toString().toByteArray(Charsets.UTF_8))
    }

    fun readMediaFileRequest(): List<String> {
        val frame = readFrame()
        if (frame.type != FRAME_MEDIA_REQUEST) {
            throw IOException("媒体清单请求帧类型异常 (${frame.type})")
        }
        val arr = runCatching { JSONArray(String(frame.payload, Charsets.UTF_8)) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val safe = sanitizeMediaFileName(arr.optString(i, ""))
                if (safe.isNotBlank() && safe !in this) add(safe)
            }
        }
    }

    fun sendMediaFiles(
        requestedFileNames: List<String>,
        fileResolver: (String) -> File?,
        onProgress: ((sentBytes: Long, totalBytes: Long, fileCount: Int) -> Unit)? = null
    ): Pair<Int, Long> {
        val resolved = requestedFileNames.mapNotNull { fn ->
            val safe = sanitizeMediaFileName(fn)
            val file = if (safe.isNotBlank()) fileResolver(safe) else null
            if (file != null && file.exists() && file.length() > 0L) safe to file else null
        }
        val totalBytes = resolved.sumOf { it.second.length() }
        var sentBytes = 0L
        var sentFiles = 0
        val chunkBuf = ByteArray(MEDIA_STREAM_CHUNK_BYTES)

        for ((safeName, file) in resolved) {
            val nameBytes = safeName.toByteArray(Charsets.UTF_8)
            val fileLen = file.length()
            var fileOffset = 0L
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(chunkBuf)
                    if (read <= 0) break
                    fileOffset += read
                    val isLast = fileOffset >= fileLen
                    val frameOut = ByteArrayOutputStream(8 + nameBytes.size + read)
                    DataOutputStream(frameOut).use { dos ->
                        dos.writeShort(nameBytes.size)
                        dos.write(nameBytes)
                        dos.writeByte(if (isLast) 1 else 0)
                        dos.write(chunkBuf, 0, read)
                    }
                    writeFrame(FRAME_MEDIA_CHUNK, frameOut.toByteArray())
                    sentBytes += read
                    onProgress?.invoke(sentBytes, totalBytes.coerceAtLeast(1L), sentFiles)
                }
            }
            sentFiles++
            onProgress?.invoke(sentBytes, totalBytes.coerceAtLeast(1L), sentFiles)
        }
        val doneJson = JSONObject().apply {
            put("files", sentFiles)
            put("bytes", sentBytes)
        }.toString().toByteArray(Charsets.UTF_8)
        writeFrame(FRAME_MEDIA_DONE, doneJson)
        return sentFiles to sentBytes
    }

    fun receiveMediaFiles(
        stagingDir: File,
        expectedTotalBytes: Long = 0L,
        onProgress: ((receivedBytes: Long, totalBytes: Long, fileCount: Int) -> Unit)? = null
    ): Pair<Int, Long> {
        if (!stagingDir.exists()) stagingDir.mkdirs()
        val openStreams = HashMap<String, FileOutputStream>()
        val completedFiles = HashSet<String>()
        var receivedBytes = 0L
        try {
            while (true) {
                val frame = readFrame()
                when (frame.type) {
                    FRAME_MEDIA_DONE -> break
                    FRAME_MEDIA_CHUNK -> {
                        val dis = DataInputStream(ByteArrayInputStream(frame.payload))
                        val nameLen = dis.readUnsignedShort()
                        if (nameLen <= 0 || nameLen > 256 || nameLen + 3 > frame.payload.size) {
                            throw IOException("媒体分片文件名格式异常")
                        }
                        val nameBytes = ByteArray(nameLen)
                        dis.readFully(nameBytes)
                        val isLast = dis.readByte().toInt() != 0
                        val rawName = String(nameBytes, Charsets.UTF_8)
                        val safeName = sanitizeMediaFileName(rawName)
                        if (safeName.isBlank()) throw SecurityException("非法媒体文件名：$rawName")
                        val dataOffset = 2 + nameLen + 1
                        val dataLen = frame.payload.size - dataOffset
                        if (dataLen > 0) {
                            val outStream = openStreams.getOrPut(safeName) {
                                FileOutputStream(File(stagingDir, safeName), false)
                            }
                            outStream.write(frame.payload, dataOffset, dataLen)
                            receivedBytes += dataLen
                        }
                        if (isLast) {
                            openStreams.remove(safeName)?.use { it.flush() }
                            completedFiles.add(safeName)
                        }
                        onProgress?.invoke(
                            receivedBytes,
                            maxOf(expectedTotalBytes, receivedBytes, 1L),
                            completedFiles.size
                        )
                    }
                    FRAME_REJECTED -> {
                        val msg = String(frame.payload, Charsets.UTF_8).ifBlank { "对端中止了媒体文件传输" }
                        throw SecurityException(msg)
                    }
                    else -> throw IOException("未知媒体传输帧类型 (${frame.type})")
                }
            }
        } finally {
            openStreams.values.forEach { runCatching { it.close() } }
            openStreams.clear()
        }
        return completedFiles.size to receivedBytes
    }

    /**
     * Convenience 1-shot exchange for trusted peers & tests.
     */
    fun exchangeSnapshots(
        localBytes: ByteArray,
        localDeviceName: String,
        isHost: Boolean,
        localDeviceId: String = "",
        onProgress: ((SyncTransferDirection, Long, Long) -> Unit)? = null
    ): Pair<PeerHelloInfo, ByteArray> {
        return if (isHost) {
            val peer = readClientHello()
            if (peer.isDirectEcdh) {
                val sas = hostCompleteEcdhKeyAgreement(localDeviceId, localDeviceName)
                hostSendEcdhApproved()
                peer.copy(verificationCode = sas) to hostExchangeSnapshotAfterHello(localBytes, onProgress)
            } else {
                sendHelloReply(localDeviceId, localDeviceName)
                peer to hostExchangeSnapshotAfterHello(localBytes, onProgress)
            }
        } else {
            val peer = if (sessionPin.isBlank()) {
                clientDirectEcdhHandshakeAndAwaitApproval(localDeviceId, localDeviceName)
            } else {
                clientSendHelloAndAwaitReply(localDeviceId, localDeviceName)
            }
            peer to clientExchangeSnapshotAfterHello(localBytes, onProgress)
        }
    }

    private fun generateSessionNonceHex(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return SyncFingerprint.bytesToHex(bytes)
    }

    private fun generateEcdhKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        return kpg.generateKeyPair()
    }

    private fun computeEcdhSharedSecret(localPair: KeyPair, peerX509PubBytes: ByteArray): ByteArray {
        val kf = KeyFactory.getInstance("EC")
        val peerPub = kf.generatePublic(X509EncodedKeySpec(peerX509PubBytes))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(localPair.private)
        ka.doPhase(peerPub, true)
        return ka.generateSecret()
    }

    private fun activateEcdhSessionKeys(
        sharedSecret: ByteArray,
        clientNonce: String,
        hostNonce: String
    ): String {
        val secretHex = SyncFingerprint.bytesToHex(sharedSecret)
        val md = MessageDigest.getInstance("SHA-256")
        val aesKeyBytes = md.digest("LUMA_SYNC_ECDH_AES_V3|$secretHex|$clientNonce|$hostNonce".toByteArray(Charsets.UTF_8))
        val hmacKeyBytes = md.digest("LUMA_SYNC_ECDH_HMAC_V3|$secretHex|$clientNonce|$hostNonce".toByteArray(Charsets.UTF_8))
        val sasDigest = md.digest("LUMA_SYNC_SAS_V3|$secretHex|$clientNonce|$hostNonce".toByteArray(Charsets.UTF_8))
        val sasInt = ((sasDigest[0].toInt() and 0x7F) shl 24) or
            ((sasDigest[1].toInt() and 0xFF) shl 16) or
            ((sasDigest[2].toInt() and 0xFF) shl 8) or
            (sasDigest[3].toInt() and 0xFF)
        val code = (1000 + (sasInt % 9000)).toString()

        sessionAesKey = SecretKeySpec(aesKeyBytes, "AES")
        sessionAadBytes = "LUMA_ECDH_GCM256|$clientNonce|$hostNonce".toByteArray(Charsets.UTF_8)
        dynamicHmacKeyBytes = hmacKeyBytes
        verificationCode = code
        return code
    }

    private fun negotiateSessionAesKey(clientNonce: String, hostNonce: String) {
        val md = MessageDigest.getInstance("SHA-256")
        val keyMaterial = md.digest("LUMA_SYNC_AES_V2|$sessionPin|$clientNonce|$hostNonce".toByteArray(Charsets.UTF_8))
        sessionAesKey = SecretKeySpec(keyMaterial, "AES")
        sessionAadBytes = "LUMA_GCM256|$clientNonce|$hostNonce".toByteArray(Charsets.UTF_8)
    }

    private fun encryptSnapshotIfNegotiated(plaintext: ByteArray): ByteArray {
        val key = sessionAesKey ?: return plaintext
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        sessionAadBytes?.let { cipher.updateAAD(it) }
        val cipherBytes = cipher.doFinal(plaintext)
        val out = ByteArray(GCM_MAGIC.size + iv.size + cipherBytes.size)
        System.arraycopy(GCM_MAGIC, 0, out, 0, GCM_MAGIC.size)
        System.arraycopy(iv, 0, out, GCM_MAGIC.size, iv.size)
        System.arraycopy(cipherBytes, 0, out, GCM_MAGIC.size + iv.size, cipherBytes.size)
        return out
    }

    private fun decryptSnapshotIfNegotiated(wire: ByteArray): ByteArray {
        val key = sessionAesKey ?: return wire
        if (wire.size < GCM_MAGIC.size + GCM_IV_BYTES + 16 ||
            wire[0] != GCM_MAGIC[0] || wire[1] != GCM_MAGIC[1] ||
            wire[2] != GCM_MAGIC[2] || wire[3] != GCM_MAGIC[3]
        ) {
            throw SecurityException("端到端加密数据帧校验失败（拒绝明文降级）")
        }
        val iv = wire.copyOfRange(GCM_MAGIC.size, GCM_MAGIC.size + GCM_IV_BYTES)
        val cipherBytes = wire.copyOfRange(GCM_MAGIC.size + GCM_IV_BYTES, wire.size)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            sessionAadBytes?.let { cipher.updateAAD(it) }
            cipher.doFinal(cipherBytes)
        } catch (e: Exception) {
            throw SecurityException("AES-256-GCM 密文解密或完整性校验失败", e)
        }
    }

    private fun encodeHelloPayload(deviceId: String, deviceName: String, nonce: String): ByteArray =
        JSONObject().apply {
            put("did", deviceId)
            put("name", deviceName)
            put("nonce", nonce)
            put("enc", "gcm256")
        }.toString().toByteArray(Charsets.UTF_8)

    private fun parseHelloPayload(bytes: ByteArray, isDirectEcdh: Boolean): PeerHelloInfo {
        val text = String(bytes, Charsets.UTF_8).trim()
        return runCatching {
            val obj = JSONObject(text)
            PeerHelloInfo(
                deviceId = obj.optString("did", "").trim(),
                deviceName = obj.optString("name", "对端光羽手机").ifBlank { "对端光羽手机" },
                sessionNonce = obj.optString("nonce", "").trim(),
                supportsGcm256 = obj.optString("enc", "").equals("gcm256", ignoreCase = true),
                isDirectEcdh = isDirectEcdh
            )
        }.getOrElse {
            PeerHelloInfo(
                deviceId = "",
                deviceName = text.removePrefix("LUMA_HELLO_V2:").ifBlank { "对端光羽手机" },
                isDirectEcdh = isDirectEcdh
            )
        }
    }

    private fun computeHmac(type: Byte, payload: ByteArray): ByteArray {
        val keyBytes = when {
            type == FRAME_ECDH_HELLO -> ECDH_HELLO_HMAC_KEY
            dynamicHmacKeyBytes != null -> dynamicHmacKeyBytes!!
            else -> "LUMA_SYNC_V1:$sessionPin".toByteArray(Charsets.UTF_8)
        }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        mac.update(type)
        mac.update(payload)
        return mac.doFinal()
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        if (clean.length % 2 != 0) throw IllegalArgumentException("Invalid hex length")
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    companion object {
        private const val MAGIC = 0x4C554D31 // "LUM1"
        private val GCM_MAGIC = byteArrayOf(0x4C, 0x47, 0x43, 0x32) // "LGC2"
        private val ECDH_HELLO_HMAC_KEY = "LUMA_SYNC_ECDH_HELLO_V3".toByteArray(Charsets.UTF_8)
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val IO_CHUNK_BYTES = 4096 // Bluetooth L2CAP/RFCOMM-safe chunk size
        private const val MEDIA_STREAM_CHUNK_BYTES = 256 * 1024 // 256KB encrypted frames for photos/videos/audio
        private const val MAX_FRAME_BYTES = 16 * 1024 * 1024
        const val FRAME_HELLO: Byte = 0
        const val FRAME_SNAPSHOT: Byte = 1
        const val FRAME_ACK_OK: Byte = 2
        const val FRAME_REJECTED: Byte = 3
        const val FRAME_ECDH_HELLO: Byte = 4
        const val FRAME_ECDH_APPROVED: Byte = 5
        const val FRAME_MEDIA_REQUEST: Byte = 6
        const val FRAME_MEDIA_CHUNK: Byte = 7
        const val FRAME_MEDIA_DONE: Byte = 8

        fun sanitizeMediaFileName(raw: String): String {
            val base = raw.trim().substringAfterLast('/').substringAfterLast('\\')
            if (base.isBlank() || base == "." || base == ".." || base.contains("..")) return ""
            return base.replace(Regex("""[^A-Za-z0-9._\-]"""), "_").take(140)
        }
    }
}
