package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ai.LocalModelRuntimeState
import com.example.auto.NotificationHelper
import com.example.data.FinanceCatalog
import com.example.data.LedgerEntity
import com.example.data.QuickTemplateEntity
import com.example.firebase.CloudLiveStatus
import com.example.firebase.isFirebaseConfigured
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.LumaTextField
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.sheets.QuickTemplateManagerSheet
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.UpdateCheckUiState
import com.google.firebase.auth.FirebaseUser
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileHubScreen(
    state: FinanceDashboardState,
    localModelState: LocalModelRuntimeState,
    currentUser: FirebaseUser?,
    cloudLiveStatus: CloudLiveStatus,
    isCloudSyncing: Boolean,
    updateCheckState: UpdateCheckUiState,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onPushToCloud: () -> Unit,
    onPullFromCloud: () -> Unit,
    onOpenApiHub: () -> Unit,
    onOpenGestureStudio: () -> Unit,
    onOpenChangelog: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onCreateLedger: (String, Long, String, String) -> Unit,
    onDeleteLedger: (LedgerEntity) -> Unit,
    onSetDarkMode: (Boolean) -> Unit,
    onTogglePrivacyMask: () -> Unit,
    onSetBiometricLock: (Boolean) -> Unit,
    onSetPaydayStartDay: (Int) -> Unit,
    onSetBudgetRolloverEnabled: (Boolean) -> Unit,
    onSaveQuickTemplate: (String, String, Double, String, String, Long, String, String) -> Unit,
    onDeleteQuickTemplate: (QuickTemplateEntity) -> Unit,
    onExecuteQuickTemplate: (QuickTemplateEntity) -> Unit,
    onSetAutoListenSources: (Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onSimulatePaymentNotify: (String, String, Double, String) -> Unit,
    onExportCsv: (Uri) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onRestoreBackup: (Uri) -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    var showCreateLedgerDialog by remember { mutableStateOf(false) }
    var showTemplateManager by remember { mutableStateOf(false) }

    val listenerEnabled = NotificationHelper.isNotificationListenerEnabled(context)
    val batteryUnrestricted = NotificationHelper.isIgnoringBatteryOptimizations(context)

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) onExportCsv(uri) }

    val jsonBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportBackup(uri) }

    val jsonRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onRestoreBackup(uri) }

    val last7Days = remember(state.prefs.recentCheckInDates) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val labelFmt = SimpleDateFormat("E", Locale.CHINA)
        val cal = Calendar.getInstance()
        (6 downTo 0).map { offset ->
            val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val key = fmt.format(c.time)
            Triple(labelFmt.format(c.time).takeLast(1), key in state.prefs.recentCheckInDates, offset == 0)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. Unified Editorial Header
        item {
            LumaScreenHeader(
                eyebrow = "PREFERENCES · v${BuildConfig.VERSION_NAME}",
                title = "设置与偏好"
            )
        }

        // 1. Editorial Matte Obsidian Streak Hero Card
        item {
            LumaAuroraHeroCard(accentPrimary = luma.champagne) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "光羽记账 · 连续记录",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFD4B98C)
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = LumaIcons.LocalFireDepartment,
                                contentDescription = null,
                                tint = Color(0xFFD4B98C),
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "${state.prefs.currentStreak} 天",
                                style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                                color = Color(0xFFF6F5F1)
                            )
                            Text(
                                text = "最高 ${state.prefs.bestStreak} 天 · 累计 ${state.allTransactions.size} 笔",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.68f),
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    last7Days.forEach { (dayChar, checked, isToday) ->
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (checked) Color(0xFFD4B98C) else Color.White.copy(alpha = 0.10f))
                                .border(
                                    width = if (isToday) 1.2.dp else 0.dp,
                                    color = Color(0xFFF6F5F1),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = dayChar,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (checked) Color(0xFF161618) else Color.White.copy(alpha = 0.78f),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // 2. Local-First & Optional Google Cloud Sync Card (only shown when Firebase is bundled)
        if (isFirebaseConfigured(context)) {
            item {
                LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    (if (currentUser != null) luma.incomeGreen else luma.champagne).copy(alpha = 0.14f)
                                ),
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
                                text = if (currentUser != null) "Firebase 云端账本已连接" else "本地优先模式（免登录全功能）",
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
                                    "账单全部保存在本机，内置 Gemini AI 亦免登录可用。登录 Google 可选开启跨设备云同步。"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (currentUser == null) {
                    Button(
                        onClick = onSignInGoogle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("google_sign_in_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = luma.fabContainer,
                            contentColor = luma.fabContent
                        )
                    ) {
                        Text("使用 Google 账号登录并启用云同步")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onPushToCloud,
                            enabled = !isCloudSyncing,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cloud_push_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = luma.fabContainer,
                                contentColor = luma.fabContent
                            )
                        ) {
                            if (isCloudSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = luma.fabContent
                                )
                            } else {
                                Icon(LumaIcons.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("备份到云端")
                            }
                        }
                        OutlinedButton(
                            onClick = onPullFromCloud,
                            enabled = !isCloudSyncing,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cloud_pull_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(LumaIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("从云端恢复")
                        }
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

        // 2.5 Payday Cycle, Budget Rollover & Quick Templates Hub
        item {
            LumaGlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(LumaIcons.CalendarMonth, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(20.dp))
                    Text("发薪日记账周期与效率工具", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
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
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自定义起算日 (1-28日)", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { if (state.prefs.paydayStartDay > 1) onSetPaydayStartDay(state.prefs.paydayStartDay - 1) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("-") }
                        Text(
                            text = "${state.prefs.paydayStartDay} 日",
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            color = luma.textPrimary
                        )
                        OutlinedButton(
                            onClick = { if (state.prefs.paydayStartDay < 28) onSetPaydayStartDay(state.prefs.paydayStartDay + 1) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("+") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("跨周期预算结转", style = MaterialTheme.typography.bodyLarge, color = luma.textPrimary)
                        Text("上周期预算结余或超支自动计入下周期每日可花额度", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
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

        // 3. Hardware Sensor & Custom Gesture Studio Entry
        item {
            val gCfg = state.prefs.gestureConfig
            LumaGlassCard(
                onClick = onOpenGestureStudio,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_gesture_studio_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(luma.champagne.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(LumaIcons.Sensors, contentDescription = null, tint = luma.champagne)
                        }
                        Column {
                            Text("传感器与自定义手势中心", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Text(
                                text = "背部双击：${gCfg.backDoubleTapAction.shortLabel} · 三击：${gCfg.backTripleTapAction.shortLabel} · 屏幕手势${if (gCfg.screenGesturesEnabled) "已开" else "已关"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textSecondary
                            )
                        }
                    }
                    Icon(LumaIcons.ChevronRight, contentDescription = null, tint = luma.textTertiary)
                }
            }
        }

        // 4. AI Engine & API Profile Management Hub Entry
        item {
            LumaGlassCard(
                onClick = onOpenApiHub,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_api_hub_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(luma.sapphire.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(LumaIcons.Memory, contentDescription = null, tint = luma.sapphire)
                        }
                        Column {
                            Text("AI 引擎与 API 方案中心", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Text(
                                text = "内置 Gemini 已激活 · 共 ${state.prefs.apiProfiles.size} 套方案 · 本地模型：${if (localModelState.isReady) localModelState.modelDisplayName else "离线规则就绪"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textSecondary
                            )
                        }
                    }
                    Icon(LumaIcons.ChevronRight, contentDescription = null, tint = luma.textTertiary)
                }
            }
        }

        // 5. Universal Auto-Bookkeeping Notification Listener Center
        item {
            LumaGlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(LumaIcons.NotificationsActive, contentDescription = null, tint = luma.textPrimary, modifier = Modifier.size(20.dp))
                    Text("全平台自动记账与后台保活", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (listenerEnabled) "全平台消费通知监听：运行中" else "全平台消费通知监听：待授权",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (listenerEnabled) luma.incomeGreen else luma.warningAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "覆盖微信、支付宝、云闪付、18+银行/短信、美团、饿了么、淘宝、京东、拼多多、抖音、滴滴等任意消费通知，软件不在前台也能稳定触发。",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(if (listenerEnabled) "管理权限" else "去开启")
                    }
                }

                Spacer(Modifier.height(10.dp))
                // Background Battery Survival Check (zero special permissions — standard system settings intent)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.hairline.copy(alpha = if (luma.isDark) 0.42f else 0.36f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (batteryUnrestricted) "后台稳定保活：已豁免省电限制" else "后台稳定保活：建议设为「无限制」",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (batteryUnrestricted) luma.incomeGreen else luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "防止系统在软件退到后台时休眠监听器，保障全天秒级捕获",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(if (batteryUnrestricted) "查看" else "去放行", style = MaterialTheme.typography.labelSmall)
                    }
                }

                Spacer(Modifier.height(10.dp))
                // Instant Auto-Book + Notification Undo Switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.hairline.copy(alpha = if (luma.isDark) 0.42f else 0.36f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "后台极速直记（支持通知栏一键撤回）",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (state.prefs.autoBookImmediately) {
                                "已开启：监测到消费直接自动入账，误判时点通知栏「误记撤回」秒删"
                            } else {
                                "关闭时为安全确认模式：先弹提醒卡片，点「一键入账」后入账"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Switch(
                        checked = state.prefs.autoBookImmediately,
                        onCheckedChange = { checked ->
                            onSetAutoListenSources(
                                state.prefs.autoListenWeChat,
                                state.prefs.autoListenAlipay,
                                state.prefs.autoListenBank,
                                state.prefs.autoListenAllApps,
                                checked
                            )
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple("微信支付", state.prefs.autoListenWeChat, 0),
                        Triple("支付宝", state.prefs.autoListenAlipay, 1),
                        Triple("银行/云闪付/短信", state.prefs.autoListenBank, 2),
                        Triple("全平台消费（美团/电商/打车等）", state.prefs.autoListenAllApps, 3)
                    ).forEach { (label, checked, idx) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (checked) luma.fabContainer else luma.hairline)
                                .clickable {
                                    onSetAutoListenSources(
                                        if (idx == 0) !checked else state.prefs.autoListenWeChat,
                                        if (idx == 1) !checked else state.prefs.autoListenAlipay,
                                        if (idx == 2) !checked else state.prefs.autoListenBank,
                                        if (idx == 3) !checked else state.prefs.autoListenAllApps,
                                        state.prefs.autoBookImmediately
                                    )
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (checked) luma.fabContent else luma.textSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("全平台通知监测与误记撤回模拟台：", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onSimulatePaymentNotify("微信支付", "星巴克精品拿铁", 38.0, "EXPENSE") },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("模拟微信 ¥38") }
                    OutlinedButton(
                        onClick = { onSimulatePaymentNotify("美团", "午餐外卖订单", 42.5, "EXPENSE") },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("模拟美团 ¥42.5") }
                    OutlinedButton(
                        onClick = { onSimulatePaymentNotify("招商银行", "月度薪酬入账", 8500.0, "INCOME") },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("模拟入账 +¥8500") }
                }
            }
        }

        // 6. Multi-Ledger Management
        item {
            LumaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("多场景独立账本", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                    TextButton(onClick = { showCreateLedgerDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("新建账本")
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.ledgers.forEach { ledger ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.hairline.copy(alpha = 0.45f))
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

        // 8. Appearance, Privacy Security & Local Export/Backup
        item {
            LumaGlassCard {
                Text("外观、隐私安全与本地导出", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(LumaIcons.DarkMode, contentDescription = null, tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                        Text("曜石拉丝暗夜主题", style = MaterialTheme.typography.bodyLarge, color = luma.textPrimary)
                    }
                    Switch(checked = state.prefs.darkMode, onCheckedChange = onSetDarkMode)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(LumaIcons.VisibilityOff, contentDescription = null, tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                        Text("隐藏敏感金额（**** 模式）", style = MaterialTheme.typography.bodyLarge, color = luma.textPrimary)
                    }
                    Switch(checked = state.prefs.privacyMask, onCheckedChange = { onTogglePrivacyMask() })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(LumaIcons.Fingerprint, contentDescription = null, tint = luma.incomeGreen, modifier = Modifier.size(18.dp))
                        Text("指纹 / 面容 / 设备锁保护", style = MaterialTheme.typography.bodyLarge, color = luma.textPrimary)
                    }
                    Switch(checked = state.prefs.biometricLockEnabled, onCheckedChange = onSetBiometricLock)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { csvExportLauncher.launch("光羽记账_${state.monthKey}.csv") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(LumaIcons.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导出CSV")
                    }
                    OutlinedButton(
                        onClick = { jsonBackupLauncher.launch("光羽备份_${state.monthKey}.json") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(LumaIcons.Backup, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("JSON备份")
                    }
                    OutlinedButton(
                        onClick = { jsonRestoreLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(LumaIcons.Restore, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("恢复")
                    }
                }
            }
        }

        // 9. Software Update & Release Notes Card (Both Check Update & Changelog)
        item {
            LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(luma.champagne.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(LumaIcons.SystemUpdate, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(21.dp))
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("版本更新与迭代日志", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                if (updateCheckState is UpdateCheckUiState.UpdateAvailable) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(luma.champagne.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "有新版 ${updateCheckState.release.versionTag}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.champagne,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "光羽记账 v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) · 支持 GitHub Releases 一键下载",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaPrimaryButton(
                        text = "检查更新",
                        icon = LumaIcons.SystemUpdate,
                        onClick = onCheckForUpdate,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("check_update_button")
                    )
                    LumaFrostedButton(
                        text = "更新日志",
                        icon = LumaIcons.HistoryEdu,
                        onClick = onOpenChangelog,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_changelog_button")
                    )
                }
            }
        }
    }

    if (showCreateLedgerDialog) {
        var name by remember { mutableStateOf("") }
        var currency by remember { mutableStateOf("CNY") }
        LumaGlassDialog(
            title = "新建独立账本",
            eyebrow = "MULTI-LEDGER",
            subtitle = "按生活、旅行、家庭或项目独立核算收支",
            icon = Icons.Rounded.Add,
            onDismiss = { showCreateLedgerDialog = false },
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = { showCreateLedgerDialog = false },
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = "创建账本",
                    enabled = name.isNotBlank(),
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreateLedger(name, listOf(0xFF9A7B4F, 0xFF287050, 0xFF3A6B6E, 0xFF495666, 0xFFB84437).random(), "daily", currency)
                            showCreateLedgerDialog = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        ) {
            LumaTextField(
                value = name,
                onValueChange = { name = it },
                label = "账本名称",
                placeholder = "例如：京都旅行 / 家庭共享"
            )
            Text("默认结算币种", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FinanceCatalog.currencies.forEach { c ->
                    LumaGlassChip(
                        text = "${c.symbol} ${c.code}",
                        selected = currency == c.code,
                        onClick = { currency = c.code }
                    )
                }
            }
        }
    }

    if (showTemplateManager) {
        QuickTemplateManagerSheet(
            templates = state.quickTemplates,
            accounts = state.accounts,
            privacyMask = state.prefs.privacyMask,
            onCreateTemplate = onSaveQuickTemplate,
            onDeleteTemplate = onDeleteQuickTemplate,
            onExecuteTemplate = onExecuteQuickTemplate,
            onDismiss = { showTemplateManager = false }
        )
    }
}
