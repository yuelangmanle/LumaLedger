package com.example.media

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hardware-probed JPEG still capture resolution tier (e.g. 12MP / 25MP native / 50MP max-res).
 */
data class PhotoResolutionTier(
    val label: String,
    val width: Int,
    val height: Int,
    val megaPixels: Int,
    val usesMaximumResolutionMode: Boolean = false,
    val isNative25Mp: Boolean = false
)

/**
 * Pure-Kotlin hardware optics, focal-length, and high-resolution sensor math helpers
 * for the Pro Camera Studio.
 * Converts Camera2 sensor characteristics into 35mm-equivalent focal lengths, derives real
 * optical preset stops from the device's true [minZoom..maxZoom] bounds, maps logarithmic
 * rotary arc zoom gestures, selects native 25MP / high-res JPEG output tiers, and extracts
 * supported video FPS options from AE target ranges.
 */
object CameraOpticsMath {

    private const val FULL_FRAME_WIDTH_MM = 36f
    private const val DEFAULT_BASE_EQ_MM = 24f

    fun computeBaseEquivalentFocalLengthMm(
        focalLengthMm: Float?,
        sensorWidthMm: Float?
    ): Float {
        if (focalLengthMm == null || sensorWidthMm == null) return DEFAULT_BASE_EQ_MM
        if (focalLengthMm <= 0.5f || sensorWidthMm <= 1.0f) return DEFAULT_BASE_EQ_MM
        val eq = focalLengthMm * (FULL_FRAME_WIDTH_MM / sensorWidthMm)
        return eq.coerceIn(18f, 35f)
    }

    fun computeEquivalentMm(zoomRatio: Float, baseEqMm: Float = DEFAULT_BASE_EQ_MM): Int {
        val safeZoom = zoomRatio.coerceAtLeast(0.1f)
        val safeBase = baseEqMm.coerceIn(18f, 35f)
        return (safeBase * safeZoom).roundToInt().coerceAtLeast(10)
    }

    /**
     * Dynamically constructs realistic hardware focal preset stops that match the actual
     * physical lens range reported by CameraX `zoomState` (never hardcoding unsupported stops).
     */
    fun deriveOpticalPresets(minZoom: Float, maxZoom: Float): List<Float> {
        val safeMin = minZoom.coerceAtLeast(0.3f)
        val safeMax = maxZoom.coerceAtLeast(safeMin)
        val stops = mutableListOf<Float>()

        if (safeMin < 0.88f) {
            val roundedUw = ((safeMin * 10f).roundToInt() / 10f).coerceIn(safeMin, 0.8f)
            stops.add(roundedUw)
        }
        if (1.0f in safeMin..safeMax) {
            stops.add(1.0f)
        } else {
            stops.add(((safeMin * 10f).roundToInt() / 10f))
        }
        if (safeMax >= 1.95f) stops.add(2.0f.coerceAtMost(safeMax))
        if (safeMax >= 2.95f) stops.add(3.0f.coerceAtMost(safeMax))
        if (safeMax >= 4.95f) stops.add(5.0f.coerceAtMost(safeMax))
        if (stops.size < 5 && safeMax >= 9.5f) stops.add(10.0f.coerceAtMost(safeMax))

        return stops.distinctBy { (it * 10f).roundToInt() }.sorted()
    }

