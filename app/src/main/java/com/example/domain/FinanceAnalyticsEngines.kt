package com.example.domain

import com.example.data.BudgetEntity
import com.example.data.CategoryInfo
import com.example.data.FinanceCatalog
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * Represents a billing cycle period (either natural calendar month or custom payday cycle N..N-1).
 */
data class BillingCycleRange(
    val anchorYear: Int,
    val anchorMonth: Int,
    val paydayStartDay: Int,
    val startMillis: Long,
    val endMillis: Long,
    val cycleKey: String,
    val displayTitle: String,
    val shortRangeLabel: String,
    val totalDays: Int
) {
    fun contains(timestampMillis: Long): Boolean = timestampMillis in startMillis..endMillis

    fun remainingDaysInclusive(nowMillis: Long): Int {
        val nowDayStart = dayStartMillis(nowMillis)
        val cycleStartDay = dayStartMillis(startMillis)
        val cycleEndDay = dayStartMillis(endMillis)
        if (nowDayStart < cycleStartDay) return totalDays
        if (nowDayStart > cycleEndDay) return 0
        val diffDays = ((cycleEndDay - nowDayStart) / DAY_MS).toInt() + 1
        return diffDays.coerceIn(1, totalDays)
    }

    fun elapsedDaysInclusive(nowMillis: Long): Int {
        val nowDayStart = dayStartMillis(nowMillis)
        val cycleStartDay = dayStartMillis(startMillis)
        val cycleEndDay = dayStartMillis(endMillis)
        if (nowDayStart < cycleStartDay) return 0
        if (nowDayStart > cycleEndDay) return totalDays
        val diffDays = ((nowDayStart - cycleStartDay) / DAY_MS).toInt() + 1
        return diffDays.coerceIn(1, totalDays)
    }

    companion object {
        const val DAY_MS = 86_400_000L

        fun dayStartMillis(ts: Long): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = ts
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }
    }
}

object BillingCycleEngine {

    /**
     * Resolves the `(anchorYear, anchorMonth)` that owns [timestampMillis] under [paydayStartDay] (1..28).
     * Example: if payday is 10, Dec 15 belongs to (2026, 12) [Dec 10..Jan 9], while Dec 5 belongs to (2026, 11) [Nov 10..Dec 9].
     */
    fun currentCycleAnchor(timestampMillis: Long, paydayStartDay: Int): Pair<Int, Int> {
        val safePayday = paydayStartDay.coerceIn(1, 28)
        val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
        val dom = cal.get(Calendar.DAY_OF_MONTH)
        if (safePayday > 1 && dom < safePayday) {
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.add(Calendar.MONTH, -1)
        }
        return cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
    }

    fun shiftAnchor(year: Int, month: Int, deltaMonths: Int): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, deltaMonths)
        }
        return cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
    }

    fun cycleFor(anchorYear: Int, anchorMonth: Int, paydayStartDay: Int): BillingCycleRange {
        val safePayday = paydayStartDay.coerceIn(1, 28)
        val startCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, anchorYear)
            set(Calendar.MONTH, anchorMonth - 1)
            set(Calendar.DAY_OF_MONTH, safePayday)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endCal = (startCal.clone() as Calendar).apply {
            add(Calendar.MONTH, 1)
            add(Calendar.DAY_OF_MONTH, -1)
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }

        val startDayFloor = BillingCycleRange.dayStartMillis(startCal.timeInMillis)
        val endDayFloor = BillingCycleRange.dayStartMillis(endCal.timeInMillis)
        val totalDays = (((endDayFloor - startDayFloor) / BillingCycleRange.DAY_MS).toInt() + 1).coerceIn(28, 31)

        val cycleKey = String.format(Locale.US, "%04d-%02d", anchorYear, anchorMonth)
        val sm = startCal.get(Calendar.MONTH) + 1
        val sd = startCal.get(Calendar.DAY_OF_MONTH)
        val em = endCal.get(Calendar.MONTH) + 1
        val ed = endCal.get(Calendar.DAY_OF_MONTH)
        val shortRange = String.format(Locale.US, "%02d.%02d - %02d.%02d", sm, sd, em, ed)
        val displayTitle = if (safePayday == 1) {
            "${anchorYear}年${anchorMonth}月"
        } else {
            "${anchorMonth}月周期 ($shortRange)"
        }

        return BillingCycleRange(
            anchorYear = anchorYear,
            anchorMonth = anchorMonth,
            paydayStartDay = safePayday,
            startMillis = startCal.timeInMillis,
            endMillis = endCal.timeInMillis,
            cycleKey = cycleKey,
            displayTitle = displayTitle,
            shortRangeLabel = shortRange,
            totalDays = totalDays
        )
    }

    fun filterTransactionsInCycle(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        cycle: BillingCycleRange
    ): List<TransactionEntity> =
        allTransactions.filter { it.ledgerId == ledgerId && cycle.contains(it.timestamp) }

    fun filterTransactionsInYear(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        year: Int
    ): List<TransactionEntity> {
        val cal = Calendar.getInstance()
        return allTransactions.filter { tx ->
            cal.timeInMillis = tx.timestamp
            tx.ledgerId == ledgerId && cal.get(Calendar.YEAR) == year
        }
    }
}

