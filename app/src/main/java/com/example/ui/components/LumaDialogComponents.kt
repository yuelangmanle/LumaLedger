package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Forces edge-to-edge WindowInsets delivery inside Jetpack Compose Dialog windows across
 * Android 11–16 and OEM skins (HyperOS / ColorOS / OriginOS / OneUI) so navigationBarsPadding()
 * and imePadding() always receive accurate real-device insets instead of 0dp.
 */
@Composable
fun LumaEdgeToEdgeDialogWindowEffect() {
    val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        dialogWindow?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
    }
}

/**
 * Unified Apple Liquid Glass / Ceramic Editorial Level-2 & Level-3 Dialog container.
 * Replaces stock Material AlertDialogs across the entire app so every secondary/tertiary
 * popup matches the main screen's optical frosted glass material, typography, and buttons.
 */
@Composable
fun LumaGlassDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    scrollable: Boolean = true,
    actions: @Composable (RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val luma = LocalLumaColors.current
    val resolvedTint = iconTint ?: luma.champagne

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
        val enterProgress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = LumaMotionSpecs.ModalSpring
            )
        }
        val p = enterProgress.value.coerceIn(0f, 1.05f)
        val scrimAlpha = (if (luma.isDark) 0.54f else 0.32f) * p.coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 440.dp)
                    .graphicsLayer {
                        val s = 0.93f + 0.07f * p
                        scaleX = s
                        scaleY = s
                        alpha = p.coerceIn(0f, 1f)
                        translationY = (1f - p.coerceIn(0f, 1f)) * 28f
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { }
                    )
                    .lumaLiquidGlass(
                        shape = RoundedCornerShape(28.dp),
                        elevation = 20.dp,
                        tintAlpha = if (luma.isDark) 0.92f else 0.95f,
                        borderWidth = 0.9.dp
                    )
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = 0.84f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                    .padding(22.dp)
            ) {
            // Editorial Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(resolvedTint.copy(alpha = 0.14f))
                                .border(0.6.dp, resolvedTint.copy(alpha = 0.28f), RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = resolvedTint,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        if (!eyebrow.isNullOrBlank()) {
                            Text(
                                text = eyebrow,
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = luma.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                LumaFrostedCloseButton(onClick = onDismiss)
            }

            Spacer(Modifier.height(16.dp))

            // Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )

            // Footer Actions
            if (actions != null) {
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }
        }
    }
}
}

/**
 * Unified Liquid Glass Confirmation / Destructive Dialog.
 */
@Composable
fun LumaConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    cancelText: String = "取消",
    isDestructive: Boolean = false,
    icon: ImageVector? = null
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    LumaGlassDialog(
        title = title,
        eyebrow = if (isDestructive) "CONFIRM ACTION" else "LUMA LEDGER",
        icon = icon ?: if (isDestructive) LumaIcons.WarningAmber else null,
        iconTint = if (isDestructive) luma.expenseCoral else luma.champagne,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = cancelText,
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            if (isDestructive) {
                val interactionSource = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .lumaTactilePress(interactionSource, pressedScale = 0.97f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(luma.expenseCoral)
                        .clickable(interactionSource = interactionSource, indication = null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onConfirm()
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = confirmText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            } else {
                LumaPrimaryButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = luma.textSecondary
        )
    }
}

/**
 * Unified Frosted Circular Close Button for Dialogs, Bottom Sheets, and Full-Screen Subviews.
 */
@Composable
fun LumaFrostedCloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "关闭"
) {
    val luma = LocalLumaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.92f)
            .size(38.dp)
            .lumaLiquidGlass(
                shape = CircleShape,
                elevation = 2.dp,
                tintAlpha = if (luma.isDark) 0.70f else 0.80f,
                borderWidth = 0.75.dp
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = contentDescription,
            tint = luma.textSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Unified Apple Ceramic / Liquid Glass Header Bar for Full-Screen Level-2 Dialogs & Sheets.
 */
@Composable
fun LumaModalHeader(
    eyebrow: String,
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    val luma = LocalLumaColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        LumaFrostedCloseButton(onClick = onDismiss)
    }
}

