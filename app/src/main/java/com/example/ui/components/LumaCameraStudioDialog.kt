package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.util.Range
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.media.CameraOpticsMath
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
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class ProCameraMode(val label: String) {
    PHOTO("拍照"),
    LIVE("实况"),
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
 * Pro-Grade Camera & Video Studio (v5.9.0):
 * - Zero-truncation structured Column architecture (`Top Pro Bar` + `weight(1f) Viewfinder` + `Guaranteed-Visible Bottom Control Deck`).
 * - Hardware-probed optics via Camera2 Interop: real `minZoom..maxZoom`, 35mm-eq focal length readout (`14mm / 24mm / 48mm...`),
 *   real supported Video FPS (`24 / 30 / 60 fps`), Resolution (`720P / 1080P / 4K`), and HDR (`SDR / HLG / HDR10`).
 * - Tactile interactive **Focal-Length Zoom Dial Wheel (焦段轮盘)** with logarithmic precision, haptic detents, and pinch-to-zoom.
 * - Tap-to-focus with animated spring reticle, EV exposure compensation slider, rule-of-thirds composition grid,
 *   Live Motion Photo muxing, and 1-tap OEM System Camera handoff.
 */
@OptIn(ExperimentalCamera2Interop::class)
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
        mutableStateOf(if (initialVideoMode) ProCameraMode.VIDEO else ProCameraMode.PHOTO)
    }
    var useFrontCamera by remember { mutableStateOf(false) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var torchEnabled by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(true) }
    var photoAspect by remember { mutableStateOf(PhotoAspectOption.RATIO_4_3) }
    var videoQuality by remember { mutableStateOf(VideoQualityOption.FHD) }
    var videoHdr by remember { mutableStateOf(VideoHdrOption.SDR) }
    var videoFps by remember { mutableIntStateOf(30) }
    var micEnabled by remember { mutableStateOf(true) }

    // Hardware-probed optical & exposure parameters
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var baseEqFocalMm by remember { mutableFloatStateOf(24f) }
    var supportedFpsOptions by remember { mutableStateOf(listOf(30)) }
    var supportedQualities by remember { mutableStateOf(listOf(VideoQualityOption.FHD, VideoQualityOption.HD)) }
    var supportedHdrOptions by remember { mutableStateOf(listOf(VideoHdrOption.SDR)) }
    var liveSupportedOnLens by remember { mutableStateOf(true) }

    var evMin by remember { mutableIntStateOf(0) }
    var evMax by remember { mutableIntStateOf(0) }
    var evIndex by remember { mutableIntStateOf(0) }
    var evPanelOpen by remember { mutableStateOf(false) }

    var isCapturing by remember { mutableStateOf(false) }
    var shutterFlashAlpha by remember { mutableFloatStateOf(0f) }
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

    val currentZoom by rememberUpdatedState(zoomRatio)
    val currentMinZoom by rememberUpdatedState(minZoom)
    val currentMaxZoom by rememberUpdatedState(maxZoom)

    // Recording elapsed timer
    LaunchedEffect(activeRecording) {
        if (activeRecording != null) {
            while (activeRecording != null) {
                recordingElapsedMs = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L)
                delay(150L)
            }
        } else {
            recordingElapsedMs = 0L
        }
    }

    // Auto-fade focus reticle
    LaunchedEffect(focusTapPoint) {
        if (focusTapPoint != null) {
            delay(1400L)
            focusTapPoint = null
        }
    }

    // Bind CameraX whenever camera configuration changes & probe REAL Camera2 optical specs
    LaunchedEffect(mode, useFrontCamera, photoAspect, videoQuality, videoHdr, videoFps) {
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
                    if (mode == ProCameraMode.VIDEO) AspectRatio.RATIO_16_9 else photoAspect.ratio,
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

        fun buildVideoCap(quality: Quality, dynRange: DynamicRange, fps: Int): VideoCapture<Recorder> {
            val qualitySelector = QualitySelector.fromOrderedList(
                listOf(quality, Quality.FHD, Quality.HD, Quality.LOWEST),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            )
            val recorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .build()
            return VideoCapture.Builder(recorder)
                .setDynamicRange(dynRange)
                .setTargetFrameRate(Range(fps, fps))
                .build()
        }

        provider.unbindAll()
        var camera: Camera? = null
        var boundVideo: VideoCapture<Recorder>? = null
        var boundImage: ImageCapture? = null

        when (mode) {
            ProCameraMode.PHOTO -> {
                camera = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap)
                }.getOrNull()
                boundImage = imgCap
            }

            ProCameraMode.LIVE -> {
                val liveVidCap = buildVideoCap(Quality.HD, DynamicRange.SDR, 30)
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
                    mode = ProCameraMode.PHOTO
                    camera = runCatching {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap)
                    }.getOrNull()
                    boundImage = imgCap
                    onShowToast("当前镜头暂不支持双路实况，已切回高清拍照", true)
                }
            }

            ProCameraMode.VIDEO -> {
                val vidCap = buildVideoCap(videoQuality.quality, videoHdr.dynamicRange, videoFps)
                val res = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, vidCap)
                }
                if (res.isSuccess) {
                    camera = res.getOrNull()
                    boundVideo = vidCap
                } else {
                    provider.unbindAll()
                    videoHdr = VideoHdrOption.SDR
                    videoFps = 30
                    val fallbackVid = buildVideoCap(Quality.FHD, DynamicRange.SDR, 30)
                    camera = runCatching {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, fallbackVid)
                    }.getOrNull()
                    boundVideo = fallbackVid
                    onShowToast("当前镜头不支持该规格组合，已自动适配 1080P 30fps", true)
                }
            }
        }

        boundCamera = camera
        imageCaptureUseCase = boundImage
        videoCaptureUseCase = boundVideo

        // Probe real device optical & sensor capabilities
        camera?.cameraInfo?.let { info ->
            info.zoomState.value?.let { z ->
                minZoom = z.minZoomRatio.coerceAtLeast(0.3f)
                maxZoom = z.maxZoomRatio.coerceAtLeast(minZoom)
                val clamped = zoomRatio.coerceIn(minZoom, maxZoom)
                zoomRatio = clamped
                runCatching { camera.cameraControl.setZoomRatio(clamped) }
            }

            // Exposure compensation range
            val expState = info.exposureState
            if (expState.isExposureCompensationSupported) {
                evMin = expState.exposureCompensationRange.lower
                evMax = expState.exposureCompensationRange.upper
                evIndex = expState.exposureCompensationIndex.coerceIn(evMin, evMax)
            } else {
                evMin = 0
                evMax = 0
                evIndex = 0
            }

            // Probe Camera2 physical focal length, sensor size, and supported AE FPS ranges
            runCatching {
                val c2 = Camera2CameraInfo.from(info)
                val focalArr = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val sensorSize = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                baseEqFocalMm = CameraOpticsMath.computeBaseEquivalentFocalLengthMm(
                    focalLengthMm = focalArr?.firstOrNull(),
                    sensorWidthMm = sensorSize?.width
                )

                val fpsRanges = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                val pairs = fpsRanges?.map { it.lower to it.upper }.orEmpty()
                val probedFps = CameraOpticsMath.extractSupportedVideoFps(pairs)
                supportedFpsOptions = probedFps
                if (videoFps !in probedFps) {
                    videoFps = if (30 in probedFps) 30 else probedFps.first()
                }
            }

            // Probe Video dynamic range & resolution capabilities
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

    // Live hardware controls (no rebind needed)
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
    LaunchedEffect(evIndex, boundCamera) {
        if (evMax > evMin) {
            runCatching { boundCamera?.cameraControl?.setExposureCompensationIndex(evIndex) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
        }
    }

    fun triggerShutterFlash() {
        scope.launch {
            shutterFlashAlpha = 0.72f
            delay(65L)
            shutterFlashAlpha = 0f
        }
    }

    fun capturePhotoAction() {
        val imgCap = imageCaptureUseCase ?: return
        if (isCapturing) return
        isCapturing = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        triggerShutterFlash()

        val stillFile = File(tempDir, "cam_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(5)}.jpg")
        val vidCap = videoCaptureUseCase
        val isLive = mode == ProCameraMode.LIVE

        if (isLive && vidCap != null) {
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
                delay(520L)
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
                delay(520L)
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
                        onShowToast("实况拍摄失败，请重试", true)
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
            if (event is VideoRecordEvent.Finalize) {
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
        val opticalPresets = remember(minZoom, maxZoom) {
            CameraOpticsMath.deriveOpticalPresets(minZoom, maxZoom)
        }
        val currentEqMm = remember(zoomRatio, baseEqFocalMm) {
            CameraOpticsMath.computeEquivalentMm(zoomRatio, baseEqFocalMm)
        }

        // Structured non-overlapping Column guarantees the bottom shutter, flip button, and zoom wheel
        // are NEVER truncated on any screen aspect ratio, foldable, or gesture navigation bar!
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 1. Top Pro Instrument Strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            .background(Color.White.copy(alpha = 0.12f))
                            .testTag("camera_studio_close_btn")
                    ) {
                        Icon(LumaIcons.Close, contentDescription = "关闭相机", tint = Color.White)
                    }

                    // Center Status / Quick Hardware Controls
                    if (activeRecording != null) {
                        val sec = recordingElapsedMs / 1000L
                        val recPulse = rememberInfiniteTransition(label = "rec_dot_pulse")
                        val dotAlpha by recPulse.animateFloat(
                            initialValue = 1f,
                            targetValue = 0.25f,
                            animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
                            label = "rec_dot_alpha"
                        )
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFD93B2B).copy(alpha = 0.92f))
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = dotAlpha))
                            )
                            Text(
                                text = "${String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)} · ${videoQuality.label} ${videoFps}fps",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (mode != ProCameraMode.VIDEO) {
                                val flashLabel = when (flashMode) {
                                    ImageCapture.FLASH_MODE_ON -> "闪光开"
                                    ImageCapture.FLASH_MODE_OFF -> "闪光关"
                                    else -> "闪光自动"
                                }
                                StudioProChip(
                                    text = flashLabel,
                                    active = flashMode == ImageCapture.FLASH_MODE_ON,
                                    accent = luma.champagne,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        flashMode = when (flashMode) {
                                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                            else -> ImageCapture.FLASH_MODE_AUTO
                                        }
                                    }
                                )
                            } else {
                                StudioProChip(
                                    text = if (torchEnabled) "补光开" else "补光关",
                                    active = torchEnabled,
                                    accent = luma.champagne,
                                    onClick = { torchEnabled = !torchEnabled }
                                )
                                StudioProChip(
                                    text = if (micEnabled && hasAudioPermission) "收音开" else "静音",
                                    active = micEnabled && hasAudioPermission,
                                    accent = luma.incomeGreen,
                                    onClick = {
                                        if (!hasAudioPermission) {
                                            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            micEnabled = !micEnabled
                                        }
                                    }
                                )
                            }

                            StudioProChip(
                                text = "网格",
                                active = showGrid,
                                accent = Color.White,
                                onClick = { showGrid = !showGrid }
                            )

                            if (evMax > evMin) {
                                StudioProChip(
                                    text = if (evIndex == 0) "EV" else String.format(Locale.US, "EV %+d", evIndex),
                                    active = evPanelOpen || evIndex != 0,
                                    accent = luma.champagne,
                                    onClick = { evPanelOpen = !evPanelOpen }
                                )
                            }
                        }
                    }

                    // 1-Tap OEM System Camera Handoff
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                            .clickable(enabled = activeRecording == null && !isCapturing) {
                                val isVid = mode == ProCameraMode.VIDEO
                                onDismiss()
                                onFallbackSystemCamera(isVid)
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("camera_studio_system_fallback"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "系统相机",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Secondary Pro Parameter Strip (Aspect Ratio OR Video Quality + FPS + HDR)
                if (activeRecording == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (mode != ProCameraMode.VIDEO) {
                            PhotoAspectOption.entries.forEach { opt ->
                                StudioProChip(
                                    text = opt.label,
                                    active = photoAspect == opt,
                                    accent = luma.champagne,
                                    onClick = { photoAspect = opt }
                                )
                            }
                            if (mode == ProCameraMode.LIVE) {
                                StudioProChip(
                                    text = "LIVE 动态照片 · 约1.1秒",
                                    active = true,
                                    accent = luma.champagne,
                                    onClick = {}
                                )
                            }
                        } else {
                            // Video Resolution
                            supportedQualities.forEach { qOpt ->
                                StudioProChip(
                                    text = qOpt.label,
                                    active = videoQuality == qOpt,
                                    accent = Color.White,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        videoQuality = qOpt
                                    }
                                )
                            }
                            Spacer(Modifier.width(2.dp))
                            // Video Frame Rate (24 / 30 / 60 fps)
                            supportedFpsOptions.forEach { fpsOpt ->
                                StudioProChip(
                                    text = "${fpsOpt}fps",
                                    active = videoFps == fpsOpt,
                                    accent = luma.incomeGreen,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        videoFps = fpsOpt
                                    },
                                    modifier = Modifier.testTag("camera_studio_fps_$fpsOpt")
                                )
                            }
                            Spacer(Modifier.width(2.dp))
                            // Video HDR Format
                            supportedHdrOptions.forEach { hdrOpt ->
                                StudioProChip(
                                    text = hdrOpt.label,
                                    active = videoHdr == hdrOpt,
                                    accent = luma.champagne,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        videoHdr = hdrOpt
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 2. Weight(1f) Rounded Live Viewfinder (Pinch-to-Zoom + Tap-to-Focus + 3x3 Grid + EV Slider + Focal HUD)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF0A0A0C))
                    .pointerInput(boundCamera) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            if (abs(zoomChange - 1f) > 0.002f) {
                                zoomRatio = (currentZoom * zoomChange).coerceIn(currentMinZoom, currentMaxZoom)
                            }
                        }
                    }
                    .pointerInput(boundCamera) {
                        detectTapGestures { offset ->
                            focusTapPoint = offset
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                            runCatching { boundCamera?.cameraControl?.startFocusAndMetering(action) }
                        }
                    }
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Rule-of-Thirds Pro Composition Grid
                if (showGrid) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val gridColor = Color.White.copy(alpha = 0.22f)
                        val stroke = 0.75.dp.toPx()
                        val thirdW = size.width / 3f
                        val thirdH = size.height / 3f
                        drawLine(gridColor, Offset(thirdW, 0f), Offset(thirdW, size.height), stroke)
                        drawLine(gridColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), stroke)
                        drawLine(gridColor, Offset(0f, thirdH), Offset(size.width, thirdH), stroke)
                        drawLine(gridColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), stroke)
                    }
                }

                // Animated Tap-to-Focus Spring Reticle
                androidx.compose.animation.AnimatedVisibility(
                    visible = focusTapPoint != null,
                    enter = fadeIn(tween(120)) + scaleIn(
                        initialScale = 1.38f,
                        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
                    ),
                    exit = fadeOut(tween(240)) + scaleOut(targetScale = 0.90f)
                ) {
                    focusTapPoint?.let { pt ->
                        val halfPx = with(density) { 32.dp.toPx() }
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((pt.x - halfPx).roundToInt(), (pt.y - halfPx).roundToInt()) }
                                .size(64.dp)
                                .border(1.5.dp, luma.champagne, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(luma.champagne)
                            )
                        }
                    }
                }

                // EV Exposure Compensation Bar (Overlay at top of viewfinder when toggled)
                androidx.compose.animation.AnimatedVisibility(
                    visible = evPanelOpen && evMax > evMin,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp, start = 16.dp, end = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.66f))
                            .border(0.7.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "曝光 %+d", evIndex),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                        Slider(
                            value = evIndex.toFloat(),
                            onValueChange = { evIndex = it.roundToInt().coerceIn(evMin, evMax) },
                            valueRange = evMin.toFloat()..evMax.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = luma.champagne,
                                activeTrackColor = luma.champagne,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "重置",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { evIndex = 0 }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }

                // Floating 35mm-eq Focal Length & Live Specs HUD at bottom of viewfinder
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.58f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = "${currentEqMm}mm",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = luma.champagne,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                    Text(
                        text = CameraOpticsMath.formatZoomLabel(zoomRatio),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (mode == ProCameraMode.VIDEO) {
                        Text(
                            text = "· ${videoQuality.label} ${videoFps}fps",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = Color.White.copy(alpha = 0.80f)
                        )
                    }
                }

                // Brief shutter blink feedback on capture
                val animatedFlashAlpha by animateFloatAsState(
                    targetValue = shutterFlashAlpha,
                    animationSpec = tween(durationMillis = 90),
                    label = "shutter_flash_alpha"
                )
                if (animatedFlashAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = animatedFlashAlpha))
                    )
                }
            }

            // 3. Guaranteed-Visible Bottom Pro Control Deck (Zoom Dial Wheel + Mode Strip + Shutter Row)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // Hardware-Probed Optical Stops + Interactive Focal-Length Zoom Wheel
                LumaFocalZoomWheel(
                    zoomRatio = zoomRatio,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    baseEqFocalMm = baseEqFocalMm,
                    presets = opticalPresets,
                    accentColor = luma.champagne,
                    onZoomChange = { nextZoom ->
                        zoomRatio = nextZoom.coerceIn(minZoom, maxZoom)
                    }
                )

                // Mode Switcher (拍照 · 实况 · 录像)
                if (activeRecording == null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProCameraMode.entries.forEach { m ->
                            val selected = mode == m
                            val disabled = m == ProCameraMode.LIVE && !liveSupportedOnLens
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !disabled) {
                                        if (mode != m) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            mode = m
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("camera_studio_mode_${m.name.lowercase(Locale.ROOT)}")
                            ) {
                                Text(
                                    text = m.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = when {
                                        disabled -> Color.White.copy(alpha = 0.28f)
                                        selected -> luma.champagne
                                        else -> Color.White.copy(alpha = 0.68f)
                                    },
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                                Spacer(Modifier.height(3.dp))
                                Box(
                                    modifier = Modifier
                                        .size(width = if (selected) 16.dp else 0.dp, height = 2.5.dp)
                                        .clip(CircleShape)
                                        .background(luma.champagne)
                                )
                            }
                        }
                    }
                }

                // Bottom Shutter Row (Guaranteed 48dp+ touch targets, never clipped!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left quick button: Toggle System OEM Camera directly
                    IconButton(
                        onClick = {
                            if (activeRecording == null && !isCapturing) {
                                val isVid = mode == ProCameraMode.VIDEO
                                onDismiss()
                                onFallbackSystemCamera(isVid)
                            }
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.13f))
                    ) {
                        Icon(
                            imageVector = LumaIcons.PhotoCamera,
                            contentDescription = "调用系统原相机",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    // Center Morphing Pro Shutter / Video Record Button
                    val innerCorner by animateDpAsState(
                        targetValue = if (mode == ProCameraMode.VIDEO && activeRecording != null) 8.dp else 32.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "shutter_corner"
                    )
                    val innerSize by animateDpAsState(
                        targetValue = if (mode == ProCameraMode.VIDEO && activeRecording != null) 26.dp else 54.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "shutter_size"
                    )
                    val shutterScale = remember { Animatable(1f) }

                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .graphicsLayer {
                                scaleX = shutterScale.value
                                scaleY = shutterScale.value
                            }
                            .clip(CircleShape)
                            .border(3.dp, Color.White, CircleShape)
                            .clickable(enabled = !isCapturing) {
                                scope.launch {
                                    shutterScale.animateTo(0.88f, tween(65))
                                    shutterScale.animateTo(1f, spring(0.55f, Spring.StiffnessMedium))
                                }
                                if (mode == ProCameraMode.VIDEO) {
                                    toggleVideoRecording()
                                } else {
                                    capturePhotoAction()
                                }
                            }
                            .testTag("camera_studio_shutter_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isCapturing) {
                            CircularProgressIndicator(
                                color = luma.champagne,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(26.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(innerSize)
                                    .clip(RoundedCornerShape(innerCorner))
                                    .background(
                                        when (mode) {
                                            ProCameraMode.VIDEO -> Color(0xFFE53935)
                                            ProCameraMode.LIVE -> luma.champagne
                                            ProCameraMode.PHOTO -> Color.White
                                        }
                                    )
                            )
                        }
                    }

                    // Right button: Flip Front / Back Camera
                    IconButton(
                        onClick = {
                            if (activeRecording == null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                useFrontCamera = !useFrontCamera
                            }
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.13f))
                            .testTag("camera_studio_flip_btn")
                    ) {
                        Icon(
                            imageVector = LumaIcons.FlipCamera,
                            contentDescription = "切换前后镜头",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tactile Optical Focal-Length Zoom Wheel (焦段轮盘):
 * - Top row: Hardware-probed lens presets (e.g., 0.6x / 1x / 2x / 3x / 5x) adapted to the actual phone.
 * - Bottom precision ruler: Swipe left/right to smoothly scrub zoom logarithmically across [minZoom..maxZoom],
 *   with crisp haptic detents as you cross major focal stops!
 */
@Composable
private fun LumaFocalZoomWheel(
    zoomRatio: Float,
    minZoom: Float,
    maxZoom: Float,
    baseEqFocalMm: Float,
    presets: List<Float>,
    accentColor: Color,
    onZoomChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val currentZoom by rememberUpdatedState(zoomRatio)
    val currentMin by rememberUpdatedState(minZoom)
    val currentMax by rememberUpdatedState(maxZoom)
    var lastHapticTick by remember { mutableIntStateOf(-1) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("camera_studio_zoom_wheel"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Hardware-adapted quick focal preset pills
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { preset ->
                val active = abs(zoomRatio - preset) < (if (preset < 1f) 0.14f else 0.22f)
                val eqMm = CameraOpticsMath.computeEquivalentMm(preset, baseEqFocalMm)
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) accentColor else Color.White.copy(alpha = 0.13f))
                        .border(
                            width = 0.7.dp,
                            color = if (active) accentColor else Color.White.copy(alpha = 0.16f),
                            shape = CircleShape
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onZoomChange(preset.coerceIn(minZoom, maxZoom))
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (active) "${eqMm}mm" else CameraOpticsMath.formatZoomLabel(preset),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (active) Color.Black else Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Precision Horizontal Dial Wheel Ruler
        if (maxZoom > minZoom + 0.05f) {
            val fraction = CameraOpticsMath.zoomToWheelFraction(zoomRatio, minZoom, maxZoom)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .pointerInput(minZoom, maxZoom) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            val curFrac = CameraOpticsMath.zoomToWheelFraction(currentZoom, currentMin, currentMax)
                            // Dragging left zooms in (like rotating a physical lens ring clockwise)
                            val deltaFrac = -dragAmount / (size.width.toFloat().coerceAtLeast(180f) * 1.15f)
                            val nextFrac = (curFrac + deltaFrac).coerceIn(0f, 1f)
                            val nextZoom = CameraOpticsMath.wheelFractionToZoom(nextFrac, currentMin, currentMax)
                            val tickBucket = (nextFrac * 36f).roundToInt()
                            if (tickBucket != lastHapticTick) {
                                lastHapticTick = tickBucket
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onZoomChange(nextZoom)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val centerX = size.width / 2f
                    val totalTicks = 48
                    val spanPx = size.width * 1.25f
                    val activeOffsetPx = fraction * spanPx

                    for (i in 0..totalTicks) {
                        val tickFrac = i / totalTicks.toFloat()
                        val x = centerX + (tickFrac * spanPx - activeOffsetPx)
                        if (x < 6f || x > size.width - 6f) continue

                        val edgeFade = (1f - abs(x - centerX) / (size.width * 0.52f)).coerceIn(0.08f, 1f)
                        val isMajor = i % 6 == 0
                        val tickH = if (isMajor) size.height * 0.46f else size.height * 0.25f
                        val yTop = (size.height - tickH) / 2f

                        drawLine(
                            color = Color.White.copy(alpha = (if (isMajor) 0.78f else 0.38f) * edgeFade),
                            start = Offset(x, yTop),
                            end = Offset(x, yTop + tickH),
                            strokeWidth = if (isMajor) 1.6.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Center Golden Optical Alignment Needle
                    drawLine(
                        color = accentColor,
                        start = Offset(centerX, 3.dp.toPx()),
                        end = Offset(centerX, size.height - 3.dp.toPx()),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Subtle side vignette gradient inside dial
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 0.55f),
                            0.18f to Color.Transparent,
                            0.82f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.55f)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioProChip(
    text: String,
    active: Boolean,
    accent: Color = Color.White,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f))
            .border(
                width = if (active) 0.95.dp else 0.65.dp,
                color = if (active) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.20f),
                shape = RoundedCornerShape(11.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = if (active) accent else Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
