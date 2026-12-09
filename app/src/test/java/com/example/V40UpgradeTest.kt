package com.example

import com.example.ai.LocalNlpParser
import com.example.ai.LocalRuleEngine
import com.example.ai.PpOcrMathUtils
import com.example.ai.ReceiptOcrTextParser
import com.example.auto.AutoCaptureDeduplicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Pure-JVM verification suite for v4.0.0 (Build 17) cross-generational upgrades:
 * 1. PpOcrMathUtils zero-division LUT accuracy, tensor fill, 64-bit FNV-1a fingerprint, and status-bar pruning.
 * 2. ReceiptOcrTextParser complex scenes (delivery, ride-hailing, foreign currencies, mixed discount+actual-paid rows).
 * 3. LocalNlpParser & LocalRuleEngine compound splitting, inline math, bank SMS balance stripping, and LRU trace cache.
 * 4. AutoCaptureDeduplicator merchant-aware same-channel vs strict cross-channel deduplication.
 */
class V40UpgradeTest {

    @Test
    fun ppOcrMathUtils_lutExactness_tensorFill_fingerprint_andStatusBarPruning() {
        // 1. Verify all 256 LUT entries match exact float normalization within 1e-5f
        for (v in 0..255) {
            val expectedB = ((v / 255f) - 0.485f) / 0.229f
            val expectedG = ((v / 255f) - 0.456f) / 0.224f
            val expectedR = ((v / 255f) - 0.406f) / 0.225f
            val expectedRec = ((v / 255f) - 0.5f) / 0.5f
            assertTrue("DET_LUT_B[$v] mismatch", abs(PpOcrMathUtils.DET_LUT_B[v] - expectedB) < 1e-5f)
            assertTrue("DET_LUT_G[$v] mismatch", abs(PpOcrMathUtils.DET_LUT_G[v] - expectedG) < 1e-5f)
            assertTrue("DET_LUT_R[$v] mismatch", abs(PpOcrMathUtils.DET_LUT_R[v] - expectedR) < 1e-5f)
            assertTrue("REC_LUT[$v] mismatch", abs(PpOcrMathUtils.REC_LUT[v] - expectedRec) < 1e-5f)
        }

        // 2. Verify fillDbNetInputTensor CHW BGR layout
        // Pixel 0: R=0x10 (16), G=0x80 (128), B=0xF0 (240)
        val px0 = (0xFF shl 24) or (0x10 shl 16) or (0x80 shl 8) or 0xF0
        val px1 = (0xFF shl 24) or (0xFF shl 16) or (0x00 shl 8) or 0x7F
        val detDst = FloatArray(3 * 2)
        PpOcrMathUtils.fillDbNetInputTensor(intArrayOf(px0, px1), detDst, plane = 2)
        assertEquals(PpOcrMathUtils.DET_LUT_B[0xF0], detDst[0], 1e-6f)
        assertEquals(PpOcrMathUtils.DET_LUT_B[0x7F], detDst[1], 1e-6f)
        assertEquals(PpOcrMathUtils.DET_LUT_G[0x80], detDst[2], 1e-6f)
        assertEquals(PpOcrMathUtils.DET_LUT_G[0x00], detDst[3], 1e-6f)
        assertEquals(PpOcrMathUtils.DET_LUT_R[0x10], detDst[4], 1e-6f)
        assertEquals(PpOcrMathUtils.DET_LUT_R[0xFF], detDst[5], 1e-6f)

        // 3. Verify fillSvtrBatchSample layout & zero-padding outside cropW
        val recDst = FloatArray(3 * 2 * 4) // cropH=2, maxW=4
        PpOcrMathUtils.fillSvtrBatchSample(
            cropPixels = intArrayOf(px0, px1, px1, px0),
            cropW = 2,
            cropH = 2,
            maxW = 4,
            dst = recDst,
            batchOffset = 0
        )
        assertEquals(PpOcrMathUtils.REC_LUT[0xF0], recDst[0], 1e-6f)
        assertEquals(PpOcrMathUtils.REC_LUT[0x7F], recDst[1], 1e-6f)
        assertEquals(0f, recDst[2], 1e-6f) // padded right area remains 0f
        assertEquals(PpOcrMathUtils.REC_LUT[0x80], recDst[8], 1e-6f) // G plane row 0 col 0
        assertEquals(PpOcrMathUtils.REC_LUT[0x10], recDst[16], 1e-6f) // R plane row 0 col 0

        // 4. Verify 64-bit FNV-1a image fingerprint determinism & collision sensitivity
        val fpA = PpOcrMathUtils.computeFastImageFingerprint(1080, 2400, intArrayOf(px0, px1, px0))
        val fpA2 = PpOcrMathUtils.computeFastImageFingerprint(1080, 2400, intArrayOf(px0, px1, px0))
        val fpB = PpOcrMathUtils.computeFastImageFingerprint(1080, 2400, intArrayOf(px0, px1, px1))
        val fpC = PpOcrMathUtils.computeFastImageFingerprint(1080, 2399, intArrayOf(px0, px1, px0))
        assertEquals(fpA, fpA2)
        assertNotEquals(fpA, fpB)
        assertNotEquals(fpA, fpC)

        // 5. Verify status-bar pruning via minTopRatio in extractBoxesFromDbProbMap
        val mapW = 100
        val mapH = 100
        val prob = FloatArray(mapW * mapH)
        // Top status-bar blob at rows 1..3 (1%..3% height)
        for (y in 1..3) for (x in 10..25) prob[y * mapW + x] = 0.92f
        // Main body text blob at rows 30..36 (30%..36% height)
        for (y in 30..36) for (x in 20..65) prob[y * mapW + x] = 0.92f

        val allBoxes = PpOcrMathUtils.extractBoxesFromDbProbMap(
            probMap = prob,
            mapW = mapW,
            mapH = mapH,
            origW = 1000,
            origH = 2000,
            minTopRatio = 0f
        )
        val prunedBoxes = PpOcrMathUtils.extractBoxesFromDbProbMap(
            probMap = prob,
            mapW = mapW,
            mapH = mapH,
            origW = 1000,
            origH = 2000,
            minTopRatio = 0.05f
        )
        assertEquals("Without pruning both status-bar and body boxes exist", 2, allBoxes.size)
        assertEquals("With 5% top pruning only the body box survives", 1, prunedBoxes.size)
        assertTrue("Surviving box must be the main body box", prunedBoxes.first().top >= 400)
    }

