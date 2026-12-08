package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalLumaColors

/**
 * Apple iOS 26 Liquid Glass Optical Material Modifier.
 * Uses `drawWithCache` + remembered brushes so scrolling 120Hz lists performs ZERO shader
 * or gradient allocations per draw frame.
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
        luma.isDark && isActiveLens -> 0.42f
        luma.isDark -> 0.72f
        isActiveLens -> 0.76f
        else -> 0.78f
    }
    val bias = highlightBias.coerceIn(0f, 1f)

    val fillBrush = remember(luma.isDark, resolvedAlpha, isActiveLens) {
        val topFill = if (luma.isDark) {
            Color.White.copy(alpha = if (isActiveLens) 0.19f else 0.10f)
        } else {
            Color.White.copy(alpha = (resolvedAlpha + 0.16f).coerceAtMost(0.95f))
        }
        val midFill = if (luma.isDark) {
            Color(0xFF23242B).copy(alpha = resolvedAlpha)
        } else {
            Color(0xFFFDFBF8).copy(alpha = resolvedAlpha)
        }
        val bottomFill = if (luma.isDark) {
            Color(0xFF15161B).copy(alpha = (resolvedAlpha + 0.08f).coerceAtMost(0.92f))
        } else {
            Color(0xFFF3EFE7).copy(alpha = resolvedAlpha)
        }
        Brush.verticalGradient(listOf(topFill, midFill, bottomFill))
    }

    val rimBrush = remember(luma.isDark, luma.champagne, isActiveLens) {
        val rimColors = if (luma.isDark) {
            listOf(
                Color.White.copy(alpha = if (isActiveLens) 0.52f else 0.28f),
                luma.champagne.copy(alpha = if (isActiveLens) 0.26f else 0.12f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = if (isActiveLens) 0.24f else 0.14f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.98f),
                Color(0xFFEBDDC6).copy(alpha = if (isActiveLens) 0.70f else 0.35f),
                Color(0xFF171512).copy(alpha = 0.07f),
                Color.White.copy(alpha = if (isActiveLens) 0.85f else 0.55f)
            )
        }
        Brush.linearGradient(colors = rimColors, start = Offset.Zero, end = Offset(900f, 900f))
    }

    val sheenAlpha = if (luma.isDark) {
        if (isActiveLens) 0.16f else 0.07f
    } else {
        if (isActiveLens) 0.58f else 0.34f
    }
    val bounceAlpha = if (luma.isDark) 0.14f else 0.62f

    this
        .graphicsLayer {
            scaleX = stretchX
            scaleY = stretchY
        }
        .shadow(
            elevation = if (luma.isDark) (elevation * 0.6f) else elevation,
            shape = shape,
            ambientColor = luma.ambientShadow,
            spotColor = luma.ambientShadow
        )
        .clip(shape)
        .background(brush = fillBrush)
        .drawWithCache {
            val sheenCenter = Offset(size.width * (0.18f + bias * 0.64f), size.height * 0.14f)
            val sheenRadius = (size.maxDimension * 0.72f).coerceAtLeast(1f)
            val domeBrush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                center = sheenCenter,
                radius = sheenRadius
            )
            val meniscusBrush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = bounceAlpha), Color.Transparent)
            )
            val meniscusStart = Offset(size.width * 0.14f, size.height - 1.5f)
            val meniscusEnd = Offset(size.width * 0.86f, size.height - 1.5f)
            onDrawWithContent {
                drawCircle(brush = domeBrush, center = sheenCenter, radius = sheenRadius)
                drawLine(brush = meniscusBrush, start = meniscusStart, end = meniscusEnd, strokeWidth = 2f)
                drawContent()
            }
        }
        .border(width = borderWidth, brush = rimBrush, shape = shape)
}

/**
 * Apple iOS-inspired Frosted Glass Material Modifier for Cards & Sheets.
 * Cached shaders via `drawWithCache` eliminate per-frame allocations inside LazyColumn.
 */
