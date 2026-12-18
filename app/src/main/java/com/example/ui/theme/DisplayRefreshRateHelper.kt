package com.example.ui.theme

import android.os.Build
import android.view.Display
import android.view.Window
import android.view.WindowManager

/**
 * Unlocks native 120Hz / 144Hz adaptive refresh rate on LTPO & variable-refresh-rate screens
 * (Xiaomi HyperOS, OPPO ColorOS, vivo OriginOS, OnePlus, Samsung) where OEM governors otherwise
 * clamp third-party Compose apps to 60Hz during fast scrolling.
 *
 * Strictly preserves the display's current physical resolution while requesting the highest
 * refresh-rate Display.Mode and enabling touch frame-rate boost on Android 15+.
 */
object DisplayRefreshRateHelper {

    fun applyHighRefreshRate(window: Window?) {
        if (window == null) return
        runCatching {
            val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.context.display
            } else {
                @Suppress("DEPRECATION")
                window.windowManager.defaultDisplay
            }
            if (display != null) {
                val currentMode = display.mode
                val bestMode = display.supportedModes
                    .filter {
                        it.physicalWidth == currentMode.physicalWidth &&
                            it.physicalHeight == currentMode.physicalHeight
                    }
                    .maxByOrNull { it.refreshRate }
                    ?: currentMode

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
            }
        }
    }
}
