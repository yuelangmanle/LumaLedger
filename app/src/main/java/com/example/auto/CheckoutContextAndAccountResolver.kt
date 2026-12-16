package com.example.auto

import com.example.data.AccountEntity
import com.example.data.FinanceCatalog
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import kotlin.math.abs

/**
 * Snapshot of an e-commerce checkout / order-confirmation screen captured passively right before
 * the user switches to WeChat Pay / Alipay / Bank checkout.
 */
data class CheckoutContextSnapshot(
    val packageName: String,
    val platformName: String,
    val productTitle: String,
    val shopName: String = "",
    val amount: Double? = null,
    val orderNo: String = "",
    val capturedAtMs: Long = System.currentTimeMillis()
)

/**
 * Pure-Kotlin 90-second TTL cross-app e-commerce checkout context memory.
 * Solves the classic "bought shoes/electronics on Pinduoduo/Taobao/JD/Douyin -> WeChat Pay only says
 * '拼多多平台商户 ¥199'" blind spot by seamlessly calibrating the note & category when payment lands.
 */
object CheckoutContextCache {

    const val TTL_MS = 90_000L
    const val ORIGIN_APP_TTL_MS = 180_000L

    data class RecentOriginApp(
        val packageName: String,
        val platformName: String,
        val defaultCategoryId: String,
        val lastSeenMs: Long
    )

    private val ECOMMERCE_PACKAGES: Map<String, String> = mapOf(
        "com.xunmeng.pinduoduo" to "拼多多",
        "com.taobao.taobao" to "淘宝",
        "com.tmall.wireless" to "天猫",
        "com.jingdong.app.mall" to "京东",
        "com.ss.android.ugc.aweme" to "抖音",
        "com.ss.android.ugc.aweme.lite" to "抖音",
        "com.sankuai.meituan" to "美团",
        "com.sankuai.meituan.takeoutnew" to "美团外卖",
        "me.ele" to "饿了么",
        "com.xingin.xhs" to "小红书",
        "com.shizhuang.duapp" to "得物",
        "com.taobao.idlefish" to "闲鱼",
        "com.achievo.vipshop" to "唯品会",
        "com.wudaokou.hippo" to "盒马",
        "com.yaya.zone" to "叮咚买菜",
        "com.pupumall.customer" to "朴朴超市",
        "cn.samsclub.app" to "山姆",
        "com.sdu.didi.psnger" to "滴滴",
        "com.autonavi.minimap" to "高德",
        "com.MobileTicket" to "12306",
        "ctrip.android.view" to "携程",
        "com.taobao.trip" to "飞猪",
        "com.Qunar" to "去哪儿"
    )

    private val ORIGIN_APP_DEFAULT_CATEGORY: Map<String, String> = mapOf(
        "拼多多" to "shopping",
        "淘宝" to "shopping",
        "天猫" to "shopping",
        "京东" to "shopping",
        "抖音" to "shopping",
        "小红书" to "shopping",
        "得物" to "clothes",
        "闲鱼" to "shopping",
        "唯品会" to "clothes",
        "美团" to "food",
        "美团外卖" to "food",
        "饿了么" to "food",
        "盒马" to "food",
        "叮咚买菜" to "food",
        "朴朴超市" to "food",
        "山姆" to "daily",
        "滴滴" to "transport",
        "高德" to "transport",
        "12306" to "travel",
        "携程" to "travel",
        "飞猪" to "travel",
        "去哪儿" to "travel"
    )