    /**
     * Derives clean photo megapixel tiers (12MP standard, native 25MP ~22-28MP, and optional
     * ultra-high-res 48/50MP+) from Camera2 standard & maximum-resolution JPEG output sizes.
     * Always prefers native ~25MP (e.g. 5760x4320 / 5792x4344 / 5632x4224) when hardware exposes it.
     */
    fun selectPhotoResolutionTiers(
        standardJpegSizes: List<Pair<Int, Int>>,
        maxResJpegSizes: List<Pair<Int, Int>> = emptyList(),
        preferAspect43: Boolean = true
    ): List<PhotoResolutionTier> {
        val targetAspect = if (preferAspect43) (4.0 / 3.0) else (16.0 / 9.0)

        data class RawCandidate(val w: Int, val h: Int, val mp: Double, val isMaxRes: Boolean)

        fun collectMatching(sizes: List<Pair<Int, Int>>, isMaxRes: Boolean): List<RawCandidate> {
            return sizes.mapNotNull { (w, h) ->
                if (w < 1200 || h < 900) return@mapNotNull null
                val longSide = max(w, h).toDouble()
                val shortSide = min(w, h).toDouble()
                val ratio = longSide / shortSide
                if (abs(ratio - targetAspect) > 0.14) return@mapNotNull null
                val mp = (w.toLong() * h.toLong()) / 1_000_000.0
                RawCandidate(w, h, mp, isMaxRes)
            }
        }

        val all = (collectMatching(standardJpegSizes, false) + collectMatching(maxResJpegSizes, true))
            .distinctBy { "${it.w}x${it.h}" }
            .sortedBy { it.mp }

        if (all.isEmpty()) {
            return listOf(
                PhotoResolutionTier(
                    label = "原画",
                    width = if (preferAspect43) 4000 else 4000,
                    height = if (preferAspect43) 3000 else 2250,
                    megaPixels = if (preferAspect43) 12 else 9
                )
            )
        }

        val tiers = mutableListOf<PhotoResolutionTier>()

        // 1. Standard ~12MP bucket (8..16MP, closest to 12.2MP)
        val std = all.filter { it.mp in 7.5..16.5 }
            .minByOrNull { abs(it.mp - 12.2) }
            ?: all.first()
        val stdMp = std.mp.roundToInt().coerceAtLeast(1)
        tiers += PhotoResolutionTier(
            label = "${stdMp}MP",
            width = std.w,
            height = std.h,
            megaPixels = stdMp,
            usesMaximumResolutionMode = std.isMaxRes,
            isNative25Mp = false
        )

        // 2. Native 25MP bucket (20..30MP, closest to 25.0MP — e.g. 5760x4320 = 24.88MP, 5792x4344 = 25.16MP)
        val native25 = all.filter { it.mp in 20.0..30.0 }
            .minByOrNull { abs(it.mp - 25.0) }
        if (native25 != null) {
            val mp25 = native25.mp.roundToInt()
            val label25 = if (mp25 in 24..26) "25MP" else "${mp25}MP"
            tiers += PhotoResolutionTier(
                label = label25,
                width = native25.w,
                height = native25.h,
                megaPixels = mp25,
                usesMaximumResolutionMode = native25.isMaxRes,
                isNative25Mp = true
            )
        }

        // 3. Highest native sensor resolution if significantly higher (e.g. 48MP / 50MP / 64MP)
        val top = all.last()
        val topMp = top.mp.roundToInt()
        val alreadyIncluded = tiers.any { it.width == top.w && it.height == top.h }
        if (!alreadyIncluded && topMp >= (tiers.last().megaPixels + 8)) {
            tiers += PhotoResolutionTier(
                label = "${topMp}MP",
                width = top.w,
                height = top.h,
                megaPixels = topMp,
                usesMaximumResolutionMode = top.isMaxRes,
                isNative25Mp = topMp in 24..26
            )
        }

        return tiers
    }

    /**
     * Logarithmic zoom <-> wheel fraction mapping so 0.5x..1x has the exact same tactile
     * finger precision as 1x..2x or 2x..4x.
     */
    fun zoomToWheelFraction(zoom: Float, minZoom: Float, maxZoom: Float): Float {
        val safeMin = minZoom.coerceAtLeast(0.1f)
        val safeMax = maxZoom.coerceAtLeast(safeMin + 0.01f)
        val clamped = zoom.coerceIn(safeMin, safeMax)
        val denom = ln((safeMax / safeMin).toDouble()).coerceAtLeast(1e-5)
        return (ln((clamped / safeMin).toDouble()) / denom).toFloat().coerceIn(0f, 1f)
    }

    fun wheelFractionToZoom(fraction: Float, minZoom: Float, maxZoom: Float): Float {
        val safeMin = minZoom.coerceAtLeast(0.1f)
        val safeMax = maxZoom.coerceAtLeast(safeMin + 0.01f)
        val t = fraction.coerceIn(0f, 1f).toDouble()
        val ratio = safeMin.toDouble() * exp(t * ln((safeMax / safeMin).toDouble()))
        return ratio.toFloat().coerceIn(safeMin, safeMax)
    }

    /**
     * Extracts supported standard video recording frame rates (24 / 30 / 60 fps)
     * from Camera2 `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES`.
     */
    fun extractSupportedVideoFps(ranges: List<Pair<Int, Int>>): List<Int> {
        if (ranges.isEmpty()) return listOf(30)
        val candidates = listOf(24, 30, 60)
        val supported = candidates.filter { target ->
            ranges.any { (lower, upper) ->
                (lower == target && upper == target) || (lower <= target && upper >= target && upper <= target + 1)
            }
        }
        return if (supported.isEmpty()) listOf(30) else supported
    }

    fun formatZoomLabel(zoom: Float): String {
        val nearestInt = zoom.roundToInt()
        return if (abs(zoom - nearestInt) < 0.06f && nearestInt >= 1) {
            "${nearestInt}x"
        } else {
            String.format(Locale.US, "%.1fx", zoom)
        }
    }
}