    @Test
    fun receiptOcrTextParser_handlesDeliveryRideHailingForeignCurrenciesAndMixedRows() {
        // 1. Meituan / Ele.me delivery receipt: ignore packing/delivery/voucher fees, pick 订单实付
        val deliveryOcr = """
            美团外卖
            老乡鸡(软件园店)
            葱油鸡套餐 ¥32.00
            打包费 ¥2.00
            配送费 ¥4.50
            准时宝 ¥0.50
            神券满35减12 -¥12.00
            订单实付 ¥27.00
        """.trimIndent()
        val (deliveryDrafts, _) = ReceiptOcrTextParser.parseRecognizedReceiptText(deliveryOcr)
        assertTrue("Delivery receipt should parse at least 1 draft", deliveryDrafts.isNotEmpty())
        assertEquals(27.00, deliveryDrafts.first().amount, 0.001)
        assertEquals("CNY", deliveryDrafts.first().currencyCode)

        // 2. Didi / Amap ride-hailing: prefer 车费实付 over 预估车费
        val rideOcr = """
            滴滴出行
            行程里程 12.6公里
            预估车费 ¥42.00
            打车券抵扣 -¥6.50
            车费实付 ¥31.80
        """.trimIndent()
        val (rideDrafts, _) = ReceiptOcrTextParser.parseRecognizedReceiptText(rideOcr)
        assertTrue("Ride-hailing receipt should parse", rideDrafts.isNotEmpty())
        assertEquals(31.80, rideDrafts.first().amount, 0.001)

        // 3. Foreign currency receipts propagate exact currencyCode (USD / HKD / EUR)
        val (usdDrafts, _) = ReceiptOcrTextParser.parseRecognizedReceiptText(
            "Apple Store\nGRAND TOTAL $19.99"
        )
        assertTrue(usdDrafts.isNotEmpty())
        assertEquals(19.99, usdDrafts.first().amount, 0.001)
        assertEquals("USD", usdDrafts.first().currencyCode)

        val (hkdDrafts, _) = ReceiptOcrTextParser.parseRecognizedReceiptText(
            "Pacific Coffee\nTOTAL HK$45.00"
        )
        assertTrue(hkdDrafts.isNotEmpty())
        assertEquals(45.00, hkdDrafts.first().amount, 0.001)
        assertEquals("HKD", hkdDrafts.first().currencyCode)

        val (eurDrafts, _) = ReceiptOcrTextParser.parseRecognizedReceiptText(
            "Cafe Paris\nAMOUNT DUE €12.50"
        )
        assertTrue(eurDrafts.isNotEmpty())
        assertEquals(12.50, eurDrafts.first().amount, 0.001)
        assertEquals("EUR", eurDrafts.first().currencyCode)

        // 4. Mixed discount + actual-paid single line
        val (mixedDrafts, _) = ReceiptOcrTextParser.parseRecognizedReceiptText(
            "鹰金钱腊味旗舰店\n补贴后共优惠¥9.29  实付: ¥7.6"
        )
        assertTrue(mixedDrafts.isNotEmpty())
        assertEquals(7.60, mixedDrafts.first().amount, 0.001)
    }