    private val PLATFORM_MERCHANT_ALIASES: Map<String, List<String>> = mapOf(
        "拼多多" to listOf("拼多多", "寻梦", "pinduoduo", "多多支付", "上海寻梦"),
        "淘宝" to listOf("淘宝", "天猫", "淘天", "taobao", "tmall", "支付宝商户"),
        "天猫" to listOf("天猫", "淘宝", "tmall"),
        "京东" to listOf("京东", "jd", "网银在线", "京东商城"),
        "抖音" to listOf("抖音", "字节", "合众易宝", "douyin", "抖音商城"),
        "美团" to listOf("美团", "三快", "meituan"),
        "美团外卖" to listOf("美团", "三快", "meituan"),
        "饿了么" to listOf("饿了么", "拉扎斯", "ele"),
        "小红书" to listOf("小红书", "行吟"),
        "得物" to listOf("得物", "识装"),
        "闲鱼" to listOf("闲鱼"),
        "唯品会" to listOf("唯品会"),
        "盒马" to listOf("盒马"),
        "叮咚买菜" to listOf("叮咚"),
        "朴朴超市" to listOf("朴朴"),
        "山姆" to listOf("山姆"),
        "滴滴" to listOf("滴滴"),
        "高德" to listOf("高德"),
        "12306" to listOf("12306", "中国铁路"),
        "携程" to listOf("携程"),
        "飞猪" to listOf("飞猪"),
        "去哪儿" to listOf("去哪儿")
    )

    private val CHECKOUT_ANCHORS = listOf(
        "确认订单", "提交订单", "立即支付", "去支付", "实付款", "实付", "应付金额",
        "合计", "免密支付", "微信支付", "支付宝支付", "多多支付", "确认付款", "待支付"
    )

    private val NOISE_LINES = setOf(
        "确认订单", "提交订单", "立即支付", "去支付", "实付款", "实付", "应付金额",
        "合计", "免密支付", "微信支付", "支付宝", "支付宝支付", "多多支付", "银行卡支付",
        "收货地址", "默认", "运费", "免运费", "包邮", "运费险", "极速退款", "退货包运费",
        "优惠券", "店铺优惠", "平台优惠", "发票", "备注", "数量", "共1件", "共2件",
        "确认付款", "待支付", "支付方式", "推荐", "更多支付方式", "花呗", "零钱", "先用后付"
    )

    private val AMOUNT_REGEX = Regex("""(?:实付(?:款|金额)?|合计|应付|¥|￥)\s*[：:]*\s*(?:¥|￥)?\s*(\d{1,5}(?:\.\d{1,2})?)""")
    private val ORDER_NO_REGEX = Regex("""(?:订单(?:编)?号|单号)\s*[：:]*\s*([A-Za-z0-9\-]{10,32})""")
    private val HAN_REGEX = Regex("""[\u4e00-\u9fa5]{2,}""")
    private val PHONE_OR_ADDR_REGEX = Regex("""^(?:1[3-9]\d{9}|.{0,8}(?:省|市|区|县|街道|路|号楼|单元|室).*)""")

    private val lock = Any()
    private val snapshots = ArrayDeque<CheckoutContextSnapshot>()
    @Volatile
    private var lastOriginApp: RecentOriginApp? = null

    fun isEcommercePackage(packageName: String): Boolean = packageName in ECOMMERCE_PACKAGES

    fun resolvePlatformName(packageName: String): String? = ECOMMERCE_PACKAGES[packageName]

    /**
     * Records the user's most recently active shopping/lifestyle origin app (e.g. Pinduoduo, Taobao,
     * Douyin, Meituan, Hema) even before any checkout dialog opens, so when WeChat Pay or Alipay
     * completes the payment seconds later, LumaLedger automatically attributes `#拼多多` / `#淘宝` / `#购物`
     * while keeping the payment account accurately set to `微信` / `支付宝`.
     */
    fun recordRecentOriginApp(packageName: String, nowMs: Long = System.currentTimeMillis()) {
        val platform = ECOMMERCE_PACKAGES[packageName] ?: return
        val defaultCat = ORIGIN_APP_DEFAULT_CATEGORY[platform] ?: "shopping"
        synchronized(lock) {
            lastOriginApp = RecentOriginApp(
                packageName = packageName,
                platformName = platform,
                defaultCategoryId = defaultCat,
                lastSeenMs = nowMs
            )
        }
    }

