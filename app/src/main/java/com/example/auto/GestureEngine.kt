package com.example.auto

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure touch & stroke gesture triggers (hardware back-tap intentionally removed to eliminate false triggers).
 */
enum class GestureTrigger(val title: String, val subtitle: String, val glyph: String) {
    TWO_FINGER_SWIPE_DOWN("双指下滑", "主界面双指同时向下滑动（已锁定列表不冲突）", "↓↓"),
    TWO_FINGER_SWIPE_UP("双指上滑", "主界面双指同时向上滑动（已锁定列表不冲突）", "↑↑"),
    STROKE_Z("手势画「Z」", "在手势画板一笔画出 Z 字", "Z"),
    STROKE_V("手势画「V」", "在手势画板一笔画出 V 字", "V"),
    STROKE_O("手势画「O」", "在手势画板一笔画出圆圈 O", "O"),
    STROKE_C("手势画「C」", "在手势画板一笔画出弧线 C", "C"),
    STROKE_M("手势画「M」", "在手势画板一笔画出双峰 M", "M"),
    STROKE_S("手势画「S」", "在手势画板一笔画出曲线 S", "S");

    val isStroke: Boolean
        get() = this != TWO_FINGER_SWIPE_DOWN && this != TWO_FINGER_SWIPE_UP
}

enum class GestureAction(val label: String, val shortLabel: String) {
    NONE("关闭（不触发）", "未绑定"),
    CAPTURE_CURRENT_SCREEN("识别当前页自动补记（漏记补救）", "补记当前页"),
    QUICK_MANUAL("极速手写记账", "极速记账"),
    AI_SINGLE_CLIPBOARD("剪贴板 / 一句话速记", "智能速记"),
    AI_BATCH("一段话批量整理", "批量整理"),
    BACKGROUND_CLIPBOARD_PARSE("后台识别剪贴板（入待审队列）", "后台识别"),
    RECEIPT_OCR("小票 / 截图识图", "小票识图"),
    TOGGLE_PRIVACY("切换金额隐私隐藏", "隐藏金额"),
    OPEN_STATS("直达消费习惯统计", "消费统计"),
    OPEN_SAVINGS("直达储蓄与资产账户", "存钱资产"),
    OPEN_AUTO_REVIEW("查看待审核自动/AI 队列", "待审队列"),
    OPEN_AI_ADVISOR("呼出 AI 财务顾问", "AI 顾问");

