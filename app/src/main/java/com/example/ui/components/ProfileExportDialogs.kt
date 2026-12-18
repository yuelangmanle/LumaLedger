package com.example.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import com.example.media.MediaKind
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState
import com.example.widget.LumaSummaryWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun EncryptedBackupDialog(
    monthKey: String,
    mediaCount: Int,
    onExportEncryptedBackup: (Uri, String, Boolean) -> Unit,
    onRestoreEncryptedBackup: (Uri, String) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var modeIndex by remember { mutableIntStateOf(0) } // 0 = Export, 1 = Restore
    var passphrase by remember { mutableStateOf("") }
    var includeMedia by remember { mutableStateOf(mediaCount > 0) }
    var errorHint by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            onExportEncryptedBackup(uri, passphrase, includeMedia)
            onDismiss()
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onRestoreEncryptedBackup(uri, passphrase)
            onDismiss()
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
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 20.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            LumaGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .testTag("encrypted_backup_dialog"),
                contentPadding = 18.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.incomeGreen.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.Lock,
                            contentDescription = null,
                            tint = luma.incomeGreen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "加密全量备份 (.luma.bak)",
                            style = MaterialTheme.typography.titleMedium,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "PBKDF2 + AES-256-GCM 端到端加密，离线安全归档",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                LumaSegmentedControl(
                    items = listOf("加密导出", "解密恢复"),
                    selectedIndex = modeIndex,
                    onSelect = {
                        modeIndex = it
                        errorHint = null
                    }
                )

                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        errorHint = null
                    },
                    label = { Text(if (modeIndex == 0) "设置备份密码（至少 4 位）" else "输入备份密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("encrypted_backup_password_input")
                )

                if (modeIndex == 0) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(luma.glassSurface.copy(alpha = 0.45f))
                            .border(0.6.dp, luma.hairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "打包加密舱媒体文件（$mediaCount 份）",
                                style = MaterialTheme.typography.bodyMedium,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "一并打包照片、实况图、视频与录音原文件",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                        }
                        Switch(
                            checked = includeMedia,
                            onCheckedChange = { includeMedia = it }
                        )
                    }
                }

                if (errorHint != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = errorHint!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.expenseCoral
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaFrostedButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    LumaPrimaryButton(
                        text = if (modeIndex == 0) "选择保存位置" else "选择备份文件",
                        icon = if (modeIndex == 0) LumaIcons.Backup else LumaIcons.Restore,
                        onClick = {
                            if (passphrase.length < 4) {
                                errorHint = "请输入至少 4 位字符的密码"
                            } else if (modeIndex == 0) {
                                val suffix = if (includeMedia) "全量含媒体" else "账本"
                                exportLauncher.launch("文文拾光_${suffix}_${monthKey}.luma.bak")
                            } else {
                                restoreLauncher.launch(arrayOf("*/*"))
                            }
                        },
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("encrypted_backup_confirm_btn")
                    )
                }
            }
        }
    }
}

/**
 * Interactive A4 Financial Statement Export Dialog (v6.1.0).
 * Supports Monthly Cycle & Full Year reports, optional embedded Shiguang photo gallery cards,
 * live native `PdfRenderer` multi-page A4 preview, 1-tap Save PDF, and System Share.
 */
