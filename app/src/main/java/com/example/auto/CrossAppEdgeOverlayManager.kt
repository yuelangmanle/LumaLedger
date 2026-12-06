package com.example.auto

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.ai.ParsedNotificationRecord
import com.example.data.FinanceCatalog
import java.util.Locale
import kotlin.math.abs

/**
 * Ball-free cross-app system overlay manager hosted inside [PaymentAccessibilityService] via
 * `WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY` (requires ZERO `SYSTEM_ALERT_WINDOW` permission!).
 *
 * Provides three ultra-lightweight, crash-proof native Android overlays (zero floating balls!):
 * 1. Anti-Conflict Invisible Edge Strip (20dp transparent strip with `setSystemGestureExclusionRects`
 *    so Android Back swipe never steals touches):
 *    - Vertical DOWN swipe along edge (or optional long press) -> directly triggers IN-PLACE capture
 *      without ever jumping away from the current app!
 *    - Deliberate inward horizontal swipe -> summons translucent Gesture Stroke Pad.
 * 2. Top-Corner Invisible Hotzone (`TOP_RIGHT` / `TOP_LEFT` below status bar):
 *    - Downward flick -> directly triggers IN-PLACE capture.
 * 3. Floating Liquid-Glass Quick-Confirm Card -> lets user verify amount/merchant/category/refund-link
 *    & tap "入账" in 1 second without ever leaving WeChat / Alipay / Pinduoduo / Meituan.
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
    private var confirmCardView: View? = null
    private var autoDismissCardRunnable: Runnable? = null
    private var currentConfig: CustomGestureConfig = CustomGestureConfig()
    private var isTemporarilyHidden: Boolean = false

    fun updateConfig(config: CustomGestureConfig, showBriefCalibrationPulse: Boolean = false) {
        currentConfig = config
        mainHandler.post {
            if (isTemporarilyHidden) {
                removeEdgeStripInternal()
                removeCornerHotzoneInternal()
                return@post
            }
            if (config.edgeStripEnabled) {
                attachOrUpdateEdgeStripInternal(config, showBriefCalibrationPulse)
            } else {
                removeEdgeStripInternal()
            }
            if (config.cornerHotzoneMode != CornerHotzoneMode.OFF) {
                attachOrUpdateCornerHotzoneInternal(config, showBriefCalibrationPulse)
            } else {
                removeCornerHotzoneInternal()
            }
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
                    attachOrUpdateEdgeStripInternal(currentConfig, showPulse = false)
                }
                if (currentConfig.cornerHotzoneMode != CornerHotzoneMode.OFF) {
                    attachOrUpdateCornerHotzoneInternal(currentConfig, showPulse = false)
                }
            }
        }
    }

    fun showFloatingConfirmCard(
        record: ParsedNotificationRecord,
        stageLabel: String,
        darkTheme: Boolean,
        extraHint: String = "",
        onConfirm: (finalCategoryId: String) -> Unit,
        onDismiss: () -> Unit
    ) {
        mainHandler.post {
            dismissConfirmCardInternal()
            val dm = context.resources.displayMetrics
            val padH = dp(16)
            val padV = dp(14)

            var chosenCategoryId = record.categoryId
            val candidateCategories = (if (record.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories).take(10)
            var catIndex = candidateCategories.indexOfFirst { it.id == chosenCategoryId }.coerceAtLeast(0)

            val bgColor = if (darkTheme) Color.parseColor("#F2181A20") else Color.parseColor("#F8FFFFFF")
            val strokeColor = if (darkTheme) Color.parseColor("#55D4B98C") else Color.parseColor("#66B59763")
            val primaryText = if (darkTheme) Color.parseColor("#F6F5F1") else Color.parseColor("#141518")
            val secondaryText = if (darkTheme) Color.parseColor("#B5B8C2") else Color.parseColor("#5D6270")
            val accentColor = when (record.type) {
                "INCOME", "REFUND" -> Color.parseColor("#16A34A")
                else -> Color.parseColor("#B88B4A")
            }
            val amountColor = when (record.type) {
                "INCOME", "REFUND" -> Color.parseColor("#16A34A")
                else -> Color.parseColor("#DC2626")
            }

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padH, padV, padH, padV)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(22).toFloat()
                    setColor(bgColor)
                    setStroke(dp(1), strokeColor)
                }
                elevation = dp(14).toFloat()
            }

            // Header row: eyebrow + source/account badge
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleView = TextView(context).apply {
                val typeTag = if (record.type == "REFUND") "退款识别" else "光羽补记"
                text = "$typeTag · $stageLabel"
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val accountBadge = TextView(context).apply {
                text = record.accountHint.ifBlank { record.sourceApp }
                setTextColor(secondaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            headerRow.addView(titleView)
            headerRow.addView(accountBadge)
            card.addView(headerRow)

            // Main row: merchant + hero amount
            val bodyRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val merchantCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val merchantText = TextView(context).apply {
                text = record.merchant.ifBlank { "识别账单" }
                setTextColor(primaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                maxLines = 2
            }
            val categoryPill = TextView(context).apply {
                val catName = FinanceCatalog.findCategory(chosenCategoryId).name
                text = "分类：$catName（点此切换 ↻）"
                setTextColor(secondaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(3), 0, 0)
                setOnClickListener {
                    if (candidateCategories.isNotEmpty()) {
                        catIndex = (catIndex + 1) % candidateCategories.size
                        chosenCategoryId = candidateCategories[catIndex].id
                        text = "分类：${candidateCategories[catIndex].name}（点此切换 ↻）"
                    }
                }
            }
            merchantCol.addView(merchantText)
            merchantCol.addView(categoryPill)
            if (extraHint.isNotBlank()) {
                val hintView = TextView(context).apply {
                    text = extraHint
                    setTextColor(accentColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setPadding(0, dp(3), 0, 0)
                }
                merchantCol.addView(hintView)
            }

            val signStr = if (record.type == "INCOME" || record.type == "REFUND") "+" else "-"
            val amountText = TextView(context).apply {
                text = String.format(Locale.US, "%s¥%.2f", signStr, record.amount)
                setTextColor(amountColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setPadding(dp(10), 0, 0, 0)
            }
            bodyRow.addView(merchantCol)
            bodyRow.addView(amountText)
            card.addView(bodyRow)

            // Action row: Cancel + Confirm Book
            val actionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val cancelBtn = TextView(context).apply {
                text = "取消"
                gravity = Gravity.CENTER
                setTextColor(secondaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (darkTheme) Color.parseColor("#22FFFFFF") else Color.parseColor("#12000000"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    dismissConfirmCardInternal()
                    onDismiss()
                }
            }
            val confirmBtn = TextView(context).apply {
                text = if (record.type == "REFUND") "确认退款冲抵" else "确认入账"
                gravity = Gravity.CENTER
                setTextColor(if (darkTheme) Color.parseColor("#111214") else Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (darkTheme) Color.parseColor("#E5C898") else Color.parseColor("#181A20"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f)
                setOnClickListener {
                    dismissConfirmCardInternal()
                    onConfirm(chosenCategoryId)
                }
            }
            actionRow.addView(cancelBtn)
            actionRow.addView(confirmBtn)
            card.addView(actionRow)

            val cardWidth = (dm.widthPixels - dp(28)).coerceAtMost(dp(420))
            val params = WindowManager.LayoutParams(
                cardWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(44)
            }

            runCatching {
                windowManager.addView(card, params)
                confirmCardView = card
                val dismissTask = Runnable {
                    dismissConfirmCardInternal()
                    onDismiss()
                }
                autoDismissCardRunnable = dismissTask
                mainHandler.postDelayed(dismissTask, 15_000L)
            }
        }
    }

    fun destroy() {
        mainHandler.post {
            removeEdgeStripInternal()
            removeCornerHotzoneInternal()
            dismissConfirmCardInternal()
        }
    }

    private fun attachOrUpdateEdgeStripInternal(config: CustomGestureConfig, showPulse: Boolean) {
        removeEdgeStripInternal()
        val dm = context.resources.displayMetrics
        val stripWidthPx = dp(20) // Wide enough for reliable touch while keeping gesture-exclusion crisp
        val stripHeightPx = dp(config.edgeHeightDp.coerceIn(88, 260))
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

        if (showPulse) {
            strip.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(9).toFloat()
                setColor(Color.parseColor("#88D4B98C"))
            }
            mainHandler.postDelayed({
                if (edgeView === strip) {
                    strip.setBackgroundColor(Color.TRANSPARENT)
                }
            }, 1800L)
        } else {
            strip.setBackgroundColor(Color.TRANSPARENT)
        }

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

    private fun attachOrUpdateCornerHotzoneInternal(config: CustomGestureConfig, showPulse: Boolean) {
        removeCornerHotzoneInternal()
        val isRight = config.cornerHotzoneMode == CornerHotzoneMode.TOP_RIGHT
        val statusBarOffsetPx = resolveStatusBarHeightPx()

        val hotzone = TopCornerHotzoneView(
            context = context,
            onDownFlickCapture = onDirectCapture
        )
        if (showPulse) {
            hotzone.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#88D4B98C"))
            }
            mainHandler.postDelayed({
                if (cornerView === hotzone) {
                    hotzone.setBackgroundColor(Color.TRANSPARENT)
                }
            }, 1800L)
        } else {
            hotzone.setBackgroundColor(Color.TRANSPARENT)
        }

        val params = WindowManager.LayoutParams(
            dp(68),
            dp(36),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (isRight) Gravity.END else Gravity.START)
            x = dp(6)
            y = statusBarOffsetPx + dp(2)
        }

        runCatching {
            windowManager.addView(hotzone, params)
            cornerView = hotzone
        }
    }

    private fun resolveStatusBarHeightPx(): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(28)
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

    private fun dismissConfirmCardInternal() {
        autoDismissCardRunnable?.let { mainHandler.removeCallbacks(it) }
        autoDismissCardRunnable = null
        confirmCardView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        confirmCardView = null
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
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 36f, context.resources.displayMetrics)
        private val inwardSwipeThresholdPx =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 44f, context.resources.displayMetrics)

        private var downRawX = 0f
        private var downRawY = 0f
        private var gestureFired = false

        private val longPressRunnable = Runnable {
            if (!gestureFired && longPressEnabled) {
                gestureFired = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onDirectCapture()
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            // Exclude this small strip from Android's system edge-back gesture so touches aren't stolen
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
                    if (longPressEnabled) {
                        handler.postDelayed(longPressRunnable, 360L)
                    }
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > touchSlop * 1.1f || abs(dy) > touchSlop * 1.1f) {
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (!gestureFired) {
                        // Priority 1: Vertical DOWN swipe along the edge -> IN-PLACE direct capture (NEVER jumps to pad!)
                        if (swipeDownCaptureEnabled &&
                            dy >= verticalSwipeThresholdPx &&
                            dy > abs(dx) * 1.35f
                        ) {
                            gestureFired = true
                            handler.removeCallbacks(longPressRunnable)
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDirectCapture()
                            return true
                        }
                        // Priority 2: Deliberate horizontal inward swipe -> optional Stroke Pad
                        val inwardDelta = if (isRightEdge) -dx else dx
                        if (inwardDelta >= inwardSwipeThresholdPx && inwardDelta > abs(dy) * 1.6f) {
                            gestureFired = true
                            handler.removeCallbacks(longPressRunnable)
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onInwardSwipe()
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    private class TopCornerHotzoneView(
        context: Context,
        private val onDownFlickCapture: () -> Unit
    ) : View(context) {

        private val downThresholdPx =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24f, context.resources.displayMetrics)
        private var downRawX = 0f
        private var downRawY = 0f
        private var fired = false

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    fired = false
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!fired) {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (dy >= downThresholdPx && dy > abs(dx) * 1.15f) {
                            fired = true
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDownFlickCapture()
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
