package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.FinanceCatalog
import com.example.data.PendingAutoRecordEntity
import com.example.data.TransactionEntity
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.RollingMoneyText
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaFrostedGlass
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneyLargeStyle
import com.example.ui.theme.LumaMoneySmallStyle
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.QuickEntryTab
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LedgerFilter(val label: String) {
    ALL("全部"),
    EXPENSE("仅支出"),
    INCOME("仅收入"),
    REIMBURSE("待报销/AA")
}

@Composable
fun LedgerScreen(
    state: FinanceDashboardState,
    onSelectLedger: (Long) -> Unit,
    onShiftMonth: (Int) -> Unit,
    onTogglePrivacy: () -> Unit,
    onOpenQuickEntry: (QuickEntryTab, TransactionEntity?) -> Unit,
    onDeleteTx: (TransactionEntity) -> Unit,
    onSettleReimburse: (TransactionEntity, Long) -> Unit,
    onConfirmAutoRecord: (Long) -> Unit,
    onDismissAutoRecord: (Long) -> Unit,
    onSimulateAutoNotify: () -> Unit,
    onOpenStrokePad: () -> Unit
) {
    val luma = LocalLumaColors.current
    var ledgerMenuOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(LedgerFilter.ALL) }
    var inspectingTx by remember { mutableStateOf<TransactionEntity?>(null) }

    val accountsMap = remember(state.accounts) { state.accounts.associateBy { it.id } }

    val filteredTransactions = remember(state.monthTransactions, searchQuery, activeFilter) {
        state.monthTransactions.filter { tx ->
            val matchesFilter = when (activeFilter) {
                LedgerFilter.ALL -> true
                LedgerFilter.EXPENSE -> tx.type == "EXPENSE"
                LedgerFilter.INCOME -> tx.type == "INCOME"
                LedgerFilter.REIMBURSE -> tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA"
            }
            val q = searchQuery.trim()
            val matchesQuery = q.isBlank() ||
                tx.note.contains(q, ignoreCase = true) ||
                FinanceCatalog.findCategory(tx.categoryId).name.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val dayFormat = remember { SimpleDateFormat("M月d日 EEEE", Locale.CHINA) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val groupedByDay = remember(filteredTransactions) {
        filteredTransactions.groupBy { tx -> dayFormat.format(Date(tx.timestamp)) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 162.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Unified Editorial Header + Frosted Ledger Controls
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LumaScreenHeader(
                    eyebrow = "LUMALEDGER · ${state.selectedYear}.${String.format(Locale.US, "%02d", state.selectedMonth)}",
                    title = "账本明细",
                    trailing = {
                        Box(
                            modifier = Modifier
                                .testTag("ledger_stroke_pad_button")
                                .size(38.dp)
                                .lumaFrostedGlass(shape = CircleShape, elevation = 3.dp)
                                .clickable { onOpenStrokePad() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = LumaIcons.Gesture,
                                contentDescription = "打开屏幕手势画板",
                                tint = luma.champagne,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .testTag("privacy_mask_toggle")
                                .size(38.dp)
                                .lumaFrostedGlass(shape = CircleShape, elevation = 3.dp)
                                .clickable { onTogglePrivacy() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.prefs.privacyMask) LumaIcons.VisibilityOff else LumaIcons.Visibility,
                                contentDescription = "隐私隐藏金额",
                                tint = if (state.prefs.privacyMask) luma.champagne else luma.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(luma.champagne.copy(alpha = 0.14f))
                                .border(0.65.dp, luma.champagne.copy(alpha = 0.34f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = LumaIcons.LocalFireDepartment,
                                contentDescription = "连续打卡",
                                tint = luma.champagne,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "${state.prefs.currentStreak}天",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box {
                        val ledger = state.selectedLedger
                        val ledgerColor = Color(ledger?.accentHex ?: 0xFF9A7B4F)
                        Row(
                            modifier = Modifier
                                .testTag("ledger_switcher_button")
                                .lumaFrostedGlass(shape = RoundedCornerShape(18.dp), elevation = 3.dp)
                                .clickable { ledgerMenuOpen = true }
                                .padding(horizontal = 13.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(ledgerColor)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = ledger?.name ?: "日常账本",
                                style = MaterialTheme.typography.labelLarge,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "切换账本",
                                tint = luma.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = ledgerMenuOpen,
                            onDismissRequest = { ledgerMenuOpen = false }
                        ) {
                            state.ledgers.forEach { item ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(item.accentHex))
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("${item.name} (${item.defaultCurrency})")
                                        }
                                    },
                                    onClick = {
                                        onSelectLedger(item.id)
                                        ledgerMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .lumaFrostedGlass(shape = RoundedCornerShape(18.dp), elevation = 3.dp)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { onShiftMonth(-1) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(LumaIcons.ChevronLeft, contentDescription = "上个月", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = "${state.selectedYear}年${state.selectedMonth}月",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        IconButton(
                            onClick = { onShiftMonth(1) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(LumaIcons.ChevronRight, contentDescription = "下个月", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // 2. Pending Auto-Bookkeeping Confirmation Queue (1-tap confirm!)
        items(state.pendingAutoRecords, key = { "auto_${it.id}" }) { pending ->
            PendingAutoRecordBanner(
                record = pending,
                privacyMask = state.prefs.privacyMask,
                onConfirm = { onConfirmAutoRecord(pending.id) },
                onDismiss = { onDismissAutoRecord(pending.id) }
            )
        }

        // 3. Monthly Luminous Optical Hero Card
        item {
            val ledgerAccent = Color(state.selectedLedger?.accentHex ?: 0xFF9A7B4F)
            LumaAuroraHeroCard(
                accentPrimary = ledgerAccent,
                accentSecondary = luma.indigo,
                accentTertiary = luma.cyan
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.selectedMonth}月结余 (${state.selectedLedger?.name ?: "日常账本"})",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    if (state.pendingReimburseTotal > 0.0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.2f))
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "待收/报销 ${formatMoney(state.pendingReimburseTotal, state.prefs.privacyMask)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                RollingMoneyText(
                    amount = state.monthlyBalance,
                    privacyMask = state.prefs.privacyMask,
                    style = LumaMoneyLargeStyle,
                    color = Color.White
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text("本月支出", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.height(2.dp))
                        RollingMoneyText(
                            amount = state.monthlyExpense,
                            privacyMask = state.prefs.privacyMask,
                            style = LumaMoneySmallStyle,
                            color = Color.White
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text("本月收入", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.height(2.dp))
                        RollingMoneyText(
                            amount = state.monthlyIncome,
                            privacyMask = state.prefs.privacyMask,
                            style = LumaMoneySmallStyle,
                            color = Color.White
                        )
                    }
                }

                // Overall Monthly Budget Traffic Light Bar
                val overallBudget = state.overallMonthlyBudget
                if (overallBudget != null && overallBudget > 0) {
                    Spacer(Modifier.height(14.dp))
                    val ratio = (state.monthlyExpense / overallBudget).toFloat().coerceIn(0f, 1.2f)
                    val statusColor = when {
                        ratio >= 0.95f -> Color(0xFFE06D5E)
                        ratio >= 0.75f -> Color(0xFFDAA44A)
                        else -> Color(0xFF4BA87D)
                    }
                    val statusLabel = when {
                        ratio >= 0.95f -> "红灯超支"
                        ratio >= 0.75f -> "黄灯预警"
                        else -> "绿灯健康"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "总预算 ${formatMoney(overallBudget, state.prefs.privacyMask)} · 已用 ${(ratio * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { ratio.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = statusColor,
                        trackColor = Color.White.copy(alpha = 0.22f)
                    )
                }
            }
        }

        // 4. Search & Quick Filter Row + Quick Batch AI Organizer Pill
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索商户、备注或分类…", color = luma.textTertiary) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = luma.textSecondary) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清除", tint = luma.textSecondary)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = luma.glassSurface,
                        unfocusedContainerColor = luma.glassSurface,
                        focusedBorderColor = luma.sapphire.copy(alpha = 0.6f),
                        unfocusedBorderColor = luma.glassBorderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LedgerFilter.entries) { filter ->
                        val active = activeFilter == filter
                        Box(
                            modifier = Modifier
                                .then(
                                    if (active) {
                                        Modifier
                                            .clip(RoundedCornerShape(15.dp))
                                            .background(luma.fabContainer)
                                    } else {
                                        Modifier.lumaFrostedGlass(shape = RoundedCornerShape(15.dp), elevation = 2.dp)
                                    }
                                )
                                .clickable { activeFilter = filter }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) luma.fabContent else luma.textSecondary,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .testTag("quick_batch_organize_chip")
                                .clip(RoundedCornerShape(16.dp))
                                .background(luma.champagne.copy(alpha = 0.12f))
                                .border(0.65.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                .clickable { onOpenQuickEntry(QuickEntryTab.AI_BATCH, null) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(LumaIcons.AutoAwesome, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(14.dp))
                            Text(
                                text = "一段话批量整理",
                                style = MaterialTheme.typography.labelLarge,
                                color = luma.champagne
                            )
                        }
                    }
                }
            }
        }

        // 5. Empty State or Daily Grouped Glass Cards
        if (groupedByDay.isEmpty()) {
            item {
                LumaGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = 22.dp
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_empty_ledger_1796430618036),
                            contentDescription = "空账单插画",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(165.dp)
                                .clip(RoundedCornerShape(18.dp))
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "本月账单轻如羽翼",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "点下方「+ 记一笔」手写、一句话批量整理、轻敲手机背面两下或双指下滑，也可模拟支付通知体验自动记账。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            LumaPrimaryButton(
                                text = "一段话整理记账",
                                onClick = { onOpenQuickEntry(QuickEntryTab.AI_BATCH, null) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("empty_batch_ai_button")
                            )
                            LumaFrostedButton(
                                text = "模拟支付通知",
                                onClick = onSimulateAutoNotify,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("empty_sim_auto_button")
                            )
                        }
                    }
                }
            }
        } else {
            groupedByDay.forEach { (dayLabel, dayList) ->
                item(key = "day_$dayLabel") {
                    val dayExp = dayList.filter { it.type == "EXPENSE" }.sumOf { it.amountCny }
                    val dayInc = dayList.filter { it.type == "INCOME" }.sumOf { it.amountCny }
                    LumaGlassCard(contentPadding = 14.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = luma.textSecondary
                            )
                            Text(
                                text = buildString {
                                    if (dayExp > 0) append("支 ${formatMoney(dayExp, state.prefs.privacyMask)} ")
                                    if (dayInc > 0) append("收 ${formatMoney(dayInc, state.prefs.privacyMask)}")
                                }.trim(),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = luma.textTertiary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        dayList.forEachIndexed { idx, tx ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 52.dp, top = 4.dp, bottom = 4.dp),
                                    thickness = 0.5.dp,
                                    color = luma.hairline
                                )
                            }
                            TransactionRowItem(
                                tx = tx,
                                accountName = accountsMap[tx.accountId]?.name ?: "默认账户",
                                timeLabel = timeFormat.format(Date(tx.timestamp)),
                                privacyMask = state.prefs.privacyMask,
                                onClick = { inspectingTx = tx }
                            )
                        }
                    }
                }
            }
        }
    }

    // Transaction Detail / Edit / Delete / Settle Reimbursement Modal
    inspectingTx?.let { tx ->
        val cat = FinanceCatalog.findCategory(tx.categoryId)
        val accName = accountsMap[tx.accountId]?.name ?: "默认账户"
        val isPendingReimburse = tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA"
        AlertDialog(
            onDismissRequest = { inspectingTx = null },
            shape = RoundedCornerShape(26.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(cat.icon, contentDescription = null, tint = cat.color)
                    Text(tx.note.ifBlank { cat.name }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "金额：${formatMoney(tx.amountCny, state.prefs.privacyMask)}" +
                            if (tx.currencyCode != "CNY") "（原币 ${tx.currencyCode} ${String.format(Locale.US, "%.2f", tx.originalAmount)}）" else "",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text("分类：${cat.name} · 账户：$accName", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                    Text("记录方式：${entrySourceLabel(tx.entrySource)}", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                    if (isPendingReimburse) {
                        val pendingAmt = if (tx.splitAmount > 0) tx.splitAmount else tx.amountCny
                        Text(
                            text = "当前处于「${if (tx.reimburseStatus == "PENDING_AA") "AA待收" else "待报销"}」状态，待回款 ${formatMoney(pendingAmt, state.prefs.privacyMask)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.warningAmber
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isPendingReimburse) {
                        Button(
                            onClick = {
                                onSettleReimburse(tx, tx.accountId)
                                inspectingTx = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = luma.incomeGreen)
                        ) {
                            Text("一键核销回款")
                        }
                    }
                    TextButton(onClick = {
                        inspectingTx = null
                        onOpenQuickEntry(QuickEntryTab.MANUAL, tx)
                    }) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("编辑")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onDeleteTx(tx)
                        inspectingTx = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = luma.expenseCoral)
                ) {
                    Icon(LumaIcons.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("删除")
                }
            }
        )
    }
}

@Composable
private fun PendingAutoRecordBanner(
    record: PendingAutoRecordEntity,
    privacyMask: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val cat = FinanceCatalog.findCategory(record.categoryId)
    LumaGlassCard(
        cornerRadius = 22.dp,
        contentPadding = 14.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, luma.sapphire.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(luma.sapphire.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(LumaIcons.NotificationsActive, contentDescription = null, tint = luma.sapphire, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(
                        text = "自动捕获 · ${record.sourceApp}",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.sapphire,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${record.merchant} · ${cat.name}",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = "${if (record.type == "INCOME") "+" else "-"}${formatMoney(record.amount, privacyMask)}",
                style = LumaMoneySmallStyle,
                color = if (record.type == "INCOME") luma.incomeGreen else luma.expenseCoral
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onDismiss) {
                Text("忽略", color = luma.textSecondary)
            }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = luma.sapphire),
                modifier = Modifier.testTag("confirm_auto_record_${record.id}")
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("一键入账")
            }
        }
    }
}

@Composable
private fun TransactionRowItem(
    tx: TransactionEntity,
    accountName: String,
    timeLabel: String,
    privacyMask: Boolean,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    val cat = FinanceCatalog.findCategory(tx.categoryId)
    val isIncome = tx.type == "INCOME"
    val isTransfer = tx.type == "TRANSFER"
    val amountColor = when {
        isIncome -> luma.incomeGreen
        isTransfer -> luma.sapphire
        else -> luma.textPrimary
    }
    val sign = when {
        isIncome -> "+"
        isTransfer -> "⇄"
        else -> "-"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(cat.color.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(cat.icon, contentDescription = cat.name, tint = cat.color, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = tx.note.ifBlank { cat.name },
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA") {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(luma.warningAmber.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = if (tx.reimburseStatus == "PENDING_AA") "AA待收" else "待报销",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.warningAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else if (tx.reimburseStatus == "REIMBURSED" || tx.reimburseStatus == "AA_SETTLED") {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(luma.incomeGreen.copy(alpha = 0.15f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "已核销",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.incomeGreen
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${cat.name} · $accountName · $timeLabel" +
                    if (tx.entrySource != "MANUAL") " · ${entrySourceLabel(tx.entrySource)}" else "",
                style = MaterialTheme.typography.labelMedium,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "$sign${formatMoney(tx.amountCny, privacyMask)}",
                style = LumaMoneySmallStyle,
                color = amountColor
            )
            if (tx.currencyCode != "CNY") {
                val cur = FinanceCatalog.findCurrency(tx.currencyCode)
                Text(
                    text = "${cur.symbol}${String.format(Locale.US, "%.1f", tx.originalAmount)} ${cur.code}",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textTertiary
                )
            }
        }
    }
}

private fun entrySourceLabel(source: String): String = when (source) {
    "AUTO_NOTIFY" -> "通知自动"
    "BACK_TAP" -> "背部敲击"
    "GESTURE" -> "屏幕手势"
    "SHARE" -> "分享直达"
    "AI_SINGLE" -> "智能速记"
    "AI_BATCH" -> "批量整理"
    "RECURRING" -> "周期自动"
    "REIMBURSE_SETTLE" -> "报销核销"
    else -> "手动记账"
}
