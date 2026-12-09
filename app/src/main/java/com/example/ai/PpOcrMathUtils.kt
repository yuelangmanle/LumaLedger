package com.example.ai

import androidx.compose.runtime.Immutable
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class LocalOcrEngineMode(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val badge: String,
    val subtitle: String
) {
    PP_OCR_V5(
        id = "pp_ocr_v5",
        displayName = "PP-OCRv5 Mobile（内置旗舰）",
        shortLabel = "PP-OCRv5",
        badge = "内置 · 推荐",
        subtitle = "21MB 内置安装包 · 18383 字库 · 复杂电商/热敏票据高精度"
    ),
    PP_OCR_V4(
        id = "pp_ocr_v4",
        displayName = "PP-OCRv4 Mobile（轻量可选）",
        shortLabel = "PP-OCRv4",
        badge = "可选 · 15MB",
        subtitle = "6623 精简字库 · 推理更快、内存更低 · 需按需下载"
    ),
    ML_KIT_V2(
        id = "ml_kit_v2",
        displayName = "ML Kit 中文 v2（超轻兜底）",
        shortLabel = "ML Kit",
        badge = "内置 · 极速",
        subtitle = "Google 通用轻量引擎 · ~120ms · 低配机省电保底"
    );

    companion object {
        fun fromId(raw: String?): LocalOcrEngineMode =
            entries.firstOrNull { it.id == raw } ?: PP_OCR_V5
    }
}

@Immutable
data class LocalOcrTuningConfig(
    val engineMode: LocalOcrEngineMode = LocalOcrEngineMode.PP_OCR_V5,
    val detLimitSideLen: Int = 960,
    val detDbThresh: Float = 0.30f,
    val detBoxThresh: Float = 0.52f,
    val detUnclipRatio: Float = 1.65f,
    val recScoreThresh: Float = 0.45f,
    val boxPaddingPx: Int = 4,
    val enableDualPassPriceBoost: Boolean = true,
    val cpuThreads: Int = 4
) {
    fun normalized(): LocalOcrTuningConfig = copy(
        detLimitSideLen = ((detLimitSideLen.coerceIn(512, 1600) + 16) / 32) * 32,
        detDbThresh = detDbThresh.coerceIn(0.12f, 0.65f),
        detBoxThresh = detBoxThresh.coerceIn(0.25f, 0.85f),
        detUnclipRatio = detUnclipRatio.coerceIn(1.15f, 2.40f),
        recScoreThresh = recScoreThresh.coerceIn(0.15f, 0.90f),
        boxPaddingPx = boxPaddingPx.coerceIn(0, 14),
        cpuThreads = cpuThreads.coerceIn(1, 8)
    )
}

data class DetectedTextBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val score: Float
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

data class CtcDecodeResult(
    val text: String,
    val confidence: Float
)

@Immutable
data class OcrBenchmarkRun(
    val engineMode: LocalOcrEngineMode,
    val engineLabel: String,
    val elapsedMs: Long,
    val lineCount: Int,
    val confidence: Float,
    val templateLabel: String,
    val rawText: String,
    val draftSummaries: List<String>,
    val errorMessage: String? = null
)

/**
 * Pure-Kotlin DBNet post-processing & SVTR CTC decoding utilities for PP-OCRv4 / PP-OCRv5 ONNX.
 * Zero OpenCV dependency; 100% JVM unit-testable.
 */
object PpOcrMathUtils {

    /**
     * Precomputed 256-entry float Lookup Tables for PaddleOCR DBNet ImageNet BGR normalization
     * and SVTR `[-1, 1]` normalization. Eliminates millions of per-pixel float divisions per scan.
     */
    val DET_LUT_B: FloatArray = FloatArray(256) { v -> ((v / 255f) - 0.485f) / 0.229f }
    val DET_LUT_G: FloatArray = FloatArray(256) { v -> ((v / 255f) - 0.456f) / 0.224f }
    val DET_LUT_R: FloatArray = FloatArray(256) { v -> ((v / 255f) - 0.406f) / 0.225f }
    val REC_LUT: FloatArray = FloatArray(256) { v -> ((v / 255f) - 0.5f) / 0.5f }

    /**
     * Ultra-fast zero-division ARGB -> CHW BGR float tensor fill for DBNet detection.
     */
    fun fillDbNetInputTensor(pixels: IntArray, dst: FloatArray, plane: Int) {
        val lutB = DET_LUT_B
        val lutG = DET_LUT_G
        val lutR = DET_LUT_R
        val plane2 = plane + plane
        val count = min(plane, pixels.size)
        for (i in 0 until count) {
            val px = pixels[i]
            dst[i] = lutB[px and 0xFF]
            dst[plane + i] = lutG[(px ushr 8) and 0xFF]
            dst[plane2 + i] = lutR[(px ushr 16) and 0xFF]
        }
    }

