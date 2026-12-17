package com.example.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.MoneyMath
import com.example.data.SavingsChallengeEntity
import com.example.data.SavingsGoalEntity
import com.example.domain.ChallengePresetKind
import com.example.domain.SavingsChallengeFactory
import com.example.domain.SavingsFundingConfig
import com.example.domain.SavingsFundingMode
import com.example.domain.SavingsFundingResolver
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.components.formatMoney
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneySmallStyle
import java.util.Locale

private val GOAL_PALETTE = listOf(
    0xFF9A7B4FL to "香槟金",
    0xFF287050L to "翡翠绿",
    0xFF3A6B6EL to "矿石青",
    0xFF4A6580L to "深海蓝",
    0xFFB25D49L to "陶土橘",
    0xFF6B5B8EL to "暮光紫"
)

/**
 * Unified, transparent Deposit / Withdraw dialog for a Wish Jar:
 * Clearly shows source debit account -> target savings account, live post-transfer balances,
 * funding mode switching, and 1-tap creation of a dedicated "心愿小金库" account.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalTransferDialog(
    goal: SavingsGoalEntity,
    initialWithdraw: Boolean,
    accounts: List<AccountEntity>,
    fundingConfig: SavingsFundingConfig,
    lastUsedAccountId: Long,
    privacyMask: Boolean,
    onCreateDedicatedAccount: () -> Unit,
    onConfirm: (
        amount: Double,
        isWithdraw: Boolean,
        mode: SavingsFundingMode,
        sourceAccountId: Long?,
        targetAccountId: Long?,
        rememberAsDefault: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val resolved = remember(fundingConfig, accounts, lastUsedAccountId, goal.id) {
        SavingsFundingResolver.resolve(fundingConfig, accounts, lastUsedAccountId, goal.id)
    }

    var isWithdraw by remember { mutableStateOf(initialWithdraw && goal.currentAmount > 0.0) }
    var mode by remember { mutableStateOf(resolved.requestedMode) }
    var sourceId by remember(accounts) { mutableLongStateOf(resolved.sourceAccount?.id ?: 0L) }
    var targetId by remember(accounts) { mutableLongStateOf(resolved.targetAccount?.id ?: 0L) }
    var rememberAsDefault by remember { mutableStateOf(true) }

    val remainingToTarget = MoneyMath.roundCents((goal.targetAmount - goal.currentAmount).coerceAtLeast(0.0))
    var amountStr by remember(isWithdraw) {
        mutableStateOf(
            if (isWithdraw) {
                val suggested = minOf(200.0, goal.currentAmount)
                if (suggested > 0.0) String.format(Locale.US, "%.0f", suggested) else ""
            } else {
                if (remainingToTarget in 1.0..200.0) String.format(Locale.US, "%.0f", remainingToTarget) else "200"
            }
        )
    }

    val sourceAcc = accounts.firstOrNull { it.id == sourceId }
    val targetAcc = accounts.firstOrNull { it.id == targetId && it.id != sourceId }
    val parsedAmount = amountStr.toDoubleOrNull() ?: 0.0
    val effectiveAmount = if (isWithdraw) parsedAmount.coerceAtMost(goal.currentAmount) else parsedAmount
    val effectiveMode = if (mode == SavingsFundingMode.TRANSFER && (sourceAcc == null || targetAcc == null)) {
        if (sourceAcc != null) SavingsFundingMode.EXPENSE else SavingsFundingMode.BOOKKEEPING_ONLY
    } else {
        mode
    }
    val balancePreview = SavingsFundingResolver.previewBalances(
        source = sourceAcc,
        target = targetAcc,
        amount = effectiveAmount,
        mode = effectiveMode,
        isWithdraw = isWithdraw
    )
    val canConfirm = effectiveAmount > 0.0 && (!isWithdraw || goal.currentAmount > 0.0)

    LumaGlassDialog(
        title = if (isWithdraw) "从「${goal.title}」取出资金" else "向「${goal.title}」存入资金",
        eyebrow = if (isWithdraw) "WITHDRAW FROM JAR" else "DEPOSIT TO JAR",
        subtitle = "当前已攒 ${formatMoney(goal.currentAmount, privacyMask)} / 目标 ${formatMoney(goal.targetAmount, privacyMask)}",
        icon = LumaIcons.Savings,
        iconTint = Color(goal.accentHex),
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = if (isWithdraw) "确认取出" else "确认存入",
                enabled = canConfirm,
                onClick = {
                    if (canConfirm) {
                        onConfirm(
                            effectiveAmount,
                            isWithdraw,
                            effectiveMode,
                            sourceAcc?.id,
                            targetAcc?.id,
                            rememberAsDefault
                        )
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("goal_transfer_confirm_btn")
            )
        }
    ) {
        if (goal.currentAmount > 0.0) {
            LumaSegmentedControl(
                items = listOf("存入心愿", "从罐取出"),
                selectedIndex = if (isWithdraw) 1 else 0,
                onSelect = { isWithdraw = it == 1 }
            )
        }

        // Amount input + smart quick chips
        LumaTextField(
            value = amountStr,
            onValueChange = { amountStr = it },
            label = if (isWithdraw) "取出金额 (¥)" else "存入金额 (¥)",
            placeholder = "输入金额",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.testTag("goal_transfer_amount_input")
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val presets = if (isWithdraw) {
                buildList {
                    listOf(100.0, 200.0, 500.0).filter { it < goal.currentAmount }.forEach {
                        add("¥${it.toInt()}" to String.format(Locale.US, "%.0f", it))
                    }
                    add("全部取出" to String.format(Locale.US, "%.2f", goal.currentAmount).removeSuffix(".00"))
                }
            } else {
                buildList {
                    listOf("50", "100", "200", "500").forEach { add("+¥$it" to it) }
                    if (remainingToTarget > 0.0) {
                        val remStr = String.format(Locale.US, "%.2f", remainingToTarget).removeSuffix(".00")
                        add("一键补满 ¥$remStr" to remStr)
                    }
                }
            }
            presets.forEach { (label, rawVal) ->
                LumaGlassChip(
                    text = label,
                    selected = amountStr == rawVal,
                    accentColor = Color(goal.accentHex),
                    onClick = { amountStr = rawVal }
                )
            }
        }

        // Funding Mode Selector
        Text("资金联动方式", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SavingsFundingMode.entries.forEach { m ->
                LumaGlassChip(
                    text = m.shortLabel,
                    selected = mode == m,
                    accentColor = luma.champagne,
                    onClick = { mode = m }
                )
            }
        }

        // Account Pickers & Live Balance Preview
        if (mode != SavingsFundingMode.BOOKKEEPING_ONLY) {
            AccountFlowPickerBlock(
                accounts = accounts,
                mode = mode,
                isWithdraw = isWithdraw,
                sourceId = sourceId,
                targetId = targetId,
                onSelectSource = { newSrc ->
                    sourceId = newSrc
                    if (targetId == newSrc) {
                        targetId = accounts.firstOrNull { it.id != newSrc && !it.isLiability }?.id
                            ?: accounts.firstOrNull { it.id != newSrc }?.id
                            ?: 0L
                    }
                },
                onSelectTarget = { newDst ->
                    targetId = newDst
                    if (sourceId == newDst) {
                        sourceId = accounts.firstOrNull { it.id != newDst && !it.isLiability }?.id ?: 0L
                    }
                },
                onCreateDedicatedAccount = onCreateDedicatedAccount
            )

            // Live post-operation balance diff card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (effectiveMode == SavingsFundingMode.TRANSFER) {
                        if (isWithdraw) "资金流向：${targetAcc?.name ?: "-"} → ${sourceAcc?.name ?: "-"}"
                        else "资金流向：${sourceAcc?.name ?: "-"} → ${targetAcc?.name ?: "-"}"
                    } else {
                        if (isWithdraw) "资金流向：退回至 ${sourceAcc?.name ?: "-"}"
                        else "资金流向：从 ${sourceAcc?.name ?: "-"} 扣除（记储蓄支出）"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = luma.champagne
                )
                sourceAcc?.let { src ->
                    val after = balancePreview.sourceAfter ?: src.balance
                    Text(
                        text = "${src.name}：${formatMoney(src.balance, privacyMask)} → ${formatMoney(after, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
                if (effectiveMode == SavingsFundingMode.TRANSFER && targetAcc != null) {
                    val after = balancePreview.targetAfter ?: targetAcc.balance
                    Text(
                        text = "${targetAcc.name}：${formatMoney(targetAcc.balance, privacyMask)} → ${formatMoney(after, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.incomeGreen
                    )
                }
            }
        } else {
            Text(
                text = "当前选择「仅记进度」，本次操作只更新心愿罐进度条，不会变动任何账户余额。",
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary
            )
        }

        // Remember as default toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(luma.subtleFill)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("记住为默认存钱账户流向", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
            Switch(checked = rememberAsDefault, onCheckedChange = { rememberAsDefault = it })
        }
    }
}

@Composable
private fun AccountFlowPickerBlock(
    accounts: List<AccountEntity>,
    mode: SavingsFundingMode,
    isWithdraw: Boolean,
    sourceId: Long,
    targetId: Long,
    onSelectSource: (Long) -> Unit,
    onSelectTarget: (Long) -> Unit,
    onCreateDedicatedAccount: () -> Unit
) {
    val luma = LocalLumaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = if (isWithdraw) "退回到哪个账户" else "从哪个账户扣款",
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            accounts.forEach { acc ->
                LumaGlassChip(
                    text = acc.name,
                    selected = acc.id == sourceId,
                    accentColor = Color(acc.accentHex),
                    onClick = { onSelectSource(acc.id) }
                )
            }
        }

        if (mode == SavingsFundingMode.TRANSFER) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isWithdraw) "从哪个存钱账户取出" else "存到哪个账户",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(luma.champagne.copy(alpha = 0.14f))
                        .clickable(onClick = onCreateDedicatedAccount)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "+ 建心愿小金库",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            val targetCandidates = accounts.filter { it.id != sourceId }
            if (targetCandidates.isEmpty()) {
                Text(
                    text = "当前仅有 1 个账户，点击右上角「+ 建心愿小金库」即可开启双账户互转存钱。",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.warningAmber
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    targetCandidates.forEach { acc ->
                        LumaGlassChip(
                            text = acc.name,
                            selected = acc.id == targetId,
                            accentColor = Color(acc.accentHex),
                            onClick = { onSelectTarget(acc.id) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Create OR Edit a Wish Jar, including color theme and optional dedicated source/target accounts.
 */
