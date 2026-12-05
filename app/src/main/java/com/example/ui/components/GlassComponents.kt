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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.MainTab
import com.example.viewmodel.ToastBanner
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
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
 *
 * Renders an architectural Warm Porcelain / Brushed Obsidian base layered with a
 * hardware-blurred ([lumaBackdropBlur]) champagne & mineral-slate ambient light plane
 * so translucent frosted glass cards visibly refract soft depth — with zero neon AI clutter.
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
        // Soft radial-gradient optical ambient plane behind frosted surfaces
        // (Avoids redundant full-screen 72dp RenderEffect convolution that stalls software emulators)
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
 * Enforces consistent eyebrow metadata, display title, spacing, and trailing controls.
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
 * Unified Monochrome Ink Primary Action Pill (consistent across every screen & modal).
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
 * Unified Frosted Glass Secondary Action Pill.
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
            .height(48.dp)
            .lumaFrostedGlass(shape = shape, elevation = 2.dp, tintAlpha = if (luma.isDark) 0.72f else 0.78f)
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
 * Subtle brushed sheen + champagne specular rim + thin accent vignette.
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
                        colors = listOf(accentPrimary.copy(alpha = 0.20f), Color.Transparent),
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
 * Frosted glass segmented control with spring-gliding capsule indicator.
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
    val shape = RoundedCornerShape(15.dp)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(if (luma.isDark) Color(0xB81E1E24) else Color(0xBFE7E3DB))
            .border(0.6.dp, luma.glassBorderSubtle, shape)
            .padding(3.dp)
    ) {
        val count = items.size.coerceAtLeast(1)
        val segmentWidth = maxWidth / count
        val offsetX by animateDpAsState(
            targetValue = segmentWidth * selectedIndex.coerceIn(0, count - 1),
            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            label = "segment_slide"
        )
        Box(
            modifier = Modifier
                .offset(x = offsetX)
                .width(segmentWidth)
                .fillMaxHeight()
                .lumaFrostedGlass(
                    shape = RoundedCornerShape(12.dp),
                    elevation = 2.dp,
                    tintAlpha = if (luma.isDark) 0.92f else 0.96f,
                    borderWidth = 0.6.dp,
                    elevated = true
                )
        )
        Row(modifier = Modifier.fillMaxSize()) {
            items.forEachIndexed { idx, label ->
                val active = idx == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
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
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) luma.textPrimary else luma.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Monochrome Sculpted Quick-Add Capsule with specular champagne rim & tactile press.
 * Tap -> Quick Entry Sheet; Long-press -> Instant Clipboard / Smart Batch Parse.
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
                elevation = 12.dp,
                shape = shape,
                ambientColor = Color(0x30000000),
                spotColor = Color(0x30000000)
            )
            .clip(shape)
            .background(luma.fabContainer)
            .border(
                width = 0.85.dp,
                brush = Brush.verticalGradient(
                    if (luma.isDark) listOf(Color(0x50FFFFFF), Color(0x18FFFFFF))
                    else listOf(Color(0x55D4B98C), Color(0x18FFFFFF))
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
 * Elevated iOS Frosted Glass 5-Tab Floating Dock with spring-gliding indicator and haptics.
 */
@Composable
fun LumaFloatingDock(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val tabs = MainTab.entries
    val selectedIdx = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val dockShape = RoundedCornerShape(28.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .height(64.dp)
                .lumaFrostedGlass(
                    shape = dockShape,
                    elevation = 14.dp,
                    tintAlpha = if (luma.isDark) 0.86f else 0.88f,
                    borderWidth = 0.85.dp,
                    elevated = true
                )
                .padding(4.dp)
        ) {
            val itemWidth = maxWidth / tabs.size
            val pillOffset by animateDpAsState(
                targetValue = itemWidth * selectedIdx,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                label = "dock_pill_slide"
            )

            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        if (luma.isDark) Color(0x22FFFFFF) else Color(0x10141413)
                    )
                    .border(
                        width = 0.5.dp,
                        color = if (luma.isDark) Color(0x20FFFFFF) else Color(0x12141413),
                        shape = RoundedCornerShape(24.dp)
                    )
            )

            Row(modifier = Modifier.fillMaxSize()) {
                tabs.forEach { tab ->
                    val active = tab == selectedTab
                    val icon = when (tab) {
                        MainTab.LEDGER -> if (active) LumaIcons.ReceiptLong else LumaIcons.ReceiptLongOutlined
                        MainTab.STATS -> if (active) LumaIcons.PieChart else LumaIcons.PieChartOutlined
                        MainTab.AI_ADVISOR -> if (active) LumaIcons.Insights else LumaIcons.InsightsOutlined
                        MainTab.SAVINGS -> if (active) LumaIcons.Savings else LumaIcons.SavingsOutlined
                        MainTab.PROFILE -> if (active) LumaIcons.Tune else LumaIcons.TuneOutlined
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("nav_tab_${tab.name.lowercase()}")
                            .clip(RoundedCornerShape(24.dp))
                            .clickable {
                                if (!active) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectTab(tab)
                                }
                            },
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = tab.title,
                            tint = if (active) luma.textPrimary else luma.textTertiary,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) luma.textPrimary else luma.textTertiary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dynamic-Island inspired floating frosted editorial toast pill at the top safe area.
 */
@Composable
fun LumaDynamicToast(
    toast: ToastBanner?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            delay(3200)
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
                            0.75.dp,
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f))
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
                        overflow = TextOverflow.Ellipsis
                    )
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
 * Interactive editorial Donut Chart with crisp arc sweep and focused slice elevation.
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
