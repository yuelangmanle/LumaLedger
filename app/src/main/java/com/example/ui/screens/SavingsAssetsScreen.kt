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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AccountEntity
import com.example.data.BudgetEntity
import com.example.data.FinanceCatalog
import com.example.data.RecurringRuleEntity
import com.example.data.SavingsChallengeEntity
import com.example.data.SavingsGoalEntity
import com.example.domain.ChallengePresetKind
import com.example.domain.SavingsFundingConfig
import com.example.domain.SavingsFundingMode
import com.example.domain.SavingsFundingResolver
import com.example.ui.components.LumaAnimatedProgressBar
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaCompactGlassActionPill
import com.example.ui.components.LumaConfirmDialog
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.components.RollingMoneyText
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.ui.components.SavingsCelebrationEvent
import com.example.ui.components.SavingsCelebrationOverlay
import com.example.ui.components.SavingsVaultHeroCard
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaElasticEntrance
import com.example.ui.components.lumaTactilePress
import com.example.ui.sheets.ChallengeStepConfirmDialog
import com.example.ui.sheets.CreateChallengeDialog
import com.example.ui.sheets.GoalEditorDialog
import com.example.ui.sheets.GoalTransferDialog
import com.example.ui.sheets.SavingsFundingRuleDialog
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneyLargeStyle
import com.example.ui.theme.LumaMoneySmallStyle
import com.example.viewmodel.FinanceDashboardState
import java.util.Locale

