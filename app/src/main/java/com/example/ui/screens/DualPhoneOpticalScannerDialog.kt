package com.example.ui.screens

import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.sync.SyncPairingTicket
import com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaIcons
import com.example.ui.theme.LocalLumaColors
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Full-bleed CameraX + bundled ML Kit OCR optical pairing scanner.
 * Recognizes the monospace `LUMA <ip>:<port> #<pin>` optical line beneath the QR code
 * or any `luma://sync?...` link in <150ms without requiring any extra barcode library.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun DualPhoneOpticalScannerDialog(
    onTicketDetected: (SyncPairingTicket) -> Unit,
    onRequestManualInput: () -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var statusHint by remember { mutableStateOf("请将镜头对准另一台手机的二维码与下方配对行（LUMA ... #6位码）") }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val detectedLock = remember { AtomicBoolean(false) }
    val lastAnalyzeMs = remember { AtomicLong(0L) }
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val textRecognizer = remember {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { textRecognizer.close() }
            runCatching { analyzerExecutor.shutdownNow() }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        statusHint = "正在识别截图中的配对信息…"
        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    val cr = context.contentResolver
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { dec, _, _ ->
                            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        MediaStore.Images.Media.getBitmap(cr, uri)
                    }
                }
                val img = InputImage.fromBitmap(bitmap, 0)
                textRecognizer.process(img)
                    .addOnSuccessListener { visionText ->
                        val ticket = SyncPairingTicket.parseFromUriOrText(visionText.text)
                        if (ticket != null && detectedLock.compareAndSet(false, true)) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTicketDetected(ticket)
                        } else {
                            statusHint = "未在图片中识别到 LUMA 配对行，请换一张截图或直接手动输入"
                        }
                    }
                    .addOnFailureListener {
                        statusHint = "截图识别失败，请改用摄像头扫描或粘贴口令"
                    }
            } catch (e: Exception) {
                statusHint = "无法读取所选图片：${e.localizedMessage}"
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
        LumaEdgeToEdgeDialogWindowEffect()
        BackHandler(onBack = onDismiss)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF07080B))
        ) {
            if (cameraError == null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            try {
                                val cameraProvider = cameraProviderFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                                    val now = System.currentTimeMillis()
                                    if (detectedLock.get() || now - lastAnalyzeMs.get() < 220L) {
                                        imageProxy.close()
                                        return@setAnalyzer
                                    }
                                    val mediaImage = imageProxy.image
                                    if (mediaImage == null) {
                                        imageProxy.close()
                                        return@setAnalyzer
                                    }
                                    lastAnalyzeMs.set(now)
                                    val inputImage = InputImage.fromMediaImage(
                                        mediaImage,
                                        imageProxy.imageInfo.rotationDegrees
                                    )
                                    textRecognizer.process(inputImage)
                                        .addOnSuccessListener { result ->
                                            val ticket = SyncPairingTicket.parseFromUriOrText(result.text)
                                            if (ticket != null && detectedLock.compareAndSet(false, true)) {
                                                ContextCompat.getMainExecutor(ctx).execute {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onTicketDetected(ticket)
                                                }
                                            }
                                        }
                                        .addOnCompleteListener {
                                            imageProxy.close()
                                        }
                                }
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                            } catch (e: Exception) {
                                Log.w("OpticalScanner", "CameraX bind failed", e)
                                cameraError = "当前设备无法启动后置镜头：${e.localizedMessage ?: "请使用相册识图或手动输入"}"
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = cameraError.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.52f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                        .clickable(onClick = onDismiss)
                        .testTag("optical_scanner_close_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LumaIcons.Close,
                        contentDescription = "关闭扫描",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.52f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "光学极速识码",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.size(42.dp))
            }

            // Center animated laser targeting reticle
            val scanInfinite = rememberInfiniteTransition(label = "optical_laser")
            val laserProgress by scanInfinite.animateFloat(
                initialValue = 0.08f,
                targetValue = 0.88f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1950, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "laser_y"
            )
            val cornerGlow by scanInfinite.animateFloat(
                initialValue = 0.62f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "corner_glow"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(width = 284.dp, height = 216.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 3.2.dp.toPx()
                    val arm = 26.dp.toPx()
                    val pad = 6.dp.toPx()
                    val cornerColor = luma.champagne.copy(alpha = cornerGlow)

                    // Subtle translucent perimeter frame
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.14f),
                        topLeft = Offset(pad, pad),
                        size = Size(size.width - pad * 2, size.height - pad * 2),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                    )

                    // Sculpted L-shaped corner brackets
                    val l = pad
                    val t = pad
                    val r = size.width - pad
                    val b = size.height - pad
                    drawLine(cornerColor, Offset(l, t + arm), Offset(l, t), strokeW, StrokeCap.Round)
                    drawLine(cornerColor, Offset(l, t), Offset(l + arm, t), strokeW, StrokeCap.Round)
                    drawLine(cornerColor, Offset(r - arm, t), Offset(r, t), strokeW, StrokeCap.Round)
                    drawLine(cornerColor, Offset(r, t), Offset(r, t + arm), strokeW, StrokeCap.Round)
                    drawLine(cornerColor, Offset(l, b - arm), Offset(l, b), strokeW, StrokeCap.Round)
                    drawLine(cornerColor, Offset(l, b), Offset(l + arm, b), strokeW, StrokeCap.Round)
                    drawLine(cornerColor, Offset(r - arm, b), Offset(r, b), strokeW, StrokeCap.Round)
                    drawLine(cornerColor, Offset(r, b - arm), Offset(r, b), strokeW, StrokeCap.Round)

                    // Luminous laser scan beam + soft trailing glow
                    val y = size.height * laserProgress
                    val trailH = 38.dp.toPx()
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                luma.champagne.copy(alpha = 0.28f),
                                Color.Transparent
                            ),
                            startY = (y - trailH / 2f).coerceAtLeast(0f),
                            endY = (y + trailH / 2f).coerceAtMost(size.height)
                        ),
                        topLeft = Offset(pad + 6.dp.toPx(), (y - trailH / 2f).coerceAtLeast(pad)),
                        size = Size(size.width - (pad + 6.dp.toPx()) * 2f, trailH)
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                luma.champagne,
                                Color.White,
                                luma.champagne,
                                Color.Transparent
                            )
                        ),
                        start = Offset(pad + 8.dp.toPx(), y),
                        end = Offset(size.width - pad - 8.dp.toPx(), y),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.60f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "对准二维码或下方 LUMA 配对行自动锁焦",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne
                    )
                }
            }

            // Bottom guidance & fallback controls
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.68f))
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = statusHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.Center
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaFrostedButton(
                        text = "相册选截图识码",
                        icon = LumaIcons.PhotoLibrary,
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("optical_scanner_gallery_btn")
                    )
                    LumaFrostedButton(
                        text = "改用手动输入",
                        icon = LumaIcons.Edit,
                        onClick = {
                            onDismiss()
                            onRequestManualInput()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("optical_scanner_manual_btn")
                    )
                }
            }
        }
    }
}
