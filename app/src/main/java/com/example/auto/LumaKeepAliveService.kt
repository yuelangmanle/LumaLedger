package com.example.auto

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight Foreground Keep-Alive Guard Service.
 *
 * Why Android / HyperOS drops Accessibility services:
 * Aggressive OEM memory cleaners (HyperOS/MIUI, ColorOS, OriginOS) terminate cached processes
 * when no foreground service is active, which automatically unbinds `AccessibilityService` and
 * `NotificationListenerService`. Running an opt-in low-priority silent foreground notification
 * (`IMPORTANCE_MIN`, no sound/vibration/badge) keeps the process in the foreground priority tier
 * so Accessibility and Notification Listener stay reliably alive all day.
 */
class LumaKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureKeepAliveChannel(this)
        val openAppIntent = PendingIntent.getActivity(
            this,
            901,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            902,
            Intent(this, LumaKeepAliveService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("光羽自动记账保活守护中")
            .setContentText("防止系统清理无障碍与通知监听服务（静音常驻，可随时关闭）")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setSilent(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(openAppIntent)
            .addAction(0, "暂停保活", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        _isRunning.value = true
        rebindNotificationListener(this)
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "luma_keep_alive_guard"
        private const val NOTIFICATION_ID = 4901
        private const val ACTION_START = "com.example.auto.ACTION_KEEP_ALIVE_START"
        private const val ACTION_STOP = "com.example.auto.ACTION_KEEP_ALIVE_STOP"
        private const val PREF_FILE = "luma_keep_alive_prefs"
        private const val KEY_ENABLED = "keep_alive_enabled"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun isPreferenceEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

        fun setPreferenceEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
        }

        fun start(context: Context) {
            setPreferenceEnabled(context, true)
            val intent = Intent(context, LumaKeepAliveService::class.java).apply { action = ACTION_START }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            setPreferenceEnabled(context, false)
            runCatching {
                context.stopService(Intent(context, LumaKeepAliveService::class.java))
            }
            _isRunning.value = false
        }

        fun startIfEnabled(context: Context) {
            if (isPreferenceEnabled(context) && !_isRunning.value) {
                start(context)
            }
        }

        fun ensureKeepAliveChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "自动记账后台保活（静音）",
                        NotificationManager.IMPORTANCE_MIN
                    ).apply {
                        description = "轻量常驻通知，防止 HyperOS/MIUI 清理光羽无障碍与通知监听进程"
                        setShowBadge(false)
                        enableLights(false)
                        enableVibration(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        /**
         * Requests Android to re-bind `PaymentNotificationListenerService` if the OS detached it.
         */
        fun rebindNotificationListener(context: Context): Boolean {
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    NotificationListenerService.requestRebind(
                        ComponentName(context, PaymentNotificationListenerService::class.java)
                    )
                }
                true
            }.getOrDefault(false)
        }

        /**
         * Opens HyperOS / MIUI AutoStart permission page (with safe fallback to App Details).
         */
        fun openOemAutoStartSettings(context: Context) {
            val candidates = listOf(
                Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
                Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
                Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            )
            for (intent in candidates) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val opened = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                if (opened) return
            }
        }

        /**
         * Opens HyperOS / MIUI Per-App Battery Unrestricted page (with safe fallback to standard Android battery list).
         */
        fun openOemBatteryUnrestrictedSettings(context: Context) {
            val candidates = listOf(
                Intent().apply {
                    component = ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                    putExtra("package_name", context.packageName)
                    putExtra("package_label", "光羽记账")
                },
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                },
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            )
            for (intent in candidates) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val opened = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                if (opened) return
            }
        }
    }
}
