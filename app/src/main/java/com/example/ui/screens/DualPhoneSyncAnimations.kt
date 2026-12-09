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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sync.LumaQrCodeGenerator
import com.example.sync.SyncPairingTicket
import com.example.sync.SyncTransportChannel
import com.example.ui.components.LumaIcons
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Physical & tactile NFC Tap-to-Pair stage:
 *  - Two frosted-glass phone silhouettes gliding back-to-back toward the top-rear NFC coil zone
 *  - Staggered concentric magnetic induction waves (calm breathing in standby, energetic while hosting)
 *  - Explosive magnetic lock-in shockwave burst + haptic pulse whenever [handshakeEventId] fires
 */
@Composable
fun NfcMagneticTapStage(
    isHosting: Boolean,
    isConnecting: Boolean,
    nfcAvailable: Boolean,
    nfcEnabled: Boolean,
    handshakeEventId: Long,
    activeChannels: List<SyncTransportChannel>,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val infinite = rememberInfiniteTransition(label = "nfc_magnetic_stage")

    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isHosting || isConnecting) 1900 else 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "nfc_wave_phase"
    )

    val approachCycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isHosting) 2400 else 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "nfc_approach"
    )

    val shockwave = remember { Animatable(1f) }
    LaunchedEffect(handshakeEventId) {
        if (handshakeEventId > 0L) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            shockwave.snapTo(0f)
            shockwave.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 780, easing = FastOutSlowInEasing)
            )
        }
    }

    val accent = when {
        !nfcAvailable || !nfcEnabled -> luma.textTertiary
        isConnecting -> luma.incomeGreen
        isHosting -> luma.champagne
        else -> luma.champagne.copy(alpha = 0.88f)
    }
    val secondaryGlow = if (isConnecting) luma.champagne else luma.incomeGreen
    val glassFill = luma.glassSurface
    val glassStroke = luma.glassBorderSubtle

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(206.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = if (isHosting || isConnecting) 0.16f else 0.09f),
                        Color.Transparent
                    )
                )
            )
            .border(
                width = 0.9.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.42f),
                        glassStroke.copy(alpha = 0.35f),
                        secondaryGlow.copy(alpha = 0.25f)
                    )
                ),
                shape = RoundedCornerShape(24.dp)
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.52f
            val minDim = size.minDimension

            // 1. Ambient magnetic core glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = if (isHosting || isConnecting) 0.28f else 0.14f),
                        secondaryGlow.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy - minDim * 0.08f),
                    radius = minDim * 0.54f
                ),
                radius = minDim * 0.54f,
                center = Offset(cx, cy - minDim * 0.08f)
            )

            // 2. Three staggered concentric magnetic induction ripples
            val rippleOrigin = Offset(cx, cy - minDim * 0.11f)
            val maxRippleRadius = minDim * 0.64f
            for (i in 0..2) {
                val p = (wavePhase + i * 0.333f) % 1f
                val radius = minDim * 0.08f + p * maxRippleRadius
                val alpha = ((1f - p) * (1f - p)) * if (isHosting || isConnecting) 0.58f else 0.34f
                drawCircle(
                    color = accent.copy(alpha = alpha),
                    radius = radius,
                    center = rippleOrigin,
                    style = Stroke(width = (2.4f - p * 1.4f).dp.toPx())
                )
            }

            // 3. Magnetic lock-in shockwave burst on real NFC handshake
            val burst = shockwave.value
            if (burst < 0.99f) {
                val burstRadius = minDim * (0.10f + burst * 0.78f)
                val burstAlpha = (1f - burst) * 0.92f
                drawCircle(
                    color = secondaryGlow.copy(alpha = burstAlpha),
                    radius = burstRadius,
                    center = rippleOrigin,
                    style = Stroke(width = (5.5f * (1f - burst * 0.65f)).dp.toPx())
                )
                drawCircle(
                    color = accent.copy(alpha = burstAlpha * 0.7f),
                    radius = burstRadius * 0.72f,
                    center = rippleOrigin,
                    style = Stroke(width = (3.2f * (1f - burst * 0.5f)).dp.toPx())
                )
            }

            // 4. Dual translucent glass phone silhouettes gliding back-to-back
            val lockSnap = if (burst < 0.99f) (1f - burst) else 0f
            val glide = if (isConnecting) 1f else (approachCycle * 0.78f + lockSnap * 0.22f).coerceIn(0f, 1f)
            val separation = (36.dp.toPx() * (1f - glide)) + 16.dp.toPx()
            val tiltDeg = 14f - glide * 7.5f
            val phoneW = 46.dp.toPx()
            val phoneH = 88.dp.toPx()

            // Left phone (this device)
            drawGlassPhoneSilhouette(
                center = Offset(cx - separation, cy + 4.dp.toPx()),
                width = phoneW,
                height = phoneH,
                rotationDeg = -tiltDeg,
                fillColor = glassFill.copy(alpha = 0.88f),
                borderColor = accent.copy(alpha = 0.72f),
                coilColor = accent,
                cameraOnLeft = true
            )

            // Right phone (peer device)
            drawGlassPhoneSilhouette(
                center = Offset(cx + separation, cy + 4.dp.toPx()),
                width = phoneW,
                height = phoneH,
                rotationDeg = tiltDeg,
                fillColor = glassFill.copy(alpha = 0.74f),
                borderColor = secondaryGlow.copy(alpha = 0.68f),
                coilColor = secondaryGlow,
                cameraOnLeft = false
            )

            // 5. Magnetic induction energy arcs bridging the NFC coils when phones approach
            if (glide > 0.35f) {
                val bridgeAlpha = ((glide - 0.35f) / 0.65f).coerceIn(0f, 1f) * 0.85f
                val coilY = cy - phoneH * 0.22f
                val arcCount = 3
                for (k in 0 until arcCount) {
                    val phaseOffset = sin((wavePhase * 2f * PI + k * 1.1).toFloat()) * 4.dp.toPx()
                    val r = (9 + k * 7).dp.toPx()
                    drawArc(
                        color = accent.copy(alpha = bridgeAlpha * (1f - k * 0.24f)),
                        startAngle = -55f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(cx - r, coilY - r + phaseOffset * 0.25f),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = secondaryGlow.copy(alpha = bridgeAlpha * (1f - k * 0.24f)),
                        startAngle = 125f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(cx - r, coilY - r - phaseOffset * 0.25f),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Top security badge pill
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(luma.glassSurface.copy(alpha = 0.84f))
                .border(0.7.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (nfcEnabled) luma.incomeGreen else luma.expenseCoral)
            )
            Text(
                text = when {
                    !nfcAvailable -> "此设备无 NFC 芯片 · 可用下方扫码或口令"
                    !nfcEnabled -> "系统 NFC 未开启 · 仅应用内触发防误触"
                    isHosting -> "专属加密广播中 · 仅限应用内碰一碰"
                    else -> "应用内 NFC 感应待命 · 不误触地铁/门禁卡"
                },
                style = MaterialTheme.typography.labelSmall,
                color = luma.textPrimary,
                fontWeight = FontWeight.Medium
            )
        }

        // Bottom live channel caption
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (activeChannels.isNotEmpty()) {
                Text(
                    text = "已就绪通道：" + activeChannels.joinToString(" → ") { it.shortLabel },
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
            } else {
                Text(
                    text = "两台手机打开此页面，将背部上方轻贴即可握手",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
        }
    }
}

private fun DrawScope.drawGlassPhoneSilhouette(
    center: Offset,
    width: Float,
    height: Float,
    rotationDeg: Float,
    fillColor: Color,
    borderColor: Color,
    coilColor: Color,
    cameraOnLeft: Boolean
) {
    rotate(degrees = rotationDeg, pivot = center) {
        val topLeft = Offset(center.x - width / 2f, center.y - height / 2f)
        val corner = CornerRadius(11.dp.toPx(), 11.dp.toPx())
        drawRoundRect(
            color = fillColor,
            topLeft = topLeft,
            size = Size(width, height),
            cornerRadius = corner
        )
        drawRoundRect(
            color = borderColor,
            topLeft = topLeft,
            size = Size(width, height),
            cornerRadius = corner,
            style = Stroke(width = 1.6.dp.toPx())
        )
        // Camera island hint
        val camSize = 11.dp.toPx()
        val camX = if (cameraOnLeft) topLeft.x + 6.dp.toPx() else topLeft.x + width - camSize - 6.dp.toPx()
        val camY = topLeft.y + 7.dp.toPx()
        drawRoundRect(
            color = borderColor.copy(alpha = 0.45f),
            topLeft = Offset(camX, camY),
            size = Size(camSize, camSize * 1.35f),
            cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
        )
        // NFC coil glow dot on upper back
        drawCircle(
            color = coilColor.copy(alpha = 0.85f),
            radius = 3.2.dp.toPx(),
            center = Offset(center.x, topLeft.y + height * 0.34f)
        )
    }
}

/**
 * Elevated Liquid Glass QR Code card with diagonal optical light-sheen sweep,
 * high-contrast white quiet-zone QR matrix, optical OCR line, and 6 sculpted PIN tiles.
 */
@Composable
fun AnimatedQrPairingCard(
    ticket: SyncPairingTicket,
    onCopyTicket: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val qrMatrix = remember(ticket.toUriString()) {
        runCatching { LumaQrCodeGenerator.encode(ticket.toUriString()) }.getOrNull()
    }
    val infinite = rememberInfiniteTransition(label = "qr_sheen")
    val sweep by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "qr_sweep_pos"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (qrMatrix != null) {
            Box(
                modifier = Modifier
                    .size(216.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White)
                    .border(
                        width = 1.6.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                luma.champagne.copy(alpha = 0.72f),
                                luma.incomeGreen.copy(alpha = 0.45f),
                                luma.champagne.copy(alpha = 0.72f)
                            )
                        ),
                        shape = RoundedCornerShape(22.dp)
                    )
                    .padding(14.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val count = qrMatrix.size
                    if (count > 0) {
                        val cell = size.minDimension / count
                        val ox = (size.width - cell * count) / 2f
                        val oy = (size.height - cell * count) / 2f
                        for (y in 0 until count) {
                            for (x in 0 until count) {
                                if (qrMatrix.get(x, y)) {
                                    drawRect(
                                        color = Color(0xFF14161A),
                                        topLeft = Offset(ox + x * cell, oy + y * cell),
                                        size = Size(cell + 0.5f, cell + 0.5f)
                                    )
                                }
                            }
                        }
                    }
                    // Subtle optical beam shimmer across the matrix frame (low alpha so QR stays crisp)
                    val beamY = size.height * sweep
                    if (beamY in -24f..(size.height + 24f)) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    luma.champagne.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                startY = beamY - 22.dp.toPx(),
                                endY = beamY + 22.dp.toPx()
                            ),
                            topLeft = Offset(0f, (beamY - 22.dp.toPx()).coerceAtLeast(0f)),
                            size = Size(size.width, 44.dp.toPx())
                        )
                    }
                }
            }
        }

        // Crisp monospace optical OCR line for CameraX + ML Kit scanner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF121418))
                .border(0.9.dp, luma.champagne.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = ticket.toCompactOpticalTag(),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.6.sp
                ),
                color = Color(0xFFF6E6C5),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 6 sculpted PIN digits + instant copy button
        SixDigitPinDisplayStrip(pin = ticket.pin)

        PairingTicketSheenBanner(
            ticketText = ticket.toUriString(),
            onCopy = onCopyTicket
        )
    }
}

