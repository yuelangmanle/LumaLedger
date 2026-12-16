package com.example.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.MoneyMath
import com.example.data.SavingsChallengeEntity
import com.example.data.SavingsGoalEntity
import com.example.domain.ResolvedSavingsRoute
import com.example.domain.SavingsChallengeFactory
import com.example.ui.components.AnimatedChallengeTile
import com.example.ui.components.LumaAnimatedProgressBar
import com.example.ui.components.LumaCompactGlassActionPill
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPremiumLiquidJar
import com.example.ui.components.RollingMoneyText
import com.example.ui.components.formatMoney
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneySmallStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Interactive Liquid Crystal Wish Jar card with:
 * - 3-wave splash-reactive jar (tap jar to deposit)
 * - Transparent per-jar funding flow badge (Source -> Target account)
 * - Deposit + Withdraw + Edit + Delete actions (all 48dp accessible touch targets)
 */
@Composable
fun WishJarCard(
    goal: SavingsGoalEntity,
    resolvedRoute: ResolvedSavingsRoute,
    splashNonce: Int,
    privacyMask: Boolean,
    onDepositClick: () -> Unit,
    onWithdrawClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val jarColor = Color(goal.accentHex)
    val ratio = if (goal.targetAmount > 0.0) (goal.currentAmount / goal.targetAmount).toFloat().coerceIn(0f, 1f) else 0f
    val remaining = MoneyMath.roundCents((goal.targetAmount - goal.currentAmount).coerceAtLeast(0.0))

    LumaGlassCard(modifier = modifier, contentPadding = 16.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onDepositClick)
            ) {
                LumaPremiumLiquidJar(
                    progress = ratio,
                    liquidColor = jarColor,
                    achieved = goal.achieved,
                    splashNonce = splashNonce,
                    modifier = Modifier.size(width = 82.dp, height = 112.dp)
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = goal.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = luma.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (goal.achieved) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(luma.incomeGreen.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "已达成",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.incomeGreen,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onEditClick) {
                            Icon(
                                imageVector = LumaIcons.Edit,
                                contentDescription = "编辑心愿",
                                tint = luma.textSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(onClick = onDeleteClick) {
                            Icon(
                                imageVector = LumaIcons.DeleteOutline,
                                contentDescription = "删除心愿",
                                tint = luma.textTertiary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                if (goal.note.isNotBlank()) {
                    Text(
                        text = goal.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RollingMoneyText(
                        amount = goal.currentAmount,
                        privacyMask = privacyMask,
                        style = LumaMoneySmallStyle,
                        color = jarColor
                    )
                    Text(
                        text = "/ ${formatMoney(goal.targetAmount, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary,
                        maxLines = 1
                    )
                }

                Text(
                    text = if (goal.achieved) "目标已圆满达成 · 可随时取出使用" else "距目标还差 ${formatMoney(remaining, privacyMask)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (goal.achieved) luma.incomeGreen else luma.textSecondary
                )

                // Per-jar transparent funding route pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(jarColor.copy(alpha = if (luma.isDark) 0.16f else 0.09f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = LumaIcons.SwapHoriz,
                        contentDescription = null,
                        tint = jarColor,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = resolvedRoute.flowBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = jarColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LumaCompactGlassActionPill(
                        text = "存入一笔",
                        icon = Icons.Rounded.Add,
                        filled = true,
                        onClick = onDepositClick
                    )
                    if (goal.currentAmount > 0.0) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(luma.subtleFill)
                                .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                                .clickable(onClick = onWithdrawClick)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "取出",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Next-gen interactive Savings Challenge card featuring:
 * - Full expandable grid (fixes old 24-cell truncation on 52-week challenges!)
 * - Animated "盲盒抽一格" slot-machine lottery highlight sweep with haptic ticks
 * - Clear default funding flow hint + Reset / Delete management
 */
@Composable
fun SavingsChallengeCard(
    challenge: SavingsChallengeEntity,
    resolvedRoute: ResolvedSavingsRoute,
    privacyMask: Boolean,
    onStepTap: (stepIndex: Int, amount: Double, isCurrentlyCompleted: Boolean) -> Unit,
    onResetClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val amounts = remember(challenge.stepAmountsCsv) {
        challenge.stepAmountsCsv.split(",").mapNotNull { it.toDoubleOrNull() }
    }
    val completed = remember(challenge.completedStepsCsv) {
        challenge.completedStepsCsv.split(",").mapNotNull { it.toIntOrNull() }.toSet()
    }
    val totalPlanned = remember(amounts) { amounts.sum() }
    val progress = if (challenge.totalSteps > 0) (completed.size.toFloat() / challenge.totalSteps.toFloat()).coerceIn(0f, 1f) else 0f
    val allDone = completed.size >= amounts.size && amounts.isNotEmpty()

    var expanded by remember(challenge.id) { mutableStateOf(amounts.size <= 24) }
    var lotteryHighlightIdx by remember(challenge.id) { mutableIntStateOf(-1) }
    var isDrawing by remember(challenge.id) { mutableStateOf(false) }

    val accentColor = when {
        challenge.templateType.contains("WEEK52") -> luma.champagne
        challenge.templateType.contains("MILK_TEA") -> luma.cyan
        else -> luma.incomeGreen
    }
    val previewLimit = 15
    val visibleCount = if (expanded || amounts.size <= previewLimit) amounts.size else previewLimit

    LumaGlassCard(
        modifier = modifier.animateContentSize(
            animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
        ),
        contentPadding = 16.dp
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = challenge.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = luma.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = challenge.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                RollingMoneyText(
                    amount = challenge.totalSaved,
                    privacyMask = privacyMask,
                    style = LumaMoneySmallStyle,
                    color = accentColor
                )
                Text(
                    text = "${completed.size}/${amounts.size} 格 · ${(progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textTertiary
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        LumaAnimatedProgressBar(
            progress = progress,
            color = accentColor,
            trackColor = luma.hairline,
            height = 7.dp
        )

        Spacer(Modifier.height(10.dp))

        // Action Bar: Lucky Blind-Box Draw + Expand/Collapse + Reset + Delete
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .testTag("challenge_lucky_draw_${challenge.id}")
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (allDone) Brush.horizontalGradient(
                                listOf(
                                    luma.incomeGreen.copy(alpha = 0.18f),
                                    luma.incomeGreen.copy(alpha = 0.14f)
                                )
                            ) else Brush.horizontalGradient(
                                listOf(
                                    accentColor,
                                    accentColor.copy(alpha = 0.80f)
                                )
                            )
                        )
                        .clickable(enabled = !allDone && !isDrawing) {
                            val remainingIndices = amounts.indices.filter { it !in completed }
                            if (remainingIndices.isEmpty()) return@clickable
                            isDrawing = true
                            val picked = SavingsChallengeFactory.pickLuckyRemainingStep(amounts.size, completed)
                                ?: remainingIndices.first()
                            if (picked >= previewLimit && !expanded) {
                                expanded = true
                            }
                            scope.launch {
                                // Smooth decelerating slot-machine lottery sweep across uncompleted tiles
                                val pool = if (expanded || amounts.size <= previewLimit) remainingIndices
                                else remainingIndices.filter { it < previewLimit }.ifEmpty { remainingIndices }
                                val hops = 9
                                for (step in 0 until hops) {
                                    lotteryHighlightIdx = pool[(step * 3 + picked) % pool.size]
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    delay(50L + step * 18L)
                                }
                                lotteryHighlightIdx = picked
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                delay(260L)
                                lotteryHighlightIdx = -1
                                isDrawing = false
                                onStepTap(picked, amounts[picked], false)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = LumaIcons.AutoAwesome,
                            contentDescription = null,
                            tint = if (allDone) luma.incomeGreen else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = when {
                                allDone -> "挑战已通关"
                                isDrawing -> "抽取中…"
                                else -> "盲盒抽一格"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (allDone) luma.incomeGreen else Color.White
                        )
                    }
                }

                if (amounts.size > previewLimit) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.subtleFill)
                            .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                            .clickable { expanded = !expanded }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (expanded) "收起格子" else "展开全部 ${amounts.size} 格",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (completed.isNotEmpty()) {
                    IconButton(onClick = onResetClick) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "重置挑战进度",
                            tint = luma.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = LumaIcons.DeleteOutline,
                        contentDescription = "删除挑战",
                        tint = luma.textTertiary,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Responsive 5-column tile grid (clean alignment, zero jagged FlowRow trailing gaps)
        val columns = 5
        val rows = (visibleCount + columns - 1) / columns
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            for (r in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    for (c in 0 until columns) {
                        val idx = r * columns + c
                        if (idx < visibleCount) {
                            val amt = amounts[idx]
                            val done = idx in completed
                            AnimatedChallengeTile(
                                stepNumber = idx + 1,
                                amount = amt,
                                completed = done,
                                isLotteryHighlighted = idx == lotteryHighlightIdx,
                                accentColor = accentColor,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onStepTap(idx, amt, done)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Subtle transparent footer explaining exact deduction/target rule for this challenge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "打卡流向：${resolvedRoute.flowBadgeText}",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "满格 ${formatMoney(totalPlanned, privacyMask)}",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary
            )
        }
    }
}
