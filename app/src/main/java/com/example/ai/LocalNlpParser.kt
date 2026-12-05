package com.example.ai

import com.example.data.FinanceCatalog
import java.util.UUID

/**
 * Zero-latency on-device Chinese financial NLP parser.
 * Parses single sentences, messy multi-transaction paragraphs, and WeChat/Alipay/Bank payment notifications.
 */
object LocalNlpParser {

    private val incomeKeywords = listOf(
        "收入", "工资", "发薪", "奖金", "报销", "退款", "返现", "收款", "到账",
        "稿费", "兼职", "分红", "收益", "利息", "还钱", "收到", "进账", "转入", "赚了"
    )

    private val accountHints = listOf(
        "微信" to "微信",
        "支付宝" to "支付宝",
        "花呗" to "支付宝",
        "招行" to "储蓄卡",
        "招商" to "储蓄卡",
        "工商" to "储蓄卡",
        "建行" to "储蓄卡",
        "农行" to "储蓄卡",
        "银行卡" to "储蓄卡",
        "储蓄卡" to "储蓄卡",
        "信用卡" to "信用卡",
        "现金" to "现金"
    )

    private val currencyHints = listOf(
        "美元" to "USD", "美金" to "USD", "usd" to "USD", "$" to "USD",
        "日元" to "JPY", "jpy" to "JPY",
        "欧元" to "EUR", "eur" to "EUR", "€" to "EUR",
        "港币" to "HKD", "港元" to "HKD", "hkd" to "HKD",
        "英镑" to "GBP", "gbp" to "GBP", "£" to "GBP"
    )

    private val amountRegex = Regex(
        """(?:人民币|¥|￥|\$|€|£)?\s*(\d+(?:\.\d{1,2})?)\s*(?:元|块|块钱|CNY|RMB|USD|JPY|EUR|HKD|GBP|美元|日元|欧元|港币|英镑)?""",
        RegexOption.IGNORE_CASE
    )

    private val strongAmountRegex = Regex(
        """(?:花了|消费|支付|付款|付了|收了|收到|到账|赚了|报销了?|转入|支出|收入|用了|买了.*?|吃了.*?|打车|地铁|拉面|奶茶|咖啡|房租|¥|￥|\$|€|£)\s*(\d+(?:\.\d{1,2})?)|(\d+(?:\.\d{1,2})?)\s*(?:元|块|块钱|美元|日元|欧元|港币|英镑|CNY|USD|JPY|EUR|HKD|GBP)""",
        RegexOption.IGNORE_CASE
    )

    fun parseBatchParagraph(rawInput: String): List<ParsedTransactionDraft> {
        val cleaned = rawInput.trim()
        if (cleaned.isBlank()) return emptyList()

        // Split by Chinese/English sentence & clause punctuation
        val clauses = cleaned.split(Regex("""[。\n;；!！?？,，、]+"""))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val drafts = mutableListOf<ParsedTransactionDraft>()
        for (clause in clauses) {
            val draft = parseSingleClause(clause)
            if (draft != null) {
                drafts.add(draft)
            }
        }

        // Fallback: if splitting yielded nothing, try whole input as single record
        if (drafts.isEmpty()) {
            parseSingleClause(cleaned)?.let { drafts.add(it) }
        }
        return drafts
    }

    fun parseSingleClause(clause: String): ParsedTransactionDraft? {
        val amount = extractAmount(clause) ?: return null
        if (amount <= 0.0) return null

        val isIncome = incomeKeywords.any { clause.contains(it) } &&
            !clause.contains("待报销") &&
            !clause.contains("需要报销") &&
            !clause.contains("垫付")

        val type = if (isIncome) "INCOME" else "EXPENSE"
        val currency = detectCurrency(clause)
        val account = detectAccount(clause)
        val category = FinanceCatalog.guessCategory(clause, type)

        val reimburseStatus = when {
            clause.contains("AA") || clause.contains("aa") || clause.contains("平摊") || clause.contains("垫付") -> "PENDING_AA"
            clause.contains("待报销") || clause.contains("可报销") || (clause.contains("出差") && type == "EXPENSE") -> "PENDING_REIMBURSE"
            else -> "NONE"
        }

        val splitAmount = when (reimburseStatus) {
            "PENDING_AA" -> amount / 2.0
            "PENDING_REIMBURSE" -> amount
            else -> 0.0
        }

        val note = buildCleanNote(clause, category.name)

        return ParsedTransactionDraft(
            id = UUID.randomUUID().toString(),
            type = type,
            amount = amount,
            currencyCode = currency,
            categoryId = category.id,
            accountHint = account,
            note = note,
            reimburseStatus = reimburseStatus,
            splitAmount = splitAmount,
            selected = true
        )
    }

