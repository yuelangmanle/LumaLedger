package com.example.auto

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.example.ai.ParsedNotificationRecord
import com.example.data.FinanceCatalog
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Ball-free cross-app system overlay & Dynamic Island manager hosted inside [PaymentAccessibilityService]
 * via `WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY` (requires ZERO `SYSTEM_ALERT_WINDOW` permission!).
 *
 * Features:
 * 1. Anti-Conflict Invisible Edge Strip (24dp strip with `systemGestureExclusionRects` + subtle touch glow).
 * 2. Top-Corner Invisible Hotzone (58dp x 52dp with `systemGestureExclusionRects`, triggers on flick OR 260ms hold).
 * 3. Visual Hotzone Area Preview: displays vivid Champagne-Gold labeled preview boxes for 3.0s whenever
 *    user toggles ON/OFF, moves a hotzone, or taps "预览热区位置" (works even inside LumaLedger!).
 * 4. Top-Notch Dynamic Island Liquid-Glass Capsules:
 *    - Scanning pill ("✦ 光羽正在识别当前页…")
 *    - Interactive Confirm Island (spring morph animation, swipe-up dismiss, tap category cycle, refund-link badge)
 *    - 4.8s Auto-Booked Undo Island ("✓ 已入账 · [撤回]")
 */
