package com.example.ai

import com.example.data.FinanceCatalog
import java.util.UUID
import kotlin.math.roundToLong

/**
 * Zero-latency, precompiled-regex on-device Chinese financial NLP parser.
 *
 * Parses single sentences (including colloquial Chinese yuan/jiao/fen like "1块3毛5", "两块五", "十块钱"),
 * messy multi-transaction paragraphs, and universal payment notifications from ANY app on the phone
 * (WeChat, Alipay, UnionPay, e-CNY, 18+ Banks, SMS, Meituan, Ele.me, Taobao, JD, PDD, Douyin, Didi, etc.).
 * Automatically enriches every draft with precision categories + multi-tags (e.g. "中午吃了黄焖鸡" -> 餐饮 + [#吃饭, #午餐]).
 */
object LocalNlpParser {

    // All regexes precompiled once for zero hot-path allocation & sub-millisecond parsing
    private val CLAUSE_SPLIT_REGEX = Regex("""[。\n;；!！?？,，、]+""")
    private val BARE_DECIMAL_MONEY_REGEX = Regex("""\d+\.\d{1,2}""")
    private val SMS_BRACKET_REGEX = Regex("""[【\[]([^】\]]{2,10})[】\]]""")
    private val CARD_TAIL_REGEX = Regex("""尾号\s*\d{4}""")
    private val FULL_DATE_REGEX = Regex("""\d{4}[-/年]\d{1,2}[-/月]\d{1,2}[日号]?""")
    private val SHORT_DATE_REGEX = Regex("""\d{1,2}月\d{1,2}[日号]""")
    private val CLOCK_TIME_REGEX = Regex("""\d{1,2}:\d{2}(?::\d{2})?""")
    private val BALANCE_PHRASE_REGEX = Regex("""余额[为是：:]?\s*(?:人民币|¥|￥)?\s*\d[\d,]*(?:\.\d{1,2})?\s*元?""")
    private val NOTE_NUMERIC_STRIP_REGEX = Regex(
        """(?:人民币|RMB|CNY|¥|￥|\$|€|£)?\s*\d+(?:\.\d{1,2})?\s*(?:块钱|元|块|CNY|RMB|USD|JPY|EUR|HKD|GBP|美元|日元|欧元|港币|英镑)?""",
        RegexOption.IGNORE_CASE
    )
    private val NOTE_FILLER_STRIP_REGEX = Regex(
        """(?:今天|昨天|前天|刚才|刚刚|花了|付了|支付了?|用了|微信|支付宝|招行卡|储蓄卡|信用卡|现金|待报销|一共|共计|总共)"""
    )
    private val EXTRA_SPACE_REGEX = Regex("""\s+""")

    private val MERCHANT_PATTERNS = listOf(
        Regex("""向\s*([^\s，,。：:支付付款消费]{2,18}?)\s*(?:支付|付款|转账)"""),
        Regex("""在\s*([^\s，,。：:消费支付]{2,18}?)\s*(?:消费|支付|刷卡|下单)"""),
        Regex("""商户[名称]*[：:]\s*([^\s，,。]{2,18})"""),
        Regex("""付款给\s*([^\s，,。]{2,18})"""),
        Regex("""收款方[：:]\s*([^\s，,。]{2,18})"""),
        Regex("""来自\s*([^\s，,。的]{2,16}?)\s*(?:的收款|转账|退款)""")
    )

    private val incomeKeywords = listOf(
        "收入", "工资", "发薪", "奖金", "报销", "退款", "返现", "收款", "到账",
        "稿费", "兼职", "分红", "收益", "利息", "还钱", "收到", "进账", "转入", "赚了",
        "生活费", "零花钱", "压岁钱", "收到红包", "抢红包", "中奖", "发红包给我",
        "转给我", "打给我", "发给我", "还给我", "退给我", "汇给我", "给我转", "给我打",
        "二手卖出", "闲鱼卖出", "卖掉", "卖了", "回款", "补贴", "津贴", "奖学金"
    )

