package com.example.ui.components

import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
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
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Provides the enclosing modal's animated dismiss trigger so child close/cancel buttons play the
 * smooth 120Hz exit animation instead of abruptly unmounting the dialog window.
 */
val LocalLumaDismiss = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Unified non-stacking bottom inset modifier: takes max(IME, navigationBars) via [WindowInsets.union]
 * so opening the soft keyboard lifts content flush above the keyboard without double-counting the
 * gesture navigation bar or creating a blank gap above the IME.
 */
fun Modifier.lumaImeBottomPadding(): Modifier = composed {
    this.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
}

/**
 * Forces true edge-to-edge full-bleed WindowInsets & transparent non-animated Dialog windows across
 * Android 11–16 and OEM skins (HyperOS / ColorOS / OriginOS / OneUI) so modals never show a flat
 * top seam below the status bar, never double-dim, and let our 120Hz Compose springs drive enter/exit.
 */
@Composable
fun LumaEdgeToEdgeDialogWindowEffect(forceDarkSystemBars: Boolean = false) {
    val localView = LocalView.current
    val dialogWindow = (localView.parent as? DialogWindowProvider)?.window
    SideEffect {
        dialogWindow?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            window.setDimAmount(0f)
            window.setWindowAnimations(0)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            @Suppress("DEPRECATION")
            run {
                window.clearFlags(
                    WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                        WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
                )
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                )
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                @Suppress("DEPRECATION")
                window.isStatusBarContrastEnforced = false
            }
            if (forceDarkSystemBars) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
            val attrs = window.attributes
            attrs.width = WindowManager.LayoutParams.MATCH_PARENT
            attrs.height = WindowManager.LayoutParams.MATCH_PARENT
            attrs.gravity = android.view.Gravity.FILL
            attrs.x = 0
            attrs.y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // CRITICAL for HyperOS / ColorOS / Android 11-16: prevents WindowManager from
                // offsetting the Dialog frame below the status bar and clipping the bottom edge!
                attrs.fitInsetsTypes = 0
                attrs.fitInsetsSides = 0
                attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            window.attributes = attrs
            com.example.ui.theme.DisplayRefreshRateHelper.applyHighRefreshRate(window, localView)
        }
    }
}

/**
 * In-window Full-Screen Level-2 Navigation Overlay with silky 120Hz iOS push/pop transitions.
 * Eliminates Dialog window creation/teardown stutter and flat top status-bar seams completely.
 */
