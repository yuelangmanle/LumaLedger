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
    val SheetSpring: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 380f)
    val ModalSpring: SpringSpec<Float> = spring(dampingRatio = 0.74f, stiffness = 420f)
    val DepthRecoil: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 380f)
    val DepthCorner: SpringSpec<Dp> = spring(dampingRatio = 0.88f, stiffness = 380f)
    val PagerSnap: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 440f)
    val TiltReturn: SpringSpec<Float> = spring(dampingRatio = 0.60f, stiffness = 320f)
}

/**
 * Apple iOS 26 Liquid Glass Optical Material Modifier (v4.1 Optical Refraction Engine).
 * - Size-aware 135° Fresnel specular dome & prismatic inner bevel dispersion computed inside
 *   `drawWithCache` (ZERO shader/brush allocations per 120Hz scroll frame).
 * - Multi-stop translucent optical body + bottom caustic exit meniscus + crisp outer refraction rim.
 */
fun Modifier.lumaLiquidGlass(
    shape: Shape = RoundedCornerShape(26.dp),
    elevation: Dp = 10.dp,
    highlightBias: Float = 0.5f,
    tintAlpha: Float? = null,
    borderWidth: Dp = 0.9.dp,
    stretchX: Float = 1f,
    stretchY: Float = 1f,
    isActiveLens: Boolean = false
): Modifier = composed {
    val luma = LocalLumaColors.current
    val resolvedAlpha = tintAlpha ?: when {
        luma.isDark && isActiveLens -> 0.44f
        luma.isDark -> 0.74f
        isActiveLens -> 0.78f
        else -> 0.82f
    }
    val bias = highlightBias.coerceIn(0f, 1f)

    val fillBrush = remember(luma.isDark, resolvedAlpha, isActiveLens) {
        val topFill = if (luma.isDark) {
            Color.White.copy(alpha = if (isActiveLens) 0.22f else 0.12f)
        } else {
            Color.White.copy(alpha = (resolvedAlpha + 0.16f).coerceAtMost(0.97f))
        }
        val midFill = if (luma.isDark) {
            Color(0xFF23252D).copy(alpha = resolvedAlpha)
        } else {
            Color(0xFFFEFCF9).copy(alpha = resolvedAlpha)
        }
        val bottomFill = if (luma.isDark) {
            Color(0xFF14151B).copy(alpha = (resolvedAlpha + 0.08f).coerceAtMost(0.94f))
        } else {
            Color(0xFFF3EFE6).copy(alpha = (resolvedAlpha + 0.04f).coerceAtMost(0.96f))
        }
        Brush.verticalGradient(listOf(topFill, midFill, bottomFill))
    }

    val sheenAlpha = if (luma.isDark) {
        if (isActiveLens) 0.20f else 0.085f
    } else {
        if (isActiveLens) 0.64f else 0.38f
    }
    val bounceAlpha = if (luma.isDark) {
        if (isActiveLens) 0.24f else 0.15f
    } else {
        if (isActiveLens) 0.82f else 0.66f
    }
    val champagneTint = luma.champagne
    val isDark = luma.isDark

    val outerRimColors = remember(isDark, champagneTint, isActiveLens) {
        if (isDark) {
            listOf(
                Color.White.copy(alpha = if (isActiveLens) 0.62f else 0.34f),
                Color(0xFFAAD8FF).copy(alpha = if (isActiveLens) 0.26f else 0.11f),
                Color.White.copy(alpha = 0.06f),
                champagneTint.copy(alpha = if (isActiveLens) 0.32f else 0.16f),
                Color.White.copy(alpha = if (isActiveLens) 0.28f else 0.14f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.99f),
                Color(0xFFE7EFF6).copy(alpha = if (isActiveLens) 0.85f else 0.56f),
                Color(0xFF171512).copy(alpha = 0.075f),
                Color(0xFFEBDEC7).copy(alpha = if (isActiveLens) 0.72f else 0.42f),
                Color.White.copy(alpha = if (isActiveLens) 0.90f else 0.68f)
            )
        }
    }

    val innerBevelColors = remember(isDark, isActiveLens) {
        if (isDark) {
            listOf(
                Color.White.copy(alpha = if (isActiveLens) 0.20f else 0.10f),
                Color.Transparent,
                Color.Black.copy(alpha = 0.22f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = if (isActiveLens) 0.85f else 0.65f),
                Color.Transparent,
                Color(0xFF171512).copy(alpha = 0.045f)
            )
        }
    }

    this
        .graphicsLayer {
            scaleX = stretchX
            scaleY = stretchY
        }
        .shadow(
            elevation = if (isDark) (elevation * 0.68f) else elevation,
            shape = shape,
            ambientColor = luma.ambientShadow,
            spotColor = if (isDark) Color(0x66000000) else Color(0x1E141413)
        )
        .clip(shape)
        .background(brush = fillBrush)
        .drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val outline = shape.createOutline(size, layoutDirection, this)
            val strokePx = borderWidth.toPx().coerceAtLeast(1f)
            val innerStrokePx = (strokePx * 1.4f).coerceAtLeast(1.2f)

            val sheenCenter = Offset(w * (0.16f + bias * 0.68f), h * 0.10f)
            val sheenRadius = (size.maxDimension * 0.76f).coerceAtLeast(1f)
            val domeBrush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                center = sheenCenter,
                radius = sheenRadius
            )
            // Top horizontal Fresnel catchlight ridge
            val topRidgeBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = if (isDark) 0.34f else 0.92f),
                    Color.Transparent
                ),
                startX = w * 0.08f,
                endX = w * 0.92f
            )
            // Bottom caustic exit meniscus (internal light refraction)
            val meniscusBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (isDark) champagneTint.copy(alpha = bounceAlpha * 0.75f) else Color.White.copy(alpha = bounceAlpha),
                    Color.Transparent
                ),
                startX = w * 0.14f,
                endX = w * 0.86f
            )
            // Size-adapted 135° specular & micro-chromatic outer rim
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

            val topRidgeStart = Offset(w * 0.10f, strokePx * 0.85f)
            val topRidgeEnd = Offset(w * 0.90f, strokePx * 0.85f)
            val meniscusStart = Offset(w * 0.16f, h - strokePx * 1.15f)
            val meniscusEnd = Offset(w * 0.84f, h - strokePx * 1.15f)

            onDrawWithContent {
                drawCircle(brush = domeBrush, center = sheenCenter, radius = sheenRadius)
                drawContent()
                // Draw internal bevel + Fresnel catchlight + outer refractive rim OVER fill for crisp glass thickness
                drawOutline(outline = outline, brush = innerBevelBrush, style = Stroke(width = innerStrokePx))
                drawLine(brush = topRidgeBrush, start = topRidgeStart, end = topRidgeEnd, strokeWidth = 1.6f)
                drawLine(brush = meniscusBrush, start = meniscusStart, end = meniscusEnd, strokeWidth = 1.8f)
                drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = strokePx))
            }
        }
}

