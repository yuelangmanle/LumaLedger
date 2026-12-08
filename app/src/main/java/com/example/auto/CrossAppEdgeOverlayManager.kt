package com.example.auto

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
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
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.ai.ParsedNotificationRecord
import com.example.data.FinanceCatalog
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Ball-free cross-app system overlay & Camera-Cutout-Aware HyperOS 3 Super Island manager hosted
 * inside [PaymentAccessibilityService] via `TYPE_ACCESSIBILITY_OVERLAY` (ZERO `SYSTEM_ALERT_WINDOW` needed!).
 *
 * Upgraded v2.9.0:
 * 1. High-reliability Edge Strip (28dp touch width, 18dp down/diagonal flick OR 260ms hold, subtle 3dp bezel hairline).
 * 2. High-reliability Top-Corner Hotzone (66dp x 58dp, 14dp flick OR 240ms hold OR double-tap, subtle corner micro-pill).
 * 3. Native-grade Xiaomi HyperOS 3 Super Island fallback capsule:
 *    - Automatically measures real `DisplayCutout` / status bar geometry so the pure-obsidian capsule
 *      wraps symmetrically around the front camera punch-hole with zero misalignment.
 *    - Smooth damped spring morph (`PathInterpolator(0.22f, 1f, 0.36f, 1f)`), real app icon badge,
 *      crisp tabular amount, 1-tap category cycling, tactile pill buttons, and swipe-up collapse.
 */