@Composable
fun LumaFullScreenPageOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(
            initialOffsetX = { (it * 0.24f).roundToInt() },
            animationSpec = spring(dampingRatio = 0.90f, stiffness = 460f)
        ) + fadeIn(animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)),
        exit = slideOutHorizontally(
            targetOffsetX = { (it * 0.30f).roundToInt() },
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(durationMillis = 165, easing = FastOutSlowInEasing)),
        modifier = modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* consume touch so Level-1 behind never receives stray clicks */ }
                ),
            content = content
        )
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
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
        val scope = rememberCoroutineScope()
        val enterProgress = remember { Animatable(0f) }
        var isDismissing by remember { mutableStateOf(false) }

        fun animateDismiss() {
            if (isDismissing) return
            isDismissing = true
            scope.launch {
                enterProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 155, easing = FastOutSlowInEasing)
                )
                onDismiss()
            }
        }

        BackHandler(onBack = ::animateDismiss)

        LaunchedEffect(Unit) {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = LumaMotionSpecs.ModalSpring
            )
        }

        val p = enterProgress.value.coerceIn(0f, 1.06f)
        val scrimAlpha = (if (luma.isDark) 0.56f else 0.32f) * p.coerceIn(0f, 1f)
        CompositionLocalProvider(LocalLumaDismiss provides ::animateDismiss) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = ::animateDismiss
                    )
                    .statusBarsPadding()
                    .lumaImeBottomPadding()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = modifier
                        .fillMaxWidth(0.92f)
                        .widthIn(max = 440.dp)
                        .graphicsLayer {
                            val s = 0.90f + 0.10f * p
                            scaleX = s
                            scaleY = s
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p.coerceIn(0f, 1f)) * 34f
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { }
                        )
                        .lumaLiquidGlass(
                            shape = RoundedCornerShape(28.dp),
                            elevation = 24.dp,
                            highlightBias = 0.38f,
                            tintAlpha = if (luma.isDark) 0.90f else 0.94f,
                            borderWidth = 1.35.dp,
                            isActiveLens = true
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
                LumaFrostedCloseButton(onClick = ::animateDismiss)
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
            val smoothDismiss = LocalLumaDismiss.current ?: onDismiss
            LumaFrostedButton(
                text = cancelText,
                onClick = smoothDismiss,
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
 * Unified Apple Ceramic / Liquid Glass Navigation Header Bar for Full-Screen Level-2 Pages.
 * Features a tactile frosted Back button on the left for intuitive hierarchical navigation.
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
    val haptic = LocalHapticFeedback.current
    val backInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .lumaTactilePress(backInteraction, pressedScale = 0.90f)
                .size(42.dp)
                .lumaLiquidGlass(
                    shape = CircleShape,
                    elevation = 4.dp,
                    tintAlpha = if (luma.isDark) 0.72f else 0.80f,
                    borderWidth = 1.0.dp
                )
                .clickable(interactionSource = backInteraction, indication = null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDismiss()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = luma.textPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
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
 * Zero-hitch in-window Apple iOS Liquid Glass Bottom Sheet Overlay.
 * Runs inside the main Activity Window via [AnimatedVisibility] so enter/exit motion stays
 * locked on the exact same 120Hz VSync as [lumaDepthLayer] with zero SurfaceFlinger Dialog
 * window creation/teardown frames.
 */
@Composable
fun LumaBottomSheetOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val luma = LocalLumaColors.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sheetShape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    val dismissDistancePx = with(density) { 108.dp.toPx() }
    val dragOffsetY = remember { Animatable(0f) }

    LaunchedEffect(visible) {
        if (visible) {
            dragOffsetY.snapTo(0f)
        }
    }

    BackHandler(enabled = visible, onBack = onDismiss)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 165, easing = FastOutSlowInEasing)),
        exit = fadeOut(animationSpec = tween(durationMillis = 185, easing = FastOutSlowInEasing)),
        modifier = Modifier.fillMaxSize()
    ) {
        val dragFade = (1f - (dragOffsetY.value / (dismissDistancePx * 2.8f)).coerceIn(0f, 0.85f))
        val scrimAlpha = (if (luma.isDark) 0.54f else 0.30f) * dragFade

        CompositionLocalProvider(LocalLumaDismiss provides onDismiss) {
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
                    .imePadding()
                    .padding(top = 12.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                val velocityTracker = remember { VelocityTracker() }
                var rawPullY by remember { mutableFloatStateOf(0f) }

                Column(
                    modifier = modifier
                        .animateEnterExit(
                            enter = slideInVertically(
                                initialOffsetY = { it },
                                animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f)
                            ),
                            exit = slideOutVertically(
                                targetOffsetY = { it },
                                animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing)
                            )
                        )
                        .fillMaxWidth()
                        .widthIn(max = 620.dp)
                        .graphicsLayer {
                            translationY = dragOffsetY.value
                            val overPull = (-dragOffsetY.value / 280f).coerceIn(0f, 0.03f)
                            scaleX = 1f - overPull * 0.4f
                            scaleY = 1f + overPull
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { /* consume taps inside sheet */ }
                        )
                        .lumaLiquidGlass(
                            shape = sheetShape,
                            elevation = 26.dp,
                            highlightBias = 0.5f,
                            tintAlpha = if (luma.isDark) 0.92f else 0.96f,
                            borderWidth = 1.35.dp,
                            isActiveLens = true
                        )
                        .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
                        .padding(bottom = 10.dp)
                ) {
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
                                            -sqrt((-rawPullY).toDouble()).toFloat() * 3.2f
                                        } else {
                                            rawPullY
                                        }
                                        scope.launch { dragOffsetY.snapTo(visualY) }
                                    },
                                    onDragEnd = {
                                        val velY = velocityTracker.calculateVelocity().y
                                        if (dragOffsetY.value > dismissDistancePx || velY > 850f) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onDismiss()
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
    val fallbackExitPx = with(density) { 640.dp.toPx() }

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
                    animationSpec = tween(durationMillis = 175, easing = FastOutSlowInEasing)
                )
                onDismiss()
            }
        }

        BackHandler(onBack = ::animateDismiss)

        LaunchedEffect(Unit) {
            sheetProgress.animateTo(
                targetValue = 1f,
                animationSpec = LumaMotionSpecs.SheetSpring
            )
        }

        val sp = sheetProgress.value.coerceIn(0f, 1.03f)
        val dragFade = (1f - (dragOffsetY.value / (dismissDistancePx * 2.6f)).coerceIn(0f, 0.85f))
        val sheetScrimAlpha = (if (luma.isDark) 0.54f else 0.30f) * sp.coerceIn(0f, 1f) * dragFade

        CompositionLocalProvider(LocalLumaDismiss provides ::animateDismiss) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = sheetScrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = ::animateDismiss
                    )
                    .statusBarsPadding()
                    .imePadding()
                    .padding(top = 12.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                val velocityTracker = remember { VelocityTracker() }
                var rawPullY by remember { mutableFloatStateOf(0f) }
                var measuredHeightPx by remember { mutableFloatStateOf(fallbackExitPx) }

                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .widthIn(max = 620.dp)
                        .onSizeChanged { if (it.height > 0) measuredHeightPx = it.height.toFloat() }
                        .graphicsLayer {
                            val baseSlide = (1f - sp) * measuredHeightPx
                            translationY = baseSlide + dragOffsetY.value
                            val overPull = (-dragOffsetY.value / 280f).coerceIn(0f, 0.03f)
                            scaleX = 1f - overPull * 0.4f
                            scaleY = 1f + overPull
                            alpha = sp.coerceIn(0f, 1f)
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { /* consume taps inside sheet */ }
                        )
                        .lumaLiquidGlass(
                            shape = sheetShape,
                            elevation = 26.dp,
                            highlightBias = 0.5f,
                            tintAlpha = if (luma.isDark) 0.92f else 0.96f,
                            borderWidth = 1.35.dp,
                            isActiveLens = true
                        )
                        .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
                        .padding(bottom = 10.dp)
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
                                                        targetValue = measuredHeightPx,
                                                        initialVelocity = velY.coerceAtLeast(450f),
                                                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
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
