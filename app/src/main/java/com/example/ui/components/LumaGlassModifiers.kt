package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.launch

/**
 * Centralized 120Hz Physical Spring Presets shared across the entire LumaLedger design system
 * so buttons, cards, floating lenses, sheets, dialogs, and pagers share unified physical mass.
 */
object LumaMotionSpecs {
    val TactilePress: SpringSpec<Float> = spring(dampingRatio = 0.66f, stiffness = 620f)
    val LiquidDroplet: SpringSpec<Float> = spring(dampingRatio = 0.62f, stiffness = 460f)
    val LiquidTrack: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 920f)
    val SheetSpring: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 460f)
    val ModalSpring: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 480f)
    val DepthRecoil: SpringSpec<Float> = spring(dampingRatio = 0.90f, stiffness = 460f)
    val DepthCorner: SpringSpec<Dp> = spring(dampingRatio = 0.90f, stiffness = 460f)
    val PagerSnap: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 440f)
    val TiltReturn: SpringSpec<Float> = spring(dampingRatio = 0.60f, stiffness = 320f)
    val MediaBloom: SpringSpec<Float> = spring(dampingRatio = 0.64f, stiffness = 380f)
    val RibbonSettle: SpringSpec<Float> = spring(dampingRatio = 0.72f, stiffness = 510f)
    val CardFloat: SpringSpec<Float> = spring(dampingRatio = 0.76f, stiffness = 420f)
    val PulseSpring: SpringSpec<Float> = spring(dampingRatio = 0.56f, stiffness = 340f)
}

/**
 * Apple iOS 26 Liquid Glass Optical Material Modifier (v4.1 Optical Refraction Engine).
 * - Size-aware 135° Fresnel specular dome & prismatic inner bevel dispersion computed inside
 *   `drawWithCache` (ZERO shader/brush allocations per 120Hz scroll frame).
 * - Multi-stop translucent optical body + bottom caustic exit meniscus + crisp outer refraction rim.
 */