data class DailyBudgetAllowance(
    val baseBudget: Double,
    val carryInRollover: Double,
    val effectiveBudget: Double,
    val currentSpent: Double,
    val remainingBudget: Double,
    val remainingDays: Int,
    val dailyAllowance: Double,
    val baselineDaily: Double,
    val isOverBudget: Boolean,
    val rolloverActive: Boolean
)

object BudgetRolloverEngine {

    fun calculateDailyAllowance(
        allTransactions: List<TransactionEntity>,
        budgets: List<BudgetEntity>,
        ledgerId: Long,
        currentCycle: BillingCycleRange,
        globalRolloverEnabled: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): DailyBudgetAllowance? {
        val currentBudget = budgets.firstOrNull {
            it.ledgerId == ledgerId && it.monthKey == currentCycle.cycleKey && it.categoryId == "ALL"
        } ?: return null

        val rolloverActive = globalRolloverEnabled || currentBudget.rolloverEnabled
        val (prevY, prevM) = BillingCycleEngine.shiftAnchor(currentCycle.anchorYear, currentCycle.anchorMonth, -1)
        val prevCycle = BillingCycleEngine.cycleFor(prevY, prevM, currentCycle.paydayStartDay)

        val carryIn = if (rolloverActive) {
            val prevBudget = budgets.firstOrNull {
                it.ledgerId == ledgerId && it.monthKey == prevCycle.cycleKey && it.categoryId == "ALL"
            }
            if (prevBudget != null && prevBudget.limitAmount > 0.0) {
                val prevSpent = BillingCycleEngine.filterTransactionsInCycle(allTransactions, ledgerId, prevCycle)
                    .sumOf { it.netExpenseCny }
                MoneyMath.roundCents(prevBudget.limitAmount - prevSpent)
            } else 0.0
        } else 0.0

        val currentSpent = MoneyMath.roundCents(
            BillingCycleEngine.filterTransactionsInCycle(allTransactions, ledgerId, currentCycle)
                .sumOf { it.netExpenseCny }
        )
        val effectiveBudget = MoneyMath.roundCents((currentBudget.limitAmount + carryIn).coerceAtLeast(0.0))
        val remainingBudget = MoneyMath.roundCents(effectiveBudget - currentSpent)
        val remainingDays = currentCycle.remainingDaysInclusive(nowMillis)
        val baselineDaily = MoneyMath.roundCents(currentBudget.limitAmount / currentCycle.totalDays.coerceAtLeast(1))
        val dailyAllowance = if (remainingBudget > 0.0 && remainingDays > 0) {
            MoneyMath.roundCents(remainingBudget / remainingDays)
        } else 0.0

        return DailyBudgetAllowance(
            baseBudget = currentBudget.limitAmount,
            carryInRollover = carryIn,
            effectiveBudget = effectiveBudget,
            currentSpent = currentSpent,
            remainingBudget = remainingBudget,
            remainingDays = remainingDays,
            dailyAllowance = dailyAllowance,
            baselineDaily = baselineDaily,
            isOverBudget = remainingBudget < 0.0,
            rolloverActive = rolloverActive
        )
    }
}

