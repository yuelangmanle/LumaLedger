package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sync.SyncTransferDirection
import com.example.sync.SyncTransferProgress
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hyper-Kinetic Liquid Glass Quantum Conduit Transfer Animation (v5.0.0).
 *
 * Replaces muted static lines with an unmistakable, vivid dark-glass energy conduit:
 *  - CONNECTING / HANDSHAKING: Sweeping dual radar filaments + spinning quantum AES-256 lock core.
 *  - SENDING (Local -> Peer): 3 braided champagne-amber plasma ribbons + 18 comet-tailed orbs racing L->R
 *    + live impact shockwave ripples bursting off the peer phone!
 *  - RECEIVING (Peer -> Local): 3 braided emerald-cyan plasma ribbons + 18 luminous orbs racing R->L
 *    + live emerald shockwaves blooming on the local phone!
 *  - DIFFING: Interlocking double-helix DNA energy vortex converging into a glowing prism deduplicator!
 *  - COMPLETED: Explosive radial supernova starburst + emerald lock seal!
 */
@Composable
fun SyncTransferBeamStage(
    progress: SyncTransferProgress,
    localDeviceName: String,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "quantum_transfer_conduit")

    val streamPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (progress.direction) {
                    SyncTransferDirection.SENDING, SyncTransferDirection.RECEIVING -> 880
                    SyncTransferDirection.DIFFING -> 1150
                    else -> 1450
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "stream_phase"
    )
    val spinDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin_deg"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 760, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val animatedFraction by animateFloatAsState(
        targetValue = when (progress.direction) {
            SyncTransferDirection.CONNECTING -> 0.16f
            SyncTransferDirection.HANDSHAKING -> 0.34f
            SyncTransferDirection.SENDING, SyncTransferDirection.RECEIVING -> 0.35f + progress.fraction * 0.50f
            SyncTransferDirection.DIFFING -> 0.92f
            SyncTransferDirection.COMPLETED -> 1f
        },
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "progress_frac"
    )

    val completionBurst = remember { Animatable(0f) }
    LaunchedEffect(progress.direction) {
        if (progress.direction == SyncTransferDirection.COMPLETED) {
            completionBurst.snapTo(0.01f)
            completionBurst.animateTo(1f, animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing))
        } else {
            completionBurst.snapTo(0f)
        }
    }

    val goldPrimary = Color(0xFFF6C667)
    val goldHot = Color(0xFFFFE7B3)
    val emeraldPrimary = Color(0xFF34D399)
    val cyanPrimary = Color(0xFF38BDF8)
    val violetPrimary = Color(0xFFA78BFA)

    val activeColor = when (progress.direction) {
        SyncTransferDirection.SENDING -> goldPrimary
        SyncTransferDirection.RECEIVING -> emeraldPrimary
        SyncTransferDirection.DIFFING -> cyanPrimary
        SyncTransferDirection.COMPLETED -> emeraldPrimary
        else -> goldPrimary
    }
    val secondaryColor = when (progress.direction) {
        SyncTransferDirection.SENDING -> Color(0xFFF59E0B)
        SyncTransferDirection.RECEIVING -> cyanPrimary
        SyncTransferDirection.DIFFING -> violetPrimary
        SyncTransferDirection.COMPLETED -> goldPrimary
        else -> cyanPrimary
    }

    val directionBadge = when (progress.direction) {
        SyncTransferDirection.CONNECTING -> "建立极速通道"
        SyncTransferDirection.HANDSHAKING -> "AES-256-GCM 密钥握手"
        SyncTransferDirection.SENDING -> "高速发送中 →"
        SyncTransferDirection.RECEIVING -> "← 高速接收中"
        SyncTransferDirection.DIFFING -> "双端智能去重引擎"
        SyncTransferDirection.COMPLETED -> "加密传输完成"
    }

    val telemetryLabel = remember(progress.bytesTransferred, progress.totalBytes, progress.speedBytesPerSec, progress.direction) {
        val sizePart = if (progress.totalBytes > 0L) {
            "${formatCompactBytes(progress.bytesTransferred)} / ${formatCompactBytes(progress.totalBytes)}"
        } else ""
        val speedPart = if (progress.speedBytesPerSec > 0L &&
            (progress.direction == SyncTransferDirection.SENDING || progress.direction == SyncTransferDirection.RECEIVING)
        ) {
            "${formatCompactBytes(progress.speedBytesPerSec)}/s"
        } else ""
        listOf(sizePart, speedPart).filter { it.isNotBlank() }.joinToString(" · ")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF0C1220), Color(0xFF141D30), Color(0xFF0B131E))
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        activeColor.copy(alpha = 0.56f),
                        Color.White.copy(alpha = 0.14f),
                        secondaryColor.copy(alpha = 0.48f)
                    )
                ),
                shape = RoundedCornerShape(26.dp)
            )
            .padding(14.dp)
    ) {
        // Top HUD: Direction Pill + AES-256 Badge + Live Channel
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(activeColor.copy(alpha = 0.16f))
                    .border(0.8.dp, activeColor.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(activeColor)
                )
                Text(
                    text = directionBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFF8FAFC),
                    fontWeight = FontWeight.Bold
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (progress.isEndToEndEncrypted) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(emeraldPrimary.copy(alpha = 0.15f))
                            .border(0.6.dp, emeraldPrimary.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "E2EE 加密",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFA7F3D0),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = progress.channel.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.90f),
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Main Hyper-Kinetic Quantum Conduit Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(166.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black.copy(alpha = 0.26f))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cy = size.height * 0.45f
                val leftX = size.width * 0.16f
                val rightX = size.width * 0.84f
                val midX = size.width * 0.5f
                val span = rightX - leftX

                // Background ambient aurora clouds behind endpoints & center
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(activeColor.copy(alpha = 0.30f * pulse), Color.Transparent),
                        center = Offset(midX, cy),
                        radius = size.height * 0.68f
                    ),
                    radius = size.height * 0.68f,
                    center = Offset(midX, cy)
                )

                val beamStart = leftX + 26.dp.toPx()
                val beamEnd = rightX - 26.dp.toPx()
                val beamSpan = (beamEnd - beamStart).coerceAtLeast(10f)

                when (progress.direction) {
                    SyncTransferDirection.SENDING, SyncTransferDirection.RECEIVING -> {
                        val isSending = progress.direction == SyncTransferDirection.SENDING
                        val dirSign = if (isSending) 1f else -1f
                        val impactX = if (isSending) rightX else leftX
                        val sourceX = if (isSending) leftX else rightX

                        // 3 Braided Sinusoidal Plasma Energy Ribbons!
                        for (ribbon in 0..2) {
                            val amp = (6f + ribbon * 5.5f).dp.toPx()
                            val freq = 2.0f + ribbon * 0.65f
                            val phaseShift = ribbon * 2.1f
                            val path = Path()
                            val steps = 36
                            for (s in 0..steps) {
                                val t = s / steps.toFloat()
                                val x = beamStart + beamSpan * t
                                val envelope = sin(t * PI.toFloat()) // Taper smoothly into both phones
                                val wave = sin((t * freq * 2f * PI.toFloat()) - dirSign * streamPhase * 2f * PI.toFloat() + phaseShift)
                                val y = cy + wave * amp * envelope
                                if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            val ribbonColor = if (ribbon == 0) Color.White else if (ribbon == 1) activeColor else secondaryColor
                            drawPath(
                                path = path,
                                color = ribbonColor.copy(alpha = if (ribbon == 0) 0.55f else 0.32f),
                                style = Stroke(width = if (ribbon == 0) 3.dp.toPx() else 5.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        // 18 High-Velocity Comet-Tailed Data Orbs!
                        val cometCount = 18
                        for (i in 0 until cometCount) {
                            val rawT = (streamPhase * 1.4f + i / cometCount.toFloat()) % 1f
                            val t = if (isSending) rawT else (1f - rawT)
                            val laneOffset = ((i % 5) - 2) * 5.dp.toPx() * sin(t * PI.toFloat())
                            val x = beamStart + beamSpan * t
                            val y = cy + laneOffset + sin(t * 4f * PI.toFloat() + i) * 3.dp.toPx() * sin(t * PI.toFloat())
                            val tailLen = (18f + (i % 3) * 8f).dp.toPx() * dirSign
                            val tailStartX = (x - tailLen).coerceIn(beamStart, beamEnd)
                            val edgeFade = sin(rawT * PI.toFloat()).coerceIn(0.15f, 1f)
                            val orbColor = if (i % 3 == 0) goldHot else if (i % 2 == 0) activeColor else secondaryColor

                            // Glowing comet tail
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    colors = if (isSending) {
                                        listOf(Color.Transparent, orbColor.copy(alpha = 0.85f * edgeFade))
                                    } else {
                                        listOf(orbColor.copy(alpha = 0.85f * edgeFade), Color.Transparent)
                                    },
                                    startX = minOf(tailStartX, x),
                                    endX = maxOf(tailStartX, x)
                                ),
                                start = Offset(tailStartX, y),
                                end = Offset(x, y),
                                strokeWidth = (3.4f - (i % 2) * 0.8f).dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            // Comet head glow + white hot core
                            drawCircle(
                                color = orbColor.copy(alpha = 0.45f * edgeFade),
                                radius = 7.dp.toPx(),
                                center = Offset(x, y)
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.95f * edgeFade),
                                radius = 2.6.dp.toPx(),
                                center = Offset(x, y)
                            )
                        }

                        // Energy Recoil & Impact Ripples on Target & Source Phones!
                        for (r in 0..1) {
                            val rp = (streamPhase + r * 0.5f) % 1f
                            val radius = (22f + rp * 34f).dp.toPx()
                            drawCircle(
                                color = activeColor.copy(alpha = (1f - rp) * 0.65f),
                                radius = radius,
                                center = Offset(impactX, cy),
                                style = Stroke(width = (3f - rp * 2f).dp.toPx())
                            )
                        }
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(activeColor.copy(alpha = 0.45f), Color.Transparent),
                                center = Offset(sourceX, cy),
                                radius = 38.dp.toPx() * pulse
                            ),
                            radius = 38.dp.toPx() * pulse,
                            center = Offset(sourceX, cy)
                        )
                    }

                    SyncTransferDirection.DIFFING -> {
                        // Interlocking Double-Helix DNA Energy Vortex converging into center prism!
                        for (strand in 0..1) {
                            val path = Path()
                            val steps = 40
                            for (s in 0..steps) {
                                val t = s / steps.toFloat()
                                val x = beamStart + beamSpan * t
                                val phase = t * 4f * PI.toFloat() + streamPhase * 2f * PI.toFloat() + strand * PI.toFloat()
                                val amp = 16.dp.toPx() * sin(t * PI.toFloat())
                                val y = cy + sin(phase) * amp
                                if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            val c = if (strand == 0) cyanPrimary else violetPrimary
                            drawPath(
                                path = path,
                                color = c.copy(alpha = 0.85f),
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                        // 16 Swirling Dedup Particles orbiting the central prism
                        for (p in 0 until 16) {
                            val ang = (spinDeg * PI.toFloat() / 180f) + p * (2f * PI.toFloat() / 16f)
                            val rad = (14f + (p % 4) * 7f).dp.toPx() * (0.85f + 0.15f * sin(streamPhase * 2f * PI.toFloat() + p))
                            val px = midX + cos(ang) * rad
                            val py = cy + sin(ang) * rad
                            drawCircle(
                                color = (if (p % 2 == 0) cyanPrimary else goldPrimary).copy(alpha = 0.85f),
                                radius = 2.6.dp.toPx(),
                                center = Offset(px, py)
                            )
                        }
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White, cyanPrimary, Color.Transparent),
                                center = Offset(midX, cy),
                                radius = 22.dp.toPx() * pulse
                            ),
                            radius = 22.dp.toPx() * pulse,
                            center = Offset(midX, cy)
                        )
                    }

                    SyncTransferDirection.COMPLETED -> {
                        // Solid Luminous Emerald-Gold Bridge
                        drawLine(
                            brush = Brush.horizontalGradient(listOf(goldPrimary, emeraldPrimary, cyanPrimary)),
                            start = Offset(beamStart, cy),
                            end = Offset(beamEnd, cy),
                            strokeWidth = 6.dp.toPx(),
                            cap = StrokeCap.Round,
                            alpha = 0.32f
                        )
                        drawLine(
                            brush = Brush.horizontalGradient(listOf(goldHot, Color.White, emeraldPrimary)),
                            start = Offset(beamStart, cy),
                            end = Offset(beamEnd, cy),
                            strokeWidth = 2.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        // Celebratory Supernova Starburst + Expanding Shockwave!
                        val b = completionBurst.value
                        val ringR = (18f + b * 54f).dp.toPx()
                        val fade = (1f - b).coerceIn(0f, 1f)
                        if (fade > 0.01f) {
                            drawCircle(
                                color = emeraldPrimary.copy(alpha = fade * 0.85f),
                                radius = ringR,
                                center = Offset(midX, cy),
                                style = Stroke(width = 4.dp.toPx() * fade)
                            )
                            for (k in 0 until 20) {
                                val a = k * (2f * PI.toFloat() / 20f)
                                drawLine(
                                    color = (if (k % 2 == 0) goldHot else emeraldPrimary).copy(alpha = fade),
                                    start = Offset(midX + cos(a) * ringR * 0.55f, cy + sin(a) * ringR * 0.55f),
                                    end = Offset(midX + cos(a) * ringR * 1.15f, cy + sin(a) * ringR * 1.15f),
                                    strokeWidth = 2.4.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                        // Glowing Emerald Seal Badge
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(emeraldPrimary, emeraldPrimary.copy(alpha = 0.25f), Color.Transparent),
                                center = Offset(midX, cy),
                                radius = 26.dp.toPx()
                            ),
                            radius = 26.dp.toPx(),
                            center = Offset(midX, cy)
                        )
                        drawCircle(color = emeraldPrimary, radius = 15.dp.toPx(), center = Offset(midX, cy))
                        val checkPath = Path().apply {
                            moveTo(midX - 6.dp.toPx(), cy)
                            lineTo(midX - 1.5.dp.toPx(), cy + 5.dp.toPx())
                            lineTo(midX + 7.dp.toPx(), cy - 5.dp.toPx())
                        }
                        drawPath(checkPath, Color.White, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
                    }

                    else -> {
                        // CONNECTING / HANDSHAKING: Converging Quantum Lock-On Arcs!
                        drawLine(
                            color = Color.White.copy(alpha = 0.18f),
                            start = Offset(beamStart, cy),
                            end = Offset(beamEnd, cy),
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        // Left & Right seeking laser pulses racing toward center
                        val seek = streamPhase
                        val leftOrbX = beamStart + (beamSpan * 0.5f) * seek
                        val rightOrbX = beamEnd - (beamSpan * 0.5f) * seek
                        drawLine(
                            brush = Brush.horizontalGradient(listOf(Color.Transparent, goldPrimary), beamStart, leftOrbX.coerceAtLeast(beamStart + 2f)),
                            start = Offset(beamStart, cy),
                            end = Offset(leftOrbX, cy),
                            strokeWidth = 3.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            brush = Brush.horizontalGradient(listOf(cyanPrimary, Color.Transparent), rightOrbX, beamEnd.coerceAtLeast(rightOrbX + 2f)),
                            start = Offset(rightOrbX, cy),
                            end = Offset(beamEnd, cy),
                            strokeWidth = 3.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawCircle(Color.White, 3.8.dp.toPx(), Offset(leftOrbX, cy))
                        drawCircle(Color.White, 3.8.dp.toPx(), Offset(rightOrbX, cy))

                        // Dual Counter-Rotating Gyroscope Rings at center
                        val gyroR = 18.dp.toPx()
                        drawArc(
                            color = goldPrimary,
                            startAngle = spinDeg,
                            sweepAngle = 120f,
                            useCenter = false,
                            topLeft = Offset(midX - gyroR, cy - gyroR),
                            size = Size(gyroR * 2, gyroR * 2),
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = cyanPrimary,
                            startAngle = -spinDeg * 1.4f,
                            sweepAngle = 110f,
                            useCenter = false,
                            topLeft = Offset(midX - gyroR * 0.68f, cy - gyroR * 0.68f),
                            size = Size(gyroR * 1.36f, gyroR * 1.36f),
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                // Draw Sculpted Glowing Endpoint Phones (Local on Left, Peer on Right)
                drawTransferNodePhone(
                    center = Offset(leftX, cy),
                    accent = goldPrimary,
                    fillLevel = animatedFraction,
                    isActive = progress.direction == SyncTransferDirection.SENDING || progress.direction == SyncTransferDirection.RECEIVING
                )
                drawTransferNodePhone(
                    center = Offset(rightX, cy),
                    accent = emeraldPrimary,
                    fillLevel = animatedFraction,
                    isActive = progress.direction == SyncTransferDirection.SENDING || progress.direction == SyncTransferDirection.RECEIVING
                )
            }

            // Bottom Device Labels & Telemetry
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "本机 · $localDeviceName",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFDE68A),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (telemetryLabel.isNotBlank()) {
                    Text(
                        text = telemetryLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = Color.White.copy(alpha = 0.85f),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
                Text(
                    text = progress.peerName.ifBlank { "对端手机" },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFA7F3D0),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Luminous Glowing Progress Bar + Percentage
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedFraction.coerceIn(0.06f, 1f))
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Brush.horizontalGradient(listOf(activeColor, Color.White.copy(alpha = 0.9f), secondaryColor)))
                )
            }
            Text(
                text = "${(animatedFraction * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = activeColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTransferNodePhone(
    center: Offset,
    accent: Color,
    fillLevel: Float,
    isActive: Boolean
) {
    val w = 36.dp.toPx()
    val h = 62.dp.toPx()
    val tl = Offset(center.x - w / 2f, center.y - h / 2f)
    val cr = CornerRadius(10.dp.toPx())

    if (isActive) {
        drawRoundRect(
            color = accent.copy(alpha = 0.28f),
            topLeft = Offset(tl.x - 4.dp.toPx(), tl.y - 4.dp.toPx()),
            size = Size(w + 8.dp.toPx(), h + 8.dp.toPx()),
            cornerRadius = CornerRadius(13.dp.toPx())
        )
    }

    drawRoundRect(
        brush = Brush.verticalGradient(listOf(Color(0xFF28344B), Color(0xFF141B2B))),
        topLeft = tl,
        size = Size(w, h),
        cornerRadius = cr
    )

    // Animated energy liquid fill rising inside the phone glass!
    val innerPad = 4.dp.toPx()
    val innerH = (h - innerPad * 2) * fillLevel.coerceIn(0.08f, 1f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.18f))
        ),
        topLeft = Offset(tl.x + innerPad, tl.y + h - innerPad - innerH),
        size = Size(w - innerPad * 2, innerH),
        cornerRadius = CornerRadius(6.dp.toPx())
    )

    // Specular border
    drawRoundRect(
        color = accent.copy(alpha = 0.90f),
        topLeft = tl,
        size = Size(w, h),
        cornerRadius = cr,
        style = Stroke(width = 1.6.dp.toPx())
    )

    // Top notch + glowing LED dot
    drawLine(
        color = Color.White.copy(alpha = 0.65f),
        start = Offset(center.x - 6.dp.toPx(), tl.y + 6.dp.toPx()),
        end = Offset(center.x + 6.dp.toPx(), tl.y + 6.dp.toPx()),
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round
    )
    // Tiny data lines inside screen
    for (row in 0..2) {
        val y = tl.y + 18.dp.toPx() + row * 10.dp.toPx()
        val halfW = if (row == 1) 7.dp.toPx() else 10.dp.toPx()
        drawLine(
            color = Color.White.copy(alpha = 0.55f),
            start = Offset(center.x - halfW, y),
            end = Offset(center.x + halfW, y),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

private fun formatCompactBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> "${bytes} B"
}