/**
 * Multi-Tier Ceramic Frosted Glass Material Modifier for Cards & Panels.
 * - Resting (`elevated = false`): crisp translucent floating ceramic with subtle Fresnel top ridge.
 * - Elevated (`elevated = true`): heightened optical refraction, stronger top catchlight, warm champagne
 *   edge dispersion, and deeper grounded contact shadow for unmistakable Z-axis hierarchy.
 */
fun Modifier.lumaFrostedGlass(
    shape: Shape = RoundedCornerShape(22.dp),
    elevation: Dp = 6.dp,
    tintAlpha: Float? = null,
    borderWidth: Dp = 0.8.dp,
    elevated: Boolean = false
): Modifier = composed {
    val luma = LocalLumaColors.current
    val isDark = luma.isDark
    val resolvedAlpha = tintAlpha ?: when {
        isDark && elevated -> 0.90f
        isDark -> 0.80f
        elevated -> 0.92f
        else -> 0.85f
    }

    val fillBrush = remember(isDark, resolvedAlpha, elevated) {
        val topGlassTint = if (isDark) {
            Color(if (elevated) 0xFF282A32 else 0xFF22232A).copy(alpha = (resolvedAlpha + 0.05f).coerceAtMost(0.96f))
        } else {
            Color(0xFFFFFFFF).copy(alpha = (resolvedAlpha + 0.09f).coerceAtMost(0.98f))
        }
        val midGlassTint = if (isDark) {
            Color(if (elevated) 0xFF1E1F25 else 0xFF1A1B20).copy(alpha = resolvedAlpha)
        } else {
            Color(if (elevated) 0xFFFEFCF9 else 0xFFFDFBF7).copy(alpha = resolvedAlpha)
        }
        val bottomGlassTint = if (isDark) {
            Color(0xFF15161A).copy(alpha = resolvedAlpha)
        } else {
            Color(0xFFF6F3EC).copy(alpha = resolvedAlpha)
        }
        Brush.verticalGradient(listOf(topGlassTint, midGlassTint, bottomGlassTint))
    }

    val champagneTint = luma.champagne
    val borderColors = remember(isDark, elevated, champagneTint) {
        if (isDark) {
            listOf(
                Color.White.copy(alpha = if (elevated) 0.32f else 0.19f),
                champagneTint.copy(alpha = if (elevated) 0.16f else 0.06f),
                Color.White.copy(alpha = 0.05f),
                Color.White.copy(alpha = if (elevated) 0.14f else 0.09f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.99f),
                Color(0xFFECE6DA).copy(alpha = if (elevated) 0.65f else 0.35f),
                Color(0xFF171512).copy(alpha = 0.06f),
                Color(0xFF171512).copy(alpha = if (elevated) 0.12f else 0.095f)
            )
        }
    }

    val sheenColor = if (isDark) {
        Color.White.copy(alpha = if (elevated) 0.07f else 0.035f)
    } else {
        Color.White.copy(alpha = if (elevated) 0.56f else 0.34f)
    }

    val effectiveElevation = if (isDark) {
        if (elevated) elevation * 0.78f else elevation * 0.55f
    } else {
        if (elevated) elevation * 1.25f else elevation
    }

    this
        .shadow(
            elevation = effectiveElevation,
            shape = shape,
            ambientColor = luma.ambientShadow,
            spotColor = if (isDark) Color(0x66000000) else Color(0x1C141413)
        )
        .clip(shape)
        .background(brush = fillBrush)
        .drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val outline = shape.createOutline(size, layoutDirection, this)
            val strokePx = borderWidth.toPx().coerceAtLeast(1f)

            val sheenBrush = Brush.linearGradient(
                colors = listOf(sheenColor, Color.Transparent),
                start = Offset.Zero,
                end = Offset(w * 0.74f, h * 0.58f)
            )
            val topHighlightBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = if (isDark) (if (elevated) 0.34f else 0.20f) else (if (elevated) 0.96f else 0.78f)),
                    Color.Transparent
                ),
                startX = w * 0.08f,
                endX = w * 0.92f
            )
            val bottomCausticBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (isDark) champagneTint.copy(alpha = if (elevated) 0.16f else 0.08f) else Color.White.copy(alpha = if (elevated) 0.65f else 0.40f),
                    Color.Transparent
                ),
                startX = w * 0.18f,
                endX = w * 0.82f
            )
            val specularBorder = Brush.linearGradient(
                colors = borderColors,
                start = Offset.Zero,
                end = Offset(w * 0.55f, h)
            )

            onDrawWithContent {
                drawRect(brush = sheenBrush)
                drawContent()
                drawLine(
                    brush = topHighlightBrush,
                    start = Offset(w * 0.08f, strokePx * 0.8f),
                    end = Offset(w * 0.92f, strokePx * 0.8f),
                    strokeWidth = 1.4f
                )
                drawLine(
                    brush = bottomCausticBrush,
                    start = Offset(w * 0.18f, h - strokePx),
                    end = Offset(w * 0.82f, h - strokePx),
                    strokeWidth = 1.3f
                )
                drawOutline(outline = outline, brush = specularBorder, style = Stroke(width = strokePx))
            }
        }
}

