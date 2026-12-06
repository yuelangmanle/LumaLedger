package com.example.auto

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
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
 * Provides two ultra-lightweight, crash-proof native Android overlays:
 * 1. Invisible Edge Gesture Strip (14dp transparent strip docked to left/right upper-middle edge,
 *    away from system back-swipe zones; auto-hidden in games/videos & inside LumaLedger itself).
 *    - Inward swipe -> summons translucent Gesture Stroke Pad over any foreground app.
 *    - Long press (optional) -> directly triggers 2-stage fallback capture of current screen.
 * 2. Floating Liquid-Glass Quick-Confirm Card -> lets user verify amount/merchant/category & tap "入账"
 *    in 1 second without ever leaving WeChat / Alipay / Meituan.
 */
class CrossAppEdgeOverlayManager(
    private val context: Context,
    private val onSwipeOpenPad: () -> Unit,
    private val onLongPressCapture: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var edgeView: View? = null
    private var confirmCardView: View? = null
    private var autoDismissCardRunnable: Runnable? = null
    private var currentConfig: CustomGestureConfig = CustomGestureConfig()
    private var isTemporarilyHidden: Boolean = false
    private var isShowingCalibrationHint: Boolean = false

    fun updateConfig(config: CustomGestureConfig, showBriefCalibrationPulse: Boolean = false) {
        currentConfig = config
        mainHandler.post {
            if (!config.edgeStripEnabled || isTemporarilyHidden) {
                removeEdgeStripInternal()
                return@post
            }
            attachOrUpdateEdgeStripInternal(config, showBriefCalibrationPulse)
        }
    }

    fun setTemporarilyHidden(hidden: Boolean) {
        if (isTemporarilyHidden == hidden) return
        isTemporarilyHidden = hidden
        mainHandler.post {
            if (hidden || !currentConfig.edgeStripEnabled) {
                removeEdgeStripInternal()
            } else {
                attachOrUpdateEdgeStripInternal(currentConfig, showPulse = false)
            }
        }
    }

    fun showFloatingConfirmCard(
        record: ParsedNotificationRecord,
        stageLabel: String,
        darkTheme: Boolean,
        onConfirm: (finalCategoryId: String) -> Unit,
        onDismiss: () -> Unit
    ) {
        mainHandler.post {
            dismissConfirmCardInternal()
            val dm = context.resources.displayMetrics
            val padH = dp(16)
            val padV = dp(14)

            var chosenCategoryId = record.categoryId
            val candidateCategories = (if (record.type == "INCOME") FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories).take(8)
            var catIndex = candidateCategories.indexOfFirst { it.id == chosenCategoryId }.coerceAtLeast(0)

            val bgColor = if (darkTheme) Color.parseColor("#F0181A20") else Color.parseColor("#F5FFFFFF")
            val strokeColor = if (darkTheme) Color.parseColor("#55D4B98C") else Color.parseColor("#66B59763")
            val primaryText = if (darkTheme) Color.parseColor("#F6F5F1") else Color.parseColor("#141518")
            val secondaryText = if (darkTheme) Color.parseColor("#B5B8C2") else Color.parseColor("#5D6270")
            val accentColor = if (record.type == "INCOME") Color.parseColor("#16A34A") else Color.parseColor("#D4B98C")
            val amountColor = if (record.type == "INCOME") Color.parseColor("#22C55E") else Color.parseColor("#EF4444")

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

            // Header row: eyebrow + source badge
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleView = TextView(context).apply {
                text = "光羽补记 · $stageLabel"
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
                maxLines = 1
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

            val signStr = if (record.type == "INCOME") "+" else "-"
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
                    setColor(if (darkTheme) Color.parseColor("#22FFFFFF") else Color.parseColor("#14000000"))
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
                text = "确认入账"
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
            dismissConfirmCardInternal()
        }
    }

    private fun attachOrUpdateEdgeStripInternal(config: CustomGestureConfig, showPulse: Boolean) {
        removeEdgeStripInternal()
        val dm = context.resources.displayMetrics
        val stripWidthPx = dp(14)
        val stripHeightPx = dp(config.edgeHeightDp.coerceIn(88, 260))
        val yOffsetPx = (dm.heightPixels * config.edgeVerticalFraction.coerceIn(0.10f, 0.72f)).toInt()
        val isRight = config.edgeSide == EdgeSide.RIGHT

        val strip = EdgeGestureStripView(
            context = context,
            isRightEdge = isRight,
            longPressEnabled = config.edgeLongPressCapture,
            onInwardSwipe = onSwipeOpenPad,
            onLongPress = onLongPressCapture
        )

        if (showPulse) {
            isShowingCalibrationHint = true
            strip.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7).toFloat()
                setColor(Color.parseColor("#88D4B98C"))
            }
            mainHandler.postDelayed({
                isShowingCalibrationHint = false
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

    private fun removeEdgeStripInternal() {
        edgeView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        edgeView = null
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
        private val onInwardSwipe: () -> Unit,
        private val onLongPress: () -> Unit
    ) : View(context) {

        private val handler = Handler(Looper.getMainLooper())
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val swipeThresholdPx =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 32f, context.resources.displayMetrics)

        private var downRawX = 0f
        private var downRawY = 0f
        private var gestureFired = false

        private val longPressRunnable = Runnable {
            if (!gestureFired && longPressEnabled) {
                gestureFired = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onLongPress()
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    gestureFired = false
                    if (longPressEnabled) {
                        handler.postDelayed(longPressRunnable, 380L)
                    }
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (!gestureFired) {
                        val inwardDelta = if (isRightEdge) -dx else dx
                        if (inwardDelta >= swipeThresholdPx && inwardDelta > abs(dy) * 1.15f) {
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
}
