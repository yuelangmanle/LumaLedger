package com.example.media

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Pure-Kotlin hardware optics & focal-length math helpers for the Pro Camera Studio.
 * Converts Camera2 sensor characteristics into 35mm-equivalent focal lengths, derives real
 * optical preset stops from the device's true [minZoom..maxZoom] bounds, maps logarithmic
 * zoom wheel gestures, and extracts supported video FPS options from AE target ranges.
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
                // Exact locked range [target, target] OR variable range covering target up to target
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
