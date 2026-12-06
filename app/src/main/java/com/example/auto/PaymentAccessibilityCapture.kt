package com.example.auto

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.KeyEvent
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
        "对此订单有疑惑", "常见问题", "联系客服", "再来一单", "评价", "去评价", "记一笔"
    )

    fun isAllowlistedPackage(packageName: String): Boolean = packageName in ALLOWED_PACKAGES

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
        val topDraft = spatialResult.drafts.firstOrNull() ?: return null
        if (topDraft.amount <= 0.0 || topDraft.amount > 500_000.0) return null

        val sourceLabel = sourceAppLabel(packageName).ifBlank { "当前页面" }
        val account = topDraft.accountHint.ifBlank { defaultAccountForPackage(packageName) }
        val record = ParsedNotificationRecord(
            sourceApp = "$sourceLabel·手势补记",
            accountHint = account,
            merchant = topDraft.note.ifBlank { "${sourceLabel}消费" },
            amount = topDraft.amount,
            type = topDraft.type,
            categoryId = topDraft.categoryId,
            rawText = joined.take(180),
            tags = topDraft.tags
        )
        return record to spatialResult.confidence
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

    // Mode 2: Hardware volume key trigger state (zero interference with normal single volume presses)
    private var lastVolDownTapMs: Long = 0L
    private var lastVolUpTapMs: Long = 0L
    private var lastVolTriggerFiredMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstanceRef = java.lang.ref.WeakReference(this)
        NotificationCaptureDiagnostics.setAccessibilityBound(true)
        Log.i(TAG, "PaymentAccessibilityService connected")

        val overlay = CrossAppEdgeOverlayManager(
            context = this,
            onSwipeOpenPad = { launchCrossAppGesturePad() },
            onDirectCapture = { triggerManualFallbackCapture() }
        )
        edgeOverlayManager = overlay

        // Live-observe user preferences so edge strip / corner hotzone / shield changes apply immediately
        val store = LocalSecureStore(applicationContext)
        prefsObserverJob?.cancel()
        prefsObserverJob = serviceScope.launch {
            var isFirst = true
            store.preferencesFlow.collect { prefs ->
                val prev = latestGestureConfig
                latestGestureConfig = prefs.gestureConfig
                val movedHotzone = !isFirst && (
                    prev.edgeSide != prefs.gestureConfig.edgeSide ||
                        prev.edgeVerticalFraction != prefs.gestureConfig.edgeVerticalFraction ||
                        prev.edgeHeightDp != prefs.gestureConfig.edgeHeightDp ||
                        prev.cornerHotzoneMode != prefs.gestureConfig.cornerHotzoneMode
                    )
                isFirst = false
                overlay.updateConfig(prefs.gestureConfig, showBriefCalibrationPulse = movedHotzone)
                updateEdgeVisibilityForPackage(latestForegroundPackage)
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null || event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
            return super.onKeyEvent(event)
        }
        val mode = latestGestureConfig.volumeKeyTriggerMode
        if (mode == VolumeKeyTriggerMode.OFF) return false

        val pkg = latestForegroundPackage
        if (pkg == applicationContext.packageName || GestureAppShield.isPackageBlocked(pkg, latestGestureConfig)) {
            return false
        }

        val now = System.currentTimeMillis()
        if (now - lastVolTriggerFiredMs < 1_500L) return false

        when (mode) {
            VolumeKeyTriggerMode.DOUBLE_PRESS_DOWN -> {
                if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    if (now - lastVolDownTapMs in 45L..380L) {
                        lastVolDownTapMs = 0L
                        lastVolTriggerFiredMs = now
                        triggerManualFallbackCapture(delayMs = 60L)
                        return true // Consume only the second press of the double-tap
                    }
                    lastVolDownTapMs = now
                }
            }

            VolumeKeyTriggerMode.VOLUME_CHORD -> {
                if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    if (now - lastVolUpTapMs in 0L..220L) {
                        lastVolUpTapMs = 0L
                        lastVolDownTapMs = 0L
                        lastVolTriggerFiredMs = now
                        triggerManualFallbackCapture(delayMs = 60L)
                        return true
                    }
                    lastVolDownTapMs = now
                } else if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    if (now - lastVolDownTapMs in 0L..220L) {
                        lastVolUpTapMs = 0L
                        lastVolDownTapMs = 0L
                        lastVolTriggerFiredMs = now
                        triggerManualFallbackCapture(delayMs = 60L)
                        return true
                    }
                    lastVolUpTapMs = now
                }
            }

            VolumeKeyTriggerMode.OFF -> Unit
        }
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val type = event.eventType

        // Track foreground app changes for Game/Video Shield & hiding edge strip inside LumaLedger
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != "android" && pkg != "com.android.systemui") {
            latestForegroundPackage = pkg
            updateEdgeVisibilityForPackage(pkg)
        }

        // Passive auto-capture stays STRICTLY scoped to the allowlisted payment & e-commerce apps!
        if (!PaymentScreenNodeParser.isAllowlistedPackage(pkg)) return
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        // Debounce rapid layout updates during payment animation
        pendingCaptureJob?.cancel()
        pendingCaptureJob = serviceScope.launch {
            delay(DEBOUNCE_MS)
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
        pendingCaptureJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstanceRef?.get() === this) {
            activeInstanceRef = null
        }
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
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(GestureOverlayActivity.EXTRA_SOURCE_PACKAGE, latestForegroundPackage)
        }
        runCatching { startActivity(intent) }
    }

    /**
     * Two-stage user-triggered fallback capture:
     * Stage 1 (~5ms): Walk active window accessibility tree with screen 2D bounds -> 2D spatial layout parser.
     * Stage 2 (~150ms, Android 11+): If Stage 1 misses or has low confidence (Mini-Program / WebView / Canvas),
     *         call `AccessibilityService.takeScreenshot()` in memory (zero gallery writes!) -> enhanced 2D OCR.
     */
    fun triggerManualFallbackCapture(delayMs: Long = 0L) {
        serviceScope.launch {
            if (delayMs > 0L) delay(delayMs)
            try {
                val store = LocalSecureStore(applicationContext)
                val prefs = store.getPreferencesOnce()
                val fgPkg = latestForegroundPackage.ifBlank {
                    runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull().orEmpty()
                }

                // Stage 1: Spatial accessibility node tree (5ms, zero screenshot!)
                val spatialNodes = collectSpatialNodesSafely()
                val stage1 = PaymentScreenNodeParser.parseUserTriggeredScreen(
                    packageName = fgPkg,
                    spatialLines = spatialNodes,
                    customRules = prefs.customRules,
                    learnedRules = prefs.learnedRules
                )

                var bestRecord: ParsedNotificationRecord? = stage1?.first
                var bestConfidence: Float = stage1?.second ?: 0f
                var stageLabel = "控件树直读"

                // Stage 2: Android 11+ in-memory silent screenshot OCR fallback when tree missed (WebView/MiniProgram/Canvas)
                if ((bestRecord == null || bestConfidence < 0.78f) &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                ) {
                    edgeOverlayManager?.setTemporarilyHidden(true)
                    delay(70L)
                    val bmp = captureScreenBitmapApi30()
                    updateEdgeVisibilityForPackage(fgPkg)

                    if (bmp != null) {
                        try {
                            val ocr = com.example.ai.OnDeviceReceiptOcrEngine.recognizeAndExtract(
                                bitmap = bmp,
                                captionHint = PaymentScreenNodeParser.sourceAppLabel(fgPkg),
                                learnedRules = prefs.learnedRules,
                                customRules = prefs.customRules
                            )
                            val topDraft = ocr.drafts.firstOrNull()
                            if (topDraft != null && topDraft.amount > 0.0 && (bestRecord == null || ocr.confidence > bestConfidence)) {
                                val srcName = PaymentScreenNodeParser.sourceAppLabel(fgPkg)
                                bestRecord = ParsedNotificationRecord(
                                    sourceApp = "$srcName·截屏补记",
                                    accountHint = topDraft.accountHint.ifBlank { PaymentScreenNodeParser.defaultAccountForPackage(fgPkg) },
                                    merchant = topDraft.note.ifBlank { "${srcName}消费" },
                                    amount = topDraft.amount,
                                    type = topDraft.type,
                                    categoryId = topDraft.categoryId,
                                    rawText = ocr.rawOcrText.take(180),
                                    tags = topDraft.tags
                                )
                                bestConfidence = ocr.confidence
                                stageLabel = "静默截屏 OCR"
                            }
                        } finally {
                            runCatching { if (!bmp.isRecycled) bmp.recycle() }
                        }
                    }
                }

                val matchedRaw = bestRecord
                if (matchedRaw == null) {
                    showBriefToast("当前页面未检测到明确实付金额，可手动打开光羽记一笔")
                    NotificationCaptureDiagnostics.record(
                        pkg = "$fgPkg(手势补记)",
                        snippet = "未识别到实付金额",
                        outcome = "两阶段扫描未命中",
                        matched = false
                    )
                    return@launch
                }

                // Fuse 90s e-commerce checkout context + bank-card funding channel if available
                val now = System.currentTimeMillis()
                val calibrated = calibrateRecordWithContext(matchedRaw, now)

                // Shared 20s cross-channel deduplication guard
                if (!AutoCaptureDeduplicator.tryAccept(calibrated.type, calibrated.amount, now)) {
                    showBriefToast("20 秒内已记过 ¥${String.format(Locale.US, "%.2f", calibrated.amount)}，已自动防重复")
                    return@launch
                }

                // If refund, preview best original expense match for the floating confirmation card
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
                    bookCapturedRecord(calibrated, calibrated.categoryId, stageLabel, silentWithUndo = true)
                } else {
                    edgeOverlayManager?.showFloatingConfirmCard(
                        record = calibrated,
                        stageLabel = stageLabel,
                        darkTheme = prefs.darkMode,
                        extraHint = extraHint,
                        onConfirm = { chosenCatId ->
                            serviceScope.launch {
                                bookCapturedRecord(calibrated, chosenCatId, stageLabel, silentWithUndo = false)
                            }
                        },
                        onDismiss = {}
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Manual fallback capture failed", e)
                showBriefToast("补记识别失败，请重试或手动记一笔")
            }
        }
    }

    private fun calibrateRecordWithContext(
        parsed: ParsedNotificationRecord,
        nowMs: Long
    ): ParsedNotificationRecord {
        var result = parsed
        val funding = FundingAccountResolver.extractFundingHint(parsed.rawText)
        if (!funding.isNullOrBlank()) {
            result = result.copy(accountHint = funding)
        }
        if (result.type == "EXPENSE") {
            val ctx = CheckoutContextCache.findAndConsumeMatch(
                amount = result.amount,
                merchantHint = result.merchant,
                rawText = result.rawText,
                nowMs = nowMs
            )
            if (ctx != null) {
                val (newNote, newCat) = CheckoutContextCache.enrichMerchantAndCategory(
                    baseMerchant = result.merchant,
                    baseCategoryId = result.categoryId,
                    type = result.type,
                    snapshot = ctx
                )
                result = result.copy(merchant = newNote, categoryId = newCat)
            }
        }
        return result
    }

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
        val txId = repo.bookAutoRecordDirectly(entity)
        if (silentWithUndo) {
            NotificationHelper.showAutoBookedWithUndoNotification(applicationContext, entity, txId)
        }
        val sign = if (parsed.type == "INCOME" || parsed.type == "REFUND") "+" else "-"
        showBriefToast("光羽已入账：$sign¥${String.format(Locale.US, "%.2f", parsed.amount)} · ${parsed.merchant}")
        NotificationCaptureDiagnostics.record(
            pkg = "手势补记($stageLabel)",
            snippet = "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
            outcome = if (silentWithUndo) "静默入账(可撤回)" else "悬浮确认卡入账",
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

            val parsedRaw = PaymentScreenNodeParser.parsePaymentScreen(
                packageName = pkg,
                nodeTexts = texts,
                customRules = prefs.customRules,
                learnedRules = prefs.learnedRules
            ) ?: return

            val now = System.currentTimeMillis()
            val parsed = calibrateRecordWithContext(parsedRaw, now)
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
        private const val MAX_CAPTURED_NODES = 140

        @Volatile
        private var activeInstanceRef: java.lang.ref.WeakReference<PaymentAccessibilityService>? = null

        fun isRunning(): Boolean = activeInstanceRef?.get() != null

        fun requestFallbackCaptureFromExternal(delayMs: Long = 260L): Boolean {
            val svc = activeInstanceRef?.get() ?: return false
            svc.triggerManualFallbackCapture(delayMs = delayMs)
            return true
        }
    }
}
