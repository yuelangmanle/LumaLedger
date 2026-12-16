package com.example.sync

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Zero-dependency, pure-Kotlin ISO/IEC 18004 QR Code Decoder (Versions 1–10, EC Levels L/M/Q/H).
 *
 * Features:
 *  - ZXing-grade HybridBinarizer (local 8x8 block adaptive threshold + 5x5 smoothing) + Otsu fallback
 *  - Multi-pass 1:1:3:1:1 finder pattern detection (horizontal + vertical + diagonal cross-checks)
 *  - Alignment pattern refinement + exact 3x3 projective perspective homography (handles phone tilt & any rotation)
 *  - BCH(15, 5) format info decoding with up to 3-bit Hamming error correction
 *  - Full Reed-Solomon GF(256) error correction (Euclidean algorithm + Chien search + Forney)
 *  - Supports Byte (UTF-8), Alphanumeric, Numeric, and ECI segments
 */
object LumaQrCodeDecoder {

    private data class RsBlockSpec(
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int
    ) {
        val totalDataCodewords: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
        val totalCodewords: Int get() = totalDataCodewords + (g1Blocks + g2Blocks) * ecPerBlock
    }

    // EC Level format indicator bits (ISO/IEC 18004): L=01, M=00, Q=11, H=10
    private enum class EcLevel(val formatBits: Int) {
        M(0b00), L(0b01), H(0b10), Q(0b11);

        companion object {
            fun fromFormatBits(bits: Int): EcLevel = when (bits and 0x3) {
                0b00 -> M
                0b01 -> L
                0b10 -> H
                else -> Q
            }
        }
    }

