package com.example.ui.components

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.ResolvedSavingsRoute
import com.example.domain.SavingsFundingMode
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneyLargeStyle
import com.example.ui.theme.LumaMoneySmallStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class SavingsCelebrationEvent(
    val nonce: Long,
    val amount: Double,
    val label: String,
    val isMilestone: Boolean,
    val accentHex: Long = 0xFF9A7B4F
)

/**
 * Quiet-luxury aurora vault hero card for the "心愿与挑战" tab:
 * - Live rolling total saved across Wish Jars + Challenges
 * - Animated luminous orbital progress arc
 * - Interactive 1-tap default Money Flow Strip ("扣款账户 → 存钱账户") so users always know where money moves
 */
@Composable
fun SavingsVaultHeroCard(
    totalGoalSaved: Double,
    totalGoalTarget: Double,
    totalChallengeSaved: Double,
    achievedGoalsCount: Int,
    totalGoalsCount: Int,
    resolvedRoute: ResolvedSavingsRoute,
    challengeAutoBook: Boolean,
    privacyMask: Boolean,
    onEditFundingRule: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val combinedSaved = totalGoalSaved + totalChallengeSaved
    val overallRatio = if (totalGoalTarget > 0.0) (totalGoalSaved / totalGoalTarget).toFloat().coerceIn(0f, 1f) else 0f
    val animRatio by animateFloatAsState(
        targetValue = overallRatio,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessVeryLow),
        label = "vault_ring_ratio"
    )
    val shimmer = rememberInfiniteTransition(label = "vault_orbit")
    val orbitPulse by shimmer.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "vault_orbit_pulse"
    )

    LumaAuroraHeroCard(
        accentPrimary = luma.champagne,
        accentSecondary = luma.cyan,
        accentTertiary = luma.incomeGreen,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "心愿与挑战累计攒下",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.80f)
                )
                RollingMoneyText(
                    amount = combinedSaved,
                    privacyMask = privacyMask,
                    style = LumaMoneyLargeStyle,
                    color = Color.White
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "心愿罐 ${formatMoney(totalGoalSaved, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.76f)
                    )
                    Text("·", color = Color.White.copy(alpha = 0.45f))
                    Text(
                        text = "挑战 ${formatMoney(totalChallengeSaved, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne
                    )
                }
            }

            // Animated luminous orbital progress ring
            Box(
                modifier = Modifier.size(76.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 6.dp.toPx()
                    val inset = stroke / 2f + 2.dp.toPx()
                    val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                    val topLeft = Offset(inset, inset)

                    drawArc(
                        color = Color.White.copy(alpha = 0.14f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    val sweep = (animRatio * 360f).coerceAtLeast(if (animRatio > 0f) 10f else 0f)
                    if (sweep > 0f) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                listOf(
                                    Color(0xFFE7C78C),
                                    Color(0xFF7BC8A4),
                                    Color(0xFFE7C78C)
                                )
                            ),
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        val tipAngleRad = Math.toRadians((-90f + sweep).toDouble())
                        val radius = arcSize.width / 2f
                        val cx = size.width / 2f + (cos(tipAngleRad) * radius).toFloat()
                        val cy = size.height / 2f + (sin(tipAngleRad) * radius).toFloat()
                        val glowR = 5.dp.toPx() + sin(orbitPulse.toDouble()).toFloat() * 1.4.dp.toPx()
                        drawCircle(
                            color = Color(0xFFFFE7B8).copy(alpha = 0.45f),
                            radius = glowR,
                            center = Offset(cx, cy)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 2.6.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${(animRatio * 100).toInt()}%",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "$achievedGoalsCount/$totalGoalsCount 达成",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.68f)
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Interactive Money Flow Strip (directly answers: where does money come from & go to?)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("savings_funding_route_banner")
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.13f))
                .border(0.75.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                .clickable(onClick = onEditFundingRule)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE7C78C).copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LumaIcons.SwapHoriz,
                        contentDescription = null,
                        tint = Color(0xFFFFE5B4),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "默认存钱流向 · ${resolvedRoute.effectiveMode.shortLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(resolvedRoute.flowBadgeText)
                            if (resolvedRoute.effectiveMode != SavingsFundingMode.BOOKKEEPING_ONLY) {
                                append(if (challengeAutoBook) " · 挑战自动联动" else " · 挑战弹窗确认")
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.18f))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "切换",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFFFE5B4)
                )
            }
        }
    }
}