    fun peekRecentOriginApp(nowMs: Long = System.currentTimeMillis()): RecentOriginApp? {
        synchronized(lock) {
            val cur = lastOriginApp ?: return null
            if (nowMs - cur.lastSeenMs > ORIGIN_APP_TTL_MS) {
                lastOriginApp = null
                return null
            }
            return cur
        }
    }

    fun recordFromScreen(
        packageName: String,
        lines: List<String>,
        nowMs: Long = System.currentTimeMillis()
    ): CheckoutContextSnapshot? {
        val platform = ECOMMERCE_PACKAGES[packageName] ?: return null
        val cleaned = lines.map { it.trim() }.filter { it.isNotBlank() && it.length <= 72 }.distinct()
        if (cleaned.size < 2) return null
        val joined = cleaned.joinToString(" ")
        if (CHECKOUT_ANCHORS.none { joined.contains(it) }) return null

        var amount: Double? = null
        for (line in cleaned) {
            if (line.contains("优惠") || line.contains("满减") || line.contains("原价") || line.contains("立减")) continue
            val m = AMOUNT_REGEX.find(line)
            val v = m?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            if (v != null && v in 0.01..500_000.0) {
                amount = v
                if (line.contains("实付") || line.contains("合计") || line.contains("应付")) break
            }
        }

        val orderNo = ORDER_NO_REGEX.find(joined)?.groupValues?.getOrNull(1).orEmpty()

        // Extract shop name (optional) and best descriptive product title
        val shopName = cleaned.firstOrNull { line ->
            line.length in 3..22 &&
                (line.endsWith("店") || line.contains("旗舰店") || line.contains("专营店") || line.contains("超市")) &&
                line !in NOISE_LINES
        }.orEmpty()

        val productTitle = cleaned
            .filter { line ->
                line.length in 4..48 &&
                    line !in NOISE_LINES &&
                    line != shopName &&
                    HAN_REGEX.containsMatchIn(line) &&
                    !PHONE_OR_ADDR_REGEX.matches(line) &&
                    !line.startsWith("¥") && !line.startsWith("￥") &&
                    !line.startsWith("实付") && !line.startsWith("合计") &&
                    !line.startsWith("优惠") && !line.startsWith("立减") &&
                    !line.startsWith("快递") && !line.startsWith("运费") &&
                    !line.startsWith("订单号") && !line.startsWith("订单编号") &&
                    !line.contains("支付密码") && !line.contains("验证码")
            }
            .maxByOrNull { line ->
                var score = line.length.coerceAtMost(28)
                if (line.contains("旗舰店") || line.contains("专营店")) score -= 12
                if (line.contains("规格") || line.contains("颜色分类")) score -= 6
                if (line.contains("券") || line.contains("满")) score -= 10
                score
            }
            ?.take(28)
            .orEmpty()

        if (productTitle.isBlank()) return null

        val snap = CheckoutContextSnapshot(
            packageName = packageName,
            platformName = platform,
            productTitle = productTitle,
            shopName = shopName,
            amount = amount,
            orderNo = orderNo,
            capturedAtMs = nowMs
        )
        synchronized(lock) {
            pruneLocked(nowMs)
            snapshots.removeAll { it.packageName == packageName && it.productTitle == productTitle }
            snapshots.addLast(snap)
            while (snapshots.size > 12) snapshots.removeFirst()
        }
        return snap
    }

    fun findAndConsumeMatch(
        amount: Double,
        merchantHint: String,
        rawText: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): CheckoutContextSnapshot? {
        val combined = "$merchantHint $rawText".lowercase()
        synchronized(lock) {
            pruneLocked(nowMs)
            val match = snapshots.lastOrNull { snap ->
                val amountClose = snap.amount != null && abs(snap.amount - amount) <= 0.05
                val aliases = PLATFORM_MERCHANT_ALIASES[snap.platformName].orEmpty()
                val platformMentioned = aliases.any { combined.contains(it.lowercase()) }
                val shopMentioned = snap.shopName.isNotBlank() && combined.contains(snap.shopName.lowercase())
                amountClose || (platformMentioned && (snap.amount == null || abs(snap.amount - amount) <= 5.0)) || shopMentioned
            } ?: return null
            snapshots.remove(match)
            return match
        }
    }