    companion object {
        fun fromKey(raw: String?): GestureAction =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class EdgeSide(val label: String) {
    RIGHT("屏幕右侧"),
    LEFT("屏幕左侧");

    companion object {
        fun fromKey(raw: String?): EdgeSide = entries.firstOrNull { it.name == raw } ?: RIGHT
    }
}

enum class GestureCaptureResultMode(val label: String, val subtitle: String) {
    CONFIRM_CARD("轻量悬浮确认卡", "识别后在当前页弹出玻璃卡片，1秒核对点入账"),
    SILENT_WITH_UNDO("极速静默入账 + 撤回通知", "高置信度直接入账并弹可撤回通知，低置信度仍弹确认卡");

    companion object {
        fun fromKey(raw: String?): GestureCaptureResultMode =
            entries.firstOrNull { it.name == raw } ?: CONFIRM_CARD
    }
}

enum class VolumeKeyTriggerMode(val label: String, val subtitle: String) {
    OFF("关闭", "不监听实体音量键"),
    DOUBLE_PRESS_DOWN("双击音量减", "0.38秒内连按两次音量减，原地无感补记当前页"),
    VOLUME_CHORD("同时按音量上下键", "同时轻按音量上+下键，原地补记（零误触）");

    companion object {
        fun fromKey(raw: String?): VolumeKeyTriggerMode =
            entries.firstOrNull { it.name == raw } ?: DOUBLE_PRESS_DOWN
    }
}

enum class CornerHotzoneMode(val label: String, val subtitle: String) {
    OFF("关闭", "不在屏幕顶部角落挂载隐形热区"),
    TOP_RIGHT("右上角下拉", "从屏幕右上角状态栏下方轻拉，直接识别当前页"),
    TOP_LEFT("左上角下拉", "从屏幕左上角状态栏下方轻拉，直接识别当前页");

    companion object {
        fun fromKey(raw: String?): CornerHotzoneMode =
            entries.firstOrNull { it.name == raw } ?: OFF
    }
}

@Immutable
data class CustomGestureConfig(
    val screenGesturesEnabled: Boolean = true,
    val twoFingerDownAction: GestureAction = GestureAction.AI_BATCH,
    val twoFingerUpAction: GestureAction = GestureAction.TOGGLE_PRIVACY,
    val strokeZAction: GestureAction = GestureAction.AI_BATCH,
    val strokeVAction: GestureAction = GestureAction.QUICK_MANUAL,
    val strokeOAction: GestureAction = GestureAction.TOGGLE_PRIVACY,
    val strokeCAction: GestureAction = GestureAction.CAPTURE_CURRENT_SCREEN,
    val strokeMAction: GestureAction = GestureAction.OPEN_STATS,
    val strokeSAction: GestureAction = GestureAction.OPEN_SAVINGS,
    val smartBlockGamesAndVideo: Boolean = true,
    val blockedAppPackages: Set<String> = emptySet(),
    val edgeStripEnabled: Boolean = true,
    val edgeSide: EdgeSide = EdgeSide.RIGHT,
    val edgeVerticalFraction: Float = 0.34f,
    val edgeHeightDp: Int = 148,
    val edgeLongPressCapture: Boolean = true,
    val edgeSwipeDownCapture: Boolean = true,
    val volumeKeyTriggerMode: VolumeKeyTriggerMode = VolumeKeyTriggerMode.DOUBLE_PRESS_DOWN,
    val cornerHotzoneMode: CornerHotzoneMode = CornerHotzoneMode.OFF,
    val qsTileDirectCapture: Boolean = true,
    val captureResultMode: GestureCaptureResultMode = GestureCaptureResultMode.CONFIRM_CARD
) {
    fun actionFor(trigger: GestureTrigger): GestureAction = when (trigger) {
        GestureTrigger.TWO_FINGER_SWIPE_DOWN -> twoFingerDownAction
        GestureTrigger.TWO_FINGER_SWIPE_UP -> twoFingerUpAction
        GestureTrigger.STROKE_Z -> strokeZAction
        GestureTrigger.STROKE_V -> strokeVAction
        GestureTrigger.STROKE_O -> strokeOAction
        GestureTrigger.STROKE_C -> strokeCAction
        GestureTrigger.STROKE_M -> strokeMAction
        GestureTrigger.STROKE_S -> strokeSAction
    }
}

@Immutable
data class ShieldedAppPreset(
    val packageName: String,
    val displayName: String,
    val category: String // "GAME" or "VIDEO"
)

/**
 * Smart Game & Video Anti-Interruption Shield.
 * Zero `QUERY_ALL_PACKAGES` permission needed — maintains a curated catalog of major games & video apps
 * plus user-defined custom blocked packages/app names.
 */
object GestureAppShield {

    val PRESET_APPS: List<ShieldedAppPreset> = listOf(
        // Popular Mobile Games
        ShieldedAppPreset("com.tencent.tmgp.sgame", "王者荣耀", "GAME"),
        ShieldedAppPreset("com.tencent.tmgp.pubgmhd", "和平精英", "GAME"),
        ShieldedAppPreset("com.miHoYo.Yuanshen", "原神", "GAME"),
        ShieldedAppPreset("com.miHoYo.hkrpg", "崩坏：星穹铁道", "GAME"),
        ShieldedAppPreset("com.miHoYo.Nap", "绝区零", "GAME"),
        ShieldedAppPreset("com.tencent.lolm", "英雄联盟手游", "GAME"),
        ShieldedAppPreset("com.tencent.jkchess", "金铲铲之战", "GAME"),
        ShieldedAppPreset("com.netease.party", "蛋仔派对", "GAME"),
        ShieldedAppPreset("com.kurogame.mingchao", "鸣潮", "GAME"),
        ShieldedAppPreset("com.tencent.tmgp.cf", "穿越火线手游", "GAME"),
        ShieldedAppPreset("com.hypergryph.arknights", "明日方舟", "GAME"),
        ShieldedAppPreset("com.tencent.tmgp.cod", "使命召唤手游", "GAME"),
        // Popular Video & Streaming Apps
        ShieldedAppPreset("com.ss.android.ugc.aweme", "抖音", "VIDEO"),
        ShieldedAppPreset("com.smile.gifmaker", "快手", "VIDEO"),
        ShieldedAppPreset("tv.danmaku.bili", "哔哩哔哩", "VIDEO"),
        ShieldedAppPreset("com.qiyi.video", "爱奇艺", "VIDEO"),
        ShieldedAppPreset("com.tencent.qqlive", "腾讯视频", "VIDEO"),
        ShieldedAppPreset("com.youku.phone", "优酷视频", "VIDEO"),
        ShieldedAppPreset("com.hunantv.imgo.activity", "芒果TV", "VIDEO"),
        ShieldedAppPreset("com.google.android.youtube", "YouTube", "VIDEO"),
        ShieldedAppPreset("com.netflix.mediaclient", "Netflix", "VIDEO"),
        ShieldedAppPreset("com.xingin.xhs", "小红书", "VIDEO")
    )

    private val SMART_GAME_VIDEO_KEYWORDS = listOf(
        "tmgp", "mihoyo", "game", "pubg", "lolm", "arknights", "genshin",
        "video", "qqlive", "qiyi", "youku", "bili", "aweme", "gifmaker", "youtube", "netflix", "hunantv"
    )

    fun isPackageBlocked(packageName: String?, config: CustomGestureConfig): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isBlank()) return false
        if (config.blockedAppPackages.any { it.equals(pkg, ignoreCase = true) }) {
            return true
        }
        if (!config.smartBlockGamesAndVideo) return false
        if (PRESET_APPS.any { it.packageName.equals(pkg, ignoreCase = true) }) {
            return true
        }
        val lower = pkg.lowercase()
        return SMART_GAME_VIDEO_KEYWORDS.any { lower.contains(it) }
    }

