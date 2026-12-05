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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.data.normalizeTagsList
import com.example.domain.LedgerFilterCriteria
import com.example.domain.LedgerSortOrder
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaFrostedGlass
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneySmallStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Multi-Dimensional Filter & Sort Bottom Sheet (Account, Currency, Tags, Amount Range, Sort Order).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MultiFilterBottomSheet(
    criteria: LedgerFilterCriteria,
    accounts: List<AccountEntity>,
    knownTags: List<String>,
    onApply: (LedgerFilterCriteria) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = luma.canvasBackground,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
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
                IconButton(onClick = onDismiss) {
                    Icon(LumaIcons.Close, contentDescription = "关闭", tint = luma.textSecondary)
                }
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
                    OutlinedTextField(
                        value = minAmtStr,
                        onValueChange = { minAmtStr = it },
                        label = { Text("最低金额") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Text("至", style = MaterialTheme.typography.labelMedium, color = luma.textTertiary)
                    OutlinedTextField(
                        value = maxAmtStr,
                        onValueChange = { maxAmtStr = it },
                        label = { Text("最高金额") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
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
            .clickable(onClick = onClick)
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
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) tint.copy(alpha = 0.11f) else luma.hairline.copy(alpha = 0.45f))
            .clickable(enabled = enabled, onClick = onClick)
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
    val luma = LocalLumaColors.current
    var selectedCatId by remember { mutableStateOf("food") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量修改 $selectedCount 笔分类") },
        text = {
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
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(selectedCatId)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = luma.fabContainer, contentColor = luma.fabContent)
            ) { Text("确认应用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("迁移 $selectedCount 笔账单至账户") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("系统将原子扣减原账户、重算目标账户余额。", style = MaterialTheme.typography.bodySmall, color = luma.textSecondary)
                accounts.forEach { acc ->
                    val sel = acc.id == selectedAccId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) Color(acc.accentHex).copy(alpha = 0.16f) else luma.hairline.copy(alpha = 0.5f))
                            .border(
                                width = if (sel) 1.dp else 0.dp,
                                color = if (sel) Color(acc.accentHex) else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { selectedAccId = acc.id }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(acc.name, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        if (sel) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color(acc.accentHex), modifier = Modifier.size(18.dp))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(selectedAccId)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = luma.fabContainer, contentColor = luma.fabContent)
            ) { Text("确认迁移") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("为 $selectedCount 笔账单添加标签") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                OutlinedTextField(
                    value = customInput,
                    onValueChange = { customInput = it },
                    label = { Text("或输入新标签（逗号/空格分隔）") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val combined = (chosenTags.toList() + normalizeTagsList(customInput)).distinct()
                    if (combined.isNotEmpty()) {
                        onConfirm(combined)
                    }
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = luma.fabContainer, contentColor = luma.fabContent)
            ) { Text("添加标签") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/**
 * Dialog to record a partial or full Refund Offset against an existing EXPENSE transaction.
 */
@Composable
fun RefundOffsetDialog(
    expenseTx: TransactionEntity,
    accounts: List<AccountEntity>,
    privacyMask: Boolean,
    onConfirmRefund: (refundAmountCny: Double, receiveAccountId: Long, note: String) -> Unit,
    onDismiss: () -> Unit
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

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        title = { Text("记录退款冲抵原支出") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "原支出 ${formatMoney(expenseTx.amountCny, privacyMask)} · 最多可冲抵 ${formatMoney(remainingRefundable, privacyMask)}。退款将退回账户并净扣原支出，不会虚增收入或总支出。",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary
                )
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("退款金额 (¥)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                Text("退回账户", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    accounts.take(4).forEach { acc ->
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
                OutlinedTextField(
                    value = noteStr,
                    onValueChange = { noteStr = it },
                    label = { Text("退款说明") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = MoneyMath.roundCents(amountStr.toDoubleOrNull() ?: 0.0)
                    if (amt > 0.0 && amt <= remainingRefundable + 0.001) {
                        onConfirmRefund(amt, selectedAccId, noteStr)
                        onDismiss()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = luma.incomeGreen, contentColor = Color.White),
                modifier = Modifier.testTag("confirm_refund_offset_button")
            ) { Text("确认冲抵") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * Click-to-Drill-Down Sheet launched when user taps a Donut Category, Anomaly Alert, or Tag Row.
 * Lists all matching transactions and enables direct Edit, Refund Offset, Settle Reimburse, or Delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accountsMap = remember(accounts) { accounts.associateBy { it.id } }
    val dateFmt = remember { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = luma.canvasBackground,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge, color = luma.textPrimary)
                        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(LumaIcons.Close, contentDescription = "关闭", tint = luma.textSecondary)
                }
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
                        val accName = accountsMap[tx.accountId]?.name ?: "默认账户"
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
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickTemplateManagerSheet(
    templates: List<QuickTemplateEntity>,
    accounts: List<AccountEntity>,
    privacyMask: Boolean,
    onCreateTemplate: (title: String, type: String, amount: Double, currencyCode: String, categoryId: String, accountId: Long, tagsCsv: String, note: String) -> Unit,
    onDeleteTemplate: (QuickTemplateEntity) -> Unit,
    onExecuteTemplate: (QuickTemplateEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateForm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = luma.canvasBackground,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("常用消费速记模板", style = MaterialTheme.typography.titleLarge, color = luma.textPrimary)
                    Text("点一下即刻入账，支持 4 秒内 Toast 一键撤回", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(LumaIcons.Close, contentDescription = "关闭", tint = luma.textSecondary)
                }
            }

            if (showCreateForm) {
                var title by remember { mutableStateOf("") }
                var amountStr by remember { mutableStateOf("") }
                var selectedCatId by remember { mutableStateOf("food") }
                var selectedAccId by remember(accounts) { mutableLongStateOf(accounts.firstOrNull()?.id ?: 1L) }
                var tagsInput by remember { mutableStateOf("") }

                LumaGlassCard(contentPadding = 14.dp) {
                    Text("新建 2 秒速记模板", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("模板短名（如：美式咖啡 / 地铁通勤）") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it },
                        label = { Text("固定金额 (¥)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FinanceCatalog.expenseCategories.take(6).forEach { cat ->
                            FilterSelectablePill(
                                label = cat.name,
                                selected = selectedCatId == cat.id,
                                accent = cat.color,
                                selectedTextColor = Color.White,
                                onClick = { selectedCatId = cat.id }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        accounts.take(4).forEach { acc ->
                            FilterSelectablePill(
                                label = acc.name,
                                selected = selectedAccId == acc.id,
                                accent = Color(acc.accentHex),
                                selectedTextColor = Color.White,
                                onClick = { selectedAccId = acc.id }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tagsInput,
                        onValueChange = { tagsInput = it },
                        label = { Text("默认标签（可选，逗号分隔）") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LumaFrostedButton(
                            text = "取消",
                            onClick = { showCreateForm = false },
                            modifier = Modifier.weight(1f)
                        )
                        LumaPrimaryButton(
                            text = "保存模板",
                            onClick = {
                                val amt = amountStr.toDoubleOrNull() ?: 0.0
                                if (amt > 0.0) {
                                    onCreateTemplate(
                                        title.ifBlank { FinanceCatalog.findCategory(selectedCatId).name },
                                        "EXPENSE",
                                        amt,
                                        "CNY",
                                        selectedCatId,
                                        selectedAccId,
                                        tagsInput,
                                        title
                                    )
                                    showCreateForm = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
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
