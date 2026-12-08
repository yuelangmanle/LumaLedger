package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.LocalOcrEngineMode
import com.example.ai.LocalOcrTuningConfig
import com.example.ai.OcrBenchmarkRun
import com.example.ai.PpOcrV4DownloadState
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.theme.LocalLumaColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Local Offline OCR Engine Selector (PP-OCRv5 built-in / PP-OCRv4 optional / ML Kit v2 fallback),
 * Real-Time Detection & Recognition Hyperparameter Tuning Bench, and Zero-Permission Live Screenshot Comparator.
 */
@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.localOcrTuningBenchItems(
    tuning: LocalOcrTuningConfig,
    v4State: PpOcrV4DownloadState,
    benchmarkRuns: List<OcrBenchmarkRun>,
    benchmarkRunning: Boolean,
    onUpdateTuning: (LocalOcrTuningConfig) -> Unit,
    onResetTuning: () -> Unit,
    onDownloadV4: () -> Unit,
    onDeleteV4: () -> Unit,
    onPickImageForBenchmark: (compareAll: Boolean) -> Unit,
    onClearBenchmarks: () -> Unit
) {
    // 1. Engine Switcher Card (PP-OCRv5 Built-in / PP-OCRv4 Optional / ML Kit Fallback)
    item(key = "ocr_engine_selector_card") {
        val luma = LocalLumaColors.current
        LumaGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = LumaIcons.Tune,
                            contentDescription = null,
                            tint = luma.cyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "本地离线 OCR 引擎内核",
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(luma.cyan.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "当前：${tuning.engineMode.shortLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.cyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Text(
                    text = "安装包已直接内置 PP-OCRv5 Mobile（ONNX Runtime 纯端侧推理），离线直出高精度中文与 2D 坐标；如需更低内存占用可按需下载 PP-OCRv4，或切回 ML Kit 极速兜底。",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary
                )

                LocalOcrEngineMode.entries.forEach { mode ->
                    val selected = tuning.engineMode == mode
                    val isV4 = mode == LocalOcrEngineMode.PP_OCR_V4
                    val canSelect = !isV4 || v4State.isInstalled

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (selected) luma.cyan.copy(alpha = 0.11f)
                                else luma.glassSurface
                            )
                            .border(
                                width = if (selected) 1.25.dp else 0.7.dp,
                                color = if (selected) luma.cyan.copy(alpha = 0.65f) else luma.glassBorderSubtle,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                if (canSelect) {
                                    onUpdateTuning(tuning.copy(engineMode = mode))
                                } else if (!v4State.isDownloading) {
                                    onDownloadV4()
                                }
                            }
                            .padding(12.dp)
                            .testTag("ocr_engine_option_${mode.id}"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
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
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (selected) 5.dp else 1.5.dp,
                                            color = if (selected) luma.cyan else luma.textTertiary,
                                            shape = CircleShape
                                        )
                                )
                                Text(
                                    text = mode.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = luma.textPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        when {
                                            mode == LocalOcrEngineMode.PP_OCR_V5 -> luma.incomeGreen.copy(alpha = 0.14f)
                                            isV4 && v4State.isInstalled -> luma.cyan.copy(alpha = 0.14f)
                                            else -> luma.glassStrong
                                        }
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (isV4 && v4State.isInstalled) "已下载" else mode.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        mode == LocalOcrEngineMode.PP_OCR_V5 -> luma.incomeGreen
                                        isV4 && v4State.isInstalled -> luma.cyan
                                        else -> luma.textSecondary
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Text(
                            text = mode.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )

                        if (isV4) {
                            if (v4State.isDownloading) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LinearProgressIndicator(
                                        progress = { v4State.progress.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                        color = luma.cyan,
                                        trackColor = luma.glassBorderSubtle
                                    )
                                    Text(
                                        text = v4State.statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.cyan
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = v4State.error ?: v4State.statusText.ifBlank { "按需走国内高速镜像下载（约 15.6 MB）" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (v4State.error != null) luma.expenseCoral else luma.textTertiary,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    if (v4State.isInstalled) {
                                        LumaGlassChip(
                                            text = "清理 V4",
                                            selected = false,
                                            onClick = onDeleteV4,
                                            modifier = Modifier.testTag("ocr_delete_v4_btn")
                                        )
                                    } else {
                                        LumaGlassChip(
                                            text = "一键下载 V4",
                                            selected = true,
                                            onClick = onDownloadV4,
                                            modifier = Modifier.testTag("ocr_download_v4_btn")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 2. One-Tap Scenario Tuning Presets + Sliders
    item(key = "ocr_hyperparameter_tuning_card") {
        val luma = LocalLumaColors.current
        LumaGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PP-OCR 检测与识别参数调优台",
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "针对拼多多/淘宝小字或热敏模糊小票微调阈值，改动即刻保存并同步到自动记账",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    LumaGlassChip(
                        text = "恢复默认",
                        selected = false,
                        onClick = onResetTuning,
                        modifier = Modifier.testTag("ocr_reset_tuning_btn")
                    )
                }

                // Quick Tuning Presets
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaGlassChip(
                        text = "均衡默认",
                        selected = tuning.detLimitSideLen == 960 && tuning.detUnclipRatio in 1.60f..1.70f,
                        onClick = {
                            onUpdateTuning(
                                tuning.copy(
                                    detLimitSideLen = 960,
                                    detDbThresh = 0.30f,
                                    detBoxThresh = 0.52f,
                                    detUnclipRatio = 1.65f,
                                    recScoreThresh = 0.45f,
                                    boxPaddingPx = 4,
                                    enableDualPassPriceBoost = true
                                )
                            )
                        },
                        modifier = Modifier.testTag("ocr_preset_balanced")
                    )
                    LumaGlassChip(
                        text = "电商小字增强",
                        selected = tuning.detLimitSideLen >= 1216 && tuning.detUnclipRatio >= 1.75f,
                        onClick = {
                            onUpdateTuning(
                                tuning.copy(
                                    detLimitSideLen = 1280,
                                    detDbThresh = 0.24f,
                                    detBoxThresh = 0.45f,
                                    detUnclipRatio = 1.80f,
                                    recScoreThresh = 0.40f,
                                    boxPaddingPx = 6,
                                    enableDualPassPriceBoost = true
                                )
                            )
                        },
                        modifier = Modifier.testTag("ocr_preset_ecommerce")
                    )
                    LumaGlassChip(
                        text = "热敏模糊小票",
                        selected = tuning.detDbThresh <= 0.23f && tuning.detUnclipRatio >= 1.85f,
                        onClick = {
                            onUpdateTuning(
                                tuning.copy(
                                    detLimitSideLen = 1152,
                                    detDbThresh = 0.22f,
                                    detBoxThresh = 0.42f,
                                    detUnclipRatio = 1.90f,
                                    recScoreThresh = 0.35f,
                                    boxPaddingPx = 6,
                                    enableDualPassPriceBoost = true
                                )
                            )
                        },
                        modifier = Modifier.testTag("ocr_preset_thermal")
                    )
                    LumaGlassChip(
                        text = "极速省电",
                        selected = tuning.detLimitSideLen <= 768 && !tuning.enableDualPassPriceBoost,
                        onClick = {
                            onUpdateTuning(
                                tuning.copy(
                                    detLimitSideLen = 768,
                                    detDbThresh = 0.34f,
                                    detBoxThresh = 0.56f,
                                    detUnclipRatio = 1.55f,
                                    recScoreThresh = 0.50f,
                                    boxPaddingPx = 3,
                                    enableDualPassPriceBoost = false
                                )
                            )
                        },
                        modifier = Modifier.testTag("ocr_preset_fast")
                    )
                }

                OcrTuningSliderRow(
                    title = "检测最大边长 (detLimitSideLen)",
                    valueLabel = "${tuning.detLimitSideLen} px",
                    hint = "越大越能看清密集小号金额，但推理耗时略增",
                    value = tuning.detLimitSideLen.toFloat(),
                    range = 512f..1536f,
                    steps = 15,
                    testTag = "slider_det_limit_side",
                    onValueChange = { v ->
                        val snapped = ((v / 64f).roundToInt() * 64).coerceIn(512, 1536)
                        onUpdateTuning(tuning.copy(detLimitSideLen = snapped))
                    }
                )

                OcrTuningSliderRow(
                    title = "像素二值阈值 (detDbThresh)",
                    valueLabel = String.format(Locale.US, "%.2f", tuning.detDbThresh),
                    hint = "越低越容易检出浅灰/淡红价格字；过高会漏检浅色字",
                    value = tuning.detDbThresh,
                    range = 0.15f..0.55f,
                    steps = 19,
                    testTag = "slider_det_db_thresh",
                    onValueChange = { v ->
                        val rounded = (v * 100f).roundToInt() / 100f
                        onUpdateTuning(tuning.copy(detDbThresh = rounded))
                    }
                )

                OcrTuningSliderRow(
                    title = "文本框置信阈值 (detBoxThresh)",
                    valueLabel = String.format(Locale.US, "%.2f", tuning.detBoxThresh),
                    hint = "越低召回率越高；若商品图背景杂字多可调高过滤",
                    value = tuning.detBoxThresh,
                    range = 0.25f..0.80f,
                    steps = 21,
                    testTag = "slider_det_box_thresh",
                    onValueChange = { v ->
                        val rounded = (v * 100f).roundToInt() / 100f
                        onUpdateTuning(tuning.copy(detBoxThresh = rounded))
                    }
                )

                OcrTuningSliderRow(
                    title = "文本框扩张系数 (unclipRatio)",
                    valueLabel = String.format(Locale.US, "%.2f", tuning.detUnclipRatio),
                    hint = "控制裁剪框外扩幅度，若 ¥ 或小数点末尾被截断请调大",
                    value = tuning.detUnclipRatio,
                    range = 1.20f..2.30f,
                    steps = 21,
                    testTag = "slider_det_unclip",
                    onValueChange = { v ->
                        val rounded = (v * 20f).roundToInt() / 20f
                        onUpdateTuning(tuning.copy(detUnclipRatio = rounded))
                    }
                )

                OcrTuningSliderRow(
                    title = "识别行保留阈值 (recScoreThresh)",
                    valueLabel = String.format(Locale.US, "%.2f", tuning.recScoreThresh),
                    hint = "低于该置信度的乱码行会被自动丢弃",
                    value = tuning.recScoreThresh,
                    range = 0.20f..0.85f,
                    steps = 12,
                    testTag = "slider_rec_score",
                    onValueChange = { v ->
                        val rounded = (v * 20f).roundToInt() / 20f
                        onUpdateTuning(tuning.copy(recScoreThresh = rounded))
                    }
                )

                OcrTuningSliderRow(
                    title = "裁剪外扩安全边距 (boxPadding)",
                    valueLabel = "${tuning.boxPaddingPx} px",
                    hint = "在裁剪出的单行图片四周额外保留空白边距防切字",
                    value = tuning.boxPaddingPx.toFloat(),
                    range = 0f..12f,
                    steps = 11,
                    testTag = "slider_box_padding",
                    onValueChange = { v ->
                        onUpdateTuning(tuning.copy(boxPaddingPx = v.roundToInt().coerceIn(0, 12)))
                    }
                )

                OcrTuningSliderRow(
                    title = "ONNX CPU 推理线程数",
                    valueLabel = "${tuning.cpuThreads} 线程",
                    hint = "旗舰 8 核芯片建议 4~6 线程，老设备建议 2~4 线程",
                    value = tuning.cpuThreads.toFloat(),
                    range = 1f..8f,
                    steps = 6,
                    testTag = "slider_cpu_threads",
                    onValueChange = { v ->
                        onUpdateTuning(tuning.copy(cpuThreads = v.roundToInt().coerceIn(1, 8)))
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.glassSurface)
                        .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "双通道红橙价格增强重扫",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "首轮置信度偏低时自动放大并加深拼多多/淘宝红橙价签复扫择优",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = tuning.enableDualPassPriceBoost,
                        onCheckedChange = { onUpdateTuning(tuning.copy(enableDualPassPriceBoost = it)) },
                        modifier = Modifier.testTag("switch_ocr_dual_pass")
                    )
                }
            }
        }
    }

    // 3. Live Screenshot Side-by-Side Comparison Bench
    item(key = "ocr_live_benchmark_card") {
        val luma = LocalLumaColors.current
        LumaGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "实图一键对比评测台",
                            style = MaterialTheme.typography.titleSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "从相册选一张真实小票/电商截图，同图对比各本地引擎的耗时、原文和账单提取结果",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    if (benchmarkRuns.isNotEmpty() && !benchmarkRunning) {
                        LumaGlassChip(
                            text = "清空",
                            selected = false,
                            onClick = onClearBenchmarks,
                            modifier = Modifier.testTag("ocr_clear_benchmark_btn")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaPrimaryButton(
                        text = if (benchmarkRunning) "正在评测中…" else "选图全引擎对比",
                        onClick = { onPickImageForBenchmark(true) },
                        enabled = !benchmarkRunning,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ocr_benchmark_compare_all_btn")
                    )
                    LumaFrostedButton(
                        text = "仅测当前参数",
                        onClick = { onPickImageForBenchmark(false) },
                        enabled = !benchmarkRunning,
                        modifier = Modifier
                            .weight(0.85f)
                            .testTag("ocr_benchmark_current_btn")
                    )
                }

                if (benchmarkRunning) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = luma.cyan
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "正在逐个运行本地引擎推理，请稍候…",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                    }
                }

                benchmarkRuns.forEach { run ->
                    OcrBenchmarkResultCard(run = run)
                }
            }
        }
    }
}