fun Modifier.lumaLiquidGlass(
    shape: Shape = RoundedCornerShape(26.dp),
    elevation: Dp = 12.dp,
    highlightBias: Float = 0.5f,
    tintAlpha: Float? = null,
    borderWidth: Dp = 1.25.dp,
    stretchX: Float = 1f,
    stretchY: Float = 1f,
    isActiveLens: Boolean = false
): Modifier = composed {
    val luma = LocalLumaColors.current
    val resolvedAlpha = tintAlpha ?: when {
        luma.isDark && isActiveLens -> 0.42f
        luma.isDark -> 0.62f
        isActiveLens -> 0.66f
        else -> 0.68f
    }
    val bias = highlightBias.coerceIn(0f, 1f)

    val fillBrush = remember(luma.isDark, resolvedAlpha, isActiveLens) {
        val topFill = if (luma.isDark) {
            Color(0xFF333F56).copy(alpha = (resolvedAlpha * 0.72f).coerceIn(0.28f, 0.78f))
        } else {
            Color.White.copy(alpha = (resolvedAlpha + 0.18f).coerceAtMost(0.92f))
        }
        val midFill = if (luma.isDark) {
            Color(0xFF171E2C).copy(alpha = resolvedAlpha)
        } else {
            Color(0xFFF7FAFF).copy(alpha = (resolvedAlpha - 0.04f).coerceAtLeast(0.46f))
        }
        val bottomFill = if (luma.isDark) {
            Color(0xFF0E131D).copy(alpha = (resolvedAlpha + 0.10f).coerceAtMost(0.90f))
        } else {
            Color(0xFFEDE8DF).copy(alpha = (resolvedAlpha + 0.06f).coerceAtMost(0.88f))
        }
        Brush.verticalGradient(listOf(topFill, midFill, bottomFill))
    }

    val sheenAlpha = if (luma.isDark) {
        if (isActiveLens) 0.28f else 0.14f
    } else {
        if (isActiveLens) 0.78f else 0.54f
    }
    val bounceAlpha = if (luma.isDark) {
        if (isActiveLens) 0.34f else 0.22f
    } else {
        if (isActiveLens) 0.94f else 0.80f
    }
    val champagneTint = luma.champagne
    val isDark = luma.isDark

    val outerRimColors = remember(isDark, champagneTint, isActiveLens) {
        if (isDark) {
            listOf(
                Color.White.copy(alpha = if (isActiveLens) 0.78f else 0.48f),
                Color(0xFF8CCBFF).copy(alpha = if (isActiveLens) 0.38f else 0.20f),
                Color.White.copy(alpha = 0.08f),
                champagneTint.copy(alpha = if (isActiveLens) 0.44f else 0.26f),
                Color.White.copy(alpha = if (isActiveLens) 0.36f else 0.22f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 1f),
                Color(0xFFCDE2FA).copy(alpha = if (isActiveLens) 0.90f else 0.68f),
                Color(0xFF182235).copy(alpha = 0.12f),
                Color(0xFFE6D1AE).copy(alpha = if (isActiveLens) 0.85f else 0.58f),
                Color.White.copy(alpha = if (isActiveLens) 0.95f else 0.78f)
            )
        }
    }

    val innerBevelColors = remember(isDark, isActiveLens) {
        if (isDark) {
            listOf(
                Color.White.copy(alpha = if (isActiveLens) 0.28f else 0.16f),
                Color.Transparent,
                Color.Black.copy(alpha = 0.28f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = if (isActiveLens) 0.95f else 0.80f),
                Color.Transparent,
                Color(0xFF182235).copy(alpha = 0.08f)
            )
        }
    }

    this
        .graphicsLayer {
            scaleX = stretchX
            scaleY = stretchY
        }
        .then(
            if (elevation > 3.dp) {
                Modifier.shadow(
                    elevation = if (isDark) (elevation * 0.85f) else (elevation * 1.15f),
                    shape = shape,
                    ambientColor = luma.ambientShadow,
                    spotColor = if (isDark) Color(0x88000000) else Color(0x33142038)
                )
            } else Modifier
        )
        .clip(shape)
        .background(brush = fillBrush)
        .drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val outline = shape.createOutline(size, layoutDirection, this)
            val strokePx = borderWidth.toPx().coerceAtLeast(1.5f)
            val innerStrokePx = (strokePx * 1.65f).coerceAtLeast(2.2f)
            val ridgeStrokePx = 1.35.dp.toPx()
            val meniscusStrokePx = 1.25.dp.toPx()

            val sheenCenter = Offset(w * (0.16f + bias * 0.68f), h * 0.08f)
            val sheenRadius = (size.maxDimension * 0.72f).coerceAtLeast(1f)
            val domeBrush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                center = sheenCenter,
                radius = sheenRadius
            )
            // Crisp diagonal glass crystal highlight band across upper-left corner
            val crystalBandBrush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isDark) 0.11f else 0.44f),
                    Color.White.copy(alpha = if (isDark) 0.03f else 0.14f),
                    Color.Transparent
                ),
                start = Offset(0f, 0f),
                end = Offset(w * 0.58f, h * 0.52f)
            )
            val topRidgeBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = if (isDark) 0.52f else 0.98f),
                    Color.Transparent
                ),
                startX = w * 0.06f,
                endX = w * 0.94f
            )
            val meniscusBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (isDark) champagneTint.copy(alpha = bounceAlpha) else Color.White.copy(alpha = bounceAlpha),
                    Color.Transparent
                ),
                startX = w * 0.12f,
                endX = w * 0.88f
            )
            val rimBrush = Brush.linearGradient(
                colors = outerRimColors,
                start = Offset.Zero,
                end = Offset(w, h)
            )
            val innerBevelBrush = Brush.verticalGradient(
                colors = innerBevelColors,
                startY = 0f,
                endY = h
            )

            val topRidgeStart = Offset(w * 0.08f, strokePx * 0.85f)
            val topRidgeEnd = Offset(w * 0.92f, strokePx * 0.85f)
            val meniscusStart = Offset(w * 0.14f, h - strokePx * 1.05f)
            val meniscusEnd = Offset(w * 0.86f, h - strokePx * 1.05f)

            val isCircularShape = shape == androidx.compose.foundation.shape.CircleShape || (
                outline is androidx.compose.ui.graphics.Outline.Rounded &&
                    kotlin.math.abs(w - h) <= 4f &&
                    outline.roundRect.topLeftCornerRadius.x >= minOf(w, h) * 0.45f
                )

            onDrawWithContent {
                drawRect(brush = crystalBandBrush)
                drawCircle(brush = domeBrush, center = sheenCenter, radius = sheenRadius)
                drawContent()
                drawOutline(outline = outline, brush = innerBevelBrush, style = Stroke(width = innerStrokePx))
                if (!isCircularShape) {
                    drawLine(brush = topRidgeBrush, start = topRidgeStart, end = topRidgeEnd, strokeWidth = ridgeStrokePx)
                    drawLine(brush = meniscusBrush, start = meniscusStart, end = meniscusEnd, strokeWidth = meniscusStrokePx)
                }
                drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = strokePx))
            }
        }
}

