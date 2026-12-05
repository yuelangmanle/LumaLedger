package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.delay

/**
 * Hardware-accelerated iOS-style Gaussian Blur Modifier powered by Android 12+ RenderEffect.
 *
 * Uses [Shader.TileMode.CLAMP] to prevent edge dark-fringing artifacts during modal transitions
 * and ambient optical washes. Safely degrades to a no-op on API < 31.
 */
fun Modifier.lumaBackdropBlur(
    radius: Dp,
    enabled: Boolean = true
): Modifier = composed {
    if (!enabled || radius <= 0.dp || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return@composed this
    }
    val safeRadius = radius.coerceAtMost(24.dp)
    val radiusPx = with(LocalDensity.current) { safeRadius.toPx() }.coerceIn(0.5f, 64f)
    val effect = remember(radiusPx) {
        runCatching {
            RenderEffect.createBlurEffect(
                radiusPx,
                radiusPx,
                Shader.TileMode.CLAMP
            ).asComposeRenderEffect()
        }.getOrNull()
    } ?: return@composed this
    this.graphicsLayer {
        renderEffect = effect
    }
}

/**
 * Apple iOS-inspired Frosted Glass Material Modifier.
 *
 * Combines:
 * 1. Calibrated ambient shadow for spatial depth
 * 2. Multi-stop translucent frosted glass fill (lets ambient blurred backdrop subtly breathe)
 * 3. Directional top-left optical light sheen across the glass plane
 * 4. Precision specular refraction hairline border (luminous top rim -> subtle lower edge)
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

    val specularBorder = Brush.verticalGradient(
        colors = if (luma.isDark) {
            listOf(
                Color.White.copy(alpha = if (elevated) 0.24f else 0.16f),
                Color.White.copy(alpha = 0.05f),
                Color.White.copy(alpha = 0.09f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFF171512).copy(alpha = 0.06f),
                Color(0xFF171512).copy(alpha = 0.10f)
            )
        }
    )

    val sheenColor = if (luma.isDark) {
        Color.White.copy(alpha = if (elevated) 0.045f else 0.028f)
    } else {
        Color.White.copy(alpha = if (elevated) 0.42f else 0.28f)
    }

    this
        .shadow(
            elevation = if (luma.isDark) (elevation * 0.55f) else elevation,
            shape = shape,
            ambientColor = luma.ambientShadow,
            spotColor = luma.ambientShadow
        )
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(topGlassTint, bottomGlassTint)
            )
        )
        .drawWithContent {
            // Subtle directional glass plane light refraction
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(sheenColor, Color.Transparent),
                    start = Offset(0f, 0f),
                    end = Offset(size.width * 0.72f, size.height * 0.62f)
                )
            )
            drawContent()
        }
        .border(
            width = borderWidth,
            brush = specularBorder,
            shape = shape
        )
}

/**
 * Apple iOS Hierarchical Depth-Blur Layer Modifier.
 *
 * Applied to the main app viewport: whenever any modal sheet or frosted dialog opens,
 * the background recedes smoothly in Z-space (scales to 0.955f, rounds to 22.dp,
 * applies real hardware Gaussian blur on API 31+, and softly dims).
 */
fun Modifier.lumaDepthLayer(
    isModalActive: Boolean,
    blurRadius: Dp = 11.dp
): Modifier = composed {
    val luma = LocalLumaColors.current
    val scale by animateFloatAsState(
        targetValue = if (isModalActive) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
        label = "depth_layer_scale"
    )
    val corner by animateDpAsState(
        targetValue = if (isModalActive) 22.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
        label = "depth_layer_corner"
    )
    val animatedBlur by animateDpAsState(
        targetValue = if (isModalActive) blurRadius else 0.dp,
        animationSpec = tween(durationMillis = 220),
        label = "depth_layer_blur"
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (isModalActive) {
            if (luma.isDark) 0.28f else 0.12f
        } else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "depth_layer_scrim"
    )

    val blurPx = with(LocalDensity.current) { animatedBlur.coerceAtMost(24.dp).toPx() }
    val composeBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
        runCatching {
            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
        }.getOrNull()
    } else null

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            shape = RoundedCornerShape(corner)
            clip = corner > 0.dp
            renderEffect = composeBlur
        }
        .drawWithContent {
            drawContent()
            if (scrimAlpha > 0.005f) {
                drawRect(color = Color.Black.copy(alpha = scrimAlpha))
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
        animationSpec = spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium),
        label = "tactile_press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Restrained staggered card reveal for crisp spatial entrance without bouncy gimmicks.
 */
fun Modifier.lumaStaggeredReveal(
    index: Int,
    delayStepMs: Long = 32L
): Modifier = composed {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (index > 0) delay((index.coerceAtMost(8)) * delayStepMs)
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "stagger_alpha"
    )
    val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 18f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
        label = "stagger_offset"
    )
    this.graphicsLayer {
        this.alpha = alpha
        translationY = offsetY
    }
}
