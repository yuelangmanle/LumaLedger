package com.example.sync

import androidx.compose.runtime.Immutable
import com.example.ai.CustomLocalRule
import com.example.ai.LearnedCorrectionRule
import com.example.ai.LocalRuleEngine
import com.example.ai.UserLearningEngine
import com.example.data.AccountEntity
import com.example.data.CustomCategorySpec
import com.example.data.LedgerEntity
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import com.example.data.normalizeTagsCsv
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Mac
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
    val includeCategoriesAndTags: Boolean = true,
    val includeRulesAndMemory: Boolean = true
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
    val preferredTransport: SyncTransportChannel = SyncTransportChannel.LAN_WIFI,
    val allowFallback: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun hasAnyEndpoint(): Boolean =
        hostIp.isNotBlank() || p2pSsid.isNotBlank() || isValidHardwareMac(p2pAddress) || p2pName.isNotBlank() ||
            isValidHardwareMac(btAddress) || btName.isNotBlank()

    fun supportsChannel(channel: SyncTransportChannel): Boolean = when (channel) {
        SyncTransportChannel.LAN_WIFI -> hostIp.isNotBlank()
        SyncTransportChannel.WIFI_DIRECT -> p2pSsid.isNotBlank() || isValidHardwareMac(p2pAddress) || p2pName.isNotBlank()
        SyncTransportChannel.BLUETOOTH -> isValidHardwareMac(btAddress) || btName.isNotBlank()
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
                    val hasAny = ip.isNotBlank() || ps.isNotBlank() || p2p.isNotBlank() || p2pn.isNotBlank() ||
                        bt.isNotBlank() || btn.isNotBlank()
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
    val refundedAmountCny: Double
)

@Immutable
data class SyncSnapshotPayload(
    val protocolVersion: Int = 1,
    val deviceName: String,
    val exportedAt: Long = System.currentTimeMillis(),
    val ledgers: List<SyncLedgerDto> = emptyList(),
    val accounts: List<SyncAccountDto> = emptyList(),
    val transactions: List<SyncTxDto> = emptyList(),
    val includeCategoriesAndTags: Boolean = true,
    val customCategories: List<CustomCategorySpec> = emptyList(),
    val customTags: List<String> = emptyList(),
    val includeRulesAndMemory: Boolean = true,
    val customRules: List<CustomLocalRule> = emptyList(),
    val learnedRules: List<LearnedCorrectionRule> = emptyList()
)

@Immutable
data class SyncAccountDiffItem(
    val accountName: String,
    val isNewAccount: Boolean,
    val isLiability: Boolean,
    val localBalance: Double?,
    val peerBalance: Double,
    val incrementalDeltaCny: Double,
    val newTxCount: Int
)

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
    val newLearnedRules: List<LearnedCorrectionRule>
) {
    val totalDuplicateTxCount: Int get() = exactDuplicateTxCount + fuzzyDuplicateTxCount
    val mergedExistingAccountCount: Int get() = accountDiffs.count { !it.isNewAccount }
    val newAccountCount: Int get() = newAccounts.size
    val totalOptionalExtrasCount: Int
        get() = newCustomCategories.size + newCustomTags.size + newCustomRules.size + newLearnedRules.size
    val hasAnyLocalChanges: Boolean
        get() = newTransactions.isNotEmpty() || newAccounts.isNotEmpty() ||
            newLedgers.isNotEmpty() || totalOptionalExtrasCount > 0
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
                refundedAmountCny = MoneyMath.roundCents(tx.refundedAmountCny)
            )
        }
    }
}

object SyncDiffEngine {
    private const val FUZZY_WINDOW_MS = 120_000L