class CrossAppEdgeOverlayManager(
    private val context: Context,
    private val onSwipeOpenPad: () -> Unit,
    private val onDirectCapture: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var edgeView: View? = null
    private var cornerView: View? = null
    private var islandView: View? = null
    private var islandPulseAnimator: ObjectAnimator? = null
    private var autoDismissIslandRunnable: Runnable? = null

    private var previewEdgeView: View? = null
    private var previewCornerView: View? = null
    private var clearPreviewRunnable: Runnable? = null

    private var currentConfig: CustomGestureConfig = CustomGestureConfig()
    private var isTemporarilyHidden: Boolean = false

    fun updateConfig(
        config: CustomGestureConfig,
        showBriefCalibrationPulse: Boolean = false,
        edgeJustTurnedOff: Boolean = false,
        cornerJustTurnedOff: Boolean = false
    ) {
        val prev = currentConfig
        currentConfig = config
        mainHandler.post {
            if (!isTemporarilyHidden) {
                if (config.edgeStripEnabled) {
                    attachOrUpdateEdgeStripInternal(config)
                } else {
                    removeEdgeStripInternal()
                }
                if (config.cornerHotzoneMode != CornerHotzoneMode.OFF) {
                    attachOrUpdateCornerHotzoneInternal(config)
                } else {
                    removeCornerHotzoneInternal()
                }
            } else {
                removeEdgeStripInternal()
                removeCornerHotzoneInternal()
            }

            if (showBriefCalibrationPulse || edgeJustTurnedOff || cornerJustTurnedOff) {
                showHotzonePreviewInternal(
                    config = config,
                    previewEdge = config.edgeStripEnabled || edgeJustTurnedOff,
                    previewCorner = config.cornerHotzoneMode != CornerHotzoneMode.OFF || cornerJustTurnedOff,
                    edgeOffHint = edgeJustTurnedOff && !config.edgeStripEnabled,
                    cornerOffHint = cornerJustTurnedOff && config.cornerHotzoneMode == CornerHotzoneMode.OFF,
                    previousCornerMode = prev.cornerHotzoneMode
                )
            }
        }
    }

    /**
     * Explicitly renders the glowing Champagne-Gold hotzone preview boxes on screen for 3 seconds,
     * even when the user is currently inside LumaLedger's settings dialog!
     */
    fun showHotzonePreviewNow(
        config: CustomGestureConfig = currentConfig,
        previewEdge: Boolean = config.edgeStripEnabled,
        previewCorner: Boolean = config.cornerHotzoneMode != CornerHotzoneMode.OFF
    ) {
        mainHandler.post {
            showHotzonePreviewInternal(
                config = config,
                previewEdge = previewEdge,
                previewCorner = previewCorner,
                edgeOffHint = false,
                cornerOffHint = false,
                previousCornerMode = config.cornerHotzoneMode
            )
        }
    }

    fun setTemporarilyHidden(hidden: Boolean) {
        if (isTemporarilyHidden == hidden) return
        isTemporarilyHidden = hidden
        mainHandler.post {
            if (hidden) {
                removeEdgeStripInternal()
                removeCornerHotzoneInternal()
            } else {
                if (currentConfig.edgeStripEnabled) {
                    attachOrUpdateEdgeStripInternal(currentConfig)
                }
                if (currentConfig.cornerHotzoneMode != CornerHotzoneMode.OFF) {
                    attachOrUpdateCornerHotzoneInternal(currentConfig)
                }
            }
        }
    }

    /**
     * Sleek compact Dynamic Island pulsing capsule shown immediately when a trigger fires.
     */
    fun showScanningIsland(message: String = "光羽正在识别当前页…") {
        mainHandler.post {
            dismissIslandInternal()
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(9), dp(16), dp(9))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.parseColor("#F5101216"))
                    setStroke(dp(1), Color.parseColor("#55E5C898"))
                }
                elevation = dp(16).toFloat()
            }

            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply {
                    marginEnd = dp(8)
                }
            }
            val label = TextView(context).apply {
                text = message
                setTextColor(Color.parseColor("#F7F5F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
            }
            pill.addView(dot)
            pill.addView(label)

            val params = buildIslandWindowParams(WindowManager.LayoutParams.WRAP_CONTENT)
            runCatching {
                windowManager.addView(pill, params)
                islandView = pill
                animateIslandEnter(pill)
                islandPulseAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.25f).apply {
                    duration = 620L
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
                val dismissTask = Runnable { dismissIslandInternal() }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 10_000L)
            }.onFailure {
                Log.w(TAG, "showScanningIsland failed: ${it.message}")
            }
        }
    }

    /**
     * Dismisses any currently visible Dynamic Island capsule (scanning, confirm, or auto-booked).
     */
    fun dismissIsland() {
        mainHandler.post { dismissIslandInternal() }
    }

    /**
     * Sleek 4.8-second Dynamic Island capsule shown after auto-booking with 1-tap Undo & swipe-up dismiss.
     */
    fun showAutoBookedIsland(
        record: ParsedNotificationRecord,
        onUndo: () -> Unit
    ) {
        mainHandler.post {
            dismissIslandInternal()
            val dm = context.resources.displayMetrics
            val isPositive = record.type == "INCOME" || record.type == "REFUND"
            val sign = if (isPositive) "+" else "-"
            val amountStr = String.format(Locale.US, "%s¥%.2f", sign, record.amount)
            val accent = if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#E5C898")

            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(10), dp(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(26).toFloat()
                    setColor(Color.parseColor("#F5101216"))
                    setStroke(dp(1), Color.parseColor("#4CE5C898"))
                }
                elevation = dp(18).toFloat()
            }

            val badge = TextView(context).apply {
                text = "✓"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#101216"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                }
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginEnd = dp(9)
                }
            }

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val topLine = TextView(context).apply {
                val catName = FinanceCatalog.findCategory(record.categoryId).name
                text = "${record.merchant.ifBlank { record.sourceApp }} · $catName"
                setTextColor(Color.parseColor("#F7F5F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val subLine = TextView(context).apply {
                text = "已灵动入账 · ${record.accountHint.ifBlank { record.sourceApp }}"
                setTextColor(Color.parseColor("#9DA3B0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            textCol.addView(topLine)
            textCol.addView(subLine)

            val amountView = TextView(context).apply {
                text = amountStr
                setTextColor(if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#F7F5F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), 0, dp(8), 0)
            }

            val undoBtn = TextView(context).apply {
                text = "撤回"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E5C898"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(11), dp(6), dp(11), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#24E5C898"))
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    dismissIslandInternal()
                    onUndo()
                }
            }

            pill.addView(badge)
            pill.addView(textCol)
            pill.addView(amountView)
            pill.addView(undoBtn)
            attachSwipeUpToDismiss(pill) {}

            val widthPx = (dm.widthPixels - dp(24)).coerceAtMost(dp(396))
            val params = buildIslandWindowParams(widthPx)
            runCatching {
                windowManager.addView(pill, params)
                islandView = pill
                animateIslandEnter(pill)
                val dismissTask = Runnable { dismissIslandInternal() }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 4_800L)
            }.onFailure {
                Log.w(TAG, "showAutoBookedIsland failed: ${it.message}")
            }
        }
    }

    /**
     * Fluid Obsidian Liquid-Glass Dynamic Island Confirmation Capsule anchored cleanly at top-notch.
     * Supports spring morph animation, swipe-up dismissal, 1-tap category cycling, and refund-link badge.
     */
    fun showFloatingConfirmCard(
        record: ParsedNotificationRecord,
        stageLabel: String,
        darkTheme: Boolean,
        extraHint: String = "",
        onConfirm: (finalCategoryId: String) -> Unit,
        onDismiss: () -> Unit,
        onAddFailed: (() -> Unit)? = null
    ) {
        mainHandler.post {
            dismissIslandInternal()
            val dm = context.resources.displayMetrics
            var chosenCategoryId = record.categoryId
            val candidateCategories = (if (record.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories).take(12)
            var catIndex = candidateCategories.indexOfFirst { it.id == chosenCategoryId }.coerceAtLeast(0)

            // Dynamic Island aesthetic: always refined deep obsidian liquid glass around camera cutout
            val islandBg = Color.parseColor("#F5101216")
            val islandBorder = Color.parseColor("#52E5C898")
            val textPrimary = Color.parseColor("#F7F5F0")
            val textSecondary = Color.parseColor("#A4AAB8")
            val isPositive = record.type == "INCOME" || record.type == "REFUND"
            val accentColor = if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#E5C898")
            val amountColor = if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#FFFFFF")

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(28).toFloat()
                    setColor(islandBg)
                    setStroke(dp(1), islandBorder)
                }
                elevation = dp(20).toFloat()
            }

            // Row 1: Subtle island pill handle + source/account eyebrow + hero amount
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val statusDot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accentColor)
                }
                layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply {
                    marginEnd = dp(7)
                }
            }
            val metaCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val eyebrow = TextView(context).apply {
                val tag = if (record.type == "REFUND") "退款灵动岛" else "光羽灵动记"
                val acct = record.accountHint.ifBlank { record.sourceApp }
                text = "$tag · $acct · $stageLabel"
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val merchantText = TextView(context).apply {
                text = record.merchant.ifBlank { "识别账单" }
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }
            metaCol.addView(eyebrow)
            metaCol.addView(merchantText)

            val signStr = if (isPositive) "+" else "-"
            val amountText = TextView(context).apply {
                text = String.format(Locale.US, "%s¥%.2f", signStr, record.amount)
                setTextColor(amountColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(10), 0, 0, 0)
            }

            topRow.addView(statusDot)
            topRow.addView(metaCol)
            topRow.addView(amountText)
            card.addView(topRow)

            // Optional refund-link hint pill
            if (extraHint.isNotBlank()) {
                val hintView = TextView(context).apply {
                    text = "✦ $extraHint"
                    setTextColor(Color.parseColor("#86EFAC"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.parseColor("#1A4ADE80"))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(7)
                    }
                }
                card.addView(hintView)
            }

            // Row 2: Tappable Category Chip + Compact Pill Actions ("忽略" / "确认入账")
            val bottomRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, 0)
            }

            val categoryChip = TextView(context).apply {
                val catName = FinanceCatalog.findCategory(chosenCategoryId).name
                text = "$catName ↻"
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(Color.parseColor("#E5C898"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(11), dp(8), dp(11), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#1EE5C898"))
                    setStroke(dp(1), Color.parseColor("#38E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    if (candidateCategories.isNotEmpty()) {
                        catIndex = (catIndex + 1) % candidateCategories.size
                        chosenCategoryId = candidateCategories[catIndex].id
                        text = "${candidateCategories[catIndex].name} ↻"
                    }
                }
            }

            val spacer = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            }

            val cancelBtn = TextView(context).apply {
                text = "忽略"
                gravity = Gravity.CENTER
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#1DFFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    dismissIslandInternal()
                    onDismiss()
                }
            }

            val confirmBtn = TextView(context).apply {
                text = if (record.type == "REFUND") "退款冲抵" else "确认入账"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#101216"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(accentColor)
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    dismissIslandInternal()
                    onConfirm(chosenCategoryId)
                }
            }

            bottomRow.addView(categoryChip)
            bottomRow.addView(spacer)
            bottomRow.addView(cancelBtn)
            bottomRow.addView(confirmBtn)
            card.addView(bottomRow)

            attachSwipeUpToDismiss(card) { onDismiss() }

            val cardWidth = (dm.widthPixels - dp(22)).coerceAtMost(dp(404))
            val params = buildIslandWindowParams(cardWidth)

            runCatching {
                windowManager.addView(card, params)
                islandView = card
                animateIslandEnter(card)
                val dismissTask = Runnable {
                    dismissIslandInternal()
                    onDismiss()
                }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 14_000L)
            }.onFailure { err ->
                Log.e(TAG, "showFloatingConfirmCard addView failed: ${err.message}", err)
                onAddFailed?.invoke()
            }
        }
    }

    fun destroy() {
        mainHandler.post {
            removeEdgeStripInternal()
            removeCornerHotzoneInternal()
            dismissIslandInternal()
            clearHotzonePreviewInternal()
        }
    }

    private fun buildIslandWindowParams(widthPx: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun animateIslandEnter(view: View) {
        view.alpha = 0f
        view.scaleX = 0.58f
        view.scaleY = 0.66f
        view.translationY = -dp(16).toFloat()
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(300L)
            .setInterpolator(OvershootInterpolator(1.08f))
            .start()
    }

    private fun attachSwipeUpToDismiss(view: View, onDismissed: () -> Unit) {
        var downY = 0f
        val threshold = dp(28).toFloat()
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - downY
                    if (dy < 0f) {
                        v.translationY = dy * 0.65f
                        v.alpha = (1f + dy / dp(90)).coerceIn(0.25f, 1f)
                    }
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = ev.rawY - downY
                    if (dy < -threshold) {
                        v.animate()
                            .translationY(-dp(48).toFloat())
                            .alpha(0f)
                            .setDuration(150L)
                            .setInterpolator(DecelerateInterpolator())
                            .withEndAction {
                                dismissIslandInternal()
                                onDismissed()
                            }
                            .start()
                        true
                    } else {
                        v.animate().translationY(0f).alpha(1f).setDuration(140L).start()
                        false
                    }
                }
                else -> false
            }
        }
    }

    private fun showHotzonePreviewInternal(
        config: CustomGestureConfig,
        previewEdge: Boolean,
        previewCorner: Boolean,
        edgeOffHint: Boolean,
        cornerOffHint: Boolean,
        previousCornerMode: CornerHotzoneMode
    ) {
        clearHotzonePreviewInternal()
        val dm = context.resources.displayMetrics
        val durationMs = if (edgeOffHint || cornerOffHint) 1_400L else 3_200L

        if (previewEdge) {
            val isRight = config.edgeSide == EdgeSide.RIGHT
            val stripHeightPx = dp(config.edgeHeightDp.coerceIn(96, 260))
            val yOffsetPx = (dm.heightPixels * config.edgeVerticalFraction.coerceIn(0.10f, 0.72f)).toInt()
            val fillHex = if (edgeOffHint) "#994A4E59" else "#D9C8A267"
            val strokeHex = if (edgeOffHint) "#CC9CA3AF" else "#FFF3DFBA"

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val bar = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor(fillHex))
                    setStroke(dp(2), Color.parseColor(strokeHex))
                }
                layoutParams = LinearLayout.LayoutParams(dp(24), stripHeightPx)
            }

            val callout = TextView(context).apply {
                text = if (edgeOffHint) "侧边热区已关闭" else "◀ 侧边热区\n下滑或长按补记"
                if (!isRight && !edgeOffHint) text = "侧边热区 ▶\n下滑或长按补记"
                setTextColor(Color.parseColor("#FFF9F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#EC14161B"))
                    setStroke(dp(1), Color.parseColor(strokeHex))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (isRight) marginEnd = dp(6) else marginStart = dp(6)
                }
            }

            if (isRight) {
                container.addView(callout)
                container.addView(bar)
            } else {
                container.addView(bar)
                container.addView(callout)
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                stripHeightPx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or (if (isRight) Gravity.END else Gravity.START)
                x = 0
                y = yOffsetPx
            }
            runCatching {
                windowManager.addView(container, params)
                previewEdgeView = container
                container.alpha = 0f
                container.animate().alpha(1f).setDuration(220L).start()
            }
        }

        if (previewCorner) {
            val modeToShow = if (cornerOffHint) previousCornerMode else config.cornerHotzoneMode
            val isRight = modeToShow != CornerHotzoneMode.TOP_LEFT
            val statusBarOffsetPx = resolveStatusBarHeightPx()
            val fillHex = if (cornerOffHint) "#994A4E59" else "#D9C8A267"
            val strokeHex = if (cornerOffHint) "#CC9CA3AF" else "#FFF3DFBA"

            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (isRight) Gravity.END else Gravity.START
            }

            val hotBox = TextView(context).apply {
                text = if (cornerOffHint) "已关" else "热区"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#101216"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor(fillHex))
                    setStroke(dp(2), Color.parseColor(strokeHex))
                }
                layoutParams = LinearLayout.LayoutParams(dp(58), dp(52))
            }

            val callout = TextView(context).apply {
                text = if (cornerOffHint) "顶角热区已关闭" else "▲ 顶角热区\n向下轻拉或长按补记"
                setTextColor(Color.parseColor("#FFF9F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#EC14161B"))
                    setStroke(dp(1), Color.parseColor(strokeHex))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(6)
                }
            }

            box.addView(hotBox)
            box.addView(callout)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or (if (isRight) Gravity.END else Gravity.START)
                x = dp(4)
                y = statusBarOffsetPx + dp(4)
            }
            runCatching {
                windowManager.addView(box, params)
                previewCornerView = box
                box.alpha = 0f
                box.animate().alpha(1f).setDuration(220L).start()
            }
        }

        val task = Runnable {
            val eView = previewEdgeView
            val cView = previewCornerView
            if (eView != null) {
                eView.animate().alpha(0f).setDuration(280L).withEndAction {
                    if (previewEdgeView === eView) {
                        runCatching { windowManager.removeView(eView) }
                        previewEdgeView = null
                    }
                }.start()
            }
            if (cView != null) {
                cView.animate().alpha(0f).setDuration(280L).withEndAction {
                    if (previewCornerView === cView) {
                        runCatching { windowManager.removeView(cView) }
                        previewCornerView = null
                    }
                }.start()
            }
        }
        clearPreviewRunnable = task
        mainHandler.postDelayed(task, durationMs)
    }

    private fun clearHotzonePreviewInternal() {
        clearPreviewRunnable?.let { mainHandler.removeCallbacks(it) }
        clearPreviewRunnable = null
        previewEdgeView?.let { v -> runCatching { windowManager.removeView(v) } }
        previewEdgeView = null
        previewCornerView?.let { v -> runCatching { windowManager.removeView(v) } }
        previewCornerView = null
    }

    private fun attachOrUpdateEdgeStripInternal(config: CustomGestureConfig) {
        removeEdgeStripInternal()
        val dm = context.resources.displayMetrics
        val stripWidthPx = dp(24) // Generous 24dp touch width with full Android Back-gesture exclusion
        val stripHeightPx = dp(config.edgeHeightDp.coerceIn(96, 260))
        val yOffsetPx = (dm.heightPixels * config.edgeVerticalFraction.coerceIn(0.10f, 0.72f)).toInt()
        val isRight = config.edgeSide == EdgeSide.RIGHT

        val strip = EdgeGestureStripView(
            context = context,
            isRightEdge = isRight,
            longPressEnabled = config.edgeLongPressCapture,
            swipeDownCaptureEnabled = config.edgeSwipeDownCapture,
            onInwardSwipe = onSwipeOpenPad,
            onDirectCapture = onDirectCapture
        )

        val params = WindowManager.LayoutParams(
            stripWidthPx,
            stripHeightPx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (isRight) Gravity.END else Gravity.START)
            x = 0
            y = yOffsetPx
        }

        runCatching {
            windowManager.addView(strip, params)
            edgeView = strip
        }
    }

    private fun attachOrUpdateCornerHotzoneInternal(config: CustomGestureConfig) {
        removeCornerHotzoneInternal()
        val isRight = config.cornerHotzoneMode == CornerHotzoneMode.TOP_RIGHT
        val statusBarOffsetPx = resolveStatusBarHeightPx()

        val hotzone = TopCornerHotzoneView(
            context = context,
            isRightCorner = isRight,
            onDirectCapture = onDirectCapture
        )

        val params = WindowManager.LayoutParams(
            dp(58),
            dp(52),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (isRight) Gravity.END else Gravity.START)
            x = dp(4)
            y = statusBarOffsetPx + dp(4)
        }

        runCatching {
            windowManager.addView(hotzone, params)
            cornerView = hotzone
        }
    }

    private fun resolveStatusBarHeightPx(): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(32)
    }

    private fun removeEdgeStripInternal() {
        edgeView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        edgeView = null
    }

    private fun removeCornerHotzoneInternal() {
        cornerView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        cornerView = null
    }

    private fun dismissIslandInternal() {
        autoDismissIslandRunnable?.let { mainHandler.removeCallbacks(it) }
        autoDismissIslandRunnable = null
        islandPulseAnimator?.cancel()
        islandPulseAnimator = null
        islandView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        islandView = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    private class EdgeGestureStripView(
        context: Context,
        private val isRightEdge: Boolean,
        private val longPressEnabled: Boolean,
        private val swipeDownCaptureEnabled: Boolean,
        private val onInwardSwipe: () -> Unit,
        private val onDirectCapture: () -> Unit
    ) : View(context) {

        private val handler = Handler(Looper.getMainLooper())
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val verticalSwipeThresholdPx =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 26f, context.resources.displayMetrics)
        private val inwardSwipeThresholdPx =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 44f, context.resources.displayMetrics)
        private val activeGlow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, context.resources.displayMetrics)
            setColor(Color.parseColor("#55E5C898"))
        }

        private var downRawX = 0f
        private var downRawY = 0f
        private var gestureFired = false

        private val longPressRunnable = Runnable {
            if (!gestureFired && longPressEnabled) {
                gestureFired = true
                background = null
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onDirectCapture()
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val w = right - left
                val h = bottom - top
                if (w > 0 && h > 0) {
                    systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
                }
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    gestureFired = false
                    background = activeGlow
                    if (longPressEnabled) {
                        handler.postDelayed(longPressRunnable, 340L)
                    }
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > touchSlop * 1.15f || abs(dy) > touchSlop * 1.15f) {
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (!gestureFired) {
                        // Priority 1: Vertical DOWN swipe along the edge -> IN-PLACE direct capture
                        if (swipeDownCaptureEnabled &&
                            dy >= verticalSwipeThresholdPx &&
                            dy > abs(dx) * 1.1f
                        ) {
                            gestureFired = true
                            handler.removeCallbacks(longPressRunnable)
                            background = null
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDirectCapture()
                            return true
                        }
                        // Priority 2: Deliberate horizontal inward swipe -> optional Stroke Pad
                        val inwardDelta = if (isRightEdge) -dx else dx
                        if (inwardDelta >= inwardSwipeThresholdPx && inwardDelta > abs(dy) * 1.55f) {
                            gestureFired = true
                            handler.removeCallbacks(longPressRunnable)
                            background = null
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onInwardSwipe()
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    background = null
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    private class TopCornerHotzoneView(
        context: Context,
        private val isRightCorner: Boolean,
        private val onDirectCapture: () -> Unit
    ) : View(context) {

        private val handler = Handler(Looper.getMainLooper())
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val flickThresholdPx =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 18f, context.resources.displayMetrics)
        private val activeGlow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14f, context.resources.displayMetrics)
            setColor(Color.parseColor("#55E5C898"))
        }
        private var downRawX = 0f
        private var downRawY = 0f
        private var fired = false

        private val holdRunnable = Runnable {
            if (!fired) {
                fired = true
                background = null
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onDirectCapture()
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val w = right - left
                val h = bottom - top
                if (w > 0 && h > 0) {
                    systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
                }
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    fired = false
                    background = activeGlow
                    handler.postDelayed(holdRunnable, 260L)
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (hypot(dx.toDouble(), dy.toDouble()) > touchSlop * 1.15f) {
                        handler.removeCallbacks(holdRunnable)
                    }
                    if (!fired) {
                        val inwardDx = if (isRightCorner) -dx else dx
                        // Trigger cleanly on either straight downward pull OR natural diagonal inward pull from corner
                        val isDownOrDiagonal = (dy >= flickThresholdPx) ||
                            (dy >= flickThresholdPx * 0.55f && inwardDx >= flickThresholdPx * 0.7f)
                        if (isDownOrDiagonal) {
                            fired = true
                            handler.removeCallbacks(holdRunnable)
                            background = null
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDirectCapture()
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(holdRunnable)
                    background = null
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    companion object {
        private const val TAG = "CrossAppOverlay"
    }
}
