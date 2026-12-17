package com.example.ui.sheets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AccountEntity
import com.example.data.FinanceCatalog
import com.example.data.MoneyMath
import com.example.data.QuickTemplateEntity
import com.example.data.TransactionEntity
import com.example.data.normalizeTagsCsv
import com.example.data.normalizeTagsList
import com.example.domain.LedgerFilterCriteria
import com.example.domain.LedgerSortOrder
import com.example.ui.components.LocalLumaDismiss
import com.example.ui.components.LumaBottomSheet
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaFrostedCloseButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaFrostedGlass
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneySmallStyle
import com.example.viewmodel.FinanceDashboardState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Multi-Dimensional Filter & Sort Bottom Sheet (Account, Currency, Tags, Amount Range, Sort Order).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiFilterBottomSheet(
    criteria: LedgerFilterCriteria,
    accounts: List<AccountEntity>,
    knownTags: List<String>,
    onApply: (LedgerFilterCriteria) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current

    var selectedAccountIds by remember(criteria) { mutableStateOf(criteria.accountIds) }
    var selectedCurrencies by remember(criteria) { mutableStateOf(criteria.currencies) }
    var selectedTags by remember(criteria) { mutableStateOf(criteria.tags) }
    var minAmtStr by remember(criteria) {
        mutableStateOf(criteria.minAmount?.let { String.format(Locale.US, "%.2f", it).trimEnd('0').trimEnd('.') } ?: "")
    }
    var maxAmtStr by remember(criteria) {
        mutableStateOf(criteria.maxAmount?.let { String.format(Locale.US, "%.2f", it).trimEnd('0').trimEnd('.') } ?: "")
    }
    var sortOrder by remember(criteria) { mutableStateOf(criteria.sortOrder) }

    LumaBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(LumaIcons.FilterList, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(20.dp))
                    Text("多维组合筛选与排序", style = MaterialTheme.typography.titleLarge, color = luma.textPrimary)
                }
                val smoothDismiss = LocalLumaDismiss.current ?: onDismiss
                LumaFrostedCloseButton(onClick = smoothDismiss)
            }

            // Sort order
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("排序方式", style = MaterialTheme.typography.labelLarge, color = luma.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LedgerSortOrder.entries.forEach { order ->
                        val active = sortOrder == order
                        FilterSelectablePill(
                            label = order.label,
                            selected = active,
                            accent = luma.fabContainer,
                            selectedTextColor = luma.fabContent,
                            onClick = { sortOrder = order }
                        )
                    }
                }
            }

            // Accounts
            if (accounts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("资金账户（可多选）", style = MaterialTheme.typography.labelLarge, color = luma.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        accounts.forEach { acc ->
                            val active = acc.id in selectedAccountIds
                            FilterSelectablePill(
                                label = acc.name,
                                selected = active,
                                accent = Color(acc.accentHex),
                                selectedTextColor = Color.White,
                                onClick = {
                                    selectedAccountIds = if (active) selectedAccountIds - acc.id else selectedAccountIds + acc.id
                                }
                            )
                        }
                    }
                }
            }

            // Currencies
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("币种筛选", style = MaterialTheme.typography.labelLarge, color = luma.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FinanceCatalog.currencies.forEach { cur ->
                        val active = cur.code in selectedCurrencies
                        FilterSelectablePill(
                            label = "${cur.code} ${cur.symbol}",
                            selected = active,
                            accent = luma.sapphire,
                            selectedTextColor = Color.White,
                            onClick = {
                                selectedCurrencies = if (active) selectedCurrencies - cur.code else selectedCurrencies + cur.code
                            }
                        )
                    }
                }
            }

            // Tags
            if (knownTags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("标签交集 (#Tags)", style = MaterialTheme.typography.labelLarge, color = luma.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        knownTags.forEach { tag ->
                            val active = tag in selectedTags
                            FilterSelectablePill(
                                label = "#$tag",
                                selected = active,
                                accent = luma.champagne,
                                selectedTextColor = Color.White,
                                onClick = {
                                    selectedTags = if (active) selectedTags - tag else selectedTags + tag
                                }
                            )
                        }
                    }
                }
            }

            // Amount Range
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("人民币金额区间 (¥)", style = MaterialTheme.typography.labelLarge, color = luma.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LumaTextField(
                        value = minAmtStr,
                        onValueChange = { minAmtStr = it },
                        label = "最低金额",
                        placeholder = "0",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Text("至", style = MaterialTheme.typography.labelMedium, color = luma.textTertiary)
                    LumaTextField(
                        value = maxAmtStr,
                        onValueChange = { maxAmtStr = it },
                        label = "最高金额",
                        placeholder = "不限",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "清空条件",
                    onClick = {
                        onApply(
                            criteria.copy(
                                accountIds = emptySet(),
                                currencies = emptySet(),
                                tags = emptySet(),
                                minAmount = null,
                                maxAmount = null,
                                sortOrder = LedgerSortOrder.TIME_DESC
                            )
                        )
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("filter_reset_button")
                )
                LumaPrimaryButton(
                    text = "应用筛选",
                    icon = Icons.Rounded.Check,
                    onClick = {
                        val minV = minAmtStr.toDoubleOrNull()?.takeIf { it >= 0.0 }
                        val maxV = maxAmtStr.toDoubleOrNull()?.takeIf { it >= 0.0 }
                        val normalizedMin = if (minV != null && maxV != null && minV > maxV) maxV else minV
                        val normalizedMax = if (minV != null && maxV != null && minV > maxV) minV else maxV
                        onApply(
                            criteria.copy(
                                accountIds = selectedAccountIds,
                                currencies = selectedCurrencies,
                                tags = selectedTags,
                                minAmount = normalizedMin,
                                maxAmount = normalizedMax,
                                sortOrder = sortOrder
                            )
                        )
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("filter_apply_button")
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun FilterSelectablePill(
    label: String,
    selected: Boolean,
    accent: Color,
    selectedTextColor: Color,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    Box(
        modifier = Modifier
            .lumaTactilePress(onClick = onClick)
            .then(
                if (selected) {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent)
                } else {
                    Modifier.lumaLiquidGlass(
                        shape = RoundedCornerShape(14.dp),
                        elevation = 1.dp,
                        tintAlpha = if (luma.isDark) 0.56f else 0.72f,
                        borderWidth = 0.65.dp
                    )
                }
            )
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) selectedTextColor else luma.textPrimary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

/**
 * Floating Liquid Glass Action Bar shown when user enters Long-Press Batch Multi-Select Mode.
 */
@Composable
fun BatchActionFloatingDock(
    visible: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    onToggleSelectAll: () -> Unit,
    onEditCategory: () -> Unit,
    onMoveAccount: () -> Unit,
    onAddTag: () -> Unit,
    onDeleteSelected: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .lumaLiquidGlass(
                    shape = RoundedCornerShape(26.dp),
                    elevation = 16.dp,
                    tintAlpha = if (luma.isDark) 0.88f else 0.94f,
                    borderWidth = 0.95.dp,
                    isActiveLens = true
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "已选中 $selectedCount 笔账单",
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onToggleSelectAll,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(LumaIcons.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (allSelected) "取消全选" else "全选")
                    }
                    TextButton(
                        onClick = onExit,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("退出", color = luma.textSecondary)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BatchMiniButton(
                    label = "改分类",
                    icon = LumaIcons.Edit,
                    tint = luma.textPrimary,
                    enabled = selectedCount > 0,
                    onClick = onEditCategory,
                    modifier = Modifier.weight(1f).testTag("batch_edit_category_button")
                )
                BatchMiniButton(
                    label = "移账户",
                    icon = LumaIcons.DriveFileMove,
                    tint = luma.sapphire,
                    enabled = selectedCount > 0,
                    onClick = onMoveAccount,
                    modifier = Modifier.weight(1f).testTag("batch_move_account_button")
                )
                BatchMiniButton(
                    label = "贴标签",
                    icon = LumaIcons.Label,
                    tint = luma.champagne,
                    enabled = selectedCount > 0,
                    onClick = onAddTag,
                    modifier = Modifier.weight(1f).testTag("batch_add_tag_button")
                )
                BatchMiniButton(
                    label = "删除",
                    icon = LumaIcons.DeleteOutline,
                    tint = luma.expenseCoral,
                    enabled = selectedCount > 0,
                    onClick = onDeleteSelected,
                    modifier = Modifier.weight(1f).testTag("batch_delete_button")
                )
            }
        }
    }
}

@Composable
private fun BatchMiniButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .lumaTactilePress(enabled = enabled, onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) tint.copy(alpha = 0.11f) else luma.subtleFill)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) tint else luma.textTertiary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) tint else luma.textTertiary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulkCategoryDialog(
    selectedCount: Int,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCatId by remember { mutableStateOf("food") }
    LumaGlassDialog(
        title = "批量修改 $selectedCount 笔分类",
        eyebrow = "BATCH EDIT",
        subtitle = "选择新的目标分类后立即统一应用",
        icon = LumaIcons.FilterList,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = "确认应用",
                onClick = {
                    onConfirm(selectedCatId)
                    onDismiss()
                },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FinanceCatalog.allCategories.forEach { cat ->
                val active = selectedCatId == cat.id
                FilterSelectablePill(
                    label = cat.name,
                    selected = active,
                    accent = cat.color,
                    selectedTextColor = Color.White,
                    onClick = { selectedCatId = cat.id }
                )
            }
        }
    }
}

