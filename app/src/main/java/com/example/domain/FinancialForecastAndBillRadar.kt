package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.AccountEntity
import com.example.data.MoneyMath
import com.example.data.RecurringRuleEntity
import com.example.data.TransactionEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

@Immutable
enum class BudgetTrafficLight(val badgeLabel: String) {
    SAFE("节奏健康 · 绿灯"),
    CAUTION("临近警戒 · 黄灯"),
    DANGER("超支预警 · 红灯"),
    UNSET("趋势预测")
}

@Immutable
data class CashflowForecastReport(
    val currentSpent: Double,
    val currentIncome: Double,
    val projectedMonthExpense: Double,
    val projectedMonthBalance: Double,
    val effectiveBudget: Double?,
    val projectedBudgetDelta: Double?,
    val elapsedDays: Int,
    val remainingDays: Int,
    val totalDays: Int,
    val timeProgressPct: Float,
    val budgetUsedPct: Float,
    val dailyBurnRate: Double,
    val baselineDailyRate: Double,
    val safeDailyLimit: Double,
    val trafficLight: BudgetTrafficLight,
    val headline: String,
    val advice: String
)

object CashflowForecastEngine {

    /**
     * Computes a realistic end-of-cycle spending & net-savings projection by smoothly blending
     * the current cycle's daily burn rate with the trailing 3-cycle historical baseline so early-month
     * one-off purchases (e.g. rent on Day 1) do not distort the projection wildly.
     */
    fun computeForecast(
        allTransactions: List<TransactionEntity>,
        ledgerId: Long,
        activeCycle: BillingCycleRange,
        dailyAllowance: DailyBudgetAllowance?,
        nowMillis: Long = System.currentTimeMillis()
    ): CashflowForecastReport {
        val totalDays = activeCycle.totalDays.coerceAtLeast(1)
        val elapsedDays = activeCycle.elapsedDaysInclusive(nowMillis).coerceIn(1, totalDays)
        val remainingDays = activeCycle.remainingDaysInclusive(nowMillis).coerceIn(0, totalDays)
        val futureDays = (totalDays - elapsedDays).coerceAtLeast(0)

        var curExpCents = 0L
        var curIncCents = 0L
        val curStart = activeCycle.startMillis
        val curEnd = activeCycle.endMillis

        // Trailing 3 cycles bounds for historical daily baseline
        val prevStarts = LongArray(3)
        val prevEnds = LongArray(3)
        val prevDays = IntArray(3)
        for (i in 0 until 3) {
            val (py, pm) = BillingCycleEngine.shiftAnchor(activeCycle.anchorYear, activeCycle.anchorMonth, i - 3)
            val prevCycle = BillingCycleEngine.cycleFor(py, pm, activeCycle.paydayStartDay)
            prevStarts[i] = prevCycle.startMillis
            prevEnds[i] = prevCycle.endMillis
            prevDays[i] = prevCycle.totalDays.coerceAtLeast(1)
        }
        val prevExpCents = LongArray(3)
        val minStart = prevStarts[0]

        for (i in allTransactions.indices) {
            val tx = allTransactions[i]
            if (tx.ledgerId != ledgerId) continue
            val ts = tx.timestamp
            if (ts in curStart..curEnd) {
                when (tx.type) {
                    "EXPENSE" -> curExpCents += MoneyMath.toCents(tx.netExpenseCny)
                    "INCOME" -> curIncCents += MoneyMath.toCents(tx.amountCny)
                }
            } else if (tx.type == "EXPENSE" && ts in minStart..curStart) {
                for (b in 0 until 3) {
                    if (ts in prevStarts[b]..prevEnds[b]) {
                        prevExpCents[b] += MoneyMath.toCents(tx.netExpenseCny)
                        break
                    }
                }
            }
        }

        val currentSpent = MoneyMath.fromCents(curExpCents)
        val currentIncome = MoneyMath.fromCents(curIncCents)
        val rawCurrentDaily = currentSpent / elapsedDays.toDouble()

        var histDailySum = 0.0
        var histCount = 0
        for (b in 0 until 3) {
            if (prevExpCents[b] > 0L) {
                histDailySum += MoneyMath.fromCents(prevExpCents[b]) / prevDays[b].toDouble()
                histCount++
            }
        }
        val baselineDaily = if (histCount > 0) MoneyMath.roundCents(histDailySum / histCount) else 0.0

        // Bayesian shrinkage weight: early in cycle lean on historical baseline if available,
        // ramping up to 92% current-cycle weight by day 12+.
        val blendedFutureDaily = if (baselineDaily > 0.0) {
            val currentWeight = (elapsedDays.toDouble() / 10.0).coerceIn(0.28, 0.92)
            rawCurrentDaily * currentWeight + baselineDaily * (1.0 - currentWeight)
        } else {
            rawCurrentDaily
        }

        val projectedExp = MoneyMath.roundCents(currentSpent + blendedFutureDaily * futureDays)
        val projectedBal = MoneyMath.roundCents(currentIncome - projectedExp)
        val timeProgressPct = ((elapsedDays.toFloat() / totalDays.toFloat()) * 100f).coerceIn(0f, 100f)

        val effectiveBudget = dailyAllowance?.effectiveBudget?.takeIf { it > 0.0 }
        val budgetUsedPct = if (effectiveBudget != null) {
            ((currentSpent / effectiveBudget) * 100.0).toFloat().coerceAtLeast(0f)
        } else 0f
        val projectedDelta = effectiveBudget?.let { MoneyMath.roundCents(it - projectedExp) }
        val safeDaily = dailyAllowance?.dailyAllowance ?: if (effectiveBudget != null && remainingDays > 0) {
            MoneyMath.roundCents(((effectiveBudget - currentSpent).coerceAtLeast(0.0)) / remainingDays)
        } else 0.0

        val trafficLight = when {
            effectiveBudget == null -> BudgetTrafficLight.UNSET
            currentSpent > effectiveBudget || projectedExp > effectiveBudget * 1.03 -> BudgetTrafficLight.DANGER
            projectedExp > effectiveBudget * 0.88 || budgetUsedPct > timeProgressPct + 14f -> BudgetTrafficLight.CAUTION
            else -> BudgetTrafficLight.SAFE
        }

        val headline = when (trafficLight) {
            BudgetTrafficLight.SAFE ->
                "按当前节奏，本周期预计结余预算 ¥${String.format(Locale.US, "%.0f", (projectedDelta ?: 0.0).coerceAtLeast(0.0))}"
            BudgetTrafficLight.CAUTION ->
                "消费增速略快于时间进度，建议放缓非必要支出"
            BudgetTrafficLight.DANGER ->
                "按当前节奏预计将超支 ¥${String.format(Locale.US, "%.0f", abs(projectedDelta ?: 0.0))}"
            BudgetTrafficLight.UNSET ->
                "按当前日均 ¥${String.format(Locale.US, "%.0f", rawCurrentDaily)}，预计本周期支出 ¥${String.format(Locale.US, "%.0f", projectedExp)}"
        }

        val advice = when (trafficLight) {
            BudgetTrafficLight.SAFE ->
                "剩余 $remainingDays 天日均可安心花 ¥${String.format(Locale.US, "%.0f", safeDaily)}，保持好节奏。"
            BudgetTrafficLight.CAUTION ->
                "接下来 $remainingDays 天将日均控制在 ¥${String.format(Locale.US, "%.0f", safeDaily)} 内即可稳稳守住预算。"
            BudgetTrafficLight.DANGER ->
                if (safeDaily > 0.0) {
                    "立即收紧日常非刚需支出，剩余 $remainingDays 天建议控制在 ¥${String.format(Locale.US, "%.0f", safeDaily)}/天以内。"
                } else {
                    "本周期已触及预算上限，建议暂停冲动消费并复盘大额支出。"
                }
            BudgetTrafficLight.UNSET ->
                "在「存钱 → 预算与周期」设置本月总预算，即可开启预算红绿灯与每日安全额度守护。"
        }

        return CashflowForecastReport(
            currentSpent = currentSpent,
            currentIncome = currentIncome,
            projectedMonthExpense = projectedExp,
            projectedMonthBalance = projectedBal,
            effectiveBudget = effectiveBudget,
            projectedBudgetDelta = projectedDelta,
            elapsedDays = elapsedDays,
            remainingDays = remainingDays,
            totalDays = totalDays,
            timeProgressPct = timeProgressPct,
            budgetUsedPct = budgetUsedPct,
            dailyBurnRate = MoneyMath.roundCents(rawCurrentDaily),
            baselineDailyRate = baselineDaily,
            safeDailyLimit = safeDaily,
            trafficLight = trafficLight,
            headline = headline,
            advice = advice
        )
    }
}

