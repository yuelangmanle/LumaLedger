package com.example.auto

import android.content.Intent
import android.os.Bundle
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
 * Summoned from anywhere on the phone via the Android Quick Settings Tile ("光羽手势记账")
 * or Home Screen Widget, floating seamlessly above the user's current app without requiring
 * `SYSTEM_ALERT_WINDOW` or Accessibility permissions.
 */
class GestureOverlayActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                    subtitleOverride = "全场景快捷画板 · 绘制 Z / V / O / C / M / S 立即执行",
                    onStrokeRecognized = { trigger ->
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
}