    private val accountHints = listOf(
        "微信" to "微信",
        "支付宝" to "支付宝",
        "花呗" to "支付宝",
        "余额宝" to "支付宝",
        "云闪付" to "储蓄卡",
        "数字人民币" to "储蓄卡",
        "招行" to "储蓄卡",
        "招商" to "储蓄卡",
        "工商" to "储蓄卡",
        "工行" to "储蓄卡",
        "建行" to "储蓄卡",
        "建设" to "储蓄卡",
        "农行" to "储蓄卡",
        "农业" to "储蓄卡",
        "中行" to "储蓄卡",
        "中国银行" to "储蓄卡",
        "交行" to "储蓄卡",
        "交通银行" to "储蓄卡",
        "邮储" to "储蓄卡",
        "浦发" to "储蓄卡",
        "中信" to "储蓄卡",
        "光大" to "储蓄卡",
        "民生" to "储蓄卡",
        "平安" to "储蓄卡",
        "广发" to "储蓄卡",
        "兴业" to "储蓄卡",
        "银行卡" to "储蓄卡",
        "储蓄卡" to "储蓄卡",
        "借记卡" to "储蓄卡",
        "信用卡" to "信用卡",
        "白条" to "信用卡",
        "月付" to "信用卡",
        "现金" to "现金"
    )

    private val currencyHints = listOf(
        "美元" to "USD", "美金" to "USD", "usd" to "USD", "$" to "USD",
        "日元" to "JPY", "jpy" to "JPY",
        "欧元" to "EUR", "eur" to "EUR", "€" to "EUR",
        "港币" to "HKD", "港元" to "HKD", "hkd" to "HKD",
        "英镑" to "GBP", "gbp" to "GBP", "£" to "GBP"
    )

    // Matches Chinese colloquial yuan/jiao/fen like "1块3毛5", "2块5", "3元8角", "五毛", "10块钱"
    private val colloquialYuanJiaoFenRegex = Regex(
        """([0-9零一二两三四五六七八九十百千万]+)\s*[块元]\s*(?:([0-9零一二两三四五六七八九])\s*[毛角](?:\s*([0-9零一二两三四五六七八九])\s*分?)?|([0-9零一二两三四五六七八九])(?=\s|$|[，,。！!？?]))"""
    )
    private val colloquialJiaoOnlyRegex = Regex(
        """([0-9零一二两三四五六七八九])\s*[毛角](?:\s*([0-9零一二两三四五六七八九])\s*分?)?"""
    )
    private val chineseSimpleYuanRegex = Regex(
        """([零一二两三四五六七八九十百千万]+)\s*(?:块钱|块|元)"""
    )

    private val amountRegex = Regex(
        """(?:人民币|RMB|CNY|¥|￥|\$|€|£)?\s*(\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块|CNY|RMB|USD|JPY|EUR|HKD|GBP|美元|日元|欧元|港币|英镑)?""",
        RegexOption.IGNORE_CASE
    )

    private val strongAmountRegex = Regex(
        """(?:花了|消费|支付|实付|付款|扣款|扣费|支出|付了|收了|收到|到账|赚了|报销了?|转入|转出|转了|打了|发了|给了|收入|入账|代扣|缴费|用了|买了.*?|吃了.*?|喝了.*?|打车|地铁|拉面|奶茶|咖啡|房租|人民币|RMB|¥|￥|\$|€|£)\s*(\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)|(\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块|美元|日元|欧元|港币|英镑|CNY|USD|JPY|EUR|HKD|GBP)""",
        RegexOption.IGNORE_CASE
    )

    // Strict spam/OTP/marketing blockers to prevent false auto-accounting triggers
    private val notificationSpamMarkers = listOf(
        "验证码", "校验码", "动态码", "动态密码", "短信码", "安全码", "口令",
        "领红包", "免费领", "优惠券", "抽奖", "理财推荐", "立减金活动", "邀请好友",
        "签到领", "瓜分", "满减券", "红包雨", "新客专享", "低至", "限时特惠",
        "已发货", "派送中", "已签收", "物流更新", "正在为您备餐", "骑手已接单",
        "登录提醒", "异地登录", "绑定成功", "解绑成功", "密码修改"
    )

