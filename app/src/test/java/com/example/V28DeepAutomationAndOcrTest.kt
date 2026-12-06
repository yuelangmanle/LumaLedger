package com.example

import com.example.ai.ApilotAndroidBridge
import com.example.ai.OcrSpatialLine
import com.example.ai.ReceiptOcrTextParser
import com.example.auto.CheckoutContextCache
import com.example.auto.FundingAccountResolver
import com.example.auto.RefundAutoMatcher
import com.example.data.AccountEntity
import com.example.data.TransactionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Pure JVM unit tests for LumaLedger v2.8.0:
 * 1. Apilot runtime-discovered Manifest `<intent-filter>` matching for `com.example.api_manager`
 * 2. Pinduoduo multi-order screenshot OCR: strict card boundary, status-bar `20:13` clock rejection,
 *    chrome/logistics stripping, refunded-order default uncheck, and ZERO cross-order `#咖啡` tag leakage
 * 3. Pinduoduo single `退款详情` OCR: dedicated Template R -> `type == "REFUND"`, product title, `orderNo`, explicit timestamp
 * 4. Cross-app e-commerce checkout context 90s TTL fusion & expiry
 * 5. Bank-card tail & channel alias account resolution (`FundingAccountResolver`)
 * 6. Smart refund-to-original-expense matching (`RefundAutoMatcher`) including partial & multi-account refunds
 */
class V28DeepAutomationAndOcrTest {

    private fun box(
        text: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        pageW: Float = 1080f,
        pageH: Float = 2400f
    ) = OcrSpatialLine(
        text = text,
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        pageWidth = pageW,
        pageHeight = pageH
    )

    @Test
    fun `ApilotAndroidBridge ranks discovered filters for com_example_api_manager accurately`() {
        val discovered = listOf(
            ApilotAndroidBridge.DiscoveredInteropFilter(
                packageName = "com.example.api_manager",
                activityName = "com.example.api_manager.ImportActivity",
                actions = listOf("com.example.api_manager.action.IMPORT_API_CONFIGS"),
                mimeTypes = listOf("application/json")
            ),
            ApilotAndroidBridge.DiscoveredInteropFilter(
                packageName = "com.example.api_manager",
                activityName = "com.example.api_manager.PickConfigActivity",
                actions = listOf("com.example.api_manager.action.PICK_API_CONFIG"),
                mimeTypes = listOf("application/json")
            ),
            ApilotAndroidBridge.DiscoveredInteropFilter(
                packageName = "com.example.api_manager",
                activityName = "com.example.api_manager.GatewayActivity",
                actions = listOf("com.example.api_manager.action.GRANT_GATEWAY"),
                schemes = listOf("apilot"),
                hosts = listOf("gateway")
            )
        )

        val pickRanked = ApilotAndroidBridge.matchDiscoveredFiltersForOperation(discovered, "PICK_API_CONFIG")
        assertTrue(pickRanked.isNotEmpty())
        assertEquals("com.example.api_manager.PickConfigActivity", pickRanked.first().activityName)

        val importRanked = ApilotAndroidBridge.matchDiscoveredFiltersForOperation(discovered, "IMPORT_API_CONFIGS")
        assertTrue(importRanked.isNotEmpty())
        assertEquals("com.example.api_manager.ImportActivity", importRanked.first().activityName)

        val candidates = ApilotAndroidBridge.resolveActionCandidates(
            baseCandidates = ApilotAndroidBridge.PICK_ACTION_CANDIDATES,
            actionSuffix = "PICK_API_CONFIG",
            customPackageName = "com.example.api_manager"
        )
        assertEquals("com.example.api_manager.action.PICK_API_CONFIG", candidates.first())
    }

