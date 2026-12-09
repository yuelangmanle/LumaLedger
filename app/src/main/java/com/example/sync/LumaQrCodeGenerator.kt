package com.example.sync

import kotlin.math.abs

/**
 * Zero-dependency pure-Kotlin ISO/IEC 18004 Byte-mode QR Code matrix generator (Versions 1–10, EC Level L).
 * Produces standard QR codes scannable by any system camera, WeChat, or barcode scanner app.
 */
object LumaQrCodeGenerator {

    data class QrMatrix(val size: Int, val modules: BooleanArray) {
        fun get(x: Int, y: Int): Boolean = modules[y * size + x]
    }

    // Version 1..10 EC Level L specification: (totalDataCodewords, ecCodewordsPerBlock, numBlocksGroup1, dataPerBlockG1, numBlocksGroup2, dataPerBlockG2)
    private data class VersionSpec(
        val version: Int,
        val totalDataCodewords: Int,
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int,
        val alignmentCenters: IntArray
    )

    private val VERSION_SPECS = listOf(
        VersionSpec(1, 19, 7, 1, 19, 0, 0, intArrayOf()),
        VersionSpec(2, 34, 10, 1, 34, 0, 0, intArrayOf(6, 18)),
        VersionSpec(3, 55, 15, 1, 55, 0, 0, intArrayOf(6, 22)),
        VersionSpec(4, 80, 20, 1, 80, 0, 0, intArrayOf(6, 26)),
        VersionSpec(5, 108, 26, 1, 108, 0, 0, intArrayOf(6, 30)),
        VersionSpec(6, 136, 18, 2, 68, 0, 0, intArrayOf(6, 34)),
        VersionSpec(7, 156, 20, 2, 78, 0, 0, intArrayOf(6, 22, 38)),
        VersionSpec(8, 194, 24, 2, 97, 0, 0, intArrayOf(6, 24, 42)),
        VersionSpec(9, 232, 30, 2, 116, 0, 0, intArrayOf(6, 26, 46)),
        VersionSpec(10, 274, 18, 2, 68, 2, 69, intArrayOf(6, 28, 50))
    )