    // Strong transaction verbs required for non-dedicated apps (SMS, e-commerce, wallets, etc.)
    private val strongPaymentVerbs = listOf(
        "支付成功", "付款成功", "消费", "扣款", "扣费", "实付", "已支付", "已付款",
        "支出", "交易金额", "收款", "到账", "转入", "入账", "退款成功", "已退款",
        "代扣", "自动扣款", "刷卡", "网上支付", "快捷支付", "扫码支付", "账单支付",
        "付款给", "已扣", "转出", "支付凭证", "付款金额", "消费金额", "动账提醒",
        "交易提醒", "扫二维码付款", "转账给", "零钱支付", "花呗", "白条", "微信支付",
        "你有一笔", "成功支付", "成功付款", "支付了", "付款了", "扣除"
    )

    private val dedicatedPaymentPackages = listOf(
        "com.eg.android.AlipayGphone",
        "com.unionpay",
        "cn.gov.pbc.dcep",
        "com.cmbchina", "cmb.pb", "com.icbc", "com.chinamworld", "com.android.bankabc",
        "com.bankcomm", "com.pingan", "com.spdb", "com.ecitic", "com.cebbank",
        "com.cgbchina", "com.cib.cibmb", "com.yitong.mbank.psbc",
        "com.huawei.wallet", "com.mipay.wallet", "com.finshell.wallet", "com.vivo.wallet",
        "com.google.android.apps.walletnfcrel"
    )

    private val appPackageNameMap = listOf(
        "com.tencent.mm" to "微信支付",
        "com.eg.android.AlipayGphone" to "支付宝",
        "com.unionpay" to "云闪付",
        "cn.gov.pbc.dcep" to "数字人民币",
        "com.sankuai.meituan" to "美团",
        "me.ele" to "饿了么",
        "com.taobao.taobao" to "淘宝",
        "com.tmall.wireless" to "天猫",
        "com.jingdong.app.mall" to "京东",
        "com.xunmeng.pinduoduo" to "拼多多",
        "com.ss.android.ugc.aweme" to "抖音支付",
        "com.smile.gifmaker" to "快手支付",
        "com.sdu.didi.psnger" to "滴滴出行",
        "com.autonavi.minimap" to "高德打车",
        "ctrip.android.view" to "携程旅行",
        "com.MobileTicket" to "铁路12306",
        "com.cmbchina" to "招商银行",
        "cmb.pb" to "招商银行",
        "com.icbc" to "工商银行",
        "com.chinamworld.main" to "建设银行",
        "com.android.bankabc" to "农业银行",
        "com.chinamworld.bocmbci" to "中国银行",
        "com.bankcomm" to "交通银行",
        "com.pingan" to "平安银行",
        "com.spdb" to "浦发银行",
        "com.ecitic" to "中信银行",
        "com.cebbank" to "光大银行",
        "com.cgbchina" to "广发银行",
        "com.cib.cibmb" to "兴业银行",
        "com.yitong.mbank.psbc" to "邮储银行",
        "com.huawei.wallet" to "华为钱包",
        "com.mipay.wallet" to "小米钱包",
        "com.finshell.wallet" to "OPPO钱包",
        "com.vivo.wallet" to "vivo钱包",
        "com.google.android.apps.walletnfcrel" to "Google Wallet"
    )

    private val smsPackages = listOf(
        "mms", "messaging", "sms", "contacts.mms", "incallui"
    )

    private val notificationIncomeKeywords = listOf("收款", "到账", "转入", "退款", "收入", "入账", "返现")
    private val notificationExpenseKeywords = listOf("支付", "付款", "消费", "扣款", "扣费", "支出", "实付", "代扣", "转出", "扣除")

    fun parseBatchParagraph(
        rawInput: String,
        learnedRules: List<LearnedCorrectionRule> = emptyList()
    ): List<ParsedTransactionDraft> = parseBatchWithConfidence(rawInput, learnedRules).first