    /**
     * Parses WeChat Pay, Alipay, UnionPay, and Bank notification titles/content.
     */
    fun parsePaymentNotification(packageName: String, title: String, content: String): ParsedNotificationRecord? {
        val full = "$title $content".trim()
        val paymentMarkers = listOf("支付", "付款", "消费", "扣款", "支出", "收款", "到账", "转入", "转账", "账单", "元", "¥", "￥")
        if (paymentMarkers.none { full.contains(it) }) return null

        // Filter out obvious promotional/marketing notifications
        val spamMarkers = listOf("领红包", "免费领", "优惠券", "抽奖", "理财推荐", "立减金活动", "邀请好友")
        if (spamMarkers.any { full.contains(it) }) return null

        val amount = extractAmount(full) ?: return null
        if (amount <= 0.0 || amount > 10_000_000.0) return null

        val isIncome = listOf("收款", "到账", "转入", "退款", "收入", "入账").any { full.contains(it) } &&
            !listOf("向", "支付", "付款", "消费", "扣款", "支出").any { full.contains(it) }

        val type = if (isIncome) "INCOME" else "EXPENSE"
        val sourceApp = when {
            packageName.contains("tencent.mm") || full.contains("微信") -> "微信支付"
            packageName.contains("AlipayGphone") || full.contains("支付宝") -> "支付宝"
            packageName.contains("unionpay") || full.contains("云闪付") -> "云闪付"
            full.contains("招商") || full.contains("招行") -> "招商银行"
            full.contains("工商") || full.contains("工行") -> "工商银行"
            full.contains("建设") || full.contains("建行") -> "建设银行"
            else -> title.take(12).ifBlank { "支付通知" }
        }

        val accountHint = when {
            sourceApp.contains("微信") -> "微信"
            sourceApp.contains("支付宝") -> "支付宝"
            full.contains("信用卡") -> "信用卡"
            else -> "储蓄卡"
        }

        val merchant = extractMerchant(full) ?: sourceApp
        val category = FinanceCatalog.guessCategory("$merchant $full", type)

        return ParsedNotificationRecord(
            sourceApp = sourceApp,
            accountHint = accountHint,
            merchant = merchant,
            amount = amount,
            type = type,
            categoryId = category.id,
            rawText = full
        )
    }

    private fun extractAmount(text: String): Double? {
        // First look for explicit currency/verb-anchored numbers
        val strongMatches = strongAmountRegex.findAll(text).mapNotNull { m ->
            val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
            raw.toDoubleOrNull()
        }.toList()
        if (strongMatches.isNotEmpty()) return strongMatches.last()

        // Otherwise take last plausible number (skipping obvious dates like 12月4日)
        val strippedDates = text
            .replace(Regex("""\d{4}[-/年]\d{1,2}[-/月]\d{1,2}日?"""), " ")
            .replace(Regex("""\d{1,2}月\d{1,2}[日号]"""), " ")
            .replace(Regex("""\d{1,2}:\d{2}"""), " ")
        val matches = amountRegex.findAll(strippedDates).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toList()
        return matches.lastOrNull()
    }

    private fun detectAccount(text: String): String {
        for ((kw, hint) in accountHints) {
            if (text.contains(kw, ignoreCase = true)) return hint
        }
        return ""
    }

    private fun detectCurrency(text: String): String {
        val lower = text.lowercase()
        for ((kw, code) in currencyHints) {
            if (lower.contains(kw)) return code
        }
        return "CNY"
    }

    private fun extractMerchant(text: String): String? {
        val patterns = listOf(
            Regex("""向\s*([^\s，,。：:支付付款消费]{2,18}?)\s*(?:支付|付款|转账)"""),
            Regex("""在\s*([^\s，,。：:消费支付]{2,18}?)\s*(?:消费|支付|刷卡)"""),
            Regex("""商户[：:]\s*([^\s，,。]{2,18})"""),
            Regex("""付款给\s*([^\s，,。]{2,18})""")
        )
        for (p in patterns) {
            val found = p.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    private fun buildCleanNote(clause: String, fallback: String): String {
        val cleaned = clause
            .replace(Regex("""(?:人民币|¥|￥|\$|€|£)?\s*\d+(?:\.\d{1,2})?\s*(?:元|块|块钱|CNY|RMB|USD|JPY|EUR|HKD|GBP|美元|日元|欧元|港币|英镑)?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""(花了|付了|支付了?|用了|微信|支付宝|招行卡|储蓄卡|信用卡|现金|待报销)"""), "")
            .trim()
        return cleaned.take(28).ifBlank { fallback }
    }
}

data class ParsedNotificationRecord(
    val sourceApp: String,
    val accountHint: String,
    val merchant: String,
    val amount: Double,
    val type: String,
    val categoryId: String,
    val rawText: String
)