    fun enrichMerchantAndCategory(
        baseMerchant: String,
        baseCategoryId: String,
        type: String,
        snapshot: CheckoutContextSnapshot
    ): Pair<String, String> {
        val cleanTitle = snapshot.productTitle.trim()
        val calibratedNote = if (cleanTitle.contains(snapshot.platformName)) {
            cleanTitle
        } else {
            "${snapshot.platformName} · $cleanTitle"
        }.take(36)

        val guessed = FinanceCatalog.guessCategory("$cleanTitle ${snapshot.shopName}", type)
        val calibratedCategory = if (guessed.id != "other_exp" && guessed.id != "other_inc") {
            guessed.id
        } else {
            baseCategoryId
        }
        return calibratedNote to calibratedCategory
    }

    private fun isGenericPaymentMerchant(merchant: String): Boolean {
        val clean = merchant.trim()
        if (clean.length <= 1) return true
        return clean in setOf(
            "微信支付", "微信支付消费", "微信消费", "支付宝", "支付宝消费", "云闪付", "云闪付消费",
            "数字人民币", "银行卡消费", "扫码付款", "二维码付款", "消费", "支出", "付款"
        )
    }

    /**
     * Unified post-capture calibration pipeline shared by:
     * 1. Active cross-app capture (Control Tree / Offline OCR / Cloud Vision / Island Rescan)
     * 2. Passive Accessibility screen capture
     * 3. NotificationListener capture (WeChat / Alipay / Bank / SMS)
     *
     * Guarantees:
     * - Payment account (`accountHint`) stays accurately bound to the payment wallet/bank card (`微信`/`支付宝`/card tail)
     * - Origin platform (`拼多多`/`淘宝`/`抖音`/`美团`/`饿了么`/`盒马`/`叮咚买菜`...) is attributed via 90s CheckoutContext or 180s RecentOriginApp
     * - Time-based meal tags (`早餐`/`午餐`/`晚餐`) and rich platform/item tags (`#拼多多 #网购 #购物 #服饰 #买菜`) are ALWAYS inferred.
     */
    fun calibrateCapturedRecord(
        parsed: com.example.ai.ParsedNotificationRecord,
        nowMs: Long = System.currentTimeMillis(),
        sourcePackage: String = "",
        knownUserTags: List<String> = emptyList()
    ): com.example.ai.ParsedNotificationRecord {
        var result = parsed
        val funding = FundingAccountResolver.extractFundingHint(parsed.rawText)
        if (!funding.isNullOrBlank()) {
            result = result.copy(accountHint = funding)
        }

        var originPlatform = resolvePlatformName(sourcePackage).orEmpty()

        if (result.type == "EXPENSE") {
            val ctx = findAndConsumeMatch(
                amount = result.amount,
                merchantHint = result.merchant,
                rawText = result.rawText,
                nowMs = nowMs
            )
            if (ctx != null) {
                originPlatform = ctx.platformName
                val (newNote, newCat) = enrichMerchantAndCategory(
                    baseMerchant = result.merchant,
                    baseCategoryId = result.categoryId,
                    type = result.type,
                    snapshot = ctx
                )
                result = result.copy(merchant = newNote, categoryId = newCat)
            } else if (originPlatform.isBlank()) {
                // User paid via WeChat / Alipay right after browsing Pinduoduo/Taobao/Douyin/Meituan/Hema/etc.
                val recentOrigin = peekRecentOriginApp(nowMs)
                if (recentOrigin != null) {
                    originPlatform = recentOrigin.platformName
                    val upgradedCat = if (result.categoryId == "other_exp") {
                        recentOrigin.defaultCategoryId
                    } else {
                        result.categoryId
                    }
                    val upgradedMerchant = if (isGenericPaymentMerchant(result.merchant)) {
                        "${recentOrigin.platformName}消费"
                    } else {
                        result.merchant
                    }
                    result = result.copy(
                        merchant = upgradedMerchant,
                        categoryId = upgradedCat
                    )
                }
            }
        }

        val enrichedTags = com.example.ai.SmartTaggingEngine.inferTags(
            rawText = "${result.merchant} ${result.sourceApp} ${result.rawText}",
            categoryId = result.categoryId,
            type = result.type,
            existingTags = result.tags,
            knownUserTags = knownUserTags,
            timestampMillis = nowMs,
            originPlatform = originPlatform
        )
        return result.copy(tags = enrichedTags)
    }

