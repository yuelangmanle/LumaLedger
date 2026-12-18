package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ai.LocalModelRuntimeState
import com.example.auto.NotificationHelper
import com.example.ui.components.EncryptedBackupDialog
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.MonthlyPdfExportDialog
import com.example.ui.components.WidgetPinGuideDialog
import com.example.ui.components.lumaElasticEntrance
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.UpdateCheckUiState
import com.google.firebase.auth.FirebaseUser
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Calm, decluttered Bento + Grouped Settings Hub (v6.0.0).
 * Surfaces the 4 most-used tools in a tactile 2x2 Bento Grid, puts 1-tap Widget pinning in the Hero,
 * and organizes deep capabilities into two clean, scannable sections.
 */
@Composable
fun ProfileHubScreen(
    state: FinanceDashboardState,
    localModelState: LocalModelRuntimeState,
    currentUser: FirebaseUser?,
    updateCheckState: UpdateCheckUiState,
    onOpenApiHub: () -> Unit,
    onOpenRuleStudio: () -> Unit = {},
    onOpenAutoAccountingHub: () -> Unit,
    onOpenGestureStudio: () -> Unit,
    onOpenDualPhoneSync: () -> Unit = {},
    apiSyncConfig: com.example.sync.ApiSyncConfig = com.example.sync.ApiSyncConfig(),
    onOpenApiSync: () -> Unit = {},
    onOpenLedgerPreferences: () -> Unit,
    onOpenChangelog: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onSetDarkMode: (Boolean) -> Unit,
    onTogglePrivacyMask: () -> Unit,
    onSetBiometricLock: (Boolean) -> Unit,
    onExportCsv: (Uri) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onRestoreBackup: (Uri) -> Unit,
    onExportEncryptedBackup: (Uri, String, Boolean) -> Unit = { _, _, _ -> },
    onRestoreEncryptedBackup: (Uri, String) -> Unit = { _, _ -> },
    onExportMonthlyPdf: (Uri, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onGeneratePdfPreview: suspend (Boolean, Boolean) -> Result<Pair<File, Int>> = { _, _ -> Result.failure(IllegalStateException("未配置预览")) },
    onShowMessage: (String, Boolean) -> Unit = { _, _ -> },
    vaultLocationDesc: String = "",
    isMigratingMediaVault: Boolean = false,
    onChangeVaultTreeUri: (Uri?) -> Unit = {},
    onOpenFileManager: () -> Unit = {}
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val listenerEnabled = NotificationHelper.isNotificationListenerEnabled(context)

    var showEncryptedBackupDialog by remember { mutableStateOf(false) }
    var showPdfExportDialog by remember { mutableStateOf(false) }
    var showWidgetPinDialog by remember { mutableStateOf(false) }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) onExportCsv(uri) }

    val jsonBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportBackup(uri) }

    val jsonRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onRestoreBackup(uri) }

    val vaultTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) onChangeVaultTreeUri(uri) }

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

    val mediaCount = remember(state.allTransactions) {
        state.allTransactions.sumOf { tx ->
            if (tx.mediaAttachmentsJson.isBlank()) 0 else tx.parsedMediaAttachments.size
        }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = navBottomPadding + 132.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. Unified Editorial Header
        item {
            LumaScreenHeader(
                eyebrow = "PREFERENCES · v${BuildConfig.VERSION_NAME}",
                title = "设置与偏好"
            )
        }

        // Zone 1: Matte Obsidian Streak Hero Card + 1-Tap Home Screen Widget Pin
        item {
            LumaAuroraHeroCard(
                accentPrimary = luma.champagne,
                modifier = Modifier.lumaElasticEntrance(index = 0)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "文文拾光 · 连续记录",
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
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "最高 ${state.prefs.bestStreak} 天 · 累计 ${state.allTransactions.size} 笔",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.68f)
                        )
                    }

                    // 1-tap Desktop Widget Pin pill
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .border(0.8.dp, Color(0xFFD4B98C).copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .clickable { showWidgetPinDialog = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("pin_home_widget_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = LumaIcons.Smartphone,
                                contentDescription = "添加桌面小组件",
                                tint = Color(0xFFD4B98C),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "桌面小组件",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFF6F5F1),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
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

        // Zone 2: 2x2 High-Frequency Bento Quick Tiles
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.lumaElasticEntrance(index = 1)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickBentoTile(
                        icon = LumaIcons.PhotoLibrary,
                        iconTint = luma.champagne,
                        title = "拾光媒体库",
                        subtitle = if (mediaCount > 0) "$mediaCount 份影像与录音" else "独立加密舱管理",
                        onClick = onOpenFileManager,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_media_file_manager_btn")
                    )
                    QuickBentoTile(
                        icon = LumaIcons.Sync,
                        iconTint = luma.sapphire,
                        title = "双机近场互传",
                        subtitle = "NFC / 局域网影音同步",
                        onClick = onOpenDualPhoneSync,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_dual_phone_sync_card")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickBentoTile(
                        icon = LumaIcons.Lock,
                        iconTint = luma.incomeGreen,
                        title = "加密全量备份",
                        subtitle = "AES-256 含随笔媒体",
                        onClick = { showEncryptedBackupDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_encrypted_backup_tile")
                    )
                    QuickBentoTile(
                        icon = LumaIcons.Article,
                        iconTint = luma.expenseCoral,
                        title = "PDF 财务账单",
                        subtitle = "月报/年报 · 图文预览",
                        onClick = { showPdfExportDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_pdf_export_tile")
                    )
                }
            }
        }

        // Zone 3: Group A — Smart Accounting & Automation
        item {
            val gCfg = state.prefs.gestureConfig
            val pool = state.prefs.cloudModelPool
            val enabledRuleCount = remember(state.prefs.customRules) { state.prefs.customRules.count { it.enabled } }
            val a11yEnabled = remember(context) { NotificationHelper.isAccessibilityServiceEnabled(context) }
            val autoAnyActive = listenerEnabled || a11yEnabled
            val islandCap = remember(context) { NotificationHelper.detectHyperOsIslandCapability(context) }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsGroupCaption("智能记账与自动化")
                LumaGlassCard(
                    contentPadding = 6.dp,
                    modifier = Modifier.lumaElasticEntrance(index = 2)
                ) {
                    HubNavigationRow(
                        icon = LumaIcons.Memory,
                        iconTint = luma.sapphire,
                        title = "智能引擎与云端模型",
                        subtitle = if (localModelState.isReady) {
                            "${state.prefs.apiProfiles.size} 套云端方案 · 端侧 ${localModelState.modelDisplayName}"
                        } else {
                            "0ms 轻引擎 + PP-OCRv5 · ${state.prefs.apiProfiles.size} 套云端方案"
                        },
                        badgeText = if (pool.enabled && pool.routeIds.isNotEmpty()) "多模型池" else "轻引擎",
                        badgeColor = if (pool.enabled && pool.routeIds.isNotEmpty()) luma.champagne else luma.sapphire,
                        onClick = onOpenApiHub,
                        modifier = Modifier.testTag("open_api_hub_card")
                    )
                    SettingsRowDivider()
                    HubNavigationRow(
                        icon = LumaIcons.Speed,
                        iconTint = luma.incomeGreen,
                        title = "本地规则与自学习记忆",
                        subtitle = "$enabledRuleCount 条规则 · ${state.prefs.learnedRules.size} 条自学习记忆",
                        badgeText = "0ms",
                        badgeColor = luma.incomeGreen,
                        onClick = onOpenRuleStudio,
                        modifier = Modifier.testTag("open_rule_studio_card")
                    )
                    SettingsRowDivider()
                    HubNavigationRow(
                        icon = LumaIcons.NotificationsActive,
                        iconTint = if (autoAnyActive) luma.incomeGreen else luma.warningAmber,
                        title = "全平台自动记账与无障碍",
                        subtitle = "${if (state.prefs.autoBookImmediately) "极速直记" else "待审确认"} · 通知${if (listenerEnabled) "已开" else "未开"} · 无障碍${if (a11yEnabled) "已开" else "可选"}",
                        badgeText = if (autoAnyActive) "运行中" else "待开启",
                        badgeColor = if (autoAnyActive) luma.incomeGreen else luma.warningAmber,
                        onClick = onOpenAutoAccountingHub,
                        modifier = Modifier.testTag("open_auto_accounting_card")
                    )
                    SettingsRowDivider()
                    HubNavigationRow(
                        icon = LumaIcons.Gesture,
                        iconTint = luma.champagne,
                        title = "灵动岛与保活",
                        subtitle = "跨应用补记 · 余额校准 · 游戏屏蔽${if (gCfg.smartBlockGamesAndVideo) "已开" else "已关"}",
                        badgeText = if (islandCap.canRenderSuperIsland) "超级岛已放行" else islandCap.badgeLabel,
                        badgeColor = if (islandCap.canRenderSuperIsland) luma.incomeGreen else luma.champagne,
                        onClick = onOpenGestureStudio,
                        modifier = Modifier.testTag("open_gesture_studio_card")
                    )
                }
            }
        }

        // Zone 4: Group B — Cloud Sync, Ledger & Storage
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsGroupCaption("云同步、账本与本地存储")
                LumaGlassCard(
                    contentPadding = 6.dp,
                    modifier = Modifier.lumaElasticEntrance(index = 3)
                ) {
                    HubNavigationRow(
                        icon = LumaIcons.CloudUpload,
                        iconTint = if (apiSyncConfig.hasE2eeEnabled) luma.incomeGreen else luma.sapphire,
                        title = "API / WebDAV 云端同步",
                        subtitle = when {
                            apiSyncConfig.isConfigured && apiSyncConfig.hasE2eeEnabled ->
                                "${apiSyncConfig.protocol.label} · 零知识加密 · ${apiSyncConfig.lastSyncSummary.ifBlank { "就绪" }}"
                            apiSyncConfig.isConfigured ->
                                "${apiSyncConfig.protocol.label} · ${apiSyncConfig.lastSyncSummary.ifBlank { "就绪" }}"
                            else -> "自定义 REST API / WebDAV 双向去重同步"
                        },
                        badgeText = when {
                            apiSyncConfig.isConfigured && apiSyncConfig.hasE2eeEnabled -> "E2EE"
                            apiSyncConfig.isConfigured -> "已配置"
                            else -> "API"
                        },
                        badgeColor = if (apiSyncConfig.hasE2eeEnabled) luma.incomeGreen else luma.sapphire,
                        onClick = onOpenApiSync,
                        modifier = Modifier.testTag("open_api_sync_card")
                    )
                    SettingsRowDivider()
                    HubNavigationRow(
                        icon = LumaIcons.CalendarMonth,
                        iconTint = luma.champagne,
                        title = "账本周期、模板与云端账号",
                        subtitle = "每月 ${state.prefs.paydayStartDay} 日起算 · ${state.ledgers.size} 个账本 · ${state.quickTemplates.size} 个模板" +
                            if (currentUser != null) " · 云端已连" else "",
                        badgeText = null,
                        badgeColor = luma.incomeGreen,
                        onClick = onOpenLedgerPreferences,
                        modifier = Modifier.testTag("open_ledger_prefs_card")
                    )
                    SettingsRowDivider()
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = LumaIcons.FolderShield,
                                contentDescription = null,
                                tint = luma.incomeGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = vaultLocationDesc.ifBlank { "媒体库：应用独立加密舱（.nomedia 隔离）" },
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                LumaFrostedButton(
                                    text = if (isMigratingMediaVault) "迁移中…" else "更换媒体目录",
                                    icon = LumaIcons.FolderShield,
                                    horizontalPadding = 12.dp,
                                    enabled = !isMigratingMediaVault,
                                    onClick = { vaultTreeLauncher.launch(null) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("change_media_vault_dir_btn")
                                )
                                LumaFrostedButton(
                                    text = "导出 CSV",
                                    icon = LumaIcons.Download,
                                    horizontalPadding = 12.dp,
                                    onClick = { csvExportLauncher.launch("文文拾光_${state.monthKey}.csv") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                LumaFrostedButton(
                                    text = "导出 JSON",
                                    icon = LumaIcons.Backup,
                                    horizontalPadding = 12.dp,
                                    onClick = { jsonBackupLauncher.launch("文文拾光备份_${state.monthKey}.json") },
                                    modifier = Modifier.weight(1f)
                                )
                                LumaFrostedButton(
                                    text = "导入恢复",
                                    icon = LumaIcons.Restore,
                                    horizontalPadding = 12.dp,
                                    onClick = { jsonRestoreLauncher.launch(arrayOf("application/json", "*/*")) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (state.prefs.mediaVaultTreeUri.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            LumaFrostedButton(
                                text = "切回内置加密舱",
                                enabled = !isMigratingMediaVault,
                                tint = luma.textSecondary,
                                onClick = { onChangeVaultTreeUri(null) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Zone 5: Appearance, Privacy & Version
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsGroupCaption("外观、安全与版本")
                LumaGlassCard(modifier = Modifier.lumaElasticEntrance(index = 4)) {
                    PreferenceSwitchRow(
                        icon = LumaIcons.DarkMode,
                        iconTint = luma.textSecondary,
                        label = "曜石拉丝暗夜主题",
                        checked = state.prefs.darkMode,
                        onCheckedChange = onSetDarkMode
                    )
                    PreferenceSwitchRow(
                        icon = LumaIcons.VisibilityOff,
                        iconTint = luma.textSecondary,
                        label = "隐藏敏感金额（**** 模式）",
                        checked = state.prefs.privacyMask,
                        onCheckedChange = { onTogglePrivacyMask() }
                    )
                    PreferenceSwitchRow(
                        icon = LumaIcons.Fingerprint,
                        iconTint = luma.incomeGreen,
                        label = "指纹 / 面容 / 设备锁保护",
                        checked = state.prefs.biometricLockEnabled,
                        onCheckedChange = onSetBiometricLock
                    )
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.champagne.copy(alpha = if (luma.isDark) 0.24f else 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(LumaIcons.SystemUpdate, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(19.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("文文拾光 v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                if (updateCheckState is UpdateCheckUiState.UpdateAvailable) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(luma.champagne.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "新版本 ${updateCheckState.release.versionTag}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.champagne,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "Build ${BuildConfig.VERSION_CODE} · 本地优先 · 开源透明",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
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
                                .testTag("open_changelog_card")
                        )
                    }
                }
            }
        }
    }

    if (showEncryptedBackupDialog) {
        EncryptedBackupDialog(
            monthKey = state.monthKey,
            mediaCount = mediaCount,
            onExportEncryptedBackup = onExportEncryptedBackup,
            onRestoreEncryptedBackup = onRestoreEncryptedBackup,
            onDismiss = { showEncryptedBackupDialog = false }
        )
    }

    if (showPdfExportDialog) {
        MonthlyPdfExportDialog(
            state = state,
            onExportPdf = onExportMonthlyPdf,
            onGeneratePreviewPdf = onGeneratePdfPreview,
            onShowMessage = onShowMessage,
            onDismiss = { showPdfExportDialog = false }
        )
    }

    if (showWidgetPinDialog) {
        WidgetPinGuideDialog(
            state = state,
            onShowMessage = onShowMessage,
            onDismiss = { showWidgetPinDialog = false }
        )
    }
}

@Composable
private fun SettingsGroupCaption(label: String) {
    val luma = LocalLumaColors.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = luma.textSecondary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun SettingsRowDivider() {
    val luma = LocalLumaColors.current
    HorizontalDivider(
        modifier = Modifier.padding(start = 62.dp, end = 12.dp),
        thickness = 0.5.dp,
        color = luma.hairline
    )
}

@Composable
private fun QuickBentoTile(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    LumaGlassCard(
        contentPadding = 12.dp,
        modifier = modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.97f)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = if (luma.isDark) 0.22f else 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = luma.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HubNavigationRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    badgeText: String?,
    badgeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .lumaTactilePress(interactionSource, pressedScale = 0.985f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            iconTint.copy(alpha = if (luma.isDark) 0.25f else 0.18f),
                            iconTint.copy(alpha = if (luma.isDark) 0.12f else 0.07f)
                        )
                    )
                )
                .border(
                    width = 0.8.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (luma.isDark) 0.20f else 0.70f),
                            iconTint.copy(alpha = 0.20f)
                        )
                    ),
                    shape = RoundedCornerShape(11.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!badgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(LumaIcons.ChevronRight, contentDescription = null, tint = luma.textTertiary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun PreferenceSwitchRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val luma = LocalLumaColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = luma.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