@Composable
fun BulkMoveAccountDialog(
    selectedCount: Int,
    accounts: List<AccountEntity>,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var selectedAccId by remember(accounts) { mutableLongStateOf(accounts.firstOrNull()?.id ?: 1L) }
    LumaGlassDialog(
        title = "迁移 $selectedCount 笔账单至账户",
        eyebrow = "BATCH MOVE",
        subtitle = "系统将原子扣减原账户并重算目标账户余额",
        icon = LumaIcons.AccountBalanceWallet,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = "确认迁移",
                onClick = {
                    onConfirm(selectedAccId)
                    onDismiss()
                },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { acc ->
                val sel = acc.id == selectedAccId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) Color(acc.accentHex).copy(alpha = 0.16f) else luma.subtleFill)
                        .border(
                            width = if (sel) 1.dp else 0.6.dp,
                            color = if (sel) Color(acc.accentHex) else luma.glassBorderSubtle,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { selectedAccId = acc.id }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(acc.name, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                    if (sel) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color(acc.accentHex), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulkTagDialog(
    selectedCount: Int,
    knownTags: List<String>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var chosenTags by remember { mutableStateOf(emptySet<String>()) }
    var customInput by remember { mutableStateOf("") }

    LumaGlassDialog(
        title = "为 $selectedCount 笔账单添加标签",
        eyebrow = "BATCH TAGS",
        subtitle = "支持多选已有标签或输入新标签（逗号/空格分隔）",
        icon = LumaIcons.Label,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = "添加标签",
                onClick = {
                    val combined = (chosenTags.toList() + normalizeTagsList(customInput)).distinct()
                    if (combined.isNotEmpty()) {
                        onConfirm(combined)
                    }
                    onDismiss()
                },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            knownTags.forEach { tag ->
                val active = tag in chosenTags
                FilterSelectablePill(
                    label = "#$tag",
                    selected = active,
                    accent = luma.champagne,
                    selectedTextColor = Color.White,
                    onClick = {
                        chosenTags = if (active) chosenTags - tag else chosenTags + tag
                    }
                )
            }
        }
        LumaTextField(
            value = customInput,
            onValueChange = { customInput = it },
            label = "新增自定义标签",
            placeholder = "例如：出差, 客户招待"
        )
    }
}

/**
 * Unified Liquid Glass Dialog to record a partial or full Refund Offset against an existing EXPENSE transaction.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RefundOffsetDialog(
    expenseTx: TransactionEntity,
    accounts: List<AccountEntity>,
    privacyMask: Boolean,
    onConfirmRefund: (refundAmountCny: Double, receiveAccountId: Long, note: String) -> Unit,
    onDismiss: () -> Unit,
    onConfirmRefundWithCollapse: ((refundAmountCny: Double, receiveAccountId: Long, note: String, collapseIfFullShortTerm: Boolean) -> Unit)? = null
) {
    val luma = LocalLumaColors.current
    val remainingRefundable = MoneyMath.roundCents((expenseTx.amountCny - expenseTx.refundedAmountCny).coerceAtLeast(0.0))
    var amountStr by remember(expenseTx.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", remainingRefundable).trimEnd('0').trimEnd('.'))
    }
    var selectedAccId by remember(expenseTx.id, accounts) {
        mutableLongStateOf(expenseTx.accountId)
    }
    var noteStr by remember(expenseTx.id) { mutableStateOf("退款冲抵 · ${expenseTx.note.ifBlank { FinanceCatalog.findCategory(expenseTx.categoryId).name }}") }

    val parsedAmt = MoneyMath.roundCents(amountStr.toDoubleOrNull() ?: 0.0)
    val eligibleShortTermFull = remember(expenseTx.id, parsedAmt, selectedAccId) {
        com.example.data.FinanceRepository.shouldCollapseShortTermFullRefund(
            expense = expenseTx,
            refundAmountCny = parsedAmt,
            receiveAccountId = selectedAccId,
            refundTimestampMs = System.currentTimeMillis()
        )
    }
    var collapseShortTerm by remember(expenseTx.id) { mutableStateOf(true) }

    val refundProgressLabel = if (expenseTx.refundedAmountCny > 0.0) {
        "已退 ${formatMoney(expenseTx.refundedAmountCny, privacyMask)} · 还可退 ${formatMoney(remainingRefundable, privacyMask)}"
    } else {
        "原支出 ${formatMoney(expenseTx.amountCny, privacyMask)} · 最多可冲抵 ${formatMoney(remainingRefundable, privacyMask)}"
    }

    LumaGlassDialog(
        title = "记录退款冲抵原支出",
        eyebrow = "REFUND OFFSET",
        subtitle = refundProgressLabel,
        icon = LumaIcons.Undo,
        iconTint = luma.incomeGreen,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = if (eligibleShortTermFull && collapseShortTerm) "直接抵消原账" else "确认冲抵",
                onClick = {
                    val amt = MoneyMath.roundCents(amountStr.toDoubleOrNull() ?: 0.0)
                    if (amt > 0.0 && amt <= remainingRefundable + 0.001) {
                        if (onConfirmRefundWithCollapse != null) {
                            onConfirmRefundWithCollapse(amt, selectedAccId, noteStr, collapseShortTerm)
                        } else {
                            onConfirmRefund(amt, selectedAccId, noteStr)
                        }
                        onDismiss()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("confirm_refund_offset_button")
            )
        }
    ) {
        Text(
            text = "短期全额原路退款可直接抵消原消费记录并回滚余额；部分退款或退至其他账户则按冲抵流水留痕，不虚增收入。",
            style = MaterialTheme.typography.bodySmall,
            color = luma.textSecondary
        )
        LumaTextField(
            value = amountStr,
            onValueChange = { amountStr = it },
            label = "退款金额 (¥)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        Text("选择退回账户（支持全部自定义账户）", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { acc ->
                val active = acc.id == selectedAccId
                FilterSelectablePill(
                    label = acc.name,
                    selected = active,
                    accent = Color(acc.accentHex),
                    selectedTextColor = Color.White,
                    onClick = { selectedAccId = acc.id }
                )
            }
        }
        if (eligibleShortTermFull) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.incomeGreen.copy(alpha = if (collapseShortTerm) 0.14f else 0.06f))
                    .border(
                        width = 0.8.dp,
                        color = if (collapseShortTerm) luma.incomeGreen.copy(alpha = 0.45f) else luma.glassBorderSubtle,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { collapseShortTerm = !collapseShortTerm }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "全额原路退款直接抵消（清理原消费）",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (collapseShortTerm) luma.incomeGreen else luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "72 小时内同一件消费全额退回原账户，直接消除流水、避免账本一买一退杂乱",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
                androidx.compose.material3.Switch(
                    checked = collapseShortTerm,
                    onCheckedChange = { collapseShortTerm = it }
                )
            }
        }
        if (!eligibleShortTermFull || !collapseShortTerm) {
            LumaTextField(
                value = noteStr,
                onValueChange = { noteStr = it },
                label = "退款说明"
            )
        }
    }
}

/**
 * Click-to-Drill-Down Sheet launched when user taps a Donut Category, Anomaly Alert, or Tag Row.
 * Lists all matching transactions and enables direct Edit, Refund Offset, Settle Reimburse, or Delete.
 */
@Composable
fun CategoryOrTagDrillDownSheet(
    title: String,
    subtitle: String,
    accentColor: Color,
    transactions: List<TransactionEntity>,
    accounts: List<AccountEntity>,
    privacyMask: Boolean,
    onEditTx: (TransactionEntity) -> Unit,
    onRefundOffset: (TransactionEntity) -> Unit,
    onSettleReimburse: (TransactionEntity, Long) -> Unit,
    onDeleteTx: (TransactionEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val accountsMap = remember(accounts) { accounts.associateBy { it.id } }
    val dateFmt = remember { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

    LumaBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                val smoothDismiss = LocalLumaDismiss.current ?: onDismiss
                LumaFrostedCloseButton(onClick = smoothDismiss)
            }

            Spacer(Modifier.height(10.dp))

            if (transactions.isEmpty()) {
                LumaGlassCard {
                    Text("当前周期该分类下暂无符合条件明细。", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                }
                Spacer(Modifier.height(24.dp))
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(transactions, key = { "drill_${it.id}" }) { tx ->
                        val cat = FinanceCatalog.findCategory(tx.categoryId)
                        val accName = if (tx.accountId <= 0L) "不记账户" else (accountsMap[tx.accountId]?.name ?: "其他账户")
                        LumaGlassCard(contentPadding = 14.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(cat.color.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(cat.icon, contentDescription = null, tint = cat.color, modifier = Modifier.size(19.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tx.note.ifBlank { cat.name },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = luma.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$accName · ${dateFmt.format(Date(tx.timestamp))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary
                                    )
                                    if (tx.refundedAmountCny > 0.0) {
                                        Text(
                                            text = "已退款冲抵 ${formatMoney(tx.refundedAmountCny, privacyMask)} · 净支出 ${formatMoney(tx.netExpenseCny, privacyMask)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.incomeGreen
                                        )
                                    }
                                }
                                Text(
                                    text = formatMoney(if (tx.type == "EXPENSE") tx.netExpenseCny else tx.amountCny, privacyMask),
                                    style = LumaMoneySmallStyle,
                                    color = if (tx.type == "INCOME") luma.incomeGreen else luma.textPrimary
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), thickness = 0.5.dp, color = luma.hairline)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA") {
                                    TextButton(onClick = { onSettleReimburse(tx, tx.accountId) }) {
                                        Text("核销", color = luma.incomeGreen)
                                    }
                                }
                                if (tx.type == "EXPENSE" && tx.netExpenseCny > 0.0) {
                                    TextButton(onClick = {
                                        onDismiss()
                                        onRefundOffset(tx)
                                    }) {
                                        Text("退款冲抵", color = luma.champagne)
                                    }
                                }
                                TextButton(onClick = {
                                    onDismiss()
                                    onEditTx(tx)
                                }) {
                                    Icon(LumaIcons.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("编辑")
                                }
                                TextButton(
                                    onClick = { onDeleteTx(tx) },
                                    colors = ButtonDefaults.textButtonColors(contentColor = luma.expenseCoral)
                                ) {
                                    Icon(LumaIcons.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2-Second Quick Template Manager Sheet (View, Delete, Create reusable consumption templates).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickTemplateManagerSheet(
    templates: List<QuickTemplateEntity>,
    accounts: List<AccountEntity>,
    privacyMask: Boolean,
    onCreateTemplate: (title: String, type: String, amount: Double, currencyCode: String, categoryId: String, accountId: Long, tagsCsv: String, note: String) -> Unit,
    onDeleteTemplate: (QuickTemplateEntity) -> Unit,
    onExecuteTemplate: (QuickTemplateEntity) -> Unit,
    onDismiss: () -> Unit,
    knownTags: List<String> = emptyList()
) {
    val luma = LocalLumaColors.current
    var showCreateForm by remember { mutableStateOf(false) }

    LumaBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(
                        text = "常用消费速记模板",
                        style = MaterialTheme.typography.titleLarge,
                        color = luma.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "同步全部自定义分类、账户与标签 · 点一下即刻入账",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val smoothDismiss = LocalLumaDismiss.current ?: onDismiss
                LumaFrostedCloseButton(onClick = smoothDismiss)
            }

            if (showCreateForm) {
                var txType by remember { mutableStateOf("EXPENSE") }
                var title by remember { mutableStateOf("") }
                var amountStr by remember { mutableStateOf("") }
                var selectedCatId by remember { mutableStateOf("food") }
                var selectedAccId by remember(accounts) { mutableLongStateOf(accounts.firstOrNull()?.id ?: TransactionEntity.NO_ACCOUNT_ID) }
                var selectedTags by remember { mutableStateOf(emptySet<String>()) }
                var customTagInput by remember { mutableStateOf("") }

                val availableCategories = remember(
                    txType,
                    FinanceCatalog.expenseCategories.size,
                    FinanceCatalog.incomeCategories.size
                ) {
                    if (txType == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
                }
                val mergedTagChoices = remember(knownTags) {
                    (knownTags + FinanceDashboardState.DEFAULT_KNOWN_TAGS).distinct()
                }

                LumaGlassCard(contentPadding = 14.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("新建 2 秒速记模板", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)

                        LumaSegmentedControl(
                            items = listOf("支出模板", "收入模板"),
                            selectedIndex = if (txType == "INCOME") 1 else 0,
                            onSelect = { idx ->
                                val nextType = if (idx == 1) "INCOME" else "EXPENSE"
                                if (nextType != txType) {
                                    txType = nextType
                                    val nextList = if (nextType == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
                                    selectedCatId = nextList.firstOrNull()?.id ?: "food"
                                }
                            }
                        )

                        LumaTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = "模板短名（如：美式咖啡 / 地铁通勤 / 兼职入账）",
                            placeholder = "留空则使用所选分类名"
                        )
                        LumaTextField(
                            value = amountStr,
                            onValueChange = { amountStr = it },
                            label = "固定金额 (¥)",
                            placeholder = "输入模板默认金额",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )

                        Text(
                            text = "分类（已同步全部内置与自定义分类 · ${availableCategories.size} 项）",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            availableCategories.forEach { cat ->
                                FilterSelectablePill(
                                    label = cat.name,
                                    selected = selectedCatId == cat.id,
                                    accent = cat.color,
                                    selectedTextColor = Color.White,
                                    onClick = { selectedCatId = cat.id }
                                )
                            }
                        }

                        Text(
                            text = "入账账户（已同步全部自定义账户）",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterSelectablePill(
                                label = "不记录账户",
                                selected = selectedAccId == TransactionEntity.NO_ACCOUNT_ID,
                                accent = luma.textSecondary,
                                selectedTextColor = Color.White,
                                onClick = { selectedAccId = TransactionEntity.NO_ACCOUNT_ID }
                            )
                            accounts.forEach { acc ->
                                FilterSelectablePill(
                                    label = acc.name,
                                    selected = selectedAccId == acc.id,
                                    accent = Color(acc.accentHex),
                                    selectedTextColor = Color.White,
                                    onClick = { selectedAccId = acc.id }
                                )
                            }
                        }

                        Text(
                            text = "快捷标签（点选已有标签或追加新标签）",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            mergedTagChoices.forEach { tag ->
                                val active = tag in selectedTags
                                FilterSelectablePill(
                                    label = "#$tag",
                                    selected = active,
                                    accent = luma.champagne,
                                    selectedTextColor = Color.White,
                                    onClick = {
                                        selectedTags = if (active) selectedTags - tag else selectedTags + tag
                                    }
                                )
                            }
                        }
                        LumaTextField(
                            value = customTagInput,
                            onValueChange = { customTagInput = it },
                            label = "补充新标签（可选，逗号或空格分隔）",
                            placeholder = "如：早高峰, 报销"
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            LumaFrostedButton(
                                text = "取消",
                                onClick = { showCreateForm = false },
                                modifier = Modifier.weight(1f)
                            )
                            LumaPrimaryButton(
                                text = "保存模板",
                                enabled = (amountStr.toDoubleOrNull() ?: 0.0) > 0.0,
                                onClick = {
                                    val amt = amountStr.toDoubleOrNull() ?: 0.0
                                    if (amt > 0.0) {
                                        val finalTagsCsv = normalizeTagsCsv(
                                            (selectedTags.toList() + normalizeTagsList(customTagInput)).distinct().joinToString(",")
                                        )
                                        onCreateTemplate(
                                            title.ifBlank { FinanceCatalog.findCategory(selectedCatId).name },
                                            txType,
                                            amt,
                                            "CNY",
                                            selectedCatId,
                                            selectedAccId,
                                            finalTagsCsv,
                                            title
                                        )
                                        showCreateForm = false
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_quick_template_button")
                            )
                        }
                    }
                }
            } else {
                LumaPrimaryButton(
                    text = "新增常用速记模板",
                    icon = Icons.Rounded.Add,
                    onClick = { showCreateForm = true },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(templates, key = { "tpl_${it.id}" }) { tpl ->
                    val cat = FinanceCatalog.findCategory(tpl.categoryId)
                    LumaGlassCard(
                        onClick = {
                            onExecuteTemplate(tpl)
                            onDismiss()
                        },
                        contentPadding = 12.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(cat.color.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(cat.icon, contentDescription = null, tint = cat.color, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tpl.title, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                val tagText = normalizeTagsList(tpl.tagsCsv).joinToString(" ") { "#$it" }
                                Text(
                                    text = "${cat.name} · 已用 ${tpl.useCount} 次" + if (tagText.isNotBlank()) " · $tagText" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = formatMoney(tpl.amount, privacyMask),
                                style = LumaMoneySmallStyle,
                                color = luma.textPrimary
                            )
                            IconButton(onClick = { onDeleteTemplate(tpl) }) {
                                Icon(LumaIcons.DeleteOutline, contentDescription = "删除模板", tint = luma.textTertiary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
