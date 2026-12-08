package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import com.example.auto.CornerHotzoneMode
import com.example.auto.CustomGestureConfig
import com.example.auto.EdgeSide
import com.example.auto.GestureAction
import com.example.auto.GestureAppShield
import com.example.auto.GestureCaptureResultMode
import com.example.auto.GestureTrigger
import com.example.auto.VolumeKeyTriggerMode
import com.example.ui.components.LumaCompactGlassActionPill
import com.example.ui.components.LumaGlassOptionPickerDialog
import com.example.ui.components.LumaPickerOption
import com.example.auto.NotificationCaptureDiagnostics
import com.example.auto.NotificationHelper
import com.example.auto.ScreenStrokeRecognizer
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaFrostedCloseButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaTextField
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import kotlin.math.abs

/**
 * Scroll-locked global two-finger vertical swipe detector.
 *
 * - Single-finger scrolling and HorizontalPager swipes pass through 100% untouched.
 * - The instant 2+ fingers touch the screen, `twoFingerLock` engages and consumes ALL pointer
 *   events in `PointerEventPass.Initial` until all fingers lift, guaranteeing the underlying
 *   `LazyColumn` and `HorizontalPager` NEVER scroll or jitter during a two-finger gesture.
 */
fun Modifier.lumaTwoFingerSwipeGesture(
    enabled: Boolean,
    onSwipeDown: () -> Unit,
    onSwipeUp: () -> Unit
): Modifier = if (!enabled) this else this.pointerInput(enabled) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var startAvgY: Float? = null
        var startAvgX: Float? = null
        var twoFingerLock = false
        var fired = false

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break

            if (pressed.size >= 2) {
                twoFingerLock = true
            }

            if (twoFingerLock) {
                // Consume all changes so LazyColumn / HorizontalPager stay completely frozen
                event.changes.forEach { it.consume() }

                if (!fired && pressed.size == 2) {
                    val avgY = (pressed[0].position.y + pressed[1].position.y) / 2f
                    val avgX = (pressed[0].position.x + pressed[1].position.x) / 2f
                    if (startAvgY == null || startAvgX == null) {
                        startAvgY = avgY
                        startAvgX = avgX
                    } else {
                        val deltaY = avgY - startAvgY
                        val deltaX = avgX - startAvgX
                        // Require clearly vertical two-finger glide
                        if (abs(deltaY) > 130f && abs(deltaY) > abs(deltaX) * 1.25f) {
                            fired = true
                            if (deltaY > 0f) onSwipeDown() else onSwipeUp()
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive Single-Stroke Gesture Pad recognizing 6 gestures ('Z', 'V', 'O', 'C', 'M', 'S')
 * with champagne ink trail and 2×3 1-tap accessibility shortcuts.
 */
@Composable
fun GestureStrokePadDialog(
    config: CustomGestureConfig,
    subtitleOverride: String? = null,
    onStrokeRecognized: (GestureTrigger) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val strokePoints = remember { mutableStateListOf<Offset>() }
    var feedbackHint by remember(subtitleOverride) {
        mutableStateOf(subtitleOverride ?: "在下方画板一笔画出 Z / V / O / C / M / S 立即触发对应功能")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
        BackHandler(onBack = onDismiss)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable { onDismiss() }
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            LumaGlassCard(
                cornerRadius = 26.dp,
                contentPadding = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = false) { }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(LumaIcons.Draw, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(20.dp))
                        Text("光羽手势画板", style = MaterialTheme.typography.titleLarge, color = luma.textPrimary)
                    }
                    LumaFrostedCloseButton(onClick = onDismiss, contentDescription = "关闭画板")
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = feedbackHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = luma.textSecondary
                )
                Spacer(Modifier.height(14.dp))

                // Interactive Canvas
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .testTag("gesture_stroke_canvas")
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (luma.isDark) Color(0xFF101013) else Color(0xFFF7F5F0))
                        .border(0.8.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    strokePoints.clear()
                                    strokePoints.add(start)
                                    feedbackHint = "正在识别手势轨迹…"
                                },
                                onDrag = { change, _ ->
                                    strokePoints.add(change.position)
                                },
                                onDragEnd = {
                                    val recognized = ScreenStrokeRecognizer.classify(strokePoints.toList())
                                    if (recognized != null) {
                                        val action = config.actionFor(recognized)
                                        if (action == GestureAction.NONE) {
                                            feedbackHint = "已识别「${recognized.title}」，但该手势当前设为关闭"
                                        } else {
                                            onDismiss()
                                            onStrokeRecognized(recognized)
                                        }
                                    } else {
                                        feedbackHint = "未识别到标准 Z / V / O / C / M / S 轨迹，请一笔重画或点击下方快捷键"
                                    }
                                    strokePoints.clear()
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (strokePoints.isEmpty()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = LumaIcons.Gesture,
                                contentDescription = null,
                                tint = luma.textTertiary.copy(alpha = 0.45f),
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "一笔绘制  Z · V · O · C · M · S",
                                style = MaterialTheme.typography.labelLarge,
                                color = luma.textTertiary
                            )
                        }
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (strokePoints.size >= 2) {
                            val path = Path().apply {
                                moveTo(strokePoints.first().x, strokePoints.first().y)
                                for (i in 1 until strokePoints.size) {
                                    lineTo(strokePoints[i].x, strokePoints[i].y)
                                }
                            }
                            drawPath(
                                path = path,
                                color = luma.champagne.copy(alpha = 0.28f),
                                style = Stroke(width = 18f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                            drawPath(
                                path = path,
                                color = luma.champagne,
                                style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                // 2x3 Quick Legend & 1-Tap Accessibility Fallback
                val strokeTriggers = listOf(
                    GestureTrigger.STROKE_Z,
                    GestureTrigger.STROKE_V,
                    GestureTrigger.STROKE_O,
                    GestureTrigger.STROKE_C,
                    GestureTrigger.STROKE_M,
                    GestureTrigger.STROKE_S
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    strokeTriggers.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { trigger ->
                                val action = config.actionFor(trigger)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(luma.subtleFill)
                                        .clickable {
                                            if (action != GestureAction.NONE) {
                                                onDismiss()
                                                onStrokeRecognized(trigger)
                                            }
                                        }
                                        .padding(vertical = 9.dp, horizontal = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = trigger.glyph,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = luma.champagne,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = action.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen Pure Touch & Global Scene Gesture Studio with Smart Game/Video Shield.
 * Back-Tap sensor has been completely removed per user preference to guarantee zero false triggers.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GestureStudioDialog(
    config: CustomGestureConfig,
    onDismiss: () -> Unit,
    onSetScreenGesturesEnabled: (Boolean) -> Unit,
    onSetBinding: (GestureTrigger, GestureAction) -> Unit,
    onSetSmartBlockGamesAndVideo: (Boolean) -> Unit,
    onToggleBlockedApp: (String) -> Unit,
    onAddCustomBlockedApp: (String) -> Unit,
    onSetEdgeStripConfig: (
        enabled: Boolean?,
        side: EdgeSide?,
        verticalFraction: Float?,
        heightDp: Int?,
        widthDp: Int?,
        longPressCapture: Boolean?,
        swipeDownCapture: Boolean?,
        volumeKeyMode: VolumeKeyTriggerMode?,
        cornerHotzoneMode: CornerHotzoneMode?,
        qsTileDirectCapture: Boolean?,
        resultMode: GestureCaptureResultMode?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
    onOpenStrokePad: () -> Unit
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
    val accessibilityEnabled = remember(context, resumeTick) {
        NotificationHelper.isAccessibilityServiceEnabled(context)
    }
    val isA11yBound by NotificationCaptureDiagnostics.isAccessibilityBound.collectAsStateWithLifecycle()
    val keepAliveRunning by com.example.auto.LumaKeepAliveService.isRunning.collectAsStateWithLifecycle()
    var keepAlivePrefEnabled by remember(context, resumeTick) {
        mutableStateOf(com.example.auto.LumaKeepAliveService.isPreferenceEnabled(context))
    }
    val islandCapability = remember(context, resumeTick) {
        NotificationHelper.detectHyperOsIslandCapability(context)
    }
    var customBlockInput by remember { mutableStateOf("") }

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
                        eyebrow = "SUPER ISLAND & CAPTURE",
                        title = "小米超级岛、保活与跨应用补记",
                        subtitle = "澎湃 OS 3/4 超级岛原生接入 · 3 种常用原地补记 · 无障碍防掉线",
                        onDismiss = onDismiss
                    )
                }

                // 0a. Accessibility Anti-Kill Keep-Alive Center + Accessibility-Free Fallback Guide
                item {
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "无障碍防掉线保活中心",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "HyperOS / MIUI 息屏清理进程会导致无障碍被系统关闭。开启静音前台守护并设置「自启动 + 省电无限制」，即可全天稳态不掉线。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                            Switch(
                                checked = keepAliveRunning || keepAlivePrefEnabled,
                                onCheckedChange = { enabled ->
                                    keepAlivePrefEnabled = enabled
                                    if (enabled) {
                                        com.example.auto.LumaKeepAliveService.start(context)
                                    } else {
                                        com.example.auto.LumaKeepAliveService.stop(context)
                                    }
                                },
                                modifier = Modifier.testTag("switch_keep_alive_service")
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LumaFrostedButton(
                                text = "1. 开启自启动",
                                horizontalPadding = 8.dp,
                                onClick = { com.example.auto.LumaKeepAliveService.openOemAutoStartSettings(context) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_oem_autostart")
                            )
                            LumaFrostedButton(
                                text = "2. 省电无限制",
                                horizontalPadding = 8.dp,
                                onClick = { com.example.auto.LumaKeepAliveService.openOemBatteryUnrestrictedSettings(context) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_oem_battery")
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "免无障碍兜底：即使不开启无障碍，在「自动记账中心」开启「通知监听」依然可自动捕获微信/支付宝/银行卡扣款，也可直接系统分享截图秒记。",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.sapphire
                        )
                    }
                }

                // 0. All-4-Mode Ball-Free Cross-App In-Place Capture Hub
                item {
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "跨应用原地补记（3 种主力无悬浮球触发）",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = luma.textPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (accessibilityEnabled || isA11yBound) luma.incomeGreen.copy(alpha = 0.16f)
                                            else luma.warningAmber.copy(alpha = 0.16f)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = when {
                                            accessibilityEnabled && isA11yBound -> "无障碍运行中 · 超级岛 & 原地补记就绪"
                                            accessibilityEnabled -> "无障碍已授权 · 就绪"
                                            else -> "需先开启「光羽无障碍服务」才能跨应用原地识别"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (accessibilityEnabled || isA11yBound) luma.incomeGreen else luma.warningAmber,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "推荐直接使用「控制中心磁贴」「实体音量键」或「侧边防冲突条」，触发后不跳离当前付款/订单页，识别结果直接呈现在顶部光羽超级岛。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                        }

                        if (!accessibilityEnabled && !isA11yBound) {
                            Spacer(Modifier.height(10.dp))
                            LumaFrostedButton(
                                text = "前往开启「光羽无障碍服务」（无需悬浮窗权限）",
                                icon = LumaIcons.Tune,
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("btn_open_a11y_from_gesture_studio")
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                        Spacer(Modifier.height(10.dp))

                        // Mode 1: Optimized Ball-Free Edge Strip (Down/Inward Flick or Long-Press Direct Capture + Tunable Hotzone)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text("方式 1 · 侧边防误触补记条（滑动 / 长按原地补记）", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "已彻底取消误弹手势画板！现在向内轻滑、沿边下滑或长按边缘 0.24 秒均直接触发原地补记，并支持自由调节热区宽高与上下位置。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                            Switch(
                                checked = config.edgeStripEnabled,
                                onCheckedChange = { enabled ->
                                    onSetEdgeStripConfig(enabled, null, null, null, null, null, null, null, null, null, null)
                                },
                                modifier = Modifier.testTag("switch_edge_strip_enabled")
                            )
                        }

                        if (config.edgeStripEnabled) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                EdgeSide.entries.forEach { side ->
                                    val selected = config.edgeSide == side
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) luma.fabContainer else luma.subtleFill)
                                            .clickable {
                                                onSetEdgeStripConfig(null, side, null, null, null, null, null, null, null, null, null)
                                            }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (selected) "✓ ${side.label}" else side.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) luma.fabContent else luma.textSecondary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            // Tunable Hotzone Range Card (Vertical Position + Length + Touch Width with Live Edge Preview)
                            var sliderFraction by remember(config.edgeVerticalFraction) { mutableStateOf(config.edgeVerticalFraction) }
                            var sliderHeightDp by remember(config.edgeHeightDp) { mutableStateOf(config.edgeHeightDp.toFloat()) }
                            var sliderWidthDp by remember(config.edgeWidthDp) { mutableStateOf(config.edgeWidthDp.toFloat()) }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(luma.subtleFill)
                                    .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "热区范围精细调节（拖动滑块，屏幕边缘实时高亮预览）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )

                                // 1. Vertical Position
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("上下位置", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                    Text(
                                        text = "${(sliderFraction * 100f).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                androidx.compose.material3.Slider(
                                    value = sliderFraction,
                                    onValueChange = { sliderFraction = it },
                                    onValueChangeFinished = {
                                        onSetEdgeStripConfig(null, null, sliderFraction, null, null, null, null, null, null, null, null)
                                    },
                                    valueRange = 0.12f..0.70f,
                                    modifier = Modifier.testTag("slider_edge_vertical_position")
                                )

                                // 2. Strip Length (Height)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("热区长度（上下可触范围）", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                    Text(
                                        text = "${sliderHeightDp.toInt()} dp",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                androidx.compose.material3.Slider(
                                    value = sliderHeightDp,
                                    onValueChange = { sliderHeightDp = it },
                                    onValueChangeFinished = {
                                        onSetEdgeStripConfig(null, null, null, sliderHeightDp.toInt(), null, null, null, null, null, null, null)
                                    },
                                    valueRange = 96f..280f,
                                    modifier = Modifier.testTag("slider_edge_height_dp")
                                )

                                // 3. Strip Touch Width
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("热区感应宽度（调宽更稳、不易漏触）", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                    Text(
                                        text = "${sliderWidthDp.toInt()} dp",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                androidx.compose.material3.Slider(
                                    value = sliderWidthDp,
                                    onValueChange = { sliderWidthDp = it },
                                    onValueChangeFinished = {
                                        onSetEdgeStripConfig(null, null, null, null, sliderWidthDp.toInt(), null, null, null, null, null, null)
                                    },
                                    valueRange = 18f..48f,
                                    modifier = Modifier.testTag("slider_edge_width_dp")
                                )
                            }

                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("向内轻滑 / 沿边下滑直接原地补记（推荐）", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                                Switch(
                                    checked = config.edgeSwipeDownCapture,
                                    onCheckedChange = { v ->
                                        onSetEdgeStripConfig(null, null, null, null, null, null, v, null, null, null, null)
                                    },
                                    modifier = Modifier.testTag("switch_edge_swipe_down_capture")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("同时支持长按边缘 0.24 秒原地补记", style = MaterialTheme.typography.bodySmall, color = luma.textPrimary)
                                Switch(
                                    checked = config.edgeLongPressCapture,
                                    onCheckedChange = { v ->
                                        onSetEdgeStripConfig(null, null, null, null, null, v, null, null, null, null, null)
                                    },
                                    modifier = Modifier.testTag("switch_edge_long_press_capture")
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                        Spacer(Modifier.height(10.dp))

                        // Mode 2: Hardware Volume Key Trigger (2x2 clean grid, zero-volume-drift + continuous hold-to-adjust preserved)
                        Text("方式 2 · 实体音量键触发（保留长按连调音量 · 零误触）", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "触发补记时全程阻断音量条；「同时按上下键」与「双击音量减」现已完整保留单键长按连续快速调节音量！若从旧版升级后仍弹音量条，请在系统无障碍中关闭再重开光羽开关。",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        val volModes = VolumeKeyTriggerMode.entries.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            volModes.forEach { rowModes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowModes.forEach { mode ->
                                        val selected = config.volumeKeyTriggerMode == mode
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (selected) luma.fabContainer else luma.subtleFill)
                                                .clickable {
                                                    onSetEdgeStripConfig(null, null, null, null, null, null, null, mode, null, null, null)
                                                }
                                                .padding(vertical = 8.dp, horizontal = 10.dp)
                                                .testTag("vol_mode_${mode.name.lowercase()}"),
                                            horizontalAlignment = Alignment.Start
                                        ) {
                                            Text(
                                                text = if (mode == VolumeKeyTriggerMode.VOLUME_CHORD) "${mode.label}（推荐）" else mode.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) luma.fabContent else luma.textPrimary,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = when (mode) {
                                                    VolumeKeyTriggerMode.LONG_PRESS_DOWN -> "按住 0.4 秒 · 仅短按降音量"
                                                    VolumeKeyTriggerMode.DOUBLE_PRESS_DOWN -> "连按 2 次 · 保留长按连调"
                                                    VolumeKeyTriggerMode.VOLUME_CHORD -> "上+下轻按 · 保留长按连调"
                                                    VolumeKeyTriggerMode.OFF -> "暂不监听音量键"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) luma.fabContent.copy(alpha = 0.8f) else luma.textTertiary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (config.edgeStripEnabled) {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(luma.champagne.copy(alpha = 0.14f))
                                    .border(0.8.dp, luma.champagne.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        val ok = com.example.auto.PaymentAccessibilityService.previewHotzonesNow(
                                            previewEdge = config.edgeStripEnabled,
                                            previewCorner = false
                                        )
                                        if (!ok) {
                                            android.widget.Toast.makeText(
                                                context,
                                                "请先在上方开启「无障碍跨应用服务」，即可高亮预览热区位置",
                                                android.widget.Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                    .padding(vertical = 9.dp, horizontal = 12.dp)
                                    .testTag("preview_hotzone_areas_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "✦ 点击高亮预览侧边热区实际位置（亮起 3 秒）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                        Spacer(Modifier.height(10.dp))

                        // Mode 3: Quick Settings Tile Direct In-Place Capture
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("方式 3 · 下拉控制中心磁贴直接原地补记", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "在系统控制中心添加「光羽补记当前页」磁贴，点击自动收起通知栏并识别原页面",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                            Switch(
                                checked = config.qsTileDirectCapture,
                                onCheckedChange = { enabled ->
                                    onSetEdgeStripConfig(null, null, null, null, null, null, null, null, null, enabled, null)
                                },
                                modifier = Modifier.testTag("switch_qs_tile_direct_capture")
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.subtleFill)
                                .border(0.6.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "三阶智能识别 · 先无障碍控件树直读，后截屏兜底",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "① 触发补记后先用无障碍 5ms 直读页面文字控件（不截屏、零错字、极省电）；② 仅在拼多多/小程序等防抓取画布页才静默内存截屏走内置 PP-OCRv5（绝不存相册）；③ 你在确认胶囊中修改过的分类或账户会自动写入 0ms 自学习记忆，越用越准。",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                        Spacer(Modifier.height(10.dp))

                        Text("触发补记识别出金额后的入账方式", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            GestureCaptureResultMode.entries.forEach { mode ->
                                val selected = config.captureResultMode == mode
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) luma.champagne.copy(alpha = 0.14f)
                                            else luma.subtleFill
                                        )
                                        .border(
                                            0.8.dp,
                                            if (selected) luma.champagne.copy(alpha = 0.55f) else Color.Transparent,
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable {
                                            onSetEdgeStripConfig(null, null, null, null, null, null, null, null, null, null, mode)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("capture_mode_${mode.name.lowercase()}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(if (selected) luma.champagne else Color.Transparent)
                                            .border(
                                                1.5.dp,
                                                if (selected) luma.champagne else luma.textTertiary,
                                                CircleShape
                                            )
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (selected) luma.textPrimary else luma.textSecondary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                        Text(
                                            text = mode.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textTertiary
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                        Spacer(Modifier.height(10.dp))

                        // Real Xiaomi HyperOS 3/4 Super Island & Android 16 System Live Updates Card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(luma.subtleFill)
                                .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "小米澎湃超级岛 & Android 16 实况胶囊",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (islandCapability.canRenderSuperIsland) luma.incomeGreen.copy(alpha = 0.16f)
                                            else luma.champagne.copy(alpha = 0.16f)
                                        )
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = islandCapability.badgeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (islandCapability.canRenderSuperIsland) luma.incomeGreen else luma.champagne,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                            Text(
                                text = islandCapability.statusSummary + " 已彻底移除重复的悬浮假岛，仅保留系统原生超级岛 / 实况胶囊通道，杜绝弹窗重叠。",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                            val demoScenarios = listOf(
                                0 to "自动记账成功岛",
                                1 to "跨端校准联动",
                                2 to "退款冲抵原单",
                                3 to "预算 86% 预警岛"
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                demoScenarios.forEach { (scenarioIdx, label) ->
                                    Box(
                                        modifier = Modifier
                                            .testTag("btn_preview_super_island_$scenarioIdx")
                                            .lumaTactilePress(
                                                onClick = {
                                                    val ok = com.example.auto.PaymentAccessibilityService.previewSuperIslandDemo(
                                                        context = context,
                                                        scenario = scenarioIdx
                                                    )
                                                    if (!ok) {
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            "请先允许光羽发送通知并开启「焦点通知 / 超级岛」权限",
                                                            android.widget.Toast.LENGTH_SHORT
                                                        ).show()
                                                    } else {
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            "已向系统超级岛推送「$label」实况胶囊",
                                                            android.widget.Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                }
                                            )
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(luma.champagne.copy(alpha = 0.14f))
                                            .border(0.7.dp, luma.champagne.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "✦ $label",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.champagne,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 1. Global Cross-App Triggering & Smart Game/Video Shield Card
                item {
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("手机全场景唤起 & 智能防打扰屏蔽", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "通过侧边隐形热区、实体音量键、下拉控制中心「光羽补记当前页」磁贴或桌面小组件，在微信、淘宝、美团等任意 App 原地补记；进入游戏或全屏视频自动暂停防误触。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("智能屏蔽游戏与视频软件", style = MaterialTheme.typography.bodyLarge, color = luma.textPrimary)
                                Text(
                                    text = "自动识别王者荣耀、和平精英、原神、星穹铁道、抖音、快手、B站、爱奇艺等 22 款影音游戏，避免横屏/团战误触",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                            Switch(
                                checked = config.smartBlockGamesAndVideo,
                                onCheckedChange = onSetSmartBlockGamesAndVideo,
                                modifier = Modifier.testTag("switch_smart_block_games_video")
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Text("用户自选屏蔽应用名单（点选加入/移出屏蔽清单）", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            GestureAppShield.PRESET_APPS.take(14).forEach { app ->
                                val explicitlyBlocked = app.packageName in config.blockedAppPackages
                                val autoShielded = config.smartBlockGamesAndVideo
                                val active = explicitlyBlocked || autoShielded
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            when {
                                                explicitlyBlocked -> luma.fabContainer
                                                autoShielded -> luma.champagne.copy(alpha = 0.16f)
                                                else -> luma.subtleFill
                                            }
                                        )
                                        .clickable { onToggleBlockedApp(app.packageName) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (explicitlyBlocked) "✓ ${app.displayName}" else app.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            explicitlyBlocked -> luma.fabContent
                                            active -> luma.champagne
                                            else -> luma.textSecondary
                                        },
                                        fontWeight = if (explicitlyBlocked) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            }
                            // Also render any user-added custom packages not in presets
                            val presetPkgs = GestureAppShield.PRESET_APPS.map { it.packageName }.toSet()
                            config.blockedAppPackages.filter { it !in presetPkgs }.forEach { customPkg ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(luma.fabContainer)
                                        .clickable { onToggleBlockedApp(customPkg) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "✓ $customPkg ×",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.fabContent
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LumaTextField(
                                value = customBlockInput,
                                onValueChange = { customBlockInput = it },
                                label = "添加自定义屏蔽应用名或包名",
                                placeholder = "如：com.miHoYo.Nap 或 游戏名",
                                modifier = Modifier.weight(1f)
                            )
                            LumaCompactGlassActionPill(
                                text = "屏蔽",
                                icon = Icons.Rounded.Add,
                                filled = customBlockInput.isNotBlank(),
                                onClick = {
                                    if (customBlockInput.isNotBlank()) {
                                        onAddCustomBlockedApp(customBlockInput.trim())
                                        customBlockInput = ""
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
