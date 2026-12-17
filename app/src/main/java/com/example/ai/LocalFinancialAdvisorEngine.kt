package com.example.ai

import com.example.data.FinanceCatalog
import com.example.data.TransactionEntity
import com.example.viewmodel.FinanceDashboardState
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Smart 0ms Offline Local Financial Advisor Engine.
 *
 * Computes real metrics from [FinanceDashboardState] and produces structured Markdown + GFM tables
 * without calling any remote LLM. Supports:
 * 1. 收支结构对照表 (Category breakdown, ratio, health rating, concrete cut targets)
 * 2. 买前冷静评估 (Extracts item & price from prompt, evaluates against balance, daily allowance & hours/days of budget)
 * 3. 下周期预算分配表 (50/30/20 calibrated to user's actual spending habits + daily allowance)
 * 4. 隐形漏财体检 (Detects high-frequency small expenses <= ¥50, drinks, delivery, subscriptions, tags)
 * 5. 存钱达标路线图 (Conservative / Balanced / Accelerated schedules mapped to real SavingsGoals)
 * 6. 自由提问智能意图路由 (Category queries like 餐饮/购物/交通, 账户余额/负债, 上月/年度对比, 省钱行动)
 */
object LocalFinancialAdvisorEngine {

    private val PRICE_REGEX = Regex("""(?:¥|￥|RMB|CNY)?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:元|块|rmb|cny)?""", RegexOption.IGNORE_CASE)
    private val GENERIC_MERCHANT_NOISE = setOf(
        "微信支付", "微信", "支付宝", "银行卡", "储蓄卡", "信用卡", "云闪付", "花呗", "白条",
        "扫码付款", "快捷支付", "二维码收款", "消费", "支出", "付款", "转账", "零钱", "未知商户"
    )
    private val ESSENTIAL_MEAL_WORDS = setOf("早饭", "早餐", "午饭", "午餐", "晚饭", "晚餐", "吃饭", "正餐", "食堂", "买菜")

    fun generateReply(
        userPrompt: String,
        state: FinanceDashboardState,
        scope: AdvisorContextScope
    ): String {
        val q = userPrompt.trim()
        val lower = q.lowercase(Locale.US)
        val mask = state.prefs.privacyMask
        val hideDetails = scope == AdvisorContextScope.MINIMAL

        // Pick dataset according to scope
        val txs = when (scope) {
            AdvisorContextScope.FULL_YEAR -> state.yearTransactions.ifEmpty { filterCurrentYear(state.allTransactions) }
            AdvisorContextScope.CURRENT_CYCLE, AdvisorContextScope.MINIMAL -> state.cycleTransactions
        }
        val periodName = when (scope) {
            AdvisorContextScope.FULL_YEAR -> "本年度"
            AdvisorContextScope.CURRENT_CYCLE -> "本周期"
            AdvisorContextScope.MINIMAL -> "本周期（轻量隐私）"
        }

        val expenses = txs.filter { it.type == "EXPENSE" }
        val incomes = txs.filter { it.type == "INCOME" }
        val totalExpense = expenses.sumOf { it.netExpenseCny }
        val totalIncome = incomes.sumOf { it.amountCny }
        val netBalance = totalIncome - totalExpense
        val savingsRate = if (totalIncome > 0.01) ((netBalance / totalIncome) * 100.0).coerceIn(-200.0, 100.0) else null

        // Route intent smartly
        return when {
            isPurchaseCheckIntent(lower) -> buildPurchaseAssessment(q, state, totalExpense, totalIncome, netBalance, mask)
            isLeakageIntent(lower) -> buildLeakageAudit(expenses, totalExpense, periodName, mask, hideDetails)
            isBudgetPlanIntent(lower) -> buildBudgetAllocationPlan(expenses, totalExpense, totalIncome, state, periodName, mask)
            isSavingsGoalIntent(lower) -> buildSavingsRoadmap(state, netBalance, savingsRate, mask)
            isAccountOverviewIntent(lower) -> buildAccountsAndDebtReport(state, mask)
            isCategoryQueryIntent(lower) -> buildCategoryDeepDive(q, expenses, totalExpense, periodName, mask, hideDetails)
            isActionTipsIntent(lower) -> buildActionableSavingPlan(expenses, totalExpense, totalIncome, netBalance, state, periodName, mask)
            else -> buildOverviewComparisonTable(expenses, totalExpense, totalIncome, netBalance, savingsRate, state, periodName, scope, mask, hideDetails)
        }
    }

    private fun isPurchaseCheckIntent(q: String): Boolean =
        listOf("买前", "值不值得买", "能不能买", "冷静评估", "想买", "入手", "下单", "预算买").any { q.contains(it) }

    private fun isLeakageIntent(q: String): Boolean =
        listOf("漏财", "零碎", "高频", "小额", "奶茶", "外卖", "订阅", "隐形").any { q.contains(it) }

    private fun isBudgetPlanIntent(q: String): Boolean =
        listOf("预算分配", "下月预算", "下周期", "限额", "怎么分配", "预算方案").any { q.contains(it) }

    private fun isSavingsGoalIntent(q: String): Boolean =
        listOf("存钱", "达标", "心愿", "储蓄计划", "路线图", "攒钱").any { q.contains(it) }

    private fun isAccountOverviewIntent(q: String): Boolean =
        listOf("账户", "余额", "净资产", "负债", "信用卡", "花呗", "资产").any { q.contains(it) }

    private fun isActionTipsIntent(q: String): Boolean =
        listOf("省钱行动", "3条", "三条", "怎么省", "建议", "落地").any { q.contains(it) }

    private fun isCategoryQueryIntent(q: String): Boolean {
        val keywords = listOf("餐饮", "吃饭", "外卖", "咖啡", "饮品", "购物", "服饰", "交通", "打车", "娱乐", "居家", "医疗", "数码", "早餐", "午餐", "晚餐")
        return keywords.any { q.contains(it) } && !q.contains("对照表") && !q.contains("总结")
    }

    private fun buildOverviewComparisonTable(
        expenses: List<TransactionEntity>,
        totalExpense: Double,
        totalIncome: Double,
        netBalance: Double,
        savingsRate: Double?,
        state: FinanceDashboardState,
        periodName: String,
        scope: AdvisorContextScope,
        mask: Boolean,
        hideDetails: Boolean
    ): String {
        val sb = StringBuilder()
        sb.appendLine("### ${periodName}财务体检与收支对照表")
        sb.appendLine()
        val rateText = savingsRate?.let { "${it.roundToInt()}%" } ?: "暂无收入基数"
        val healthBadge = when {
            savingsRate == null -> "待补充收入"
            savingsRate >= 35.0 -> "优秀（稳健蓄水）"
            savingsRate >= 20.0 -> "良好（收支健康）"
            savingsRate >= 5.0 -> "偏紧（建议压缩弹性项）"
            else -> "赤字预警（支出高于收入）"
        }

        sb.appendLine("| 核心指标 | 当前数值 | 状态评估 |")
        sb.appendLine("| --- | ---: | --- |")
        sb.appendLine("| ${periodName}总收入 | ${fmt(totalIncome, mask)} | ${if (totalIncome > 0) "已记录" else "未录入收入"} |")
        sb.appendLine("| ${periodName}净支出 | ${fmt(totalExpense, mask)} | 共 ${expenses.size} 笔消费 |")
        sb.appendLine("| 净结余 | ${fmt(netBalance, mask)} | $healthBadge |")
        sb.appendLine("| 储蓄率 | $rateText | 建议目标 ≥ 25% |")
        state.dailyAllowance?.let { daily ->
            sb.appendLine("| 剩余日均可用 | ${fmt(daily.dailyAllowance, mask)}/天 | 周期剩余 ${daily.remainingDays} 天 |")
        }
        sb.appendLine()

        if (expenses.isEmpty()) {
            sb.appendLine("> 当前范围暂无支出记录。记下几笔日常消费后，我会自动为你生成分类拆解与优化目标。")
            return sb.toString().trim()
        }

        val grouped = expenses
            .groupBy { FinanceCatalog.findCategoryForType(it.categoryId, "EXPENSE") }
            .entries
            .map { (cat, list) ->
                Triple(cat.name, list.sumOf { it.netExpenseCny }, list.size)
            }
            .sortedByDescending { it.second }

        sb.appendLine("#### Top 支出分类拆解与优化建议")
        sb.appendLine("| 分类 | 支出金额 | 占比 | 笔数 | 健康度与削减目标 |")
        sb.appendLine("| --- | ---: | ---: | ---: | --- |")
        grouped.take(6).forEach { (catName, amt, count) ->
            val pct = if (totalExpense > 0.01) (amt / totalExpense * 100.0) else 0.0
            val suggestion = when {
                pct >= 40.0 -> "偏高 · 建议下月压降 15%（可省 ${fmt(amt * 0.15, mask)}）"
                pct >= 25.0 -> "主力项 · 建议控幅 10%（可省 ${fmt(amt * 0.10, mask)}）"
                count >= 12 -> "高频项 · 减少冲动小单"
                else -> "比例健康"
            }
            sb.appendLine("| $catName | ${fmt(amt, mask)} | ${String.format(Locale.US, "%.1f%%", pct)} | ${count}笔 | $suggestion |")
        }

        sb.appendLine()
        sb.appendLine("#### 3 条立即落地的行动建议")
        val top1 = grouped.firstOrNull()
        val smallCount = expenses.count { it.netExpenseCny <= 35.0 }
        val smallSum = expenses.filter { it.netExpenseCny <= 35.0 }.sumOf { it.netExpenseCny }
        if (top1 != null) {
            sb.appendLine("1. **先抓最大头「${top1.first}」**：目前占总支出 ${String.format(Locale.US, "%.0f%%", top1.second / max(totalExpense, 1.0) * 100)}，下周期设定上限 ${fmt(top1.second * 0.88, mask)}，即可直接多留 ${fmt(top1.second * 0.12, mask)}。")
        }
        if (smallCount >= 4) {
            sb.appendLine("2. **收紧高频小额消费**：≤¥35 的小单共 ${smallCount} 笔、合计 ${fmt(smallSum, mask)}，每周减少 2 笔即可月省约 ${fmt(smallSum * 0.25, mask)}。")
        } else {
            sb.appendLine("2. **固定每周复盘日**：每周日晚花 2 分钟核对大额支出与待报销项，避免月底才发现超支。")
        }
        val activeGoal = state.savingsGoals.firstOrNull { it.currentAmount < it.targetAmount }
        if (activeGoal != null) {
            val remain = (activeGoal.targetAmount - activeGoal.currentAmount).coerceAtLeast(0.0)
            val goalLabel = if (hideDetails) "当前心愿罐" else "「${activeGoal.title}」"
            sb.appendLine("3. **先存后花自动蓄水**：发薪日优先向${goalLabel}转入 ${fmt(max(netBalance * 0.4, 300.0), mask)}（距目标还差 ${fmt(remain, mask)}）。")
        } else {
            sb.appendLine("3. **建立 3 个月应急安全垫**：建议将净结余的 40% 固定转入心愿储蓄罐，与日常消费账户物理隔离。")
        }

        if (scope == AdvisorContextScope.MINIMAL) {
            sb.appendLine()
            sb.appendLine("_注：当前处于「轻量隐私」范围，已自动隐去具体商户名、备注及单笔流水，仅基于汇总指标计算。_")
        }
        return sb.toString().trim()
    }

    private fun buildPurchaseAssessment(
        prompt: String,
        state: FinanceDashboardState,
        totalExpense: Double,
        totalIncome: Double,
        netBalance: Double,
        mask: Boolean
    ): String {
        val amounts = PRICE_REGEX.findAll(prompt)
            .mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }
            .filter { it > 0.0 && it <= 10_000_000.0 }
            .toList()
        val price = amounts.maxOrNull()

        val sb = StringBuilder()
        sb.appendLine("### 买前冷静评估报告")
        sb.appendLine()
        if (price == null) {
            sb.appendLine("请告诉我你想买的**物品名称和价格**（例如：`想买一台 1299 元的降噪耳机，值不值得买`），或直接点击上方「买前冷静评估」卡片输入金额，我会立刻结合你的结余与日均限额给出精确结论。")
            return sb.toString().trim()
        }

        val dailyBudget = state.dailyAllowance?.dailyAllowance?.takeIf { it > 1.0 }
            ?: (totalExpense / 30.0).coerceAtLeast(50.0)
        val equivalentDays = price / dailyBudget
        val netAssets = state.accounts.filter { !it.isLiability }.sumOf { it.balance }
        val balanceShare = if (netBalance > 1.0) (price / netBalance * 100.0) else 999.0
        val incomeShare = if (totalIncome > 1.0) (price / totalIncome * 100.0) else null

        val verdict = when {
            netBalance >= price * 2.5 && equivalentDays <= 5.0 -> "绿灯 · 轻松可买（对现金流影响极小）"
            netBalance >= price && equivalentDays <= 14.0 -> "黄灯 · 可以入手（建议冷静 24 小时确认刚需）"
            netAssets >= price * 3.0 -> "橙灯 · 会透支本周期结余（建议分摊到下周期或用闲置预算）"
            else -> "红灯 · 强烈建议暂缓 72 小时（超出当前安全消费承载力）"
        }

        sb.appendLine("**综合结论：$verdict**")
        sb.appendLine()
        sb.appendLine("| 评估维度 | 测算结果 | 风险说明 |")
        sb.appendLine("| --- | ---: | --- |")
        sb.appendLine("| 计划购买金额 | ${fmt(price, mask)} | 单笔消费评估 |")
        sb.appendLine("| 折合日常消费天数 | ${String.format(Locale.US, "%.1f 天", equivalentDays)} | 按日均 ${fmt(dailyBudget, mask)} 换算 |")
        sb.appendLine("| 占本周期结余比例 | ${if (balanceShare >= 999.0) "结余不足" else String.format(Locale.US, "%.0f%%", balanceShare)} | 当前结余 ${fmt(netBalance, mask)} |")
        if (incomeShare != null) {
            sb.appendLine("| 占本周期收入比例 | ${String.format(Locale.US, "%.1f%%", incomeShare)} | 健康单品建议 ≤ 15% |")
        }
        sb.appendLine("| 购买后剩余流动资产 | ${fmt(netAssets - price, mask)} | 扣除后可用资金 |")
        sb.appendLine()
        sb.appendLine("#### 下单前 3 秒灵魂三问")
        sb.appendLine("1. **使用频率**：未来 90 天内每周会用到 ≥ 2 次吗？（单次使用成本是否低于 ¥20）")
        sb.appendLine("2. **替代方案**：现有物品是否还能再撑 1 个月，或先放购物车冷静 48 小时看是否还想要？")
        sb.appendLine("3. **心愿取舍**：如果改把这笔 ${fmt(price, mask)} 存进心愿罐，会让目标提前 **${max(1, (equivalentDays / 3.0).roundToInt())} 周** 达成。")
        return sb.toString().trim()
    }

    private fun buildLeakageAudit(
        expenses: List<TransactionEntity>,
        totalExpense: Double,
        periodName: String,
        mask: Boolean,
        hideDetails: Boolean
    ): String {
        val sb = StringBuilder()
        sb.appendLine("### ${periodName}小额高频与隐形漏财体检")
        sb.appendLine()
        if (expenses.isEmpty()) {
            sb.appendLine("当前范围还没有消费记录，暂未发现高频零碎开支。")
            return sb.toString().trim()
        }

        // Mutually-exclusive priority bucketing so overlapping bills are never double-counted in savings totals
        val deliveryOrders = expenses.filter {
            it.tagsCsv.contains("外卖") || it.note.contains("外卖") || it.note.contains("美团") || it.note.contains("饿了么")
        }
        val deliveryIds = deliveryOrders.mapTo(HashSet()) { it.id }

        val drinkAndSnack = expenses.filter { tx ->
            tx.id !in deliveryIds && (
                tx.categoryId in setOf("drink", "snack") ||
                    tx.note.contains("咖啡") || tx.note.contains("奶茶") ||
                    tx.note.contains("瑞幸") || tx.note.contains("蜜雪") || tx.note.contains("星巴克")
                )
        }
        val drinkIds = drinkAndSnack.mapTo(HashSet()) { it.id }

        val impulseShopping = expenses.filter { tx ->
            tx.id !in deliveryIds && tx.id !in drinkIds &&
                tx.categoryId == "shopping" && tx.netExpenseCny <= 120.0
        }
        val shopIds = impulseShopping.mapTo(HashSet()) { it.id }

        val essentialSmallMeals = expenses.filter { tx ->
            tx.id !in deliveryIds && tx.id !in drinkIds && tx.id !in shopIds &&
                tx.netExpenseCny in 0.01..45.0 &&
                (tx.categoryId == "food" || ESSENTIAL_MEAL_WORDS.any { w -> tx.note.contains(w) })
        }
        val mealIds = essentialSmallMeals.mapTo(HashSet()) { it.id }

        val otherSmallOrders = expenses.filter { tx ->
            tx.id !in deliveryIds && tx.id !in drinkIds && tx.id !in shopIds && tx.id !in mealIds &&
                tx.netExpenseCny in 0.01..45.0
        }

        data class LeakRow(val label: String, val count: Int, val sum: Double, val cutRate: Double, val note: String)
        val rows = listOf(
            LeakRow("外卖 / 配送订单", deliveryOrders.size, deliveryOrders.sumOf { it.netExpenseCny }, 0.30, "可优化"),
            LeakRow("咖啡 / 奶茶 / 零食", drinkAndSnack.size, drinkAndSnack.sumOf { it.netExpenseCny }, 0.40, "易压缩"),
            LeakRow("中小额网购 (≤¥120)", impulseShopping.size, impulseShopping.sumOf { it.netExpenseCny }, 0.35, "易凑单冲动"),
            LeakRow("其他零碎小单 (≤¥45)", otherSmallOrders.size, otherSmallOrders.sumOf { it.netExpenseCny }, 0.25, "零碎支出"),
            LeakRow("日常正餐小单 (≤¥45)", essentialSmallMeals.size, essentialSmallMeals.sumOf { it.netExpenseCny }, 0.10, "刚需保留")
        ).filter { it.count > 0 }.sortedByDescending { it.sum }

        if (rows.isEmpty()) {
            sb.appendLine("很棒！${periodName}几乎没有明显的高频零碎漏财项（总支出 ${fmt(totalExpense, mask)}，共 ${expenses.size} 笔），消费克制力高于平均水平。")
            return sb.toString().trim()
        }

        sb.appendLine("| 开支类型 | 笔数 | 累计金额 | 建议月省 | 年化多存 |")
        sb.appendLine("| --- | ---: | ---: | ---: | ---: |")
        var totalMonthlySave = 0.0
        rows.forEach { r ->
            val mSave = r.sum * r.cutRate
            totalMonthlySave += mSave
            sb.appendLine("| ${r.label} | ${r.count}笔 | ${fmt(r.sum, mask)} | ${fmt(mSave, mask)} | ${fmt(mSave * 12.0, mask)} |")
        }

        if (!hideDetails) {
            val topRecurringMerchants = expenses
                .mapNotNull { tx ->
                    val clean = tx.note.trim().take(12)
                    if (clean.length < 2 || clean in GENERIC_MERCHANT_NOISE) null
                    else clean to tx
                }
                .groupBy({ it.first }, { it.second })
                .filter { it.value.size >= 2 }
                .entries
                .sortedByDescending { it.value.sumOf { tx -> tx.netExpenseCny } }
                .take(4)
            if (topRecurringMerchants.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("#### 高频消费项提醒（已自动过滤支付渠道杂项）")
                topRecurringMerchants.forEach { (item, list) ->
                    val kind = if (ESSENTIAL_MEAL_WORDS.any { item.contains(it) }) "（日常正餐）" else ""
                    sb.appendLine("- **$item**$kind：${list.size} 次，共花费 ${fmt(list.sumOf { it.netExpenseCny }, mask)}")
                }
            }
        }

        sb.appendLine()
        sb.appendLine("> **省钱测算**：已将刚需正餐与可压缩零碎开支分开评估，仅对高弹性项目做温和减频（如减少外卖配送与冲动小单），预计每月可无痛多存 **${fmt(totalMonthlySave, mask)}**，一年多存 **${fmt(totalMonthlySave * 12.0, mask)}**。")
        return sb.toString().trim()
    }

    private fun buildBudgetAllocationPlan(
        expenses: List<TransactionEntity>,
        totalExpense: Double,
        totalIncome: Double,
        state: FinanceDashboardState,
        periodName: String,
        mask: Boolean
    ): String {
        val configuredBudget = state.overallMonthlyBudget ?: 0.0
        val baseBudget = when {
            configuredBudget > 100.0 -> configuredBudget
            totalIncome > 100.0 -> totalIncome * 0.72
            totalExpense > 100.0 -> totalExpense * 0.90
            else -> 3000.0
        }
        val saveTarget = if (totalIncome > baseBudget) totalIncome - baseBudget else baseBudget * 0.25

        val essentialIds = setOf("food", "housing", "transport", "utility", "medical")
        val currentEssential = expenses.filter { it.categoryId in essentialIds }.sumOf { it.netExpenseCny }
        val currentFlexible = (totalExpense - currentEssential).coerceAtLeast(0.0)

        val essentialAlloc = if (totalExpense > 100.0) {
            (baseBudget * (currentEssential / totalExpense).coerceIn(0.42, 0.65))
        } else {
            baseBudget * 0.52
        }
        val flexibleAlloc = (baseBudget - essentialAlloc).coerceAtLeast(baseBudget * 0.25)
        val foodAlloc = essentialAlloc * 0.55
        val commuteAlloc = essentialAlloc * 0.20
        val homeAlloc = essentialAlloc * 0.25
        val shopAlloc = flexibleAlloc * 0.55
        val leisureAlloc = flexibleAlloc * 0.45

        val sb = StringBuilder()
        sb.appendLine("### 下周期智能预算分配方案")
        sb.appendLine()
        sb.appendLine("基于${periodName}数据测算，建议下周期总消费上限设为 **${fmt(baseBudget, mask)}**（日均 **${fmt(baseBudget / 30.0, mask)}**），同步预留储蓄 **${fmt(saveTarget, mask)}**。")
        sb.appendLine()
        sb.appendLine("| 预算桶 | 建议月限额 | 日均参考 | 占比 | 执行要点 |")
        sb.appendLine("| --- | ---: | ---: | ---: | --- |")
        sb.appendLine("| 刚需 · 餐饮买菜 | ${fmt(foodAlloc, mask)} | ${fmt(foodAlloc / 30.0, mask)} | ${pct(foodAlloc, baseBudget)} | 控制外卖频率，优先工作餐/自炊 |")
        sb.appendLine("| 刚需 · 居家账单 | ${fmt(homeAlloc, mask)} | ${fmt(homeAlloc / 30.0, mask)} | ${pct(homeAlloc, baseBudget)} | 房租水电话费固定预留 |")
        sb.appendLine("| 刚需 · 通勤交通 | ${fmt(commuteAlloc, mask)} | ${fmt(commuteAlloc / 30.0, mask)} | ${pct(commuteAlloc, baseBudget)} | 地铁公交优先，减少非高峰打车 |")
        sb.appendLine("| 弹性 · 购物日用 | ${fmt(shopAlloc, mask)} | ${fmt(shopAlloc / 30.0, mask)} | ${pct(shopAlloc, baseBudget)} | 超过 ¥200 先放购物车 24h |")
        sb.appendLine("| 弹性 · 娱乐社交 | ${fmt(leisureAlloc, mask)} | ${fmt(leisureAlloc / 30.0, mask)} | ${pct(leisureAlloc, baseBudget)} | 咖啡聚餐定额享受不内耗 |")
        sb.appendLine("| 强制储蓄池 | ${fmt(saveTarget, mask)} | ${fmt(saveTarget / 30.0, mask)} | 独立蓄水 | 发薪日首笔转入心愿罐 |")

        if (currentFlexible > currentEssential && totalExpense > 100.0) {
            sb.appendLine()
            sb.appendLine("> 提醒：${periodName}弹性支出（${fmt(currentFlexible, mask)}）高于刚需支出（${fmt(currentEssential, mask)}），下月重点把控购物与娱乐两项即可快速拉高储蓄率。")
        }
        return sb.toString().trim()
    }

    private fun buildSavingsRoadmap(
        state: FinanceDashboardState,
        netBalance: Double,
        savingsRate: Double?,
        mask: Boolean
    ): String {
        val sb = StringBuilder()
        sb.appendLine("### 心愿存钱达标路线图")
        sb.appendLine()
        val goals = state.savingsGoals
        val totalRemaining = goals.sumOf { (it.targetAmount - it.currentAmount).coerceAtLeast(0.0) }
        val baseMonthlySave = max(netBalance, 500.0)
        val conservative = max(baseMonthlySave * 0.75, 300.0)
        val balanced = max(baseMonthlySave, 600.0)
        val accelerated = max(baseMonthlySave * 1.35, 1000.0)

        if (goals.isNotEmpty()) {
            sb.appendLine("| 心愿目标 | 已攒 / 目标 | 完成度 | 还差金额 |")
            sb.appendLine("| --- | ---: | ---: | ---: |")
            goals.take(5).forEach { g ->
                val p = if (g.targetAmount > 0.01) ((g.currentAmount / g.targetAmount) * 100.0).coerceIn(0.0, 100.0) else 100.0
                val rem = (g.targetAmount - g.currentAmount).coerceAtLeast(0.0)
                sb.appendLine("| ${g.title} | ${fmt(g.currentAmount, mask)} / ${fmt(g.targetAmount, mask)} | ${p.roundToInt()}% | ${fmt(rem, mask)} |")
            }
            sb.appendLine()
        }

        val targetForCalc = if (totalRemaining > 1.0) totalRemaining else 10_000.0
        val calcTitle = if (totalRemaining > 1.0) "全部未达标心愿缺口 ${fmt(totalRemaining, mask)}" else "示例目标 ¥10,000"
        sb.appendLine("#### 三档达标节奏测算（按$calcTitle）")
        sb.appendLine("| 方案档位 | 每月定存 | 预计达标周期 | 适用节奏 |")
        sb.appendLine("| --- | ---: | ---: | --- |")
        sb.appendLine("| 保守稳健档 | ${fmt(conservative, mask)}/月 | ${ceil(targetForCalc / conservative).toInt()} 个月 | 生活质量零压力 |")
        sb.appendLine("| 平衡推荐档 | ${fmt(balanced, mask)}/月 | ${ceil(targetForCalc / balanced).toInt()} 个月 | 贴合当前结余能力 |")
        sb.appendLine("| 冲刺加速档 | ${fmt(accelerated, mask)}/月 | ${ceil(targetForCalc / accelerated).toInt()} 个月 | 压缩 15% 弹性消费 + 打卡挑战 |")

        val rateNote = savingsRate?.let { "当前储蓄率约为 ${it.roundToInt()}%" } ?: "尚未记录本周期收入"
        sb.appendLine()
        sb.appendLine("> $rateNote，建议在「存钱」页开启心愿自动扣款账户，发薪日一键划转最稳。")
        return sb.toString().trim()
    }

    private fun buildAccountsAndDebtReport(
        state: FinanceDashboardState,
        mask: Boolean
    ): String {
        val sb = StringBuilder()
        sb.appendLine("### 账户资产与负债健康一览")
        sb.appendLine()
        val assets = state.accounts.filter { !it.isLiability }
        val debts = state.accounts.filter { it.isLiability }
        val totalAssets = assets.sumOf { it.balance }
        val totalDebt = debts.sumOf { abs(it.balance) }
        val netWorth = totalAssets - totalDebt

        sb.appendLine("| 账户名称 | 类型 | 当前余额 |")
        sb.appendLine("| --- | --- | ---: |")
        state.accounts.forEach { acc ->
            val typeLabel = if (acc.isLiability) "负债/信用" else "流动资产"
            sb.appendLine("| ${acc.name} | $typeLabel | ${fmt(acc.balance, mask)} |")
        }
        sb.appendLine()
        sb.appendLine("- **总流动资产**：${fmt(totalAssets, mask)}")
        sb.appendLine("- **总负债 / 信用待还**：${fmt(totalDebt, mask)}")
        sb.appendLine("- **净资产**：${fmt(netWorth, mask)}")
        if (totalDebt > totalAssets * 0.5 && totalDebt > 100.0) {
            sb.appendLine("- **提醒**：信用负债占流动资产偏高，建议优先留足还款资金，避免分期利息。")
        }
        return sb.toString().trim()
    }

    private fun buildCategoryDeepDive(
        prompt: String,
        expenses: List<TransactionEntity>,
        totalExpense: Double,
        periodName: String,
        mask: Boolean,
        hideDetails: Boolean
    ): String {
        val keywordMap = listOf(
            "餐饮" to listOf("food", "drink", "snack"),
            "吃饭" to listOf("food"),
            "饮品" to listOf("drink"),
            "咖啡" to listOf("drink"),
            "购物" to listOf("shopping", "clothing", "digital"),
            "服饰" to listOf("clothing", "shopping"),
            "交通" to listOf("transport"),
            "打车" to listOf("transport"),
            "娱乐" to listOf("entertainment"),
            "居家" to listOf("housing", "utility"),
            "医疗" to listOf("medical"),
            "数码" to listOf("digital")
        )
        val matchedEntry = keywordMap.firstOrNull { (kw, _) -> prompt.contains(kw) }
        val targetLabel = matchedEntry?.first ?: "指定分类"
        val targetCats = matchedEntry?.second?.toSet().orEmpty()

        val matchedTxs = expenses.filter { tx ->
            tx.categoryId in targetCats ||
                FinanceCatalog.findCategoryForType(tx.categoryId, "EXPENSE").name.contains(targetLabel) ||
                tx.tagsCsv.contains(prompt.take(4)) ||
                (listOf("早餐", "午餐", "晚餐", "外卖").any { tag -> prompt.contains(tag) && tx.tagsCsv.contains(tag) })
        }
        val sum = matchedTxs.sumOf { it.netExpenseCny }
        val avg = if (matchedTxs.isNotEmpty()) sum / matchedTxs.size else 0.0
        val share = if (totalExpense > 0.01) sum / totalExpense * 100.0 else 0.0

        val sb = StringBuilder()
        sb.appendLine("### ${periodName}「$targetLabel」专项分析")
        sb.appendLine()
        if (matchedTxs.isEmpty()) {
            sb.appendLine("${periodName}暂未找到与「$targetLabel」相关的支出记录。")
            return sb.toString().trim()
        }
        sb.appendLine("| 维度 | 数据 |")
        sb.appendLine("| --- | ---: |")
        sb.appendLine("| 累计支出 | ${fmt(sum, mask)} |")
        sb.appendLine("| 消费笔数 | ${matchedTxs.size} 笔 |")
        sb.appendLine("| 单笔均价 | ${fmt(avg, mask)} |")
        sb.appendLine("| 占总支出比例 | ${String.format(Locale.US, "%.1f%%", share)} |")

        if (!hideDetails) {
            sb.appendLine()
            sb.appendLine("#### 金额最高 3 笔")
            matchedTxs.sortedByDescending { it.netExpenseCny }.take(3).forEachIndexed { idx, tx ->
                val note = tx.note.ifBlank { FinanceCatalog.findCategoryForType(tx.categoryId, "EXPENSE").name }
                sb.appendLine("${idx + 1}. **$note**：${fmt(tx.netExpenseCny, mask)}")
            }
        }
        return sb.toString().trim()
    }

    private fun buildActionableSavingPlan(
        expenses: List<TransactionEntity>,
        totalExpense: Double,
        totalIncome: Double,
        netBalance: Double,
        state: FinanceDashboardState,
        periodName: String,
        mask: Boolean
    ): String {
        val grouped = expenses
            .groupBy { FinanceCatalog.findCategoryForType(it.categoryId, "EXPENSE").name }
            .mapValues { (_, list) -> list.sumOf { it.netExpenseCny } }
            .entries
            .sortedByDescending { it.value }

        val topCat = grouped.firstOrNull()
        val secondCat = grouped.getOrNull(1)
        val weeklyCut = max((totalExpense * 0.12) / 4.0, 40.0)
        val sb = StringBuilder()
        sb.appendLine("### 下周可直接落地的 3 条量化省钱行动")
        sb.appendLine()
        sb.appendLine("| 行动项 | 具体执行规则 | 预计每周可省 | 折合每月可省 |")
        sb.appendLine("| --- | --- | ---: | ---: |")
        val cut1 = (topCat?.value ?: 400.0) * 0.15 / 4.0
        sb.appendLine("| 1. 压缩「${topCat?.key ?: "第一大类"}」 | 下周设定分类封顶 ${fmt((topCat?.value ?: 400.0) * 0.85 / 4.0, mask)}/周 | ${fmt(cut1, mask)} | ${fmt(cut1 * 4.0, mask)} |")
        val cut2 = (secondCat?.value ?: 200.0) * 0.15 / 4.0
        sb.appendLine("| 2. 设立 24h 冷静期 | 「${secondCat?.key ?: "弹性购物"}」单笔 >¥80 延迟一天付款 | ${fmt(cut2, mask)} | ${fmt(cut2 * 4.0, mask)} |")
        val cut3 = max(weeklyCut * 0.4, 25.0)
        sb.appendLine("| 3. 周一先存小额 | 每周一自动向心愿罐划转 ${fmt(cut3, mask)} | ${fmt(cut3, mask)} | ${fmt(cut3 * 4.0, mask)} |")
        sb.appendLine()
        val projectedNet = netBalance + (cut1 + cut2 + cut3) * 4.0
        val newRate = if (totalIncome > 1.0) "（储蓄率可提升至 **${((projectedNet / totalIncome) * 100.0).coerceAtMost(95.0).roundToInt()}%**）" else ""
        sb.appendLine("> 坚持执行 1 个月，预计可额外留存 **${fmt((cut1 + cut2 + cut3) * 4.0, mask)}**$newRate。")
        return sb.toString().trim()
    }

    private fun filterCurrentYear(all: List<TransactionEntity>): List<TransactionEntity> {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        return all.filter {
            cal.timeInMillis = it.timestamp
            cal.get(Calendar.YEAR) == year
        }
    }

    private fun pct(part: Double, total: Double): String =
        if (total > 0.01) "${((part / total) * 100.0).roundToInt()}%" else "0%"

    private fun fmt(amount: Double, mask: Boolean): String =
        if (mask) "¥****" else String.format(Locale.US, "¥%.2f", amount)
}