    @Test
    fun localNlpAndRuleEngine_compoundSplitting_inlineMath_balanceStripping_andLruCache() {
        // 1. Compound multi-item clauses split into separate drafts
        val compound1 = LocalNlpParser.parseBatchParagraph("午饭25和奶茶15")
        assertEquals("Should split '午饭25和奶茶15' into 2 items", 2, compound1.size)
        assertEquals(25.0, compound1[0].amount, 0.001)
        assertEquals(15.0, compound1[1].amount, 0.001)

        val compound2 = LocalNlpParser.parseBatchParagraph("打车18+咖啡22")
        assertEquals("Should split '打车18+咖啡22' into 2 items", 2, compound2.size)
        assertEquals(18.0, compound2[0].amount, 0.001)
        assertEquals(22.0, compound2[1].amount, 0.001)

        // 2. Single-item inline math (addition, unit multiplication, net after discount)
        val inlineAdd = LocalNlpParser.parseBatchParagraph("打车12+15")
        assertEquals("Single-item '打车12+15' should stay 1 bill summing to 27", 1, inlineAdd.size)
        assertEquals(27.0, inlineAdd.first().amount, 0.001)

        val inlineMul = LocalNlpParser.parseBatchParagraph("买了3杯奶茶每杯18")
        assertEquals(1, inlineMul.size)
        assertEquals(54.0, inlineMul.first().amount, 0.001)

        val inlineDiscount1 = LocalNlpParser.parseBatchParagraph("原价50优惠8块")
        assertEquals(1, inlineDiscount1.size)
        assertEquals(42.0, inlineDiscount1.first().amount, 0.001)

        val inlineDiscount2 = LocalNlpParser.parseBatchParagraph("午饭35减5块券")
        assertEquals(1, inlineDiscount2.size)
        assertEquals(30.0, inlineDiscount2.first().amount, 0.001)

        // 3. Bank SMS balance & credit-limit stripping
        val bankSms = LocalNlpParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "招商银行交易提醒",
            content = "【招商银行】您尾号8821储蓄卡消费38.50元，可用余额12580.00元"
        )
        assertNotNull("Bank SMS must be parsed cleanly", bankSms)
        assertEquals(38.50, bankSms!!.amount, 0.001)
        assertEquals("EXPENSE", bankSms.type)