@Immutable
data class CreditCardCycleConfig(
    val accountId: Long,
    val statementDay: Int, // 1..28
    val repaymentDay: Int, // 1..28
    val creditLimit: Double = 0.0
) {
    companion object {
        fun serializeMap(map: Map<Long, CreditCardCycleConfig>): String {
            if (map.isEmpty()) return ""
            val arr = JSONArray()
            map.values.forEach { cfg ->
                arr.put(JSONObject().apply {
                    put("accountId", cfg.accountId)
                    put("statementDay", cfg.statementDay.coerceIn(1, 28))
                    put("repaymentDay", cfg.repaymentDay.coerceIn(1, 28))
                    put("creditLimit", cfg.creditLimit)
                })
            }
            return arr.toString()
        }

        fun deserializeMap(raw: String?): Map<Long, CreditCardCycleConfig> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val arr = JSONArray(raw)
                val out = LinkedHashMap<Long, CreditCardCycleConfig>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optLong("accountId", -1L)
                    if (id <= 0L) continue
                    val stmt = o.optInt("statementDay", 0).coerceIn(1, 28)
                    val repay = o.optInt("repaymentDay", 0).coerceIn(1, 28)
                    val limit = o.optDouble("creditLimit", 0.0).coerceAtLeast(0.0)
                    out[id] = CreditCardCycleConfig(id, stmt, repay, limit)
                }
                out
            }.getOrDefault(emptyMap())
        }
    }
}

