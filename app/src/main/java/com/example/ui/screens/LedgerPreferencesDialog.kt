package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.FinanceCatalog
import com.example.data.LedgerEntity
import com.example.data.QuickTemplateEntity
import com.example.firebase.CloudLiveStatus
import com.example.firebase.isFirebaseConfigured
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaCompactGlassActionPill
import com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaTextField
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.sheets.QuickTemplateManagerSheet
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState
import com.google.firebase.auth.FirebaseUser

/**
 * Dedicated Ledger Cycle, Quick Templates, Multi-Ledger & Optional Cloud Sync modal
 * keeping the primary ProfileHubScreen clean and airy.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LedgerPreferencesDialog(
    state: FinanceDashboardState,
    currentUser: FirebaseUser?,
    cloudLiveStatus: CloudLiveStatus,
    isCloudSyncing: Boolean,
    onDismiss: () -> Unit,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onPushToCloud: () -> Unit,
    onPullFromCloud: () -> Unit,
    onCreateLedger: (String, Long, String, String) -> Unit,
    onDeleteLedger: (LedgerEntity) -> Unit,
    onSetPaydayStartDay: (Int) -> Unit,
    onSetBudgetRolloverEnabled: (Boolean) -> Unit,
    onSaveQuickTemplate: (String, String, Double, String, String, Long, String, String) -> Unit,
    onDeleteQuickTemplate: (QuickTemplateEntity) -> Unit,
    onExecuteQuickTemplate: (QuickTemplateEntity) -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    var showCreateLedgerDialog by remember { mutableStateOf(false) }
    var showTemplateManager by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
        BackHandler(onBack = onDismiss)
        LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 52.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    LumaModalHeader(
                        eyebrow = "LEDGER & SYNC",
                        title = "账本周期、模板与云同步",
                        subtitle = "发薪日账期 · 跨周期预算结转 · 多场景账本与可选 Google 云同步",
                        onDismiss = onDismiss
                    )
                }

                // 1. Payday Cycle & Budget Rollover
                item {
                    LumaGlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(LumaIcons.CalendarMonth, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(20.dp))
                            Text("发薪日记账周期", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "当前统计周期：${state.activeCycle.displayTitle}（每月 ${state.prefs.paydayStartDay} 日起算）",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.champagne
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            listOf(1, 5, 10, 15, 20, 25).forEach { dayOpt ->
                                val active = state.prefs.paydayStartDay == dayOpt
                                Box(
                                    modifier = Modifier
                                        .testTag("payday_preset_$dayOpt")
                                        .then(
                                            if (active) Modifier.clip(RoundedCornerShape(11.dp)).background(luma.fabContainer)
                                            else Modifier.lumaLiquidGlass(shape = RoundedCornerShape(11.dp), elevation = 1.dp, borderWidth = 0.65.dp)
                                        )
                                        .clickable { onSetPaydayStartDay(dayOpt) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (dayOpt == 1) "1日(自然月)" else "${dayOpt}日",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) luma.fabContent else luma.textPrimary,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("自定义起算日 (1-28日)", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .lumaTactilePress(
                                            enabled = state.prefs.paydayStartDay > 1,
                                            onClick = { onSetPaydayStartDay(state.prefs.paydayStartDay - 1) }
                                        )
                                        .lumaLiquidGlass(shape = RoundedCornerShape(10.dp), elevation = 1.dp, borderWidth = 0.65.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "−",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (state.prefs.paydayStartDay > 1) luma.textPrimary else luma.textTertiary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = "${state.prefs.paydayStartDay} 日",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .lumaTactilePress(
                                            enabled = state.prefs.paydayStartDay < 28,
                                            onClick = { onSetPaydayStartDay(state.prefs.paydayStartDay + 1) }
                                        )
                                        .lumaLiquidGlass(shape = RoundedCornerShape(10.dp), elevation = 1.dp, borderWidth = 0.65.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "+",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (state.prefs.paydayStartDay < 28) luma.textPrimary else luma.textTertiary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("跨周期预算结转", style = MaterialTheme.typography.bodyLarge, color = luma.textPrimary)
                                Text("上周期结余或超支自动计入下周期每日可花额度", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                            }
                            Switch(
                                checked = state.prefs.budgetRolloverEnabled,
                                onCheckedChange = onSetBudgetRolloverEnabled
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        LumaFrostedButton(
                            text = "管理 2 秒常用消费速记模板（共 ${state.quickTemplates.size} 个）",
                            icon = LumaIcons.BookmarkAdd,
                            onClick = { showTemplateManager = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 2. Multi-Ledger Management
                item {
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("多场景独立账本", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            LumaCompactGlassActionPill(
                                text = "新建账本",
                                icon = Icons.Rounded.Add,
                                onClick = { showCreateLedgerDialog = true }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.ledgers.forEach { ledger ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(luma.subtleFill)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.size(9.dp).clip(CircleShape).background(Color(ledger.accentHex)))
                                        Text("${ledger.name} (${ledger.defaultCurrency})", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                    }
                                    if (!ledger.isDefault) {
                                        IconButton(onClick = { onDeleteLedger(ledger) }, modifier = Modifier.size(28.dp)) {
                                            Icon(LumaIcons.DeleteOutline, contentDescription = "删除账本", tint = luma.textTertiary, modifier = Modifier.size(18.dp))
                                        }
                                    } else {
                                        Text("默认", style = MaterialTheme.typography.labelSmall, color = luma.champagne)
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Optional Firebase Cloud Sync (only shown when Firebase config is bundled)
                if (isFirebaseConfigured(context)) {
                    item {
                        LumaGlassCard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background((if (currentUser != null) luma.incomeGreen else luma.champagne).copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (currentUser != null) LumaIcons.CloudDone else LumaIcons.CloudOff,
                                        contentDescription = null,
                                        tint = if (currentUser != null) luma.incomeGreen else luma.champagne,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = if (currentUser != null) "Firebase 云端账本已连接" else "本地优先模式（可选云同步）",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = luma.textPrimary
                                    )
                                    Text(
                                        text = if (currentUser != null) {
                                            val statusLabel = when (cloudLiveStatus) {
                                                is CloudLiveStatus.Connected -> "云端已存 ${cloudLiveStatus.remoteTxCount} 笔账单"
                                                is CloudLiveStatus.Loading -> "正在连接云端状态…"
                                                is CloudLiveStatus.Error -> "连接受限：${cloudLiveStatus.message}"
                                                CloudLiveStatus.LocalOnly -> "等待同步"
                                            }
                                            "${currentUser.email ?: currentUser.displayName ?: "Google 用户"} · $statusLabel"
                                        } else {
                                            "全部账单默认保存在本机，登录 Google 后可跨设备备份与恢复。"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            if (currentUser == null) {
                                LumaPrimaryButton(
                                    text = "使用 Google 账号登录并启用云同步",
                                    icon = LumaIcons.CloudDone,
                                    onClick = onSignInGoogle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("google_sign_in_button")
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    LumaPrimaryButton(
                                        text = if (isCloudSyncing) "同步中…" else "备份云端",
                                        icon = if (isCloudSyncing) null else LumaIcons.CloudUpload,
                                        enabled = !isCloudSyncing,
                                        onClick = onPushToCloud,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("cloud_push_button")
                                    )
                                    LumaFrostedButton(
                                        text = "云端恢复",
                                        icon = LumaIcons.CloudDownload,
                                        enabled = !isCloudSyncing,
                                        horizontalPadding = 10.dp,
                                        onClick = onPullFromCloud,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("cloud_pull_button")
                                    )
                                    TextButton(
                                        onClick = onSignOutGoogle,
                                        enabled = !isCloudSyncing,
                                        modifier = Modifier.testTag("google_sign_out_button")
                                    ) {
                                        Text("退出", color = luma.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateLedgerDialog) {
        CreateLedgerModal(
            onConfirm = { name, accent, cur ->
                onCreateLedger(name, accent, "custom", cur)
                showCreateLedgerDialog = false
            },
            onDismiss = { showCreateLedgerDialog = false }
        )
    }

    if (showTemplateManager) {
        QuickTemplateManagerSheet(
            templates = state.quickTemplates,
            accounts = state.accounts,
            knownTags = state.allKnownTags,
            privacyMask = state.prefs.privacyMask,
            onCreateTemplate = onSaveQuickTemplate,
            onDeleteTemplate = onDeleteQuickTemplate,
            onExecuteTemplate = {
                onExecuteQuickTemplate(it)
                showTemplateManager = false
            },
            onDismiss = { showTemplateManager = false }
        )
    }
}

@Composable
private fun CreateLedgerModal(
    onConfirm: (String, Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var name by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("CNY") }
    val accents = listOf(0xFF9A7B4F, 0xFF3A6B6E, 0xFF495666, 0xFF287050, 0xFF8B4B55)
    var selectedAccent by remember { mutableStateOf(accents.first()) }

    LumaGlassDialog(
        title = "新建独立账本",
        eyebrow = "NEW LEDGER",
        subtitle = "为旅行、合租、宠物或副业建立独立统计周期",
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(0.9f)
            )
            LumaPrimaryButton(
                text = "创建账本",
                icon = Icons.Rounded.Check,
                enabled = name.isNotBlank(),
                onClick = { if (name.isNotBlank()) onConfirm(name, selectedAccent, currency) },
                modifier = Modifier.weight(1.25f)
            )
        }
    ) {
        LumaTextField(
            value = name,
            onValueChange = { name = it },
            label = "账本名称",
            placeholder = "如：宠物账本、日本游"
        )
        Text("默认币种", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FinanceCatalog.currencies.take(5).forEach { c ->
                val sel = currency == c.code
                Box(
                    modifier = Modifier
                        .lumaTactilePress(onClick = { currency = c.code })
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) luma.fabContainer else luma.subtleFill)
                        .border(0.65.dp, if (sel) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = c.code,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sel) luma.fabContent else luma.textPrimary,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }
        Text("账本标识色", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            accents.forEach { hex ->
                val active = selectedAccent == hex
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .lumaTactilePress(onClick = { selectedAccent = hex })
                        .clip(CircleShape)
                        .background(Color(hex))
                        .border(
                            width = if (active) 2.2.dp else 0.dp,
                            color = if (active) luma.textPrimary else Color.Transparent,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (active) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "已选颜色",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
