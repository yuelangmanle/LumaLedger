package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sync.LumaQrCodeGenerator
import com.example.ui.theme.LocalLumaColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hyper-kinetic Apple NameDrop / Liquid Glass Magnetic Proximity & NFC Tap Stage (v5.0.0).
 * Renders a deep luminous obsidian-glass canvas with multi-layer aurora nebula blooms,
 * 4 prismatic sonar shockwaves, sculpted 3D-tilted translucent glass phones with specular sweeps,
 * elastic magnetic snap-together physics, and a 16-spark radial chromatic burst on handshake.
 */
@Composable
fun NfcMagneticTapStage(
    isHosting: Boolean,
    isConnecting: Boolean,
    isProximityLocked: Boolean = false,
    handshakeEventId: Long,
    nfcAvailable: Boolean,
    nfcEnabled: Boolean,
    badgeText: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val infinite = rememberInfiniteTransition(label = "magnetic_nfc_stage")

    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when {
                    isConnecting || isProximityLocked -> 950
                    isHosting -> 1500
                    else -> 2400
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isHosting || isConnecting) 4200 else 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )
    val floatCycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float_cycle"
    )

    val shockwave = remember { Animatable(0f) }
    val snapImpulse = remember { Animatable(0f) }

    LaunchedEffect(handshakeEventId, isProximityLocked) {
        if (handshakeEventId > 0L || isProximityLocked) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            snapImpulse.snapTo(1f)
            shockwave.snapTo(0.01f)
            shockwave.animateTo(1f, animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing))
            snapImpulse.animateTo(
                0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
            shockwave.snapTo(0f)
        }
    }

    val pullTogether by animateFloatAsState(
        targetValue = when {
            isConnecting -> 1f
            isProximityLocked -> 0.88f
            isHosting -> 0.42f
            else -> 0.08f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "magnetic_pull"
    )

    val primaryGlow = when {
        isProximityLocked || isConnecting -> Color(0xFF34D399) // Vivid Emerald
        isHosting -> Color(0xFFE8C07D) // Luminous Champagne Gold
        else -> Color(0xFF60A5FA) // Sapphire Aura
    }
    val secondaryGlow = when {
        isProximityLocked || isConnecting -> Color(0xFF38BDF8) // Cyan
        isHosting -> Color(0xFFF59E0B) // Warm Amber
        else -> Color(0xFFA78BFA) // Violet Nebula
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(236.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF0E1320),
                        Color(0xFF151C2F),
                        Color(0xFF0D141D)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        primaryGlow.copy(alpha = 0.52f),
                        Color.White.copy(alpha = 0.14f),
                        secondaryGlow.copy(alpha = 0.42f)
                    )
                ),
                shape = RoundedCornerShape(26.dp)
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.52f
            val minDim = minOf(size.width, size.height)
            val effectivePull = (pullTogether + snapImpulse.value * 0.35f).coerceIn(0f, 1.15f)

            // 1. Swirling Dual-Aurora Nebula Bloom
            val orbitRad = orbitAngle * (PI.toFloat() / 180f)
            val nebulaShiftX = cos(orbitRad) * 26.dp.toPx()
            val nebulaShiftY = sin(orbitRad) * 14.dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = if (isHosting || isProximityLocked) 0.42f else 0.24f),
                        secondaryGlow.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(cx + nebulaShiftX, cy - 8.dp.toPx() + nebulaShiftY),
                    radius = minDim * 0.72f
                ),
                radius = minDim * 0.72f,
                center = Offset(cx + nebulaShiftX, cy - 8.dp.toPx() + nebulaShiftY)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondaryGlow.copy(alpha = 0.26f),
                        Color.Transparent
                    ),
                    center = Offset(cx - nebulaShiftX, cy + 12.dp.toPx() - nebulaShiftY),
                    radius = minDim * 0.55f
                ),
                radius = minDim * 0.55f,
                center = Offset(cx - nebulaShiftX, cy + 12.dp.toPx() - nebulaShiftY)
            )

            // 2. 4 Prismatic Expanding Sonar Rings
            val ringCount = 4
            for (i in 0 until ringCount) {
                val p = (wavePhase + i / ringCount.toFloat()) % 1f
                val radius = minDim * (0.12f + p * 0.56f)
                val alpha = (1f - p) * (1f - p) * (if (isHosting || isProximityLocked || isConnecting) 0.65f else 0.34f)
                val ringColor = if (i % 2 == 0) primaryGlow else secondaryGlow
                drawCircle(
                    color = ringColor.copy(alpha = alpha),
                    radius = radius,
                    center = Offset(cx, cy),
                    style = Stroke(width = (3.2f - p * 2.2f).dp.toPx())
                )
            }

            // 3. Orbiting Energy Satellites around Magnetic Core
            val satOrbitR = minDim * (0.28f - effectivePull * 0.06f)
            for (k in 0 until 6) {
                val a = orbitRad + k * (PI.toFloat() / 3f)
                val sx = cx + cos(a) * satOrbitR * 1.25f
                val sy = cy + sin(a) * satOrbitR * 0.68f
                val sColor = if (k % 2 == 0) primaryGlow else secondaryGlow
                drawCircle(
                    color = sColor.copy(alpha = 0.30f),
                    radius = 6.dp.toPx(),
                    center = Offset(sx, sy)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.88f),
                    radius = 2.dp.toPx(),
                    center = Offset(sx, sy)
                )
            }

            // 4. Explosive Chromatic Shockwave + 16 Spark Comets on Magnetic Contact!
            val sw = shockwave.value
            if (sw > 0.01f) {
                val burstR = minDim * (0.10f + sw * 0.68f)
                val fade = (1f - sw).coerceIn(0f, 1f)
                drawCircle(
                    color = Color.White.copy(alpha = fade * 0.82f),
                    radius = burstR,
                    center = Offset(cx, cy),
                    style = Stroke(width = (6.dp.toPx() * fade).coerceAtLeast(1f))
                )
                drawCircle(
                    color = primaryGlow.copy(alpha = fade * 0.70f),
                    radius = burstR * 0.78f,
                    center = Offset(cx, cy),
                    style = Stroke(width = (3.5.dp.toPx() * fade).coerceAtLeast(1f))
                )
                for (s in 0 until 16) {
                    val ang = s * (2f * PI.toFloat() / 16f) + sw * 0.45f
                    val innerR = burstR * 0.66f
                    val outerR = burstR * (1.0f + (s % 3) * 0.12f)
                    drawLine(
                        color = (if (s % 2 == 0) Color.White else primaryGlow).copy(alpha = fade * 0.90f),
                        start = Offset(cx + cos(ang) * innerR, cy + sin(ang) * innerR),
                        end = Offset(cx + cos(ang) * outerR, cy + sin(ang) * outerR),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // 5. Sculpted 3D Glass Phones with Magnetic Pull & Luminous Plasma Arc
            val phoneW = 54.dp.toPx()
            val phoneH = 98.dp.toPx()
            val maxSep = 54.dp.toPx()
            val minSep = 20.dp.toPx()
            val sep = maxSep - (maxSep - minSep) * effectivePull
            val bob = sin(floatCycle * PI.toFloat()) * 4.5.dp.toPx()
            val tilt = 16f - effectivePull * 11f

            val leftCenter = Offset(cx - sep, cy + bob * 0.6f)
            val rightCenter = Offset(cx + sep, cy - bob * 0.6f)

            // Luminous Plasma Arc bridging the two NFC antenna coils!
            val leftCoil = Offset(leftCenter.x + phoneW * 0.16f, leftCenter.y - phoneH * 0.22f)
            val rightCoil = Offset(rightCenter.x - phoneW * 0.16f, rightCenter.y - phoneH * 0.22f)
            val arcAlpha = (0.35f + effectivePull * 0.55f).coerceIn(0f, 1f)
            val arcPath = Path().apply {
                moveTo(leftCoil.x, leftCoil.y)
                val ctrlY = minOf(leftCoil.y, rightCoil.y) - (16.dp.toPx() + sin(wavePhase * 2f * PI.toFloat()) * 6.dp.toPx())
                quadraticTo(cx, ctrlY, rightCoil.x, rightCoil.y)
            }
            drawPath(
                path = arcPath,
                brush = Brush.horizontalGradient(listOf(primaryGlow.copy(alpha = arcAlpha), Color.White, secondaryGlow.copy(alpha = arcAlpha))),
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                alpha = 0.28f
            )
            drawPath(
                path = arcPath,
                brush = Brush.horizontalGradient(listOf(primaryGlow, Color.White, secondaryGlow)),
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                alpha = arcAlpha
            )

            // Left Phone (Host / This Phone)
            drawSculptedGlassPhone(
                center = leftCenter,
                phoneW = phoneW,
                phoneH = phoneH,
                tiltDeg = -tilt,
                accentColor = primaryGlow,
                shimmerPhase = wavePhase,
                isActive = isHosting || isConnecting || isProximityLocked
            )

            // Right Phone (Peer Phone)
            drawSculptedGlassPhone(
                center = rightCenter,
                phoneW = phoneW,
                phoneH = phoneH,
                tiltDeg = tilt,
                accentColor = secondaryGlow,
                shimmerPhase = (wavePhase + 0.5f) % 1f,
                isActive = isConnecting || isProximityLocked
            )

            // Central Magnetic Energy Core
            val corePulse = 1f + sin(wavePhase * 2f * PI.toFloat()) * 0.16f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, primaryGlow.copy(alpha = 0.7f), Color.Transparent),
                    center = Offset(cx, cy - phoneH * 0.20f),
                    radius = 16.dp.toPx() * corePulse
                ),
                radius = 16.dp.toPx() * corePulse,
                center = Offset(cx, cy - phoneH * 0.20f)
            )
        }

        // Top Floating Glass Status Pill
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.12f))
                .border(0.7.dp, primaryGlow.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val dotColor = when {
                isProximityLocked || isConnecting -> Color(0xFF34D399)
                isHosting -> Color(0xFFFBBF24)
                nfcAvailable && nfcEnabled -> Color(0xFF60A5FA)
                else -> Color(0xFFF87171)
            }
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFF8FAFC),
                fontWeight = FontWeight.SemiBold
            )
        }

        // Bottom Guidance Strip
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.78f),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSculptedGlassPhone(
    center: Offset,
    phoneW: Float,
    phoneH: Float,
    tiltDeg: Float,
    accentColor: Color,
    shimmerPhase: Float,
    isActive: Boolean
) {
    rotate(degrees = tiltDeg, pivot = center) {
        val topLeft = Offset(center.x - phoneW / 2f, center.y - phoneH / 2f)
        val corner = CornerRadius(14.dp.toPx())

        // Ambient glow behind phone
        if (isActive) {
            drawRoundRect(
                color = accentColor.copy(alpha = 0.24f),
                topLeft = Offset(topLeft.x - 4.dp.toPx(), topLeft.y - 4.dp.toPx()),
                size = Size(phoneW + 8.dp.toPx(), phoneH + 8.dp.toPx()),
                cornerRadius = CornerRadius(17.dp.toPx())
            )
        }

        // Frosted glass body
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF283248),
                    Color(0xFF171E2E),
                    Color(0xFF101624)
                ),
                start = topLeft,
                end = Offset(topLeft.x + phoneW, topLeft.y + phoneH)
            ),
            topLeft = topLeft,
            size = Size(phoneW, phoneH),
            cornerRadius = corner
        )

        // Luminous glass rim border
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.65f),
                    accentColor.copy(alpha = 0.72f),
                    Color.White.copy(alpha = 0.20f)
                ),
                start = topLeft,
                end = Offset(topLeft.x + phoneW, topLeft.y + phoneH)
            ),
            topLeft = topLeft,
            size = Size(phoneW, phoneH),
            cornerRadius = corner,
            style = Stroke(width = 1.6.dp.toPx())
        )

        // Camera island module (back of phone)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.14f),
            topLeft = Offset(topLeft.x + 8.dp.toPx(), topLeft.y + 8.dp.toPx()),
            size = Size(17.dp.toPx(), 21.dp.toPx()),
            cornerRadius = CornerRadius(6.dp.toPx())
        )
        drawCircle(
            color = accentColor.copy(alpha = 0.85f),
            radius = 2.6.dp.toPx(),
            center = Offset(topLeft.x + 14.dp.toPx(), topLeft.y + 14.dp.toPx())
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.55f),
            radius = 2.2.dp.toPx(),
            center = Offset(topLeft.x + 14.dp.toPx(), topLeft.y + 23.dp.toPx())
        )

        // Glowing NFC Antenna Coil Pulse in upper center
        val coilCenter = Offset(center.x, center.y - 4.dp.toPx())
        val pulseR = 9.dp.toPx() + sin(shimmerPhase * 2f * PI.toFloat()) * 2.5.dp.toPx()
        drawCircle(
            color = accentColor.copy(alpha = if (isActive) 0.42f else 0.18f),
            radius = pulseR,
            center = coilCenter,
            style = Stroke(width = 1.5.dp.toPx())
        )
        drawCircle(
            color = if (isActive) Color.White else accentColor.copy(alpha = 0.8f),
            radius = 3.5.dp.toPx(),
            center = coilCenter
        )

        // Specular diagonal glass sheen
        val sweepY = topLeft.y + phoneH * shimmerPhase
        drawLine(
            color = Color.White.copy(alpha = 0.18f),
            start = Offset(topLeft.x + 6.dp.toPx(), sweepY),
            end = Offset(topLeft.x + phoneW - 6.dp.toPx(), (sweepY - 14.dp.toPx()).coerceAtLeast(topLeft.y + 4.dp.toPx())),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

/**
 * High-contrast, strictly ISO/IEC 18004 compliant QR Code Card (4-module pure white quiet zone,
 * zero center obstructions so our offline camera QR decoder locks on in <15ms!).
 */
@Composable
fun SyncQrCodeCard(
    payloadUri: String,
    pin: String,
    opticalTag: String,
    channelSummary: String,
    qrSize: Dp = 204.dp,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val matrix = remember(payloadUri) { LumaQrCodeGenerator.encode(payloadUri) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(luma.subtleFill)
            .border(0.8.dp, luma.champagne.copy(alpha = 0.34f), RoundedCornerShape(22.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (matrix != null) {
            Box(
                modifier = Modifier
                    .size(qrSize)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(16.dp))
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val quiet = 4
                    val totalModules = matrix.size + quiet * 2
                    val cell = size.width / totalModules.toFloat()
                    for (y in 0 until matrix.size) {
                        for (x in 0 until matrix.size) {
                            if (matrix.get(x, y)) {
                                drawRect(
                                    color = Color(0xFF0A0D14),
                                    topLeft = Offset((x + quiet) * cell, (y + quiet) * cell),
                                    size = Size(cell + 0.45f, cell + 0.45f)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "6 位安全配对码（另一台可直接输入）",
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = pin.chunked(3).joinToString(" "),
            style = MaterialTheme.typography.headlineMedium.copy(
                fontFeatureSettings = "tnum",
                letterSpacing = 5.sp
            ),
            color = luma.champagne,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(luma.subtleFill)
                .border(0.6.dp, luma.hairline, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = opticalTag,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum"
                ),
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "已内置全通道票据：$channelSummary",
            style = MaterialTheme.typography.labelSmall,
            color = luma.textTertiary,
            textAlign = TextAlign.Center
        )
    }
}