@Composable
fun SixDigitPinDisplayStrip(
    pin: String,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val digits = pin.padEnd(6, '•').take(6)
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "本次会话 6 位安全配对码（HMAC-SHA256 校验）",
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            digits.forEachIndexed { idx, ch ->
                val popScale by animateFloatAsState(
                    targetValue = if (ch.isDigit()) 1f else 0.92f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "pin_tile_$idx"
                )
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 46.dp)
                        .graphicsLayer {
                            scaleX = popScale
                            scaleY = popScale
                        }
                        .lumaLiquidGlass(shape = RoundedCornerShape(13.dp))
                        .background(luma.champagne.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ch.toString(),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = luma.champagne
                    )
                }
            }
        }
    }
}

/**
 * Interactive 6-digit segmented frosted-glass PIN input with spring pop-in on every digit
 * and glowing active cursor border.
 */
@Composable
fun SegmentedSixDigitPinField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTagName: String = "sync_pin_segmented_input"
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val infinite = rememberInfiniteTransition(label = "pin_cursor")
    val cursorAlpha by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 680, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pin_cursor_alpha"
    )

    BasicTextField(
        value = value,
        onValueChange = { raw ->
            val filtered = raw.filter { it.isDigit() }.take(6)
            if (filtered != value) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onValueChange(filtered)
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTagName),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.Center) {
                // Keep innerTextField mounted for IME & accessibility focus
                Box(modifier = Modifier.size(1.dp)) { innerTextField() }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0 until 6) {
                        val digit = value.getOrNull(i)
                        val isActive = i == value.length || (value.length == 6 && i == 5)
                        val popScale by animateFloatAsState(
                            targetValue = if (digit != null) 1.03f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "seg_pin_$i"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .graphicsLayer {
                                    scaleX = popScale
                                    scaleY = popScale
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (digit != null) luma.champagne.copy(alpha = 0.12f)
                                    else luma.glassSurface.copy(alpha = 0.72f)
                                )
                                .border(
                                    width = if (isActive) 1.5.dp else 0.9.dp,
                                    color = when {
                                        isActive -> luma.champagne.copy(alpha = cursorAlpha)
                                        digit != null -> luma.champagne.copy(alpha = 0.55f)
                                        else -> luma.glassBorderSubtle
                                    },
                                    shape = RoundedCornerShape(14.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (digit != null) {
                                Text(
                                    text = digit.toString(),
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = luma.textPrimary,
                                    textAlign = TextAlign.Center
                                )
                            } else if (isActive) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(20.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(luma.champagne.copy(alpha = cursorAlpha))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(luma.textTertiary.copy(alpha = 0.35f))
                                )
                            }
                        }
                    }
                }
            }
        }
    )
}

/**
 * Copyable encrypted pairing ticket pill with subtle shimmering glass sweep.
 */
@Composable
fun PairingTicketSheenBanner(
    ticketText: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val infinite = rememberInfiniteTransition(label = "ticket_sheen")
    val sheenProgress by infinite.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ticket_sheen_x"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .lumaTactilePress(onClick = onCopy)
            .clip(RoundedCornerShape(14.dp))
            .background(luma.glassSurface.copy(alpha = 0.78f))
            .border(0.9.dp, luma.champagne.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
            .testTag("sync_copy_ticket_banner")
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val x = size.width * sheenProgress
            val w = size.width * 0.32f
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        luma.champagne.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    startX = x - w,
                    endX = x + w
                )
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = LumaIcons.ContentCopy,
                contentDescription = "复制配对口令",
                tint = luma.champagne,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "点此一键复制加密配对口令",
                    style = MaterialTheme.typography.labelMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = ticketText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "复制",
                style = MaterialTheme.typography.labelMedium,
                color = luma.champagne,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