@Composable
fun MonthlyPdfExportDialog(
    state: FinanceDashboardState,
    onExportPdf: (Uri, Boolean, Boolean) -> Unit,
    onGeneratePreviewPdf: suspend (Boolean, Boolean) -> Result<Pair<File, Int>>,
    onShowMessage: (String, Boolean) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    var scopeIndex by remember { mutableIntStateOf(0) } // 0 = Current Cycle, 1 = Full Year

    val targetTxs = if (scopeIndex == 0) state.cycleTransactions else state.yearTransactions
    val visualPhotoCount = remember(targetTxs) {
        targetTxs.sumOf { tx -> tx.parsedMediaAttachments.count { it.kind != MediaKind.AUDIO } }
    }
    var includePhotos by remember { mutableStateOf(true) }

    var previewFile by remember { mutableStateOf<File?>(null) }
    var totalPages by remember { mutableIntStateOf(0) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPdf by remember { mutableStateOf(true) }
    var renderError by remember { mutableStateOf<String?>(null) }

    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            onExportPdf(uri, scopeIndex == 1, includePhotos && visualPhotoCount > 0)
            onDismiss()
        }
    }

    // Generate real A4 preview PDF whenever scope or photo toggle changes
    LaunchedEffect(scopeIndex, includePhotos, targetTxs.size) {
        isRenderingPdf = true
        renderError = null
        currentPageIndex = 0
        val res = onGeneratePreviewPdf(scopeIndex == 1, includePhotos && visualPhotoCount > 0)
        res.onSuccess { (file, pages) ->
            previewFile = file
            totalPages = pages.coerceAtLeast(1)
        }.onFailure { err ->
            previewFile = null
            totalPages = 0
            renderError = err.localizedMessage ?: "PDF 预览生成失败"
            isRenderingPdf = false
        }
    }

    // Render active A4 page bitmap with Android's native PdfRenderer
    LaunchedEffect(previewFile, currentPageIndex) {
        val file = previewFile ?: return@LaunchedEffect
        isRenderingPdf = true
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount <= 0) return@runCatching null
                        val safeIdx = currentPageIndex.coerceIn(0, renderer.pageCount - 1)
                        renderer.openPage(safeIdx).use { page ->
                            val scale = 2.0f
                            val bmpW = (page.width * scale).toInt().coerceIn(480, 1240)
                            val bmpH = (page.height * scale).toInt().coerceIn(680, 1754)
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            }.getOrNull()
        }
        val old = pageBitmap
        pageBitmap = rendered
        if (old != null && old !== rendered && !old.isRecycled) {
            old.recycle()
        }
        isRenderingPdf = false
    }

    DisposableEffect(Unit) {
        onDispose {
            val bmp = pageBitmap
            pageBitmap = null
            if (bmp != null && !bmp.isRecycled) {
                runCatching { bmp.recycle() }
            }
        }
    }

    val memoryCount = remember(targetTxs) { targetTxs.count { it.hasRichMemory } }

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
                .background(Color.Black.copy(alpha = 0.68f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 16.dp, vertical = 30.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lumaLiquidGlass(
                        shape = RoundedCornerShape(28.dp),
                        elevation = 20.dp,
                        tintAlpha = if (luma.isDark) 0.92f else 0.96f,
                        borderWidth = 1.1.dp,
                        isActiveLens = true
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("monthly_pdf_export_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.champagne.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.Article,
                            contentDescription = null,
                            tint = luma.champagne,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "导出 PDF 财务账单",
                            style = MaterialTheme.typography.titleMedium,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "A4 图文排版 · 支持月报/年报与实时逐页预览",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = luma.textSecondary
                        )
                    }
                }

                LumaSegmentedControl(
                    items = listOf("本周期月报", "${state.selectedYear} 全年账单"),
                    selectedIndex = scopeIndex,
                    onSelect = { scopeIndex = it }
                )

                // Photo Gallery Toggle Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.glassSurface.copy(alpha = 0.48f))
                        .border(0.6.dp, luma.hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "附带拾光精选照片（最多 6 张）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (visualPhotoCount > 0) {
                                "本期共 ${targetTxs.size} 笔流水 · $memoryCount 篇随笔 · 检测到 $visualPhotoCount 张影像"
                            } else {
                                "本期共 ${targetTxs.size} 笔流水 · $memoryCount 篇随笔 · 暂无照片可嵌入"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Switch(
                        checked = includePhotos && visualPhotoCount > 0,
                        enabled = visualPhotoCount > 0,
                        onCheckedChange = { includePhotos = it }
                    )
                }

                // Live A4 Page Preview Frame
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "实时导出预览（A4）",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (totalPages > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(
                                    onClick = { if (currentPageIndex > 0) currentPageIndex-- },
                                    enabled = currentPageIndex > 0 && !isRenderingPdf
                                ) {
                                    Icon(
                                        imageVector = LumaIcons.ChevronLeft,
                                        contentDescription = "上一页",
                                        tint = if (currentPageIndex > 0) luma.textPrimary else luma.textSecondary.copy(alpha = 0.35f)
                                    )
                                }
                                Text(
                                    text = "第 ${currentPageIndex + 1} / $totalPages 页",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                IconButton(
                                    onClick = { if (currentPageIndex < totalPages - 1) currentPageIndex++ },
                                    enabled = currentPageIndex < totalPages - 1 && !isRenderingPdf
                                ) {
                                    Icon(
                                        imageVector = LumaIcons.ChevronRight,
                                        contentDescription = "下一页",
                                        tint = if (currentPageIndex < totalPages - 1) luma.textPrimary else luma.textSecondary.copy(alpha = 0.35f)
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(595f / 842f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .border(0.9.dp, luma.hairline, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = pageBitmap
                        when {
                            bmp != null && !bmp.isRecycled -> {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "PDF 第 ${currentPageIndex + 1} 页预览",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (isRenderingPdf) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = luma.champagne,
                                            strokeWidth = 2.5.dp,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                            }
                            renderError != null -> {
                                Text(
                                    text = renderError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.expenseCoral,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                            else -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = luma.champagne,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = "正在排版 A4 账单预览…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF6B655B)
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom Save + Share Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaFrostedButton(
                        text = "分享 PDF",
                        icon = Icons.Rounded.Share,
                        enabled = previewFile != null && !isRenderingPdf,
                        onClick = {
                            val file = previewFile ?: return@LumaFrostedButton
                            val shared = runCatching {
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/pdf"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                val chooser = Intent.createChooser(shareIntent, "分享文文拾光 PDF 账单").apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(chooser)
                                true
                            }.getOrDefault(false)
                            if (!shared) {
                                onShowMessage("无法唤起系统分享，请点击「保存 PDF」", true)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    LumaPrimaryButton(
                        text = "保存 PDF",
                        icon = LumaIcons.Download,
                        onClick = {
                            val fileName = if (scopeIndex == 0) {
                                "文文拾光月报_${state.monthKey}.pdf"
                            } else {
                                "文文拾光年报_${state.selectedYear}.pdf"
                            }
                            pdfLauncher.launch(fileName)
                        },
                        modifier = Modifier
                            .weight(1.25f)
                            .testTag("export_pdf_confirm_btn")
                    )
                }
            }
        }
    }
}

/**
 * Interactive Home Screen Widget Preview & HyperOS-Friendly Pin Guide Dialog (v6.1.0).
 * Replaces silent toast-only pin attempts on MIUI/HyperOS with a crisp live widget preview,
 * 1-tap pin trigger, direct jump to App Details for "桌面快捷方式" permission, and manual guide.
 */
@Composable
fun WidgetPinGuideDialog(
    state: FinanceDashboardState,
    onShowMessage: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    var installedCount by remember { mutableIntStateOf(LumaSummaryWidgetProvider.getInstalledWidgetCount(context)) }
    var attemptedPin by remember { mutableStateOf(false) }

    val mask = state.prefs.privacyMask
    val expText = if (mask) "¥****" else String.format(Locale.US, "¥%.2f", state.monthlyExpense)
    val allowance = state.dailyAllowance
    val secLabel = if (allowance != null) "今日可用额度" else "本周期收入"
    val secValue = if (allowance != null) {
        if (mask) "¥****/天"
        else if (allowance.isOverBudget) "已超 ¥${String.format(Locale.US, "%.0f", kotlin.math.abs(allowance.remainingBudget))}"
        else "¥${String.format(Locale.US, "%.0f", allowance.dailyAllowance)}/天"
    } else {
        if (mask) "¥****" else String.format(Locale.US, "¥%.2f", state.monthlyIncome)
    }
    val progressFrac = if (allowance != null && allowance.effectiveBudget > 0.0) {
        (allowance.currentSpent / allowance.effectiveBudget).toFloat().coerceIn(0f, 1f)
    } else if (state.monthlyIncome > 0.0) {
        (state.monthlyExpense / state.monthlyIncome).toFloat().coerceIn(0f, 1f)
    } else 0.18f
    val budgetHint = if (allowance != null && allowance.effectiveBudget > 0.0) {
        "预算已用 ${(progressFrac * 100).toInt()}% · 余 ${allowance.remainingDays} 天"
    } else {
        "支持 4×2 伸缩 · 实时同步"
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
                .background(Color.Black.copy(alpha = 0.66f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 18.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lumaLiquidGlass(
                        shape = RoundedCornerShape(28.dp),
                        elevation = 20.dp,
                        tintAlpha = if (luma.isDark) 0.92f else 0.96f,
                        borderWidth = 1.1.dp,
                        isActiveLens = true
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(18.dp)
                    .testTag("widget_pin_guide_dialog"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "HOME SCREEN WIDGET",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne
                        )
                        Text(
                            text = "文文拾光桌面小组件",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = luma.textSecondary
                        )
                    }
                }

                // Live Interactive Visual Preview matching widget_luma_summary.xml
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF181C26), Color(0xFF11141C), Color(0xFF0A0C12))
                            )
                        )
                        .border(1.dp, Color(0x55D4B98C), RoundedCornerShape(24.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${state.selectedLedger?.name ?: "日常账本"} · ${state.activeCycle.displayTitle}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFE5CCA0),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (state.prefs.currentStreak > 0) "🔥 连记 ${state.prefs.currentStreak} 天" else "拾光打卡",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFE5CCA0),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "${state.cycleTransactions.size} 笔",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.62f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text("本周期净支出", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.64f))
                            Text(
                                text = expText,
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                color = Color(0xFFF8F6F0),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(secLabel, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.64f))
                            Text(
                                text = secValue,
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                color = if (allowance?.isOverBudget == true) Color(0xFFE67D7D) else Color(0xFF52C08C),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressFrac.coerceAtLeast(0.06f))
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Color(0xFFD4B98C), Color(0xFF4BA87D))
                                        )
                                    )
                            )
                        }
                        Text(
                            text = budgetHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xCCD4B98C)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1.15f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(
                                    Brush.horizontalGradient(listOf(Color(0xFFE2C89C), Color(0xFFC8A874)))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("+ 记一笔", style = MaterialTheme.typography.labelMedium, color = Color(0xFF151822), fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("AI 速记", style = MaterialTheme.typography.labelMedium, color = Color(0xFFE5CCA0), fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("手势画板", style = MaterialTheme.typography.labelMedium, color = Color(0xFFF6F5F1))
                        }
                    }
                }

                // Helpful HyperOS / MIUI guidance box
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.glassSurface.copy(alpha = 0.50f))
                        .border(0.6.dp, luma.hairline, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (installedCount > 0) "当前桌面已添加 $installedCount 个文文拾光小组件" else "添加指引（小米澎湃 OS / 安卓通用）",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (installedCount > 0) luma.incomeGreen else luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (attemptedPin) {
                            "若桌面未弹出确认窗，是因为系统默认拦截了「桌面快捷方式」权限；可点下方开启权限，或直接返回桌面双指捏合 → 添加小组件 → 搜索「文文拾光」。"
                        } else {
                            "小米澎湃 OS 需先允许「桌面快捷方式」才能一键弹窗添加；也可直接在桌面双指捏合 → 添加小组件 → 搜索「文文拾光」。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaFrostedButton(
                        text = "桌面快捷方式权限",
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    LumaPrimaryButton(
                        text = "一键添加到桌面",
                        icon = LumaIcons.Smartphone,
                        onClick = {
                            attemptedPin = true
                            val launched = LumaSummaryWidgetProvider.requestPinWidget(context)
                            installedCount = LumaSummaryWidgetProvider.getInstalledWidgetCount(context)
                            if (launched) {
                                onShowMessage("已向系统桌面发送添加请求，如未弹窗请检查下方权限或手动添加", false)
                            } else {
                                onShowMessage("当前桌面不支持自动添加，请双指捏合桌面搜索「文文拾光」", true)
                            }
                        },
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("widget_pin_confirm_btn")
                    )
                }
            }
        }
    }
}
