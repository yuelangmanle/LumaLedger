package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.media.MediaProbeHelper
import com.example.media.MediaVaultManager
import com.example.media.TransactionMediaAttachment
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val JOURNAL_QUICK_STARTERS = listOf(
    "今日满足" to "✨ 今日满足：",
    "微吐槽" to "💬 吐槽一下：",
    "美食打卡" to "🍜 味道记录：",
    "踩坑避雷" to "⚡ 避雷提醒：",
    "小确幸" to "🌤️ 生活小确幸："
)

@Immutable
data class MemoryVaultUiBridge(
    val mediaVaultManager: MediaVaultManager,
    val vaultLocationDesc: String,
    val isVoiceRecording: Boolean,
    val voiceElapsedMs: Long,
    val voiceWaveformBars: List<Float>,
    val onIngestUris: suspend (List<Uri>) -> List<TransactionMediaAttachment>,
    val onCreateTempCameraCaptureUri: (isVideo: Boolean) -> Pair<File, Uri>,
    val onIngestCapturedTempFile: suspend (File, isVideo: Boolean) -> TransactionMediaAttachment?,
    val onStartVoiceRecording: () -> Unit,
    val onStopVoiceRecordingAndIngest: suspend () -> TransactionMediaAttachment?,
    val onCancelVoiceRecording: () -> Unit,
    val onPickVaultTreeUri: (Uri?) -> Unit,
    val onShowWarningToast: (String) -> Unit
)

