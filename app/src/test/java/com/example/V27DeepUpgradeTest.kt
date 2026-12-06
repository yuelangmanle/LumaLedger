package com.example

import com.example.ai.ApilotAndroidBridge
import com.example.ai.OcrSpatialLine
import com.example.ai.ReceiptImagePreprocessor
import com.example.ai.ReceiptOcrTextParser
import com.example.auto.AutoCaptureDeduplicator
import com.example.auto.CustomGestureConfig
import com.example.auto.EdgeSide
import com.example.auto.GestureAction
import com.example.auto.GestureCaptureResultMode
import com.example.auto.GestureTrigger
import com.example.auto.PaymentScreenNodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests for LumaLedger v2.7.0 Deep Upgrade:
 * 1. Split-font amount stitching ("¥" + "38" + ".50" -> "¥38.50")
 * 2. Bill List multi-row template (WeChat / Alipay bill list without "实付")
 * 3. Thermal paper receipt template (tilted row, next-line total, ignoring "找零")
 * 4. Long-screenshot overlapping seam deduplication
 * 5. Honest low confidence (< 0.78f) on weak fallback receipts
 * 6. Apilot custom package candidate resolution
 * 7. Ball-free cross-app manual fallback capture (non-allowlisted app, privacy guard, 20s dedup)
 */
class V27DeepUpgradeTest {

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
    fun `mergeSplitAmountSpans stitches currency symbol integer and decimal boxes`() {
        val raw = listOf(
            box("¥", 390f, 440f, 425f, 495f),
            box("38", 430f, 420f, 515f, 498f),
            box(".50", 518f, 445f, 595f, 496f),
            box("-128", 740f, 820f, 835f, 865f),
            box(".00", 838f, 825f, 898f, 864f)
        )
        val merged = ReceiptOcrTextParser.mergeSplitAmountSpans(raw)
        assertTrue(
            "Expected stitched ¥38.50 in ${merged.map { it.text }}",
            merged.any { it.text == "¥38.50" }
        )
        assertTrue(
            "Expected stitched -128.00 in ${merged.map { it.text }}",
            merged.any { it.text == "-128.00" }
        )
    }

    @Test
    fun `extractFromSpatialLines parses multi-row WeChat bill list without actual paid keyword`() {
        val lines = listOf(
            box("账单", 480f, 160f, 600f, 210f),
            // Row 1
            box("瑞幸咖啡(国贸店)", 120f, 420f, 520f, 465f),
            box("-19.90", 860f, 422f, 1020f, 468f),
            box("今天 09:15", 120f, 472f, 340f, 504f),
            // Row 2
            box("滴滴出行", 120f, 620f, 350f, 665f),
            box("-34.50", 860f, 622f, 1020f, 668f),
            box("今天 18:40", 120f, 672f, 340f, 704f),
            // Row 3 (income)
            box("转账收款-来自小王", 120f, 820f, 560f, 865f),
            box("+200.00", 840f, 822f, 1020f, 868f),
            box("今天 20:10", 120f, 872f, 340f, 904f)
        )

        val (drafts, confidence) = ReceiptOcrTextParser.extractFromSpatialLines(lines)
        assertEquals("Should extract all 3 bill rows, got $drafts", 3, drafts.size)
        assertEquals(19.90, drafts[0].amount, 0.01)
        assertEquals("EXPENSE", drafts[0].type)
        assertEquals(34.50, drafts[1].amount, 0.01)
        assertEquals("EXPENSE", drafts[1].type)
        assertEquals(200.00, drafts[2].amount, 0.01)
        assertEquals("INCOME", drafts[2].type)
        assertTrue("Expected high confidence for bill list, got $confidence", confidence >= 0.85f)
    }

    @Test
    fun `extractFromSpatialLines parses thermal paper receipt with next-line total and ignores change`() {
        val lines = listOf(
            box("全家便利店 FamilyMart", 220f, 220f, 840f, 280f),
            box("单号: 20261206008812", 120f, 310f, 640f, 348f),
            box("三明治", 120f, 440f, 290f, 482f),
            box("12.50", 840f, 445f, 960f, 486f),
            box("拿铁咖啡", 120f, 510f, 320f, 552f),
            box("18.00", 840f, 514f, 960f, 555f),
            box("应收合计", 120f, 640f, 340f, 688f),
            box("¥30.50", 780f, 695f, 960f, 750f),
            box("现金实收", 120f, 780f, 320f, 822f),
            box("50.00", 840f, 782f, 960f, 824f),
            box("找零", 120f, 850f, 240f, 892f),
            box("19.50", 840f, 852f, 960f, 894f),
            box("谢谢惠顾", 400f, 980f, 680f, 1020f)
        )

        val (drafts, confidence) = ReceiptOcrTextParser.extractFromSpatialLines(lines)
        assertEquals(1, drafts.size)
        assertEquals("Should lock onto 应收合计 ¥30.50 instead of 50.00 or 19.50", 30.50, drafts.first().amount, 0.01)
        assertTrue("Confidence should be strong for thermal paper receipt, got $confidence", confidence >= 0.84f)
    }

