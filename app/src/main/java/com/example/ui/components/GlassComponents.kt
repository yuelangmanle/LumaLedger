package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.MainTab
import com.example.viewmodel.ToastBanner
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

fun formatMoney(
    amount: Double,
    privacyMask: Boolean = false,
    prefix: String = "¥"
): String {
    if (privacyMask) return "${prefix}****"
    return "$prefix${String.format(Locale.US, "%,.2f", amount)}"
}

/**
 * Apple iOS 26 Atmospheric Studio Light Backdrop:
 * Soft multi-field studio lighting (glacier azure, sunlit champagne, mineral jade, iris pearl)
 * cached cleanly in drawWithCache (zero idle battery drain) so translucent Liquid Glass cards
 * visibly refract real ambient color & luminance behind them.
 */
@Composable
fun LumaAmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val luma = LocalLumaColors.current
    val baseBrush = remember(luma.isDark) {
        Brush.verticalGradient(
            if (luma.isDark) {
                listOf(Color(0xFF060912), Color(0xFF0C1220), Color(0xFF080C15))
            } else {
                listOf(Color(0xFFE2EBF7), Color(0xFFF0ECE4), Color(0xFFE3EEF0))
            }
        )
    }
    val azureOrb = if (luma.isDark) Color(0xFF28559A).copy(alpha = 0.34f) else Color(0xFF8AB8F5).copy(alpha = 0.36f)
    val champagneOrb = if (luma.isDark) Color(0xFFC59B5C).copy(alpha = 0.22f) else Color(0xFFE8C187).copy(alpha = 0.38f)
    val jadeOrb = if (luma.isDark) Color(0xFF1F6E75).copy(alpha = 0.22f) else Color(0xFF7ECAC0).copy(alpha = 0.30f)
    val irisOrb = if (luma.isDark) Color(0xFF3E4885).copy(alpha = 0.24f) else Color(0xFFB7C2F5).copy(alpha = 0.26f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBrush)
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)

                val c1 = Offset(w * 0.14f, h * 0.08f)
                val r1 = (w * 0.88f).coerceAtLeast(1f)
                val b1 = Brush.radialGradient(listOf(azureOrb, Color.Transparent), center = c1, radius = r1)

                val c2 = Offset(w * 0.90f, h * 0.34f)
                val r2 = (w * 0.82f).coerceAtLeast(1f)
                val b2 = Brush.radialGradient(listOf(champagneOrb, Color.Transparent), center = c2, radius = r2)

                val c3 = Offset(w * 0.22f, h * 0.82f)
                val r3 = (w * 0.84f).coerceAtLeast(1f)
                val b3 = Brush.radialGradient(listOf(jadeOrb, Color.Transparent), center = c3, radius = r3)

                val c4 = Offset(w * 0.86f, h * 0.09f)
                val r4 = (w * 0.68f).coerceAtLeast(1f)
                val b4 = Brush.radialGradient(listOf(irisOrb, Color.Transparent), center = c4, radius = r4)

                onDrawBehind {
                    drawCircle(brush = b1, radius = r1, center = c1)
                    drawCircle(brush = b4, radius = r4, center = c4)
                    drawCircle(brush = b2, radius = r2, center = c2)
                    drawCircle(brush = b3, radius = r3, center = c3)
                }
            },
        content = content
    )
}

/**
 * Unified Apple Editorial Screen Header used across ALL 5 main tabs.
 */
@Composable
fun LumaScreenHeader(
    eyebrow: String,
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val luma = LocalLumaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelMedium,
                color = luma.champagne,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = trailing
        )
    }
}

/**
 * Unified Monochrome Ink Primary Action Pill.
 */
@Composable
fun LumaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    isLoading: Boolean = false
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val effectiveEnabled = enabled && !isLoading
    val containerColor = when {
        isLoading -> luma.fabContainer.copy(alpha = 0.88f)
        enabled -> luma.fabContainer
        else -> luma.hairline
    }
    val contentColor = if (enabled || isLoading) luma.fabContent else luma.textTertiary
    Row(
        modifier = modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.97f)
            .height(48.dp)
            .clip(shape)
            .background(containerColor)
            .clickable(
                enabled = effectiveEnabled,
                interactionSource = interactionSource,
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = contentColor
            )
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Unified Liquid Frosted Glass Secondary Action Pill.
 */
@Composable
fun LumaFrostedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color? = null,
    enabled: Boolean = true,
    horizontalPadding: Dp = 16.dp
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val contentColor = if (!enabled) luma.textTertiary else (tint ?: luma.textPrimary)
    Row(
        modifier = modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.97f)
            .lumaLiquidGlass(
                shape = shape,
                elevation = 3.dp,
                tintAlpha = if (luma.isDark) 0.72f else 0.78f,
                borderWidth = 0.75.dp
            )
            .height(48.dp)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Unified iOS Frosted Glass Card with directional specular refraction rim and tactile press.
 */
@Composable
fun LumaGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 18.dp,
    elevated: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val cardModifier = if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        val haptic = LocalHapticFeedback.current
        modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.982f)
            .lumaFrostedGlass(
                shape = shape,
                elevation = if (elevated) 14.dp else 0.dp,
                elevated = elevated
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(contentPadding)
    } else {
        modifier
            .lumaFrostedGlass(
                shape = shape,
                elevation = if (elevated) 14.dp else 0.dp,
                elevated = elevated
            )
            .padding(contentPadding)
    }

    Column(
        modifier = cardModifier,
        content = content
    )
}

