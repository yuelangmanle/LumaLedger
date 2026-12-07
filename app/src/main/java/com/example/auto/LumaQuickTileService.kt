package com.example.auto

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.example.data.LocalSecureStore
import kotlinx.coroutines.runBlocking

/**
 * Android Quick Settings Tile ("光羽补记") supporting Mode 4 of ball-free cross-app capture:
 * - When `qsTileDirectCapture` is enabled AND `PaymentAccessibilityService` is running, tapping the tile
 *   collapses the Quick Settings shade via a zero-UI trampoline and immediately triggers IN-PLACE capture
 *   of the underlying app page (user never leaves WeChat/Alipay/Pinduoduo!).
 * - Otherwise, opens the translucent single-stroke Gesture Pad (Z/V/O/C/M/S) over any foreground app.
 */
@RequiresApi(Build.VERSION_CODES.N)
class LumaQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val directReady = isDirectCaptureConfiguredAndReady()
        qsTile?.apply {
            label = if (directReady) "光羽补记当前页" else "光羽手势记账"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = if (directReady) "点一下原地识别" else "画 Z/V/O/C/M/S"
            }
            state = Tile.STATE_ACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val directReady = isDirectCaptureConfiguredAndReady()
        if (directReady && PaymentAccessibilityService.collapseShadeAndCaptureInPlace()) {
            // Stay 100% on the underlying app — NEVER start any Activity that could pull LumaLedger forward!
            return
        }
        val intent = Intent(this, GestureOverlayActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            if (directReady) {
                putExtra(GestureOverlayActivity.EXTRA_DIRECT_CAPTURE_ONLY, true)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                if (directReady) REQUEST_CODE_TILE_DIRECT else REQUEST_CODE_TILE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun isDirectCaptureConfiguredAndReady(): Boolean {
        if (!PaymentAccessibilityService.isRunning()) return false
        return runCatching {
            runBlocking { LocalSecureStore(applicationContext).getPreferencesOnce().gestureConfig.qsTileDirectCapture }
        }.getOrDefault(true)
    }

    companion object {
        private const val REQUEST_CODE_TILE = 7201
        private const val REQUEST_CODE_TILE_DIRECT = 7202
    }
}
