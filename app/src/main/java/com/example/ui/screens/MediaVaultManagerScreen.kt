package com.example.ui.screens

import android.graphics.Bitmap
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.unit.sp
import com.example.data.CategoryInfo
import com.example.data.FinanceCatalog
import com.example.data.TransactionEntity
import com.example.media.MediaKind
import com.example.media.MediaProbeHelper
import com.example.media.MediaThumbnailCache
import com.example.media.MediaVaultManager
import com.example.media.TransactionMediaAttachment
import com.example.media.VaultCompressionPreset
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaConfirmDialog
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.MediaLightboxViewer
import com.example.ui.components.lumaElasticEntrance
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.LumaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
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

private enum class RollbackCoolingOption(val days: Int, val label: String) {
    DAYS_7(7, "7 天可撤回"),
    DAYS_15(15, "15 天可撤回"),
    DAYS_30(30, "30 天（推荐）"),
    NONE(0, "不留原件")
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
 * Isolated Media Vault File Manager (v5.9.0):
 * - Time / category / file-type grouping, lightbox preview, inline audio playback
 * - Single / multi-select / all-by-type adaptive compression with configurable cooling-off period (7/15/30 days)
 * - 1-tap original lossless rollback during cooling-off period + 1-tap backup purge to reclaim storage
 * - Full single & batch deletion management with confirmation dialogs and smooth spring list transitions
 * - Bounded RAM thumbnail LRU cache for butter-smooth 120Hz scrolling
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun MediaVaultManagerScreen(
    allTransactions: List<TransactionEntity>,
    mediaVaultManager: MediaVaultManager,
    vaultLocationDesc: String,
    compressionProgress: LumaViewModel.VaultCompressionProgress,
    onCompressAttachments: (List<String>, Int, Int) -> Unit,
    onRestoreAttachments: (List<String>) -> Unit = {},
    onPurgeBackups: (List<String>?) -> Unit = {},
    onPurgeExpiredBackups: () -> Unit = {},
    onDeleteAttachments: (List<String>) -> Unit = {},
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
    var coolingOption by remember { mutableStateOf(RollbackCoolingOption.DAYS_30) }
    var lightboxItem by remember { mutableStateOf<VaultIndexedItem?>(null) }
    var playingAudioId by remember { mutableStateOf<String?>(null) }
    var audioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    // Confirmation dialogs for destructive actions
    var pendingDeleteIds by remember { mutableStateOf<List<String>?>(null) }
    var confirmPurgeAllBackups by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onPurgeExpiredBackups()
    }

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
    val rollbackItems = remember(allItemsAllTypes) {
        allItemsAllTypes.filter { it.attachment.hasRollbackBackup() }
    }
    val rollbackBackupTotalBytes = remember(rollbackItems) {
        rollbackItems.sumOf {
            mediaVaultManager.backupFileSizeBytes(it.attachment.compressedBackupFileName)
                .takeIf { sz -> sz > 0L } ?: it.attachment.compressedOriginalSizeBytes
        }
    }
    val totalVaultBytes = remember(allItemsAllTypes) { allItemsAllTypes.sumOf { it.attachment.sizeBytes } }
    val selectedTotalBytes = remember(selectedIds, allItemsAllTypes) {
        allItemsAllTypes.filter { it.attachment.id in selectedIds }.sumOf { it.attachment.sizeBytes }
    }
    val selectedRollbackIds = remember(selectedIds, rollbackItems) {
        rollbackItems.filter { it.attachment.id in selectedIds }.map { it.attachment.id }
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
                            .lumaTactilePress(onClick = onDismiss)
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
                            .lumaTactilePress(onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                multiSelectMode = !multiSelectMode
                                if (!multiSelectMode) selectedIds = emptySet()
                            })
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("file_manager_multiselect_toggle")
                    ) {
                        Text(
                            text = if (multiSelectMode) "完成" else "多选管理",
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
                        bottom = navBottomPadding + if (multiSelectMode) 128.dp else 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Active Compression Progress Card
                    if (compressionProgress.isRunning) {
                        item(key = "compression_progress") {
                            LumaGlassCard(
                                contentPadding = 14.dp,
                                modifier = Modifier.animateItem()
                            ) {
                                Text(
                                    text = "正在无感画质瘦身 (${compressionProgress.completedCount}/${compressionProgress.totalCount})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "当前：${compressionProgress.currentFileName} · 已瘦身 ${MediaVaultIndex.formatBytes(compressionProgress.savedBytes)}",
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

                    // Rollback Cooling-Off Original Backup Management Strip
                    if (rollbackItems.isNotEmpty()) {
                        item(key = "rollback_vault_card") {
                            LumaGlassCard(
                                contentPadding = 14.dp,
                                modifier = Modifier
                                    .animateItem()
                                    .lumaElasticEntrance(index = 0)
                                    .testTag("vault_rollback_banner")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "压缩冷却期原画保险箱 (${rollbackItems.size} 份)",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = luma.incomeGreen,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "冷却期内可随时无损还原原画 · 原画备份占 ${MediaVaultIndex.formatBytes(rollbackBackupTotalBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(luma.incomeGreen.copy(alpha = 0.16f))
                                            .border(0.75.dp, luma.incomeGreen.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                            .lumaTactilePress(onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onRestoreAttachments(rollbackItems.map { it.attachment.id })
                                            })
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                            .testTag("vault_restore_all_originals_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = luma.incomeGreen, modifier = Modifier.size(15.dp))
                                            Text(
                                                text = "全部还原原画",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = luma.incomeGreen,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(luma.subtleFill)
                                            .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                            .lumaTactilePress(onClick = { confirmPurgeAllBackups = true })
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                            .testTag("vault_purge_backups_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "清理备份释放空间",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = luma.textPrimary,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Classification & Filter Controls
                    item(key = "vault_controls") {
                        LumaGlassCard(contentPadding = 14.dp, modifier = Modifier.animateItem()) {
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
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                typeFilter = f
                                            }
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

                    // Quality Slider, Cooling-Off Period Selector & One-Tap Batch Compression Console
                    item(key = "compression_console") {
                        LumaGlassCard(contentPadding = 14.dp, modifier = Modifier.animateItem()) {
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
                                    Text("智能画质压缩与冷却期", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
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
                                    val active = abs(qualityInt - preset.qualityPercent) <= 3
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
                            Text(
                                text = "可撤回冷却期（保留原画备份以便反悔恢复）",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                RollbackCoolingOption.entries.forEach { opt ->
                                    val active = coolingOption == opt
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (active) luma.incomeGreen.copy(alpha = 0.18f) else luma.subtleFill)
                                            .border(
                                                0.75.dp,
                                                if (active) luma.incomeGreen else luma.glassBorderSubtle,
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                coolingOption = opt
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                            .testTag("vault_cooling_${opt.days}d")
                                    ) {
                                        Text(
                                            text = opt.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (active) luma.incomeGreen else luma.textSecondary,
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
                                        text = "压缩全部图片 (${photoAndLiveIds.size})",
                                        enabled = !compressionProgress.isRunning,
                                        onClick = { onCompressAttachments(photoAndLiveIds, qualityInt, coolingOption.days) },
                                        testTag = "compress_all_photos_btn"
                                    )
                                }
                                if (videoIds.isNotEmpty()) {
                                    BatchTypeButton(
                                        text = "压缩全部视频 (${videoIds.size})",
                                        enabled = !compressionProgress.isRunning,
                                        onClick = { onCompressAttachments(videoIds, qualityInt, coolingOption.days) },
                                        testTag = "compress_all_videos_btn"
                                    )
                                }
                                if (audioIds.isNotEmpty()) {
                                    BatchTypeButton(
                                        text = "压缩全部录音 (${audioIds.size})",
                                        enabled = !compressionProgress.isRunning,
                                        onClick = { onCompressAttachments(audioIds, qualityInt, coolingOption.days) },
                                        testTag = "compress_all_audio_btn"
                                    )
                                }
                            }
                        }
                    }

                    if (groupedSections.isEmpty()) {
                        item(key = "vault_empty") {
                            LumaGlassCard(contentPadding = 22.dp, modifier = Modifier.animateItem()) {
                                Text("暂无匹配的生活影像或语音", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "在任意账单详情中添加照片、实况动图、视频或随手语音后，即可在这里统一分类查看、可撤回瘦身压缩与删除管理。",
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
                                        .animateItem()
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

                            visualGroup.chunked(2).forEach { pair ->
                                val rowKey = "vrow_${groupTitle}_${pair.joinToString("_") { it.attachment.id }}"
                                item(key = rowKey) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .animateItem(),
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
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                                                    onCompressAttachments(listOf(item.attachment.id), qualityInt, coolingOption.days)
                                                },
                                                onSingleRestore = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onRestoreAttachments(listOf(item.attachment.id))
                                                },
                                                onSingleDelete = {
                                                    pendingDeleteIds = listOf(item.attachment.id)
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
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                                        onCompressAttachments(listOf(item.attachment.id), qualityInt, coolingOption.days)
                                    },
                                    onSingleRestore = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onRestoreAttachments(listOf(item.attachment.id))
                                    },
                                    onSingleDelete = {
                                        pendingDeleteIds = listOf(item.attachment.id)
                                    },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }

            // Spring-Animated Bottom Multi-Select Action Dock (Compress / Restore / Delete)
            AnimatedVisibility(
                visible = multiSelectMode,
                enter = fadeIn() + slideInVertically(
                    initialOffsetY = { it / 2 },
                    animationSpec = spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium)
                ),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                LumaGlassCard(
                    contentPadding = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "已选 ${selectedIds.size} 份 · ${MediaVaultIndex.formatBytes(selectedTotalBytes)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (selectedIds.size < filteredItems.size) "全选当前 (${filteredItems.size})" else "清空所选",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.sapphire,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        selectedIds = if (selectedIds.size < filteredItems.size) {
                                            filteredItems.map { it.attachment.id }.toSet()
                                        } else {
                                            emptySet()
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LumaPrimaryButton(
                                text = "压缩 (${selectedIds.size})",
                                icon = LumaIcons.Compress,
                                enabled = selectedIds.isNotEmpty() && !compressionProgress.isRunning,
                                onClick = {
                                    onCompressAttachments(selectedIds.toList(), qualityInt, coolingOption.days)
                                    multiSelectMode = false
                                    selectedIds = emptySet()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("vault_batch_compress_btn")
                            )
                            if (selectedRollbackIds.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(luma.incomeGreen.copy(alpha = 0.16f))
                                        .border(0.8.dp, luma.incomeGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                        .lumaTactilePress(onClick = {
                                            onRestoreAttachments(selectedRollbackIds)
                                            multiSelectMode = false
                                            selectedIds = emptySet()
                                        })
                                        .padding(horizontal = 12.dp, vertical = 11.dp)
                                        .testTag("vault_batch_restore_btn"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "还原(${selectedRollbackIds.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = luma.incomeGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (selectedIds.isNotEmpty()) luma.expenseCoral.copy(alpha = 0.16f)
                                        else luma.subtleFill
                                    )
                                    .border(
                                        0.8.dp,
                                        if (selectedIds.isNotEmpty()) luma.expenseCoral.copy(alpha = 0.50f)
                                        else luma.glassBorderSubtle,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable(enabled = selectedIds.isNotEmpty() && !compressionProgress.isRunning) {
                                        pendingDeleteIds = selectedIds.toList()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 11.dp)
                                    .testTag("vault_batch_delete_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "删除选中文件",
                                        tint = if (selectedIds.isNotEmpty()) luma.expenseCoral else luma.textTertiary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "删除",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selectedIds.isNotEmpty()) luma.expenseCoral else luma.textTertiary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Delete confirmation dialog
    pendingDeleteIds?.let { idsToDelete ->
        val count = idsToDelete.size
        LumaConfirmDialog(
            title = if (count == 1) "删除这份媒体文件？" else "删除选中的 $count 份媒体文件？",
            message = "删除后将同时从关联账单的随笔和独立加密舱中移除，并清理对应的压缩备份文件，此操作不可撤销。",
            confirmText = "确认删除",
            cancelText = "取消",
            isDestructive = true,
            onDismiss = { pendingDeleteIds = null },
            onConfirm = {
                onDeleteAttachments(idsToDelete)
                selectedIds = selectedIds - idsToDelete.toSet()
                if (selectedIds.isEmpty()) multiSelectMode = false
                pendingDeleteIds = null
            }
        )
    }

    // Purge rollback backups confirmation dialog
    if (confirmPurgeAllBackups) {
        LumaConfirmDialog(
            title = "清理原画备份释放空间？",
            message = "将删除 ${rollbackItems.size} 份压缩前的原画备份（约 ${MediaVaultIndex.formatBytes(rollbackBackupTotalBytes)}）。清理后已压缩的文件仍正常保留，但无法再还原为原画。",
            confirmText = "立即释放",
            cancelText = "先留着",
            isDestructive = false,
            onDismiss = { confirmPurgeAllBackups = false },
            onConfirm = {
                onPurgeBackups(null)
                confirmPurgeAllBackups = false
            }
        )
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
    onSingleRestore: () -> Unit,
    onSingleDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val att = item.attachment
    val cacheKey = remember(att.id, att.sizeBytes) {
        MediaThumbnailCache.buildKey(att.id, att.sizeBytes, 480)
    }
    val cachedBmp = remember(cacheKey) { MediaThumbnailCache.get(cacheKey) }
    val thumbBitmap by produceState<Bitmap?>(initialValue = cachedBmp, cacheKey) {
        if (value != null) return@produceState
        val decoded = withContext(Dispatchers.IO) {
            if (att.isVideo) {
                mediaVaultManager.loadVideoPosterBitmap(att)
            } else {
                val file = mediaVaultManager.resolveReadableFile(att) ?: return@withContext null
                MediaProbeHelper.decodeHdrCapableBitmap(file, maxDimensionPx = 480).first
            }
        }
        if (decoded != null) {
            MediaThumbnailCache.put(cacheKey, decoded)
            value = decoded
        }
    }

    val hasBackup = att.hasRollbackBackup()
    val remainDays = remember(att.backupExpiresAtMs, hasBackup) {
        if (hasBackup) att.rollbackRemainingDays() else 0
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
            if (hasBackup) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.90f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "剩${remainDays}天可还原",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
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
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.tx.note.ifBlank { item.category.name },
            style = MaterialTheme.typography.labelMedium,
            color = luma.textPrimary,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = MediaVaultIndex.formatBytes(att.sizeBytes),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = luma.textSecondary,
            maxLines = 1
        )
        if (!multiSelectMode) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasBackup) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(luma.incomeGreen.copy(alpha = 0.16f))
                            .clickable(enabled = !isCompressing, onClick = onSingleRestore)
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "还原原画",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.incomeGreen,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(luma.champagne.copy(alpha = 0.16f))
                            .clickable(enabled = !isCompressing, onClick = onSingleCompress)
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "压缩",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(luma.expenseCoral.copy(alpha = 0.13f))
                        .clickable(enabled = !isCompressing, onClick = onSingleDelete)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .testTag("vault_delete_${att.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "删除文件",
                        tint = luma.expenseCoral,
                        modifier = Modifier.size(15.dp)
                    )
                }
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
    onSingleCompress: () -> Unit,
    onSingleRestore: () -> Unit,
    onSingleDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val att = item.attachment
    val hasBackup = att.hasRollbackBackup()
    val remainDays = remember(att.backupExpiresAtMs, hasBackup) {
        if (hasBackup) att.rollbackRemainingDays() else 0
    }

    LumaGlassCard(
        cornerRadius = 16.dp,
        contentPadding = 12.dp,
        modifier = modifier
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
                    text = buildString {
                        append("${att.formattedDuration()} · ${MediaVaultIndex.formatBytes(att.sizeBytes)}")
                        if (hasBackup) append(" · 剩${remainDays}天可还原")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (hasBackup) luma.incomeGreen else luma.textSecondary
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hasBackup) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(luma.incomeGreen.copy(alpha = 0.16f))
                                .clickable(enabled = !isCompressing, onClick = onSingleRestore)
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "还原",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.incomeGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(luma.champagne.copy(alpha = 0.16f))
                                .clickable(enabled = !isCompressing, onClick = onSingleCompress)
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "压缩",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(luma.expenseCoral.copy(alpha = 0.13f))
                            .clickable(enabled = !isCompressing, onClick = onSingleDelete)
                            .padding(horizontal = 7.dp, vertical = 6.dp)
                            .testTag("vault_delete_${att.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "删除录音",
                            tint = luma.expenseCoral,
                            modifier = Modifier.size(15.dp)
                        )
                    }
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