/**
 * Unified Ceramic Frosted TextField matching the Quiet-Luxury Liquid Glass aesthetic.
 */
@Composable
fun LumaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    val luma = LocalLumaColors.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        placeholder = placeholder?.let { { Text(it, color = luma.textTertiary) } },
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        shape = RoundedCornerShape(15.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = if (luma.isDark) luma.glassSurface else Color.White,
            unfocusedContainerColor = if (luma.isDark) luma.glassSurface.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.90f),
            focusedBorderColor = luma.champagne,
            unfocusedBorderColor = luma.glassBorderSubtle,
            focusedLabelColor = luma.champagne,
            unfocusedLabelColor = luma.textSecondary,
            focusedTextColor = luma.textPrimary,
            unfocusedTextColor = luma.textPrimary,
            cursorColor = luma.champagne
        ),
        modifier = modifier.fillMaxWidth()
    )
}

/**
 * Unified Liquid Glass Selectable Pill Chip used across Level-2/3 dialogs and filter bars.
 */
@Composable
fun LumaGlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    icon: ImageVector? = null
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(13.dp)
    val bg = when {
        selected && accentColor != null -> accentColor
        selected -> luma.fabContainer
        else -> luma.subtleFill
    }
    val fg = when {
        selected && accentColor != null -> Color.White
        selected -> luma.fabContent
        else -> luma.textPrimary
    }
    Row(
        modifier = modifier
            .lumaTactilePress(interactionSource, pressedScale = 0.96f)
            .clip(shape)
            .background(bg)
            .border(
                width = 0.7.dp,
                color = if (selected) Color.White.copy(alpha = 0.25f) else luma.glassBorderSubtle,
                shape = shape
            )
            .clickable(interactionSource = interactionSource, indication = null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Crash-proof Apple iOS Liquid Glass Bottom Sheet built directly on Compose Dialog + BackHandler.
 * Completely eliminates the Material3 1.3.0 ModalBottomSheet PredictiveBack / dismissal crashes
 * on Android 14–15 devices while delivering true frosted optical glass polish and safe insets.
 */
@Composable
fun LumaBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val luma = LocalLumaColors.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val sheetShape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    val dismissDistancePx = with(density) { 108.dp.toPx() }
    val exitDistancePx = with(density) { 520.dp.toPx() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
        val scope = rememberCoroutineScope()
        val sheetProgress = remember { Animatable(0f) }
        val dragOffsetY = remember { Animatable(0f) }
        var isDismissing by remember { mutableStateOf(false) }

        fun animateDismiss() {
            if (isDismissing) return
            isDismissing = true
            scope.launch {
                sheetProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.92f, stiffness = 560f)
                )
                onDismiss()
            }
        }

        androidx.activity.compose.BackHandler(onBack = { animateDismiss() })

        LaunchedEffect(Unit) {
            sheetProgress.animateTo(
                targetValue = 1f,
                animationSpec = LumaMotionSpecs.SheetSpring
            )
        }

        val sp = sheetProgress.value.coerceIn(0f, 1.04f)
        val dragFade = (1f - (dragOffsetY.value / (dismissDistancePx * 2.6f)).coerceIn(0f, 0.85f))
        val sheetScrimAlpha = (if (luma.isDark) 0.56f else 0.34f) * sp.coerceIn(0f, 1f) * dragFade

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = sheetScrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { animateDismiss() }
                )
                .padding(top = 42.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val velocityTracker = remember { VelocityTracker() }
            var rawPullY by remember { mutableFloatStateOf(0f) }

            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .graphicsLayer {
                        val baseSlide = (1f - sp) * 210f
                        translationY = baseSlide + dragOffsetY.value
                        alpha = (0.35f + 0.65f * sp).coerceIn(0f, 1f)
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { /* consume taps inside sheet */ }
                    )
                    .lumaLiquidGlass(
                        shape = sheetShape,
                        elevation = 26.dp,
                        tintAlpha = if (luma.isDark) 0.94f else 0.97f,
                        borderWidth = 0.95.dp
                    )
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = 0.84f,
                            stiffness = 380f
                        )
                    )
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 12.dp)
            ) {
                // Interactive 120Hz Grab Handle Zone (generous touch target with rubber-band resistance & velocity fling)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    velocityTracker.resetTracking()
                                    rawPullY = dragOffsetY.value
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    rawPullY += dragAmount
                                    val visualY = if (rawPullY < 0f) {
                                        // Smooth iOS rubber-band resistance when pulling upward
                                        -sqrt((-rawPullY).toDouble()).toFloat() * 3.2f
                                    } else {
                                        rawPullY
                                    }
                                    scope.launch { dragOffsetY.snapTo(visualY) }
                                },
                                onDragEnd = {
                                    val velY = velocityTracker.calculateVelocity().y
                                    if (dragOffsetY.value > dismissDistancePx || velY > 850f) {
                                        if (!isDismissing) {
                                            isDismissing = true
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                dragOffsetY.animateTo(
                                                    targetValue = exitDistancePx,
                                                    initialVelocity = velY.coerceAtLeast(400f),
                                                    animationSpec = spring(dampingRatio = 0.95f, stiffness = 460f)
                                                )
                                                onDismiss()
                                            }
                                        }
                                    } else {
                                        rawPullY = 0f
                                        scope.launch {
                                            dragOffsetY.animateTo(0f, LumaMotionSpecs.LiquidDroplet)
                                        }
                                    }
                                },
                                onDragCancel = {
                                    rawPullY = 0f
                                    scope.launch {
                                        dragOffsetY.animateTo(0f, LumaMotionSpecs.LiquidDroplet)
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(4.5.dp)
                            .clip(CircleShape)
                            .background(luma.textTertiary.copy(alpha = 0.42f))
                    )
                }
                content()
            }
        }
    }
}