@Immutable
enum class UpcomingBillKind(val badge: String) {
    CREDIT_REPAYMENT("还款日"),
    CREDIT_STATEMENT("账单日"),
    SUBSCRIPTION("周期订阅")
}

@Immutable
enum class BillUrgency {
    DUE_TODAY,
    DUE_SOON,
    UPCOMING
}

@Immutable
data class UpcomingBillItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: UpcomingBillKind,
    val amount: Double?,
    val dueDayOfMonth: Int,
    val daysUntilDue: Int,
    val urgency: BillUrgency,
    val accountId: Long? = null,
    val recurringRule: RecurringRuleEntity? = null
)

@Immutable
data class BillRadarSummary(
    val upcomingBills: List<UpcomingBillItem>,
    val monthlyFixedExpenseTotal: Double,
    val annualizedFixedExpenseTotal: Double,
    val totalCreditLiability: Double,
    val dueWithin7DaysCount: Int
)

object BillRadarEngine {

    /**
     * Exact calendar days from [nowMillis] until the next occurrence of [dayOfMonth] (1..31).
     * Returns 0 if today IS the target day.
     */
    fun daysUntilDayOfMonth(dayOfMonth: Int, nowMillis: Long = System.currentTimeMillis()): Int {
        val safeDay = dayOfMonth.coerceIn(1, 31)
        val today = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val target = (today.clone() as Calendar).apply {
            val maxCur = getActualMaximum(Calendar.DAY_OF_MONTH)
            set(Calendar.DAY_OF_MONTH, safeDay.coerceAtMost(maxCur))
        }
        if (target.timeInMillis < today.timeInMillis) {
            target.set(Calendar.DAY_OF_MONTH, 1)
            target.add(Calendar.MONTH, 1)
            val maxNext = target.getActualMaximum(Calendar.DAY_OF_MONTH)
            target.set(Calendar.DAY_OF_MONTH, safeDay.coerceAtMost(maxNext))
        }
        return ((target.timeInMillis - today.timeInMillis + BillingCycleRange.HALF_DAY_MS) / BillingCycleRange.DAY_MS)
            .toInt()
            .coerceAtLeast(0)
    }

