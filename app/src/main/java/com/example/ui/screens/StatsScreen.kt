package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.FinanceCatalog
import com.example.data.TransactionEntity
import com.example.domain.BillingCycleEngine
import com.example.domain.HabitAnalyticsEngine
import com.example.ui.components.LumaAnomalyAlertCard
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaInteractive6MonthTrendChart
import com.example.ui.components.LumaInteractiveDonutChart
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaSpendingCalendarHeatmap
import com.example.ui.components.LumaWeekdayWeekendCard
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.sheets.CategoryOrTagDrillDownSheet
import com.example.ui.sheets.RefundOffsetDialog
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneySmallStyle
import com.example.viewmodel.FinanceDashboardState
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    state: FinanceDashboardState,
    onEditTx: (TransactionEntity) -> Unit,
    onDeleteTx: (TransactionEntity) -> Unit,
    onRefundOffset: (TransactionEntity, Double, Long, String) -> Unit,
    onSettleReimburse: (TransactionEntity, Long) -> Unit
) {
    val luma = LocalLumaColors.current
    var periodIdx by remember { mutableIntStateOf(0) } // 0 = 周期(月度), 1 = 全年
    var flowTypeIdx by remember { mutableIntStateOf(0) } // 0 = 净支出, 1 = 收入
    var selectedCatId by remember { mutableStateOf<String?>(null) }

    var drillDownCatId by remember { mutableStateOf<String?>(null) }
    var drillDownTag by remember { mutableStateOf<String?>(null) }
    var refundTargetTx by remember { mutableStateOf<TransactionEntity?>(null) }

    val ledgerId = state.selectedLedger?.id ?: 1L
    val targetType = if (flowTypeIdx == 0) "EXPENSE" else "INCOME"

    val basePeriodTxs = remember(state.cycleTransactions, state.yearTransactions, periodIdx) {
        if (periodIdx == 0) state.cycleTransactions else state.yearTransactions
    }

    val prevPeriodTxs = remember(state.allTransactions, ledgerId, state.selectedYear, state.selectedMonth, state.prefs.paydayStartDay, periodIdx) {
        if (periodIdx == 0) {
            val (py, pm) = BillingCycleEngine.shiftAnchor(state.selectedYear, state.selectedMonth, -1)
            val prevCycle = BillingCycleEngine.cycleFor(py, pm, state.prefs.paydayStartDay)
            BillingCycleEngine.filterTransactionsInCycle(state.allTransactions, ledgerId, prevCycle)
        } else {
            BillingCycleEngine.filterTransactionsInYear(state.allTransactions, ledgerId, state.selectedYear - 1)
        }
    }

    val prevYearSamePeriodTxs = remember(state.allTransactions, ledgerId, state.selectedYear, state.selectedMonth, state.prefs.paydayStartDay, periodIdx) {
        if (periodIdx == 0) {
            val yoyCycle = BillingCycleEngine.cycleFor(state.selectedYear - 1, state.selectedMonth, state.prefs.paydayStartDay)
            BillingCycleEngine.filterTransactionsInCycle(state.allTransactions, ledgerId, yoyCycle)
        } else {
            BillingCycleEngine.filterTransactionsInYear(state.allTransactions, ledgerId, state.selectedYear - 1)
        }
    }

    val comparison = remember(basePeriodTxs, prevPeriodTxs, prevYearSamePeriodTxs, targetType) {
        HabitAnalyticsEngine.computePeriodComparison(basePeriodTxs, prevPeriodTxs, prevYearSamePeriodTxs, targetType)
    }

    val categoryStats = remember(basePeriodTxs, prevPeriodTxs, prevYearSamePeriodTxs, targetType) {
        HabitAnalyticsEngine.computeCategoryBreakdown(basePeriodTxs, prevPeriodTxs, prevYearSamePeriodTxs, targetType)
    }

    val sixMonthTrend = remember(state.allTransactions, ledgerId, state.selectedYear, state.selectedMonth, state.prefs.paydayStartDay) {
        HabitAnalyticsEngine.computeSixMonthTrend(
            allTransactions = state.allTransactions,
            ledgerId = ledgerId,
            anchorYear = state.selectedYear,
            anchorMonth = state.selectedMonth,
            paydayStartDay = state.prefs.paydayStartDay
        )
    }

    val heatmapCells = remember(state.cycleTransactions, state.activeCycle, targetType) {
        HabitAnalyticsEngine.computeCalendarHeatmap(state.cycleTransactions, state.activeCycle, targetType)
    }

    val weekdayWeekend = remember(heatmapCells) {
        HabitAnalyticsEngine.computeWeekdayVsWeekend(heatmapCells)
    }

    val anomalies = remember(state.allTransactions, ledgerId, state.activeCycle, flowTypeIdx, periodIdx) {
        if (flowTypeIdx == 0 && periodIdx == 0) {
            HabitAnalyticsEngine.detectSpendingAnomalies(state.allTransactions, ledgerId, state.activeCycle)
        } else emptyList()
    }

    val tagStats = remember(basePeriodTxs, targetType) {
        HabitAnalyticsEngine.computeTagStats(basePeriodTxs, targetType)
    }

    val pendingReimburseList = remember(state.allTransactions) {
        state.allTransactions.filter {
            it.reimburseStatus == "PENDING_REIMBURSE" || it.reimburseStatus == "PENDING_AA"
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. Header & Liquid Glass Segmented Controls
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LumaScreenHeader(
                    eyebrow = "ANALYTICS · ${state.selectedLedger?.name ?: "日常账本"}",
                    title = "消费习惯与统计",
                    subtitle = if (periodIdx == 0) "当前统计周期：${state.activeCycle.displayTitle}" else "${state.selectedYear} 全年总览"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LumaSegmentedControl(
                        items = listOf("${state.selectedMonth}月周期", "${state.selectedYear}全年"),
                        selectedIndex = periodIdx,
                        onSelect = { periodIdx = it; selectedCatId = null },
                        modifier = Modifier.weight(1f)
                    )
                    LumaSegmentedControl(
                        items = listOf("净支出", "收入"),
                        selectedIndex = flowTypeIdx,
                        onSelect = { flowTypeIdx = it; selectedCatId = null },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 1. Period Total + MoM / YoY Variance Card
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (flowTypeIdx == 0) "本时段净支出（已扣退款）" else "本时段总收入",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = formatMoney(comparison.currentTotal, state.prefs.privacyMask),
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = if (flowTypeIdx == 0) luma.textPrimary else luma.incomeGreen
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        VarianceBadge(
                            prefix = if (periodIdx == 0) "环比" else "较去年",
                            deltaPct = comparison.momPct,
                            inversePositiveIsWarning = flowTypeIdx == 0
                        )
                        if (periodIdx == 0) {
                            VarianceBadge(
                                prefix = "同比",
                                deltaPct = comparison.yoyPct,
                                inversePositiveIsWarning = flowTypeIdx == 0
                            )
                        }
                    }
                }
            }
        }

        // 2. Spending Spike Anomaly Alert Banner
        if (anomalies.isNotEmpty()) {
            item {
                LumaAnomalyAlertCard(
                    anomalies = anomalies,
                    privacyMask = state.prefs.privacyMask,
                    onInspectCategory = { alert -> drillDownCatId = alert.category.id }
                )
            }
        }

        // 3. Recharts-Style Interactive Donut Chart Card (Tap / Drag + Floating Glass Tooltip + Drill Down)
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (flowTypeIdx == 0) "分类消费习惯分布" else "分类收入结构分布",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary
                    )
                    Text(
                        text = "可直接在环上滑动触摸",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne
                    )
                }
                Spacer(Modifier.height(8.dp))
                LumaInteractiveDonutChart(
                    stats = categoryStats,
                    selectedCategoryId = selectedCatId,
                    onSelectCategory = { selectedCatId = it },
                    onDrillDownCategory = { stat -> drillDownCatId = stat.category.id },
                    centerTitle = if (flowTypeIdx == 0) "总净支出" else "总收入",
                    centerAmount = formatMoney(comparison.currentTotal, state.prefs.privacyMask),
                    privacyMask = state.prefs.privacyMask
                )
            }
        }

        // 4. Interactive 6-Month Cashflow Bar + Net Savings Trend Curve
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("近 6 个周期收支与净储蓄趋势", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Text("绿柱收入 · 珊瑚净支出 · 金线净储蓄", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                    }
                }
                Spacer(Modifier.height(10.dp))
                LumaInteractive6MonthTrendChart(
                    points = sixMonthTrend,
                    privacyMask = state.prefs.privacyMask
                )
            }
        }

        // 5. Spending Calendar Heatmap & Workday vs Weekend Habit Analysis
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${state.selectedMonth}月周期消费日历热力图", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                    Text("点日期看单日花费", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                }
                Spacer(Modifier.height(12.dp))
                LumaSpendingCalendarHeatmap(
                    cells = heatmapCells,
                    privacyMask = state.prefs.privacyMask
                )
            }
        }

        item {
            LumaWeekdayWeekendCard(
                summary = weekdayWeekend,
                privacyMask = state.prefs.privacyMask
            )
        }

        // 6. Click-to-Drill-Down Category Ranking Card
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("分类排行（点击下钻查明细）", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                    Text("共 ${categoryStats.sumOf { it.txCount }} 笔", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                }
                Spacer(Modifier.height(12.dp))
                if (categoryStats.isEmpty()) {
                    Text("当前时段暂无数据，记一笔即可生成交互式习惯分析。", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        categoryStats.forEach { stat ->
                            val highlighted = selectedCatId == stat.category.id
                            val pctFrac = (stat.sharePct / 100f).coerceIn(0f, 1f)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("stats_category_row_${stat.category.id}")
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (highlighted) stat.category.color.copy(alpha = 0.12f) else Color.Transparent)
                                    .clickable {
                                        selectedCatId = stat.category.id
                                        drillDownCatId = stat.category.id
                                    }
                                    .padding(vertical = 7.dp, horizontal = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(stat.category.color.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(stat.category.icon, contentDescription = null, tint = stat.category.color, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "${stat.category.name} · ${stat.txCount}笔",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = luma.textPrimary
                                            )
                                            stat.momDeltaPct?.let { delta ->
                                                val sign = if (delta >= 0) "↑" else "↓"
                                                Text(
                                                    text = "$sign${String.format(Locale.US, "%.0f", abs(delta))}%",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (flowTypeIdx == 0 && delta > 20) luma.expenseCoral else luma.textTertiary
                                                )
                                            }
                                        }
                                        Text(
                                            text = "占比 ${String.format(Locale.US, "%.1f", stat.sharePct)}% · 点击管理全部账单",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary
                                        )
                                    }
                                    Text(
                                        text = formatMoney(stat.amount, state.prefs.privacyMask),
                                        style = LumaMoneySmallStyle,
                                        color = luma.textPrimary
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(LumaIcons.ChevronRight, contentDescription = "下钻查看", tint = luma.textTertiary, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { pctFrac },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = stat.category.color,
                                    trackColor = luma.hairline
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7. Cross-Category #Tag Analytics Leaderboard
        if (tagStats.isNotEmpty()) {
            item {
                LumaGlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(LumaIcons.Label, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(18.dp))
                            Text("跨分类 #标签 聚合统计", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        }
                        Text("${tagStats.size} 个活跃标签", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        tagStats.forEach { tagItem ->
                            val topCat = FinanceCatalog.findCategory(tagItem.topCategoryId)
                            Row(
                                modifier = Modifier
                                    .lumaLiquidGlass(
                                        shape = RoundedCornerShape(14.dp),
                                        elevation = 2.dp,
                                        tintAlpha = if (luma.isDark) 0.56f else 0.78f,
                                        borderWidth = 0.7.dp
                                    )
                                    .clickable { drillDownTag = tagItem.tag }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "#${tagItem.tag}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${formatMoney(tagItem.amount, state.prefs.privacyMask)} · ${tagItem.txCount}笔",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = luma.textPrimary
                                )
                                Icon(topCat.icon, contentDescription = null, tint = topCat.color, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }

        // 8. Pending Reimbursements & AA Splits Settlement Panel
        if (pendingReimburseList.isNotEmpty()) {
            item {
                LumaGlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("待报销与 AA 垫付追踪", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Text(
                            text = formatMoney(state.pendingReimburseTotal, state.prefs.privacyMask),
                            style = LumaMoneySmallStyle,
                            color = luma.warningAmber
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        pendingReimburseList.forEach { tx ->
                            val dueAmt = if (tx.splitAmount > 0.0) tx.splitAmount else tx.amountCny
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tx.note.ifBlank { FinanceCatalog.findCategory(tx.categoryId).name },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = luma.textPrimary
                                    )
                                    Text(
                                        text = "${if (tx.reimburseStatus == "PENDING_AA") "AA待收" else "待报销"} · ${formatMoney(dueAmt, state.prefs.privacyMask)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = luma.warningAmber
                                    )
                                }
                                Button(
                                    onClick = { onSettleReimburse(tx, tx.accountId) },
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = luma.incomeGreen)
                                ) {
                                    Icon(LumaIcons.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("核销回款")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Category Drill-Down Modal Sheet
    drillDownCatId?.let { catId ->
        val cat = FinanceCatalog.findCategory(catId)
        val catTxs = remember(basePeriodTxs, catId, targetType) {
            basePeriodTxs.filter { it.categoryId == catId && it.type == targetType }
                .sortedByDescending { it.timestamp }
        }
        val netSum = catTxs.sumOf { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
        CategoryOrTagDrillDownSheet(
            title = "${cat.name}明细",
            subtitle = "共 ${catTxs.size} 笔 · 合计 ${formatMoney(netSum, state.prefs.privacyMask)}",
            accentColor = cat.color,
            transactions = catTxs,
            accounts = state.accounts,
            privacyMask = state.prefs.privacyMask,
            onEditTx = onEditTx,
            onRefundOffset = { refundTargetTx = it },
            onSettleReimburse = onSettleReimburse,
            onDeleteTx = onDeleteTx,
            onDismiss = { drillDownCatId = null }
        )
    }

    // Tag Drill-Down Modal Sheet
    drillDownTag?.let { tag ->
        val tagTxs = remember(basePeriodTxs, tag, targetType) {
            basePeriodTxs.filter { it.type == targetType && tag in it.parsedTags }
                .sortedByDescending { it.timestamp }
        }
        val netSum = tagTxs.sumOf { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
        CategoryOrTagDrillDownSheet(
            title = "#$tag 关联账单",
            subtitle = "跨分类共 ${tagTxs.size} 笔 · 合计 ${formatMoney(netSum, state.prefs.privacyMask)}",
            accentColor = luma.champagne,
            transactions = tagTxs,
            accounts = state.accounts,
            privacyMask = state.prefs.privacyMask,
            onEditTx = onEditTx,
            onRefundOffset = { refundTargetTx = it },
            onSettleReimburse = onSettleReimburse,
            onDeleteTx = onDeleteTx,
            onDismiss = { drillDownTag = null }
        )
    }

    // Refund Offset Dialog
    refundTargetTx?.let { expenseTx ->
        RefundOffsetDialog(
            expenseTx = expenseTx,
            accounts = state.accounts,
            privacyMask = state.prefs.privacyMask,
            onConfirmRefund = { amt, accId, noteStr ->
                onRefundOffset(expenseTx, amt, accId, noteStr)
            },
            onDismiss = { refundTargetTx = null }
        )
    }
}

@Composable
private fun VarianceBadge(
    prefix: String,
    deltaPct: Double?,
    inversePositiveIsWarning: Boolean
) {
    val luma = LocalLumaColors.current
    val text = deltaPct?.let { d ->
        val arrow = if (d >= 0) "↑" else "↓"
        "$prefix $arrow${String.format(Locale.US, "%.1f", abs(d))}%"
    } ?: "$prefix 暂无基线"

    val color = when {
        deltaPct == null -> luma.textTertiary
        inversePositiveIsWarning && deltaPct > 5.0 -> luma.expenseCoral
        !inversePositiveIsWarning && deltaPct > 5.0 -> luma.incomeGreen
        inversePositiveIsWarning && deltaPct < -5.0 -> luma.incomeGreen
        else -> luma.champagne
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.13f))
            .border(0.6.dp, color.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = color,
            fontWeight = FontWeight.SemiBold
        )
    }
}
