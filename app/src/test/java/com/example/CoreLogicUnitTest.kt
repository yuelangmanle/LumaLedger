package com.example

import androidx.compose.ui.geometry.Offset
import com.example.ai.LocalNlpParser
import com.example.auto.GestureTrigger
import com.example.auto.ScreenStrokeRecognizer
import com.example.data.BudgetEntity
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import com.example.data.normalizeTagsCsv
import com.example.data.normalizeTagsList
import com.example.domain.BillingCycleEngine
import com.example.domain.BudgetRolloverEngine
import com.example.domain.HabitAnalyticsEngine
import com.example.domain.LedgerFilterCriteria
import com.example.domain.LedgerSortOrder
import com.example.domain.LedgerTypeFilter
import com.example.domain.MultiFilterEngine
import com.example.update.AppUpdateChecker
import com.example.update.SemVer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class CoreLogicUnitTest {

    private fun ts(year: Int, month: Int, day: Int, hour: Int = 12, min: Int = 0): Long {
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

    private fun tx(
        id: Long,
        type: String = "EXPENSE",
        amountCny: Double,
        refundedAmountCny: Double = 0.0,
        categoryId: String = "food",
        accountId: Long = 1L,
        currencyCode: String = "CNY",
        tagsCsv: String = "",
        note: String = "测试账单",
        timestamp: Long
    ): TransactionEntity = TransactionEntity(
        id = id,
        ledgerId = 1L,
        accountId = accountId,
        type = type,
        amountCny = amountCny,
        originalAmount = amountCny,
        currencyCode = currencyCode,
        exchangeRate = 1.0,
        categoryId = categoryId,
        note = note,
        timestamp = timestamp,
        tagsCsv = tagsCsv,
        refundedAmountCny = refundedAmountCny
    )

    // --- 1. MoneyMath Precision & Keypad Guard Tests ---
    @Test
    fun moneyMath_eliminatesFloatingPointDrift() {
        assertEquals(0.30, MoneyMath.roundCents(0.1 + 0.2), 0.0001)
        assertEquals(0.30, MoneyMath.evaluateExpression("0.1+0.2"), 0.0001)
        assertEquals(148.55, MoneyMath.evaluateExpression("120.50+38.05-10"), 0.0001)
        assertEquals(0.0, MoneyMath.evaluateExpression("10-25.50"), 0.0001)
        assertEquals(0.0, MoneyMath.evaluateExpression(""), 0.0001)
    }

    @Test
    fun moneyMath_keypadPreventsMalformedTokens() {
        assertEquals("0.", MoneyMath.appendKeypadToken("", "."))
        assertEquals("", MoneyMath.appendKeypadToken("", "+"))
        assertEquals("", MoneyMath.appendKeypadToken("", "-"))
        assertEquals("12.3", MoneyMath.appendKeypadToken("12.3", "."))
        assertEquals("12.34", MoneyMath.appendKeypadToken("12.34", "5"))
        assertEquals("12-", MoneyMath.appendKeypadToken("12+", "-"))
        assertEquals("12+3.4", MoneyMath.appendKeypadToken("12+3.", "4"))
    }

    // --- 2. Semantic Version & Repo Slug Validation Tests ---
    @Test
    fun semVer_comparesVersionsAccurately() {
        assertTrue(SemVer.isNewer("v2.2.0", "2.1.0"))
        assertTrue(SemVer.isNewer("v2.10.0", "v2.2.0"))
        assertTrue(SemVer.isNewer("2.2.0", "2.2.0-beta.1"))
        assertFalse(SemVer.isNewer("v2.2.0", "2.2.0"))
        assertFalse(SemVer.isNewer("1.9.9", "2.2.0"))
        assertEquals(0, SemVer.compare("v2.2.0", "2.2.0"))
    }

    @Test
    fun updateChecker_validatesGitHubRepoSlug() {
        assertTrue(AppUpdateChecker.isValidRepoSlug("yuelangmanle/LumaLedger"))
        assertTrue(AppUpdateChecker.isValidRepoSlug("my-org_1/luma.app"))
        assertFalse(AppUpdateChecker.isValidRepoSlug(""))
        assertFalse(AppUpdateChecker.isValidRepoSlug("onlyowner"))
        assertFalse(AppUpdateChecker.isValidRepoSlug("https://github.com/a/b"))
        assertFalse(AppUpdateChecker.isValidRepoSlug("a/b/c"))
    }

    // --- 3. LocalNlpParser Batch & Payment Notification Tests ---
    @Test
    fun localNlpParser_parsesMultiItemParagraph() {
        val text = "早饭包子豆浆12元微信，坐地铁4块，中午和同事吃火锅AA我付了136支付宝，下午报销差旅费350进储蓄卡，晚上超市买水果54.5"
        val drafts = LocalNlpParser.parseBatchParagraph(text)
        assertEquals(5, drafts.size)
        assertEquals(12.0, drafts[0].amount, 0.01)
        assertEquals("EXPENSE", drafts[0].type)
        assertEquals(4.0, drafts[1].amount, 0.01)
        assertEquals("PENDING_AA", drafts[2].reimburseStatus)
        assertEquals("INCOME", drafts[3].type)
        assertEquals(350.0, drafts[3].amount, 0.01)
        assertEquals(54.5, drafts[4].amount, 0.01)
    }

    @Test
    fun localNlpParser_parsesWeChatPaymentAndRejectsSpam() {
        val payment = LocalNlpParser.parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            content = "微信支付：您已向星巴克咖啡支付38.50元"
        )
        assertNotNull(payment)
        assertEquals(38.50, payment!!.amount, 0.01)
        assertEquals("EXPENSE", payment.type)

        val spam = LocalNlpParser.parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "银行短信",
            content = "您的登录验证码是 482910，请勿泄露"
        )
        assertNull(spam)
    }

    // --- 4. ScreenStrokeRecognizer Tests ---
    @Test
    fun screenStrokeRecognizer_classifiesZVOAndIgnoresTinyTap() {
        assertNull(ScreenStrokeRecognizer.classify(listOf(Offset(10f, 10f), Offset(15f, 14f))))

        val zStroke = buildList {
            for (i in 0..8) add(Offset(20f + i * 25f, 20f))
            for (i in 1..8) add(Offset(220f - i * 25f, 20f + i * 25f))
            for (i in 1..8) add(Offset(20f + i * 25f, 220f))
        }
        assertEquals(GestureTrigger.STROKE_Z, ScreenStrokeRecognizer.classify(zStroke))

        val vStroke = buildList {
            for (i in 0..8) add(Offset(20f + i * 12f, 20f + i * 25f))
            for (i in 1..8) add(Offset(116f + i * 12f, 220f - i * 25f))
        }
        assertEquals(GestureTrigger.STROKE_V, ScreenStrokeRecognizer.classify(vStroke))

        val oStroke = (0..32).map { step ->
            val theta = (step / 32.0) * 2.0 * PI
            Offset(150f + (cos(theta) * 90f).toFloat(), 150f + (sin(theta) * 90f).toFloat())
        }
        assertEquals(GestureTrigger.STROKE_O, ScreenStrokeRecognizer.classify(oStroke))
    }

    // --- 5. v2.2 Payday BillingCycleEngine Tests ---
    @Test
    fun billingCycleEngine_handlesNaturalAndCrossMonthPayday() {
        // Natural month (payday = 1)
        val natAnchor = BillingCycleEngine.currentCycleAnchor(ts(2026, 12, 5), paydayStartDay = 1)
        assertEquals(2026 to 12, natAnchor)
        val natCycle = BillingCycleEngine.cycleFor(2026, 12, paydayStartDay = 1)
        assertEquals("2026-12", natCycle.cycleKey)
        assertEquals(31, natCycle.totalDays)
        assertTrue(natCycle.contains(ts(2026, 12, 1, 0, 0)))
        assertTrue(natCycle.contains(ts(2026, 12, 31, 23, 59)))

        // Cross-month payday = 10: Dec 5 belongs to Nov cycle (Nov 10..Dec 9)
        val beforePayday = BillingCycleEngine.currentCycleAnchor(ts(2026, 12, 5), paydayStartDay = 10)
        assertEquals(2026 to 11, beforePayday)
        val afterPayday = BillingCycleEngine.currentCycleAnchor(ts(2026, 12, 10), paydayStartDay = 10)
        assertEquals(2026 to 12, afterPayday)

        val novCycle = BillingCycleEngine.cycleFor(2026, 11, paydayStartDay = 10)
        assertEquals("01.11".replace("01.11", "11.10 - 12.09"), novCycle.shortRangeLabel)
        assertTrue(novCycle.contains(ts(2026, 11, 10, 0, 1)))
        assertTrue(novCycle.contains(ts(2026, 12, 9, 22, 0)))
        assertFalse(novCycle.contains(ts(2026, 12, 10, 0, 0)))

        // Leap vs non-leap Feb with payday = 28 -> Feb 28..Mar 27 (28 days in 2026)
        val feb2026 = BillingCycleEngine.cycleFor(2026, 2, paydayStartDay = 28)
        assertEquals(28, feb2026.totalDays)
        assertEquals(1, feb2026.remainingDaysInclusive(ts(2026, 3, 27, 18, 0)))
        assertEquals(28, feb2026.remainingDaysInclusive(ts(2026, 2, 28, 9, 0)))
        assertEquals(0, feb2026.remainingDaysInclusive(ts(2026, 3, 28, 9, 0)))
    }

    // --- 6. v2.2 BudgetRolloverEngine Tests ---
    @Test
    fun budgetRolloverEngine_calculatesSurplusDeficitAndDailyAllowance() {
        val prevCycle = BillingCycleEngine.cycleFor(2026, 11, paydayStartDay = 1)
        val curCycle = BillingCycleEngine.cycleFor(2026, 12, paydayStartDay = 1)

        val budgets = listOf(
            BudgetEntity(id = 1L, ledgerId = 1L, monthKey = prevCycle.cycleKey, categoryId = "ALL", limitAmount = 3000.0, rolloverEnabled = true),
            BudgetEntity(id = 2L, ledgerId = 1L, monthKey = curCycle.cycleKey, categoryId = "ALL", limitAmount = 3000.0, rolloverEnabled = true)
        )
        // Spent 2400 in Nov (+600 surplus), spent 600 in Dec so far -> effective 3600, remaining 3000
        val txs = listOf(
            tx(id = 1L, amountCny = 2400.0, timestamp = ts(2026, 11, 15)),
            tx(id = 2L, amountCny = 600.0, timestamp = ts(2026, 12, 2))
        )

        // With rollover enabled, on Dec 2 (30 remaining days inclusive in Dec 1..31) -> 3000 / 30 = 100.0/day
        val withRollover = BudgetRolloverEngine.calculateDailyAllowance(
            allTransactions = txs,
            budgets = budgets,
            ledgerId = 1L,
            currentCycle = curCycle,
            globalRolloverEnabled = true,
            nowMillis = ts(2026, 12, 2, 10, 0)
        )
        assertNotNull(withRollover)
        assertEquals(600.0, withRollover!!.carryInRollover, 0.01)
        assertEquals(3600.0, withRollover.effectiveBudget, 0.01)
        assertEquals(3000.0, withRollover.remainingBudget, 0.01)
        assertEquals(30, withRollover.remainingDays)
        assertEquals(100.0, withRollover.dailyAllowance, 0.01)

        // Huge deficit clamps effectiveBudget cleanly at 0.0 without negative allowance
        val hugeDeficitBudgets = listOf(
            BudgetEntity(id = 1L, ledgerId = 1L, monthKey = prevCycle.cycleKey, categoryId = "ALL", limitAmount = 500.0, rolloverEnabled = false),
            BudgetEntity(id = 2L, ledgerId = 1L, monthKey = curCycle.cycleKey, categoryId = "ALL", limitAmount = 1000.0, rolloverEnabled = false)
        )
        val clamped = BudgetRolloverEngine.calculateDailyAllowance(
            allTransactions = listOf(tx(id = 3L, amountCny = 2000.0, timestamp = ts(2026, 11, 20))),
            budgets = hugeDeficitBudgets,
            ledgerId = 1L,
            currentCycle = curCycle,
            globalRolloverEnabled = true,
            nowMillis = ts(2026, 12, 1, 9, 0)
        )!!
        assertEquals(-1500.0, clamped.carryInRollover, 0.01)
        assertEquals(0.0, clamped.effectiveBudget, 0.01)
        assertEquals(0.0, clamped.dailyAllowance, 0.01)

        // Rollover off ignores prev cycle surplus
        val offBudgets = budgets.map { it.copy(rolloverEnabled = false) }
        val noRollover = BudgetRolloverEngine.calculateDailyAllowance(
            allTransactions = txs,
            budgets = offBudgets,
            ledgerId = 1L,
            currentCycle = curCycle,
            globalRolloverEnabled = false,
            nowMillis = ts(2026, 12, 2, 10, 0)
        )!!
        assertEquals(0.0, noRollover.carryInRollover, 0.01)
        assertEquals(2400.0, noRollover.remainingBudget, 0.01)
        assertEquals(80.0, noRollover.dailyAllowance, 0.01)
    }

    // --- 7. v2.2 Tags, Refund Offset & HabitAnalyticsEngine Tests ---
    @Test
    fun tagsAndRefundOffset_preserveNetTotalsWithoutInflatingIncome() {
        assertEquals(listOf("出差", "咖啡", "报销"), normalizeTagsList("#出差，咖啡  #报销, 出差"))
        assertEquals("出差,装修", normalizeTagsCsv(" #出差 ； #装修 "))

        val expense = tx(id = 10L, type = "EXPENSE", amountCny = 500.0, refundedAmountCny = 180.0, tagsCsv = "购物,双十一", timestamp = ts(2026, 12, 3))
        val refund = tx(id = 11L, type = "REFUND", amountCny = 180.0, categoryId = "shop", timestamp = ts(2026, 12, 4))
        val income = tx(id = 12L, type = "INCOME", amountCny = 10000.0, categoryId = "salary", timestamp = ts(2026, 12, 1))

        assertEquals(320.0, expense.netExpenseCny, 0.01)
        assertEquals(0.0, refund.netExpenseCny, 0.01)

        val breakdown = HabitAnalyticsEngine.computeCategoryBreakdown(
            currentTxs = listOf(expense, refund, income),
            prevPeriodTxs = emptyList(),
            prevYearTxs = emptyList(),
            targetType = "EXPENSE"
        )
        assertEquals(1, breakdown.size)
        assertEquals(320.0, breakdown.first().amount, 0.01)
        assertEquals(100f, breakdown.first().sharePct, 0.01f)

        val incomeBreakdown = HabitAnalyticsEngine.computeCategoryBreakdown(
            currentTxs = listOf(expense, refund, income),
            prevPeriodTxs = emptyList(),
            prevYearTxs = emptyList(),
            targetType = "INCOME"
        )
        assertEquals(1, incomeBreakdown.size)
        assertEquals(10000.0, incomeBreakdown.first().amount, 0.01)
    }

    @Test
    fun habitAnalyticsEngine_computesHeatmapWeekdayAnomaliesAndTags() {
        val curCycle = BillingCycleEngine.cycleFor(2026, 12, paydayStartDay = 1)
        // Dec 1-4, 2026: 2026-12-01 is Tue, 12-05 is Sat, 12-06 is Sun
        val allTxs = listOf(
            // Trailing 3 cycles baseline for "food": avg = (200 + 200 + 200) / 3 = 200
            tx(id = 1L, categoryId = "food", amountCny = 200.0, timestamp = ts(2026, 9, 12)),
            tx(id = 2L, categoryId = "food", amountCny = 200.0, timestamp = ts(2026, 10, 12)),
            tx(id = 3L, categoryId = "food", amountCny = 200.0, timestamp = ts(2026, 11, 12)),
            // Current cycle Dec 2026: food = 420 (+110% spike -> triggers >= 35% anomaly!), shop = 100
            tx(id = 4L, categoryId = "food", amountCny = 120.0, tagsCsv = "出差", timestamp = ts(2026, 12, 1)), // Tue
            tx(id = 5L, categoryId = "food", amountCny = 300.0, tagsCsv = "出差,聚餐", timestamp = ts(2026, 12, 5)), // Sat
            tx(id = 6L, categoryId = "shop", amountCny = 100.0, tagsCsv = "出差", timestamp = ts(2026, 12, 6))  // Sun
        )

        val curTxs = BillingCycleEngine.filterTransactionsInCycle(allTxs, 1L, curCycle)
        val heatmap = HabitAnalyticsEngine.computeCalendarHeatmap(curTxs, curCycle, "EXPENSE", nowMillis = ts(2026, 12, 6, 20, 0))
        assertEquals(31, heatmap.size)
        val dec1 = heatmap.first { it.dayOfMonth == 1 }
        val dec5 = heatmap.first { it.dayOfMonth == 5 }
        assertTrue(dec1.intensityLevel in 1..4)
        assertEquals(4, dec5.intensityLevel) // max amount 300 -> top quantile level 4

        val wdWe = HabitAnalyticsEngine.computeWeekdayVsWeekend(heatmap, nowMillis = ts(2026, 12, 6, 20, 0))
        // Elapsed Dec 1..6: weekdays = Tue,Wed,Thu,Fri (4 days, total 120 -> avg 30.0); weekends = Sat,Sun (2 days, total 400 -> avg 200.0)
        assertEquals(4, wdWe.weekdayDaysCount)
        assertEquals(2, wdWe.weekendDaysCount)
        assertEquals(30.0, wdWe.weekdayAvg, 0.01)
        assertEquals(200.0, wdWe.weekendAvg, 0.01)

        val anomalies = HabitAnalyticsEngine.detectSpendingAnomalies(allTxs, 1L, curCycle)
        assertEquals(1, anomalies.size)
        assertEquals("food", anomalies.first().category.id)
        assertEquals(110.0, anomalies.first().spikePct, 0.01)

        val tagStats = HabitAnalyticsEngine.computeTagStats(curTxs, "EXPENSE")
        assertEquals("出差", tagStats.first().tag)
        assertEquals(520.0, tagStats.first().amount, 0.01)
        assertEquals(3, tagStats.first().txCount)
    }

    // --- 8. v2.2 MultiFilterEngine Combined Filter & Sort Tests ---
    @Test
    fun multiFilterEngine_combinesDimensionsAndComputesNetSummary() {
        val sample = listOf(
            tx(id = 1L, type = "EXPENSE", amountCny = 500.0, refundedAmountCny = 100.0, accountId = 1L, currencyCode = "CNY", tagsCsv = "出差,交通", note = "高铁票", timestamp = ts(2026, 12, 1)),
            tx(id = 2L, type = "EXPENSE", amountCny = 80.0, accountId = 1L, currencyCode = "CNY", tagsCsv = "出差", note = "工作餐", timestamp = ts(2026, 12, 2)),
            tx(id = 3L, type = "EXPENSE", amountCny = 600.0, accountId = 2L, currencyCode = "USD", tagsCsv = "出差", note = "海外酒店", timestamp = ts(2026, 12, 3)),
            tx(id = 4L, type = "REFUND", amountCny = 100.0, accountId = 1L, currencyCode = "CNY", tagsCsv = "出差", note = "高铁退票", timestamp = ts(2026, 12, 4)),
            tx(id = 5L, type = "INCOME", amountCny = 2000.0, accountId = 1L, currencyCode = "CNY", tagsCsv = "报销", note = "差旅补贴", timestamp = ts(2026, 12, 5))
        )

        val res = MultiFilterEngine.filterAndSort(
            transactions = sample,
            criteria = LedgerFilterCriteria(
                typeFilter = LedgerTypeFilter.EXPENSE,
                accountIds = setOf(1L),
                currencies = setOf("CNY"),
                tags = setOf("出差"),
                minAmount = 100.0,
                maxAmount = 450.0,
                sortOrder = LedgerSortOrder.AMOUNT_DESC
            )
        )
        // Tx 1 has netExpenseCny = 400.0 (fits 100..450), Tx 2 has 80.0 (excluded by minAmount)
        assertEquals(1, res.transactions.size)
        assertEquals(1L, res.transactions.first().id)
        assertEquals(400.0, res.netExpense, 0.01)

        // All types sorted by amount descending under tag "出差"
        val allTagRes = MultiFilterEngine.filterAndSort(
            transactions = sample,
            criteria = LedgerFilterCriteria(
                tags = setOf("出差"),
                sortOrder = LedgerSortOrder.AMOUNT_DESC
            )
        )
        assertEquals(listOf(3L, 1L, 4L, 2L), allTagRes.transactions.map { it.id })
        assertEquals(1080.0, allTagRes.netExpense, 0.01) // 600 + 400 + 80
        assertEquals(100.0, allTagRes.totalRefund, 0.01)
    }

    // --- 9. 2026 On-Device Model Store & Multimodal Detection Tests ---
    @Test
    fun modelStoreCatalog_contains2026MultimodalMiniCpmAndLfmModelsWithIntegrityGuards() {
        val catalog = com.example.ai.LocalModelStoreManager.CATALOG
        assertTrue(catalog.size >= 12)
        assertEquals(catalog.size, catalog.map { it.id }.distinct().size)
        assertTrue(catalog.any { it.id == "gemma4_e2b" && it.supportsVision })
        assertTrue(catalog.any { it.id == "gemma4_e4b" && it.supportsVision })
        assertTrue(catalog.any { it.id == "minicpm_v_47_1b" && it.supportsVision })
        assertTrue(catalog.any { it.id == "minicpm_ocr_1" && it.supportsVision })
        assertTrue(catalog.any { it.id == "lfm25_vl_450m" && it.supportsVision })
        assertTrue(catalog.any { it.id == "lfm25_1_2b" && !it.supportsVision })
        assertTrue(catalog.any { it.id == "lfm25_vl_3b" && it.supportsVision })
        assertTrue(catalog.any { it.id == "qwen35_4b" && !it.supportsVision })
        assertTrue(catalog.all { it.repoId.contains("/") && it.primaryFileName.endsWith(".litertlm") && it.minValidSizeBytes >= 100L * 1024L * 1024L })

        assertTrue(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("Gemma 4 E2B IT", "gemma4_e2b.litertlm"))
        assertTrue(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("面壁 MiniCPM-V 4.7 1B", "MiniCPM-V-4.7-1B.litertlm"))
        assertTrue(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("面壁 MiniCPM-OCR 1.0", "MiniCPM-OCR-1.0.litertlm"))
        assertTrue(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("Liquid LFM2.5-VL 450M", "LFM2.5-VL-450M.litertlm"))
        assertFalse(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("Liquid LFM2.5 1.2B", "LFM2.5-1.2B-Instruct.litertlm"))
        assertFalse(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("Qwen3.5 4B", "qwen35_4b.litertlm"))
        assertFalse(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("Phi-4 Mini", "phi4_mini.litertlm"))
    }

    // --- 10. Colloquial Chinese Money & Universal All-App Payment Notification Tests ---
    @Test
    fun localNlpParser_parsesColloquialChineseAmountsAccurately() {
        val water = LocalNlpParser.parseSingleClause("今天买水，下午买水花了1块3毛5。")
        assertNotNull(water)
        assertEquals(1.35, water!!.amount, 0.001)
        assertEquals("EXPENSE", water.type)

        val snack = LocalNlpParser.parseSingleClause("便利店买糖花了两块五")
        assertNotNull(snack)
        assertEquals(2.50, snack!!.amount, 0.001)

        val dinner = LocalNlpParser.parseSingleClause("晚上吃饭花了十块钱")
        assertNotNull(dinner)
        assertEquals(10.0, dinner!!.amount, 0.001)

        val bag = LocalNlpParser.parseSingleClause("超市购物袋五毛")
        assertNotNull(bag)
        assertEquals(0.50, bag!!.amount, 0.001)
    }

    @Test
    fun localNlpParser_handlesUniversalAllAppNotificationsAndStripsCardTailAndBalance() {
        // Meituan food delivery payment
        val meituan = LocalNlpParser.parsePaymentNotification(
            packageName = "com.sankuai.meituan",
            title = "美团外卖",
            content = "订单支付成功，实付28.60元，商家已接单"
        )
        assertNotNull(meituan)
        assertEquals(28.60, meituan!!.amount, 0.01)
        assertEquals("EXPENSE", meituan.type)

        // Bank SMS with card tail number and remaining balance (must pick 35.80, NOT 1234 or 1200.00)
        val bankSms = LocalNlpParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95555",
            content = "【招商银行】您尾号1234储蓄卡于12月05日消费人民币35.80元，余额1200.00元。"
        )
        assertNotNull(bankSms)
        assertEquals(35.80, bankSms!!.amount, 0.01)
        assertEquals("EXPENSE", bankSms.type)

        // Strictly reject OTP SMS even if it mentions payment/bank
        val otp = LocalNlpParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95555",
            content = "【招商银行】您正在支付500.00元，验证码为839201，请勿泄露。"
        )
        assertNull(otp)
    }

    @Test
    fun dashboardState_usesPrecomputedCategorySpentMapInO1() {
        val state = com.example.viewmodel.FinanceDashboardState(
            categorySpentMap = mapOf("food" to 328.5, "transport" to 64.0)
        )
        assertEquals(328.5, state.spentForCategoryInMonth("food"), 0.001)
        assertEquals(64.0, state.spentForCategoryInMonth("transport"), 0.001)
        assertEquals(0.0, state.spentForCategoryInMonth("travel"), 0.001)
    }
}
