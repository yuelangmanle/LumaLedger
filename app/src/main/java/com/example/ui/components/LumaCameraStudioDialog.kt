package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.media.MotionPhotoMuxer
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private enum class CameraStudioMode(val label: String) {
    PHOTO("拍照"),
    VIDEO("录像")
}

private enum class PhotoAspectOption(val label: String, val ratio: Int) {
    RATIO_4_3("4:3", AspectRatio.RATIO_4_3),
    RATIO_16_9("16:9", AspectRatio.RATIO_16_9)
}

private enum class VideoQualityOption(val label: String, val quality: Quality) {
    HD("720P", Quality.HD),
    FHD("1080P", Quality.FHD),
    UHD("4K", Quality.UHD)
}

private enum class VideoHdrOption(val label: String, val dynamicRange: DynamicRange) {
    SDR("SDR", DynamicRange.SDR),
    HLG("HLG HDR", DynamicRange.HLG_10_BIT),
    HDR10("HDR10", DynamicRange.HDR10_10_BIT)
}

/**
 * Configurable In-App CameraX Studio supporting:
 * - Photo mode: Live Motion Photo (muxed JPEG + 1.1s MP4 XMP trailer), 4:3 / 16:9 aspect ratio,
 *   Flash Auto/On/Off, Zoom presets, Tap-to-Focus reticle, Front/Back camera switch.
 * - Video mode: Capability-probed 720P / 1080P / 4K resolution, SDR / HLG / HDR10 dynamic range,
 *   Torch toggle, Mic audio toggle, Live recording timer.
 * - 1-Tap Fallback to System OEM Camera when desired.
 */