    private fun pruneLocked(nowMs: Long) {
        while (snapshots.isNotEmpty() && nowMs - snapshots.first().capturedAtMs > TTL_MS) {
            snapshots.removeFirst()
        }
    }

    fun clearForTest() {
        synchronized(lock) {
            snapshots.clear()
            lastOriginApp = null
        }
    }
}

/**
 * Pure-Kotlin payment funding-channel & bank-card attribution resolver.
 * Extracts real deduction cards (e.g., "招商银行储蓄卡(1234)", "建行信用卡(8821)", "花呗", "零钱通")
 * from WeChat/Alipay/Douyin/Meituan payment texts and resolves to the user's custom account via
 * bound `accountBankAliases` before falling back to account name / platform.
 */
object FundingAccountResolver {

    private val BANK_CARD_WITH_TAIL_REGEX = Regex(
        """([\u4e00-\u9fa5]{0,6}(?:银行|招行|工行|建行|农行|中行|交行|邮储|中信|广发|浦发|民生|兴业|光大|平安|华夏|储蓄卡|借记卡|信用卡|银行卡)[\u4e00-\u9fa5]{0,4})\s*[（(]?\s*(?:尾号)?\s*(\d{4})(?!\d)\s*[）)]?"""
    )
    private val MASKED_PHONE_REGEX = Regex("""(?<!\d)1[3-9]\d\*{3,4}\d{4}(?!\d)""")
    private val EXPLICIT_TAIL_REGEX = Regex("""(?:尾号|卡号)\s*[：:]*\s*(\d{4})(?!\d)""")
    private val MASKED_CARD_TAIL_REGEX = Regex("""(?:银行|卡|储蓄|信用|支付方式|付款方式).{0,10}(?:\*{2,4})\s*(\d{4})(?!\d)""")
    private val NAMED_CHANNELS = listOf(
        "花呗", "余额宝", "零钱通", "微信零钱", "零钱", "京东白条", "白条",
        "抖音月付", "美团月付", "先用后付", "云闪付", "信用卡", "储蓄卡"
    )

    private val BANK_SYNONYM_GROUPS: List<List<String>> = listOf(
        listOf("招商银行", "招行", "cmb"),
        listOf("工商银行", "工行", "icbc"),
        listOf("建设银行", "建行", "ccb"),
        listOf("农业银行", "农行", "abc"),
        listOf("中国银行", "中行", "boc"),
        listOf("交通银行", "交行", "comm"),
        listOf("邮政储蓄", "邮储", "psbc"),
        listOf("中信银行", "中信"),
        listOf("广发银行", "广发"),
        listOf("浦发银行", "浦发"),
        listOf("民生银行", "民生"),
        listOf("兴业银行", "兴业"),
        listOf("光大银行", "光大"),
        listOf("平安银行", "平安"),
        listOf("华夏银行", "华夏")
    )