        // 4. Expanded payment verbs, refund, compensation & credit repayment
        val nfcNotif = LocalNlpParser.parsePaymentNotification(
            packageName = "com.mipay.wallet",
            title = "Apple Pay 免密支付",
            content = "Apple Pay 免密支付 28.00元 商户：全家便利店"
        )
        assertNotNull("Apple Pay / 免密支付 notification should parse", nfcNotif)
        assertEquals(28.0, nfcNotif!!.amount, 0.001)

        val creditRepay = LocalRuleEngine.evaluateWithTrace("招行卡给花呗还款2000")
        assertEquals(1, creditRepay.drafts.size)
        assertEquals("TRANSFER", creditRepay.drafts.first().type)
        assertEquals(2000.0, creditRepay.drafts.first().amount, 0.001)

        val refundDraft = LocalNlpParser.parseBatchParagraph("拼多多退了19.9")
        assertEquals(1, refundDraft.size)
        assertEquals("REFUND", refundDraft.first().type)
        assertEquals(19.9, refundDraft.first().amount, 0.001)

        val compDraft = LocalNlpParser.parseBatchParagraph("外卖超时赔付5元")
        assertEquals(1, compDraft.size)
        assertEquals("INCOME", compDraft.first().type)
        assertEquals(5.0, compDraft.first().amount, 0.001)

        // 5. LRU Trace cache consistency on repeated calls
        val trace1 = LocalRuleEngine.evaluateWithTrace("微信午饭32.5 #工作餐")
        val trace2 = LocalRuleEngine.evaluateWithTrace("微信午饭32.5 #工作餐")
        assertEquals(trace1.drafts.size, trace2.drafts.size)
        assertEquals(trace1.drafts.first().amount, trace2.drafts.first().amount, 0.001)
        assertEquals(trace1.drafts.first().categoryId, trace2.drafts.first().categoryId)
    }

    @Test
    fun autoCaptureDeduplicator_crossChannelStrict_sameChannelMerchantAware() {
        AutoCaptureDeduplicator.clearForTest()
        val t0 = 1_700_000_000_000L

        // 1. Cross-channel (Notification -> Accessibility) dedupes same (type, cents) even if merchant differs
        assertTrue(
            AutoCaptureDeduplicator.tryAccept(
                type = "EXPENSE",
                amount = 15.0,
                nowMillis = t0,
                merchant = "蜜雪冰城",
                channel = "NOTIFICATION"
            )
        )
        assertFalse(
            AutoCaptureDeduplicator.tryAccept(
                type = "EXPENSE",
                amount = 15.0,
                nowMillis = t0 + 3_000L,
                merchant = "蜜雪冰城(高新店)",
                channel = "ACCESSIBILITY"
            )
        )

        // 2. Same-channel allows two distinct specific merchants with the same amount within 20s
        assertTrue(
            "Same-channel distinct merchant '7-Eleven' must NOT be dropped after '蜜雪冰城'",
            AutoCaptureDeduplicator.tryAccept(
                type = "EXPENSE",
                amount = 15.0,
                nowMillis = t0 + 5_000L,
                merchant = "7-Eleven",
                channel = "NOTIFICATION"
            )
        )

        // 3. Same-channel same merchant still dedupes
        assertFalse(
            "Same-channel duplicate '7-Eleven' within window must be deduped",
            AutoCaptureDeduplicator.tryAccept(
                type = "EXPENSE",
                amount = 15.0,
                nowMillis = t0 + 8_000L,
                merchant = "7-Eleven",
                channel = "NOTIFICATION"
            )
        )
        AutoCaptureDeduplicator.clearForTest()
    }
}