/**
 * Multi-Tier Ceramic Frosted Glass Material Modifier for Cards & Panels.
 * - Calibrated translucent opacity (`0.66–0.78` Light / `0.56–0.68` Dark) so the atmospheric studio
 *   backdrop visibly refracts through every floating card.
 * - High-DPI `dp`-scaled 135° prismatic bevel, crisp top Fresnel lip, diagonal crystal sheen,
 *   and elevated contact shadow hierarchy.
 */
fun Modifier.lumaFrostedGlass(
    shape: Shape = RoundedCornerShape(22.dp),
    elevation: Dp = 8.dp,
    tintAlpha: Float? = null,
    borderWidth: Dp = 1.15.dp,
    elevated: Boolean = false
): Modifier = composed {
    val luma = LocalLumaColors.current
    val isDark = luma.isDark
    val resolvedAlpha = tintAlpha ?: when {
        isDark && elevated -> 0.72f
        isDark -> 0.58f
        elevated -> 0.78f
        else -> 0.66f
    }

    val fillBrush = remember(isDark, resolvedAlpha, elevated) {
        val topGlassTint = if (isDark) {
            Color(if (elevated) 0xFF283246 else 0xFF1F2738).copy(alpha = (resolvedAlpha + 0.10f).coerceAtMost(0.88f))
        } else {
            Color(0xFFFFFFFF).copy(alpha = (resolvedAlpha + 0.16f).coerceAtMost(0.90f))
        }
        val midGlassTint = if (isDark) {
            Color(if (elevated) 0xFF192030 else 0xFF141A27).copy(alpha = resolvedAlpha)
        } else {
            Color(if (elevated) 0xFFFAFCFF else 0xFFF7FAFE).copy(alpha = resolvedAlpha)
        }
        val bottomGlassTint = if (isDark) {
            Color(0xFF0F1420).copy(alpha = (resolvedAlpha + 0.06f).coerceAtMost(0.86f))
        } else {
            Color(0xFFEEECE5).copy(alpha = (resolvedAlpha + 0.06f).coerceAtMost(0.84f))
        }
        Brush.verticalGradient(listOf(topGlassTint, midGlassTint, bottomGlassTint))
    }

    val champagneTint = luma.champagne
    val borderColors = remember(isDark, elevated, champagneTint) {
        if (isDark) {
            listOf(
                Color.White.copy(alpha = if (elevated) 0.46f else 0.30f),
                Color(0xFF91C8FF).copy(alpha = if (elevated) 0.24f else 0.14f),
                Color.White.copy(alpha = 0.06f),
                champagneTint.copy(alpha = if (elevated) 0.28f else 0.16f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 1f),
                Color(0xFFD2E4F8).copy(alpha = if (elevated) 0.85f else 0.62f),
                Color(0xFF182235).copy(alpha = if (elevated) 0.14f else 0.10f),
                Color(0xFFE7D6B8).copy(alpha = if (elevated) 0.72f else 0.48f)
            )
        }
    }

    val sheenColor = if (isDark) {
        Color.White.copy(alpha = if (elevated) 0.11f else 0.065f)
    } else {
        Color.White.copy(alpha = if (elevated) 0.66f else 0.46f)
    }

    val effectiveElevation = if (isDark) {
        if (elevated) elevation * 1.05f else elevation * 0.75f
    } else {
        if (elevated) elevation * 1.45f else elevation * 1.15f
    }

    this
        .then(
            if (elevated && effectiveElevation > 0.dp) {
                Modifier.shadow(
                    elevation = effectiveElevation,
                    shape = shape,
                    ambientColor = luma.ambientShadow,
                    spotColor = if (isDark) Color(0x88000000) else Color(0x30142038)
                )
            } else Modifier
        )
        .clip(shape)
        .background(brush = fillBrush)
        .drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val outline = shape.createOutline(size, layoutDirection, this)
            val strokePx = borderWidth.toPx().coerceAtLeast(1.4f)
            val topHighlightPx = 1.3.dp.toPx()
            val bottomCausticPx = 1.15.dp.toPx()

            val sheenBrush = Brush.linearGradient(
                colors = listOf(sheenColor, sheenColor.copy(alpha = sheenColor.alpha * 0.25f), Color.Transparent),
                start = Offset.Zero,
                end = Offset(w * 0.68f, h * 0.56f)
            )
            val topHighlightBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = if (isDark) (if (elevated) 0.50f else 0.32f) else 0.99f),
                    Color.Transparent
                ),
                startX = w * 0.06f,
                endX = w * 0.94f
            )
            val bottomCausticBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (isDark) champagneTint.copy(alpha = if (elevated) 0.28f else 0.16f) else Color.White.copy(alpha = if (elevated) 0.84f else 0.62f),
                    Color.Transparent
                ),
                startX = w * 0.14f,
                endX = w * 0.86f
            )
            val specularBorder = Brush.linearGradient(
                colors = borderColors,
                start = Offset.Zero,
                end = Offset(w * 0.75f, h)
            )

            onDrawWithContent {
                drawRect(brush = sheenBrush)
                drawContent()
                drawLine(
                    brush = topHighlightBrush,
                    start = Offset(w * 0.07f, strokePx * 0.75f),
                    end = Offset(w * 0.93f, strokePx * 0.75f),
                    strokeWidth = topHighlightPx
                )
                drawLine(
                    brush = bottomCausticBrush,
                    start = Offset(w * 0.16f, h - strokePx),
                    end = Offset(w * 0.84f, h - strokePx),
                    strokeWidth = bottomCausticPx
                )
                drawOutline(outline = outline, brush = specularBorder, style = Stroke(width = strokePx))
            }
        }
}

