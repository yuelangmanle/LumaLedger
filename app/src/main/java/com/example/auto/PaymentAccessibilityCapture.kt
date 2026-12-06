package com.example.auto

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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
 * Prevents duplicate bookkeeping when both a WeChat/Alipay payment-success page AND
 * its push notification arrive within seconds of each other.
 */
object AutoCaptureDeduplicator {

    const val DEFAULT_WINDOW_MS = 20_000L

    private val lock = Any()
    private val recentFingerprints = LinkedHashMap<String, Long>()

    fun tryAccept(
        type: String,
        amount: Double,
        nowMillis: Long = System.currentTimeMillis(),
        windowMs: Long = DEFAULT_WINDOW_MS
    ): Boolean {
        val cents = (amount * 100.0).roundToLong()
        if (cents <= 0L) return false
        val key = "${type.uppercase(Locale.US)}|$cents"
        synchronized(lock) {
            val iter = recentFingerprints.entries.iterator()
            while (iter.hasNext()) {
                if (nowMillis - iter.next().value > windowMs) {
                    iter.remove()
                }
            }
            val prev = recentFingerprints[key]
            if (prev != null && nowMillis - prev < windowMs) {
                return false
            }
            recentFingerprints[key] = nowMillis
            return true
        }
    }

    fun clearForTest() {
        synchronized(lock) {
            recentFingerprints.clear()
        }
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
        "com.sdu.didi.psnger"
    )

    private val PAYMENT_PAGE_ANCHORS = listOf(
        "支付成功", "付款成功", "收款成功", "已收款", "转账成功",
        "账单详情", "实付金额", "实付款", "本次支付", "已支付"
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
        "对此订单有疑惑", "常见问题", "联系客服", "再来一单", "评价", "去评价", "记一笔"
    )

    fun isAllowlistedPackage(packageName: String): Boolean = packageName in ALLOWED_PACKAGES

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

        // 3. Determine direction (INCOME / EXPENSE / TRANSFER)
        val internalTransfer = LocalRuleEngine.detectInternalTransfer(joined)
        val type = when {
            internalTransfer != null -> "TRANSFER"
            sign == "+" -> "INCOME"
            sign == "-" -> "EXPENSE"
            listOf("收款成功", "已收款", "到账", "退款成功", "转入").any { joined.contains(it) } &&
                !listOf("支付成功", "付款成功", "实付", "已支付").any { joined.contains(it) } -> "INCOME"
            else -> "EXPENSE"
        }

        // 4. Extract merchant & payment channel from key-value adjacent nodes or prominent text
        val kvMerchant = findAdjacentValue(cleanedNodes, listOf("商户全称", "收款方", "商品说明", "商品", "收款商户"))
        val kvAccount = findAdjacentValue(cleanedNodes, listOf("支付方式", "付款方式", "扣款方式"))

        val merchant = kvMerchant.ifBlank {
            cleanedNodes.firstOrNull { node ->
                node.length in 2..24 &&
                    node !in SCREEN_NOISE_NODES &&
                    !PURE_DIGITS_OR_TIME_REGEX.matches(node) &&
                    !DISCOUNT_NODE_REGEX.containsMatchIn(node) &&
                    HAN_2PLUS_REGEX.containsMatchIn(node) &&
                    !node.startsWith("订单") && !node.startsWith("交易") && !node.startsWith("商户单号")
            }.orEmpty()
        }.ifBlank { sourceAppLabel(packageName) + "消费" }

        val sourceApp = sourceAppLabel(packageName)
        val defaultAccountHint = internalTransfer?.fromAccountHint?.ifBlank { null }
            ?: ReceiptOcrTextParser.detectPaymentChannel(kvAccount.ifBlank { joined })
                .ifBlank { defaultAccountForPackage(packageName) }

        val baseCatId = if (type == "TRANSFER") {
            "transfer"
        } else {
            FinanceCatalog.guessCategory("$merchant $joined", type).id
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
            type = rawDraft.type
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

    private fun sourceAppLabel(pkg: String): String = when (pkg) {
        "com.tencent.mm" -> "微信"
        "com.eg.android.AlipayGphone" -> "支付宝"
        "com.unionpay" -> "云闪付"
        "com.sankuai.meituan", "com.sankuai.meituan.takeoutnew" -> "美团"
        "me.ele" -> "饿了么"
        "com.taobao.taobao" -> "淘宝"
        "com.xunmeng.pinduoduo" -> "拼多多"
        "com.jingdong.app.mall" -> "京东"
        "com.sdu.didi.psnger" -> "滴滴"
        else -> "支付应用"
    }

    private fun defaultAccountForPackage(pkg: String): String = when (pkg) {
        "com.tencent.mm" -> "微信"
        "com.eg.android.AlipayGphone" -> "支付宝"
        "com.unionpay" -> "储蓄卡"
        else -> ""
    }
}

/**
 * Optional, opt-in lightweight Android Accessibility Service for direct zero-screenshot capture
 * of WeChat / Alipay / UnionPay / Meituan / E-commerce payment completion screens.
 *
 * Privacy & performance guarantees:
 * - Strict allowlist of 10 payment/commerce packages (configured both in XML and code).
 * - Explicitly skips all password fields (`isPassword == true`) and chat/OTP screens.
 * - Debounced 380ms traversal capped at 120 nodes / depth 14 (<2ms CPU).
 * - 100% local processing, zero network transmission, deduplicated against PaymentNotificationListenerService.
 */
class PaymentAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pendingCaptureJob: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        NotificationCaptureDiagnostics.setAccessibilityBound(true)
        Log.i(TAG, "PaymentAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (!PaymentScreenNodeParser.isAllowlistedPackage(pkg)) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        // Debounce rapid layout updates during payment animation
        pendingCaptureJob?.cancel()
        pendingCaptureJob = serviceScope.launch {
            delay(DEBOUNCE_MS)
            val snapshot = collectVisibleTextsSafely()
            if (snapshot.size < 2) return@launch
            processScreenSnapshot(pkg, snapshot)
        }
    }

    override fun onInterrupt() {
        pendingCaptureJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        NotificationCaptureDiagnostics.setAccessibilityBound(false)
        serviceScope.cancel()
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
            val store = LocalSecureStore(applicationContext)
            val prefs = store.getPreferencesOnce()

            val isWeChat = pkg == "com.tencent.mm"
            val isAlipay = pkg == "com.eg.android.AlipayGphone"
            val isBank = pkg == "com.unionpay"
            val isOther = !isWeChat && !isAlipay && !isBank

            if (isWeChat && !prefs.autoListenWeChat) return
            if (isAlipay && !prefs.autoListenAlipay) return
            if (isBank && !prefs.autoListenBank) return
            if (isOther && !prefs.autoListenAllApps) return

            val parsed = PaymentScreenNodeParser.parsePaymentScreen(
                packageName = pkg,
                nodeTexts = texts,
                customRules = prefs.customRules,
                learnedRules = prefs.learnedRules
            ) ?: return

            val now = System.currentTimeMillis()
            if (!AutoCaptureDeduplicator.tryAccept(parsed.type, parsed.amount, now)) {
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
                NotificationHelper.showAutoBookedWithUndoNotification(applicationContext, entity, txId)
                NotificationCaptureDiagnostics.record(
                    pkg = "$pkg(支付页)",
                    snippet = "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                    outcome = "支付页直读·已极速入账",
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
        private const val DEBOUNCE_MS = 380L
        private const val MAX_TREE_DEPTH = 14
        private const val MAX_CAPTURED_NODES = 120
    }
}
