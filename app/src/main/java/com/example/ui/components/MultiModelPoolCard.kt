package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.ai.CloudModelPoolConfig
import com.example.ai.CloudModelPoolScheduler
import com.example.ai.CloudPoolStrategy
import com.example.data.UserPreferencesState
import com.example.ui.theme.LocalLumaColors
import kotlin.math.abs

/**
 * Pure deterministic reorder physics shared between live drag preview and drop commit
 * so unselected cards part by the exact multi-select group span with zero jump on drop.
 */
object ModelPoolDragPhysics {
    fun resolveActiveGroup(
        routes: List<String>,
        originRouteId: String,
        selectedRoutes: Set<String>
    ): List<String> = if (originRouteId in selectedRoutes && selectedRoutes.size >= 2) {
        routes.filter { it in selectedRoutes }
    } else {
        listOf(originRouteId)
    }

    fun computePreviewOrder(
        routes: List<String>,
        originRouteId: String,
        selectedRoutes: Set<String>,
        originIndex: Int,
        targetSlotIndex: Int
    ): List<String> {
        if (routes.size < 2 || originRouteId !in routes) return routes
        val groupIds = resolveActiveGroup(routes, originRouteId, selectedRoutes)
        val groupSet = groupIds.toSet()
        val remaining = routes.filterNot { it in groupSet }.toMutableList()
        val clampedTarget = targetSlotIndex.coerceIn(0, routes.lastIndex)
        val targetRouteAtSlot = routes.getOrNull(clampedTarget)
        val insertIdx = when {
            clampedTarget >= routes.lastIndex -> remaining.size
            clampedTarget <= 0 -> 0
            targetRouteAtSlot != null && targetRouteAtSlot !in groupSet -> {
                val baseIdx = remaining.indexOf(targetRouteAtSlot).coerceAtLeast(0)
                if (clampedTarget > originIndex) (baseIdx + 1).coerceAtMost(remaining.size) else baseIdx
            }
            else -> clampedTarget.coerceIn(0, remaining.size)
        }
        remaining.addAll(insertIdx.coerceIn(0, remaining.size), groupIds)
        return remaining
    }
}

/**
 * High-craft Multi-Model Failover & Weighted Round-Robin Pool Card featuring:
 * 1. Crisp Multimodal (`视觉多模态`) vs Pure-Text (`纯文本`) capability badges with 1-tap override & strict vision skip notice.
 * 2. Per-model consecutive-use quota stepper (`连用 N 次切下一个`) for weighted round-robin quota balancing.
 * 3. Silky Spring-animated Long-Press Drag-to-Reorder AND Multi-Select Group Drag-to-Reorder.
 */