/**
 * Rich Transaction Life-Memory & Isolated Media Vault panel.
 * Manages Play-Policy compliant PickMultipleVisualMedia, scoped Camera capture, runtime RECORD_AUDIO/CAMERA
 * permission gates, live voice waveform recording, isolated vault previews, and full-screen HDR Lightbox.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionMemorySection(
    journalBody: String,
    onJournalBodyChange: (String) -> Unit,
    attachments: List<TransactionMediaAttachment>,
    onAttachmentsChange: (next: List<TransactionMediaAttachment>, removed: List<TransactionMediaAttachment>) -> Unit,
    bridge: MemoryVaultUiBridge,
    modifier: Modifier = Modifier,
    onOpenFullscreen: (() -> Unit)? = null
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var isBusyIngesting by remember { mutableStateOf(false) }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
    var pendingCaptureIsVideo by remember { mutableStateOf(false) }
    var cameraStudioVideoMode by remember { mutableStateOf<Boolean?>(null) }
    var lightboxInitialId by remember { mutableStateOf<String?>(null) }
    val latestAttachments by rememberUpdatedState(attachments)

    val visualAttachments = remember(attachments) { attachments.filter { it.isVisualMedia } }
    val audioAttachments = remember(attachments) { attachments.filter { it.isAudio } }

    // 1. Zero-permission Photo/Live/Video Multi-Picker (Google Play compliant)
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isBusyIngesting = true
                try {
                    val added = bridge.onIngestUris(uris)
                    if (added.isNotEmpty()) {
                        onAttachmentsChange(latestAttachments + added, emptyList())
                    }
                } finally {
                    isBusyIngesting = false
                }
            }
        }
    }

    // 2. Scoped Photo Capture via FileProvider -> immediately ingested & temp deleted
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCaptureFile
        pendingCaptureFile = null
        if (file != null) {
            if (success) {
                scope.launch {
                    isBusyIngesting = true
                    try {
                        bridge.onIngestCapturedTempFile(file, false)?.let { att ->
                            onAttachmentsChange(latestAttachments + att, emptyList())
                        }
                    } finally {
                        isBusyIngesting = false
                    }
                }
            } else {
                file.delete()
            }
        }
    }

    // 3. Scoped Video Capture via FileProvider -> immediately ingested & temp deleted
    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val file = pendingCaptureFile
        pendingCaptureFile = null
        if (file != null) {
            if (success) {
                scope.launch {
                    isBusyIngesting = true
                    try {
                        bridge.onIngestCapturedTempFile(file, true)?.let { att ->
                            onAttachmentsChange(latestAttachments + att, emptyList())
                        }
                    } finally {
                        isBusyIngesting = false
                    }
                }
            } else {
                file.delete()
            }
        }
    }

    fun launchCameraAction(isVideo: Boolean) {
        val (file, uri) = bridge.onCreateTempCameraCaptureUri(isVideo)
        pendingCaptureFile = file
        if (isVideo) {
            captureVideoLauncher.launch(uri)
        } else {
            takePictureLauncher.launch(uri)
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            cameraStudioVideoMode = pendingCaptureIsVideo
        } else {
            bridge.onShowWarningToast("未授予相机权限，无法直接拍摄，你仍可从相册导入")
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            bridge.onStartVoiceRecording()
        } else {
            bridge.onShowWarningToast("未授予麦克风权限，无法录制随手语音")
        }
    }

    val treePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            bridge.onPickVaultTreeUri(uri)
        }
    }

    fun requestCamera(isVideo: Boolean) {
        pendingCaptureIsVideo = isVideo
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            cameraStudioVideoMode = isVideo
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun requestStartVoiceRecording() {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            bridge.onStartVoiceRecording()
        } else {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .lumaFrostedGlass(shape = RoundedCornerShape(22.dp), elevation = 4.dp)
            .padding(14.dp)
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = 0.8f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(luma.champagne.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LumaIcons.Article,
                        contentDescription = null,
                        tint = luma.champagne,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column {
                    Text(
                        text = "生活随笔与记忆影像舱",
                        style = MaterialTheme.typography.titleSmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "独立 .nomedia 转存，绝不在相册/微信重复出现",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (attachments.isNotEmpty() || isBusyIngesting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(luma.champagne.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        if (isBusyIngesting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(10.dp),
                                strokeWidth = 1.6.dp,
                                color = luma.champagne
                            )
                        }
                        Text(
                            text = if (isBusyIngesting) "转存中…" else "${attachments.size} 份记忆",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (onOpenFullscreen != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(luma.glassSurface)
                            .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenFullscreen)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("memory_open_fullscreen_btn")
                    ) {
                        Icon(
                            imageVector = LumaIcons.OpenInFull,
                            contentDescription = "全屏随笔",
                            tint = luma.sapphire,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "全屏随笔",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.sapphire,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Interactive Mood Stamp Chips (indexed by 拾光手账流 mood filters)
        val detectedMood = remember(journalBody) {
            com.example.domain.MemoryMoodPreset.detect(journalBody, "", emptyList())
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(com.example.domain.MemoryMoodPreset.entries, key = { it.id }) { mood ->
                val isSelected = detectedMood == mood
                val accent = Color(mood.accentHex)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) accent.copy(alpha = if (luma.isDark) 0.24f else 0.16f)
                            else luma.subtleFill
                        )
                        .border(
                            width = if (isSelected) 1.dp else 0.6.dp,
                            color = if (isSelected) accent.copy(alpha = 0.65f) else luma.glassBorderSubtle,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .lumaTactilePress {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val next = com.example.domain.MemoryMoodPreset.applyMoodPrefix(journalBody, mood)
                            onJournalBodyChange(next)
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "${mood.emoji} ${mood.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) accent else luma.textSecondary,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }

        // Expandable Life Journal / Rant Input
        LumaTextField(
            value = journalBody,
            onValueChange = onJournalBodyChange,
            label = "随笔 / 吐槽 / 这顿吃了什么",
            placeholder = "记下当下的心情、餐厅好不好吃、或者随便吐槽几句…",
            singleLine = false,
            minLines = 3,
            modifier = Modifier.testTag("tx_journal_body_input")
        )

        // 4 Media Action Pills
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            MemoryActionPill(
                icon = LumaIcons.PhotoLibrary,
                label = "相册/实况/视频",
                tint = luma.sapphire,
                onClick = {
                    galleryPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                modifier = Modifier.testTag("memory_pick_media_btn")
            )
            MemoryActionPill(
                icon = LumaIcons.PhotoCamera,
                label = "拍照",
                tint = luma.champagne,
                onClick = { requestCamera(false) },
                modifier = Modifier.testTag("memory_capture_photo_btn")
            )
            MemoryActionPill(
                icon = LumaIcons.Videocam,
                label = "录视频",
                tint = luma.incomeGreen,
                onClick = { requestCamera(true) },
                modifier = Modifier.testTag("memory_capture_video_btn")
            )
            MemoryActionPill(
                icon = LumaIcons.Mic,
                label = if (bridge.isVoiceRecording) "录音中" else "随手录音",
                tint = if (bridge.isVoiceRecording) luma.expenseCoral else luma.warningAmber,
                highlighted = bridge.isVoiceRecording,
                onClick = {
                    if (bridge.isVoiceRecording) {
                        scope.launch {
                            bridge.onStopVoiceRecordingAndIngest()?.let { att ->
                                onAttachmentsChange(latestAttachments + att, emptyList())
                            }
                        }
                    } else {
                        requestStartVoiceRecording()
                    }
                },
                modifier = Modifier.testTag("memory_voice_record_btn")
            )
        }

        // Live Voice Recording Console
        AnimatedVisibility(
            visible = bridge.isVoiceRecording,
            enter = fadeIn() + expandVertically(animationSpec = tween(220)),
            exit = fadeOut() + shrinkVertically(animationSpec = tween(180))
        ) {
            LiveVoiceRecordingBar(
                elapsedMs = bridge.voiceElapsedMs,
                waveformBars = bridge.voiceWaveformBars,
                onCancel = bridge.onCancelVoiceRecording,
                onSave = {
                    scope.launch {
                        bridge.onStopVoiceRecordingAndIngest()?.let { att ->
                            onAttachmentsChange(latestAttachments + att, emptyList())
                        }
                    }
                }
            )
        }

        // Visual Attachments Strip (Photos, Motion Photos, Videos)
        AnimatedVisibility(
            visible = visualAttachments.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(visualAttachments, key = { it.id }) { att ->
                    VaultVisualThumbnailCard(
                        attachment = att,
                        mediaVaultManager = bridge.mediaVaultManager,
                        onClick = { lightboxInitialId = att.id },
                        onRemove = {
                            onAttachmentsChange(attachments.filterNot { it.id == att.id }, listOf(att))
                        }
                    )
                }
            }
        }

        // Voice Memo Cards
        AnimatedVisibility(
            visible = audioAttachments.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                audioAttachments.forEach { audioAtt ->
                    VoiceMemoAttachmentCard(
                        attachment = audioAtt,
                        mediaVaultManager = bridge.mediaVaultManager,
                        onRemove = {
                            onAttachmentsChange(attachments.filterNot { it.id == audioAtt.id }, listOf(audioAtt))
                        }
                    )
                }
            }
        }

        // Vault Location & Isolation Footer (high-contrast frosted capsule)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(luma.glassSurface)
                .border(0.8.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = LumaIcons.FolderShield,
                    contentDescription = null,
                    tint = luma.incomeGreen,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = bridge.vaultLocationDesc,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "更换目录",
                style = MaterialTheme.typography.labelSmall,
                color = luma.champagne,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { treePickerLauncher.launch(null) }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }

    // Configurable In-App CameraX Studio (Photo / Live Motion Photo / 720P-4K / HLG & HDR10 Video)
    cameraStudioVideoMode?.let { startWithVideo ->
        LumaCameraStudioDialog(
            initialVideoMode = startWithVideo,
            tempDir = bridge.mediaVaultManager.captureTempDir(),
            onCapturedFile = { capturedFile, isVid ->
                isBusyIngesting = true
                try {
                    bridge.onIngestCapturedTempFile(capturedFile, isVid)?.let { att ->
                        onAttachmentsChange(latestAttachments + att, emptyList())
                    }
                } finally {
                    isBusyIngesting = false
                }
            },
            onFallbackSystemCamera = { isVid -> launchCameraAction(isVid) },
            onShowToast = { msg, _ -> bridge.onShowWarningToast(msg) },
            onDismiss = { cameraStudioVideoMode = null }
        )
    }

    // Full-screen HDR / Dolby Vision / Motion Photo / Video Lightbox
    lightboxInitialId?.let { activeId ->
        MediaLightboxViewer(
            visualAttachments = visualAttachments,
            initialAttachmentId = activeId,
            mediaVaultManager = bridge.mediaVaultManager,
            onDismiss = { lightboxInitialId = null }
        )
    }
}

@Composable
private fun MemoryActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(13.dp))
            .background(if (highlighted) tint.copy(alpha = 0.22f) else luma.glassSurface)
            .border(
                0.75.dp,
                if (highlighted) tint.copy(alpha = 0.65f) else luma.glassBorderSubtle,
                RoundedCornerShape(13.dp)
            )
            .lumaTactilePress(pressedScale = 0.94f) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) tint else luma.textPrimary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun LiveVoiceRecordingBar(
    elapsedMs: Long,
    waveformBars: List<Float>,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    val luma = LocalLumaColors.current
    val pulseTransition = rememberInfiniteTransition(label = "voice_rec_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "rec_dot_alpha"
    )
    val sec = (elapsedMs / 1000L).coerceAtLeast(0L)
    val timeText = String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(luma.expenseCoral.copy(alpha = 0.12f))
            .border(0.9.dp, luma.expenseCoral.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(luma.expenseCoral.copy(alpha = pulseAlpha))
                )
                Text(
                    text = "正在录音…",
                    style = MaterialTheme.typography.labelLarge,
                    color = luma.expenseCoral,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = timeText,
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                color = luma.textPrimary,
                fontWeight = FontWeight.Bold
            )
        }

        // Animated 24-bar Audio Waveform
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
        ) {
            val count = waveformBars.size.coerceAtLeast(1)
            val step = size.width / count.toFloat()
            val barWidth = (step * 0.56f).coerceAtLeast(3f)
            waveformBars.forEachIndexed { idx, amp ->
                val barHeight = (size.height * amp.coerceIn(0.12f, 1f)).coerceAtLeast(4f)
                val x = idx * step + (step - barWidth) * 0.5f
                val y = (size.height - barHeight) * 0.5f
                drawRoundRect(
                    color = luma.expenseCoral.copy(alpha = 0.45f + amp * 0.55f),
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LumaFrostedButton(
                text = "取消",
                tint = luma.textSecondary,
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = "保存这段语音",
                icon = LumaIcons.Stop,
                onClick = onSave,
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("memory_voice_save_btn")
            )
        }
    }
}

@Composable
private fun VaultVisualThumbnailCard(
    attachment: TransactionMediaAttachment,
    mediaVaultManager: MediaVaultManager,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val luma = LocalLumaColors.current
    val cacheKey = remember(attachment.id, attachment.sizeBytes) {
        com.example.media.MediaThumbnailCache.buildKey(attachment.id, attachment.sizeBytes, 420)
    }
    val cachedThumb = remember(cacheKey) { com.example.media.MediaThumbnailCache.get(cacheKey) }
    val thumbBitmap by produceState<Bitmap?>(initialValue = cachedThumb, cacheKey, attachment.vaultUriString) {
        if (value != null) return@produceState
        val decoded = withContext(Dispatchers.IO) {
            if (attachment.isVideo) {
                mediaVaultManager.loadVideoPosterBitmap(attachment)
            } else {
                val file = mediaVaultManager.resolveReadableFile(attachment) ?: return@withContext null
                MediaProbeHelper.decodeHdrCapableBitmap(file, maxDimensionPx = 420).first
            }
        }
        if (decoded != null) {
            com.example.media.MediaThumbnailCache.put(cacheKey, decoded)
            value = decoded
        }
    }

    Box(
        modifier = Modifier
            .size(96.dp)
            .lumaElasticEntrance(index = 0, initialOffsetYDp = 8f, initialScale = 0.92f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
                .background(luma.subtleFill)
                .border(
                    width = if (attachment.hasHdrGainmap) 1.dp else 0.7.dp,
                    color = if (attachment.hasHdrGainmap) luma.champagne.copy(alpha = 0.65f) else luma.glassBorderSubtle,
                    shape = RoundedCornerShape(16.dp)
                )
                .lumaTactilePress(onClick = onClick)
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap!!.asImageBitmap(),
                    contentDescription = attachment.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (attachment.isVideo) LumaIcons.Videocam else LumaIcons.PhotoCamera,
                        contentDescription = null,
                        tint = luma.textTertiary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            if (attachment.isVideo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LumaIcons.PlayArrow,
                        contentDescription = "播放视频",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (attachment.isMotionPhoto) {
                    TinyMediaOverlayPill(text = "LIVE", bg = Color.Black.copy(alpha = 0.65f), fg = Color.White)
                }
                if (attachment.hasNativeHdr) {
                    TinyMediaOverlayPill(
                        text = attachment.hdrBadgeLabel.ifBlank { "HDR" },
                        bg = if (attachment.isDolbyVision) Color(0xFF7B4DFF).copy(alpha = 0.92f) else luma.champagne.copy(alpha = 0.92f),
                        fg = Color.White
                    )
                }
                if (attachment.isVideo && attachment.durationMs > 0L) {
                    TinyMediaOverlayPill(
                        text = attachment.formattedDuration(),
                        bg = Color.Black.copy(alpha = 0.68f),
                        fg = Color.White
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .minimumInteractiveComponentSize()
                .clickable(onClick = onRemove)
                .padding(4.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.68f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "移除该记忆媒体",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun TinyMediaOverlayPill(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.5.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun VoiceMemoAttachmentCard(
    attachment: TransactionMediaAttachment,
    mediaVaultManager: MediaVaultManager,
    onRemove: () -> Unit
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val playbackScope = rememberCoroutineScope()
    var isPlaying by remember(attachment.id) { mutableStateOf(false) }
    var progressRatio by remember(attachment.id) { mutableFloatStateOf(0f) }
    var player by remember(attachment.id) { mutableStateOf<MediaPlayer?>(null) }

    LaunchedEffect(isPlaying, player) {
        while (isPlaying) {
            val mp = player
            if (mp != null) {
                runCatching {
                    val dur = mp.duration.coerceAtLeast(1)
                    progressRatio = (mp.currentPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                }
            }
            delay(80L)
        }
    }

    DisposableEffect(attachment.id) {
        onDispose {
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .lumaElasticEntrance(index = 0, initialOffsetYDp = 8f)
            .clip(RoundedCornerShape(15.dp))
            .background(luma.glassSurface)
            .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(15.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(38.dp)
                .clip(CircleShape)
                .background(if (isPlaying) luma.champagne else luma.warningAmber.copy(alpha = 0.20f))
                .lumaTactilePress {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val cur = player
                    if (isPlaying && cur != null) {
                        runCatching { cur.pause() }
                        isPlaying = false
                    } else if (cur != null) {
                        runCatching { cur.start() }
                        isPlaying = true
                    } else {
                        playbackScope.launch {
                            val file = mediaVaultManager.resolveReadableFile(attachment) ?: return@launch
                            runCatching {
                                MediaPlayer().apply {
                                    setDataSource(file.absolutePath)
                                    setOnPreparedListener {
                                        start()
                                        player = this
                                        isPlaying = true
                                    }
                                    setOnCompletionListener {
                                        isPlaying = false
                                        progressRatio = 0f
                                    }
                                    prepareAsync()
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) LumaIcons.Pause else LumaIcons.PlayArrow,
                contentDescription = if (isPlaying) "暂停语音" else "播放语音",
                tint = if (isPlaying) Color.White else luma.warningAmber,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = attachment.displayName.removeSuffix(".m4a"),
                    style = MaterialTheme.typography.labelLarge,
                    color = luma.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = attachment.formattedDuration(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = luma.textSecondary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(luma.subtleFill)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressRatio.coerceIn(0f, 1f))
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Brush.horizontalGradient(listOf(luma.warningAmber, luma.champagne)))
                )
            }
        }

        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable(onClick = onRemove)
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "删除语音",
                tint = luma.textTertiary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
