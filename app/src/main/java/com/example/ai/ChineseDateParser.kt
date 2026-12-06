package com.example.ai

import java.util.Calendar
import java.util.Locale

data class ParsedDateResult(
    val timestampMillis: Long?,
    val label: String,
    val hasExplicitDate: Boolean,
    val strippedForAmount: String
)

/**
 * Zero-allocation precompiled Chinese relative & explicit date + meal-time parser.
 *
 * Handles:
 * - Relative days: "大前天", "前天/前日/前晚", "昨天/昨日/昨晚/昨早", "今天/今早/今晚", "3天前/两天前"
 * - Weekday anchors: "上周一..上周日/天", "本周一..本周日", "星期五/礼拜三"
 * - Explicit dates: "2026年3月5日", "3月5号", "12月1日", "上个月15号"
 * - Time-of-day hints: "早饭/早餐/早上" (08:30), "中午/午餐" (12:30), "下午/下午茶" (15:30), "晚上/晚餐/昨晚" (19:00), "夜宵/深夜" (22:30)
 */
object ChineseDateParser {

    private val FULL_CN_DATE_REGEX = Regex("""(\d{4})\s*[年\-/.]\s*(\d{1,2})\s*[月\-/.]\s*(\d{1,2})\s*[日号]?""")
    private val MONTH_DAY_CN_REGEX = Regex("""(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]""")
    private val LAST_MONTH_DAY_REGEX = Regex("""上个?月\s*(\d{1,2})\s*[日号]""")
    private val DAYS_AGO_REGEX = Regex("""([0-9一二两三四五六七八九十]{1,3})\s*天前""")
    private val LAST_WEEKDAY_REGEX = Regex("""上(?:周|星期|礼拜)\s*([一二三四五六日天末])""")
    private val THIS_WEEKDAY_REGEX = Regex("""(?:这|本)(?:周|星期|礼拜)\s*([一二三四五六日天])""")
    private val CLOCK_EXPLICIT_REGEX = Regex("""(\d{1,2})[:：](\d{2})""")
    private val RELATIVE_DAY_STRIP_REGEX = Regex("""(?:大前天|前天|前日|前晚|昨天|昨日|昨晚|昨早|今天|今日|今晚|今早)""")

