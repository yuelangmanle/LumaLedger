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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.lumaElasticEntrance
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.UpdateCheckUiState
import com.google.firebase.auth.FirebaseUser
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Calm, Apple-Settings-style 4-Zone Profile & Preferences Hub.
 * Consolidates dense controls into dedicated glass centers so the screen breathes effortlessly.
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
    vaultLocationDesc: String = "",
    isMigratingMediaVault: Boolean = false,
    onChangeVaultTreeUri: (Uri?) -> Unit = {},
    onOpenFileManager: () -> Unit = {}
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val listenerEnabled = NotificationHelper.isNotificationListenerEnabled(context)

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

        // Zone 1: Matte Obsidian Streak Hero Card
        item {
            LumaAuroraHeroCard(
                accentPrimary = luma.champagne,
                modifier = Modifier.lumaElasticEntrance(index = 0)
            ) {
                Column {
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
                        Text(
                            text = "最高 ${state.prefs.bestStreak} 天 · 累计 ${state.allTransactions.size} 笔",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.68f),
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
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

        // Zone 2: Clean Grouped Core Centers (Apple Settings-style)
        item {
            val gCfg = state.prefs.gestureConfig
            LumaGlassCard(
                contentPadding = 6.dp,
                modifier = Modifier.lumaElasticEntrance(index = 1)
            ) {
                val pool = state.prefs.cloudModelPool
                HubNavigationRow(
                    icon = LumaIcons.Memory,
                    iconTint = luma.sapphire,
                    title = "智能引擎与云端配置",
                    subtitle = buildString {
                        append("0ms 轻引擎 + PP-OCRv5 · ${state.prefs.apiProfiles.size} 套云端方案")
                        if (pool.enabled && pool.routeIds.isNotEmpty()) {
                            append(" · ${pool.strategy.label}池(${pool.routeIds.size})")
                        }
                        if (localModelState.isReady) {
                            append(" · 端侧 ${localModelState.modelDisplayName}")
                        }
                    },
                    badgeText = if (pool.enabled && pool.routeIds.isNotEmpty()) "多模型池" else "轻引擎",
                    badgeColor = if (pool.enabled && pool.routeIds.isNotEmpty()) luma.champagne else luma.sapphire,
                    onClick = onOpenApiHub,
                    modifier = Modifier.testTag("open_api_hub_card")
                )

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 12.dp),
                    thickness = 0.5.dp,
                    color = luma.hairline
                )

                val enabledRuleCount = remember(state.prefs.customRules) { state.prefs.customRules.count { it.enabled } }
                HubNavigationRow(
                    icon = LumaIcons.Speed,
                    iconTint = luma.incomeGreen,
                    title = "本地规则工坊与自学习记忆",
                    subtitle = "已启用 $enabledRuleCount 条零延迟规则 · ${state.prefs.learnedRules.size} 条自学习记忆 · 实时测试沙盒",
                    badgeText = "0ms",
                    badgeColor = luma.incomeGreen,
                    onClick = onOpenRuleStudio,
                    modifier = Modifier.testTag("open_rule_studio_card")
                )

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 12.dp),
                    thickness = 0.5.dp,
                    color = luma.hairline
                )

                val a11yEnabled = remember(context) { NotificationHelper.isAccessibilityServiceEnabled(context) }
                val autoAnyActive = listenerEnabled || a11yEnabled
                HubNavigationRow(
                    icon = LumaIcons.NotificationsActive,
                    iconTint = if (autoAnyActive) luma.incomeGreen else luma.warningAmber,
                    title = "全平台自动记账与无障碍直读",
                    subtitle = buildString {
                        append(if (state.prefs.autoBookImmediately) "极速直记（可撤回）" else "待审确认模式")
                        append(" · 通知")
                        append(if (listenerEnabled) "已开" else "未开")
                        append(" · 支付页无障碍")
                        append(if (a11yEnabled) "已开" else "可选")
                    },
                    badgeText = if (autoAnyActive) "运行中" else "待开启",
                    badgeColor = if (autoAnyActive) luma.incomeGreen else luma.warningAmber,
                    onClick = onOpenAutoAccountingHub,
                    modifier = Modifier.testTag("open_auto_accounting_card")
                )

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 12.dp),
                    thickness = 0.5.dp,
                    color = luma.hairline
                )

                val islandCap = remember(context) { NotificationHelper.detectHyperOsIslandCapability(context) }
                HubNavigationRow(
                    icon = LumaIcons.Gesture,
                    iconTint = luma.champagne,
                    title = "多厂商灵动岛、保活与跨应用补记",
                    subtitle = "小米/OPPO/vivo/荣耀/魅族实况胶囊 · 余额校准与音量键补记 · 游戏屏蔽${if (gCfg.smartBlockGamesAndVideo) "已开" else "已关"}",
                    badgeText = islandCap.badgeLabel,
                    badgeColor = if (islandCap.canRenderSuperIsland) luma.incomeGreen else luma.champagne,
                    onClick = onOpenGestureStudio,
                    modifier = Modifier.testTag("open_gesture_studio_card")
                )

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 12.dp),
                    thickness = 0.5.dp,
                    color = luma.hairline
                )

                HubNavigationRow(
                    icon = LumaIcons.Sync,
                    iconTint = luma.sapphire,
                    title = "双机近场同步与去重互传",
                    subtitle = "应用内 NFC 碰一碰 · 扫码/口令 · 信任设备防误触 · 自动兜底",
                    badgeText = "碰一碰",
                    badgeColor = luma.sapphire,
                    onClick = onOpenDualPhoneSync,
                    modifier = Modifier.testTag("open_dual_phone_sync_card")
                )

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 12.dp),
                    thickness = 0.5.dp,
                    color = luma.hairline
                )

                HubNavigationRow(
                    icon = LumaIcons.CloudUpload,
                    iconTint = if (apiSyncConfig.hasE2eeEnabled) luma.incomeGreen else luma.sapphire,
                    title = "API 云端同步与端到端加密",
                    subtitle = when {
                        apiSyncConfig.isConfigured && apiSyncConfig.hasE2eeEnabled ->
                            "${apiSyncConfig.protocol.label} · AES-256-GCM 零知识加密 · ${apiSyncConfig.lastSyncSummary.ifBlank { "就绪" }}"
                        apiSyncConfig.isConfigured ->
                            "${apiSyncConfig.protocol.label} · Keystore 加密凭证 · ${apiSyncConfig.lastSyncSummary.ifBlank { "就绪" }}"
                        else ->
                            "自定义 REST API / WebDAV 双向去重同步 · HTTPS + HMAC + E2EE"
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

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 12.dp),
                    thickness = 0.5.dp,
                    color = luma.hairline
                )

                HubNavigationRow(
                    icon = LumaIcons.CalendarMonth,
                    iconTint = luma.champagne,
                    title = "账本周期、模板与云同步",
                    subtitle = "每月 ${state.prefs.paydayStartDay} 日起算 · ${state.ledgers.size} 个账本 · ${state.quickTemplates.size} 个速记模板" +
                        if (currentUser != null) " · 云端已连" else "",
                    badgeText = null,
                    badgeColor = luma.incomeGreen,
                    onClick = onOpenLedgerPreferences,
                    modifier = Modifier.testTag("open_ledger_prefs_card")
                )
            }
        }

        // Zone 3: Appearance, Privacy Security & Local Backup
        item {
            LumaGlassCard(modifier = Modifier.lumaElasticEntrance(index = 2)) {
                Text("外观、隐私与本地备份", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                Spacer(Modifier.height(10.dp))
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
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LumaFrostedButton(
                        text = "导出CSV",
                        icon = LumaIcons.Download,
                        horizontalPadding = 10.dp,
                        onClick = { csvExportLauncher.launch("文文拾光_${state.monthKey}.csv") },
                        modifier = Modifier.weight(1f)
                    )
                    LumaFrostedButton(
                        text = "JSON备份",
                        icon = LumaIcons.Backup,
                        horizontalPadding = 10.dp,
                        onClick = { jsonBackupLauncher.launch("文文拾光备份_${state.monthKey}.json") },
                        modifier = Modifier.weight(1f)
                    )
                    LumaFrostedButton(
                        text = "恢复",
                        icon = LumaIcons.Restore,
                        horizontalPadding = 10.dp,
                        onClick = { jsonRestoreLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(luma.incomeGreen.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.FolderShield,
                            contentDescription = null,
                            tint = luma.incomeGreen,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "独立记忆媒体库存储位置",
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = vaultLocationDesc.ifBlank { "应用独立隔离库（内置 .nomedia 防相册/微信重复）" },
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaFrostedButton(
                        text = if (isMigratingMediaVault) "迁移中…" else "更换外部目录",
                        icon = LumaIcons.FolderShield,
                        enabled = !isMigratingMediaVault,
                        onClick = { vaultTreeLauncher.launch(null) },
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("change_media_vault_dir_btn")
                    )
                    if (state.prefs.mediaVaultTreeUri.isNotBlank()) {
                        LumaFrostedButton(
                            text = "恢复内置库",
                            enabled = !isMigratingMediaVault,
                            tint = luma.textSecondary,
                            onClick = { onChangeVaultTreeUri(null) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val mediaCount = remember(state.allTransactions) {
                    state.allTransactions.sumOf { tx ->
                        if (tx.mediaAttachmentsJson.isBlank()) 0 else tx.parsedMediaAttachments.size
                    }
                }
                LumaPrimaryButton(
                    text = if (mediaCount > 0) "打开记忆媒体文件管理（$mediaCount 份）" else "打开记忆媒体文件管理",
                    icon = LumaIcons.PhotoLibrary,
                    onClick = onOpenFileManager,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_media_file_manager_btn")
                )
            }
        }

        // Zone 4: Version Update & Changelog
        item {
            LumaGlassCard(modifier = Modifier.fillMaxWidth().lumaElasticEntrance(index = 3)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        luma.champagne.copy(alpha = if (luma.isDark) 0.28f else 0.22f),
                                        luma.champagne.copy(alpha = if (luma.isDark) 0.14f else 0.09f)
                                    )
                                )
                            )
                            .border(
                                width = 0.9.dp,
                                brush = Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = if (luma.isDark) 0.24f else 0.72f),
                                        luma.champagne.copy(alpha = 0.24f)
                                    )
                                ),
                                shape = RoundedCornerShape(13.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(LumaIcons.SystemUpdate, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(20.dp))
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
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            iconTint.copy(alpha = if (luma.isDark) 0.26f else 0.20f),
                            iconTint.copy(alpha = if (luma.isDark) 0.13f else 0.08f)
                        )
                    )
                )
                .border(
                    width = 0.9.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (luma.isDark) 0.22f else 0.72f),
                            iconTint.copy(alpha = 0.22f)
                        )
                    ),
                    shape = RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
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