/**
 * Zero-Lag 120Hz Apple iOS Hierarchical Depth Recoil Layer Modifier.
 * Uses pure GPU matrix transforms (scale + subtle parallax translation + rounded mask + dim scrim)
 * without frame-by-frame full-screen RenderEffect blur re-rasterization, keeping enter & return
 * transitions locked at 120fps with zero stutter on Android 12–16 / HyperOS.
 */
fun Modifier.lumaDepthLayer(
    isModalActive: Boolean,
    isFullScreenPush: Boolean = false
): Modifier = composed {
    val luma = LocalLumaColors.current
    val density = LocalDensity.current
    val pushOffsetPx = with(density) { (-26).dp.toPx() }
    val sheetOffsetPx = with(density) { 4.dp.toPx() }

    val scale by animateFloatAsState(
        targetValue = when {
            isFullScreenPush -> 0.962f
            isModalActive -> 0.972f
            else -> 1f
        },
        animationSpec = LumaMotionSpecs.DepthRecoil,
        label = "depth_layer_scale"
    )
    val translationXTarget by animateFloatAsState(
        targetValue = if (isFullScreenPush) pushOffsetPx else 0f,
        animationSpec = LumaMotionSpecs.DepthRecoil,
        label = "depth_layer_tx"
    )
    val translationYTarget by animateFloatAsState(
        targetValue = if (isModalActive && !isFullScreenPush) sheetOffsetPx else 0f,
        animationSpec = LumaMotionSpecs.DepthRecoil,
        label = "depth_layer_ty"
    )
    val corner by animateDpAsState(
        targetValue = if (isModalActive && !isFullScreenPush) 22.dp else 0.dp,
        animationSpec = LumaMotionSpecs.DepthCorner,
        label = "depth_layer_corner"
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = when {
            isFullScreenPush -> if (luma.isDark) 0.28f else 0.14f
            isModalActive -> if (luma.isDark) 0.24f else 0.12f
            else -> 0f
        },
        animationSpec = tween(durationMillis = 180),
        label = "depth_layer_scrim"
    )

    this
        .graphicsLayer {
            val safeScale = scale.coerceIn(0.88f, 1.04f)
            val safeCorner = corner.coerceAtLeast(0.dp)
            scaleX = safeScale
            scaleY = safeScale
            translationX = translationXTarget
            translationY = translationYTarget
            shape = RoundedCornerShape(safeCorner)
            clip = safeCorner > 0.5.dp
        }
        .drawWithContent {
            drawContent()
            val safeScrim = scrimAlpha.coerceIn(0f, 0.7f)
            if (safeScrim > 0.005f) {
                drawRect(color = Color.Black.copy(alpha = safeScrim))
            }
        }
}

