package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A preprocessed image tile ready for offline OCR inference.
 * Coordinates returned by the OCR engine on [bitmap] are mapped back to full-page space using
 * [scaleFromPreparedToOriginal] and [offsetYInPrepared].
 */
data class OcrPreprocessedTile(
    val bitmap: Bitmap,
    val ownsBitmap: Boolean,
    val offsetYInPrepared: Int,
    val fullPreparedWidth: Int,
    val fullPreparedHeight: Int,
    val wasDarkInverted: Boolean,
    val wasContrastEnhanced: Boolean
)

/**
 * 5-Layer Android Bitmap Preprocessor & Long-Screenshot Vertical Tiler for Chinese Receipts/Screenshots:
 *
 * 1. Resolution normalization (scales oversized 48MP photos down to 1440px width; upscales tiny <640px receipts).
 * 2. Dark-mode auto-detection & luminance inversion (turns white-on-dark WeChat/Alipay/Meituan screenshots
 *    into high-contrast dark-on-light images where ML Kit Chinese v2 accuracy jumps dramatically).
 * 3. Low-contrast thermal paper receipt enhancement (adaptive contrast stretch for faded supermarket receipts).
 * 4. Overlapping vertical tiling for tall screenshots (height / width > 2.15 or height > 2400px) so ML Kit
 *    never downscales long bill lists or multi-item orders into unreadable blurry text.
 * 5. Pure-Kotlin 2D IoU line deduplication across overlapping tile seams (100% JVM unit-testable).
 */
object ReceiptImagePreprocessor {

    private const val TARGET_MAX_WIDTH = 1440
    private const val TARGET_MIN_WIDTH = 720
    private const val PRICE_BOOST_MAX_WIDTH = 1920
    private const val TILE_HEIGHT = 1520
    private const val PRICE_BOOST_TILE_HEIGHT = 1760
    private const val TILE_OVERLAP_RATIO = 0.18f
    private const val DARK_MODE_LUMA_THRESHOLD = 94f
    private const val LOW_CONTRAST_STD_THRESHOLD = 42f

    fun prepareTilesForOcr(source: Bitmap): List<OcrPreprocessedTile> {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)

        // 1. Normalize width for crisp character stroke thickness (~24–40px per Chinese glyph)
        val scale = when {
            srcW > TARGET_MAX_WIDTH -> TARGET_MAX_WIDTH.toFloat() / srcW.toFloat()
            srcW < TARGET_MIN_WIDTH && srcW >= 240 -> (TARGET_MIN_WIDTH.toFloat() / srcW.toFloat()).coerceAtMost(2.0f)
            else -> 1.0f
        }
        val normW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val normH = (srcH * scale).roundToInt().coerceAtLeast(1)
        val normalized = if (abs(scale - 1.0f) > 0.03f) {
            Bitmap.createScaledBitmap(source, normW, normH, true)
        } else {
            source
        }
        val ownsNormalized = normalized !== source

        // 2. Analyze luminance & contrast on a fast 24x24 sample grid (<1ms)
        val stats = sampleLuminanceStats(normalized)
        val isDarkMode = stats.meanLuma < DARK_MODE_LUMA_THRESHOLD && stats.brightRatio > 0.015f
        val isFadedReceipt = !isDarkMode && stats.meanLuma > 135f && stats.stdDevLuma < LOW_CONTRAST_STD_THRESHOLD

        val enhanced: Bitmap
        val ownsEnhanced: Boolean
        if (isDarkMode || isFadedReceipt) {
            enhanced = applyToneEnhancement(normalized, invertDark = isDarkMode, boostContrast = true)
            ownsEnhanced = true
            if (ownsNormalized) runCatching { normalized.recycle() }
        } else {
            enhanced = normalized
            ownsEnhanced = ownsNormalized
        }

