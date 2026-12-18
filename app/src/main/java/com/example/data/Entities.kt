package com.example.data

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "ledgers")
data class LedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val accentHex: Long,
    val iconKey: String,
    val defaultCurrency: String = "CNY",
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String, // "WALLET", "BANK", "CASH", "CREDIT"
    val balance: Double,
    val accentHex: Long,
    val iconKey: String,
    val isLiability: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["ledgerId", "timestamp"], name = "idx_tx_ledger_ts"),
        Index(value = ["timestamp", "id"], name = "idx_tx_ts_id"),
        Index(value = ["accountId"], name = "idx_tx_account"),
        Index(value = ["targetAccountId"], name = "idx_tx_target_account"),
        Index(value = ["refundTargetTxId"], name = "idx_tx_refund_target")
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ledgerId: Long,
    val accountId: Long,
    val targetAccountId: Long? = null,
    val type: String, // "EXPENSE", "INCOME", "TRANSFER", "REFUND"
    val amountCny: Double,
    val originalAmount: Double,
    val currencyCode: String = "CNY",
    val exchangeRate: Double = 1.0,
    val categoryId: String,
    val note: String,
    val timestamp: Long = System.currentTimeMillis(),
    val entrySource: String = "MANUAL", // MANUAL, AUTO_NOTIFY, BACK_TAP, GESTURE, SHARE, AI_SINGLE, AI_BATCH, RECURRING, REIMBURSE_SETTLE, TEMPLATE, REFUND_OFFSET
    val reimburseStatus: String = "NONE", // NONE, PENDING_REIMBURSE, REIMBURSED, PENDING_AA, AA_SETTLED
    val splitAmount: Double = 0.0, // Pending collectible amount for AA/Reimburse
    val tagsCsv: String = "", // Comma-separated normalized tags without '#', e.g. "出差,报销"
    val refundTargetTxId: Long? = null, // Original EXPENSE transaction ID when type == "REFUND"
    val refundedAmountCny: Double = 0.0, // Accumulated CNY refunded back onto this EXPENSE
    val journalBody: String = "", // Rich free-form life notes, dining/travel diary, or rants
    val mediaAttachmentsJson: String = "", // JSON array of TransactionMediaAttachment stored in isolated .nomedia vault
    val memoryUpdatedAt: Long = 0L // Epoch millis of last journal or media edit (used for latest-wins P2P sync)
) {
    /**
     * Net expenditure in CNY after deducting any linked refunds.
     * Refunds themselves ("REFUND") are not counted as expense or income.
     */
    val netExpenseCny: Double
        get() = if (type == "EXPENSE") {
            MoneyMath.roundCents((amountCny - refundedAmountCny).coerceAtLeast(0.0))
        } else 0.0

    val parsedTags: List<String>
        get() = if (tagsCsv.isEmpty()) emptyList() else normalizeTagsList(tagsCsv)

    val parsedMediaAttachments: List<com.example.media.TransactionMediaAttachment>
        get() = com.example.media.TransactionMediaCodec.decode(mediaAttachmentsJson)

    val hasRichMemory: Boolean
        get() = journalBody.isNotBlank() || mediaAttachmentsJson.isNotBlank()

    companion object {
        const val NO_ACCOUNT_ID: Long = -1L
    }
}

fun normalizeTagsCsv(raw: String): String =
    if (raw.isBlank()) "" else normalizeTagsList(raw).joinToString(",")

fun normalizeTagsList(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    // Fast-path single clean tag (zero regex / multi-delimiter scan overhead)
    var hasDelimiter = false
    for (i in raw.indices) {
        val c = raw[i]
        if (c == ',' || c == '，' || c == ' ' || c == ';' || c == '；') {
            hasDelimiter = true
            break
        }
    }
    if (!hasDelimiter) {
        val clean = raw.trim().removePrefix("#").take(24)
        return if (clean.isEmpty()) emptyList() else listOf(clean)
    }
    return raw.split(",", "，", " ", ";", "；")
        .map { it.trim().removePrefix("#").take(24) }
        .filter { it.isNotBlank() }
        .distinct()
}

@Immutable
@Entity(
    tableName = "budgets",
    indices = [
        Index(value = ["ledgerId", "monthKey", "categoryId"], name = "idx_budget_lookup")
    ]
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ledgerId: Long,
    val monthKey: String, // "2026-12"
    val categoryId: String, // "ALL" or category id
    val limitAmount: Double,
    val rolloverEnabled: Boolean = false
)

@Immutable
@Entity(
    tableName = "recurring_rules",
    indices = [
        Index(value = ["enabled", "dayOfMonth"], name = "idx_recurring_enabled_dom")
    ]
)
data class RecurringRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val ledgerId: Long,
    val accountId: Long,
    val type: String, // "EXPENSE" or "INCOME"
    val amount: Double,
    val categoryId: String,
    val dayOfMonth: Int,
    val frequency: String = "MONTHLY", // MONTHLY, WEEKLY
    val autoLog: Boolean = true,
    val lastTriggeredMonth: String = "",
    val enabled: Boolean = true
)

@Immutable
@Entity(tableName = "savings_goals")
data class SavingsGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val targetAmount: Double,
    val currentAmount: Double = 0.0,
    val accentHex: Long = 0xFF9A7B4F,
    val note: String = "",
    val achieved: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "savings_challenges")
data class SavingsChallengeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subtitle: String,
    val templateType: String, // "WEEK52", "MILK_TEA_30", "DAILY_SPARE"
    val totalSteps: Int,
    val completedStepsCsv: String = "",
    val stepAmountsCsv: String,
    val totalSaved: Double = 0.0
)

@Immutable
@Entity(tableName = "pending_auto_records")
data class PendingAutoRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceApp: String, // "微信支付", "支付宝", "银行通知", "剪贴板/分享"
    val accountHint: String,
    val merchant: String,
    val amount: Double,
    val type: String, // "EXPENSE" or "INCOME"
    val categoryId: String,
    val rawText: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "quick_templates",
    indices = [
        Index(value = ["useCount", "lastUsedAt"], name = "idx_template_usage")
    ]
)
data class QuickTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val ledgerId: Long = 1L,
    val accountId: Long = 1L,
    val type: String = "EXPENSE", // "EXPENSE" or "INCOME"
    val amount: Double,
    val currencyCode: String = "CNY",
    val categoryId: String,
    val tagsCsv: String = "",
    val note: String = "",
    val useCount: Int = 0,
    val lastUsedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)