    private val ALIGNMENT_CENTERS: Array<IntArray> = arrayOf(
        intArrayOf(), // V0 unused
        intArrayOf(), // V1
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46),
        intArrayOf(6, 28, 50)
    )

    // Complete ISO/IEC 18004 RS block tables for Versions 1..10, EC Levels L/M/Q/H
    private val RS_SPECS: Map<Pair<Int, EcLevel>, RsBlockSpec> = mapOf(
        // Version 1
        (1 to EcLevel.L) to RsBlockSpec(7, 1, 19, 0, 0),
        (1 to EcLevel.M) to RsBlockSpec(10, 1, 16, 0, 0),
        (1 to EcLevel.Q) to RsBlockSpec(13, 1, 13, 0, 0),
        (1 to EcLevel.H) to RsBlockSpec(17, 1, 9, 0, 0),
        // Version 2
        (2 to EcLevel.L) to RsBlockSpec(10, 1, 34, 0, 0),
        (2 to EcLevel.M) to RsBlockSpec(16, 1, 28, 0, 0),
        (2 to EcLevel.Q) to RsBlockSpec(22, 1, 22, 0, 0),
        (2 to EcLevel.H) to RsBlockSpec(28, 1, 16, 0, 0),
        // Version 3
        (3 to EcLevel.L) to RsBlockSpec(15, 1, 55, 0, 0),
        (3 to EcLevel.M) to RsBlockSpec(26, 1, 44, 0, 0),
        (3 to EcLevel.Q) to RsBlockSpec(18, 2, 17, 0, 0),
        (3 to EcLevel.H) to RsBlockSpec(22, 2, 13, 0, 0),
        // Version 4
        (4 to EcLevel.L) to RsBlockSpec(20, 1, 80, 0, 0),
        (4 to EcLevel.M) to RsBlockSpec(18, 2, 32, 0, 0),
        (4 to EcLevel.Q) to RsBlockSpec(26, 2, 24, 0, 0),
        (4 to EcLevel.H) to RsBlockSpec(16, 4, 9, 0, 0),
        // Version 5
        (5 to EcLevel.L) to RsBlockSpec(26, 1, 108, 0, 0),
        (5 to EcLevel.M) to RsBlockSpec(24, 2, 43, 0, 0),
        (5 to EcLevel.Q) to RsBlockSpec(18, 2, 15, 2, 16),
        (5 to EcLevel.H) to RsBlockSpec(22, 2, 11, 2, 12),
        // Version 6
        (6 to EcLevel.L) to RsBlockSpec(18, 2, 68, 0, 0),
        (6 to EcLevel.M) to RsBlockSpec(16, 4, 27, 0, 0),
        (6 to EcLevel.Q) to RsBlockSpec(24, 4, 19, 0, 0),
        (6 to EcLevel.H) to RsBlockSpec(28, 4, 15, 0, 0),
        // Version 7
        (7 to EcLevel.L) to RsBlockSpec(20, 2, 78, 0, 0),
        (7 to EcLevel.M) to RsBlockSpec(18, 4, 31, 0, 0),
        (7 to EcLevel.Q) to RsBlockSpec(18, 2, 14, 4, 15),
        (7 to EcLevel.H) to RsBlockSpec(26, 4, 13, 1, 14),
        // Version 8
        (8 to EcLevel.L) to RsBlockSpec(24, 2, 97, 0, 0),
        (8 to EcLevel.M) to RsBlockSpec(22, 2, 38, 2, 39),
        (8 to EcLevel.Q) to RsBlockSpec(22, 4, 18, 2, 19),
        (8 to EcLevel.H) to RsBlockSpec(26, 4, 14, 2, 15),
        // Version 9
        (9 to EcLevel.L) to RsBlockSpec(30, 2, 116, 0, 0),
        (9 to EcLevel.M) to RsBlockSpec(22, 3, 36, 2, 37),
        (9 to EcLevel.Q) to RsBlockSpec(20, 4, 16, 4, 17),
        (9 to EcLevel.H) to RsBlockSpec(24, 4, 12, 4, 13),
        // Version 10
        (10 to EcLevel.L) to RsBlockSpec(18, 2, 68, 2, 69),
        (10 to EcLevel.M) to RsBlockSpec(26, 4, 43, 1, 44),
        (10 to EcLevel.Q) to RsBlockSpec(24, 6, 19, 2, 20),
        (10 to EcLevel.H) to RsBlockSpec(28, 6, 15, 2, 16)
    )

    // Precomputed 32 valid masked 15-bit format codewords
    private val FORMAT_LOOKUP: IntArray = IntArray(32) { data ->
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        ((data shl 10) or rem) xor 0x5412
    }

    // GF(256) log / antilog tables for primitive polynomial 0x11D
    private val gfExp = IntArray(512)
    private val gfLog = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if (x >= 256) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            gfExp[i] = gfExp[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else gfExp[gfLog[a] + gfLog[b]]

    private fun gfInv(a: Int): Int {
        if (a == 0) throw ArithmeticException("GF(256) inverse of zero")
        return gfExp[255 - gfLog[a]]
    }

    private fun gfDiv(a: Int, b: Int): Int =
        if (a == 0) 0 else gfMul(a, gfInv(b))

    /**
     * Decodes a QR Code directly from an Android [Bitmap] (gallery screenshot or rendered preview).
     */
    fun decodeBitmap(bitmap: Bitmap): String? {
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW < 21 || srcH < 21) return null

        val maxDim = 640
        val step = max(1, max(srcW, srcH) / maxDim)
        val w = srcW / step
        val h = srcH / step
        val pixels = IntArray(srcW)
        val gray = ByteArray(w * h)
        for (y in 0 until h) {
            bitmap.getPixels(pixels, 0, srcW, 0, y * step, srcW, 1)
            val rowOff = y * w
            for (x in 0 until w) {
                val p = pixels[x * step]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                gray[rowOff + x] = ((r * 77 + g * 150 + b * 29) ushr 8).toByte()
            }
        }
        return decodeGrayscale(gray, w, h)
    }

    /**
     * Decodes a QR Code directly from an 8-bit luminance buffer (e.g., CameraX YUV_420_888 Y-plane).
     */
    fun decodeGrayscale(
        luminance: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width
    ): String? {
        if (width < 21 || height < 21) return null
        val maxDim = 640
        val step = max(1, max(width, height) / maxDim)
        val w = width / step
        val h = height / step
        val gray = if (step == 1 && rowStride == width && luminance.size >= w * h) {
            luminance
        } else {
            ByteArray(w * h).also { out ->
                for (y in 0 until h) {
                    val srcRow = y * step * rowStride
                    val dstRow = y * w
                    for (x in 0 until w) {
                        val idx = srcRow + x * step
                        out[dstRow + x] = if (idx < luminance.size) luminance[idx] else 0
                    }
                }
            }
        }

        // Pass 1: Hybrid local adaptive binarizer (best for handheld camera with glare/uneven lighting)
        val hybridBits = binarizeHybrid(gray, w, h)
        decodeBinaryImage(hybridBits, w, h)?.let { return it }

        // Pass 2: Global Otsu threshold (best for crisp screenshots & high-contrast OLED screens)
        val otsuBits = binarizeOtsu(gray, w, h)
        return decodeBinaryImage(otsuBits, w, h)
    }

    /**
     * Directly decodes a clean module [LumaQrCodeGenerator.QrMatrix] (useful for tests & verification).
     */
    fun decodeMatrix(matrix: LumaQrCodeGenerator.QrMatrix): String? =
        decodeBitMatrix(matrix.modules, matrix.size)

    // -------------------------------------------------------------------------
    // Stage 1: Adaptive Hybrid + Otsu Binarization
    // -------------------------------------------------------------------------

    private fun binarizeHybrid(gray: ByteArray, width: Int, height: Int): BooleanArray {
        val blockSize = 8
        val bw = (width + blockSize - 1) / blockSize
        val bh = (height + blockSize - 1) / blockSize
        val blackPoints = IntArray(bw * bh)

        for (by in 0 until bh) {
            val yStart = min(by * blockSize, max(0, height - blockSize))
            val yEnd = min(yStart + blockSize, height)
            for (bx in 0 until bw) {
                val xStart = min(bx * blockSize, max(0, width - blockSize))
                val xEnd = min(xStart + blockSize, width)
                var sum = 0
                var minLum = 255
                var maxLum = 0
                var count = 0
                for (y in yStart until yEnd) {
                    val row = y * width
                    for (x in xStart until xEnd) {
                        val v = gray[row + x].toInt() and 0xFF
                        sum += v
                        if (v < minLum) minLum = v
                        if (v > maxLum) maxLum = v
                        count++
                    }
                }
                var avg = if (count > 0) sum / count else 128
                if (maxLum - minLum <= 24) {
                    avg = minLum / 2
                    if (by > 0 && bx > 0) {
                        val neighborAvg = (
                            blackPoints[(by - 1) * bw + bx] +
                                2 * blackPoints[by * bw + (bx - 1)] +
                                blackPoints[(by - 1) * bw + (bx - 1)]
                            ) / 4
                        if (minLum < neighborAvg) avg = neighborAvg
                    }
                }
                blackPoints[by * bw + bx] = avg
            }
        }

        val out = BooleanArray(width * height)
        for (by in 0 until bh) {
            val top = (by - 2).coerceIn(0, max(0, bh - 5))
            val bottom = min(bh - 1, top + 4)
            val yStart = by * blockSize
            val yEnd = min(yStart + blockSize, height)
            for (bx in 0 until bw) {
                val left = (bx - 2).coerceIn(0, max(0, bw - 5))
                val right = min(bw - 1, left + 4)
                var sum = 0
                var cnt = 0
                for (yy in top..bottom) {
                    val row = yy * bw
                    for (xx in left..right) {
                        sum += blackPoints[row + xx]
                        cnt++
                    }
                }
                val threshold = if (cnt > 0) sum / cnt else 128
                val xStart = bx * blockSize
                val xEnd = min(xStart + blockSize, width)
                for (y in yStart until yEnd) {
                    val row = y * width
                    for (x in xStart until xEnd) {
                        out[row + x] = (gray[row + x].toInt() and 0xFF) <= threshold
                    }
                }
            }
        }
        return out
    }

    private fun binarizeOtsu(gray: ByteArray, width: Int, height: Int): BooleanArray {
        val hist = IntArray(256)
        for (b in gray) hist[b.toInt() and 0xFF]++
        val total = gray.size
        var sumAll = 0.0
        for (i in 0 until 256) sumAll += i * hist[i]

        var sumB = 0.0
        var wB = 0
        var maxVar = -1.0
        var threshold = 128
        for (t in 0 until 256) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val diff = mB - mF
            val between = wB.toDouble() * wF.toDouble() * diff * diff
            if (between > maxVar) {
                maxVar = between
                threshold = t
            }
        }
        return BooleanArray(width * height) { (gray[it].toInt() and 0xFF) <= threshold }
    }

    // -------------------------------------------------------------------------
    // Stage 2: Finder Pattern Detection & Geometry
    // -------------------------------------------------------------------------

    private data class FinderCenter(
        val x: Float,
        val y: Float,
        val moduleSize: Float,
        val count: Int = 1
    )

    private fun decodeBinaryImage(bits: BooleanArray, width: Int, height: Int): String? {
        val candidates = findFinderPatterns(bits, width, height)
        if (candidates.size < 3) return null

        val triples = selectBestFinderTriples(candidates)
        for (triple in triples) {
            val (ul, ur, bl) = orderFinderPatterns(triple.first, triple.second, triple.third)
            val result = sampleAndDecodeFromFinders(bits, width, height, ul, ur, bl)
            if (result != null) return result
        }
        return null
    }

    private fun findFinderPatterns(bits: BooleanArray, width: Int, height: Int): List<FinderCenter> {
        val centers = mutableListOf<FinderCenter>()
        val rowStep = max(2, height / 220)
        val counts = IntArray(5)

        var y = rowStep / 2
        while (y < height) {
            val rowOff = y * width
            counts.fill(0)
            var state = 0
            for (x in 0 until width) {
                val dark = bits[rowOff + x]
                if (dark) {
                    if ((state and 1) == 1) state++
                    counts[state]++
                } else {
                    if ((state and 1) == 0) {
                        if (state == 4) {
                            if (matchesFinderRatio(counts)) {
                                confirmAndRecordFinder(bits, width, height, counts, y, x, centers)
                                state = 0
                                counts.fill(0)
                            } else {
                                counts[0] = counts[2]
                                counts[1] = counts[3]
                                counts[2] = counts[4]
                                counts[3] = 1
                                counts[4] = 0
                                state = 3
                            }
                        } else {
                            state++
                            counts[state]++
                        }
                    } else {
                        counts[state]++
                    }
                }
            }
            if (state == 4 && matchesFinderRatio(counts)) {
                confirmAndRecordFinder(bits, width, height, counts, y, width, centers)
            }
            y += rowStep
        }
        return centers.sortedByDescending { it.count }.take(12)
    }

    private fun matchesFinderRatio(c: IntArray): Boolean {
        val total = c[0] + c[1] + c[2] + c[3] + c[4]
        if (total < 7) return false
        val moduleSize = total / 7f
        val maxVar = moduleSize * 0.62f
        return abs(moduleSize - c[0]) < maxVar &&
            abs(moduleSize - c[1]) < maxVar &&
            abs(3f * moduleSize - c[2]) < 3f * maxVar &&
            abs(moduleSize - c[3]) < maxVar &&
            abs(moduleSize - c[4]) < maxVar
    }

    private fun centerFromEnd(c: IntArray, end: Int): Float =
        (end - c[4] - c[3]) - c[2] / 2f

    private fun confirmAndRecordFinder(
        bits: BooleanArray,
        width: Int,
        height: Int,
        stateCounts: IntArray,
        row: Int,
        colEnd: Int,
        centers: MutableList<FinderCenter>
    ) {
        val total = stateCounts[0] + stateCounts[1] + stateCounts[2] + stateCounts[3] + stateCounts[4]
        var cx = centerFromEnd(stateCounts, colEnd)
        val cy = crossCheckVertical(bits, width, height, row, cx.toInt(), stateCounts[2], total)
        if (cy.isNaN()) return
        cx = crossCheckHorizontal(bits, width, height, cx.toInt(), cy.toInt(), stateCounts[2], total)
        if (cx.isNaN()) return
        val modSize = total / 7f
        if (!crossCheckDiagonal(bits, width, height, cy.toInt(), cx.toInt(), modSize)) return

        for (i in centers.indices) {
            val existing = centers[i]
            val dist = hypot((existing.x - cx).toDouble(), (existing.y - cy).toDouble()).toFloat()
            val modDiff = abs(existing.moduleSize - modSize)
            if (dist <= max(existing.moduleSize * 2.2f, 8f) && modDiff <= max(1.5f, existing.moduleSize * 0.45f)) {
                val n = existing.count + 1
                centers[i] = FinderCenter(
                    x = (existing.x * existing.count + cx) / n,
                    y = (existing.y * existing.count + cy) / n,
                    moduleSize = (existing.moduleSize * existing.count + modSize) / n,
                    count = n
                )
                return
            }
        }
        centers.add(FinderCenter(cx, cy, modSize, 1))
    }

    private fun crossCheckVertical(
        bits: BooleanArray,
        width: Int,
        height: Int,
        startRow: Int,
        centerCol: Int,
        maxCount: Int,
        originalTotal: Int
    ): Float {
        if (centerCol !in 0 until width) return Float.NaN
        val c = IntArray(5)
        var i = startRow
        while (i >= 0 && bits[i * width + centerCol]) { c[2]++; i-- }
        if (i < 0) return Float.NaN
        while (i >= 0 && !bits[i * width + centerCol] && c[1] <= maxCount) { c[1]++; i-- }
        if (i < 0 || c[1] > maxCount) return Float.NaN
        while (i >= 0 && bits[i * width + centerCol] && c[0] <= maxCount) { c[0]++; i-- }
        if (c[0] > maxCount) return Float.NaN

        i = startRow + 1
        while (i < height && bits[i * width + centerCol]) { c[2]++; i++ }
        if (i == height) return Float.NaN
        while (i < height && !bits[i * width + centerCol] && c[3] < maxCount) { c[3]++; i++ }
        if (i == height || c[3] >= maxCount) return Float.NaN
        while (i < height && bits[i * width + centerCol] && c[4] < maxCount) { c[4]++; i++ }
        if (c[4] >= maxCount) return Float.NaN

        val total = c[0] + c[1] + c[2] + c[3] + c[4]
        if (5 * abs(total - originalTotal) >= 2 * originalTotal) return Float.NaN
        return if (matchesFinderRatio(c)) centerFromEnd(c, i) else Float.NaN
    }

    private fun crossCheckHorizontal(
        bits: BooleanArray,
        width: Int,
        height: Int,
        startCol: Int,
        centerRow: Int,
        maxCount: Int,
        originalTotal: Int
    ): Float {
        if (centerRow !in 0 until height) return Float.NaN
        val rowOff = centerRow * width
        val c = IntArray(5)
        var j = startCol
        while (j >= 0 && bits[rowOff + j]) { c[2]++; j-- }
        if (j < 0) return Float.NaN
        while (j >= 0 && !bits[rowOff + j] && c[1] <= maxCount) { c[1]++; j-- }
        if (j < 0 || c[1] > maxCount) return Float.NaN
        while (j >= 0 && bits[rowOff + j] && c[0] <= maxCount) { c[0]++; j-- }
        if (c[0] > maxCount) return Float.NaN

        j = startCol + 1
        while (j < width && bits[rowOff + j]) { c[2]++; j++ }
        if (j == width) return Float.NaN
        while (j < width && !bits[rowOff + j] && c[3] < maxCount) { c[3]++; j++ }
        if (j == width || c[3] >= maxCount) return Float.NaN
        while (j < width && bits[rowOff + j] && c[4] < maxCount) { c[4]++; j++ }
        if (c[4] >= maxCount) return Float.NaN

        val total = c[0] + c[1] + c[2] + c[3] + c[4]
        if (5 * abs(total - originalTotal) >= 2 * originalTotal) return Float.NaN
        return if (matchesFinderRatio(c)) centerFromEnd(c, j) else Float.NaN
    }

    private fun crossCheckDiagonal(
        bits: BooleanArray,
        width: Int,
        height: Int,
        centerRow: Int,
        centerCol: Int,
        moduleSize: Float
    ): Boolean {
        val maxStep = max(4, (moduleSize * 6f).roundToInt())
        val c = IntArray(5)
        var i = 0
        while (centerRow - i >= 0 && centerCol - i >= 0 && bits[(centerRow - i) * width + (centerCol - i)] && i < maxStep) {
            c[2]++; i++
        }
        if (i == 0 || i >= maxStep) return false
        while (centerRow - i >= 0 && centerCol - i >= 0 && !bits[(centerRow - i) * width + (centerCol - i)] && i < maxStep) {
            c[1]++; i++
        }
        if (c[1] == 0 || i >= maxStep) return false
        while (centerRow - i >= 0 && centerCol - i >= 0 && bits[(centerRow - i) * width + (centerCol - i)] && i < maxStep) {
            c[0]++; i++
        }
        if (c[0] == 0) return false

        i = 1
        while (centerRow + i < height && centerCol + i < width && bits[(centerRow + i) * width + (centerCol + i)] && i < maxStep) {
            c[2]++; i++
        }
        if (i >= maxStep) return false
        while (centerRow + i < height && centerCol + i < width && !bits[(centerRow + i) * width + (centerCol + i)] && i < maxStep) {
            c[3]++; i++
        }
        if (c[3] == 0 || i >= maxStep) return false
        while (centerRow + i < height && centerCol + i < width && bits[(centerRow + i) * width + (centerCol + i)] && i < maxStep) {
            c[4]++; i++
        }
        if (c[4] == 0) return false
        val total = c[0] + c[1] + c[2] + c[3] + c[4]
        val m = total / 7f
        val tol = m * 0.85f
        return abs(m - c[0]) < tol &&
            abs(m - c[1]) < tol &&
            abs(3f * m - c[2]) < 3f * tol &&
            abs(m - c[3]) < tol &&
            abs(m - c[4]) < tol
    }

    private fun selectBestFinderTriples(
        candidates: List<FinderCenter>
    ): List<Triple<FinderCenter, FinderCenter, FinderCenter>> {
        val scored = mutableListOf<Pair<Double, Triple<FinderCenter, FinderCenter, FinderCenter>>>()
        val n = min(candidates.size, 10)
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                for (k in j + 1 until n) {
                    val a = candidates[i]
                    val b = candidates[j]
                    val c = candidates[k]
                    val minMod = min(a.moduleSize, min(b.moduleSize, c.moduleSize))
                    val maxMod = max(a.moduleSize, max(b.moduleSize, c.moduleSize))
                    if (maxMod > minMod * 1.65f) continue

                    val dAB = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
                    val dBC = hypot((b.x - c.x).toDouble(), (b.y - c.y).toDouble())
                    val dCA = hypot((c.x - a.x).toDouble(), (c.y - a.y).toDouble())
                    val sides = doubleArrayOf(dAB, dBC, dCA).sortedArray()
                    val leg1 = sides[0]
                    val leg2 = sides[1]
                    val hyp = sides[2]
                    if (leg1 < minMod * 10.0) continue
                    val legRatio = leg2 / leg1
                    val hypRatio = hyp / ((leg1 + leg2) * 0.5)
                    if (legRatio > 1.42 || hypRatio !in 1.15..1.72) continue

                    val score = abs(legRatio - 1.0) * 3.0 +
                        abs(hypRatio - 1.4142) * 3.0 +
                        ((maxMod - minMod) / minMod) * 2.0 -
                        (a.count + b.count + c.count) * 0.04
                    scored += score to Triple(a, b, c)
                }
            }
        }
        return scored.sortedBy { it.first }.take(4).map { it.second }
    }

    private fun orderFinderPatterns(
        p0: FinderCenter,
        p1: FinderCenter,
        p2: FinderCenter
    ): Triple<FinderCenter, FinderCenter, FinderCenter> {
        val d01 = hypot((p0.x - p1.x).toDouble(), (p0.y - p1.y).toDouble())
        val d12 = hypot((p1.x - p2.x).toDouble(), (p1.y - p2.y).toDouble())
        val d20 = hypot((p2.x - p0.x).toDouble(), (p2.y - p0.y).toDouble())

        val (topLeft, candA, candB) = when {
            d12 >= d01 && d12 >= d20 -> Triple(p0, p1, p2)
            d20 >= d01 && d20 >= d12 -> Triple(p1, p0, p2)
            else -> Triple(p2, p0, p1)
        }
        // In screen coordinates (x right, y down), (UR - UL) x (BL - UL) > 0
        val cross = (candA.x - topLeft.x) * (candB.y - topLeft.y) - (candA.y - topLeft.y) * (candB.x - topLeft.x)
        return if (cross > 0f) {
            Triple(topLeft, candA, candB)
        } else {
            Triple(topLeft, candB, candA)
        }
    }

    // -------------------------------------------------------------------------
    // Stage 3: Projective Perspective Transform & Grid Sampling
    // -------------------------------------------------------------------------

    private fun sampleAndDecodeFromFinders(
        bits: BooleanArray,
        width: Int,
        height: Int,
        ul: FinderCenter,
        ur: FinderCenter,
        bl: FinderCenter
    ): String? {
        val avgMod = (ul.moduleSize + ur.moduleSize + bl.moduleSize) / 3f
        val dTop = hypot((ur.x - ul.x).toDouble(), (ur.y - ul.y).toDouble()).toFloat()
        val dLeft = hypot((bl.x - ul.x).toDouble(), (bl.y - ul.y).toDouble()).toFloat()
        val estDim = (((dTop + dLeft) * 0.5f) / avgMod).roundToInt() + 7
        val baseVersion = ((estDim - 17 + 2) / 4).coerceIn(1, 10)

        val candidateVersions = linkedSetOf(
            baseVersion,
            (baseVersion - 1).coerceIn(1, 10),
            (baseVersion + 1).coerceIn(1, 10)
        )

        for (version in candidateVersions) {
            val dim = version * 4 + 17
            val estBrX = ur.x + bl.x - ul.x
            val estBrY = ur.y + bl.y - ul.y

            // Try alignment-refined perspective transform first for V2+
            if (version >= 2) {
                // UL finder center is (3.5, 3.5), BR finder center is (dim - 3.5, dim - 3.5),
                // BR alignment center is (dim - 6.5, dim - 6.5) -> distance ratio is (dim - 10) / (dim - 7)
                val ratio = (dim - 10f) / (dim - 7f)
                val alignEstX = ul.x + (estBrX - ul.x) * ratio
                val alignEstY = ul.y + (estBrY - ul.y) * ratio
                val alignCenter = findAlignmentCenter(bits, width, height, alignEstX, alignEstY, avgMod)
                if (alignCenter != null) {
                    val transform = PerspectiveTransform.quadToQuad(
                        3.5f, 3.5f,
                        dim - 3.5f, 3.5f,
                        dim - 6.5f, dim - 6.5f,
                        3.5f, dim - 3.5f,
                        ul.x, ul.y,
                        ur.x, ur.y,
                        alignCenter.first, alignCenter.second,
                        bl.x, bl.y
                    )
                    val sampled = sampleGrid(bits, width, height, dim, transform)
                    decodeBitMatrix(sampled, dim)?.let { return it }
                }
            }

            // Fallback: parallelogram 4th corner homography (exact for planar / mild perspective)
            val transform = PerspectiveTransform.quadToQuad(
                3.5f, 3.5f,
                dim - 3.5f, 3.5f,
                dim - 3.5f, dim - 3.5f,
                3.5f, dim - 3.5f,
                ul.x, ul.y,
                ur.x, ur.y,
                estBrX, estBrY,
                bl.x, bl.y
            )
            val sampled = sampleGrid(bits, width, height, dim, transform)
            decodeBitMatrix(sampled, dim)?.let { return it }
        }
        return null
    }

    private fun findAlignmentCenter(
        bits: BooleanArray,
        width: Int,
        height: Int,
        estX: Float,
        estY: Float,
        moduleSize: Float
    ): Pair<Float, Float>? {
        val radius = max(10, (moduleSize * 6f).roundToInt())
        val minX = max(0, estX.roundToInt() - radius)
        val maxX = min(width - 1, estX.roundToInt() + radius)
        val minY = max(0, estY.roundToInt() - radius)
        val maxY = min(height - 1, estY.roundToInt() + radius)
        val tol = moduleSize * 0.7f

        var bestScore = Float.MAX_VALUE
        var bestPt: Pair<Float, Float>? = null
        val counts = IntArray(3) // W-B-W inside 5x5 alignment pattern (center dark surrounded by white ring)

        for (y in minY..maxY) {
            val rowOff = y * width
            counts.fill(0)
            var state = 0
            for (x in minX..maxX) {
                val dark = bits[rowOff + x]
                when (state) {
                    0 -> if (!dark) counts[0]++ else if (counts[0] > 0) { state = 1; counts[1] = 1 }
                    1 -> if (dark) counts[1]++ else { state = 2; counts[2] = 1 }
                    2 -> if (!dark) counts[2]++ else {
                        if (abs(counts[0] - moduleSize) < tol &&
                            abs(counts[1] - moduleSize) < tol &&
                            abs(counts[2] - moduleSize) < tol
                        ) {
                            val cx = (x - counts[2]) - counts[1] / 2f
                            val cy = crossCheckAlignVertical(bits, width, height, y, cx.roundToInt(), moduleSize)
                            if (!cy.isNaN()) {
                                val dist = hypot((cx - estX).toDouble(), (cy - estY).toDouble()).toFloat()
                                if (dist < bestScore) {
                                    bestScore = dist
                                    bestPt = cx to cy
                                }
                            }
                        }
                        counts[0] = counts[2]
                        counts[1] = 1
                        counts[2] = 0
                        state = 1
                    }
                }
            }
        }
        return bestPt
    }

    private fun crossCheckAlignVertical(
        bits: BooleanArray,
        width: Int,
        height: Int,
        startY: Int,
        cx: Int,
        moduleSize: Float
    ): Float {
        if (cx !in 0 until width) return Float.NaN
        val maxRun = max(3, (moduleSize * 2.5f).roundToInt())
        val c = IntArray(3)
        var y = startY
        while (y >= 0 && bits[y * width + cx] && c[1] <= maxRun) { c[1]++; y-- }
        if (y < 0 || c[1] > maxRun) return Float.NaN
        while (y >= 0 && !bits[y * width + cx] && c[0] <= maxRun) { c[0]++; y-- }
        if (c[0] == 0 || c[0] > maxRun) return Float.NaN

        y = startY + 1
        while (y < height && bits[y * width + cx] && c[1] <= maxRun) { c[1]++; y++ }
        if (y >= height || c[1] > maxRun) return Float.NaN
        while (y < height && !bits[y * width + cx] && c[2] <= maxRun) { c[2]++; y++ }
        if (c[2] == 0 || c[2] > maxRun) return Float.NaN

        val tol = moduleSize * 0.75f
        return if (abs(c[0] - moduleSize) < tol && abs(c[1] - moduleSize) < tol && abs(c[2] - moduleSize) < tol) {
            (y - c[2]) - c[1] / 2f
        } else {
            Float.NaN
        }
    }

    private fun sampleGrid(
        bits: BooleanArray,
        width: Int,
        height: Int,
        dim: Int,
        transform: PerspectiveTransform
    ): BooleanArray {
        val grid = BooleanArray(dim * dim)
        for (y in 0 until dim) {
            val gy = y + 0.5f
            val rowOff = y * dim
            for (x in 0 until dim) {
                val gx = x + 0.5f
                val denom = transform.a13 * gx + transform.a23 * gy + transform.a33
                val px = ((transform.a11 * gx + transform.a21 * gy + transform.a31) / denom).toInt()
                val py = ((transform.a12 * gx + transform.a22 * gy + transform.a32) / denom).toInt()
                grid[rowOff + x] = px in 0 until width && py in 0 until height && bits[py * width + px]
            }
        }
        return grid
    }

    private class PerspectiveTransform(
        val a11: Float, val a21: Float, val a31: Float,
        val a12: Float, val a22: Float, val a32: Float,
        val a13: Float, val a23: Float, val a33: Float
    ) {
        fun buildAdjoint(): PerspectiveTransform = PerspectiveTransform(
            a22 * a33 - a23 * a32, a23 * a31 - a21 * a33, a21 * a32 - a22 * a31,
            a13 * a32 - a12 * a33, a11 * a33 - a13 * a31, a12 * a31 - a11 * a32,
            a12 * a23 - a13 * a22, a13 * a21 - a11 * a23, a11 * a22 - a12 * a21
        )

        fun times(o: PerspectiveTransform): PerspectiveTransform = PerspectiveTransform(
            a11 * o.a11 + a21 * o.a12 + a31 * o.a13,
            a11 * o.a21 + a21 * o.a22 + a31 * o.a23,
            a11 * o.a31 + a21 * o.a32 + a31 * o.a33,
            a12 * o.a11 + a22 * o.a12 + a32 * o.a13,
            a12 * o.a21 + a22 * o.a22 + a32 * o.a23,
            a12 * o.a31 + a22 * o.a32 + a32 * o.a33,
            a13 * o.a11 + a23 * o.a12 + a33 * o.a13,
            a13 * o.a21 + a23 * o.a22 + a33 * o.a23,
            a13 * o.a31 + a23 * o.a32 + a33 * o.a33
        )

        companion object {
            fun squareToQuad(
                x0: Float, y0: Float,
                x1: Float, y1: Float,
                x2: Float, y2: Float,
                x3: Float, y3: Float
            ): PerspectiveTransform {
                val dx3 = x0 - x1 + x2 - x3
                val dy3 = y0 - y1 + y2 - y3
                if (dx3 == 0f && dy3 == 0f) {
                    return PerspectiveTransform(
                        x1 - x0, x2 - x1, x0,
                        y1 - y0, y2 - y1, y0,
                        0f, 0f, 1f
                    )
                }
                val dx1 = x1 - x2
                val dx2 = x3 - x2
                val dy1 = y1 - y2
                val dy2 = y3 - y2
                val denom = dx1 * dy2 - dx2 * dy1
                if (abs(denom) < 1e-6f) {
                    return PerspectiveTransform(
                        x1 - x0, x2 - x1, x0,
                        y1 - y0, y2 - y1, y0,
                        0f, 0f, 1f
                    )
                }
                val a13 = (dx3 * dy2 - dx2 * dy3) / denom
                val a23 = (dx1 * dy3 - dx3 * dy1) / denom
                return PerspectiveTransform(
                    x1 - x0 + a13 * x1, x3 - x0 + a23 * x3, x0,
                    y1 - y0 + a13 * y1, y3 - y0 + a23 * y3, y0,
                    a13, a23, 1f
                )
            }

            fun quadToQuad(
                x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float,
                x0p: Float, y0p: Float, x1p: Float, y1p: Float, x2p: Float, y2p: Float, x3p: Float, y3p: Float
            ): PerspectiveTransform {
                val qToS = squareToQuad(x0, y0, x1, y1, x2, y2, x3, y3).buildAdjoint()
                val sToQ = squareToQuad(x0p, y0p, x1p, y1p, x2p, y2p, x3p, y3p)
                return sToQ.times(qToS)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Stage 4: Format Info, Unmasking, Reed-Solomon Error Correction & Payload Parse
    // -------------------------------------------------------------------------

    private fun decodeBitMatrix(modules: BooleanArray, size: Int): String? {
        if ((size - 17) % 4 != 0) return null
        val version = (size - 17) / 4
        if (version !in 1..10) return null

        // Read both format copies
        var fmt1 = 0
        for (i in 0..5) if (modules[i * size + 8]) fmt1 = fmt1 or (1 shl i)
        if (modules[7 * size + 8]) fmt1 = fmt1 or (1 shl 6)
        if (modules[8 * size + 8]) fmt1 = fmt1 or (1 shl 7)
        if (modules[8 * size + 7]) fmt1 = fmt1 or (1 shl 8)
        for (i in 9..14) if (modules[8 * size + (14 - i)]) fmt1 = fmt1 or (1 shl i)

        var fmt2 = 0
        for (i in 0..7) if (modules[8 * size + (size - 1 - i)]) fmt2 = fmt2 or (1 shl i)
        for (i in 8..14) if (modules[(size - 15 + i) * size + 8]) fmt2 = fmt2 or (1 shl i)

        val decodedFormat = decodeFormatBits(fmt1, fmt2) ?: return null
        val ecLevel = EcLevel.fromFormatBits(decodedFormat ushr 3)
        val mask = decodedFormat and 0x7
        val spec = RS_SPECS[version to ecLevel] ?: return null

        val isFunction = buildFunctionMask(version, size)
        val rawCodewords = ByteArray(spec.totalCodewords)
        var byteIdx = 0
        var bitCount = 0
        var currentByte = 0
        var upward = true
        var right = size - 1

        while (right >= 1 && byteIdx < rawCodewords.size) {
            if (right == 6) right--
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    val idx = y * size + x
                    if (!isFunction[idx]) {
                        val bit = modules[idx] xor shouldInvert(mask, x, y)
                        currentByte = (currentByte shl 1) or (if (bit) 1 else 0)
                        bitCount++
                        if (bitCount == 8) {
                            rawCodewords[byteIdx++] = currentByte.toByte()
                            currentByte = 0
                            bitCount = 0
                            if (byteIdx >= rawCodewords.size) break
                        }
                    }
                }
                if (byteIdx >= rawCodewords.size) break
            }
            upward = !upward
            right -= 2
        }

        // De-interleave blocks & apply Reed-Solomon error correction
        val totalBlocks = spec.g1Blocks + spec.g2Blocks
        val blockDataLens = IntArray(totalBlocks) { idx ->
            if (idx < spec.g1Blocks) spec.g1Data else spec.g2Data
        }
        val blocks = Array(totalBlocks) { idx -> ByteArray(blockDataLens[idx] + spec.ecPerBlock) }

        var srcPos = 0
        val maxDataLen = max(spec.g1Data, spec.g2Data)
        for (i in 0 until maxDataLen) {
            for (b in 0 until totalBlocks) {
                if (i < blockDataLens[b] && srcPos < rawCodewords.size) {
                    blocks[b][i] = rawCodewords[srcPos++]
                }
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (b in 0 until totalBlocks) {
                if (srcPos < rawCodewords.size) {
                    blocks[b][blockDataLens[b] + i] = rawCodewords[srcPos++]
                }
            }
        }

        val correctedData = ByteArray(spec.totalDataCodewords)
        var dstPos = 0
        for (b in 0 until totalBlocks) {
            val block = blocks[b]
            if (!rsCorrectInPlace(block, spec.ecPerBlock)) return null
            val dataLen = blockDataLens[b]
            System.arraycopy(block, 0, correctedData, dstPos, dataLen)
            dstPos += dataLen
        }

        return decodeDataSegments(correctedData, version)
    }

    private fun decodeFormatBits(fmt1: Int, fmt2: Int): Int? {
        var bestDist = Int.MAX_VALUE
        var bestData = -1
        for (data in 0 until 32) {
            val target = FORMAT_LOOKUP[data]
            val d1 = Integer.bitCount(fmt1 xor target)
            if (d1 < bestDist) {
                bestDist = d1
                bestData = data
            }
            val d2 = Integer.bitCount(fmt2 xor target)
            if (d2 < bestDist) {
                bestDist = d2
                bestData = data
            }
        }
        return if (bestDist <= 3 && bestData >= 0) bestData else null
    }

    private fun buildFunctionMask(version: Int, size: Int): BooleanArray {
        val f = BooleanArray(size * size)
        fun mark(x: Int, y: Int) {
            if (x in 0 until size && y in 0 until size) f[y * size + x] = true
        }
        // Finders + separators + format strips
        for (y in 0..8) for (x in 0..8) mark(x, y)
        for (y in 0..8) for (x in size - 8 until size) mark(x, y)
        for (y in size - 8 until size) for (x in 0..8) mark(x, y)
        // Timing
        for (i in 8 until size - 8) {
            mark(i, 6)
            mark(6, i)
        }
        // Alignment patterns
        val centers = ALIGNMENT_CENTERS[version]
        for (cy in centers) {
            for (cx in centers) {
                val overlapsFinder = (cx <= 8 && cy <= 8) || (cx >= size - 9 && cy <= 8) || (cx <= 8 && cy >= size - 9)
                if (!overlapsFinder) {
                    for (dy in -2..2) for (dx in -2..2) mark(cx + dx, cy + dy)
                }
            }
        }
        // Version info blocks (V7+)
        if (version >= 7) {
            for (i in 0 until 18) {
                val a = size - 11 + (i % 3)
                val b = i / 3
                mark(a, b)
                mark(b, a)
            }
        }
        return f
    }

    private fun shouldInvert(mask: Int, x: Int, y: Int): Boolean = when (mask) {
        0 -> (x + y) % 2 == 0
        1 -> y % 2 == 0
        2 -> x % 3 == 0
        3 -> (x + y) % 3 == 0
        4 -> ((y / 2) + (x / 3)) % 2 == 0
        5 -> (x * y) % 2 + (x * y) % 3 == 0
        6 -> (((x * y) % 2) + ((x * y) % 3)) % 2 == 0
        else -> (((x + y) % 2) + ((x * y) % 3)) % 2 == 0
    }

    /**
     * Full GF(256) Reed-Solomon error correction (Euclidean algorithm + Chien search + Forney).
     * Corrects up to `ecCount / 2` arbitrary corrupted codeword bytes per block in place.
     */
    internal fun rsCorrectInPlace(codeword: ByteArray, ecCount: Int): Boolean {
        val n = codeword.size
        val syndromes = IntArray(ecCount)
        var hasError = false
        for (i in 0 until ecCount) {
            val alpha = gfExp[i]
            var acc = 0
            for (j in 0 until n) {
                acc = gfMul(acc, alpha) xor (codeword[j].toInt() and 0xFF)
            }
            syndromes[i] = acc
            if (acc != 0) hasError = true
        }
        if (!hasError) return true

        // Solve key equation sigma(z) * S(z) === omega(z) mod z^ecCount via Euclidean algorithm
        // Polynomials stored low-degree first: poly[k] is coefficient of z^k
        var rLast = IntArray(ecCount + 1).also { it[ecCount] = 1 } // z^ecCount
        var rCurr = trimPoly(syndromes)
        var tLast = intArrayOf(0)
        var tCurr = intArrayOf(1)

        val halfEc = ecCount / 2
        while (polyDegree(rCurr) >= halfEc) {
            if (isZeroPoly(rCurr)) return false
            val (q, rem) = polyDivMod(rLast, rCurr)
            val tNext = polyAdd(tLast, polyMul(q, tCurr))
            rLast = rCurr
            rCurr = rem
            tLast = tCurr
            tCurr = tNext
        }

        val sigmaTildeAtZero = tCurr.firstOrNull() ?: 0
        if (sigmaTildeAtZero == 0) return false
        val invZero = gfInv(sigmaTildeAtZero)
        val sigma = IntArray(tCurr.size) { gfMul(tCurr[it], invZero) }
        val omega = IntArray(rCurr.size) { gfMul(rCurr[it], invZero) }

        val numErrors = polyDegree(sigma)
        if (numErrors <= 0 || numErrors > halfEc) return false

        // Chien search: find all X_k = alpha^p such that sigma(X_k^-1) == 0
        val errorPowers = IntArray(numErrors)
        var found = 0
        for (p in 0 until n) {
            val xInv = gfInv(gfExp[p])
            if (evalPolyAsc(sigma, xInv) == 0) {
                if (found >= numErrors) return false
                errorPowers[found++] = p
            }
        }
        if (found != numErrors) return false

        // Forney magnitudes: e_k = omega(X_k^-1) / prod_{j != k}(1 xor X_j * X_k^-1)
        for (k in 0 until numErrors) {
            val xk = gfExp[errorPowers[k]]
            val xkInv = gfInv(xk)
            var denom = 1
            for (j in 0 until numErrors) {
                if (j != k) {
                    val xj = gfExp[errorPowers[j]]
                    denom = gfMul(denom, 1 xor gfMul(xj, xkInv))
                }
            }
            if (denom == 0) return false
            val num = evalPolyAsc(omega, xkInv)
            val magnitude = gfDiv(num, denom)
            val byteIdx = n - 1 - errorPowers[k]
            if (byteIdx !in 0 until n) return false
            codeword[byteIdx] = ((codeword[byteIdx].toInt() and 0xFF) xor magnitude).toByte()
        }

        // Verify all syndromes are now zero
        for (i in 0 until ecCount) {
            val alpha = gfExp[i]
            var acc = 0
            for (j in 0 until n) {
                acc = gfMul(acc, alpha) xor (codeword[j].toInt() and 0xFF)
            }
            if (acc != 0) return false
        }
        return true
    }

    private fun trimPoly(p: IntArray): IntArray {
        var last = p.size - 1
        while (last > 0 && p[last] == 0) last--
        return p.copyOf(last + 1)
    }

    private fun polyDegree(p: IntArray): Int {
        for (i in p.size - 1 downTo 0) if (p[i] != 0) return i
        return -1
    }

    private fun isZeroPoly(p: IntArray): Boolean = polyDegree(p) < 0

    private fun polyAdd(a: IntArray, b: IntArray): IntArray {
        val len = max(a.size, b.size)
        val out = IntArray(len)
        for (i in a.indices) out[i] = out[i] xor a[i]
        for (i in b.indices) out[i] = out[i] xor b[i]
        return trimPoly(out)
    }

    private fun polyMul(a: IntArray, b: IntArray): IntArray {
        if (isZeroPoly(a) || isZeroPoly(b)) return intArrayOf(0)
        val out = IntArray(a.size + b.size - 1)
        for (i in a.indices) {
            if (a[i] == 0) continue
            for (j in b.indices) {
                if (b[j] == 0) continue
                out[i + j] = out[i + j] xor gfMul(a[i], b[j])
            }
        }
        return trimPoly(out)
    }

    private fun polyDivMod(dividend: IntArray, divisor: IntArray): Pair<IntArray, IntArray> {
        val dDeg = polyDegree(divisor)
        if (dDeg < 0) throw ArithmeticException("Division by zero polynomial")
        val rem = dividend.copyOf()
        val rSize = rem.size
        val q = IntArray(max(1, rSize - dDeg))
        val leadInv = gfInv(divisor[dDeg])
        var curDeg = polyDegree(rem)
        while (curDeg >= dDeg) {
            val shift = curDeg - dDeg
            val scale = gfMul(rem[curDeg], leadInv)
            q[shift] = q[shift] xor scale
            for (i in 0..dDeg) {
                rem[shift + i] = rem[shift + i] xor gfMul(divisor[i], scale)
            }
            curDeg = polyDegree(rem)
        }
        return trimPoly(q) to trimPoly(rem)
    }

    private fun evalPolyAsc(p: IntArray, x: Int): Int {
        var acc = 0
        for (i in p.size - 1 downTo 0) {
            acc = gfMul(acc, x) xor p[i]
        }
        return acc
    }

    private class BitReader(private val data: ByteArray) {
        private var bitPos = 0
        val remainingBits: Int get() = data.size * 8 - bitPos

        fun readBits(count: Int): Int {
            if (count > remainingBits) return -1
            var value = 0
            repeat(count) {
                val b = data[bitPos ushr 3].toInt() and 0xFF
                val bit = (b ushr (7 - (bitPos and 7))) and 1
                value = (value shl 1) or bit
                bitPos++
            }
            return value
        }
    }

    private const val ALPHANUMERIC_TABLE = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    private fun decodeDataSegments(data: ByteArray, version: Int): String? {
        val reader = BitReader(data)
        val out = StringBuilder()
        var decodedAny = false

        while (reader.remainingBits >= 4) {
            val mode = reader.readBits(4)
            if (mode == 0b0000) break // Terminator
            when (mode) {
                0b0100 -> { // Byte mode (UTF-8)
                    val countBits = if (version <= 9) 8 else 16
                    val count = reader.readBits(countBits)
                    if (count < 0 || reader.remainingBits < count * 8) return null
                    val bytes = ByteArray(count) { reader.readBits(8).toByte() }
                    out.append(String(bytes, Charsets.UTF_8))
                    decodedAny = true
                }
                0b0010 -> { // Alphanumeric mode
                    val countBits = if (version <= 9) 9 else 11
                    var count = reader.readBits(countBits)
                    if (count < 0) return null
                    while (count >= 2) {
                        val v = reader.readBits(11)
                        if (v < 0 || v / 45 >= ALPHANUMERIC_TABLE.length) return null
                        out.append(ALPHANUMERIC_TABLE[v / 45])
                        out.append(ALPHANUMERIC_TABLE[v % 45])
                        count -= 2
                    }
                    if (count == 1) {
                        val v = reader.readBits(6)
                        if (v < 0 || v >= ALPHANUMERIC_TABLE.length) return null
                        out.append(ALPHANUMERIC_TABLE[v])
                    }
                    decodedAny = true
                }
                0b0001 -> { // Numeric mode
                    val countBits = if (version <= 9) 10 else 12
                    var count = reader.readBits(countBits)
                    if (count < 0) return null
                    while (count >= 3) {
                        val v = reader.readBits(10)
                        if (v < 0 || v >= 1000) return null
                        out.append(v.toString().padStart(3, '0'))
                        count -= 3
                    }
                    if (count == 2) {
                        val v = reader.readBits(7)
                        if (v < 0 || v >= 100) return null
                        out.append(v.toString().padStart(2, '0'))
                    } else if (count == 1) {
                        val v = reader.readBits(4)
                        if (v < 0 || v >= 10) return null
                        out.append(v)
                    }
                    decodedAny = true
                }
                0b0111 -> { // ECI header (skip)
                    val first = reader.readBits(8)
                    if (first < 0) return null
                    if ((first and 0x80) != 0) {
                        if ((first and 0xC0) == 0x80) reader.readBits(8)
                        else if ((first and 0xE0) == 0xC0) reader.readBits(16)
                    }
                }
                else -> return null
            }
        }
        return if (decodedAny) out.toString() else null
    }
}
