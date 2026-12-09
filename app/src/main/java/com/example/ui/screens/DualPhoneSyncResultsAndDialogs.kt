package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.FinanceCatalog
import com.example.sync.AccountBalanceMergePolicy
import com.example.sync.DiscoveredSyncPeer
import com.example.sync.PendingStrangerApproval
import com.example.sync.SyncCommitSummary
import com.example.sync.SyncDiffReport
import com.example.sync.SyncScopeOptions
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.theme.LocalLumaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun StrangerApprovalGuardCard(
    pending: PendingStrangerApproval,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(
        contentPadding = 18.dp,
        modifier = Modifier.testTag("sync_stranger_approval_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(luma.expenseCoral.copy(alpha = 0.16f))
                        .border(1.dp, luma.expenseCoral.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LumaIcons.WarningAmber,
                        contentDescription = "陌生设备防护",
                        tint = luma.expenseCoral,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (pending.isIncomingHostRequest) "拦截到陌生设备同步请求" else "确认首次连接陌生设备",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${pending.sourceLabel} · 通道：${pending.channel.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.glassSurface.copy(alpha = 0.72f))
                    .border(0.8.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = pending.deviceName,
                    style = MaterialTheme.typography.titleSmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "设备指纹：#${pending.shortFingerprint}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = luma.champagne
                )
                Text(
                    text = "零泄漏保护生效中：当前尚未发送任何账单或账户数据。点击信任后将把该设备加入持久化信任列表，未来切换任意通道都会自动识别为同一设备。",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "拒绝连接",
                    icon = LumaIcons.Close,
                    onClick = onReject,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sync_reject_stranger_btn")
                )
                LumaPrimaryButton(
                    text = "信任并同步",
                    onClick = onApprove,
                    modifier = Modifier
                        .weight(1.3f)
                        .testTag("sync_approve_stranger_btn")
                )
            }
        }
    }
}

@Composable
internal fun SyncScopeSettingsCard(
    scopeOptions: SyncScopeOptions,
    enabled: Boolean,
    onChange: (SyncScopeOptions) -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "同步范围",
                    style = MaterialTheme.typography.titleSmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "账单 · 账户 · 账本（必选）",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne
                )
            }

            HorizontalDivider(color = luma.hairline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("自定义分类与标签", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                    Text("合并两台手机新建的分类与常用标签", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                }
                Switch(
                    checked = scopeOptions.includeCategoriesAndTags,
                    enabled = enabled,
                    onCheckedChange = { onChange(scopeOptions.copy(includeCategoriesAndTags = it)) },
                    modifier = Modifier.testTag("sync_scope_categories_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("本地分类规则与自学习记忆", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                    Text("同步自定义规则和商家习惯，两机自动记账一样聪明", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                }
                Switch(
                    checked = scopeOptions.includeRulesAndMemory,
                    enabled = enabled,
                    onCheckedChange = { onChange(scopeOptions.copy(includeRulesAndMemory = it)) },
                    modifier = Modifier.testTag("sync_scope_rules_switch")
                )
            }
        }
    }
}

