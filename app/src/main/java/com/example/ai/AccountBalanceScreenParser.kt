package com.example.ai

import com.example.data.AccountEntity
import com.example.data.MoneyMath
import java.util.Locale
import kotlin.math.abs

/**
 * A single account & balance snapshot detected from an active screen or shared screenshot
 * (e.g., WeChat Wallet / 零钱通, Alipay 余额 / 余额宝 / 花呗, Bank app balance overview).
 */
data class DetectedAccountBalance(
    val detectedName: String,
    val balance: Double,
    val isLiability: Boolean,
    val sourceLabel: String,
    val confidence: Float,
    val matchedAccountId: Long? = null,
    val matchedAccountName: String? = null,
    val currentAccountBalance: Double? = null
)

/**
 * Exact reconciliation preview explaining how "直接改余额" vs "生成一笔「其他」差额账单" affects
 * both account balance and monthly expense/income totals.
 */
data class AccountReconciliationPlan(
    val oldBalance: Double,
    val newBalance: Double,
    val isLiability: Boolean,
    val balanceDelta: Double, // newBalance - oldBalance
    val adjustmentTxType: String?, // "EXPENSE" | "INCOME" | null (when unchanged)
    val adjustmentCategoryId: String?, // "other_exp" | "other_inc" | null
    val adjustmentAmount: Double, // always >= 0
    val txModeSummary: String,
    val directModeSummary: String
)

object AccountBalanceScreenParser {

    private val STRICT_PRIVACY_WORDS = listOf(
        "输入支付密码", "请输入支付密码", "动态口令", "短信校验码", "交易密码"
    )

    // Strong payment-receipt anchors that indicate a single transaction page rather than an account balance overview
    private val PAYMENT_RECEIPT_ANCHORS = listOf(
        "支付成功", "付款成功", "收款成功", "转账成功", "退款成功",
        "实付金额", "实付款", "本次支付", "交易单号", "商户单号",
        "账单详情", "商品说明", "收款方", "订单编号", "已支付"
    )

    // Explicit balance/asset page anchors
    private val BALANCE_PAGE_ANCHORS = listOf(
        "我的零钱", "零钱通", "账户余额", "可用余额", "活期余额", "卡内余额",
        "总资产", "我的资产", "资产总览", "余额宝", "支付宝余额", "钱包余额",
        "银行卡余额", "储蓄卡余额", "待还金额", "本月应还", "本期应还",
        "已用额度", "可用额度", "花呗账单", "信用卡账单", "零钱明细", "充值", "提现"
    )

