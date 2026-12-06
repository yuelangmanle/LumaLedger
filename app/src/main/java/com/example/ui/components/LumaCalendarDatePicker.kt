package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalLumaColors
import java.util.Calendar
import java.util.Locale

/**
 * Pure-Kotlin helper formatting a local (year, month0Based, dayOfMonth) into `yyyy-MM-dd`.
 */
fun formatCalendarDayKey(year: Int, monthZeroBased: Int, dayOfMonth: Int): String =
    String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, dayOfMonth)

/**
 * Formats an epoch millis timestamp into `yyyy-MM-dd` in local timezone.
 */
fun epochMillisToDayKey(epochMillis: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
    return formatCalendarDayKey(
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    )
}

/**
 * Unified Apple Liquid Glass Monthly Calendar Day Picker Dialog.
 * Used in:
 * 1) Home Ledger Screen (jump to any month/day, filter single day or view entire month, with daily spend dots)
 * 2) Quick Entry Sheet (pick any date for new or edited transactions)
 * 3) AI / OCR Draft Cards (adjust parsed transaction date)
 */
@Composable
fun LumaCalendarDatePickerDialog(
    selectedDateMillis: Long,
    onSelectDate: (Long) -> Unit,
    onDismiss: () -> Unit,
    title: String = "选择日期",
    eyebrow: String = "CALENDAR PICKER",
    subtitle: String? = "支持跨月切换并精确点选任意日期",
    dailySpendMap: Map<String, Double> = emptyMap(),
    showAllMonthOption: Boolean = false,
    onSelectAllMonth: (() -> Unit)? = null
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current

    val initialCal = remember(selectedDateMillis) {
        Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
    }
    var displayYear by remember(selectedDateMillis) { mutableIntStateOf(initialCal.get(Calendar.YEAR)) }
    var displayMonth by remember(selectedDateMillis) { mutableIntStateOf(initialCal.get(Calendar.MONTH)) }

    val todayKey = remember { epochMillisToDayKey(System.currentTimeMillis()) }
    val selectedKey = remember(selectedDateMillis) { epochMillisToDayKey(selectedDateMillis) }

    fun shiftDisplayMonth(delta: Int) {
        val c = Calendar.getInstance().apply {
            set(Calendar.YEAR, displayYear)
            set(Calendar.MONTH, displayMonth)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, delta)
        }
        displayYear = c.get(Calendar.YEAR)
        displayMonth = c.get(Calendar.MONTH)
    }

    fun buildTimestampForDay(year: Int, monthZeroBased: Int, day: Int): Long {
        val src = Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, src.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, src.get(Calendar.MINUTE))
            set(Calendar.SECOND, src.get(Calendar.SECOND))
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun selectRelativeOffset(daysBack: Int) {
        val c = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -daysBack)
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onSelectDate(c.timeInMillis)
        onDismiss()
    }

    // Build 6x7 or 5x7 Monday-first calendar cells
    val monthCells = remember(displayYear, displayMonth) {
        val firstDay = Calendar.getInstance().apply {
            set(Calendar.YEAR, displayYear)
            set(Calendar.MONTH, displayMonth)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val daysInMonth = firstDay.getActualMaximum(Calendar.DAY_OF_MONTH)
        // Calendar.MONDAY = 2 -> offset 0; Calendar.SUNDAY = 1 -> offset 6
        val dow = firstDay.get(Calendar.DAY_OF_WEEK)
        val leadingBlanks = if (dow == Calendar.SUNDAY) 6 else (dow - Calendar.MONDAY)
        buildList<Int?> {
            repeat(leadingBlanks) { add(null) }
            for (d in 1..daysInMonth) add(d)
            while (size % 7 != 0) add(null)
        }
    }

    LumaGlassDialog(
        title = title,
        eyebrow = eyebrow,
        subtitle = subtitle,
        onDismiss = onDismiss,
        scrollable = false,
        actions = if (showAllMonthOption && onSelectAllMonth != null) {
            {
                LumaFrostedButton(
                    text = "查看整月账单",
                    onClick = {
                        onSelectAllMonth()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calendar_view_full_month_btn")
                )
            }
        } else null
    ) {
        // Quick Shortcuts Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0 to "今天", 1 to "昨天", 2 to "前天").forEach { (offset, label) ->
                val targetKey = remember(offset) {
                    val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -offset) }
                    formatCalendarDayKey(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
                }
                LumaGlassChip(
                    text = label,
                    selected = selectedKey == targetKey && !showAllMonthOption,
                    onClick = { selectRelativeOffset(offset) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Month Header Navigator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(luma.subtleFill)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { shiftDisplayMonth(-1) },
                modifier = Modifier
                    .size(36.dp)
                    .testTag("calendar_prev_month")
            ) {
                Icon(LumaIcons.ChevronLeft, contentDescription = "上个月", tint = luma.textPrimary, modifier = Modifier.size(20.dp))
            }
            Text(
                text = "${displayYear}年${displayMonth + 1}月",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(
                onClick = { shiftDisplayMonth(1) },
                modifier = Modifier
                    .size(36.dp)
                    .testTag("calendar_next_month")
            ) {
                Icon(LumaIcons.ChevronRight, contentDescription = "下个月", tint = luma.textPrimary, modifier = Modifier.size(20.dp))
            }
        }

        // Weekday Labels (Monday-first)
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { wd ->
                Text(
                    text = wd,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textTertiary,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Calendar Day Grid
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            monthCells.chunked(7).forEach { week ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    week.forEach { day ->
                        if (day == null) {
                            Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val key = formatCalendarDayKey(displayYear, displayMonth, day)
                            val isToday = key == todayKey
                            val isSelected = key == selectedKey
                            val hasSpend = (dailySpendMap[key] ?: 0.0) > 0.0

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> luma.fabContainer
                                            isToday -> luma.champagne.copy(alpha = 0.16f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .then(
                                        if (isToday && !isSelected) {
                                            Modifier.border(1.dp, luma.champagne.copy(alpha = 0.65f), CircleShape)
                                        } else Modifier
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectDate(buildTimestampForDay(displayYear, displayMonth, day))
                                        onDismiss()
                                    }
                                    .testTag("calendar_day_$day"),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = day.toString(),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = when {
                                            isSelected -> luma.fabContent
                                            isToday -> luma.champagne
                                            else -> luma.textPrimary
                                        },
                                        fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (hasSpend) {
                                        Spacer(Modifier.height(1.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(4.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSelected) luma.fabContent.copy(alpha = 0.85f)
                                                    else luma.expenseCoral
                                                )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