/**
 * Data model for a single selectable row inside [LumaGlassOptionPickerDialog].
 */
@androidx.compose.runtime.Immutable
data class LumaPickerOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null,
    val dotColor: Color? = null,
    val icon: ImageVector? = null,
    val badge: String? = null
)

/**
 * Unified Apple Liquid Glass Popover / Option Picker Dialog replacing ugly stock Material
 * DropdownMenus across the app (ledger switcher, gesture action picker, category pickers, etc.).
 */
@Composable
fun <T> LumaGlassOptionPickerDialog(
    title: String,
    eyebrow: String,
    options: List<LumaPickerOption<T>>,
    selectedValue: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    footerActionText: String? = null,
    onFooterAction: (() -> Unit)? = null
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current

    LumaGlassDialog(
        title = title,
        eyebrow = eyebrow,
        subtitle = subtitle,
        onDismiss = onDismiss,
        actions = if (!footerActionText.isNullOrBlank() && onFooterAction != null) {
            {
                LumaFrostedButton(
                    text = footerActionText,
                    onClick = {
                        onDismiss()
                        onFooterAction()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else null
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                val isSelected = option.value == selectedValue
                val accent = option.dotColor ?: luma.champagne
                val optionInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lumaTactilePress(optionInteraction, pressedScale = 0.982f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isSelected) accent.copy(alpha = if (luma.isDark) 0.22f else 0.13f)
                            else luma.subtleFill
                        )
                        .border(
                            width = if (isSelected) 1.dp else 0.6.dp,
                            color = if (isSelected) accent.copy(alpha = 0.52f) else luma.glassBorderSubtle,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable(interactionSource = optionInteraction, indication = null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(option.value)
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when {
                            option.icon != null -> {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(accent.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = option.icon,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            option.dotColor != null -> {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(option.dotColor)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = luma.textPrimary,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!option.badge.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(luma.champagne.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = option.badge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.champagne,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            if (!option.subtitle.isNullOrBlank()) {
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (isSelected) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "已选中",
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