/**
 * Smoked Sapphire & Champagne Crystal Obsidian Hero Card (Private-Bank Black Card Aesthetic)
 * with zero-idle-cost touch-reactive 3D optical tilt, watchmaking guilloché arcs,
 * sapphire crystal lens highlight, and dp-scaled Fresnel titanium bevels.
 */
@Composable
fun LumaAuroraHeroCard(
    modifier: Modifier = Modifier,
    accentPrimary: Color = Color(0xFF9A7B4F),
    accentSecondary: Color = Color(0xFF282A30),
    accentTertiary: Color = Color(0xFF191A1E),
    content: @Composable ColumnScope.() -> Unit
) {
    val luma = LocalLumaColors.current
    val shape = RoundedCornerShape(26.dp)
    val surfaceBrush = remember(luma.heroStart, luma.heroEnd) {
        Brush.linearGradient(
            colors = listOf(luma.heroStart, luma.heroEnd),
            start = Offset(0f, 0f),
            end = Offset(900f, 700f)
        )
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .lumaOpticalTilt(maxTiltDeg = 2.0f)
            .shadow(
                elevation = if (luma.isDark) 16.dp else 22.dp,
                shape = shape,
                ambientColor = Color(0x4A0B1426),
                spotColor = Color(0x3D0B1426)
            )
            .clip(shape)
            .background(surfaceBrush)
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val guillocheStroke = 0.8.dp.toPx()
                val topRidgeStroke = 1.5.dp.toPx()
                val bottomBounceStroke = 1.2.dp.toPx()

                // Upper-left sapphire crystal optical lens dome reflection
                val crystalLensCenter = Offset(w * 0.14f, -h * 0.18f)
                val crystalLensRadius = (w * 0.72f).coerceAtLeast(1f)
                val crystalLensBrush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF9CC8FF).copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = crystalLensCenter,
                    radius = crystalLensRadius
                )

                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.11f),
                        Color.Transparent
                    ),
                    start = Offset(0f, h * 0.12f),
                    end = Offset(w, h * 0.86f)
                )
                val glowCenter = Offset(w * 0.88f, h * 0.14f)
                val glowRadius = (w * 0.64f).coerceAtLeast(1f)
                val glowBrush = Brush.radialGradient(
                    colors = listOf(accentPrimary.copy(alpha = 0.34f), Color.Transparent),
                    center = glowCenter,
                    radius = glowRadius
                )
                val guillocheCenter = Offset(w * 0.92f, h * 0.16f)
                val guillocheColor = Color(0xFFEAD4AB).copy(alpha = 0.065f)

                val topTitaniumRidge = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xBBEAD4AB),
                        Color.White.copy(alpha = 0.62f),
                        Color(0x99B4D5FF),
                        Color.Transparent
                    ),
                    startX = w * 0.05f,
                    endX = w * 0.95f
                )
                val bottomWarmBounce = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        accentPrimary.copy(alpha = 0.34f),
                        Color.Transparent
                    ),
                    startX = w * 0.16f,
                    endX = w * 0.84f
                )
                onDrawBehind {
                    drawCircle(
                        brush = crystalLensBrush,
                        radius = crystalLensRadius,
                        center = crystalLensCenter
                    )
                    drawLine(
                        brush = sheenBrush,
                        start = Offset(-w * 0.12f, h * 0.14f),
                        end = Offset(w * 1.12f, h * 0.80f),
                        strokeWidth = h * 0.42f
                    )
                    drawCircle(
                        brush = glowBrush,
                        radius = glowRadius,
                        center = glowCenter
                    )
                    // Delicate watchmaking guilloché concentric arcs
                    for (i in 1..4) {
                        drawCircle(
                            color = guillocheColor,
                            radius = w * (0.14f * i),
                            center = guillocheCenter,
                            style = Stroke(width = guillocheStroke)
                        )
                    }
                    drawLine(
                        brush = topTitaniumRidge,
                        start = Offset(w * 0.06f, topRidgeStroke * 0.55f),
                        end = Offset(w * 0.94f, topRidgeStroke * 0.55f),
                        strokeWidth = topRidgeStroke
                    )
                    drawLine(
                        brush = bottomWarmBounce,
                        start = Offset(w * 0.18f, h - bottomBounceStroke * 0.6f),
                        end = Offset(w * 0.82f, h - bottomBounceStroke * 0.6f),
                        strokeWidth = bottomBounceStroke
                    )
                }
            }
            .border(
                width = 1.35.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0x9CEAD4AB),
                        Color.White.copy(alpha = 0.38f),
                        Color.White.copy(alpha = 0.09f),
                        accentPrimary.copy(alpha = 0.34f)
                    ),
                    start = Offset.Zero,
                    end = Offset(900f, 700f)
                ),
                shape = shape
            )
            .padding(22.dp),
        content = content
    )
}

/**
 * Rolling spring animated tabular money text with instant privacy masking.
 */
