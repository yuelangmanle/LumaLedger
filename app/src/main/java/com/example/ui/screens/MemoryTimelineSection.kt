package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.data.TransactionEntity
import com.example.domain.MemoryFilterCriteria
import com.example.domain.MemoryMoodPreset
import com.example.domain.MemoryPosterRenderer
import com.example.domain.MemoryPosterTheme
import com.example.domain.MemoryTimelineEngine
import com.example.domain.MemoryTimelineEntry
import com.example.domain.MonthlyMemoryPosterData
import com.example.media.MediaKind
import com.example.media.MediaThumbnailCache
import com.example.media.MediaVaultManager
import com.example.media.TransactionMediaAttachment
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.MediaLightboxViewer
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Full-featured "拾光手账流" experience embedded cleanly inside the primary Ledger tab
 * via a zero-clutter top glass switch:
 * - Chronological Scrapbook Timeline Feed + 3-Column Visual Photo Wall
 * - Full-text search across essays, notes, categories & tags
 * - Mood stamp filtering + Media kind filtering (Photo / Live / Video / Audio)
 * - Monthly Living & Finance Commemorative Poster generator (Obsidian Gold / Warm Parchment)
 */
@Composable
fun MemoryTimelineContent(
    state: FinanceDashboardState,
    mediaVaultManager: MediaVaultManager?,
    onOpenTransactionDetail: (TransactionEntity) -> Unit,
    onCreateMemoryTx: () -> Unit,
    onShowToast: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val ledgerId = state.selectedLedger?.id ?: 1L

    var viewModeIdx by remember { mutableIntStateOf(0) } // 0 = 手账时间轴, 1 = 拾光照片墙
    var scopeAllHistory by remember { mutableStateOf(true) } // true = 全部历史拾光, false = 当前周期
    var filterCriteria by remember { mutableStateOf(MemoryFilterCriteria()) }
    var showPosterDialog by remember { mutableStateOf(false) }
    var lightboxRequest by remember { mutableStateOf<Pair<List<TransactionMediaAttachment>, String>?>(null) }

    val scopedTxs = remember(state.allTransactions, state.cycleTransactions, ledgerId, scopeAllHistory) {
        if (scopeAllHistory) {
            state.allTransactions.filter { it.ledgerId == ledgerId }
        } else {
            state.cycleTransactions
        }
    }

    val allEntries = remember(scopedTxs) {
        MemoryTimelineEngine.buildTimelineEntries(scopedTxs)
    }

    val filteredEntries = remember(allEntries, filterCriteria) {
        MemoryTimelineEngine.filterEntries(allEntries, filterCriteria)
    }

    val allVisualTiles = remember(filteredEntries) {
        filteredEntries.flatMap { entry ->
            entry.visualAttachments.map { att -> entry to att }
        }
    }

    val posterData = remember(
        state.selectedLedger?.name,
        state.activeCycle,
        state.cycleTransactions,
        state.prefs.currentStreak
    ) {
        MemoryTimelineEngine.computeMonthlyPoster(
            ledgerName = state.selectedLedger?.name ?: "日常账本",
            cycle = state.activeCycle,
            periodTxs = state.cycleTransactions,
            streakDays = state.prefs.currentStreak
        )
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottomPadding + 132.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Monthly Commemorative Poster Hero Card
        item(key = "memory_poster_hero") {
            LumaAuroraHeroCard(accentPrimary = luma.champagne) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SHIGUANG SCRAPBOOK · ${posterData.periodTitle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD4B98C),
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${allEntries.size} 篇拾光随笔 · ${allVisualTiles.size} 份影像记忆",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFFF6F5F1),
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = posterData.topMood?.let { "本周期主打情绪：${it.emoji} ${it.label}" }
                                ?: "为重要消费写下随笔、照片、实况或语音",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFFD4B98C))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showPosterDialog = true
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                            .testTag("open_monthly_poster_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "生成月报海报",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF15161A),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 2. View Mode Switch + Scope Toggle + Search Bar
        item(key = "memory_controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LumaSegmentedControl(
                        items = listOf("手账时间轴", "拾光照片墙"),
                        selectedIndex = viewModeIdx,
                        onSelect = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModeIdx = it
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .lumaLiquidGlass(
                                shape = RoundedCornerShape(14.dp),
                                elevation = 2.dp,
                                tintAlpha = if (luma.isDark) 0.72f else 0.88f,
                                borderWidth = 0.8.dp
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scopeAllHistory = !scopeAllHistory
                            }
                            .padding(horizontal = 11.dp, vertical = 9.dp)
                            .testTag("memory_scope_toggle_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (scopeAllHistory) "全部时光" else "仅本周期",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Full-text journal search
                OutlinedTextField(
                    value = filterCriteria.query,
                    onValueChange = { filterCriteria = filterCriteria.copy(query = it) },
                    placeholder = {
                        Text(
                            text = "搜索随笔全文、吐槽、标签或分类…",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textTertiary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "搜索随笔",
                            tint = luma.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (filterCriteria.query.isNotEmpty()) {
                            IconButton(onClick = { filterCriteria = filterCriteria.copy(query = "") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "清除搜索",
                                    tint = luma.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = luma.champagne,
                        unfocusedBorderColor = luma.hairline,
                        focusedContainerColor = luma.glassSurface.copy(alpha = 0.78f),
                        unfocusedContainerColor = luma.glassSurface.copy(alpha = 0.56f),
                        focusedTextColor = luma.textPrimary,
                        unfocusedTextColor = luma.textPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_search_input")
                )

                // Mood Stamp Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    item(key = "mood_all") {
                        MemoryFilterPill(
                            label = "全部心情",
                            selected = filterCriteria.mood == null,
                            accentColor = luma.champagne,
                            onClick = { filterCriteria = filterCriteria.copy(mood = null) }
                        )
                    }
                    items(MemoryMoodPreset.entries, key = { it.id }) { mood ->
                        MemoryFilterPill(
                            label = "${mood.emoji} ${mood.label}",
                            selected = filterCriteria.mood == mood,
                            accentColor = Color(mood.accentHex),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                filterCriteria = filterCriteria.copy(
                                    mood = if (filterCriteria.mood == mood) null else mood
                                )
                            }
                        )
                    }
                }

                // Media Kind Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    val mediaChips = listOf(
                        null to "全部介质",
                        MediaKind.PHOTO to "照片",
                        MediaKind.MOTION_PHOTO to "实况",
                        MediaKind.VIDEO to "视频",
                        MediaKind.AUDIO to "语音随笔"
                    )
                    items(mediaChips, key = { it.second }) { (kind, label) ->
                        MemoryFilterPill(
                            label = label,
                            selected = filterCriteria.mediaKind == kind,
                            accentColor = luma.sapphire,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                filterCriteria = filterCriteria.copy(
                                    mediaKind = if (filterCriteria.mediaKind == kind) null else kind
                                )
                            }
                        )
                    }
                }
            }
        }

        // 3. Empty State
        if (filteredEntries.isEmpty()) {
            item(key = "memory_empty") {
                LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(luma.champagne.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = LumaIcons.PhotoLibrary,
                                contentDescription = null,
                                tint = luma.champagne,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = if (filterCriteria.isActive) "没有匹配条件的拾光记录" else "还没有拾光随笔或影像",
                            style = MaterialTheme.typography.titleMedium,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (filterCriteria.isActive) {
                                "试着清空搜索词或切换心情/介质筛选条件。"
                            } else {
                                "记账时拍张美食照、录段实况或写一句吐槽，它们会自动汇集成你的专属手账时间轴。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        if (filterCriteria.isActive) {
                            LumaFrostedButton(
                                text = "重置筛选条件",
                                onClick = { filterCriteria = MemoryFilterCriteria() }
                            )
                        } else {
                            LumaPrimaryButton(
                                text = "记一笔带随笔的账",
                                onClick = onCreateMemoryTx
                            )
                        }
                    }
                }
            }
        } else if (viewModeIdx == 0) {
            // 4A. Scrapbook Timeline Feed
            items(
                items = filteredEntries,
                key = { "mem_${it.transaction.id}" }
            ) { entry ->
                MemoryTimelineEntryCard(
                    entry = entry,
                    mediaVaultManager = mediaVaultManager,
                    privacyMask = state.prefs.privacyMask,
                    onClickEntry = { onOpenTransactionDetail(entry.transaction) },
                    onClickVisual = { clickedAtt ->
                        lightboxRequest = entry.visualAttachments to clickedAtt.id
                    },
                    modifier = Modifier.animateItem(
                        placementSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                )
            }
        } else {
            // 4B. 3-Column Visual Photo & Video Wall
            if (allVisualTiles.isEmpty()) {
                item(key = "wall_empty") {
                    LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "当前筛选下只有文字或语音随笔，切换到「手账时间轴」即可阅读与播放。",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
            } else {
                val rows = allVisualTiles.chunked(3)
                val allVisualAtts = allVisualTiles.map { it.second }
                items(
                    items = rows,
                    key = { row -> row.joinToString("_") { it.second.id } }
                ) { rowItems ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { (entry, att) ->
                            MemoryWallTile(
                                entry = entry,
                                attachment = att,
                                mediaVaultManager = mediaVaultManager,
                                privacyMask = state.prefs.privacyMask,
                                onClick = { lightboxRequest = allVisualAtts to att.id },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    // Full-screen HDR / Live Photo / Video Lightbox
    lightboxRequest?.let { (visuals, initialId) ->
        if (mediaVaultManager != null) {
            MediaLightboxViewer(
                visualAttachments = visuals,
                initialAttachmentId = initialId,
                mediaVaultManager = mediaVaultManager,
                onDismiss = { lightboxRequest = null }
            )
        }
    }

    // Monthly Commemorative Poster Studio Dialog
    if (showPosterDialog) {
        MonthlyMemoryPosterDialog(
            data = posterData,
            mediaVaultManager = mediaVaultManager,
            privacyMask = state.prefs.privacyMask,
            onDismiss = { showPosterDialog = false },
            onShowToast = onShowToast
        )
    }
}

@Composable
private fun MemoryFilterPill(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .lumaTactilePress(interactionSource, pressedScale = 0.94f)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) accentColor.copy(alpha = if (luma.isDark) 0.24f else 0.16f)
                else luma.glassSurface.copy(alpha = 0.65f)
            )
            .border(
                width = if (selected) 1.dp else 0.6.dp,
                color = if (selected) accentColor.copy(alpha = 0.65f) else luma.hairline,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) accentColor else luma.textSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun MemoryTimelineEntryCard(
    entry: MemoryTimelineEntry,
    mediaVaultManager: MediaVaultManager?,
    privacyMask: Boolean,
    onClickEntry: () -> Unit,
    onClickVisual: (TransactionMediaAttachment) -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val tx = entry.transaction
    val interactionSource = remember { MutableInteractionSource() }

    LumaGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .lumaTactilePress(interactionSource, pressedScale = 0.985f)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClickEntry)
    ) {
        // Top meta row: Date + Mood Stamp + Amount
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(entry.category.color.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = entry.category.icon,
                        contentDescription = entry.category.name,
                        tint = entry.category.color,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = tx.note.ifBlank { entry.category.name },
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        entry.mood?.let { mood ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(Color(mood.accentHex).copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${mood.emoji} ${mood.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(mood.accentHex),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    Text(
                        text = "${entry.dateLabel} ${entry.timeLabel} · ${entry.category.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary
                    )
                }
            }

            val signedPrefix = when (tx.type) {
                "INCOME" -> "+"
                "EXPENSE" -> "-"
                else -> ""
            }
            val amountColor = when (tx.type) {
                "INCOME" -> luma.incomeGreen
                "EXPENSE" -> luma.textPrimary
                else -> luma.textSecondary
            }
            val displayAmt = if (tx.type == "EXPENSE") tx.netExpenseCny else tx.amountCny
            Text(
                text = if (privacyMask) "¥****" else "$signedPrefix${formatMoney(displayAmt, false)}",
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                color = amountColor,
                fontWeight = FontWeight.Bold
            )
        }

        // Essay body
        if (tx.journalBody.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = tx.journalBody.trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = luma.textPrimary.copy(alpha = 0.92f),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Visual media strip
        if (entry.visualAttachments.isNotEmpty() && mediaVaultManager != null) {
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entry.visualAttachments, key = { it.id }) { att ->
                    TimelineMediaThumb(
                        attachment = att,
                        mediaVaultManager = mediaVaultManager,
                        onClick = { onClickVisual(att) }
                    )
                }
            }
        }

        // Audio voice memo pills & tags footer
        val hasAudio = entry.audioAttachments.isNotEmpty()
        val tags = tx.parsedTags
        if (hasAudio || tags.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasAudio) {
                    val totalDur = entry.audioAttachments.first().formattedDuration()
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(luma.sapphire.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "🎙️ ${entry.audioAttachments.size} 条语音 · $totalDur",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.sapphire,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                tags.take(3).forEach { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(luma.champagne.copy(alpha = 0.12f))
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "#$tag",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineMediaThumb(
    attachment: TransactionMediaAttachment,
    mediaVaultManager: MediaVaultManager,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    val cacheKey = remember(attachment.id, attachment.sizeBytes) {
        MediaThumbnailCache.buildKey(attachment.id, attachment.sizeBytes, 360)
    }
    val thumb by produceState<Bitmap?>(initialValue = MediaThumbnailCache.get(cacheKey), cacheKey) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) {
                mediaVaultManager.loadThumbnail(attachment, maxDimensionPx = 360)
            }
            if (loaded != null) MediaThumbnailCache.put(cacheKey, loaded)
            value = loaded
        }
    }

    Box(
        modifier = Modifier
            .size(width = 112.dp, height = 112.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(luma.glassSurface)
            .border(0.7.dp, luma.hairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = attachment.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = LumaIcons.PhotoLibrary,
                contentDescription = attachment.displayName,
                tint = luma.textTertiary,
                modifier = Modifier.size(24.dp)
            )
        }

        // Badge overlays (LIVE / VIDEO / HDR)
        if (attachment.isVideo) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "播放视频",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        val badgeText = when {
            attachment.isMotionPhoto -> "LIVE"
            attachment.hasNativeHdr -> attachment.hdrBadgeLabel.ifBlank { "HDR" }
            attachment.isVideo && attachment.durationMs > 0L -> attachment.formattedDuration()
            else -> ""
        }
        if (badgeText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFF6E7C8),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun MemoryWallTile(
    entry: MemoryTimelineEntry,
    attachment: TransactionMediaAttachment,
    mediaVaultManager: MediaVaultManager?,
    privacyMask: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val cacheKey = remember(attachment.id, attachment.sizeBytes) {
        MediaThumbnailCache.buildKey(attachment.id, attachment.sizeBytes, 360)
    }
    val thumb by produceState<Bitmap?>(initialValue = MediaThumbnailCache.get(cacheKey), cacheKey) {
        if (value == null && mediaVaultManager != null) {
            val loaded = withContext(Dispatchers.IO) {
                mediaVaultManager.loadThumbnail(attachment, maxDimensionPx = 360)
            }
            if (loaded != null) MediaThumbnailCache.put(cacheKey, loaded)
            value = loaded
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(0.88f)
            .clip(RoundedCornerShape(14.dp))
            .background(luma.glassSurface)
            .border(0.6.dp, luma.hairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = attachment.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = LumaIcons.PhotoLibrary,
                contentDescription = attachment.displayName,
                tint = luma.textTertiary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(24.dp)
            )
        }

        // Bottom caption scrim
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                    )
                )
                .padding(horizontal = 7.dp, vertical = 6.dp)
        ) {
            Column {
                Text(
                    text = entry.dateLabel.substringBefore(" "),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.92f),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                val amt = if (entry.transaction.type == "EXPENSE") entry.transaction.netExpenseCny else entry.transaction.amountCny
                Text(
                    text = if (privacyMask) "¥****" else formatMoney(amt, false),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = Color(0xFFE6CFA3),
                    maxLines = 1
                )
            }
        }

        if (attachment.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "视频",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        } else if (attachment.isMotionPhoto) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "LIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFF6E7C8),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun MonthlyMemoryPosterDialog(
    data: MonthlyMemoryPosterData,
    mediaVaultManager: MediaVaultManager?,
    privacyMask: Boolean,
    onDismiss: () -> Unit,
    onShowToast: (String, Boolean) -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var theme by remember { mutableStateOf(MemoryPosterTheme.OBSIDIAN_GOLD) }
    var maskOnPoster by remember { mutableStateOf(privacyMask) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var renderError by remember { mutableStateOf<String?>(null) }

    val posterBitmap by produceState<Bitmap?>(initialValue = null, data, theme, maskOnPoster, retryNonce) {
        renderError = null
        val result = withContext(Dispatchers.Default) {
            runCatching {
                MemoryPosterRenderer.renderPosterBitmap(
                    context = context,
                    data = data,
                    theme = theme,
                    mediaVaultManager = mediaVaultManager,
                    privacyMask = maskOnPoster
                )
            }
        }
        value = result.getOrNull()
        if (result.isFailure) {
            renderError = result.exceptionOrNull()?.localizedMessage ?: "海报渲染异常，请重试"
        }
    }

    val savePosterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri: Uri? ->
        val bmp = posterBitmap
        if (uri != null && bmp != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        MemoryPosterRenderer.writePngToStream(bmp, out)
                    } ?: false
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    onShowToast(
                        if (ok) "高清月报海报已保存" else "保存海报失败，请重试",
                        !ok
                    )
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect()
        BackHandler(onBack = onDismiss)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 16.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lumaLiquidGlass(
                        shape = RoundedCornerShape(28.dp),
                        elevation = 20.dp,
                        tintAlpha = if (luma.isDark) 0.90f else 0.94f,
                        borderWidth = 1.2.dp,
                        isActiveLens = true
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "MONTHLY SHIGUANG POSTER",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne
                        )
                        Text(
                            text = "月度拾光纪念海报",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭海报预览",
                            tint = luma.textSecondary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LumaSegmentedControl(
                        items = MemoryPosterTheme.entries.map { it.label },
                        selectedIndex = MemoryPosterTheme.entries.indexOf(theme),
                        onSelect = { idx -> theme = MemoryPosterTheme.entries[idx] },
                        modifier = Modifier.weight(1f)
                    )
                    MemoryFilterPill(
                        label = if (maskOnPoster) "金额已隐" else "显示金额",
                        selected = maskOnPoster,
                        accentColor = luma.champagne,
                        onClick = { maskOnPoster = !maskOnPoster }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1080f / 1680f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(luma.glassSurface)
                        .border(0.8.dp, luma.hairline, RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = posterBitmap
                    when {
                        bmp != null -> {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "月度拾光纪念海报预览",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        renderError != null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(20.dp)
                            ) {
                                Text(
                                    text = renderError ?: "海报生成失败",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.expenseCoral
                                )
                                LumaFrostedButton(
                                    text = "重新生成",
                                    onClick = { retryNonce++ }
                                )
                            }
                        }
                        else -> {
                            CircularProgressIndicator(
                                color = luma.champagne,
                                modifier = Modifier.size(30.dp),
                                strokeWidth = 2.5.dp
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaFrostedButton(
                        text = "保存 PNG",
                        icon = LumaIcons.Download,
                        enabled = posterBitmap != null,
                        onClick = {
                            savePosterLauncher.launch("文文拾光月报_${data.periodTitle}.png")
                        },
                        modifier = Modifier.weight(1f)
                    )
                    LumaPrimaryButton(
                        text = "分享海报",
                        icon = Icons.Rounded.Share,
                        enabled = posterBitmap != null,
                        onClick = {
                            val bmp = posterBitmap ?: return@LumaPrimaryButton
                            scope.launch(Dispatchers.IO) {
                                val shareUri = runCatching {
                                    val shareDir = File(context.cacheDir, "shared_posters").apply { mkdirs() }
                                    val outFile = File(shareDir, "ww_folio_poster_${System.currentTimeMillis()}.png")
                                    FileOutputStream(outFile).use { fos ->
                                        MemoryPosterRenderer.writePngToStream(bmp, fos)
                                    }
                                    FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        outFile
                                    )
                                }.getOrNull()
                                withContext(Dispatchers.Main) {
                                    if (shareUri != null) {
                                        val launched = runCatching {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "image/png"
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            val chooser = Intent.createChooser(shareIntent, "分享文文拾光月报海报").apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            context.startActivity(chooser)
                                            true
                                        }.getOrDefault(false)
                                        if (!launched) {
                                            onShowToast("无法唤起系统分享，请点击「保存 PNG」", true)
                                        }
                                    } else {
                                        onShowToast("生成分享文件失败", true)
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