// --- Habit Analytics & Visualization Models ---

data class CategoryStat(
    val category: CategoryInfo,
    val amount: Double,
    val txCount: Int,
    val sharePct: Float,
    val momDeltaPct: Double?,
    val yoyDeltaPct: Double?
)

data class PeriodComparisonSummary(
    val currentTotal: Double,
    val prevPeriodTotal: Double,
    val momPct: Double?,
    val prevYearTotal: Double,
    val yoyPct: Double?
)

data class CycleTrendPoint(
    val label: String,
    val monthKey: String,
    val netExpense: Double,
    val income: Double,
    val netSavings: Double
)

data class HeatmapDayCell(
    val dayStartMillis: Long,
    val dayOfMonth: Int,
    val monthNumber: Int,
    val dayOfWeekMon1: Int, // 1 = Mon .. 7 = Sun
    val amount: Double,
    val txCount: Int,
    val intensityLevel: Int, // 0..4
    val isWeekend: Boolean,
    val isToday: Boolean
)

data class WeekdayWeekendSummary(
    val weekdayAvg: Double,
    val weekendAvg: Double,
    val weekdayTotal: Double,
    val weekendTotal: Double,
    val weekdayDaysCount: Int,
    val weekendDaysCount: Int,
    val weekendVsWeekdayDiffPct: Double?
)

data class SpendingAnomalyAlert(
    val category: CategoryInfo,
    val currentAmount: Double,
    val baselineAvg: Double,
    val spikePct: Double
)

data class TagStat(
    val tag: String,
    val amount: Double,
    val txCount: Int,
    val topCategoryId: String
)

object HabitAnalyticsEngine {

    fun flowAmount(tx: TransactionEntity, targetType: String): Double = when (targetType) {
        "EXPENSE" -> tx.netExpenseCny
        "INCOME" -> if (tx.type == "INCOME") tx.amountCny else 0.0
        else -> 0.0
    }

    fun computePercentDelta(current: Double, baseline: Double): Double? {
        if (baseline <= 0.01) return null
        return MoneyMath.roundCents(((current - baseline) / baseline) * 100.0)
    }