    /**
     * Parses a sentence or multi-item paragraph and returns `(drafts, confidence 0f..1f)`.
     * Crucially merges dangling context clauses (e.g. "今天中午吃黄焖鸡米饭" + "10块钱")
     * before extracting amounts so context and meal-time tags are never lost across commas.
     */
    fun parseBatchWithConfidence(
        rawInput: String,
        learnedRules: List<LearnedCorrectionRule> = emptyList()
    ): Pair<List<ParsedTransactionDraft>, Float> {
        val cleaned = rawInput.trim()
        if (cleaned.isBlank()) return emptyList<ParsedTransactionDraft>() to 0f

        val rawClauses = cleaned.split(CLAUSE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotBlank() }

        // Merge clauses that have context but no amount into the following clause that carries the amount
        // Example: ["今天中午吃黄焖鸡米饭", "10块钱"] -> ["今天中午吃黄焖鸡米饭 10块钱"]
        val mergedClauses = mutableListOf<String>()
        var pendingContext = ""
        for (piece in rawClauses) {
            val amt = extractAmount(piece)
            if (amt == null || amt <= 0.0) {
                pendingContext = if (pendingContext.isBlank()) piece else "$pendingContext $piece"
            } else {
                val combined = if (pendingContext.isNotBlank()) {
                    val out = "$pendingContext $piece"
                    pendingContext = ""
                    out
                } else {
                    piece
                }
                mergedClauses.add(combined)
            }
        }
        // If trailing context remains after the last drafted clause (e.g. "10块钱，吃黄焖鸡"), attach to last clause
        if (pendingContext.isNotBlank() && mergedClauses.isNotEmpty()) {
            val lastIdx = mergedClauses.lastIndex
            mergedClauses[lastIdx] = "${mergedClauses[lastIdx]} $pendingContext"
        }

        val drafts = mutableListOf<ParsedTransactionDraft>()
        var totalConfidence = 0f
        for (clause in mergedClauses) {
            val (draft, conf) = parseSingleClauseWithConfidence(clause, learnedRules)
            if (draft != null) {
                drafts.add(draft)
                totalConfidence += conf
            }
        }

        if (drafts.isEmpty()) {
            val (single, conf) = parseSingleClauseWithConfidence(cleaned, learnedRules)
            if (single != null) {
                drafts.add(single)
                return drafts to conf
            }
            return emptyList<ParsedTransactionDraft>() to 0f
        }
        val avgConf = (totalConfidence / drafts.size).coerceIn(0f, 1f)
        return drafts to avgConf
    }

    fun parseSingleClause(
        clause: String,
        learnedRules: List<LearnedCorrectionRule> = emptyList()
    ): ParsedTransactionDraft? = parseSingleClauseWithConfidence(clause, learnedRules).first