    /**
     * Ultra-fast zero-division ARGB -> CHW BGR `[-1, 1]` tensor fill for a single SVTR crop inside a batch.
     */
    fun fillSvtrBatchSample(
        cropPixels: IntArray,
        cropW: Int,
        cropH: Int,
        maxW: Int,
        dst: FloatArray,
        batchOffset: Int
    ) {
        val lut = REC_LUT
        val singlePlane = cropH * maxW
        val planeG = batchOffset + singlePlane
        val planeR = batchOffset + singlePlane + singlePlane
        for (y in 0 until cropH) {
            val srcRow = y * cropW
            val dstRow = y * maxW
            for (x in 0 until cropW) {
                val px = cropPixels[srcRow + x]
                val pos = dstRow + x
                dst[batchOffset + pos] = lut[px and 0xFF]
                dst[planeG + pos] = lut[(px ushr 8) and 0xFF]
                dst[planeR + pos] = lut[(px ushr 16) and 0xFF]
            }
        }
    }

    /**
     * Computes a deterministic 64-bit FNV-1a fingerprint from image dimensions and sampled pixels
     * for instant <0.05ms OCR result cache lookups on repeated scans.
     */
    fun computeFastImageFingerprint(width: Int, height: Int, samplePixels: IntArray): Long {
        var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
        val prime = 1099511628211L
        hash = (hash xor width.toLong()) * prime
        hash = (hash xor height.toLong()) * prime
        for (px in samplePixels) {
            hash = (hash xor px.toLong()) * prime
        }
        return hash
    }

    /**
     * Computes DBNet resize dimensions (multiples of 32) keeping aspect ratio while clamping long side.
     */
    fun computeDetResizeDims(srcW: Int, srcH: Int, limitSideLen: Int): Pair<Int, Int> {
        val safeW = srcW.coerceAtLeast(1)
        val safeH = srcH.coerceAtLeast(1)
        val maxSide = max(safeW, safeH)
        val ratio = if (maxSide > limitSideLen) {
            limitSideLen.toFloat() / maxSide.toFloat()
        } else {
            1.0f
        }
        val targetW = (((safeW * ratio) / 32f).roundToInt() * 32).coerceAtLeast(32)
        val targetH = (((safeH * ratio) / 32f).roundToInt() * 32).coerceAtLeast(32)
        return targetW to targetH
    }

