package com.example.auto

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.MainActivity
import com.example.data.LocalSecureStore
import com.example.ui.screens.GestureStrokePadDialog
import com.example.ui.theme.LumaLedgerTheme

/**
 * Translucent Global Gesture Pad Overlay Activity.
 * Summoned from ANY app via the Invisible Edge Gesture Strip (no floating ball!) or
 * the Android Quick Settings Tile ("光羽手势记账") / Home Screen Widget.
 *
 * When the user draws a stroke bound to [GestureAction.CAPTURE_CURRENT_SCREEN], dismisses itself
 * first so the underlying app returns to focus, then triggers the 2-stage fallback capture pipeline!
 */
class GestureOverlayActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Mode 4 Quick Settings Tile direct in-place capture: collapse shade cleanly with ZERO UI jump!
        if (intent?.getBooleanExtra(EXTRA_DIRECT_CAPTURE_ONLY, false) == true) {
            val triggered = PaymentAccessibilityService.requestFallbackCaptureFromExternal(delayMs = 420L)
            if (!triggered) {
                Toast.makeText(
                    applicationContext,
                    "请先在「手势工坊 / 自动记账中心」开启无障碍服务以支持原地补记",
                    Toast.LENGTH_LONG
                ).show()
            }
            finish()
            return
        }

        val store = LocalSecureStore(applicationContext)

        setContent {
            var config by remember { mutableStateOf(CustomGestureConfig()) }
            var darkTheme by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                val prefs = store.getPreferencesOnce()
                config = prefs.gestureConfig
                darkTheme = prefs.darkMode
            }

            LumaLedgerTheme(darkTheme = darkTheme) {
                GestureStrokePadDialog(
                    config = config,
                    subtitleOverride = "跨应用手势画板 · 画 C 补记当前页 / 画 Z·V·O·M·S 执行快捷动作",
                    onStrokeRecognized = { trigger ->
                        val action = config.actionFor(trigger)
                        if (action == GestureAction.CAPTURE_CURRENT_SCREEN) {
                            finish()
                            val triggered = PaymentAccessibilityService.requestFallbackCaptureFromExternal(delayMs = 260L)
                            if (!triggered) {
                                Toast.makeText(
                                    applicationContext,
                                    "请先在「手势工坊 / 自动记账中心」开启无障碍服务以支持补记当前页",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            return@GestureStrokePadDialog
                        }
                        val forward = Intent(this@GestureOverlayActivity, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            putExtra(MainActivity.EXTRA_LAUNCH_MODE, MainActivity.LAUNCH_MODE_GESTURE_TRIGGER)
                            putExtra(MainActivity.EXTRA_GESTURE_TRIGGER, trigger.name)
                        }
                        startActivity(forward)
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    companion object {
        const val EXTRA_SOURCE_PACKAGE = "extra_source_package"
        const val EXTRA_DIRECT_CAPTURE_ONLY = "extra_direct_capture_only"
    }
}
