package com.example.ui.screens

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.auto.BackTapSensitivity
import com.example.auto.CustomGestureConfig
import com.example.auto.GestureAction
import com.example.auto.GestureTrigger
import com.example.auto.ScreenStrokeRecognizer
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.theme.LocalLumaColors

/**
 * Non-intrusive global two-finger vertical swipe detector.
 * Ignores single-finger scrolling completely; fires once when two fingers glide >= 140px vertically.
 */
fun Modifier.lumaTwoFingerSwipeGesture(
    enabled: Boolean,
    onSwipeDown: () -> Unit,
    onSwipeUp: () -> Unit
): Modifier = if (!enabled) this else this.pointerInput(enabled) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var startAvgY: Float? = null
        var fired = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (!fired && pressed.size == 2) {
                val avgY = (pressed[0].position.y + pressed[1].position.y) / 2f
                if (startAvgY == null) {
                    startAvgY = avgY
                } else {
                    val deltaY = avgY - startAvgY
                    if (deltaY > 145f) {
                        fired = true
                        onSwipeDown()
                    } else if (deltaY < -145f) {
                        fired = true
                        onSwipeUp()
                    }
                }
            } else if (pressed.size != 2) {
                startAvgY = null
            }
        }
    }
}

/**
 * Interactive Single-Stroke Gesture Pad recognizing 'Z', 'V', and 'O' with champagne ink feedback.
 */