/**
 * Upgraded 3-layer parallax liquid crystal savings jar with:
 * - Sculpted glass jar neck + specular reflection streak
 * - Dual counter-flowing waves + bright meniscus rim
 * - Rising effervescent bubbles inside the liquid
 * - Spring splash surge + falling golden coin streak whenever [splashNonce] increments
 */
@Composable
fun LumaPremiumLiquidJar(
    progress: Float,
    liquidColor: Color,
    achieved: Boolean,
    splashNonce: Int,
    modifier: Modifier = Modifier
) {
    val clamped by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessLow),
        label = "premium_jar_fill"
    )
    val waveTransition = rememberInfiniteTransition(label = "premium_jar_wave")
    val phase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(2900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "premium_wave_phase"
    )
    val bubblePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "premium_bubble_phase"
    )

    // Reactive coin-drop & splash impulse triggered when user deposits into this jar
    val splashImpulse = remember { Animatable(0f) }
    val coinDrop = remember { Animatable(1f) }
    LaunchedEffect(splashNonce) {
        if (splashNonce > 0) {
            coinDrop.snapTo(0f)
            splashImpulse.snapTo(1f)
            coinDrop.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
            splashImpulse.animateTo(
                0f,
                animationSpec = spring(dampingRatio = 0.36f, stiffness = Spring.StiffnessMediumLow)
            )
        }
    }

    val jarScale by animateFloatAsState(
        targetValue = if (splashImpulse.value > 0.25f) 1.045f else 1f,
        animationSpec = spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMedium),
        label = "jar_pop_scale"
    )

    Column(
        modifier = modifier.graphicsLayer {
            scaleX = jarScale
            scaleY = jarScale
        },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Crystal Jar Cork / Cap Neck
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 7.dp)
                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            liquidColor.copy(alpha = 0.28f),
                            liquidColor.copy(alpha = 0.52f),
                            liquidColor.copy(alpha = 0.24f)
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            liquidColor.copy(alpha = 0.06f),
                            liquidColor.copy(alpha = 0.14f)
                        )
                    )
                )
                .border(
                    width = if (achieved) 1.4.dp else 0.9.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            if (achieved) Color(0xFFE7C78C) else Color.White.copy(alpha = 0.65f),
                            liquidColor.copy(alpha = if (achieved) 0.72f else 0.32f)
                        )
                    ),
                    shape = RoundedCornerShape(20.dp)
                )
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val baseY = h * (1f - clamped)
                val splashBoost = splashImpulse.value * 9.5f
                val amp = (if (clamped in 0.03f..0.97f) 5.5f else 1.8f) + splashBoost

                // 1. Rear parallax wave
                val rearPath = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    while (x <= w + 4f) {
                        val y = baseY + sin((x / w * 2.1 * PI + phase + 1.5).toDouble()).toFloat() * (amp * 0.9f)
                        lineTo(x, y)
                        x += 4f
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(rearPath, color = liquidColor.copy(alpha = 0.28f))

                // 2. Mid caustic wave
                val midPath = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    while (x <= w + 4f) {
                        val y = baseY + sin((x / w * 1.7 * PI - phase * 0.85 + 0.6).toDouble()).toFloat() * (amp * 0.7f)
                        lineTo(x, y)
                        x += 4f
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(midPath, color = liquidColor.copy(alpha = 0.44f))

                // 3. Glossy front liquid body + bright meniscus crest
                val frontPath = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    while (x <= w + 4f) {
                        val y = baseY + sin((x / w * 2.0 * PI - phase).toDouble()).toFloat() * amp
                        lineTo(x, y)
                        x += 4f
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(
                    path = frontPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            liquidColor.copy(alpha = 0.78f),
                            liquidColor.copy(alpha = 0.96f)
                        ),
                        startY = baseY.coerceAtLeast(0f),
                        endY = h
                    )
                )

                // Luminous meniscus surface sheen line
                if (clamped in 0.04f..0.96f) {
                    val crestPath = Path().apply {
                        var x = 0f
                        while (x <= w + 4f) {
                            val y = baseY + sin((x / w * 2.0 * PI - phase).toDouble()).toFloat() * amp
                            if (x == 0f) moveTo(x, y) else lineTo(x, y)
                            x += 4f
                        }
                    }
                    drawPath(
                        path = crestPath,
                        color = Color.White.copy(alpha = 0.48f),
                        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // 4. Effervescent rising bubbles inside filled liquid
                if (clamped > 0.12f) {
                    val liquidHeight = (h - baseY).coerceAtLeast(8f)
                    val seeds = listOf(0.22f, 0.46f, 0.68f, 0.80f, 0.34f)
                    seeds.forEachIndexed { idx, xFrac ->
                        val localT = (bubblePhase + idx * 0.21f) % 1f
                        val by = h - localT * (liquidHeight - 6f)
                        val bx = w * xFrac + sin((localT * 4 * PI + idx).toDouble()).toFloat() * 3.5f
                        val br = (1.6f + (idx % 3) * 0.9f) * (1f + splashImpulse.value * 0.45f)
                        val alpha = (1f - localT) * 0.55f
                        if (by > baseY + 4f) {
                            drawCircle(
                                color = Color.White.copy(alpha = alpha),
                                radius = br,
                                center = Offset(bx, by)
                            )
                        }
                    }
                }

                // 5. Coin drop streak during active deposit splash
                if (coinDrop.value < 0.98f) {
                    val cy = (coinDrop.value * (baseY.coerceAtLeast(h * 0.2f)))
                    drawCircle(
                        color = Color(0xFFFFDF8E).copy(alpha = 1f - coinDrop.value * 0.5f),
                        radius = 5.dp.toPx(),
                        center = Offset(w * 0.5f, cy)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.8f * (1f - coinDrop.value)),
                        radius = 2.dp.toPx(),
                        center = Offset(w * 0.5f - 1.dp.toPx(), cy - 1.dp.toPx())
                    )
                }

                // 6. Specular glass reflection streak along left inner wall
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.46f),
                            Color.White.copy(alpha = 0.08f)
                        )
                    ),
                    topLeft = Offset(w * 0.12f, h * 0.12f),
                    size = Size(w * 0.11f, h * 0.62f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )
            }

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (achieved) "100%" else "${(clamped * 100).toInt()}%",
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = if (clamped > 0.50f) Color.White else liquidColor
                )
            }
        }
    }
}