@Composable
private fun OcrTuningSliderRow(
    title: String,
    valueLabel: String,
    hint: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    val luma = LocalLumaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = luma.textPrimary,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = luma.cyan,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = luma.cyan,
                activeTrackColor = luma.cyan,
                inactiveTrackColor = luma.glassBorderSubtle
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textTertiary,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun OcrBenchmarkResultCard(run: OcrBenchmarkRun) {
    val luma = LocalLumaColors.current
    var showRawText by remember(run.engineMode, run.elapsedMs) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(luma.glassSurface)
            .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = run.engineLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(luma.cyan.copy(alpha = 0.13f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${run.elapsedMs} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.cyan,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Text(
                text = "${run.lineCount} 行 · ${(run.confidence * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = if (run.confidence >= 0.80f) luma.incomeGreen else luma.warningAmber,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (run.errorMessage != null) {
            Text(
                text = run.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = luma.expenseCoral
            )
        } else {
            Text(
                text = run.templateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (run.draftSummaries.isEmpty()) {
                Text(
                    text = "未提取到有效账单金额（可尝试调低 detDbThresh 或开启电商小字预设）",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.warningAmber
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    run.draftSummaries.forEach { summary ->
                        Text(
                            text = "• $summary",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (run.rawText.isNotBlank()) {
                Text(
                    text = if (showRawText) "收起原始识别文本 ▲" else "查看原始识别文本 (${run.rawText.length} 字) ▼",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.cyan,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { showRawText = !showRawText }
                        .padding(vertical = 2.dp)
                )
                AnimatedVisibility(visible = showRawText) {
                    Text(
                        text = run.rawText,
                        style = MaterialTheme.typography.bodySmall,
                        color = luma.textSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(luma.glassStrong)
                            .padding(8.dp)
                    )
                }
            }
        }
    }
}

/**
 * Helper composable launcher inside AiEngineHubDialog that uses zero-permission Android Photo Picker
 * to run the live OCR comparison benchmark.
 */
@Composable
fun rememberOcrBenchmarkPicker(
    onPicked: (Uri, Boolean) -> Unit
): (Boolean) -> Unit {
    var pendingCompareAll by remember { mutableStateOf(true) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPicked(uri, pendingCompareAll)
    }
    return remember(launcher) {
        { compareAll ->
            pendingCompareAll = compareAll
            launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
}
