package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import com.example.ui.components.lumaImeBottomPadding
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auto.NotificationCaptureDiagnostics
import com.example.auto.NotificationHelper
import com.example.auto.OemIslandBrand
import com.example.auto.OemLiveIslandAdapter
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState

/**
 * Dedicated Auto-Accounting, Background Survival & Live Capture Diagnostic Center.
 * Replaces cramped grey strip rows with sculpted 2-column status tiles and an
 * AutoAccounting-inspired real-time capture diagnostic feed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoAccountingHubDialog(
    state: FinanceDashboardState,
    onDismiss: () -> Unit,
    onSetAutoListenSources: (Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onSimulatePaymentNotify: (String, String, Double, String) -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val listenerEnabled = remember(context, resumeTick) { NotificationHelper.isNotificationListenerEnabled(context) }
    val accessibilityEnabled = remember(context, resumeTick) { NotificationHelper.isAccessibilityServiceEnabled(context) }
    val batteryUnrestricted = remember(context, resumeTick) { NotificationHelper.isIgnoringBatteryOptimizations(context) }
    val isServiceBound by NotificationCaptureDiagnostics.isServiceBound.collectAsStateWithLifecycle()
    val isA11yBound by NotificationCaptureDiagnostics.isAccessibilityBound.collectAsStateWithLifecycle()
    val keepAliveRunning by com.example.auto.LumaKeepAliveService.isRunning.collectAsStateWithLifecycle()
    var keepAliveEnabled by remember(context, resumeTick) {
        mutableStateOf(com.example.auto.LumaKeepAliveService.isPreferenceEnabled(context))
    }
    val captureEvents by NotificationCaptureDiagnostics.events.collectAsStateWithLifecycle()
    val oemIslandCap = remember(context, resumeTick) { OemLiveIslandAdapter.detectCapability(context) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    BackHandler(onBack = onDismiss)
    LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .lumaImeBottomPadding(),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 52.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    LumaModalHeader(
                        eyebrow = "AUTO ACCOUNTING",
                        title = "全平台自动记账与诊断",
                        subtitle = "通知监听 + 可选无障碍直读支付页 · 20秒跨通道自动去重",
                        onDismiss = onDismiss
                    )
                }

                // 1. Sculpted 2-Column Status Tiles
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StatusActionTile(
                            title = "通知监听服务",
                            statusLabel = when {
                                listenerEnabled && isServiceBound -> "运行中"
                                listenerEnabled -> "已授权"
                                else -> "待开启"
                            },
                            subtitle = "点击前往系统通知使用权开启「文文拾光」",
                            isHealthy = listenerEnabled,
                            icon = LumaIcons.NotificationsActive,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tile_notification_listener"),
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                }
                            }
                        )

                        StatusActionTile(
                            title = "后台电池保活",
                            statusLabel = if (batteryUnrestricted) "已放行" else "建议优化",
                            subtitle = "设为「无限制」防止退到后台被系统休眠",
                            isHealthy = batteryUnrestricted,
                            icon = LumaIcons.Speed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tile_battery_unrestricted"),
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            }
                        )
                    }
                }

                // 1b. Optional Zero-Screenshot Payment-Page Accessibility Capture Tile
                item {
                    StatusActionTile(
                        title = "支付页无障碍直读（可选·免截图）",
                        statusLabel = when {
                            accessibilityEnabled && isA11yBound -> "运行中"
                            accessibilityEnabled -> "已授权"
                            else -> "可选开启"
                        },
                        subtitle = "直接读取微信/支付宝/云闪付/美团/电商支付完成页文本控件，零截屏延迟。严格白名单，绝不读取聊天与密码框，100%本地解析并与通知监听自动去重。",
                        isHealthy = accessibilityEnabled,
                        icon = LumaIcons.AutoAwesome,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tile_accessibility_payment"),
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        }
                    )
                }

                // 1c. Anti-Kill Foreground Keep-Alive & HyperOS AutoStart Guard
                item {
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text("防掉线前台保活守护（静音）", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                Text(
                                    text = "防止 HyperOS/MIUI 清理后台导致无障碍或通知监听断连；配合「自启动 + 省电无限制」效果最佳。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                            Switch(
                                checked = keepAliveRunning || keepAliveEnabled,
                                onCheckedChange = { enabled ->
                                    keepAliveEnabled = enabled
                                    if (enabled) com.example.auto.LumaKeepAliveService.start(context)
                                    else com.example.auto.LumaKeepAliveService.stop(context)
                                },
                                modifier = Modifier.testTag("switch_hub_keep_alive")
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LumaFrostedButton(
                                text = "HyperOS 自启动",
                                horizontalPadding = 8.dp,
                                onClick = { com.example.auto.LumaKeepAliveService.openOemAutoStartSettings(context) },
                                modifier = Modifier.weight(1f)
                            )
                            LumaFrostedButton(
                                text = "重连通知监听",
                                horizontalPadding = 8.dp,
                                onClick = {
                                    com.example.auto.LumaKeepAliveService.rebindNotificationListener(context)
                                    android.widget.Toast.makeText(context, "已请求系统重新绑定通知监听服务", android.widget.Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 1d. Multi-OEM Dynamic Island / Fluid Cloud / Atomic Island / Magic Capsule / Flyme Live Card
                item {
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "多厂商灵动岛 / 实况胶囊适配",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = luma.textPrimary
                                )
                                Text(
                                    text = "当前设备：${oemIslandCap.brand.displayName} · ${oemIslandCap.romVersionHint}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        (if (oemIslandCap.hasNativeSystemProtocol) luma.incomeGreen else luma.champagne)
                                            .copy(alpha = 0.14f)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = oemIslandCap.badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (oemIslandCap.hasNativeSystemProtocol) luma.incomeGreen else luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = oemIslandCap.protocolSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = oemIslandCap.setupHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textTertiary
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                OemIslandBrand.XIAOMI_HYPEROS,
                                OemIslandBrand.OPPO_COLOROS,
                                OemIslandBrand.VIVO_ORIGINOS,
                                OemIslandBrand.HONOR_MAGICOS,
                                OemIslandBrand.MEIZU_FLYME,
                                OemIslandBrand.ANDROID_16_GENERIC
                            ).forEach { b ->
                                val isCurrent = oemIslandCap.brand == b
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(
                                            if (isCurrent) luma.fabContainer else luma.subtleFill
                                        )
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (isCurrent) "● ${b.shortChipLabel}" else b.shortChipLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) luma.fabContent else luma.textSecondary,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LumaFrostedButton(
                                text = "测试本机灵动岛",
                                horizontalPadding = 8.dp,
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    val sent = NotificationHelper.showRealSuperIslandScenarioDemo(context, 0)
                                    val msg = if (sent) {
                                        "已推送「${oemIslandCap.brand.islandName}」实况演示"
                                    } else {
                                        "请先授予通知权限后再测试灵动岛"
                                    }
                                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_test_oem_live_island")
                            )
                            LumaFrostedButton(
                                text = "预算进度胶囊演示",
                                horizontalPadding = 8.dp,
                                onClick = {
                                    val sent = NotificationHelper.showRealSuperIslandScenarioDemo(context, 3)
                                    val msg = if (sent) {
                                        "已推送预算进度实况胶囊"
                                    } else {
                                        "请先授予通知权限"
                                    }
                                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_test_oem_budget_island")
                            )
                        }
                    }
                }

                // 2. Booking Mode Segmented Control
                item {
                    LumaGlassCard {
                        Text("捕获后入账方式", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Spacer(Modifier.height(6.dp))
                        LumaSegmentedControl(
                            items = listOf("待审队列（推荐）", "极速直记 + 一键撤回"),
                            selectedIndex = if (state.prefs.autoBookImmediately) 1 else 0,
                            onSelect = { idx ->
                                onSetAutoListenSources(
                                    state.prefs.autoListenWeChat,
                                    state.prefs.autoListenAlipay,
                                    state.prefs.autoListenBank,
                                    state.prefs.autoListenAllApps,
                                    idx == 1
                                )
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (state.prefs.autoBookImmediately) {
                                "监测到支付通知将立即自动入账，并在系统通知栏保留「误记撤回」按钮，误判可一键秒删恢复余额。"
                            } else {
                                "监测到支付通知会进入首页顶部待审核队列，同时在通知栏弹出「一键入账 / 忽略」，零误记更安心。"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                }

                // 3. Monitored Platforms Filter
                item {
                    LumaGlassCard {
                        Text("监听消费平台范围", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("微信支付", state.prefs.autoListenWeChat, 0),
                                Triple("支付宝 / 花呗", state.prefs.autoListenAlipay, 1),
                                Triple("银行 / 云闪付 / 短信", state.prefs.autoListenBank, 2),
                                Triple("美团 / 电商 / 打车等全平台", state.prefs.autoListenAllApps, 3)
                            ).forEach { (label, checked, idx) ->
                                Box(
                                    modifier = Modifier
                                        .lumaTactilePress(
                                            onClick = {
                                                onSetAutoListenSources(
                                                    if (idx == 0) !checked else state.prefs.autoListenWeChat,
                                                    if (idx == 1) !checked else state.prefs.autoListenAlipay,
                                                    if (idx == 2) !checked else state.prefs.autoListenBank,
                                                    if (idx == 3) !checked else state.prefs.autoListenAllApps,
                                                    state.prefs.autoBookImmediately
                                                )
                                            }
                                        )
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (checked) luma.fabContainer else luma.subtleFill)
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = if (checked) "✓ $label" else label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (checked) luma.fabContent else luma.textSecondary,
                                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Live Notification Capture Diagnostics (AutoAccounting-inspired)
                item {
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("实时通知捕获诊断台", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background((if (isServiceBound) luma.incomeGreen else luma.warningAmber).copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isServiceBound) "监听通道在线" else "等待系统绑定",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isServiceBound) luma.incomeGreen else luma.warningAmber,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "为何偶发漏记？微信/支付宝若开启了「隐藏通知消息详情」（仅显示「收到1条消息」），系统不会把金额传给记账软件。请务必在微信「设置 → 消息通知」中开启「通知显示消息详情」。",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))

                        if (captureEvents.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(luma.subtleFill)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "暂无近期捕获记录。发生真实消费或点击下方模拟按钮后，这里会实时显示解析过程与命中原因。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textTertiary
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                captureEvents.forEachIndexed { idx, ev ->
                                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(if (ev.matched) luma.incomeGreen else luma.warningAmber)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${ev.timeLabel} · ${ev.sourcePkg} · ${ev.outcome}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (ev.matched) luma.incomeGreen else luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = ev.snippet,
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
                    }
                }

                // 5. Simulation Bench + Desktop Widget Tip
                item {
                    LumaGlassCard {
                        Text("一键测试通知监测与撤回", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LumaFrostedButton(
                                text = "微信 ¥38",
                                horizontalPadding = 8.dp,
                                onClick = { onSimulatePaymentNotify("微信支付", "星巴克精品拿铁", 38.0, "EXPENSE") },
                                modifier = Modifier.weight(1f)
                            )
                            LumaFrostedButton(
                                text = "美团 ¥42.5",
                                horizontalPadding = 8.dp,
                                onClick = { onSimulatePaymentNotify("美团", "午餐外卖订单", 42.5, "EXPENSE") },
                                modifier = Modifier.weight(1f)
                            )
                            LumaFrostedButton(
                                text = "入账 +¥8500",
                                horizontalPadding = 8.dp,
                                onClick = { onSimulatePaymentNotify("招商银行", "月度薪酬入账", 8500.0, "INCOME") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "效率技巧：长按手机桌面可添加「文文拾光桌面小组件」，实时预览本周期收支并 1 键直达记账、AI 速记与全局手势画板。",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textTertiary
                        )
                    }
                }
            }
        }
    }

@Composable
private fun StatusActionTile(
    title: String,
    statusLabel: String,
    subtitle: String,
    isHealthy: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    val accent = if (isHealthy) luma.incomeGreen else luma.warningAmber
    LumaGlassCard(
        cornerRadius = 20.dp,
        contentPadding = 14.dp,
        onClick = onClick,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = luma.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