@Composable
fun RollingMoneyText(
    amount: Double,
    privacyMask: Boolean,
    style: TextStyle,
    color: Color,
    prefix: String = "¥",
    modifier: Modifier = Modifier
) {
    val animatedValue by animateFloatAsState(
        targetValue = amount.toFloat(),
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessLow),
        label = "rolling_money"
    )
    val formatted = if (privacyMask) {
        "${prefix}****"
    } else {
        "$prefix${String.format(Locale.US, "%,.2f", animatedValue.toDouble())}"
    }
    Text(
        text = formatted,
        style = style.copy(fontFeatureSettings = "tnum"),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/**
 * Apple iOS 26 Liquid Glass Segmented Control supporting BOTH tap AND horizontal finger slide!
 */
@Composable
fun LumaSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(16.dp)
    val count = items.size.coerceAtLeast(1)

    var isDragging by remember { mutableStateOf(false) }
    var dragPos by remember(selectedIndex, count) { mutableFloatStateOf(selectedIndex.toFloat()) }
    var dragVelStretch by remember { mutableFloatStateOf(0f) }
    var lastHapticIdx by remember(selectedIndex) { mutableIntStateOf(selectedIndex) }

    val targetPos = if (isDragging) dragPos else selectedIndex.toFloat()
    val animatedPos by animateFloatAsState(
        targetValue = targetPos.coerceIn(0f, (count - 1).toFloat()),
        animationSpec = if (isDragging) LumaMotionSpecs.LiquidTrack else LumaMotionSpecs.LiquidDroplet,
        label = "seg_liquid_pos"
    )
    val lensStretchX by animateFloatAsState(
        targetValue = if (isDragging) (1.045f + dragVelStretch.coerceIn(0f, 0.085f)) else 1f,
        animationSpec = LumaMotionSpecs.LiquidDroplet,
        label = "seg_stretch_x"
    )
    val lensStretchY by animateFloatAsState(
        targetValue = if (isDragging) (1f / sqrt((1.045f + dragVelStretch.coerceIn(0f, 0.085f)).toDouble()).toFloat()) else 1f,
        animationSpec = LumaMotionSpecs.LiquidDroplet,
        label = "seg_stretch_y"
    )

    val trackColor = if (luma.isDark) {
        Color(0xFF151C2B).copy(alpha = 0.78f)
    } else {
        Color(0xFFDDE6F2).copy(alpha = 0.72f)
    }
    val thumbShape = RoundedCornerShape(13.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(trackColor)
            .border(1.dp, luma.glassBorderSubtle, shape)
            .padding(3.dp)
    ) {
        val segmentWidthPx = with(density) { (maxWidth / count).toPx().coerceAtLeast(1f) }
        val segmentWidth = maxWidth / count

        // Drag-to-slide across the track with 120Hz velocity-driven liquid surface tension
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(count) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val idxPos = (offset.x / segmentWidthPx - 0.5f).coerceIn(0f, (count - 1).toFloat())
                            dragPos = idxPos
                            dragVelStretch = 0.02f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val nextPos = (dragPos + dragAmount / segmentWidthPx).coerceIn(0f, (count - 1).toFloat())
                            dragPos = nextPos
                            dragVelStretch = (abs(dragAmount) / 28f).coerceIn(0f, 0.085f)
                            val nearest = nextPos.roundToInt().coerceIn(0, count - 1)
                            if (nearest != lastHapticIdx) {
                                lastHapticIdx = nearest
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(nearest)
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            dragVelStretch = 0f
                            val finalIdx = dragPos.roundToInt().coerceIn(0, count - 1)
                            if (finalIdx != selectedIndex) onSelect(finalIdx)
                        },
                        onDragCancel = {
                            isDragging = false
                            dragVelStretch = 0f
                        }
                    )
                }
        ) {
            // High-contrast sculpted Obsidian / Ivory active pill with optical Fresnel top edge
            Box(
                modifier = Modifier
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = animatedPos * segmentWidthPx
                        scaleX = lensStretchX
                        scaleY = lensStretchY
                    }
                    .shadow(
                        elevation = if (isDragging) 8.dp else 5.dp,
                        shape = thumbShape,
                        ambientColor = Color.Black.copy(alpha = 0.24f),
                        spotColor = Color.Black.copy(alpha = 0.22f)
                    )
                    .clip(thumbShape)
                    .background(luma.fabContainer)
                    .drawBehind {
                        drawLine(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = if (luma.isDark) 0.55f else 0.30f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(size.width * 0.14f, 1.2f),
                            end = Offset(size.width * 0.86f, 1.2f),
                            strokeWidth = 1.6f
                        )
                    }
                    .border(
                        width = 0.75.dp,
                        color = if (luma.isDark) Color.White.copy(alpha = 0.30f) else luma.champagne.copy(alpha = 0.45f),
                        shape = thumbShape
                    )
            )
            Row(modifier = Modifier.fillMaxSize()) {
                items.forEachIndexed { idx, label ->
                    val proximity = (1f - abs(animatedPos - idx)).coerceIn(0f, 1f)
                    val active = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(thumbShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!active) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(idx)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (proximity > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (proximity > 0.5f) luma.fabContent else luma.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                val s = 0.97f + 0.05f * proximity
                                scaleX = s
                                scaleY = s
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Monochrome Sculpted Liquid Glass Quick-Add Capsule.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LumaQuickAddOrb(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(26.dp)

    Row(
        modifier = modifier
            .testTag("quick_add_orb")
            .lumaTactilePress(interactionSource, pressedScale = 0.94f)
            .height(48.dp)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color(0x460D1526),
                spotColor = Color(0x3D0D1526)
            )
            .clip(shape)
            .background(luma.fabContainer)
            .drawBehind {
                val topStroke = 1.4.dp.toPx()
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = if (luma.isDark) 0.72f else 0.44f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.14f, topStroke * 0.6f),
                    end = Offset(size.width * 0.86f, topStroke * 0.6f),
                    strokeWidth = topStroke
                )
            }
            .border(
                width = 1.25.dp,
                brush = Brush.verticalGradient(
                    if (luma.isDark) listOf(Color(0x88FFFFFF), Color(0x28FFFFFF))
                    else listOf(Color(0xA6EAD4AB), Color(0x32FFFFFF))
                ),
                shape = shape
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = "记一笔",
            tint = luma.fabContent,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = "记一笔",
            style = MaterialTheme.typography.titleMedium,
            color = luma.fabContent,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Apple iOS 26 Liquid Glass 5-Tab Floating Dock ("液态玻璃导航栏"):
 * - Rest state: crisp frosted pill track with soft recessed active capsule & high-contrast active accent
 * - Drag / scrub state: a raised optical Liquid Glass magnifying lens bubble swells beyond the dock
 *   top/bottom edges with prismatic chromatic rim dispersion & magnifies icons/labels passing beneath it
 * - Zero-jank performance: drives horizontal bubble translation purely via graphicsLayer (no per-pixel
 *   HorizontalPager scroll thrashing), notifying tab crossings cleanly on integer boundaries.
 */
@Composable
fun LumaFloatingDock(
    selectedTab: MainTab,
    dockPosition: Float,
    onScrubPosition: (Float) -> Unit,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    onDragStateChanged: (Boolean) -> Unit = {}
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val tabs = MainTab.entries
    val maxIdx = (tabs.size - 1).coerceAtLeast(1)
    val dockShape = RoundedCornerShape(34.dp)

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPos by remember { mutableFloatStateOf(dockPosition) }
    var scrubVelocityStretch by remember { mutableFloatStateOf(0f) }
    var scrubDirection by remember { mutableFloatStateOf(0f) }
    var lastHapticTabIdx by remember { mutableIntStateOf(tabs.indexOf(selectedTab).coerceAtLeast(0)) }

    LaunchedEffect(dockPosition, isScrubbing) {
        if (!isScrubbing) {
            scrubPos = dockPosition
            lastHapticTabIdx = dockPosition.roundToInt().coerceIn(0, maxIdx)
        }
    }

    val effectivePos = (if (isScrubbing) scrubPos else dockPosition).coerceIn(0f, maxIdx.toFloat())
    val animatedDockPos by animateFloatAsState(
        targetValue = effectivePos,
        animationSpec = if (isScrubbing) LumaMotionSpecs.LiquidTrack else LumaMotionSpecs.LiquidDroplet,
        label = "dock_pos_spring"
    )
    // Elastic travel squash-stretch when jumping tabs even without finger drag
    val travelDelta = abs(effectivePos - animatedDockPos).coerceIn(0f, 1.5f)
    val restTravelStretchX = 1f + (travelDelta * 0.14f).coerceAtMost(0.18f)
    val restTravelStretchY = 1f - (travelDelta * 0.05f).coerceAtMost(0.06f)

    // 120Hz volume-conserving Apple iOS 26 liquid droplet spring physics
    val lensExpandProgress by animateFloatAsState(
        targetValue = if (isScrubbing) 1f else 0f,
        animationSpec = LumaMotionSpecs.LiquidDroplet,
        label = "liquid_lens_expand"
    )
    val animatedStretchX by animateFloatAsState(
        targetValue = if (isScrubbing) (1.22f + scrubVelocityStretch.coerceIn(0f, 0.20f)) else 1f,
        animationSpec = LumaMotionSpecs.LiquidDroplet,
        label = "liquid_lens_stretch_x"
    )
    // Conserve droplet volume: as velocity stretches X wider, Y subtly compresses from 1.34 -> 1.24
    val animatedStretchY by animateFloatAsState(
        targetValue = if (isScrubbing) (1.34f - scrubVelocityStretch.coerceIn(0f, 0.16f) * 0.45f) else 1f,
        animationSpec = LumaMotionSpecs.LiquidDroplet,
        label = "liquid_lens_stretch_y"
    )
    val animatedTiltBias by animateFloatAsState(
        targetValue = if (isScrubbing) scrubDirection.coerceIn(-1f, 1f) else 0f,
        animationSpec = LumaMotionSpecs.LiquidDroplet,
        label = "liquid_lens_tilt"
    )

    val activeAccent = if (luma.isDark) Color(0xFFE4C58D) else Color(0xFF0E9F6E)
    val inactiveInk = if (luma.isDark) Color(0xFFA2A3AE) else Color(0xFF18191D)

    val dockTrackBg = remember(luma.isDark) {
        Brush.verticalGradient(
            colors = if (luma.isDark) {
                listOf(Color(0xC8202A40), Color(0xB8111726), Color(0xC00D121F))
            } else {
                listOf(Color(0xD4FFFFFF), Color(0xB2EDF4FE), Color(0xC0EAE7DF))
            }
        )
    }
    val dockTrackBorder = remember(luma.isDark, luma.champagne) {
        Brush.linearGradient(
            colors = if (luma.isDark) {
                listOf(
                    Color.White.copy(alpha = 0.52f),
                    Color(0x6684D2FF),
                    Color(0x30B89EFF),
                    Color.White.copy(alpha = 0.10f),
                    luma.champagne.copy(alpha = 0.36f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 1.0f),
                    Color(0x9CBCE0FF),
                    Color(0x36C8B8FF),
                    Color(0x221B2A44),
                    Color(0x90EBD4AE)
                )
            },
            start = Offset.Zero,
            end = Offset(860f, 210f)
        )
    }
    val restPillBg = remember(luma.isDark) {
        Brush.verticalGradient(
            colors = if (luma.isDark) {
                listOf(
                    Color.White.copy(alpha = 0.28f),
                    Color(0xFF7CA7E8).copy(alpha = 0.13f),
                    Color.White.copy(alpha = 0.10f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.98f),
                    Color(0xFFE6F1FF).copy(alpha = 0.76f),
                    Color.White.copy(alpha = 0.90f)
                )
            }
        )
    }
    val restPillBorder = remember(luma.isDark, luma.champagne) {
        Brush.linearGradient(
            colors = if (luma.isDark) {
                listOf(
                    Color.White.copy(alpha = 0.64f),
                    Color(0x887EE2FF),
                    Color(0x48BBA4FF),
                    luma.champagne.copy(alpha = 0.44f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 1.0f),
                    Color(0x989BD0FF),
                    Color(0x52C2B0FF),
                    Color(0x4A0E9F6E)
                )
            },
            start = Offset.Zero,
            end = Offset(190f, 145f)
        )
    }
    val bubbleBodyBg = remember(luma.isDark) {
        Brush.verticalGradient(
            colors = if (luma.isDark) {
                listOf(
                    Color.White.copy(alpha = 0.30f),
                    Color(0xFF8CD6FF).copy(alpha = 0.08f),
                    Color.White.copy(alpha = 0.04f),
                    Color.White.copy(alpha = 0.22f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.72f),
                    Color(0xFFD8EEFF).copy(alpha = 0.20f),
                    Color.White.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.58f)
                )
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        // Outer unclipped host (84dp tall) so the magnified Liquid Glass bubble overflows top & bottom cleanly
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .height(84.dp),
            contentAlignment = Alignment.Center
        ) {
            val trackHorizontalPad = 5.dp
            val innerWidth = maxWidth - trackHorizontalPad * 2
            val itemWidth = innerWidth / tabs.size
            val itemWidthPx = with(density) { itemWidth.toPx().coerceAtLeast(1f) }

            // 1. Base Translucent Optical Liquid Glass Capsule Dock Track (64dp tall)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .shadow(
                        elevation = if (luma.isDark) 20.dp else 26.dp,
                        shape = dockShape,
                        ambientColor = Color(0x400B1426),
                        spotColor = Color(0x360B1426)
                    )
                    .clip(dockShape)
                    .background(brush = dockTrackBg)
                    .drawWithCache {
                        val w = size.width.coerceAtLeast(1f)
                        val h = size.height.coerceAtLeast(1f)
                        val topLipPx = 1.6.dp.toPx()
                        val bottomCausticPx = 1.35.dp.toPx()
                        val topFresnel = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFF9EE0FF).copy(alpha = if (luma.isDark) 0.42f else 0.78f),
                                Color.White.copy(alpha = if (luma.isDark) 0.68f else 1.0f),
                                Color(0xFFFFE5BC).copy(alpha = if (luma.isDark) 0.36f else 0.66f),
                                Color.Transparent
                            ),
                            startX = w * 0.05f,
                            endX = w * 0.95f
                        )
                        val bottomCaustic = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                if (luma.isDark) Color(0x788CC0F8) else Color.White.copy(alpha = 0.90f),
                                Color.Transparent
                            ),
                            startX = w * 0.12f,
                            endX = w * 0.88f
                        )
                        onDrawBehind {
                            drawLine(
                                brush = topFresnel,
                                start = Offset(w * 0.05f, topLipPx * 0.6f),
                                end = Offset(w * 0.95f, topLipPx * 0.6f),
                                strokeWidth = topLipPx
                            )
                            drawLine(
                                brush = bottomCaustic,
                                start = Offset(w * 0.12f, h - bottomCausticPx * 0.6f),
                                end = Offset(w * 0.88f, h - bottomCausticPx * 0.6f),
                                strokeWidth = bottomCausticPx
                            )
                        }
                    }
                    .border(
                        width = 1.35.dp,
                        brush = dockTrackBorder,
                        shape = dockShape
                    )
            ) {
                // Gliding optical caustic refraction glow under the active tab lens (pure graphicsLayer shift)
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(horizontal = trackHorizontalPad)
                        .width(itemWidth)
                        .height(54.dp)
                        .graphicsLayer {
                            translationX = animatedDockPos * itemWidthPx
                            scaleX = 1.35f + lensExpandProgress * 0.25f
                            alpha = if (luma.isDark) 0.30f else 0.22f
                        }
                        .drawWithCache {
                            val glow = Brush.radialGradient(
                                colors = listOf(activeAccent, Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.55f),
                                radius = size.width * 0.68f
                            )
                            onDrawBehind { drawCircle(brush = glow) }
                        }
                )
            }

            // 2. Interactive Scrubbing Overlay & Tab Items
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .padding(horizontal = trackHorizontalPad)
                    .pointerInput(tabs.size) {
                        detectHorizontalDragGestures(
                            onDragStart = { startOffset ->
                                isScrubbing = true
                                onDragStateChanged(true)
                                val touchedIdx = (startOffset.x / itemWidthPx - 0.5f).coerceIn(0f, maxIdx.toFloat())
                                scrubPos = touchedIdx
                                scrubVelocityStretch = 0.05f
                                scrubDirection = 0f
                                val crossedIdx = touchedIdx.roundToInt().coerceIn(0, maxIdx)
                                if (crossedIdx != lastHapticTabIdx) {
                                    lastHapticTabIdx = crossedIdx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onScrubPosition(crossedIdx.toFloat())
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val next = (scrubPos + dragAmount / itemWidthPx).coerceIn(0f, maxIdx.toFloat())
                                scrubPos = next
                                scrubVelocityStretch = (abs(dragAmount) / 20f).coerceIn(0f, 0.20f)
                                scrubDirection = (dragAmount / 16f).coerceIn(-1f, 1f)

                                val crossedIdx = next.roundToInt().coerceIn(0, maxIdx)
                                if (crossedIdx != lastHapticTabIdx) {
                                    lastHapticTabIdx = crossedIdx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onScrubPosition(crossedIdx.toFloat())
                                }
                            },
                            onDragEnd = {
                                val targetTabIdx = scrubPos.roundToInt().coerceIn(0, maxIdx)
                                isScrubbing = false
                                scrubVelocityStretch = 0f
                                scrubDirection = 0f
                                onDragStateChanged(false)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectTab(tabs[targetTabIdx])
                            },
                            onDragCancel = {
                                val targetTabIdx = scrubPos.roundToInt().coerceIn(0, maxIdx)
                                isScrubbing = false
                                scrubVelocityStretch = 0f
                                scrubDirection = 0f
                                onDragStateChanged(false)
                                onSelectTab(tabs[targetTabIdx])
                            }
                        )
                    }
            ) {
                // 2a. Rest-State Sculpted Mini Liquid Glass Crystal Lens (elastic travel + chromatic Fresnel)
                if (lensExpandProgress < 0.96f) {
                    val restPillShape = RoundedCornerShape(28.dp)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(itemWidth)
                            .height(54.dp)
                            .graphicsLayer {
                                translationX = animatedDockPos * itemWidthPx
                                scaleX = restTravelStretchX
                                scaleY = restTravelStretchY
                                alpha = (1f - lensExpandProgress).coerceIn(0f, 1f)
                            }
                            .shadow(
                                elevation = if (luma.isDark) 7.dp else 8.dp,
                                shape = restPillShape,
                                ambientColor = Color(0x2F0C1A33),
                                spotColor = Color(0x260C1A33)
                            )
                            .clip(restPillShape)
                            .background(brush = restPillBg)
                            .drawWithCache {
                                val w = size.width.coerceAtLeast(1f)
                                val h = size.height.coerceAtLeast(1f)
                                val topCatch = 1.4.dp.toPx()
                                val bottomCatch = 1.15.dp.toPx()
                                val topBrush = Brush.horizontalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color(0xFFADE5FF).copy(alpha = if (luma.isDark) 0.45f else 0.72f),
                                        Color.White.copy(alpha = if (luma.isDark) 0.80f else 1.0f),
                                        Color.Transparent
                                    ),
                                    startX = w * 0.14f,
                                    endX = w * 0.86f
                                )
                                val bottomBrush = Brush.horizontalGradient(
                                    listOf(
                                        Color.Transparent,
                                        (if (luma.isDark) luma.champagne else Color.White).copy(alpha = if (luma.isDark) 0.36f else 0.88f),
                                        Color.Transparent
                                    ),
                                    startX = w * 0.20f,
                                    endX = w * 0.80f
                                )
                                onDrawBehind {
                                    drawLine(
                                        brush = topBrush,
                                        start = Offset(w * 0.14f, topCatch * 0.6f),
                                        end = Offset(w * 0.86f, topCatch * 0.6f),
                                        strokeWidth = topCatch
                                    )
                                    drawLine(
                                        brush = bottomBrush,
                                        start = Offset(w * 0.20f, h - bottomCatch * 0.7f),
                                        end = Offset(w * 0.80f, h - bottomCatch * 0.7f),
                                        strokeWidth = bottomCatch
                                    )
                                }
                            }
                            .border(
                                width = 1.2.dp,
                                brush = restPillBorder,
                                shape = restPillShape
                            )
                    )
                }

                // 2b. Tab Icons & Labels (smoothly magnified when lens glides over them + spring pop on selection)
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val distance = abs(animatedDockPos - idx)
                        val proximity = (1f - distance / 0.92f).coerceIn(0f, 1f)
                        val active = proximity > 0.52f || (!isScrubbing && tab == selectedTab)
                        val icon = when (tab) {
                            MainTab.LEDGER -> if (active) LumaIcons.ReceiptLong else LumaIcons.ReceiptLongOutlined
                            MainTab.STATS -> if (active) LumaIcons.PieChart else LumaIcons.PieChartOutlined
                            MainTab.AI_ADVISOR -> if (active) LumaIcons.Insights else LumaIcons.InsightsOutlined
                            MainTab.SAVINGS -> if (active) LumaIcons.Savings else LumaIcons.SavingsOutlined
                            MainTab.PROFILE -> if (active) LumaIcons.Tune else LumaIcons.TuneOutlined
                        }
                        val selectionPop by animateFloatAsState(
                            targetValue = if (active && !isScrubbing) 1.08f else 1f,
                            animationSpec = LumaMotionSpecs.LiquidDroplet,
                            label = "dock_tab_pop_$idx"
                        )
                        val magnifyScale = selectionPop + proximity * (0.04f + lensExpandProgress * 0.26f)
                        val tintColor = if (proximity > 0.45f) activeAccent else inactiveInk

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("nav_tab_${tab.name.lowercase()}")
                                .clip(RoundedCornerShape(28.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectTab(tab)
                                },
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.title,
                                tint = tintColor,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = magnifyScale
                                        scaleY = magnifyScale
                                        translationY = -proximity * lensExpandProgress * 2.8f
                                    }
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tab.title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = tintColor,
                                maxLines = 1,
                                modifier = Modifier.graphicsLayer {
                                    val textScale = 0.96f + proximity * (0.05f + lensExpandProgress * 0.15f)
                                    scaleX = textScale
                                    scaleY = textScale
                                }
                            )
                        }
                    }
                }

                // 2c. Raised Apple iOS 26 Optical Liquid Glass Magnifying Lens Bubble (drawn OVER icons)
                if (lensExpandProgress > 0.02f) {
                    val bubbleShape = RoundedCornerShape(36.dp)
                    val prismaticRim = remember {
                        Brush.sweepGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.99f),
                                Color(0xFF6CE8FF).copy(alpha = 0.68f),
                                Color(0xFFB89CFF).copy(alpha = 0.56f),
                                Color.White.copy(alpha = 0.92f),
                                Color(0xFFFFD194).copy(alpha = 0.62f),
                                Color(0xFF66E8C4).copy(alpha = 0.56f),
                                Color.White.copy(alpha = 0.99f)
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(itemWidth)
                            .height(58.dp)
                            .graphicsLayer {
                                translationX = animatedDockPos * itemWidthPx
                                scaleX = animatedStretchX
                                scaleY = animatedStretchY
                                rotationZ = animatedTiltBias * 2.4f
                                alpha = lensExpandProgress.coerceIn(0f, 1f)
                            }
                            .shadow(
                                elevation = 20.dp,
                                shape = bubbleShape,
                                ambientColor = Color(0x36000000),
                                spotColor = Color(0x2C000000)
                            )
                            .clip(bubbleShape)
                            .background(brush = bubbleBodyBg)
                            .drawWithCache {
                                val w = size.width.coerceAtLeast(1f)
                                val h = size.height.coerceAtLeast(1f)
                                val convexHighlight = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = if (luma.isDark) 0.42f else 0.86f),
                                        Color(0xFF9DE6FF).copy(alpha = if (luma.isDark) 0.16f else 0.28f),
                                        Color.Transparent
                                    ),
                                    center = Offset(w * 0.5f, h * 0.10f),
                                    radius = w * 0.58f
                                )
                                val bottomCaustic = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color(0xFFFFE1B2).copy(alpha = if (luma.isDark) 0.46f else 0.80f),
                                        Color.White.copy(alpha = if (luma.isDark) 0.52f else 0.94f),
                                        Color(0xFF8BE2FF).copy(alpha = if (luma.isDark) 0.40f else 0.72f),
                                        Color.Transparent
                                    ),
                                    startX = w * 0.12f,
                                    endX = w * 0.88f
                                )
                                onDrawBehind {
                                    drawCircle(brush = convexHighlight, radius = w * 0.58f, center = Offset(w * 0.5f, h * 0.10f))
                                    drawLine(
                                        brush = bottomCaustic,
                                        start = Offset(w * 0.16f, h - 2.4f),
                                        end = Offset(w * 0.84f, h - 2.4f),
                                        strokeWidth = 2.4f
                                    )
                                }
                            }
                            .border(
                                width = 1.75.dp,
                                brush = prismaticRim,
                                shape = bubbleShape
                            )
                    )
                }
            }
        }
    }
}

