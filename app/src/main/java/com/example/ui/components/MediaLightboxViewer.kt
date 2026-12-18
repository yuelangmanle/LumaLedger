package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.media.MediaKind
import com.example.media.MediaProbeHelper
import com.example.media.MediaVaultManager
import com.example.media.TransactionMediaAttachment
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * Full-screen Edge-to-Edge HDR Lightbox for Photos, Live/Motion Photos, and Videos.
 * - Boosts Window colorMode to COLOR_MODE_HDR when viewing Ultra HDR gainmap photos or HDR video (API 26+).
 * - Supports double-tap spring zoom, multi-touch pinch-to-zoom, pan, swipe-between-items, and vertical drag-to-dismiss.
 * - Plays embedded MP4 trailers on Motion Photos when pressing/holding or toggling the `LIVE 实况` pill.
 */
@Composable
fun MediaLightboxViewer(
    visualAttachments: List<TransactionMediaAttachment>,
    initialAttachmentId: String,
    mediaVaultManager: MediaVaultManager,
    onDismiss: () -> Unit
) {
    if (visualAttachments.isEmpty()) {
        onDismiss()
        return
    }
    val initialPage = remember(visualAttachments, initialAttachmentId) {
        visualAttachments.indexOfFirst { it.id == initialAttachmentId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { visualAttachments.size })
    val currentItem = visualAttachments.getOrElse(pagerState.currentPage) { visualAttachments.first() }
    val context = LocalContext.current
    val luma = LocalLumaColors.current

    var showChrome by remember { mutableStateOf(true) }
    var currentZoomScale by remember(pagerState.currentPage) { mutableFloatStateOf(1f) }
    var dismissDragY by remember { mutableFloatStateOf(0f) }
    var softwareHdrBoost by remember(currentItem.id) { mutableStateOf(false) }

    // Enable hardware Ultra HDR window color mode dynamically when viewing native HDR OR SDR boost
    val needsHdrWindow = currentItem.hasNativeHdr || softwareHdrBoost
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity, needsHdrWindow) {
        val win = activity?.window
        val prevMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && win != null) {
            win.colorMode
        } else 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && win != null && needsHdrWindow) {
            runCatching { win.colorMode = ActivityInfo.COLOR_MODE_HDR }
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && win != null) {
                runCatching { win.colorMode = prevMode }
            }
        }
    }

    val backdropAlpha = (1f - (abs(dismissDragY) / 560f)).coerceIn(0.28f, 1f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect(forceDarkSystemBars = true)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha))
                .testTag("media_lightbox_root")
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = currentZoomScale <= 1.05f && abs(dismissDragY) < 4f,
                modifier = Modifier.fillMaxSize()
            ) { pageIdx ->
                val item = visualAttachments[pageIdx]
                val isCurrentPage = pageIdx == pagerState.currentPage
                when (item.kind) {
                    MediaKind.VIDEO -> {
                        LightboxVideoPage(
                            attachment = item,
                            isCurrentPage = isCurrentPage,
                            mediaVaultManager = mediaVaultManager,
                            showChrome = showChrome,
                            onToggleChrome = { showChrome = !showChrome }
                        )
                    }
                    MediaKind.PHOTO, MediaKind.MOTION_PHOTO -> {
                        LightboxImageOrMotionPage(
                            attachment = item,
                            isCurrentPage = isCurrentPage,
                            mediaVaultManager = mediaVaultManager,
                            applySoftwareHdrBoost = !item.hasNativeHdr && softwareHdrBoost,
                            onZoomChanged = { z ->
                                if (isCurrentPage) currentZoomScale = z
                            },
                            onVerticalDragUpdate = { dy -> dismissDragY = dy },
                            onVerticalDismiss = onDismiss,
                            onSingleTap = { showChrome = !showChrome },
                            dismissDragY = if (isCurrentPage) dismissDragY else 0f
                        )
                    }
                    MediaKind.AUDIO -> Unit
                }
            }

            // Top Chrome Overlay
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .testTag("lightbox_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭预览",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (currentItem.hasNativeHdr) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(luma.champagne.copy(alpha = 0.28f))
                                    .border(0.8.dp, luma.champagne.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${currentItem.hdrBadgeLabel} · 原生",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else if (!currentItem.isVideo) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (softwareHdrBoost) luma.champagne.copy(alpha = 0.28f)
                                        else Color.White.copy(alpha = 0.14f)
                                    )
                                    .border(
                                        0.8.dp,
                                        if (softwareHdrBoost) luma.champagne else Color.White.copy(alpha = 0.35f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable { softwareHdrBoost = !softwareHdrBoost }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (softwareHdrBoost) "HDR 增强 · 开" else "SDR · HDR 增强",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (softwareHdrBoost) luma.champagne else Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (currentItem.isMotionPhoto) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "LIVE 实况 · 长按播放",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (visualAttachments.size > 1) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${visualAttachments.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Bottom File Caption Bar (for non-video items or compact footer)
            AnimatedVisibility(
                visible = showChrome && !currentItem.isVideo,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = currentItem.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaParts = buildList {
                        if (currentItem.width > 0 && currentItem.height > 0) {
                            add("${currentItem.width}×${currentItem.height}")
                        }
                        if (currentItem.sizeBytes > 0L) {
                            add(formatFileSizeLabel(currentItem.sizeBytes))
                        }
                        add("独立 .nomedia 加密隔离库")
                    }.joinToString(" · ")
                    Text(
                        text = metaParts,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.70f)
                    )
                }
            }
        }
    }
}

