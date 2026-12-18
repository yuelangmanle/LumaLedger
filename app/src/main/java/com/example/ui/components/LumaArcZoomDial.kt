package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.CameraOpticsMath
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Flagship Curved Rotary Arc Zoom Wheel (半圆弧形旋转变焦轮盘, Leica / iPhone Pro / Xiaomi style):
 * - Single persistent outer `pointerInput` gesture host so dragging horizontally on the resting lens
 *   pills seamlessly unfurls the curved arc dial AND keeps rotating in ONE continuous thumb stroke
 *   without ever having to lift and re-touch the finger!
 * - Tapping any discrete lens stop (`0.6x · 1x · 2x · 3x · 5x`) snaps immediately; tapping the
 *   active lens stop unfurls the arc dial for fine adjustments.
 */
@Composable
fun LumaArcZoomDialOverlay(
    zoomRatio: Float,
    minZoom: Float,
    maxZoom: Float,
    baseEqFocalMm: Float,
    presets: List<Float>,
    accentColor: Color,
    externalDialTriggerMs: Long = 0L,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentZoom by rememberUpdatedState(zoomRatio)
    val currentMin by rememberUpdatedState(minZoom)
    val currentMax by rememberUpdatedState(maxZoom)
    val onZoomChangeRef by rememberUpdatedState(onZoomChange)

    var arcExpanded by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var lastInteractionMs by remember { mutableLongStateOf(0L) }
    var lastHapticTick by remember { mutableIntStateOf(-1) }

    LaunchedEffect(externalDialTriggerMs) {
        if (externalDialTriggerMs > 0L && maxZoom > minZoom + 0.05f) {
            arcExpanded = true
            lastInteractionMs = externalDialTriggerMs
        }
    }

    LaunchedEffect(arcExpanded, isDragging, lastInteractionMs) {
        if (arcExpanded && !isDragging) {
            delay(1800L)
            arcExpanded = false
        }
    }

    val currentEqMm = remember(zoomRatio, baseEqFocalMm) {
        CameraOpticsMath.computeEquivalentMm(zoomRatio, baseEqFocalMm)
    }

    // SINGLE PERSISTENT GESTURE CONTAINER: never unmounts when arcExpanded toggles false -> true!
    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val pointerId = down.id
                    var totalDx = 0f
                    var totalDy = 0f
                    var dragActive = false
                    var workingFrac = CameraOpticsMath.zoomToWheelFraction(currentZoom, currentMin, currentMax)

                    while (true) {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            if (dragActive) {
                                change.consume()
                                isDragging = false
                                lastInteractionMs = System.currentTimeMillis()
                            }
                            break
                        }

                        val delta = change.positionChange()
                        if (!dragActive) {
                            totalDx += delta.x
                            totalDy += delta.y
                            if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 0.8f) {
                                if (currentMax > currentMin + 0.05f) {
                                    dragActive = true
                                    isDragging = true
                                    arcExpanded = true
                                    lastInteractionMs = System.currentTimeMillis()
                                    workingFrac = CameraOpticsMath.zoomToWheelFraction(currentZoom, currentMin, currentMax)
                                    // Immediately apply the initial horizontal movement so there's zero deadzone!
                                    val dragWidth = size.width.toFloat().coerceAtLeast(220f) * 1.08f
                                    workingFrac = (workingFrac - totalDx / dragWidth).coerceIn(0f, 1f)
                                    val nextZoom = CameraOpticsMath.wheelFractionToZoom(workingFrac, currentMin, currentMax)
                                    onZoomChangeRef(nextZoom)
                                    change.consume()
                                }
                            }
                        } else {
                            if (abs(delta.x) > 0.05f) {
                                change.consume()
                                lastInteractionMs = System.currentTimeMillis()
                                val dragWidth = size.width.toFloat().coerceAtLeast(220f) * 1.08f
                                // Dragging left rotates the wheel counter-clockwise -> zooms IN (natural lens ring feel)
                                workingFrac = (workingFrac - delta.x / dragWidth).coerceIn(0f, 1f)
                                val nextZoom = CameraOpticsMath.wheelFractionToZoom(workingFrac, currentMin, currentMax)
                                val tickBucket = (workingFrac * 44f).roundToInt()
                                if (tickBucket != lastHapticTick) {
                                    lastHapticTick = tickBucket
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onZoomChangeRef(nextZoom)
                            }
                        }
                    }
                }
            }
            .testTag("camera_studio_zoom_wheel"),
        contentAlignment = Alignment.BottomCenter
    ) {
        // 1. Expanded Curved Semi-Circular Rotary Arc Dial
        AnimatedVisibility(
            visible = arcExpanded && maxZoom > minZoom + 0.05f,
            enter = fadeIn(tween(130)) + scaleIn(
                initialScale = 0.90f,
                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.93f)
        ) {
            val fraction = CameraOpticsMath.zoomToWheelFraction(zoomRatio, minZoom, maxZoom)
            val smoothFraction by animateFloatAsState(
                targetValue = fraction,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 620f),
                label = "arc_dial_fraction"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(142.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                // Live Focal + Multiplier Apex Pill
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 2.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.76f))
                        .border(0.8.dp, accentColor.copy(alpha = 0.68f), CircleShape)
                        .padding(horizontal = 13.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = CameraOpticsMath.formatZoomLabel(zoomRatio),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum",
                            fontSize = 13.sp
                        ),
                        color = accentColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.50f)
                    )
                    Text(
                        text = "${currentEqMm}mm",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum",
                            fontSize = 12.sp
                        ),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // True Curved Semi-Circular Rotary Dial Canvas
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(114.dp)
                        .align(Alignment.BottomCenter)
                ) {
                    val w = size.width
                    val radius = (w * 0.66f).coerceIn(210.dp.toPx(), 340.dp.toPx())
                    val centerX = w / 2f
                    val apexY = 14.dp.toPx()
                    val centerY = apexY + radius

                    // Translucent obsidian curved sector backdrop
                    val arcTopLeft = Offset(centerX - radius, centerY - radius)
                    val arcDiameter = Size(radius * 2f, radius * 2f)
                    drawArc(
                        brush = Brush.radialGradient(
                            0.72f to Color.Black.copy(alpha = 0.22f),
                            0.88f to Color.Black.copy(alpha = 0.74f),
                            1.0f to Color.Black.copy(alpha = 0.86f),
                            center = Offset(centerX, centerY),
                            radius = radius
                        ),
                        startAngle = 212f,
                        sweepAngle = 116f,
                        useCenter = true,
                        topLeft = arcTopLeft,
                        size = arcDiameter
                    )

                    // Subtle metallic outer arc rim
                    drawArc(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.22f to Color.White.copy(alpha = 0.24f),
                            0.5f to accentColor.copy(alpha = 0.72f),
                            0.78f to Color.White.copy(alpha = 0.24f),
                            1f to Color.Transparent
                        ),
                        startAngle = 216f,
                        sweepAngle = 108f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcDiameter,
                        style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
                    )

                    val totalSweepDeg = 108f
                    val maxVisibleHalfDeg = 46f
                    val totalTicks = 54
                    val presetFracs = presets.map {
                        it to CameraOpticsMath.zoomToWheelFraction(it, minZoom, maxZoom)
                    }

                    for (i in 0..totalTicks) {
                        val tickFrac = i / totalTicks.toFloat()
                        val relDeg = (tickFrac - smoothFraction) * totalSweepDeg
                        if (abs(relDeg) > maxVisibleHalfDeg) continue

                        val edgeAlpha = (1f - abs(relDeg) / maxVisibleHalfDeg).coerceIn(0.08f, 1f)
                        val isMajor = i % 6 == 0
                        val rad = (relDeg - 90f) * (PI / 180.0)
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()

                        val outerR = radius - 6.dp.toPx()
                        val tickLen = if (isMajor) 15.dp.toPx() else 8.5.dp.toPx()
                        val innerR = outerR - tickLen

                        drawLine(
                            color = Color.White.copy(alpha = (if (isMajor) 0.90f else 0.42f) * edgeAlpha),
                            start = Offset(centerX + cosA * innerR, centerY + sinA * innerR),
                            end = Offset(centerX + cosA * outerR, centerY + sinA * outerR),
                            strokeWidth = if (isMajor) 1.7.dp.toPx() else 1.05.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textAlign = Paint.Align.CENTER
                        textSize = 11.5.sp.toPx()
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }

                    presetFracs.forEach { (stopZoom, stopFrac) ->
                        val relDeg = (stopFrac - smoothFraction) * totalSweepDeg
                        if (abs(relDeg) > maxVisibleHalfDeg - 4f) return@forEach

                        val edgeAlpha = (1f - abs(relDeg) / maxVisibleHalfDeg).coerceIn(0.15f, 1f)
                        val isNearActive = abs(relDeg) < 3.5f
                        val rad = (relDeg - 90f) * (PI / 180.0)
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()

                        val dotR = radius - 26.dp.toPx()
                        drawCircle(
                            color = (if (isNearActive) accentColor else Color.White).copy(alpha = 0.85f * edgeAlpha),
                            radius = if (isNearActive) 3.dp.toPx() else 2.dp.toPx(),
                            center = Offset(centerX + cosA * dotR, centerY + sinA * dotR)
                        )

                        val labelR = radius - 42.dp.toPx()
                        val lx = centerX + cosA * labelR
                        val ly = centerY + sinA * labelR
                        textPaint.color = (if (isNearActive) accentColor else Color.White)
                            .copy(alpha = (if (isNearActive) 1f else 0.78f) * edgeAlpha)
                            .toArgb()

                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.save()
                            canvas.nativeCanvas.translate(lx, ly)
                            canvas.nativeCanvas.rotate(relDeg)
                            canvas.nativeCanvas.drawText(
                                CameraOpticsMath.formatZoomLabel(stopZoom),
                                0f,
                                4.dp.toPx(),
                                textPaint
                            )
                            canvas.nativeCanvas.restore()
                        }
                    }

                    val needleTopY = apexY - 2.dp.toPx()
                    val needleBotY = apexY + 21.dp.toPx()
                    drawLine(
                        color = accentColor,
                        start = Offset(centerX, needleTopY + 5.dp.toPx()),
                        end = Offset(centerX, needleBotY),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    val triPath = Path().apply {
                        moveTo(centerX, needleTopY + 7.dp.toPx())
                        lineTo(centerX - 4.5.dp.toPx(), needleTopY)
                        lineTo(centerX + 4.5.dp.toPx(), needleTopY)
                        close()
                    }
                    drawPath(triPath, color = accentColor)
                }
            }
        }

        // 2. Resting State: Floating Circular Optical Lens Buttons
        AnimatedVisibility(
            visible = !arcExpanded,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(100))
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    presets.forEach { preset ->
                        val active = abs(zoomRatio - preset) < (if (preset < 1f) 0.14f else 0.22f)
                        Box(
                            modifier = Modifier
                                .size(if (active) 38.dp else 32.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) accentColor
                                    else Color.White.copy(alpha = 0.12f)
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (active && maxZoom > minZoom + 0.05f) {
                                        arcExpanded = true
                                        lastInteractionMs = System.currentTimeMillis()
                                    } else {
                                        onZoomChange(preset.coerceIn(minZoom, maxZoom))
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (active) {
                                    String.format(Locale.US, "%.1fx", zoomRatio).removeSuffix(".0x").let { s ->
                                        if (s.endsWith("x")) s else "${s}x"
                                    }
                                } else {
                                    CameraOpticsMath.formatZoomLabel(preset)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = if (active) 11.sp else 10.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (active) Color.Black else Color.White.copy(alpha = 0.90f),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
                Text(
                    text = "${currentEqMm}mm · 左右滑动连续旋转变焦",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        }
    }
}
