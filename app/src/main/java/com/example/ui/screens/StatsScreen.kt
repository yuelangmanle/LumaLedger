package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.FinanceCatalog
import com.example.data.TransactionEntity
import com.example.ui.components.DonutSlice
import com.example.ui.components.LumaDonutChartCanvas
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTrendLineCanvas
import com.example.ui.components.formatMoney
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneySmallStyle
import com.example.viewmodel.FinanceDashboardState
import java.util.Calendar
import java.util.Locale

@Composable
fun StatsScreen(
    state: FinanceDashboardState,
    onSettleReimburse: (TransactionEntity, Long) -> Unit
) {
    val luma = LocalLumaColors.current
    var periodIdx by remember { mutableIntStateOf(0) } // 0 = 月度, 1 = 年度
    var flowTypeIdx by remember { mutableIntStateOf(0) } // 0 = 支出, 1 = 收入
    var selectedCatId by remember { mutableStateOf<String?>(null) }

    val targetType = if (flowTypeIdx == 0) "EXPENSE" else "INCOME"
    val sourceTxs = remember(state.monthTransactions, state.yearTransactions, periodIdx, targetType) {
        val base = if (periodIdx == 0) state.monthTransactions else state.yearTransactions
        base.filter { it.type == targetType }
    }

    val totalAmount = remember(sourceTxs) { sourceTxs.sumOf { it.amountCny } }

    val categoryRanking = remember(sourceTxs) {
        sourceTxs.groupBy { it.categoryId }
            .map { (catId, list) ->
                val cat = FinanceCatalog.findCategory(catId)
                Triple(cat, list.sumOf { it.amountCny }, list.size)
            }
            .sortedByDescending { it.second }
    }

    val slices = remember(categoryRanking) {
        categoryRanking.map { (cat, sum, _) ->
            DonutSlice(id = cat.id, label = cat.name, value = sum, color = cat.color)
        }
    }

    val trendPoints = remember(sourceTxs, periodIdx) {
        val cal = Calendar.getInstance()
        if (periodIdx == 0) {
            val byDay = sourceTxs.groupBy { tx ->
                cal.timeInMillis = tx.timestamp
                cal.get(Calendar.DAY_OF_MONTH)
            }.mapValues { (_, list) -> list.sumOf { it.amountCny } }
            val days = byDay.keys.sorted()
            if (days.isEmpty()) listOf("1日" to 0.0, "15日" to 0.0, "30日" to 0.0)
            else days.map { d -> "${d}日" to (byDay[d] ?: 0.0) }
        } else {
            val byMonth = sourceTxs.groupBy { tx ->
                cal.timeInMillis = tx.timestamp
                cal.get(Calendar.MONTH) + 1
            }.mapValues { (_, list) -> list.sumOf { it.amountCny } }
            (1..12).map { m -> "${m}月" to (byMonth[m] ?: 0.0) }
        }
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
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LumaScreenHeader(
                    eyebrow = "ANALYTICS · ${state.selectedLedger?.name ?: "日常账本"}",
                    title = "财务统计"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LumaSegmentedControl(
                        items = listOf("${state.selectedMonth}月", "${state.selectedYear}全年"),
                        selectedIndex = periodIdx,
                        onSelect = { periodIdx = it; selectedCatId = null },
                        modifier = Modifier.weight(1f)
                    )
                    LumaSegmentedControl(
                        items = listOf("支出", "收入"),
                        selectedIndex = flowTypeIdx,
                        onSelect = { flowTypeIdx = it; selectedCatId = null },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Donut Chart Glass Card
        item {
            LumaGlassCard {
                val selectedSlice = slices.firstOrNull { it.id == selectedCatId }
                Text(
                    text = if (flowTypeIdx == 0) "分类支出结构" else "分类收入来源",
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    LumaDonutChartCanvas(
                        slices = slices,
                        selectedId = selectedCatId,
                        centerTitle = selectedSlice?.label ?: if (flowTypeIdx == 0) "总支出" else "总收入",
                        centerAmount = formatMoney(selectedSlice?.value ?: totalAmount, state.prefs.privacyMask),
                        modifier = Modifier.size(196.dp)
                    )
                }
                if (slices.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "点击下方分类可高亮聚焦对应扇区",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        }

        // Trend Line Chart Glass Card
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (periodIdx == 0) "当月每日波动趋势" else "${state.selectedYear}年月度走势",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary
                    )
                    Text(
                        text = "共 ${sourceTxs.size} 笔",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.textSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
                LumaTrendLineCanvas(
                    points = trendPoints,
                    lineColor = if (flowTypeIdx == 0) luma.champagne else luma.incomeGreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(trendPoints.firstOrNull()?.first.orEmpty(), style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                    Text(trendPoints.lastOrNull()?.first.orEmpty(), style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                }
            }
        }

        // Category Leaderboard
        item {
            LumaGlassCard {
                Text("分类排行榜", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                Spacer(Modifier.height(12.dp))
                if (categoryRanking.isEmpty()) {
                    Text("当前时段暂无数据，记一笔即可实时生成图表与排行。", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        categoryRanking.forEach { (cat, sum, count) ->
                            val pct = if (totalAmount > 0) (sum / totalAmount).toFloat() else 0f
                            val highlighted = selectedCatId == cat.id
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (highlighted) cat.color.copy(alpha = 0.1f) else Color.Transparent)
                                    .clickable { selectedCatId = if (highlighted) null else cat.id }
                                    .padding(vertical = 6.dp, horizontal = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(cat.color.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(cat.icon, contentDescription = null, tint = cat.color, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${cat.name} · ${count}笔",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = luma.textPrimary
                                        )
                                        Text(
                                            text = "占比 ${String.format(Locale.US, "%.1f", pct * 100)}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary
                                        )
                                    }
                                    Text(
                                        text = formatMoney(sum, state.prefs.privacyMask),
                                        style = LumaMoneySmallStyle,
                                        color = luma.textPrimary
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { pct.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = cat.color,
                                    trackColor = luma.hairline
                                )
                            }
                        }
                    }
                }
            }
        }

        // Pending Reimbursements & AA Splits Settlement Panel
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
}