    /**
     * Extracts unclipped text bounding boxes from a DBNet `[mapH x mapW]` probability map
     * using fast iterative 4-connected flood fill + Vatti rectangular unclip expansion.
     * Supports optional [minTopRatio] pruning (e.g., 0.042f) to skip phone status-bar noise BEFORE SVTR.
     */
    fun extractBoxesFromDbProbMap(
        probMap: FloatArray,
        mapW: Int,
        mapH: Int,
        origW: Int,
        origH: Int,
        dbThresh: Float = 0.30f,
        boxThresh: Float = 0.52f,
        unclipRatio: Float = 1.65f,
        paddingPx: Int = 4,
        maxBoxes: Int = 180,
        minTopRatio: Float = 0f
    ): List<DetectedTextBox> {
        val totalPixels = mapW * mapH
        if (mapW <= 0 || mapH <= 0 || probMap.size < totalPixels) return emptyList()

        val visited = BooleanArray(totalPixels)
        val queue = IntArray(totalPixels)
        val rawBoxes = ArrayList<DetectedTextBox>(48)

        val scaleX = origW.toFloat() / mapW.toFloat()
        val scaleY = origH.toFloat() / mapH.toFloat()
        val startRow = (mapH * minTopRatio.coerceIn(0f, 0.25f)).toInt().coerceIn(0, mapH - 1)
        val startPixel = startRow * mapW

        for (startIdx in startPixel until totalPixels) {
            if (visited[startIdx] || probMap[startIdx] < dbThresh) continue

            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            visited[startIdx] = true

            val startY = startIdx / mapW
            var minX = startIdx - startY * mapW
            var maxX = minX
            var minY = startY
            var maxY = startY
            var compCount = 0
            var compProbSum = 0f

            while (head < tail) {
                val cur = queue[head++]
                val cy = cur / mapW
                val cx = cur - cy * mapW
                compCount++
                compProbSum += probMap[cur]
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy

                // 4-neighbor expansion (modulo-free hot loop)
                if (cx > 0) {
                    val n = cur - 1
                    if (!visited[n] && probMap[n] >= dbThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cx + 1 < mapW) {
                    val n = cur + 1
                    if (!visited[n] && probMap[n] >= dbThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy > startRow) {
                    val n = cur - mapW
                    if (!visited[n] && probMap[n] >= dbThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy + 1 < mapH) {
                    val n = cur + mapW
                    if (!visited[n] && probMap[n] >= dbThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
            }

            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bw < 3 || bh < 3 || compCount < 8) continue

            // Fast bbox mean score (matches PaddleOCR box_score_fast) blended with component mean
            var bboxSum = 0f
            val bboxCount = bw * bh
            for (y in minY..maxY) {
                val rowOff = y * mapW
                for (x in minX..maxX) {
                    bboxSum += probMap[rowOff + x]
                }
            }
            val bboxMean = if (bboxCount > 0) bboxSum / bboxCount else 0f
            val compMean = compProbSum / compCount
            val effectiveScore = max(bboxMean, compMean * 0.92f)
            if (effectiveScore < boxThresh) continue

            // Vatti rectangular unclipping: distance = Area * unclipRatio / Perimeter
            val area = bw.toFloat() * bh.toFloat()
            val perimeter = 2f * (bw + bh).toFloat()
            val distance = (area * unclipRatio) / perimeter.coerceAtLeast(1f)
            val padX = distance * 0.98f
            val padY = distance * 0.86f

            val origLeft = (((minX - padX) * scaleX).roundToInt() - paddingPx).coerceIn(0, origW - 1)
            val origTop = (((minY - padY) * scaleY).roundToInt() - paddingPx).coerceIn(0, origH - 1)
            val origRight = (((maxX + 1 + padX) * scaleX).roundToInt() + paddingPx).coerceIn(origLeft + 1, origW)
            val origBottom = (((maxY + 1 + padY) * scaleY).roundToInt() + paddingPx).coerceIn(origTop + 1, origH)

            if (origRight - origLeft >= 6 && origBottom - origTop >= 6) {
                rawBoxes.add(
                    DetectedTextBox(
                        left = origLeft,
                        top = origTop,
                        right = origRight,
                        bottom = origBottom,
                        score = effectiveScore
                    )
                )
            }
        }

        // Keep top-scoring boxes if count exceeds cap, then order in reading order (top-to-bottom, left-to-right)
        val trimmed = if (rawBoxes.size > maxBoxes) {
            rawBoxes.sortedByDescending { it.score }.take(maxBoxes)
        } else {
            rawBoxes
        }
        return sortBoxesReadingOrder(trimmed)
    }

    fun sortBoxesReadingOrder(boxes: List<DetectedTextBox>): List<DetectedTextBox> {
        if (boxes.size <= 1) return boxes
        val sorted = boxes.sortedWith(compareBy<DetectedTextBox> { it.top }.thenBy { it.left }).toMutableList()
        // Local bubble fix for boxes on the same horizontal text line
        for (i in 0 until sorted.size - 1) {
            for (j in i downTo 0) {
                val a = sorted[j]
                val b = sorted[j + 1]
                val minH = min(a.height, b.height).coerceAtLeast(8)
                if (kotlin.math.abs(b.top - a.top) < minH * 0.45f && b.left < a.left) {
                    sorted[j] = b
                    sorted[j + 1] = a
                } else {
                    break
                }
            }
        }
        return sorted
    }

    /**
     * Builds the exact PaddleOCR CTC character table (`index 0 = blank`, `1..N = dictLines`, `N+1 = " "` when space enabled).
     */
    fun buildCtcCharTable(dictLines: List<String>, includeTrailingSpace: Boolean = true): Array<String> {
        val size = 1 + dictLines.size + if (includeTrailingSpace) 1 else 0
        return Array(size) { idx ->
            when {
                idx == 0 -> ""
                idx <= dictLines.size -> dictLines[idx - 1]
                else -> " "
            }
        }
    }

    /**
     * Decodes a single `[timeSteps x numClasses]` flat row from PP-OCRv4/v5 SVTR output using CTC greedy decoding.
     * Supports both already-softmaxed outputs (PP-OCRv4/v5 ONNX default) and raw logit outputs automatically.
     */
    fun decodeCtcGreedy(
        scores: FloatArray,
        batchOffset: Int,
        timeSteps: Int,
        numClasses: Int,
        charTable: Array<String>
    ): CtcDecodeResult {
        if (timeSteps <= 0 || numClasses <= 1) return CtcDecodeResult("", 0f)
        val sb = StringBuilder()
        var prevIdx = 0
        var probSum = 0f
        var charCount = 0

        for (t in 0 until timeSteps) {
            val rowStart = batchOffset + t * numClasses
            if (rowStart + numClasses > scores.size) break

            var bestIdx = 0
            var bestVal = scores[rowStart]
            var minVal = bestVal
            for (c in 1 until numClasses) {
                val v = scores[rowStart + c]
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
                if (v < minVal) minVal = v
            }

            if (bestIdx != 0 && bestIdx != prevIdx) {
                // If output looks like already-softmaxed probability ([0, 1]), use directly; else compute softmax prob
                val prob = if (minVal >= -0.01f && bestVal <= 1.01f) {
                    bestVal.coerceIn(0f, 1f)
                } else {
                    var sumExp = 0.0
                    for (c in 0 until numClasses) {
                        sumExp += exp((scores[rowStart + c] - bestVal).toDouble())
                    }
                    (1.0 / sumExp.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
                }
                if (bestIdx < charTable.size) {
                    sb.append(charTable[bestIdx])
                    probSum += prob
                    charCount++
                }
            }
            prevIdx = bestIdx
        }

        val decoded = sb.toString().trim()
        val meanConf = if (charCount > 0) (probSum / charCount) else 0f
        return CtcDecodeResult(decoded, meanConf)
    }
}