@Composable
internal fun SyncDiffPreviewCard(
    diff: SyncDiffReport,
    balancePolicy: AccountBalanceMergePolicy,
    onSelectPolicy: (AccountBalanceMergePolicy) -> Unit,
    onConfirmMerge: () -> Unit,
    onCancel: () -> Unit
) {
    val luma = LocalLumaColors.current
    val dateFmt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

    LumaGlassCard(contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "同步差异与去重预览",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "对端：${diff.peerDeviceName} · ${diff.transportLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "已校验",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.incomeGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncMetricPill(
                    label = "本机新增账单",
                    value = "+${diff.newTransactions.size}",
                    accent = luma.incomeGreen,
                    modifier = Modifier.weight(1f)
                )
                SyncMetricPill(
                    label = "已智能去重",
                    value = "${diff.totalDuplicateTxCount} 笔",
                    accent = luma.champagne,
                    modifier = Modifier.weight(1f)
                )
                SyncMetricPill(
                    label = "新增/合并账户",
                    value = "${diff.newAccountCount}/${diff.mergedExistingAccountCount}",
                    accent = luma.sapphire,
                    modifier = Modifier.weight(1f)
                )
            }

            if (diff.fuzzyDuplicateTxCount > 0 || diff.peerExpectedNewTxCount > 0) {
                Text(
                    text = buildString {
                        if (diff.exactDuplicateTxCount > 0) append("精确指纹去重 ${diff.exactDuplicateTxCount} 笔")
                        if (diff.fuzzyDuplicateTxCount > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("±2分钟同笔支付模糊去重 ${diff.fuzzyDuplicateTxCount} 笔")
                        }
                        if (diff.peerExpectedNewTxCount > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("预计对端新增 ${diff.peerExpectedNewTxCount} 笔")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }

            if (diff.accountDiffs.isNotEmpty()) {
                HorizontalDivider(color = luma.hairline)
                Text(
                    text = "账户与余额合并预览",
                    style = MaterialTheme.typography.labelLarge,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                diff.accountDiffs.take(6).forEach { acc ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = acc.accountName + if (acc.isNewAccount) "（新增）" else "（合并）",
                                style = MaterialTheme.typography.bodySmall,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (acc.isNewAccount) {
                                    "将保留对端余额 ¥${String.format(Locale.US, "%.2f", acc.peerBalance)}"
                                } else {
                                    "本机 ¥${String.format(Locale.US, "%.2f", acc.localBalance ?: 0.0)} · 新增 ${acc.newTxCount} 笔流水"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                        }
                        if (!acc.isNewAccount && abs(acc.incrementalDeltaCny) > 0.005) {
                            val sign = if (acc.incrementalDeltaCny > 0) "+" else "-"
                            Text(
                                text = "${sign}¥${String.format(Locale.US, "%.2f", abs(acc.incrementalDeltaCny))}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (acc.incrementalDeltaCny > 0) luma.incomeGreen else luma.expenseCoral,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (diff.newTransactions.isNotEmpty()) {
                HorizontalDivider(color = luma.hairline)
                Text(
                    text = "待合并新增账单（展示最近 ${minOf(5, diff.newTransactions.size)} 笔）",
                    style = MaterialTheme.typography.labelLarge,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                diff.newTransactions.take(5).forEach { tx ->
                    val catName = FinanceCatalog.findCategory(tx.categoryId).name
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tx.note.ifBlank { catName },
                                style = MaterialTheme.typography.bodySmall,
                                color = luma.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${dateFmt.format(Date(tx.timestamp))} · $catName" +
                                    if (tx.accountName.isNotBlank()) " · ${tx.accountName}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val isExpense = tx.type.equals("EXPENSE", ignoreCase = true)
                        Text(
                            text = (if (isExpense) "-¥" else "+¥") + String.format(Locale.US, "%.2f", tx.amountCny),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isExpense) luma.expenseCoral else luma.incomeGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (diff.totalOptionalExtrasCount > 0 || diff.newLedgers.isNotEmpty()) {
                HorizontalDivider(color = luma.hairline)
                Text(
                    text = buildString {
                        append("附加合并：")
                        val items = mutableListOf<String>()
                        if (diff.newLedgers.isNotEmpty()) items += "账本 +${diff.newLedgers.size}"
                        if (diff.newCustomCategories.isNotEmpty()) items += "分类 +${diff.newCustomCategories.size}"
                        if (diff.newCustomTags.isNotEmpty()) items += "标签 +${diff.newCustomTags.size}"
                        if (diff.newCustomRules.isNotEmpty()) items += "规则 +${diff.newCustomRules.size}"
                        if (diff.newLearnedRules.isNotEmpty()) items += "习惯 +${diff.newLearnedRules.size}"
                        append(items.joinToString(" · "))
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne
                )
            }

            HorizontalDivider(color = luma.hairline)
            Text(
                text = "同名账户余额处理策略",
                style = MaterialTheme.typography.labelLarge,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            AccountBalanceMergePolicy.entries.forEach { policy ->
                val selected = balancePolicy == policy
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) luma.champagne.copy(alpha = 0.14f)
                            else luma.glassSurface.copy(alpha = 0.6f)
                        )
                        .border(
                            width = if (selected) 1.2.dp else 0.7.dp,
                            color = if (selected) luma.champagne else luma.glassBorderSubtle,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectPolicy(policy) }
                        .padding(11.dp)
                        .testTag("sync_balance_policy_${policy.name.lowercase()}")
                ) {
                    Text(
                        text = policy.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) luma.champagne else luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = policy.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "放弃",
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("sync_diff_cancel_btn")
                )
                LumaPrimaryButton(
                    text = if (diff.hasAnyLocalChanges) "确认合并入库" else "已是最新，完成",
                    onClick = onConfirmMerge,
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("sync_diff_confirm_btn")
                )
            }
        }
    }
}

@Composable
private fun SyncMetricPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.12f))
            .border(0.7.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = accent,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun SyncCompletedSummaryCard(
    summary: SyncCommitSummary,
    onSyncAgain: () -> Unit,
    onDone: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard(contentPadding = 18.dp) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = LumaIcons.CheckCircleOutline,
                contentDescription = "同步完成",
                tint = luma.incomeGreen,
                modifier = Modifier.size(46.dp)
            )
            Text(
                text = "与「${summary.peerDeviceName}」同步完成",
                style = MaterialTheme.typography.titleMedium,
                color = luma.textPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = buildString {
                    append("新增账单 ${summary.importedTxCount} 笔 · 智能去重 ${summary.skippedDuplicateCount} 笔")
                    if (summary.createdAccountCount > 0 || summary.mergedAccountCount > 0) {
                        append("\n新增账户 ${summary.createdAccountCount} 个 · 合并同名账户 ${summary.mergedAccountCount} 个")
                    }
                    if (summary.createdLedgerCount > 0 || summary.importedCategoryCount > 0 || summary.importedRuleCount > 0) {
                        append("\n同步账本 +${summary.createdLedgerCount} · 分类 +${summary.importedCategoryCount} · 规则 +${summary.importedRuleCount}")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "再次同步",
                    onClick = onSyncAgain,
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = "返回账本",
                    onClick = onDone,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sync_completed_done_btn")
                )
            }
        }
    }
}

@Composable
internal fun PeerPinConnectDialog(
    peer: DiscoveredSyncPeer,
    pin: String,
    onPinChange: (String) -> Unit,
    onConnect: () -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassDialog(
        title = "连接 ${peer.displayName}",
        subtitle = "请输入对端手机显示的 6 位安全配对码（${peer.channel.label}）",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SegmentedSixDigitPinField(
                value = pin,
                onValueChange = onPinChange,
                testTagName = "sync_peer_pin_input"
            )
            Text(
                text = peer.detailHint.ifBlank { peer.channel.subtitle },
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                LumaPrimaryButton(
                    text = "验证并同步",
                    enabled = pin.length == 6,
                    onClick = onConnect,
                    modifier = Modifier
                        .weight(1.2f)
                        .testTag("sync_peer_pin_confirm_btn")
                )
            }
        }
    }
}