@Composable
fun MultiModelPoolCard(
    prefs: UserPreferencesState,
    onUpdateCloudModelPool: (CloudModelPoolConfig) -> Unit,
    onOpenAddPicker: () -> Unit,
    onApplyPoolToAllScenarios: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val pool = prefs.cloudModelPool
    val routes = pool.routeIds

    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedRoutes by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Drag state (supports both single-item long-press drag and multi-selected group drag)
    var draggingRouteId by remember { mutableStateOf<String?>(null) }
    var dragOriginIndex by remember { mutableIntStateOf(-1) }
    var dragTargetIndex by remember { mutableIntStateOf(-1) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    val itemHeightsPx = remember { mutableStateMapOf<String, Float>() }
    val itemTopYPx = remember { mutableStateMapOf<String, Float>() }
    val spacingPx = with(density) { 8.dp.toPx() }

    // Keep selection clean if routes are deleted externally
    LaunchedEffect(routes) {
        val valid = routes.toSet()
        if (selectedRoutes.any { it !in valid }) {
            selectedRoutes = selectedRoutes.intersect(valid)
        }
        if (routes.size < 2) {
            multiSelectMode = false
            selectedRoutes = emptySet()
        }
    }

    val visionCount = remember(routes, pool.visionOverrides, prefs.apiProfiles) {
        routes.count { rId ->
            val p = CloudModelPoolScheduler.resolveRouteToProfile(rId, prefs.apiProfiles, pool)
            pool.isVisionFor(rId, p)
        }
    }
    val textOnlyCount = (routes.size - visionCount).coerceAtLeast(0)

    fun commitReorder(originRouteId: String, targetIdx: Int) {
        val next = ModelPoolDragPhysics.computePreviewOrder(
            routes = routes,
            originRouteId = originRouteId,
            selectedRoutes = selectedRoutes,
            originIndex = dragOriginIndex,
            targetSlotIndex = targetIdx
        )
        if (next != routes) {
            onUpdateCloudModelPool(pool.copy(routeIds = next))
        }
    }

    fun moveSelectedToBoundary(toTop: Boolean) {
        if (selectedRoutes.isEmpty() || routes.size < 2) return
        val chosen = routes.filter { it in selectedRoutes }
        val rest = routes.filterNot { it in selectedRoutes }
        val next = if (toTop) chosen + rest else rest + chosen
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onUpdateCloudModelPool(pool.copy(routeIds = next))
    }

    LumaGlassCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "云端多模型轮询 / 故障顺延池",
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "支持多模态自动过滤、单模型连用次数配额，以及长按/多选整组丝滑拖动排序。",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Switch(
                checked = pool.enabled,
                onCheckedChange = { enabled ->
                    onUpdateCloudModelPool(pool.copy(enabled = enabled))
                },
                modifier = Modifier.testTag("switch_cloud_model_pool_enabled")
            )
        }

        Spacer(Modifier.height(10.dp))
        LumaSegmentedControl(
            items = CloudPoolStrategy.entries.map { it.label },
            selectedIndex = CloudPoolStrategy.entries.indexOf(pool.strategy).coerceAtLeast(0),
            onSelect = { idx ->
                val next = CloudPoolStrategy.entries.getOrElse(idx) { CloudPoolStrategy.FAILOVER }
                onUpdateCloudModelPool(pool.copy(strategy = next))
            }
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = pool.strategy.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = luma.champagne
        )

        // Vision vs Text-Only capability summary + Multi-Select drag mode toggle
        if (routes.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(luma.subtleFill)
                    .border(0.6.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "多模态 $visionCount 个 · 纯文本 $textOnlyCount 个",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (textOnlyCount > 0) {
                            "视觉识图时自动跳过纯文本模型 · 点击标签可手动校准"
                        } else {
                            "池内模型均支持视觉多模态识图"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (visionCount > 0) luma.incomeGreen else luma.warningAmber
                    )
                }
                if (routes.size >= 2) {
                    val activeMulti = multiSelectMode || selectedRoutes.isNotEmpty()
                    Box(
                        modifier = Modifier
                            .testTag("btn_toggle_pool_multi_select")
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (activeMulti) luma.fabContainer else luma.glassSurface)
                            .border(
                                0.7.dp,
                                if (activeMulti) Color.Transparent else luma.glassBorderSubtle,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (activeMulti) {
                                    multiSelectMode = false
                                    selectedRoutes = emptySet()
                                } else {
                                    multiSelectMode = true
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (activeMulti) "完成多选" else "多选拖动",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activeMulti) luma.fabContent else luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Animated Multi-Select Group Action Toolbar
        AnimatedVisibility(
            visible = multiSelectMode || selectedRoutes.isNotEmpty(),
            enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
            exit = shrinkVertically(spring(stiffness = Spring.StiffnessMedium)) + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(luma.champagne.copy(alpha = 0.14f))
                    .border(0.8.dp, luma.champagne.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedRoutes.isEmpty()) {
                        "点击左侧圆圈勾选多个模型，按住抓手整组拖动"
                    } else {
                        "已选 ${selectedRoutes.size} 项 · 长按选中项整组拖动"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                )
                if (selectedRoutes.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(luma.glassSurface)
                                .clickable { moveSelectedToBoundary(toTop = true) }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text("置顶", style = MaterialTheme.typography.labelSmall, color = luma.textPrimary, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(luma.glassSurface)
                                .clickable { moveSelectedToBoundary(toTop = false) }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text("置底", style = MaterialTheme.typography.labelSmall, color = luma.textPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        if (routes.isEmpty()) {
            Text(
                text = "池内暂无候选模型。点击下方按钮，可从不同服务商自由挑选多个模型组成高可用队列。",
                style = MaterialTheme.typography.bodySmall,
                color = luma.textTertiary
            )
        } else {
            val activeDragGroupIds = remember(routes, draggingRouteId, selectedRoutes) {
                val origin = draggingRouteId
                if (origin == null) emptyList()
                else ModelPoolDragPhysics.resolveActiveGroup(routes, origin, selectedRoutes)
            }
            val activeGroupDragCount = activeDragGroupIds.size.coerceAtLeast(1)
            val previewOrder = remember(routes, draggingRouteId, selectedRoutes, dragOriginIndex, dragTargetIndex) {
                val origin = draggingRouteId
                if (origin == null || dragOriginIndex < 0 || dragTargetIndex < 0) routes
                else ModelPoolDragPhysics.computePreviewOrder(
                    routes = routes,
                    originRouteId = origin,
                    selectedRoutes = selectedRoutes,
                    originIndex = dragOriginIndex,
                    targetSlotIndex = dragTargetIndex
                )
            }
            val cardShape = remember { RoundedCornerShape(15.dp) }
            // Strictly opaque blended surfaces eliminate RenderNode shadow bleed-through rectangles on drag & release
            val opaqueRestBg = if (luma.isDark) Color(0xFF1A2233) else Color(0xFFF3F6FA)
            val opaqueSelectedBg = lerp(opaqueRestBg, luma.champagne, if (luma.isDark) 0.16f else 0.12f)
            val opaqueDraggingBg = if (luma.isDark) Color(0xFF232E45) else Color(0xFFFFFFFF)
            val opaqueCompanionBg = lerp(opaqueDraggingBg, luma.champagne, if (luma.isDark) 0.12f else 0.08f)
            val deckPeekStepPx = with(density) { 10.dp.toPx() }
            val fallbackRowHeightPx = with(density) { 78.dp.toPx() }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                routes.forEachIndexed { idx, rId ->
                    key(rId) {
                        val info = resolveRouteDisplayInfo(rId, prefs)
                        val resolvedProfile = CloudModelPoolScheduler.resolveRouteToProfile(rId, prefs.apiProfiles, pool)
                        val isVision = pool.isVisionFor(rId, resolvedProfile)
                        val usesQuota = pool.usesFor(rId)
                        val isSelected = rId in selectedRoutes
                        val isDraggingThis = draggingRouteId == rId
                        val isCompanionSelected = draggingRouteId != null &&
                            !isDraggingThis &&
                            activeGroupDragCount >= 2 &&
                            rId in activeDragGroupIds

                        val avgRowStepPx = (itemHeightsPx[rId] ?: fallbackRowHeightPx) + spacingPx
                        val anchorRank = if (isCompanionSelected) activeDragGroupIds.indexOf(draggingRouteId) else 0
                        val ownRank = if (isCompanionSelected) activeDragGroupIds.indexOf(rId) else 0
                        val relRank = if (isCompanionSelected) (ownRank - anchorRank) else 0
                        val rankDist = abs(relRank)

                        // Compute exact target Y displacement:
                        // - Companion selected cards magnetically glide onto the dragged card as a fanned physical deck!
                        // - Non-selected cards smoothly part by the exact multi-slot group span from previewOrder!
                        val targetShiftPx = when {
                            isDraggingThis -> 0f
                            isCompanionSelected -> {
                                val anchorOriginY = itemTopYPx[draggingRouteId] ?: (dragOriginIndex * avgRowStepPx)
                                val ownOriginY = itemTopYPx[rId] ?: (idx * avgRowStepPx)
                                val deckPeekY = relRank.coerceIn(-3, 3) * deckPeekStepPx
                                (anchorOriginY + dragDeltaY + deckPeekY) - ownOriginY
                            }
                            draggingRouteId != null && dragOriginIndex >= 0 && dragTargetIndex >= 0 -> {
                                val targetIdx = previewOrder.indexOf(rId)
                                if (targetIdx >= 0) (targetIdx - idx) * avgRowStepPx else 0f
                            }
                            else -> 0f
                        }

                        // Staggered spring stiffness for companion cards creates organic card-stack follow-through
                        val shiftStiffness = if (isCompanionSelected) {
                            (540f - rankDist * 80f).coerceAtLeast(280f)
                        } else {
                            480f
                        }
                        val animatedShiftY by animateFloatAsState(
                            targetValue = targetShiftPx,
                            animationSpec = spring(
                                dampingRatio = if (isCompanionSelected) 0.78f else 0.80f,
                                stiffness = shiftStiffness
                            ),
                            label = "pool_row_shift_$rId"
                        )
                        val animatedScale by animateFloatAsState(
                            targetValue = when {
                                isDraggingThis -> 1.032f
                                isCompanionSelected -> (1.005f - rankDist * 0.025f).coerceAtLeast(0.92f)
                                else -> 1f
                            },
                            animationSpec = spring(
                                dampingRatio = 0.74f,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "pool_row_scale_$rId"
                        )
                        val animatedRotation by animateFloatAsState(
                            targetValue = if (isCompanionSelected) {
                                (relRank.coerceIn(-2, 2) * 1.15f)
                            } else 0f,
                            animationSpec = spring(
                                dampingRatio = 0.75f,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "pool_row_rot_$rId"
                        )
                        val animatedElevationPx by animateFloatAsState(
                            targetValue = with(density) {
                                when {
                                    isDraggingThis -> 12.dp.toPx()
                                    isCompanionSelected -> (6.dp.toPx() - rankDist * 1.2.dp.toPx()).coerceAtLeast(2.dp.toPx())
                                    else -> 0f
                                }
                            },
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "pool_row_elev_$rId"
                        )
                        val borderColor by animateColorAsState(
                            targetValue = when {
                                isDraggingThis -> luma.champagne
                                isCompanionSelected -> luma.champagne.copy(alpha = 0.88f)
                                isSelected -> luma.champagne.copy(alpha = 0.75f)
                                else -> luma.glassBorderSubtle
                            },
                            label = "pool_row_border_$rId"
                        )
                        val bgColor by animateColorAsState(
                            targetValue = when {
                                isDraggingThis -> opaqueDraggingBg
                                isCompanionSelected -> opaqueCompanionBg
                                isSelected -> opaqueSelectedBg
                                else -> opaqueRestBg
                            },
                            label = "pool_row_bg_$rId"
                        )

                        fun startDragSession() {
                            draggingRouteId = rId
                            dragOriginIndex = idx
                            dragTargetIndex = idx
                            dragDeltaY = 0f
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }

                        fun updateDragBy(dy: Float) {
                            dragDeltaY += dy
                            val stepPx = (itemHeightsPx[rId] ?: fallbackRowHeightPx) + spacingPx
                            val deltaSlots = (dragDeltaY / stepPx.coerceAtLeast(48f)).let { ratio ->
                                if (ratio >= 0f) (ratio + 0.42f).toInt() else (ratio - 0.42f).toInt()
                            }
                            val nextTarget = (dragOriginIndex + deltaSlots).coerceIn(0, routes.lastIndex)
                            if (nextTarget != dragTargetIndex) {
                                dragTargetIndex = nextTarget
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }

                        fun finishDragSession(commit: Boolean) {
                            val origin = draggingRouteId
                            val target = dragTargetIndex
                            draggingRouteId = null
                            dragOriginIndex = -1
                            dragTargetIndex = -1
                            dragDeltaY = 0f
                            if (commit && origin != null && target >= 0) {
                                commitReorder(origin, target)
                            }
                        }

                        val cardZIndex = when {
                            isDraggingThis -> 30f
                            isCompanionSelected -> (28f - rankDist.toFloat()).coerceAtLeast(10f)
                            else -> 0f
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(cardZIndex)
                                .onGloballyPositioned { coords ->
                                    itemHeightsPx[rId] = coords.size.height.toFloat()
                                    if (draggingRouteId == null) {
                                        itemTopYPx[rId] = coords.positionInParent().y
                                    }
                                }
                                .graphicsLayer {
                                    translationY = if (isDraggingThis) dragDeltaY else animatedShiftY
                                    scaleX = animatedScale
                                    scaleY = animatedScale
                                    rotationZ = animatedRotation
                                    // Elevation only rendered when cleanly > 0.5px on an opaque clipped layer -> zero inner rectangle!
                                    shadowElevation = if (animatedElevationPx > 0.5f) animatedElevationPx else 0f
                                    shape = cardShape
                                    clip = true
                                    ambientShadowColor = luma.champagne.copy(alpha = 0.28f)
                                    spotShadowColor = luma.champagne.copy(alpha = 0.36f)
                                }
                                .background(bgColor, cardShape)
                                .border(
                                    width = if (isDraggingThis || isSelected) 1.15.dp else 0.65.dp,
                                    color = borderColor,
                                    shape = cardShape
                                )
                                .pointerInput(routes, selectedRoutes) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { startDragSession() },
                                        onDragEnd = { finishDragSession(commit = true) },
                                        onDragCancel = { finishDragSession(commit = false) },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            updateDragBy(dragAmount.y)
                                        }
                                    )
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                .testTag("pool_item_card_$idx")
                        ) {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Index circle OR Multi-select checkbox (tap anytime to toggle selection!)
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isSelected -> luma.champagne
                                                multiSelectMode -> luma.glassSurface
                                                else -> luma.champagne.copy(alpha = 0.18f)
                                            }
                                        )
                                        .border(
                                            width = if (multiSelectMode && !isSelected) 1.dp else 0.dp,
                                            color = if (multiSelectMode && !isSelected) luma.champagne.copy(alpha = 0.55f) else Color.Transparent,
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedRoutes = if (isSelected) selectedRoutes - rId else selectedRoutes + rId
                                            if (selectedRoutes.isNotEmpty()) multiSelectMode = true
                                        }
                                        .testTag("pool_item_select_$idx"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "已选中",
                                            tint = Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.champagne,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                // Model name + Provider + Stacked group drag pill when dragging multiple
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = info.modelLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = luma.textPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isDraggingThis && activeGroupDragCount >= 2) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(luma.fabContainer)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = "整组 $activeGroupDragCount 项",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = luma.fabContent,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = info.providerTag,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Immediate tactile drag handle (no long-press wait needed on the handle!)
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (isDraggingThis) luma.champagne.copy(alpha = 0.22f) else luma.glassSurface)
                                        .pointerInput(routes, selectedRoutes) {
                                            detectDragGestures(
                                                onDragStart = { startDragSession() },
                                                onDragEnd = { finishDragSession(commit = true) },
                                                onDragCancel = { finishDragSession(commit = false) },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    updateDragBy(dragAmount.y)
                                                }
                                            )
                                        }
                                        .testTag("pool_item_drag_handle_$idx"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val gripTint = if (isDraggingThis) luma.champagne else luma.textSecondary
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(13.dp)
                                                .height(1.8.dp)
                                                .clip(CircleShape)
                                                .background(gripTint)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .width(13.dp)
                                                .height(1.8.dp)
                                                .clip(CircleShape)
                                                .background(gripTint)
                                        )
                                    }
                                }

                                // Remove button
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedRoutes = selectedRoutes - rId
                                            onUpdateCloudModelPool(
                                                pool.copy(
                                                    routeIds = pool.routeIds - rId,
                                                    usesPerRoute = pool.usesPerRoute - rId,
                                                    visionOverrides = pool.visionOverrides - rId
                                                )
                                            )
                                        }
                                        .testTag("pool_item_remove_$idx"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "移出模型池",
                                        tint = luma.expenseCoral,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }

                            // Row 2: Multimodal / Text-Only Badge (tappable to calibrate) + Per-Model Rotation Quota ("用 N 次切换")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 34.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Multimodal / Pure-Text Badge
                                val badgeAccent = if (isVision) luma.incomeGreen else luma.textTertiary
                                Box(
                                    modifier = Modifier
                                        .testTag("pool_item_modality_badge_$idx")
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isVision) luma.incomeGreen.copy(alpha = 0.14f)
                                            else luma.glassSurface
                                        )
                                        .border(
                                            0.65.dp,
                                            if (isVision) luma.incomeGreen.copy(alpha = 0.42f) else luma.glassBorderSubtle,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val nextOverrides = pool.visionOverrides + (rId to !isVision)
                                            onUpdateCloudModelPool(pool.copy(visionOverrides = nextOverrides))
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (isVision) "✦ 视觉多模态" else "Aa 纯文本",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = badgeAccent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                // Per-Model Consecutive Uses Quota Stepper ("连用 N 次切下一个")
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(luma.glassSurface)
                                        .border(0.6.dp, luma.glassBorderSubtle, RoundedCornerShape(9.dp))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = usesQuota > 1) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val nextVal = (usesQuota - 1).coerceAtLeast(1)
                                                val nextMap = if (nextVal <= 1) pool.usesPerRoute - rId else pool.usesPerRoute + (rId to nextVal)
                                                onUpdateCloudModelPool(pool.copy(usesPerRoute = nextMap))
                                            }
                                            .testTag("pool_item_uses_minus_$idx"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(9.dp)
                                                .height(1.8.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (usesQuota > 1) luma.textPrimary
                                                    else luma.textTertiary.copy(alpha = 0.35f)
                                                )
                                        )
                                    }
                                    Text(
                                        text = "用 ${usesQuota} 次切换",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (usesQuota > 1) luma.champagne else luma.textSecondary,
                                        fontWeight = if (usesQuota > 1) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier
                                            .clickable {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val presets = listOf(1, 2, 3, 5, 10)
                                                val nextVal = presets.firstOrNull { it > usesQuota } ?: 1
                                                val nextMap = if (nextVal <= 1) pool.usesPerRoute - rId else pool.usesPerRoute + (rId to nextVal)
                                                onUpdateCloudModelPool(pool.copy(usesPerRoute = nextMap))
                                            }
                                            .padding(horizontal = 3.dp)
                                            .testTag("pool_item_uses_label_$idx")
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = usesQuota < 20) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val nextVal = (usesQuota + 1).coerceAtMost(20)
                                                onUpdateCloudModelPool(pool.copy(usesPerRoute = pool.usesPerRoute + (rId to nextVal)))
                                            }
                                            .testTag("pool_item_uses_plus_$idx"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = "增加连用次数",
                                            tint = if (usesQuota < 20) luma.textPrimary else luma.textTertiary.copy(alpha = 0.35f),
                                            modifier = Modifier.size(13.dp)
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

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LumaFrostedButton(
                text = "添加模型到池",
                icon = Icons.Rounded.Add,
                horizontalPadding = 8.dp,
                onClick = onOpenAddPicker,
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_add_model_to_cloud_pool")
            )
            if (routes.isNotEmpty()) {
                LumaPrimaryButton(
                    text = "全场景启用池",
                    onClick = onApplyPoolToAllScenarios,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_apply_pool_all_scenarios")
                )
            }
        }
    }
}