/**
 * 120Hz Physical Spring Tactile Compression + Micro-Specular Press Feedback.
 * Gives every button, pill, and interactive card instant spring weight & crisp rebound.
 */
fun Modifier.lumaTactilePress(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.972f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = LumaMotionSpecs.TactilePress,
        label = "tactile_press_scale"
    )
    val gleamAlpha by animateFloatAsState(
        targetValue = if (pressed) 0.08f else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "tactile_press_gleam"
    )
    this
        .graphicsLayer {
            val safeScale = scale.coerceIn(0.82f, 1.12f)
            scaleX = safeScale
            scaleY = safeScale
        }
        .drawWithContent {
            drawContent()
            if (gleamAlpha > 0.004f) {
                drawRect(color = Color.White.copy(alpha = gleamAlpha))
            }
        }
}

/**
 * Convenience overload combining 120Hz tactile spring compression feedback with click handling.
 */
fun Modifier.lumaTactilePress(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    this
        .lumaTactilePress(
            interactionSource = interactionSource,
            pressedScale = if (enabled) pressedScale else 1f
        )
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Zero-Idle-Cost Touch-Reactive 3D Optical Tilt & Specular Shift for Hero Architectural Cards.
 * Gently tilts along 3D X/Y axes toward the user's touch point (<= 2.2 deg) with spring return
 * on release, creating authentic physical weight without draining battery when idle.
 */
fun Modifier.lumaOpticalTilt(
    maxTiltDeg: Float = 2.2f
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    val pressScale = remember { Animatable(1f) }
    var touchNorm by remember { mutableStateOf<Offset?>(null) }

    this
        .pointerInput(maxTiltDeg) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                val nx = ((down.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                val ny = ((down.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                touchNorm = Offset((down.position.x / w).coerceIn(0f, 1f), (down.position.y / h).coerceIn(0f, 1f))
                scope.launch { tiltX.animateTo(-ny * maxTiltDeg, LumaMotionSpecs.TactilePress) }
                scope.launch { tiltY.animateTo(nx * maxTiltDeg, LumaMotionSpecs.TactilePress) }
                scope.launch { pressScale.animateTo(0.988f, LumaMotionSpecs.TactilePress) }

                waitForUpOrCancellation()

                touchNorm = null
                scope.launch { tiltX.animateTo(0f, LumaMotionSpecs.TiltReturn) }
                scope.launch { tiltY.animateTo(0f, LumaMotionSpecs.TiltReturn) }
                scope.launch { pressScale.animateTo(1f, LumaMotionSpecs.TiltReturn) }
            }
        }
        .graphicsLayer {
            rotationX = tiltX.value
            rotationY = tiltY.value
            scaleX = pressScale.value
            scaleY = pressScale.value
            cameraDistance = 14f * density
        }
        .drawWithContent {
            drawContent()
            val t = touchNorm
            if (t != null) {
                val center = Offset(size.width * t.x, size.height * t.y)
                val radius = (size.maxDimension * 0.45f).coerceAtLeast(1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }
        }
}

/**
 * Staggered, physically-damped elastic reveal modifier for cards, media tiles, and dashboard blocks.
 * Runs a single spring pass once on mount (zero idle cost afterwards) with subtle vertical rise + scale bloom.
 */
fun Modifier.lumaElasticEntrance(
    index: Int = 0,
    initialOffsetYDp: Float = 14f,
    initialScale: Float = 0.965f
): Modifier = composed {
    val progress = remember { Animatable(0f) }
    val density = LocalDensity.current
    val offsetPx = with(density) { initialOffsetYDp.dp.toPx() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val staggerDelay = (index.coerceIn(0, 6) * 26L)
        if (staggerDelay > 0L) kotlinx.coroutines.delay(staggerDelay)
        progress.animateTo(1f, LumaMotionSpecs.CardFloat)
    }
    this.graphicsLayer {
        val p = progress.value.coerceIn(0f, 1.06f)
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * offsetPx
        val s = initialScale + (1f - initialScale) * p
        scaleX = s
        scaleY = s
    }
}