private data class PendingChallengeStepAction(
    val challenge: SavingsChallengeEntity,
    val stepIndex: Int,
    val amount: Double,
    val isCurrentlyCompleted: Boolean
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavingsAssetsScreen(
    state: FinanceDashboardState,
    onAddGoal: (String, Double, Long, String, Long, Long) -> Unit,
    onUpdateGoal: (SavingsGoalEntity, Long, Long) -> Unit,
    onTransferGoal: (SavingsGoalEntity, Double, Boolean, SavingsFundingMode, Long?, Long?, Boolean) -> Unit,
    onDeleteGoal: (SavingsGoalEntity) -> Unit,
    onUpdateFundingConfig: (SavingsFundingConfig) -> Unit,
    onCreateDedicatedSavingsAccount: () -> Unit,
    onToggleChallengeStep: (SavingsChallengeEntity, Int, SavingsFundingMode?, Long?, Long?) -> Unit,
    onAddCustomChallenge: (String, ChallengePresetKind, Int, Int) -> Unit,
    onResetChallenge: (SavingsChallengeEntity) -> Unit,
    onDeleteChallenge: (SavingsChallengeEntity) -> Unit,
    onSaveBudget: (String, Double, Boolean) -> Unit,
    onDeleteBudget: (BudgetEntity) -> Unit,
    onAddRecurring: (String, String, Double, String, Long, Int, Boolean) -> Unit,
    onTriggerRecurringNow: (RecurringRuleEntity) -> Unit,
    onDeleteRecurring: (RecurringRuleEntity) -> Unit,
    onCreateAccount: (String, String, Double, Long, String, Boolean, List<String>) -> Unit,
    onUpdateAccount: (AccountEntity, List<String>) -> Unit,
    onDeleteAccount: (AccountEntity) -> Unit,
    onOpenTransferEntry: () -> Unit,
    onSaveCreditCardCycle: (com.example.domain.CreditCardCycleConfig) -> Unit = {},
    onRemoveCreditCardCycle: (Long) -> Unit = {}
) {
    val luma = LocalLumaColors.current
    var sectionIdx by remember { mutableIntStateOf(0) } // 0: 资产账户, 1: 预算与周期, 2: 心愿与挑战

    // Dialog & animation states
    var showAddGoalDialog by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<SavingsGoalEntity?>(null) }
    var transferringGoal by remember { mutableStateOf<Pair<SavingsGoalEntity, Boolean>?>(null) } // goal to initialWithdraw
    var pendingDeleteGoal by remember { mutableStateOf<SavingsGoalEntity?>(null) }
    var showFundingRuleDialog by remember { mutableStateOf(false) }
    var showCreateChallengeDialog by remember { mutableStateOf(false) }
    var pendingChallengeStep by remember { mutableStateOf<PendingChallengeStepAction?>(null) }
    var pendingResetChallenge by remember { mutableStateOf<SavingsChallengeEntity?>(null) }
    var pendingDeleteChallenge by remember { mutableStateOf<SavingsChallengeEntity?>(null) }
    var celebrationEvent by remember { mutableStateOf<SavingsCelebrationEvent?>(null) }
    var jarSplashMap by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }

    var showBudgetDialog by remember { mutableStateOf(false) }
    var showRecurringDialog by remember { mutableStateOf(false) }
    var showAddAccountDialog by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var pendingDeleteAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var editingCreditCard by remember { mutableStateOf<AccountEntity?>(null) }

    val fundingConfig = state.prefs.savingsFundingConfig
    val defaultSavingsRoute = remember(fundingConfig, state.accounts, state.prefs.lastUsedAccountId) {
        SavingsFundingResolver.resolve(
            config = fundingConfig,
            accounts = state.accounts,
            lastUsedAccountId = state.prefs.lastUsedAccountId
        )
    }

    val currentBudgets = remember(state.budgets, state.selectedLedgerId, state.monthKey) {
        val lId = state.selectedLedger?.id ?: 1L
        state.budgets.filter { it.ledgerId == lId && it.monthKey == state.monthKey }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = navBottomPadding + 132.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LumaScreenHeader(
                    eyebrow = "WEALTH & GOALS",
                    title = "存钱与资产"
                )
                LumaSegmentedControl(
                    items = listOf("资产账户", "预算与周期", "心愿与挑战"),
                    selectedIndex = sectionIdx,
                    onSelect = { sectionIdx = it }
                )
            }
        }

        when (sectionIdx) {
            // ============ 2. 心愿储蓄罐 + 趣味存钱挑战 ============
            2 -> {
                item(key = "vault_hero") {
                    val totalGoalSaved = state.savingsGoals.sumOf { it.currentAmount }
                    val totalGoalTarget = state.savingsGoals.sumOf { it.targetAmount }
                    val totalChallengeSaved = state.savingsChallenges.sumOf { it.totalSaved }
                    val achievedCount = state.savingsGoals.count { it.achieved }
                    SavingsVaultHeroCard(
                        totalGoalSaved = totalGoalSaved,
                        totalGoalTarget = totalGoalTarget,
                        totalChallengeSaved = totalChallengeSaved,
                        achievedGoalsCount = achievedCount,
                        totalGoalsCount = state.savingsGoals.size,
                        resolvedRoute = defaultSavingsRoute,
                        challengeAutoBook = fundingConfig.challengeAutoBook,
                        privacyMask = state.prefs.privacyMask,
                        onEditFundingRule = { showFundingRuleDialog = true }
                    )
                }

                item(key = "goals_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "可视化心愿储蓄罐",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        LumaCompactGlassActionPill(
                            text = "新建心愿",
                            icon = Icons.Rounded.Add,
                            filled = true,
                            onClick = { showAddGoalDialog = true }
                        )
                    }
                }

                if (state.savingsGoals.isEmpty()) {
                    item(key = "goals_empty") {
                        LumaGlassCard {
                            Text("还没有心愿储蓄罐", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "为旅行、数码装备或应急备用金创建一个琉璃储蓄罐，存入时自动从指定账户划转并联动余额。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = luma.textSecondary
                            )
                        }
                    }
                } else {
                    items(state.savingsGoals, key = { "goal_${it.id}" }) { goal ->
                        val goalRoute = remember(fundingConfig, state.accounts, state.prefs.lastUsedAccountId, goal.id) {
                            SavingsFundingResolver.resolve(
                                config = fundingConfig,
                                accounts = state.accounts,
                                lastUsedAccountId = state.prefs.lastUsedAccountId,
                                goalId = goal.id
                            )
                        }
                        WishJarCard(
                            goal = goal,
                            resolvedRoute = goalRoute,
                            splashNonce = jarSplashMap[goal.id] ?: 0,
                            privacyMask = state.prefs.privacyMask,
                            onDepositClick = { transferringGoal = goal to false },
                            onWithdrawClick = { transferringGoal = goal to true },
                            onEditClick = { editingGoal = goal },
                            onDeleteClick = { pendingDeleteGoal = goal }
                        )
                    }
                }

                item(key = "challenges_header") {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "趣味存钱挑战",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        LumaCompactGlassActionPill(
                            text = "新建挑战",
                            icon = Icons.Rounded.Add,
                            onClick = { showCreateChallengeDialog = true }
                        )
                    }
                }

                items(state.savingsChallenges, key = { "chal_${it.id}" }) { challenge ->
                    SavingsChallengeCard(
                        challenge = challenge,
                        resolvedRoute = defaultSavingsRoute,
                        privacyMask = state.prefs.privacyMask,
                        onStepTap = { idx, amt, isCurrentlyCompleted ->
                            if (!isCurrentlyCompleted && fundingConfig.challengeAutoBook) {
                                onToggleChallengeStep(
                                    challenge,
                                    idx,
                                    defaultSavingsRoute.effectiveMode,
                                    defaultSavingsRoute.sourceAccount?.id,
                                    defaultSavingsRoute.targetAccount?.id
                                )
                                celebrationEvent = SavingsCelebrationEvent(
                                    nonce = System.currentTimeMillis(),
                                    amount = amt,
                                    label = "${challenge.title} · 第${idx + 1}格 (${defaultSavingsRoute.flowBadgeText})",
                                    isMilestone = false,
                                    accentHex = 0xFF287050L
                                )
                            } else {
                                pendingChallengeStep = PendingChallengeStepAction(
                                    challenge = challenge,
                                    stepIndex = idx,
                                    amount = amt,
                                    isCurrentlyCompleted = isCurrentlyCompleted
                                )
                            }
                        },
                        onResetClick = { pendingResetChallenge = challenge },
                        onDeleteClick = { pendingDeleteChallenge = challenge }
                    )
                }
            }

            // ============ 1. 分类月度预算红绿灯 + 周期固定账单 ============
            1 -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${state.activeCycle.displayTitle} 预算红绿灯",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        LumaCompactGlassActionPill(
                            text = "设置预算",
                            icon = Icons.Rounded.Add,
                            filled = true,
                            onClick = { showBudgetDialog = true }
                        )
                    }
                }

                if (currentBudgets.isEmpty()) {
                    item {
                        LumaGlassCard {
                            Text("尚未设置本月预算", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text("为「总预算」或「餐饮、购物、饮品」设置限额，系统将实时以绿/黄/红三色预警守护现金流。", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                        }
                    }
                } else {
                    items(currentBudgets, key = { "bud_${it.id}" }) { budget ->
                        val isAll = budget.categoryId == "ALL"
                        val spent = if (isAll) state.monthlyExpense else state.spentForCategoryInMonth(budget.categoryId)
                        val effectiveLimit = if (isAll) (state.dailyAllowance?.effectiveBudget ?: budget.limitAmount) else budget.limitAmount
                        val ratio = if (effectiveLimit > 0) (spent / effectiveLimit).toFloat() else 0f
                        val lightColor = when {
                            ratio >= 0.95f -> luma.expenseCoral
                            ratio >= 0.75f -> luma.warningAmber
                            else -> luma.incomeGreen
                        }
                        val statusTag = when {
                            ratio >= 0.95f -> "红灯超支"
                            ratio >= 0.75f -> "黄灯预警"
                            else -> "绿灯健康"
                        }
                        val title = if (isAll) "账本周期总预算" else FinanceCatalog.findCategory(budget.categoryId).name
                        LumaGlassCard(modifier = Modifier.animateItem().lumaElasticEntrance(index = 0)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(lightColor))
                                    Text(title, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(lightColor.copy(alpha = 0.14f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(statusTag, style = MaterialTheme.typography.labelSmall, color = lightColor, fontWeight = FontWeight.Bold)
                                    }
                                    IconButton(onClick = { onDeleteBudget(budget) }) {
                                        Icon(LumaIcons.DeleteOutline, contentDescription = "删除预算", tint = luma.textTertiary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "已用 ${formatMoney(spent, state.prefs.privacyMask)} / 限额 ${formatMoney(effectiveLimit, state.prefs.privacyMask)} (${(ratio * 100).toInt()}%)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = luma.textSecondary
                            )
                            if (isAll && (budget.rolloverEnabled || state.prefs.budgetRolloverEnabled)) {
                                val carry = state.dailyAllowance?.carryInRollover ?: 0.0
                                Text(
                                    text = if (carry != 0.0) "跨周期结转已启用 · 上期结转 ${if (carry > 0) "+" else ""}${formatMoney(carry, state.prefs.privacyMask)}" else "跨周期结转已启用（基础预算 ${formatMoney(budget.limitAmount, state.prefs.privacyMask)}）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.champagne
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            LumaAnimatedProgressBar(
                                progress = ratio.coerceIn(0f, 1f),
                                color = lightColor,
                                trackColor = luma.hairline,
                                height = 7.dp
                            )
                        }
                    }
                }

                // Recurring Bills & Subscriptions
                item {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "周期固定账单与订阅",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        LumaCompactGlassActionPill(
                            text = "添加周期",
                            icon = LumaIcons.Repeat,
                            onClick = { showRecurringDialog = true }
                        )
                    }
                }

                item(key = "bill_radar_card_item") {
                    val creditAccounts = remember(state.accounts) {
                        state.accounts.filter { it.isLiability || it.type.equals("CREDIT", ignoreCase = true) }
                    }
                    val billRadar = remember(state.accounts, state.prefs.creditCardCycles, state.recurringRules) {
                        com.example.domain.BillRadarEngine.computeRadar(
                            accounts = state.accounts,
                            creditCycles = state.prefs.creditCardCycles,
                            recurringRules = state.recurringRules
                        )
                    }
                    com.example.ui.components.LumaBillRadarCard(
                        radar = billRadar,
                        creditAccounts = creditAccounts,
                        creditCycles = state.prefs.creditCardCycles,
                        privacyMask = state.prefs.privacyMask,
                        onConfigureCreditCard = { editingCreditCard = it },
                        onTriggerRecurringNow = onTriggerRecurringNow
                    )
                }

                if (state.recurringRules.isEmpty()) {
                    item {
                        LumaGlassCard {
                            Text("房租、发薪日、会员订阅自动入账", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text("设置每月扣款日后，到点打开应用自动幂等补录，彻底告别忘记房租与连续包月会员。", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                        }
                    }
                } else {
                    items(state.recurringRules, key = { "rec_${it.id}" }) { rule ->
                        val cat = FinanceCatalog.findCategory(rule.categoryId)
                        LumaGlassCard(
                            contentPadding = 14.dp,
                            modifier = Modifier.animateItem().lumaElasticEntrance(index = 1)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rule.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = luma.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "每月 ${rule.dayOfMonth} 日 · ${cat.name} · ${if (rule.autoLog) "自动入账" else "手动触发"}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = luma.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${if (rule.type == "INCOME") "+" else "-"}${formatMoney(rule.amount, state.prefs.privacyMask)}",
                                    style = LumaMoneySmallStyle,
                                    color = if (rule.type == "INCOME") luma.incomeGreen else luma.textPrimary,
                                    maxLines = 1
                                )
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(luma.sapphire.copy(alpha = 0.13f))
                                        .lumaTactilePress { onTriggerRecurringNow(rule) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "立即入账", tint = luma.sapphire, modifier = Modifier.size(18.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(luma.subtleFill)
                                        .lumaTactilePress { onDeleteRecurring(rule) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(LumaIcons.DeleteOutline, contentDescription = "删除", tint = luma.textTertiary, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }
            }

            // ============ 0. 资金账户余额联动与净资产总览 ============
            0 -> {
                item {
                    LumaAuroraHeroCard(
                        accentPrimary = luma.champagne,
                        accentSecondary = luma.indigo,
                        accentTertiary = luma.cyan
                    ) {
                        Text("账户净资产总览", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
                        Spacer(Modifier.height(6.dp))
                        RollingMoneyText(
                            amount = state.netWorth,
                            privacyMask = state.prefs.privacyMask,
                            style = LumaMoneyLargeStyle,
                            color = Color.White
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text("总资产", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                                Spacer(Modifier.height(2.dp))
                                RollingMoneyText(
                                    amount = state.totalAssets,
                                    privacyMask = state.prefs.privacyMask,
                                    style = LumaMoneySmallStyle,
                                    color = Color.White
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text("信用负债", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                                Spacer(Modifier.height(2.dp))
                                RollingMoneyText(
                                    amount = state.totalLiabilities,
                                    privacyMask = state.prefs.privacyMask,
                                    style = LumaMoneySmallStyle,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LumaPrimaryButton(
                            text = "新增账户",
                            icon = Icons.Rounded.Add,
                            onClick = { showAddAccountDialog = true },
                            modifier = Modifier.weight(1f)
                        )
                        LumaFrostedButton(
                            text = "账户互转",
                            icon = LumaIcons.SwapHoriz,
                            onClick = onOpenTransferEntry,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                items(state.accounts, key = { "acc_${it.id}" }) { acc ->
                    val accColor = Color(acc.accentHex)
                    val aliases = state.prefs.accountBankAliases[acc.id].orEmpty()
                    LumaGlassCard(
                        onClick = { editingAccount = acc },
                        contentPadding = 16.dp,
                        modifier = Modifier.animateItem().lumaElasticEntrance(index = 0)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    accColor.copy(alpha = 0.22f),
                                                    accColor.copy(alpha = 0.08f)
                                                )
                                            )
                                        )
                                        .border(
                                            width = 0.9.dp,
                                            brush = Brush.verticalGradient(
                                                listOf(
                                                    Color.White.copy(alpha = if (luma.isDark) 0.24f else 0.72f),
                                                    accColor.copy(alpha = 0.18f)
                                                )
                                            ),
                                            shape = RoundedCornerShape(15.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(FinanceCatalog.accountIcon(acc.iconKey), contentDescription = null, tint = accColor)
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(acc.name, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                    Text(
                                        text = if (acc.isLiability) "信用负债 · 点此编辑名称/图标/余额" else "资金账户 · 点此编辑名称/图标/余额",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary
                                    )
                                    if (aliases.isNotEmpty()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            aliases.forEach { alias ->
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(accColor.copy(alpha = 0.12f))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = "卡号/渠道: $alias",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = accColor
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = formatMoney(acc.balance, state.prefs.privacyMask),
                                    style = LumaMoneySmallStyle,
                                    color = if (acc.isLiability && acc.balance > 0) luma.expenseCoral else luma.textPrimary,
                                    maxLines = 1
                                )
                                Icon(
                                    LumaIcons.Edit,
                                    contentDescription = "编辑账户",
                                    tint = luma.textTertiary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    SavingsCelebrationOverlay(event = celebrationEvent)
    }

    // --- Unified Apple Liquid Glass Level-2 Dialogs ---
    if (showAddGoalDialog || editingGoal != null) {
        val currentEdit = editingGoal
        GoalEditorDialog(
            existingGoal = currentEdit,
            accounts = state.accounts,
            fundingConfig = fundingConfig,
            lastUsedAccountId = state.prefs.lastUsedAccountId,
            onCreateDedicatedAccount = onCreateDedicatedSavingsAccount,
            onSave = { title, target, hex, note, srcId, dstId ->
                if (currentEdit == null) {
                    onAddGoal(title, target, hex, note, srcId, dstId)
                } else {
                    onUpdateGoal(
                        currentEdit.copy(
                            title = title,
                            targetAmount = target,
                            accentHex = hex,
                            note = note
                        ),
                        srcId,
                        dstId
                    )
                }
                showAddGoalDialog = false
                editingGoal = null
            },
            onDismiss = {
                showAddGoalDialog = false
                editingGoal = null
            }
        )
    }

    transferringGoal?.let { (goal, initialWithdraw) ->
        GoalTransferDialog(
            goal = goal,
            initialWithdraw = initialWithdraw,
            accounts = state.accounts,
            fundingConfig = fundingConfig,
            lastUsedAccountId = state.prefs.lastUsedAccountId,
            privacyMask = state.prefs.privacyMask,
            onCreateDedicatedAccount = onCreateDedicatedSavingsAccount,
            onConfirm = { amt, isWithdraw, mode, srcId, dstId, rememberDefault ->
                onTransferGoal(goal, amt, isWithdraw, mode, srcId, dstId, rememberDefault)
                if (!isWithdraw) {
                    jarSplashMap = jarSplashMap + (goal.id to ((jarSplashMap[goal.id] ?: 0) + 1))
                    val willAchieve = !goal.achieved && (goal.currentAmount + amt) >= goal.targetAmount && goal.targetAmount > 0.0
                    val srcName = state.accounts.firstOrNull { it.id == srcId }?.name
                    val dstName = state.accounts.firstOrNull { it.id == dstId }?.name
                    val routeLabel = when (mode) {
                        SavingsFundingMode.TRANSFER -> if (srcName != null && dstName != null) "$srcName → $dstName" else goal.title
                        SavingsFundingMode.EXPENSE -> if (srcName != null) "从 $srcName 扣款" else goal.title
                        SavingsFundingMode.BOOKKEEPING_ONLY -> "已注入「${goal.title}」"
                    }
                    celebrationEvent = SavingsCelebrationEvent(
                        nonce = System.currentTimeMillis(),
                        amount = amt,
                        label = routeLabel,
                        isMilestone = willAchieve,
                        accentHex = goal.accentHex
                    )
                }
                transferringGoal = null
            },
            onDismiss = { transferringGoal = null }
        )
    }

    if (showFundingRuleDialog) {
        SavingsFundingRuleDialog(
            accounts = state.accounts,
            fundingConfig = fundingConfig,
            lastUsedAccountId = state.prefs.lastUsedAccountId,
            onCreateDedicatedAccount = onCreateDedicatedSavingsAccount,
            onSave = onUpdateFundingConfig,
            onDismiss = { showFundingRuleDialog = false }
        )
    }

    editingCreditCard?.let { card ->
        com.example.ui.components.CreditCardCycleEditorDialog(
            account = card,
            initialConfig = state.prefs.creditCardCycles[card.id],
            onDismiss = { editingCreditCard = null },
            onSave = { cfg ->
                onSaveCreditCardCycle(cfg)
                editingCreditCard = null
            },
            onRemove = {
                onRemoveCreditCardCycle(card.id)
                editingCreditCard = null
            }
        )
    }

    if (showCreateChallengeDialog) {
        CreateChallengeDialog(
            onCreate = onAddCustomChallenge,
            onDismiss = { showCreateChallengeDialog = false }
        )
    }

    pendingChallengeStep?.let { action ->
        ChallengeStepConfirmDialog(
            challenge = action.challenge,
            stepIndex = action.stepIndex,
            stepAmount = action.amount,
            isCurrentlyCompleted = action.isCurrentlyCompleted,
            accounts = state.accounts,
            fundingConfig = fundingConfig,
            lastUsedAccountId = state.prefs.lastUsedAccountId,
            privacyMask = state.prefs.privacyMask,
            onCreateDedicatedAccount = onCreateDedicatedSavingsAccount,
            onConfirm = { mode, srcId, dstId ->
                onToggleChallengeStep(action.challenge, action.stepIndex, mode, srcId, dstId)
                if (!action.isCurrentlyCompleted) {
                    celebrationEvent = SavingsCelebrationEvent(
                        nonce = System.currentTimeMillis(),
                        amount = action.amount,
                        label = "${action.challenge.title} · 第${action.stepIndex + 1}格",
                        isMilestone = false,
                        accentHex = 0xFF287050L
                    )
                }
                pendingChallengeStep = null
            },
            onDismiss = { pendingChallengeStep = null }
        )
    }

    pendingDeleteGoal?.let { goal ->
        LumaConfirmDialog(
            title = "删除心愿「${goal.title}」？",
            message = "仅删除该心愿储蓄罐卡片，已记入账本的真实账户互转与余额变动不会丢失。",
            confirmText = "确认删除",
            isDestructive = true,
            onConfirm = {
                onDeleteGoal(goal)
                pendingDeleteGoal = null
            },
            onDismiss = { pendingDeleteGoal = null }
        )
    }

    pendingResetChallenge?.let { ch ->
        LumaConfirmDialog(
            title = "重置挑战「${ch.title}」进度？",
            message = "将清空所有已勾选的格子以便开启新一轮挑战（历史已产生的账单记录将保留，不会删除）。",
            confirmText = "确认重置",
            isDestructive = true,
            onConfirm = {
                onResetChallenge(ch)
                pendingResetChallenge = null
            },
            onDismiss = { pendingResetChallenge = null }
        )
    }

    pendingDeleteChallenge?.let { ch ->
        LumaConfirmDialog(
            title = "删除挑战「${ch.title}」？",
            message = "删除后挑战卡片将被移除，历史已记入账户的转账流水不受影响。",
            confirmText = "确认删除",
            isDestructive = true,
            onConfirm = {
                onDeleteChallenge(ch)
                pendingDeleteChallenge = null
            },
            onDismiss = { pendingDeleteChallenge = null }
        )
    }

    if (showBudgetDialog) {
        var selectedCat by remember { mutableStateOf("ALL") }
        var limitStr by remember { mutableStateOf("3000") }
        var rolloverEnabled by remember { mutableStateOf(state.prefs.budgetRolloverEnabled) }
        val options = listOf("ALL" to "账本总预算") + FinanceCatalog.expenseCategories.map { it.id to it.name }
        LumaGlassDialog(
            title = "设定 ${state.activeCycle.displayTitle} 预算",
            eyebrow = "BUDGET LIMIT",
            subtitle = "支持账本总预算与分类预算，实时计算日均可用额度",
            icon = LumaIcons.Tune,
            onDismiss = { showBudgetDialog = false },
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = { showBudgetDialog = false },
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = "保存预算",
                    enabled = (limitStr.toDoubleOrNull() ?: 0.0) > 0,
                    onClick = {
                        val amt = limitStr.toDoubleOrNull() ?: 0.0
                        if (amt > 0) {
                            onSaveBudget(selectedCat, amt, rolloverEnabled)
                            showBudgetDialog = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        ) {
            Text("选择预算范围", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.take(10).forEach { (id, label) ->
                    LumaGlassChip(
                        text = label,
                        selected = selectedCat == id,
                        accentColor = luma.champagne,
                        onClick = { selectedCat = id }
                    )
                }
            }
            LumaTextField(
                value = limitStr,
                onValueChange = { limitStr = it },
                label = "周期限额 (¥)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            if (selectedCat == "ALL") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.subtleFill)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自动结转上周期余缺", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                    Switch(checked = rolloverEnabled, onCheckedChange = { rolloverEnabled = it })
                }
            }
        }
    }

    if (showRecurringDialog) {
        var title by remember { mutableStateOf("") }
        var amountStr by remember { mutableStateOf("") }
        var dayStr by remember { mutableStateOf("1") }
        var isIncome by remember { mutableStateOf(false) }
        var autoLog by remember { mutableStateOf(true) }
        val defaultAccId = state.accounts.firstOrNull()?.id ?: 1L
        LumaGlassDialog(
            title = "新增周期固定账单",
            eyebrow = "RECURRING PLAN",
            subtitle = "房租、订阅会员或每月薪资到期自动记账",
            icon = LumaIcons.Repeat,
            onDismiss = { showRecurringDialog = false },
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = { showRecurringDialog = false },
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = "保存计划",
                    enabled = title.isNotBlank() && (amountStr.toDoubleOrNull() ?: 0.0) > 0,
                    onClick = {
                        val amt = amountStr.toDoubleOrNull() ?: 0.0
                        val day = dayStr.toIntOrNull() ?: 1
                        val type = if (isIncome) "INCOME" else "EXPENSE"
                        if (title.isNotBlank() && amt > 0) {
                            val guessedCat = FinanceCatalog.guessCategory(title, type).id
                            onAddRecurring(title, type, amt, guessedCat, defaultAccId, day, autoLog)
                            showRecurringDialog = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        ) {
            LumaTextField(
                value = title,
                onValueChange = { title = it },
                label = "计划名称",
                placeholder = "例如：月租 / 工资 / 音乐会员"
            )
            LumaTextField(
                value = amountStr,
                onValueChange = { amountStr = it },
                label = "金额 (¥)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            LumaTextField(
                value = dayStr,
                onValueChange = { dayStr = it },
                label = "每月执行日 (1-28)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("属于周期收入（如工资）", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                    Switch(checked = isIncome, onCheckedChange = { isIncome = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("到期自动静默入账", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                    Switch(checked = autoLog, onCheckedChange = { autoLog = it })
                }
            }
        }
    }

    if (showAddAccountDialog) {
        var name by remember { mutableStateOf("") }
        var balStr by remember { mutableStateOf("0") }
        var isCredit by remember { mutableStateOf(false) }
        var selectedIconKey by remember { mutableStateOf("bank") }
        var selectedColorHex by remember { mutableLongStateOf(FinanceCatalog.customColorPalette[4]) }
        var aliasesInput by remember { mutableStateOf("") }

        LumaGlassDialog(
            title = "新增资金账户",
            eyebrow = "ASSET ACCOUNT",
            subtitle = "自定义图标、主题色与扣款银行卡尾号，自动记账精准归户",
            icon = FinanceCatalog.accountIcon(selectedIconKey),
            iconTint = Color(selectedColorHex),
            onDismiss = { showAddAccountDialog = false },
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = { showAddAccountDialog = false },
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = "添加账户",
                    enabled = name.isNotBlank(),
                    onClick = {
                        val bal = balStr.toDoubleOrNull() ?: 0.0
                        val aliases = aliasesInput.split(",", "，", " ").map { it.trim() }.filter { it.isNotBlank() }
                        if (name.isNotBlank()) {
                            onCreateAccount(
                                name,
                                if (isCredit) "CREDIT" else "BANK",
                                bal,
                                selectedColorHex,
                                selectedIconKey,
                                isCredit,
                                aliases
                            )
                            showAddAccountDialog = false
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("create_account_confirm_button")
                )
            }
        ) {
            LumaTextField(
                value = name,
                onValueChange = { name = it },
                label = "账户名称",
                placeholder = "例如：招行储蓄卡 / 花呗 / 交通卡"
            )
            LumaTextField(
                value = balStr,
                onValueChange = { balStr = it },
                label = if (isCredit) "当前待还金额 (¥)" else "当前余额 (¥)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            LumaTextField(
                value = aliasesInput,
                onValueChange = { aliasesInput = it },
                label = "自动记账绑定卡号/渠道关键字（可选，逗号分隔）",
                placeholder = "如：1234, 招行, 招商银行（微信/支付宝扣款自动归入）"
            )
            Text("选择预设图标", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FinanceCatalog.accountIconOptions.forEach { (key, label) ->
                    val active = selectedIconKey == key
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) Color(selectedColorHex).copy(alpha = 0.16f) else luma.subtleFill)
                            .border(
                                width = if (active) 1.dp else 0.5.dp,
                                color = if (active) Color(selectedColorHex) else luma.glassBorderSubtle,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { selectedIconKey = key }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            FinanceCatalog.accountIcon(key),
                            contentDescription = label,
                            tint = if (active) Color(selectedColorHex) else luma.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) Color(selectedColorHex) else luma.textPrimary
                        )
                    }
                }
            }
            Text("账户主题色", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinanceCatalog.customColorPalette.take(8).forEach { hex ->
                    val active = selectedColorHex == hex
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(hex))
                            .border(
                                width = if (active) 2.5.dp else 0.dp,
                                color = if (active) luma.textPrimary else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { selectedColorHex = hex },
                        contentAlignment = Alignment.Center
                    ) {
                        if (active) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("信用负债账户（信用卡 / 白条）", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                Switch(
                    checked = isCredit,
                    onCheckedChange = {
                        isCredit = it
                        if (it && selectedIconKey == "bank") selectedIconKey = "credit"
                    }
                )
            }
        }
    }

    editingAccount?.let { acc ->
        var name by remember(acc.id) { mutableStateOf(acc.name) }
        var balStr by remember(acc.id) { mutableStateOf(String.format(Locale.US, "%.2f", acc.balance)) }
        var isCredit by remember(acc.id) { mutableStateOf(acc.isLiability) }
        var selectedIconKey by remember(acc.id) { mutableStateOf(acc.iconKey) }
        var selectedColorHex by remember(acc.id) { mutableLongStateOf(acc.accentHex) }
        var aliasesInput by remember(acc.id) {
            mutableStateOf(state.prefs.accountBankAliases[acc.id].orEmpty().joinToString(", "))
        }

        LumaGlassDialog(
            title = "编辑账户与余额校准",
            eyebrow = "EDIT ACCOUNT",
            subtitle = "可修改名称、预设图标、扣款卡号关键字及当前余额",
            icon = FinanceCatalog.accountIcon(selectedIconKey),
            iconTint = Color(selectedColorHex),
            onDismiss = { editingAccount = null },
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = { editingAccount = null },
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = "保存修改",
                    enabled = name.isNotBlank() && balStr.toDoubleOrNull() != null,
                    onClick = {
                        val v = balStr.toDoubleOrNull()
                        if (name.isNotBlank() && v != null) {
                            val aliases = aliasesInput.split(",", "，", " ").map { it.trim() }.filter { it.isNotBlank() }
                            onUpdateAccount(
                                acc.copy(
                                    name = name.trim(),
                                    balance = v,
                                    type = if (isCredit) "CREDIT" else if (acc.type == "CREDIT") "BANK" else acc.type,
                                    iconKey = selectedIconKey,
                                    accentHex = selectedColorHex,
                                    isLiability = isCredit
                                ),
                                aliases
                            )
                            editingAccount = null
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_account_edit_button")
                )
            }
        ) {
            LumaTextField(
                value = name,
                onValueChange = { name = it },
                label = "账户名称"
            )
            LumaTextField(
                value = balStr,
                onValueChange = { balStr = it },
                label = if (isCredit) "最新待还欠款 (¥)" else "最新账户余额 (¥)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            LumaTextField(
                value = aliasesInput,
                onValueChange = { aliasesInput = it },
                label = "绑定银行卡尾号 / 扣款渠道（逗号分隔）",
                placeholder = "如：8821, 招行, 招商银行, 花呗"
            )
            Text("预设图标", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FinanceCatalog.accountIconOptions.forEach { (key, label) ->
                    val active = selectedIconKey == key
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) Color(selectedColorHex).copy(alpha = 0.16f) else luma.subtleFill)
                            .border(
                                width = if (active) 1.dp else 0.5.dp,
                                color = if (active) Color(selectedColorHex) else luma.glassBorderSubtle,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { selectedIconKey = key }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            FinanceCatalog.accountIcon(key),
                            contentDescription = label,
                            tint = if (active) Color(selectedColorHex) else luma.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) Color(selectedColorHex) else luma.textPrimary
                        )
                    }
                }
            }
            Text("账户主题色", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinanceCatalog.customColorPalette.take(8).forEach { hex ->
                    val active = selectedColorHex == hex
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(hex))
                            .border(
                                width = if (active) 2.5.dp else 0.dp,
                                color = if (active) luma.textPrimary else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { selectedColorHex = hex },
                        contentAlignment = Alignment.Center
                    ) {
                        if (active) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("信用负债账户（信用卡 / 白条）", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                Switch(checked = isCredit, onCheckedChange = { isCredit = it })
            }
            if (state.accounts.size > 1) {
                TextButton(
                    onClick = {
                        editingAccount = null
                        pendingDeleteAccount = acc
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = luma.expenseCoral),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("delete_account_trigger_button")
                ) {
                    Icon(LumaIcons.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("删除此账户（历史账单将安全迁移至保留账户）", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    pendingDeleteAccount?.let { acc ->
        LumaConfirmDialog(
            title = "删除账户「${acc.name}」？",
            message = "删除后，原属于该账户的历史流水、互转记录及速记模板将自动安全迁移至其他保留账户，不会丢失任何数据。",
            confirmText = "确认删除",
            isDestructive = true,
            onConfirm = {
                onDeleteAccount(acc)
                pendingDeleteAccount = null
            },
            onDismiss = { pendingDeleteAccount = null }
        )
    }
}
