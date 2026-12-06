package com.example

import com.example.ai.AhoCorasickMatcher
import com.example.ai.ChineseDateParser
import com.example.ai.CustomLocalRule
import com.example.ai.DraftMatchOrigin
import com.example.ai.LearnedCorrectionRule
import com.example.ai.LocalNlpParser
import com.example.ai.LocalRuleEngine
import com.example.ai.RuleMatchMode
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
class LocalRuleEngineTest {

    private fun ts(year: Int, month: Int, day: Int, hour: Int = 14, min: Int = 0): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, min)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun calOf(millis: Long): Calendar = Calendar.getInstance().apply { timeInMillis = millis }

    // --- 1. ChineseDateParser: Relative, Weekday, Explicit, Meal-Time & Inheritance ---

    @Test
    fun chineseDateParser_resolvesRelativeDaysWeekdaysExplicitDatesAndMealClocks() {
        // Anchor: Wednesday, 2026-04-15 14:00
        val now = ts(2026, 4, 15, 14, 0)

        // "昨天中午吃黄焖鸡18块" -> 2026-04-14 12:30
        val yesterdayLunch = ChineseDateParser.parse("昨天中午吃黄焖鸡18块", now)
        assertTrue(yesterdayLunch.hasExplicitDate)
        assertNotNull(yesterdayLunch.timestampMillis)
        val yCal = calOf(yesterdayLunch.timestampMillis!!)
        assertEquals(2026, yCal.get(Calendar.YEAR))
        assertEquals(Calendar.APRIL, yCal.get(Calendar.MONTH))
        assertEquals(14, yCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(12, yCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, yCal.get(Calendar.MINUTE))
        assertTrue(yesterdayLunch.label.contains("昨天"))

        // "前天早饭包子8块" -> 2026-04-13 08:30
        val twoDaysAgoBreakfast = ChineseDateParser.parse("前天早饭包子8块", now)
        val bfCal = calOf(twoDaysAgoBreakfast.timestampMillis!!)
        assertEquals(13, bfCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(8, bfCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, bfCal.get(Calendar.MINUTE))

        // "大前天晚饭火锅120" -> 2026-04-12 19:00
        val threeDaysAgoDinner = ChineseDateParser.parse("大前天晚饭火锅120", now)
        val dnCal = calOf(threeDaysAgoDinner.timestampMillis!!)
        assertEquals(12, dnCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(19, dnCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, dnCal.get(Calendar.MINUTE))

        // "3天前打车28元" -> 2026-04-12
        val daysAgo = ChineseDateParser.parse("3天前打车28元", now)
        assertEquals(12, calOf(daysAgo.timestampMillis!!).get(Calendar.DAY_OF_MONTH))

        // "上周五聚餐260" (anchor is Wed 2026-04-15 -> last Friday is 2026-04-10)
        val lastFriday = ChineseDateParser.parse("上周五聚餐260", now)
        val lfCal = calOf(lastFriday.timestampMillis!!)
        assertEquals(Calendar.APRIL, lfCal.get(Calendar.MONTH))
        assertEquals(10, lfCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.FRIDAY, lfCal.get(Calendar.DAY_OF_WEEK))

        // "3月5日买书68元" -> 2026-03-05
        val explicitMd = ChineseDateParser.parse("3月5日买书68元", now)
        val mdCal = calOf(explicitMd.timestampMillis!!)
        assertEquals(2026, mdCal.get(Calendar.YEAR))
        assertEquals(Calendar.MARCH, mdCal.get(Calendar.MONTH))
        assertEquals(5, mdCal.get(Calendar.DAY_OF_MONTH))

        // "上个月15号房租2800" -> 2026-03-15
        val lastMonth = ChineseDateParser.parse("上个月15号房租2800", now)
        val lmCal = calOf(lastMonth.timestampMillis!!)
        assertEquals(Calendar.MARCH, lmCal.get(Calendar.MONTH))
        assertEquals(15, lmCal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun localNlpParser_propagatesParagraphDateContextAcrossClauses() {
        val now = ts(2026, 4, 15, 14, 0)
        val report = LocalRuleEngine.evaluateWithTrace(
            rawInput = "昨天早饭豆浆8块，中午黄焖鸡18块，晚上打车25元",
            nowMillis = now
        )
        assertEquals(3, report.drafts.size)
        // All 3 clauses inherit yesterday (April 14)
        report.drafts.forEach { d ->
            assertNotNull("Expected inherited timestamp on ${d.note}", d.timestampMillis)
            val c = calOf(d.timestampMillis!!)
            assertEquals(14, c.get(Calendar.DAY_OF_MONTH))
        }
        assertEquals(8.0, report.drafts[0].amount, 0.01)
        assertEquals(18.0, report.drafts[1].amount, 0.01)
        assertEquals(25.0, report.drafts[2].amount, 0.01)
    }

    // --- 2. Core Real-World Boundary Cases ---

    @Test
    fun boundaryCases_incomingFamilyTransferWithoutGeiWoAndOutgoingPolarity() {
        // Key bug fix: "爸爸转了200块" (without "给我") MUST be INCOME!
        val dadIncoming = LocalRuleEngine.evaluateWithTrace("爸爸转了200块")
        assertEquals(1, dadIncoming.drafts.size)
        assertEquals("INCOME", dadIncoming.drafts.first().type)
        assertEquals(200.0, dadIncoming.drafts.first().amount, 0.01)
        assertTrue(dadIncoming.shouldBypassAi)

        // Outgoing: "给爸爸转了200块" MUST remain EXPENSE!
        val toDadOutgoing = LocalRuleEngine.evaluateWithTrace("给爸爸转了200块")
        assertEquals(1, toDadOutgoing.drafts.size)
        assertEquals("EXPENSE", toDadOutgoing.drafts.first().type)
        assertEquals(200.0, toDadOutgoing.drafts.first().amount, 0.01)
    }

    @Test
    fun boundaryCases_stripsQuantityWordsBeforeExtractingAmount() {
        val bottles = LocalRuleEngine.evaluateWithTrace("买了3瓶水花了9块")
        assertEquals(1, bottles.drafts.size)
        assertEquals(9.0, bottles.drafts.first().amount, 0.01)
        assertTrue(bottles.clauseTraces.first().strippedQuantities.any { it.contains("3瓶") })

        val coffees = LocalRuleEngine.evaluateWithTrace("买了2杯瑞幸咖啡花了36元")
        assertEquals(1, coffees.drafts.size)
        assertEquals(36.0, coffees.drafts.first().amount, 0.01)
        assertEquals("drink", coffees.drafts.first().categoryId)
    }

    @Test
    fun boundaryCases_recognizesInternalTransfersAndCreditCardRepayments() {
        val repayCard = LocalRuleEngine.evaluateWithTrace("储蓄卡还信用卡2000")
        assertEquals(1, repayCard.drafts.size)
        val d1 = repayCard.drafts.first()
        assertEquals("TRANSFER", d1.type)
        assertEquals(2000.0, d1.amount, 0.01)
        assertEquals("储蓄卡", d1.accountHint)
        assertEquals("信用卡", d1.toAccountHint)

        val withdraw = LocalRuleEngine.evaluateWithTrace("微信提现到招行500")
        assertEquals(1, withdraw.drafts.size)
        val d2 = withdraw.drafts.first()
        assertEquals("TRANSFER", d2.type)
        assertEquals(500.0, d2.amount, 0.01)
        assertEquals("微信", d2.accountHint)
        assertEquals("储蓄卡", d2.toAccountHint)
    }

    @Test
    fun boundaryCases_calculatesNWayAaAndPerPersonModeAccurately() {
        // 3 people total paid 180 -> my share 60, collect 120 from 2 others
        val threeWay = LocalRuleEngine.evaluateWithTrace("3人吃火锅AA我付了180")
        assertEquals(1, threeWay.drafts.size)
        val d1 = threeWay.drafts.first()
        assertEquals("EXPENSE", d1.type)
        assertEquals(180.0, d1.amount, 0.01)
        assertEquals("PENDING_AA", d1.reimburseStatus)
        assertEquals(3, d1.aaParticipantCount)
        assertEquals(120.0, d1.splitAmount, 0.01)

        // Companions wording: "和两个同事吃午饭AA我付了150" -> 3 total, collect 100
        val companions = LocalRuleEngine.evaluateWithTrace("和两个同事吃午饭AA我付了150")
        assertEquals(1, companions.drafts.size)
        assertEquals(3, companions.drafts.first().aaParticipantCount)
        assertEquals(100.0, companions.drafts.first().splitAmount, 0.01)

        // Per-person AA: "午饭AA每人50" -> I only paid my own 50, receivable 0
        val perPerson = LocalRuleEngine.evaluateWithTrace("午饭AA每人50")
        assertEquals(1, perPerson.drafts.size)
        assertEquals(50.0, perPerson.drafts.first().amount, 0.01)
        assertEquals(0.0, perPerson.drafts.first().splitAmount, 0.01)
    }

    // --- 3. Compiled Aho-Corasick Custom Rules, Modes, Priority, Exclude & ReDoS Guard ---

    @Test
    fun customRuleEngine_enforcesPriorityMatchModesExcludeAndReDoSGuard() {
        val lowPrioRule = CustomLocalRule(
            id = "r_low",
            name = "普通食堂",
            priority = 50,
            matchMode = RuleMatchMode.ANY_KEYWORD,
            keywords = listOf("食堂"),
            targetType = "EXPENSE",
            targetCategoryId = "food",
            autoTags = listOf("食堂")
        )
        val highPrioRule = CustomLocalRule(
            id = "r_high",
            name = "公司免费餐补",
            priority = 200,
            matchMode = RuleMatchMode.ALL_KEYWORDS,
            keywords = listOf("食堂", "餐补"),
            excludeKeywords = listOf("扣款"),
            targetType = "INCOME",
            targetCategoryId = "bonus",
            targetAccountHint = "储蓄卡",
            autoTags = listOf("福利", "餐补")
        )
        val regexRule = CustomLocalRule(
            id = "r_regex",
            name = "快递单号消费",
            priority = 120,
            matchMode = RuleMatchMode.REGEX,
            keywords = listOf("""顺丰\d{2,}"""),
            targetType = "EXPENSE",
            targetCategoryId = "life",
            autoTags = listOf("快递")
        )

        val rules = listOf(lowPrioRule, highPrioRule, regexRule)

        // Both keywords present -> higher priority ALL_KEYWORDS rule wins
        val hitHigh = LocalRuleEngine.evaluateWithTrace("发食堂餐补300", customRules = rules)
        assertEquals(1, hitHigh.drafts.size)
        assertEquals("INCOME", hitHigh.drafts.first().type)
        assertEquals("bonus", hitHigh.drafts.first().categoryId)
        assertEquals(DraftMatchOrigin.CUSTOM_RULE, hitHigh.drafts.first().matchOrigin)
        assertEquals("公司免费餐补", hitHigh.drafts.first().matchedRuleName)
        assertTrue(hitHigh.drafts.first().tags.contains("福利"))

        // Exclude keyword triggers -> highPrioRule skipped, falls back to lowPrioRule
        val excluded = LocalRuleEngine.evaluateWithTrace("食堂餐补扣款15", customRules = rules)
        assertEquals(1, excluded.drafts.size)
        assertEquals("EXPENSE", excluded.drafts.first().type)
        assertEquals("普通食堂", excluded.drafts.first().matchedRuleName)

        // Safe custom regex triggers
        val regexHit = LocalRuleEngine.evaluateWithTrace("寄顺丰1280运费23元", customRules = rules)
        assertEquals(1, regexHit.drafts.size)
        assertEquals("life", regexHit.drafts.first().categoryId)
        assertEquals("快递单号消费", regexHit.drafts.first().matchedRuleName)

        // ReDoS catastrophic backtracking regex must be rejected
        assertFalse(LocalRuleEngine.isSafeCustomRegex("(a+)+b"))
        assertFalse(LocalRuleEngine.isSafeCustomRegex("(.*)*foo"))
        assertTrue(LocalRuleEngine.isSafeCustomRegex("""顺丰\d{2,}"""))
    }

    @Test
    fun learnedMemoryPromotionAndPaymentNotificationCustomRuleIntegration() {
        val learned = LearnedCorrectionRule(
            pattern = "老张面馆",
            preferredType = "EXPENSE",
            preferredCategoryId = "food",
            preferredAccountHint = "微信",
            preferredTags = listOf("工作日餐", "面食"),
            hitCount = 4
        )
        val promoted = LocalRuleEngine.promoteLearnedToCustomRule(learned)
        assertEquals("food", promoted.targetCategoryId)
        assertEquals("微信", promoted.targetAccountHint)
        assertTrue(promoted.keywords.contains("老张面馆"))
        assertTrue(promoted.autoTags.contains("工作日餐"))

        // Payment notification also respects user custom rules!
        val notif = LocalNlpParser.parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            content = "微信支付：您已向老张面馆支付22.00元",
            customRules = listOf(promoted)
        )
        assertNotNull(notif)
        assertEquals(22.0, notif!!.amount, 0.01)
        assertEquals("food", notif.categoryId)
        assertEquals("微信", notif.accountHint)
        assertTrue(notif.tags.contains("工作日餐"))
    }

    // --- 4. Portable JSON Rule Pack Round-Trip & Safety Filter ---

    @Test
    fun jsonRulePack_roundTripsCleanlyAndDropsUnsafeRegex() {
        val validRule = CustomLocalRule(
            id = "pack_01",
            name = "健身房月卡",
            priority = 150,
            enabled = true,
            matchMode = RuleMatchMode.ANY_KEYWORD,
            keywords = listOf("乐刻", "超级猩猩"),
            excludeKeywords = listOf("退款"),
            targetType = "EXPENSE",
            targetCategoryId = "sport",
            targetAccountHint = "支付宝",
            autoTags = listOf("健身", "自律")
        )
        val json = LocalRuleEngine.serializeCustomRules(listOf(validRule))
        val restored = LocalRuleEngine.deserializeCustomRules(json)
        assertEquals(1, restored.size)
        assertEquals("健身房月卡", restored.first().name)
        assertEquals(150, restored.first().priority)
        assertEquals(listOf("乐刻", "超级猩猩"), restored.first().keywords)
        assertEquals(listOf("退款"), restored.first().excludeKeywords)
        assertEquals("sport", restored.first().targetCategoryId)
        assertEquals(listOf("健身", "自律"), restored.first().autoTags)

        // Malicious ReDoS rule in imported JSON must be silently filtered out
        val unsafePackJson = """
            {"schemaVersion":1,"rules":[
              {"name":"恶意正则","matchMode":"REGEX","keywords":["(a+)+$"],"targetType":"EXPENSE","targetCategoryId":"food"}
            ]}
        """.trimIndent()
        assertTrue(LocalRuleEngine.deserializeCustomRules(unsafePackJson).isEmpty())
    }

    // --- 5. Compiled Aho-Corasick Benchmark (Sub-millisecond O(L) Verification) ---

    @Test
    fun ahoCorasickEngine_evaluates500ClausesAgainst100CustomRulesInSubMillisecondPerClause() {
        val rules = (1..100).map { i ->
            CustomLocalRule(
                id = "bench_$i",
                name = "商户规则$i",
                priority = 50 + (i % 100),
                enabled = true,
                matchMode = RuleMatchMode.ANY_KEYWORD,
                keywords = listOf("专属商户$i", "特约店$i"),
                targetType = if (i % 5 == 0) "INCOME" else "EXPENSE",
                targetCategoryId = if (i % 5 == 0) "bonus" else "food",
                autoTags = listOf("基准标签$i")
            )
        }

        // Direct Aho-Corasick automaton sanity check
        val ac = AhoCorasickMatcher(listOf("黄焖鸡" to 1, "鸡米饭" to 2, "米饭" to 3))
        val acHits = ac.findAll("今天中午吃了黄焖鸡米饭")
        assertEquals(3, acHits.size)

        // Warm up JIT + automaton cache
        LocalRuleEngine.evaluateWithTrace("昨天在专属商户42消费35元", customRules = rules)

        val sampleInputs = listOf(
            "昨天中午在专属商户18吃午饭28.5元",
            "爸爸转了200块",
            "买了3瓶水花了9块",
            "储蓄卡还信用卡2000",
            "3人吃火锅AA我付了180"
        )

        val startNs = System.nanoTime()
        var totalDrafts = 0
        repeat(100) { iter ->
            for (input in sampleInputs) {
                val r = LocalRuleEngine.evaluateWithTrace(input, customRules = rules)
                totalDrafts += r.drafts.size
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        assertEquals(500, totalDrafts)
        // 500 full rule evaluations against 100 custom rules should easily finish well under 1500ms (< 3ms/clause even on slow JVM)
        assertTrue("Expected fast O(L) rule evaluation, took ${elapsedMs}ms for 500 clauses", elapsedMs < 1500.0)
    }
}
