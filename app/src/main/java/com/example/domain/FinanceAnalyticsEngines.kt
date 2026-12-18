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
        val cal = Calendar.getInstance()
        val nowDayStart = dayStartMillisWith(cal, nowMillis)
        val cycleStartDay = dayStartMillisWith(cal, startMillis)
        val cycleEndDay = dayStartMillisWith(cal, endMillis)
        if (nowDayStart < cycleStartDay) return totalDays
        if (nowDayStart > cycleEndDay) return 0
        return daysBetweenInclusive(nowDayStart, cycleEndDay).coerceIn(1, totalDays)
    }

    fun elapsedDaysInclusive(nowMillis: Long): Int {
        val cal = Calendar.getInstance()
        val nowDayStart = dayStartMillisWith(cal, nowMillis)
        val cycleStartDay = dayStartMillisWith(cal, startMillis)
        val cycleEndDay = dayStartMillisWith(cal, endMillis)
        if (nowDayStart < cycleStartDay) return 0
        if (nowDayStart > cycleEndDay) return totalDays
        return daysBetweenInclusive(cycleStartDay, nowDayStart).coerceIn(1, totalDays)
    }

    companion object {
        const val DAY_MS = 86_400_000L
        const val HALF_DAY_MS = DAY_MS / 2L

        /**
         * DST-safe inclusive calendar-day span between two local midnight timestamps.
         * Adding HALF_DAY_MS prevents 23-hour spring-forward days from truncating down by 1 day
         * and 25-hour fall-back days from rounding up.
         */
        fun daysBetweenInclusive(startDayFloor: Long, endDayFloor: Long): Int {
            if (endDayFloor < startDayFloor) return 0
            return ((endDayFloor - startDayFloor + HALF_DAY_MS) / DAY_MS).toInt() + 1
        }

        fun dayStartMillisWith(cal: Calendar, ts: Long): Long {
            cal.timeInMillis = ts
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }

        fun dayStartMillis(ts: Long): Long = dayStartMillisWith(Calendar.getInstance(), ts)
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

    /**
     * Computes exact local [Jan 1 00:00:00.000, Dec 31 23:59:59.999] epoch bounds for [year] once,
     * enabling O(N) pure-Long timestamp range checks instead of per-transaction Calendar decomposition.
     */
    fun yearBoundsMillis(year: Int): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = cal.timeInMillis
        cal.set(Calendar.MONTH, Calendar.DECEMBER)
        cal.set(Calendar.DAY_OF_MONTH, 31)
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
        return startMs to cal.timeInMillis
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
        val startDayFloor = startCal.timeInMillis
        val endCal = (startCal.clone() as Calendar).apply {
            add(Calendar.MONTH, 1)
            add(Calendar.DAY_OF_MONTH, -1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endDayFloor = endCal.timeInMillis
        endCal.set(Calendar.HOUR_OF_DAY, 23)
        endCal.set(Calendar.MINUTE, 59)
        endCal.set(Calendar.SECOND, 59)
        endCal.set(Calendar.MILLISECOND, 999)

        val totalDays = BillingCycleRange.daysBetweenInclusive(startDayFloor, endDayFloor).coerceIn(28, 31)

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
            startMillis = startDayFloor,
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
    ): List<TransactionEntity> {
        val start = cycle.startMillis
        val end = cycle.endMillis
        return allTransactions.filter { it.ledgerId == ledgerId && it.timestamp in start..end }
    }

    fun filterTransactionsInYear(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        year: Int
    ): List<TransactionEntity> {
        val (startMs, endMs) = yearBoundsMillis(year)
        return allTransactions.filter { it.ledgerId == ledgerId && it.timestamp in startMs..endMs }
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

    /**
     * Zero-scan fast path when callers (such as [LumaViewModel] single-pass dashboard reducer)
     * have already accumulated exact integer-cent spent totals for the current & previous cycles.
     */
    fun calculateDailyAllowanceFromTotals(
        budgets: List<BudgetEntity>,
        ledgerId: Long,
        currentCycle: BillingCycleRange,
        prevCycleKey: String,
        currentSpentCents: Long,
        prevCycleSpentCents: Long,
        globalRolloverEnabled: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): DailyBudgetAllowance? {
        var currentBudget: BudgetEntity? = null
        var prevBudget: BudgetEntity? = null
        for (i in budgets.indices) {
            val b = budgets[i]
            if (b.ledgerId == ledgerId && b.categoryId == "ALL") {
                if (b.monthKey == currentCycle.cycleKey) currentBudget = b
                else if (b.monthKey == prevCycleKey) prevBudget = b
            }
        }
        val activeBudget = currentBudget ?: return null

        val rolloverActive = globalRolloverEnabled || activeBudget.rolloverEnabled
        val carryInCents = if (rolloverActive && prevBudget != null && prevBudget.limitAmount > 0.0) {
            MoneyMath.toCents(prevBudget.limitAmount) - prevCycleSpentCents
        } else 0L

        val baseBudgetCents = MoneyMath.toCents(activeBudget.limitAmount)
        val effectiveBudgetCents = (baseBudgetCents + carryInCents).coerceAtLeast(0L)
        val remainingBudgetCents = effectiveBudgetCents - currentSpentCents
        val remainingDays = currentCycle.remainingDaysInclusive(nowMillis)

        val baseBudget = MoneyMath.fromCents(baseBudgetCents)
        val carryIn = MoneyMath.fromCents(carryInCents)
        val effectiveBudget = MoneyMath.fromCents(effectiveBudgetCents)
        val currentSpent = MoneyMath.fromCents(currentSpentCents)
        val remainingBudget = MoneyMath.fromCents(remainingBudgetCents)
        val baselineDaily = MoneyMath.roundCents(baseBudget / currentCycle.totalDays.coerceAtLeast(1))
        val dailyAllowance = if (remainingBudgetCents > 0L && remainingDays > 0) {
            MoneyMath.roundCents(remainingBudget / remainingDays)
        } else 0.0

        return DailyBudgetAllowance(
            baseBudget = baseBudget,
            carryInRollover = carryIn,
            effectiveBudget = effectiveBudget,
            currentSpent = currentSpent,
            remainingBudget = remainingBudget,
            remainingDays = remainingDays,
            dailyAllowance = dailyAllowance,
            baselineDaily = baselineDaily,
            isOverBudget = remainingBudgetCents < 0L,
            rolloverActive = rolloverActive
        )
    }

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
        val needPrev = rolloverActive && budgets.any {
            it.ledgerId == ledgerId && it.monthKey == prevCycle.cycleKey && it.categoryId == "ALL" && it.limitAmount > 0.0
        }

        // Single pass across allTransactions instead of two full scans + intermediate lists
        val curStart = currentCycle.startMillis
        val curEnd = currentCycle.endMillis
        val prevStart = prevCycle.startMillis
        val prevEnd = prevCycle.endMillis
        var curSpentCents = 0L
        var prevSpentCents = 0L
        for (i in allTransactions.indices) {
            val tx = allTransactions[i]
            if (tx.ledgerId != ledgerId || tx.type != "EXPENSE") continue
            val ts = tx.timestamp
            if (ts in curStart..curEnd) {
                curSpentCents += MoneyMath.toCents(tx.netExpenseCny)
            } else if (needPrev && ts in prevStart..prevEnd) {
                prevSpentCents += MoneyMath.toCents(tx.netExpenseCny)
            }
        }

        return calculateDailyAllowanceFromTotals(
            budgets = budgets,
            ledgerId = ledgerId,
            currentCycle = currentCycle,
            prevCycleKey = prevCycle.cycleKey,
            currentSpentCents = curSpentCents,
            prevCycleSpentCents = prevSpentCents,
            globalRolloverEnabled = globalRolloverEnabled,
            nowMillis = nowMillis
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

enum class TrendTimeScale(val label: String, val grainLabel: String) {
    DAY("按日", "每日走势"),
    MONTH("按月", "月度走势"),
    YEAR("按年", "年度走势")
}

data class TimeTrendPoint(
    val key: String,
    val axisLabel: String,
    val fullLabel: String,
    val amount: Double,
    val txCount: Int
)

object HabitAnalyticsEngine {

    private class CentsCountAcc(var cents: Long = 0L, var count: Int = 0)

    fun flowAmount(tx: TransactionEntity, targetType: String): Double = when (targetType) {
        "EXPENSE" -> tx.netExpenseCny
        "INCOME" -> if (tx.type == "INCOME") tx.amountCny else 0.0
        else -> 0.0
    }

    /**
     * Multi-scale chronological trend series supporting:
     * - [TrendTimeScale.DAY]: daily buckets spanning [cycle.startMillis..cycle.endMillis]
     * - [TrendTimeScale.MONTH]: 12 monthly buckets (`1月`..`12月`) across [selectedYear]
     * - [TrendTimeScale.YEAR]: chronological multi-year buckets across all years in [allLedgerTxs]
     * Optionally scoped to a single [categoryIdFilter] to trace one category across days/months/years.
     */
    fun computeMultiScaleTimeTrend(
        allLedgerTxs: List<TransactionEntity>,
        periodTxs: List<TransactionEntity>,
        targetType: String,
        scale: TrendTimeScale,
        cycle: BillingCycleRange,
        selectedYear: Int,
        categoryIdFilter: String? = null
    ): List<TimeTrendPoint> {
        val source = when (scale) {
            TrendTimeScale.DAY -> periodTxs
            TrendTimeScale.MONTH, TrendTimeScale.YEAR -> allLedgerTxs.ifEmpty { periodTxs }
        }
        val scoped = source.filter { tx ->
            if (tx.type != targetType) return@filter false
            if (categoryIdFilter != null && canonicalCategoryId(tx, targetType) != categoryIdFilter) {
                return@filter false
            }
            flowAmount(tx, targetType) > 0.0
        }

        val cal = Calendar.getInstance()
        return when (scale) {
            TrendTimeScale.YEAR -> {
                val byYear = HashMap<Int, CentsCountAcc>()
                var minYear = selectedYear
                var maxYear = selectedYear
                for (tx in scoped) {
                    cal.timeInMillis = tx.timestamp
                    val y = cal.get(Calendar.YEAR)
                    if (y < minYear) minYear = y
                    if (y > maxYear) maxYear = y
                    val cents = MoneyMath.toCents(flowAmount(tx, targetType))
                    val acc = byYear[y]
                    if (acc == null) {
                        byYear[y] = CentsCountAcc(cents, 1)
                    } else {
                        acc.cents += cents
                        acc.count++
                    }
                }
                // Ensure at least a 3-year chronological span so multi-year trend always reads naturally
                val endYear = maxOf(maxYear, selectedYear)
                val startYear = minOf(minYear, endYear - 2)
                (startYear..endYear).map { y ->
                    val acc = byYear[y]
                    TimeTrendPoint(
                        key = "$y",
                        axisLabel = "${y}年",
                        fullLabel = "${y}全年",
                        amount = acc?.let { MoneyMath.fromCents(it.cents) } ?: 0.0,
                        txCount = acc?.count ?: 0
                    )
                }
            }

            TrendTimeScale.MONTH -> {
                val monthCents = LongArray(12)
                val monthCounts = IntArray(12)
                for (tx in scoped) {
                    cal.timeInMillis = tx.timestamp
                    if (cal.get(Calendar.YEAR) != selectedYear) continue
                    val mIdx = cal.get(Calendar.MONTH).coerceIn(0, 11)
                    monthCents[mIdx] += MoneyMath.toCents(flowAmount(tx, targetType))
                    monthCounts[mIdx]++
                }
                List(12) { mIdx ->
                    val monthNum = mIdx + 1
                    TimeTrendPoint(
                        key = "${selectedYear}-${monthNum}",
                        axisLabel = "${monthNum}月",
                        fullLabel = "${selectedYear}年${monthNum}月",
                        amount = MoneyMath.fromCents(monthCents[mIdx]),
                        txCount = monthCounts[mIdx]
                    )
                }
            }

            TrendTimeScale.DAY -> {
                val byDay = HashMap<Long, CentsCountAcc>(cycle.totalDays + 2)
                for (tx in scoped) {
                    val dayFloor = BillingCycleRange.dayStartMillisWith(cal, tx.timestamp)
                    val cents = MoneyMath.toCents(flowAmount(tx, targetType))
                    val acc = byDay[dayFloor]
                    if (acc == null) {
                        byDay[dayFloor] = CentsCountAcc(cents, 1)
                    } else {
                        acc.cents += cents
                        acc.count++
                    }
                }

                cal.timeInMillis = cycle.startMillis
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)

                val totalDays = cycle.totalDays.coerceIn(1, 32)
                List(totalDays) { idx ->
                    if (idx > 0) {
                        cal.add(Calendar.DAY_OF_MONTH, 1)
                        cal.set(Calendar.HOUR_OF_DAY, 0)
                        cal.set(Calendar.MINUTE, 0)
                        cal.set(Calendar.SECOND, 0)
                        cal.set(Calendar.MILLISECOND, 0)
                    }
                    val dayFloor = cal.timeInMillis
                    val m = cal.get(Calendar.MONTH) + 1
                    val d = cal.get(Calendar.DAY_OF_MONTH)
                    val entry = byDay[dayFloor]
                    TimeTrendPoint(
                        key = "${m}-${d}",
                        axisLabel = if (d == 1 || idx == 0) "${m}/${d}" else "${d}日",
                        fullLabel = "${m}月${d}日",
                        amount = entry?.let { MoneyMath.fromCents(it.cents) } ?: 0.0,
                        txCount = entry?.count ?: 0
                    )
                }
            }
        }
    }

    /**
     * Backward-compatible wrapper delegating to [computeMultiScaleTimeTrend].
     */
    fun computeTimeTrendSeries(
        periodTxs: List<TransactionEntity>,
        targetType: String,
        isYearMode: Boolean,
        cycle: BillingCycleRange,
        selectedYear: Int,
        categoryIdFilter: String? = null
    ): List<TimeTrendPoint> = computeMultiScaleTimeTrend(
        allLedgerTxs = periodTxs,
        periodTxs = periodTxs,
        targetType = targetType,
        scale = if (isYearMode) TrendTimeScale.MONTH else TrendTimeScale.DAY,
        cycle = cycle,
        selectedYear = selectedYear,
        categoryIdFilter = categoryIdFilter
    )

    fun computePercentDelta(current: Double, baseline: Double): Double? {
        if (baseline <= 0.01) return null
        return MoneyMath.roundCents(((current - baseline) / baseline) * 100.0)
    }

    private fun canonicalCategoryId(tx: TransactionEntity, targetType: String): String =
        FinanceCatalog.findCategoryForType(tx.categoryId, targetType).id

    private fun sumByCategoryCents(txs: List<TransactionEntity>, targetType: String): HashMap<String, CentsCountAcc> {
        val map = HashMap<String, CentsCountAcc>(16)
        for (i in txs.indices) {
            val tx = txs[i]
            if (tx.type != targetType) continue
            val amtCents = MoneyMath.toCents(flowAmount(tx, targetType))
            val canonicalId = canonicalCategoryId(tx, targetType)
            val acc = map[canonicalId]
            if (acc == null) {
                map[canonicalId] = CentsCountAcc(amtCents, 1)
            } else {
                acc.cents += amtCents
                acc.count++
            }
        }
        return map
    }

    fun computeCategoryBreakdown(
        currentTxs: List<TransactionEntity>,
        prevPeriodTxs: List<TransactionEntity>,
        prevYearTxs: List<TransactionEntity>,
        targetType: String
    ): List<CategoryStat> {
        val currentMap = sumByCategoryCents(currentTxs, targetType)
        if (currentMap.isEmpty()) return emptyList()
        val prevMap = if (prevPeriodTxs.isEmpty()) emptyMap() else sumByCategoryCents(prevPeriodTxs, targetType)
        val yoyMap = if (prevYearTxs.isEmpty()) emptyMap() else sumByCategoryCents(prevYearTxs, targetType)

        val rawEntries = ArrayList<Triple<String, Double, Int>>(currentMap.size)
        var grandTotalCents = 0L
        currentMap.forEach { (catId, acc) ->
            if (acc.cents > 0L) {
                grandTotalCents += acc.cents
                rawEntries.add(Triple(catId, MoneyMath.fromCents(acc.cents), acc.count))
            }
        }
        rawEntries.sortByDescending { it.second }

        val grandTotal = MoneyMath.fromCents(grandTotalCents).coerceAtLeast(0.01)
        return rawEntries.map { (catId, sum, count) ->
            val prev = prevMap[catId]?.let { MoneyMath.fromCents(it.cents) } ?: 0.0
            val yoy = yoyMap[catId]?.let { MoneyMath.fromCents(it.cents) } ?: 0.0
            CategoryStat(
                category = FinanceCatalog.findCategoryForType(catId, targetType),
                amount = sum,
                txCount = count,
                sharePct = ((sum / grandTotal) * 100.0).toFloat(),
                momDeltaPct = computePercentDelta(sum, prev),
                yoyDeltaPct = computePercentDelta(sum, yoy)
            )
        }
    }

    private fun sumFlowCents(txs: List<TransactionEntity>, targetType: String): Long {
        var total = 0L
        for (i in txs.indices) {
            val tx = txs[i]
            if (tx.type == targetType) {
                total += MoneyMath.toCents(flowAmount(tx, targetType))
            }
        }
        return total
    }

    fun computePeriodComparison(
        currentTxs: List<TransactionEntity>,
        prevPeriodTxs: List<TransactionEntity>,
        prevYearTxs: List<TransactionEntity>,
        targetType: String
    ): PeriodComparisonSummary {
        val cur = MoneyMath.fromCents(sumFlowCents(currentTxs, targetType))
        val prev = MoneyMath.fromCents(sumFlowCents(prevPeriodTxs, targetType))
        val yoy = MoneyMath.fromCents(sumFlowCents(prevYearTxs, targetType))
        return PeriodComparisonSummary(
            currentTotal = cur,
            prevPeriodTotal = prev,
            momPct = computePercentDelta(cur, prev),
            prevYearTotal = yoy,
            yoyPct = computePercentDelta(cur, yoy)
        )
    }

    /**
     * Single-pass O(N) 6-cycle trend engine:
     * Precomputes the 6 billing cycle bounds and scans [allTransactions] ONCE with
     * zero intermediate list allocations and exact integer-cent accumulators.
     */
    fun computeSixMonthTrend(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        anchorYear: Int,
        anchorMonth: Int,
        paydayStartDay: Int
    ): List<CycleTrendPoint> {
        val cycles = Array(6) { idx ->
            val offset = idx - 5
            val (y, m) = BillingCycleEngine.shiftAnchor(anchorYear, anchorMonth, offset)
            BillingCycleEngine.cycleFor(y, m, paydayStartDay)
        }
        val starts = LongArray(6) { cycles[it].startMillis }
        val ends = LongArray(6) { cycles[it].endMillis }
        val minStart = starts[0]
        val maxEnd = ends[5]

        val expCents = LongArray(6)
        val incCents = LongArray(6)

        for (i in allTransactions.indices) {
            val tx = allTransactions[i]
            if (tx.ledgerId != ledgerId) continue
            val ts = tx.timestamp
            if (ts < minStart || ts > maxEnd) continue
            // Scan newest -> oldest (most transactions sit in recent cycles)
            for (b in 5 downTo 0) {
                if (ts in starts[b]..ends[b]) {
                    if (tx.type == "EXPENSE") {
                        expCents[b] += MoneyMath.toCents(tx.netExpenseCny)
                    } else if (tx.type == "INCOME") {
                        incCents[b] += MoneyMath.toCents(tx.amountCny)
                    }
                    break
                }
            }
        }

        return List(6) { b ->
            val cycle = cycles[b]
            val exp = MoneyMath.fromCents(expCents[b])
            val inc = MoneyMath.fromCents(incCents[b])
            CycleTrendPoint(
                label = "${cycle.anchorMonth}月",
                monthKey = cycle.cycleKey,
                netExpense = exp,
                income = inc,
                netSavings = MoneyMath.fromCents(incCents[b] - expCents[b])
            )
        }
    }

    fun computeCalendarHeatmap(
        cycleTxs: List<TransactionEntity>,
        cycle: BillingCycleRange,
        targetType: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<HeatmapDayCell> {
        val cal = Calendar.getInstance()
        val byDay = HashMap<Long, CentsCountAcc>(cycle.totalDays)
        for (i in cycleTxs.indices) {
            val tx = cycleTxs[i]
            if (tx.type != targetType) continue
            val amtCents = MoneyMath.toCents(flowAmount(tx, targetType))
            if (amtCents > 0L) {
                val dayFloor = BillingCycleRange.dayStartMillisWith(cal, tx.timestamp)
                val acc = byDay[dayFloor]
                if (acc == null) {
                    byDay[dayFloor] = CentsCountAcc(amtCents, 1)
                } else {
                    acc.cents += amtCents
                    acc.count++
                }
            }
        }
        val positiveValues = ArrayList<Double>(byDay.size)
        byDay.values.forEach { if (it.cents > 0L) positiveValues.add(MoneyMath.fromCents(it.cents)) }
        positiveValues.sort()
        val p25 = quantile(positiveValues, 0.25)
        val p50 = quantile(positiveValues, 0.50)
        val p75 = quantile(positiveValues, 0.75)

        val todayFloor = BillingCycleRange.dayStartMillisWith(cal, nowMillis)
        cal.timeInMillis = cycle.startMillis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)

        return List(cycle.totalDays) { idx ->
            if (idx > 0) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
            }
            val dayFloor = cal.timeInMillis
            val dom = cal.get(Calendar.DAY_OF_MONTH)
            val monthNum = cal.get(Calendar.MONTH) + 1
            val calDow = cal.get(Calendar.DAY_OF_WEEK)
            val mon1 = if (calDow == Calendar.SUNDAY) 7 else (calDow - 1)
            val entry = byDay[dayFloor]
            val amt = if (entry != null) MoneyMath.fromCents(entry.cents) else 0.0
            val count = entry?.count ?: 0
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
        var wdCents = 0L
        var weCents = 0L
        var wdDays = 0
        var weDays = 0
        for (i in activeCells.indices) {
            val cell = activeCells[i]
            if (cell.isWeekend) {
                weCents += MoneyMath.toCents(cell.amount)
                weDays++
            } else {
                wdCents += MoneyMath.toCents(cell.amount)
                wdDays++
            }
        }

        val wdTotal = MoneyMath.fromCents(wdCents)
        val weTotal = MoneyMath.fromCents(weCents)
        val wdAvg = if (wdDays > 0) MoneyMath.roundCents(wdTotal / wdDays) else 0.0
        val weAvg = if (weDays > 0) MoneyMath.roundCents(weTotal / weDays) else 0.0

        return WeekdayWeekendSummary(
            weekdayAvg = wdAvg,
            weekendAvg = weAvg,
            weekdayTotal = wdTotal,
            weekendTotal = weTotal,
            weekdayDaysCount = wdDays,
            weekendDaysCount = weDays,
            weekendVsWeekdayDiffPct = computePercentDelta(weAvg, wdAvg)
        )
    }

    /**
     * Single-pass O(N) spending anomaly detector comparing [currentCycle] against
     * the trailing 3 complete billing cycles in one scan of [allTransactions].
     */
    fun detectSpendingAnomalies(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        currentCycle: BillingCycleRange,
        minBaselineThreshold: Double = 100.0
    ): List<SpendingAnomalyAlert> {
        val prevStarts = LongArray(3)
        val prevEnds = LongArray(3)
        for (i in 0 until 3) {
            val (py, pm) = BillingCycleEngine.shiftAnchor(currentCycle.anchorYear, currentCycle.anchorMonth, i - 3)
            val prevCycle = BillingCycleEngine.cycleFor(py, pm, currentCycle.paydayStartDay)
            prevStarts[i] = prevCycle.startMillis
            prevEnds[i] = prevCycle.endMillis
        }
        val curStart = currentCycle.startMillis
        val curEnd = currentCycle.endMillis
        val minStart = prevStarts[0]
        val maxEnd = curEnd

        val currentByCatCents = HashMap<String, Long>(16)
        val prevByCatCents = Array(3) { HashMap<String, Long>(16) }

        for (i in allTransactions.indices) {
            val tx = allTransactions[i]
            if (tx.ledgerId != ledgerId || tx.type != "EXPENSE") continue
            val ts = tx.timestamp
            if (ts < minStart || ts > maxEnd) continue
            val netCents = MoneyMath.toCents(tx.netExpenseCny)
            if (netCents <= 0L) continue
            val canonicalCatId = canonicalCategoryId(tx, "EXPENSE")
            if (ts in curStart..curEnd) {
                currentByCatCents[canonicalCatId] = (currentByCatCents[canonicalCatId] ?: 0L) + netCents
            } else {
                for (b in 2 downTo 0) {
                    if (ts in prevStarts[b]..prevEnds[b]) {
                        val map = prevByCatCents[b]
                        map[canonicalCatId] = (map[canonicalCatId] ?: 0L) + netCents
                        break
                    }
                }
            }
        }
        if (currentByCatCents.isEmpty()) return emptyList()

        val alerts = ArrayList<SpendingAnomalyAlert>()
        currentByCatCents.forEach { (catId, curCents) ->
            var sampleSumCents = 0L
            var sampleCount = 0
            for (b in 0 until 3) {
                val c = prevByCatCents[b][catId] ?: 0L
                if (c > 0L) {
                    sampleSumCents += c
                    sampleCount++
                }
            }
            if (sampleCount == 0) return@forEach
            val curAmt = MoneyMath.fromCents(curCents)
            val baselineAvg = MoneyMath.roundCents(MoneyMath.fromCents(sampleSumCents) / sampleCount)
            if (baselineAvg < minBaselineThreshold || curAmt < baselineAvg * 1.35) return@forEach
            val spikePct = MoneyMath.roundCents(((curAmt - baselineAvg) / baselineAvg) * 100.0)
            alerts.add(
                SpendingAnomalyAlert(
                    category = FinanceCatalog.findCategory(catId),
                    currentAmount = curAmt,
                    baselineAvg = baselineAvg,
                    spikePct = spikePct
                )
            )
        }
        alerts.sortByDescending { it.spikePct }
        return alerts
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
            val catOk = categoryId == null ||
                tx.categoryId == categoryId ||
                FinanceCatalog.findCategoryForType(tx.categoryId, tx.type).id == categoryId
            if (!catOk) return@filter false
            when (tag) {
                null -> true
                "__untagged__" -> tx.tagsCsv.isBlank() || tx.parsedTags.isEmpty()
                else -> tx.tagsCsv.isNotBlank() && tag in tx.parsedTags
            }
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
        fun bucketize(txs: List<TransactionEntity>): LinkedHashMap<String, CentsCountAcc> {
            val map = LinkedHashMap<String, CentsCountAcc>()
            for (i in txs.indices) {
                val tx = txs[i]
                if (tx.type != targetType) continue
                val amtCents = MoneyMath.toCents(flowAmount(tx, targetType))
                if (amtCents <= 0L) continue
                val tags = tx.parsedTags
                if (tags.isEmpty()) {
                    val acc = map["__untagged__"]
                    if (acc == null) map["__untagged__"] = CentsCountAcc(amtCents, 1)
                    else { acc.cents += amtCents; acc.count++ }
                } else {
                    for (t in tags.indices) {
                        val tag = tags[t]
                        val acc = map[tag]
                        if (acc == null) map[tag] = CentsCountAcc(amtCents, 1)
                        else { acc.cents += amtCents; acc.count++ }
                    }
                }
            }
            return map
        }

        val currentMap = bucketize(currentTxs)
        if (currentMap.isEmpty()) return emptyList()
        val prevMap = if (prevPeriodTxs.isEmpty()) emptyMap() else bucketize(prevPeriodTxs)
        val yoyMap = if (prevYearTxs.isEmpty()) emptyMap() else bucketize(prevYearTxs)

        val sorted = currentMap.entries
            .filter { it.value.cents > 0L }
            .sortedByDescending { it.value.cents }

        var grandTotalCents = 0L
        sorted.forEach { grandTotalCents += it.value.cents }
        val grandTotal = MoneyMath.fromCents(grandTotalCents).coerceAtLeast(0.01)
        val palette = FinanceCatalog.customColorPalette

        return sorted.mapIndexed { idx, (tagKey, acc) ->
            val sum = MoneyMath.fromCents(acc.cents)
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
            val prevAmt = prevMap[tagKey]?.let { MoneyMath.fromCents(it.cents) } ?: 0.0
            val yoyAmt = yoyMap[tagKey]?.let { MoneyMath.fromCents(it.cents) } ?: 0.0
            CategoryStat(
                category = pseudoCat,
                amount = sum,
                txCount = acc.count,
                sharePct = ((sum / grandTotal) * 100.0).toFloat(),
                momDeltaPct = computePercentDelta(sum, prevAmt),
                yoyDeltaPct = computePercentDelta(sum, yoyAmt)
            )
        }
    }

    fun computeTagStats(
        txs: List<TransactionEntity>,
        targetType: String
    ): List<TagStat> {
        class TagAcc(var totalCents: Long = 0L, var count: Int = 0, val byCat: HashMap<String, Long> = HashMap(4))
        val buckets = HashMap<String, TagAcc>()
        for (i in txs.indices) {
            val tx = txs[i]
            if (tx.type != targetType || tx.tagsCsv.isBlank()) continue
            val amtCents = MoneyMath.toCents(flowAmount(tx, targetType))
            if (amtCents <= 0L) continue
            val tags = tx.parsedTags
            for (t in tags.indices) {
                val tag = tags[t]
                val acc = buckets.getOrPut(tag) { TagAcc() }
                acc.totalCents += amtCents
                acc.count++
                acc.byCat[tx.categoryId] = (acc.byCat[tx.categoryId] ?: 0L) + amtCents
            }
        }
        return buckets.map { (tag, acc) ->
            val topCat = acc.byCat.maxByOrNull { it.value }?.key ?: "other_exp"
            TagStat(tag = tag, amount = MoneyMath.fromCents(acc.totalCents), txCount = acc.count, topCategoryId = topCat)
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
        get() {
            var count = 0
            if (accountIds.isNotEmpty()) count++
            if (currencies.isNotEmpty()) count++
            if (tags.isNotEmpty()) count++
            if (minAmount != null || maxAmount != null) count++
            if (sortOrder != LedgerSortOrder.TIME_DESC) count++
            return count
        }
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
        val hasQuery = q.isNotEmpty()
        val qTag = if (hasQuery) q.removePrefix("#") else ""
        val hasAccountFilter = criteria.accountIds.isNotEmpty()
        val hasCurrencyFilter = criteria.currencies.isNotEmpty()
        val hasTagFilter = criteria.tags.isNotEmpty()
        val minAmt = criteria.minAmount
        val maxAmt = criteria.maxAmount
        val typeFilter = criteria.typeFilter

        val filtered = ArrayList<TransactionEntity>(transactions.size)
        var netExpCents = 0L
        var incCents = 0L
        var refundCents = 0L

        for (i in transactions.indices) {
            val tx = transactions[i]
            val matchesType = when (typeFilter) {
                LedgerTypeFilter.ALL -> true
                LedgerTypeFilter.EXPENSE -> tx.type == "EXPENSE"
                LedgerTypeFilter.INCOME -> tx.type == "INCOME"
                LedgerTypeFilter.REFUND -> tx.type == "REFUND"
                LedgerTypeFilter.REIMBURSE -> tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA"
            }
            if (!matchesType) continue

            if (hasAccountFilter &&
                tx.accountId !in criteria.accountIds &&
                (tx.targetAccountId == null || tx.targetAccountId !in criteria.accountIds)
            ) continue

            if (hasCurrencyFilter && tx.currencyCode !in criteria.currencies) continue

            if (minAmt != null || maxAmt != null) {
                val effectiveAmt = if (tx.type == "EXPENSE") tx.netExpenseCny else tx.amountCny
                if (minAmt != null && effectiveAmt < minAmt - 0.001) continue
                if (maxAmt != null && effectiveAmt > maxAmt + 0.001) continue
            }

            // Lazy tag parsing: skip CSV split unless tag filter or query needs it
            var cachedTags: List<String>? = null
            if (hasTagFilter) {
                if (tx.tagsCsv.isBlank()) continue
                val tags = tx.parsedTags
                cachedTags = tags
                if (!criteria.tags.all { it in tags }) continue
            }

            if (hasQuery) {
                val matchedNoteOrCat = tx.note.contains(q, ignoreCase = true) ||
                    FinanceCatalog.findCategory(tx.categoryId).name.contains(q, ignoreCase = true)
                if (!matchedNoteOrCat) {
                    if (tx.tagsCsv.isBlank()) continue
                    val tags = cachedTags ?: tx.parsedTags
                    if (!tags.any { it.contains(qTag, ignoreCase = true) }) continue
                }
            }

            filtered.add(tx)
            when (tx.type) {
                "EXPENSE" -> netExpCents += MoneyMath.toCents(tx.netExpenseCny)
                "INCOME" -> incCents += MoneyMath.toCents(tx.amountCny)
                "REFUND" -> refundCents += MoneyMath.toCents(tx.amountCny)
            }
        }

        val sorted = when (criteria.sortOrder) {
            LedgerSortOrder.TIME_DESC -> filtered.sortedWith(compareByDescending<TransactionEntity> { it.timestamp }.thenByDescending { it.id })
            LedgerSortOrder.TIME_ASC -> filtered.sortedWith(compareBy<TransactionEntity> { it.timestamp }.thenBy { it.id })
            LedgerSortOrder.AMOUNT_DESC -> filtered.sortedByDescending { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
            LedgerSortOrder.AMOUNT_ASC -> filtered.sortedBy { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
        }

        return LedgerFilterResult(
            transactions = sorted,
            netExpense = MoneyMath.fromCents(netExpCents),
            totalIncome = MoneyMath.fromCents(incCents),
            totalRefund = MoneyMath.fromCents(refundCents)
        )
    }
}