    private fun parseSingleClauseWithConfidence(
        clause: String,
        learnedRules: List<LearnedCorrectionRule>
    ): Pair<ParsedTransactionDraft?, Float> {
        val amount = extractAmount(clause) ?: return null to 0f
        if (amount <= 0.0) return null to 0f

        val directionalType = UserLearningEngine.detectStrongDirectionalType(clause)
        val isIncomeByKeyword = incomeKeywords.any { clause.contains(it) } &&
            !clause.contains("待报销") &&
            !clause.contains("需要报销") &&
            !clause.contains("垫付")

        val type = when {
            directionalType != null -> directionalType
            isIncomeByKeyword -> "INCOME"
            else -> "EXPENSE"
        }
        val currency = detectCurrency(clause)
        val account = detectAccount(clause)
        val matchedCat = FinanceCatalog.guessCategory(clause, type)

        val reimburseStatus = when {
            clause.contains("AA", ignoreCase = true) || clause.contains("平摊") || clause.contains("垫付") -> "PENDING_AA"
            clause.contains("待报销") || clause.contains("可报销") || (clause.contains("出差") && type == "EXPENSE") -> "PENDING_REIMBURSE"
            else -> "NONE"
        }

        val splitAmount = when (reimburseStatus) {
            "PENDING_AA" -> ((amount / 2.0) * 100.0).roundToLong() / 100.0
            "PENDING_REIMBURSE" -> amount
            else -> 0.0
        }

        val note = buildCleanNote(clause, matchedCat.name)
        val inferredTags = SmartTaggingEngine.inferTags(
            rawText = clause,
            categoryId = matchedCat.id,
            type = type
        )

        val rawDraft = ParsedTransactionDraft(
            id = UUID.randomUUID().toString(),
            type = type,
            amount = amount,
            currencyCode = currency,
            categoryId = matchedCat.id,
            accountHint = account,
            note = note,
            reimburseStatus = reimburseStatus,
            splitAmount = splitAmount,
            tags = inferredTags,
            selected = true
        )
        val finalDraft = UserLearningEngine.applyGuardAndPersonalMemory(rawDraft, clause, learnedRules)

        // Score rule confidence for Rule-First Hybrid Routing:
        // High confidence (>= 0.85) -> 0ms instant answer! Lower -> auto-escalate to AI if desired.
        val hasLearnedRule = UserLearningEngine.findBestMatch(clause, learnedRules) != null
        val isSpecificCategory = finalDraft.categoryId != "other_exp" && finalDraft.categoryId != "other_inc"
        var confidence = 0.72f
        if (hasLearnedRule) confidence += 0.26f
        if (isSpecificCategory) confidence += 0.16f
        if (directionalType != null || isIncomeByKeyword) confidence += 0.10f
        if (account.isNotBlank()) confidence += 0.05f
        if (finalDraft.tags.isNotEmpty()) confidence += 0.03f
        if (clause.length > 42 && !hasLearnedRule) confidence -= 0.15f // Complex narration benefits from LLM
        return finalDraft to confidence.coerceIn(0f, 1f)
    }

    /**
     * Universal Payment Notification Parser supporting ANY payment, bank, SMS, e-commerce,
     * delivery, ride-hailing, travel, or digital wallet notification across the entire phone.
     */
    fun parsePaymentNotification(packageName: String, title: String, content: String): ParsedNotificationRecord? {
        val full = "$title $content".trim()
        if (full.length < 4) return null

        // 1. Strict spam / OTP / marketing rejection
        if (notificationSpamMarkers.any { full.contains(it, ignoreCase = true) }) return null

        // 2. Skip normal WeChat chat messages that aren't official payment / transfer notices
        if (packageName == "com.tencent.mm") {
            val isOfficialWeChatPay = title.contains("微信支付") ||
                title.contains("微信收款") ||
                title.contains("微信转账") ||
                title.contains("服务通知") ||
                content.contains("微信支付") ||
                content.contains("支付成功") ||
                content.contains("支付凭证") ||
                content.contains("收款到账") ||
                content.contains("零钱通") ||
                content.contains("付款给") ||
                content.contains("已支付") ||
                content.contains("已付款") ||
                content.contains("扣费") ||
                content.contains("扣款") ||
                content.contains("赞赏码") ||
                content.contains("微信收款助手")
            if (!isOfficialWeChatPay) return null
        }

        // 3. Require explicit transaction verb + money evidence
        val isDedicatedPaymentApp = dedicatedPaymentPackages.any { packageName.contains(it, ignoreCase = true) } ||
            packageName == "com.tencent.mm"
        val hasStrongVerb = strongPaymentVerbs.any { full.contains(it) }
        val hasCurrencySymbol = full.contains("¥") || full.contains("￥") || full.contains("元") ||
            full.contains("RMB", ignoreCase = true) || full.contains("CNY", ignoreCase = true) ||
            full.contains("人民币") || full.contains("$") || full.contains("块")
        val hasBareDecimalMoney = BARE_DECIMAL_MONEY_REGEX.containsMatchIn(full)

        if (!hasStrongVerb) return null
        if (!hasCurrencySymbol && !(hasBareDecimalMoney && (isDedicatedPaymentApp || full.contains("支付") || full.contains("付款") || full.contains("消费") || full.contains("扣款") || full.contains("收款") || full.contains("实付")))) {
            return null
        }

        val amount = extractAmount(full) ?: return null
        if (amount <= 0.0 || amount > 10_000_000.0) return null

        val isIncome = notificationIncomeKeywords.any { full.contains(it) } &&
            !notificationExpenseKeywords.any { full.contains(it) }

        val type = if (isIncome) "INCOME" else "EXPENSE"
        val sourceApp = resolveSourceAppName(packageName, title, full)

        val accountHint = when {
            sourceApp.contains("微信") -> "微信"
            sourceApp.contains("支付宝") || full.contains("花呗") -> "支付宝"
            full.contains("信用卡") || full.contains("白条") || full.contains("月付") -> "信用卡"
            else -> detectAccount(full).ifBlank { "储蓄卡" }
        }

        val merchant = extractMerchant(full) ?: sourceApp
        val category = FinanceCatalog.guessCategory("$merchant $sourceApp $full", type)
        val tags = SmartTaggingEngine.inferTags("$merchant $sourceApp $full", category.id, type)

        return ParsedNotificationRecord(
            sourceApp = sourceApp,
            accountHint = accountHint,
            merchant = merchant,
            amount = amount,
            type = type,
            categoryId = category.id,
            rawText = full,
            tags = tags
        )
    }