    private val CURRENCY_AMOUNT_REGEX = Regex(
        """(?:¥|￥|RMB|CNY)?\s*([+-]?\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|[+-]?\d+\.\d{1,2})\s*(?:元)?""",
        RegexOption.IGNORE_CASE
    )
    private val EXACT_MONEY_LINE_REGEX = Regex(
        """^\s*(?:¥|￥|RMB|CNY)?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:元)?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val NOISE_BALANCE_LABELS = listOf(
        "昨日收益", "累计收益", "七日年化", "万份收益", "利率", "收益率", "年化",
        "限额", "单笔限额", "积分", "红包", "代金券", "优惠券", "可用额度", "总额度"
    )

    private data class KnownAccountPattern(
        val keywords: List<String>,
        val canonicalName: String,
        val isLiability: Boolean = false
    )

    private val KNOWN_ACCOUNT_PATTERNS = listOf(
        KnownAccountPattern(listOf("零钱通"), "微信零钱通", false),
        KnownAccountPattern(listOf("我的零钱", "微信零钱", "零钱余额", "零钱"), "微信钱包", false),
        KnownAccountPattern(listOf("余额宝"), "余额宝", false),
        KnownAccountPattern(listOf("支付宝余额", "我的余额"), "支付宝", false),
        KnownAccountPattern(listOf("花呗", "本月应还", "花呗账单"), "花呗", true),
        KnownAccountPattern(listOf("白条", "京东白条"), "京东白条", true),
        KnownAccountPattern(listOf("招商银行", "招行"), "招商储蓄卡", false),
        KnownAccountPattern(listOf("工商银行", "工行"), "工商银行卡", false),
        KnownAccountPattern(listOf("建设银行", "建行"), "建设银行卡", false),
        KnownAccountPattern(listOf("农业银行", "农行"), "农业银行卡", false),
        KnownAccountPattern(listOf("中国银行", "中行"), "中国银行卡", false),
        KnownAccountPattern(listOf("交通银行", "交行"), "交通银行卡", false),
        KnownAccountPattern(listOf("邮储银行", "邮政储蓄"), "邮储银行卡", false),
        KnownAccountPattern(listOf("平安银行"), "平安银行卡", false),
        KnownAccountPattern(listOf("中信银行"), "中信银行卡", false),
        KnownAccountPattern(listOf("浦发银行"), "浦发银行卡", false),
        KnownAccountPattern(listOf("兴业银行"), "兴业银行卡", false),
        KnownAccountPattern(listOf("光大银行"), "光大银行卡", false),
        KnownAccountPattern(listOf("广发银行"), "广发银行卡", false),
        KnownAccountPattern(listOf("民生银行"), "民生银行卡", false),
        KnownAccountPattern(listOf("云闪付"), "云闪付银行卡", false),
        KnownAccountPattern(listOf("信用卡", "本期应还", "待还金额", "未出账单"), "信用卡", true)
    )

    /**
     * Parses raw text lines (from Accessibility node tree OR OCR) to determine if the current
     * screen is an Account & Balance overview page. Returns a ranked list of detected accounts
     * matched against [existingAccounts], or emptyList() if this is NOT a balance overview screen.
     */
    fun parseAccountBalanceScreen(
        lines: List<String>,
        packageName: String = "",
        existingAccounts: List<AccountEntity> = emptyList()
    ): List<DetectedAccountBalance> {
        val cleaned = lines
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length <= 80 }
        if (cleaned.size < 2) return emptyList()

        val joined = cleaned.joinToString("\n")
        if (STRICT_PRIVACY_WORDS.any { joined.contains(it) }) return emptyList()

        val balanceAnchorHits = BALANCE_PAGE_ANCHORS.count { joined.contains(it) }
        val receiptAnchorHits = PAYMENT_RECEIPT_ANCHORS.count { joined.contains(it) }

        // Reject payment receipts cleanly: if receipt anchors dominate and there is no explicit balance header
        val hasStrongBalanceHeader = listOf(
            "我的零钱", "零钱通", "账户余额", "可用余额", "活期余额", "卡内余额",
            "总资产", "我的资产", "资产总览", "余额宝", "支付宝余额", "本月应还", "本期应还", "待还金额"
        ).any { joined.contains(it) }
        if (receiptAnchorHits >= 2 && !hasStrongBalanceHeader) return emptyList()
        if (receiptAnchorHits >= 1 && balanceAnchorHits == 0) return emptyList()
        if (balanceAnchorHits == 0) return emptyList()

        val sourceLabel = resolveSourceLabel(packageName, joined)
        val candidates = mutableListOf<DetectedAccountBalance>()

        // Pass 1: Look for explicit (Account/Balance Label -> Amount) inline or adjacent pairs
        for (i in cleaned.indices) {
            val line = cleaned[i]
            if (NOISE_BALANCE_LABELS.any { line.contains(it) }) continue

            val matchedPattern = matchLineAccountPattern(line, packageName, joined)
            val isGenericBalanceLabel = listOf(
                "账户余额", "可用余额", "活期余额", "卡内余额", "余额", "我的零钱",
                "总资产", "待还金额", "本月应还", "本期应还", "已用额度"
            ).any { line.contains(it) }

            if (matchedPattern == null && !isGenericBalanceLabel) continue

            // Check inline amount first, then next 1..2 lines (e.g. ["我的零钱", "¥", "1,286.50"])
            var extractedVal = extractInlineAmount(line)
            if (extractedVal == null && i + 1 < cleaned.size) {
                val next1 = cleaned[i + 1]
                if (NOISE_BALANCE_LABELS.none { next1.contains(it) }) {
                    extractedVal = extractExactMoneyLine(next1)
                    if (extractedVal == null && (next1 == "¥" || next1 == "￥" || next1.equals("RMB", true)) && i + 2 < cleaned.size) {
                        extractedVal = extractExactMoneyLine(cleaned[i + 2])
                    }
                }
            }

            if (extractedVal != null && extractedVal >= 0.0 && extractedVal <= 50_000_000.0) {
                val isLiab = matchedPattern?.isLiability
                    ?: listOf("待还", "应还", "信用卡", "花呗", "白条", "欠款").any { line.contains(it) }
                val name = matchedPattern?.canonicalName
                    ?: inferGlobalAccountName(packageName, joined, isLiab)
                val conf = if (matchedPattern != null && hasStrongBalanceHeader) 0.92f else 0.82f
                candidates.add(
                    DetectedAccountBalance(
                        detectedName = name,
                        balance = MoneyMath.roundCents(extractedVal),
                        isLiability = isLiab,
                        sourceLabel = sourceLabel,
                        confidence = conf
                    )
                )
            }
        }

        // Pass 2: Standalone prominent balance figure on dedicated wallet pages (e.g. WeChat "我的零钱" + "¥128.50" + "充值" + "提现")
        if (candidates.isEmpty() && hasStrongBalanceHeader) {
            val prominentAmount = cleaned.firstNotNullOfOrNull { line ->
                if (NOISE_BALANCE_LABELS.any { line.contains(it) }) null
                else if (line.contains("¥") || line.contains("￥") || Regex("""^\d{1,3}(?:,\d{3})*\.\d{2}$""").matches(line)) {
                    extractExactMoneyLine(line)
                } else null
            }
            if (prominentAmount != null && prominentAmount >= 0.0 && prominentAmount <= 50_000_000.0) {
                val isLiab = listOf("待还", "应还", "信用卡", "花呗", "白条").any { joined.contains(it) }
                val name = inferGlobalAccountName(packageName, joined, isLiab)
                candidates.add(
                    DetectedAccountBalance(
                        detectedName = name,
                        balance = MoneyMath.roundCents(prominentAmount),
                        isLiability = isLiab,
                        sourceLabel = sourceLabel,
                        confidence = 0.84f
                    )
                )
            }
        }

        // Deduplicate by canonical name (keep highest confidence) and bind to existing user accounts
        val deduped = LinkedHashMap<String, DetectedAccountBalance>()
        candidates.forEach { item ->
            val existing = deduped[item.detectedName]
            if (existing == null || item.confidence > existing.confidence) {
                deduped[item.detectedName] = item
            }
        }

        return deduped.values.map { det ->
            val bestAcc = findBestMatchingAccount(det, existingAccounts)
            det.copy(
                matchedAccountId = bestAcc?.id,
                matchedAccountName = bestAcc?.name,
                currentAccountBalance = bestAcc?.balance
            )
        }
    }

    /**
     * Computes exact reconciliation math between [oldBalance] and [newBalance] taking [isLiability] into account.
     * Ensures 100% parity between monthly cashflow statistics and account balances.
     */
    fun buildReconciliationPlan(
        oldBalance: Double,
        newBalance: Double,
        isLiability: Boolean,
        accountName: String
    ): AccountReconciliationPlan {
        val oldR = MoneyMath.roundCents(oldBalance)
        val newR = MoneyMath.roundCents(newBalance)
        val delta = MoneyMath.roundCents(newR - oldR)
        val absDelta = MoneyMath.roundCents(abs(delta))

        if (absDelta < 0.01) {
            return AccountReconciliationPlan(
                oldBalance = oldR,
                newBalance = newR,
                isLiability = isLiability,
                balanceDelta = 0.0,
                adjustmentTxType = null,
                adjustmentCategoryId = null,
                adjustmentAmount = 0.0,
                txModeSummary = "识别余额与当前账本完全一致，无需调整",
                directModeSummary = "识别余额与当前账本完全一致"
            )
        }

        // For regular asset accounts: balance drop -> EXPENSE; balance rise -> INCOME.
        // For liability accounts (credit card/花呗): owed balance rise -> EXPENSE; owed balance drop -> INCOME/repayment.
        val isExpenseDiff = if (isLiability) delta > 0.0 else delta < 0.0
        val txType = if (isExpenseDiff) "EXPENSE" else "INCOME"
        val catId = if (isExpenseDiff) "other_exp" else "other_inc"
        val amtStr = String.format(Locale.US, "¥%.2f", absDelta)
        val newStr = String.format(Locale.US, "¥%.2f", newR)

        val txSummary = if (isExpenseDiff) {
            "记一笔「其他支出」$amtStr，自动同步「$accountName」余额为 $newStr（收支与余额严格闭环）"
        } else {
            "记一笔「其他收入」$amtStr，自动同步「$accountName」余额为 $newStr（收支与余额严格闭环）"
        }
        val directSummary = "直接将「$accountName」余额校准为 $newStr，不计入本月收支统计（适合初始化或修正历史偏差）"

        return AccountReconciliationPlan(
            oldBalance = oldR,
            newBalance = newR,
            isLiability = isLiability,
            balanceDelta = delta,
            adjustmentTxType = txType,
            adjustmentCategoryId = catId,
            adjustmentAmount = absDelta,
            txModeSummary = txSummary,
            directModeSummary = directSummary
        )
    }

    fun findBestMatchingAccount(
        detected: DetectedAccountBalance,
        existingAccounts: List<AccountEntity>
    ): AccountEntity? {
        if (existingAccounts.isEmpty()) return null
        val target = detected.detectedName.lowercase(Locale.US)

        // 1. Exact or direct containment match
        existingAccounts.firstOrNull { acc ->
            val n = acc.name.lowercase(Locale.US)
            n == target || n.contains(target) || target.contains(n)
        }?.let { return it }

        // 2. Semantic keyword & iconKey match
        return when {
            target.contains("微信") || target.contains("零钱") ->
                existingAccounts.firstOrNull { it.iconKey == "wechat" || it.name.contains("微信") || it.name.contains("零钱") }
            target.contains("支付宝") || target.contains("余额宝") ->
                existingAccounts.firstOrNull { it.iconKey == "alipay" || it.name.contains("支付宝") || it.name.contains("余额宝") }
            target.contains("花呗") || target.contains("白条") || target.contains("信用") ->
                existingAccounts.firstOrNull { it.isLiability || it.type == "CREDIT" || it.name.contains("信用") || it.name.contains("花呗") }
            target.contains("招商") ->
                existingAccounts.firstOrNull { it.name.contains("招") || it.type == "BANK" }
            target.contains("银行") || target.contains("储蓄") ->
                existingAccounts.firstOrNull { acc ->
                    val bankPrefix = target.take(2)
                    acc.name.contains(bankPrefix)
                } ?: existingAccounts.firstOrNull { it.type == "BANK" || it.iconKey == "bank" }
            else -> null
        }
    }

    private fun matchLineAccountPattern(
        line: String,
        packageName: String,
        fullText: String
    ): KnownAccountPattern? {
        for (pattern in KNOWN_ACCOUNT_PATTERNS) {
            if (pattern.keywords.any { line.contains(it) }) {
                return pattern
            }
        }
        if (line == "余额" || line == "可用余额" || line == "账户余额") {
            return when (packageName) {
                "com.tencent.mm" -> KnownAccountPattern(listOf("零钱"), "微信钱包", false)
                "com.eg.android.AlipayGphone" -> KnownAccountPattern(listOf("余额"), "支付宝", false)
                else -> KNOWN_ACCOUNT_PATTERNS.firstOrNull { p -> p.keywords.any { fullText.contains(it) } }
            }
        }
        return null
    }

    private fun inferGlobalAccountName(packageName: String, joined: String, isLiability: Boolean): String {
        KNOWN_ACCOUNT_PATTERNS.firstOrNull { p -> p.keywords.any { joined.contains(it) } }?.let {
            return it.canonicalName
        }
        return when {
            isLiability -> "信用卡"
            packageName == "com.tencent.mm" -> "微信钱包"
            packageName == "com.eg.android.AlipayGphone" -> "支付宝"
            packageName == "com.unionpay" -> "储蓄卡"
            else -> "资产账户"
        }
    }

    private fun resolveSourceLabel(packageName: String, joined: String): String = when {
        packageName == "com.tencent.mm" || joined.contains("微信") || joined.contains("零钱") -> "微信钱包"
        packageName == "com.eg.android.AlipayGphone" || joined.contains("支付宝") || joined.contains("余额宝") || joined.contains("花呗") -> "支付宝"
        packageName == "com.unionpay" || joined.contains("云闪付") -> "云闪付"
        joined.contains("银行") -> "手机银行"
        else -> "账户余额页"
    }

    private fun extractInlineAmount(line: String): Double? {
        val m = CURRENCY_AMOUNT_REGEX.find(line) ?: return null
        val raw = m.groupValues[1].replace(",", "").trim()
        return raw.toDoubleOrNull()?.let { abs(it) }
    }

    private fun extractExactMoneyLine(line: String): Double? {
        val m = EXACT_MONEY_LINE_REGEX.matchEntire(line.trim()) ?: return null
        val raw = m.groupValues[1].replace(",", "").trim()
        // Reject integer-only small UI counters like "1" or "2026" unless prefixed with currency symbol
        if (!raw.contains('.') && !line.contains('¥') && !line.contains('￥') && !line.contains('元')) {
            return null
        }
        return raw.toDoubleOrNull()
    }
}