@Composable
fun GoalEditorDialog(
    existingGoal: SavingsGoalEntity?,
    accounts: List<AccountEntity>,
    fundingConfig: SavingsFundingConfig,
    lastUsedAccountId: Long,
    onCreateDedicatedAccount: () -> Unit,
    onSave: (
        title: String,
        target: Double,
        accentHex: Long,
        note: String,
        sourceAccountId: Long,
        targetAccountId: Long
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val resolved = remember(fundingConfig, accounts, lastUsedAccountId, existingGoal?.id) {
        SavingsFundingResolver.resolve(fundingConfig, accounts, lastUsedAccountId, existingGoal?.id)
    }
    var title by remember { mutableStateOf(existingGoal?.title ?: "") }
    var target by remember {
        mutableStateOf(
            existingGoal?.targetAmount?.let { String.format(Locale.US, "%.2f", it).removeSuffix(".00") } ?: ""
        )
    }
    var note by remember { mutableStateOf(existingGoal?.note ?: "") }
    var selectedHex by remember { mutableLongStateOf(existingGoal?.accentHex ?: GOAL_PALETTE.first().first) }
    var sourceId by remember(accounts) { mutableLongStateOf(resolved.sourceAccount?.id ?: 0L) }
    var targetId by remember(accounts) { mutableLongStateOf(resolved.targetAccount?.id ?: 0L) }

    val parsedTarget = target.toDoubleOrNull() ?: 0.0
    val canSave = title.isNotBlank() && parsedTarget > 0.0

    LumaGlassDialog(
        title = if (existingGoal == null) "新建心愿储蓄罐" else "编辑心愿储蓄罐",
        eyebrow = if (existingGoal == null) "NEW WISH JAR" else "EDIT WISH JAR",
        subtitle = "支持定制水晶罐配色与专属扣款/存入账户",
        icon = LumaIcons.Savings,
        iconTint = Color(selectedHex),
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = if (existingGoal == null) "创建心愿" else "保存修改",
                enabled = canSave,
                onClick = {
                    if (canSave) {
                        onSave(title, parsedTarget, selectedHex, note, sourceId, targetId)
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        LumaTextField(
            value = title,
            onValueChange = { title = it },
            label = "心愿名称",
            placeholder = "例如：换新笔记本 / 京都旅行 / 应急基金"
        )
        LumaTextField(
            value = target,
            onValueChange = { target = it },
            label = "目标金额 (¥)",
            placeholder = "例如：8000",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        LumaTextField(
            value = note,
            onValueChange = { note = it },
            label = "激励备注（可选）",
            placeholder = "写一句鼓励自己的话"
        )

        Text("储蓄罐琉璃配色", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GOAL_PALETTE.forEach { (hex, label) ->
                val isSelected = selectedHex == hex
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .border(
                            width = if (isSelected) 2.5.dp else 0.8.dp,
                            color = if (isSelected) luma.textPrimary else Color.White.copy(alpha = 0.45f),
                            shape = CircleShape
                        )
                        .clickable { selectedHex = hex },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = label,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (accounts.isNotEmpty()) {
            AccountFlowPickerBlock(
                accounts = accounts,
                mode = if (fundingConfig.mode == SavingsFundingMode.BOOKKEEPING_ONLY) SavingsFundingMode.TRANSFER else fundingConfig.mode,
                isWithdraw = false,
                sourceId = sourceId,
                targetId = targetId,
                onSelectSource = { newSrc ->
                    sourceId = newSrc
                    if (targetId == newSrc) {
                        targetId = accounts.firstOrNull { it.id != newSrc && !it.isLiability }?.id ?: 0L
                    }
                },
                onSelectTarget = { targetId = it },
                onCreateDedicatedAccount = onCreateDedicatedAccount
            )
        }
    }
}

/**
 * Global Default Savings Funding Rule Configurator:
 * Lets user set default Source Account, Target Savings Account, Mode, and Challenge Auto-Book behavior.
 */
@Composable
fun SavingsFundingRuleDialog(
    accounts: List<AccountEntity>,
    fundingConfig: SavingsFundingConfig,
    lastUsedAccountId: Long,
    onCreateDedicatedAccount: () -> Unit,
    onSave: (SavingsFundingConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val resolved = remember(fundingConfig, accounts, lastUsedAccountId) {
        SavingsFundingResolver.resolve(fundingConfig, accounts, lastUsedAccountId)
    }
    var mode by remember { mutableStateOf(fundingConfig.mode) }
    var sourceId by remember(accounts) { mutableLongStateOf(resolved.sourceAccount?.id ?: 0L) }
    var targetId by remember(accounts) { mutableLongStateOf(resolved.targetAccount?.id ?: 0L) }
    var challengeAutoBook by remember { mutableStateOf(fundingConfig.challengeAutoBook) }

    LumaGlassDialog(
        title = "默认存钱账户与资金联动",
        eyebrow = "SAVINGS FUNDING RULE",
        subtitle = "统一管理心愿储蓄罐与存钱挑战的扣款与存入去向",
        icon = LumaIcons.SwapHoriz,
        iconTint = luma.champagne,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = "保存规则",
                onClick = {
                    onSave(
                        fundingConfig.copy(
                            mode = mode,
                            defaultSourceAccountId = sourceId,
                            defaultTargetAccountId = targetId,
                            challengeAutoBook = challengeAutoBook
                        )
                    )
                    onDismiss()
                },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SavingsFundingMode.entries.forEach { option ->
                val selected = mode == option
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) luma.champagne.copy(alpha = if (luma.isDark) 0.18f else 0.12f)
                            else luma.subtleFill
                        )
                        .border(
                            width = if (selected) 1.dp else 0.7.dp,
                            color = if (selected) luma.champagne.copy(alpha = 0.6f) else luma.glassBorderSubtle,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { mode = option }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) luma.champagne else luma.textPrimary
                    )
                    Text(
                        text = option.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }
        }

        if (mode != SavingsFundingMode.BOOKKEEPING_ONLY && accounts.isNotEmpty()) {
            AccountFlowPickerBlock(
                accounts = accounts,
                mode = mode,
                isWithdraw = false,
                sourceId = sourceId,
                targetId = targetId,
                onSelectSource = { newSrc ->
                    sourceId = newSrc
                    if (targetId == newSrc) {
                        targetId = accounts.firstOrNull { it.id != newSrc && !it.isLiability }?.id ?: 0L
                    }
                },
                onSelectTarget = { targetId = it },
                onCreateDedicatedAccount = onCreateDedicatedAccount
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(luma.subtleFill)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("挑战点格子一键直接划转", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                Text(
                    text = if (challengeAutoBook) "点击挑战格直接按上述流向入账，丝滑零打断" else "每次点击挑战格先弹出确认卡，可临时切换账户",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Switch(checked = challengeAutoBook, onCheckedChange = { challengeAutoBook = it })
        }
    }
}

/**
 * Confirmation sheet for checking/unchecking a challenge tile when user prefers per-tap confirmation
 * or when revoking a completed step (to confirm refunding account balance).
 */
@Composable
fun ChallengeStepConfirmDialog(
    challenge: SavingsChallengeEntity,
    stepIndex: Int,
    stepAmount: Double,
    isCurrentlyCompleted: Boolean,
    accounts: List<AccountEntity>,
    fundingConfig: SavingsFundingConfig,
    lastUsedAccountId: Long,
    privacyMask: Boolean,
    onCreateDedicatedAccount: () -> Unit,
    onConfirm: (SavingsFundingMode, Long?, Long?) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val resolved = remember(fundingConfig, accounts, lastUsedAccountId) {
        SavingsFundingResolver.resolve(fundingConfig, accounts, lastUsedAccountId)
    }
    var mode by remember { mutableStateOf(resolved.effectiveMode) }
    var sourceId by remember(accounts) { mutableLongStateOf(resolved.sourceAccount?.id ?: 0L) }
    var targetId by remember(accounts) { mutableLongStateOf(resolved.targetAccount?.id ?: 0L) }
    val srcAcc = accounts.firstOrNull { it.id == sourceId }
    val dstAcc = accounts.firstOrNull { it.id == targetId && it.id != sourceId }

    LumaGlassDialog(
        title = if (isCurrentlyCompleted) "撤销第 ${stepIndex + 1} 格打卡？" else "确认打卡第 ${stepIndex + 1} 格",
        eyebrow = challenge.title,
        subtitle = if (isCurrentlyCompleted) "撤销将直接抵消原打卡流水 ¥${stepAmount.toInt()} 并回滚余额，不留杂乱反向账单" else "本次存钱金额 ¥${stepAmount.toInt()}",
        icon = LumaIcons.LocalFireDepartment,
        iconTint = if (isCurrentlyCompleted) luma.expenseCoral else luma.incomeGreen,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
            LumaPrimaryButton(
                text = if (isCurrentlyCompleted) "撤销并抵消" else "确认打卡存钱",
                onClick = { onConfirm(mode, srcAcc?.id, dstAcc?.id) },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        if (isCurrentlyCompleted) {
            Text(
                text = "系统将自动找到并移除本次打卡对应的记账流水，同时恢复账户余额。",
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SavingsFundingMode.entries.forEach { m ->
                    LumaGlassChip(
                        text = m.shortLabel,
                        selected = mode == m,
                        accentColor = luma.champagne,
                        onClick = { mode = m }
                    )
                }
            }
            if (mode != SavingsFundingMode.BOOKKEEPING_ONLY && accounts.isNotEmpty()) {
                AccountFlowPickerBlock(
                    accounts = accounts,
                    mode = mode,
                    isWithdraw = false,
                    sourceId = sourceId,
                    targetId = targetId,
                    onSelectSource = { newSrc ->
                        sourceId = newSrc
                        if (targetId == newSrc) {
                            targetId = accounts.firstOrNull { it.id != newSrc && !it.isLiability }?.id ?: 0L
                        }
                    },
                    onSelectTarget = { targetId = it },
                    onCreateDedicatedAccount = onCreateDedicatedAccount
                )
                val preview = SavingsFundingResolver.previewBalances(srcAcc, dstAcc, stepAmount, mode, false)
                srcAcc?.let { s ->
                    Text(
                        text = "${s.name}：${formatMoney(s.balance, privacyMask)} → ${formatMoney(preview.sourceAfter ?: s.balance, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
                if (mode == SavingsFundingMode.TRANSFER && dstAcc != null) {
                    Text(
                        text = "${dstAcc.name}：${formatMoney(dstAcc.balance, privacyMask)} → ${formatMoney(preview.targetAfter ?: dstAcc.balance, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.incomeGreen
                    )
                }
            }
        }
    }
}

/**
 * Custom Savings Challenge Creator dialog supporting Fixed, Ladder, and Blind-Box templates.
 */
@Composable
fun CreateChallengeDialog(
    onCreate: (title: String, kind: ChallengePresetKind, steps: Int, unitAmount: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var kind by remember { mutableStateOf(ChallengePresetKind.BLIND_BOX) }
    var title by remember { mutableStateOf(kind.defaultTitle) }
    var stepsStr by remember { mutableStateOf(kind.defaultSteps.toString()) }
    var unitStr by remember { mutableStateOf(kind.defaultUnitAmount.toString()) }

    val steps = (stepsStr.toIntOrNull() ?: 0).coerceIn(0, 100)
    val unit = (unitStr.toIntOrNull() ?: 0).coerceIn(0, 5000)
    val estimatedTotal = remember(kind, steps, unit) {
        if (steps <= 0 || unit <= 0) 0
        else when (kind) {
            ChallengePresetKind.FIXED_DAILY -> steps * unit
            ChallengePresetKind.LADDER -> steps * (steps + 1) / 2 * unit
            ChallengePresetKind.BLIND_BOX -> (steps * unit * 1.1).toInt()
        }
    }
    val canCreate = title.isNotBlank() && steps in 7..100 && unit in 1..5000

    LumaGlassDialog(
        title = "新建趣味存钱挑战",
        eyebrow = "CUSTOM CHALLENGE",
        subtitle = "支持定额、阶梯递增与幸运盲盒模式",
        icon = LumaIcons.LocalFireDepartment,
        iconTint = luma.champagne,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
            LumaPrimaryButton(
                text = "创建挑战",
                enabled = canCreate,
                onClick = {
                    if (canCreate) {
                        onCreate(title, kind, steps, unit)
                        onDismiss()
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChallengePresetKind.entries.forEach { preset ->
                LumaGlassChip(
                    text = preset.label,
                    selected = kind == preset,
                    accentColor = luma.champagne,
                    onClick = {
                        kind = preset
                        title = preset.defaultTitle
                        stepsStr = preset.defaultSteps.toString()
                        unitStr = preset.defaultUnitAmount.toString()
                    }
                )
            }
        }
        Text(kind.hint, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
        LumaTextField(
            value = title,
            onValueChange = { title = it },
            label = "挑战名称",
            placeholder = "例如：暑假旅行 30 天盲盒"
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LumaTextField(
                value = stepsStr,
                onValueChange = { stepsStr = it.filter(Char::isDigit).take(3) },
                label = "总格数 (7–100)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            LumaTextField(
                value = unitStr,
                onValueChange = { unitStr = it.filter(Char::isDigit).take(4) },
                label = if (kind == ChallengePresetKind.LADDER) "递增基数 (¥)" else "单格金额 (¥)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
        }
        if (estimatedTotal > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(luma.incomeGreen.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("满格预计攒下", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                Text(
                    text = if (kind == ChallengePresetKind.BLIND_BOX) "约 ¥$estimatedTotal" else "¥$estimatedTotal",
                    style = LumaMoneySmallStyle,
                    color = luma.incomeGreen,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
