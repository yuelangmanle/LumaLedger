package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.CategoryStat
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Multi-form expressive chart types available inside StatsScreen's distribution studio.
 */
enum class StatsChartType(
    val label: String,
    val hint: String
) {
    DONUT("环形图", "滑动触摸环面查看占比"),
    PIE_3D("3D立体", "左右滑可360°旋转视角 · 点扇区立体弹起"),
    BAR_3D("立体柱状", "滑动对比各分类 · 弹性柱体跃起"),
    LINE_CURVE("趋势折线", "左右拖动标尺追踪各项峰值"),
    ROSE("玫瑰图", "花瓣半径直观放大高频大头")
}

/**
 * Unified Multi-Chart Studio supporting 5 native Compose Canvas interactive visualizations
 * with dramatic, fluid spring physics and shared floating Liquid Glass drill-down tooltips.
 */
@Composable
fun LumaMultiChartStudio(
    chartType: StatsChartType,
    onSelectChartType: (StatsChartType) -> Unit,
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

    val selectedStat = remember(mergedStats, selectedCategoryId) {
        mergedStats.firstOrNull { it.category.id == selectedCategoryId }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Sleek horizontally scrollable Liquid Glass Chart Type Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatsChartType.entries.forEach { type ->
                val active = type == chartType
                val pillScale by animateFloatAsState(
                    targetValue = if (active) 1.03f else 1f,
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                    label = "chart_type_scale_${type.name}"
                )
                Box(
                    modifier = Modifier
                        .testTag("stats_chart_type_${type.name.lowercase(Locale.ROOT)}")
                        .graphicsLayer {
                            scaleX = pillScale
                            scaleY = pillScale
                        }
                        .minimumInteractiveComponentSize()
                        .lumaTactilePress(onClick = {
                            if (!active) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectChartType(type)
                            }
                        })
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (active) {
                                Brush.linearGradient(
                                    listOf(luma.fabContainer, luma.fabContainer.copy(alpha = 0.88f))
                                )
                            } else {
                                Brush.linearGradient(listOf(luma.subtleFill, luma.subtleFill))
                            }
                        )
                        .border(
                            width = if (active) 0.85.dp else 0.6.dp,
                            color = if (active) luma.champagne.copy(alpha = 0.45f) else luma.glassBorderSubtle,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = type.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) luma.fabContent else luma.textSecondary,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        if (mergedStats.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "当前筛选范围暂无统计数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = luma.textTertiary
                )
            }
            return
        }

        // For non-donut modes, show the shared Liquid Glass Floating Drill-Down Tooltip above the canvas
        if (chartType != StatsChartType.DONUT) {
            AnimatedVisibility(
                visible = selectedStat != null,
                enter = fadeIn(tween(180)) + scaleIn(
                    initialScale = 0.90f,
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
                ),
                exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.95f)
            ) {
                selectedStat?.let { st ->
                    ChartSelectionTooltipBanner(
                        stat = st,
                        privacyMask = privacyMask,
                        onDrillDown = { onDrillDownCategory(st) }
                    )
                }
            }
        }

        // Expressive kinetic morph transition between the 5 chart types
        AnimatedContent(
            targetState = chartType,
            transitionSpec = {
                (fadeIn(tween(240)) + scaleIn(
                    initialScale = 0.88f,
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)
                )) togetherWith (fadeOut(tween(160)) + scaleOut(targetScale = 0.94f))
            },
            label = "stats_chart_studio_morph"
        ) { activeType ->
            when (activeType) {
                StatsChartType.DONUT -> {
                    LumaInteractiveDonutChart(
                        stats = mergedStats,
                        selectedCategoryId = selectedCategoryId,
                        onSelectCategory = onSelectCategory,
                        onDrillDownCategory = onDrillDownCategory,
                        centerTitle = centerTitle,
                        centerAmount = centerAmount,
                        privacyMask = privacyMask
                    )
                }

                StatsChartType.PIE_3D -> {
                    Luma3DExtrudedPieChart(
                        stats = mergedStats,
                        selectedCategoryId = selectedCategoryId,
                        onSelectCategory = onSelectCategory,
                        centerTitle = centerTitle,
                        centerAmount = centerAmount
                    )
                }

                StatsChartType.BAR_3D -> {
                    LumaKinetic3DBarChart(
                        stats = mergedStats,
                        selectedCategoryId = selectedCategoryId,
                        onSelectCategory = onSelectCategory,
                        privacyMask = privacyMask
                    )
                }

                StatsChartType.LINE_CURVE -> {
                    LumaLuminousLineAreaChart(
                        stats = mergedStats,
                        selectedCategoryId = selectedCategoryId,
                        onSelectCategory = onSelectCategory,
                        privacyMask = privacyMask
                    )
                }

                StatsChartType.ROSE -> {
                    LumaNightingaleRoseChart(
                        stats = mergedStats,
                        selectedCategoryId = selectedCategoryId,
                        onSelectCategory = onSelectCategory,
                        centerAmount = centerAmount
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartSelectionTooltipBanner(
    stat: CategoryStat,
    privacyMask: Boolean,
    onDrillDown: () -> Unit
) {
    val luma = LocalLumaColors.current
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
            .clickable(onClick = onDrillDown)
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
                    .background(stat.category.color)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${stat.category.name} · ${formatMoney(stat.amount, privacyMask)}",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val momText = stat.momDeltaPct?.let { d ->
                    val arrow = if (d >= 0) "↑" else "↓"
                    "环比 $arrow${String.format(Locale.US, "%.0f", abs(d))}%"
                } ?: "本周期新增"
                Text(
                    text = "$momText · 占比 ${String.format(Locale.US, "%.1f", stat.sharePct)}% · ${stat.txCount}笔",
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

private data class Pie3DSlice(
    val stat: CategoryStat,
    val startDeg: Float,
    val sweepDeg: Float
)

/**
 * True Pseudo-3D Isometric Extruded Pie Chart with:
 * - Interactive 360° horizontal orbit spin
 * - Dramatic spring entrance tilt + radial sweep unfurl
 * - Painter's-algorithm Z-sorted 3D cylindrical side-wall extrusion + beveled specular sheen
 * - Exaggerated 3D Pop-Out & Z-axis levitation with dynamic soft shadow on slice tap!
 */
@Composable
private fun Luma3DExtrudedPieChart(
    stats: List<CategoryStat>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    centerTitle: String,
    centerAmount: String
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val total = stats.sumOf { it.amount }.coerceAtLeast(0.01)

    // Entrance dramatic radial unfurl + 3D tilt settle
    val unfurlAnim = remember(stats) { Animatable(0f) }
    val tiltBounceAnim = remember { Animatable(0.32f) }
    LaunchedEffect(stats) {
        unfurlAnim.snapTo(0f)
        launch {
            unfurlAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessLow)
            )
        }
        launch {
            tiltBounceAnim.snapTo(0.34f)
            tiltBounceAnim.animateTo(
                targetValue = 0.60f,
                animationSpec = spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMediumLow)
            )
        }
    }

    // Interactive horizontal orbit rotation angle (degrees)
    var orbitOffsetDeg by remember { mutableFloatStateOf(0f) }
    val animatedOrbitDeg by animateFloatAsState(
        targetValue = orbitOffsetDeg,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "pie3d_orbit"
    )

    val slices = remember(stats, total) {
        var cur = -72f
        stats.map { st ->
            val sweep = ((st.amount / total) * 360.0).toFloat().coerceAtLeast(1.8f)
            val s = Pie3DSlice(st, cur, sweep)
            cur += sweep
            s
        }
    }

    // Per-slice exaggerated 3D pop-out & Z-levitation spring
    val popFractions = slices.map { slice ->
        animateFloatAsState(
            targetValue = if (slice.stat.category.id == selectedCategoryId) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.46f, stiffness = Spring.StiffnessMedium),
            label = "pie3d_pop_${slice.stat.category.id}"
        ).value
    }

    val currentSelectedId by rememberUpdatedState(selectedCategoryId)
    val currentOnSelect by rememberUpdatedState(onSelectCategory)
    val currentOrbit by rememberUpdatedState(animatedOrbitDeg)
    val currentTilt by rememberUpdatedState(tiltBounceAnim.value)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
                .testTag("stats_3d_pie_chart")
                .pointerInput(slices) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        orbitOffsetDeg += dragAmount * 0.48f
                    }
                }
                .pointerInput(slices) {
                    detectTapGestures { offset ->
                        val cx = size.width / 2f
                        val cy = size.height * 0.44f
                        val rx = (min(size.width, size.height) * 0.44f)
                        val ry = rx * currentTilt.coerceIn(0.45f, 0.72f)
                        val nx = (offset.x - cx) / rx
                        val ny = (offset.y - cy) / ry
                        val dist = hypot(nx, ny)
                        if (dist > 1.18f) {
                            currentOnSelect(null)
                            return@detectTapGestures
                        }
                        var deg = atan2(ny, nx) * 180f / PI.toFloat()
                        val rel = ((deg - currentOrbit) % 360f + 360f) % 360f
                        val hit = slices.firstOrNull { sl ->
                            val s = ((sl.startDeg % 360f) + 360f) % 360f
                            val e = s + sl.sweepDeg
                            rel in s..e || (rel + 360f) in s..e
                        }
                        if (hit != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val nextId = if (currentSelectedId == hit.stat.category.id) null else hit.stat.category.id
                            currentOnSelect(nextId)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val isDark = luma.isDark
            Canvas(modifier = Modifier.fillMaxSize()) {
                val unfurl = unfurlAnim.value.coerceIn(0.02f, 1.05f)
                val tilt = tiltBounceAnim.value.coerceIn(0.32f, 0.72f)
                val rx = min(size.width * 0.43f, size.height * 0.48f)
                val ry = rx * tilt
                val extrusionH = rx * 0.25f
                val cx = size.width / 2f
                val cy = size.height * 0.45f

                // Ground ambient contact shadow
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = if (isDark) 0.42f else 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy + extrusionH + ry * 0.12f),
                        radius = rx * 1.14f
                    ),
                    topLeft = Offset(cx - rx * 1.12f, cy + extrusionH - ry * 0.82f),
                    size = Size(rx * 2.24f, ry * 1.92f)
                )

                // Painter's algorithm sort: back slices (sin < 0) first, front slices (sin > 0) last!
                val drawOrder = slices.indices.sortedBy { idx ->
                    val sl = slices[idx]
                    val midRad = ((sl.startDeg + sl.sweepDeg / 2f + animatedOrbitDeg) * PI / 180.0).toFloat()
                    sin(midRad) + popFractions[idx] * 0.35f
                }

                // Helper to build a single elliptical sector path
                fun buildWedgePath(
                    centerX: Float,
                    centerY: Float,
                    startDeg: Float,
                    sweepDeg: Float
                ): Path {
                    val p = Path()
                    val steps = max(8, (abs(sweepDeg) / 4f).toInt())
                    p.moveTo(centerX, centerY)
                    for (i in 0..steps) {
                        val a = ((startDeg + sweepDeg * (i.toFloat() / steps)) * PI / 180.0).toFloat()
                        p.lineTo(centerX + rx * cos(a), centerY + ry * sin(a))
                    }
                    p.close()
                    return p
                }

                // Build curved 3D cylindrical outer wall skirt for the front-facing arc portion
                fun drawExtrudedWall(
                    centerX: Float,
                    centerY: Float,
                    startDeg: Float,
                    sweepDeg: Float,
                    baseColor: Color,
                    alphaMul: Float,
                    sliceDepth: Float
                ) {
                    val steps = max(12, (abs(sweepDeg) / 3f).toInt())
                    val stepDeg = sweepDeg / steps
                    for (i in 0 until steps) {
                        val a0 = startDeg + i * stepDeg
                        val a1 = a0 + stepDeg
                        val midRad = ((a0 + a1) * 0.5f * PI / 180.0).toFloat()
                        // Only draw outer cylindrical wall segments facing the viewer (sin > -0.15)
                        if (sin(midRad) < -0.15f) continue
                        val r0 = (a0 * PI / 180.0).toFloat()
                        val r1 = (a1 * PI / 180.0).toFloat()
                        val x0 = centerX + rx * cos(r0)
                        val y0 = centerY + ry * sin(r0)
                        val x1 = centerX + rx * cos(r1)
                        val y1 = centerY + ry * sin(r1)
                        val quad = Path().apply {
                            moveTo(x0, y0)
                            lineTo(x1, y1)
                            lineTo(x1, y1 + sliceDepth)
                            lineTo(x0, y0 + sliceDepth)
                            close()
                        }
                        // Directional studio lighting across curved cylinder wall
                        val shade = (0.58f + 0.28f * cos(midRad - 0.5f)).coerceIn(0.42f, 0.88f)
                        val wallColor = lerp(Color.Black, baseColor, shade).copy(alpha = alphaMul)
                        drawPath(quad, color = wallColor)
                    }

                    // Draw exposed inner cut walls when slice pops out
                    val rStart = (startDeg * PI / 180.0).toFloat()
                    val rEnd = ((startDeg + sweepDeg) * PI / 180.0).toFloat()
                    val innerCutColor = lerp(Color.Black, baseColor, 0.52f).copy(alpha = alphaMul)
                    listOf(rStart, rEnd).forEach { rad ->
                        val ex = centerX + rx * cos(rad)
                        val ey = centerY + ry * sin(rad)
                        val cut = Path().apply {
                            moveTo(centerX, centerY)
                            lineTo(ex, ey)
                            lineTo(ex, ey + sliceDepth)
                            lineTo(centerX, centerY + sliceDepth)
                            close()
                        }
                        drawPath(cut, color = innerCutColor)
                    }
                }

                // Render slices in depth order
                drawOrder.forEach { idx ->
                    val sl = slices[idx]
                    val pop = popFractions[idx]
                    val anySelected = selectedCategoryId != null
                    val alphaMul = if (!anySelected || sl.stat.category.id == selectedCategoryId) 1f else 0.42f
                    val effStart = sl.startDeg * unfurl + animatedOrbitDeg
                    val effSweep = (sl.sweepDeg * unfurl - 1.2f).coerceAtLeast(0.8f)
                    val midRad = ((effStart + effSweep / 2f) * PI / 180.0).toFloat()

                    // Exaggerated radial pop-out + Z-axis levitation when selected!
                    val popRadial = pop * 15.dp.toPx()
                    val levitateZ = pop * 11.dp.toPx()
                    val sx = cx + cos(midRad) * popRadial
                    val sy = cy + sin(midRad) * popRadial * tilt - levitateZ
                    val sliceDepth = extrusionH * (1f + pop * 0.14f)

                    // Extra levitation drop-shadow under a popped-out slice
                    if (pop > 0.04f) {
                        val shadowPath = buildWedgePath(sx, sy + sliceDepth + levitateZ * 0.65f, effStart, effSweep)
                        drawPath(
                            path = shadowPath,
                            color = Color.Black.copy(alpha = 0.22f * pop)
                        )
                    }

                    // 1. 3D Extruded Side Walls
                    drawExtrudedWall(
                        centerX = sx,
                        centerY = sy,
                        startDeg = effStart,
                        sweepDeg = effSweep,
                        baseColor = sl.stat.category.color,
                        alphaMul = alphaMul,
                        sliceDepth = sliceDepth
                    )

                    // 2. Top Glossy Surface with subtle light gradient
                    val topPath = buildWedgePath(sx, sy, effStart, effSweep)
                    val topLight = lerp(sl.stat.category.color, Color.White, if (pop > 0.2f) 0.24f else 0.14f)
                    val topDark = lerp(sl.stat.category.color, Color.Black, 0.10f)
                    drawPath(
                        path = topPath,
                        brush = Brush.linearGradient(
                            colors = listOf(topLight.copy(alpha = alphaMul), topDark.copy(alpha = alphaMul)),
                            start = Offset(sx - rx, sy - ry),
                            end = Offset(sx + rx, sy + ry)
                        )
                    )

                    // 3. Crisp specular rim highlight on top edge
                    drawPath(
                        path = topPath,
                        color = Color.White.copy(alpha = (if (pop > 0.2f) 0.62f else 0.28f) * alphaMul),
                        style = Stroke(width = (if (pop > 0.2f) 1.8.dp else 1.0.dp).toPx())
                    )
                }
            }
        }

        // Compact bottom legend pill showing total & 3D orbit cue
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(luma.subtleFill)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$centerTitle $centerAmount",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "· 左右拖动旋转 3D 视角",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary
            )
        }
    }
}

