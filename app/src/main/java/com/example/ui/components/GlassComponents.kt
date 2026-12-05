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
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

fun formatMoney(
    amount: Double,
    privacyMask: Boolean = false,
    prefix: String = "¥"
): String {
    if (privacyMask) return "${prefix}****"
    return "$prefix${String.format(Locale.US, "%,.2f", amount)}"
}

/**
 * Quiet-Luxury Studio Optical Backdrop.
 */
@Composable
fun LumaAmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val luma = LocalLumaColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(luma.canvasBackground)
    ) {
        Canvas(
            modifier = Modifier.fillMaxSize()
        ) {
            val topLight = if (luma.isDark) {
                luma.champagne.copy(alpha = 0.085f)
            } else {
                Color(0xFFE6DAC6).copy(alpha = 0.42f)
            }
            val midAccent = if (luma.isDark) {
                Color(0xFF4B6988).copy(alpha = 0.09f)
            } else {
                Color(0xFFDCE5EC).copy(alpha = 0.36f)
            }
            val lowerWarmth = if (luma.isDark) {
                Color(0xFF3A6B6E).copy(alpha = 0.06f)
            } else {
                Color(0xFFEBE4D7).copy(alpha = 0.32f)
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(topLight, Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 0.08f),
                    radius = size.width * 0.78f
                ),
                radius = size.width * 0.78f,
                center = Offset(size.width * 0.18f, size.height * 0.08f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(midAccent, Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.34f),
                    radius = size.width * 0.68f
                ),
                radius = size.width * 0.68f,
                center = Offset(size.width * 0.88f, size.height * 0.34f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(lowerWarmth, Color.Transparent),
                    center = Offset(size.width * 0.30f, size.height * 0.84f),
                    radius = size.width * 0.72f
                ),
                radius = size.width * 0.72f,
                center = Offset(size.width * 0.30f, size.height * 0.84f)
            )
        }
        content()
    }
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
    enabled: Boolean = true
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.97f)
            .height(48.dp)
            .clip(shape)
            .background(if (enabled) luma.fabContainer else luma.hairline)
            .clickable(
                enabled = enabled,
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
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) luma.fabContent else luma.textTertiary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) luma.fabContent else luma.textTertiary,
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
    enabled: Boolean = true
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
            .padding(horizontal = 16.dp),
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
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .then(
                if (onClick != null) Modifier.lumaTactilePress(interactionSource, pressedScale = 0.985f)
                else Modifier
            )
            .lumaFrostedGlass(
                shape = shape,
                elevation = if (elevated) 10.dp else 4.dp,
                elevated = elevated
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    }
                } else Modifier
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * Matte Obsidian Architectural Hero Card (Private-Bank Black Card Aesthetic).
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
    val shape = RoundedCornerShape(24.dp)
    val surfaceBrush = Brush.linearGradient(
        colors = listOf(luma.heroStart, luma.heroEnd),
        start = Offset(0f, 0f),
        end = Offset(900f, 700f)
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (luma.isDark) 8.dp else 14.dp,
                shape = shape,
                ambientColor = Color(0x2B000000),
                spotColor = Color(0x2B000000)
            )
            .clip(shape)
            .background(surfaceBrush)
            .drawBehind {
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        start = Offset(0f, size.height * 0.2f),
                        end = Offset(size.width, size.height * 0.85f)
                    ),
                    start = Offset(-size.width * 0.1f, size.height * 0.15f),
                    end = Offset(size.width * 1.1f, size.height * 0.78f),
                    strokeWidth = size.height * 0.42f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentPrimary.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.08f),
                        radius = size.width * 0.56f
                    ),
                    radius = size.width * 0.56f,
                    center = Offset(size.width * 0.92f, size.height * 0.08f)
                )
            }
            .border(
                width = 0.85.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color(0x4AD4B98C),
                        Color.White.copy(alpha = 0.06f)
                    )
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
    var lastHapticIdx by remember(selectedIndex) { mutableIntStateOf(selectedIndex) }

    val targetPos = if (isDragging) dragPos else selectedIndex.toFloat()
    val animatedPos by animateFloatAsState(
        targetValue = targetPos.coerceIn(0f, (count - 1).toFloat()),
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "seg_liquid_pos"
    )
    val lensStretch by animateFloatAsState(
        targetValue = if (isDragging) 1.07f else 1f,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium),
        label = "seg_stretch"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .lumaLiquidGlass(
                shape = shape,
                elevation = 2.dp,
                tintAlpha = if (luma.isDark) 0.58f else 0.52f,
                borderWidth = 0.65.dp,
                highlightBias = if (count > 1) animatedPos / (count - 1) else 0.5f
            )
            .padding(3.dp)
    ) {
        val segmentWidthPx = with(density) { (maxWidth / count).toPx().coerceAtLeast(1f) }
        val segmentWidth = maxWidth / count

        // Drag-to-slide across the track
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(count) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val idxPos = (offset.x / segmentWidthPx - 0.5f).coerceIn(0f, (count - 1).toFloat())
                            dragPos = idxPos
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val nextPos = (dragPos + dragAmount / segmentWidthPx).coerceIn(0f, (count - 1).toFloat())
                            dragPos = nextPos
                            val nearest = nextPos.roundToInt().coerceIn(0, count - 1)
                            if (nearest != lastHapticIdx) {
                                lastHapticIdx = nearest
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(nearest)
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            val finalIdx = dragPos.roundToInt().coerceIn(0, count - 1)
                            if (finalIdx != selectedIndex) onSelect(finalIdx)
                        },
                        onDragCancel = { isDragging = false }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset((animatedPos * segmentWidthPx).roundToInt(), 0) }
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .lumaLiquidGlass(
                        shape = RoundedCornerShape(13.dp),
                        elevation = 4.dp,
                        tintAlpha = if (luma.isDark) 0.52f else 0.92f,
                        borderWidth = 0.8.dp,
                        stretchX = lensStretch,
                        stretchY = if (isDragging) 1.03f else 1f,
                        highlightBias = if (count > 1) animatedPos / (count - 1) else 0.5f,
                        isActiveLens = true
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
                            .clip(RoundedCornerShape(13.dp))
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
                            color = if (proximity > 0.5f) luma.textPrimary else luma.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                val s = 0.98f + 0.04f * proximity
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
                elevation = 14.dp,
                shape = shape,
                ambientColor = Color(0x36000000),
                spotColor = Color(0x36000000)
            )
            .clip(shape)
            .background(luma.fabContainer)
            .drawBehind {
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = if (luma.isDark) 0.48f else 0.28f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.16f, 1.5f),
                    end = Offset(size.width * 0.84f, 1.5f),
                    strokeWidth = 2f
                )
            }
            .border(
                width = 0.9.dp,
                brush = Brush.verticalGradient(
                    if (luma.isDark) listOf(Color(0x66FFFFFF), Color(0x18FFFFFF))
                    else listOf(Color(0x70D4B98C), Color(0x22FFFFFF))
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
    var lastHapticTabIdx by remember { mutableIntStateOf(tabs.indexOf(selectedTab).coerceAtLeast(0)) }

    LaunchedEffect(dockPosition, isScrubbing) {
        if (!isScrubbing) {
            scrubPos = dockPosition
            lastHapticTabIdx = dockPosition.roundToInt().coerceIn(0, maxIdx)
        }
    }

    val effectivePos = (if (isScrubbing) scrubPos else dockPosition).coerceIn(0f, maxIdx.toFloat())

    // Smooth spring expansion when finger presses & glides (matches Apple iOS 26 magnifying droplet)
    val lensExpandProgress by animateFloatAsState(
        targetValue = if (isScrubbing) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "liquid_lens_expand"
    )
    val animatedStretchX by animateFloatAsState(
        targetValue = if (isScrubbing) (1.22f + scrubVelocityStretch.coerceIn(0f, 0.14f)) else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "liquid_lens_stretch_x"
    )
    val animatedStretchY by animateFloatAsState(
        targetValue = if (isScrubbing) 1.32f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "liquid_lens_stretch_y"
    )

    val activeAccent = if (luma.isDark) Color(0xFFE4C58D) else Color(0xFF0E9F6E)
    val inactiveInk = if (luma.isDark) Color(0xFFA2A3AE) else Color(0xFF18191D)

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
                .height(82.dp),
            contentAlignment = Alignment.Center
        ) {
            val trackHorizontalPad = 5.dp
            val innerWidth = maxWidth - trackHorizontalPad * 2
            val itemWidth = innerWidth / tabs.size
            val itemWidthPx = with(density) { itemWidth.toPx().coerceAtLeast(1f) }

            // 1. Base Frosted Translucent Capsule Dock Track (64dp tall)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .shadow(
                        elevation = if (luma.isDark) 12.dp else 18.dp,
                        shape = dockShape,
                        ambientColor = Color(0x28000000),
                        spotColor = Color(0x22000000)
                    )
                    .clip(dockShape)
                    .background(
                        brush = Brush.verticalGradient(
                            colors = if (luma.isDark) {
                                listOf(Color(0xE823252C), Color(0xE017181E))
                            } else {
                                listOf(Color(0xF5FFFFFF), Color(0xEBF7F8FA))
                            }
                        )
                    )
                    .border(
                        width = 0.9.dp,
                        brush = Brush.verticalGradient(
                            colors = if (luma.isDark) {
                                listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f))
                            } else {
                                listOf(Color.White.copy(alpha = 0.98f), Color(0x18000000))
                            }
                        ),
                        shape = dockShape
                    )
            )

            // 2. Interactive Scrubbing Overlay & Tab Items
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .padding(horizontal = trackHorizontalPad)
                    .pointerInput(tabs.size) {
                        detectHorizontalDragGestures(
                            onDragStart = { startOffset ->
                                isScrubbing = true
                                onDragStateChanged(true)
                                val touchedIdx = (startOffset.x / itemWidthPx - 0.5f).coerceIn(0f, maxIdx.toFloat())
                                scrubPos = touchedIdx
                                scrubVelocityStretch = 0.05f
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
                                scrubVelocityStretch = (abs(dragAmount) / 26f).coerceIn(0f, 0.14f)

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
                                onDragStateChanged(false)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectTab(tabs[targetTabIdx])
                            },
                            onDragCancel = {
                                val targetTabIdx = scrubPos.roundToInt().coerceIn(0, maxIdx)
                                isScrubbing = false
                                scrubVelocityStretch = 0f
                                onDragStateChanged(false)
                                onSelectTab(tabs[targetTabIdx])
                            }
                        )
                    }
            ) {
                // 2a. Rest-State Recessed Pill Highlight (fades out cleanly as magnifying lens rises)
                if (lensExpandProgress < 0.96f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(itemWidth)
                            .height(54.dp)
                            .graphicsLayer {
                                translationX = effectivePos * itemWidthPx
                                alpha = (1f - lensExpandProgress).coerceIn(0f, 1f)
                            }
                            .clip(RoundedCornerShape(28.dp))
                            .background(
                                if (luma.isDark) Color.White.copy(alpha = 0.14f)
                                else Color(0xFFE4E6EB).copy(alpha = 0.78f)
                            )
                    )
                }

                // 2b. Tab Icons & Labels (smoothly magnified when lens glides over them)
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val distance = abs(effectivePos - idx)
                        val proximity = (1f - distance / 0.92f).coerceIn(0f, 1f)
                        val active = proximity > 0.52f || (!isScrubbing && tab == selectedTab)
                        val icon = when (tab) {
                            MainTab.LEDGER -> if (active) LumaIcons.ReceiptLong else LumaIcons.ReceiptLongOutlined
                            MainTab.STATS -> if (active) LumaIcons.PieChart else LumaIcons.PieChartOutlined
                            MainTab.AI_ADVISOR -> if (active) LumaIcons.Insights else LumaIcons.InsightsOutlined
                            MainTab.SAVINGS -> if (active) LumaIcons.Savings else LumaIcons.SavingsOutlined
                            MainTab.PROFILE -> if (active) LumaIcons.Tune else LumaIcons.TuneOutlined
                        }
                        val magnifyScale = 1f + proximity * (0.06f + lensExpandProgress * 0.22f)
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
                                    val textScale = 0.96f + proximity * (0.05f + lensExpandProgress * 0.14f)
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
                    val prismaticRim = Brush.sweepGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.95f * lensExpandProgress),
                            Color(0xFF7BE8FF).copy(alpha = 0.52f * lensExpandProgress),
                            Color(0xFFB59CFF).copy(alpha = 0.45f * lensExpandProgress),
                            Color.White.copy(alpha = 0.85f * lensExpandProgress),
                            Color(0xFFFFD39B).copy(alpha = 0.48f * lensExpandProgress),
                            Color(0xFF6FE4C6).copy(alpha = 0.46f * lensExpandProgress),
                            Color.White.copy(alpha = 0.95f * lensExpandProgress)
                        )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(itemWidth)
                            .height(58.dp)
                            .graphicsLayer {
                                translationX = effectivePos * itemWidthPx
                                scaleX = animatedStretchX
                                scaleY = animatedStretchY
                                alpha = lensExpandProgress.coerceIn(0f, 1f)
                            }
                            .shadow(
                                elevation = 14.dp,
                                shape = bubbleShape,
                                ambientColor = Color(0x2A000000),
                                spotColor = Color(0x22000000)
                            )
                            .clip(bubbleShape)
                            .background(
                                brush = Brush.verticalGradient(
                                    colors = if (luma.isDark) {
                                        listOf(
                                            Color.White.copy(alpha = 0.20f),
                                            Color.White.copy(alpha = 0.05f),
                                            Color.White.copy(alpha = 0.16f)
                                        )
                                    } else {
                                        listOf(
                                            Color.White.copy(alpha = 0.56f),
                                            Color.White.copy(alpha = 0.14f),
                                            Color.White.copy(alpha = 0.48f)
                                        )
                                    }
                                )
                            )
                            .border(
                                width = 1.6.dp,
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
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
            ) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut()
        ) {
            if (toast != null) {
                val pillColor = if (toast.isWarning) Color(0xFF281E17) else Color(0xFF17181B)
                val accent = if (toast.isWarning) Color(0xFFDAA44A) else Color(0xFF4BA87D)
                Row(
                    modifier = Modifier
                        .shadow(14.dp, RoundedCornerShape(24.dp))
                        .clip(RoundedCornerShape(24.dp))
                        .background(pillColor.copy(alpha = 0.94f))
                        .border(
                            0.8.dp,
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f))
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

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(liquidColor.copy(alpha = 0.08f))
            .border(0.75.dp, liquidColor.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val baseHeight = h * (1f - clamped)
            val amplitude = if (clamped in 0.03f..0.97f) 6f else 1.5f

            val backWave = Path().apply {
                moveTo(0f, h)
                var x = 0f
                while (x <= w) {
                    val y = baseHeight + sin((x / w * 2 * PI + phase + 1.4).toDouble()).toFloat() * amplitude
                    lineTo(x, y)
                    x += 6f
                }
                lineTo(w, h)
                close()
            }
            drawPath(backWave, color = liquidColor.copy(alpha = 0.26f))

            val frontWave = Path().apply {
                moveTo(0f, h)
                var x = 0f
                while (x <= w) {
                    val y = baseHeight + sin((x / w * 2 * PI - phase).toDouble()).toFloat() * (amplitude * 0.85f)
                    lineTo(x, y)
                    x += 6f
                }
                lineTo(w, h)
                close()
            }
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

data class DonutSlice(
    val id: String,
    val label: String,
    val value: Double,
    val color: Color
)

/**
 * Legacy simple Donut Canvas (kept for compatibility; upgraded interactive chart lives in LumaInteractiveCharts.kt).
 */
@Composable
fun LumaDonutChartCanvas(
    slices: List<DonutSlice>,
    selectedId: String?,
    centerTitle: String,
    centerAmount: String,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val total = slices.sumOf { it.value }.coerceAtLeast(0.01)
    val sweepProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(650, easing = FastOutSlowInEasing),
        label = "donut_sweep"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeBase = size.minDimension * 0.14f
            val pad = strokeBase * 0.85f
            val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
            val topLeft = Offset(pad, pad)

            if (slices.isEmpty()) {
                drawArc(
                    color = luma.hairline,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeBase, cap = StrokeCap.Round)
                )
            } else {
                var startAngle = -90f
                slices.forEach { slice ->
                    val rawSweep = ((slice.value / total) * 360.0).toFloat() * sweepProgress
                    val gap = if (slices.size > 1) 3.5f else 0f
                    val sweep = (rawSweep - gap).coerceAtLeast(2f)
                    val isSelected = slice.id == selectedId
                    val strokeW = if (isSelected) strokeBase * 1.24f else strokeBase
                    drawArc(
                        color = slice.color.copy(alpha = if (selectedId == null || isSelected) 1f else 0.30f),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    startAngle += rawSweep
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerTitle,
                style = MaterialTheme.typography.labelMedium,
                color = luma.textSecondary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = centerAmount,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = luma.textPrimary
            )
        }
    }
}

/**
 * Smooth editorial area trend line chart for daily/monthly cashflow cadence.
 */
@Composable
fun LumaTrendLineCanvas(
    points: List<Pair<String, Double>>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Canvas(modifier = modifier) {
        if (points.isEmpty()) return@Canvas
        val w = size.width
        val h = size.height
        val padTop = 14f
        val padBottom = 16f
        val usableH = (h - padTop - padBottom).coerceAtLeast(10f)
        val maxVal = points.maxOf { it.second }.coerceAtLeast(1.0)
        val stepX = if (points.size > 1) w / (points.size - 1) else w

        listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
            val y = padTop + usableH * frac
            drawLine(
                color = luma.hairline,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
        }

        val coords = points.mapIndexed { idx, (_, v) ->
            val x = if (points.size == 1) w / 2f else idx * stepX
            val y = padTop + usableH * (1f - (v / maxVal).toFloat())
            Offset(x, y)
        }

        if (coords.size >= 2) {
            val linePath = Path().apply {
                moveTo(coords.first().x, coords.first().y)
                for (i in 0 until coords.lastIndex) {
                    val p0 = coords[i]
                    val p1 = coords[i + 1]
                    val cx = (p0.x + p1.x) / 2f
                    cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                }
            }
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(coords.last().x, h - padBottom)
                lineTo(coords.first().x, h - padBottom)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.22f), Color.Transparent),
                    startY = padTop,
                    endY = h - padBottom
                )
            )
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 4.5f, cap = StrokeCap.Round)
            )
        }

        coords.forEach { pt ->
            drawCircle(color = luma.glassSurface, radius = 6.5f, center = pt)
            drawCircle(color = lineColor, radius = 4f, center = pt)
        }
    }
}