    @Test
    fun `Pinduoduo multi-order screenshot filters refunded orders strips chrome and prevents cross-order tag leakage`() {
        val lines = listOf(
            // Phone status bar at top 2% (20:13 MUST NOT become order timestamp!)
            box("20:13", 48f, 42f, 160f, 82f),
            box("5G", 810f, 42f, 880f, 82f),
            box("84", 930f, 42f, 1005f, 82f),
            // Page top chrome & tabs
            box("我的订单", 430f, 150f, 650f, 198f),
            box("全部", 60f, 230f, 150f, 270f),
            box("待付款", 200f, 230f, 320f, 270f),
            box("待分享", 360f, 230f, 480f, 270f),
            box("待发货", 520f, 230f, 640f, 270f),
            box("待收货", 680f, 230f, 800f, 270f),
            box("评价", 860f, 230f, 960f, 270f),
            box("新人7折优惠券", 120f, 310f, 460f, 352f),

            // Order 1 (Refunded): 咖啡可乐 ¥6
            box("饮品优选旗舰店 >", 60f, 420f, 420f, 462f),
            box("退款成功", 840f, 420f, 1020f, 462f),
            box("现磨咖啡可乐 330ml*6罐", 260f, 500f, 820f, 546f),
            box("实付:", 760f, 610f, 860f, 650f),
            box("¥6", 880f, 608f, 990f, 652f),
            box("删除订单", 420f, 690f, 590f, 730f),
            box("售后详情", 620f, 690f, 790f, 730f),
            box("钱款去向", 820f, 690f, 990f, 730f),

            // Order 2 (Active Expense): 素萝卜丸子 ¥15.23 with logistics strip underneath
            box("家常美食小铺 >", 60f, 820f, 400f, 862f),
            box("待收货", 860f, 820f, 1020f, 862f),
            box("手工素萝卜丸子 500g装", 260f, 900f, 820f, 946f),
            box("5小时前 运输中 圆通快递", 100f, 980f, 720f, 1020f),
            box("实付:", 740f, 1060f, 840f, 1100f),
            box("¥15.23", 860f, 1058f, 1020f, 1102f),
            box("查看物流", 620f, 1140f, 790f, 1180f),
            box("确认收货", 820f, 1140f, 990f, 1180f),

            // Order 3 (Refunded): 香辣鱼豆腐 ¥15.23
            box("零食工坊店 >", 60f, 1280f, 360f, 1322f),
            box("退款成功", 840f, 1280f, 1020f, 1322f),
            box("香辣鱼豆腐独立小包装", 260f, 1360f, 780f, 1406f),
            box("实付:", 740f, 1470f, 840f, 1510f),
            box("¥15.23", 860f, 1468f, 1020f, 1512f)
        )

        val result = ReceiptOcrTextParser.extractFromSpatialLines(lines)
        assertEquals("Should segment all 3 order cards", 3, result.drafts.size)

        // Order 1: Refunded -> unchecked by default
        val order1 = result.drafts[0]
        assertEquals(6.0, order1.amount, 0.01)
        assertTrue("Order 1 must be flagged as refunded", order1.isRefundedOrder)
        assertFalse("Refunded Order 1 must NOT be selected by default", order1.selected)

        // Order 2: Active -> selected, clean title, ZERO #咖啡 leakage, ZERO logistics/coupon noise, NO status-bar clock timestamp
        val order2 = result.drafts[1]
        assertEquals(15.23, order2.amount, 0.01)
        assertFalse("Order 2 is active (待收货), not refunded", order2.isRefundedOrder)
        assertTrue("Active Order 2 must be selected", order2.selected)
        assertTrue("Order 2 title should contain 素萝卜丸子, got: ${order2.note}", order2.note.contains("素萝卜丸子"))
        assertFalse("Order 2 title must not contain logistics text", order2.note.contains("圆通") || order2.note.contains("运输中"))
        assertFalse("Order 2 title must not contain coupon chrome", order2.note.contains("优惠券") || order2.note.contains("我的订单"))
        assertFalse("Order 1 coffee tag MUST NOT leak into Order 2: ${order2.tags}", order2.tags.any { it.contains("咖啡") })
        assertNull("Phone status bar clock 20:13 MUST NOT become Order 2 timestamp", order2.timestampMillis)

        // Order 3: Refunded -> unchecked by default
        val order3 = result.drafts[2]
        assertEquals(15.23, order3.amount, 0.01)
        assertTrue("Order 3 must be flagged as refunded", order3.isRefundedOrder)
        assertFalse("Refunded Order 3 must NOT be selected by default", order3.selected)
    }