/**
 * Exaggerated Elastic 3D Bevel Bar Chart:
 * - Staggered bouncy spring launch (`DampingRatioMediumBouncy`)
 * - Tactile horizontal drag scrubbing across pillars with floating amount callouts & 3D glass cap sheen
 */
@Composable
private fun LumaKinetic3DBarChart(
    stats: List<CategoryStat>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    privacyMask: Boolean
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val topStats = remember(stats) { stats.take(7) }
    val maxAmt = remember(topStats) { topStats.maxOfOrNull { it.amount }?.coerceAtLeast(1.0) ?: 1.0 }

    // Staggered dramatic elastic overshoot per bar!
    val barAnims = remember(topStats) { topStats.map { Animatable(0f) } }
    LaunchedEffect(topStats) {
        barAnims.forEachIndexed { idx, anim ->
            launch {
                anim.snapTo(0f)
                delay(idx * 55L)
                anim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.50f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    val scaleFractions = topStats.map { st ->
        animateFloatAsState(
            targetValue = if (st.category.id == selectedCategoryId) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMedium),
            label = "bar_sel_${st.category.id}"
        ).value
    }

    val currentSelected by rememberUpdatedState(selectedCategoryId)
    val currentOnSelect by rememberUpdatedState(onSelectCategory)

    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(214.dp)
                .testTag("stats_3d_bar_chart")
                .pointerInput(topStats) {
                    detectTapGestures { offset ->
                        if (topStats.isEmpty()) return@detectTapGestures
                        val slotW = size.width.toFloat() / topStats.size
                        val idx = (offset.x / slotW).toInt().coerceIn(0, topStats.lastIndex)
                        val hit = topStats[idx]
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnSelect(if (currentSelected == hit.category.id) null else hit.category.id)
                    }
                }
                .pointerInput(topStats) {
                    detectHorizontalDragGestures { change, _ ->
                        if (topStats.isEmpty()) return@detectHorizontalDragGestures
                        val slotW = size.width.toFloat() / topStats.size
                        val idx = (change.position.x / slotW).toInt().coerceIn(0, topStats.lastIndex)
                        val hit = topStats[idx]
                        if (hit.category.id != currentSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnSelect(hit.category.id)
                        }
                    }
                }
        ) {
            val isDark = luma.isDark
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padTop = 26.dp.toPx()
                val padBottom = 14.dp.toPx()
                val usableH = (size.height - padTop - padBottom).coerceAtLeast(40f)
                val baselineY = size.height - padBottom

                // Subtle horizontal studio grid lines
                val gridColor = luma.hairline.copy(alpha = if (isDark) 0.45f else 0.7f)
                for (step in 0..3) {
                    val y = padTop + usableH * (step / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(6.dp.toPx(), y),
                        end = Offset(size.width - 6.dp.toPx(), y),
                        strokeWidth = 0.75.dp.toPx(),
                        pathEffect = if (step < 3) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null
                    )
                }

                val slotW = size.width / topStats.size.coerceAtLeast(1)
                val baseBarW = (slotW * 0.50f).coerceIn(18.dp.toPx(), 42.dp.toPx())
                val bevelW = 6.dp.toPx()

                topStats.forEachIndexed { idx, st ->
                    val progress = barAnims[idx].value.coerceAtLeast(0f)
                    val sel = scaleFractions[idx]
                    val anySel = selectedCategoryId != null
                    val alpha = if (!anySel || st.category.id == selectedCategoryId) 1f else 0.38f

                    val ratio = (st.amount / maxAmt).toFloat().coerceIn(0.06f, 1f)
                    val barH = (usableH * ratio * progress * (1f + sel * 0.05f)).coerceAtMost(usableH + 10.dp.toPx())
                    val barW = baseBarW * (1f + sel * 0.14f)
                    val cx = slotW * (idx + 0.5f)
                    val left = cx - barW / 2f
                    val top = baselineY - barH

                    // Spotlight aura behind active pillar
                    if (sel > 0.05f) {
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(st.category.color.copy(alpha = 0.24f * sel), Color.Transparent)
                            ),
                            topLeft = Offset(left - 7.dp.toPx(), top - 12.dp.toPx()),
                            size = Size(barW + 14.dp.toPx(), barH + 14.dp.toPx()),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                        )
                    }

                    // 3D Right-Side Depth Face (extruded isometric illusion)
                    val sidePath = Path().apply {
                        moveTo(left + barW, top + 4.dp.toPx())
                        lineTo(left + barW + bevelW, top - 3.dp.toPx())
                        lineTo(left + barW + bevelW, baselineY - 4.dp.toPx())
                        lineTo(left + barW, baselineY)
                        close()
                    }
                    drawPath(
                        path = sidePath,
                        color = lerp(st.category.color, Color.Black, 0.34f).copy(alpha = 0.78f * alpha)
                    )

                    // 3D Top Bevel Cap
                    val capPath = Path().apply {
                        moveTo(left + 4.dp.toPx(), top)
                        lineTo(left + 4.dp.toPx() + bevelW, top - 5.dp.toPx())
                        lineTo(left + barW + bevelW, top - 5.dp.toPx())
                        lineTo(left + barW, top)
                        close()
                    }
                    drawPath(
                        path = capPath,
                        color = lerp(st.category.color, Color.White, 0.36f).copy(alpha = 0.90f * alpha)
                    )

                    // Main Glass Pillar Front Body
                    val topColor = lerp(st.category.color, Color.White, 0.16f).copy(alpha = alpha)
                    val bottomColor = lerp(st.category.color, Color.Black, 0.12f).copy(alpha = 0.88f * alpha)
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(topColor, bottomColor)),
                        topLeft = Offset(left, top),
                        size = Size(barW, barH.coerceAtLeast(4f)),
                        cornerRadius = CornerRadius(9.dp.toPx(), 9.dp.toPx())
                    )

                    // Vertical inner specular glass streak
                    drawRoundRect(
                        color = Color.White.copy(alpha = (if (sel > 0.2f) 0.42f else 0.22f) * alpha),
                        topLeft = Offset(left + 3.dp.toPx(), top + 4.dp.toPx()),
                        size = Size(3.dp.toPx(), (barH - 10.dp.toPx()).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                }
            }
        }

        // Crisp Category Labels + Compact Amounts row beneath pillars
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            topStats.forEach { st ->
                val sel = st.category.id == selectedCategoryId
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectCategory(if (sel) null else st.category.id)
                        }
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = st.category.name.take(4),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sel) st.category.color else luma.textPrimary,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (privacyMask) "••" else compactAmount(st.amount),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (sel) luma.textPrimary else luma.textTertiary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Luminous Smooth Cubic-Bezier Area & Trend Line Chart:
 * - Animated left-to-right neon sweep draw-in
 * - Pulsing orbital beacon ring on selected node
 * - Continuous horizontal scrubbing with magnetic crosshair & category node snap
 */