class CrossAppEdgeOverlayManager(
    private val context: Context,
    private val onSwipeOpenPad: () -> Unit,
    private val onDirectCapture: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val luxurySpring = PathInterpolator(0.22f, 1f, 0.36f, 1f)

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
     * Compact pure-obsidian camera-cutout-matched scanning pill (36dp tall) that breathes softly while capturing.
     */
    fun showScanningIsland(message: String = "光羽正在识别当前页…") {
        mainHandler.post {
            dismissIslandInternal()
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(36)
                setPadding(dp(14), dp(7), dp(16), dp(7))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(Color.parseColor("#FA08090C"))
                    setStroke(dp(1), Color.parseColor("#40E5C898"))
                }
                elevation = dp(14).toFloat()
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
                setTextColor(Color.parseColor("#F5F3EE"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            pill.addView(dot)
            pill.addView(label)

            val params = buildIslandWindowParams(
                widthPx = WindowManager.LayoutParams.WRAP_CONTENT,
                yOffsetPx = resolveCompactPillTopY()
            )
            runCatching {
                windowManager.addView(pill, params)
                islandView = pill
                animateIslandEnter(pill, isCompact = true)
                islandPulseAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.25f).apply {
                    duration = 560L
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
                val dismissTask = Runnable { dismissIslandInternal() }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 12_000L)
            }.onFailure {
                Log.w(TAG, "showScanningIsland failed: ${it.message}")
            }
        }
    }

    fun dismissIsland() {
        mainHandler.post { dismissIslandInternal() }
    }

    /**
     * Sleek 5.2-second Luma Super Island capsule shown after auto-booking with app icon,
     * tabular amount, optional live budget alert bar, 1-tap Undo, and swipe dismissal.
     */
    fun showAutoBookedIsland(
        record: ParsedNotificationRecord,
        budgetHint: String = "",
        budgetRatio: Float = 0f,
        onUndo: () -> Unit
    ) {
        mainHandler.post {
            dismissIslandInternal()
            val dm = context.resources.displayMetrics
            val isPositive = record.type == "INCOME" || record.type == "REFUND"
            val sign = if (isPositive) "+" else "-"
            val amountStr = String.format(Locale.US, "%s¥%.2f", sign, record.amount)
            val accent = if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#E5C898")
            val isOverBudget = budgetRatio >= 1f
            val budgetAccent = if (isOverBudget) Color.parseColor("#F87171") else Color.parseColor("#FBBF24")

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(10), dp(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(26).toFloat()
                    setColor(Color.parseColor("#FA08090C"))
                    setStroke(
                        dp(1),
                        if (isOverBudget) Color.parseColor("#66F87171") else Color.parseColor("#45E5C898")
                    )
                }
                elevation = dp(18).toFloat()
            }

            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val badge = TextView(context).apply {
                text = "✓"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0A0B0E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                }
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    marginEnd = dp(10)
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val subLine = TextView(context).apply {
                val tagSuffix = record.tags.take(2).joinToString(" ") { "#$it" }
                val baseSub = "光羽超级岛已入账 · ${record.accountHint.ifBlank { record.sourceApp }}"
                text = if (tagSuffix.isNotBlank()) "$baseSub · $tagSuffix" else baseSub
                setTextColor(Color.parseColor("#8E95A4"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            textCol.addView(topLine)
            textCol.addView(subLine)

            val amountView = TextView(context).apply {
                text = amountStr
                setTextColor(if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setPadding(dp(8), 0, dp(8), 0)
            }

            val undoBtn = TextView(context).apply {
                text = "撤回"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E5C898"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#22E5C898"))
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    animateIslandExit(container) {
                        dismissIslandInternal()
                        onUndo()
                    }
                }
            }

            topRow.addView(badge)
            topRow.addView(textCol)
            topRow.addView(amountView)
            topRow.addView(undoBtn)
            container.addView(topRow)

            // Optional integrated Budget Alert Banner inside the same Super Island
            if (budgetHint.isNotBlank()) {
                val budgetBar = TextView(context).apply {
                    text = "⚠ $budgetHint"
                    setTextColor(budgetAccent)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(if (isOverBudget) Color.parseColor("#24F87171") else Color.parseColor("#20FBBF24"))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(8)
                    }
                }
                container.addView(budgetBar)
            }

            attachSwipeUpToDismiss(container) {}

            val widthPx = (dm.widthPixels - dp(24)).coerceAtMost(dp(392))
            val params = buildIslandWindowParams(widthPx, resolveExpandedIslandTopY())
            runCatching {
                windowManager.addView(container, params)
                islandView = container
                animateIslandEnter(container, isCompact = false)
                val dismissTask = Runnable {
                    animateIslandExit(container) { dismissIslandInternal() }
                }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, if (budgetHint.isNotBlank()) 5_800L else 4_800L)
            }.onFailure {
                Log.w(TAG, "showAutoBookedIsland failed: ${it.message}")
            }
        }
    }

    /**
     * Standalone Budget / Milestone Alert Super Island scenario.
     */
    fun showBudgetAlertIsland(
        title: String,
        detail: String,
        ratio: Float
    ) {
        mainHandler.post {
            dismissIslandInternal()
            val dm = context.resources.displayMetrics
            val isOver = ratio >= 1f
            val accent = if (isOver) Color.parseColor("#F87171") else Color.parseColor("#FBBF24")
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(26).toFloat()
                    setColor(Color.parseColor("#FA08090C"))
                    setStroke(dp(1), if (isOver) Color.parseColor("#66F87171") else Color.parseColor("#55FBBF24"))
                }
                elevation = dp(18).toFloat()
            }
            val dot = TextView(context).apply {
                text = "!"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0A0B0E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                }
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
            }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tView = TextView(context).apply {
                text = title
                setTextColor(Color.parseColor("#F8F6F2"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val dView = TextView(context).apply {
                text = detail
                setTextColor(accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(tView)
            col.addView(dView)
            val pctBadge = TextView(context).apply {
                text = "${(ratio * 100f).toInt().coerceIn(0, 999)}%"
                setTextColor(accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setPadding(dp(8), 0, 0, 0)
            }
            card.addView(dot)
            card.addView(col)
            card.addView(pctBadge)
            attachSwipeUpToDismiss(card) {}

            val widthPx = (dm.widthPixels - dp(24)).coerceAtMost(dp(392))
            val params = buildIslandWindowParams(widthPx, resolveExpandedIslandTopY())
            runCatching {
                windowManager.addView(card, params)
                islandView = card
                animateIslandEnter(card, isCompact = false)
                val dismissTask = Runnable { animateIslandExit(card) { dismissIslandInternal() } }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 4_600L)
            }.onFailure {
                Log.w(TAG, "showBudgetAlertIsland failed: ${it.message}")
            }
        }
    }

    /**
     * Unified Luma Super Island Confirmation Capsule anchored cleanly around the camera cutout.
     * Features real app icon badge, balanced typography, 1-tap category cycling, 1-tap account cycling,
     * smart tag pills, refund/calibration status strip, tactile actions, and silky swipe-up/side collapse.
     */
    fun showFloatingConfirmCard(
        record: ParsedNotificationRecord,
        stageLabel: String,
        darkTheme: Boolean,
        extraHint: String = "",
        accountOptions: List<String> = emptyList(),
        onConfirm: (finalCategoryId: String, finalAccountHint: String) -> Unit,
        onDismiss: () -> Unit,
        onAddFailed: (() -> Unit)? = null
    ) {
        mainHandler.post {
            dismissIslandInternal()
            val dm = context.resources.displayMetrics
            var chosenCategoryId = record.categoryId
            val candidateCategories = (if (record.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories).take(12)
            var catIndex = candidateCategories.indexOfFirst { it.id == chosenCategoryId }.coerceAtLeast(0)

            val normalizedAccounts = buildList {
                val initial = record.accountHint.trim().ifBlank { record.sourceApp.trim() }
                if (initial.isNotBlank()) add(initial)
                accountOptions.map { it.trim() }.filter { it.isNotBlank() }.forEach { if (it !in this) add(it) }
                listOf("微信", "支付宝", "储蓄卡", "信用卡", "现金").forEach { if (it !in this) add(it) }
            }.take(8)
            var acctIndex = 0
            var chosenAccountHint = normalizedAccounts.firstOrNull().orEmpty()

            val islandBg = Color.parseColor("#FA08090C")
            val islandBorder = Color.parseColor("#44E5C898")
            val textPrimary = Color.parseColor("#F8F6F2")
            val textSecondary = Color.parseColor("#9BA2B0")
            val isPositive = record.type == "INCOME" || record.type == "REFUND"
            val accentColor = if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#E5C898")
            val amountColor = if (isPositive) Color.parseColor("#4ADE80") else Color.parseColor("#FFFFFF")

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(13))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(28).toFloat()
                    setColor(islandBg)
                    setStroke(dp(1), islandBorder)
                }
                elevation = dp(22).toFloat()
            }

            // Row 1: App Icon Badge + Clean Merchant/Meta + Hero Tabular Amount
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val iconBadge = ImageView(context).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#1CE5C898"))
                }
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                    marginEnd = dp(11)
                }
            }

            val metaCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val merchantText = TextView(context).apply {
                text = record.merchant.ifBlank { "识别账单" }
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val eyebrow = TextView(context).apply {
                val badge = if (record.type == "REFUND") "退款冲抵" else stageLabel
                val tagsPart = record.tags.take(2).joinToString(" ") { "#$it" }
                text = if (tagsPart.isNotBlank()) "$badge · $tagsPart" else "${chosenAccountHint.ifBlank { record.sourceApp }} · $badge"
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }
            metaCol.addView(merchantText)
            metaCol.addView(eyebrow)

            val signStr = if (isPositive) "+" else "-"
            val amountText = TextView(context).apply {
                text = String.format(Locale.US, "%s¥%.2f", signStr, record.amount)
                setTextColor(amountColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setPadding(dp(10), 0, 0, 0)
            }

            topRow.addView(iconBadge)
            topRow.addView(metaCol)
            topRow.addView(amountText)
            card.addView(topRow)

            // Optional refund-link or cross-app calibration hint pill
            if (extraHint.isNotBlank()) {
                val hintView = TextView(context).apply {
                    text = "✦ $extraHint"
                    setTextColor(Color.parseColor("#86EFAC"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.parseColor("#184ADE80"))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(8)
                    }
                }
                card.addView(hintView)
            }

            // Subtle hairline divider
            val hairline = View(context).apply {
                setBackgroundColor(Color.parseColor("#16FFFFFF"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1
                ).apply {
                    topMargin = dp(10)
                    bottomMargin = dp(10)
                }
            }
            card.addView(hairline)

            // Row 2: Tappable Category Pill + Tappable Account Pill + Tactile Ignore & Confirm Pills
            val bottomRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val categoryChip = TextView(context).apply {
                val catName = FinanceCatalog.findCategory(chosenCategoryId).name
                text = "$catName ↻"
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(Color.parseColor("#E5C898"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor("#1CE5C898"))
                    setStroke(dp(1), Color.parseColor("#32E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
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

            val accountChip = TextView(context).apply {
                text = "${chosenAccountHint.take(5).ifBlank { "账户" }} ↻"
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(Color.parseColor("#93C5FD"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor("#1A60A5FA"))
                    setStroke(dp(1), Color.parseColor("#3360A5FA"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    if (normalizedAccounts.isNotEmpty()) {
                        acctIndex = (acctIndex + 1) % normalizedAccounts.size
                        chosenAccountHint = normalizedAccounts[acctIndex]
                        text = "${chosenAccountHint.take(5)} ↻"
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#18FFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    animateIslandExit(card) {
                        dismissIslandInternal()
                        onDismiss()
                    }
                }
            }

            val confirmBtn = TextView(context).apply {
                text = if (record.type == "REFUND") "冲抵" else "入账"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0A0B0E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(15), dp(7), dp(15), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(accentColor)
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    animateIslandExit(card) {
                        dismissIslandInternal()
                        onConfirm(chosenCategoryId, chosenAccountHint)
                    }
                }
            }

            bottomRow.addView(categoryChip)
            bottomRow.addView(accountChip)
            bottomRow.addView(spacer)
            bottomRow.addView(cancelBtn)
            bottomRow.addView(confirmBtn)
            card.addView(bottomRow)

            attachSwipeUpToDismiss(card) { onDismiss() }

            val cardWidth = (dm.widthPixels - dp(20)).coerceAtMost(dp(404))
            val params = buildIslandWindowParams(cardWidth, resolveExpandedIslandTopY())

            runCatching {
                windowManager.addView(card, params)
                islandView = card
                animateIslandEnter(card, isCompact = false)
                val dismissTask = Runnable {
                    animateIslandExit(card) {
                        dismissIslandInternal()
                        onDismiss()
                    }
                }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 15_000L)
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

    private fun resolveCompactPillTopY(): Int {
        // Align compact 36dp pill cleanly with camera cutout or top status bar center
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cutout = runCatching { windowManager.currentWindowMetrics.windowInsets.displayCutout }.getOrNull()
            val topRect = cutout?.boundingRectTop
            if (topRect != null && topRect.height() > 0) {
                val center = topRect.centerY()
                return (center - dp(18)).coerceAtLeast(dp(4))
            }
        }
        return dp(6)
    }

    private fun resolveExpandedIslandTopY(): Int {
        // Place expanded capsule smoothly right beneath camera punch-hole or cleanly inside status margin
        val statusBar = resolveStatusBarHeightPx()
        return (statusBar - dp(6)).coerceIn(dp(10), dp(42))
    }

    private fun buildIslandWindowParams(widthPx: Int, yOffsetPx: Int): WindowManager.LayoutParams {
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
            y = yOffsetPx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun animateIslandEnter(view: View, isCompact: Boolean) {
        view.alpha = 0f
        view.scaleX = if (isCompact) 0.52f else 0.44f
        view.scaleY = if (isCompact) 0.80f else 0.68f
        view.translationY = -dp(12).toFloat()
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(if (isCompact) 260L else 340L)
            .setInterpolator(luxurySpring)
            .start()
    }

    private fun animateIslandExit(view: View, onEnd: () -> Unit) {
        view.animate()
            .alpha(0f)
            .scaleX(0.54f)
            .scaleY(0.72f)
            .translationY(-dp(12).toFloat())
            .setDuration(190L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { onEnd() }
            .start()
    }

    private fun attachSwipeUpToDismiss(view: View, onDismissed: () -> Unit) {
        var downY = 0f
        val threshold = dp(26).toFloat()
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - downY
                    if (dy < 0f) {
                        v.translationY = dy * 0.6f
                        v.alpha = (1f + dy / dp(84)).coerceIn(0.25f, 1f)
                    }
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = ev.rawY - downY
                    if (dy < -threshold) {
                        animateIslandExit(v) {
                            dismissIslandInternal()
                            onDismissed()
                        }
                        true
                    } else {
                        v.animate().translationY(0f).alpha(1f).setDuration(160L).setInterpolator(luxurySpring).start()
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
                layoutParams = LinearLayout.LayoutParams(dp(28), stripHeightPx)
            }

            val callout = TextView(context).apply {
                text = if (edgeOffHint) "侧边热区已关闭" else "◀ 侧边热区 (28dp)\n下滑或长按 0.26s 补记"
                if (!isRight && !edgeOffHint) text = "侧边热区 (28dp) ▶\n下滑或长按 0.26s 补记"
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
                layoutParams = LinearLayout.LayoutParams(dp(66), dp(58))
            }

            val callout = TextView(context).apply {
                text = if (cornerOffHint) "顶角热区已关闭" else "▲ 顶角热区\n轻拉 / 长按 / 双击补记"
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
        val stripWidthPx = dp(28) // Generous 28dp touch strip with systemGestureExclusionRects
        val stripHeightPx = dp(config.edgeHeightDp.coerceIn(110, 260))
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
            dp(66),
            dp(58),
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
        edgeView?.let { v -> runCatching { windowManager.removeView(v) } }
        edgeView = null
    }

    private fun removeCornerHotzoneInternal() {
        cornerView?.let { v -> runCatching { windowManager.removeView(v) } }
        cornerView = null
    }

    private fun dismissIslandInternal() {
        autoDismissIslandRunnable?.let { mainHandler.removeCallbacks(it) }
        autoDismissIslandRunnable = null
        islandPulseAnimator?.cancel()
        islandPulseAnimator = null
        islandView?.let { v -> runCatching { windowManager.removeView(v) } }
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
        private val dm = context.resources.displayMetrics
        private val verticalSwipeThresholdPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 18f, dm)
        private val inwardSwipeThresholdPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 46f, dm)
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#42E5C898")
            style = Paint.Style.FILL
        }
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#66E5C898")
            style = Paint.Style.FILL
        }
        private val handleRect = RectF()
        private var isTouching = false

        private var downRawX = 0f
        private var downRawY = 0f
        private var gestureFired = false

        private val longPressRunnable = Runnable {
            if (!gestureFired && longPressEnabled) {
                gestureFired = true
                isTouching = false
                invalidate()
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

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val barW = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, if (isTouching) 5f else 3f, dm)
            val barH = (h * 0.42f).coerceAtMost(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 52f, dm))
            val top = (h - barH) / 2f
            val left = if (isRightEdge) w - barW - TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.5f, dm)
            else TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.5f, dm)
            handleRect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(handleRect, barW / 2f, barW / 2f, if (isTouching) activePaint else handlePaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    gestureFired = false
                    isTouching = true
                    invalidate()
                    if (longPressEnabled) {
                        handler.postDelayed(longPressRunnable, 260L)
                    }
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > touchSlop * 1.25f || abs(dy) > touchSlop * 1.25f) {
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (!gestureFired) {
                        // Priority 1: Downward or slightly diagonal-down flick along the edge -> IN-PLACE direct capture
                        if (swipeDownCaptureEnabled &&
                            dy >= verticalSwipeThresholdPx &&
                            dy > abs(dx) * 0.80f
                        ) {
                            gestureFired = true
                            handler.removeCallbacks(longPressRunnable)
                            isTouching = false
                            invalidate()
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDirectCapture()
                            return true
                        }
                        // Priority 2: Deliberate horizontal inward swipe -> optional Stroke Pad
                        val inwardDelta = if (isRightEdge) -dx else dx
                        if (inwardDelta >= inwardSwipeThresholdPx && inwardDelta > abs(dy) * 1.65f) {
                            gestureFired = true
                            handler.removeCallbacks(longPressRunnable)
                            isTouching = false
                            invalidate()
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onInwardSwipe()
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    isTouching = false
                    invalidate()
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
        private val dm = context.resources.displayMetrics
        private val flickThresholdPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14f, dm)
        private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#42E5C898")
            style = Paint.Style.FILL
        }
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#66E5C898")
            style = Paint.Style.FILL
        }
        private val rectF = RectF()
        private var isTouching = false
        private var downRawX = 0f
        private var downRawY = 0f
        private var lastTapUpMs = 0L
        private var fired = false

        private val holdRunnable = Runnable {
            if (!fired) {
                fired = true
                isTouching = false
                invalidate()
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

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val barW = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, if (isTouching) 22f else 14f, dm)
            val barH = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, if (isTouching) 4.5f else 2.8f, dm)
            val pad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 6f, dm)
            val left = if (isRightCorner) width - barW - pad else pad
            rectF.set(left, pad, left + barW, pad + barH)
            canvas.drawRoundRect(rectF, barH / 2f, barH / 2f, if (isTouching) activePaint else indicatorPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    fired = false
                    isTouching = true
                    invalidate()
                    handler.postDelayed(holdRunnable, 240L)
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (hypot(dx.toDouble(), dy.toDouble()) > touchSlop * 1.2f) {
                        handler.removeCallbacks(holdRunnable)
                    }
                    if (!fired) {
                        val inwardDx = if (isRightCorner) -dx else dx
                        val isDownOrDiagonal = (dy >= flickThresholdPx) ||
                            (dy >= flickThresholdPx * 0.45f && inwardDx >= flickThresholdPx * 0.6f)
                        if (isDownOrDiagonal) {
                            fired = true
                            handler.removeCallbacks(holdRunnable)
                            isTouching = false
                            invalidate()
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDirectCapture()
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(holdRunnable)
                    isTouching = false
                    invalidate()
                    val now = System.currentTimeMillis()
                    if (!fired && hypot((event.rawX - downRawX).toDouble(), (event.rawY - downRawY).toDouble()) < touchSlop * 1.4f) {
                        if (now - lastTapUpMs in 40L..340L) {
                            lastTapUpMs = 0L
                            fired = true
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDirectCapture()
                        } else {
                            lastTapUpMs = now
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(holdRunnable)
                    isTouching = false
                    invalidate()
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