@Composable
private fun LightboxImageOrMotionPage(
    attachment: TransactionMediaAttachment,
    isCurrentPage: Boolean,
    mediaVaultManager: MediaVaultManager,
    applySoftwareHdrBoost: Boolean,
    onZoomChanged: (Float) -> Unit,
    onVerticalDragUpdate: (Float) -> Unit,
    onVerticalDismiss: () -> Unit,
    onSingleTap: () -> Unit,
    dismissDragY: Float
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val bitmapPair by produceState<Pair<Bitmap?, Boolean>?>(initialValue = null, attachment.id) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val file = mediaVaultManager.resolveReadableFile(attachment) ?: return@withContext null
            MediaProbeHelper.decodeHdrCapableBitmap(file, maxDimensionPx = 2560)
        }
    }

    val motionVideoFile by produceState<File?>(initialValue = null, attachment.id, attachment.isMotionPhoto) {
        value = if (attachment.isMotionPhoto) {
            mediaVaultManager.resolveMotionVideoFile(attachment)
        } else null
    }

    val zoomAnim = remember(attachment.id) { Animatable(1f) }
    var panOffset by remember(attachment.id) { mutableStateOf(Offset.Zero) }
    var isPlayingLive by remember(attachment.id) { mutableStateOf(false) }

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) {
            isPlayingLive = false
            zoomAnim.snapTo(1f)
            panOffset = Offset.Zero
        }
    }

    LaunchedEffect(zoomAnim.value) {
        onZoomChanged(zoomAnim.value)
    }

    val liveBloomScale by animateFloatAsState(
        targetValue = if (isPlayingLive) 1.035f else 1f,
        animationSpec = LumaMotionSpecs.MediaBloom,
        label = "motion_live_bloom"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(attachment.id, motionVideoFile) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        scope.launch {
                            val target = if (zoomAnim.value > 1.25f) 1f else 2.5f
                            if (target <= 1.05f) panOffset = Offset.Zero
                            zoomAnim.animateTo(target, LumaMotionSpecs.MediaBloom)
                        }
                    },
                    onLongPress = {
                        if (motionVideoFile != null && zoomAnim.value <= 1.08f) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            isPlayingLive = true
                        }
                    },
                    onPress = {
                        tryAwaitRelease()
                        if (isPlayingLive) {
                            isPlayingLive = false
                        }
                    }
                )
            }
            .pointerInput(attachment.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var verticalAccum = 0f
                    var activeVerticalDismiss = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) {
                            if (activeVerticalDismiss) {
                                if (abs(verticalAccum) > 150f) {
                                    onVerticalDragUpdate(0f)
                                    onVerticalDismiss()
                                } else {
                                    onVerticalDragUpdate(0f)
                                }
                            }
                            break
                        }
                        if (pressedCount >= 2) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextZoom = (zoomAnim.value * zoomChange).coerceIn(1f, 4f)
                            scope.launch { zoomAnim.snapTo(nextZoom) }
                            if (nextZoom > 1.02f) {
                                panOffset += panChange
                            } else {
                                panOffset = Offset.Zero
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (zoomAnim.value > 1.06f) {
                            val panChange = event.calculatePan()
                            panOffset += panChange
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            val pan = event.calculatePan()
                            if (!activeVerticalDismiss && abs(pan.y) > abs(pan.x) * 1.4f && abs(pan.y) > 8f) {
                                activeVerticalDismiss = true
                            }
                            if (activeVerticalDismiss) {
                                verticalAccum += pan.y
                                onVerticalDragUpdate(verticalAccum)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmapPair?.first
        if (bmp == null) {
            CircularProgressIndicator(color = luma.champagne, strokeWidth = 2.5.dp)
        } else {
            val contentModifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = zoomAnim.value * liveBloomScale
                    scaleX = s
                    scaleY = s
                    translationX = panOffset.x
                    translationY = panOffset.y + dismissDragY
                }

            val hdrColorFilter = remember(applySoftwareHdrBoost) {
                if (!applySoftwareHdrBoost) null
                else {
                    // Gentle highlight crispness + tonal micro-contrast only for SDR photos
                    val m = ColorMatrix().apply {
                        setToSaturation(1.08f)
                    }
                    val arr = m.values
                    arr[0] *= 1.07f; arr[4] = 4f
                    arr[6] *= 1.07f; arr[9] = 4f
                    arr[12] *= 1.07f; arr[14] = 4f
                    ColorFilter.colorMatrix(m)
                }
            }

            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = attachment.displayName,
                contentScale = ContentScale.Fit,
                colorFilter = hdrColorFilter,
                modifier = contentModifier
            )

            // Embedded Motion Photo MP4 playback overlay sized identically to the fitted still frame
            if (isPlayingLive && motionVideoFile != null && isCurrentPage) {
                val stillRatio = remember(bmp.width, bmp.height) {
                    if (bmp.width > 0 && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 3f / 4f
                }
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else stillRatio
                    val fitW = if (stillRatio > containerRatio) maxWidth else maxHeight * stillRatio
                    val fitH = if (stillRatio > containerRatio) maxWidth / stillRatio else maxHeight
                    Box(
                        modifier = Modifier
                            .width(fitW)
                            .height(fitH)
                            .graphicsLayer {
                                val s = zoomAnim.value * liveBloomScale
                                scaleX = s
                                scaleY = s
                                translationX = panOffset.x
                                translationY = panOffset.y + dismissDragY
                            }
                    ) {
                        AutoPlayingLoopVideoSurface(
                            videoFile = motionVideoFile!!,
                            muted = false,
                            onFinished = { isPlayingLive = false },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // Interactive Floating LIVE toggle pill for Motion Photos
        if (attachment.isMotionPhoto && motionVideoFile != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (isPlayingLive) luma.champagne.copy(alpha = 0.88f) else Color.Black.copy(alpha = 0.56f)
                    )
                    .border(
                        0.9.dp,
                        if (isPlayingLive) Color.White else luma.champagne.copy(alpha = 0.65f),
                        RoundedCornerShape(18.dp)
                    )
                    .lumaTactilePress {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isPlayingLive = !isPlayingLive
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = LumaIcons.MotionPhoto,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isPlayingLive) "实况播放中…" else "播放实况",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoPlayingLoopVideoSurface(
    videoFile: File,
    muted: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playerHolder = remember(videoFile.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(videoFile.absolutePath) {
        onDispose {
            runCatching { playerHolder.value?.stop() }
            runCatching { playerHolder.value?.release() }
            playerHolder.value = null
        }
    }

    val videoDisplayRatio by produceState<Float?>(initialValue = null, videoFile.absolutePath) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            MediaProbeHelper.probeVideoDisplayAspectRatio(videoFile)
        }
    }

    fun applyCenterCropMatrix(textureView: TextureView, viewW: Int, viewH: Int, videoRatio: Float?) {
        if (viewW <= 0 || viewH <= 0 || videoRatio == null || videoRatio <= 0f) return
        val viewRatio = viewW.toFloat() / viewH.toFloat()
        val scaleX: Float
        val scaleY: Float
        if (videoRatio > viewRatio) {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
        val matrix = Matrix().apply {
            setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        }
        textureView.setTransform(matrix)
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        val tv = this@apply
                        applyCenterCropMatrix(tv, width, height, videoDisplayRatio)
                        val s = Surface(surface)
                        runCatching {
                            val mp = MediaPlayer().apply {
                                setDataSource(videoFile.absolutePath)
                                setSurface(s)
                                isLooping = false
                                val vol = if (muted) 0f else 1f
                                setVolume(vol, vol)
                                setOnVideoSizeChangedListener { _, vw, vh ->
                                    val fallback = if (vw > 0 && vh > 0) vw.toFloat() / vh.toFloat() else null
                                    tv.post {
                                        applyCenterCropMatrix(tv, tv.width, tv.height, videoDisplayRatio ?: fallback)
                                    }
                                }
                                setOnPreparedListener {
                                    tv.post {
                                        applyCenterCropMatrix(tv, tv.width, tv.height, videoDisplayRatio)
                                    }
                                    start()
                                }
                                setOnCompletionListener { onFinished() }
                                prepareAsync()
                            }
                            playerHolder.value = mp
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                        applyCenterCropMatrix(this@apply, width, height, videoDisplayRatio)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        runCatching { playerHolder.value?.release() }
                        playerHolder.value = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        },
        update = { tv ->
            applyCenterCropMatrix(tv, tv.width, tv.height, videoDisplayRatio)
        },
        modifier = modifier
    )
}

@Composable
private fun LightboxVideoPage(
    attachment: TransactionMediaAttachment,
    isCurrentPage: Boolean,
    mediaVaultManager: MediaVaultManager,
    showChrome: Boolean,
    onToggleChrome: () -> Unit
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val videoFile by produceState<File?>(initialValue = null, attachment.id) {
        value = mediaVaultManager.resolveReadableFile(attachment)
    }
    val posterBitmap by produceState<Bitmap?>(initialValue = null, attachment.id) {
        value = mediaVaultManager.loadVideoPosterBitmap(attachment)
    }

    var isPlaying by remember(attachment.id) { mutableStateOf(false) }
    var isMuted by remember(attachment.id) { mutableStateOf(false) }
    var durationMs by remember(attachment.id) { mutableIntStateOf(attachment.durationMs.toInt().coerceAtLeast(0)) }
    var currentPosMs by remember(attachment.id) { mutableIntStateOf(0) }
    var firstFrameRendered by remember(attachment.id) { mutableStateOf(false) }
    var mediaPlayerRef by remember(attachment.id) { mutableStateOf<MediaPlayer?>(null) }

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) {
            runCatching {
                if (mediaPlayerRef?.isPlaying == true) {
                    mediaPlayerRef?.pause()
                }
            }
            isPlaying = false
        }
    }

    LaunchedEffect(isPlaying, mediaPlayerRef) {
        while (isPlaying) {
            val mp = mediaPlayerRef
            if (mp != null) {
                runCatching { currentPosMs = mp.currentPosition }
            }
            delay(120L)
        }
    }

    DisposableEffect(attachment.id) {
        onDispose {
            runCatching { mediaPlayerRef?.stop() }
            runCatching { mediaPlayerRef?.release() }
            mediaPlayerRef = null
        }
    }

    val probedVideoRatio by produceState<Float?>(initialValue = null, videoFile?.absolutePath) {
        val file = videoFile ?: return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            MediaProbeHelper.probeVideoDisplayAspectRatio(file)
        }
    }

    val aspect = remember(probedVideoRatio, posterBitmap, attachment.width, attachment.height) {
        val posterRatio = posterBitmap?.let { bmp ->
            if (bmp.width > 0 && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else null
        }
        val storedRatio = if (attachment.width > 0 && attachment.height > 0) {
            attachment.width.toFloat() / attachment.height.toFloat()
        } else null
        (probedVideoRatio ?: posterRatio ?: storedRatio ?: (9f / 16f)).coerceIn(0.38f, 2.6f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleChrome
            ),
        contentAlignment = Alignment.Center
    ) {
        if (videoFile != null) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else aspect
                val fitW = if (aspect > containerRatio) maxWidth else maxHeight * aspect
                val fitH = if (aspect > containerRatio) maxWidth / aspect else maxHeight
                Box(
                    modifier = Modifier
                        .width(fitW)
                        .height(fitH),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(surfaceHolder: SurfaceHolder) {
                                        runCatching {
                                            val mp = MediaPlayer().apply {
                                                setDataSource(videoFile!!.absolutePath)
                                                setDisplay(surfaceHolder)
                                                setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                                                val v = if (isMuted) 0f else 1f
                                                setVolume(v, v)
                                                setOnPreparedListener {
                                                    durationMs = duration.coerceAtLeast(1)
                                                    if (isCurrentPage) {
                                                        start()
                                                        isPlaying = true
                                                    }
                                                }
                                                setOnInfoListener { _, what, _ ->
                                                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                                        firstFrameRendered = true
                                                    }
                                                    false
                                                }
                                                setOnVideoSizeChangedListener { _, w, h ->
                                                    if (w > 0 && h > 0 && isPlaying) {
                                                        firstFrameRendered = true
                                                    }
                                                }
                                                setOnCompletionListener {
                                                    isPlaying = false
                                                    currentPosMs = 0
                                                }
                                                prepareAsync()
                                            }
                                            mediaPlayerRef = mp
                                        }
                                    }

                                    override fun surfaceChanged(
                                        surfaceHolder: SurfaceHolder,
                                        format: Int,
                                        width: Int,
                                        height: Int
                                    ) = Unit

                                    override fun surfaceDestroyed(surfaceHolder: SurfaceHolder) {
                                        runCatching { mediaPlayerRef?.release() }
                                        mediaPlayerRef = null
                                    }
                                })
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!firstFrameRendered && posterBitmap != null) {
                        Image(
                            bitmap = posterBitmap!!.asImageBitmap(),
                            contentDescription = attachment.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        } else {
            CircularProgressIndicator(color = luma.champagne, strokeWidth = 2.5.dp)
        }

        // Video Controls Bottom Scrubber Bar
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))
                    )
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val safeMax = durationMs.coerceAtLeast(1).toFloat()
                Slider(
                    value = currentPosMs.toFloat().coerceIn(0f, safeMax),
                    onValueChange = { pos ->
                        currentPosMs = pos.toInt()
                        runCatching { mediaPlayerRef?.seekTo(pos.toInt()) }
                    },
                    valueRange = 0f..safeMax,
                    colors = SliderDefaults.colors(
                        thumbColor = luma.champagne,
                        activeTrackColor = luma.champagne,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val mp = mediaPlayerRef ?: return@IconButton
                                runCatching {
                                    if (mp.isPlaying) {
                                        mp.pause()
                                        isPlaying = false
                                    } else {
                                        mp.start()
                                        isPlaying = true
                                    }
                                }
                            },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                imageVector = if (isPlaying) LumaIcons.Pause else LumaIcons.PlayArrow,
                                contentDescription = if (isPlaying) "暂停视频" else "播放视频",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            text = "${formatMs(currentPosMs.toLong())} / ${formatMs(durationMs.toLong())}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = Color.White
                        )
                    }
                    IconButton(
                        onClick = {
                            isMuted = !isMuted
                            val v = if (isMuted) 0f else 1f
                            runCatching { mediaPlayerRef?.setVolume(v, v) }
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Icon(
                            imageVector = if (isMuted) LumaIcons.VolumeOff else LumaIcons.VolumeUp,
                            contentDescription = if (isMuted) "取消静音" else "静音",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var cur: Context? = this
    while (cur is ContextWrapper) {
        if (cur is Activity) return cur
        cur = cur.baseContext
    }
    return null
}

private fun formatMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)
}

private fun formatFileSizeLabel(bytes: Long): String {
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}