@Composable
private fun LumaLuminousLineAreaChart(
    stats: List<CategoryStat>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    privacyMask: Boolean
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val points = remember(stats) { stats.take(8) }
    val maxAmt = remember(points) { points.maxOfOrNull { it.amount }?.coerceAtLeast(1.0) ?: 1.0 }

    val drawProgress = remember(points) { Animatable(0f) }
    LaunchedEffect(points) {
        drawProgress.snapTo(0f)
        drawProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
        )
    }

    val pulseTransition = rememberInfiniteTransition(label = "line_node_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_alpha"
    )

    val currentSelected by rememberUpdatedState(selectedCategoryId)
    val currentOnSelect by rememberUpdatedState(onSelectCategory)

    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(214.dp)
                .testTag("stats_line_area_chart")
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        if (points.isEmpty()) return@detectTapGestures
                        val padX = 20.dp.toPx()
                        val usableW = (size.width - padX * 2).coerceAtLeast(1f)
                        val idx = if (points.size == 1) 0 else {
                            (((offset.x - padX) / usableW) * (points.size - 1))
                                .toInt()
                                .coerceIn(0, points.lastIndex)
                        }
                        val hit = points[idx]
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnSelect(if (currentSelected == hit.category.id) null else hit.category.id)
                    }
                }
                .pointerInput(points) {
                    detectHorizontalDragGestures { change, _ ->
                        if (points.isEmpty()) return@detectHorizontalDragGestures
                        val padX = 20.dp.toPx()
                        val usableW = (size.width - padX * 2).coerceAtLeast(1f)
                        val idx = if (points.size == 1) 0 else {
                            (((change.position.x - padX) / usableW) * (points.size - 1))
                                .toInt()
                                .coerceIn(0, points.lastIndex)
                        }
                        val hit = points[idx]
                        if (hit.category.id != currentSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnSelect(hit.category.id)
                        }
                    }
                }
        ) {
            val isDark = luma.isDark
            val lineAccent = luma.champagne
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padX = 22.dp.toPx()
                val padTop = 26.dp.toPx()
                val padBottom = 18.dp.toPx()
                val usableW = (size.width - padX * 2).coerceAtLeast(1f)
                val usableH = (size.height - padTop - padBottom).coerceAtLeast(40f)
                val baselineY = size.height - padBottom

                // Studio dashed guide lines
                val gridColor = luma.hairline.copy(alpha = if (isDark) 0.45f else 0.72f)
                for (step in 0..3) {
                    val y = padTop + usableH * (step / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(padX * 0.5f, y),
                        end = Offset(size.width - padX * 0.5f, y),
                        strokeWidth = 0.75.dp.toPx(),
                        pathEffect = if (step < 3) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null
                    )
                }

                val prog = drawProgress.value.coerceIn(0f, 1f)
                val coords = points.mapIndexed { i, st ->
                    val x = if (points.size == 1) size.width / 2f else padX + usableW * (i.toFloat() / (points.size - 1))
                    val targetY = baselineY - (st.amount / maxAmt).toFloat().coerceIn(0.05f, 1f) * usableH
                    val animatedY = baselineY - (baselineY - targetY) * prog
                    Offset(x, animatedY)
                }

                if (coords.size >= 2) {
                    val curvePath = Path().apply {
                        moveTo(coords[0].x, coords[0].y)
                        for (i in 0 until coords.lastIndex) {
                            val p0 = coords[i]
                            val p1 = coords[i + 1]
                            val cx = (p0.x + p1.x) / 2f
                            cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                        }
                    }

                    val fillPath = Path().apply {
                        addPath(curvePath)
                        lineTo(coords.last().x, baselineY)
                        lineTo(coords.first().x, baselineY)
                        close()
                    }

                    // Rich luminous area fill beneath curve
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lineAccent.copy(alpha = if (isDark) 0.34f else 0.26f),
                                lineAccent.copy(alpha = 0.02f)
                            ),
                            startY = padTop,
                            endY = baselineY
                        )
                    )

                    // Outer soft glow behind curve
                    drawPath(
                        path = curvePath,
                        color = lineAccent.copy(alpha = 0.24f),
                        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    // Crisp main Bezier curve
                    drawPath(
                        path = curvePath,
                        brush = Brush.horizontalGradient(
                            colors = points.map { it.category.color }
                        ),
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Vertical magnetic crosshair + pulsing beacon + crisp category dots
                coords.forEachIndexed { idx, pt ->
                    val st = points[idx]
                    val isSel = st.category.id == selectedCategoryId
                    if (isSel) {
                        drawLine(
                            color = st.category.color.copy(alpha = 0.45f),
                            start = Offset(pt.x, padTop * 0.5f),
                            end = Offset(pt.x, baselineY),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        )
                        drawCircle(
                            color = st.category.color.copy(alpha = pulseAlpha),
                            radius = 9.dp.toPx() * pulseScale,
                            center = pt
                        )
                    }
                    drawCircle(
                        color = if (isDark) Color(0xFF101521) else Color.White,
                        radius = (if (isSel) 7.5.dp else 5.2.dp).toPx(),
                        center = pt
                    )
                    drawCircle(
                        color = st.category.color,
                        radius = (if (isSel) 5.2.dp else 3.4.dp).toPx(),
                        center = pt
                    )
                }
            }
        }

        // Bottom X-axis labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            points.forEach { st ->
                val sel = st.category.id == selectedCategoryId
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectCategory(if (sel) null else st.category.id)
                        }
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = st.category.name.take(3),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sel) st.category.color else luma.textPrimary,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (privacyMask) "••" else compactAmount(st.amount),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (sel) luma.textPrimary else luma.textTertiary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Dramatic Nightingale / Coxcomb Polar Rose Chart:
 * - Equal angular petals whose radii scale dramatically with spending (`sqrt` perceptual area scaling)
 * - Staggered blooming flower spring animation with bouncy overshoot
 * - Direct polar tap & continuous drag scrubbing with glowing active petal pop-out!
 */