/**
 * Dynamic-Island inspired floating frosted editorial toast pill with optional quick action (e.g. Undo).
 */
@Composable
fun LumaDynamicToast(
    toast: ToastBanner?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 36.dp.toPx() }
    val dragOffsetY = remember(toast?.id) { androidx.compose.animation.core.Animatable(0f) }

    LaunchedEffect(toast?.id) {
        if (toast != null) {
            delay(if (toast.actionLabel != null) 4200 else 3200)
            onDismiss()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 8.dp, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = slideInVertically(
                initialOffsetY = { -it },
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f)
            ) + fadeIn(animationSpec = tween(160)),
            exit = slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 520f)
            ) + fadeOut(animationSpec = tween(140))
        ) {
            if (toast != null) {
                val pillColor = if (toast.isWarning) Color(0xFF281E17) else Color(0xFF17181B)
                val accent = if (toast.isWarning) Color(0xFFDAA44A) else Color(0xFF4BA87D)
                val velocityTracker = remember(toast.id) { VelocityTracker() }
                Row(
                    modifier = Modifier
                        .graphicsLayer {
                            translationY = dragOffsetY.value
                            val dismissProgress = (-dragOffsetY.value / (dismissThresholdPx * 2f)).coerceIn(0f, 1f)
                            alpha = (1f - dismissProgress * 0.55f).coerceIn(0.3f, 1f)
                            val s = 1f - dismissProgress * 0.04f
                            scaleX = s
                            scaleY = s
                        }
                        .pointerInput(toast.id) {
                            detectVerticalDragGestures(
                                onDragStart = { velocityTracker.resetTracking() },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val next = dragOffsetY.value + if (dragAmount > 0f) dragAmount * 0.22f else dragAmount
                                    scope.launch { dragOffsetY.snapTo(next.coerceIn(-180f, 28f)) }
                                },
                                onDragEnd = {
                                    val velY = velocityTracker.calculateVelocity().y
                                    if (dragOffsetY.value < -dismissThresholdPx || velY < -600f) {
                                        scope.launch {
                                            dragOffsetY.animateTo(-160f, LumaMotionSpecs.SheetSpring)
                                            onDismiss()
                                        }
                                    } else {
                                        scope.launch {
                                            dragOffsetY.animateTo(0f, LumaMotionSpecs.LiquidDroplet)
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch { dragOffsetY.animateTo(0f, LumaMotionSpecs.LiquidDroplet) }
                                }
                            )
                        }
                        .shadow(16.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x40000000), spotColor = Color(0x36000000))
                        .clip(RoundedCornerShape(24.dp))
                        .background(pillColor.copy(alpha = 0.94f))
                        .drawBehind {
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color.White.copy(alpha = 0.36f), Color.Transparent)
                                ),
                                start = Offset(size.width * 0.14f, 1.2f),
                                end = Offset(size.width * 0.86f, 1.2f),
                                strokeWidth = 1.6f
                            )
                        }
                        .border(
                            0.85.dp,
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f))
                            ),
                            RoundedCornerShape(24.dp)
                        )
                        .clickable { onDismiss() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (toast.isWarning) LumaIcons.WarningAmber else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = toast.message,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFF6F5F1),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!toast.actionLabel.isNullOrBlank() && toast.onAction != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.16f))
                                .clickable {
                                    toast.onAction.invoke()
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = toast.actionLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFF3D59B),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Animated dual-wave liquid glass savings jar drawn natively with Compose Canvas.
 */