    fun computeCategoryBreakdown(
        currentTxs: List<TransactionEntity>,
        prevPeriodTxs: List<TransactionEntity>,
        prevYearTxs: List<TransactionEntity>,
        targetType: String
    ): List<CategoryStat> {
        val currentMap = currentTxs.filter { it.type == targetType }
            .groupBy { it.categoryId }
        val prevMap = prevPeriodTxs.filter { it.type == targetType }
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> MoneyMath.roundCents(list.sumOf { flowAmount(it, targetType) }) }
        val yoyMap = prevYearTxs.filter { it.type == targetType }
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> MoneyMath.roundCents(list.sumOf { flowAmount(it, targetType) }) }

        val rawEntries = currentMap.map { (catId, list) ->
            val sum = MoneyMath.roundCents(list.sumOf { flowAmount(it, targetType) })
            Triple(catId, sum, list.size)
        }.filter { it.second > 0.0 }
            .sortedByDescending { it.second }

        val grandTotal = rawEntries.sumOf { it.second }.coerceAtLeast(0.01)
        return rawEntries.map { (catId, sum, count) ->
            val prev = prevMap[catId] ?: 0.0
            val yoy = yoyMap[catId] ?: 0.0
            CategoryStat(
                category = FinanceCatalog.findCategory(catId),
                amount = sum,
                txCount = count,
                sharePct = ((sum / grandTotal) * 100.0).toFloat(),
                momDeltaPct = computePercentDelta(sum, prev),
                yoyDeltaPct = computePercentDelta(sum, yoy)
            )
        }
    }

    fun computePeriodComparison(
        currentTxs: List<TransactionEntity>,
        prevPeriodTxs: List<TransactionEntity>,
        prevYearTxs: List<TransactionEntity>,
        targetType: String
    ): PeriodComparisonSummary {
        val cur = MoneyMath.roundCents(currentTxs.filter { it.type == targetType }.sumOf { flowAmount(it, targetType) })
        val prev = MoneyMath.roundCents(prevPeriodTxs.filter { it.type == targetType }.sumOf { flowAmount(it, targetType) })
        val yoy = MoneyMath.roundCents(prevYearTxs.filter { it.type == targetType }.sumOf { flowAmount(it, targetType) })
        return PeriodComparisonSummary(
            currentTotal = cur,
            prevPeriodTotal = prev,
            momPct = computePercentDelta(cur, prev),
            prevYearTotal = yoy,
            yoyPct = computePercentDelta(cur, yoy)
        )
    }

    fun computeSixMonthTrend(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        anchorYear: Int,
        anchorMonth: Int,
        paydayStartDay: Int
    ): List<CycleTrendPoint> {
        return (-5..0).map { offset ->
            val (y, m) = BillingCycleEngine.shiftAnchor(anchorYear, anchorMonth, offset)
            val cycle = BillingCycleEngine.cycleFor(y, m, paydayStartDay)
            val txs = BillingCycleEngine.filterTransactionsInCycle(allTransactions, ledgerId, cycle)
            val exp = MoneyMath.roundCents(txs.sumOf { it.netExpenseCny })
            val inc = MoneyMath.roundCents(txs.filter { it.type == "INCOME" }.sumOf { it.amountCny })
            CycleTrendPoint(
                label = "${m}月",
                monthKey = cycle.cycleKey,
                netExpense = exp,
                income = inc,
                netSavings = MoneyMath.roundCents(inc - exp)
            )
        }
    }

    fun computeCalendarHeatmap(
        cycleTxs: List<TransactionEntity>,
        cycle: BillingCycleRange,
        targetType: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<HeatmapDayCell> {
        val byDay = mutableMapOf<Long, Pair<Double, Int>>()
        cycleTxs.filter { it.type == targetType }.forEach { tx ->
            val amt = flowAmount(tx, targetType)
            if (amt > 0.0) {
                val dayFloor = BillingCycleRange.dayStartMillis(tx.timestamp)
                val cur = byDay[dayFloor]
                byDay[dayFloor] = MoneyMath.roundCents((cur?.first ?: 0.0) + amt) to ((cur?.second ?: 0) + 1)
            }
        }
        val positiveValues = byDay.values.map { it.first }.filter { it > 0.0 }.sorted()
        val p25 = quantile(positiveValues, 0.25)
        val p50 = quantile(positiveValues, 0.50)
        val p75 = quantile(positiveValues, 0.75)

        val todayFloor = BillingCycleRange.dayStartMillis(nowMillis)
        val cal = Calendar.getInstance().apply { timeInMillis = cycle.startMillis }

        return (0 until cycle.totalDays).map { idx ->
            if (idx > 0) cal.add(Calendar.DAY_OF_MONTH, 1)
            val dayFloor = BillingCycleRange.dayStartMillis(cal.timeInMillis)
            val dom = cal.get(Calendar.DAY_OF_MONTH)
            val monthNum = cal.get(Calendar.MONTH) + 1
            val calDow = cal.get(Calendar.DAY_OF_WEEK)
            val mon1 = if (calDow == Calendar.SUNDAY) 7 else (calDow - 1)
            val entry = byDay[dayFloor]
            val amt = entry?.first ?: 0.0
            val count = entry?.second ?: 0
            val level = when {
                amt <= 0.0 -> 0
                positiveValues.size <= 1 || amt <= p25 -> 1
                amt <= p50 -> 2
                amt <= p75 -> 3
                else -> 4
            }
            HeatmapDayCell(
                dayStartMillis = dayFloor,
                dayOfMonth = dom,
                monthNumber = monthNum,
                dayOfWeekMon1 = mon1,
                amount = amt,
                txCount = count,
                intensityLevel = level,
                isWeekend = mon1 >= 6,
                isToday = dayFloor == todayFloor
            )
        }
    }

    fun computeWeekdayVsWeekend(
        heatmap: List<HeatmapDayCell>,
        nowMillis: Long = System.currentTimeMillis()
    ): WeekdayWeekendSummary {
        val todayFloor = BillingCycleRange.dayStartMillis(nowMillis)
        // Consider elapsed days up to today (or all days if historical cycle)
        val hasFutureDays = heatmap.any { it.dayStartMillis > todayFloor }
        val activeCells = if (hasFutureDays) {
            heatmap.filter { it.dayStartMillis <= todayFloor }.ifEmpty { heatmap }
        } else {
            heatmap
        }
        val weekdays = activeCells.filter { !it.isWeekend }
        val weekends = activeCells.filter { it.isWeekend }

        val wdTotal = MoneyMath.roundCents(weekdays.sumOf { it.amount })
        val weTotal = MoneyMath.roundCents(weekends.sumOf { it.amount })
        val wdAvg = if (weekdays.isNotEmpty()) MoneyMath.roundCents(wdTotal / weekdays.size) else 0.0
        val weAvg = if (weekends.isNotEmpty()) MoneyMath.roundCents(weTotal / weekends.size) else 0.0

        return WeekdayWeekendSummary(
            weekdayAvg = wdAvg,
            weekendAvg = weAvg,
            weekdayTotal = wdTotal,
            weekendTotal = weTotal,
            weekdayDaysCount = weekdays.size,
            weekendDaysCount = weekends.size,
            weekendVsWeekdayDiffPct = computePercentDelta(weAvg, wdAvg)
        )
    }

    fun detectSpendingAnomalies(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        currentCycle: BillingCycleRange,
        minBaselineThreshold: Double = 100.0
    ): List<SpendingAnomalyAlert> {
        val currentTxs = BillingCycleEngine.filterTransactionsInCycle(allTransactions, ledgerId, currentCycle)
        val currentByCat = currentTxs.filter { it.type == "EXPENSE" }
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> MoneyMath.roundCents(list.sumOf { it.netExpenseCny }) }
        if (currentByCat.isEmpty()) return emptyList()

        // Trailing 3 complete cycles baseline per category
        val baselineSamples = mutableMapOf<String, MutableList<Double>>()
        for (offset in -3..-1) {
            val (py, pm) = BillingCycleEngine.shiftAnchor(currentCycle.anchorYear, currentCycle.anchorMonth, offset)
            val prevCycle = BillingCycleEngine.cycleFor(py, pm, currentCycle.paydayStartDay)
            val prevTxs = BillingCycleEngine.filterTransactionsInCycle(allTransactions, ledgerId, prevCycle)
            val prevCatTotals = prevTxs.filter { it.type == "EXPENSE" }
                .groupBy { it.categoryId }
                .mapValues { (_, list) -> MoneyMath.roundCents(list.sumOf { it.netExpenseCny }) }
            prevCatTotals.forEach { (catId, sum) ->
                if (sum > 0.0) {
                    baselineSamples.getOrPut(catId) { mutableListOf() }.add(sum)
                }
            }
        }

        return currentByCat.mapNotNull { (catId, curAmt) ->
            val samples = baselineSamples[catId].orEmpty()
            if (samples.isEmpty()) return@mapNotNull null
            val baselineAvg = MoneyMath.roundCents(samples.average())
            if (baselineAvg < minBaselineThreshold || curAmt < baselineAvg * 1.35) return@mapNotNull null
            val spikePct = MoneyMath.roundCents(((curAmt - baselineAvg) / baselineAvg) * 100.0)
            SpendingAnomalyAlert(
                category = FinanceCatalog.findCategory(catId),
                currentAmount = curAmt,
                baselineAvg = baselineAvg,
                spikePct = spikePct
            )
        }.sortedByDescending { it.spikePct }
    }

    const val TAG_SLICE_PREFIX = "tag::"
    const val UNTAGGED_SLICE_ID = "tag::__untagged__"

    fun filterByDimension(
        txs: List<TransactionEntity>,
        categoryId: String? = null,
        tag: String? = null
    ): List<TransactionEntity> {
        if (categoryId == null && tag == null) return txs
        return txs.filter { tx ->
            val catOk = categoryId == null || tx.categoryId == categoryId
            val tagOk = when (tag) {
                null -> true
                "__untagged__" -> tx.parsedTags.isEmpty()
                else -> tag in tx.parsedTags
            }
            catOk && tagOk
        }
    }

    /**
     * Computes Donut-chart-ready slices grouped by #Tag (with MoM/YoY deltas and curated Morandi palette),
     * enabling seamless "按分类" vs "按标签" switching on the Spending Composition chart.
     */
    fun computeTagBreakdownAsSlices(
        currentTxs: List<TransactionEntity>,
        prevPeriodTxs: List<TransactionEntity>,
        prevYearTxs: List<TransactionEntity>,
        targetType: String
    ): List<CategoryStat> {
        fun bucketize(txs: List<TransactionEntity>): Map<String, Pair<Double, Int>> {
            val map = linkedMapOf<String, Pair<Double, Int>>()
            txs.filter { it.type == targetType }.forEach { tx ->
                val amt = flowAmount(tx, targetType)
                if (amt > 0.0) {
                    val tags = tx.parsedTags
                    if (tags.isEmpty()) {
                        val prev = map["__untagged__"]
                        map["__untagged__"] = MoneyMath.roundCents((prev?.first ?: 0.0) + amt) to ((prev?.second ?: 0) + 1)
                    } else {
                        tags.forEach { tag ->
                            val prev = map[tag]
                            map[tag] = MoneyMath.roundCents((prev?.first ?: 0.0) + amt) to ((prev?.second ?: 0) + 1)
                        }
                    }
                }
            }
            return map
        }

        val currentMap = bucketize(currentTxs)
        if (currentMap.isEmpty()) return emptyList()
        val prevMap = bucketize(prevPeriodTxs)
        val yoyMap = bucketize(prevYearTxs)

        val sorted = currentMap.entries
            .filter { it.value.first > 0.0 }
            .sortedByDescending { it.value.first }

        val grandTotal = sorted.sumOf { it.value.first }.coerceAtLeast(0.01)
        val palette = FinanceCatalog.customColorPalette

        return sorted.mapIndexed { idx, (tagKey, pair) ->
            val (sum, count) = pair
            val isUntagged = tagKey == "__untagged__"
            val displayName = if (isUntagged) "未打标签" else "#$tagKey"
            val colorHex = if (isUntagged) 0xFF7D7A74L else palette[idx % palette.size]
            val pseudoCat = CategoryInfo(
                id = if (isUntagged) UNTAGGED_SLICE_ID else "$TAG_SLICE_PREFIX$tagKey",
                name = displayName,
                type = targetType,
                icon = com.example.ui.components.LumaIcons.Label,
                color = androidx.compose.ui.graphics.Color(colorHex),
                keywords = emptyList()
            )
            CategoryStat(
                category = pseudoCat,
                amount = sum,
                txCount = count,
                sharePct = ((sum / grandTotal) * 100.0).toFloat(),
                momDeltaPct = computePercentDelta(sum, prevMap[tagKey]?.first ?: 0.0),
                yoyDeltaPct = computePercentDelta(sum, yoyMap[tagKey]?.first ?: 0.0)
            )
        }
    }

    fun computeTagStats(
        txs: List<TransactionEntity>,
        targetType: String
    ): List<TagStat> {
        val buckets = mutableMapOf<String, MutableList<Pair<TransactionEntity, Double>>>()
        txs.filter { it.type == targetType }.forEach { tx ->
            val amt = flowAmount(tx, targetType)
            if (amt > 0.0) {
                tx.parsedTags.forEach { tag ->
                    buckets.getOrPut(tag) { mutableListOf() }.add(tx to amt)
                }
            }
        }
        return buckets.map { (tag, pairs) ->
            val sum = MoneyMath.roundCents(pairs.sumOf { it.second })
            val topCat = pairs.groupBy { it.first.categoryId }
                .maxByOrNull { (_, grp) -> grp.sumOf { it.second } }
                ?.key ?: "other_exp"
            TagStat(tag = tag, amount = sum, txCount = pairs.size, topCategoryId = topCat)
        }.sortedByDescending { it.amount }
    }

    private fun quantile(sortedValues: List<Double>, q: Double): Double {
        if (sortedValues.isEmpty()) return 0.0
        val idx = ((sortedValues.size - 1) * q).toInt().coerceIn(0, sortedValues.lastIndex)
        return sortedValues[idx]
    }
}