    fun displayNameForPackage(packageName: String): String {
        return PRESET_APPS.firstOrNull { it.packageName.equals(packageName, ignoreCase = true) }?.displayName
            ?: packageName
    }
}

/**
 * Geometric single-stroke classifier for 6 custom screen-drawn gestures:
 * 'O', 'M', 'V', 'C', 'Z', 'S'.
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
        val diag = hypot(width.toDouble(), height.toDouble())
        if (diag < 85.0) return null

        val start = points.first()
        val end = points.last()
        val startToEnd = hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble())
        val totalPathLen = points.zipWithNext { a, b ->
            hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble())
        }.sum()

        // 1. Closed loop 'O'
        if (startToEnd < diag * 0.40 && totalPathLen > diag * 2.05) {
            return GestureTrigger.STROKE_O
        }

        val n = points.size

        // 2. Double-peak 'M': bottom-left -> peak1 -> middle valley -> peak2 -> bottom-right
        if (
            (start.y - minY) > height * 0.45f &&
            (end.y - minY) > height * 0.45f &&
            (end.x - start.x) > width * 0.38f
        ) {
            val firstRange = (n / 10)..(n * 45 / 100)
            val secondRange = (n * 55 / 100)..(n * 92 / 100)
            val peak1Idx = firstRange.minByOrNull { points[it].y } ?: -1
            val peak2Idx = secondRange.minByOrNull { points[it].y } ?: -1
            if (peak1Idx in firstRange && peak2Idx in secondRange && peak2Idx > peak1Idx + 1) {
                val valleyIdx = (peak1Idx..peak2Idx).maxByOrNull { points[it].y } ?: -1
                if (valleyIdx in (peak1Idx + 1) until peak2Idx) {
                    val peak1Y = points[peak1Idx].y
                    val peak2Y = points[peak2Idx].y
                    val valleyY = points[valleyIdx].y
                    val peaksHigh = (peak1Y - minY) < height * 0.35f && (peak2Y - minY) < height * 0.35f
                    val valleyDeep = (valleyY - maxOf(peak1Y, peak2Y)) > height * 0.25f
                    if (peaksHigh && valleyDeep) {
                        return GestureTrigger.STROKE_M
                    }
                }
            }
        }

        // 3. 'V': top-left -> lowest middle vertex -> top-right
        val bottomIdx = points.indices.maxByOrNull { points[it].y } ?: 0
        if (bottomIdx in (n / 5)..(n * 4 / 5)) {
            val bottom = points[bottomIdx]
            val dropsLeft = (bottom.y - start.y) > height * 0.50f
            val risesRight = (bottom.y - end.y) > height * 0.50f
            val movesRight = (end.x - start.x) > width * 0.25f
            if (dropsLeft && risesRight && movesRight) {
                return GestureTrigger.STROKE_V
            }
        }

        // 4. 'C': open left-curving arc from top-right -> mid-left -> bottom-right
        val leftIdx = points.indices.minByOrNull { points[it].x } ?: 0
        if (leftIdx in (n / 5)..(n * 4 / 5) && startToEnd > diag * 0.40) {
            val leftPt = points[leftIdx]
            val startsRight = (start.x - leftPt.x) > width * 0.42f
            val endsRight = (end.x - leftPt.x) > width * 0.42f
            val descends = (end.y - start.y) > height * 0.45f
            val middleLeftY = (leftPt.y - minY) in (height * 0.15f)..(height * 0.85f)
            // Make sure it does not swing back far right in the middle (which would be 'S')
            val midRightX = (leftIdx..((n * 85 / 100).coerceAtLeast(leftIdx))).maxOf { points[it].x }
            val monotonicReturn = (midRightX - end.x) < width * 0.22f
            if (startsRight && endsRight && descends && middleLeftY && monotonicReturn) {
                return GestureTrigger.STROKE_C
            }
        }

        // 5. 'Z': 3 directional segments -> Right, Down-Left, Right
        val third = n / 3
        val p1 = points[third.coerceIn(1, points.lastIndex)]
        val p2 = points[(third * 2).coerceIn(1, points.lastIndex)]
        val seg1Right = (p1.x - start.x) > width * 0.30f
        val seg2DownLeft = (p2.x - p1.x) < -width * 0.25f && (p2.y - p1.y) > height * 0.32f
        val seg3Right = (end.x - p2.x) > width * 0.30f
        if (seg1Right && seg2DownLeft && seg3Right) {
            return GestureTrigger.STROKE_Z
        }

        // 6. 'S': top-right -> upper-left curve -> lower-right curve -> bottom-left
        if ((end.y - start.y) > height * 0.45f) {
            val upperEnd = (n * 55 / 100).coerceIn(2, points.lastIndex)
            val lowerStart = (n * 42 / 100).coerceIn(1, points.lastIndex - 1)
            val upperLeftIdx = (1..upperEnd).minByOrNull { points[it].x } ?: 1
            val lowerRightIdx = (lowerStart until points.lastIndex).maxByOrNull { points[it].x } ?: lowerStart
            if (lowerRightIdx > upperLeftIdx) {
                val upperLeft = points[upperLeftIdx]
                val lowerRight = points[lowerRightIdx]
                val curveLeftFirst = (start.x - upperLeft.x) > width * 0.24f
                val swingRightMid = (lowerRight.x - upperLeft.x) > width * 0.36f &&
                    (lowerRight.y - upperLeft.y) > height * 0.16f
                val curveBackLeft = (lowerRight.x - end.x) > width * 0.24f
                if (curveLeftFirst && swingRightMid && curveBackLeft) {
                    return GestureTrigger.STROKE_S
                }
            }
        }

        return null
    }
}
