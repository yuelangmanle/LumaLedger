package com.example

import com.example.ai.CustomLocalRule
import com.example.ai.DraftMatchOrigin
import com.example.ai.OcrSpatialLine
import com.example.ai.ReceiptOcrTextParser
import com.example.ai.RuleMatchMode
import com.example.auto.AutoCaptureDeduplicator
import com.example.auto.PaymentScreenNodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FastNonLlmEngineTest {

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

    // --- 1. 2D Spatial Layout OCR: WeChat Bill Detail Template ---

    @Test
    fun spatialOcr_parsesWeChatBillDetailWithHeroAmountKeyValuesAndStatusBarCrop() {
        val lines = listOf(
            // Phone status bar noise inside top 5% (must be cropped!)
            box("12:30", 40f, 30f, 160f, 70f),
            box("5G", 820f, 30f, 890f, 70f),
            box("88%", 920f, 30f, 1020f, 70f),
            // Page title
            box("账单详情", 420f, 150f, 660f, 200f),
            // Centered merchant right above big hero amount
            box("星巴克咖啡", 360f, 390f, 720f, 445f),
            // Giant centered bold amount (height = 110px vs median ~40px)
            box("-38.50", 330f, 480f, 750f, 590f),
            // Left-key / Right-value rows
            box("当前状态", 80f, 760f, 260f, 800f),
            box("支付成功", 760f, 760f, 980f, 800f),
            box("支付时间", 80f, 850f, 260f, 890f),
            box("2026-04-12 14:25", 640f, 850f, 980f, 890f),
            box("支付方式", 80f, 940f, 260f, 980f),
            box("招商银行储蓄卡(1234)", 560f, 940f, 980f, 980f),
            box("交易单号", 80f, 1030f, 260f, 1070f),
            box("42000021982026041299182311", 420f, 1030f, 980f, 1070f)
        )

        val result = ReceiptOcrTextParser.extractFromSpatialLines(lines)
        assertEquals(1, result.drafts.size)
        val draft = result.drafts.first()
        assertEquals("EXPENSE", draft.type)
        assertEquals(38.50, draft.amount, 0.01)
        assertEquals("星巴克咖啡", draft.note)
        assertEquals("drink", draft.categoryId)
        assertEquals("储蓄卡", draft.accountHint)
        assertTrue(result.confidence >= 0.94f)
        assertNotNull(draft.timestampMillis)
        val cal = Calendar.getInstance().apply { timeInMillis = draft.timestampMillis!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.APRIL, cal.get(Calendar.MONTH))
        assertEquals(12, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(14, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(25, cal.get(Calendar.MINUTE))
    }

    // --- 2. 2D Spatial Layout OCR: Multi-Order E-Commerce Y-Band Clustering ---

    @Test
    fun spatialOcr_clustersMultiOrderEcommerceScreenshotAndIgnoresStrikethroughOriginalPrices() {
        val lines = listOf(
            // Order 1 card (Y: 260..680)
            box("豫农生鲜食品 >", 60f, 280f, 420f, 325f),
            box("农家鲜甜糯玉米 5斤装", 260f, 360f, 760f, 405f),
            box("原价 ¥29.90", 810f, 360f, 1020f, 400f),
            box("官方立减 -¥14.00", 720f, 450f, 1020f, 490f),
            // Split left anchor + right amount on the same logical Y-row!
            box("实付款", 620f, 560f, 760f, 605f),
            box("¥15.90", 840f, 558f, 1020f, 608f),

            // Order 2 card (Y: 820..1240)
            box("霸王茶姬旗舰店 >", 60f, 840f, 460f, 885f),
            box("伯牙绝弦双杯券", 260f, 920f, 660f, 965f),
            box("原价 ¥48.00", 810f, 920f, 1020f, 960f),
            box("实付:", 650f, 1090f, 760f, 1135f),
            box("¥32.00", 840f, 1088f, 1020f, 1138f)
        )

        val result = ReceiptOcrTextParser.extractFromSpatialLines(lines)
        assertEquals(2, result.drafts.size)

        assertEquals(15.90, result.drafts[0].amount, 0.01)
        assertTrue(result.drafts[0].note.contains("豫农生鲜食品"))

        assertEquals(32.00, result.drafts[1].amount, 0.01)
        assertTrue(result.drafts[1].note.contains("霸王茶姬"))
        assertEquals("drink", result.drafts[1].categoryId)
    }

    // --- 3. 2D Spatial Layout OCR: Alipay Income & Custom Rule Integration ---

    @Test
    fun spatialOcr_recognizesIncomeBillAndAppliesUserCustomRule() {
        val customRule = CustomLocalRule(
            id = "r_studio",
            name = "设计私单收入",
            priority = 200,
            matchMode = RuleMatchMode.ANY_KEYWORD,
            keywords = listOf("星辰设计工作室"),
            targetType = "INCOME",
            targetCategoryId = "part_time",
            autoTags = listOf("副业", "设计")
        )
        val lines = listOf(
            box("账单详情", 420f, 150f, 660f, 200f),
            box("星辰设计工作室", 320f, 380f, 760f, 435f),
            box("+680.00", 310f, 470f, 770f, 585f),
            box("收款成功", 430f, 620f, 650f, 665f),
            box("支付宝", 780f, 840f, 980f, 880f)
        )

        val result = ReceiptOcrTextParser.extractFromSpatialLines(lines, customRules = listOf(customRule))
        assertEquals(1, result.drafts.size)
        val d = result.drafts.first()
        assertEquals("INCOME", d.type)
        assertEquals(680.0, d.amount, 0.01)
        assertEquals("part_time", d.categoryId)
        assertEquals(DraftMatchOrigin.CUSTOM_RULE, d.matchOrigin)
        assertTrue(d.tags.contains("副业"))
    }

    // --- 4. Accessibility Payment-Page Node Parser ---

    @Test
    fun accessibilityNodeParser_capturesPaymentSuccessPagesAndRejectsChatOrPasswordScreens() {
        // Valid WeChat payment success screen with split currency node ["¥", "19.90"]
        val wechatPay = PaymentScreenNodeParser.parsePaymentScreen(
            packageName = "com.tencent.mm",
            nodeTexts = listOf("微信支付", "支付成功", "瑞幸咖啡", "¥", "19.90", "支付方式", "零钱", "完成")
        )
        assertNotNull(wechatPay)
        assertEquals("EXPENSE", wechatPay!!.type)
        assertEquals(19.90, wechatPay.amount, 0.01)
        assertEquals("瑞幸咖啡", wechatPay.merchant)
        assertEquals("drink", wechatPay.categoryId)
        assertEquals("微信", wechatPay.accountHint)
        assertEquals("微信·支付页", wechatPay.sourceApp)

        // Valid Alipay bill detail with custom rule
        val gymRule = CustomLocalRule(
            id = "r_gym",
            name = "乐刻健身",
            priority = 180,
            keywords = listOf("乐刻运动"),
            targetType = "EXPENSE",
            targetCategoryId = "sport",
            autoTags = listOf("健身")
        )
        val alipay = PaymentScreenNodeParser.parsePaymentScreen(
            packageName = "com.eg.android.AlipayGphone",
            nodeTexts = listOf("付款成功", "乐刻运动", "-99.00", "付款方式", "花呗", "完成"),
            customRules = listOf(gymRule)
        )
        assertNotNull(alipay)
        assertEquals(99.0, alipay!!.amount, 0.01)
        assertEquals("sport", alipay.categoryId)
        assertEquals("支付宝", alipay.accountHint)
        assertTrue(alipay.tags.contains("健身"))

        // Reject WeChat chat window (must never trigger on chat text!)
        val wechatChat = PaymentScreenNodeParser.parsePaymentScreen(
            packageName = "com.tencent.mm",
            nodeTexts = listOf("张伟", "昨天支付成功花了200.00元", "按住说话", "发送消息")
        )
        assertNull(wechatChat)

        // Reject password / OTP prompt
        val pwdPrompt = PaymentScreenNodeParser.parsePaymentScreen(
            packageName = "com.eg.android.AlipayGphone",
            nodeTexts = listOf("输入支付密码", "支付成功", "¥500.00")
        )
        assertNull(pwdPrompt)

        // Reject non-allowlisted package
        val nonAllowlisted = PaymentScreenNodeParser.parsePaymentScreen(
            packageName = "com.random.game",
            nodeTexts = listOf("支付成功", "¥68.00", "游戏道具")
        )
        assertNull(nonAllowlisted)
    }

    // --- 5. Cross-Channel 20s Deduplicator ---

    @Test
    fun autoCaptureDeduplicator_preventsDuplicateWithinWindowAndAllowsDistinctOrExpired() {
        AutoCaptureDeduplicator.clearForTest()

        // T=1000ms: Accessibility captures WeChat payment ¥38.50 -> accepted
        assertTrue(AutoCaptureDeduplicator.tryAccept("EXPENSE", 38.50, nowMillis = 1_000L))
        // T=4000ms: Notification arrives for the same ¥38.50 -> deduplicated!
        assertFalse(AutoCaptureDeduplicator.tryAccept("EXPENSE", 38.50, nowMillis = 4_000L))
        // T=5000ms: Distinct amount ¥12.00 -> accepted!
        assertTrue(AutoCaptureDeduplicator.tryAccept("EXPENSE", 12.00, nowMillis = 5_000L))
        // T=6000ms: Different direction INCOME ¥38.50 -> accepted!
        assertTrue(AutoCaptureDeduplicator.tryAccept("INCOME", 38.50, nowMillis = 6_000L))
        // T=22000ms: Past 20s window -> same EXPENSE ¥38.50 accepted again!
        assertTrue(AutoCaptureDeduplicator.tryAccept("EXPENSE", 38.50, nowMillis = 22_000L))
    }
}