    private fun resolveSourceAppName(packageName: String, title: String, full: String): String {
        val pkgLower = packageName.lowercase()
        for ((pkgKey, label) in appPackageNameMap) {
            if (pkgLower.contains(pkgKey.lowercase())) return label
        }
        val smsBracket = SMS_BRACKET_REGEX.find(full)?.groupValues?.getOrNull(1)
        if (!smsBracket.isNullOrBlank()) return smsBracket

        return when {
            full.contains("微信") -> "微信支付"
            full.contains("支付宝") -> "支付宝"
            full.contains("云闪付") -> "云闪付"
            full.contains("美团") -> "美团"
            full.contains("饿了么") -> "饿了么"
            full.contains("京东") -> "京东"
            full.contains("淘宝") || full.contains("天猫") -> "淘宝天猫"
            full.contains("拼多多") -> "拼多多"
            full.contains("抖音") -> "抖音支付"
            full.contains("滴滴") -> "滴滴出行"
            full.contains("招商") || full.contains("招行") -> "招商银行"
            full.contains("工商") || full.contains("工行") -> "工商银行"
            full.contains("建设") || full.contains("建行") -> "建设银行"
            full.contains("农业") || full.contains("农行") -> "农业银行"
            full.contains("中国银行") || full.contains("中行") -> "中国银行"
            full.contains("交通银行") || full.contains("交行") -> "交通银行"
            full.contains("平安") -> "平安银行"
            full.contains("浦发") -> "浦发银行"
            full.contains("中信") -> "中信银行"
            full.contains("光大") -> "光大银行"
            full.contains("民生") -> "民生银行"
            full.contains("广发") -> "广发银行"
            full.contains("兴业") -> "兴业银行"
            full.contains("邮储") -> "邮储银行"
            smsPackages.any { pkgLower.contains(it) } -> "短信银行通知"
            else -> title.take(12).ifBlank { "全平台支付通知" }
        }
    }

