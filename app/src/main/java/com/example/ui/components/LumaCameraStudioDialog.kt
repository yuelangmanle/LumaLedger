package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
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
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.ui.graphics.Color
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.media.CameraOpticsMath
import com.example.media.MotionPhotoMuxer
import com.example.media.PhotoResolutionTier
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

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * Flagship Pro Camera & Video Studio (v6.0.0):
 * - True full-bleed pure-black edge-to-edge system bars with guaranteed Activity-inset fallback so the
 *   bottom shutter row is NEVER clipped on HyperOS / ColorOS / OriginOS gesture bars.
 * - Sleek single-row Leica/flagship top bar with hardware-probed native **25MP (2500万像素)** /
 *   high-resolution JPEG output selector (`SCALER_STREAM_CONFIGURATION_MAP` + API 31+ `MAXIMUM_RESOLUTION`).
 * - True **Curved Semi-Circular Rotary Arc Zoom Wheel (半圆弧形旋转变焦轮盘)** arching over the viewfinder.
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

    // Hardware-probed native 25MP / 50MP / 1亿 / 2亿 high-res still output tiers + default Ultra HDR
    var photoResTiers by remember { mutableStateOf<List<PhotoResolutionTier>>(emptyList()) }
    var selectedPhotoResIdx by remember { mutableIntStateOf(-1) }
    var sensorNativeMaxMp by remember { mutableIntStateOf(0) }
    var hdrPhotoEnabled by remember { mutableStateOf(true) }
    var ultraHdrSupported by remember { mutableStateOf(false) }
    val activePhotoTier = photoResTiers.getOrNull(selectedPhotoResIdx)

    // In-camera floating glass toast (NEVER hidden behind the Dialog window!)
    var cameraHudToast by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var cameraHudToastSeq by remember { mutableLongStateOf(0L) }
    fun showCameraToast(msg: String, isWarning: Boolean = false) {
        cameraHudToast = msg to isWarning
        cameraHudToastSeq = System.currentTimeMillis()
    }
    LaunchedEffect(cameraHudToastSeq) {
        if (cameraHudToast != null) {
            delay(2600L)
            cameraHudToast = null
        }
    }

    // Hardware-probed optical & exposure parameters
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var baseEqFocalMm by remember { mutableFloatStateOf(24f) }
    var supportedFpsOptions by remember { mutableStateOf(listOf(30)) }
    var availableFpsRanges by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }
    var supportedQualities by remember { mutableStateOf(listOf(VideoQualityOption.FHD, VideoQualityOption.HD)) }
    var supportedHdrOptions by remember { mutableStateOf(listOf(VideoHdrOption.SDR)) }
    var liveSupportedOnLens by remember { mutableStateOf(true) }
    var externalDialTriggerMs by remember { mutableLongStateOf(0L) }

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
            showCameraToast("未授予麦克风权限，视频将静音录制", true)
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            // PERFORMANCE uses dedicated hardware SurfaceView: sharper, lower latency & 120Hz-friendly
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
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

    // Reset resolution selection when lens or aspect changes so we re-probe native 25MP cleanly
    LaunchedEffect(useFrontCamera, photoAspect) {
        selectedPhotoResIdx = -1
    }

    // Bind CameraX whenever camera configuration changes & probe REAL Camera2 optical, HDR & high-pixel specs
    LaunchedEffect(mode, useFrontCamera, photoAspect, selectedPhotoResIdx, hdrPhotoEnabled, videoQuality, videoHdr, videoFps) {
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
        val matchingInfo = runCatching { selector.filter(provider.availableCameraInfos).firstOrNull() }.getOrNull()

        // Pre-probe Camera2 JPEG + HighRes + JPEG_R + API 31+ MAXIMUM_RESOLUTION + OIS/EIS/UltraHDR capabilities
        var resolvedTier: PhotoResolutionTier? = activePhotoTier
        var supportsUltraHdrOnLens = false
        var supportsOisOnLens = false
        var supportsHdrSceneMode = false
        var supportsPreviewStab = false
        var supportsVideoStab = false
        var probedFpsRangePairs: List<Pair<Int, Int>> = availableFpsRanges

        if (matchingInfo != null) {
            runCatching {
                val imgCaps = ImageCapture.getImageCaptureCapabilities(matchingInfo)
                supportsUltraHdrOnLens = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    imgCaps.supportedOutputFormats.contains(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                ultraHdrSupported = supportsUltraHdrOnLens
            }
            runCatching {
                supportsPreviewStab = Preview.getPreviewCapabilities(matchingInfo).isStabilizationSupported
            }
            runCatching {
                supportsVideoStab = Recorder.getVideoCapabilities(matchingInfo).isStabilizationSupported
            }
            runCatching {
                val c2 = Camera2CameraInfo.from(matchingInfo)
                val oisModes = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                supportsOisOnLens = oisModes?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
                val sceneModes = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)
                supportsHdrSceneMode = sceneModes?.contains(CameraMetadata.CONTROL_SCENE_MODE_HDR) == true

                val fpsRanges = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                probedFpsRangePairs = fpsRanges?.map { it.lower to it.upper }.orEmpty()
                availableFpsRanges = probedFpsRangePairs

                val activeArray = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                if (activeArray != null) {
                    sensorNativeMaxMp = ((activeArray.width.toLong() * activeArray.height.toLong()) / 1_000_000.0).roundToInt()
                }

                if (mode != ProCameraMode.VIDEO) {
                    val stdSizes = mutableListOf<Pair<Int, Int>>()
                    val maxResSizes = mutableListOf<Pair<Int, Int>>()

                    fun harvestMap(map: android.hardware.camera2.params.StreamConfigurationMap?, target: MutableList<Pair<Int, Int>>) {
                        if (map == null) return
                        map.getOutputSizes(ImageFormat.JPEG)?.forEach { target.add(it.width to it.height) }
                        map.getHighResolutionOutputSizes(ImageFormat.JPEG)?.forEach { target.add(it.width to it.height) }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            runCatching {
                                map.getOutputSizes(ImageFormat.JPEG_R)?.forEach { target.add(it.width to it.height) }
                                map.getHighResolutionOutputSizes(ImageFormat.JPEG_R)?.forEach { target.add(it.width to it.height) }
                            }
                        }
                    }

                    harvestMap(c2.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP), stdSizes)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        harvestMap(
                            c2.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION),
                            maxResSizes
                        )
                    }

                    // Also inspect physical sensor characteristics for multi-cam logical devices exposing higher native MP
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        runCatching {
                            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                            val mainChars = cm?.getCameraCharacteristics(c2.cameraId)
                            mainChars?.physicalCameraIds?.forEach { physId ->
                                runCatching {
                                    val pChars = cm.getCameraCharacteristics(physId)
                                    val pArr = pChars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                                    if (pArr != null) {
                                        val pMp = ((pArr.width.toLong() * pArr.height.toLong()) / 1_000_000.0).roundToInt()
                                        if (pMp > sensorNativeMaxMp) sensorNativeMaxMp = pMp
                                    }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        harvestMap(
                                            pChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION),
                                            maxResSizes
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val tiers = CameraOpticsMath.selectPhotoResolutionTiers(
                        standardJpegSizes = stdSizes,
                        maxResJpegSizes = maxResSizes,
                        preferAspect43 = photoAspect == PhotoAspectOption.RATIO_4_3
                    )
                    photoResTiers = tiers
                    if (selectedPhotoResIdx !in tiers.indices) {
                        val defaultIdx = tiers.indexOfFirst { it.isNative25Mp }
                            .takeIf { it >= 0 }
                            ?: tiers.lastIndex.coerceAtLeast(0)
                        selectedPhotoResIdx = defaultIdx
                    }
                    resolvedTier = tiers.getOrNull(selectedPhotoResIdx)
                }
            }
        }

        val previewResSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                AspectRatioStrategy(
                    if (mode == ProCameraMode.VIDEO) AspectRatio.RATIO_16_9 else photoAspect.ratio,
                    AspectRatioStrategy.FALLBACK_RULE_AUTO
                )
            )
            .build()

        val imageResSelector = ResolutionSelector.Builder()
            .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
            .setAspectRatioStrategy(
                AspectRatioStrategy(photoAspect.ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO)
            )
            .apply {
                val tier = resolvedTier
                if (tier != null && tier.width >= 1200 && tier.height >= 900) {
                    setResolutionStrategy(
                        ResolutionStrategy(
                            Size(tier.width, tier.height),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                }
            }
            .build()

        val previewBuilder = Preview.Builder()
            .setResolutionSelector(previewResSelector)
            .apply {
                if (supportsPreviewStab && mode == ProCameraMode.VIDEO) {
                    setPreviewStabilizationEnabled(true)
                }
            }
        val preview = previewBuilder
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        fun buildImageCapture(allowUltraHdr: Boolean, allowMaxResMode: Boolean): ImageCapture {
            val builder = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setJpegQuality(98)
                .setFlashMode(flashMode)
                .setResolutionSelector(imageResSelector)

            if (allowUltraHdr && hdrPhotoEnabled && supportsUltraHdrOnLens &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            ) {
                runCatching { builder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR) }
            }

            runCatching {
                val ext = Camera2Interop.Extender(builder)
                ext.setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
                ext.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                ext.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                    CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                )
                ext.setCaptureRequestOption(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)
                ext.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                if (supportsOisOnLens) {
                    ext.setCaptureRequestOption(
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                    )
                }
                if (hdrPhotoEnabled && !supportsUltraHdrOnLens && supportsHdrSceneMode) {
                    ext.setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_USE_SCENE_MODE)
                    ext.setCaptureRequestOption(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_HDR)
                }
                if (allowMaxResMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    resolvedTier?.usesMaximumResolutionMode == true
                ) {
                    ext.setCaptureRequestOption(
                        CaptureRequest.SENSOR_PIXEL_MODE,
                        CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                    )
                }
            }
            return builder.build()
        }

        val imgCap = buildImageCapture(allowUltraHdr = true, allowMaxResMode = true)

        fun buildVideoCap(quality: Quality, dynRange: DynamicRange, targetFps: Int, isLiveClip: Boolean = false): VideoCapture<Recorder> {
            val qualitySelector = QualitySelector.fromOrderedList(
                listOf(quality, Quality.FHD, Quality.HD, Quality.LOWEST),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            )
            // High cinema bitrates so recordings stay razor-sharp without muddy macroblocking
            val targetBitrate = when {
                isLiveClip -> 12_000_000
                quality == Quality.UHD && targetFps >= 60 -> 60_000_000
                quality == Quality.UHD -> 45_000_000
                quality == Quality.FHD && targetFps >= 60 -> 26_000_000
                quality == Quality.FHD -> 18_000_000
                else -> 10_000_000
            }
            val recorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .setTargetVideoEncodingBitRate(targetBitrate)
                .build()

            val (loFps, hiFps) = CameraOpticsMath.pickLockedFpsRange(targetFps, probedFpsRangePairs)
            val fpsRange = Range(loFps, hiFps)

            val vcBuilder = VideoCapture.Builder(recorder)
                .setDynamicRange(dynRange)
                .setTargetFrameRate(fpsRange)
                .apply {
                    if (supportsVideoStab && !isLiveClip) {
                        setVideoStabilizationEnabled(true)
                    }
                }

            runCatching {
                val ext = Camera2Interop.Extender(vcBuilder)
                ext.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                ext.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                // Fast noise reduction keeps ISP pipeline under 16.6ms frame budget for rock-solid 60fps
                ext.setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    if (targetFps >= 60) CameraMetadata.NOISE_REDUCTION_MODE_FAST else CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
                )
                if (supportsOisOnLens) {
                    ext.setCaptureRequestOption(
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                    )
                }
            }
            return vcBuilder.build()
        }

        provider.unbindAll()
        var camera: Camera? = null
        var boundVideo: VideoCapture<Recorder>? = null
        var boundImage: ImageCapture? = null

        when (mode) {
            ProCameraMode.PHOTO -> {
                camera = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap)
                }.getOrNull() ?: runCatching {
                    // Fallback 1: keep Ultra HDR, relax MAX_RES sensor pixel mode
                    provider.unbindAll()
                    val fallbackUltra = buildImageCapture(allowUltraHdr = true, allowMaxResMode = false)
                    boundImage = fallbackUltra
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, fallbackUltra)
                }.getOrNull() ?: runCatching {
                    // Fallback 2: standard high-quality SDR JPEG
                    provider.unbindAll()
                    val fallbackStd = buildImageCapture(allowUltraHdr = false, allowMaxResMode = false)
                    boundImage = fallbackStd
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, fallbackStd)
                }.getOrNull()
                if (boundImage == null) boundImage = imgCap
            }

            ProCameraMode.LIVE -> {
                // Upgrade Live Photo motion clip to sharp 1080P FHD @ locked 30fps (fallback HD)
                val liveVidCap = buildVideoCap(Quality.FHD, DynamicRange.SDR, 30, isLiveClip = true)
                val dualResult = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap, liveVidCap)
                }.recoverCatching {
                    provider.unbindAll()
                    val safeImg = buildImageCapture(allowUltraHdr = false, allowMaxResMode = false)
                    val safeLive = buildVideoCap(Quality.HD, DynamicRange.SDR, 30, isLiveClip = true)
                    boundImage = safeImg
                    boundVideo = safeLive
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, safeImg, safeLive)
                }
                if (dualResult.isSuccess) {
                    camera = dualResult.getOrNull()
                    if (boundImage == null) boundImage = imgCap
                    if (boundVideo == null) boundVideo = liveVidCap
                    liveSupportedOnLens = true
                } else {
                    provider.unbindAll()
                    liveSupportedOnLens = false
                    mode = ProCameraMode.PHOTO
                    camera = runCatching {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCap)
                    }.getOrNull()
                    boundImage = imgCap
                    showCameraToast("当前镜头暂不支持双路实况，已切回高清拍照", true)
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
                    showCameraToast("当前镜头不支持该规格组合，已自动适配 1080P 30fps", true)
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

    LaunchedEffect(flashMode) { imageCaptureUseCase?.flashMode = flashMode }
    LaunchedEffect(torchEnabled, boundCamera) {
        runCatching { boundCamera?.cameraControl?.enableTorch(torchEnabled) }
    }
    LaunchedEffect(zoomRatio, boundCamera) {
        runCatching { boundCamera?.cameraControl?.setZoomRatio(zoomRatio.coerceIn(minZoom, maxZoom)) }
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
            shutterFlashAlpha = 0.70f
            delay(60L)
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
        // Force pure transparent black status & nav bars with crisp white system icons!
        LumaEdgeToEdgeDialogWindowEffect(forceDarkSystemBars = true)
        BackHandler {
            if (activeRecording != null) {
                runCatching { activeRecording?.stop() }
            } else if (!isCapturing) {
                onDismiss()
            }
        }

        val density = LocalDensity.current
        // Guaranteed reliable system bar insets even on OEM ROMs where Dialog WindowInsets report 0dp!
        val composeStatusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val composeNavBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val (activityTopDp, activityBottomDp) = remember(context, density) {
            val decor = context.findHostActivity()?.window?.decorView
            val rootInsets = decor?.let { ViewCompat.getRootWindowInsets(it) }
            val topPx = rootInsets?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
            val botPx = rootInsets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            with(density) { topPx.toDp() to botPx.toDp() }
        }
        val safeTopPadding = maxOf(composeStatusTop, activityTopDp, 14.dp)
        val safeBottomPadding = maxOf(composeNavBottom, activityBottomDp, 32.dp)

        val opticalPresets = remember(minZoom, maxZoom) {
            CameraOpticsMath.deriveOpticalPresets(minZoom, maxZoom)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(top = safeTopPadding, bottom = safeBottomPadding)
        ) {
            // 1. Sleek Single-Row Flagship Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { if (!isCapturing && activeRecording == null) onDismiss() },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .testTag("camera_studio_close_btn")
                ) {
                    Icon(LumaIcons.Close, contentDescription = "关闭相机", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                // Center unified translucent parameter capsule
                if (activeRecording != null) {
                    val sec = recordingElapsedMs / 1000L
                    val recPulse = rememberInfiniteTransition(label = "rec_dot_pulse")
                    val dotAlpha by recPulse.animateFloat(
                        initialValue = 1f,
                        targetValue = 0.25f,
                        animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
                        label = "rec_dot_alpha"
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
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
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (mode != ProCameraMode.VIDEO) {
                            // Flash cycle
                            val flashLabel = when (flashMode) {
                                ImageCapture.FLASH_MODE_ON -> "闪光开"
                                ImageCapture.FLASH_MODE_OFF -> "闪光关"
                                else -> "自动闪光"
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

                            // Native Ultra HDR Photo toggle (ON by default!)
                            StudioProChip(
                                text = if (hdrPhotoEnabled) "HDR" else "SDR",
                                active = hdrPhotoEnabled,
                                accent = luma.champagne,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    hdrPhotoEnabled = !hdrPhotoEnabled
                                    val desc = when {
                                        hdrPhotoEnabled && ultraHdrSupported -> "已开启原生 Ultra HDR 拍照（含 Gainmap 高动态光影）"
                                        hdrPhotoEnabled -> "已开启 HDR 拍照优化（当前镜头自动启用高动态色调映射）"
                                        else -> "已切换为标准 SDR 拍照"
                                    }
                                    showCameraToast(desc, false)
                                },
                                modifier = Modifier.testTag("camera_studio_hdr_chip")
                            )

                            // Adaptive High-Pixel Output Selector Pill (12MP / 25MP / 50MP / 1亿 / 2亿)
                            val tierLabel = activePhotoTier?.label ?: "25MP"
                            StudioProChip(
                                text = tierLabel,
                                active = (activePhotoTier?.megaPixels ?: 0) >= 20,
                                accent = luma.champagne,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (photoResTiers.size > 1) {
                                        selectedPhotoResIdx = (selectedPhotoResIdx + 1) % photoResTiers.size
                                        val next = photoResTiers[selectedPhotoResIdx]
                                        showCameraToast("已切换至原生 ${next.label}（${next.width}×${next.height}）输出", false)
                                    } else {
                                        val cur = activePhotoTier
                                        if (cur != null) {
                                            val sensorHint = if (sensorNativeMaxMp >= cur.megaPixels + 10) {
                                                "系统限制第三方最高直出 ${cur.label}（${cur.width}×${cur.height}），点右上角「原相机」可用满血 ${sensorNativeMaxMp}MP"
                                            } else {
                                                "当前镜头最高原生直出 ${cur.label}（${cur.width}×${cur.height}），点右上角「原相机」可调用系统高像素"
                                            }
                                            showCameraToast(sensorHint, true)
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("camera_studio_mp_chip")
                            )

                            // Aspect Ratio toggle
                            StudioProChip(
                                text = photoAspect.label,
                                active = photoAspect == PhotoAspectOption.RATIO_16_9,
                                accent = luma.champagne,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    photoAspect = if (photoAspect == PhotoAspectOption.RATIO_4_3) {
                                        PhotoAspectOption.RATIO_16_9
                                    } else {
                                        PhotoAspectOption.RATIO_4_3
                                    }
                                }
                            )
                        } else {
                            // Video Resolution toggle
                            StudioProChip(
                                text = videoQuality.label,
                                active = videoQuality == VideoQualityOption.UHD,
                                accent = luma.champagne,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val idx = supportedQualities.indexOf(videoQuality)
                                    videoQuality = supportedQualities[(idx + 1) % supportedQualities.size]
                                }
                            )
                            // Video FPS toggle (24 / 30 / 60 fps)
                            StudioProChip(
                                text = "${videoFps}fps",
                                active = videoFps >= 60,
                                accent = luma.incomeGreen,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val idx = supportedFpsOptions.indexOf(videoFps)
                                    videoFps = supportedFpsOptions[(idx + 1) % supportedFpsOptions.size]
                                },
                                modifier = Modifier.testTag("camera_studio_fps_$videoFps")
                            )
                            if (supportedHdrOptions.size > 1) {
                                StudioProChip(
                                    text = videoHdr.label,
                                    active = videoHdr != VideoHdrOption.SDR,
                                    accent = luma.champagne,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val idx = supportedHdrOptions.indexOf(videoHdr)
                                        videoHdr = supportedHdrOptions[(idx + 1) % supportedHdrOptions.size]
                                    }
                                )
                            }
                            StudioProChip(
                                text = if (torchEnabled) "补光" else "关灯",
                                active = torchEnabled,
                                accent = luma.champagne,
                                onClick = { torchEnabled = !torchEnabled }
                            )
                            StudioProChip(
                                text = if (micEnabled && hasAudioPermission) "收音" else "静音",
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
                                text = if (evIndex == 0) "EV" else String.format(Locale.US, "EV%+d", evIndex),
                                active = evPanelOpen || evIndex != 0,
                                accent = luma.champagne,
                                onClick = { evPanelOpen = !evPanelOpen }
                            )
                        }
                    }
                }

                // Right compact System Camera trigger
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(0.7.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                        .clickable(enabled = activeRecording == null && !isCapturing) {
                            val isVid = mode == ProCameraMode.VIDEO
                            onDismiss()
                            onFallbackSystemCamera(isVid)
                        }
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                        .testTag("camera_studio_system_fallback"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "原相机",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 2. Weight(1f) Rounded Live Viewfinder + Integrated Curved Rotary Arc Zoom Wheel
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0A0A0C))
                    .pointerInput(boundCamera) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            if (abs(zoomChange - 1f) > 0.002f) {
                                zoomRatio = (currentZoom * zoomChange).coerceIn(currentMinZoom, currentMaxZoom)
                                externalDialTriggerMs = System.currentTimeMillis()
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
                        val gridColor = Color.White.copy(alpha = 0.20f)
                        val stroke = 0.75.dp.toPx()
                        val thirdW = size.width / 3f
                        val thirdH = size.height / 3f
                        drawLine(gridColor, Offset(thirdW, 0f), Offset(thirdW, size.height), stroke)
                        drawLine(gridColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), stroke)
                        drawLine(gridColor, Offset(0f, thirdH), Offset(size.width, thirdH), stroke)
                        drawLine(gridColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), stroke)
                    }
                }

                // Subtle Top-Left Live Spec Badge (Ultra HDR / 25MP / LIVE / Video Spec)
                if (activeRecording == null) {
                    val hdrTag = when {
                        hdrPhotoEnabled && ultraHdrSupported -> "Ultra HDR"
                        hdrPhotoEnabled -> "HDR"
                        else -> "SDR"
                    }
                    val specText = when (mode) {
                        ProCameraMode.VIDEO -> "${videoQuality.label} · ${videoFps}fps · ${videoHdr.label}"
                        ProCameraMode.LIVE -> "LIVE 实况 · $hdrTag · ${activePhotoTier?.label ?: "高清"}"
                        ProCameraMode.PHOTO -> activePhotoTier?.let { "${it.label} · $hdrTag · ${photoAspect.label}" } ?: "$hdrTag · ${photoAspect.label}"
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.46f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = specText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // In-Camera Floating HUD Toast Pill (always visible above viewfinder, never hidden behind Dialog)
                androidx.compose.animation.AnimatedVisibility(
                    visible = cameraHudToast != null,
                    enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.94f),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 46.dp, start = 16.dp, end = 16.dp)
                ) {
                    val toast = cameraHudToast
                    if (toast != null) {
                        val (msg, isWarn) = toast
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.82f))
                                .border(
                                    0.8.dp,
                                    if (isWarn) luma.champagne.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.28f),
                                    RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 13.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isWarn) luma.champagne else Color.White,
                                fontWeight = FontWeight.Medium
                            )
                        }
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

                // EV Exposure Compensation Bar
                androidx.compose.animation.AnimatedVisibility(
                    visible = evPanelOpen && evMax > evMin,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 42.dp, start = 16.dp, end = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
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

                // Curved Semi-Circular Rotary Arc Zoom Dial floating cleanly at bottom of viewfinder!
                LumaArcZoomDialOverlay(
                    zoomRatio = zoomRatio,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    baseEqFocalMm = baseEqFocalMm,
                    presets = opticalPresets,
                    accentColor = luma.champagne,
                    externalDialTriggerMs = externalDialTriggerMs,
                    onZoomChange = { nextZoom ->
                        zoomRatio = nextZoom.coerceIn(minZoom, maxZoom)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )

                // Brief shutter blink feedback
                val animatedFlashAlpha by animateFloatAsState(
                    targetValue = shutterFlashAlpha,
                    animationSpec = tween(durationMillis = 85),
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

            // 3. Compact, Guaranteed-Visible Bottom Deck (Mode Strip + Full Shutter Row with Generous Clearance)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Mode Switcher (拍照 · 实况 · 录像)
                if (activeRecording == null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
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
                                    .padding(horizontal = 10.dp, vertical = 2.dp)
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

                // Bottom Shutter Row (Guaranteed 100% visible above gesture navigation bar)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (activeRecording == null && !isCapturing) {
                                val isVid = mode == ProCameraMode.VIDEO
                                onDismiss()
                                onFallbackSystemCamera(isVid)
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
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

                    val innerCorner by animateDpAsState(
                        targetValue = if (mode == ProCameraMode.VIDEO && activeRecording != null) 8.dp else 28.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "shutter_corner"
                    )
                    val innerSize by animateDpAsState(
                        targetValue = if (mode == ProCameraMode.VIDEO && activeRecording != null) 24.dp else 54.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "shutter_size"
                    )
                    val shutterScale = remember { Animatable(1f) }

                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .graphicsLayer {
                                scaleX = shutterScale.value
                                scaleY = shutterScale.value
                            }
                            .clip(CircleShape)
                            .border(3.dp, Color.White, CircleShape)
                            .clickable(enabled = !isCapturing) {
                                scope.launch {
                                    shutterScale.animateTo(0.88f, tween(60))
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

                    IconButton(
                        onClick = {
                            if (activeRecording == null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                useFrontCamera = !useFrontCamera
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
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
            .clip(CircleShape)
            .background(if (active) accent.copy(alpha = 0.24f) else Color.Transparent)
            .border(
                width = if (active) 0.9.dp else 0.dp,
                color = if (active) accent.copy(alpha = 0.80f) else Color.Transparent,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontFeatureSettings = "tnum"
            ),
            color = if (active) accent else Color.White.copy(alpha = 0.88f),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
