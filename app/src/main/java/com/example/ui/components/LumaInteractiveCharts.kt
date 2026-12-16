package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.CategoryStat
import com.example.domain.CycleTrendPoint
import com.example.domain.HeatmapDayCell
import com.example.domain.SpendingAnomalyAlert
import com.example.domain.WeekdayWeekendSummary
import com.example.ui.theme.LocalLumaColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class DonutArcRange(
    val stat: CategoryStat,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
    val midAngleDeg: Float
)

/**
 * Native Compose Recharts-equivalent Interactive Donut Chart:
 * - Direct polar tap & continuous finger drag scrubbing across slices
 * - Haptic micro-ticks on slice transition
 * - Spring radial expansion of focused sector + unfocused slice dimming
 * - Quadrant-aware Liquid Glass floating tooltip with exact amount, share %, MoM variance, and Drill-Down CTA
 */
@Composable
fun LumaInteractiveDonutChart(
    stats: List<CategoryStat>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    onDrillDownCategory: (CategoryStat) -> Unit,
    centerTitle: String,
    centerAmount: String,
    privacyMask: Boolean,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val mergedStats = remember(stats) {
        if (stats.size <= 1) stats
        else {
            val grouped = LinkedHashMap<String, CategoryStat>(stats.size)
            for (st in stats) {
                val existing = grouped[st.category.id]
                if (existing == null) {
                    grouped[st.category.id] = st
                } else {
                    grouped[st.category.id] = existing.copy(
                        amount = existing.amount + st.amount,
                        txCount = existing.txCount + st.txCount,
                        sharePct = existing.sharePct + st.sharePct
                    )
                }
            }
            grouped.values.sortedByDescending { it.amount }
        }
    }
    val total = mergedStats.sumOf { it.amount }.coerceAtLeast(0.01)

    val sweepProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(680, easing = FastOutSlowInEasing),
        label = "recharts_donut_sweep"
    )

    val arcRanges = remember(mergedStats, total) {
        var cur = -90f
        mergedStats.map { st ->
            val sweep = ((st.amount / total) * 360.0).toFloat()
            val mid = cur + sweep / 2f
            val range = DonutArcRange(st, cur, sweep, mid)
            cur += sweep
            range
        }
    }

    val selectedArc = arcRanges.firstOrNull { it.stat.category.id == selectedCategoryId }
    val currentSelectedId by androidx.compose.runtime.rememberUpdatedState(selectedCategoryId)
    val currentOnSelect by androidx.compose.runtime.rememberUpdatedState(onSelectCategory)

    // Radial expansion animation per slice
    val expansionFractions = arcRanges.map { arc ->
        val selected = arc.stat.category.id == selectedCategoryId
        animateFloatAsState(
            targetValue = if (selected) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium),
            label = "slice_expand_${arc.stat.category.id}"
        ).value
    }

    fun resolveSliceAtOffset(pos: Offset, sizePx: Size): CategoryStat? {
        if (arcRanges.isEmpty()) return null
        val cx = sizePx.width / 2f
        val cy = sizePx.height / 2f
        val dx = pos.x - cx
        val dy = pos.y - cy
        val dist = hypot(dx, dy)
        val minDim = sizePx.minDimension
        // Allow tapping/dragging on the donut ring (and slightly inside/outside for generous touch)
        if (dist < minDim * 0.16f || dist > minDim * 0.52f) return null

        var deg = (atan2(dy, dx) * 180f / PI.toFloat())
        // Normalize relative to -90 top start -> 0..360
        deg = ((deg + 90f) % 360f + 360f) % 360f
        var acc = 0f
        for (arc in arcRanges) {
            if (deg >= acc && deg <= acc + arc.sweepAngleDeg) {
                return arc.stat
            }
            acc += arc.sweepAngleDeg
        }
        return arcRanges.lastOrNull()?.stat
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Non-overlapping Floating Liquid Glass Tooltip Banner positioned cleanly ABOVE the ring
        androidx.compose.animation.AnimatedVisibility(
            visible = selectedArc != null,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f),
            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.96f)
        ) {
            selectedArc?.let { arc ->
                val st = arc.stat
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .lumaLiquidGlass(
                            shape = RoundedCornerShape(16.dp),
                            elevation = 6.dp,
                            tintAlpha = if (luma.isDark) 0.88f else 0.94f,
                            borderWidth = 0.85.dp,
                            isActiveLens = true
                        )
                        .clickable { onDrillDownCategory(st) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(st.category.color)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${st.category.name} · ${formatMoney(st.amount, privacyMask)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val momText = st.momDeltaPct?.let { d ->
                                val arrow = if (d >= 0) "↑" else "↓"
                                "环比 $arrow${String.format(Locale.US, "%.0f", kotlin.math.abs(d))}%"
                            } ?: "本月新增"
                            Text(
                                text = "$momText · 占比 ${String.format(Locale.US, "%.1f", st.sharePct)}% · ${st.txCount}笔",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = luma.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "查看明细 →",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.champagne,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(256.dp)
                .testTag("interactive_donut_chart")
                .pointerInput(arcRanges) {
                    detectTapGestures {
                        if (currentSelectedId != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnSelect(null)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(238.dp)
                    .pointerInput(arcRanges) {
                        detectTapGestures { offset ->
                            val hit = resolveSliceAtOffset(offset, Size(size.width.toFloat(), size.height.toFloat()))
                            val prevId = currentSelectedId
                            if (hit != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val nextId = if (prevId == hit.category.id) null else hit.category.id
                                currentOnSelect(nextId)
                            } else if (prevId != null) {
                                // Tapping center hole or outside ring cleanly springs back to balanced donut
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnSelect(null)
                            }
                        }
                    }
                    .pointerInput(arcRanges) {
                        var lastDragSliceId: String? = null
                        var lastHapticAtMs = 0L
                        detectDragGestures(
                            onDragStart = { start ->
                                val hit = resolveSliceAtOffset(start, Size(size.width.toFloat(), size.height.toFloat()))
                                lastDragSliceId = hit?.category?.id
                                if (hit != null && hit.category.id != currentSelectedId) {
                                    lastHapticAtMs = System.currentTimeMillis()
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelect(hit.category.id)
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val hit = resolveSliceAtOffset(change.position, Size(size.width.toFloat(), size.height.toFloat()))
                                val hitId = hit?.category?.id
                                // Strictly fire ONE physical detent tick only when crossing into a DIFFERENT slice
                                if (hitId != null && hitId != lastDragSliceId) {
                                    lastDragSliceId = hitId
                                    val now = System.currentTimeMillis()
                                    if (now - lastHapticAtMs >= 45L) {
                                        lastHapticAtMs = now
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    if (hitId != currentSelectedId) {
                                        currentOnSelect(hitId)
                                    }
                                }
                            },
                            onDragEnd = { lastDragSliceId = null },
                            onDragCancel = { lastDragSliceId = null }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeBase = size.minDimension * 0.145f
                    val basePad = strokeBase * 1.15f
                    val arcSize = Size(size.width - basePad * 2, size.height - basePad * 2)
                    val baseTopLeft = Offset(basePad, basePad)

                    if (arcRanges.isEmpty()) {
                        drawArc(
                            color = luma.subtleFill,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = baseTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokeBase, cap = StrokeCap.Butt)
                        )
                    } else {
                        arcRanges.forEachIndexed { idx, arc ->
                            val rawSweep = arc.sweepAngleDeg * sweepProgress
                            // Crisp architectural Butt caps prevent tiny slices from bulging into dark ovals at 12 o'clock
                            val gap = if (arcRanges.size > 1) minOf(2.2f, rawSweep * 0.25f) else 0f
                            val sweep = (rawSweep - gap).coerceAtLeast(1.4f)
                            val expand = expansionFractions.getOrElse(idx) { 0f }
                            val isSelected = arc.stat.category.id == selectedCategoryId
                            val dimAlpha = if (selectedCategoryId == null || isSelected) 1f else 0.28f

                            val radialShift = expand * (strokeBase * 0.26f)
                            val midRad = (arc.midAngleDeg * PI / 180.0)
                            val shiftOffset = Offset(
                                x = (cos(midRad) * radialShift).toFloat(),
                                y = (sin(midRad) * radialShift).toFloat()
                            )

                            val strokeW = strokeBase * (1f + expand * 0.22f)
                            drawArc(
                                color = arc.stat.category.color.copy(alpha = dimAlpha),
                                startAngle = arc.startAngleDeg + (gap / 2f),
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = baseTopLeft + shiftOffset,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                            )
                        }
                    }
                }

                // Center Total or Focused Summary
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.widthIn(max = 128.dp)
                ) {
                    Text(
                        text = selectedArc?.stat?.category?.name ?: centerTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = selectedArc?.stat?.category?.color ?: luma.textSecondary,
                        fontWeight = if (selectedArc != null) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (selectedArc != null) {
                            formatMoney(selectedArc.stat.amount, privacyMask)
                        } else centerAmount,
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = luma.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedArc != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${String.format(Locale.US, "%.1f", selectedArc.stat.sharePct)}% · ${selectedArc.stat.txCount}笔",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "点中心还原",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textTertiary
                        )
                    }
                }
            }
        }
    }
}

/**
 * Interactive 6-Month Dual-Series Grouped Bar + Net Savings Trend Curve (Scrubbable Crosshair).
 */
@Composable
fun LumaInteractive6MonthTrendChart(
    points: List<CycleTrendPoint>,
    privacyMask: Boolean,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    var scrubbedIndex by remember(points) { mutableStateOf<Int?>(null) }

    val activePoint = scrubbedIndex?.let { points.getOrNull(it) } ?: points.lastOrNull()

    Column(modifier = modifier.fillMaxWidth()) {
        // Live Scrubbing Tooltip Header
        activePoint?.let { pt ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .lumaLiquidGlass(
                        shape = RoundedCornerShape(14.dp),
                        elevation = 2.dp,
                        tintAlpha = if (luma.isDark) 0.56f else 0.78f,
                        borderWidth = 0.65.dp
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${pt.monthKey} (${pt.label})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = luma.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "入 ${formatMoney(pt.income, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = luma.incomeGreen,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "出 ${formatMoney(pt.netExpense, privacyMask)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = luma.expenseCoral,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        if (points.isNotEmpty()) {
                            val colW = size.width.toFloat() / points.size
                            val idx = (offset.x / colW).toInt().coerceIn(0, points.lastIndex)
                            scrubbedIndex = if (scrubbedIndex == idx) null else idx
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
                .pointerInput(points) {
                    var lastDragIdx: Int? = null
                    var lastHapticAtMs = 0L
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            if (points.isNotEmpty()) {
                                val colW = size.width.toFloat() / points.size
                                val idx = (change.position.x / colW).toInt().coerceIn(0, points.lastIndex)
                                if (idx != lastDragIdx) {
                                    lastDragIdx = idx
                                    scrubbedIndex = idx
                                    val now = System.currentTimeMillis()
                                    if (now - lastHapticAtMs >= 45L) {
                                        lastHapticAtMs = now
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                        },
                        onDragEnd = { lastDragIdx = null },
                        onDragCancel = { lastDragIdx = null }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (points.isEmpty()) return@Canvas
                val w = size.width
                val h = size.height
                val topPad = 14f
                val bottomPad = 24f
                val chartH = (h - topPad - bottomPad).coerceAtLeast(20f)
                val maxVal = points.maxOf { maxOf(it.income, it.netExpense, 100.0) }.toFloat()

                // Horizontal reference hairlines
                listOf(0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                    val y = topPad + chartH * (1f - frac)
                    drawLine(
                        color = luma.hairline,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f
                    )
                }

                val slotW = w / points.size
                val barW = (slotW * 0.24f).coerceIn(10f, 24f)
                val barGap = 4f
                val netCoords = mutableListOf<Offset>()

                points.forEachIndexed { idx, pt ->
                    val centerX = slotW * (idx + 0.5f)
                    val isFocus = scrubbedIndex == idx

                    // Crosshair vertical guide when scrubbed
                    if (isFocus) {
                        drawLine(
                            color = luma.champagne.copy(alpha = 0.55f),
                            start = Offset(centerX, 0f),
                            end = Offset(centerX, h - bottomPad),
                            strokeWidth = 2f
                        )
                    }

                    val incH = ((pt.income.toFloat() / maxVal) * chartH).coerceAtLeast(if (pt.income > 0) 4f else 0f)
                    val expH = ((pt.netExpense.toFloat() / maxVal) * chartH).coerceAtLeast(if (pt.netExpense > 0) 4f else 0f)
                    val alphaMul = if (scrubbedIndex == null || isFocus) 1f else 0.42f

                    // Income bar (left)
                    if (incH > 0f) {
                        drawRoundRect(
                            color = luma.incomeGreen.copy(alpha = 0.85f * alphaMul),
                            topLeft = Offset(centerX - barW - barGap / 2f, topPad + chartH - incH),
                            size = Size(barW, incH),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                    }

                    // Net Expense bar (right)
                    if (expH > 0f) {
                        drawRoundRect(
                            color = luma.expenseCoral.copy(alpha = 0.88f * alphaMul),
                            topLeft = Offset(centerX + barGap / 2f, topPad + chartH - expH),
                            size = Size(barW, expH),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                    }

                    val clampedNet = pt.netSavings.coerceIn(0.0, maxVal.toDouble()).toFloat()
                    val netY = topPad + chartH - (clampedNet / maxVal) * chartH
                    netCoords.add(Offset(centerX, netY))
                }

                // Smooth Net Savings overlay line
                if (netCoords.size >= 2) {
                    val path = Path().apply {
                        moveTo(netCoords.first().x, netCoords.first().y)
                        for (i in 0 until netCoords.lastIndex) {
                            val p0 = netCoords[i]
                            val p1 = netCoords[i + 1]
                            val midX = (p0.x + p1.x) / 2f
                            cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                        }
                    }
                    drawPath(
                        path = path,
                        color = luma.champagne,
                        style = Stroke(width = 4f, cap = StrokeCap.Round)
                    )
                }
                netCoords.forEachIndexed { idx, pt ->
                    val r = if (scrubbedIndex == idx) 7f else 4.5f
                    drawCircle(color = luma.glassSurface, radius = r + 2f, center = pt)
                    drawCircle(color = luma.champagne, radius = r, center = pt)
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            points.forEachIndexed { idx, pt ->
                val isFocus = scrubbedIndex == idx
                Text(
                    text = pt.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFocus) luma.textPrimary else luma.textSecondary,
                    fontWeight = if (isFocus) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Interactive Billing-Cycle Spending Calendar Heatmap (Mon–Sun Grid, 5 Intensity Levels).
 */
@Composable
fun LumaSpendingCalendarHeatmap(
    cells: List<HeatmapDayCell>,
    privacyMask: Boolean,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    var selectedDayMillis by remember(cells) {
        mutableStateOf(cells.firstOrNull { it.isToday }?.dayStartMillis ?: cells.maxByOrNull { it.amount }?.dayStartMillis)
    }

    if (cells.isEmpty()) return

    val leadingBlanks = (cells.first().dayOfWeekMon1 - 1).coerceIn(0, 6)
    val paddedCells: List<HeatmapDayCell?> = List(leadingBlanks) { null } + cells
    val rows = paddedCells.chunked(7)
    val selectedCell = cells.firstOrNull { it.dayStartMillis == selectedDayMillis }

    Column(modifier = modifier.fillMaxWidth()) {
        // Weekday header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { i, wd ->
                Text(
                    text = wd,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (i >= 5) luma.champagne else luma.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        rows.forEach { week ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (col in 0 until 7) {
                    val cell = week.getOrNull(col)
                    if (cell == null) {
                        Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val isSelected = cell.dayStartMillis == selectedDayMillis
                        val fillColor = when (cell.intensityLevel) {
                            0 -> if (luma.isDark) Color(0xFF1F2026) else Color(0xFFECEAE3)
                            1 -> luma.expenseCoral.copy(alpha = 0.22f)
                            2 -> luma.expenseCoral.copy(alpha = 0.44f)
                            3 -> luma.expenseCoral.copy(alpha = 0.70f)
                            else -> luma.expenseCoral
                        }
                        val labelColor = when {
                            cell.intensityLevel >= 3 -> Color.White
                            else -> luma.textPrimary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(fillColor)
                                .then(
                                    when {
                                        isSelected -> Modifier.border(1.5.dp, luma.textPrimary, RoundedCornerShape(10.dp))
                                        cell.isToday -> Modifier.border(1.dp, luma.champagne, RoundedCornerShape(10.dp))
                                        else -> Modifier
                                    }
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedDayMillis = cell.dayStartMillis
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cell.dayOfMonth.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = if (isSelected || cell.isToday) FontWeight.Bold else FontWeight.Medium,
                                color = labelColor
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            selectedCell?.let { sc ->
                Text(
                    text = "${sc.monthNumber}月${sc.dayOfMonth}日：${formatMoney(sc.amount, privacyMask)}（${sc.txCount} 笔）",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("低", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                listOf(0.12f, 0.26f, 0.48f, 0.72f, 1f).forEach { a ->
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(luma.expenseCoral.copy(alpha = a))
                    )
                }
                Text("高", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
            }
        }
    }
}

/**
 * Workday vs. Weekend Daily Spending Habit Comparison Card.
 */
@Composable
fun LumaWeekdayWeekendCard(
    summary: WeekdayWeekendSummary,
    privacyMask: Boolean,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val maxAvg = maxOf(summary.weekdayAvg, summary.weekendAvg, 1.0).toFloat()
    val diffText = summary.weekendVsWeekdayDiffPct?.let { diff ->
        if (diff >= 0) "周末日均高出 ${String.format(Locale.US, "%.0f", diff)}%"
        else "工作日日均高出 ${String.format(Locale.US, "%.0f", kotlin.math.abs(diff))}%"
    } ?: "数据积累中"

    LumaGlassCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("消费节律 · 工作日 vs 周末", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                Spacer(Modifier.height(2.dp))
                Text(diffText, style = MaterialTheme.typography.bodySmall, color = luma.champagne, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(14.dp))

        // Workday bar
        HabitRatioBarRow(
            label = "工作日日均（${summary.weekdayDaysCount}天）",
            amount = summary.weekdayAvg,
            ratio = (summary.weekdayAvg.toFloat() / maxAvg).coerceIn(0f, 1f),
            barColor = luma.sapphire,
            privacyMask = privacyMask
        )
        Spacer(Modifier.height(10.dp))
        // Weekend bar
        HabitRatioBarRow(
            label = "周末日均（${summary.weekendDaysCount}天）",
            amount = summary.weekendAvg,
            ratio = (summary.weekendAvg.toFloat() / maxAvg).coerceIn(0f, 1f),
            barColor = luma.champagne,
            privacyMask = privacyMask
        )
    }
}

@Composable
private fun HabitRatioBarRow(
    label: String,
    amount: Double,
    ratio: Float,
    barColor: Color,
    privacyMask: Boolean
) {
    val luma = LocalLumaColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            Text(
                formatMoney(amount, privacyMask),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(luma.hairline)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .height(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor)
            )
        }
    }
}

/**
 * Spending Spike Anomaly Alert Banner (>= +35% over trailing 3-cycle baseline).
 */
@Composable
fun LumaAnomalyAlertCard(
    anomalies: List<SpendingAnomalyAlert>,
    privacyMask: Boolean,
    onInspectCategory: (SpendingAnomalyAlert) -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val top = anomalies.firstOrNull() ?: return

    Row(
        modifier = modifier
            .fillMaxWidth()
            .lumaLiquidGlass(
                shape = RoundedCornerShape(18.dp),
                elevation = 5.dp,
                tintAlpha = if (luma.isDark) 0.72f else 0.88f,
                borderWidth = 0.85.dp
            )
            .clickable { onInspectCategory(top) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(luma.warningAmber.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(LumaIcons.WarningAmber, contentDescription = null, tint = luma.warningAmber, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "异常消费飙升预警 · ${top.category.name} ↑${String.format(Locale.US, "%.0f", top.spikePct)}%",
                style = MaterialTheme.typography.labelLarge,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "本周期 ${formatMoney(top.currentAmount, privacyMask)}（近3周期均值 ${formatMoney(top.baselineAvg, privacyMask)}）",
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(LumaIcons.ChevronRight, contentDescription = "查看异常分类", tint = luma.textTertiary, modifier = Modifier.size(18.dp))
    }
}
