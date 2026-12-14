package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sync.SyncTransferDirection
import com.example.sync.SyncTransferProgress
import com.example.sync.SyncTransportChannel
import com.example.ui.components.LumaIcons
import com.example.ui.theme.LocalLumaColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-frame-rate directional Transfer & Receive energy stage for Dual-Phone Sync:
 *  - CONNECTING / HANDSHAKING: Dual magnetic arcs reaching from both phones into a central HMAC lock ring
 *  - SENDING: Luminous Champagne-Gold kinetic particle stream flowing Left -> Right with emitter ripples
 *  - RECEIVING: Vibrant Emerald-Green kinetic particle stream flowing Right -> Left with absorption glow
 *  - DIFFING: Champagne + Emerald twin-helix converging into a central deduplication crystal
 *  - COMPLETED: Spring shockwave burst + emerald seal
 */
@Composable
fun SyncTransferBeamStage(
    progress: SyncTransferProgress,
    localDeviceName: String,
    statusMessage: String,
    activeFailoverNote: String?,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val dir = progress.direction

    val infinite = rememberInfiniteTransition(label = "sync_transfer_beam")
    val streamPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "stream_phase"
    )
    val pulsePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_phase"
    )

    val phaseShockwave = remember { Animatable(0f) }
    LaunchedEffect(dir) {
        haptic.performHapticFeedback(
            if (dir == SyncTransferDirection.COMPLETED) HapticFeedbackType.LongPress
            else HapticFeedbackType.TextHandleMove
        )
        phaseShockwave.snapTo(0f)
        phaseShockwave.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    val animatedFraction by animateFloatAsState(
        targetValue = when (dir) {
            SyncTransferDirection.SENDING, SyncTransferDirection.RECEIVING ->
                if (progress.totalBytes > 0L) progress.fraction.coerceIn(0.06f, 1f) else 0.35f + 0.35f * pulsePhase
            SyncTransferDirection.DIFFING -> 0.88f
            SyncTransferDirection.COMPLETED -> 1f
            SyncTransferDirection.HANDSHAKING -> 0.25f
            SyncTransferDirection.CONNECTING -> 0.12f
        },
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "transfer_fraction"
    )

    val primaryAccent by animateColorAsState(
        targetValue = when (dir) {
            SyncTransferDirection.SENDING -> luma.champagne
            SyncTransferDirection.RECEIVING -> luma.incomeGreen
            SyncTransferDirection.DIFFING -> luma.sapphire
            SyncTransferDirection.COMPLETED -> luma.incomeGreen
            SyncTransferDirection.CONNECTING, SyncTransferDirection.HANDSHAKING -> luma.champagne
        },
        animationSpec = tween(260),
        label = "transfer_accent"
    )

    val directionBadge = when (dir) {
        SyncTransferDirection.CONNECTING -> "建立直连通道"
        SyncTransferDirection.HANDSHAKING -> "HMAC 加密握手"
        SyncTransferDirection.SENDING -> "正在发送本机数据 →"
        SyncTransferDirection.RECEIVING -> "← 正在接收对端数据"
        SyncTransferDirection.DIFFING -> "智能比对与去重中"
        SyncTransferDirection.COMPLETED -> "双向传输已完成"
    }

    val channelIcon = when (progress.channel) {
        SyncTransportChannel.LAN_WIFI -> LumaIcons.Wifi
        SyncTransportChannel.WIFI_DIRECT -> LumaIcons.Sensors
        SyncTransportChannel.BLUETOOTH -> LumaIcons.Bluetooth
    }

    val peerLabel = progress.peerName.ifBlank { "对端光羽手机" }
    val localLabel = localDeviceName.ifBlank { "本机" }
    val champagne = luma.champagne
    val emerald = luma.incomeGreen
    val sapphire = luma.sapphire
    val phoneSurface = luma.glassSurface
    val phoneBorder = luma.glassBorderSubtle

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sync_transfer_beam_stage"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top status pill row: Direction badge + Active Channel chip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(primaryAccent.copy(alpha = 0.16f))
                    .border(0.8.dp, primaryAccent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(primaryAccent)
                )
                Text(
                    text = directionBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = primaryAccent,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(luma.glassSurface.copy(alpha = 0.72f))
                    .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(999.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = channelIcon,
                    contentDescription = progress.channel.shortLabel,
                    tint = luma.textSecondary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = progress.channel.shortLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Main 120Hz Sculpted Dual-Device Kinetic Beam Stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            primaryAccent.copy(alpha = 0.14f + 0.06f * pulsePhase),
                            luma.glassSurface.copy(alpha = 0.65f),
                            luma.glassSurface.copy(alpha = 0.35f)
                        )
                    )
                )
                .border(
                    width = 0.9.dp,
                    color = primaryAccent.copy(alpha = 0.32f),
                    shape = RoundedCornerShape(22.dp)
                )
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val leftCenter = Offset(w * 0.19f, h * 0.45f)
                val rightCenter = Offset(w * 0.81f, h * 0.45f)
                val midCenter = Offset(w * 0.50f, h * 0.45f)
                val phoneW = (w * 0.145f).coerceIn(44f, 62f)
                val phoneH = phoneW * 1.62f

                // Subtle ambient bridge rail
                drawLine(
                    color = phoneBorder.copy(alpha = 0.35f),
                    start = Offset(leftCenter.x + phoneW * 0.6f, leftCenter.y),
                    end = Offset(rightCenter.x - phoneW * 0.6f, rightCenter.y),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )

                when (dir) {
                    SyncTransferDirection.CONNECTING, SyncTransferDirection.HANDSHAKING -> {
                        drawHandshakeConduit(
                            left = leftCenter,
                            right = rightCenter,
                            mid = midCenter,
                            phoneHalfW = phoneW * 0.56f,
                            phase = streamPhase,
                            pulse = pulsePhase,
                            accent = champagne,
                            secondary = emerald,
                            isHandshaking = dir == SyncTransferDirection.HANDSHAKING
                        )
                    }
                    SyncTransferDirection.SENDING -> {
                        drawDirectionalEnergyStream(
                            from = Offset(leftCenter.x + phoneW * 0.55f, leftCenter.y),
                            to = Offset(rightCenter.x - phoneW * 0.55f, rightCenter.y),
                            phase = streamPhase,
                            pulse = pulsePhase,
                            color = champagne,
                            glowColor = Color(0xFFFFE5A8),
                            leftToRight = true
                        )
                        // Emitter outward pulse on left phone
                        drawRippleHalo(leftCenter, phoneH * 0.55f, streamPhase, champagne)
                        drawRippleHalo(rightCenter, phoneH * 0.48f, (streamPhase + 0.5f) % 1f, champagne.copy(alpha = 0.7f))
                    }
                    SyncTransferDirection.RECEIVING -> {
                        drawDirectionalEnergyStream(
                            from = Offset(rightCenter.x - phoneW * 0.55f, rightCenter.y),
                            to = Offset(leftCenter.x + phoneW * 0.55f, leftCenter.y),
                            phase = streamPhase,
                            pulse = pulsePhase,
                            color = emerald,
                            glowColor = Color(0xFFA7F3D0),
                            leftToRight = false
                        )
                        // Absorption ripple around left phone (receiving!)
                        drawRippleHalo(leftCenter, phoneH * 0.60f, (1f - streamPhase), emerald)
                        drawRippleHalo(rightCenter, phoneH * 0.45f, streamPhase, emerald.copy(alpha = 0.65f))
                    }
                    SyncTransferDirection.DIFFING -> {
                        drawDiffHelix(
                            left = Offset(leftCenter.x + phoneW * 0.55f, leftCenter.y),
                            right = Offset(rightCenter.x - phoneW * 0.55f, rightCenter.y),
                            mid = midCenter,
                            phase = streamPhase,
                            champagne = champagne,
                            emerald = emerald,
                            sapphire = sapphire
                        )
                    }
                    SyncTransferDirection.COMPLETED -> {
                        val burst = phaseShockwave.value
                        drawCircle(
                            color = emerald.copy(alpha = ((1f - burst) * 0.48f).coerceAtLeast(0f)),
                            radius = (w * 0.42f) * burst,
                            center = midCenter,
                            style = Stroke(width = 4.5f)
                        )
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(champagne.copy(alpha = 0.7f), emerald, champagne.copy(alpha = 0.7f)),
                                startX = leftCenter.x,
                                endX = rightCenter.x
                            ),
                            start = Offset(leftCenter.x + phoneW * 0.56f, leftCenter.y),
                            end = Offset(rightCenter.x - phoneW * 0.56f, rightCenter.y),
                            strokeWidth = 5f,
                            cap = StrokeCap.Round
                        )
                    }
                }

                // Draw Left Phone (Local) & Right Phone (Peer)
                val leftActive = dir == SyncTransferDirection.SENDING ||
                    dir == SyncTransferDirection.RECEIVING ||
                    dir == SyncTransferDirection.COMPLETED
                val rightActive = dir == SyncTransferDirection.SENDING ||
                    dir == SyncTransferDirection.RECEIVING ||
                    dir == SyncTransferDirection.HANDSHAKING ||
                    dir == SyncTransferDirection.COMPLETED

                drawSculptedPhoneNode(
                    center = leftCenter,
                    phoneW = phoneW,
                    phoneH = phoneH,
                    accent = when (dir) {
                        SyncTransferDirection.RECEIVING -> emerald
                        SyncTransferDirection.COMPLETED -> emerald
                        else -> champagne
                    },
                    surfaceColor = phoneSurface,
                    borderColor = phoneBorder,
                    active = leftActive,
                    progressRing = if (dir == SyncTransferDirection.SENDING || dir == SyncTransferDirection.RECEIVING) animatedFraction else 0f,
                    pulse = pulsePhase
                )
                drawSculptedPhoneNode(
                    center = rightCenter,
                    phoneW = phoneW,
                    phoneH = phoneH,
                    accent = when (dir) {
                        SyncTransferDirection.SENDING -> champagne
                        SyncTransferDirection.RECEIVING -> emerald
                        SyncTransferDirection.COMPLETED -> emerald
                        else -> sapphire
                    },
                    surfaceColor = phoneSurface,
                    borderColor = phoneBorder,
                    active = rightActive,
                    progressRing = if (dir == SyncTransferDirection.SENDING) animatedFraction else 0f,
                    pulse = 1f - pulsePhase
                )
            }

            // Bottom labels anchored cleanly under the two phones
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "本机 · $localLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = peerLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Byte-level progress bar + live transfer telemetry
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(luma.glassSurface.copy(alpha = 0.85f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedFraction.coerceIn(0.05f, 1f))
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = 0.72f),
                                    primaryAccent
                                )
                            )
                        )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (progress.totalBytes > 0L &&
                    (dir == SyncTransferDirection.SENDING || dir == SyncTransferDirection.RECEIVING)
                ) {
                    Spacer(modifier = Modifier.width(10.dp))
                    val pct = (progress.fraction * 100f).toInt().coerceIn(0, 100)
                    Text(
                        text = "${formatSyncBytes(progress.bytesTransferred)} / ${formatSyncBytes(progress.totalBytes)} · $pct%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = primaryAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (!activeFailoverNote.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(luma.champagne.copy(alpha = 0.14f))
                    .border(0.8.dp, luma.champagne.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "自动兜底切换：$activeFailoverNote",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

private fun DrawScope.drawDirectionalEnergyStream(
    from: Offset,
    to: Offset,
    phase: Float,
    pulse: Float,
    color: Color,
    glowColor: Color,
    leftToRight: Boolean
) {
    val spanX = to.x - from.x
    val arcLift = if (leftToRight) -size.height * 0.16f else size.height * 0.16f

    // Soft outer plasma ribbon
    val ribbonPath = Path().apply {
        moveTo(from.x, from.y)
        quadraticTo(
            (from.x + to.x) * 0.5f,
            from.y + arcLift,
            to.x,
            to.y
        )
    }
    drawPath(
        path = ribbonPath,
        brush = Brush.linearGradient(
            colors = listOf(color.copy(alpha = 0.15f), color.copy(alpha = 0.62f), color.copy(alpha = 0.15f)),
            start = from,
            end = to
        ),
        style = Stroke(width = 14f + 4f * pulse, cap = StrokeCap.Round)
    )
    drawPath(
        path = ribbonPath,
        brush = Brush.linearGradient(
            colors = listOf(color.copy(alpha = 0.35f), glowColor.copy(alpha = 0.95f), color.copy(alpha = 0.35f)),
            start = from,
            end = to
        ),
        style = Stroke(width = 3.5f, cap = StrokeCap.Round)
    )

    // 14 directional kinetic light droplets moving smoothly from -> to
    val dropletCount = 14
    val control = Offset((from.x + to.x) * 0.5f, from.y + arcLift)
    for (i in 0 until dropletCount) {
        val t = (phase + i.toFloat() / dropletCount) % 1f
        val pt = quadBezier(from, control, to, t)
        val tailT = (t - 0.085f).coerceAtLeast(0f)
        val tailPt = quadBezier(from, control, to, tailT)

        val edgeFade = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val radius = (3.4f + 4.0f * edgeFade) * (if (i % 3 == 0) 1.25f else 0.9f)

        // Feathered comet trail
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(color.copy(alpha = 0f), color.copy(alpha = 0.78f * edgeFade)),
                start = tailPt,
                end = pt
            ),
            start = tailPt,
            end = pt,
            strokeWidth = radius * 1.15f,
            cap = StrokeCap.Round
        )
        // Bright core droplet
        drawCircle(
            color = color.copy(alpha = 0.42f * edgeFade),
            radius = radius * 1.9f,
            center = pt
        )
        drawCircle(
            color = glowColor.copy(alpha = 0.96f * edgeFade),
            radius = radius,
            center = pt
        )
    }

    // 3 gliding directional chevron arrowheads along the center chord for instant directional legibility
    val dirSign = if (leftToRight) 1f else -1f
    for (c in 0 until 3) {
        val ct = (phase + c * 0.333f) % 1f
        val cx = from.x + spanX * ct
        val cy = from.y + (arcLift * 0.5f) * sin(ct * PI).toFloat()
        val alpha = sin(ct * PI).toFloat().coerceIn(0f, 1f) * 0.85f
        val chevron = Path().apply {
            moveTo(cx - dirSign * 7f, cy - 7f)
            lineTo(cx + dirSign * 4f, cy)
            lineTo(cx - dirSign * 7f, cy + 7f)
        }
        drawPath(
            path = chevron,
            color = glowColor.copy(alpha = alpha),
            style = Stroke(width = 2.6f, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawHandshakeConduit(
    left: Offset,
    right: Offset,
    mid: Offset,
    phoneHalfW: Float,
    phase: Float,
    pulse: Float,
    accent: Color,
    secondary: Color,
    isHandshaking: Boolean
) {
    val startL = Offset(left.x + phoneHalfW, left.y)
    val startR = Offset(right.x - phoneHalfW, right.y)

    // Twin magnetic probes converging toward center
    val t = phase
    val probeL = Offset(startL.x + (mid.x - startL.x) * t, left.y)
    val probeR = Offset(startR.x + (mid.x - startR.x) * t, right.y)

    drawLine(
        brush = Brush.linearGradient(listOf(accent.copy(alpha = 0.1f), accent.copy(alpha = 0.85f)), startL, probeL),
        start = startL,
        end = probeL,
        strokeWidth = 4.5f,
        cap = StrokeCap.Round
    )
    drawLine(
        brush = Brush.linearGradient(listOf(secondary.copy(alpha = 0.1f), secondary.copy(alpha = 0.85f)), startR, probeR),
        start = startR,
        end = probeR,
        strokeWidth = 4.5f,
        cap = StrokeCap.Round
    )
    drawCircle(color = accent, radius = 5.5f, center = probeL)
    drawCircle(color = secondary, radius = 5.5f, center = probeR)

    // Central HMAC shield resonance ring
    val ringR = 16f + 6f * pulse
    drawCircle(
        color = (if (isHandshaking) secondary else accent).copy(alpha = 0.22f),
        radius = ringR * 1.45f,
        center = mid
    )
    drawCircle(
        color = if (isHandshaking) secondary else accent,
        radius = ringR,
        center = mid,
        style = Stroke(width = 2.6f)
    )
    // Spinning verification arc
    drawArc(
        color = Color.White.copy(alpha = 0.85f),
        startAngle = phase * 360f,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = Offset(mid.x - ringR, mid.y - ringR),
        size = Size(ringR * 2f, ringR * 2f),
        style = Stroke(width = 3.2f, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawDiffHelix(
    left: Offset,
    right: Offset,
    mid: Offset,
    phase: Float,
    champagne: Color,
    emerald: Color,
    sapphire: Color
) {
    // Orbiting twin particles merging into central prism
    val count = 10
    for (i in 0 until count) {
        val angle = (phase * 2f * PI + i * (2f * PI / count)).toFloat()
        val rx = (right.x - left.x) * 0.28f
        val ry = size.height * 0.17f
        val pt = Offset(mid.x + cos(angle) * rx, mid.y + sin(angle) * ry)
        val dotColor = if (i % 2 == 0) champagne else emerald
        drawCircle(color = dotColor.copy(alpha = 0.3f), radius = 8.5f, center = pt)
        drawCircle(color = dotColor, radius = 4.2f, center = pt)
    }
    // Central deduplication crystal
    val d = 15f
    val diamond = Path().apply {
        moveTo(mid.x, mid.y - d)
        lineTo(mid.x + d, mid.y)
        lineTo(mid.x, mid.y + d)
        lineTo(mid.x - d, mid.y)
        close()
    }
    drawPath(path = diamond, color = sapphire.copy(alpha = 0.26f))
    drawPath(path = diamond, color = sapphire, style = Stroke(width = 2.6f))
}

private fun DrawScope.drawRippleHalo(
    center: Offset,
    maxRadius: Float,
    progress: Float,
    color: Color
) {
    val r = maxRadius * (0.55f + 0.65f * progress)
    val alpha = ((1f - progress) * 0.48f).coerceIn(0f, 0.48f)
    drawCircle(
        color = color.copy(alpha = alpha),
        radius = r,
        center = center,
        style = Stroke(width = 2.4f)
    )
}

private fun DrawScope.drawSculptedPhoneNode(
    center: Offset,
    phoneW: Float,
    phoneH: Float,
    accent: Color,
    surfaceColor: Color,
    borderColor: Color,
    active: Boolean,
    progressRing: Float,
    pulse: Float
) {
    val topLeft = Offset(center.x - phoneW * 0.5f, center.y - phoneH * 0.5f)
    val corner = CornerRadius(phoneW * 0.24f, phoneW * 0.24f)

    // Soft glowing aura behind active phone
    if (active) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.28f + 0.10f * pulse), Color.Transparent),
                center = center,
                radius = phoneH * 0.78f
            ),
            radius = phoneH * 0.78f,
            center = center
        )
    }

    // Phone glass body
    drawRoundRect(
        color = surfaceColor.copy(alpha = 0.92f),
        topLeft = topLeft,
        size = Size(phoneW, phoneH),
        cornerRadius = corner
    )
    drawRoundRect(
        color = if (active) accent.copy(alpha = 0.85f) else borderColor,
        topLeft = topLeft,
        size = Size(phoneW, phoneH),
        cornerRadius = corner,
        style = Stroke(width = if (active) 2.5f else 1.5f)
    )

    // Dynamic island pill & ledger mini-bars inside the sculpted phone
    val pillW = phoneW * 0.34f
    drawRoundRect(
        color = accent.copy(alpha = 0.55f),
        topLeft = Offset(center.x - pillW * 0.5f, topLeft.y + phoneH * 0.11f),
        size = Size(pillW, 4f),
        cornerRadius = CornerRadius(4f, 4f)
    )
    for (row in 0 until 3) {
        val barW = phoneW * (0.58f - row * 0.11f)
        val barY = topLeft.y + phoneH * (0.34f + row * 0.16f)
        drawRoundRect(
            color = accent.copy(alpha = if (active) 0.52f - row * 0.1f else 0.22f),
            topLeft = Offset(center.x - phoneW * 0.29f, barY),
            size = Size(barW, 5f),
            cornerRadius = CornerRadius(3f, 3f)
        )
    }

    // Optional circular progress arc wrapping active phone
    if (progressRing > 0.01f) {
        val ringR = phoneH * 0.62f
        drawArc(
            color = accent.copy(alpha = 0.92f),
            startAngle = -90f,
            sweepAngle = 360f * progressRing.coerceIn(0.05f, 1f),
            useCenter = false,
            topLeft = Offset(center.x - ringR, center.y - ringR),
            size = Size(ringR * 2f, ringR * 2f),
            style = Stroke(width = 3.0f, cap = StrokeCap.Round)
        )
    }
}

private fun quadBezier(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    val x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x
    val y = u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y
    return Offset(x, y)
}

internal fun formatSyncBytes(bytes: Long): String {
    if (bytes < 1024L) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1fKB", kb)
    return String.format(Locale.US, "%.2fMB", kb / 1024.0)
}