@Composable
fun LumaLiquidJarCanvas(
    progress: Float,
    liquidColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessVeryLow),
        label = "jar_fill"
    )
    val waveTransition = rememberInfiniteTransition(label = "jar_wave")
    val phase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    val backWave = remember { Path() }
    val frontWave = remember { Path() }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(liquidColor.copy(alpha = 0.08f))
            .border(0.75.dp, liquidColor.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val baseHeight = h * (1f - clamped)
            val amplitude = if (clamped in 0.03f..0.97f) 6f else 1.5f
            val step = (w / 24f).coerceAtLeast(6f)

            backWave.rewind()
            backWave.moveTo(0f, h)
            var x = 0f
            while (x <= w + step) {
                val cx = x.coerceAtMost(w)
                val y = baseHeight + sin((cx / w * 2 * PI + phase + 1.4).toDouble()).toFloat() * amplitude
                backWave.lineTo(cx, y)
                x += step
            }
            backWave.lineTo(w, h)
            backWave.close()
            drawPath(backWave, color = liquidColor.copy(alpha = 0.26f))

            frontWave.rewind()
            frontWave.moveTo(0f, h)
            x = 0f
            while (x <= w + step) {
                val cx = x.coerceAtMost(w)
                val y = baseHeight + sin((cx / w * 2 * PI - phase).toDouble()).toFloat() * (amplitude * 0.85f)
                frontWave.lineTo(cx, y)
                x += step
            }
            frontWave.lineTo(w, h)
            frontWave.close()
            drawPath(
                path = frontWave,
                brush = Brush.verticalGradient(
                    colors = listOf(liquidColor.copy(alpha = 0.72f), liquidColor.copy(alpha = 0.92f)),
                    startY = baseHeight,
                    endY = h
                )
            )
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${(clamped * 100).toInt()}%",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = if (clamped > 0.52f) Color.White else liquidColor
            )
        }
    }
}

