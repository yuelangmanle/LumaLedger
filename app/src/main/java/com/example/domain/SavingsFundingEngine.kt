package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.AccountEntity
import com.example.data.MoneyMath
import kotlin.random.Random

/**
 * Controls how deposits into Wish Jars ("心愿储蓄罐") and Savings Challenges ("趣味存钱挑战")
 * interact with real ledger accounts and balances.
 */
enum class SavingsFundingMode(
    val title: String,
    val shortLabel: String,
    val description: String
) {
    TRANSFER(
        title = "账户互转（推荐）",
        shortLabel = "互转存钱",
        description = "从扣款账户转入存钱账户，双账户余额实时联动，净资产精准不变"
    ),
    EXPENSE(
        title = "单向扣款（记为储蓄支出）",
        shortLabel = "单向扣款",
        description = "从扣款账户扣减并记一笔储蓄支出，适合存入外部理财或实体存钱罐"
    ),
    BOOKKEEPING_ONLY(
        title = "仅记进度（不动账户）",
        shortLabel = "仅记进度",
        description = "仅记录心愿罐与挑战进度，不修改任何资金账户余额"
    );

    companion object {
        fun fromKey(raw: String?): SavingsFundingMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TRANSFER
    }
}

@Immutable
data class SavingsFundingConfig(
    val mode: SavingsFundingMode = SavingsFundingMode.TRANSFER,
    val defaultSourceAccountId: Long = 0L,
    val defaultTargetAccountId: Long = 0L,
    val challengeAutoBook: Boolean = true,
    /** Optional per-goal `(sourceAccountId, targetAccountId)` override. */
    val goalAccountOverrides: Map<Long, Pair<Long, Long>> = emptyMap()
)

@Immutable
data class ResolvedSavingsRoute(
    val requestedMode: SavingsFundingMode,
    val effectiveMode: SavingsFundingMode,
    val sourceAccount: AccountEntity?,
    val targetAccount: AccountEntity?,
    val needsSeparateTargetAccount: Boolean
) {
    val flowBadgeText: String
        get() = when (effectiveMode) {
            SavingsFundingMode.TRANSFER -> "${sourceAccount?.name ?: "扣款账户"} → ${targetAccount?.name ?: "存钱账户"}"
            SavingsFundingMode.EXPENSE -> "从 ${sourceAccount?.name ?: "未选账户"} 扣款"
            SavingsFundingMode.BOOKKEEPING_ONLY -> "仅记进度 · 不动账户"
        }

    fun withdrawBadgeText(): String = when (effectiveMode) {
        SavingsFundingMode.TRANSFER -> "${targetAccount?.name ?: "存钱账户"} → ${sourceAccount?.name ?: "退回账户"}"
        SavingsFundingMode.EXPENSE -> "退回至 ${sourceAccount?.name ?: "未选账户"}"
        SavingsFundingMode.BOOKKEEPING_ONLY -> "仅调减进度 · 不动账户"
    }
}

@Immutable
data class BalancePreview(
    val sourceAfter: Double?,
    val targetAfter: Double?
)

object SavingsFundingResolver {

    private val DEDICATED_VAULT_HINTS = listOf("小金库", "心愿", "存钱", "金库", "定存")
    private val GENERAL_SAVINGS_HINTS = listOf("储蓄", "零钱通", "余额宝")

    fun resolve(
        config: SavingsFundingConfig,
        accounts: List<AccountEntity>,
        lastUsedAccountId: Long = 0L,
        goalId: Long? = null
    ): ResolvedSavingsRoute {
        if (accounts.isEmpty()) {
            return ResolvedSavingsRoute(
                requestedMode = config.mode,
                effectiveMode = SavingsFundingMode.BOOKKEEPING_ONLY,
                sourceAccount = null,
                targetAccount = null,
                needsSeparateTargetAccount = config.mode == SavingsFundingMode.TRANSFER
            )
        }

        val override = goalId?.let { config.goalAccountOverrides[it] }
        val nonLiability = accounts.filterNot { it.isLiability }

        // 1. Resolve source spending account
        val source = override?.first?.takeIf { it > 0L }?.let { id -> accounts.firstOrNull { it.id == id } }
            ?: config.defaultSourceAccountId.takeIf { it > 0L }?.let { id -> accounts.firstOrNull { it.id == id } }
            ?: lastUsedAccountId.takeIf { it > 0L }?.let { id -> nonLiability.firstOrNull { it.id == id } }
            ?: nonLiability.firstOrNull { it.type == "WALLET" }
            ?: nonLiability.firstOrNull()
            ?: accounts.first()

        // 2. Resolve destination savings account (prefer dedicated wish-vault -> general savings -> BANK -> any other)
        val explicitTarget = override?.second?.takeIf { it > 0L && it != source.id }
            ?.let { id -> accounts.firstOrNull { it.id == id } }
            ?: config.defaultTargetAccountId.takeIf { it > 0L && it != source.id }
                ?.let { id -> accounts.firstOrNull { it.id == id } }

        val target = explicitTarget
            ?: nonLiability.firstOrNull { acc ->
                acc.id != source.id && DEDICATED_VAULT_HINTS.any { hint -> acc.name.contains(hint, ignoreCase = true) }
            }
            ?: nonLiability.firstOrNull { acc ->
                acc.id != source.id && GENERAL_SAVINGS_HINTS.any { hint -> acc.name.contains(hint, ignoreCase = true) }
            }
            ?: nonLiability.firstOrNull { it.id != source.id && it.type == "BANK" }
            ?: nonLiability.firstOrNull { it.id != source.id }

        val needsSeparateTarget = config.mode == SavingsFundingMode.TRANSFER &&
            (target == null || target.id == source.id)

        val effectiveMode = when {
            config.mode == SavingsFundingMode.BOOKKEEPING_ONLY -> SavingsFundingMode.BOOKKEEPING_ONLY
            config.mode == SavingsFundingMode.TRANSFER && !needsSeparateTarget -> SavingsFundingMode.TRANSFER
            config.mode == SavingsFundingMode.TRANSFER && needsSeparateTarget -> SavingsFundingMode.EXPENSE
            else -> SavingsFundingMode.EXPENSE
        }

        return ResolvedSavingsRoute(
            requestedMode = config.mode,
            effectiveMode = effectiveMode,
            sourceAccount = source,
            targetAccount = if (target?.id != source.id) target else null,
            needsSeparateTargetAccount = needsSeparateTarget
        )
    }