@Composable
fun GestureStrokePadDialog(
    config: CustomGestureConfig,
    onStrokeRecognized: (GestureTrigger) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val strokePoints = remember { mutableStateListOf<Offset>() }
    var feedbackHint by remember { mutableStateOf("在下方画板一笔画出 Z、V 或 O 触发对应动作") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable { onDismiss() }
                .padding(horizontal = 20.dp, vertical = 32.dp),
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
                        Text("屏幕手势画板", style = MaterialTheme.typography.titleLarge, color = luma.textPrimary)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭画板", tint = luma.textSecondary)
                    }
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
                        .height(250.dp)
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
                                        feedbackHint = "未识别到标准 Z / V / O 轨迹，请放慢一笔重画"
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
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "一笔绘制  Z  /  V  /  O",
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
                // Quick legend & 1-tap accessibility fallback
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple("Z", GestureTrigger.STROKE_Z, config.strokeZAction),
                        Triple("V", GestureTrigger.STROKE_V, config.strokeVAction),
                        Triple("O", GestureTrigger.STROKE_O, config.strokeOAction)
                    ).forEach { (glyph, trigger, action) ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(luma.hairline.copy(alpha = 0.55f))
                                .clickable {
                                    onDismiss()
                                    onStrokeRecognized(trigger)
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(glyph, style = MaterialTheme.typography.titleMedium, color = luma.champagne, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(2.dp))
                            Text(action.shortLabel, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen Hardware Back-Tap Sensor & Custom Screen Gesture Studio.
 */
@Composable
fun GestureStudioDialog(
    config: CustomGestureConfig,
    hasHardwareSensor: Boolean,
    onDismiss: () -> Unit,
    onSetBackTapEnabled: (Boolean) -> Unit,
    onSetScreenGesturesEnabled: (Boolean) -> Unit,
    onSetBackTapSensitivity: (BackTapSensitivity) -> Unit,
    onSetBinding: (GestureTrigger, GestureAction) -> Unit,
    onTestTrigger: (GestureTrigger) -> Unit,
    onOpenStrokePad: () -> Unit
) {
    val luma = LocalLumaColors.current
    val sensitivities = BackTapSensitivity.entries

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("传感器与自定义手势中心", style = MaterialTheme.typography.headlineMedium, color = luma.textPrimary)
                            Text("手机背部双击 / 三击传感器 · 屏幕双指与自定义画板手势", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = luma.textPrimary)
                        }
                    }
                }

                // 1. Hardware Back-Tap Sensor Engine Card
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
                                        .background(luma.champagne.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(LumaIcons.Sensors, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(22.dp))
                                }
                                Column {
                                    Text("手机背部轻敲传感器", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                    Text(
                                        text = if (hasHardwareSensor) "线性加速度计 + 陀螺仪防误触已就绪" else "当前模拟器/设备无物理加速度计，可使用下方测试台体验",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (hasHardwareSensor) luma.incomeGreen else luma.textSecondary
                                    )
                                }
                            }
                            Switch(
                                checked = config.backTapEnabled,
                                onCheckedChange = onSetBackTapEnabled,
                                modifier = Modifier.testTag("switch_back_tap_enabled")
                            )
                        }

                        if (config.backTapEnabled) {
                            Spacer(Modifier.height(14.dp))
                            Text("敲击灵敏度校准", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                            Spacer(Modifier.height(6.dp))
                            LumaSegmentedControl(
                                items = sensitivities.map { it.label },
                                selectedIndex = sensitivities.indexOf(config.backTapSensitivity).coerceAtLeast(0),
                                onSelect = { idx -> onSetBackTapSensitivity(sensitivities[idx]) }
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        onTestTrigger(GestureTrigger.BACK_DOUBLE_TAP)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("simulate_back_double_tap"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(LumaIcons.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("模拟背部双击")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        onTestTrigger(GestureTrigger.BACK_TRIPLE_TAP)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("simulate_back_triple_tap"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(LumaIcons.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("模拟背部三击")
                                }
                            }
                        }
                    }
                }

                // 2. Custom Screen Gestures Card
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
                                        .background(luma.sapphire.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(LumaIcons.SwipeVertical, contentDescription = null, tint = luma.sapphire, modifier = Modifier.size(22.dp))
                                }
                                Column {
                                    Text("自定义屏幕手势与画板", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                    Text("主界面双指上/下滑，或点首页画板图标一笔画 Z / V / O", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                }
                            }
                            Switch(
                                checked = config.screenGesturesEnabled,
                                onCheckedChange = onSetScreenGesturesEnabled,
                                modifier = Modifier.testTag("switch_screen_gestures_enabled")
                            )
                        }
                        if (config.screenGesturesEnabled) {
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    onDismiss()
                                    onOpenStrokePad()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("open_stroke_pad_from_studio"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = luma.fabContainer,
                                    contentColor = luma.fabContent
                                )
                            ) {
                                Icon(LumaIcons.Draw, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("打开屏幕手势画板（一笔画 Z / V / O）")
                            }
                        }
                    }
                }

                // 3. Full Action Binding Matrix for All 7 Triggers
                item {
                    LumaGlassCard {
                        Text("自由动作映射表", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text("点击任意触发方式即可自由重绑功能，彻底自定义您的记账流。", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                        Spacer(Modifier.height(12.dp))

                        GestureTrigger.entries.forEachIndexed { idx, trigger ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    thickness = 0.5.dp,
                                    color = luma.hairline
                                )
                            }
                            var expanded by remember { mutableStateOf(false) }
                            val currentAction = config.actionFor(trigger)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { expanded = true }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (trigger.isSensor) luma.champagne else luma.sapphire)
                                    )
                                    Column {
                                        Text(trigger.title, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                        Text(trigger.subtitle, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Box {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (currentAction == GestureAction.NONE) luma.hairline
                                                else luma.champagne.copy(alpha = 0.14f)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = currentAction.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (currentAction == GestureAction.NONE) luma.textTertiary else luma.champagne,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = expanded,
                                        onDismissRequest = { expanded = false }
                                    ) {
                                        GestureAction.entries.forEach { action ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = action.label,
                                                        fontWeight = if (action == currentAction) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                },
                                                onClick = {
                                                    onSetBinding(trigger, action)
                                                    expanded = false
                                                }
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
    }
}