    fun computeRadar(
        accounts: List<AccountEntity>,
        creditCycles: Map<Long, CreditCardCycleConfig>,
        recurringRules: List<RecurringRuleEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): BillRadarSummary {
        val items = ArrayList<UpcomingBillItem>()
        var creditLiabilityCents = 0L

        for (acc in accounts) {
            val isCredit = acc.isLiability || acc.type.equals("CREDIT", ignoreCase = true)
            if (!isCredit) continue
            val owed = abs(acc.balance).takeIf { it > 0.005 } ?: 0.0
            creditLiabilityCents += MoneyMath.toCents(owed)
            val cfg = creditCycles[acc.id] ?: continue

            val daysRepay = daysUntilDayOfMonth(cfg.repaymentDay, nowMillis)
            items.add(
                UpcomingBillItem(
                    id = "cc_repay_${acc.id}",
                    title = "${acc.name} 还款日",
                    subtitle = "每月 ${cfg.repaymentDay} 日 · 当前待还 ¥${String.format(Locale.US, "%.2f", owed)}",
                    kind = UpcomingBillKind.CREDIT_REPAYMENT,
                    amount = owed,
                    dueDayOfMonth = cfg.repaymentDay,
                    daysUntilDue = daysRepay,
                    urgency = urgencyFor(daysRepay),
                    accountId = acc.id
                )
            )

            val daysStmt = daysUntilDayOfMonth(cfg.statementDay, nowMillis)
            items.add(
                UpcomingBillItem(
                    id = "cc_stmt_${acc.id}",
                    title = "${acc.name} 账单出账",
                    subtitle = "每月 ${cfg.statementDay} 日结账" +
                        if (cfg.creditLimit > 0.0) " · 额度 ¥${String.format(Locale.US, "%.0f", cfg.creditLimit)}" else "",
                    kind = UpcomingBillKind.CREDIT_STATEMENT,
                    amount = null,
                    dueDayOfMonth = cfg.statementDay,
                    daysUntilDue = daysStmt,
                    urgency = urgencyFor(daysStmt),
                    accountId = acc.id
                )
            )
        }

        var monthlyFixedCents = 0L
        for (rule in recurringRules) {
            if (!rule.enabled) continue
            val isExpense = rule.type.equals("EXPENSE", ignoreCase = true)
            if (isExpense) {
                val monthlyEquiv = if (rule.frequency.equals("WEEKLY", ignoreCase = true)) {
                    rule.amount * 4.33
                } else {
                    rule.amount
                }
                monthlyFixedCents += MoneyMath.toCents(monthlyEquiv)
            }
            val days = daysUntilDayOfMonth(rule.dayOfMonth, nowMillis)
            items.add(
                UpcomingBillItem(
                    id = "rec_${rule.id}",
                    title = rule.title,
                    subtitle = "每月 ${rule.dayOfMonth} 日 · ${if (rule.autoLog) "自动入账" else "手动提醒"}",
                    kind = UpcomingBillKind.SUBSCRIPTION,
                    amount = rule.amount,
                    dueDayOfMonth = rule.dayOfMonth,
                    daysUntilDue = days,
                    urgency = urgencyFor(days),
                    recurringRule = rule
                )
            )
        }

        val sorted = items.sortedWith(
            compareBy<UpcomingBillItem> { it.daysUntilDue }
                .thenBy { if (it.kind == UpcomingBillKind.CREDIT_REPAYMENT) 0 else 1 }
        )
        val monthlyFixed = MoneyMath.fromCents(monthlyFixedCents)
        return BillRadarSummary(
            upcomingBills = sorted,
            monthlyFixedExpenseTotal = monthlyFixed,
            annualizedFixedExpenseTotal = MoneyMath.roundCents(monthlyFixed * 12.0),
            totalCreditLiability = MoneyMath.fromCents(creditLiabilityCents),
            dueWithin7DaysCount = sorted.count { it.daysUntilDue <= 7 }
        )
    }

    private fun urgencyFor(days: Int): BillUrgency = when {
        days <= 0 -> BillUrgency.DUE_TODAY
        days <= 3 -> BillUrgency.DUE_SOON
        else -> BillUrgency.UPCOMING
    }
}
