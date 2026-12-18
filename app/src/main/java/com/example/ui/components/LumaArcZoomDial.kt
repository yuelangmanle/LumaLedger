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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.pointer.pointerInput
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
 * - Resting state: ultra-clean floating circular lens stop buttons (`0.6x · 1x · 2x · 3x · 5x`)
 *   sitting gracefully at the bottom of the viewfinder.
 * - Drag horizontally anywhere on the lens pill bar (or tap the active lens pill) to unfurl the
 *   curved semi-circular rotary arc dial with radial graduation ticks, tangential focal labels,
 *   fixed champagne apex needle, and haptic detents; smoothly collapses ~1.7s after finger lift.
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
            delay(1750L)
            arcExpanded = false
        }
    }

    val currentEqMm = remember(zoomRatio, baseEqFocalMm) {
        CameraOpticsMath.computeEquivalentMm(zoomRatio, baseEqFocalMm)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("camera_studio_zoom_wheel"),
        contentAlignment = Alignment.BottomCenter
    ) {
        // 1. Expanded Curved Semi-Circular Rotary Arc Dial
        AnimatedVisibility(
            visible = arcExpanded && maxZoom > minZoom + 0.05f,
            enter = fadeIn(tween(150)) + scaleIn(
                initialScale = 0.88f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut(tween(190)) + scaleOut(targetScale = 0.92f)
        ) {
            val fraction = CameraOpticsMath.zoomToWheelFraction(zoomRatio, minZoom, maxZoom)
            val smoothFraction by animateFloatAsState(
                targetValue = fraction,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
                label = "arc_dial_fraction"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(142.dp)
                    .pointerInput(minZoom, maxZoom) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                arcExpanded = true
                                lastInteractionMs = System.currentTimeMillis()
                            },
                            onDragEnd = {
                                isDragging = false
                                lastInteractionMs = System.currentTimeMillis()
                            },
                            onDragCancel = {
                                isDragging = false
                                lastInteractionMs = System.currentTimeMillis()
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            lastInteractionMs = System.currentTimeMillis()
                            val curFrac = CameraOpticsMath.zoomToWheelFraction(currentZoom, currentMin, currentMax)
                            // Dragging left rotates the wheel counter-clockwise -> zooms IN (natural lens ring feel)
                            val deltaFrac = -dragAmount / (size.width.toFloat().coerceAtLeast(220f) * 1.15f)
                            val nextFrac = (curFrac + deltaFrac).coerceIn(0f, 1f)
                            val nextZoom = CameraOpticsMath.wheelFractionToZoom(nextFrac, currentMin, currentMax)
                            val tickBucket = (nextFrac * 40f).roundToInt()
                            if (tickBucket != lastHapticTick) {
                                lastHapticTick = tickBucket
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onZoomChange(nextZoom)
                        }
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                // Live Focal + Multiplier Apex Pill
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 2.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.74f))
                        .border(0.8.dp, accentColor.copy(alpha = 0.65f), CircleShape)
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
                    val h = size.height
                    val radius = (w * 0.66f).coerceIn(210.dp.toPx(), 340.dp.toPx())
                    val centerX = w / 2f
                    // Place circle pivot below the canvas so the top crest sits cleanly at y = 14dp
                    val apexY = 14.dp.toPx()
                    val centerY = apexY + radius

                    // Translucent obsidian curved sector backdrop
                    val arcTopLeft = Offset(centerX - radius, centerY - radius)
                    val arcDiameter = Size(radius * 2f, radius * 2f)
                    drawArc(
                        brush = Brush.radialGradient(
                            0.72f to Color.Black.copy(alpha = 0.20f),
                            0.88f to Color.Black.copy(alpha = 0.72f),
                            1.0f to Color.Black.copy(alpha = 0.84f),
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
                            0.5f to accentColor.copy(alpha = 0.68f),
                            0.78f to Color.White.copy(alpha = 0.24f),
                            1f to Color.Transparent
                        ),
                        startAngle = 216f,
                        sweepAngle = 108f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcDiameter,
                        style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Angular span for the full 0..1 zoom range (108 degrees total wheel sweep)
                    val totalSweepDeg = 108f
                    val maxVisibleHalfDeg = 46f
                    val totalTicks = 54
                    val presetFracs = presets.map {
                        it to CameraOpticsMath.zoomToWheelFraction(it, minZoom, maxZoom)
                    }

                    // Draw radial tick marks rotating cleanly around the arc pivot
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

                    // Draw curved optical stop labels & golden preset pips along the inner rim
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

                        // Accent dot at the optical stop on the arc
                        val dotR = radius - 26.dp.toPx()
                        drawCircle(
                            color = (if (isNearActive) accentColor else Color.White).copy(alpha = 0.85f * edgeAlpha),
                            radius = if (isNearActive) 3.dp.toPx() else 2.dp.toPx(),
                            center = Offset(centerX + cosA * dotR, centerY + sinA * dotR)
                        )

                        // Curved tangential label (e.g. "0.6x", "1x", "2x", "3x", "5x")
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

                    // Fixed Golden Apex Pointer Needle + Triangle at 12 o'clock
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

        // 2. Resting State: Floating Circular Optical Lens Buttons (Drag horizontally to open Curved Arc Dial!)
        AnimatedVisibility(
            visible = !arcExpanded,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(110))
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .pointerInput(minZoom, maxZoom) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                if (maxZoom > minZoom + 0.05f) {
                                    isDragging = true
                                    arcExpanded = true
                                    lastInteractionMs = System.currentTimeMillis()
                                }
                            },
                            onDragEnd = {
                                isDragging = false
                                lastInteractionMs = System.currentTimeMillis()
                            },
                            onDragCancel = {
                                isDragging = false
                                lastInteractionMs = System.currentTimeMillis()
                            }
                        ) { change, dragAmount ->
                            if (maxZoom <= minZoom + 0.05f) return@detectHorizontalDragGestures
                            change.consume()
                            lastInteractionMs = System.currentTimeMillis()
                            val curFrac = CameraOpticsMath.zoomToWheelFraction(currentZoom, currentMin, currentMax)
                            val deltaFrac = -dragAmount / (size.width.toFloat().coerceAtLeast(180f) * 1.15f)
                            val nextFrac = (curFrac + deltaFrac).coerceIn(0f, 1f)
                            onZoomChange(CameraOpticsMath.wheelFractionToZoom(nextFrac, currentMin, currentMax))
                        }
                    }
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
                    text = "${currentEqMm}mm · 左右滑动展开弧形变焦轮盘",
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
