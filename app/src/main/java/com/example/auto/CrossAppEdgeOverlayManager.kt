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
import android.text.InputType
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
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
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
 * On-the-fly recognition engine / model switch modes available directly inside the expanded Super Island.
 */
enum class IslandRescanMode(val label: String) {
    OFFLINE_OCR("离线OCR"),
    CLOUD_VISION("云端视觉"),
    NEXT_MODEL("换模型")
}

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
        val sanitized = config.copy(cornerHotzoneMode = CornerHotzoneMode.OFF)
        currentConfig = sanitized
        mainHandler.post {
            // Top-corner hotzone has been permanently removed so it never blocks top-right buttons (e.g. Pinduoduo Share).
            removeCornerHotzoneInternal()
            if (!isTemporarilyHidden && sanitized.edgeStripEnabled) {
                attachOrUpdateEdgeStripInternal(sanitized)
            } else {
                removeEdgeStripInternal()
            }

            if (showBriefCalibrationPulse || edgeJustTurnedOff) {
                showHotzonePreviewInternal(
                    config = sanitized,
                    previewEdge = sanitized.edgeStripEnabled || edgeJustTurnedOff,
                    previewCorner = false,
                    edgeOffHint = edgeJustTurnedOff && !sanitized.edgeStripEnabled,
                    cornerOffHint = false,
                    previousCornerMode = CornerHotzoneMode.OFF
                )
            }
        }
    }

    fun showHotzonePreviewNow(
        config: CustomGestureConfig = currentConfig,
        previewEdge: Boolean = config.edgeStripEnabled,
        previewCorner: Boolean = false
    ) {
        mainHandler.post {
            showHotzonePreviewInternal(
                config = config.copy(cornerHotzoneMode = CornerHotzoneMode.OFF),
                previewEdge = previewEdge,
                previewCorner = false,
                edgeOffHint = false,
                cornerOffHint = false,
                previousCornerMode = CornerHotzoneMode.OFF
            )
        }
    }

    fun setTemporarilyHidden(hidden: Boolean) {
        if (isTemporarilyHidden == hidden) return
        isTemporarilyHidden = hidden
        mainHandler.post {
            removeCornerHotzoneInternal()
            if (hidden) {
                removeEdgeStripInternal()
            } else if (currentConfig.edgeStripEnabled) {
                attachOrUpdateEdgeStripInternal(currentConfig)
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
     * Temporarily hides/restores the active island view without detaching or losing edit state
     * so lazy screen captures during in-capsule re-scan never include the island itself.
     */
    fun setIslandInvisibleForScreenshot(invisible: Boolean) {
        mainHandler.post {
            islandView?.visibility = if (invisible) View.INVISIBLE else View.VISIBLE
        }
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
     * v3.3.0 upgrades:
     * - Quick in-capsule mode/model switcher (`离线OCR` / `云端视觉` / `换模型`) to re-recognize without dismissing.
     * - Inline editor (`编辑`) to refine type, merchant/note, and amount right inside the floating capsule.
     * - 1-tap category & account cycling, tactile actions, and silky swipe-up collapse.
     */
    fun showFloatingConfirmCard(
        record: ParsedNotificationRecord,
        stageLabel: String,
        darkTheme: Boolean,
        extraHint: String = "",
        accountOptions: List<String> = emptyList(),
        canRescan: Boolean = false,
        onRescanRequested: ((IslandRescanMode, (ParsedNotificationRecord?, String, String?) -> Unit) -> Unit)? = null,
        onConfirm: (finalRecord: ParsedNotificationRecord, finalCategoryId: String, finalAccountHint: String) -> Unit,
        onDismiss: () -> Unit,
        onAddFailed: (() -> Unit)? = null
    ) {
        mainHandler.post {
            dismissIslandInternal()
            val dm = context.resources.displayMetrics
            var currentRecord = record
            var currentStageLabel = stageLabel
            var chosenCategoryId = record.categoryId
            var candidateCategories = (if (record.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories).take(12)
            var catIndex = candidateCategories.indexOfFirst { it.id == chosenCategoryId }.coerceAtLeast(0)

            val normalizedAccounts = buildList {
                val initial = record.accountHint.trim().ifBlank { record.sourceApp.trim() }
                if (initial.isNotBlank()) add(initial)
                accountOptions.map { it.trim() }.filter { it.isNotBlank() }.forEach { if (it !in this) add(it) }
                listOf("微信", "支付宝", "储蓄卡", "信用卡", "现金").forEach { if (it !in this) add(it) }
            }.toMutableList()
            var acctIndex = 0
            var chosenAccountHint = normalizedAccounts.firstOrNull().orEmpty()
            var isEditing = false
            var isRescanning = false

            val islandBg = Color.parseColor("#FA08090C")
            val islandBorder = Color.parseColor("#44E5C898")
            val textPrimary = Color.parseColor("#F8F6F2")
            val textSecondary = Color.parseColor("#9BA2B0")

            fun accentForType(type: String): Int =
                if (type == "INCOME" || type == "REFUND") Color.parseColor("#4ADE80") else Color.parseColor("#E5C898")

            fun amountColorForType(type: String): Int =
                if (type == "INCOME" || type == "REFUND") Color.parseColor("#4ADE80") else Color.parseColor("#FFFFFF")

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

            val cardWidth = (dm.widthPixels - dp(20)).coerceAtMost(dp(404))
            val windowParams = buildIslandWindowParams(cardWidth, resolveExpandedIslandTopY())

            fun scheduleAutoDismiss(timeoutMs: Long = 18_000L) {
                autoDismissIslandRunnable?.let { mainHandler.removeCallbacks(it) }
                if (isEditing || isRescanning) {
                    autoDismissIslandRunnable = null
                    return
                }
                val dismissTask = Runnable {
                    animateIslandExit(card) {
                        dismissIslandInternal()
                        onDismiss()
                    }
                }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, timeoutMs)
            }

            fun hideIme(target: View) {
                runCatching {
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(target.windowToken, 0)
                }
            }

            fun setWindowFocusable(focusable: Boolean) {
                val flags = windowParams.flags
                windowParams.flags = if (focusable) {
                    flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                } else {
                    flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                }
                windowParams.softInputMode = if (focusable) {
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                } else {
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                }
                runCatching {
                    if (islandView === card) {
                        windowManager.updateViewLayout(card, windowParams)
                    }
                }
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
                text = currentRecord.merchant.ifBlank { "识别账单" }
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val eyebrow = TextView(context).apply {
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }
            metaCol.addView(merchantText)
            metaCol.addView(eyebrow)

            val amountText = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setPadding(dp(10), 0, 0, 0)
            }

            topRow.addView(iconBadge)
            topRow.addView(metaCol)
            topRow.addView(amountText)
            card.addView(topRow)

            // Optional refund-link or calibration hint pill
            val hintView = TextView(context).apply {
                visibility = if (extraHint.isNotBlank()) View.VISIBLE else View.GONE
                text = if (extraHint.isNotBlank()) "✦ $extraHint" else ""
                setTextColor(Color.parseColor("#86EFAC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 2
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

            // Live status banner for mode/model re-scan feedback
            val statusBanner = TextView(context).apply {
                visibility = View.GONE
                setTextColor(Color.parseColor("#F3DFBA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#1EE5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(8)
                }
            }
            card.addView(statusBanner)

            // Row 1.5: Quick Mode / Model Switch & Inline Edit Action Bar
            val quickToolsScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(9)
                }
            }
            val quickToolsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            quickToolsScroll.addView(quickToolsRow)
            card.addView(quickToolsScroll)

            // Inline Edit Panel (expandable on demand without leaving the current app)
            val editPanel = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#16FFFFFF"))
                    setStroke(dp(1), Color.parseColor("#33E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(9)
                }
            }

            val typeToggleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(8)
                }
            }
            val typeOptions = listOf("EXPENSE" to "支出", "INCOME" to "收入", "REFUND" to "退款")
            val typeButtons = mutableMapOf<String, TextView>()

            val editFieldsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val merchantInput = EditText(context).apply {
                setText(currentRecord.merchant)
                hint = "商户 / 备注"
                setHintTextColor(Color.parseColor("#6E7685"))
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                isSingleLine = true
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(11).toFloat()
                    setColor(Color.parseColor("#CC111318"))
                    setStroke(dp(1), Color.parseColor("#30FFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.45f).apply {
                    marginEnd = dp(8)
                }
            }
            val amountInput = EditText(context).apply {
                setText(String.format(Locale.US, "%.2f", currentRecord.amount))
                hint = "金额"
                setHintTextColor(Color.parseColor("#6E7685"))
                setTextColor(Color.parseColor("#E5C898"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                isSingleLine = true
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(11).toFloat()
                    setColor(Color.parseColor("#CC111318"))
                    setStroke(dp(1), Color.parseColor("#44E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            editFieldsRow.addView(merchantInput)
            editFieldsRow.addView(amountInput)
            editPanel.addView(typeToggleRow)
            editPanel.addView(editFieldsRow)
            card.addView(editPanel)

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
            }

            val accountChip = TextView(context).apply {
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
            }

            val confirmBtn = TextView(context).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0A0B0E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(15), dp(7), dp(15), dp(7))
            }

            fun refreshTypeChips() {
                typeButtons.forEach { (typeKey, btn) ->
                    val selected = currentRecord.type == typeKey
                    btn.setTextColor(if (selected) Color.parseColor("#0A0B0E") else textSecondary)
                    btn.background = GradientDrawable().apply {
                        cornerRadius = dp(11).toFloat()
                        setColor(if (selected) accentForType(typeKey) else Color.parseColor("#18FFFFFF"))
                    }
                }
            }

            fun refreshCardDisplay(syncInputs: Boolean = false) {
                val isPositive = currentRecord.type == "INCOME" || currentRecord.type == "REFUND"
                val signStr = if (isPositive) "+" else "-"
                val accentColor = accentForType(currentRecord.type)
                merchantText.text = currentRecord.merchant.ifBlank { "识别账单" }
                val badge = if (currentRecord.type == "REFUND") "退款冲抵" else currentStageLabel
                val tagsPart = currentRecord.tags.take(2).joinToString(" ") { "#$it" }
                eyebrow.text = if (tagsPart.isNotBlank()) "$badge · $tagsPart" else "${chosenAccountHint.ifBlank { currentRecord.sourceApp }} · $badge"
                amountText.text = String.format(Locale.US, "%s¥%.2f", signStr, currentRecord.amount)
                amountText.setTextColor(amountColorForType(currentRecord.type))

                candidateCategories = (if (currentRecord.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories).take(12)
                if (candidateCategories.none { it.id == chosenCategoryId }) {
                    chosenCategoryId = candidateCategories.firstOrNull()?.id ?: chosenCategoryId
                }
                catIndex = candidateCategories.indexOfFirst { it.id == chosenCategoryId }.coerceAtLeast(0)
                categoryChip.text = "${FinanceCatalog.findCategory(chosenCategoryId).name} ↻"
                accountChip.text = "${chosenAccountHint.take(5).ifBlank { "账户" }} ↻"

                confirmBtn.text = if (currentRecord.type == "REFUND") "冲抵" else "入账"
                confirmBtn.background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(accentColor)
                }
                refreshTypeChips()
                if (syncInputs) {
                    merchantInput.setText(currentRecord.merchant)
                    amountInput.setText(String.format(Locale.US, "%.2f", currentRecord.amount))
                }
            }

            fun commitEditsToRecord() {
                val editedMerchant = merchantInput.text?.toString()?.trim().orEmpty()
                val editedAmount = amountInput.text?.toString()?.replace(",", "")?.trim()?.toDoubleOrNull()
                currentRecord = currentRecord.copy(
                    merchant = if (editedMerchant.isNotBlank()) editedMerchant else currentRecord.merchant,
                    amount = if (editedAmount != null && editedAmount > 0.0 && editedAmount <= 999_999.99) editedAmount else currentRecord.amount,
                    categoryId = chosenCategoryId,
                    accountHint = chosenAccountHint
                )
            }

            typeOptions.forEach { (typeKey, label) ->
                val btn = TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = dp(6)
                    }
                    setOnClickListener {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        val newCat = when (typeKey) {
                            "INCOME" -> FinanceCatalog.incomeCategories.firstOrNull()?.id ?: chosenCategoryId
                            "REFUND" -> "reimburse_in"
                            else -> FinanceCatalog.guessCategory(currentRecord.merchant, "EXPENSE").id
                        }
                        currentRecord = currentRecord.copy(type = typeKey, categoryId = newCat)
                        chosenCategoryId = newCat
                        refreshCardDisplay(syncInputs = false)
                    }
                }
                typeButtons[typeKey] = btn
                typeToggleRow.addView(btn)
            }

            fun buildQuickToolPill(
                label: String,
                textColorHex: String,
                bgHex: String,
                strokeHex: String,
                onTap: () -> Unit
            ): TextView = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(textColorHex))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = GradientDrawable().apply {
                    cornerRadius = dp(13).toFloat()
                    setColor(Color.parseColor(bgHex))
                    setStroke(dp(1), Color.parseColor(strokeHex))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onTap()
                }
            }

            val rescanPills = mutableListOf<TextView>()

            fun triggerRescan(mode: IslandRescanMode) {
                val callback = onRescanRequested ?: return
                if (isRescanning) return
                isRescanning = true
                autoDismissIslandRunnable?.let { mainHandler.removeCallbacks(it) }
                statusBanner.visibility = View.VISIBLE
                statusBanner.setTextColor(Color.parseColor("#F3DFBA"))
                statusBanner.text = "✦ 正在切换「${mode.label}」重新识别当前页…"
                rescanPills.forEach { it.alpha = 0.45f }
                callback(mode) { newRecord, newStage, errMsg ->
                    mainHandler.post {
                        if (islandView !== card) return@post
                        isRescanning = false
                        rescanPills.forEach { it.alpha = 1f }
                        if (newRecord != null && newRecord.amount > 0.0) {
                            currentRecord = newRecord
                            currentStageLabel = newStage
                            chosenCategoryId = newRecord.categoryId
                            val nextAcct = newRecord.accountHint.trim()
                            if (nextAcct.isNotBlank()) {
                                if (nextAcct !in normalizedAccounts) {
                                    normalizedAccounts.add(0, nextAcct)
                                }
                                acctIndex = normalizedAccounts.indexOf(nextAcct).coerceAtLeast(0)
                                chosenAccountHint = nextAcct
                            }
                            refreshCardDisplay(syncInputs = true)
                            statusBanner.visibility = View.VISIBLE
                            statusBanner.setTextColor(Color.parseColor("#86EFAC"))
                            statusBanner.text = "✓ 已用「$newStage」重新识别完成"
                            // Subtle tactile flash on amount to highlight updated result
                            amountText.scaleX = 0.90f
                            amountText.scaleY = 0.90f
                            amountText.animate().scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(luxurySpring).start()
                        } else {
                            statusBanner.visibility = View.VISIBLE
                            statusBanner.setTextColor(Color.parseColor("#FCA5A5"))
                            statusBanner.text = errMsg?.ifBlank { null } ?: "「${mode.label}」暂未识别出更优结果，保留当前账单"
                        }
                        scheduleAutoDismiss(20_000L)
                    }
                }
            }

            if (canRescan && onRescanRequested != null) {
                val ocrPill = buildQuickToolPill("离线OCR", "#CBD5E1", "#1AFFFFFF", "#2EFFFFFF") {
                    triggerRescan(IslandRescanMode.OFFLINE_OCR)
                }
                val cloudPill = buildQuickToolPill("✦ 云端视觉", "#E5C898", "#20E5C898", "#44E5C898") {
                    triggerRescan(IslandRescanMode.CLOUD_VISION)
                }
                val nextModelPill = buildQuickToolPill("⇄ 换模型", "#93C5FD", "#1A60A5FA", "#3860A5FA") {
                    triggerRescan(IslandRescanMode.NEXT_MODEL)
                }
                rescanPills.addAll(listOf(ocrPill, cloudPill, nextModelPill))
                quickToolsRow.addView(ocrPill)
                quickToolsRow.addView(cloudPill)
                quickToolsRow.addView(nextModelPill)
            }

            lateinit var editPill: TextView
            editPill = buildQuickToolPill("✎ 编辑", "#F8F6F2", "#22FFFFFF", "#3AFFFFFF") {
                isEditing = !isEditing
                if (isEditing) {
                    autoDismissIslandRunnable?.let { mainHandler.removeCallbacks(it) }
                    merchantInput.setText(currentRecord.merchant)
                    amountInput.setText(String.format(Locale.US, "%.2f", currentRecord.amount))
                    editPanel.visibility = View.VISIBLE
                    editPill.text = "✓ 完成编辑"
                    editPill.setTextColor(Color.parseColor("#0A0B0E"))
                    editPill.background = GradientDrawable().apply {
                        cornerRadius = dp(13).toFloat()
                        setColor(Color.parseColor("#E5C898"))
                    }
                    setWindowFocusable(true)
                    amountInput.requestFocus()
                    amountInput.setSelection(amountInput.text?.length ?: 0)
                    mainHandler.postDelayed({
                        runCatching {
                            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showSoftInput(amountInput, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }, 90L)
                } else {
                    commitEditsToRecord()
                    hideIme(amountInput)
                    setWindowFocusable(false)
                    editPanel.visibility = View.GONE
                    editPill.text = "✎ 编辑"
                    editPill.setTextColor(Color.parseColor("#F8F6F2"))
                    editPill.background = GradientDrawable().apply {
                        cornerRadius = dp(13).toFloat()
                        setColor(Color.parseColor("#22FFFFFF"))
                        setStroke(dp(1), Color.parseColor("#3AFFFFFF"))
                    }
                    refreshCardDisplay(syncInputs = false)
                    scheduleAutoDismiss(20_000L)
                }
            }
            quickToolsRow.addView(editPill)

            categoryChip.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (candidateCategories.isNotEmpty()) {
                    catIndex = (catIndex + 1) % candidateCategories.size
                    chosenCategoryId = candidateCategories[catIndex].id
                    categoryChip.text = "${candidateCategories[catIndex].name} ↻"
                }
                scheduleAutoDismiss(18_000L)
            }

            accountChip.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (normalizedAccounts.isNotEmpty()) {
                    acctIndex = (acctIndex + 1) % normalizedAccounts.size
                    chosenAccountHint = normalizedAccounts[acctIndex]
                    accountChip.text = "${chosenAccountHint.take(5)} ↻"
                }
                scheduleAutoDismiss(18_000L)
            }

            cancelBtn.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                hideIme(amountInput)
                animateIslandExit(card) {
                    dismissIslandInternal()
                    onDismiss()
                }
            }

            confirmBtn.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                if (isEditing) {
                    commitEditsToRecord()
                    hideIme(amountInput)
                }
                val finalRecord = currentRecord.copy(
                    categoryId = chosenCategoryId,
                    accountHint = chosenAccountHint.ifBlank { currentRecord.accountHint }
                )
                animateIslandExit(card) {
                    dismissIslandInternal()
                    onConfirm(finalRecord, chosenCategoryId, chosenAccountHint)
                }
            }

            bottomRow.addView(categoryChip)
            bottomRow.addView(accountChip)
            bottomRow.addView(spacer)
            bottomRow.addView(cancelBtn)
            bottomRow.addView(confirmBtn)
            card.addView(bottomRow)

            refreshCardDisplay(syncInputs = true)
            attachSwipeUpToDismiss(card) {
                hideIme(amountInput)
                onDismiss()
            }

            runCatching {
                windowManager.addView(card, windowParams)
                islandView = card
                animateIslandEnter(card, isCompact = false)
                scheduleAutoDismiss(18_000L)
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
            val widthDp = config.edgeWidthDp.coerceIn(18, 48)
            val heightDp = config.edgeHeightDp.coerceIn(96, 280)
            val stripWidthPx = dp(widthDp)
            val stripHeightPx = dp(heightDp)
            val verticalFrac = config.edgeVerticalFraction.coerceIn(0.10f, 0.72f)
            val yOffsetPx = (dm.heightPixels * verticalFrac).toInt()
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
                layoutParams = LinearLayout.LayoutParams(stripWidthPx, stripHeightPx)
            }

            val dimLabel = "${widthDp}×${heightDp}dp · ${(verticalFrac * 100).toInt()}%"
            val callout = TextView(context).apply {
                text = when {
                    edgeOffHint -> "侧边补记热区已关闭"
                    isRight -> "◀ 侧边补记条 ($dimLabel)\n下滑 / 向内轻滑 / 长按 0.24s 补记"
                    else -> "侧边补记条 ($dimLabel) ▶\n下滑 / 向内轻滑 / 长按 0.24s 补记"
                }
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
        val stripWidthPx = dp(config.edgeWidthDp.coerceIn(18, 48))
        val stripHeightPx = dp(config.edgeHeightDp.coerceIn(96, 280))
        val yOffsetPx = (dm.heightPixels * config.edgeVerticalFraction.coerceIn(0.10f, 0.72f)).toInt()
        val isRight = config.edgeSide == EdgeSide.RIGHT

        val strip = EdgeGestureStripView(
            context = context,
            isRightEdge = isRight,
            longPressEnabled = config.edgeLongPressCapture,
            swipeDownCaptureEnabled = config.edgeSwipeDownCapture,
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
        private val onDirectCapture: () -> Unit
    ) : View(context) {

        private val handler = Handler(Looper.getMainLooper())
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val dm = context.resources.displayMetrics
        private val verticalSwipeThresholdPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16f, dm)
        private val inwardSwipeThresholdPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 22f, dm)
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#52E5C898")
            style = Paint.Style.FILL
        }
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#A6E5C898")
            style = Paint.Style.FILL
        }
        private val handleRect = RectF()
        private var isTouching = false

        private var downRawX = 0f
        private var downRawY = 0f
        private var gestureFired = false
        private var lastFiredAtMs = 0L

        private fun fireCaptureOnce() {
            val now = System.currentTimeMillis()
            if (gestureFired || now - lastFiredAtMs < 900L) return
            gestureFired = true
            lastFiredAtMs = now
            handler.removeCallbacks(longPressRunnable)
            isTouching = false
            invalidate()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onDirectCapture()
        }

        private val longPressRunnable = Runnable {
            if (!gestureFired && longPressEnabled) {
                fireCaptureOnce()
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
            val barW = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, if (isTouching) 5.5f else 3.2f, dm)
            val barH = (h * 0.46f).coerceAtMost(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 64f, dm))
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
                        handler.postDelayed(longPressRunnable, 240L)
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
                        val inwardDelta = if (isRightEdge) -dx else dx
                        // Both downward/diagonal flick AND inward flick along the side strip directly trigger in-place bookkeeping
                        // (Gesture Pad has been permanently detached from the side edge strip to eliminate accidental popups!)
                        val triggeredDown = swipeDownCaptureEnabled &&
                            dy >= verticalSwipeThresholdPx &&
                            dy > abs(dx) * 0.65f
                        val triggeredInward = swipeDownCaptureEnabled &&
                            inwardDelta >= inwardSwipeThresholdPx
                        if (triggeredDown || triggeredInward) {
                            fireCaptureOnce()
                            return true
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