fun Modifier.lumaFrostedGlass(
    shape: Shape = RoundedCornerShape(22.dp),
    elevation: Dp = 6.dp,
    tintAlpha: Float? = null,
    borderWidth: Dp = 0.75.dp,
    elevated: Boolean = false
): Modifier = composed {
    val luma = LocalLumaColors.current
    val resolvedAlpha = tintAlpha ?: when {
        luma.isDark && elevated -> 0.88f
        luma.isDark -> 0.78f
        elevated -> 0.90f
        else -> 0.82f
    }

    val fillBrush = remember(luma.isDark, resolvedAlpha) {
        val topGlassTint = if (luma.isDark) {
            Color(0xFF232328).copy(alpha = (resolvedAlpha + 0.05f).coerceAtMost(0.96f))
        } else {
            Color(0xFFFFFFFF).copy(alpha = (resolvedAlpha + 0.08f).coerceAtMost(0.96f))
        }
        val bottomGlassTint = if (luma.isDark) {
            Color(0xFF17171B).copy(alpha = resolvedAlpha)
        } else {
            Color(0xFFFBF9F5).copy(alpha = resolvedAlpha)
        }
        Brush.verticalGradient(listOf(topGlassTint, bottomGlassTint))
    }

    val specularBorder = remember(luma.isDark, elevated) {
        Brush.verticalGradient(
            colors = if (luma.isDark) {
                listOf(
                    Color.White.copy(alpha = if (elevated) 0.26f else 0.16f),
                    Color.White.copy(alpha = 0.05f),
                    Color.White.copy(alpha = 0.10f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.96f),
                    Color(0xFF171512).copy(alpha = 0.06f),
                    Color(0xFF171512).copy(alpha = 0.11f)
                )
            }
        )
    }

    val sheenColor = if (luma.isDark) {
        Color.White.copy(alpha = if (elevated) 0.055f else 0.03f)
    } else {
        Color.White.copy(alpha = if (elevated) 0.44f else 0.28f)
    }

    this
        .shadow(
            elevation = if (luma.isDark) (elevation * 0.55f) else elevation,
            shape = shape,
            ambientColor = luma.ambientShadow,
            spotColor = luma.ambientShadow
        )
        .clip(shape)
        .background(brush = fillBrush)
        .drawWithCache {
            val sheenBrush = Brush.linearGradient(
                colors = listOf(sheenColor, Color.Transparent),
                start = Offset.Zero,
                end = Offset(size.width * 0.72f, size.height * 0.62f)
            )
            onDrawWithContent {
                drawRect(brush = sheenBrush)
                drawContent()
            }
        }
        .border(width = borderWidth, brush = specularBorder, shape = shape)
}

/**
 * Apple iOS Hierarchical Depth Recoil Layer Modifier.
 */
fun Modifier.lumaDepthLayer(
    isModalActive: Boolean,
    blurRadius: Dp = 11.dp
): Modifier = composed {
    val luma = LocalLumaColors.current
    val scale by animateFloatAsState(
        targetValue = if (isModalActive) 0.962f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "depth_layer_scale"
    )
    val corner by animateDpAsState(
        targetValue = if (isModalActive) 22.dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "depth_layer_corner"
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (isModalActive) {
            if (luma.isDark) 0.36f else 0.18f
        } else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "depth_layer_scrim"
    )

    this
        .graphicsLayer {
            val safeScale = scale.coerceIn(0.85f, 1.05f)
            val safeCorner = corner.coerceAtLeast(0.dp)
            scaleX = safeScale
            scaleY = safeScale
            shape = RoundedCornerShape(safeCorner)
            clip = safeCorner > 0.5.dp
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
 * Tactile spring compression feedback inspired by iOS physical controls.
 */
fun Modifier.lumaTactilePress(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.975f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "tactile_press_scale"
    )
    this.graphicsLayer {
        val safeScale = scale.coerceIn(0.8f, 1.15f)
        scaleX = safeScale
        scaleY = safeScale
    }
}

/**
 * Convenience overload combining tactile spring compression feedback with click handling.
 */
fun Modifier.lumaTactilePress(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "tactile_press_click_scale"
    )
    this
        .graphicsLayer {
            val safeScale = scale.coerceIn(0.8f, 1.15f)
            scaleX = safeScale
            scaleY = safeScale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}
