package com.example.ai

import com.example.auto.CheckoutContextCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class V52SmartTagAndTitleTest {

    private fun timestampAt(hour: Int, minute: Int = 10): Long =
        Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 16, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun sentenceEntry_distillsConciseTitleAndRichPlatformItemTags() {
        val tsEvening = timestampAt(18, 8)
        val pddDrafts = LocalNlpParser.parseBatchParagraph(
            rawInput = "拼多多用微信支付买了双棉鞋，11.95 元。",
            nowMillis = tsEvening
        )
        assertEquals(1, pddDrafts.size)
        val pdd = pddDrafts.first()
        assertEquals(11.95, pdd.amount, 0.001)
        assertEquals("棉鞋", pdd.note)
        assertEquals("clothes", pdd.categoryId)
        assertTrue("Expected accountHint to bind WeChat, got: ${pdd.accountHint}", pdd.accountHint.contains("微信"))
        assertTrue("Expected #拼多多 tag, got: ${pdd.tags}", "拼多多" in pdd.tags)
        assertTrue("Expected #网购 tag, got: ${pdd.tags}", "网购" in pdd.tags)
        assertTrue("Expected #服饰 tag, got: ${pdd.tags}", "服饰" in pdd.tags)

        val meituanDinnerDrafts = LocalNlpParser.parseBatchParagraph(
            rawInput = "美团月付 23 块钱买了晚饭。",
            nowMillis = tsEvening
        )
        assertEquals(1, meituanDinnerDrafts.size)
        val dinner = meituanDinnerDrafts.first()
        assertEquals(23.0, dinner.amount, 0.001)
        assertEquals("晚饭", dinner.note)
        assertEquals("food", dinner.categoryId)
        assertTrue("Expected #美团 tag, got: ${dinner.tags}", "美团" in dinner.tags)
        assertTrue("Expected #晚餐 tag, got: ${dinner.tags}", "晚餐" in dinner.tags)

        val groceryDrafts = LocalNlpParser.parseBatchParagraph(
            rawInput = "刚才去菜市场买菜花了35",
            nowMillis = tsEvening
        )
        assertEquals(1, groceryDrafts.size)
        val grocery = groceryDrafts.first()
        assertEquals(35.0, grocery.amount, 0.001)
        assertTrue("Expected concise grocery title, got: ${grocery.note}", grocery.note.length <= 6 && grocery.note.contains("买菜"))
        assertTrue("Expected #买菜 tag, got: ${grocery.tags}", "买菜" in grocery.tags)
    }

    @Test
    fun sentenceEntry_foodAlwaysGetsTimeBasedMealTagEvenWithoutExplicitMealWord() {
        val morningDraft = LocalNlpParser.parseBatchParagraph("吃了碗牛肉面 18", nowMillis = timestampAt(8, 15)).first()
        assertEquals("food", morningDraft.categoryId)
        assertTrue("Expected #早餐 at 08:15, got: ${morningDraft.tags}", "早餐" in morningDraft.tags)

        val noonDraft = LocalNlpParser.parseBatchParagraph("黄焖鸡米饭26元", nowMillis = timestampAt(12, 20)).first()
        assertEquals("food", noonDraft.categoryId)
        assertTrue("Expected #午餐 at 12:20, got: ${noonDraft.tags}", "午餐" in noonDraft.tags)

        val eveningDraft = LocalNlpParser.parseBatchParagraph("麻辣香锅38块", nowMillis = timestampAt(18, 30)).first()
        assertEquals("food", eveningDraft.categoryId)
        assertTrue("Expected #晚餐 at 18:30, got: ${eveningDraft.tags}", "晚餐" in eveningDraft.tags)
    }

    @Test
    fun distillConciseTitle_preservesRealMerchantNamesVerbatim() {
        assertEquals("香满堂麻辣香锅", LocalNlpParser.distillConciseTitle("香满堂麻辣香锅", "餐饮"))
        assertEquals("瑞幸咖啡生椰拿铁", LocalNlpParser.distillConciseTitle("瑞幸咖啡生椰拿铁", "咖啡"))
        assertEquals("棉鞋", LocalNlpParser.distillConciseTitle("拼多多用微信支付买了双棉鞋", "服饰", matchedAccountName = "微信"))
        assertEquals("晚饭", LocalNlpParser.distillConciseTitle("美团月付买了晚饭", "餐饮"))
    }

    @Test
    fun userLearningEngine_blocksGenericPaymentTermsFromPollutingCategories() {
        assertFalse(UserLearningEngine.isLearnablePattern("支付"))
        assertFalse(UserLearningEngine.isLearnablePattern("微信支付"))
        assertFalse(UserLearningEngine.isLearnablePattern("支付宝"))
        assertFalse(UserLearningEngine.isLearnablePattern("拼多多"))
        assertFalse(UserLearningEngine.isLearnablePattern("晚饭"))
        assertTrue(UserLearningEngine.isLearnablePattern("香满堂麻辣香锅"))
        assertEquals("", UserLearningEngine.extractPatternKey("微信支付"))

        // Even if an old polluted rule exists in memory or JSON, it must never hijack PDD cotton shoes -> laundry
        val pollutedRule = LearnedCorrectionRule(
            pattern = "支付",
            preferredType = "EXPENSE",
            preferredCategoryId = "laundry",
            preferredAccountHint = "微信",
            hitCount = 12
        )
        val parsed = LocalNlpParser.parseBatchParagraph(
            rawInput = "拼多多用微信支付买了双棉鞋，11.95 元。",
            learnedRules = listOf(pollutedRule),
            nowMillis = timestampAt(18, 5)
        ).first()
        assertEquals("clothes", parsed.categoryId)
        assertEquals("棉鞋", parsed.note)

        val afterGeneric = UserLearningEngine.upsertRule(
            existing = emptyList(),
            sourceText = "微信支付",
            correctedType = "EXPENSE",
            correctedCategoryId = "laundry",
            correctedAccountHint = "微信"
        )
        assertTrue("Generic payment phrase must not be saved as a learned rule", afterGeneric.isEmpty())

        val afterMerchant = UserLearningEngine.upsertRule(
            existing = afterGeneric,
            sourceText = "香满堂麻辣香锅",
            correctedType = "EXPENSE",
            correctedCategoryId = "food",
            correctedAccountHint = "美团",
            correctedTags = listOf("晚餐", "麻辣香锅")
        )
        assertEquals(1, afterMerchant.size)
        assertTrue(afterMerchant.first().pattern.contains("香满堂"))
    }

    @Test
    fun activeCaptureCalibration_addsEveningMealTagAndOriginPlatformTags() {
        CheckoutContextCache.clearForTest()
        val t1810 = timestampAt(18, 10)

        // Scenario 1: Active capture inside Meituan Takeout at 18:10 (like the user's screenshot!)
        val meituanParsed = ParsedNotificationRecord(
            sourceApp = "云端视觉识别",
            merchant = "香满堂麻辣香锅",
            amount = 23.02,
            type = "EXPENSE",
            categoryId = "food",
            accountHint = "美团",
            rawText = "美团外卖 香满堂麻辣香锅 实付 23.02",
            tags = listOf("外卖", "麻辣香锅")
        )
        val meituanCalibrated = CheckoutContextCache.calibrateCapturedRecord(
            parsed = meituanParsed,
            nowMs = t1810,
            sourcePackage = "com.sankuai.meituan.takeoutnew"
        )
        assertEquals("food", meituanCalibrated.categoryId)
        assertTrue("Expected #晚餐 on 18:10 Meituan food capture, got: ${meituanCalibrated.tags}", "晚餐" in meituanCalibrated.tags)
        assertTrue("Expected #美团 origin tag, got: ${meituanCalibrated.tags}", "美团" in meituanCalibrated.tags)
        assertTrue("Expected #外卖 preserved, got: ${meituanCalibrated.tags}", "外卖" in meituanCalibrated.tags)
        assertTrue("Expected #麻辣香锅 preserved, got: ${meituanCalibrated.tags}", "麻辣香锅" in meituanCalibrated.tags)

        // Scenario 2: User browsed Pinduoduo -> jumped to WeChat Pay -> WeChat notification arrives 15s later
        CheckoutContextCache.clearForTest()
        CheckoutContextCache.recordRecentOriginApp("com.xunmeng.pinduoduo", nowMs = t1810 - 15_000L)
        val wechatNotify = ParsedNotificationRecord(
            sourceApp = "微信支付",
            merchant = "微信支付",
            amount = 19.25,
            type = "EXPENSE",
            categoryId = "other_exp",
            accountHint = "微信",
            rawText = "微信支付：已支付¥19.25"
        )
        val pddCalibrated = CheckoutContextCache.calibrateCapturedRecord(
            parsed = wechatNotify,
            nowMs = t1810,
            sourcePackage = "com.tencent.mm"
        )
        assertEquals("微信", pddCalibrated.accountHint)
        assertEquals("shopping", pddCalibrated.categoryId)
        assertTrue("Expected #拼多多 tag from recent origin app, got: ${pddCalibrated.tags}", "拼多多" in pddCalibrated.tags)
        assertTrue("Expected #网购 tag, got: ${pddCalibrated.tags}", "网购" in pddCalibrated.tags)
        assertTrue("Expected #购物 tag, got: ${pddCalibrated.tags}", "购物" in pddCalibrated.tags)
    }
}
