package com.example.ui.screens

import android.graphics.Bitmap
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CategoryInfo
import com.example.data.FinanceCatalog
import com.example.data.TransactionEntity
import com.example.media.MediaKind
import com.example.media.MediaProbeHelper
import com.example.media.MediaVaultManager
import com.example.media.TransactionMediaAttachment
import com.example.media.VaultCompressionPreset
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.MediaLightboxViewer
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.LumaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class VaultGroupingMode(val label: String) {
    BY_TIME("按时间"),
    BY_CATEGORY("按账单种类"),
    BY_TYPE("按文件类型")
}

enum class VaultTypeFilter(val label: String) {
    ALL("全部"),
    PHOTO("图片"),
    LIVE("实况 Live"),
    HDR("HDR 照片"),
    VIDEO("视频 · 杜比视界"),
    AUDIO("语音录音")
}

data class VaultIndexedItem(
    val attachment: TransactionMediaAttachment,
    val tx: TransactionEntity,
    val category: CategoryInfo,
    val sortTimestamp: Long
)

object MediaVaultIndex {
    fun flatten(
        transactions: List<TransactionEntity>,
        typeFilter: VaultTypeFilter = VaultTypeFilter.ALL
    ): List<VaultIndexedItem> {
        return transactions
            .asSequence()
            .filter { it.mediaAttachmentsJson.isNotBlank() }
            .flatMap { tx ->
                val cat = FinanceCatalog.findCategory(tx.categoryId)
                tx.parsedMediaAttachments.asSequence().map { att ->
                    VaultIndexedItem(
                        attachment = att,
                        tx = tx,
                        category = cat,
                        sortTimestamp = if (tx.timestamp > 0L) tx.timestamp else att.createdAt
                    )
                }
            }
            .filter { item ->
                when (typeFilter) {
                    VaultTypeFilter.ALL -> true
                    VaultTypeFilter.PHOTO -> item.attachment.kind == MediaKind.PHOTO || item.attachment.kind == MediaKind.MOTION_PHOTO
                    VaultTypeFilter.LIVE -> item.attachment.isMotionPhoto
                    VaultTypeFilter.HDR -> item.attachment.isVisualMedia && !item.attachment.isVideo && item.attachment.hasNativeHdr
                    VaultTypeFilter.VIDEO -> item.attachment.isVideo
                    VaultTypeFilter.AUDIO -> item.attachment.isAudio
                }
            }
            .sortedByDescending { it.sortTimestamp }
            .toList()
    }

    fun groupItems(
        items: List<VaultIndexedItem>,
        grouping: VaultGroupingMode,
        nowMs: Long = System.currentTimeMillis()
    ): List<Pair<String, List<VaultIndexedItem>>> {
        if (items.isEmpty()) return emptyList()
        val calToday = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = calToday.timeInMillis
        val weekStart = todayStart - 6L * 24L * 3600L * 1000L
        val monthFmt = SimpleDateFormat("yyyy年M月", Locale.CHINA)

        return items.groupBy { item ->
            when (grouping) {
                VaultGroupingMode.BY_TIME -> when {
                    item.sortTimestamp >= todayStart -> "今天"
                    item.sortTimestamp >= weekStart -> "最近 7 天"
                    else -> monthFmt.format(Date(item.sortTimestamp))
                }
                VaultGroupingMode.BY_CATEGORY -> "${item.category.name} · 账单"
                VaultGroupingMode.BY_TYPE -> when {
                    item.attachment.isVideo && item.attachment.isDolbyVision -> "杜比视界视频"
                    item.attachment.isVideo && item.attachment.hasNativeHdr -> "HDR 视频"
                    item.attachment.isVideo -> "普通视频"
                    item.attachment.isMotionPhoto -> "实况动态照片 (LIVE)"
                    item.attachment.hasNativeHdr -> "原生 HDR 照片"
                    item.attachment.isAudio -> "随手语音录音"
                    else -> "普通照片"
                }
            }
        }.entries.map { it.key to it.value }
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
            b >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", b / (1024.0 * 1024.0))
            b >= 1024L -> String.format(Locale.US, "%.0f KB", b / 1024.0)
            else -> "$b B"
        }
    }
}