// --- Multi-Dimensional Combined Filtering & Sorting ---

enum class LedgerTypeFilter(val label: String) {
    ALL("全部"),
    EXPENSE("仅支出"),
    INCOME("仅收入"),
    REFUND("仅退款"),
    REIMBURSE("待报销/AA")
}

enum class LedgerSortOrder(val label: String) {
    TIME_DESC("时间最新"),
    TIME_ASC("时间最早"),
    AMOUNT_DESC("金额从高到低"),
    AMOUNT_ASC("金额从低到高")
}

data class LedgerFilterCriteria(
    val typeFilter: LedgerTypeFilter = LedgerTypeFilter.ALL,
    val searchQuery: String = "",
    val accountIds: Set<Long> = emptySet(),
    val currencies: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val minAmount: Double? = null,
    val maxAmount: Double? = null,
    val sortOrder: LedgerSortOrder = LedgerSortOrder.TIME_DESC
) {
    val activeDimensionCount: Int
        get() = listOf(
            accountIds.isNotEmpty(),
            currencies.isNotEmpty(),
            tags.isNotEmpty(),
            minAmount != null || maxAmount != null,
            sortOrder != LedgerSortOrder.TIME_DESC
        ).count { it }
}

data class LedgerFilterResult(
    val transactions: List<TransactionEntity>,
    val netExpense: Double,
    val totalIncome: Double,
    val totalRefund: Double
)