    /**
     * Computes exact post-operation account balances in integer cents, matching
     * [com.example.data.FinanceRepository.applyBalanceDelta] semantics for asset vs liability accounts.
     */
    fun previewBalances(
        source: AccountEntity?,
        target: AccountEntity?,
        amount: Double,
        mode: SavingsFundingMode,
        isWithdraw: Boolean
    ): BalancePreview {
        val cleanAmt = MoneyMath.roundCents(amount.coerceAtLeast(0.0))
        if (cleanAmt <= 0.0 || mode == SavingsFundingMode.BOOKKEEPING_ONLY) {
            return BalancePreview(source?.balance, target?.balance)
        }
        return when (mode) {
            SavingsFundingMode.TRANSFER -> {
                if (source == null || target == null || source.id == target.id) {
                    BalancePreview(source?.balance, target?.balance)
                } else if (!isWithdraw) {
                    // Deposit: source -> target
                    val srcAfter = MoneyMath.roundCents(source.balance + if (source.isLiability) cleanAmt else -cleanAmt)
                    val dstAfter = MoneyMath.roundCents(target.balance + if (target.isLiability) -cleanAmt else cleanAmt)
                    BalancePreview(srcAfter, dstAfter)
                } else {
                    // Withdraw: target -> source
                    val dstAfter = MoneyMath.roundCents(target.balance + if (target.isLiability) cleanAmt else -cleanAmt)
                    val srcAfter = MoneyMath.roundCents(source.balance + if (source.isLiability) -cleanAmt else cleanAmt)
                    BalancePreview(srcAfter, dstAfter)
                }
            }
            SavingsFundingMode.EXPENSE -> {
                if (source == null) {
                    BalancePreview(null, target?.balance)
                } else if (!isWithdraw) {
                    val srcAfter = MoneyMath.roundCents(source.balance + if (source.isLiability) cleanAmt else -cleanAmt)
                    BalancePreview(srcAfter, target?.balance)
                } else {
                    val srcAfter = MoneyMath.roundCents(source.balance + if (source.isLiability) -cleanAmt else cleanAmt)
                    BalancePreview(srcAfter, target?.balance)
                }
            }
            SavingsFundingMode.BOOKKEEPING_ONLY -> BalancePreview(source?.balance, target?.balance)
        }
    }
}

enum class ChallengePresetKind(
    val code: String,
    val label: String,
    val defaultTitle: String,
    val defaultSteps: Int,
    val defaultUnitAmount: Int,
    val hint: String
) {
    FIXED_DAILY(
        code = "CUSTOM_FIXED",
        label = "定额打卡",
        defaultTitle = "30 天自律定额储蓄",
        defaultSteps = 30,
        defaultUnitAmount = 30,
        hint = "每格固定金额，轻松建立每日存钱习惯"
    ),
    LADDER(
        code = "CUSTOM_LADDER",
        label = "阶梯递增",
        defaultTitle = "52 周阶梯存钱",
        defaultSteps = 52,
        defaultUnitAmount = 10,
        hint = "从基数起逐格递增，后期成就感拉满"
    ),
    BLIND_BOX(
        code = "CUSTOM_BLIND_BOX",
        label = "零钱盲盒",
        defaultTitle = "28 天幸运盲盒存钱",
        defaultSteps = 28,
        defaultUnitAmount = 25,
        hint = "在基准金额附近随机生成趣味格子，每天抽一格"
    )
}

object SavingsChallengeFactory {

    fun generateStepAmounts(
        kind: ChallengePresetKind,
        steps: Int,
        unitAmount: Int,
        random: Random = Random.Default
    ): List<Int> {
        val safeSteps = steps.coerceIn(7, 100)
        val safeUnit = unitAmount.coerceIn(1, 5000)
        return when (kind) {
            ChallengePresetKind.FIXED_DAILY -> List(safeSteps) { safeUnit }
            ChallengePresetKind.LADDER -> List(safeSteps) { idx -> (idx + 1) * safeUnit }
            ChallengePresetKind.BLIND_BOX -> {
                val minAmt = (safeUnit * 0.4).toInt().coerceAtLeast(1)
                val maxAmt = (safeUnit * 1.8).toInt().coerceAtLeast(minAmt + 2)
                List(safeSteps) { random.nextInt(minAmt, maxAmt + 1) }
            }
        }
    }

    fun pickLuckyRemainingStep(
        totalSteps: Int,
        completedIndices: Set<Int>,
        random: Random = Random.Default
    ): Int? {
        if (totalSteps <= 0) return null
        val remaining = (0 until totalSteps).filter { it !in completedIndices }
        if (remaining.isEmpty()) return null
        return remaining[random.nextInt(remaining.size)]
    }
}
