package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AccountEntity
import com.example.data.RecurringRuleEntity
import com.example.domain.BillRadarSummary
import com.example.domain.BillUrgency
import com.example.domain.BudgetTrafficLight
import com.example.domain.CashflowForecastReport
import com.example.domain.CreditCardCycleConfig
import com.example.domain.UpcomingBillKind
import com.example.ui.theme.LocalLumaColors
import java.util.Locale

/**
 * End-of-Month Cashflow Projection & Budget Traffic-Light Liquid Glass Card.
 */
@Composable
fun LumaCashflowForecastCard(
    report: CashflowForecastReport,
    privacyMask: Boolean,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val lightColor = when (report.trafficLight) {
        BudgetTrafficLight.SAFE -> luma.incomeGreen
        BudgetTrafficLight.CAUTION -> luma.warningAmber
        BudgetTrafficLight.DANGER -> luma.expenseCoral
        BudgetTrafficLight.UNSET -> luma.champagne
    }

    LumaGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cashflow_forecast_card")
    ) {
        // Header with animated-feel traffic-light orb badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "月末结余智能预测",
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "已过 ${report.elapsedDays}/${report.totalDays} 天 · 剩余 ${report.remainingDays} 天",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textTertiary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(lightColor.copy(alpha = 0.15f))
                    .border(0.7.dp, lightColor.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(lightColor)
                )
                Text(
                    text = report.trafficLight.badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = lightColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // 3-Column Forecast KPI Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ForecastMetricTile(
                label = "预计总支出",
                value = formatMoney(report.projectedMonthExpense, privacyMask),
                valueColor = luma.textPrimary,
                modifier = Modifier.weight(1f)
            )
            ForecastMetricTile(
                label = "预计月末结余",
                value = formatMoney(report.projectedMonthBalance, privacyMask),
                valueColor = if (report.projectedMonthBalance >= 0) luma.incomeGreen else luma.expenseCoral,
                modifier = Modifier.weight(1f)
            )
            ForecastMetricTile(
                label = if (report.effectiveBudget != null) "剩余日均安全额" else "当前日均支出",
                value = formatMoney(
                    if (report.effectiveBudget != null) report.safeDailyLimit else report.dailyBurnRate,
                    privacyMask
                ),
                valueColor = lightColor,
                modifier = Modifier.weight(1f)
            )
        }

        // Budget vs Time Dual Pace Bar
        if (report.effectiveBudget != null) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "预算已用 ${String.format(Locale.US, "%.0f%%", report.budgetUsedPct)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = lightColor,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "时间进度 ${String.format(Locale.US, "%.0f%%", report.timeProgressPct)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = luma.textSecondary
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(luma.subtleFill)
            ) {
                val budgetFrac = (report.budgetUsedPct / 100f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth(budgetFrac)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(lightColor.copy(alpha = 0.72f), lightColor)
                            )
                        )
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = report.headline,
            style = MaterialTheme.typography.bodyMedium,
            color = luma.textPrimary,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = report.advice,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary
        )
    }
}