/**
 * Spring-animated precision capsule progress bar with luminous highlight rim.
 */
@Composable
fun LumaAnimatedProgressBar(
    progress: Float,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessLow),
        label = "luma_progress_bar"
    )
    val shape = RoundedCornerShape(height)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(trackColor)
    ) {
        if (animatedProgress > 0.004f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedProgress)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                color.copy(alpha = 0.84f),
                                color
                            )
                        )
                    )
                    .drawBehind {
                        drawLine(
                            color = Color.White.copy(alpha = 0.28f),
                            start = Offset(0f, 1f),
                            end = Offset(size.width, 1f),
                            strokeWidth = 1.4f
                        )
                    }
            )
        }
    }
}

/**
 * Compact Quiet-Luxury action pill for section headers (replaces inconsistent Material OutlinedButton/Button).
 */
@Composable
fun LumaCompactGlassActionPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = false
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    val contentColor = if (filled) luma.fabContent else luma.textPrimary

    Row(
        modifier = modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.96f)
            .then(
                if (filled) {
                    Modifier
                        .clip(shape)
                        .background(luma.fabContainer)
                } else {
                    Modifier.lumaLiquidGlass(
                        shape = shape,
                        elevation = 2.dp,
                        tintAlpha = if (luma.isDark) 0.70f else 0.84f,
                        borderWidth = 0.75.dp
                    )
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}