/**
 * Isolated Media Vault File Manager opened from Profile ("我的").
 * Supports time / category / file-type grouping, quick lightbox preview, inline audio playback,
 * single-file compression, multi-select batch compression, one-tap select all photos/videos/audio,
 * and adjustable compression quality (40%..95%).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun MediaVaultManagerScreen(
    allTransactions: List<TransactionEntity>,
    mediaVaultManager: MediaVaultManager,
    vaultLocationDesc: String,
    compressionProgress: LumaViewModel.VaultCompressionProgress,
    onCompressAttachments: (List<String>, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var groupingModeIdx by remember { mutableIntStateOf(0) }
    var typeFilter by remember { mutableStateOf(VaultTypeFilter.ALL) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var qualityFloat by remember { mutableFloatStateOf(72f) }
    var lightboxItem by remember { mutableStateOf<VaultIndexedItem?>(null) }
    var playingAudioId by remember { mutableStateOf<String?>(null) }
    var audioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val groupingMode = VaultGroupingMode.entries.getOrElse(groupingModeIdx) { VaultGroupingMode.BY_TIME }
    val allItemsAllTypes = remember(allTransactions) { MediaVaultIndex.flatten(allTransactions, VaultTypeFilter.ALL) }
    val filteredItems = remember(allTransactions, typeFilter) { MediaVaultIndex.flatten(allTransactions, typeFilter) }
    val groupedSections = remember(filteredItems, groupingMode) { MediaVaultIndex.groupItems(filteredItems, groupingMode) }

    val photoAndLiveIds = remember(allItemsAllTypes) {
        allItemsAllTypes.filter { !it.attachment.isVideo && !it.attachment.isAudio }.map { it.attachment.id }
    }
    val videoIds = remember(allItemsAllTypes) {
        allItemsAllTypes.filter { it.attachment.isVideo }.map { it.attachment.id }
    }
    val audioIds = remember(allItemsAllTypes) {
        allItemsAllTypes.filter { it.attachment.isAudio }.map { it.attachment.id }
    }
    val totalVaultBytes = remember(allItemsAllTypes) { allItemsAllTypes.sumOf { it.attachment.sizeBytes } }
    val selectedTotalBytes = remember(selectedIds, allItemsAllTypes) {
        allItemsAllTypes.filter { it.attachment.id in selectedIds }.sumOf { it.attachment.sizeBytes }
    }

    BackHandler {
        if (multiSelectMode) {
            multiSelectMode = false
            selectedIds = emptySet()
        } else {
            onDismiss()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { audioPlayer?.stop() }
            runCatching { audioPlayer?.release() }
            audioPlayer = null
        }
    }

    fun toggleAudioPlayback(item: VaultIndexedItem) {
        if (playingAudioId == item.attachment.id) {
            runCatching { audioPlayer?.pause() }
            playingAudioId = null
            return
        }
        runCatching { audioPlayer?.stop() }
        runCatching { audioPlayer?.release() }
        audioPlayer = null
        playingAudioId = null
        scope.launch {
            val file = mediaVaultManager.resolveReadableFile(item.attachment) ?: return@launch
            runCatching {
                MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    setOnPreparedListener {
                        start()
                        audioPlayer = this
                        playingAudioId = item.attachment.id
                    }
                    setOnCompletionListener {
                        if (playingAudioId == item.attachment.id) playingAudioId = null
                    }
                    prepareAsync()
                }
            }
        }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val qualityInt = qualityFloat.roundToInt().coerceIn(40, 95)

    LumaAmbientBackdrop {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(luma.glassSurface)
                            .border(0.8.dp, luma.glassBorderSubtle, CircleShape)
                            .clickable(onClick = onDismiss)
                            .testTag("file_manager_close_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(LumaIcons.Close, contentDescription = "关闭文件管理", tint = luma.textPrimary, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "记忆影像文件管理",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = "共 ${allItemsAllTypes.size} 份 · ${MediaVaultIndex.formatBytes(totalVaultBytes)} · $vaultLocationDesc",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (multiSelectMode) luma.champagne else luma.glassSurface)
                            .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                            .clickable {
                                multiSelectMode = !multiSelectMode
                                if (!multiSelectMode) selectedIds = emptySet()
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("file_manager_multiselect_toggle")
                    ) {
                        Text(
                            text = if (multiSelectMode) "取消多选" else "多选管理",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (multiSelectMode) Color.White else luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = navBottomPadding + if (multiSelectMode) 110.dp else 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Active Compression Progress Card
                    if (compressionProgress.isRunning) {
                        item(key = "compression_progress") {
                            LumaGlassCard(contentPadding = 14.dp) {
                                Text(
                                    text = "正在无感画质瘦身 (${compressionProgress.completedCount}/${compressionProgress.totalCount})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "当前：${compressionProgress.currentFileName} · 已释放 ${MediaVaultIndex.formatBytes(compressionProgress.savedBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(8.dp))
                                val frac = if (compressionProgress.totalCount > 0) {
                                    compressionProgress.completedCount.toFloat() / compressionProgress.totalCount.toFloat()
                                } else 0f
                                LinearProgressIndicator(
                                    progress = { frac.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                                    color = luma.champagne,
                                    trackColor = luma.subtleFill
                                )
                            }
                        }
                    }

                    // Classification & Filter Controls
                    item(key = "vault_controls") {
                        LumaGlassCard(contentPadding = 14.dp) {
                            LumaSegmentedControl(
                                items = VaultGroupingMode.entries.map { it.label },
                                selectedIndex = groupingModeIdx,
                                onSelect = { groupingModeIdx = it }
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(VaultTypeFilter.entries, key = { it.name }) { f ->
                                    val selected = typeFilter == f
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (selected) luma.sapphire else luma.subtleFill)
                                            .border(
                                                0.7.dp,
                                                if (selected) Color.Transparent else luma.glassBorderSubtle,
                                                RoundedCornerShape(11.dp)
                                            )
                                            .clickable { typeFilter = f }
                                            .padding(horizontal = 11.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = f.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) Color.White else luma.textPrimary,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Quality Slider & One-Tap All-Type Compression Console
                    item(key = "compression_console") {
                        LumaGlassCard(contentPadding = 14.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Icon(LumaIcons.Compress, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(18.dp))
                                    Text("智能压缩画质设定", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
                                }
                                Text(
                                    text = "$qualityInt%",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                    color = luma.champagne,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Slider(
                                value = qualityFloat,
                                onValueChange = { qualityFloat = it },
                                valueRange = 40f..95f,
                                colors = SliderDefaults.colors(
                                    thumbColor = luma.champagne,
                                    activeTrackColor = luma.champagne,
                                    inactiveTrackColor = luma.subtleFill
                                ),
                                modifier = Modifier.testTag("vault_compression_quality_slider")
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                VaultCompressionPreset.entries.forEach { preset ->
                                    val active = kotlin.math.abs(qualityInt - preset.qualityPercent) <= 3
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (active) luma.champagne.copy(alpha = 0.20f) else luma.subtleFill)
                                            .border(
                                                0.75.dp,
                                                if (active) luma.champagne else luma.glassBorderSubtle,
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable { qualityFloat = preset.qualityPercent.toFloat() }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = "${preset.label} ${preset.qualityPercent}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (active) luma.champagne else luma.textSecondary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (photoAndLiveIds.isNotEmpty()) {
                                    BatchTypeButton(
                                        text = "全选/压缩全部图片 (${photoAndLiveIds.size})",
                                        enabled = !compressionProgress.isRunning,
                                        onClick = { onCompressAttachments(photoAndLiveIds, qualityInt) },
                                        testTag = "compress_all_photos_btn"
                                    )
                                }
                                if (videoIds.isNotEmpty()) {
                                    BatchTypeButton(
                                        text = "压缩全部视频 (${videoIds.size})",
                                        enabled = !compressionProgress.isRunning,
                                        onClick = { onCompressAttachments(videoIds, qualityInt) },
                                        testTag = "compress_all_videos_btn"
                                    )
                                }
                                if (audioIds.isNotEmpty()) {
                                    BatchTypeButton(
                                        text = "压缩全部录音 (${audioIds.size})",
                                        enabled = !compressionProgress.isRunning,
                                        onClick = { onCompressAttachments(audioIds, qualityInt) },
                                        testTag = "compress_all_audio_btn"
                                    )
                                }
                            }
                        }
                    }

                    if (groupedSections.isEmpty()) {
                        item(key = "vault_empty") {
                            LumaGlassCard(contentPadding = 22.dp) {
                                Text("暂无匹配的生活影像或语音", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "在任意账单详情中添加照片、实况动图、视频或随手语音后，即可在这里统一分类查看与瘦身压缩。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.textSecondary
                                )
                            }
                        }
                    } else {
                        groupedSections.forEach { (groupTitle, groupItems) ->
                            val groupBytes = groupItems.sumOf { it.attachment.sizeBytes }
                            item(key = "hdr_$groupTitle") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "$groupTitle（${groupItems.size}）",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = luma.textPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = MediaVaultIndex.formatBytes(groupBytes),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = luma.textSecondary
                                    )
                                }
                            }

                            val visualGroup = groupItems.filter { it.attachment.isVisualMedia }
                            val audioGroup = groupItems.filter { it.attachment.isAudio }

                            visualGroup.chunked(2).forEachIndexed { rowIdx, pair ->
                                item(key = "vrow_${groupTitle}_$rowIdx") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        pair.forEach { item ->
                                            val isSelected = item.attachment.id in selectedIds
                                            VaultFileVisualTile(
                                                item = item,
                                                mediaVaultManager = mediaVaultManager,
                                                multiSelectMode = multiSelectMode,
                                                isSelected = isSelected,
                                                isCompressing = compressionProgress.isRunning,
                                                onClick = {
                                                    if (multiSelectMode) {
                                                        selectedIds = if (isSelected) {
                                                            selectedIds - item.attachment.id
                                                        } else {
                                                            selectedIds + item.attachment.id
                                                        }
                                                    } else {
                                                        lightboxItem = item
                                                    }
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    multiSelectMode = true
                                                    selectedIds = selectedIds + item.attachment.id
                                                },
                                                onSingleCompress = {
                                                    onCompressAttachments(listOf(item.attachment.id), qualityInt)
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            items(audioGroup, key = { "aud_${groupTitle}_${it.attachment.id}" }) { item ->
                                val isSelected = item.attachment.id in selectedIds
                                VaultFileAudioTile(
                                    item = item,
                                    isPlaying = playingAudioId == item.attachment.id,
                                    multiSelectMode = multiSelectMode,
                                    isSelected = isSelected,
                                    isCompressing = compressionProgress.isRunning,
                                    onTogglePlay = {
                                        if (multiSelectMode) {
                                            selectedIds = if (isSelected) selectedIds - item.attachment.id else selectedIds + item.attachment.id
                                        } else {
                                            toggleAudioPlayback(item)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        multiSelectMode = true
                                        selectedIds = selectedIds + item.attachment.id
                                    },
                                    onSingleCompress = {
                                        onCompressAttachments(listOf(item.attachment.id), qualityInt)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Multi-Select Action Dock
            AnimatedVisibility(
                visible = multiSelectMode,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                LumaGlassCard(
                    contentPadding = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已选 ${selectedIds.size} 份 · ${MediaVaultIndex.formatBytes(selectedTotalBytes)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (selectedIds.size < filteredItems.size) "点击可全选当前视图 (${filteredItems.size})" else "点击可清空所选",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.sapphire,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        selectedIds = if (selectedIds.size < filteredItems.size) {
                                            filteredItems.map { it.attachment.id }.toSet()
                                        } else {
                                            emptySet()
                                        }
                                    }
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        LumaPrimaryButton(
                            text = "批量压缩",
                            icon = LumaIcons.Compress,
                            enabled = selectedIds.isNotEmpty() && !compressionProgress.isRunning,
                            onClick = {
                                onCompressAttachments(selectedIds.toList(), qualityInt)
                                multiSelectMode = false
                                selectedIds = emptySet()
                            },
                            modifier = Modifier.testTag("vault_batch_compress_btn")
                        )
                    }
                }
            }
        }
    }

    lightboxItem?.let { active ->
        val visuals = remember(filteredItems) { filteredItems.filter { it.attachment.isVisualMedia }.map { it.attachment } }
        MediaLightboxViewer(
            visualAttachments = visuals,
            initialAttachmentId = active.attachment.id,
            mediaVaultManager = mediaVaultManager,
            onDismiss = { lightboxItem = null }
        )
    }
}

@Composable
private fun BatchTypeButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val luma = LocalLumaColors.current
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(11.dp))
            .background(if (enabled) luma.glassSurface else luma.subtleFill)
            .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(11.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) luma.textPrimary else luma.textTertiary,
            fontWeight = FontWeight.Medium
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultFileVisualTile(
    item: VaultIndexedItem,
    mediaVaultManager: MediaVaultManager,
    multiSelectMode: Boolean,
    isSelected: Boolean,
    isCompressing: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSingleCompress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val att = item.attachment
    val thumbBitmap by produceState<Bitmap?>(initialValue = null, att.id, att.sizeBytes) {
        value = withContext(Dispatchers.IO) {
            if (att.isVideo) {
                mediaVaultManager.loadVideoPosterBitmap(att)
            } else {
                val file = mediaVaultManager.resolveReadableFile(att) ?: return@withContext null
                MediaProbeHelper.decodeHdrCapableBitmap(file, maxDimensionPx = 480).first
            }
        }
    }

    LumaGlassCard(
        cornerRadius = 18.dp,
        contentPadding = 8.dp,
        modifier = modifier
            .border(
                width = if (isSelected) 1.5.dp else 0.dp,
                color = if (isSelected) luma.champagne else Color.Transparent,
                shape = RoundedCornerShape(18.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.15f)
                .clip(RoundedCornerShape(12.dp))
                .background(luma.subtleFill)
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap!!.asImageBitmap(),
                    contentDescription = att.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (att.isVideo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(LumaIcons.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            if (multiSelectMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) luma.champagne else Color.Black.copy(alpha = 0.5f))
                        .border(1.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(Icons.Rounded.Check, contentDescription = "已选中", tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (att.isMotionPhoto) {
                    TileBadge("LIVE", Color.Black.copy(alpha = 0.68f))
                }
                if (att.hasNativeHdr) {
                    TileBadge(
                        att.hdrBadgeLabel.ifBlank { "HDR" },
                        if (att.isDolbyVision) Color(0xFF7B4DFF).copy(alpha = 0.90f) else luma.champagne.copy(alpha = 0.90f)
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.tx.note.ifBlank { item.category.name },
            style = MaterialTheme.typography.labelMedium,
            color = luma.textPrimary,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = MediaVaultIndex.formatBytes(att.sizeBytes),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = luma.textSecondary
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(luma.champagne.copy(alpha = 0.16f))
                    .clickable(enabled = !isCompressing, onClick = onSingleCompress)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "压缩",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultFileAudioTile(
    item: VaultIndexedItem,
    isPlaying: Boolean,
    multiSelectMode: Boolean,
    isSelected: Boolean,
    isCompressing: Boolean,
    onTogglePlay: () -> Unit,
    onLongClick: () -> Unit,
    onSingleCompress: () -> Unit
) {
    val luma = LocalLumaColors.current
    val att = item.attachment
    LumaGlassCard(
        cornerRadius = 16.dp,
        contentPadding = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 1.5.dp else 0.dp,
                color = if (isSelected) luma.champagne else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .combinedClickable(onClick = onTogglePlay, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (isPlaying) luma.champagne else luma.warningAmber.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) LumaIcons.Pause else LumaIcons.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = if (isPlaying) Color.White else luma.warningAmber,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${item.tx.note.ifBlank { item.category.name }} · ${att.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = luma.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${att.formattedDuration()} · ${MediaVaultIndex.formatBytes(att.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = luma.textSecondary
                )
            }
            if (multiSelectMode) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) luma.champagne else luma.subtleFill)
                        .border(1.dp, if (isSelected) luma.champagne else luma.textTertiary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(Icons.Rounded.Check, contentDescription = "已选中", tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(9.dp))
                        .background(luma.champagne.copy(alpha = 0.16f))
                        .clickable(enabled = !isCompressing, onClick = onSingleCompress)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "压缩",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun TileBadge(text: String, bg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            fontWeight = FontWeight.Bold
        )
    }
}