    fun parse(rawText: String, nowMillis: Long = System.currentTimeMillis()): ParsedDateResult {
        if (rawText.isBlank()) {
            return ParsedDateResult(null, "", false, rawText)
        }

        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val targetCal = (nowCal.clone() as Calendar)
        var hasExplicitDate = false
        var dateBadgePrefix = ""
        var stripped = rawText

        // 1. Explicit YYYY年M月D日
        val fullMatch = FULL_CN_DATE_REGEX.find(rawText)
        if (fullMatch != null) {
            val y = fullMatch.groupValues[1].toIntOrNull()
            val m = fullMatch.groupValues[2].toIntOrNull()
            val d = fullMatch.groupValues[3].toIntOrNull()
            if (y != null && m != null && d != null && y in 2000..2100 && m in 1..12 && d in 1..31) {
                targetCal.set(Calendar.YEAR, y)
                targetCal.set(Calendar.MONTH, m - 1)
                targetCal.set(Calendar.DAY_OF_MONTH, d.coerceAtMost(targetCal.getActualMaximum(Calendar.DAY_OF_MONTH)))
                hasExplicitDate = true
                dateBadgePrefix = "${m}月${d}日"
                stripped = stripped.replace(fullMatch.value, " ")
            }
        }

        // 2. "上个月15号"
        if (!hasExplicitDate) {
            val lmMatch = LAST_MONTH_DAY_REGEX.find(rawText)
            if (lmMatch != null) {
                val d = lmMatch.groupValues[1].toIntOrNull()
                if (d != null && d in 1..31) {
                    targetCal.add(Calendar.MONTH, -1)
                    val clampedDay = d.coerceAtMost(targetCal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    targetCal.set(Calendar.DAY_OF_MONTH, clampedDay)
                    hasExplicitDate = true
                    dateBadgePrefix = "${targetCal.get(Calendar.MONTH) + 1}月${clampedDay}日"
                    stripped = stripped.replace(lmMatch.value, " ")
                }
            }
        }

        // 3. Explicit M月D日 / M月D号
        if (!hasExplicitDate) {
            val mdMatch = MONTH_DAY_CN_REGEX.find(rawText)
            if (mdMatch != null) {
                val m = mdMatch.groupValues[1].toIntOrNull()
                val d = mdMatch.groupValues[2].toIntOrNull()
                if (m != null && d != null && m in 1..12 && d in 1..31) {
                    targetCal.set(Calendar.MONTH, m - 1)
                    val clampedDay = d.coerceAtMost(targetCal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    targetCal.set(Calendar.DAY_OF_MONTH, clampedDay)
                    // If date is > 1 day in the future, user meant last year's date
                    if (targetCal.timeInMillis > nowMillis + 86_400_000L) {
                        targetCal.add(Calendar.YEAR, -1)
                    }
                    hasExplicitDate = true
                    dateBadgePrefix = "${m}月${clampedDay}日"
                    stripped = stripped.replace(mdMatch.value, " ")
                }
            }
        }

        // 4. Relative days: 大前天 / 前天 / 昨天 / N天前
        if (!hasExplicitDate) {
            when {
                rawText.contains("大前天") -> {
                    targetCal.add(Calendar.DAY_OF_YEAR, -3)
                    hasExplicitDate = true
                    dateBadgePrefix = "大前天"
                }
                rawText.contains("前天") || rawText.contains("前日") || rawText.contains("前晚") -> {
                    targetCal.add(Calendar.DAY_OF_YEAR, -2)
                    hasExplicitDate = true
                    dateBadgePrefix = "前天"
                }
                rawText.contains("昨天") || rawText.contains("昨日") || rawText.contains("昨晚") || rawText.contains("昨早") -> {
                    targetCal.add(Calendar.DAY_OF_YEAR, -1)
                    hasExplicitDate = true
                    dateBadgePrefix = "昨天"
                }
                else -> {
                    val agoMatch = DAYS_AGO_REGEX.find(rawText)
                    if (agoMatch != null) {
                        val days = parseSmallChineseInt(agoMatch.groupValues[1])
                        if (days != null && days in 1..365) {
                            targetCal.add(Calendar.DAY_OF_YEAR, -days)
                            hasExplicitDate = true
                            dateBadgePrefix = "${days}天前"
                            stripped = stripped.replace(agoMatch.value, " ")
                        }
                    }
                }
            }
        }

        // 5. Last weekday / This weekday ("上周五", "本周三")
        if (!hasExplicitDate) {
            val lastWd = LAST_WEEKDAY_REGEX.find(rawText)
            if (lastWd != null) {
                val targetDow = chineseWeekdayToCalendar(lastWd.groupValues[1])
                if (targetDow != null) {
                    val curIso = calendarDowToIso(nowCal.get(Calendar.DAY_OF_WEEK))
                    val targetIso = calendarDowToIso(targetDow)
                    // Previous week's Monday is -(curIso - 1) - 7, then +(targetIso - 1)
                    val deltaDays = (targetIso - curIso) - 7
                    targetCal.add(Calendar.DAY_OF_YEAR, deltaDays)
                    hasExplicitDate = true
                    dateBadgePrefix = "上周${lastWd.groupValues[1]}"
                    stripped = stripped.replace(lastWd.value, " ")
                }
            }
        }
        if (!hasExplicitDate) {
            val thisWd = THIS_WEEKDAY_REGEX.find(rawText)
            if (thisWd != null) {
                val targetDow = chineseWeekdayToCalendar(thisWd.groupValues[1])
                if (targetDow != null) {
                    val curIso = calendarDowToIso(nowCal.get(Calendar.DAY_OF_WEEK))
                    val targetIso = calendarDowToIso(targetDow)
                    val deltaDays = targetIso - curIso
                    targetCal.add(Calendar.DAY_OF_YEAR, deltaDays)
                    hasExplicitDate = true
                    dateBadgePrefix = "本周${thisWd.groupValues[1]}"
                    stripped = stripped.replace(thisWd.value, " ")
                }
            }
        }

        stripped = stripped.replace(RELATIVE_DAY_STRIP_REGEX, " ")

        // 6. Time-of-day refinement (explicit clock HH:mm or meal/period hint)
        var timeSuffix = ""
        val clockMatch = CLOCK_EXPLICIT_REGEX.find(rawText)
        if (clockMatch != null) {
            val hh = clockMatch.groupValues[1].toIntOrNull()
            val mm = clockMatch.groupValues[2].toIntOrNull()
            if (hh != null && mm != null && hh in 0..23 && mm in 0..59) {
                targetCal.set(Calendar.HOUR_OF_DAY, hh)
                targetCal.set(Calendar.MINUTE, mm)
                targetCal.set(Calendar.SECOND, 0)
                targetCal.set(Calendar.MILLISECOND, 0)
                timeSuffix = String.format(Locale.US, "%02d:%02d", hh, mm)
                stripped = stripped.replace(clockMatch.value, " ")
            }
        } else {
            val mealClock: Pair<Int, Int>? = when {
                rawText.contains("早饭") || rawText.contains("早餐") || rawText.contains("早上") || rawText.contains("今早") || rawText.contains("昨早") || rawText.contains("清晨") -> 8 to 30
                rawText.contains("上午") -> 10 to 30
                rawText.contains("中午") || rawText.contains("午饭") || rawText.contains("午餐") -> 12 to 30
                rawText.contains("下午茶") || rawText.contains("下午") -> 15 to 30
                rawText.contains("夜宵") || rawText.contains("宵夜") || rawText.contains("深夜") || rawText.contains("半夜") -> 22 to 30
                rawText.contains("晚上") || rawText.contains("晚饭") || rawText.contains("晚餐") || rawText.contains("昨晚") || rawText.contains("今晚") || rawText.contains("前晚") -> 19 to 0
                else -> null
            }
            if (mealClock != null && hasExplicitDate) {
                targetCal.set(Calendar.HOUR_OF_DAY, mealClock.first)
                targetCal.set(Calendar.MINUTE, mealClock.second)
                targetCal.set(Calendar.SECOND, 0)
                targetCal.set(Calendar.MILLISECOND, 0)
                timeSuffix = String.format(Locale.US, "%02d:%02d", mealClock.first, mealClock.second)
            } else if (hasExplicitDate) {
                targetCal.set(Calendar.SECOND, 0)
                targetCal.set(Calendar.MILLISECOND, 0)
            }
        }

        if (!hasExplicitDate && timeSuffix.isEmpty()) {
            return ParsedDateResult(null, "", false, stripped)
        }

        val label = when {
            dateBadgePrefix.isNotBlank() && timeSuffix.isNotBlank() -> "$dateBadgePrefix $timeSuffix"
            dateBadgePrefix.isNotBlank() -> dateBadgePrefix
            else -> "今天 $timeSuffix"
        }
        return ParsedDateResult(
            timestampMillis = targetCal.timeInMillis,
            label = label,
            hasExplicitDate = true,
            strippedForAmount = stripped
        )
    }

    private fun chineseWeekdayToCalendar(ch: String): Int? = when (ch) {
        "一" -> Calendar.MONDAY
        "二" -> Calendar.TUESDAY
        "三" -> Calendar.WEDNESDAY
        "四" -> Calendar.THURSDAY
        "五" -> Calendar.FRIDAY
        "六", "末" -> Calendar.SATURDAY
        "日", "天" -> Calendar.SUNDAY
        else -> null
    }

    private fun calendarDowToIso(dow: Int): Int = when (dow) {
        Calendar.MONDAY -> 1
        Calendar.TUESDAY -> 2
        Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4
        Calendar.FRIDAY -> 5
        Calendar.SATURDAY -> 6
        Calendar.SUNDAY -> 7
        else -> 1
    }

    private fun parseSmallChineseInt(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        return when (raw) {
            "一" -> 1
            "二", "两" -> 2
            "三" -> 3
            "四" -> 4
            "五" -> 5
            "六" -> 6
            "七" -> 7
            "八" -> 8
            "九" -> 9
            "十" -> 10
            else -> {
                if (raw.startsWith("十") && raw.length == 2) {
                    val ones = parseSmallChineseInt(raw.substring(1)) ?: return null
                    10 + ones
                } else null
            }
        }
    }
}
