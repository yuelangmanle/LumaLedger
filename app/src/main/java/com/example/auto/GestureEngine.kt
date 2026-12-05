package com.example.auto

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

enum class GestureTrigger(val title: String, val subtitle: String, val isSensor: Boolean) {
    BACK_DOUBLE_TAP("背部双击", "轻敲手机背面两下触发（加速度计 + 陀螺仪防误触）", true),
    BACK_TRIPLE_TAP("背部三击", "轻敲手机背面三下触发，与双击互不冲突", true),
    TWO_FINGER_SWIPE_DOWN("双指下滑", "在任意主界面双指同时向下滑动", false),
    TWO_FINGER_SWIPE_UP("双指上滑", "在任意主界面双指同时向上滑动", false),
    STROKE_Z("手势画「Z」", "在手势画板一笔画出 Z 字", false),
    STROKE_V("手势画「V」", "在手势画板一笔画出 V 字", false),
    STROKE_O("手势画「O」", "在手势画板一笔画出圆圈 O", false)
}

enum class GestureAction(val label: String, val shortLabel: String) {
    NONE("关闭（不触发）", "未绑定"),
    QUICK_MANUAL("极速手写记账", "极速记账"),
    AI_SINGLE_CLIPBOARD("剪贴板 / 一句话速记", "智能速记"),
    AI_BATCH("一段话批量整理", "批量整理"),
    RECEIPT_OCR("小票 / 截图识图", "小票识图"),
    TOGGLE_PRIVACY("切换金额隐私隐藏", "隐藏金额"),
    OPEN_AI_ADVISOR("呼出 AI 财务顾问", "AI 顾问");

    companion object {
        fun fromKey(raw: String?): GestureAction =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class BackTapSensitivity(val label: String, val peakThreshold: Float, val gyroLimit: Float) {
    LOW("低（防误触）", 4.6f, 1.4f),
    MEDIUM("标准（推荐）", 3.2f, 2.0f),
    HIGH("灵敏", 2.1f, 2.6f);

    companion object {
        fun fromKey(raw: String?): BackTapSensitivity =
            entries.firstOrNull { it.name == raw } ?: MEDIUM
    }
}

data class CustomGestureConfig(
    val backTapEnabled: Boolean = true,
    val screenGesturesEnabled: Boolean = true,
    val backTapSensitivity: BackTapSensitivity = BackTapSensitivity.MEDIUM,
    val backDoubleTapAction: GestureAction = GestureAction.QUICK_MANUAL,
    val backTripleTapAction: GestureAction = GestureAction.AI_SINGLE_CLIPBOARD,
    val twoFingerDownAction: GestureAction = GestureAction.AI_BATCH,
    val twoFingerUpAction: GestureAction = GestureAction.TOGGLE_PRIVACY,
    val strokeZAction: GestureAction = GestureAction.AI_BATCH,
    val strokeVAction: GestureAction = GestureAction.QUICK_MANUAL,
    val strokeOAction: GestureAction = GestureAction.TOGGLE_PRIVACY
) {
    fun actionFor(trigger: GestureTrigger): GestureAction = when (trigger) {
        GestureTrigger.BACK_DOUBLE_TAP -> backDoubleTapAction
        GestureTrigger.BACK_TRIPLE_TAP -> backTripleTapAction
        GestureTrigger.TWO_FINGER_SWIPE_DOWN -> twoFingerDownAction
        GestureTrigger.TWO_FINGER_SWIPE_UP -> twoFingerUpAction
        GestureTrigger.STROKE_Z -> strokeZAction
        GestureTrigger.STROKE_V -> strokeVAction
        GestureTrigger.STROKE_O -> strokeOAction
    }
}

/**
 * Hardware Back-Tap Sensor Engine (Double-Tap & Triple-Tap):
 * - Uses TYPE_LINEAR_ACCELERATION (or high-pass filtered TYPE_ACCELEROMETER) focusing on Z-axis impulse.
 * - Cross-checks TYPE_GYROSCOPE angular rate to reject walking, shaking, or flipping motions.
 * - Uses a 340ms disambiguation timer to distinguish Double-Tap vs Triple-Tap cleanly.
 */
class BackTapSensorDetector(
    context: Context,
    private val onDoubleTap: () -> Unit,
    private val onTripleTap: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val linearAccel = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val rawAccel = if (linearAccel == null) sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var sensitivity: BackTapSensitivity = BackTapSensitivity.MEDIUM

    @Volatile
    var tripleTapEnabled: Boolean = true

    val hasHardwareSensor: Boolean
        get() = linearAccel != null || rawAccel != null

    private var isStarted = false
    private var gravityInitialized = false
    private val gravity = FloatArray(3)
    private var lastGyroMag = 0f
    private var lastTapMs = 0L
    private var tapCount = 0
    private var lastFiredMs = 0L
    private var pendingDoubleTapRunnable: Runnable? = null

    fun start() {
        val manager = sensorManager ?: return
        if (isStarted) return
        val accelSensor = linearAccel ?: rawAccel ?: return
        gravityInitialized = false
        tapCount = 0
        runCatching {
            manager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME)
            gyroscope?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            isStarted = true
        }
    }

    fun stop() {
        if (!isStarted) return
        runCatching { sensorManager?.unregisterListener(this) }
        pendingDoubleTapRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingDoubleTapRunnable = null
        tapCount = 0
        gravityInitialized = false
        isStarted = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val e = event ?: return
        val values = e.values ?: return
        if (values.size < 3) return
        when (e.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val gx = values[0]
                val gy = values[1]
                val gz = values[2]
                lastGyroMag = sqrt(gx * gx + gy * gy + gz * gz)
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                processLinearImpulse(values[0], values[1], values[2])
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (!gravityInitialized) {
                    gravity[0] = values[0]
                    gravity[1] = values[1]
                    gravity[2] = values[2]
                    gravityInitialized = true
                    return
                }
                // High-pass filter to isolate sudden tap impulse from gravity
                val alpha = 0.82f
                gravity[0] = alpha * gravity[0] + (1f - alpha) * values[0]
                gravity[1] = alpha * gravity[1] + (1f - alpha) * values[1]
                gravity[2] = alpha * gravity[2] + (1f - alpha) * values[2]
                val lx = values[0] - gravity[0]
                val ly = values[1] - gravity[1]
                val lz = values[2] - gravity[2]
                processLinearImpulse(lx, ly, lz)
            }
        }
    }