/**
 * Apple iOS Hierarchical Depth Recoil Layer Modifier with GPU Hardware Gaussian Blur (Android 12+).
 * Smoothly recedes, rounds corners, applies real optical blur behind open dialogs/sheets, and
 * stays zero-cost when idle (`isModalActive == false`).
 */
fun Modifier.lumaDepthLayer(
    isModalActive: Boolean,
    blurRadius: Dp = 10.dp
): Modifier = composed {
    val luma = LocalLumaColors.current
    val density = LocalDensity.current
    val maxBlurPx = with(density) { blurRadius.toPx().coerceAtLeast(1f) }
    val recoilOffsetPx = with(density) { 6.dp.toPx() }

    val scale by animateFloatAsState(
        targetValue = if (isModalActive) 0.958f else 1f,
        animationSpec = LumaMotionSpecs.DepthRecoil,
        label = "depth_layer_scale"
    )
    val corner by animateDpAsState(
        targetValue = if (isModalActive) 24.dp else 0.dp,
        animationSpec = LumaMotionSpecs.DepthCorner,
        label = "depth_layer_corner"
    )
    val blurPx by animateFloatAsState(
        targetValue = if (isModalActive) maxBlurPx else 0f,
        animationSpec = LumaMotionSpecs.DepthRecoil,
        label = "depth_layer_blur"
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (isModalActive) {
            if (luma.isDark) 0.34f else 0.16f
        } else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "depth_layer_scrim"
    )

    this
        .graphicsLayer {
            val safeScale = scale.coerceIn(0.85f, 1.05f)
            val safeCorner = corner.coerceAtLeast(0.dp)
            val progress = ((1f - safeScale) / 0.042f).coerceIn(0f, 1f)
            scaleX = safeScale
            scaleY = safeScale
            translationY = recoilOffsetPx * progress
            shape = RoundedCornerShape(safeCorner)
            clip = safeCorner > 0.5.dp
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.75f) {
                renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
            } else {
                renderEffect = null
            }
        }
        .drawWithContent {
            drawContent()
            val safeScrim = scrimAlpha.coerceIn(0f, 0.8f)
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
