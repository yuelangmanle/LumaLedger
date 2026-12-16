package com.example

import androidx.compose.ui.geometry.Offset
import com.example.ai.AiConcurrencyController
import com.example.ai.AiConcurrencyLimitException
import com.example.ai.LocalNlpParser
import com.example.auto.CustomGestureConfig
import com.example.auto.GestureAppShield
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger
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
        assertTrue(catalog.all { it.repoId.contains("/") && it.primaryFileName.endsWith(".litertlm") && it.minValidSizeBytes >= 60L * 1024L * 1024L })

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

    // --- 11. v2.3.0 AI Concurrency Controller Tests ---
    @Test
    fun aiConcurrencyController_enforcesBoundedPoolsAndRejectsQueueOverflow() = runBlocking {
        val controller = AiConcurrencyController(
            maxLocalConcurrent = 1,
            maxLocalQueue = 1,
            maxCloudConcurrent = 2,
            maxCloudQueue = 2
        )

        // Verify local lane strictly serializes concurrent tasks (peak == 1)
        val localRunning = AtomicInteger(0)
        val localPeak = AtomicInteger(0)
        val localJobs = (1..2).map { idx ->
            async {
                controller.runLocalTask("local_$idx") {
                    val now = localRunning.incrementAndGet()
                    localPeak.accumulateAndGet(now, ::maxOf)
                    delay(40)
                    localRunning.decrementAndGet()
                    idx * 10
                }
            }
        }
        assertEquals(listOf(10, 20), localJobs.awaitAll())
        assertEquals(1, localPeak.get())
        assertEquals(2, controller.stats.value.completedTasks)

        // Verify queue overflow throws AiConcurrencyLimitException deterministically (no fixed-sleep CI race)
        val gate = CompletableDeferred<Unit>()
        val holder1Active = CompletableDeferred<Unit>()
        val holder1 = async {
            controller.runLocalTask("hold_1") {
                holder1Active.complete(Unit)
                gate.await()
            }
        }
        holder1Active.await()
        val holder2 = async {
            controller.runLocalTask("hold_2") {
                gate.await()
            }
        }
        val waitDeadline = System.nanoTime() + 5_000_000_000L
        while (controller.stats.value.queuedLocal < 1 && System.nanoTime() < waitDeadline) {
            delay(10)
        }
        var rejected = false
        try {
            controller.runLocalTask("overflow_3") { "never" }
        } catch (_: AiConcurrencyLimitException) {
            rejected = true
        }
        gate.complete(Unit)
        holder1.await()
        holder2.await()
        assertTrue(rejected)
        assertTrue(controller.stats.value.rejectedTasks >= 1)

        // Verify cloud lane caps concurrency at maxCloudConcurrent = 2
        val cloudRunning = AtomicInteger(0)
        val cloudPeak = AtomicInteger(0)
        val cloudJobs = (1..4).map { idx ->
            async {
                controller.runCloudTask("cloud_$idx") {
                    val now = cloudRunning.incrementAndGet()
                    cloudPeak.accumulateAndGet(now, ::maxOf)
                    delay(35)
                    cloudRunning.decrementAndGet()
                    idx
                }
            }
        }
        assertEquals(listOf(1, 2, 3, 4), cloudJobs.awaitAll())
        assertTrue(cloudPeak.get() <= 2)
    }

    // --- 12. v2.3.0 Extended 6-Stroke Classifier & Game/Video Shield Tests ---
    @Test
    fun screenStrokeRecognizer_classifiesExtendedCMSStrokes() {
        // 'C': top-right -> mid-left -> bottom-right arc
        val cStroke = (0..24).map { i ->
            val t = i / 24.0
            val angle = 0.35 * PI + t * (1.3 * PI) // top-right -> left -> bottom-right
            Offset(180f + (cos(angle) * 90f).toFloat(), 150f - (sin(angle) * 100f).toFloat())
        }
        assertEquals(GestureTrigger.STROKE_C, ScreenStrokeRecognizer.classify(cStroke))

        // 'M': bottom-left -> peak1 -> valley -> peak2 -> bottom-right
        val mStroke = buildList {
            for (i in 0..6) add(Offset(20f + i * 6f, 220f - i * 32f))
            for (i in 1..6) add(Offset(56f + i * 10f, 28f + i * 24f))
            for (i in 1..6) add(Offset(116f + i * 10f, 172f - i * 24f))
            for (i in 1..6) add(Offset(176f + i * 6f, 28f + i * 32f))
        }
        assertEquals(GestureTrigger.STROKE_M, ScreenStrokeRecognizer.classify(mStroke))

        // 'S': top-right -> upper-left -> lower-right -> bottom-left
        val sStroke = buildList {
            for (i in 0..6) add(Offset(200f - i * 26f, 20f + i * 8f))
            for (i in 1..6) add(Offset(44f + i * 26f, 68f + i * 14f))
            for (i in 1..6) add(Offset(200f - i * 26f, 152f + i * 14f))
        }
        assertEquals(GestureTrigger.STROKE_S, ScreenStrokeRecognizer.classify(sStroke))
    }

    @Test
    fun gestureAppShield_blocksGamesVideoAndCustomPackages() {
        val defaultCfg = CustomGestureConfig(smartBlockGamesAndVideo = true)
        assertTrue(GestureAppShield.isPackageBlocked("com.tencent.tmgp.sgame", defaultCfg))
        assertTrue(GestureAppShield.isPackageBlocked("tv.danmaku.bili", defaultCfg))
        assertTrue(GestureAppShield.isPackageBlocked("com.some.newgame.cn", defaultCfg))
        assertFalse(GestureAppShield.isPackageBlocked("com.tencent.mm", defaultCfg))

        val smartOffWithCustom = CustomGestureConfig(
            smartBlockGamesAndVideo = false,
            blockedAppPackages = setOf("com.custom.reader")
        )
        assertFalse(GestureAppShield.isPackageBlocked("com.tencent.tmgp.sgame", smartOffWithCustom))
        assertTrue(GestureAppShield.isPackageBlocked("com.custom.reader", smartOffWithCustom))
    }

    // --- 13. v2.3.0 Bare-Decimal Payment Notifications & LFM3/Spark-X2.5 Catalog Tests ---
    @Test
    fun localNlpParser_parsesBareDecimalRealWorldNotifications() {
        val wechatBare = LocalNlpParser.parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            content = "支付凭证：已支付15.00"
        )
        assertNotNull(wechatBare)
        assertEquals(15.00, wechatBare!!.amount, 0.01)
        assertEquals("EXPENSE", wechatBare.type)

        val huabeiBare = LocalNlpParser.parsePaymentNotification(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝",
            content = "花呗消费 28.50，瑞幸咖啡"
        )
        assertNotNull(huabeiBare)
        assertEquals(28.50, huabeiBare!!.amount, 0.01)
        assertEquals("EXPENSE", huabeiBare.type)
    }

    @Test
    fun modelStoreCatalog_includesLfm3AndSparkX25EdgeModels() {
        val catalog = com.example.ai.LocalModelStoreManager.CATALOG
        assertTrue(catalog.size >= 16)
        assertTrue(catalog.any { it.id == "lfm3_vl_2b" && it.supportsVision })
        assertTrue(catalog.any { it.id == "lfm3_1_7b" && !it.supportsVision })
        assertTrue(catalog.any { it.id == "spark_x25_1_7b" && !it.supportsVision })
        assertTrue(catalog.any { it.id == "spark_x25_4b" && !it.supportsVision })

        assertTrue(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("Liquid LFM3-VL 2B", "LFM3-VL-2B-LiteRT.litertlm"))
        assertFalse(com.example.ai.LiteRtLmEngineManager.inferVisionCapable("讯飞 Spark-X2.5 1.7B", "Spark-X2.5-1.7B.litertlm"))
        assertEquals(-1L, TransactionEntity.NO_ACCOUNT_ID)
    }

    // --- 14. v2.4.0 NLP Direction, Context Merge, Self-Learning, Offline OCR & Custom Categories ---
    @Test
    fun localNlpParser_fixesParentTransferIncomeAndCommaContextFood() {
        // Bug 1: "爸爸转了200块给我。" MUST be INCOME (200.0), NEVER EXPENSE!
        val (incomeDrafts, incomeConf) = LocalNlpParser.parseBatchWithConfidence("爸爸转了200块给我。")
        assertEquals(1, incomeDrafts.size)
        assertEquals("INCOME", incomeDrafts.first().type)
        assertEquals(200.0, incomeDrafts.first().amount, 0.01)
        assertTrue(incomeDrafts.first().categoryId in setOf("allowance", "gift_in"))
        assertTrue(incomeConf >= 0.85f)

        // Bug 2: "今天中午吃黄焖鸡米饭，10块钱。" MUST merge comma context -> food (NOT other_exp!)
        val (foodDrafts, foodConf) = LocalNlpParser.parseBatchWithConfidence("今天中午吃黄焖鸡米饭，10块钱。")
        assertEquals(1, foodDrafts.size)
        assertEquals("EXPENSE", foodDrafts.first().type)
        assertEquals(10.0, foodDrafts.first().amount, 0.01)
        assertEquals("food", foodDrafts.first().categoryId)
        assertTrue(foodDrafts.first().note.contains("黄焖鸡"))
        assertTrue(foodConf >= 0.85f)

        // Merged coffee & milk tea category under "drink"
        val tea = LocalNlpParser.parseSingleClause("霸王茶姬伯牙绝弦18块")
        assertNotNull(tea)
        assertEquals("drink", tea!!.categoryId)
        assertEquals("咖啡奶茶", com.example.data.FinanceCatalog.findCategory("drink").name)
    }

    @Test
    fun userLearningEngine_guardsAiMisclassificationAndAppliesPersonalMemory() {
        // Simulate a 1.2B local LLM wrongly classifying "爸爸转了200块给我" as EXPENSE
        val wrongAiDraft = listOf(
            com.example.ai.ParsedTransactionDraft(
                id = "d1",
                type = "EXPENSE",
                amount = 200.0,
                categoryId = "other_exp",
                note = "爸爸转账"
            )
        )
        val guarded = com.example.ai.UserLearningEngine.applyGuardAndPersonalMemory(
            drafts = wrongAiDraft,
            sourceText = "爸爸转了200块给我。",
            learnedRules = emptyList()
        )
        assertEquals("INCOME", guarded.first().type)

        // Teach personal memory: "楼下老王" -> "food" (EXPENSE), verify it overrides default guess and injects few-shot prompt
        val learned = com.example.ai.UserLearningEngine.upsertRule(
            existing = emptyList(),
            sourceText = "楼下老王25元",
            correctedType = "EXPENSE",
            correctedCategoryId = "food",
            correctedAccountHint = "微信"
        )
        assertEquals(1, learned.size)
        val parsedWithMemory = LocalNlpParser.parseBatchParagraph("楼下老王30块", learned)
        assertEquals(1, parsedWithMemory.size)
        assertEquals("food", parsedWithMemory.first().categoryId)
        assertEquals("微信", parsedWithMemory.first().accountHint)

        val hints = com.example.ai.UserLearningEngine.buildFewShotPromptHints("今天又去楼下老王消费了", learned)
        assertTrue(hints.contains("food"))
    }

    @Test
    fun receiptOcrTextParser_prioritizesActualPaidOverItemPrice() {
        // Real screenshot text from Pinduoduo / Taobao order where item price is ¥15.23 but actual paid is ¥6
        val ocrSample = """
            豫农生鲜食品69 >
            农家自种鲜甜糯玉米 5斤装
            ¥15.23 x1
            官方立减 -¥9.23
            实付: ¥6 (免运费)
            再来一单
        """.trimIndent()
        val (drafts, conf) = com.example.ai.ReceiptOcrTextParser.parseRecognizedReceiptText(ocrSample)
        assertEquals(1, drafts.size)
        assertEquals("EXPENSE", drafts.first().type)
        assertEquals(6.0, drafts.first().amount, 0.01)
        assertEquals("food", drafts.first().categoryId)
        assertTrue(conf >= 0.80f)
    }

    @Test
    fun customCategoriesAndExpandedOcrQwenModelStoreWorkCleanly() {
        // Dynamic custom category registration
        val customSpec = com.example.data.CustomCategorySpec(
            id = "custom_camera_01",
            name = "摄影器材",
            type = "EXPENSE",
            iconKey = "camera",
            colorHex = 0xFF4A6580L
        )
        com.example.data.FinanceCatalog.setCustomCategories(listOf(customSpec))
        try {
            assertNotNull(com.example.data.FinanceCatalog.findCategoryOrNull("custom_camera_01"))
            assertEquals("摄影器材", com.example.data.FinanceCatalog.findCategory("custom_camera_01").name)
            assertEquals("custom_camera_01", com.example.data.FinanceCatalog.guessCategory("买摄影器材滤镜120元", "EXPENSE").id)
        } finally {
            com.example.data.FinanceCatalog.setCustomCategories(emptyList())
        }

        // Verify 21+ models including lightweight OCR & small Qwen multimodal models
        val catalog = com.example.ai.LocalModelStoreManager.CATALOG
        assertTrue(catalog.size >= 21)
        assertTrue(catalog.any { it.id == "fastvlm_0_5b" && it.supportsVision })
        assertTrue(catalog.any { it.id == "smolvlm_256m" && it.supportsVision })
        assertTrue(catalog.any { it.id == "smolvlm2_500m" && it.supportsVision })
        assertTrue(catalog.any { it.id == "qwen2_vl_2b" && it.supportsVision })
        assertTrue(catalog.any { it.id == "smolvlm2_2_2b" && it.supportsVision })
    }

    // --- 15. v2.5.0 Multi-Model Cloud Provider Routing & Endpoint Security Tests ---
    @Test
    fun multiModelCloudProvider_routesIndividualModelsAndValidatesUrls() {
        val provider = com.example.ai.ApiProfile(
            id = "sf_provider_1",
            name = "硅基流动",
            engineType = com.example.ai.AiEngineType.CUSTOM_CLOUD_API,
            baseUrl = "https://api.siliconflow.cn/v1",
            modelName = "deepseek-ai/DeepSeek-V3",
            models = listOf("deepseek-ai/DeepSeek-V3", "deepseek-ai/DeepSeek-R1", "Qwen/Qwen2.5-VL-72B-Instruct"),
            visionModels = setOf("Qwen/Qwen2.5-VL-72B-Instruct")
        )
        assertEquals(3, provider.effectiveModels.size)
        assertFalse(provider.modelSupportsVision("deepseek-ai/DeepSeek-V3"))
        assertTrue(provider.modelSupportsVision("Qwen/Qwen2.5-VL-72B-Instruct"))
        assertTrue(provider.hasAnyVisionModel)

        // Granular cloud_model route preserves colons in model IDs (e.g. OpenRouter `:free`)
        val routeId = com.example.ai.ApiProfile.cloudModelRouteId("sf_provider_1", "qwen/qwen2.5-vl-72b-instruct:free")
        val parsedRoute = com.example.ai.ApiProfile.extractCloudModelRoute(routeId)
        assertNotNull(parsedRoute)
        assertEquals("sf_provider_1", parsedRoute!!.first)
        assertEquals("qwen/qwen2.5-vl-72b-instruct:free", parsedRoute.second)

        // Models endpoint resolution across standard/versioned/beta bases
        assertEquals("https://api.deepseek.com/v1/models", com.example.ai.OpenAiCompatibleClient.resolveModelsEndpointUrl("https://api.deepseek.com"))
        assertEquals("https://api.siliconflow.cn/v1/models", com.example.ai.OpenAiCompatibleClient.resolveModelsEndpointUrl("https://api.siliconflow.cn/v1"))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            com.example.ai.OpenAiCompatibleClient.resolveModelsEndpointUrl("https://generativelanguage.googleapis.com/v1beta/openai")
        )

        // Strict URL scheme validation
        assertTrue(com.example.ai.OpenAiCompatibleClient.isSafeHttpBaseUrl("https://api.deepseek.com"))
        assertTrue(com.example.ai.OpenAiCompatibleClient.isSafeHttpBaseUrl("http://127.0.0.1:8787/v1"))
        assertFalse(com.example.ai.OpenAiCompatibleClient.isSafeHttpBaseUrl("javascript:alert(1)"))
        assertFalse(com.example.ai.OpenAiCompatibleClient.isSafeHttpBaseUrl("file:///etc/passwd"))
        assertFalse(com.example.ai.OpenAiCompatibleClient.isSafeHttpBaseUrl("https://bad url.com/v1"))
    }

    // --- 16. v2.5.0 Precision Auto-Tagging, Learned Tag Memory, Per-Model LiteRT-LM Tuning & Stats Composition Filters ---
    @Test
    fun smartTaggingEngine_autoTagsMealTimeOutgoingTransferAndLearnedTagMemory() {
        // Core real-world example: "今天中午吃了黄焖鸡，10块钱" -> food + ["吃饭", "午餐"]
        val (lunchDrafts, lunchConf) = LocalNlpParser.parseBatchWithConfidence("今天中午吃了黄焖鸡，10块钱")
        assertEquals(1, lunchDrafts.size)
        assertEquals("EXPENSE", lunchDrafts.first().type)
        assertEquals(10.0, lunchDrafts.first().amount, 0.01)
        assertEquals("food", lunchDrafts.first().categoryId)
        assertTrue(lunchDrafts.first().tags.contains("吃饭"))
        assertTrue(lunchDrafts.first().tags.contains("午餐"))
        assertTrue(lunchConf >= 0.85f)

        // Breakfast + Dinner + Social AA multi-tag precision
        val breakfast = LocalNlpParser.parseSingleClause("早饭包子豆浆8元")
        assertNotNull(breakfast)
        assertTrue(breakfast!!.tags.containsAll(listOf("吃饭", "早餐")))

        val hotpotAa = LocalNlpParser.parseSingleClause("晚上和朋友聚餐火锅AA我付了200")
        assertNotNull(hotpotAa)
        assertTrue(hotpotAa!!.tags.containsAll(listOf("吃饭", "晚餐", "聚餐", "AA")))

        // Bidirectional family transfer precision: "给妈妈转500" -> EXPENSE vs "妈妈转500给我" -> INCOME + 家人转账
        val outgoingMom = LocalNlpParser.parseSingleClause("给妈妈转500块")
        assertNotNull(outgoingMom)
        assertEquals("EXPENSE", outgoingMom!!.type)
        assertEquals(500.0, outgoingMom.amount, 0.01)

        val incomingMom = LocalNlpParser.parseSingleClause("妈妈转500块给我")
        assertNotNull(incomingMom)
        assertEquals("INCOME", incomingMom!!.type)
        assertTrue(incomingMom.tags.contains("家人转账"))

        // Learned tag memory: user adds custom tag "工作日餐" to "黄焖鸡", subsequent parses auto-inherit it
        val learnedWithTag = com.example.ai.UserLearningEngine.upsertRule(
            existing = emptyList(),
            sourceText = "中午吃了黄焖鸡10块",
            correctedType = "EXPENSE",
            correctedCategoryId = "food",
            correctedTags = listOf("吃饭", "午餐", "工作日餐")
        )
        assertEquals(1, learnedWithTag.size)
        assertTrue(learnedWithTag.first().preferredTags.contains("工作日餐"))

        val parsedWithLearnedTag = LocalNlpParser.parseBatchParagraph("今天黄焖鸡米饭18块", learnedWithTag)
        assertEquals(1, parsedWithLearnedTag.size)
        assertTrue(parsedWithLearnedTag.first().tags.contains("工作日餐"))
        assertTrue(parsedWithLearnedTag.first().tags.contains("吃饭"))
    }

    @Test
    fun liteRtLmTuning_selectsPerModelAccelerationPatchStrideAndNoThink() {
        // Qwen3.5 4B & Qwen3 0.6B: native /no_think directive to eliminate CoT latency
        val qwen35 = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("Qwen3.5 4B", "Qwen3.5-4B.litertlm")
        assertTrue(qwen35.promptDirectivePrefix.contains("/no_think"))
        assertFalse(qwen35.preferCpuOverGpu)

        val qwen3Tiny = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("Qwen3 0.6B", "Qwen3-0.6B.litertlm")
        assertTrue(qwen3Tiny.promptDirectivePrefix.contains("/no_think"))
        assertTrue(qwen3Tiny.preferCpuOverGpu)
        assertTrue(qwen3Tiny.ultraCompactPrompt)

        // SmolVLM 256M & FastVLM 0.5B: CPU decoder + 384px single-tile lock
        val smol256 = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("SmolVLM 256M", "SmolVLM-256M.litertlm")
        assertTrue(smol256.preferCpuOverGpu)
        assertEquals(384, smol256.visionMaxDimPx)
        assertTrue(smol256.ultraCompactPrompt)

        // Qwen2-VL 2B: 28px merged patch stride alignment (448 = 16 * 28)
        val qwen2Vl = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("Qwen2-VL 2B", "Qwen2-VL-2B-Instruct.litertlm")
        assertEquals(28, qwen2Vl.visionPatchStride)
        assertEquals(448, qwen2Vl.visionMaxDimPx)

        // MiniCPM-OCR 1.0: higher resolution 560px / 14px stride for crisp paper receipts
        val miniOcr = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("MiniCPM-OCR 1.0", "MiniCPM-OCR-1.0.litertlm")
        assertEquals(560, miniOcr.visionMaxDimPx)
        assertEquals(14, miniOcr.visionPatchStride)

        // DeepSeek-R1: <think>-aware early JSON stopping
        val deepSeekR1 = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("DeepSeek-R1 1.5B", "DeepSeek-R1-Distill-Qwen-1.5B.litertlm")
        assertTrue(deepSeekR1.suppressThinkBlocks)

        // Gemma 4 E2B, Liquid LFM3-VL, Spark-X2.5
        val gemma4 = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("Gemma 4 E2B IT", "gemma-4-E2B-it.litertlm")
        assertEquals(448, gemma4.visionMaxDimPx)
        val lfm3Vl = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("Liquid LFM3-VL 2B", "LFM3-VL-2B.litertlm")
        assertEquals(448, lfm3Vl.visionMaxDimPx)
        val spark = com.example.ai.LiteRtLmEngineManager.resolveModelTuningProfile("讯飞 Spark-X2.5 1.7B", "Spark-X2.5-1.7B.litertlm")
        assertTrue(spark.parseTimeoutMs >= 16_000L)
    }

    @Test
    fun habitAnalyticsEngine_filtersSpendingCompositionByCategoryTagAndIntersection() {
        val sample = listOf(
            tx(id = 1L, categoryId = "food", amountCny = 18.0, tagsCsv = "吃饭,午餐", note = "黄焖鸡", timestamp = ts(2026, 12, 1)),
            tx(id = 2L, categoryId = "food", amountCny = 42.0, tagsCsv = "吃饭,晚餐", note = "牛肉面", timestamp = ts(2026, 12, 2)),
            tx(id = 3L, categoryId = "drink", amountCny = 16.0, tagsCsv = "奶茶,午餐", note = "午后奶茶", timestamp = ts(2026, 12, 2)),
            tx(id = 4L, categoryId = "transport", amountCny = 6.0, tagsCsv = "", note = "地铁", timestamp = ts(2026, 12, 3))
        )

        // Filter by Category only ("food") -> 18 + 42 = 60
        val foodOnly = HabitAnalyticsEngine.filterByDimension(sample, categoryId = "food", tag = null)
        assertEquals(2, foodOnly.size)
        assertEquals(60.0, foodOnly.sumOf { it.netExpenseCny }, 0.01)

        // Filter by Tag only ("午餐") -> 18 + 16 = 34 across food & drink
        val lunchOnly = HabitAnalyticsEngine.filterByDimension(sample, categoryId = null, tag = "午餐")
        assertEquals(2, lunchOnly.size)
        assertEquals(34.0, lunchOnly.sumOf { it.netExpenseCny }, 0.01)

        // Filter by Category × #Tag intersection ("food" × "午餐") -> only the 18.0 黄焖鸡
        val foodLunch = HabitAnalyticsEngine.filterByDimension(sample, categoryId = "food", tag = "午餐")
        assertEquals(1, foodLunch.size)
        assertEquals(18.0, foodLunch.first().netExpenseCny, 0.01)

        // Tag composition slices for Donut Chart (foodOnly -> #吃饭 60, #晚餐 42, #午餐 18)
        val foodTagSlices = HabitAnalyticsEngine.computeTagBreakdownAsSlices(
            currentTxs = foodOnly,
            prevPeriodTxs = emptyList(),
            prevYearTxs = emptyList(),
            targetType = "EXPENSE"
        )
        assertEquals(3, foodTagSlices.size)
        assertEquals("tag::吃饭", foodTagSlices[0].category.id)
        assertEquals("#吃饭", foodTagSlices[0].category.name)
        assertEquals(60.0, foodTagSlices[0].amount, 0.01)

        // All txs tag composition includes "未打标签" for the untagged subway ride
        val allTagSlices = HabitAnalyticsEngine.computeTagBreakdownAsSlices(
            currentTxs = sample,
            prevPeriodTxs = emptyList(),
            prevYearTxs = emptyList(),
            targetType = "EXPENSE"
        )
        assertTrue(allTagSlices.any { it.category.id == HabitAnalyticsEngine.UNTAGGED_SLICE_ID && it.amount == 6.0 })
    }
}

