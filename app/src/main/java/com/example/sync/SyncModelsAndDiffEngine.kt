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

enum class SyncTransportMode(val label: String, val subtitle: String) {
    NFC_LAN("NFC 碰一碰", "轻触握手 · 局域网极速传"),
    LAN_WIFI("局域网发现", "同 Wi-Fi 自动发现附近手机"),
    WIFI_DIRECT("Wi-Fi 直连", "无路由器点对点高速直连"),
    BLUETOOTH("蓝牙离线", "无网户外兜底互传")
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
data class SyncPairingTicket(
    val deviceName: String,
    val hostIp: String = "",
    val port: Int = DEFAULT_LAN_PORT,
    val pin: String = generateSixDigitPin(),
    val btAddress: String = "",
    val btName: String = "",
    val modeHint: String = "LAN",
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toUriString(): String {
        fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
        val parts = mutableListOf(
            "v=1",
            "name=${enc(deviceName.take(28))}",
            "pin=${enc(pin)}",
            "mode=${enc(modeHint)}"
        )
        if (hostIp.isNotBlank()) {
            parts += "ip=${enc(hostIp)}"
            parts += "port=$port"
        }
        if (btAddress.isNotBlank()) {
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
    fun toCompactOpticalTag(): String = if (hostIp.isNotBlank()) {
        "LUMA $hostIp:$port #$pin"
    } else {
        "LUMA PIN #$pin"
    }

    companion object {
        const val DEFAULT_LAN_PORT = 39482
        const val DEFAULT_WIFI_DIRECT_PORT = 39483
        const val BT_SERVICE_UUID = "6f3e4b20-9a14-4d6f-8f4e-77a9e6c14201"
        const val BT_SERVICE_NAME = "LumaLedgerSync"
        private val OPTICAL_REGEX = Regex(
            """(?:LUMA\s+)?(\d{1,3}(?:\.\d{1,3}){3})\s*[:：]\s*(\d{2,5})\s*[#＃\s]+(\d{6})""",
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
                    val bt = map["bt"].orEmpty().trim()
                    if (pin.length == 6 && (ip.isNotBlank() || bt.isNotBlank())) {
                        return SyncPairingTicket(
                            deviceName = map["name"].orEmpty().ifBlank { "另一台光羽手机" },
                            hostIp = ip,
                            port = map["port"]?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_LAN_PORT,
                            pin = pin,
                            btAddress = bt,
                            btName = map["btn"].orEmpty(),
                            modeHint = map["mode"].orEmpty().ifBlank { if (ip.isNotBlank()) "LAN" else "BT" }
                        )
                    }
                }
            }

            // Optical OCR or manual paste fallback: "LUMA 192.168.1.8:39482 #123456"
            val match = OPTICAL_REGEX.find(trimmed)
            if (match != null) {
                val ip = match.groupValues[1]
                val port = match.groupValues[2].toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_LAN_PORT
                val pin = match.groupValues[3]
                return SyncPairingTicket(
                    deviceName = "扫码配对设备",
                    hostIp = ip,
                    port = port,
                    pin = pin,
                    modeHint = "LAN"
                )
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

    fun normalizeKey(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(SPACE_PUNCT, "")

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
        val cents = kotlin.math.round(MoneyMath.roundCents(amountCny) * 100.0).toLong()
        val minuteBucket = timestampMs / 60_000L
        val canonical = buildString {
            append(type.uppercase(Locale.ROOT))
            append('|').append(cents)
            append('|').append(currencyCode.uppercase(Locale.ROOT))
            append('|').append(minuteBucket)
            append('|').append(categoryId.trim().lowercase(Locale.ROOT))
            append('|').append(normalizeKey(accountName))
            append('|').append(normalizeKey(targetAccountName))
            append('|').append(normalizeKey(note))
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    /**
     * Fuzzy same-payment guard for dual-phone auto-capture scenarios:
     * Catches the same payment logged on both phones within ±120 seconds with identical
     * cent-precision amount & type and overlapping note OR matching (category + account).
     */
    fun isFuzzySameTransaction(a: SyncTxDto, b: SyncTxDto): Boolean {
        if (!a.type.equals(b.type, ignoreCase = true)) return false
        if (abs(MoneyMath.roundCents(a.amountCny) - MoneyMath.roundCents(b.amountCny)) > 0.005) return false
        if (abs(a.timestamp - b.timestamp) > 120_000L) return false

        val noteA = normalizeKey(a.note)
        val noteB = normalizeKey(b.note)
        val noteSimilar = when {
            noteA.isEmpty() && noteB.isEmpty() -> true
            noteA.isEmpty() || noteB.isEmpty() -> false
            noteA == noteB -> true
            noteA.length >= 2 && noteB.contains(noteA) -> true
            noteB.length >= 2 && noteA.contains(noteB) -> true
            else -> false
        }
        if (noteSimilar) return true

        val sameCat = a.categoryId.equals(b.categoryId, ignoreCase = true)
        val accA = normalizeKey(a.accountName)
        val accB = normalizeKey(b.accountName)
        val sameAcc = accA.isNotEmpty() && accA == accB
        return sameCat && sameAcc
    }

    fun toSyncTxDtos(
        ledgers: List<LedgerEntity>,
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>
    ): List<SyncTxDto> {
        val ledgerNames = ledgers.associate { it.id to it.name }
        val accountNames = accounts.associate { it.id to it.name }
        val hashById = HashMap<Long, String>(transactions.size)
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
            val ledgerName = ledgerNames[tx.ledgerId] ?: ledgers.firstOrNull { it.isDefault }?.name ?: "日常账本"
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

    fun computeDiff(
        local: SyncSnapshotPayload,
        remote: SyncSnapshotPayload,
        transportLabel: String,
        scope: SyncScopeOptions
    ): SyncDiffReport {
        val localLedgerKeys = local.ledgers.map { SyncFingerprint.normalizeKey(it.name) }.toSet()
        val newLedgers = remote.ledgers.filter { SyncFingerprint.normalizeKey(it.name) !in localLedgerKeys }

        val localAccountsByKey = local.accounts.associateBy { accountKey(it.name, it.isLiability) }
        val newAccounts = remote.accounts.filter { accountKey(it.name, it.isLiability) !in localAccountsByKey }

        // 2-tier transaction dedup: exact SHA-256 hash first, then ±120s fuzzy same-payment window
        val localHashes = local.transactions.mapTo(HashSet(local.transactions.size * 2)) { it.syncHash }
        val acceptedNewHashes = HashSet<String>()
        val acceptedNewTxs = mutableListOf<SyncTxDto>()
        var exactDupes = 0
        var fuzzyDupes = 0

        remote.transactions.forEach { remoteTx ->
            if (remoteTx.amountCny <= 0.0) return@forEach
            if (remoteTx.syncHash in localHashes || remoteTx.syncHash in acceptedNewHashes) {
                exactDupes++
                return@forEach
            }
            val fuzzyHit = local.transactions.any { SyncFingerprint.isFuzzySameTransaction(it, remoteTx) } ||
                acceptedNewTxs.any { SyncFingerprint.isFuzzySameTransaction(it, remoteTx) }
            if (fuzzyHit) {
                fuzzyDupes++
                return@forEach
            }
            acceptedNewHashes.add(remoteTx.syncHash)
            acceptedNewTxs.add(remoteTx)
        }

        // Estimate how many transactions from local will be newly imported on peer phone
        val remoteHashes = remote.transactions.mapTo(HashSet(remote.transactions.size * 2)) { it.syncHash }
        val peerExpectedNewTx = local.transactions.count { localTx ->
            localTx.amountCny > 0.0 &&
                localTx.syncHash !in remoteHashes &&
                remote.transactions.none { SyncFingerprint.isFuzzySameTransaction(it, localTx) }
        }

        // Per-account incremental balance delta preview from newly imported transactions
        val deltaByAccKey = HashMap<String, Double>()
        val countByAccKey = HashMap<String, Int>()
        val allKnownAccountsByNormName = (local.accounts + newAccounts)
            .associateBy { SyncFingerprint.normalizeKey(it.name) }

        fun addDelta(accName: String, delta: Double) {
            val norm = SyncFingerprint.normalizeKey(accName)
            if (norm.isBlank()) return
            val acc = allKnownAccountsByNormName[norm] ?: return
            val key = accountKey(acc.name, acc.isLiability)
            val signed = if (acc.isLiability) -delta else delta
            deltaByAccKey[key] = MoneyMath.roundCents((deltaByAccKey[key] ?: 0.0) + signed)
            countByAccKey[key] = (countByAccKey[key] ?: 0) + 1
        }

        acceptedNewTxs.forEach { tx ->
            when (tx.type.uppercase(Locale.ROOT)) {
                "EXPENSE" -> addDelta(tx.accountName, -tx.amountCny)
                "INCOME", "REFUND" -> addDelta(tx.accountName, tx.amountCny)
                "TRANSFER" -> {
                    addDelta(tx.accountName, -tx.amountCny)
                    addDelta(tx.targetAccountName, tx.amountCny)
                }
            }
        }

        val accountDiffs = remote.accounts.map { peerAcc ->
            val key = accountKey(peerAcc.name, peerAcc.isLiability)
            val localMatch = localAccountsByKey[key]
            SyncAccountDiffItem(
                accountName = peerAcc.name,
                isNewAccount = localMatch == null,
                isLiability = peerAcc.isLiability,
                localBalance = localMatch?.balance,
                peerBalance = peerAcc.balance,
                incrementalDeltaCny = deltaByAccKey[key] ?: 0.0,
                newTxCount = countByAccKey[key] ?: 0
            )
        }

        // Optional scopes: Custom Categories & Tags
        val newCustomCategories = if (scope.includeCategoriesAndTags && remote.includeCategoriesAndTags) {
            val localCatIds = local.customCategories.map { it.id }.toSet()
            val localCatNames = local.customCategories.map { "${it.type}:${SyncFingerprint.normalizeKey(it.name)}" }.toSet()
            remote.customCategories.filter {
                it.id !in localCatIds && "${it.type}:${SyncFingerprint.normalizeKey(it.name)}" !in localCatNames
            }
        } else emptyList()

        val newCustomTags = if (scope.includeCategoriesAndTags && remote.includeCategoriesAndTags) {
            val localTags = local.customTags.map { SyncFingerprint.normalizeKey(it) }.toSet()
            remote.customTags.filter { it.isNotBlank() && SyncFingerprint.normalizeKey(it) !in localTags }
        } else emptyList()

        // Optional scopes: Local Custom Rules & Self-Learning Memory
        val newCustomRules = if (scope.includeRulesAndMemory && remote.includeRulesAndMemory) {
            val localRuleIds = local.customRules.map { it.id }.toSet()
            val localRuleSigs = local.customRules.map {
                "${SyncFingerprint.normalizeKey(it.name)}|${it.keywords.sorted().joinToString(",")}"
            }.toSet()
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

    fun encodeSnapshotGzip(payload: SyncSnapshotPayload): ByteArray {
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
        val rawBytes = root.toString().toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(rawBytes) }
        return out.toByteArray()
    }

    fun decodeSnapshotGzip(compressed: ByteArray): SyncSnapshotPayload {
        val raw = GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
        val root = JSONObject(String(raw, Charsets.UTF_8))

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

/**
 * Authenticated, length-prefixed framed channel shared across LAN TCP, Wi-Fi Direct, and Bluetooth RFCOMM.
 * Frame format: [4B magic 0x4C554D31]["1B frameType"]["4B payloadLen"]["32B HMAC-SHA256"]["payload bytes"]
 */
class SyncFramedChannel(
    inputStream: InputStream,
    outputStream: OutputStream,
    private val sessionPin: String
) {
    private val din = DataInputStream(inputStream)
    private val dout = DataOutputStream(outputStream)

    data class Frame(val type: Byte, val payload: ByteArray)

    fun writeFrame(type: Byte, payload: ByteArray) {
        val mac = computeHmac(type, payload)
        synchronized(dout) {
            dout.writeInt(MAGIC)
            dout.writeByte(type.toInt())
            dout.writeInt(payload.size)
            dout.write(mac)
            dout.write(payload)
            dout.flush()
        }
    }

    fun readFrame(): Frame {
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
        din.readFully(payload)
        val actualMac = computeHmac(type, payload)
        if (!MessageDigest.isEqual(expectedMac, actualMac)) {
            throw SecurityException("配对码校验未通过，请确认两台手机的 6 位配对码一致")
        }
        return Frame(type, payload)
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
        private const val MAX_FRAME_BYTES = 16 * 1024 * 1024 // 16MB compressed (~120MB raw JSON)
        const val FRAME_SNAPSHOT: Byte = 1
        const val FRAME_ACK_OK: Byte = 2
    }
}