    fun extractFundingHint(rawText: String): String? {
        if (rawText.isBlank()) return null
        // Remove masked Chinese mobile numbers (e.g. "199****1241") so they NEVER masquerade as card tail "尾号1241"!
        val sanitized = MASKED_PHONE_REGEX.replace(rawText, " ")
        for (m in BANK_CARD_WITH_TAIL_REGEX.findAll(sanitized)) {
            val label = m.groupValues[1].trim()
            val tail = m.groupValues[2].trim()
            if (label.isNotBlank() &&
                !label.contains("订单") && !label.contains("单号") && !label.contains("编号") && !label.contains("时间")
            ) {
                return "$label($tail)"
            }
        }
        EXPLICIT_TAIL_REGEX.find(sanitized)?.let { m ->
            val tail = m.groupValues[1]
            return "尾号$tail"
        }
        MASKED_CARD_TAIL_REGEX.find(sanitized)?.let { m ->
            val tail = m.groupValues[1]
            return "尾号$tail"
        }
        NAMED_CHANNELS.firstOrNull { sanitized.contains(it) }?.let { return it }
        for (group in BANK_SYNONYM_GROUPS) {
            val hit = group.firstOrNull { sanitized.contains(it, ignoreCase = true) }
            if (hit != null) return hit
        }
        return null
    }

    fun resolveAccount(
        fundingHint: String?,
        platformFallback: String,
        accounts: List<AccountEntity>,
        bankAliases: Map<Long, List<String>> = emptyMap()
    ): AccountEntity? {
        if (accounts.isEmpty()) return null
        val hint = fundingHint?.trim().orEmpty()
        val tail = Regex("""(\d{4})""").find(hint)?.groupValues?.getOrNull(1)

        // Priority 1: Exact 4-digit card tail match in user's bound accountBankAliases or account name
        if (tail != null) {
            accounts.firstOrNull { acc ->
                bankAliases[acc.id].orEmpty().any { it.contains(tail) } || acc.name.contains(tail)
            }?.let { return it }
        }

        // Priority 2: Direct or bank-synonym match against accountBankAliases
        if (hint.isNotBlank()) {
            val hintTokens = expandSynonyms(hint)
            accounts.firstOrNull { acc ->
                val aliases = bankAliases[acc.id].orEmpty()
                aliases.any { alias ->
                    hint.contains(alias, ignoreCase = true) ||
                        alias.contains(hint, ignoreCase = true) ||
                        hintTokens.any { tok -> alias.contains(tok, ignoreCase = true) }
                }
            }?.let { return it }

            // Priority 3: Match against account name directly or via bank synonyms
            accounts.firstOrNull { acc ->
                acc.name.contains(hint, ignoreCase = true) ||
                    hint.contains(acc.name, ignoreCase = true) ||
                    hintTokens.any { tok -> tok.length >= 2 && acc.name.contains(tok, ignoreCase = true) }
            }?.let { return it }
        }

        // Priority 4: Platform fallback ("微信" / "支付宝")
        val fallback = platformFallback.trim()
        if (fallback.isNotBlank()) {
            accounts.firstOrNull { acc ->
                acc.name.contains(fallback, ignoreCase = true) ||
                    bankAliases[acc.id].orEmpty().any { it.contains(fallback, ignoreCase = true) }
            }?.let { return it }
        }

        return null
    }

    private fun expandSynonyms(text: String): List<String> {
        val out = mutableListOf(text)
        BANK_SYNONYM_GROUPS.forEach { group ->
            if (group.any { text.contains(it, ignoreCase = true) }) {
                out.addAll(group)
            }
        }
        return out.distinct()
    }
}

/**
 * Candidate original expense matched for an incoming refund (auto-captured, OCR screenshot, or manual).
 */
data class RefundMatchCandidate(
    val expenseTx: TransactionEntity,
    val score: Int,
    val reason: String,
    val remainingRefundable: Double
)

/**
 * Pure-Kotlin smart refund-to-original-expense matcher.
 * Supports full refunds, partial refunds, and multi-account refunds while keeping net expense exact.
 */
object RefundAutoMatcher {