    fun extractAmount(text: String): Double? {
        // 0. Strip card tail numbers (尾号1234), dates, times, and balance suffixes using precompiled regexes
        val sanitized = text
            .replace(CARD_TAIL_REGEX, " ")
            .replace(FULL_DATE_REGEX, " ")
            .replace(SHORT_DATE_REGEX, " ")
            .replace(CLOCK_TIME_REGEX, " ")
            .replace(BALANCE_PHRASE_REGEX, " ")

        // 1. Colloquial Chinese yuan/jiao/fen (e.g., "1块3毛5" -> 1.35, "两块五" -> 2.5)
        colloquialYuanJiaoFenRegex.find(sanitized)?.let { m ->
            val yuan = parseChineseOrArabicInt(m.groupValues[1]) ?: 0L
            val jiaoRaw = m.groupValues[2].ifBlank { m.groupValues[4] }
            val fenRaw = m.groupValues[3]
            val jiao = parseChineseOrArabicInt(jiaoRaw) ?: 0L
            val fen = parseChineseOrArabicInt(fenRaw) ?: 0L
            val total = yuan + jiao * 0.1 + fen * 0.01
            if (total > 0.0) return (total * 100.0).roundToLong() / 100.0
        }

        // 2. Explicit strong currency/verb-anchored numeric matches
        val strongMatches = strongAmountRegex.findAll(sanitized).mapNotNull { m ->
            val raw = m.groupValues[1].ifBlank { m.groupValues[2] }.replace(",", "")
            raw.toDoubleOrNull()
        }.toList()
        if (strongMatches.isNotEmpty()) return strongMatches.last()

        // 3. Pure Chinese yuan (e.g., "十块钱", "一百二十元")
        chineseSimpleYuanRegex.find(sanitized)?.let { m ->
            val v = parseChineseOrArabicInt(m.groupValues[1])
            if (v != null && v > 0L) return v.toDouble()
        }

        // 4. Colloquial jiao-only (e.g., "五毛", "八毛五")
        colloquialJiaoOnlyRegex.find(sanitized)?.let { m ->
            val jiao = parseChineseOrArabicInt(m.groupValues[1]) ?: 0L
            val fen = parseChineseOrArabicInt(m.groupValues[2]) ?: 0L
            val total = jiao * 0.1 + fen * 0.01
            if (total > 0.0) return (total * 100.0).roundToLong() / 100.0
        }

        // 5. Fallback numeric match
        val matches = amountRegex.findAll(sanitized).mapNotNull {
            it.groupValues[1].replace(",", "").toDoubleOrNull()
        }.toList()
        return matches.lastOrNull()
    }

    private fun parseChineseOrArabicInt(raw: String): Long? {
        if (raw.isBlank()) return null
        raw.toLongOrNull()?.let { return it }
        var total = 0L
        var section = 0L
        var number = 0L
        var hasAny = false
        for (ch in raw) {
            when (ch) {
                '零' -> { hasAny = true }
                '一' -> { number = 1; hasAny = true }
                '二', '两' -> { number = 2; hasAny = true }
                '三' -> { number = 3; hasAny = true }
                '四' -> { number = 4; hasAny = true }
                '五' -> { number = 5; hasAny = true }
                '六' -> { number = 6; hasAny = true }
                '七' -> { number = 7; hasAny = true }
                '八' -> { number = 8; hasAny = true }
                '九' -> { number = 9; hasAny = true }
                '十' -> {
                    section += (if (number == 0L) 1L else number) * 10L
                    number = 0L
                    hasAny = true
                }
                '百' -> {
                    section += (if (number == 0L) 1L else number) * 100L
                    number = 0L
                    hasAny = true
                }
                '千' -> {
                    section += (if (number == 0L) 1L else number) * 1000L
                    number = 0L
                    hasAny = true
                }
                '万' -> {
                    section += number
                    total += (if (section == 0L) 1L else section) * 10_000L
                    section = 0L
                    number = 0L
                    hasAny = true
                }
                in '0'..'9' -> {
                    number = number * 10 + (ch - '0')
                    hasAny = true
                }
            }
        }
        if (!hasAny) return null
        return total + section + number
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
        for (p in MERCHANT_PATTERNS) {
            val found = p.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    private fun buildCleanNote(clause: String, fallback: String): String {
        val cleaned = clause
            .replace(colloquialYuanJiaoFenRegex, "")
            .replace(chineseSimpleYuanRegex, "")
            .replace(colloquialJiaoOnlyRegex, "")
            .replace(NOTE_NUMERIC_STRIP_REGEX, "")
            .replace(NOTE_FILLER_STRIP_REGEX, "")
            .replace(EXTRA_SPACE_REGEX, " ")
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
    val rawText: String,
    val tags: List<String> = emptyList()
)