    @Test
    fun `Pinduoduo single refund detail screenshot hits Template R and extracts refund draft`() {
        val lines = listOf(
            box("20:14", 48f, 40f, 160f, 80f),
            box("退款详情", 420f, 150f, 660f, 200f),
            box("退款中", 80f, 270f, 240f, 325f),
            box("¥20.80", 80f, 345f, 310f, 420f),
            box("官方客服", 820f, 280f, 1000f, 320f),
            box("安井包心鱼卷 250g*2袋", 260f, 540f, 840f, 588f),
            box("退货退款", 260f, 610f, 430f, 648f),
            box("申请金额", 80f, 760f, 260f, 802f),
            box("¥20.80", 820f, 760f, 990f, 802f),
            box("订单编号", 80f, 850f, 260f, 892f),
            box("261205-1234567890", 560f, 850f, 990f, 892f),
            box("申请时间", 80f, 940f, 260f, 982f),
            box("2026-12-06 18:20", 620f, 940f, 990f, 982f),
            box("退款去向", 80f, 1030f, 260f, 1072f),
            box("招商银行储蓄卡(1234)", 560f, 1030f, 990f, 1072f)
        )

        val result = ReceiptOcrTextParser.extractFromSpatialLines(lines)
        assertEquals(1, result.drafts.size)
        val draft = result.drafts.first()
        assertEquals("REFUND", draft.type)
        assertEquals(20.80, draft.amount, 0.01)
        assertEquals("reimburse_in", draft.categoryId)
        assertTrue("Note should contain product title, got: ${draft.note}", draft.note.contains("安井包心鱼卷"))
        assertEquals("261205-1234567890", draft.orderNo)
        assertTrue("Account hint should carry bank card tail, got: ${draft.accountHint}", draft.accountHint.contains("1234"))
        assertNotNull("Explicit 申请时间 timestamp must be extracted", draft.timestampMillis)
        val cal = Calendar.getInstance().apply { timeInMillis = draft.timestampMillis!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(6, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(18, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(20, cal.get(Calendar.MINUTE))
    }

    @Test
    fun `CheckoutContextCache calibrates generic WeChat Pay merchant within 90s and expires after TTL`() {
        CheckoutContextCache.clearForTest()
        val baseTime = 1_700_000_000_000L

        val snap = CheckoutContextCache.recordFromScreen(
            packageName = "com.xunmeng.pinduoduo",
            lines = listOf(
                "确认订单",
                "飞利浦官方旗舰店",
                "飞利浦电动牙刷HX6730声波震动",
                "实付款 ¥199.00",
                "立即支付"
            ),
            nowMs = baseTime
        )
        assertNotNull("Checkout screen should be cached", snap)

        // Payment lands 18 seconds later on WeChat Pay with generic "拼多多平台商户"
        val matched = CheckoutContextCache.findAndConsumeMatch(
            amount = 199.0,
            merchantHint = "拼多多平台商户",
            rawText = "微信支付 付款成功 ¥199.00 拼多多平台商户",
            nowMs = baseTime + 18_000L
        )
        assertNotNull("Should match cached checkout context within 90s", matched)
        val (note, cat) = CheckoutContextCache.enrichMerchantAndCategory(
            baseMerchant = "拼多多平台商户",
            baseCategoryId = "shopping",
            type = "EXPENSE",
            snapshot = matched!!
        )
        assertTrue("Calibrated note should include product title, got: $note", note.contains("飞利浦电动牙刷"))
        assertTrue("Calibrated note should include platform, got: $note", note.contains("拼多多"))
        assertTrue("Category should remain valid", cat.isNotBlank())

        // Re-record and verify 90s expiry
        CheckoutContextCache.recordFromScreen(
            packageName = "com.xunmeng.pinduoduo",
            lines = listOf("确认订单", "运动跑步鞋男款透气减震", "实付 ¥269"),
            nowMs = baseTime
        )
        val expired = CheckoutContextCache.findAndConsumeMatch(
            amount = 269.0,
            merchantHint = "拼多多平台商户",
            nowMs = baseTime + CheckoutContextCache.TTL_MS + 1_000L
        )
        assertNull("Snapshot older than 90s TTL must expire", expired)
        CheckoutContextCache.clearForTest()
    }

    @Test
    fun `FundingAccountResolver matches custom bank account via tail alias before platform fallback`() {
        val accounts = listOf(
            AccountEntity(id = 1L, name = "微信零钱", type = "WECHAT", balance = 500.0, iconKey = "wechat", accentHex = 0xFF07C160),
            AccountEntity(id = 2L, name = "支付宝", type = "ALIPAY", balance = 800.0, iconKey = "alipay", accentHex = 0xFF1677FF),
            AccountEntity(id = 3L, name = "我的工资卡", type = "BANK", balance = 12000.0, iconKey = "bank", accentHex = 0xFF334155)
        )
        val bankAliases = mapOf(
            3L to listOf("1234", "招行", "招商银行")
        )

        val hint = FundingAccountResolver.extractFundingHint("付款方式 招商银行储蓄卡(1234) 微信支付")
        assertNotNull(hint)
        assertTrue(hint!!.contains("1234"))

        val resolved = FundingAccountResolver.resolveAccount(
            fundingHint = hint,
            platformFallback = "微信",
            accounts = accounts,
            bankAliases = bankAliases
        )
        assertNotNull(resolved)
        assertEquals("Must attribute to bound bank card instead of generic WeChat wallet", 3L, resolved!!.id)
    }

    @Test
    fun `RefundAutoMatcher ranks exact and partial refunds and respects remainingRefundable`() {
        val now = 1_733_500_000_000L
        val expExact = TransactionEntity(
            id = 101L,
            ledgerId = 1L,
            accountId = 1L,
            type = "EXPENSE",
            amountCny = 20.80,
            originalAmount = 20.80,
            categoryId = "food",
            note = "拼多多 · 安井包心鱼卷 250g 订单261205-1234567890",
            timestamp = now - 2 * 24 * 3600_000L,
            refundedAmountCny = 0.0
        )
        val expPartiallyRefunded = TransactionEntity(
            id = 102L,
            ledgerId = 1L,
            accountId = 2L,
            type = "EXPENSE",
            amountCny = 100.0,
            originalAmount = 100.0,
            categoryId = "shopping",
            note = "拼多多 · 运动鞋",
            timestamp = now - 1 * 24 * 3600_000L,
            refundedAmountCny = 60.0 // Only ¥40 remaining refundable
        )
        val expFullyRefunded = TransactionEntity(
            id = 103L,
            ledgerId = 1L,
            accountId = 1L,
            type = "EXPENSE",
            amountCny = 20.80,
            originalAmount = 20.80,
            categoryId = "food",
            note = "拼多多 · 安井包心鱼卷",
            timestamp = now - 3 * 24 * 3600_000L,
            refundedAmountCny = 20.80 // Already fully refunded -> must be excluded!
        )

        val exactCandidates = RefundAutoMatcher.findCandidates(
            refundAmount = 20.80,
            merchantOrNote = "安井包心鱼卷",
            orderNo = "261205-1234567890",
            refundTimestampMs = now,
            recentExpenses = listOf(expFullyRefunded, expPartiallyRefunded, expExact)
        )
        assertTrue(exactCandidates.isNotEmpty())
        assertEquals("Order number + exact match must rank #1", 101L, exactCandidates.first().expenseTx.id)
        assertFalse("Already fully refunded expense must be excluded", exactCandidates.any { it.expenseTx.id == 103L })

        // Partial refund of ¥40 against expPartiallyRefunded (¥100 - ¥60 already refunded) succeeds
        val partialCandidates = RefundAutoMatcher.findCandidates(
            refundAmount = 40.0,
            merchantOrNote = "运动鞋",
            refundTimestampMs = now,
            recentExpenses = listOf(expPartiallyRefunded)
        )
        assertEquals(1, partialCandidates.size)
        assertEquals(102L, partialCandidates.first().expenseTx.id)
        assertEquals(40.0, partialCandidates.first().remainingRefundable, 0.01)

        // Over-refund of ¥45 (> ¥40 remaining) must NOT match expPartiallyRefunded
        val overRefund = RefundAutoMatcher.findCandidates(
            refundAmount = 45.0,
            merchantOrNote = "运动鞋",
            refundTimestampMs = now,
            recentExpenses = listOf(expPartiallyRefunded)
        )
        assertTrue("Over-refund exceeding remainingRefundable must not match", overRefund.isEmpty())
    }
}
