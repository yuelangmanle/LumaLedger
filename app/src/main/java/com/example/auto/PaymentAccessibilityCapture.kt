package com.example.auto

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.ai.CloudReceiptEnhancer
import com.example.ai.CustomLocalRule
import com.example.ai.DraftMatchOrigin
import com.example.ai.LearnedCorrectionRule
import com.example.ai.LocalRuleEngine
import com.example.ai.ParsedNotificationRecord
import com.example.ai.ParsedTransactionDraft
import com.example.ai.ReceiptOcrTextParser
import com.example.ai.SmartTaggingEngine
import com.example.ai.UserLearningEngine
import com.example.data.AppDatabase
import com.example.data.FinanceCatalog
import com.example.data.FinanceRepository
import com.example.data.LocalSecureStore
import com.example.data.PendingAutoRecordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Process-wide 20-second sliding-window deduplicator shared across BOTH
 * PaymentNotificationListenerService and PaymentAccessibilityService.
 *
 * v4.0 Merchant-Aware & Channel-Aware Deduplication:
 * - Cross-channel (e.g., Notification + Accessibility screen capture for the exact same bill) ALWAYS
 *   deduplicates on `(type, cents)` within the sliding window, even if one channel saw a generic title.
 * - Same-channel captures with TWO clearly distinct specific merchants (e.g., two ¥15.00 purchases at
 *   "蜜雪冰城" and "7-Eleven" 12 seconds apart) are preserved instead of falsely dropped!
 */
object AutoCaptureDeduplicator {

    const val DEFAULT_WINDOW_MS = 20_000L

    private data class CaptureEntry(
        val typeCentsKey: String,
        val normalizedMerchant: String,
        val channel: String,
        val timestamp: Long
    )

    private val GENERIC_MERCHANTS = setOf(
        "", "消费", "微信支付", "微信", "支付宝", "云闪付", "银行", "银行卡", "储蓄卡",
        "信用卡", "美团", "拼多多", "淘宝", "京东", "抖音", "全平台支付通知", "短信银行通知",
        "当前页面消费", "当前应用消费", "日常消费"
    )

    private val lock = Any()
    private val recentEntries = ArrayList<CaptureEntry>()

    private fun normalizeMerchant(raw: String): String =
        raw.trim().lowercase(Locale.US).replace(" ", "")

    private fun isSpecificMerchant(norm: String): Boolean {
        if (norm.length < 2) return false
        if (norm in GENERIC_MERCHANTS) return false
        if (norm.endsWith("消费") && norm.length <= 5) return false
        return true
    }

    fun tryAccept(
        type: String,
        amount: Double,
        nowMillis: Long = System.currentTimeMillis(),
        windowMs: Long = DEFAULT_WINDOW_MS,
        merchant: String = "",
        channel: String = "DEFAULT"
    ): Boolean {
        val cents = (amount * 100.0).roundToLong()
        if (cents <= 0L) return false
        val key = "${type.uppercase(Locale.US)}|$cents"
        val normMerchant = normalizeMerchant(merchant)
        val normChannel = channel.uppercase(Locale.US)

        synchronized(lock) {
            recentEntries.removeAll { nowMillis - it.timestamp > windowMs }
            val duplicate = recentEntries.any { existing ->
                if (existing.typeCentsKey != key || nowMillis - existing.timestamp >= windowMs) {
                    return@any false
                }
                // Cross-channel (e.g. Notification + Accessibility) always deduplicates the same amount/type
                if (existing.channel != normChannel || normChannel == "DEFAULT") {
                    return@any true
                }
                // Same channel: allow distinct specific merchants (e.g. "蜜雪冰城" vs "7-Eleven" both ¥15.00)
                if (isSpecificMerchant(existing.normalizedMerchant) && isSpecificMerchant(normMerchant)) {
                    val similar = existing.normalizedMerchant == normMerchant ||
                        existing.normalizedMerchant.contains(normMerchant) ||
                        normMerchant.contains(existing.normalizedMerchant)
                    similar
                } else {
                    true
                }
            }
            if (duplicate) return false
            recentEntries.add(CaptureEntry(key, normMerchant, normChannel, nowMillis))
            return true
        }
    }

    fun clearForTest() {
        synchronized(lock) {
            recentEntries.clear()
        }
    }
}

/**
 * Shared monthly budget alert calculator for BOTH Notification Listener and Accessibility Service
 * so auto-booked HyperOS Super Island cards always display real-time monthly budget progress.
 */
object AutoCaptureBudgetHelper {
    suspend fun computeMonthlyBudgetAlert(
        db: AppDatabase,
        recordType: String
    ): Pair<String, Float> {
        if (recordType != "EXPENSE") return "" to 0f
        return runCatching {
            val ledger = db.financeDao().getLedgersOnce().firstOrNull() ?: return "" to 0f
            val cal = java.util.Calendar.getInstance()
            val monthKey = String.format(
                Locale.US,
                "%04d-%02d",
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1
            )
            val budget = db.financeDao().findBudget(ledger.id, monthKey, "ALL")?.limitAmount
                ?: db.financeDao().getBudgetsOnce()
                    .firstOrNull { it.ledgerId == ledger.id && it.categoryId == "ALL" }
                    ?.limitAmount
                ?: 0.0
            if (budget <= 0.0) return "" to 0f
            cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            val monthStart = cal.timeInMillis
            val monthSpent = db.financeDao().getAllTransactionsOnce()
                .filter { it.ledgerId == ledger.id && it.type == "EXPENSE" && it.timestamp >= monthStart }
                .sumOf { (it.amountCny - it.refundedAmountCny).coerceAtLeast(0.0) }
            val ratio = (monthSpent / budget).toFloat()
            when {
                ratio >= 1.0f -> {
                    val over = monthSpent - budget
                    "本月预算已超支 ¥${String.format(Locale.US, "%.0f", over)}（${(ratio * 100).toInt()}%）" to ratio
                }
                ratio >= 0.80f -> {
                    val remain = (budget - monthSpent).coerceAtLeast(0.0)
                    "本月预算已用 ${(ratio * 100).toInt()}% · 剩余 ¥${String.format(Locale.US, "%.0f", remain)}" to ratio
                }
                else -> "" to ratio
            }
        }.getOrDefault("" to 0f)
    }
}

/**
 * Pure-Kotlin deterministic parser for Android Accessibility node text snapshots
 * captured from allowlisted payment completion & bill detail screens.
 *
 * Strictly ignores chat screens, password dialogs, OTP screens, and non-payment pages.
 */
object PaymentScreenNodeParser {

    val ALLOWED_PACKAGES: Set<String> = setOf(
        "com.tencent.mm",
        "com.eg.android.AlipayGphone",
        "com.unionpay",
        "com.sankuai.meituan",
        "com.sankuai.meituan.takeoutnew",
        "me.ele",
        "com.taobao.taobao",
        "com.xunmeng.pinduoduo",
        "com.jingdong.app.mall",
        "com.ss.android.ugc.aweme",
        "com.sdu.didi.psnger"
    )

    private val PAYMENT_PAGE_ANCHORS = listOf(
        "支付成功", "付款成功", "收款成功", "已收款", "转账成功",
        "账单详情", "实付金额", "实付款", "本次支付", "已支付",
        "退款成功", "退款详情", "退款中"
    )

    private val NON_PAYMENT_GUARD_WORDS = listOf(
        "按住说话", "发送消息", "输入支付密码", "请输入支付密码",
        "验证指纹", "验证码", "动态口令", "短信校验码", "立即支付", "确认付款"
    )

