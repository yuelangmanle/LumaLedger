package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sync.AccountBalanceMergePolicy
import com.example.sync.PendingStrangerApproval
import com.example.sync.SyncApiProfileAction
import com.example.sync.SyncCommitSummary
import com.example.sync.SyncDiffReport
import com.example.sync.SyncTransportChannel
import com.example.sync.TrustedSyncDevice
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.theme.LocalLumaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DualPhoneStrangerApprovalCard(
    stranger: PendingStrangerApproval,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (stranger.verificationCode.isNotBlank()) LumaIcons.Sync else LumaIcons.WarningAmber,
                contentDescription = "设备连接安全确认",
                tint = if (stranger.verificationCode.isNotBlank()) luma.incomeGreen else luma.champagne,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = if (stranger.verificationCode.isNotBlank()) "附近设备一键直连确认" else "陌生设备安全拦截",
                style = MaterialTheme.typography.titleMedium,
                color = luma.textPrimary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (stranger.isIncomingHostRequest) {
                "设备「${stranger.deviceName}」（指纹 #${stranger.shortFingerprint}）正通过 ${stranger.channel.label} 请求同步数据。点击下方允许后将立即开启 AES-256-GCM 端到端加密传输，并自动记住该设备下次免确认秒连。"
            } else {
                "识别到尚未保存的设备「${stranger.deviceName}」（指纹 #${stranger.shortFingerprint}）。确认这是您自己的手机后再建立加密连接。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = luma.textSecondary
        )
        if (stranger.verificationCode.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.incomeGreen.copy(alpha = 0.11f))
                    .border(0.8.dp, luma.incomeGreen.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "双端 ECDH 安全核对码",
                    style = MaterialTheme.typography.labelMedium,
                    color = luma.textSecondary
                )
                Text(
                    text = stranger.verificationCode.toCharArray().joinToString(" "),
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    color = luma.incomeGreen,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LumaFrostedButton(
                text = "拒绝",
                icon = LumaIcons.Close,
                onClick = onReject,
                modifier = Modifier
                    .weight(1f)
                    .testTag("sync_reject_stranger_btn")
            )
            LumaPrimaryButton(
                text = "允许并同步",
                icon = LumaIcons.CheckCircleOutline,
                onClick = onApprove,
                modifier = Modifier
                    .weight(1.3f)
                    .testTag("sync_approve_stranger_btn")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DualPhoneDiffPreviewCard(
    diff: SyncDiffReport,
    balancePolicy: AccountBalanceMergePolicy,
    importApiProfiles: Boolean,
    importApiRouting: Boolean,
    importMediaAttachments: Boolean,
    isCommitting: Boolean,
    onBalancePolicyChange: (AccountBalanceMergePolicy) -> Unit,
    onImportApiProfilesChange: (Boolean) -> Unit,
    onImportApiRoutingChange: (Boolean) -> Unit,
    onImportMediaAttachmentsChange: (Boolean) -> Unit,
    onConfirmMerge: () -> Unit,
    onCancel: () -> Unit
) {
    val luma = LocalLumaColors.current
    val showLedgerSection = diff.hasLedgerChanges || diff.totalDuplicateTxCount > 0 ||
        diff.peerExpectedNewTxCount > 0 || diff.totalOptionalExtrasCount > 0 || diff.hasMediaChanges || !diff.hasApiChanges
    val showApiSection = diff.hasApiChanges || diff.duplicateApiProfileCount > 0 || diff.peerExpectedNewApiProfileCount > 0

    LumaGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("同步前双向去重预览", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                Text(
                    text = "对端：${diff.peerDeviceName} · ${diff.transportLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Text(
                text = "取消",
                style = MaterialTheme.typography.labelMedium,
                color = luma.textSecondary,
                modifier = Modifier.clickable(onClick = onCancel)
            )
        }

        if (showLedgerSection) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncMetricBox("本机新增账单", "+${diff.newTransactions.size}", luma.incomeGreen, Modifier.weight(1f))
                SyncMetricBox("智能去重跳过", "${diff.totalDuplicateTxCount}", luma.sapphire, Modifier.weight(1f))
                SyncMetricBox("对方将新增", "+${diff.peerExpectedNewTxCount}", luma.champagne, Modifier.weight(1f))
            }

            if (diff.exactDuplicateTxCount > 0 || diff.fuzzyDuplicateTxCount > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "双层防重：精确哈希跳过 ${diff.exactDuplicateTxCount} 笔 · ±120秒同笔模糊去重 ${diff.fuzzyDuplicateTxCount} 笔",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }

            if (diff.newLedgers.isNotEmpty() || diff.newAccounts.isNotEmpty() || diff.totalOptionalExtrasCount > 0 || diff.newCheckInDatesCount > 0 || diff.memoryUpdates.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = buildString {
                        val parts = mutableListOf<String>()
                        if (diff.newLedgers.isNotEmpty()) parts += "新账本 ${diff.newLedgers.size} 个"
                        if (diff.newAccounts.isNotEmpty()) parts += "新账户 ${diff.newAccounts.size} 个"
                        if (diff.memoryUpdates.isNotEmpty()) parts += "以最新为准更新 ${diff.memoryUpdates.size} 条随笔"
                        if (diff.newCheckInDatesCount > 0) parts += "连续记录日历 +${diff.newCheckInDatesCount} 天"
                        if (diff.newCustomCategories.isNotEmpty()) parts += "新分类 ${diff.newCustomCategories.size} 个"
                        if (diff.newCustomTags.isNotEmpty()) parts += "新标签 ${diff.newCustomTags.size} 个"
                        if (diff.newCustomRules.isNotEmpty() || diff.newLearnedRules.isNotEmpty()) {
                            parts += "规则与学习记忆 ${diff.newCustomRules.size + diff.newLearnedRules.size} 条"
                        }
                        append("还将同步：${parts.joinToString(" · ")}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne
                )
            }

            if (diff.hasMediaChanges || diff.peerOfferedMediaCount > 0) {
                Spacer(Modifier.height(10.dp))
                val mediaCount = if (diff.stagedMediaCount > 0) diff.stagedMediaCount else diff.incomingMediaFiles.size
                val mediaBytes = if (diff.stagedMediaBytes > 0L) diff.stagedMediaBytes else diff.incomingMediaTotalBytes
                val mediaSizeLabel = when {
                    mediaBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", mediaBytes / (1024f * 1024f))
                    mediaBytes >= 1024L -> String.format(Locale.US, "%.0f KB", mediaBytes / 1024f)
                    else -> "${mediaBytes} B"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.subtleFill)
                        .border(0.6.dp, luma.champagne.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = if (mediaCount > 0) {
                                "接收随笔图片/实况/视频/录音（$mediaCount 份 · $mediaSizeLabel）"
                            } else {
                                "对端媒体附件已全部存在或已选择跳过"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (diff.stagedMediaCount > 0) {
                                "已加密接收至暂存区 · 关闭开关可仅合并账单文字不导入媒体"
                            } else if (diff.incomingMediaFiles.isNotEmpty()) {
                                "传输前已关闭接收媒体 · 仅保留账单文字与金额"
                            } else {
                                "如随笔有改动，自动按最新修改时间覆盖同步"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    if (diff.stagedMediaCount > 0) {
                        Switch(
                            checked = importMediaAttachments,
                            onCheckedChange = onImportMediaAttachmentsChange,
                            modifier = Modifier.testTag("sync_import_media_toggle")
                        )
                    }
                }
            }

            if (diff.hasLedgerChanges || diff.hasBalanceBaselineMismatch) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(thickness = 0.6.dp, color = luma.hairline)
                Spacer(Modifier.height(10.dp))
                Text("已有同名账户余额策略", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                Spacer(Modifier.height(6.dp))
                LumaSegmentedControl(
                    items = listOf("对齐对端余额", "按流水调账", "不改余额"),
                    selectedIndex = when (balancePolicy) {
                        AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES -> 0
                        AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA -> 1
                        AccountBalanceMergePolicy.KEEP_EXISTING_BALANCES -> 2
                    },
                    onSelect = { idx ->
                        onBalancePolicyChange(
                            when (idx) {
                                0 -> AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES
                                1 -> AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA
                                else -> AccountBalanceMergePolicy.KEEP_EXISTING_BALANCES
                            }
                        )
                    }
                )
                Spacer(Modifier.height(4.dp))
                Text(balancePolicy.subtitle, style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)

                val mismatchedAccounts = diff.accountDiffs.filter { it.hasBaselineMismatch }
                if (mismatchedAccounts.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.warningAmber.copy(alpha = 0.09f))
                            .border(0.6.dp, luma.warningAmber.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "发现 ${mismatchedAccounts.size} 个账户初始/当前余额与对端不一致：",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.warningAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                        mismatchedAccounts.take(4).forEach { acc ->
                            val targetVal = when (balancePolicy) {
                                AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES -> acc.alignedTargetBalance
                                AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA -> (acc.localBalance ?: 0.0) + acc.incrementalDeltaCny
                                AccountBalanceMergePolicy.KEEP_EXISTING_BALANCES -> acc.localBalance ?: 0.0
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = acc.accountName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = String.format(
                                        java.util.Locale.US,
                                        "本机 ¥%.2f → ¥%.2f",
                                        acc.localBalance ?: 0.0,
                                        targetVal
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (balancePolicy == AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES) {
                                        luma.incomeGreen
                                    } else {
                                        luma.textSecondary
                                    },
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        // Dedicated P2P Encrypted AI API Configuration Diff Preview
        if (showApiSection) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(thickness = 0.6.dp, color = luma.hairline)
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = LumaIcons.AutoAwesome,
                        contentDescription = "AI API 配置同步",
                        tint = luma.champagne,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("AI API 配置双机同步预览", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
                }
                if (diff.hasApiChanges) {
                    Switch(
                        checked = importApiProfiles,
                        onCheckedChange = onImportApiProfilesChange,
                        modifier = Modifier.testTag("sync_import_api_toggle")
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncMetricBox("新增 API", "+${diff.newApiProfileCount}", luma.incomeGreen, Modifier.weight(1f))
                SyncMetricBox("合并更新", "${diff.updateApiProfileCount}", luma.champagne, Modifier.weight(1f))
                SyncMetricBox("相同跳过", "${diff.duplicateApiProfileCount}", luma.sapphire, Modifier.weight(1f))
            }

            if (diff.apiProfileDiffs.isNotEmpty() && importApiProfiles) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    diff.apiProfileDiffs.forEach { item ->
                        val p = item.profile
                        val isNew = item.action == SyncApiProfileAction.NEW
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.subtleFill)
                                .border(0.6.dp, luma.hairline, RoundedCornerShape(12.dp))
                                .padding(horizontal = 11.dp, vertical = 9.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = p.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (isNew) luma.incomeGreen.copy(alpha = 0.16f)
                                            else luma.champagne.copy(alpha = 0.16f)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (isNew) "新增节点" else "合并更新",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isNew) luma.incomeGreen else luma.champagne
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = p.baseUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "密钥：${p.maskedApiKey}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (p.hasApiKey) luma.incomeGreen else luma.textTertiary
                                )
                                Text(
                                    text = "· 模型 ${p.effectiveModels.size} 个（${p.modelName.ifBlank { "默认" }}）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (importApiProfiles && (diff.incomingApiRouting != null ||
                    (diff.incomingCloudModelPool != null && diff.incomingCloudModelPool.routeIds.isNotEmpty()))
            ) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("同步对方的场景路由与云端多模型池", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                        Text("开启后将把各 AI 场景默认模型与故障顺延池一并对齐", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                    }
                    Switch(checked = importApiRouting, onCheckedChange = onImportApiRoutingChange)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "安全保障：API 密钥全程经 AES-256-GCM 端到端加密直传，落盘时立即以本机硬件 Keystore 重新加密。",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary
            )
        }

        val willAlignBalances = diff.hasBalanceBaselineMismatch &&
            balancePolicy == AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES
        val effectiveHasChanges = diff.hasLedgerChanges || diff.totalOptionalExtrasCount > 0 ||
            diff.newCheckInDatesCount > 0 || willAlignBalances ||
            (importApiProfiles && diff.hasApiChanges) ||
            (importMediaAttachments && diff.stagedMediaCount > 0)
        val confirmLabel = when {
            isCommitting -> "正在加密合并写入本机…"
            !effectiveHasChanges -> "双端数据已完全一致 · 完成同步"
            willAlignBalances && !diff.hasLedgerChanges -> "确认对齐双机账户余额"
            importApiProfiles && diff.hasApiChanges && !diff.hasLedgerChanges -> "确认加密导入 AI API 配置"
            importApiProfiles && diff.hasApiChanges -> "确认合并账本与 AI API 配置"
            importMediaAttachments && diff.stagedMediaCount > 0 -> "确认合并账单与 ${diff.stagedMediaCount} 份影音"
            else -> "确认原子合并写入本机"
        }

        Spacer(Modifier.height(14.dp))
        LumaPrimaryButton(
            text = confirmLabel,
            icon = LumaIcons.CheckCircleOutline,
            isLoading = isCommitting,
            enabled = !isCommitting,
            onClick = onConfirmMerge,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_confirm_merge_btn")
        )
    }
}

@Composable
internal fun DualPhoneCompletedCard(
    summary: SyncCommitSummary,
    onDone: () -> Unit
) {
    val luma = LocalLumaColors.current
    val hasApiStats = summary.importedApiProfileCount > 0 ||
        summary.updatedApiProfileCount > 0 || summary.skippedDuplicateApiCount > 0
    val hasLedgerStats = summary.importedTxCount > 0 || summary.skippedDuplicateCount > 0 ||
        summary.createdAccountCount > 0 || summary.createdLedgerCount > 0 || !hasApiStats

    LumaGlassCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = LumaIcons.CheckCircleOutline,
                contentDescription = "同步完成",
                tint = luma.incomeGreen,
                modifier = Modifier.size(22.dp)
            )
            Column {
                Text("双机加密去重同步已完成", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                Text("已与「${summary.peerDeviceName}」完成 AES-256-GCM 双向合并", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
            }
        }
        if (hasLedgerStats) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncMetricBox("新增入账", "+${summary.importedTxCount}", luma.incomeGreen, Modifier.weight(1f))
                SyncMetricBox("去重跳过", "${summary.skippedDuplicateCount}", luma.sapphire, Modifier.weight(1f))
                SyncMetricBox("新增账户/账本", "+${summary.createdAccountCount + summary.createdLedgerCount}", luma.champagne, Modifier.weight(1f))
            }
            if (summary.updatedMemoryCount > 0 || summary.importedMediaFileCount > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = buildString {
                        val parts = mutableListOf<String>()
                        if (summary.updatedMemoryCount > 0) parts += "以最新为准更新 ${summary.updatedMemoryCount} 条随笔"
                        if (summary.importedMediaFileCount > 0) parts += "导入 ${summary.importedMediaFileCount} 份图片/视频/录音"
                        append("生活随笔与影像同步：${parts.joinToString(" · ")}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.incomeGreen
                )
            }
            if (summary.importedCheckInDaysCount > 0 || summary.syncedCurrentStreak > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "连续记录同步：${summary.syncedCurrentStreak} 天连续记录（新增合并 ${summary.importedCheckInDaysCount} 个打卡日）",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne
                )
            }
        }
        if (hasApiStats) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncMetricBox("新增 API", "+${summary.importedApiProfileCount}", luma.incomeGreen, Modifier.weight(1f))
                SyncMetricBox("更新 API", "${summary.updatedApiProfileCount}", luma.champagne, Modifier.weight(1f))
                SyncMetricBox("API 跳过", "${summary.skippedDuplicateApiCount}", luma.sapphire, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(14.dp))
        LumaPrimaryButton(
            text = "返回双机同步中心",
            icon = LumaIcons.DoneAll,
            onClick = onDone,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_completed_done_btn")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DualPhoneTrustedDevicesCard(
    trustedDevices: List<TrustedSyncDevice>,
    strictTrustedOnly: Boolean,
    onToggleStrictTrustedOnly: (Boolean) -> Unit,
    onRemoveTrusted: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    LumaGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("已信任设备（${trustedDevices.size}）", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
                Text("不同通道连过的同一台手机会自动合并保存", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("仅信任设备", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                Switch(checked = strictTrustedOnly, onCheckedChange = onToggleStrictTrustedOnly)
            }
        }

        if (trustedDevices.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "首次同步成功后将自动记住设备指纹，下次碰一碰或输入口令免弹窗秒连。",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary
            )
        } else {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                trustedDevices.forEach { dev ->
                    val timeLabel = remember(dev.lastSyncAt) {
                        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(dev.lastSyncAt))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(luma.subtleFill)
                            .border(0.6.dp, luma.hairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${dev.displayName}  #${dev.shortFingerprint}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(3.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                dev.usedChannels.forEach { chName ->
                                    val label = runCatching { SyncTransportChannel.valueOf(chName).shortLabel }.getOrDefault(chName)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(luma.champagne.copy(alpha = 0.14f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(label, style = MaterialTheme.typography.labelSmall, color = luma.champagne)
                                    }
                                }
                                Text(
                                    text = "已同步 ${dev.syncCount} 次 · $timeLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textTertiary
                                )
                            }
                        }
                        Text(
                            text = "移除",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.expenseCoral,
                            modifier = Modifier
                                .padding(start = 10.dp)
                                .clickable { onRemoveTrusted(dev.deviceId) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SyncMetricBox(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.10f))
            .border(0.6.dp, color.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            color = color,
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