@Composable
private fun ForecastMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(luma.subtleFill)
            .border(0.6.dp, luma.hairline, RoundedCornerShape(13.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = valueColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Credit Card Statement / Repayment & Recurring Subscription Radar Card.
 */
@Composable
fun LumaBillRadarCard(
    radar: BillRadarSummary,
    creditAccounts: List<AccountEntity>,
    creditCycles: Map<Long, CreditCardCycleConfig>,
    privacyMask: Boolean,
    onConfigureCreditCard: (AccountEntity) -> Unit,
    onTriggerRecurringNow: (RecurringRuleEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current

    LumaGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("bill_radar_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "信用卡与订阅预警雷达",
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "月均固定支出 ${formatMoney(radar.monthlyFixedExpenseTotal, privacyMask)} · 年化 ${formatMoney(radar.annualizedFixedExpenseTotal, privacyMask)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (radar.dueWithin7DaysCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(luma.warningAmber.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "7天内 ${radar.dueWithin7DaysCount} 项",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.warningAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Quick credit card cycle configuration chips
        if (creditAccounts.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                creditAccounts.take(3).forEach { card ->
                    val cfg = creditCycles[card.id]
                    val label = if (cfg != null) {
                        "${card.name} (${cfg.statementDay}账/${cfg.repaymentDay}还)"
                    } else {
                        "${card.name} · 设账单/还款日"
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(luma.champagne.copy(alpha = if (cfg != null) 0.14f else 0.08f))
                            .border(0.7.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onConfigureCreditCard(card)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (radar.upcomingBills.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "暂无待提醒的信用卡还款日或周期订阅。点击上方信用卡即可设置账单日与还款日，或在下方添加周期账单。",
                style = MaterialTheme.typography.bodySmall,
                color = luma.textTertiary
            )
        } else {
            Spacer(Modifier.height(10.dp))
            radar.upcomingBills.take(6).forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        thickness = 0.5.dp,
                        color = luma.hairline
                    )
                }
                val urgencyColor = when (item.urgency) {
                    BillUrgency.DUE_TODAY -> luma.expenseCoral
                    BillUrgency.DUE_SOON -> luma.warningAmber
                    BillUrgency.UPCOMING -> when (item.kind) {
                        UpcomingBillKind.CREDIT_REPAYMENT -> luma.champagne
                        UpcomingBillKind.CREDIT_STATEMENT -> luma.sapphire
                        UpcomingBillKind.SUBSCRIPTION -> luma.incomeGreen
                    }
                }
                val countdownLabel = when (item.daysUntilDue) {
                    0 -> "今天到期"
                    1 -> "明天"
                    else -> "${item.daysUntilDue} 天后"
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(urgencyColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = item.kind.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = urgencyColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.size(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = countdownLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = urgencyColor,
                            fontWeight = FontWeight.Bold
                        )
                        if (item.amount != null && item.amount > 0.0) {
                            Text(
                                text = formatMoney(item.amount, privacyMask),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = luma.textPrimary
                            )
                        }
                        item.recurringRule?.let { rule ->
                            Text(
                                text = "立即入账",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onTriggerRecurringNow(rule)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreditCardCycleEditorDialog(
    account: AccountEntity,
    initialConfig: CreditCardCycleConfig?,
    onDismiss: () -> Unit,
    onSave: (CreditCardCycleConfig) -> Unit,
    onRemove: () -> Unit
) {
    val luma = LocalLumaColors.current
    var stmtDayText by remember(account.id) { mutableStateOf((initialConfig?.statementDay ?: 10).toString()) }
    var repayDayText by remember(account.id) { mutableStateOf((initialConfig?.repaymentDay ?: 25).toString()) }
    var limitText by remember(account.id) {
        mutableStateOf(
            if ((initialConfig?.creditLimit ?: 0.0) > 0.0) initialConfig!!.creditLimit.toInt().toString() else ""
        )
    }

    LumaGlassDialog(
        title = "${account.name} 账单与还款日",
        eyebrow = "CREDIT CARD RADAR",
        icon = LumaIcons.CreditCard,
        iconTint = luma.champagne,
        onDismiss = onDismiss,
        actions = {
            if (initialConfig != null) {
                LumaFrostedButton(
                    text = "清除提醒",
                    tint = luma.expenseCoral,
                    onClick = {
                        onRemove()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                LumaFrostedButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
            }
            LumaPrimaryButton(
                text = "保存",
                onClick = {
                    val stmt = stmtDayText.toIntOrNull()?.coerceIn(1, 28) ?: 10
                    val repay = repayDayText.toIntOrNull()?.coerceIn(1, 28) ?: 25
                    val limit = limitText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    onSave(CreditCardCycleConfig(account.id, stmt, repay, limit))
                    onDismiss()
                },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LumaTextField(
                value = stmtDayText,
                onValueChange = { stmtDayText = it.filter { c -> c.isDigit() }.take(2) },
                label = "每月账单日 (1–28)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            LumaTextField(
                value = repayDayText,
                onValueChange = { repayDayText = it.filter { c -> c.isDigit() }.take(2) },
                label = "每月最后还款日 (1–28)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            LumaTextField(
                value = limitText,
                onValueChange = { limitText = it.filter { c -> c.isDigit() || c == '.' }.take(10) },
                label = "授信额度（可选，元）",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
    }
}