    private val CURRENCY_OR_SIGNED_AMOUNT_REGEX = Regex(
        """^\s*([+-])?\s*(?:¥|￥|RMB|CNY)\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:元)?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val SIGNED_DECIMAL_REGEX = Regex(
        """^\s*([+-])\s*(\d{1,3}(?:,\d{3})+\.\d{1,2}|\d+\.\d{1,2})\s*$"""
    )
    private val ACTUAL_ANCHOR_INLINE_REGEX = Regex(
        """(?:实付(?:款|金额)?|实际支付|支付金额|付款金额|合计|总计|已支付|收款金额)\s*[：:]*\s*(?:¥|￥|RMB|CNY)?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:元)?""",
        RegexOption.IGNORE_CASE
    )
    private val BARE_DECIMAL_REGEX = Regex("""^\s*(\d{1,3}(?:,\d{3})+\.\d{2}|\d+\.\d{2})\s*$""")
    private val DISCOUNT_NODE_REGEX = Regex("""(?:优惠|立减|满减|抵扣|原价|红包|省|积分|零钱余额|可用余额|账户余额)""")
    private val PURE_DIGITS_OR_TIME_REGEX = Regex("""^[\d:：/\-\s¥￥+.,%元]+$""")
    private val HAN_2PLUS_REGEX = Regex("""[\u4e00-\u9fa5]{2,}""")

    private val SCREEN_NOISE_NODES = setOf(
        "完成", "返回", "关闭", "支付成功", "付款成功", "收款成功", "转账成功", "账单详情",
        "微信支付", "支付宝", "云闪付", "返回商家", "查看账单", "查看订单", "订单详情",
        "当前状态", "支付时间", "付款时间", "交易时间", "支付方式", "付款方式", "商品",
        "商品说明", "商户全称", "收款方", "交易单号", "商户单号", "账单分类", "标签和备注",
        "对此订单有疑惑", "常见问题", "联系客服", "再来一单", "评价", "去评价", "记一笔",
        "立即评价", "删除订单", "查看物流", "确认收货", "申请售后", "退款/售后", "退换/售后",
        "已签收", "待收货", "待发货", "待评价", "已发货", "全部订单", "更多", "分享", "客服",
        "官方客服", "加入购物车", "再次购买", "去使用", "去逛逛", "我的订单", "账单", "明细",
        "实付款", "实付金额", "总价", "合计", "支付金额", "交易成功", "交易关闭", "买家已付款",
        "我要催单", "延长收货", "修改地址", "申请开票", "发票服务", "运费险", "极速退款",
        "确认", "取消", "确定", "知道了", "立即支付", "去支付", "复制", "复制单号",
        "分享商品", "联系商家", "申请退款", "再次拼单", "商品快照", "品牌认证", "旗舰店",
        "7天价保", "7天无理由退货", "退货包运费保障中", "展开", "收起", "百亿补贴", "免运费",
        "物流轨迹", "物流信息", "收藏的商品", "已包邮", "先用后付", "保税仓发货"
    )

    private val UI_NOISE_PREFIXES = listOf(
        "已签收", "运输中", "派送中", "快件已", "您的快件", "快递", "物流轨迹", "物流信息",
        "订单号", "订单编号", "交易单号", "商户单号", "下单时间", "付款时间", "成交时间",
        "满", "共", "件商品", "含运费", "立减", "优惠", "补贴后", "红包", "券后", "预估",
        "预计", "商品快照", "发生交易争议", "退货包运费", "7天", "最后", "本店已拼", "已抢", "限购"
    )

    private val LOGISTICS_OR_ADDR_NOISE_REGEX = Regex(
        """(?:物流轨迹|您的快件|快件已|转运中心|已发往|派送中|运输中|预计.{0,4}送达|正在派送|签收人|收货人|快递员|菜鸟驿站|丰巢|商品快照|交易争议|退货包运费|7天价保|无理由退货|补贴后共优惠|分享商品|联系商家|申请退款|再次拼单|查看物流|确认收货|^(?:今天|昨天|前天|刚刚)\s*\d{1,2}:\d{2}|(?:省|市|区|县|镇|乡|街道|幼儿园|小学|中学|大学|小区|号楼|单元))"""
    )
    private val MASKED_PHONE_REGEX = Regex("""1[3-9]\d\*{3,4}\d{4}""")

    fun isAllowlistedPackage(packageName: String): Boolean = packageName in ALLOWED_PACKAGES

    fun sanitizeMerchantName(raw: String): String {
        if (LOGISTICS_OR_ADDR_NOISE_REGEX.containsMatchIn(raw) || MASKED_PHONE_REGEX.containsMatchIn(raw)) {
            return ""
        }
        val cleaned = raw
            .replace(Regex("[【\\[]?(?:官方旗舰店|旗舰店|专营店|自营店|百亿补贴|官方补贴|拼单成功|极速发货|退货包运费|品牌认证|品牌)[】\\]]?"), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('-', '·', '|', ':', '：', '>', '<')
        if (cleaned.length < 2) return ""
        if (cleaned in SCREEN_NOISE_NODES) return ""
        if (PURE_DIGITS_OR_TIME_REGEX.matches(cleaned)) return ""
        if (UI_NOISE_PREFIXES.any { cleaned.startsWith(it) && cleaned.length <= 24 }) return ""
        return cleaned.take(24)
    }

    fun isGenericOrNoisyMerchant(merchant: String, sourceLabel: String): Boolean {
        val m = merchant.trim()
        if (m.length < 2) return true
        if (m in SCREEN_NOISE_NODES) return true
        if (LOGISTICS_OR_ADDR_NOISE_REGEX.containsMatchIn(m) || MASKED_PHONE_REGEX.containsMatchIn(m)) return true
        val genericSuffixes = listOf("消费", "购物", "退款", "订单", "支出", "付款", "账单")
        if (sourceLabel.isNotBlank() && genericSuffixes.any { m == "$sourceLabel$it" }) {
            return true
        }
        if (m in setOf("当前应用消费", "当前页面消费", "账单消费", "识别账单", "小票消费", "截图消费", "电商购物", "网络购物")) {
            return true
        }
        if (PURE_DIGITS_OR_TIME_REGEX.matches(m)) return true
        return UI_NOISE_PREFIXES.any { m.startsWith(it) && m.length <= 24 }
    }

    /**
     * Pure-Kotlin user-triggered fallback screen parser (used when auto-accounting missed a payment
     * and the user explicitly summons the capture gesture in ANY foreground app).
     *
     * Still strictly rejects password & OTP entry screens, then leverages the upgraded 2D Spatial Layout
     * OCR parser (`ReceiptOcrTextParser`) on exact screen bounding boxes of accessibility nodes.
     */
    fun parseUserTriggeredScreen(
        packageName: String,
        spatialLines: List<com.example.ai.OcrSpatialLine>,
        customRules: List<CustomLocalRule> = emptyList(),
        learnedRules: List<LearnedCorrectionRule> = emptyList()
    ): Pair<ParsedNotificationRecord, Float>? {
        if (spatialLines.isEmpty()) return null
        val joined = spatialLines.joinToString(" ") { it.text.trim() }
        // Hard privacy guard even on manual trigger: never capture password/OTP input sheets
        val strictPrivacyWords = listOf("输入支付密码", "请输入支付密码", "验证码", "动态口令", "短信校验码")
        if (strictPrivacyWords.any { joined.contains(it) }) return null

        val spatialResult = ReceiptOcrTextParser.extractFromSpatialLines(
            spatialLines = spatialLines,
            captionHint = sourceAppLabel(packageName),
            customRules = customRules,
            learnedRules = learnedRules
        )
        val topDraft = spatialResult.drafts.firstOrNull { !it.isRefundedOrder }
            ?: spatialResult.drafts.firstOrNull()
            ?: return null
        if (topDraft.amount <= 0.0 || topDraft.amount > 500_000.0) return null

        val sourceLabel = sourceAppLabel(packageName).ifBlank { "当前页面" }
        val sanitizedNote = sanitizeMerchantName(topDraft.note)
        val fallbackMerchant = if (sanitizedNote.isNotBlank() && !isGenericOrNoisyMerchant(sanitizedNote, sourceLabel)) {
            sanitizedNote
        } else {
            // Try finding a clean prominent product/store text node near top-middle of screen
            spatialLines
                .filter { line ->
                    val yRatio = line.top / line.pageHeight.coerceAtLeast(1f)
                    yRatio in 0.10f..0.72f
                }
                .map { sanitizeMerchantName(it.text) }
                .firstOrNull {
                    it.length in 3..24 &&
                        HAN_2PLUS_REGEX.containsMatchIn(it) &&
                        !isGenericOrNoisyMerchant(it, sourceLabel)
                }
                .orEmpty()
        }
        val finalMerchant = fallbackMerchant.ifBlank { "${sourceLabel}消费" }
        val calibratedConfidence = if (isGenericOrNoisyMerchant(finalMerchant, sourceLabel)) {
            minOf(spatialResult.confidence, 0.62f)
        } else {
            spatialResult.confidence
        }

        val account = topDraft.accountHint.ifBlank { defaultAccountForPackage(packageName) }
        val record = ParsedNotificationRecord(
            sourceApp = "$sourceLabel·手势补记",
            accountHint = account,
            merchant = finalMerchant,
            amount = topDraft.amount,
            type = topDraft.type,
            categoryId = topDraft.categoryId,
            rawText = joined.take(260),
            tags = topDraft.tags
        )
        return record to calibratedConfidence
    }

    fun parsePaymentScreen(
        packageName: String,
        nodeTexts: List<String>,
        customRules: List<CustomLocalRule> = emptyList(),
        learnedRules: List<LearnedCorrectionRule> = emptyList()
    ): ParsedNotificationRecord? {
        if (!isAllowlistedPackage(packageName)) return null
        val cleanedNodes = nodeTexts
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length <= 64 }
            .distinct()
        if (cleanedNodes.size < 2) return null

        val joined = cleanedNodes.joinToString(" ")

        // 1. Strict guard: reject chat windows, password prompts, OTP screens, or pre-payment confirmation sheets
        if (NON_PAYMENT_GUARD_WORDS.any { joined.contains(it) }) return null
        if (PAYMENT_PAGE_ANCHORS.none { joined.contains(it) }) return null

        // 2. Extract amount (prioritize explicit actual-paid, then currency/signed nodes, then standalone 2-decimal node)
        var sign = ""
        var amount: Double? = null

        for (node in cleanedNodes) {
            if (DISCOUNT_NODE_REGEX.containsMatchIn(node)) continue
            ACTUAL_ANCHOR_INLINE_REGEX.find(node)?.let { m ->
                val v = m.groupValues[1].replace(",", "").toDoubleOrNull()
                if (v != null && v > 0.0 && v <= 500_000.0) {
                    amount = v
                }
            }
            if (amount != null) break
        }

        if (amount == null) {
            for (node in cleanedNodes) {
                if (DISCOUNT_NODE_REGEX.containsMatchIn(node)) continue
                val m = CURRENCY_OR_SIGNED_AMOUNT_REGEX.matchEntire(node)
                    ?: SIGNED_DECIMAL_REGEX.matchEntire(node)
                    ?: continue
                val v = m.groupValues[2].replace(",", "").toDoubleOrNull()
                if (v != null && v > 0.0 && v <= 500_000.0) {
                    sign = m.groupValues[1]
                    amount = v
                    break
                }
            }
        }

        if (amount == null) {
            // Handle split node pairs: ["¥", "38.50"] or ["实付款", "28.60"]
            for (i in 0 until cleanedNodes.lastIndex) {
                val cur = cleanedNodes[i]
                val next = cleanedNodes[i + 1]
                if (DISCOUNT_NODE_REGEX.containsMatchIn(cur) || DISCOUNT_NODE_REGEX.containsMatchIn(next)) continue
                if (cur in setOf("¥", "￥", "实付", "实付款", "实付金额", "付款金额", "支付金额", "收款金额")) {
                    val v = next.removePrefix("¥").removePrefix("￥").removeSuffix("元").replace(",", "").trim().toDoubleOrNull()
                    if (v != null && v > 0.0 && v <= 500_000.0) {
                        amount = v
                        break
                    }
                }
            }
        }

        if (amount == null) {
            val bareCandidates = cleanedNodes.mapNotNull { n ->
                if (DISCOUNT_NODE_REGEX.containsMatchIn(n)) null
                else BARE_DECIMAL_REGEX.matchEntire(n)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()
            }.filter { it > 0.0 && it <= 500_000.0 }
            amount = bareCandidates.firstOrNull()
        }

        val finalAmount = amount ?: return null

        // 3. Determine direction (INCOME / EXPENSE / TRANSFER / REFUND)
        val internalTransfer = LocalRuleEngine.detectInternalTransfer(joined)
        val isRefundScreen = listOf("退款成功", "退款详情", "退款中", "已退款", "退款金额", "退回账户").any { joined.contains(it) } &&
            !listOf("支付成功", "付款成功").any { joined.contains(it) }
        val type = when {
            internalTransfer != null -> "TRANSFER"
            isRefundScreen -> "REFUND"
            sign == "+" -> "INCOME"
            sign == "-" -> "EXPENSE"
            listOf("收款成功", "已收款", "到账", "转入").any { joined.contains(it) } &&
                !listOf("支付成功", "付款成功", "实付", "已支付").any { joined.contains(it) } -> "INCOME"
            else -> "EXPENSE"
        }

        // 4. Extract merchant & payment channel from key-value adjacent nodes or prominent text
        val kvMerchant = findAdjacentValue(cleanedNodes, listOf("商户全称", "收款方", "商品说明", "商品", "收款商户"))
        val kvAccount = findAdjacentValue(cleanedNodes, listOf("支付方式", "付款方式", "扣款方式", "退款去向", "退回方式"))

        val merchant = kvMerchant.ifBlank {
            cleanedNodes.firstOrNull { node ->
                node.length in 2..24 &&
                    node !in SCREEN_NOISE_NODES &&
                    !PURE_DIGITS_OR_TIME_REGEX.matches(node) &&
                    !DISCOUNT_NODE_REGEX.containsMatchIn(node) &&
                    HAN_2PLUS_REGEX.containsMatchIn(node) &&
                    !node.startsWith("订单") && !node.startsWith("交易") && !node.startsWith("商户单号")
            }.orEmpty()
        }.ifBlank { sourceAppLabel(packageName) + if (type == "REFUND") "退款" else "消费" }

        val sourceApp = sourceAppLabel(packageName)
        val extractedFunding = FundingAccountResolver.extractFundingHint(kvAccount.ifBlank { joined })
        val isSpecificCardFunding = !extractedFunding.isNullOrBlank() && (
            extractedFunding.any { it.isDigit() } ||
                extractedFunding.contains("银行") ||
                extractedFunding.contains("卡") ||
                extractedFunding.contains("白条") ||
                extractedFunding.contains("月付") ||
                extractedFunding.contains("云闪付")
            )
        val defaultAccountHint = internalTransfer?.fromAccountHint?.ifBlank { null }
            ?: extractedFunding?.takeIf { isSpecificCardFunding }
            ?: ReceiptOcrTextParser.detectPaymentChannel(kvAccount.ifBlank { joined })
                .ifBlank { defaultAccountForPackage(packageName) }

        val baseCatId = when (type) {
            "TRANSFER" -> "transfer"
            "REFUND" -> "reimburse_in"
            else -> FinanceCatalog.guessCategory("$merchant $joined", type).id
        }

        // 5. Enrich with custom rules, self-learning memory, and smart tags
        val rawDraft = ParsedTransactionDraft(
            id = "a11y",
            type = type,
            amount = finalAmount,
            currencyCode = "CNY",
            categoryId = baseCatId,
            accountHint = defaultAccountHint,
            toAccountHint = internalTransfer?.toAccountHint.orEmpty(),
            note = merchant,
            matchOrigin = DraftMatchOrigin.BUILTIN_RULE,
            matchedRuleName = "支付页无障碍直读"
        )
        val inferredTags = SmartTaggingEngine.inferTags(
            rawText = "$merchant $joined",
            categoryId = rawDraft.categoryId,
            type = rawDraft.type,
            timestampMillis = System.currentTimeMillis()
        )
        val tagged = rawDraft.copy(tags = inferredTags)
        val refined = UserLearningEngine.applyGuardAndPersonalMemory(
            draft = tagged,
            rawClause = "$merchant $joined",
            learnedRules = learnedRules,
            customRules = customRules
        )

        return ParsedNotificationRecord(
            sourceApp = "$sourceApp·支付页",
            accountHint = refined.accountHint.ifBlank { defaultAccountHint },
            merchant = refined.note.ifBlank { merchant },
            amount = refined.amount,
            type = refined.type,
            categoryId = refined.categoryId,
            rawText = joined.take(180),
            tags = refined.tags
        )
    }

    private fun findAdjacentValue(nodes: List<String>, keys: List<String>): String {
        for (i in nodes.indices) {
            val cur = nodes[i]
            // Inline "key: value"
            val colon = cur.indexOfFirst { it == ':' || it == '：' }
            if (colon in 2..8 && colon < cur.length - 1) {
                val k = cur.substring(0, colon).trim()
                val v = cur.substring(colon + 1).trim()
                if (keys.any { k.contains(it) } && v.length in 2..28 && v !in SCREEN_NOISE_NODES) {
                    return v.take(22)
                }
            }
            // Adjacent node pair ["支付方式", "招商银行储蓄卡"]
            if (i < nodes.lastIndex && keys.any { cur == it || cur.removeSuffix(":").removeSuffix("：") == it }) {
                val next = nodes[i + 1].trim()
                if (next.length in 2..28 && next !in SCREEN_NOISE_NODES && !PURE_DIGITS_OR_TIME_REGEX.matches(next)) {
                    return next.take(22)
                }
            }
        }
        return ""
    }

    internal fun sourceAppLabel(pkg: String): String = when (pkg) {
        "com.tencent.mm" -> "微信"
        "com.eg.android.AlipayGphone" -> "支付宝"
        "com.unionpay" -> "云闪付"
        "com.sankuai.meituan", "com.sankuai.meituan.takeoutnew" -> "美团"
        "me.ele" -> "饿了么"
        "com.taobao.taobao" -> "淘宝"
        "com.xunmeng.pinduoduo" -> "拼多多"
        "com.jingdong.app.mall" -> "京东"
        "com.sdu.didi.psnger" -> "滴滴"
        else -> "当前应用"
    }

    internal fun defaultAccountForPackage(pkg: String): String = when (pkg) {
        "com.tencent.mm" -> "微信"
        "com.eg.android.AlipayGphone" -> "支付宝"
        "com.unionpay" -> "储蓄卡"
        else -> ""
    }
}

/**
 * Optional, opt-in lightweight Android Accessibility Service providing:
 * 1. Passive payment-completion page capture (strictly allowlisted to 10 payment/commerce apps).
 * 2. Cross-app ball-free Invisible Edge Gesture Strip (auto-hidden in games/videos & LumaLedger).
 * 3. User-triggered 2-stage fallback capture (5ms spatial accessibility tree -> Android 11+ in-memory
 *    silent screenshot OCR) with selectable floating quick-confirm card or silent booking with Undo.
 */
class PaymentAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingCaptureJob: Job? = null
    private var prefsObserverJob: Job? = null
    private var edgeOverlayManager: CrossAppEdgeOverlayManager? = null

    @Volatile
    private var latestForegroundPackage: String = ""

    @Volatile
    private var latestGestureConfig: CustomGestureConfig = CustomGestureConfig()

    @Volatile
    private var cachedPrefs: com.example.data.UserPreferencesState = com.example.data.UserPreferencesState()

    @Volatile
    private var isScreenInteractive: Boolean = true

    private var cachedPowerManager: android.os.PowerManager? = null
    private var screenStateReceiver: android.content.BroadcastReceiver? = null
    private var lastAppliedEventTypes: Int = -1
    private var lastAppliedFlags: Int = -1

    // Mode 2: Zero-volume-drift hardware volume key interception state (with full long-press volume ramping!)
    private var lastVolTriggerFiredMs: Long = 0L
    private var volDownPendingReplay: Runnable? = null
    private var volUpPendingReplay: Runnable? = null
    private var volLongPressRunnable: Runnable? = null
    private var volContinuousRepeatRunnable: Runnable? = null
    private var volRepeatDirection: Int = 0
    private var volDownPressed: Boolean = false
    private var volUpPressed: Boolean = false
    private var volDownConsumed: Boolean = false
    private var volUpConsumed: Boolean = false
    private data class CachedCaptureSession(
        val packageName: String,
        val sourceAppLabel: String,
        val spatialNodes: List<com.example.ai.OcrSpatialLine>,
        var bitmap: android.graphics.Bitmap?,
        var ocrRawText: String,
        var cloudModelOffset: Int = 0
    )

    @Volatile
    private var activeCaptureSession: CachedCaptureSession? = null

    private fun clearActiveCaptureSession() {
        val prev = activeCaptureSession
        activeCaptureSession = null
        prev?.bitmap?.let { bmp ->
            runCatching { if (!bmp.isRecycled) bmp.recycle() }
        }
    }

    private var volDownFirstTapMs: Long = 0L
    private var volUpFirstTapMs: Long = 0L
    private var lastPassiveContentScanMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstanceRef = java.lang.ref.WeakReference(this)
        NotificationCaptureDiagnostics.setAccessibilityBound(true)
        cachedPowerManager = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        isScreenInteractive = cachedPowerManager?.isInteractive ?: true
        applyDynamicAccessibilityScope(inPaymentApp = false)
        registerScreenStateReceiver()
        Log.i(TAG, "PaymentAccessibilityService connected (dynamic low-power scoping enabled)")

        val overlay = CrossAppEdgeOverlayManager(
            context = this,
            onSwipeOpenPad = { triggerManualFallbackCapture() },
            onDirectCapture = { triggerManualFallbackCapture() }
        )
        edgeOverlayManager = overlay

        // Live-observe user preferences so side edge strip & shield changes apply immediately
        val store = LocalSecureStore(applicationContext)
        prefsObserverJob?.cancel()
        prefsObserverJob = serviceScope.launch {
            var isFirst = true
            store.preferencesFlow.collect { prefs ->
                cachedPrefs = prefs
                if (isFirst) {
                    // Lazy init only: never warm up native ONNX sessions while idling in background!
                    com.example.ai.PpOcrOnnxEngine.initialize(
                        context = applicationContext,
                        config = prefs.localOcrTuning,
                        eagerWarmup = false
                    )
                } else {
                    com.example.ai.PpOcrOnnxEngine.updateConfig(prefs.localOcrTuning)
                }
                val prev = latestGestureConfig
                val sanitized = prefs.gestureConfig.copy(cornerHotzoneMode = CornerHotzoneMode.OFF)
                latestGestureConfig = sanitized
                val edgeTurnedOn = !isFirst && !prev.edgeStripEnabled && sanitized.edgeStripEnabled
                val edgeTurnedOff = !isFirst && prev.edgeStripEnabled && !sanitized.edgeStripEnabled
                val movedHotzone = !isFirst && (
                    edgeTurnedOn ||
                        prev.edgeSide != sanitized.edgeSide ||
                        prev.edgeVerticalFraction != sanitized.edgeVerticalFraction ||
                        prev.edgeHeightDp != sanitized.edgeHeightDp ||
                        prev.edgeWidthDp != sanitized.edgeWidthDp
                    )
                isFirst = false
                overlay.updateConfig(
                    config = sanitized,
                    showBriefCalibrationPulse = movedHotzone,
                    edgeJustTurnedOff = edgeTurnedOff,
                    cornerJustTurnedOff = false
                )
                val fgPkg = resolveLiveForegroundPackage()
                updateEdgeVisibilityForPackage(fgPkg)
                applyDynamicAccessibilityScope(inPaymentApp = PaymentScreenNodeParser.isAllowlistedPackage(fgPkg))
            }
        }
    }

    private fun registerScreenStateReceiver() {
        unregisterScreenStateReceiver()
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: android.content.Intent?) {
                when (intent?.action) {
                    android.content.Intent.ACTION_SCREEN_OFF -> {
                        isScreenInteractive = false
                        pendingCaptureJob?.cancel()
                        edgeOverlayManager?.setTemporarilyHidden(true)
                        applyDynamicAccessibilityScope(inPaymentApp = false)
                        com.example.ai.PpOcrOnnxEngine.releaseAllSessions()
                    }
                    android.content.Intent.ACTION_SCREEN_ON -> {
                        isScreenInteractive = true
                        val fg = resolveLiveForegroundPackage()
                        updateEdgeVisibilityForPackage(fg)
                        applyDynamicAccessibilityScope(inPaymentApp = PaymentScreenNodeParser.isAllowlistedPackage(fg))
                    }
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_SCREEN_OFF)
            addAction(android.content.Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            screenStateReceiver = receiver
        }
    }

    private fun unregisterScreenStateReceiver() {
        val r = screenStateReceiver ?: return
        screenStateReceiver = null
        runCatching { unregisterReceiver(r) }
    }

    private fun isPassiveListeningEnabledFor(pkg: String): Boolean {
        val prefs = cachedPrefs
        return when (pkg) {
            "com.tencent.mm" -> prefs.autoListenWeChat
            "com.eg.android.AlipayGphone" -> prefs.autoListenAlipay
            "com.unionpay" -> prefs.autoListenBank
            else -> prefs.autoListenAllApps
        }
    }

    /**
     * Battery-critical dynamic scoping:
     * - Outside allowlisted payment apps (or when screen is off): ONLY listen to TYPE_WINDOW_STATE_CHANGED
     *   (eliminates ~95% of cross-process Binder IPC wakeups while scrolling feeds/chats/videos).
     * - Inside an allowlisted payment app with passive listening enabled: temporarily add TYPE_WINDOW_CONTENT_CHANGED.
     * - Only request FLAG_REQUEST_FILTER_KEY_EVENTS when volume-key trigger is actually enabled.
     */
    private fun applyDynamicAccessibilityScope(inPaymentApp: Boolean) {
        val wantContentEvents = isScreenInteractive &&
            inPaymentApp &&
            isPassiveListeningEnabledFor(latestForegroundPackage)
        val wantEventTypes = if (wantContentEvents) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        } else {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        }

        val gestureCfg = latestGestureConfig
        val wantKeyFilter = gestureCfg.volumeKeyTriggerMode != VolumeKeyTriggerMode.OFF
        val wantInteractiveWindows = isScreenInteractive &&
            (gestureCfg.edgeStripEnabled || wantKeyFilter || inPaymentApp)
        var wantFlags = android.accessibilityservice.AccessibilityServiceInfo.DEFAULT
        if (wantKeyFilter) {
            wantFlags = wantFlags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
        if (wantInteractiveWindows) {
            wantFlags = wantFlags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }

        if (wantEventTypes == lastAppliedEventTypes && wantFlags == lastAppliedFlags) return
        runCatching {
            val info = serviceInfo ?: return
            info.eventTypes = wantEventTypes
            info.flags = wantFlags
            info.notificationTimeout = if (wantContentEvents) 800L else 1_200L
            serviceInfo = info
            lastAppliedEventTypes = wantEventTypes
            lastAppliedFlags = wantFlags
        }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return super.onKeyEvent(event)
        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_UP) {
            return super.onKeyEvent(event)
        }

        val mode = latestGestureConfig.volumeKeyTriggerMode
        if (mode == VolumeKeyTriggerMode.OFF) return false

        // Always query live foreground window so recents/gesture switches on HyperOS never leave stale package!
        val pkg = resolveLiveForegroundPackage()
        if (pkg == applicationContext.packageName || GestureAppShield.isPackageBlocked(pkg, latestGestureConfig)) {
            return false
        }

        val now = System.currentTimeMillis()
        return when (mode) {
            VolumeKeyTriggerMode.LONG_PRESS_DOWN -> {
                if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount > 0) return true // Suppress OS repeat volume change while holding for capture
                        if (now - lastVolTriggerFiredMs < 1_200L) return true
                        volDownPressed = true
                        volDownConsumed = false
                        volLongPressRunnable?.let { mainHandler.removeCallbacks(it) }
                        val task = Runnable {
                            volDownConsumed = true
                            lastVolTriggerFiredMs = System.currentTimeMillis()
                            vibrateGentleConfirmation()
                            triggerManualFallbackCapture(delayMs = 40L)
                        }
                        volLongPressRunnable = task
                        mainHandler.postDelayed(task, 380L)
                        true // Consume immediately -> ZERO system volume bar!
                    }
                    KeyEvent.ACTION_UP -> {
                        volDownPressed = false
                        volLongPressRunnable?.let { mainHandler.removeCallbacks(it) }
                        volLongPressRunnable = null
                        if (!volDownConsumed && !event.isCanceled) {
                            // Short tap -> replay 1 normal volume down step cleanly
                            replaySingleVolumeStep(AudioManager.ADJUST_LOWER)
                        }
                        volDownConsumed = false
                        true
                    }
                    else -> true
                }
            }

            VolumeKeyTriggerMode.DOUBLE_PRESS_DOWN -> {
                if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        // Holding Volume Down smoothly transitions into native continuous volume-down ramping!
                        if (event.repeatCount > 0) {
                            if (volDownPressed && !volDownConsumed && volContinuousRepeatRunnable == null) {
                                volDownPendingReplay?.let { mainHandler.removeCallbacks(it) }
                                volDownPendingReplay = null
                                volDownFirstTapMs = 0L
                                startContinuousVolumeRamp(AudioManager.ADJUST_LOWER)
                            }
                            return true
                        }
                        if (now - lastVolTriggerFiredMs < 1_200L) return true
                        volDownPressed = true
                        if (volDownPendingReplay != null && now - volDownFirstTapMs in 35L..320L) {
                            // Second tap arrived in time -> cancel pending volume replay & fire capture with ZERO volume change!
                            cancelAllPendingVolumeReplays()
                            volDownConsumed = true
                            lastVolTriggerFiredMs = now
                            vibrateGentleConfirmation()
                            triggerManualFallbackCapture(delayMs = 40L)
                            true
                        } else {
                            volDownConsumed = false
                            volDownFirstTapMs = now
                            volDownPendingReplay?.let { mainHandler.removeCallbacks(it) }
                            val replay = Runnable {
                                volDownPendingReplay = null
                                volDownFirstTapMs = 0L
                                if (volDownPressed) {
                                    // Still held after 240ms -> user wants continuous volume-down hold!
                                    startContinuousVolumeRamp(AudioManager.ADJUST_LOWER)
                                } else if (!volDownConsumed) {
                                    replaySingleVolumeStep(AudioManager.ADJUST_LOWER)
                                }
                            }
                            volDownPendingReplay = replay
                            mainHandler.postDelayed(replay, VOLUME_HOLD_RAMP_DELAY_MS)
                            true
                        }
                    }
                    KeyEvent.ACTION_UP -> {
                        volDownPressed = false
                        stopContinuousVolumeRamp()
                        true
                    }
                    else -> true
                }
            }

            VolumeKeyTriggerMode.VOLUME_CHORD -> {
                val isDownKey = keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                val direction = if (isDownKey) AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        // Holding a single key past the short chord window seamlessly ramps volume continuously!
                        if (event.repeatCount > 0) {
                            val singleKeyHeld = if (isDownKey) (volDownPressed && !volUpPressed && !volDownConsumed)
                            else (volUpPressed && !volDownPressed && !volUpConsumed)
                            if (singleKeyHeld && volContinuousRepeatRunnable == null) {
                                if (isDownKey) {
                                    volDownPendingReplay?.let { mainHandler.removeCallbacks(it) }
                                    volDownPendingReplay = null
                                    volDownFirstTapMs = 0L
                                } else {
                                    volUpPendingReplay?.let { mainHandler.removeCallbacks(it) }
                                    volUpPendingReplay = null
                                    volUpFirstTapMs = 0L
                                }
                                startContinuousVolumeRamp(direction)
                            }
                            return true
                        }
                        if (now - lastVolTriggerFiredMs < 1_200L) return true
                        if (isDownKey) {
                            volDownPressed = true
                            volDownConsumed = false
                            val chordMatched = (volUpPressed && volContinuousRepeatRunnable == null) ||
                                (volUpPendingReplay != null && now - volUpFirstTapMs in 0L..VOLUME_CHORD_WINDOW_MS)
                            if (chordMatched) {
                                cancelAllPendingVolumeReplays()
                                lastVolTriggerFiredMs = now
                                vibrateGentleConfirmation()
                                triggerManualFallbackCapture(delayMs = 40L)
                                return true
                            }
                            volDownFirstTapMs = now
                            volDownPendingReplay?.let { mainHandler.removeCallbacks(it) }
                            val replay = Runnable {
                                volDownPendingReplay = null
                                volDownFirstTapMs = 0L
                                if (volDownPressed && !volUpPressed && !volDownConsumed) {
                                    // Still holding Volume Down alone -> start smooth continuous volume-down ramp!
                                    startContinuousVolumeRamp(AudioManager.ADJUST_LOWER)
                                } else if (!volDownConsumed) {
                                    replaySingleVolumeStep(AudioManager.ADJUST_LOWER)
                                }
                            }
                            volDownPendingReplay = replay
                            mainHandler.postDelayed(replay, VOLUME_CHORD_HOLD_DELAY_MS)
                            true
                        } else {
                            volUpPressed = true
                            volUpConsumed = false
                            val chordMatched = (volDownPressed && volContinuousRepeatRunnable == null) ||
                                (volDownPendingReplay != null && now - volDownFirstTapMs in 0L..VOLUME_CHORD_WINDOW_MS)
                            if (chordMatched) {
                                cancelAllPendingVolumeReplays()
                                lastVolTriggerFiredMs = now
                                vibrateGentleConfirmation()
                                triggerManualFallbackCapture(delayMs = 40L)
                                return true
                            }
                            volUpFirstTapMs = now
                            volUpPendingReplay?.let { mainHandler.removeCallbacks(it) }
                            val replay = Runnable {
                                volUpPendingReplay = null
                                volUpFirstTapMs = 0L
                                if (volUpPressed && !volDownPressed && !volUpConsumed) {
                                    // Still holding Volume Up alone -> start smooth continuous volume-up ramp!
                                    startContinuousVolumeRamp(AudioManager.ADJUST_RAISE)
                                } else if (!volUpConsumed) {
                                    replaySingleVolumeStep(AudioManager.ADJUST_RAISE)
                                }
                            }
                            volUpPendingReplay = replay
                            mainHandler.postDelayed(replay, VOLUME_CHORD_HOLD_DELAY_MS)
                            true
                        }
                    }
                    KeyEvent.ACTION_UP -> {
                        if (isDownKey) {
                            volDownPressed = false
                            if (volRepeatDirection == AudioManager.ADJUST_LOWER) {
                                stopContinuousVolumeRamp()
                            }
                        } else {
                            volUpPressed = false
                            if (volRepeatDirection == AudioManager.ADJUST_RAISE) {
                                stopContinuousVolumeRamp()
                            }
                        }
                        if (!volDownPressed && !volUpPressed) {
                            stopContinuousVolumeRamp()
                        }
                        true
                    }
                    else -> true
                }
            }

            VolumeKeyTriggerMode.OFF -> false
        }
    }

    private fun startContinuousVolumeRamp(direction: Int) {
        stopContinuousVolumeRamp()
        volRepeatDirection = direction
        // Fire immediate first step so hold-to-ramp feels responsive right away
        replaySingleVolumeStep(direction)
        val ticker = object : Runnable {
            override fun run() {
                val stillHeld = when (direction) {
                    AudioManager.ADJUST_LOWER -> volDownPressed
                    AudioManager.ADJUST_RAISE -> volUpPressed
                    else -> false
                }
                if (!stillHeld) {
                    stopContinuousVolumeRamp()
                    return
                }
                replaySingleVolumeStep(direction)
                mainHandler.postDelayed(this, VOLUME_REPEAT_INTERVAL_MS)
            }
        }
        volContinuousRepeatRunnable = ticker
        mainHandler.postDelayed(ticker, VOLUME_REPEAT_INTERVAL_MS)
    }

    private fun stopContinuousVolumeRamp() {
        volContinuousRepeatRunnable?.let { mainHandler.removeCallbacks(it) }
        volContinuousRepeatRunnable = null
        volRepeatDirection = 0
    }

    private fun cancelAllPendingVolumeReplays() {
        stopContinuousVolumeRamp()
        volDownPendingReplay?.let { mainHandler.removeCallbacks(it) }
        volUpPendingReplay?.let { mainHandler.removeCallbacks(it) }
        volLongPressRunnable?.let { mainHandler.removeCallbacks(it) }
        volDownPendingReplay = null
        volUpPendingReplay = null
        volLongPressRunnable = null
        volDownFirstTapMs = 0L
        volUpFirstTapMs = 0L
        volDownConsumed = true
        volUpConsumed = true
    }

    private fun replaySingleVolumeStep(direction: Int) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.adjustSuggestedStreamVolume(
                direction,
                AudioManager.USE_DEFAULT_STREAM_TYPE,
                AudioManager.FLAG_SHOW_UI
            )
        }
    }

    private fun vibrateGentleConfirmation() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(36L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(36L)
                }
            }
        }
    }

    private fun isIgnoredSystemOrImePackage(pkg: String): Boolean {
        if (pkg.isBlank()) return true
        val lower = pkg.lowercase()
        return lower == "android" ||
            lower == "com.android.systemui" ||
            lower.contains("inputmethod") ||
            lower.contains("keyboard") ||
            lower.contains("sogou.input") ||
            lower.contains("baidu.input") ||
            lower.contains("iflytek.input")
    }

    private fun resolveLiveForegroundPackage(): String {
        val live = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull().orEmpty()
        if (!isIgnoredSystemOrImePackage(live)) {
            if (live != latestForegroundPackage) {
                latestForegroundPackage = live
                updateEdgeVisibilityForPackage(live)
            }
            return live
        }
        // Fallback: inspect interactive windows (handles HyperOS overlays & floating windows cleanly)
        val fromWindows = runCatching {
            windows?.firstOrNull { w ->
                w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    !isIgnoredSystemOrImePackage(w.root?.packageName?.toString().orEmpty())
            }?.root?.packageName?.toString()
        }.getOrNull().orEmpty()
        if (!isIgnoredSystemOrImePackage(fromWindows)) {
            if (fromWindows != latestForegroundPackage) {
                latestForegroundPackage = fromWindows
                updateEdgeVisibilityForPackage(fromWindows)
            }
            return fromWindows
        }
        return latestForegroundPackage
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isScreenInteractive) return
        val pkg = event?.packageName?.toString() ?: return
        val type = event.eventType

        // Track foreground app changes & dynamically scope content-change events strictly to payment apps!
        if ((type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) &&
            !isIgnoredSystemOrImePackage(pkg) &&
            pkg != latestForegroundPackage
        ) {
            latestForegroundPackage = pkg
            if (CheckoutContextCache.isEcommercePackage(pkg)) {
                CheckoutContextCache.recordRecentOriginApp(pkg)
            }
            updateEdgeVisibilityForPackage(pkg)
            applyDynamicAccessibilityScope(inPaymentApp = PaymentScreenNodeParser.isAllowlistedPackage(pkg))
        }

        // Passive auto-capture stays STRICTLY scoped to the allowlisted payment & e-commerce apps!
        if (!PaymentScreenNodeParser.isAllowlistedPackage(pkg)) return
        if (!isPassiveListeningEnabledFor(pkg)) return
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        // Battery guard 1: Never walk accessibility trees when screen is off / non-interactive
        val pm = cachedPowerManager
        if (pm != null && !pm.isInteractive) {
            isScreenInteractive = false
            applyDynamicAccessibilityScope(inPaymentApp = false)
            return
        }

        // Battery guard 2: Throttle rapid scroll/feed TYPE_WINDOW_CONTENT_CHANGED events to >= 2.6s cooldown
        // while keeping instant response on real page transitions (TYPE_WINDOW_STATE_CHANGED).
        val now = System.currentTimeMillis()
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            now - lastPassiveContentScanMs < MIN_PASSIVE_CONTENT_SCAN_MS
        ) {
            return
        }

        val debounceDelay = if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            DEBOUNCE_STATE_CHANGE_MS
        } else {
            DEBOUNCE_CONTENT_CHANGE_MS
        }

        // Debounce rapid layout updates during payment animation
        pendingCaptureJob?.cancel()
        pendingCaptureJob = serviceScope.launch {
            delay(debounceDelay)
            if (!isScreenInteractive) return@launch
            lastPassiveContentScanMs = System.currentTimeMillis()
            val snapshot = collectVisibleTextsSafely()
            if (snapshot.size < 2) return@launch
            // Passively remember e-commerce checkout product title/amount for 90s cross-app calibration
            if (CheckoutContextCache.isEcommercePackage(pkg)) {
                CheckoutContextCache.recordFromScreen(pkg, snapshot)
            }
            processScreenSnapshot(pkg, snapshot)
        }
    }

    override fun onInterrupt() {
        cancelAllPendingVolumeReplays()
        pendingCaptureJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstanceRef?.get() === this) {
            activeInstanceRef = null
        }
        unregisterScreenStateReceiver()
        clearActiveCaptureSession()
        cancelAllPendingVolumeReplays()
        edgeOverlayManager?.destroy()
        edgeOverlayManager = null
        prefsObserverJob?.cancel()
        NotificationCaptureDiagnostics.setAccessibilityBound(false)
        serviceScope.cancel()
    }

    private fun updateEdgeVisibilityForPackage(pkg: String) {
        val shouldHide = pkg == applicationContext.packageName ||
            GestureAppShield.isPackageBlocked(pkg, latestGestureConfig)
        edgeOverlayManager?.setTemporarilyHidden(shouldHide)
    }

    private fun launchCrossAppGesturePad() {
        val intent = android.content.Intent(this, GestureOverlayActivity::class.java).apply {
            addFlags(
                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(GestureOverlayActivity.EXTRA_SOURCE_PACKAGE, resolveLiveForegroundPackage())
        }
        runCatching { startActivity(intent) }
    }

    /**
     * Three-stage user-triggered fallback capture:
     * Stage 1 (~5ms): Walk active window accessibility tree with screen 2D bounds -> 2D spatial layout parser.
     * Stage 2 (~150ms, Android 11+): In-memory silent `takeScreenshot()` -> enhanced 2D OCR.
     * Stage 3 (Optional when user enabled Cloud Vision Enhancement): High-res Cloud Vision / Hybrid LLM escalation!
     */
    fun triggerManualFallbackCapture(delayMs: Long = 0L) {
        serviceScope.launch {
            if (delayMs > 0L) delay(delayMs)
            clearActiveCaptureSession()
            var retainedBitmap: android.graphics.Bitmap? = null
            var capturedOcrText = ""
            var usedCloud = false
            try {
                edgeOverlayManager?.showScanningIsland("文文拾光正在识屏解析…")
                NotificationHelper.showParsingProgressIsland(applicationContext, "文文拾光正在识别当前页", "快速解析控件树与金额…")
                val store = LocalSecureStore(applicationContext)
                val prefs = store.getPreferencesOnce()
                val fgPkg = resolveLiveForegroundPackage()

                // Stage 1: Spatial accessibility node tree (5ms, zero screenshot!)
                val spatialNodes = collectSpatialNodesSafely()
                val existingAccounts = runCatching {
                    AppDatabase.getInstance(applicationContext).financeDao().getAccountsOnce()
                }.getOrDefault(emptyList())

                // Fast check: Is the user actively capturing an Account / Wallet / Bank Balance overview screen?
                val stage1Balances = com.example.ai.AccountBalanceScreenParser.parseAccountBalanceScreen(
                    lines = spatialNodes.map { it.text },
                    packageName = fgPkg,
                    existingAccounts = existingAccounts
                )
                if (stage1Balances.isNotEmpty() && stage1Balances.first().confidence >= 0.80f) {
                    NotificationHelper.dismissParsingProgressIsland(applicationContext)
                    presentAccountBalanceSyncIsland(
                        detectedList = stage1Balances,
                        accounts = existingAccounts,
                        stageLabel = "控件树余额直读"
                    )
                    return@launch
                }

                val stage1 = PaymentScreenNodeParser.parseUserTriggeredScreen(
                    packageName = fgPkg,
                    spatialLines = spatialNodes,
                    customRules = prefs.customRules,
                    learnedRules = prefs.learnedRules
                )

                var bestRecord: ParsedNotificationRecord? = stage1?.first
                var bestConfidence: Float = stage1?.second ?: 0f
                var stageLabel = "控件树直读"

                val srcName = PaymentScreenNodeParser.sourceAppLabel(fgPkg)
                val stage1MerchantNoisy = bestRecord == null ||
                    PaymentScreenNodeParser.isGenericOrNoisyMerchant(bestRecord.merchant, srcName)
                val isComplexCommerce = CheckoutContextCache.isEcommercePackage(fgPkg)
                val needStage2Screenshot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && (
                    bestRecord == null ||
                        bestConfidence < 0.84f ||
                        stage1MerchantNoisy ||
                        (prefs.receiptCloudVisionFallbackEnabled && isComplexCommerce)
                    )

                // Stage 2: Android 11+ in-memory silent screenshot OCR (+ Stage 3 Cloud Vision / Hybrid LLM escalation)
                if (needStage2Screenshot) {
                    edgeOverlayManager?.setTemporarilyHidden(true)
                    edgeOverlayManager?.setIslandInvisibleForScreenshot(true)
                    delay(75L)
                    val bmp = captureScreenBitmapApi30()
                    edgeOverlayManager?.setIslandInvisibleForScreenshot(false)
                    updateEdgeVisibilityForPackage(fgPkg)

                    if (bmp != null) {
                        retainedBitmap = bmp
                        edgeOverlayManager?.updateScanningIslandMessage("正在精准识别商户与金额…")
                        NotificationHelper.showParsingProgressIsland(applicationContext, "正在精准识别商户与金额", "本地 OCR + 智能校准中…")
                        val ocr = com.example.ai.OnDeviceReceiptOcrEngine.recognizeAndExtract(
                            bitmap = bmp,
                            captionHint = srcName,
                            learnedRules = prefs.learnedRules,
                            customRules = prefs.customRules
                        )
                        capturedOcrText = ocr.rawOcrText

                        // Stage 2 Balance Check: detect account balance pages rendered as custom Canvas/WebView/Flutter
                        val ocrBalanceLines = (ocr.rawOcrText.lines() + spatialNodes.map { it.text })
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                        val ocrBalances = com.example.ai.AccountBalanceScreenParser.parseAccountBalanceScreen(
                            lines = ocrBalanceLines,
                            packageName = fgPkg,
                            existingAccounts = existingAccounts
                        )
                        if (ocrBalances.isNotEmpty() && ocrBalances.first().confidence >= 0.80f) {
                            retainedBitmap?.let { runCatching { if (!it.isRecycled) it.recycle() } }
                            NotificationHelper.dismissParsingProgressIsland(applicationContext)
                            presentAccountBalanceSyncIsland(
                                detectedList = ocrBalances,
                                accounts = existingAccounts,
                                stageLabel = "截屏余额 OCR"
                            )
                            return@launch
                        }

                        val topDraft = ocr.drafts.firstOrNull { !it.isRefundedOrder } ?: ocr.drafts.firstOrNull()
                        if (topDraft != null && topDraft.amount > 0.0) {
                            val ocrMerchant = PaymentScreenNodeParser.sanitizeMerchantName(topDraft.note)
                                .ifBlank { topDraft.note.ifBlank { "${srcName}消费" } }
                            val ocrMerchantBetter = stage1MerchantNoisy &&
                                !PaymentScreenNodeParser.isGenericOrNoisyMerchant(ocrMerchant, srcName)
                            if (bestRecord == null || ocr.confidence > bestConfidence || ocrMerchantBetter) {
                                bestRecord = ParsedNotificationRecord(
                                    sourceApp = "$srcName·截屏补记",
                                    accountHint = topDraft.accountHint.ifBlank { PaymentScreenNodeParser.defaultAccountForPackage(fgPkg) },
                                    merchant = ocrMerchant,
                                    amount = topDraft.amount,
                                    type = topDraft.type,
                                    categoryId = topDraft.categoryId,
                                    rawText = ocr.rawOcrText.take(260),
                                    tags = topDraft.tags
                                )
                                bestConfidence = if (PaymentScreenNodeParser.isGenericOrNoisyMerchant(ocrMerchant, srcName)) {
                                    minOf(ocr.confidence, 0.72f)
                                } else ocr.confidence
                                stageLabel = "静默截屏 OCR"
                            }
                        }

                        val mergedGrounding = buildMergedGrounding(ocr.rawOcrText, spatialNodes)

                        val stillUncertainOrNoisy = bestRecord == null ||
                            bestConfidence < 0.90f ||
                            PaymentScreenNodeParser.isGenericOrNoisyMerchant(bestRecord.merchant, srcName) ||
                            isComplexCommerce

                        // Stage 3: Cloud Vision / Hybrid LLM escalation when enabled (auto-skips text-only models)
                        if (prefs.receiptCloudVisionFallbackEnabled && stillUncertainOrNoisy) {
                            edgeOverlayManager?.updateScanningIslandMessage("云端高清识图校准中…")
                            NotificationHelper.showParsingProgressIsland(
                                applicationContext,
                                "云端高清识图校准中",
                                "融合控件树与截屏精准提取…"
                            )
                            val cloudRes = CloudReceiptEnhancer.enhanceScreenshotForCrossAppCapture(
                                bitmap = bmp,
                                ocrRawText = mergedGrounding,
                                sourceAppLabel = srcName,
                                prefs = prefs,
                                secureStore = store
                            )
                            val cloudTop = cloudRes?.first?.firstOrNull()
                            if (cloudTop != null && cloudTop.amount > 0.0) {
                                val cleanCloudMerchant = PaymentScreenNodeParser.sanitizeMerchantName(cloudTop.note)
                                    .ifBlank { cloudTop.note.ifBlank { "${srcName}消费" } }
                                bestRecord = ParsedNotificationRecord(
                                    sourceApp = "$srcName·云端识图",
                                    accountHint = cloudTop.accountHint.ifBlank { PaymentScreenNodeParser.defaultAccountForPackage(fgPkg) },
                                    merchant = cleanCloudMerchant,
                                    amount = cloudTop.amount,
                                    type = cloudTop.type,
                                    categoryId = cloudTop.categoryId,
                                    rawText = mergedGrounding.take(260),
                                    tags = cloudTop.tags
                                )
                                bestConfidence = 0.96f
                                stageLabel = cloudRes.second
                                usedCloud = true
                            }
                        }
                    }
                }

                NotificationHelper.dismissParsingProgressIsland(applicationContext)
                val matchedRaw = bestRecord
                if (matchedRaw == null) {
                    retainedBitmap?.let { runCatching { if (!it.isRecycled) it.recycle() } }
                    edgeOverlayManager?.dismissIsland()
                    showBriefToast("当前页面未检测到明确金额或账户余额，可手动打开文文拾光记一笔")
                    NotificationCaptureDiagnostics.record(
                        pkg = "$fgPkg(手势补记)",
                        snippet = "未识别到实付金额",
                        outcome = "三阶段扫描未命中",
                        matched = false
                    )
                    return@launch
                }

                // Fuse 90s e-commerce checkout context + 180s origin platform + bank-card channel + meal/item tags
                val now = System.currentTimeMillis()
                val calibrated = calibrateRecordWithContext(matchedRaw, now, sourcePackage = fgPkg, knownUserTags = prefs.customTags)

                // Shared 20s cross-channel deduplication guard
                if (!AutoCaptureDeduplicator.tryAccept(
                        type = calibrated.type,
                        amount = calibrated.amount,
                        nowMillis = now,
                        merchant = calibrated.merchant,
                        channel = "MANUAL_GESTURE"
                    )
                ) {
                    retainedBitmap?.let { runCatching { if (!it.isRecycled) it.recycle() } }
                    edgeOverlayManager?.dismissIsland()
                    showBriefToast("20 秒内已记过 ¥${String.format(Locale.US, "%.2f", calibrated.amount)}，已自动防重复")
                    return@launch
                }

                // If refund, preview best original expense match for the Dynamic Island capsule
                var extraHint = ""
                if (calibrated.type == "REFUND") {
                    val db = AppDatabase.getInstance(applicationContext)
                    val recent = db.financeDao().getAllTransactionsOnce()
                    val bestMatch = RefundAutoMatcher.findCandidates(
                        refundAmount = calibrated.amount,
                        merchantOrNote = calibrated.merchant,
                        refundTimestampMs = now,
                        recentExpenses = recent
                    ).firstOrNull()
                    if (bestMatch != null) {
                        extraHint = "已自动关联原单：${bestMatch.expenseTx.note.take(14)}（${bestMatch.reason}）"
                    }
                }

                val mode = prefs.gestureConfig.captureResultMode
                if (mode == GestureCaptureResultMode.SILENT_WITH_UNDO && bestConfidence >= 0.80f) {
                    retainedBitmap?.let { runCatching { if (!it.isRecycled) it.recycle() } }
                    bookCapturedRecord(calibrated, calibrated.categoryId, stageLabel, silentWithUndo = true)
                } else {
                    // Retain cached session ONLY while confirmation island is displayed so user can switch OCR / Cloud Vision / Next Model instantly!
                    activeCaptureSession = CachedCaptureSession(
                        packageName = fgPkg,
                        sourceAppLabel = srcName,
                        spatialNodes = spatialNodes,
                        bitmap = retainedBitmap,
                        ocrRawText = capturedOcrText,
                        cloudModelOffset = if (usedCloud) 1 else 0
                    )
                    showDynamicIslandConfirmWithFallback(
                        record = calibrated,
                        stageLabel = stageLabel,
                        darkTheme = prefs.darkMode,
                        extraHint = extraHint,
                        canRescan = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Manual fallback capture failed", e)
                retainedBitmap?.let { runCatching { if (!it.isRecycled) it.recycle() } }
                clearActiveCaptureSession()
                NotificationHelper.dismissParsingProgressIsland(applicationContext)
                edgeOverlayManager?.dismissIsland()
                showBriefToast("补记识别失败，请重试或手动记一笔")
            }
        }
    }

    private fun buildMergedGrounding(
        ocrRawText: String,
        spatialNodes: List<com.example.ai.OcrSpatialLine>
    ): String {
        val a11yContextSnippet = spatialNodes
            .map { it.text.trim() }
            .filter { it.length in 2..48 }
            .distinct()
            .take(40)
            .joinToString("\n")
        return buildString {
            if (ocrRawText.isNotBlank()) {
                appendLine(ocrRawText.take(900))
            }
            if (a11yContextSnippet.isNotBlank()) {
                appendLine("【控件树辅助文本】")
                append(a11yContextSnippet.take(500))
            }
        }.trim()
    }

    private fun handleIslandRescan(
        mode: IslandRescanMode,
        onDone: (ParsedNotificationRecord?, String, String?) -> Unit
    ) {
        serviceScope.launch {
            try {
                val session = activeCaptureSession
                if (session == null) {
                    onDone(null, mode.label, "当前会话已失效，请重新触发补记")
                    return@launch
                }
                val store = LocalSecureStore(applicationContext)
                val prefs = store.getPreferencesOnce()

                // Lazily capture screen bitmap if Stage 1 succeeded without taking a screenshot yet
                var bmp = session.bitmap?.takeIf { !it.isRecycled }
                if (bmp == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    edgeOverlayManager?.setIslandInvisibleForScreenshot(true)
                    edgeOverlayManager?.setTemporarilyHidden(true)
                    delay(80L)
                    bmp = captureScreenBitmapApi30()
                    edgeOverlayManager?.setIslandInvisibleForScreenshot(false)
                    updateEdgeVisibilityForPackage(session.packageName)
                    if (bmp != null) {
                        session.bitmap = bmp
                    }
                }

                if (bmp == null) {
                    onDone(null, mode.label, "系统未返回当前画面截屏，无法切换视觉引擎")
                    return@launch
                }

                when (mode) {
                    IslandRescanMode.OFFLINE_OCR -> {
                        val ocr = com.example.ai.OnDeviceReceiptOcrEngine.recognizeAndExtract(
                            bitmap = bmp,
                            captionHint = session.sourceAppLabel,
                            learnedRules = prefs.learnedRules,
                            customRules = prefs.customRules
                        )
                        session.ocrRawText = ocr.rawOcrText
                        val topDraft = ocr.drafts.firstOrNull { !it.isRefundedOrder } ?: ocr.drafts.firstOrNull()
                        if (topDraft == null || topDraft.amount <= 0.0) {
                            onDone(null, "离线OCR", "本地 OCR 未识别到明确实付金额")
                            return@launch
                        }
                        val cleanMerchant = PaymentScreenNodeParser.sanitizeMerchantName(topDraft.note)
                            .ifBlank { topDraft.note.ifBlank { "${session.sourceAppLabel}消费" } }
                        val rawRec = ParsedNotificationRecord(
                            sourceApp = "${session.sourceAppLabel}·离线OCR",
                            accountHint = topDraft.accountHint.ifBlank {
                                PaymentScreenNodeParser.defaultAccountForPackage(session.packageName)
                            },
                            merchant = cleanMerchant,
                            amount = topDraft.amount,
                            type = topDraft.type,
                            categoryId = topDraft.categoryId,
                            rawText = ocr.rawOcrText.take(260),
                            tags = topDraft.tags
                        )
                        val calibrated = calibrateRecordWithContext(rawRec, System.currentTimeMillis())
                        onDone(calibrated, "离线 PP-OCR", null)
                    }

                    IslandRescanMode.CLOUD_VISION, IslandRescanMode.NEXT_MODEL -> {
                        val visionCandidates = CloudReceiptEnhancer.resolveVisionCandidatesForCrossApp(
                            prefs = prefs,
                            advanceCursor = false
                        )
                        if (visionCandidates.isEmpty()) {
                            onDone(null, mode.label, "模型池中暂无支持视觉的多模态模型，请先添加多模态模型")
                            return@launch
                        }
                        val offset = if (mode == IslandRescanMode.NEXT_MODEL) {
                            val next = session.cloudModelOffset % visionCandidates.size
                            session.cloudModelOffset = (next + 1) % visionCandidates.size
                            next
                        } else {
                            session.cloudModelOffset = 1 % visionCandidates.size
                            0
                        }
                        val grounding = buildMergedGrounding(session.ocrRawText, session.spatialNodes)
                        val cloudRes = CloudReceiptEnhancer.enhanceScreenshotForCrossAppCapture(
                            bitmap = bmp,
                            ocrRawText = grounding,
                            sourceAppLabel = session.sourceAppLabel,
                            prefs = prefs,
                            secureStore = store,
                            forceIgnoreToggle = true,
                            preferredCandidateOffset = offset
                        )
                        val cloudTop = cloudRes?.first?.firstOrNull()
                        if (cloudTop == null || cloudTop.amount <= 0.0) {
                            onDone(null, mode.label, "所选多模态模型暂未返回有效账单，可再点「换模型」重试")
                            return@launch
                        }
                        val cleanMerchant = PaymentScreenNodeParser.sanitizeMerchantName(cloudTop.note)
                            .ifBlank { cloudTop.note.ifBlank { "${session.sourceAppLabel}消费" } }
                        val rawRec = ParsedNotificationRecord(
                            sourceApp = "${session.sourceAppLabel}·云端视觉",
                            accountHint = cloudTop.accountHint.ifBlank {
                                PaymentScreenNodeParser.defaultAccountForPackage(session.packageName)
                            },
                            merchant = cleanMerchant,
                            amount = cloudTop.amount,
                            type = cloudTop.type,
                            categoryId = cloudTop.categoryId,
                            rawText = grounding.take(260),
                            tags = cloudTop.tags
                        )
                        val calibrated = calibrateRecordWithContext(
                            rawRec,
                            System.currentTimeMillis(),
                            sourcePackage = session.packageName,
                            knownUserTags = prefs.customTags
                        )
                        onDone(calibrated, cloudRes.second, null)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "handleIslandRescan($mode) failed: ${e.message}")
                onDone(null, mode.label, "切换识别失败：${e.message?.take(28) ?: "请重试"}")
            }
        }
    }

    private fun showDynamicIslandConfirmWithFallback(
        record: ParsedNotificationRecord,
        stageLabel: String,
        darkTheme: Boolean,
        extraHint: String,
        canRescan: Boolean = false
    ) {
        val overlay = edgeOverlayManager
        if (overlay == null) {
            clearActiveCaptureSession()
            serviceScope.launch { enqueueAndNotifyFallback(record) }
            return
        }
        serviceScope.launch {
            val prefs = runCatching { LocalSecureStore(applicationContext).getPreferencesOnce() }.getOrNull()
            if (prefs != null) {
                FinanceCatalog.setCustomCategories(prefs.customCategories)
            }
            val accountNames = runCatching {
                AppDatabase.getInstance(applicationContext).financeDao().getAccountsOnce().map { it.name }
            }.getOrDefault(emptyList())
            val knownTags = buildList {
                prefs?.customTags?.forEach { if (it.isNotBlank() && it !in this) add(it) }
                com.example.viewmodel.FinanceDashboardState.DEFAULT_KNOWN_TAGS.forEach { if (it !in this) add(it) }
            }
            overlay.showFloatingConfirmCard(
                record = record,
                stageLabel = stageLabel,
                darkTheme = darkTheme,
                extraHint = extraHint,
                accountOptions = accountNames,
                knownTags = knownTags,
                canRescan = canRescan,
                onRescanRequested = if (canRescan) {
                    { mode, callback -> handleIslandRescan(mode, callback) }
                } else null,
                onConfirm = { finalRecord, chosenCatId, chosenAccountHint ->
                    clearActiveCaptureSession()
                    serviceScope.launch {
                        val updated = if (chosenAccountHint.isNotBlank()) {
                            finalRecord.copy(accountHint = chosenAccountHint, categoryId = chosenCatId)
                        } else {
                            finalRecord.copy(categoryId = chosenCatId)
                        }
                        // Persist any newly created custom tags typed on the Super Island tag picker
                        val existingKnownSet = knownTags.toSet()
                        val brandNewTags = updated.tags.filter { it.isNotBlank() && it !in existingKnownSet }
                        if (brandNewTags.isNotEmpty()) {
                            runCatching { LocalSecureStore(applicationContext).addCustomTags(brandNewTags) }
                        }
                        // Teach 0ms Self-Learning Memory ONLY for specific merchant names (never generic "微信支付"/"支付"!)
                        val changedCategory = chosenCatId != record.categoryId
                        val changedAccount = chosenAccountHint.isNotBlank() && chosenAccountHint != record.accountHint
                        val changedType = updated.type != record.type
                        if ((changedCategory || changedAccount || changedType) &&
                            com.example.ai.UserLearningEngine.isLearnablePattern(updated.merchant)
                        ) {
                            runCatching {
                                LocalSecureStore(applicationContext).recordLearnedCorrection(
                                    sourceText = updated.merchant,
                                    correctedType = updated.type,
                                    correctedCategoryId = chosenCatId,
                                    correctedAccountHint = chosenAccountHint,
                                    correctedTags = updated.tags
                                )
                            }
                        }
                        bookCapturedRecord(updated, chosenCatId, stageLabel, silentWithUndo = false)
                    }
                },
                onDismiss = {
                    clearActiveCaptureSession()
                },
                onAddFailed = {
                    clearActiveCaptureSession()
                    serviceScope.launch { enqueueAndNotifyFallback(record) }
                }
            )
        }
    }

    private fun presentAccountBalanceSyncIsland(
        detectedList: List<com.example.ai.DetectedAccountBalance>,
        accounts: List<com.example.data.AccountEntity>,
        stageLabel: String
    ) {
        val overlay = edgeOverlayManager
        if (overlay == null) {
            showBriefToast("已识别到 ${detectedList.first().detectedName} 余额 ¥${String.format(Locale.US, "%.2f", detectedList.first().balance)}")
            return
        }
        overlay.showAccountBalanceSyncIsland(
            detectedList = detectedList,
            accounts = accounts,
            stageLabel = stageLabel,
            onReconcile = { targetAccountId, fallbackName, isLiability, newBalance, recordDiffAsOtherTx ->
                serviceScope.launch {
                    runCatching {
                        val store = LocalSecureStore(applicationContext)
                        val db = AppDatabase.getInstance(applicationContext)
                        val repo = FinanceRepository(db, store)
                        val (updatedAcc, adjTx) = repo.reconcileAccountBalance(
                            accountId = targetAccountId,
                            fallbackAccountName = fallbackName,
                            isLiability = isLiability,
                            newBalance = newBalance,
                            recordDifferenceAsOtherTx = recordDiffAsOtherTx,
                            sourceLabel = "灵动岛校准"
                        )
                        val balStr = String.format(Locale.US, "¥%.2f", updatedAcc.balance)
                        val summary = if (adjTx != null) {
                            val kind = if (adjTx.type == "EXPENSE") "其他支出" else "其他收入"
                            "已同步「${updatedAcc.name}」为 $balStr，并补记$kind ¥${String.format(Locale.US, "%.2f", adjTx.amountCny)}"
                        } else {
                            "已直接校准「${updatedAcc.name}」余额为 $balStr（不计入本月收支）"
                        }
                        showBriefToast(summary)
                        NotificationCaptureDiagnostics.record(
                            pkg = "余额校准($stageLabel)",
                            snippet = "${updatedAcc.name} → $balStr",
                            outcome = if (adjTx != null) "差额记其他并同步" else "仅校准余额",
                            matched = true
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Account balance reconciliation failed: ${err.message}")
                        showBriefToast("账户余额同步失败，请稍后重试")
                    }
                }
            },
            onDismiss = { }
        )
    }

    private suspend fun enqueueAndNotifyFallback(record: ParsedNotificationRecord) {
        val store = LocalSecureStore(applicationContext)
        val db = AppDatabase.getInstance(applicationContext)
        val repo = FinanceRepository(db, store)
        repo.ensureSeedData()
        val entity = PendingAutoRecordEntity(
            sourceApp = record.sourceApp,
            accountHint = record.accountHint,
            merchant = record.merchant,
            amount = record.amount,
            type = record.type,
            categoryId = record.categoryId,
            rawText = record.rawText,
            createdAt = System.currentTimeMillis()
        )
        val id = repo.enqueuePendingAutoRecord(entity)
        NotificationHelper.showConfirmationNotification(applicationContext, entity.copy(id = id))
    }

    private fun calibrateRecordWithContext(
        parsed: ParsedNotificationRecord,
        nowMs: Long,
        sourcePackage: String = latestForegroundPackage,
        knownUserTags: List<String> = emptyList()
    ): ParsedNotificationRecord = CheckoutContextCache.calibrateCapturedRecord(
        parsed = parsed,
        nowMs = nowMs,
        sourcePackage = sourcePackage,
        knownUserTags = knownUserTags
    )

    private suspend fun computeMonthlyBudgetAlertForIsland(
        db: AppDatabase,
        recordType: String
    ): Pair<String, Float> = AutoCaptureBudgetHelper.computeMonthlyBudgetAlert(db, recordType)

    private suspend fun bookCapturedRecord(
        parsed: ParsedNotificationRecord,
        categoryId: String,
        stageLabel: String,
        silentWithUndo: Boolean
    ) {
        val store = LocalSecureStore(applicationContext)
        val db = AppDatabase.getInstance(applicationContext)
        val repo = FinanceRepository(db, store)
        repo.ensureSeedData()
        val entity = PendingAutoRecordEntity(
            sourceApp = parsed.sourceApp,
            accountHint = parsed.accountHint,
            merchant = parsed.merchant,
            amount = parsed.amount,
            type = parsed.type,
            categoryId = categoryId,
            rawText = parsed.rawText,
            createdAt = System.currentTimeMillis()
        )
        val txId = repo.bookAutoRecordDirectly(
            record = entity,
            explicitTags = parsed.tags
        )
        val bookedRecord = parsed.copy(categoryId = categoryId)
        val (budgetHint, budgetRatio) = computeMonthlyBudgetAlertForIsland(db, bookedRecord.type)

        // Genuine Xiaomi HyperOS Super Island / Android 16 Live Update (single unified system island, no stacked custom overlay!)
        NotificationHelper.showAutoBookedWithUndoNotification(
            context = applicationContext,
            record = entity,
            txId = txId,
            budgetHint = budgetHint,
            budgetRatio = budgetRatio
        )

        NotificationCaptureDiagnostics.record(
            pkg = "超级岛($stageLabel)",
            snippet = "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
            outcome = if (silentWithUndo) "超级岛静默入账(可撤回)" else "超级岛确认入账",
            matched = true
        )
    }

    private fun showBriefToast(message: String) {
        mainHandler.post {
            runCatching {
                android.widget.Toast.makeText(applicationContext, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.R)
    private suspend fun captureScreenBitmapApi30(): android.graphics.Bitmap? =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    android.view.Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val bmp = runCatching {
                                val hw = android.graphics.Bitmap.wrapHardwareBuffer(
                                    screenshot.hardwareBuffer,
                                    screenshot.colorSpace
                                )
                                val sw = hw?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                runCatching { hw?.recycle() }
                                runCatching { screenshot.hardwareBuffer.close() }
                                sw
                            }.getOrNull()
                            if (cont.isActive) cont.resumeWith(Result.success(bmp))
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshot failed with errorCode=$errorCode")
                            if (cont.isActive) cont.resumeWith(Result.success(null))
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resumeWith(Result.success(null))
            }
        }

    private fun collectSpatialNodesSafely(): List<com.example.ai.OcrSpatialLine> {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return emptyList()
        val dm = resources.displayMetrics
        val pageW = dm.widthPixels.toFloat().coerceAtLeast(1f)
        val pageH = dm.heightPixels.toFloat().coerceAtLeast(1f)
        val result = ArrayList<com.example.ai.OcrSpatialLine>(64)
        val rect = android.graphics.Rect()
        try {
            traverseSpatialNodes(root, depth = 0, pageW = pageW, pageH = pageH, scratchRect = rect, out = result)
        } finally {
            runCatching { root.recycle() }
        }
        return result
    }

    private fun traverseSpatialNodes(
        node: AccessibilityNodeInfo,
        depth: Int,
        pageW: Float,
        pageH: Float,
        scratchRect: android.graphics.Rect,
        out: MutableList<com.example.ai.OcrSpatialLine>
    ) {
        if (depth > MAX_TREE_DEPTH || out.size >= MAX_CAPTURED_NODES) return
        if (node.isPassword) return

        val label = node.text?.toString()?.trim()?.takeIf { it.isNotBlank() && it.length <= 64 }
            ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() && it.length <= 48 }
        if (label != null) {
            node.getBoundsInScreen(scratchRect)
            if (scratchRect.width() > 4 && scratchRect.height() > 4 &&
                scratchRect.bottom > 0 && scratchRect.top < pageH.toInt()
            ) {
                out.add(
                    com.example.ai.OcrSpatialLine(
                        text = label,
                        left = scratchRect.left.toFloat().coerceAtLeast(0f),
                        top = scratchRect.top.toFloat().coerceAtLeast(0f),
                        right = scratchRect.right.toFloat().coerceAtMost(pageW),
                        bottom = scratchRect.bottom.toFloat().coerceAtMost(pageH),
                        pageWidth = pageW,
                        pageHeight = pageH
                    )
                )
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= MAX_CAPTURED_NODES) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            try {
                traverseSpatialNodes(child, depth + 1, pageW, pageH, scratchRect, out)
            } finally {
                runCatching { child.recycle() }
            }
        }
    }

    private fun collectVisibleTextsSafely(): List<String> {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return emptyList()
        val result = ArrayList<String>(48)
        try {
            traverseNodes(root, depth = 0, out = result)
        } finally {
            runCatching { root.recycle() }
        }
        return result
    }

    private fun traverseNodes(node: AccessibilityNodeInfo, depth: Int, out: MutableList<String>) {
        if (depth > MAX_TREE_DEPTH || out.size >= MAX_CAPTURED_NODES) return
        if (node.isPassword) return

        val text = node.text?.toString()?.trim().orEmpty()
        if (text.isNotBlank() && text.length <= 64) {
            out.add(text)
        } else {
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (desc.isNotBlank() && desc.length <= 48) {
                out.add(desc)
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= MAX_CAPTURED_NODES) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            try {
                traverseNodes(child, depth + 1, out)
            } finally {
                runCatching { child.recycle() }
            }
        }
    }

    private suspend fun processScreenSnapshot(pkg: String, texts: List<String>) {
        try {
            val prefs = cachedPrefs

            val isWeChat = pkg == "com.tencent.mm"
            val isAlipay = pkg == "com.eg.android.AlipayGphone"
            val isBank = pkg == "com.unionpay"
            val isOther = !isWeChat && !isAlipay && !isBank

            if (isWeChat && !prefs.autoListenWeChat) return
            if (isAlipay && !prefs.autoListenAlipay) return
            if (isBank && !prefs.autoListenBank) return
            if (isOther && !prefs.autoListenAllApps) return

            val parsedRaw = PaymentScreenNodeParser.parsePaymentScreen(
                packageName = pkg,
                nodeTexts = texts,
                customRules = prefs.customRules,
                learnedRules = prefs.learnedRules
            ) ?: return
            val store = LocalSecureStore(applicationContext)

            val now = System.currentTimeMillis()
            val parsed = calibrateRecordWithContext(parsedRaw, now)
            if (!AutoCaptureDeduplicator.tryAccept(
                    type = parsed.type,
                    amount = parsed.amount,
                    nowMillis = now,
                    merchant = parsed.merchant,
                    channel = "ACCESSIBILITY"
                )
            ) {
                NotificationCaptureDiagnostics.record(
                    pkg = "$pkg(支付页)",
                    snippet = "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                    outcome = "20秒双通道去重已跳过",
                    matched = false
                )
                return
            }

            val db = AppDatabase.getInstance(applicationContext)
            val repo = FinanceRepository(db, store)
            repo.ensureSeedData()
            val entity = PendingAutoRecordEntity(
                sourceApp = parsed.sourceApp,
                accountHint = parsed.accountHint,
                merchant = parsed.merchant,
                amount = parsed.amount,
                type = parsed.type,
                categoryId = parsed.categoryId,
                rawText = parsed.rawText,
                createdAt = now
            )

            if (prefs.autoBookImmediately) {
                val txId = repo.bookAutoRecordDirectly(entity)
                val (budgetHint, budgetRatio) = computeMonthlyBudgetAlertForIsland(db, parsed.type)
                NotificationHelper.showAutoBookedWithUndoNotification(
                    context = applicationContext,
                    record = entity,
                    txId = txId,
                    budgetHint = budgetHint,
                    budgetRatio = budgetRatio
                )
                NotificationCaptureDiagnostics.record(
                    pkg = "$pkg(支付页)",
                    snippet = "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                    outcome = "支付页直读·超级岛已入账",
                    matched = true
                )
            } else if (edgeOverlayManager != null) {
                var extraHint = ""
                if (parsed.type == "REFUND") {
                    val recent = db.financeDao().getAllTransactionsOnce()
                    val bestMatch = RefundAutoMatcher.findCandidates(
                        refundAmount = parsed.amount,
                        merchantOrNote = parsed.merchant,
                        refundTimestampMs = now,
                        recentExpenses = recent
                    ).firstOrNull()
                    if (bestMatch != null) {
                        extraHint = "已自动关联原单：${bestMatch.expenseTx.note.take(14)}（${bestMatch.reason}）"
                    }
                }
                showDynamicIslandConfirmWithFallback(
                    record = parsed,
                    stageLabel = "支付页直读",
                    darkTheme = prefs.darkMode,
                    extraHint = extraHint
                )
                NotificationCaptureDiagnostics.record(
                    pkg = "$pkg(支付页)",
                    snippet = "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                    outcome = "支付页直读·弹出光羽超级岛",
                    matched = true
                )
            } else {
                val id = repo.enqueuePendingAutoRecord(entity)
                NotificationHelper.showConfirmationNotification(applicationContext, entity.copy(id = id))
                NotificationCaptureDiagnostics.record(
                    pkg = "$pkg(支付页)",
                    snippet = "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                    outcome = "支付页直读·已入待审队列",
                    matched = true
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to process accessibility payment screen", e)
        }
    }

    companion object {
        private const val TAG = "PaymentA11yService"
        private const val DEBOUNCE_STATE_CHANGE_MS = 380L
        private const val DEBOUNCE_CONTENT_CHANGE_MS = 760L
        private const val MIN_PASSIVE_CONTENT_SCAN_MS = 2_600L
        const val VOLUME_CHORD_WINDOW_MS = 210L
        const val VOLUME_CHORD_HOLD_DELAY_MS = 195L
        const val VOLUME_HOLD_RAMP_DELAY_MS = 240L
        const val VOLUME_REPEAT_INTERVAL_MS = 85L
        private const val MAX_TREE_DEPTH = 14
        private const val MAX_CAPTURED_NODES = 140

        @Volatile
        private var activeInstanceRef: java.lang.ref.WeakReference<PaymentAccessibilityService>? = null

        fun isRunning(): Boolean = activeInstanceRef?.get() != null

        /**
         * Routes a payment captured by [PaymentNotificationListenerService] directly into the unified
         * Luma Super Island when active, eliminating duplicate system notifications!
         */
        fun presentNotificationCaptureOnIsland(
            record: ParsedNotificationRecord,
            autoBookedTxId: Long? = null,
            extraHint: String = "",
            onUndoAutoBooked: (() -> Unit)? = null
        ): Boolean {
            val svc = activeInstanceRef?.get() ?: return false
            if (autoBookedTxId != null) {
                // Auto-booked bills are delivered exclusively via genuine Xiaomi HyperOS Super Island / Android 16 Live Update!
                return false
            }
            val overlay = svc.edgeOverlayManager ?: return false
            svc.showDynamicIslandConfirmWithFallback(
                record = record,
                stageLabel = "通知捕获",
                darkTheme = true,
                extraHint = extraHint
            )
            return true
        }

        fun requestFallbackCaptureFromExternal(delayMs: Long = 260L): Boolean {
            val svc = activeInstanceRef?.get() ?: return false
            svc.triggerManualFallbackCapture(delayMs = delayMs)
            return true
        }

        /**
         * Collapses the Quick Settings / Notification shade via Accessibility global action and triggers
         * IN-PLACE capture of the underlying app — ZERO Activity launch, NEVER pulls LumaLedger forward!
         */
        fun collapseShadeAndCaptureInPlace(): Boolean {
            val svc = activeInstanceRef?.get() ?: return false
            svc.mainHandler.post {
                val dismissed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { svc.performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }.getOrDefault(false)
                } else {
                    false
                }
                if (!dismissed) {
                    runCatching { svc.performGlobalAction(GLOBAL_ACTION_BACK) }
                }
            }
            svc.triggerManualFallbackCapture(delayMs = 460L)
            return true
        }

        /**
         * Triggers an immediate 3-second glowing Champagne-Gold visual preview of active hotzones on screen.
         */
        fun previewHotzonesNow(previewEdge: Boolean = true, previewCorner: Boolean = false): Boolean {
            val svc = activeInstanceRef?.get() ?: return false
            val cfg = svc.latestGestureConfig
            svc.edgeOverlayManager?.showHotzonePreviewNow(
                config = cfg,
                previewEdge = previewEdge && cfg.edgeStripEnabled,
                previewCorner = false
            )
            return true
        }

        /**
         * Triggers a genuine Xiaomi HyperOS 3/4 Super Island & Android 16 Live Update multi-scenario preview.
         * - scenario 0: 自动记账成功超级岛
         * - scenario 1: 识别进度岛 → 1.05 秒无缝升级为跨端校准结果岛
         * - scenario 2: 退款冲抵原单超级岛
         * - scenario 3: 月度预算 86% 进度预警超级岛
         */
        fun previewSuperIslandDemo(context: Context, scenario: Int = 0): Boolean {
            val appCtx = context.applicationContext
            return if (scenario == 1) {
                NotificationHelper.showParsingProgressIsland(
                    context = appCtx,
                    title = "正在跨端校准账单",
                    subtitle = "关联拼多多商品与银行卡扣款…"
                )
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    NotificationHelper.dismissParsingProgressIsland(appCtx)
                    NotificationHelper.showRealSuperIslandScenarioDemo(appCtx, scenario = 1)
                }, 1050L)
                true
            } else {
                NotificationHelper.showRealSuperIslandScenarioDemo(appCtx, scenario = scenario)
            }
        }
    }
}