        // 3. Slice tall screenshots into overlapping vertical tiles to prevent internal OCR downscaling
        return sliceVerticalTiles(
            enhanced = enhanced,
            ownsEnhanced = ownsEnhanced,
            tileHeight = TILE_HEIGHT,
            wasDarkInverted = isDarkMode,
            wasContrastEnhanced = isDarkMode || isFadedReceipt
        )
    }

    /**
     * Pass-2 High-Contrast Red/Orange Price-Ink Boost & Super-Resolution Preprocessor.
     * Targets Chinese e-commerce screenshots (Pinduoduo #E02E24, Taobao #FF5000, JD #FA2C19) and
     * small-font faded receipts where standard luminance washes out colored price badges or tiny decimals.
     */
    fun preparePriceBoostTilesForOcr(source: Bitmap): List<OcrPreprocessedTile> {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)

        // Upscale standard screenshots ~1.45x (capped at 1920px wide) so small ¥ / decimal strokes separate crisply
        val targetW = (srcW * 1.45f).roundToInt().coerceIn(960, PRICE_BOOST_MAX_WIDTH)
        val scale = (targetW.toFloat() / srcW.toFloat()).coerceIn(0.65f, 2.0f)
        val normW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val normH = (srcH * scale).roundToInt().coerceAtLeast(1)
        val scaled = if (abs(scale - 1.0f) > 0.04f) {
            Bitmap.createScaledBitmap(source, normW, normH, true)
        } else {
            source
        }
        val ownsScaled = scaled !== source

        val stats = sampleLuminanceStats(scaled)
        val isDarkMode = stats.meanLuma < DARK_MODE_LUMA_THRESHOLD && stats.brightRatio > 0.015f
        val boosted = applyPriceInkBoost(scaled, invertDark = isDarkMode)
        if (ownsScaled) runCatching { scaled.recycle() }

        return sliceVerticalTiles(
            enhanced = boosted,
            ownsEnhanced = true,
            tileHeight = PRICE_BOOST_TILE_HEIGHT,
            wasDarkInverted = isDarkMode,
            wasContrastEnhanced = true
        )
    }

    private fun sliceVerticalTiles(
        enhanced: Bitmap,
        ownsEnhanced: Boolean,
        tileHeight: Int,
        wasDarkInverted: Boolean,
        wasContrastEnhanced: Boolean
    ): List<OcrPreprocessedTile> {
        val aspect = enhanced.height.toFloat() / enhanced.width.toFloat().coerceAtLeast(1f)
        val shouldTile = enhanced.height > 2350 || (aspect > 2.15f && enhanced.height > 1750)
        if (!shouldTile) {
            return listOf(
                OcrPreprocessedTile(
                    bitmap = enhanced,
                    ownsBitmap = ownsEnhanced,
                    offsetYInPrepared = 0,
                    fullPreparedWidth = enhanced.width,
                    fullPreparedHeight = enhanced.height,
                    wasDarkInverted = wasDarkInverted,
                    wasContrastEnhanced = wasContrastEnhanced
                )
            )
        }

        val overlapPx = (tileHeight * TILE_OVERLAP_RATIO).roundToInt()
        val stepPx = (tileHeight - overlapPx).coerceAtLeast(600)
        val tiles = mutableListOf<OcrPreprocessedTile>()
        var y = 0
        while (y < enhanced.height && tiles.size < 8) {
            val sliceH = min(tileHeight, enhanced.height - y)
            if (sliceH < 120 && tiles.isNotEmpty()) break
            val slice = Bitmap.createBitmap(enhanced, 0, y, enhanced.width, sliceH)
            tiles.add(
                OcrPreprocessedTile(
                    bitmap = slice,
                    ownsBitmap = true,
                    offsetYInPrepared = y,
                    fullPreparedWidth = enhanced.width,
                    fullPreparedHeight = enhanced.height,
                    wasDarkInverted = wasDarkInverted,
                    wasContrastEnhanced = wasContrastEnhanced
                )
            )
            if (y + sliceH >= enhanced.height) break
            y += stepPx
        }
        if (ownsEnhanced) runCatching { enhanced.recycle() }
        return tiles
    }

    private data class LumaStats(val meanLuma: Float, val stdDevLuma: Float, val brightRatio: Float)

    private fun sampleLuminanceStats(bitmap: Bitmap): LumaStats {
        val w = bitmap.width
        val h = bitmap.height
        val cols = min(24, w).coerceAtLeast(1)
        val rows = min(24, h).coerceAtLeast(1)
        val samples = FloatArray(cols * rows)
        var idx = 0
        var sum = 0.0
        var brightCount = 0
        for (r in 0 until rows) {
            val py = ((r + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
            for (c in 0 until cols) {
                val px = ((c + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
                val pixel = bitmap.getPixel(px, py)
                val luma = 0.299f * Color.red(pixel) + 0.587f * Color.green(pixel) + 0.114f * Color.blue(pixel)
                samples[idx++] = luma
                sum += luma
                if (luma > 145f) brightCount++
            }
        }
        val mean = (sum / idx.coerceAtLeast(1)).toFloat()
        var varSum = 0.0
        for (i in 0 until idx) {
            val d = samples[i] - mean
            varSum += d * d
        }
        val std = kotlin.math.sqrt(varSum / idx.coerceAtLeast(1)).toFloat()
        return LumaStats(mean, std, brightCount.toFloat() / idx.coerceAtLeast(1))
    }

    private fun applyToneEnhancement(src: Bitmap, invertDark: Boolean, boostContrast: Boolean): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = ColorMatrix()
        if (invertDark) {
            // Invert dark-mode screenshot into clean black-on-white + slight contrast boost
            val c = 1.18f
            val t = (1f - c) * 128f
            matrix.set(
                floatArrayOf(
                    -c, 0f, 0f, 0f, 255f * c + t,
                    0f, -c, 0f, 0f, 255f * c + t,
                    0f, 0f, -c, 0f, 255f * c + t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        } else if (boostContrast) {
            // Grayscale + 1.38x contrast boost for faded thermal paper receipts
            val sat = ColorMatrix().apply { setSaturation(0f) }
            val c = 1.38f
            val t = (-0.5f * c + 0.5f) * 255f
            val contrast = ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            matrix.postConcat(sat)
            matrix.postConcat(contrast)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * Converts red/orange price ink (high R, low G/B) into deep charcoal against crisp white paper
     * via a G/B-weighted monochrome projection + 1.52x contrast stretch.
     */
    private fun applyPriceInkBoost(src: Bitmap, invertDark: Boolean): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = ColorMatrix()
        if (invertDark) {
            val inv = ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            matrix.postConcat(inv)
        }
        // G/B-dominant grayscale keeps white=255, black=0, and pushes red/orange prices down to dark ink
        val redInkDarken = ColorMatrix(
            floatArrayOf(
                0.08f, 0.62f, 0.30f, 0f, 0f,
                0.08f, 0.62f, 0.30f, 0f, 0f,
                0.08f, 0.62f, 0.30f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val c = 1.52f
        val t = (-0.5f * c + 0.5f) * 255f
        val contrast = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        matrix.postConcat(redInkDarken)
        matrix.postConcat(contrast)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * Pure-Kotlin deduplicator for OCR bounding boxes stitched from overlapping vertical tiles.
     * Drops duplicate detections across tile seam overlaps while keeping the cleaner/longer text.
     */
    fun deduplicateStitchedLines(lines: List<OcrSpatialLine>): List<OcrSpatialLine> {
        if (lines.size <= 1) return lines
        val sorted = lines.sortedWith(compareBy<OcrSpatialLine> { it.top }.thenBy { it.left })
        val kept = mutableListOf<OcrSpatialLine>()

        for (cand in sorted) {
            val dupIdx = kept.indexOfFirst { existing ->
                val yOverlap = min(existing.bottom, cand.bottom) - max(existing.top, cand.top)
                val minH = min(existing.height, cand.height).coerceAtLeast(1f)
                if (yOverlap / minH < 0.52f) return@indexOfFirst false

                val xOverlap = min(existing.right, cand.right) - max(existing.left, cand.left)
                val minW = min(existing.width, cand.width).coerceAtLeast(1f)
                if (xOverlap / minW < 0.45f) return@indexOfFirst false

                val a = existing.text.replace(" ", "")
                val b = cand.text.replace(" ", "")
                a == b || a.contains(b) || b.contains(a) || (yOverlap / minH >= 0.72f && xOverlap / minW >= 0.72f)
            }
            if (dupIdx < 0) {
                kept.add(cand)
            } else {
                // Keep whichever overlapping box captured fuller text
                if (cand.text.length > kept[dupIdx].text.length) {
                    kept[dupIdx] = cand
                }
            }
        }
        return kept
    }
}