    @Test
    fun `deduplicateStitchedLines drops overlapping seam duplicates from tiled long screenshots`() {
        val tile1Bottom = box("星巴克拿铁 -38.00", 120f, 1820f, 960f, 1870f, pageW = 1080f, pageH = 4200f)
        val tile2OverlapDup = box("星巴克拿铁 -38.00", 124f, 1826f, 958f, 1875f, pageW = 1080f, pageH = 4200f)
        val tile2Next = box("麦当劳早餐 -22.50", 120f, 2020f, 960f, 2070f, pageW = 1080f, pageH = 4200f)

        val deduped = ReceiptImagePreprocessor.deduplicateStitchedLines(
            listOf(tile1Bottom, tile2OverlapDup, tile2Next)
        )
        assertEquals(2, deduped.size)
        assertEquals("星巴克拿铁 -38.00", deduped[0].text)
        assertEquals("麦当劳早餐 -22.50", deduped[1].text)
    }

    @Test
    fun `weak unstructured receipt fallback reports honest low confidence below cloud threshold`() {
        val weakLines = listOf(
            box("某杂项单据", 120f, 380f, 400f, 420f),
            box("金额参考 45.60", 120f, 460f, 480f, 500f)
        )
        val (drafts, confidence) = ReceiptOcrTextParser.extractFromSpatialLines(weakLines)
        assertTrue("Fallback should still extract candidate amount", drafts.isNotEmpty())
        assertTrue(
            "Weak fallback confidence ($confidence) MUST stay below 0.78f so optional Cloud Vision fallback can engage",
            confidence < 0.78f
        )
    }

    @Test
    fun `ApilotAndroidBridge prepends custom package action candidates ahead of built-in defaults`() {
        val candidates = ApilotAndroidBridge.resolveActionCandidates(
            baseCandidates = ApilotAndroidBridge.PICK_ACTION_CANDIDATES,
            actionSuffix = "PICK_API_CONFIG",
            customPackageName = "io.custom.apilot.dev"
        )
        assertEquals("io.custom.apilot.dev.action.PICK_API_CONFIG", candidates.first())
        assertTrue(candidates.contains("com.apilot.action.PICK_API_CONFIG"))
    }

    @Test
    fun `PaymentScreenNodeParser user-triggered fallback captures non-allowlisted app and blocks password screens`() {
        // Non-allowlisted app (e.g., 盒马 / 铁路12306 / 小众外卖 App)
        val normalOrderNodes = listOf(
            box("盒马鲜生", 380f, 180f, 700f, 230f),
            box("支付成功", 400f, 340f, 680f, 395f),
            box("¥", 390f, 450f, 425f, 515f),
            box("86", 430f, 430f, 520f, 518f),
            box(".80", 522f, 456f, 610f, 516f),
            box("实付款", 140f, 640f, 280f, 680f),
            box("¥86.80", 820f, 640f, 960f, 680f)
        )
        val captured = PaymentScreenNodeParser.parseUserTriggeredScreen(
            packageName = "com.wudaokou.hippo",
            spatialLines = normalOrderNodes
        )
        assertNotNull("User-triggered fallback must work on non-allowlisted apps", captured)
        assertEquals(86.80, captured!!.first.amount, 0.01)

        // Password/OTP screen must ALWAYS be rejected even on manual trigger
        val otpNodes = listOf(
            box("请输入支付密码", 300f, 320f, 780f, 370f),
            box("¥86.80", 420f, 430f, 660f, 490f)
        )
        val blocked = PaymentScreenNodeParser.parseUserTriggeredScreen(
            packageName = "com.wudaokou.hippo",
            spatialLines = otpNodes
        )
        assertNull("Password/OTP screen must never be captured", blocked)

        // Shared 20s deduplicator prevents double booking between notification + manual gesture
        AutoCaptureDeduplicator.clearForTest()
        assertTrue(AutoCaptureDeduplicator.tryAccept("EXPENSE", 86.80, nowMillis = 1_000_000L))
        assertFalse(AutoCaptureDeduplicator.tryAccept("EXPENSE", 86.80, nowMillis = 1_012_000L))
        assertTrue(AutoCaptureDeduplicator.tryAccept("EXPENSE", 86.80, nowMillis = 1_025_000L))
    }

    @Test
    fun `CustomGestureConfig defaults enable ball-free edge strip and C-stroke fallback capture`() {
        val cfg = CustomGestureConfig()
        assertEquals(GestureAction.CAPTURE_CURRENT_SCREEN, cfg.actionFor(GestureTrigger.STROKE_C))
        assertEquals(EdgeSide.RIGHT, cfg.edgeSide)
        assertEquals(GestureCaptureResultMode.CONFIRM_CARD, cfg.captureResultMode)
    }
}