    private val CLEAN_PREFIXES = listOf(
        "退款冲抵", "退款成功", "退款中", "退款", "拼多多", "淘宝", "天猫", "京东", "抖音", "美团", "饿了么",
        "微信支付", "支付宝", "平台商户", "商户", "消费", "·", "-", "：", ":"
    )

    fun findCandidates(
        refundAmount: Double,
        merchantOrNote: String,
        orderNo: String = "",
        refundTimestampMs: Long = System.currentTimeMillis(),
        recentExpenses: List<TransactionEntity>,
        maxWindowDays: Int = 45
    ): List<RefundMatchCandidate> {
        if (refundAmount <= 0.0 || recentExpenses.isEmpty()) return emptyList()
        val windowMs = maxWindowDays.toLong() * 24L * 3600_000L
        val refundTokens = extractContentTokens(merchantOrNote)
        val cleanOrderNo = orderNo.trim()

        return recentExpenses
            .asSequence()
            .filter { it.type == "EXPENSE" }
            .filter { abs(refundTimestampMs - it.timestamp) <= windowMs }
            .mapNotNull { exp ->
                val remaining = MoneyMath.roundCents((exp.amountCny - exp.refundedAmountCny).coerceAtLeast(0.0))
                if (remaining <= 0.005) return@mapNotNull null
                if (refundAmount > remaining + 0.01) return@mapNotNull null

                val exactRemaining = abs(refundAmount - remaining) <= 0.01
                val exactOriginal = abs(refundAmount - exp.amountCny) <= 0.01
                val orderNoHit = cleanOrderNo.length >= 8 && exp.note.contains(cleanOrderNo, ignoreCase = true)

                val expTokens = extractContentTokens(exp.note)
                val sharedTokens = refundTokens.intersect(expTokens)
                val substringOverlap = refundTokens.any { rt ->
                    rt.length >= 2 && exp.note.contains(rt, ignoreCase = true)
                } || expTokens.any { et ->
                    et.length >= 2 && merchantOrNote.contains(et, ignoreCase = true)
                }
                val hasNameMatch = sharedTokens.isNotEmpty() || substringOverlap

                var score = 0
                val reasons = mutableListOf<String>()

                if (orderNoHit) {
                    score += 120
                    reasons.add("订单号精确匹配")
                }
                if (exactRemaining || exactOriginal) {
                    score += if (hasNameMatch) 95 else 65
                    reasons.add(if (hasNameMatch) "金额与商品/商户一致" else "金额完全一致")
                } else if (hasNameMatch) {
                    score += 60
                    reasons.add("部分退款 · 商品/商户匹配")
                } else {
                    return@mapNotNull null
                }

                // Recency bonus: closer in time ranks higher
                val daysApart = (abs(refundTimestampMs - exp.timestamp) / (24L * 3600_000L)).toInt()
                score += (18 - daysApart).coerceIn(0, 18)

                RefundMatchCandidate(
                    expenseTx = exp,
                    score = score,
                    reason = reasons.joinToString(" · "),
                    remainingRefundable = remaining
                )
            }
            .sortedWith(compareByDescending<RefundMatchCandidate> { it.score }.thenByDescending { it.expenseTx.timestamp })
            .take(5)
            .toList()
    }

    private fun extractContentTokens(raw: String): Set<String> {
        var cleaned = raw
        CLEAN_PREFIXES.forEach { p -> cleaned = cleaned.replace(p, " ") }
        val result = mutableSetOf<String>()
        Regex("""[\u4e00-\u9fa5]{2,}|[A-Za-z0-9]{3,}""").findAll(cleaned).forEach { m ->
            val tok = m.value.trim().lowercase()
            if (tok.length >= 2) {
                result.add(tok)
                // Also emit 2-char bigrams for long Chinese product titles so "安井包心鱼卷250g" matches "包心鱼卷"
                if (tok.length in 4..16 && tok.all { it in '\u4e00'..'\u9fa5' }) {
                    for (i in 0..tok.length - 2) {
                        result.add(tok.substring(i, i + 2))
                    }
                }
            }
        }
        return result
    }
}