    // Precomputed GF(256) log / antilog tables for primitive polynomial x^8 + x^4 + x^3 + x^2 + 1 (0x11D)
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

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return gfExp[gfLog[a] + gfLog[b]]
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = gfExp[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun rsRemainder(data: ByteArray, ecCount: Int): ByteArray {
        val gen = rsGeneratorPoly(ecCount)
        val rem = IntArray(ecCount)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecCount - 1)
            rem[ecCount - 1] = 0
            if (factor != 0) {
                for (i in 0 until ecCount) {
                    rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
                }
            }
        }
        return ByteArray(ecCount) { rem[it].toByte() }
    }

    fun encode(text: String): QrMatrix? {
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val spec = VERSION_SPECS.firstOrNull { v ->
            val countBits = if (v.version <= 9) 8 else 16
            val totalBitsNeeded = 4 + countBits + utf8.size * 8
            totalBitsNeeded <= v.totalDataCodewords * 8
        } ?: return null

        val bitStream = BitBuffer()
        // Byte mode indicator (0100)
        bitStream.append(0b0100, 4)
        val countBits = if (spec.version <= 9) 8 else 16
        bitStream.append(utf8.size, countBits)
        utf8.forEach { bitStream.append(it.toInt() and 0xFF, 8) }

        val capacityBits = spec.totalDataCodewords * 8
        val terminatorLen = minOf(4, capacityBits - bitStream.bitLength)
        bitStream.append(0, terminatorLen)
        val padToByte = (8 - (bitStream.bitLength % 8)) % 8
        bitStream.append(0, padToByte)

        var padByteIdx = 0
        while (bitStream.bitLength < capacityBits) {
            bitStream.append(if (padByteIdx % 2 == 0) 0xEC else 0x11, 8)
            padByteIdx++
        }
        val dataBytes = bitStream.toByteArray()

        // Split into RS blocks & interleave
        val dataBlocks = mutableListOf<ByteArray>()
        val ecBlocks = mutableListOf<ByteArray>()
        var offset = 0
        repeat(spec.g1Blocks) {
            val block = dataBytes.copyOfRange(offset, offset + spec.g1Data)
            offset += spec.g1Data
            dataBlocks += block
            ecBlocks += rsRemainder(block, spec.ecPerBlock)
        }
        repeat(spec.g2Blocks) {
            val block = dataBytes.copyOfRange(offset, offset + spec.g2Data)
            offset += spec.g2Data
            dataBlocks += block
            ecBlocks += rsRemainder(block, spec.ecPerBlock)
        }

        val interleaved = ArrayList<Byte>(dataBytes.size + ecBlocks.size * spec.ecPerBlock)
        val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
        for (i in 0 until maxDataLen) {
            for (blk in dataBlocks) {
                if (i < blk.size) interleaved.add(blk[i])
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (ec in ecBlocks) {
                interleaved.add(ec[i])
            }
        }
        val finalCodewords = ByteArray(interleaved.size) { interleaved[it] }

        val size = spec.version * 4 + 17
        val isFunction = BooleanArray(size * size)
        val baseModules = BooleanArray(size * size)

        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                baseModules[y * size + x] = dark
                isFunction[y * size + x] = true
            }
        }

        // Finder patterns + separators
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val xx = cx + dx
                    val yy = cy + dy
                    if (xx in 0 until size && yy in 0 until size) {
                        val dist = maxOf(abs(dx), abs(dy))
                        val dark = dist != 2 && dist != 4
                        setFunc(xx, yy, dark)
                    }
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Timing patterns
        for (i in 8 until size - 8) {
            setFunc(i, 6, i % 2 == 0)
            setFunc(6, i, i % 2 == 0)
        }

        // Alignment patterns
        val centers = spec.alignmentCenters
        for (cy in centers) {
            for (cx in centers) {
                val overlapsFinder = (cx <= 8 && cy <= 8) || (cx >= size - 9 && cy <= 8) || (cx <= 8 && cy >= size - 9)
                if (!overlapsFinder) {
                    for (dy in -2..2) {
                        for (dx in -2..2) {
                            val dist = maxOf(abs(dx), abs(dy))
                            setFunc(cx + dx, cy + dy, dist != 1)
                        }
                    }
                }
            }
        }

        // Reserve format info strips + dark module
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0..7) {
            setFunc(size - 1 - i, 8, false)
            setFunc(8, size - 1 - i, false)
        }
        setFunc(8, size - 8, true)

        // Version info (V7+)
        if (spec.version >= 7) {
            var rem = spec.version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = (spec.version shl 12) or rem
            for (i in 0 until 18) {
                val bit = ((bits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, bit)
                setFunc(b, a, bit)
            }
        }

        // Place data bits in zigzag columns
        var bitIdx = 0
        val totalBits = finalCodewords.size * 8
        var upward = true
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right--
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    val idx = y * size + x
                    if (!isFunction[idx]) {
                        val dark = if (bitIdx < totalBits) {
                            ((finalCodewords[bitIdx ushr 3].toInt() ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else false
                        baseModules[idx] = dark
                        bitIdx++
                    }
                }
            }
            upward = !upward
            right -= 2
        }

        // Try all 8 masks and choose lowest penalty
        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules

        for (mask in 0..7) {
            val candidate = baseModules.copyOf()
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val idx = y * size + x
                    if (!isFunction[idx] && shouldInvert(mask, x, y)) {
                        candidate[idx] = !candidate[idx]
                    }
                }
            }
            applyFormatBits(candidate, size, mask)
            val penalty = computePenalty(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }

        return QrMatrix(size, bestModules)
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

    // EC Level L format indicator = 01
    private fun applyFormatBits(modules: BooleanArray, size: Int, mask: Int) {
        val data = (0b01 shl 3) or mask
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        val bits = ((data shl 10) or rem) xor 0x5412

        // First copy around top-left finder
        for (i in 0..5) modules[i * size + 8] = ((bits ushr i) and 1) != 0
        modules[7 * size + 8] = ((bits ushr 6) and 1) != 0
        modules[8 * size + 8] = ((bits ushr 7) and 1) != 0
        modules[8 * size + 7] = ((bits ushr 8) and 1) != 0
        for (i in 9..14) modules[8 * size + (14 - i)] = ((bits ushr i) and 1) != 0

        // Second copy along bottom-left and top-right
        for (i in 0..7) modules[8 * size + (size - 1 - i)] = ((bits ushr i) and 1) != 0
        for (i in 8..14) modules[(size - 15 + i) * size + 8] = ((bits ushr i) and 1) != 0
        modules[(size - 8) * size + 8] = true
    }

    private fun computePenalty(modules: BooleanArray, size: Int): Int {
        var penalty = 0
        // Rule 1: adjacent modules in row/col
        for (y in 0 until size) {
            var runColor = modules[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = modules[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        // Rule 2: 2x2 blocks
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] &&
                    c == modules[(y + 1) * size + x] &&
                    c == modules[(y + 1) * size + x + 1]
                ) {
                    penalty += 3
                }
            }
        }
        // Rule 4: dark ratio balance
        val darkCount = modules.count { it }
        val k = abs(darkCount * 20 - modules.size * 10) / modules.size
        penalty += k * 10
        return penalty
    }

    private class BitBuffer {
        private val bytes = ArrayList<Byte>(64)
        var bitLength: Int = 0
            private set

        fun append(value: Int, length: Int) {
            for (i in length - 1 downTo 0) {
                val bit = (value ushr i) and 1
                if (bitLength % 8 == 0) bytes.add(0)
                if (bit == 1) {
                    val idx = bitLength ushr 3
                    bytes[idx] = (bytes[idx].toInt() or (1 shl (7 - (bitLength and 7)))).toByte()
                }
                bitLength++
            }
        }

        fun toByteArray(): ByteArray = ByteArray(bytes.size) { bytes[it] }
    }
}