    private fun processLinearImpulse(lx: Float, ly: Float, lz: Float) {
        val now = System.currentTimeMillis()
        // Reject cooldown right after a fired event
        if (now - lastFiredMs < 950L) return
        // Reject heavy rotation / shaking via gyroscope gate
        if (lastGyroMag > sensitivity.gyroLimit) return

        val zImpulse = abs(lz)
        val lateral = hypot(lx.toDouble(), ly.toDouble()).toFloat()
        // Back tap produces a crisp dominant Z-axis knock (Z significantly stronger than X/Y shake)
        if (zImpulse < sensitivity.peakThreshold || zImpulse < lateral * 1.15f) return

        val dt = now - lastTapMs
        if (dt < 130L) {
            // Debounce ringing oscillations from a single knock
            return
        }

        if (dt > 540L) {
            tapCount = 1
        } else {
            tapCount += 1
        }
        lastTapMs = now

        when (tapCount) {
            2 -> {
                pendingDoubleTapRunnable?.let { mainHandler.removeCallbacks(it) }
                if (!tripleTapEnabled) {
                    tapCount = 0
                    lastFiredMs = now
                    mainHandler.post { onDoubleTap() }
                } else {
                    val runnable = Runnable {
                        if (tapCount == 2) {
                            tapCount = 0
                            lastFiredMs = System.currentTimeMillis()
                            onDoubleTap()
                        }
                    }
                    pendingDoubleTapRunnable = runnable
                    mainHandler.postDelayed(runnable, 340L)
                }
            }
            3 -> {
                pendingDoubleTapRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingDoubleTapRunnable = null
                tapCount = 0
                lastFiredMs = now
                mainHandler.post { onTripleTap() }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/**
 * Geometric stroke classifier for custom screen-drawn gestures ('Z', 'V', 'O').
 * Zero ML dependency, instantaneous deterministic recognition.
 */
object ScreenStrokeRecognizer {

    fun classify(points: List<Offset>): GestureTrigger? {
        if (points.size < 8) return null
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        val width = (maxX - minX).coerceAtLeast(1f)
        val height = (maxY - minY).coerceAtLeast(1f)
        if (hypot(width.toDouble(), height.toDouble()) < 90.0) return null

        val start = points.first()
        val end = points.last()
        val startToEnd = hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble())
        val diag = hypot(width.toDouble(), height.toDouble())

        // 1. Check closed loop 'O': start and end are close relative to bounding box diagonal
        val totalPathLen = points.zipWithNext { a, b -> hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) }.sum()
        if (startToEnd < diag * 0.42 && totalPathLen > diag * 2.1) {
            return GestureTrigger.STROKE_O
        }

        // 2. Check 'V': goes down-right to a lowest vertex in middle, then goes up-right
        val bottomIdx = points.indices.maxByOrNull { points[it].y } ?: 0
        if (bottomIdx in (points.size / 5)..(points.size * 4 / 5)) {
            val bottom = points[bottomIdx]
            val dropsLeft = (bottom.y - start.y) > height * 0.55f
            val risesRight = (bottom.y - end.y) > height * 0.55f
            val movesRight = (end.x - start.x) > width * 0.28f
            if (dropsLeft && risesRight && movesRight) {
                return GestureTrigger.STROKE_V
            }
        }

        // 3. Check 'Z': 3 directional segments -> Right, Down-Left, Right
        val third = points.size / 3
        val p1 = points[third.coerceIn(1, points.lastIndex)]
        val p2 = points[(third * 2).coerceIn(1, points.lastIndex)]
        val seg1Right = (p1.x - start.x) > width * 0.35f
        val seg2DownLeft = (p2.x - p1.x) < -width * 0.25f && (p2.y - p1.y) > height * 0.35f
        val seg3Right = (end.x - p2.x) > width * 0.35f
        if (seg1Right && seg2DownLeft && seg3Right) {
            return GestureTrigger.STROKE_Z
        }

        return null
    }
}
