package com.example.auto

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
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
    private var scanWaveView: LumaEdgeLightWaveView? = null
    private var scanOrbitalRingView: LumaOrbitalScanRingView? = null
    private var scanningLabelView: TextView? = null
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
     * Expressive dual-layer kinetic scanning feedback:
     * 1. Full-screen non-touchable luminous Edge Light-Wave border + sweeping glass scan beam
     *    (Apple Intelligence / HyperOS 4 inspired GPU-accelerated aurora-champagne perimeter wave).
     * 2. Camera-cutout-matched pure-obsidian Dynamic Island scanning pill with an orbiting
     *    dual-arc scanner ring and live status message.
     */
    fun showScanningIsland(message: String = "文文拾光正在识屏解析…") {
        mainHandler.post {
            dismissIslandInternal()

            // Layer 1: Full-screen non-touchable luminous Edge Light-Wave + glass scanline sweep
            runCatching {
                val wave = LumaEdgeLightWaveView(context)
                val waveParams = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                wave.alpha = 0f
                windowManager.addView(wave, waveParams)
                wave.startWave()
                wave.animate().alpha(1f).setDuration(240L).setInterpolator(luxurySpring).start()
                scanWaveView = wave
            }.onFailure {
                Log.w(TAG, "showScanningIsland wave failed: ${it.message}")
            }

            // Layer 2: Obsidian Dynamic Island Scanning Pill with orbital dual-arc ring
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(38)
                setPadding(dp(12), dp(7), dp(16), dp(7))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(22).toFloat()
                    setColor(Color.parseColor("#FC07080B"))
                    setStroke(dp(1), Color.parseColor("#78E5C898"))
                }
                elevation = dp(16).toFloat()
            }

            val orbital = LumaOrbitalScanRingView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginEnd = dp(9)
                }
            }
            val label = TextView(context).apply {
                text = message
                setTextColor(Color.parseColor("#FAF6EE"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            pill.addView(orbital)
            pill.addView(label)

            val params = buildIslandWindowParams(
                widthPx = WindowManager.LayoutParams.WRAP_CONTENT,
                yOffsetPx = resolveCompactPillTopY()
            )
            runCatching {
                windowManager.addView(pill, params)
                islandView = pill
                scanOrbitalRingView = orbital
                scanningLabelView = label
                orbital.startSpin()
                animateIslandEnter(pill, isCompact = true)
                val dismissTask = Runnable { dismissIslandInternal() }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 14_000L)
            }.onFailure {
                Log.w(TAG, "showScanningIsland failed: ${it.message}")
            }
        }
    }

    /**
     * Smoothly updates the live status caption on an active scanning Dynamic Island pill.
     */
    fun updateScanningIslandMessage(message: String) {
        mainHandler.post {
            scanningLabelView?.let { tv ->
                if (tv.text?.toString() != message) {
                    tv.animate().alpha(0.35f).setDuration(90L).withEndAction {
                        tv.text = message
                        tv.animate().alpha(1f).setDuration(150L).start()
                    }.start()
                }
            }
        }
    }

    fun dismissIsland() {
        mainHandler.post { dismissIslandInternal() }
    }

    /**
     * Temporarily hides/restores the active island & scanning light-wave without detaching
     * so silent screen captures never include our overlays.
     */
    fun setIslandInvisibleForScreenshot(invisible: Boolean) {
        mainHandler.post {
            val vis = if (invisible) View.INVISIBLE else View.VISIBLE
            islandView?.visibility = vis
            scanWaveView?.visibility = vis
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
     * v4.1.3 upgrades:
     * - 1-tap expandable visual grid pickers for ALL Categories (including custom) and ALL Accounts (plus 不记账户),
     *   with instant keyword search when lists are large — completely eliminating tedious one-by-one cycling.
     * - Smooth island height morphing (`TransitionManager`), inline `#标签` chips, and keyboard Done commit.
     * - Quick in-capsule mode/model switcher (`离线OCR` / `云端视觉` / `换模型`) to re-recognize without dismissing.
     */
    fun showFloatingConfirmCard(
        record: ParsedNotificationRecord,
        stageLabel: String,
        darkTheme: Boolean,
        extraHint: String = "",
        accountOptions: List<String> = emptyList(),
        knownTags: List<String> = emptyList(),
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
            var candidateCategories = if (record.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories

            val normalizedAccounts = buildList {
                val initial = record.accountHint.trim().ifBlank { record.sourceApp.trim() }
                if (initial.isNotBlank()) add(initial)
                accountOptions.map { it.trim() }.filter { it.isNotBlank() }.forEach { if (it !in this) add(it) }
                if ("不记账户" !in this) add("不记账户")
                listOf("微信", "支付宝", "储蓄卡", "信用卡", "现金").forEach { if (it !in this) add(it) }
            }.toMutableList()
            var chosenAccountHint = normalizedAccounts.firstOrNull().orEmpty()
            val selectedTags = linkedSetOf<String>().apply { addAll(record.tags.filter { it.isNotBlank() }) }
            val allTagOptions = buildList {
                addAll(selectedTags)
                knownTags.map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.forEach { if (it !in this) add(it) }
                listOf(
                    "早餐", "午餐", "晚餐", "吃饭", "外卖", "咖啡", "买菜", "水果", "零食",
                    "网购", "购物", "服饰", "日用", "数码", "美妆",
                    "拼多多", "淘宝", "京东", "美团", "抖音", "盒马",
                    "交通", "日常", "报销", "聚餐", "会员"
                ).forEach { if (it !in this) add(it) }
            }.toMutableList()

            var isEditing = false
            var isRescanning = false
            // "NONE", "CATEGORY", "ACCOUNT", "TAG"
            var activePickerMode = "NONE"
            var pickerSearchQuery = ""
            var openPickerAction: ((String) -> Unit)? = null
            var tagPickerPillRef: TextView? = null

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
                if (isEditing || isRescanning || activePickerMode != "NONE") {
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

            fun beginMorphTransition() {
                runCatching {
                    TransitionManager.beginDelayedTransition(
                        card,
                        AutoTransition().apply {
                            duration = 190L
                            interpolator = luxurySpring
                        }
                    )
                }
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
                imeOptions = EditorInfo.IME_ACTION_DONE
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
                imeOptions = EditorInfo.IME_ACTION_DONE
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

            // Inline #Tag quick toggle strip inside Edit Panel
            val tagScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(8)
                }
            }
            val tagRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            tagScroll.addView(tagRow)

            editPanel.addView(typeToggleRow)
            editPanel.addView(editFieldsRow)
            editPanel.addView(tagScroll)
            card.addView(editPanel)

            // In-Island Visual Grid Picker Panel (Category / Account — replaces slow 1-by-1 cycling!)
            val pickerPanel = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#16FFFFFF"))
                    setStroke(dp(1), Color.parseColor("#38E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(9)
                }
            }
            val pickerHeaderRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(7)
                }
            }
            val pickerTitleView = TextView(context).apply {
                setTextColor(Color.parseColor("#F3DFBA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val pickerCloseBtn = TextView(context).apply {
                text = "收起"
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(9), dp(3), dp(9), dp(3))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#1AFFFFFF"))
                }
            }
            pickerHeaderRow.addView(pickerTitleView)
            pickerHeaderRow.addView(pickerCloseBtn)

            val pickerSearchInput = EditText(context).apply {
                visibility = View.GONE
                hint = "输入关键字快速筛选…"
                setHintTextColor(Color.parseColor("#737B8C"))
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_DONE
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(11).toFloat()
                    setColor(Color.parseColor("#CC111318"))
                    setStroke(dp(1), Color.parseColor("#32FFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(7)
                }
            }

            val pickerGridScroll = ScrollView(context).apply {
                isVerticalScrollBarEnabled = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val pickerGridContainer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            pickerGridScroll.addView(pickerGridContainer)
            pickerPanel.addView(pickerHeaderRow)
            pickerPanel.addView(pickerSearchInput)
            pickerPanel.addView(pickerGridScroll)
            card.addView(pickerPanel)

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
                maxWidth = dp(108)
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
                maxWidth = dp(108)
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

            fun updatePickerChipStyles() {
                val catOpen = activePickerMode == "CATEGORY"
                val accOpen = activePickerMode == "ACCOUNT"
                val tagOpen = activePickerMode == "TAG"
                categoryChip.text = "${FinanceCatalog.findCategory(chosenCategoryId).name} ${if (catOpen) "▲" else "▾"}"
                categoryChip.background = GradientDrawable().apply {
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor(if (catOpen) "#38E5C898" else "#1CE5C898"))
                    setStroke(dp(1), Color.parseColor(if (catOpen) "#CCE5C898" else "#38E5C898"))
                }
                val accLabel = chosenAccountHint.ifBlank { "账户" }
                accountChip.text = "$accLabel ${if (accOpen) "▲" else "▾"}"
                accountChip.background = GradientDrawable().apply {
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor(if (accOpen) "#3460A5FA" else "#1A60A5FA"))
                    setStroke(dp(1), Color.parseColor(if (accOpen) "#BF60A5FA" else "#3860A5FA"))
                }
                tagPickerPillRef?.let { pill ->
                    val count = selectedTags.size
                    pill.text = if (count > 0) "# 标签($count) ${if (tagOpen) "▲" else "▾"}" else "# 标签 ${if (tagOpen) "▲" else "▾"}"
                    pill.setTextColor(Color.parseColor(if (tagOpen) "#0A0B0E" else "#E5C898"))
                    pill.background = GradientDrawable().apply {
                        cornerRadius = dp(13).toFloat()
                        setColor(Color.parseColor(if (tagOpen) "#E5C898" else "#1EE5C898"))
                        setStroke(dp(1), Color.parseColor(if (tagOpen) "#E5C898" else "#44E5C898"))
                    }
                }
            }

            fun updateEyebrowText() {
                val badge = if (currentRecord.type == "REFUND") "退款冲抵" else currentStageLabel
                val tagsPart = currentRecord.tags.take(3).joinToString(" ") { "#$it" }
                eyebrow.text = if (tagsPart.isNotBlank()) "$badge · $tagsPart" else "${chosenAccountHint.ifBlank { currentRecord.sourceApp }} · $badge"
            }

            fun rebuildTagChips() {
                tagRow.removeAllViews()
                // Prominent first pill: open full searchable tag grid / instant custom tag creation
                val searchAddChip = TextView(context).apply {
                    text = "+ 查找/新增"
                    setTextColor(Color.parseColor("#E5C898"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setPadding(dp(9), dp(4), dp(9), dp(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(11).toFloat()
                        setColor(Color.parseColor("#24E5C898"))
                        setStroke(dp(1), Color.parseColor("#66E5C898"))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = dp(6)
                    }
                    setOnClickListener {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        openPickerAction?.invoke("TAG")
                    }
                }
                tagRow.addView(searchAddChip)

                // Show currently selected tags first for immediate visual clarity and 1-tap removal
                val orderedTags = buildList {
                    selectedTags.forEach { if (it !in this) add(it) }
                    allTagOptions.forEach { if (it !in this) add(it) }
                }
                orderedTags.forEach { tagName ->
                    val active = tagName in selectedTags
                    val chip = TextView(context).apply {
                        text = if (active) "#$tagName ×" else "#$tagName"
                        setTextColor(if (active) Color.parseColor("#0A0B0E") else textSecondary)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        typeface = Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL)
                        setPadding(dp(9), dp(4), dp(9), dp(4))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(11).toFloat()
                            setColor(if (active) Color.parseColor("#E5C898") else Color.parseColor("#18FFFFFF"))
                            setStroke(dp(1), Color.parseColor(if (active) "#E5C898" else "#26FFFFFF"))
                        }
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            marginEnd = dp(6)
                        }
                        setOnClickListener {
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            if (active) {
                                selectedTags.remove(tagName)
                            } else if (selectedTags.size < 6) {
                                selectedTags.add(tagName)
                            }
                            currentRecord = currentRecord.copy(tags = selectedTags.toList())
                            rebuildTagChips()
                            updatePickerChipStyles()
                            updateEyebrowText()
                        }
                    }
                    tagRow.addView(chip)
                }
            }

            fun refreshCardDisplay(syncInputs: Boolean = false) {
                val isPositive = currentRecord.type == "INCOME" || currentRecord.type == "REFUND"
                val signStr = if (isPositive) "+" else "-"
                val accentColor = accentForType(currentRecord.type)
                merchantText.text = currentRecord.merchant.ifBlank { "识别账单" }
                updateEyebrowText()
                amountText.text = String.format(Locale.US, "%s¥%.2f", signStr, currentRecord.amount)
                amountText.setTextColor(amountColorForType(currentRecord.type))

                candidateCategories = if (currentRecord.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
                if (candidateCategories.none { it.id == chosenCategoryId }) {
                    chosenCategoryId = candidateCategories.firstOrNull()?.id ?: chosenCategoryId
                }
                updatePickerChipStyles()

                confirmBtn.text = if (currentRecord.type == "REFUND") "冲抵" else "入账"
                confirmBtn.background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(accentColor)
                }
                refreshTypeChips()
                rebuildTagChips()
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
                    accountHint = chosenAccountHint,
                    tags = selectedTags.toList()
                )
            }

            fun closePickerPanel() {
                if (activePickerMode == "NONE") return
                beginMorphTransition()
                activePickerMode = "NONE"
                pickerSearchQuery = ""
                hideIme(pickerSearchInput)
                pickerPanel.visibility = View.GONE
                if (!isEditing) {
                    setWindowFocusable(false)
                }
                updatePickerChipStyles()
                scheduleAutoDismiss(18_000L)
            }

            fun populatePickerGrid() {
                pickerGridContainer.removeAllViews()
                val rawQuery = pickerSearchQuery.trim()
                val q = rawQuery.lowercase(Locale.ROOT)
                pickerCloseBtn.text = if (activePickerMode == "TAG") "完成" else "收起"
                pickerSearchInput.hint = if (activePickerMode == "TAG") "搜索标签，或输入新标签回车直接添加…" else "输入关键字快速筛选…"

                if (activePickerMode == "CATEGORY") {
                    val filtered = if (q.isBlank()) candidateCategories else candidateCategories.filter {
                        it.name.lowercase(Locale.ROOT).contains(q)
                    }
                    pickerTitleView.text = "选择分类 · 共 ${filtered.size} 项（点选即刻生效）"
                    val showSearch = candidateCategories.size > 12
                    pickerSearchInput.visibility = if (showSearch) View.VISIBLE else View.GONE
                    val cols = 4
                    val rows = filtered.chunked(cols)
                    if (rows.isEmpty()) {
                        pickerGridContainer.addView(TextView(context).apply {
                            text = "无匹配分类"
                            setTextColor(textSecondary)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            setPadding(dp(8), dp(12), dp(8), dp(12))
                        })
                    } else {
                        rows.forEachIndexed { rowIdx, rowItems ->
                            val rowLayout = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply {
                                    if (rowIdx > 0) topMargin = dp(6)
                                }
                            }
                            for (c in 0 until cols) {
                                val cat = rowItems.getOrNull(c)
                                if (cat == null) {
                                    rowLayout.addView(View(context).apply {
                                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                                            if (c < cols - 1) marginEnd = dp(6)
                                        }
                                    })
                                } else {
                                    val selected = cat.id == chosenCategoryId
                                    val catColorArgb = cat.color.toArgb()
                                    val tile = LinearLayout(context).apply {
                                        orientation = LinearLayout.HORIZONTAL
                                        gravity = Gravity.CENTER
                                        setPadding(dp(6), dp(8), dp(6), dp(8))
                                        background = GradientDrawable().apply {
                                            cornerRadius = dp(12).toFloat()
                                            setColor(if (selected) Color.parseColor("#32E5C898") else Color.parseColor("#14FFFFFF"))
                                            setStroke(
                                                dp(1),
                                                if (selected) Color.parseColor("#E5C898") else Color.parseColor("#24FFFFFF")
                                            )
                                        }
                                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                            if (c < cols - 1) marginEnd = dp(6)
                                        }
                                        setOnClickListener { v ->
                                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            chosenCategoryId = cat.id
                                            if (cat.id == "food" && currentRecord.type == "EXPENSE" &&
                                                selectedTags.none { it in com.example.ai.SmartTaggingEngine.MEAL_TIME_TAGS }
                                            ) {
                                                val mealTag = com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(System.currentTimeMillis())
                                                if (selectedTags.size < 6) {
                                                    selectedTags.add(mealTag)
                                                    if (mealTag !in allTagOptions) allTagOptions.add(0, mealTag)
                                                }
                                            }
                                            currentRecord = currentRecord.copy(categoryId = cat.id, tags = selectedTags.toList())
                                            closePickerPanel()
                                            rebuildTagChips()
                                            refreshCardDisplay(syncInputs = false)
                                        }
                                    }
                                    val dot = View(context).apply {
                                        background = GradientDrawable().apply {
                                            shape = GradientDrawable.OVAL
                                            setColor(catColorArgb)
                                        }
                                        layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply {
                                            marginEnd = dp(5)
                                        }
                                    }
                                    val label = TextView(context).apply {
                                        text = cat.name
                                        setTextColor(if (selected) Color.parseColor("#F5DFBA") else textPrimary)
                                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                                        typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
                                        maxLines = 1
                                        ellipsize = TextUtils.TruncateAt.END
                                    }
                                    tile.addView(dot)
                                    tile.addView(label)
                                    rowLayout.addView(tile)
                                }
                            }
                            pickerGridContainer.addView(rowLayout)
                        }
                    }
                    // Cap height neatly so large category sets scroll smoothly inside the island
                    val maxH = if (rows.size > 5) dp(200) else LinearLayout.LayoutParams.WRAP_CONTENT
                    pickerGridScroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxH)
                } else if (activePickerMode == "ACCOUNT") {
                    val filtered = if (q.isBlank()) normalizedAccounts else normalizedAccounts.filter {
                        it.lowercase(Locale.ROOT).contains(q)
                    }
                    pickerTitleView.text = "选择资金账户 · 共 ${filtered.size} 项（点选即刻生效）"
                    val showSearch = normalizedAccounts.size > 9
                    pickerSearchInput.visibility = if (showSearch) View.VISIBLE else View.GONE
                    val cols = 3
                    val rows = filtered.chunked(cols)
                    if (rows.isEmpty()) {
                        pickerGridContainer.addView(TextView(context).apply {
                            text = "无匹配账户"
                            setTextColor(textSecondary)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            setPadding(dp(8), dp(12), dp(8), dp(12))
                        })
                    } else {
                        rows.forEachIndexed { rowIdx, rowItems ->
                            val rowLayout = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply {
                                    if (rowIdx > 0) topMargin = dp(6)
                                }
                            }
                            for (c in 0 until cols) {
                                val accName = rowItems.getOrNull(c)
                                if (accName == null) {
                                    rowLayout.addView(View(context).apply {
                                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                                            if (c < cols - 1) marginEnd = dp(6)
                                        }
                                    })
                                } else {
                                    val selected = accName == chosenAccountHint
                                    val isNone = accName == "不记账户"
                                    val tile = TextView(context).apply {
                                        text = if (selected) "✓ $accName" else accName
                                        gravity = Gravity.CENTER
                                        setTextColor(
                                            when {
                                                selected -> Color.parseColor("#BFDBFE")
                                                isNone -> textSecondary
                                                else -> textPrimary
                                            }
                                        )
                                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                                        typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
                                        maxLines = 1
                                        ellipsize = TextUtils.TruncateAt.END
                                        setPadding(dp(8), dp(8), dp(8), dp(8))
                                        background = GradientDrawable().apply {
                                            cornerRadius = dp(12).toFloat()
                                            setColor(if (selected) Color.parseColor("#2E60A5FA") else Color.parseColor("#14FFFFFF"))
                                            setStroke(
                                                dp(1),
                                                if (selected) Color.parseColor("#60A5FA") else Color.parseColor("#24FFFFFF")
                                            )
                                        }
                                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                            if (c < cols - 1) marginEnd = dp(6)
                                        }
                                        setOnClickListener { v ->
                                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            chosenAccountHint = accName
                                            currentRecord = currentRecord.copy(accountHint = accName)
                                            closePickerPanel()
                                            refreshCardDisplay(syncInputs = false)
                                        }
                                    }
                                    rowLayout.addView(tile)
                                }
                            }
                            pickerGridContainer.addView(rowLayout)
                        }
                    }
                    val maxH = if (rows.size > 4) dp(176) else LinearLayout.LayoutParams.WRAP_CONTENT
                    pickerGridScroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxH)
                } else if (activePickerMode == "TAG") {
                    pickerSearchInput.visibility = View.VISIBLE
                    val cleanQuery = rawQuery.removePrefix("#").trim().take(14)
                    val cleanLower = cleanQuery.lowercase(Locale.ROOT)
                    pickerTitleView.text = "查找 / 新增标签 · 已选 ${selectedTags.size}/6 项"

                    // Quick-create CTA banner whenever typed query is new
                    val exactExisting = allTagOptions.firstOrNull { it.equals(cleanQuery, ignoreCase = true) }
                    if (cleanQuery.isNotBlank() && exactExisting == null) {
                        val createBtn = TextView(context).apply {
                            text = "+ 创建并打上「#$cleanQuery」"
                            gravity = Gravity.CENTER
                            setTextColor(Color.parseColor("#0A0B0E"))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                            setPadding(dp(12), dp(9), dp(12), dp(9))
                            background = GradientDrawable().apply {
                                cornerRadius = dp(12).toFloat()
                                setColor(Color.parseColor("#E5C898"))
                            }
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply {
                                bottomMargin = dp(8)
                            }
                            setOnClickListener { v ->
                                v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                if (cleanQuery !in allTagOptions) allTagOptions.add(0, cleanQuery)
                                if (cleanQuery !in selectedTags && selectedTags.size < 6) {
                                    selectedTags.add(cleanQuery)
                                }
                                currentRecord = currentRecord.copy(tags = selectedTags.toList())
                                pickerSearchQuery = ""
                                pickerSearchInput.setText("")
                                rebuildTagChips()
                                updatePickerChipStyles()
                                updateEyebrowText()
                                populatePickerGrid()
                            }
                        }
                        pickerGridContainer.addView(createBtn)
                    }

                    val orderedPool = buildList {
                        selectedTags.forEach { if (it !in this) add(it) }
                        allTagOptions.forEach { if (it !in this) add(it) }
                    }
                    val filtered = if (cleanLower.isBlank()) orderedPool else orderedPool.filter {
                        it.lowercase(Locale.ROOT).contains(cleanLower)
                    }
                    val cols = 3
                    val rows = filtered.chunked(cols)
                    if (rows.isEmpty() && cleanQuery.isBlank()) {
                        pickerGridContainer.addView(TextView(context).apply {
                            text = "输入任意标签名称即可快速创建"
                            setTextColor(textSecondary)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            setPadding(dp(8), dp(10), dp(8), dp(10))
                        })
                    } else {
                        rows.forEachIndexed { rowIdx, rowItems ->
                            val rowLayout = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply {
                                    if (rowIdx > 0) topMargin = dp(6)
                                }
                            }
                            for (c in 0 until cols) {
                                val tagName = rowItems.getOrNull(c)
                                if (tagName == null) {
                                    rowLayout.addView(View(context).apply {
                                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                                            if (c < cols - 1) marginEnd = dp(6)
                                        }
                                    })
                                } else {
                                    val selected = tagName in selectedTags
                                    val tile = TextView(context).apply {
                                        text = if (selected) "✓ #$tagName" else "#$tagName"
                                        gravity = Gravity.CENTER
                                        setTextColor(if (selected) Color.parseColor("#0A0B0E") else textPrimary)
                                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                                        typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
                                        maxLines = 1
                                        ellipsize = TextUtils.TruncateAt.END
                                        setPadding(dp(7), dp(8), dp(7), dp(8))
                                        background = GradientDrawable().apply {
                                            cornerRadius = dp(12).toFloat()
                                            setColor(if (selected) Color.parseColor("#E5C898") else Color.parseColor("#14FFFFFF"))
                                            setStroke(
                                                dp(1),
                                                if (selected) Color.parseColor("#E5C898") else Color.parseColor("#24FFFFFF")
                                            )
                                        }
                                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                            if (c < cols - 1) marginEnd = dp(6)
                                        }
                                        setOnClickListener { v ->
                                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            if (selected) {
                                                selectedTags.remove(tagName)
                                            } else if (selectedTags.size < 6) {
                                                selectedTags.add(tagName)
                                            } else {
                                                statusBanner.visibility = View.VISIBLE
                                                statusBanner.setTextColor(Color.parseColor("#F3DFBA"))
                                                statusBanner.text = "最多选择 6 个标签，可点已选标签取消后再添加"
                                            }
                                            currentRecord = currentRecord.copy(tags = selectedTags.toList())
                                            rebuildTagChips()
                                            updatePickerChipStyles()
                                            updateEyebrowText()
                                            populatePickerGrid()
                                        }
                                    }
                                    rowLayout.addView(tile)
                                }
                            }
                            pickerGridContainer.addView(rowLayout)
                        }
                    }
                    val maxH = if (rows.size > 4) dp(192) else LinearLayout.LayoutParams.WRAP_CONTENT
                    pickerGridScroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxH)
                }
            }

            fun openPickerPanel(mode: String) {
                if (activePickerMode == mode) {
                    closePickerPanel()
                    return
                }
                beginMorphTransition()
                activePickerMode = mode
                pickerSearchQuery = ""
                pickerSearchInput.setText("")
                pickerPanel.visibility = View.VISIBLE
                autoDismissIslandRunnable?.let { mainHandler.removeCallbacks(it) }
                populatePickerGrid()
                val needsSearchFocus = pickerSearchInput.visibility == View.VISIBLE
                setWindowFocusable(isEditing || needsSearchFocus)
                updatePickerChipStyles()
            }
            openPickerAction = ::openPickerPanel

            pickerCloseBtn.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                closePickerPanel()
            }

            pickerSearchInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val next = s?.toString().orEmpty()
                    if (next != pickerSearchQuery) {
                        pickerSearchQuery = next
                        populatePickerGrid()
                    }
                }
            })

            pickerSearchInput.setOnEditorActionListener { v, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    if (activePickerMode == "TAG") {
                        val clean = pickerSearchQuery.removePrefix("#").trim().take(14)
                        if (clean.isNotBlank()) {
                            val existing = allTagOptions.firstOrNull { it.equals(clean, ignoreCase = true) }
                            val tagToSelect = existing ?: clean.also { allTagOptions.add(0, it) }
                            if (tagToSelect !in selectedTags && selectedTags.size < 6) {
                                selectedTags.add(tagToSelect)
                            }
                            currentRecord = currentRecord.copy(tags = selectedTags.toList())
                            pickerSearchQuery = ""
                            pickerSearchInput.setText("")
                            rebuildTagChips()
                            updatePickerChipStyles()
                            updateEyebrowText()
                            populatePickerGrid()
                        }
                    }
                    hideIme(v)
                    true
                } else false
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
                                chosenAccountHint = nextAcct
                            }
                            selectedTags.clear()
                            selectedTags.addAll(newRecord.tags.filter { it.isNotBlank() })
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
            fun finishInlineEdit() {
                if (!isEditing) return
                beginMorphTransition()
                isEditing = false
                commitEditsToRecord()
                hideIme(amountInput)
                hideIme(merchantInput)
                if (activePickerMode == "NONE") {
                    setWindowFocusable(false)
                }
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

            merchantInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    finishInlineEdit()
                    true
                } else false
            }
            amountInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    finishInlineEdit()
                    true
                } else false
            }

            editPill = buildQuickToolPill("✎ 编辑", "#F8F6F2", "#22FFFFFF", "#3AFFFFFF") {
                if (!isEditing) {
                    beginMorphTransition()
                    isEditing = true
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
                } else {
                    finishInlineEdit()
                }
            }
            quickToolsRow.addView(editPill)

            val tagPickerPill = buildQuickToolPill("# 标签 ▾", "#E5C898", "#1EE5C898", "#44E5C898") {
                openPickerPanel("TAG")
            }
            tagPickerPillRef = tagPickerPill
            quickToolsRow.addView(tagPickerPill)

            categoryChip.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                openPickerPanel("CATEGORY")
            }

            accountChip.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                openPickerPanel("ACCOUNT")
            }

            cancelBtn.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                hideIme(amountInput)
                hideIme(pickerSearchInput)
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
                hideIme(pickerSearchInput)
                val finalRecord = currentRecord.copy(
                    categoryId = chosenCategoryId,
                    accountHint = chosenAccountHint.ifBlank { currentRecord.accountHint },
                    tags = selectedTags.toList()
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
                hideIme(pickerSearchInput)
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

    /**
     * Dedicated Account Balance Reconciliation Super Island.
     * Triggered when active capture (volume keys / edge strip / QS tile) recognizes an account & balance
     * screen (WeChat Wallet, Alipay, 余额宝, 花呗, or Bank app).
     * Offers two crystal-clear choices:
     * 1. 「仅改余额」: directly updates AccountEntity.balance with zero synthetic expense/income.
     * 2. 「差额记其他」: computes exact delta and books an `other_exp` or `other_inc` transaction while
     *    atomically syncing the account balance so cashflow statistics & account totals stay 100% aligned.
     */
    fun showAccountBalanceSyncIsland(
        detectedList: List<com.example.ai.DetectedAccountBalance>,
        accounts: List<com.example.data.AccountEntity>,
        stageLabel: String,
        onReconcile: (
            targetAccountId: Long?,
            fallbackAccountName: String,
            isLiability: Boolean,
            newBalance: Double,
            recordDiffAsOtherTx: Boolean
        ) -> Unit,
        onDismiss: () -> Unit
    ) {
        if (detectedList.isEmpty()) return
        mainHandler.post {
            dismissIslandInternal()
            val dm = context.resources.displayMetrics
            var detectedIndex = 0
            var activeDetected = detectedList[0]

            // Target account index: 0..accounts.lastIndex = existing account; accounts.size = create new account
            var selectedAccountIdx = accounts.indexOfFirst { it.id == activeDetected.matchedAccountId }
                .takeIf { it >= 0 } ?: if (accounts.isNotEmpty()) 0 else 0

            val islandBg = Color.parseColor("#FA08090C")
            val islandBorder = Color.parseColor("#4A60A5FA")
            val textPrimary = Color.parseColor("#F8F6F2")
            val textSecondary = Color.parseColor("#9BA2B0")

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(28).toFloat()
                    setColor(islandBg)
                    setStroke(dp(1), islandBorder)
                }
                elevation = dp(22).toFloat()
            }

            val cardWidth = (dm.widthPixels - dp(20)).coerceAtMost(dp(406))
            val windowParams = buildIslandWindowParams(cardWidth, resolveExpandedIslandTopY())

            // Header row: Badge + Title + Detected Amount
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val iconBadge = ImageView(context).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#2460A5FA"))
                }
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) }
            }
            val metaCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleView = TextView(context).apply {
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val subView = TextView(context).apply {
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }
            metaCol.addView(titleView)
            metaCol.addView(subView)

            val balanceView = TextView(context).apply {
                setTextColor(Color.parseColor("#93C5FD"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setPadding(dp(8), 0, 0, 0)
            }
            topRow.addView(iconBadge)
            topRow.addView(metaCol)
            topRow.addView(balanceView)
            card.addView(topRow)

            // Account Switcher + Detected Switcher Row
            val selectorRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            }

            val accountTargetPill = TextView(context).apply {
                setTextColor(Color.parseColor("#E5C898"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(11), dp(6), dp(11), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#22E5C898"))
                    setStroke(dp(1), Color.parseColor("#44E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            }
            selectorRow.addView(accountTargetPill)

            val detectedSwitchPill = TextView(context).apply {
                visibility = if (detectedList.size > 1) View.VISIBLE else View.GONE
                setTextColor(Color.parseColor("#93C5FD"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#1A60A5FA"))
                    setStroke(dp(1), Color.parseColor("#3A60A5FA"))
                }
            }
            selectorRow.addView(detectedSwitchPill)
            card.addView(selectorRow)

            // Diff Explanation Banner
            val diffBanner = TextView(context).apply {
                setTextColor(Color.parseColor("#E2E8F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(dp(11), dp(8), dp(11), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#16FFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(9) }
            }
            card.addView(diffBanner)

            // Action Buttons Row: 忽略 | 仅改余额 | 差额记「其他」
            val actionsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(11) }
            }

            val ignoreBtn = TextView(context).apply {
                text = "忽略"
                gravity = Gravity.CENTER
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#18FFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
            }

            val directBtn = TextView(context).apply {
                text = "仅改余额"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E5C898"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(11), dp(9), dp(11), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#24E5C898"))
                    setStroke(dp(1), Color.parseColor("#55E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
            }

            val txDiffBtn = TextView(context).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0A0B0E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(11), dp(9), dp(11), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#E5C898"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
            }

            actionsRow.addView(ignoreBtn)
            actionsRow.addView(directBtn)
            actionsRow.addView(txDiffBtn)
            card.addView(actionsRow)

            fun refreshUi() {
                val targetAcc = accounts.getOrNull(selectedAccountIdx)
                titleView.text = "识别到账户余额 · ${activeDetected.detectedName}"
                subView.text = "${activeDetected.sourceLabel} · $stageLabel · 轻触切换目标账户"
                balanceView.text = String.format(Locale.US, "¥%.2f", activeDetected.balance)

                if (detectedList.size > 1) {
                    detectedSwitchPill.text = "换账户 (${detectedIndex + 1}/${detectedList.size}) ⇄"
                }

                if (targetAcc == null) {
                    accountTargetPill.text = "+ 新建账户「${activeDetected.detectedName}」▾"
                    diffBanner.text = "账本中尚未匹配到该账户。点击「新建并同步」将自动创建该账户并录入初始余额，不计入本月支出。"
                    directBtn.text = "新建并同步"
                    txDiffBtn.visibility = View.GONE
                } else {
                    accountTargetPill.text = "目标：${targetAcc.name}（现 ¥${String.format(Locale.US, "%.2f", targetAcc.balance)}）▾"
                    val plan = com.example.ai.AccountBalanceScreenParser.buildReconciliationPlan(
                        oldBalance = targetAcc.balance,
                        newBalance = activeDetected.balance,
                        isLiability = targetAcc.isLiability,
                        accountName = targetAcc.name
                    )
                    if (plan.adjustmentTxType == null) {
                        diffBanner.text = "✓ 当前余额与识别数字完全一致（¥${String.format(Locale.US, "%.2f", plan.newBalance)}），无需变动。"
                        directBtn.text = "保持不变"
                        txDiffBtn.visibility = View.GONE
                    } else {
                        val signStr = if (plan.balanceDelta > 0) "+" else "-"
                        val diffLabel = "$signStr¥${String.format(Locale.US, "%.2f", plan.adjustmentAmount)}"
                        val txKind = if (plan.adjustmentTxType == "EXPENSE") "其他支出" else "其他收入"
                        diffBanner.text = "差额 $diffLabel：\n• 仅改余额：不计入本月收支统计\n• 差额记「$txKind」：同步记账并让收支与余额 100% 对齐"
                        directBtn.text = "仅改余额"
                        txDiffBtn.visibility = View.VISIBLE
                        txDiffBtn.text = "记$txKind ¥${String.format(Locale.US, "%.2f", plan.adjustmentAmount)}"
                    }
                }
            }

            accountTargetPill.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val totalSlots = accounts.size + 1 // last slot = create new account
                selectedAccountIdx = (selectedAccountIdx + 1) % totalSlots
                refreshUi()
            }

            detectedSwitchPill.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                detectedIndex = (detectedIndex + 1) % detectedList.size
                activeDetected = detectedList[detectedIndex]
                selectedAccountIdx = accounts.indexOfFirst { it.id == activeDetected.matchedAccountId }
                    .takeIf { it >= 0 } ?: 0
                refreshUi()
            }

            ignoreBtn.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                animateIslandExit(card) {
                    dismissIslandInternal()
                    onDismiss()
                }
            }

            directBtn.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                val targetAcc = accounts.getOrNull(selectedAccountIdx)
                animateIslandExit(card) {
                    dismissIslandInternal()
                    onReconcile(
                        targetAcc?.id,
                        activeDetected.detectedName,
                        targetAcc?.isLiability ?: activeDetected.isLiability,
                        activeDetected.balance,
                        false
                    )
                }
            }

            txDiffBtn.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                val targetAcc = accounts.getOrNull(selectedAccountIdx)
                animateIslandExit(card) {
                    dismissIslandInternal()
                    onReconcile(
                        targetAcc?.id,
                        activeDetected.detectedName,
                        targetAcc?.isLiability ?: activeDetected.isLiability,
                        activeDetected.balance,
                        true
                    )
                }
            }

            refreshUi()
            attachSwipeUpToDismiss(card) { onDismiss() }

            runCatching {
                windowManager.addView(card, windowParams)
                islandView = card
                animateIslandEnter(card, isCompact = false)
                val dismissTask = Runnable {
                    animateIslandExit(card) {
                        dismissIslandInternal()
                        onDismiss()
                    }
                }
                autoDismissIslandRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 24_000L)
            }.onFailure { err ->
                Log.e(TAG, "showAccountBalanceSyncIsland failed: ${err.message}", err)
                onDismiss()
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
        scanOrbitalRingView?.stopSpin()
        scanOrbitalRingView = null
        scanningLabelView = null
        scanWaveView?.let { wave ->
            wave.stopWave()
            runCatching { windowManager.removeView(wave) }
        }
        scanWaveView = null
        islandView?.let { v -> runCatching { windowManager.removeView(v) } }
        islandView = null
    }

    /**
     * GPU-friendly full-screen luminous Edge Light-Wave + glass scanline beam rendered while
     * 文文拾光 is scanning the foreground screen from Status Bar / Quick Tile / Volume / Edge Gesture.
     */
    private class LumaEdgeLightWaveView(context: Context) : View(context) {
        private val dm = context.resources.displayMetrics
        private val edgeCornerRadiusPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 38f, dm)
        private val beamHalfHeightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 36f, dm)
        private val beamCoreHeightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.8f, dm)
        private val strokeLayersDp = floatArrayOf(22f, 13f, 6.5f, 2.4f)
        private val strokeAlphas = intArrayOf(34, 62, 118, 228)

        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val beamCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rectF = RectF()
        private val shaderMatrix = Matrix()

        private var sweepShader: SweepGradient? = null
        private var lastShaderW = 0
        private var lastShaderH = 0
        private var rotationDeg = 0f
        private var scanProgress = 0f
        private var waveAnimator: ValueAnimator? = null
        private var scanAnimator: ValueAnimator? = null

        private val waveColors = intArrayOf(
            Color.parseColor("#E5C898"), // Champagne Gold
            Color.parseColor("#6EE7E7"), // Aurora Cyan
            Color.parseColor("#A78BFA"), // Iridescent Iris
            Color.parseColor("#F59E84"), // Warm Coral
            Color.parseColor("#E5C898")  // Seamless loop
        )

        fun startWave() {
            stopWave()
            waveAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 2100L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    rotationDeg = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
            scanAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1650L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = PathInterpolator(0.35f, 0f, 0.25f, 1f)
                addUpdateListener {
                    scanProgress = it.animatedValue as Float
                }
                start()
            }
        }

        fun stopWave() {
            waveAnimator?.cancel()
            waveAnimator = null
            scanAnimator?.cancel()
            scanAnimator = null
        }

        override fun onDetachedFromWindow() {
            stopWave()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width
            val h = height
            if (w <= 0 || h <= 0) return

            if (sweepShader == null || lastShaderW != w || lastShaderH != h) {
                lastShaderW = w
                lastShaderH = h
                sweepShader = SweepGradient(w / 2f, h / 2f, waveColors, null)
            }

            val shader = sweepShader ?: return
            shaderMatrix.reset()
            shaderMatrix.setRotate(rotationDeg, w / 2f, h / 2f)
            shader.setLocalMatrix(shaderMatrix)
            auraPaint.shader = shader

            // Multi-layered translucent edge aura (100% GPU accelerated, silky 120fps glow)
            for (i in strokeLayersDp.indices) {
                val strokePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, strokeLayersDp[i], dm)
                val inset = strokePx * 0.42f
                rectF.set(inset, inset, w - inset, h - inset)
                auraPaint.strokeWidth = strokePx
                auraPaint.alpha = strokeAlphas[i]
                canvas.drawRoundRect(rectF, edgeCornerRadiusPx, edgeCornerRadiusPx, auraPaint)
            }

            // Delicate descending/ascending luminous glass scanline sweep
            val beamY = h * (0.10f + 0.80f * scanProgress)
            val edgeFade = (kotlin.math.sin(scanProgress * Math.PI).toFloat()).coerceIn(0f, 1f)
            if (edgeFade > 0.02f) {
                val beamAlpha = (54 * edgeFade).toInt()
                val coreAlpha = (155 * edgeFade).toInt()
                beamPaint.shader = LinearGradient(
                    0f, beamY - beamHalfHeightPx,
                    0f, beamY + beamHalfHeightPx,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb(beamAlpha, 229, 200, 152),
                        Color.argb((beamAlpha * 1.15f).toInt().coerceAtMost(255), 110, 231, 231),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.44f, 0.56f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, beamY - beamHalfHeightPx, w.toFloat(), beamY + beamHalfHeightPx, beamPaint)

                beamCorePaint.shader = LinearGradient(
                    0f, beamY, w.toFloat(), beamY,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb(coreAlpha, 229, 200, 152),
                        Color.argb(coreAlpha, 110, 231, 231),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.05f, 0.35f, 0.65f, 0.95f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(
                    0f,
                    beamY - beamCoreHeightPx / 2f,
                    w.toFloat(),
                    beamY + beamCoreHeightPx / 2f,
                    beamCorePaint
                )
            }
        }
    }

    /**
     * Rotating dual-arc orbital champagne/aurora spinner embedded inside the scanning Dynamic Island pill.
     */
    private class LumaOrbitalScanRingView(context: Context) : View(context) {
        private val dm = context.resources.displayMetrics
        private val ringStroke = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2.0f, dm)
        private val goldArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ringStroke
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#E5C898")
        }
        private val cyanArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ringStroke
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#6EE7E7")
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#FAF0D7")
        }
        private val arcBounds = RectF()
        private var angle = 0f
        private var animator: ValueAnimator? = null

        fun startSpin() {
            stopSpin()
            animator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 980L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    angle = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stopSpin() {
            animator?.cancel()
            animator = null
        }

        override fun onDetachedFromWindow() {
            stopSpin()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = minOf(width, height).toFloat()
            if (s <= 0f) return
            val pad = ringStroke + 1f
            arcBounds.set(pad, pad, s - pad, s - pad)
            canvas.drawArc(arcBounds, angle, 125f, false, goldArcPaint)
            canvas.drawArc(arcBounds, angle + 185f, 95f, false, cyanArcPaint)
            val pulse = 0.72f + 0.28f * kotlin.math.sin(Math.toRadians((angle * 2.0))).toFloat()
            corePaint.alpha = (180 + (75 * pulse)).toInt().coerceIn(0, 255)
            canvas.drawCircle(s / 2f, s / 2f, s * 0.14f * pulse, corePaint)
        }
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
