package com.example.ui.sheets

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.ReceiptRecognitionMode
import com.example.ui.components.LumaIcons
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors

/**
 * Fast Engine-Selection Sheet displayed immediately when the user shares a screenshot
 * from Android's floating screenshot preview or gallery into 文文拾光 (ww.folio).
 * Lets the user pick in 1 tap:
 * 1. 按预设路由识别 (Follows configured RECEIPT_OCR scenario route)
 * 2. 极速离线识别 (Local PP-OCRv5 / 2D Spatial OCR, 0ms network)
 * 3. 云端视觉精析 (Cloud Multimodal Vision / Pool)
 * 4. 识别为账户余额校准 (Detects wallet/bank balances to reconcile account directly or via Other tx)
 */
@Composable
fun ShareImageDispatchSheet(
    uris: List<Uri>,
    configuredRouteLabel: String,
    onSelectMode: (ReceiptRecognitionMode) -> Unit,
    onDetectAccountBalance: () -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val previewUri = uris.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .lumaLiquidGlass(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                elevation = 16.dp,
                tintAlpha = if (luma.isDark) 0.86f else 0.94f,
                borderWidth = 0.9.dp
            )
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Drag Pill + Header
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = 36.dp, height = 4.dp)
                .clip(CircleShape)
                .background(luma.hairline)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (previewUri != null) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.subtleFill)
                        .border(0.8.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                ) {
                    AsyncImage(
                        model = previewUri,
                        contentDescription = "已分享截屏预览",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                    if (uris.size > 1) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(3.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "${uris.size}张",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "收到系统分享截图",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = luma.textPrimary
                )
                Text(
                    text = "选择识图引擎，立即解析账单或校准账户余额",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("share_dispatch_close_btn")
            ) {
                Icon(
                    imageVector = LumaIcons.Close,
                    contentDescription = "关闭",
                    tint = luma.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Primary Choice 1: Configured Scenario Route (Recommended)
        ShareEngineChoiceRow(
            title = "按预设路由识别（推荐）",
            subtitle = "当前路由：$configuredRouteLabel",
            badge = "默认",
            icon = LumaIcons.AutoAwesome,
            accent = luma.champagne,
            highlighted = true,
            testTag = "share_mode_routed",
            onClick = { onSelectMode(ReceiptRecognitionMode.CONFIGURED_ROUTE) }
        )

        // Row of 2 Fast Overrides: 极速离线 vs 云端视觉
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShareEngineCompactTile(
                title = "极速离线识别",
                subtitle = "本地 OCR · 零联网秒出",
                icon = LumaIcons.Speed,
                accent = luma.incomeGreen,
                testTag = "share_mode_offline",
                modifier = Modifier.weight(1f),
                onClick = { onSelectMode(ReceiptRecognitionMode.FAST_OFFLINE) }
            )
            ShareEngineCompactTile(
                title = "云端视觉精析",
                subtitle = "多模态大模型高精度",
                icon = LumaIcons.CloudUpload,
                accent = Color(0xFF60A5FA),
                testTag = "share_mode_cloud",
                modifier = Modifier.weight(1f),
                onClick = { onSelectMode(ReceiptRecognitionMode.CLOUD_VISION) }
            )
        }

        // Bonus Smart Option: Account Balance Screenshot Calibration
        ShareEngineChoiceRow(
            title = "识别为「账户余额」截图校准",
            subtitle = "适用于微信零钱、支付宝余额宝、银行卡余额总览页",
            badge = "余额同步",
            icon = LumaIcons.AccountBalanceWallet,
            accent = Color(0xFF60A5FA),
            highlighted = false,
            testTag = "share_mode_balance_sync",
            onClick = onDetectAccountBalance
        )

        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun ShareEngineChoiceRow(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    accent: Color,
    highlighted: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .lumaTactilePress(onClick = onClick)
            .clip(shape)
            .background(
                if (highlighted) accent.copy(alpha = if (luma.isDark) 0.18f else 0.13f)
                else luma.subtleFill
            )
            .border(
                width = if (highlighted) 1.dp else 0.7.dp,
                color = if (highlighted) accent.copy(alpha = 0.55f) else luma.glassBorderSubtle,
                shape = shape
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = if (luma.isDark) 0.22f else 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = luma.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(accent.copy(alpha = 0.18f))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ShareEngineCompactTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .testTag(testTag)
            .lumaTactilePress(onClick = onClick)
            .clip(shape)
            .background(luma.subtleFill)
            .border(0.7.dp, luma.glassBorderSubtle, shape)
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(accent.copy(alpha = if (luma.isDark) 0.20f else 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = luma.textPrimary,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * In-app Account Balance Reconciliation Sheet shown when a shared screenshot is recognized as
 * a wallet/bank balance overview page. Mirrors the Super Island 2-mode accounting choice.
 */
@Composable
fun AccountBalanceReconcileSheet(
    detectedList: List<com.example.ai.DetectedAccountBalance>,
    accounts: List<com.example.data.AccountEntity>,
    onReconcile: (
        targetAccountId: Long?,
        fallbackName: String,
        isLiability: Boolean,
        newBalance: Double,
        recordDiffAsOtherTx: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    if (detectedList.isEmpty()) return
    val luma = LocalLumaColors.current
    var activeDetectedIdx by androidx.compose.runtime.remember(detectedList) { androidx.compose.runtime.mutableIntStateOf(0) }
    val activeDetected = detectedList.getOrElse(activeDetectedIdx) { detectedList.first() }
    var targetAccountIdx by androidx.compose.runtime.remember(activeDetected, accounts) {
        androidx.compose.runtime.mutableIntStateOf(
            accounts.indexOfFirst { it.id == activeDetected.matchedAccountId }.takeIf { it >= 0 } ?: 0
        )
    }
    val targetAcc = accounts.getOrNull(targetAccountIdx)
    val plan = targetAcc?.let {
        com.example.ai.AccountBalanceScreenParser.buildReconciliationPlan(
            oldBalance = it.balance,
            newBalance = activeDetected.balance,
            isLiability = it.isLiability,
            accountName = it.name
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .lumaLiquidGlass(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                elevation = 16.dp,
                tintAlpha = if (luma.isDark) 0.88f else 0.95f,
                borderWidth = 0.9.dp
            )
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = 36.dp, height = 4.dp)
                .clip(CircleShape)
                .background(luma.hairline)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "识别到账户余额 · ${activeDetected.detectedName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = luma.textPrimary
                )
                Text(
                    text = "${activeDetected.sourceLabel} · 识别余额 ¥${String.format(java.util.Locale.US, "%.2f", activeDetected.balance)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.champagne
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(LumaIcons.Close, contentDescription = "关闭", tint = luma.textSecondary, modifier = Modifier.size(20.dp))
            }
        }

        // Target Account Switcher Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .lumaTactilePress(onClick = {
                        targetAccountIdx = (targetAccountIdx + 1) % (accounts.size + 1)
                    })
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .border(0.75.dp, luma.champagne.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = if (targetAcc != null) {
                        "同步至：${targetAcc.name}（现 ¥${String.format(java.util.Locale.US, "%.2f", targetAcc.balance)}） ▾"
                    } else {
                        "+ 新建账户「${activeDetected.detectedName}」 ▾"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.Medium
                )
            }
            if (detectedList.size > 1) {
                Box(
                    modifier = Modifier
                        .lumaTactilePress(onClick = {
                            activeDetectedIdx = (activeDetectedIdx + 1) % detectedList.size
                        })
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF60A5FA).copy(alpha = 0.16f))
                        .padding(horizontal = 11.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "换项 (${activeDetectedIdx + 1}/${detectedList.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF60A5FA),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Accounting explanation box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(luma.subtleFill)
                .padding(12.dp)
        ) {
            val explanation = when {
                targetAcc == null -> "账本中尚未匹配到该账户，将新建账户并录入当前余额，不计入本月收支。"
                plan == null || plan.adjustmentTxType == null -> "识别余额与当前账本余额完全一致，无需调整。"
                else -> "• 仅改余额：${plan.directModeSummary}\n• 差额记其他：${plan.txModeSummary}"
            }
            Text(
                text = explanation,
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .lumaTactilePress(onClick = {
                        onReconcile(
                            targetAcc?.id,
                            activeDetected.detectedName,
                            targetAcc?.isLiability ?: activeDetected.isLiability,
                            activeDetected.balance,
                            false
                        )
                    })
                    .clip(RoundedCornerShape(16.dp))
                    .background(luma.champagne.copy(alpha = 0.16f))
                    .border(0.8.dp, luma.champagne.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (targetAcc == null) "新建并同步" else "仅改余额",
                    style = MaterialTheme.typography.labelLarge,
                    color = luma.champagne,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (targetAcc != null && plan?.adjustmentTxType != null) {
                val txKind = if (plan.adjustmentTxType == "EXPENSE") "其他支出" else "其他收入"
                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .lumaTactilePress(onClick = {
                            onReconcile(
                                targetAcc.id,
                                activeDetected.detectedName,
                                targetAcc.isLiability,
                                activeDetected.balance,
                                true
                            )
                        })
                        .clip(RoundedCornerShape(16.dp))
                        .background(luma.fabContainer)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "记$txKind ¥${String.format(java.util.Locale.US, "%.2f", plan.adjustmentAmount)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = luma.fabContent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