@Composable
private fun LumaNightingaleRoseChart(
    stats: List<CategoryStat>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    centerAmount: String
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val petals = remember(stats) { stats.take(9) }
    val maxAmt = remember(petals) { petals.maxOfOrNull { it.amount }?.coerceAtLeast(1.0) ?: 1.0 }

    // Staggered flower-bloom spring animation!
    val bloomAnims = remember(petals) { petals.map { Animatable(0f) } }
    LaunchedEffect(petals) {
        bloomAnims.forEachIndexed { idx, anim ->
            launch {
                anim.snapTo(0f)
                delay(idx * 48L)
                anim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMediumLow)
                )
            }
        }
    }

    val popFractions = petals.map { st ->
        animateFloatAsState(
            targetValue = if (st.category.id == selectedCategoryId) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMedium),
            label = "rose_pop_${st.category.id}"
        ).value
    }

    val currentSelected by rememberUpdatedState(selectedCategoryId)
    val currentOnSelect by rememberUpdatedState(onSelectCategory)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(256.dp)
            .testTag("stats_nightingale_rose_chart")
            .pointerInput(petals) {
                detectTapGestures { offset ->
                    if (petals.isEmpty()) return@detectTapGestures
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val dist = hypot(offset.x - cx, offset.y - cy)
                    val minDim = min(size.width, size.height).toFloat()
                    if (dist < minDim * 0.10f) {
                        currentOnSelect(null)
                        return@detectTapGestures
                    }
                    var deg = atan2(offset.y - cy, offset.x - cx) * 180f / PI.toFloat()
                    deg = ((deg + 90f) % 360f + 360f) % 360f
                    val step = 360f / petals.size
                    val idx = (deg / step).toInt().coerceIn(0, petals.lastIndex)
                    val hit = petals[idx]
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnSelect(if (currentSelected == hit.category.id) null else hit.category.id)
                }
            }
            .pointerInput(petals) {
                detectDragGestures { change, _ ->
                    if (petals.isEmpty()) return@detectDragGestures
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    var deg = atan2(change.position.y - cy, change.position.x - cx) * 180f / PI.toFloat()
                    deg = ((deg + 90f) % 360f + 360f) % 360f
                    val step = 360f / petals.size
                    val idx = (deg / step).toInt().coerceIn(0, petals.lastIndex)
                    val hit = petals[idx]
                    if (hit.category.id != currentSelected) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnSelect(hit.category.id)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val isDark = luma.isDark
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val maxR = size.minDimension * 0.44f
            val innerR = size.minDimension * 0.13f

            // Concentric polar radar rings
            val ringColor = luma.hairline.copy(alpha = if (isDark) 0.40f else 0.70f)
            for (ring in 1..4) {
                val r = innerR + (maxR - innerR) * (ring / 4f)
                drawCircle(
                    color = ringColor,
                    radius = r,
                    center = Offset(cx, cy),
                    style = Stroke(
                        width = 0.75.dp.toPx(),
                        pathEffect = if (ring < 4) PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) else null
                    )
                )
            }

            val stepDeg = 360f / petals.size.coerceAtLeast(1)
            val gapDeg = if (petals.size > 1) 3.2f else 0f

            petals.forEachIndexed { idx, st ->
                val bloom = bloomAnims[idx].value.coerceAtLeast(0f)
                val pop = popFractions[idx]
                val anySel = selectedCategoryId != null
                val alpha = if (!anySel || st.category.id == selectedCategoryId) 1f else 0.34f

                val normRatio = sqrt((st.amount / maxAmt).toFloat().coerceIn(0.05f, 1f))
                val petalOuterR = innerR + (maxR - innerR) * (0.20f + 0.80f * normRatio) * bloom + pop * 9.dp.toPx()

                val startDeg = -90f + idx * stepDeg + gapDeg / 2f
                val sweepDeg = (stepDeg - gapDeg).coerceAtLeast(2f)
                val midRad = ((startDeg + sweepDeg / 2f) * PI / 180.0).toFloat()
                val shiftX = cos(midRad) * pop * 7.dp.toPx()
                val shiftY = sin(midRad) * pop * 7.dp.toPx()
                val pcx = cx + shiftX
                val pcy = cy + shiftY

                val petalPath = Path().apply {
                    arcTo(
                        rect = Rect(pcx - petalOuterR, pcy - petalOuterR, pcx + petalOuterR, pcy + petalOuterR),
                        startAngleDegrees = startDeg,
                        sweepAngleDegrees = sweepDeg,
                        forceMoveTo = true
                    )
                    arcTo(
                        rect = Rect(pcx - innerR, pcy - innerR, pcx + innerR, pcy + innerR),
                        startAngleDegrees = startDeg + sweepDeg,
                        sweepAngleDegrees = -sweepDeg,
                        forceMoveTo = false
                    )
                    close()
                }

                // Luminous radial petal gradient (rich rim, glassy soft inner)
                drawPath(
                    path = petalPath,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            st.category.color.copy(alpha = 0.56f * alpha),
                            lerp(st.category.color, Color.White, 0.12f).copy(alpha = 0.94f * alpha)
                        ),
                        center = Offset(pcx, pcy),
                        radius = petalOuterR.coerceAtLeast(10f)
                    )
                )

                // Specular petal border
                drawPath(
                    path = petalPath,
                    color = if (pop > 0.2f) Color.White.copy(alpha = 0.82f)
                    else Color.White.copy(alpha = 0.34f * alpha),
                    style = Stroke(width = (if (pop > 0.2f) 1.8.dp else 0.9.dp).toPx())
                )
            }

            // Frosted center jewel core
            drawCircle(
                color = if (isDark) Color(0xFF121826) else Color.White.copy(alpha = 0.92f),
                radius = innerR - 1.dp.toPx(),
                center = Offset(cx, cy)
            )
            drawCircle(
                color = luma.champagne.copy(alpha = 0.35f),
                radius = innerR - 1.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        // Center micro total indicator
        val activePetal = petals.firstOrNull { it.category.id == selectedCategoryId }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = activePetal?.category?.name?.take(4) ?: "总计",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = activePetal?.category?.color ?: luma.textSecondary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = activePetal?.let { "${String.format(Locale.US, "%.0f", it.sharePct)}%" }
                    ?: centerAmount.take(7),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = luma.textPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

private fun compactAmount(v: Double): String = when {
    v >= 10_000.0 -> String.format(Locale.US, "%.1fw", v / 10_000.0)
    v >= 1_000.0 -> String.format(Locale.US, "%.1fk", v / 1_000.0)
    v >= 100.0 -> String.format(Locale.US, "%.0f", v)
    else -> String.format(Locale.US, "%.1f", v)
}
