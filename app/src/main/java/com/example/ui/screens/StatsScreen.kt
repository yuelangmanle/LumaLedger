package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.data.CategoryInfo
import com.example.data.FinanceCatalog
import com.example.data.TransactionEntity
import com.example.domain.BillingCycleEngine
import com.example.domain.CategoryStat
import com.example.domain.CycleTrendPoint
import com.example.domain.HabitAnalyticsEngine
import com.example.domain.HeatmapDayCell
import com.example.domain.PeriodComparisonSummary
import com.example.domain.SpendingAnomalyAlert
import com.example.domain.TagStat
import com.example.domain.WeekdayWeekendSummary
import com.example.ui.components.LumaAnimatedProgressBar
import com.example.ui.components.LumaAnomalyAlertCard
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaInteractive6MonthTrendChart
import com.example.ui.components.LumaMultiChartStudio
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaSpendingCalendarHeatmap
import com.example.ui.components.StatsChartType
import com.example.ui.components.LumaWeekdayWeekendCard
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import com.example.ui.components.RollingMoneyText
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaElasticEntrance
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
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
    onSettleReimburse: (TransactionEntity, Long) -> Unit,
    onRefundOffsetWithCollapse: ((TransactionEntity, Double, Long, String, Boolean) -> Unit)? = null
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    var periodIdx by remember { mutableIntStateOf(0) }          // 0 = 周期(月度), 1 = 全年
    var flowTypeIdx by remember { mutableIntStateOf(0) }        // 0 = 净支出, 1 = 收入
    var compositionModeIdx by remember { mutableIntStateOf(0) } // 0 = 按分类, 1 = 按标签
    var chartType by remember { mutableStateOf(StatsChartType.DONUT) }
    var selectedSliceId by remember { mutableStateOf<String?>(null) }

    // Active precision filters for Spending Composition (supports Tag, Category, or Category × Tag!)
    var filterCategoryId by remember { mutableStateOf<String?>(null) }
    var filterTag by remember { mutableStateOf<String?>(null) }
    var filterExpanded by remember { mutableStateOf(false) }
    var trendCategoryFilter by remember { mutableStateOf<String?>(null) }

    var drillDownCatId by remember { mutableStateOf<String?>(null) }
    var drillDownTag by remember { mutableStateOf<String?>(null) }
    var refundTargetTx by remember { mutableStateOf<TransactionEntity?>(null) }

    val ledgerId = state.selectedLedger?.id ?: 1L
    val targetType = if (flowTypeIdx == 0) "EXPENSE" else "INCOME"

    val basePeriodTxs = remember(state.cycleTransactions, state.yearTransactions, periodIdx) {
        if (periodIdx == 0) state.cycleTransactions else state.yearTransactions
    }
    val ledgerAllTxs = remember(state.allTransactions, ledgerId) {
        state.allTransactions.filter { it.ledgerId == ledgerId }
    }

    val hasActiveFilter = filterCategoryId != null || filterTag != null

    // 120Hz Off-Main-Thread Analytics Bundle (runs on Dispatchers.Default so switching filters/periods never hitches UI)
    val analyticsBundle by produceState(
        initialValue = StatsAnalyticsSnapshot(),
        key1 = state.allTransactions,
        key2 = listOf(ledgerId, state.selectedYear, state.selectedMonth, state.prefs.paydayStartDay, state.prefs.customCategories),
        key3 = Triple(periodIdx, targetType, filterCategoryId to filterTag)
    ) {
        value = withContext(Dispatchers.Default) {
            val prevPeriodTxs = if (periodIdx == 0) {
                val (py, pm) = BillingCycleEngine.shiftAnchor(state.selectedYear, state.selectedMonth, -1)
                val prevCycle = BillingCycleEngine.cycleFor(py, pm, state.prefs.paydayStartDay)
                BillingCycleEngine.filterTransactionsInCycle(state.allTransactions, ledgerId, prevCycle)
            } else {
                BillingCycleEngine.filterTransactionsInYear(state.allTransactions, ledgerId, state.selectedYear - 1)
            }
            val prevYearSamePeriodTxs = if (periodIdx == 0) {
                val yoyCycle = BillingCycleEngine.cycleFor(state.selectedYear - 1, state.selectedMonth, state.prefs.paydayStartDay)
                BillingCycleEngine.filterTransactionsInCycle(state.allTransactions, ledgerId, yoyCycle)
            } else {
                BillingCycleEngine.filterTransactionsInYear(state.allTransactions, ledgerId, state.selectedYear - 1)
            }
            val allCats = HabitAnalyticsEngine.computeCategoryBreakdown(basePeriodTxs, emptyList(), emptyList(), targetType)
                .map { it.category }
            val tags = HabitAnalyticsEngine.computeTagStats(basePeriodTxs, targetType)
            val filteredCurr = HabitAnalyticsEngine.filterByDimension(basePeriodTxs, filterCategoryId, filterTag)
            val filteredPrev = HabitAnalyticsEngine.filterByDimension(prevPeriodTxs, filterCategoryId, filterTag)
            val filteredPrevYear = HabitAnalyticsEngine.filterByDimension(prevYearSamePeriodTxs, filterCategoryId, filterTag)
            val comp = HabitAnalyticsEngine.computePeriodComparison(filteredCurr, filteredPrev, filteredPrevYear, targetType)
            val catStats = HabitAnalyticsEngine.computeCategoryBreakdown(filteredCurr, filteredPrev, filteredPrevYear, targetType)
            val tagSlices = HabitAnalyticsEngine.computeTagBreakdownAsSlices(filteredCurr, filteredPrev, filteredPrevYear, targetType)
            val trend = HabitAnalyticsEngine.computeSixMonthTrend(
                allTransactions = state.allTransactions,
                ledgerId = ledgerId,
                anchorYear = state.selectedYear,
                anchorMonth = state.selectedMonth,
                paydayStartDay = state.prefs.paydayStartDay
            )
            val scopedCycle = HabitAnalyticsEngine.filterByDimension(state.cycleTransactions, filterCategoryId, filterTag)
            val heatmap = HabitAnalyticsEngine.computeCalendarHeatmap(scopedCycle, state.activeCycle, targetType)
            val wdWe = HabitAnalyticsEngine.computeWeekdayVsWeekend(heatmap)
            val anom = if (targetType == "EXPENSE" && periodIdx == 0) {
                HabitAnalyticsEngine.detectSpendingAnomalies(state.allTransactions, ledgerId, state.activeCycle)
            } else emptyList()
            val pendingReimb = state.allTransactions.filter {
                it.reimburseStatus == "PENDING_REIMBURSE" || it.reimburseStatus == "PENDING_AA"
            }
            StatsAnalyticsSnapshot(
                allPeriodCategories = allCats,
                tagStats = tags,
                filteredPeriodTxs = filteredCurr,
                comparison = comp,
                categoryStats = catStats,
                tagSliceStats = tagSlices,
                sixMonthTrend = trend,
                heatmapCells = heatmap,
                weekdayWeekend = wdWe,
                anomalies = anom,
                pendingReimburseList = pendingReimb
            )
        }
    }

    val allPeriodCategories = analyticsBundle.allPeriodCategories
    val tagStats = analyticsBundle.tagStats
    val filteredPeriodTxs = analyticsBundle.filteredPeriodTxs
    val comparison = analyticsBundle.comparison
    val categoryStats = analyticsBundle.categoryStats
    val tagSliceStats = analyticsBundle.tagSliceStats
    val sixMonthTrend = analyticsBundle.sixMonthTrend
    val heatmapCells = analyticsBundle.heatmapCells
    val weekdayWeekend = analyticsBundle.weekdayWeekend
    val anomalies = analyticsBundle.anomalies
    val pendingReimburseList = analyticsBundle.pendingReimburseList

    val activeCompositionStats = if (compositionModeIdx == 0) categoryStats else tagSliceStats

    val activeFilterLabel = remember(filterCategoryId, filterTag) {
        buildList {
            filterCategoryId?.let { add(FinanceCatalog.findCategory(it).name) }
            filterTag?.let { add(if (it == "__untagged__") "未打标签" else "#$it") }
        }.joinToString(" × ")
    }

    fun handleSliceDrillDown(sliceId: String) {
        if (sliceId.startsWith(HabitAnalyticsEngine.TAG_SLICE_PREFIX)) {
            drillDownTag = sliceId.removePrefix(HabitAnalyticsEngine.TAG_SLICE_PREFIX)
        } else {
            drillDownCatId = sliceId
        }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = navBottomPadding + 132.dp),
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
                        onSelect = {
                            periodIdx = it
                            selectedSliceId = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                    LumaSegmentedControl(
                        items = listOf("净支出", "收入"),
                        selectedIndex = flowTypeIdx,
                        onSelect = {
                            flowTypeIdx = it
                            selectedSliceId = null
                            filterCategoryId = null
                            filterTag = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 0.5 End-of-Month Cashflow Forecast & Budget Traffic-Light Card
        if (periodIdx == 0 && flowTypeIdx == 0) {
            item(key = "cashflow_forecast_item", contentType = "forecast") {
                val forecastReport = remember(
                    state.allTransactions,
                    ledgerId,
                    state.activeCycle,
                    state.dailyAllowance
                ) {
                    com.example.domain.CashflowForecastEngine.computeForecast(
                        allTransactions = state.allTransactions,
                        ledgerId = ledgerId,
                        activeCycle = state.activeCycle,
                        dailyAllowance = state.dailyAllowance
                    )
                }
                com.example.ui.components.LumaCashflowForecastCard(
                    report = forecastReport,
                    privacyMask = state.prefs.privacyMask,
                    modifier = Modifier.lumaElasticEntrance(index = 0)
                )
            }
        }

        // 1. Precision Composition Filter Bar (Compact by default so Donut Chart lands above the fold!)
        if (allPeriodCategories.isNotEmpty() || tagStats.isNotEmpty()) {
            item(key = "stats_filter_bar", contentType = "filter_bar") {
                val showFullRows = filterExpanded || hasActiveFilter
                LumaGlassCard(contentPadding = if (showFullRows) 14.dp else 11.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { filterExpanded = !filterExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hasActiveFilter) "已筛选：$activeFilterLabel" else "按分类 / #标签 筛选花销组分",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (hasActiveFilter) luma.champagne else luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasActiveFilter) {
                                Text(
                                    text = "清除",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.expenseCoral,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .testTag("stats_clear_filters")
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(luma.expenseCoral.copy(alpha = 0.12f))
                                        .clickable {
                                            filterCategoryId = null
                                            filterTag = null
                                            selectedSliceId = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = if (showFullRows) "收起 ▲" else "展开筛选 ▾",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.sapphire,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showFullRows,
                        enter = expandVertically(
                            animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                        ) + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            if (allPeriodCategories.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    item(key = "filter_cat_all") {
                                        val sel = filterCategoryId == null
                                        FilterPillChip(
                                            label = "全部分类",
                                            selected = sel,
                                            accentColor = luma.fabContainer,
                                            selectedTextColor = luma.fabContent,
                                            onClick = {
                                                filterCategoryId = null
                                                selectedSliceId = null
                                            }
                                        )
                                    }
                                    items(allPeriodCategories, key = { "filter_cat_${it.id}" }) { cat ->
                                        val sel = filterCategoryId == cat.id
                                        FilterPillChip(
                                            label = cat.name,
                                            selected = sel,
                                            accentColor = cat.color,
                                            selectedTextColor = Color.White,
                                            onClick = {
                                                filterCategoryId = if (sel) null else cat.id
                                                selectedSliceId = null
                                                // Smart UX: picking a specific category while in category mode automatically switches to Tag breakdown so you see its #午餐/#外卖 composition!
                                                if (!sel && tagStats.isNotEmpty()) {
                                                    compositionModeIdx = 1
                                                }
                                            },
                                            modifier = Modifier.testTag("stats_filter_cat_${cat.id}")
                                        )
                                    }
                                }
                            }

                            if (tagStats.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    item(key = "filter_tag_all") {
                                        val sel = filterTag == null
                                        FilterPillChip(
                                            label = "全部标签",
                                            selected = sel,
                                            accentColor = luma.champagne,
                                            selectedTextColor = Color.White,
                                            onClick = {
                                                filterTag = null
                                                selectedSliceId = null
                                            }
                                        )
                                    }
                                    items(tagStats, key = { "filter_tag_${it.tag}" }) { item ->
                                        val sel = filterTag == item.tag
                                        FilterPillChip(
                                            label = "#${item.tag}",
                                            selected = sel,
                                            accentColor = luma.champagne,
                                            selectedTextColor = Color.White,
                                            onClick = {
                                                filterTag = if (sel) null else item.tag
                                                selectedSliceId = null
                                            },
                                            modifier = Modifier.testTag("stats_filter_tag_${item.tag}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Period Total + MoM / YoY Variance Card (dynamically reflects active Category / #Tag filter!)
        item {
            LumaGlassCard(
                modifier = Modifier
                    .animateItem()
                    .lumaElasticEntrance(index = 0)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                hasActiveFilter && flowTypeIdx == 0 -> "$activeFilterLabel · 净支出"
                                hasActiveFilter -> "$activeFilterLabel · 总收入"
                                flowTypeIdx == 0 -> "本时段净支出（已扣退款）"
                                else -> "本时段总收入"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        RollingMoneyText(
                            amount = comparison.currentTotal,
                            privacyMask = state.prefs.privacyMask,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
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

        // 3. Spending Spike Anomaly Alert Banner
        if (anomalies.isNotEmpty() && !hasActiveFilter) {
            item {
                LumaAnomalyAlertCard(
                    anomalies = anomalies,
                    privacyMask = state.prefs.privacyMask,
                    onInspectCategory = { alert -> drillDownCatId = alert.category.id }
                )
            }
        }

        // 4. Multi-Form Interactive Distribution Chart Card (5 Switchable Forms × 分类/标签)
        item {
            LumaGlassCard(
                modifier = Modifier
                    .animateItem()
                    .lumaElasticEntrance(index = 1)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = when {
                                compositionModeIdx == 1 && flowTypeIdx == 0 -> "标签花销多维图谱"
                                compositionModeIdx == 1 -> "标签收入多维图谱"
                                flowTypeIdx == 0 -> "分类消费多维图谱"
                                else -> "分类收入多维图谱"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = luma.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (compositionModeIdx == 1) {
                                "按 #标签 拆分 · ${chartType.hint}"
                            } else {
                                chartType.hint
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LumaSegmentedControl(
                        items = listOf("按分类", "按标签"),
                        selectedIndex = compositionModeIdx,
                        onSelect = {
                            compositionModeIdx = it
                            selectedSliceId = null
                        },
                        modifier = Modifier
                            .width(142.dp)
                            .testTag("stats_composition_mode_toggle")
                    )
                }
                Spacer(Modifier.height(10.dp))
                LumaMultiChartStudio(
                    chartType = chartType,
                    onSelectChartType = { chartType = it },
                    stats = activeCompositionStats,
                    selectedCategoryId = selectedSliceId,
                    onSelectCategory = { selectedSliceId = it },
                    onDrillDownCategory = { stat -> handleSliceDrillDown(stat.category.id) },
                    centerTitle = if (hasActiveFilter) activeFilterLabel else if (flowTypeIdx == 0) "总净支出" else "总收入",
                    centerAmount = formatMoney(comparison.currentTotal, state.prefs.privacyMask),
                    privacyMask = state.prefs.privacyMask,
                    timeTrendTxs = basePeriodTxs,
                    allLedgerTxs = ledgerAllTxs,
                    isYearMode = periodIdx == 1,
                    flowTargetType = targetType,
                    activeCycle = state.activeCycle,
                    selectedYear = state.selectedYear,
                    allPeriodCategories = allPeriodCategories,
                    trendCategoryId = filterCategoryId ?: trendCategoryFilter,
                    onSelectTrendCategory = { nextCat ->
                        trendCategoryFilter = nextCat
                        if (filterCategoryId != null && filterCategoryId != nextCat) {
                            filterCategoryId = nextCat
                        }
                    }
                )
            }
        }

        // 5. Click-to-Drill-Down Ranking Card (follows 按分类 / 按标签 mode + active filters!)
        item {
            LumaGlassCard(
                modifier = Modifier
                    .animateItem()
                    .lumaElasticEntrance(index = 2)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (compositionModeIdx == 1) "标签花销排行（点行下钻查账单）" else "分类排行（点击下钻查明细）",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        text = "共 ${filteredPeriodTxs.count { it.type == targetType }} 笔",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (activeCompositionStats.isEmpty()) {
                    Text(
                        text = if (hasActiveFilter) "当前筛选条件「$activeFilterLabel」暂无匹配账单。" else "当前时段暂无数据，记一笔即可生成交互式习惯分析。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = luma.textSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        activeCompositionStats.forEach { stat ->
                            val highlighted = selectedSliceId == stat.category.id
                            val pctFrac = (stat.sharePct / 100f).coerceIn(0f, 1f)
                            val rowInteraction = remember(stat.category.id) { MutableInteractionSource() }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("stats_category_row_${stat.category.id}")
                                    .lumaTactilePress(rowInteraction, pressedScale = 0.985f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (highlighted) stat.category.color.copy(alpha = 0.12f) else Color.Transparent)
                                    .border(
                                        width = if (highlighted) 0.9.dp else 0.dp,
                                        color = if (highlighted) stat.category.color.copy(alpha = 0.36f) else Color.Transparent,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable(interactionSource = rowInteraction, indication = null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedSliceId = stat.category.id
                                        handleSliceDrillDown(stat.category.id)
                                    }
                                    .padding(vertical = 8.dp, horizontal = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        stat.category.color.copy(alpha = if (luma.isDark) 0.28f else 0.22f),
                                                        stat.category.color.copy(alpha = if (luma.isDark) 0.14f else 0.09f)
                                                    )
                                                )
                                            )
                                            .border(
                                                width = 0.9.dp,
                                                brush = Brush.verticalGradient(
                                                    listOf(
                                                        Color.White.copy(alpha = if (luma.isDark) 0.22f else 0.72f),
                                                        stat.category.color.copy(alpha = 0.24f)
                                                    )
                                                ),
                                                shape = RoundedCornerShape(12.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(stat.category.icon, contentDescription = null, tint = stat.category.color, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "${stat.category.name} · ${stat.txCount}笔",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = luma.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            stat.momDeltaPct?.let { delta ->
                                                val sign = if (delta >= 0) "↑" else "↓"
                                                Text(
                                                    text = "$sign${String.format(Locale.US, "%.0f", abs(delta))}%",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (flowTypeIdx == 0 && delta > 20) luma.expenseCoral else luma.textTertiary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        Text(
                                            text = "占比 ${String.format(Locale.US, "%.1f", stat.sharePct)}% · 点击管理全部账单",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = formatMoney(stat.amount, state.prefs.privacyMask),
                                        style = LumaMoneySmallStyle,
                                        color = luma.textPrimary,
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(LumaIcons.ChevronRight, contentDescription = "下钻查看", tint = luma.textTertiary, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                LumaAnimatedProgressBar(
                                    progress = pctFrac,
                                    color = stat.category.color,
                                    trackColor = luma.hairline,
                                    height = 6.dp
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Interactive 6-Month Cashflow Bar + Net Savings Trend Curve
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

        // 7. Spending Calendar Heatmap & Workday vs Weekend Habit Analysis
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (hasActiveFilter) "$activeFilterLabel · 消费日历热力图" else "${state.selectedMonth}月周期消费日历热力图",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary
                    )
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

        // 8. Cross-Category #Tag Analytics Leaderboard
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
                            val isActive = filterTag == tagItem.tag
                            Row(
                                modifier = Modifier
                                    .lumaLiquidGlass(
                                        shape = RoundedCornerShape(14.dp),
                                        elevation = 2.dp,
                                        tintAlpha = if (isActive) 0.90f else if (luma.isDark) 0.56f else 0.78f,
                                        borderWidth = if (isActive) 1.2.dp else 0.7.dp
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

        // 9. Pending Reimbursements & AA Splits Settlement Panel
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
                                Row(
                                    modifier = Modifier
                                        .lumaTactilePress(
                                            pressedScale = 0.95f,
                                            onClick = { onSettleReimburse(tx, tx.accountId) }
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(luma.incomeGreen)
                                        .border(
                                            width = 0.9.dp,
                                            color = Color.White.copy(alpha = 0.28f),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        LumaIcons.CheckCircleOutline,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "核销回款",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Category Drill-Down Modal Sheet (respects active Tag filter!)
    drillDownCatId?.let { catId ->
        val cat = FinanceCatalog.findCategoryForType(catId, targetType)
        val catTxs = remember(filteredPeriodTxs, catId, targetType) {
            filteredPeriodTxs.filter {
                it.type == targetType &&
                    (it.categoryId == catId || FinanceCatalog.findCategoryForType(it.categoryId, targetType).id == catId)
            }.sortedByDescending { it.timestamp }
        }
        val netSum = catTxs.sumOf { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
        val titleSuffix = filterTag?.let { " · #$it" }.orEmpty()
        CategoryOrTagDrillDownSheet(
            title = "${cat.name}$titleSuffix 明细",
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

    // Tag Drill-Down Modal Sheet (respects active Category filter & handles untagged!)
    drillDownTag?.let { tag ->
        val tagTxs = remember(filteredPeriodTxs, tag, targetType) {
            filteredPeriodTxs.filter { tx ->
                tx.type == targetType && if (tag == "__untagged__") tx.parsedTags.isEmpty() else tag in tx.parsedTags
            }.sortedByDescending { it.timestamp }
        }
        val netSum = tagTxs.sumOf { if (it.type == "EXPENSE") it.netExpenseCny else it.amountCny }
        val catPrefix = filterCategoryId?.let { "${FinanceCatalog.findCategory(it).name} · " }.orEmpty()
        val tagLabel = if (tag == "__untagged__") "未打标签" else "#$tag"
        CategoryOrTagDrillDownSheet(
            title = "$catPrefix$tagLabel 关联账单",
            subtitle = "共 ${tagTxs.size} 笔 · 合计 ${formatMoney(netSum, state.prefs.privacyMask)}",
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
            onConfirmRefundWithCollapse = onRefundOffsetWithCollapse?.let { cb ->
                { amt, accId, noteStr, collapse -> cb(expenseTx, amt, accId, noteStr, collapse) }
            },
            onDismiss = { refundTargetTx = null }
        )
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    selectedTextColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) accentColor else luma.glassSurface)
            .border(
                width = if (selected) 0.dp else 0.7.dp,
                color = if (selected) Color.Transparent else luma.glassBorderSubtle,
                shape = RoundedCornerShape(11.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) selectedTextColor else luma.textPrimary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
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

private data class StatsAnalyticsSnapshot(
    val allPeriodCategories: List<CategoryInfo> = emptyList(),
    val tagStats: List<TagStat> = emptyList(),
    val filteredPeriodTxs: List<TransactionEntity> = emptyList(),
    val comparison: PeriodComparisonSummary = PeriodComparisonSummary(0.0, 0.0, null, 0.0, null),
    val categoryStats: List<CategoryStat> = emptyList(),
    val tagSliceStats: List<CategoryStat> = emptyList(),
    val sixMonthTrend: List<CycleTrendPoint> = emptyList(),
    val heatmapCells: List<HeatmapDayCell> = emptyList(),
    val weekdayWeekend: WeekdayWeekendSummary = WeekdayWeekendSummary(0.0, 0.0, 0.0, 0.0, 0, 0, null),
    val anomalies: List<SpendingAnomalyAlert> = emptyList(),
    val pendingReimburseList: List<TransactionEntity> = emptyList()
)