    private class IndexedFuzzyTx(
        val typeUpper: String,
        val bucketOuterKey: Long,
        val timeBucket: Long,
        val timestamp: Long,
        val normNote: String,
        val normAccount: String,
        val categoryLower: String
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
     * O(1) amortized fuzzy lookup index keyed by `(amountCents << 3 | typeCode)` -> `timeBucket120s`.
     * Reduces dual-phone diff complexity from O(N * M) to O(N + M) — ~1000x faster on 5,000+ bills.
     */
    private class FuzzyTxBucketIndex(initialCapacity: Int) {
        private val buckets = HashMap<Long, HashMap<Long, MutableList<IndexedFuzzyTx>>>(initialCapacity.coerceAtLeast(16))

        fun add(tx: IndexedFuzzyTx) {
            val byTime = buckets.getOrPut(tx.bucketOuterKey) { HashMap(4) }
            byTime.getOrPut(tx.timeBucket) { ArrayList(2) }.add(tx)
        }

        fun hasFuzzyMatch(candidate: IndexedFuzzyTx): Boolean {
            val byTime = buckets[candidate.bucketOuterKey] ?: return false
            val base = candidate.timeBucket
            for (delta in -1L..1L) {
                val list = byTime[base + delta] ?: continue
                for (i in list.indices) {
                    if (list[i].matches(candidate)) return true
                }
            }
            return false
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
        val localLedgerKeys = local.ledgers.mapTo(HashSet(local.ledgers.size * 2)) { SyncFingerprint.normalizeKey(it.name) }
        val seenNewLedgers = HashSet<String>()
        val newLedgers = remote.ledgers.filter {
            val k = SyncFingerprint.normalizeKey(it.name)
            k.isNotBlank() && k !in localLedgerKeys && seenNewLedgers.add(k)
        }

        val localAccountsByKey = local.accounts.associateBy { accountKey(it.name, it.isLiability) }
        val seenNewAccounts = HashSet<String>()
        val newAccounts = remote.accounts.filter {
            val k = accountKey(it.name, it.isLiability)
            k !in localAccountsByKey && seenNewAccounts.add(k)
        }

        // O(N + M) 2-tier transaction dedup: exact SHA-256 hash first, then O(1) ±120s bucket-indexed fuzzy match
        val localHashes = HashSet<String>((local.transactions.size * 2).coerceAtLeast(16))
        val localIndexed = ArrayList<Pair<SyncTxDto, IndexedFuzzyTx>>(local.transactions.size)
        val localFuzzyIndex = FuzzyTxBucketIndex(local.transactions.size)
        local.transactions.forEach { tx ->
            localHashes.add(tx.syncHash)
            val idx = indexTx(tx)
            localIndexed.add(tx to idx)
            localFuzzyIndex.add(idx)
        }

        val remoteHashes = HashSet<String>((remote.transactions.size * 2).coerceAtLeast(16))
        val remoteFuzzyIndex = FuzzyTxBucketIndex(remote.transactions.size)
        val acceptedNewHashes = HashSet<String>()
        val acceptedNewTxs = ArrayList<SyncTxDto>()
        var exactDupes = 0
        var fuzzyDupes = 0

        remote.transactions.forEach { remoteTx ->
            remoteHashes.add(remoteTx.syncHash)
            val rIdx = indexTx(remoteTx)
            remoteFuzzyIndex.add(rIdx)

            if (remoteTx.amountCny <= 0.0) return@forEach
            if (remoteTx.syncHash in localHashes || remoteTx.syncHash in acceptedNewHashes) {
                exactDupes++
                return@forEach
            }
            if (localFuzzyIndex.hasFuzzyMatch(rIdx)) {
                fuzzyDupes++
                return@forEach
            }
            acceptedNewHashes.add(remoteTx.syncHash)
            acceptedNewTxs.add(remoteTx)
            // Add into localFuzzyIndex so duplicate fuzzy copies inside remote payload are also caught in O(1)!
            localFuzzyIndex.add(rIdx)
        }

        // O(N) estimate of how many transactions from local will be newly imported on peer phone
        var peerExpectedNewTx = 0
        for (i in localIndexed.indices) {
            val (localTx, lIdx) = localIndexed[i]
            if (localTx.amountCny > 0.0 &&
                localTx.syncHash !in remoteHashes &&
                !remoteFuzzyIndex.hasFuzzyMatch(lIdx)
            ) {
                peerExpectedNewTx++
            }
        }

        // Per-account incremental balance delta preview from newly imported transactions (integer cents)
        val deltaCentsByAccKey = HashMap<String, Long>()
        val countByAccKey = HashMap<String, Int>()
        val allKnownAccountsByNormName = HashMap<String, SyncAccountDto>(local.accounts.size + newAccounts.size)
        // Prefer local existing accounts first so merged accounts resolve deterministically
        newAccounts.forEach { allKnownAccountsByNormName[SyncFingerprint.normalizeKey(it.name)] = it }
        local.accounts.forEach { allKnownAccountsByNormName[SyncFingerprint.normalizeKey(it.name)] = it }

        fun addDelta(accName: String, deltaCents: Long) {
            val norm = SyncFingerprint.normalizeKey(accName)
            if (norm.isBlank() || deltaCents == 0L) return
            val acc = allKnownAccountsByNormName[norm] ?: return
            val key = accountKey(acc.name, acc.isLiability)
            val signed = if (acc.isLiability) -deltaCents else deltaCents
            deltaCentsByAccKey[key] = (deltaCentsByAccKey[key] ?: 0L) + signed
            countByAccKey[key] = (countByAccKey[key] ?: 0) + 1
        }

        acceptedNewTxs.forEach { tx ->
            val cents = MoneyMath.toCents(tx.amountCny)
            when (tx.type.uppercase(Locale.ROOT)) {
                "EXPENSE" -> addDelta(tx.accountName, -cents)
                "INCOME", "REFUND" -> addDelta(tx.accountName, cents)
                "TRANSFER" -> {
                    addDelta(tx.accountName, -cents)
                    addDelta(tx.targetAccountName, cents)
                }
            }
        }

        val seenRemoteDiffKeys = HashSet<String>()
        val accountDiffs = remote.accounts.mapNotNull { peerAcc ->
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
                newTxCount = countByAccKey[key] ?: 0
            )
        }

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

        return SyncDiffReport(
            peerDeviceName = remote.deviceName,
            transportLabel = transportLabel,
            newLedgers = newLedgers,
            newAccounts = newAccounts,
            accountDiffs = accountDiffs,
            newTransactions = acceptedNewTxs.sortedByDescending { it.timestamp },
            exactDuplicateTxCount = exactDupes,
            fuzzyDuplicateTxCount = fuzzyDupes,
            peerExpectedNewTxCount = peerExpectedNewTx,
            newCustomCategories = newCustomCategories,
            newCustomTags = newCustomTags,
            newCustomRules = newCustomRules,
            newLearnedRules = newLearnedRules
        )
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
            put("includeCatTags", payload.includeCategoriesAndTags)
            put("includeRules", payload.includeRulesAndMemory)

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
                    })
                }
            })

            if (payload.includeCategoriesAndTags) {
                put("customCategoriesJson", CustomCategorySpec.serializeList(payload.customCategories))
                put("customTags", JSONArray().apply { payload.customTags.forEach { put(it) } })
            }
            if (payload.includeRulesAndMemory) {
                put("customRulesJson", LocalRuleEngine.serializeCustomRules(payload.customRules))
                put("learnedRulesJson", UserLearningEngine.serializeRules(payload.learnedRules))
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
                    refundedAmountCny = o.optDouble("ra", 0.0)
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

        return SyncSnapshotPayload(
            protocolVersion = root.optInt("v", 1),
            deviceName = root.optString("deviceName", "对端光羽设备"),
            exportedAt = root.optLong("exportedAt", System.currentTimeMillis()),
            ledgers = ledgers,
            accounts = accounts,
            transactions = transactions,
            includeCategoriesAndTags = includeCatTags,
            customCategories = customCategories,
            customTags = customTags,
            includeRulesAndMemory = includeRules,
            customRules = customRules,
            learnedRules = learnedRules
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
    val channel: SyncTransportChannel = SyncTransportChannel.LAN_WIFI,
    val peerName: String = ""
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Authenticated, length-prefixed 4KB-chunked framed channel shared across LAN TCP, Wi-Fi Direct,
 * and Bluetooth RFCOMM. 4KB chunking prevents Bluetooth L2CAP MTU buffer drops on Xiaomi/Samsung
 * AND streams real-time byte-level Sending / Receiving progress to the transfer animation UI.
 */
class SyncFramedChannel(
    inputStream: InputStream,
    outputStream: OutputStream,
    private val sessionPin: String
) {
    private val din = DataInputStream(java.io.BufferedInputStream(inputStream, 32 * 1024))
    private val dout = DataOutputStream(java.io.BufferedOutputStream(outputStream, 32 * 1024))

    data class Frame(val type: Byte, val payload: ByteArray)

    fun writeFrame(
        type: Byte,
        payload: ByteArray,
        onBytesSent: ((sent: Long, total: Long) -> Unit)? = null
    ) {
        val mac = computeHmac(type, payload)
        synchronized(dout) {
            dout.writeInt(MAGIC)
            dout.writeByte(type.toInt())
            dout.writeInt(payload.size)
            dout.write(mac)
            var offset = 0
            val total = payload.size
            if (total == 0) {
                dout.flush()
                onBytesSent?.invoke(0L, 0L)
                return
            }
            while (offset < total) {
                val chunk = minOf(IO_CHUNK_BYTES, total - offset)
                dout.write(payload, offset, chunk)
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
        val payload = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val chunk = minOf(IO_CHUNK_BYTES, len - offset)
            val n = din.read(payload, offset, chunk)
            if (n < 0) throw IOException("连接提前断开（已接收 $offset / $len 字节）")
            offset += n
            onBytesReceived?.invoke(offset.toLong(), len.toLong())
        }
        val actualMac = computeHmac(type, payload)
        if (!MessageDigest.isEqual(expectedMac, actualMac)) {
            throw SecurityException("配对码校验未通过，请确认两台手机的 6 位配对码一致")
        }
        return Frame(type, payload)
    }

    data class PeerHelloInfo(
        val deviceId: String,
        val deviceName: String
    )

    fun readClientHello(): PeerHelloInfo {
        val frame = readFrame()
        if (frame.type != FRAME_HELLO) throw IOException("握手帧异常")
        return parseHelloPayload(frame.payload)
    }

    fun sendHelloReply(localDeviceId: String, localDeviceName: String) {
        writeFrame(FRAME_HELLO, encodeHelloPayload(localDeviceId, localDeviceName))
    }

    fun sendRejected(reason: String) {
        runCatching { writeFrame(FRAME_REJECTED, reason.toByteArray(Charsets.UTF_8)) }
    }

    fun clientSendHelloAndAwaitReply(localDeviceId: String, localDeviceName: String): PeerHelloInfo {
        writeFrame(FRAME_HELLO, encodeHelloPayload(localDeviceId, localDeviceName))
        val resp = readFrame()
        if (resp.type == FRAME_REJECTED) {
            val msg = String(resp.payload, Charsets.UTF_8).ifBlank { "对端拒绝了陌生设备连接" }
            throw SecurityException(msg)
        }
        if (resp.type != FRAME_HELLO) throw IOException("主机握手响应异常")
        return parseHelloPayload(resp.payload)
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
            sendHelloReply(localDeviceId, localDeviceName)
            peer to hostExchangeSnapshotAfterHello(localBytes, onProgress)
        } else {
            val peer = clientSendHelloAndAwaitReply(localDeviceId, localDeviceName)
            peer to clientExchangeSnapshotAfterHello(localBytes, onProgress)
        }
    }

    private fun encodeHelloPayload(deviceId: String, deviceName: String): ByteArray =
        JSONObject().apply {
            put("did", deviceId)
            put("name", deviceName)
        }.toString().toByteArray(Charsets.UTF_8)

    private fun parseHelloPayload(bytes: ByteArray): PeerHelloInfo {
        val text = String(bytes, Charsets.UTF_8).trim()
        return runCatching {
            val obj = JSONObject(text)
            PeerHelloInfo(
                deviceId = obj.optString("did", "").trim(),
                deviceName = obj.optString("name", "对端光羽手机").ifBlank { "对端光羽手机" }
            )
        }.getOrElse {
            PeerHelloInfo(deviceId = "", deviceName = text.removePrefix("LUMA_HELLO_V2:").ifBlank { "对端光羽手机" })
        }
    }

    private fun computeHmac(type: Byte, payload: ByteArray): ByteArray {
        val keyBytes = "LUMA_SYNC_V1:$sessionPin".toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        mac.update(type)
        mac.update(payload)
        return mac.doFinal()
    }

    companion object {
        private const val MAGIC = 0x4C554D31 // "LUM1"
        private const val IO_CHUNK_BYTES = 4096 // Bluetooth RFCOMM L2CAP-safe chunk size
        private const val MAX_FRAME_BYTES = 16 * 1024 * 1024
        const val FRAME_HELLO: Byte = 0
        const val FRAME_SNAPSHOT: Byte = 1
        const val FRAME_ACK_OK: Byte = 2
        const val FRAME_REJECTED: Byte = 3
    }
}