object MultiFilterEngine {
    fun filterAndSort(
        transactions: List<TransactionEntity>,
        criteria: LedgerFilterCriteria
    ): LedgerFilterResult {
        val q = criteria.searchQuery.trim()
        val filtered = transactions.filter { tx ->
            val matchesType = when (criteria.typeFilter) {
                LedgerTypeFilter.ALL -> true
                LedgerTypeFilter.EXPENSE -> tx.type == "EXPENSE"
                LedgerTypeFilter.INCOME -> tx.type == "INCOME"
                LedgerTypeFilter.REFUND -> tx.type == "REFUND"
                LedgerTypeFilter.REIMBURSE -> tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA"
            }
            val matchesAccount = criteria.accountIds.isEmpty() ||
                tx.accountId in criteria.accountIds ||
                (tx.targetAccountId != null && tx.targetAccountId in criteria.accountIds)
            val matchesCurrency = criteria.currencies.isEmpty() || tx.currencyCode in criteria.currencies
            val txTags = tx.parsedTags
            val matchesTags = criteria.tags.isEmpty() || criteria.tags.all { it in txTags }
            val effectiveAmt = if (tx.type == "EXPENSE") tx.netExpenseCny else tx.amountCny
            val matchesMin = criteria.minAmount == null || effectiveAmt >= criteria.minAmount - 0.001
            val matchesMax = criteria.maxAmount == null || effectiveAmt <= criteria.maxAmount + 0.001
            val matchesQuery = q.isBlank() ||
                tx.note.contains(q, ignoreCase = true) ||
                FinanceCatalog.findCategory(tx.categoryId).name.contains(q, ignoreCase = true) ||
                txTags.any { it.contains(q.removePrefix("#"), ignoreCase = true) }

            matchesType && matchesAccount && matchesCurrency && matchesTags && matchesMin && matchesMax && matchesQuery
        }

        val sorted = when (criteria.sortOrder) {
            LedgerSortOrder.TIME_DESC -> filtered.sortedWith(compareByDescending<TransactionEntity> { it.timestamp }.thenByDescending { it.id })
            LedgerSortOrder.TIME_ASC -> filtered.sortedWith(compareBy<TransactionEntity> { it.timestamp }.thenBy { it.id })
            LedgerSortOrder.AMOUNT_DESC -> filtered.sortedByDescending { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
            LedgerSortOrder.AMOUNT_ASC -> filtered.sortedBy { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
        }

        val netExp = MoneyMath.roundCents(sorted.sumOf { it.netExpenseCny })
        val inc = MoneyMath.roundCents(sorted.filter { it.type == "INCOME" }.sumOf { it.amountCny })
        val refund = MoneyMath.roundCents(sorted.filter { it.type == "REFUND" }.sumOf { it.amountCny })

        return LedgerFilterResult(
            transactions = sorted,
            netExpense = netExp,
            totalIncome = inc,
            totalRefund = refund
        )
    }
}
