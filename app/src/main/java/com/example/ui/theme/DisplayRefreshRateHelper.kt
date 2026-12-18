package com.example.ui.theme

import android.os.Build
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.core.view.doOnAttach

/**
 * Unlocks native 120Hz / 144Hz adaptive refresh rate on LTPO & variable-refresh-rate screens
 * (Xiaomi HyperOS 2/3/4, OPPO ColorOS, vivo OriginOS, OnePlus, Samsung) where OEM governors &
 * Android 15+ SurfaceFlinger VRR heuristics otherwise clamp third-party Compose scrolling to 60Hz.
 *
 * Strategy (layered, zero crashes on any API 26..36):
 * 1. Selects the highest refresh-rate Display.Mode matching the physical screen resolution and sets
 *    both `preferredDisplayModeId` and `preferredRefreshRate` on WindowManager.LayoutParams.
 * 2. On Android 15+ (API 35+), enables `Window.setFrameRateBoostOnTouchEnabled(true)`.
 * 3. On Android 15+ (API 35+), explicitly votes `View.setRequestedFrameRate(bestRate)` on both
 *    `window.decorView` and the active Compose root view (`AndroidComposeView`) so SurfaceFlinger's
 *    Adaptive Refresh Rate (ARR / VRR) engine boosts immediately to 120Hz during flings & animations
 *    instead of capping third-party Compose apps at 60Hz.
 */
object DisplayRefreshRateHelper {

    fun applyHighRefreshRate(window: Window?, targetView: View? = null) {
        if (window == null) return
        runCatching {
            val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.context.display ?: window.decorView.display
            } else {
                @Suppress("DEPRECATION")
                window.windowManager.defaultDisplay
            }
            var chosenRate = 120f
            if (display != null) {
                val currentMode = display.mode
                val sameResBest = display.supportedModes
                    .filter {
                        it.physicalWidth == currentMode.physicalWidth &&
                            it.physicalHeight == currentMode.physicalHeight
                    }
                    .maxByOrNull { it.refreshRate }
                val bestMode = sameResBest
                    ?: display.supportedModes.maxByOrNull { it.refreshRate }
                    ?: currentMode

                chosenRate = bestMode.refreshRate.coerceAtLeast(60f)
                val attrs = window.attributes
                var changed = false
                if (bestMode.refreshRate >= 89f) {
                    if (attrs.preferredDisplayModeId != bestMode.modeId) {
                        attrs.preferredDisplayModeId = bestMode.modeId
                        changed = true
                    }
                    if (attrs.preferredRefreshRate != bestMode.refreshRate) {
                        attrs.preferredRefreshRate = bestMode.refreshRate
                        changed = true
                    }
                }
                if (changed) {
                    window.attributes = attrs
                }
            }

            if (Build.VERSION.SDK_INT >= 35) {
                runCatching {
                    Window::class.java
                        .getMethod("setFrameRateBoostOnTouchEnabled", Boolean::class.javaPrimitiveType)
                        .invoke(window, true)
                }
                // Vote high refresh rate directly on DecorView and Compose root for Android 15+ ARR/LTPO
                val voteRate = if (chosenRate >= 89f) chosenRate else 120f
                applyRequestedFrameRate(window.decorView, voteRate)
                if (targetView != null) {
                    applyRequestedFrameRate(targetView, voteRate)
                }
            }
        }
    }

    private fun applyRequestedFrameRate(root: View?, rateHz: Float) {
        if (root == null || Build.VERSION.SDK_INT < 35) return
        val setter = runCatching {
            View::class.java.getMethod("setRequestedFrameRate", Float::class.javaPrimitiveType)
        }.getOrNull() ?: return

        fun applyNow(v: View) {
            runCatching { setter.invoke(v, rateHz) }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    val child = v.getChildAt(i)
                    if (child != null) {
                        val name = child.javaClass.name
                        if (name.contains("ComposeView", ignoreCase = true) ||
                            name.contains("AndroidComposeView", ignoreCase = true) ||
                            name.contains("ContentFrameLayout", ignoreCase = true) ||
                            name.contains("FrameLayout", ignoreCase = true)
                        ) {
                            applyNow(child)
                        }
                    }
                }
            }
        }

        if (root.isAttachedToWindow) {
            applyNow(root)
        } else {
            root.doOnAttach { applyNow(it) }
        }
    }
}