/**
 * Spring-animated interactive challenge grid tile with tactile bounce,
 * golden blind-box lottery scanner glow, and minimum 48dp touch target compliance.
 */
@Composable
fun AnimatedChallengeTile(
    stepNumber: Int,
    amount: Double,
    completed: Boolean,
    isLotteryHighlighted: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val scale by animateFloatAsState(
        targetValue = when {
            isLotteryHighlighted -> 1.12f
            completed -> 1.0f
            else -> 0.98f
        },
        animationSpec = spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMedium),
        label = "challenge_tile_scale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            isLotteryHighlighted -> luma.champagne
            completed -> accentColor
            else -> luma.subtleFill
        },
        animationSpec = tween(220),
        label = "challenge_tile_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isLotteryHighlighted -> Color.White.copy(alpha = 0.85f)
            completed -> accentColor.copy(alpha = 0.65f)
            else -> luma.glassBorderSubtle
        },
        animationSpec = tween(220),
        label = "challenge_tile_border"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(
                width = if (isLotteryHighlighted) 1.5.dp else 0.7.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        if (completed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "第${stepNumber}格已完成",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "¥${amount.toInt()}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1
                )
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "¥${amount.toInt()}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = if (isLotteryHighlighted) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isLotteryHighlighted) Color.White else luma.textPrimary,
                    maxLines = 1
                )
                Text(
                    text = "#$stepNumber",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (isLotteryHighlighted) Color.White.copy(alpha = 0.85f) else luma.textTertiary,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Lightweight, zero-idle-cost celebration burst overlay that plays for ~1.25s whenever a user
 * deposits into a Wish Jar or checks off a Savings Challenge cell.
 */
@Composable
fun SavingsCelebrationOverlay(
    event: SavingsCelebrationEvent?,
    modifier: Modifier = Modifier
) {
    if (event == null) return
    val progress = remember(event.nonce) { Animatable(0f) }
    LaunchedEffect(event.nonce) {
        progress.snapTo(0f)
        progress.animateTo(1f, animationSpec = tween(durationMillis = 1280, easing = FastOutSlowInEasing))
    }

    val p = progress.value
    if (p >= 0.995f) return

    val particles = remember(event.nonce) {
        val palette = listOf(
            Color(event.accentHex),
            Color(0xFFE7C78C),
            Color(0xFF4CA67A),
            Color(0xFF6EA8AD),
            Color(0xFFFFE7B0)
        )
        List(if (event.isMilestone) 34 else 22) { idx ->
            val angle = (idx * (360f / (if (event.isMilestone) 34f else 22f))) + (idx * 17 % 23) - 11f
            val speed = 170f + (idx * 53 % 210)
            val sz = 5f + (idx % 4) * 2.2f
            ParticleSeed(
                angleRad = Math.toRadians(angle.toDouble()).toFloat(),
                speedPx = speed,
                sizePx = sz,
                color = palette[idx % palette.size],
                spinDeg = ((idx % 2) * 2 - 1) * (180f + (idx * 31 % 220))
            )
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.34f
            val fade = (1f - p).coerceIn(0f, 1f)

            // Expanding golden shockwave ring
            val ringR = 24.dp.toPx() + p * 145.dp.toPx()
            drawCircle(
                color = Color(event.accentHex).copy(alpha = fade * 0.36f),
                radius = ringR,
                center = Offset(cx, cy),
                style = Stroke(width = (3.5.dp.toPx() * fade).coerceAtLeast(0.5f))
            )

            // Parabolic confetti & gold-spark particles
            val gravity = 460f
            particles.forEach { seed ->
                val x = cx + cos(seed.angleRad) * seed.speedPx * p
                val y = cy + sin(seed.angleRad) * seed.speedPx * p + 0.5f * gravity * p * p - 60f * p
                rotate(degrees = seed.spinDeg * p, pivot = Offset(x, y)) {
                    drawRoundRect(
                        color = seed.color.copy(alpha = fade),
                        topLeft = Offset(x - seed.sizePx, y - seed.sizePx * 0.55f),
                        size = Size(seed.sizePx * 2f, seed.sizePx * 1.1f),
                        cornerRadius = CornerRadius(seed.sizePx * 0.4f, seed.sizePx * 0.4f)
                    )
                }
            }
        }

        // Rising floating "+¥xxx" celebration badge
        val riseDp = (-16f - p * 46f).dp
        val badgeAlpha = when {
            p < 0.15f -> p / 0.15f
            p > 0.72f -> ((1f - p) / 0.28f).coerceIn(0f, 1f)
            else -> 1f
        }
        val badgeScale = if (p < 0.20f) 0.78f + (p / 0.20f) * 0.26f else 1.04f - ((p - 0.20f) * 0.06f)

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 156.dp)
                .graphicsLayer {
                    translationY = riseDp.toPx()
                    alpha = badgeAlpha
                    scaleX = badgeScale
                    scaleY = badgeScale
                }
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFF151C2A),
                            Color(0xFF222D40)
                        )
                    )
                )
                .border(1.dp, Color(0xFFE7C78C).copy(alpha = 0.75f), RoundedCornerShape(22.dp))
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = LumaIcons.AutoAwesome,
                    contentDescription = null,
                    tint = Color(0xFFFFE09E),
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = if (event.isMilestone) "心愿达成 · +¥${String.format(java.util.Locale.US, "%.0f", event.amount)}" else "+¥${String.format(java.util.Locale.US, "%.2f", event.amount).removeSuffix(".00")}",
                        style = LumaMoneySmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFE5B4)
                    )
                    Text(
                        text = event.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private data class ParticleSeed(
    val angleRad: Float,
    val speedPx: Float,
    val sizePx: Float,
    val color: Color,
    val spinDeg: Float
)