@Composable
fun LumaCameraStudioDialog(
    initialVideoMode: Boolean,
    tempDir: File,
    onCapturedFile: suspend (File, isVideo: Boolean) -> Unit,
    onFallbackSystemCamera: (isVideo: Boolean) -> Unit,
    onShowToast: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var mode by remember(initialVideoMode) {
        mutableStateOf(if (initialVideoMode) CameraStudioMode.VIDEO else CameraStudioMode.PHOTO)
    }
    var useFrontCamera by remember { mutableStateOf(false) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var torchEnabled by remember { mutableStateOf(false) }
    var livePhotoEnabled by remember { mutableStateOf(false) }
    var photoAspect by remember { mutableStateOf(PhotoAspectOption.RATIO_4_3) }
    var videoQuality by remember { mutableStateOf(VideoQualityOption.FHD) }
    var videoHdr by remember { mutableStateOf(VideoHdrOption.SDR) }
    var micEnabled by remember { mutableStateOf(true) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }

    var supportedQualities by remember { mutableStateOf(listOf(VideoQualityOption.FHD, VideoQualityOption.HD)) }
    var supportedHdrOptions by remember { mutableStateOf(listOf(VideoHdrOption.SDR)) }
    var liveSupportedOnLens by remember { mutableStateOf(true) }

    var isCapturing by remember { mutableStateOf(false) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var recordingStartMs by remember { mutableLongStateOf(0L) }
    var recordingElapsedMs by remember { mutableLongStateOf(0L) }
    var pendingLiveClipFile by remember { mutableStateOf<File?>(null) }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureUseCase by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCaptureUseCase by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var focusTapPoint by remember { mutableStateOf<Offset?>(null) }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (!granted) {
            micEnabled = false
            onShowToast("未授予麦克风权限，视频将静音录制", true)
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // Recording elapsed ticker
    LaunchedEffect(activeRecording) {
        if (activeRecording != null) {
            while (activeRecording != null) {
                recordingElapsedMs = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L)
                delay(200L)
            }
        } else {
            recordingElapsedMs = 0L
        }
    }

    // Fade tap-to-focus ring after 1.3s
    LaunchedEffect(focusTapPoint) {
        if (focusTapPoint != null) {
            delay(1300L)
            focusTapPoint = null
        }
    }

    // CameraX bind lifecycle whenever mode / lens / ratio / video capability options change
    LaunchedEffect(mode, useFrontCamera, livePhotoEnabled, photoAspect, videoQuality, videoHdr) {
        val provider = runCatching {
            val future = ProcessCameraProvider.getInstance(context)
            suspendCancellableCoroutine<ProcessCameraProvider> { cont ->
                future.addListener(
                    {
                        runCatching { future.get() }
                            .onSuccess { if (cont.isActive) cont.resume(it) }
                            .onFailure { if (cont.isActive) cont.cancel(it) }
                    },
                    ContextCompat.getMainExecutor(context)
                )
            }
        }.getOrNull() ?: return@LaunchedEffect

        val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                AspectRatioStrategy(
                    if (mode == CameraStudioMode.VIDEO) AspectRatio.RATIO_16_9 else photoAspect.ratio,
                    AspectRatioStrategy.FALLBACK_RULE_AUTO
                )
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val imgCap = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setFlashMode(flashMode)
            .setResolutionSelector(resolutionSelector)
            .build()

        val targetDynRange = if (mode == CameraStudioMode.VIDEO) videoHdr.dynamicRange else DynamicRange.SDR
        val targetQuality = if (mode == CameraStudioMode.VIDEO) videoQuality.quality else Quality.HD

        fun buildVideoCap(quality: Quality, dynRange: DynamicRange): VideoCapture<Recorder> {
            val qualitySelector = QualitySelector.fromOrderedList(
                listOf(quality, Quality.FHD, Quality.HD, Quality.LOWEST),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            )
            val recorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .build()
            return VideoCapture.Builder(recorder)
                .setDynamicRange(dynRange)
                .build()
        }

        provider.unbindAll()
        var camera: Camera? = null
        var boundVideo: VideoCapture<Recorder>? = null
        var boundImage: ImageCapture? = null

        if (mode == CameraStudioMode.PHOTO) {
            if (livePhotoEnabled) {
                val liveVidCap = buildVideoCap(Quality.HD, DynamicRange.SDR)
                val dualResult = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap, liveVidCap)
                }
                if (dualResult.isSuccess) {
                    camera = dualResult.getOrNull()
                    boundImage = imgCap
                    boundVideo = liveVidCap
                    liveSupportedOnLens = true
                } else {
                    provider.unbindAll()
                    liveSupportedOnLens = false
                    livePhotoEnabled = false
                    camera = runCatching {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap)
                    }.getOrNull()
                    boundImage = imgCap
                    onShowToast("当前镜头组合不支持双路实况，已切换标准高清拍照", true)
                }
            } else {
                camera = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap)
                }.getOrNull()
                boundImage = imgCap
            }
        } else {
            val vidCap = buildVideoCap(targetQuality, targetDynRange)
            val res = runCatching {
                provider.bindToLifecycle(lifecycleOwner, selector, preview, vidCap)
            }
            if (res.isSuccess) {
                camera = res.getOrNull()
                boundVideo = vidCap
            } else {
                provider.unbindAll()
                videoHdr = VideoHdrOption.SDR
                val fallbackVid = buildVideoCap(Quality.FHD, DynamicRange.SDR)
                camera = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, fallbackVid)
                }.getOrNull()
                boundVideo = fallbackVid
                onShowToast("当前镜头不支持该 HDR 视频规格，已自动回退 SDR 1080P", true)
            }
        }

        boundCamera = camera
        imageCaptureUseCase = boundImage
        videoCaptureUseCase = boundVideo

        camera?.cameraInfo?.let { info ->
            info.zoomState.value?.let { z ->
                minZoom = z.minZoomRatio
                maxZoom = z.maxZoomRatio
                zoomRatio = zoomRatio.coerceIn(minZoom, maxZoom)
                runCatching { camera.cameraControl.setZoomRatio(zoomRatio) }
            }
            runCatching {
                val caps = Recorder.getVideoCapabilities(info)
                val dynList = buildList {
                    add(VideoHdrOption.SDR)
                    if (caps.supportedDynamicRanges.contains(DynamicRange.HLG_10_BIT)) add(VideoHdrOption.HLG)
                    if (caps.supportedDynamicRanges.contains(DynamicRange.HDR10_10_BIT)) add(VideoHdrOption.HDR10)
                }
                supportedHdrOptions = dynList
                if (videoHdr !in dynList) videoHdr = VideoHdrOption.SDR

                val qList = caps.getSupportedQualities(videoHdr.dynamicRange)
                val mappedQualities = buildList {
                    if (Quality.HD in qList) add(VideoQualityOption.HD)
                    if (Quality.FHD in qList) add(VideoQualityOption.FHD)
                    if (Quality.UHD in qList) add(VideoQualityOption.UHD)
                }.ifEmpty { listOf(VideoQualityOption.FHD, VideoQualityOption.HD) }
                supportedQualities = mappedQualities
                if (videoQuality !in mappedQualities) {
                    videoQuality = mappedQualities.last()
                }
            }
        }
    }

    // Apply flash / torch / zoom updates immediately without rebinding
    LaunchedEffect(flashMode) {
        imageCaptureUseCase?.flashMode = flashMode
    }
    LaunchedEffect(torchEnabled, boundCamera) {
        runCatching { boundCamera?.cameraControl?.enableTorch(torchEnabled) }
    }
    LaunchedEffect(zoomRatio, boundCamera) {
        runCatching {
            boundCamera?.cameraControl?.setZoomRatio(zoomRatio.coerceIn(minZoom, maxZoom))
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
        }
    }

    fun capturePhotoAction() {
        val imgCap = imageCaptureUseCase ?: return
        if (isCapturing) return
        isCapturing = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

        val stillFile = File(tempDir, "cam_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(5)}.jpg")
        val vidCap = videoCaptureUseCase

        if (livePhotoEnabled && vidCap != null) {
            val clipFile = File(tempDir, "liveclip_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(5)}.mp4")
            pendingLiveClipFile = clipFile
            val clipOut = FileOutputOptions.Builder(clipFile).build()
            @SuppressLint("MissingPermission")
            val pendingRec = vidCap.output.prepareRecording(context, clipOut).apply {
                if (hasAudioPermission && micEnabled) withAudioEnabled()
            }
            var liveFinalizeFile: File? = null
            var recStopped = false

            val rec = pendingRec.start(ContextCompat.getMainExecutor(context)) { event ->
                if (event is VideoRecordEvent.Finalize) {
                    liveFinalizeFile = if (!event.hasError() && clipFile.exists() && clipFile.length() > 1024L) clipFile else null
                    recStopped = true
                }
            }

            scope.launch {
                // Capture ~1.1s motion clip around the shutter press
                delay(550L)
                val stillOk = suspendCancellableCoroutine<Boolean> { cont ->
                    val outputOpts = ImageCapture.OutputFileOptions.Builder(stillFile).build()
                    imgCap.takePicture(
                        outputOpts,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                if (cont.isActive) cont.resume(true)
                            }
                            override fun onError(exception: ImageCaptureException) {
                                if (cont.isActive) cont.resume(false)
                            }
                        }
                    )
                }
                delay(550L)
                runCatching { rec.stop() }
                var waitMs = 0
                while (!recStopped && waitMs < 2000) {
                    delay(50L)
                    waitMs += 50
                }
                try {
                    if (stillOk && stillFile.exists()) {
                        val readyClip = liveFinalizeFile
                        val finalOut = if (readyClip != null) {
                            val muxFile = File(tempDir, "live_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(5)}.jpg")
                            val offset = withContext(Dispatchers.IO) {
                                MotionPhotoMuxer.muxJpegWithMotionVideo(stillFile, readyClip, muxFile)
                            }
                            if (offset > 0L && muxFile.exists()) {
                                stillFile.delete()
                                readyClip.delete()
                                muxFile
                            } else {
                                readyClip.delete()
                                stillFile
                            }
                        } else {
                            clipFile.delete()
                            stillFile
                        }
                        onCapturedFile(finalOut, false)
                        onDismiss()
                    } else {
                        stillFile.delete()
                        clipFile.delete()
                        onShowToast("拍照失败，请重试", true)
                    }
                } finally {
                    pendingLiveClipFile = null
                    isCapturing = false
                }
            }
        } else {
            val outputOpts = ImageCapture.OutputFileOptions.Builder(stillFile).build()
            imgCap.takePicture(
                outputOpts,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        scope.launch {
                            try {
                                onCapturedFile(stillFile, false)
                                onDismiss()
                            } finally {
                                isCapturing = false
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        stillFile.delete()
                        isCapturing = false
                        onShowToast("拍照失败：${exception.message ?: "未知错误"}", true)
                    }
                }
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun toggleVideoRecording() {
        val currentRec = activeRecording
        if (currentRec != null) {
            runCatching { currentRec.stop() }
            activeRecording = null
            return
        }
        val vidCap = videoCaptureUseCase ?: return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val outFile = File(tempDir, "vid_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(5)}.mp4")
        val outOpts = FileOutputOptions.Builder(outFile).build()
        val pending = vidCap.output.prepareRecording(context, outOpts).apply {
            if (hasAudioPermission && micEnabled) withAudioEnabled()
        }
        recordingStartMs = System.currentTimeMillis()
        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    if (!event.hasError() && outFile.exists() && outFile.length() > 1024L) {
                        scope.launch {
                            isCapturing = true
                            try {
                                onCapturedFile(outFile, true)
                                onDismiss()
                            } finally {
                                isCapturing = false
                            }
                        }
                    } else {
                        outFile.delete()
                        onShowToast("视频录制未保存", true)
                    }
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isCapturing && activeRecording == null) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
        BackHandler {
            if (activeRecording != null) {
                runCatching { activeRecording?.stop() }
            } else if (!isCapturing) {
                onDismiss()
            }
        }

        val density = LocalDensity.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            // Live CameraX Preview Surface with tap-to-focus
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
                update = { pv ->
                    pv.setOnTouchListener { v, motionEvent ->
                        if (motionEvent.action == MotionEvent.ACTION_UP) {
                            v.performClick()
                            val offset = Offset(motionEvent.x, motionEvent.y)
                            focusTapPoint = offset
                            val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            ).setAutoCancelDuration(2, TimeUnit.SECONDS).build()
                            runCatching { boundCamera?.cameraControl?.startFocusAndMetering(action) }
                        }
                        true
                    }
                }
            )

            // Focus Reticle
            AnimatedVisibility(
                visible = focusTapPoint != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                focusTapPoint?.let { pt ->
                    val halfPx = with(density) { 30.dp.toPx() }
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((pt.x - halfPx).roundToInt(), (pt.y - halfPx).roundToInt()) }
                            .size(60.dp)
                            .border(1.5.dp, luma.champagne, RoundedCornerShape(14.dp))
                    )
                }
            }

            // Top Pro Camera Parameter Bar
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { if (!isCapturing && activeRecording == null) onDismiss() },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                            .testTag("camera_studio_close_btn")
                    ) {
                        Icon(LumaIcons.Close, contentDescription = "关闭相机", tint = Color.White)
                    }

                    // Recording Timer or Mode Specs Pill
                    if (activeRecording != null) {
                        val sec = recordingElapsedMs / 1000L
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFD93B2B).copy(alpha = 0.90f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                            Text(
                                text = String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (mode == CameraStudioMode.PHOTO) {
                                // Flash Auto/On/Off cycle
                                val flashLabel = when (flashMode) {
                                    ImageCapture.FLASH_MODE_ON -> "闪光开"
                                    ImageCapture.FLASH_MODE_OFF -> "闪光关"
                                    else -> "闪光自动"
                                }
                                StudioTopChip(
                                    text = flashLabel,
                                    active = flashMode == ImageCapture.FLASH_MODE_ON,
                                    onClick = {
                                        flashMode = when (flashMode) {
                                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                            else -> ImageCapture.FLASH_MODE_AUTO
                                        }
                                    }
                                )
                                // Live Motion Photo Toggle
                                StudioTopChip(
                                    text = if (livePhotoEnabled) "实况 LIVE ✓" else "实况 LIVE",
                                    active = livePhotoEnabled,
                                    accent = luma.champagne,
                                    onClick = {
                                        if (liveSupportedOnLens || !livePhotoEnabled) {
                                            livePhotoEnabled = !livePhotoEnabled
                                        }
                                    },
                                    modifier = Modifier.testTag("camera_studio_live_toggle")
                                )
                            } else {
                                StudioTopChip(
                                    text = if (torchEnabled) "补光常亮" else "补光关",
                                    active = torchEnabled,
                                    onClick = { torchEnabled = !torchEnabled }
                                )
                                StudioTopChip(
                                    text = if (micEnabled && hasAudioPermission) "收音开" else "静音",
                                    active = micEnabled && hasAudioPermission,
                                    onClick = {
                                        if (!hasAudioPermission) {
                                            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            micEnabled = !micEnabled
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Fallback to Device Stock OEM Camera
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.56f))
                            .border(0.7.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            .clickable(enabled = activeRecording == null && !isCapturing) {
                                val isVid = mode == CameraStudioMode.VIDEO
                                onDismiss()
                                onFallbackSystemCamera(isVid)
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("camera_studio_system_fallback")
                    ) {
                        Text(
                            text = "系统相机",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Secondary Configurable Spec Strip (Aspect Ratio OR Resolution + HDR Format)
                if (activeRecording == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (mode == CameraStudioMode.PHOTO) {
                            PhotoAspectOption.entries.forEach { opt ->
                                StudioTopChip(
                                    text = opt.label,
                                    active = photoAspect == opt,
                                    onClick = { photoAspect = opt }
                                )
                            }
                        } else {
                            supportedQualities.forEach { qOpt ->
                                StudioTopChip(
                                    text = qOpt.label,
                                    active = videoQuality == qOpt,
                                    onClick = { videoQuality = qOpt }
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            supportedHdrOptions.forEach { hdrOpt ->
                                StudioTopChip(
                                    text = hdrOpt.label,
                                    active = videoHdr == hdrOpt,
                                    accent = luma.champagne,
                                    onClick = { videoHdr = hdrOpt }
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Zoom Presets + Mode Switcher + Shutter Row
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Zoom factor pills
                val zoomPresets = remember(minZoom, maxZoom) {
                    buildList {
                        if (minZoom <= 0.72f) add(0.6f)
                        add(1.0f)
                        if (maxZoom >= 2.0f) add(2.0f)
                        if (maxZoom >= 3.0f) add(3.0f)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    zoomPresets.forEach { preset ->
                        val active = kotlin.math.abs(zoomRatio - preset) < 0.18f
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(if (active) luma.champagne else Color.White.copy(alpha = 0.14f))
                                .clickable { zoomRatio = preset.coerceIn(minZoom, maxZoom) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (preset == 1.0f) "1x" else String.format(Locale.US, "%.1fx", preset),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = if (active) Color.Black else Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Photo vs Video mode selector
                if (activeRecording == null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CameraStudioMode.entries.forEach { m ->
                            val selected = mode == m
                            Text(
                                text = m.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) luma.champagne else Color.White.copy(alpha = 0.65f),
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { mode = m }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Shutter Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(48.dp)) // Balanced spacer

                    // Center Shutter / Record Button
                    Box(
                        modifier = Modifier
                            .size(74.dp)
                            .clip(CircleShape)
                            .border(3.dp, Color.White, CircleShape)
                            .clickable(enabled = !isCapturing) {
                                if (mode == CameraStudioMode.PHOTO) {
                                    capturePhotoAction()
                                } else {
                                    toggleVideoRecording()
                                }
                            }
                            .padding(6.dp)
                            .testTag("camera_studio_shutter_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            isCapturing -> CircularProgressIndicator(
                                color = luma.champagne,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp)
                            )
                            mode == CameraStudioMode.VIDEO && activeRecording != null -> Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFE53935))
                            )
                            mode == CameraStudioMode.VIDEO -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(Color(0xFFE53935))
                            )
                            else -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(if (livePhotoEnabled) luma.champagne else Color.White)
                            )
                        }
                    }

                    // Flip Front / Back Camera
                    IconButton(
                        onClick = { if (activeRecording == null) useFrontCamera = !useFrontCamera },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Icon(LumaIcons.FlipCamera, contentDescription = "切换前后镜头", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTopChip(
    text: String,
    active: Boolean,
    accent: Color = Color.White,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) accent.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.50f))
            .border(
                width = if (active) 1.dp else 0.7.dp,
                color = if (active) accent else Color.White.copy(alpha = 0.24f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) accent else Color.White,
            fontWeight = FontWeight.SemiBold
        )
    }
}
