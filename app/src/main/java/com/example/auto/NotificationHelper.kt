package com.example.auto

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.FinanceCatalog
import com.example.data.PendingAutoRecordEntity
import org.json.JSONObject
import java.util.Locale

object NotificationHelper {
    const val CHANNEL_AUTO_RECORD = "luma_auto_record_channel"
    const val ACTION_CONFIRM = "com.example.auto.ACTION_CONFIRM_RECORD"
    const val ACTION_DISMISS = "com.example.auto.ACTION_DISMISS_RECORD"
    const val ACTION_UNDO_BOOKED = "com.example.auto.ACTION_UNDO_BOOKED_TX"
    const val EXTRA_RECORD_ID = "extra_record_id"
    const val EXTRA_TX_ID = "extra_tx_id"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_AUTO_RECORD,
                "光羽全平台自动记账提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "监测到微信、支付宝、银行、电商、外卖、打车或短信消费时，弹出 1 秒确认或一键撤回卡片"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun showConfirmationNotification(context: Context, record: PendingAutoRecordEntity) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return

        val notifId = (record.id.toInt() and 0x7FFF) + 4000
        val sign = if (record.type == "INCOME" || record.type == "REFUND") "+" else "-"
        val amountText = "$sign¥${String.format(Locale.US, "%.2f", record.amount)}"
        val catName = FinanceCatalog.findCategory(record.categoryId).name
        val typeTitle = if (record.type == "REFUND") "监测到退款" else "监测到${record.sourceApp}"

        val openPending = buildOpenAppPendingIntent(context, notifId)

        val confirmIntent = Intent(context, AutoRecordActionReceiver::class.java).apply {
            action = ACTION_CONFIRM
            putExtra(EXTRA_RECORD_ID, record.id)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        val confirmPending = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            confirmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AutoRecordActionReceiver::class.java).apply {
            action = ACTION_DISMISS
            putExtra(EXTRA_RECORD_ID, record.id)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val hyperExtras = buildHyperOsFocusExtras(
            title = record.merchant.take(12).ifBlank { record.sourceApp },
            subtitle = "$catName · ${record.accountHint.ifBlank { record.sourceApp }}",
            amountText = amountText,
            isPositive = record.type == "INCOME" || record.type == "REFUND",
            statusBadge = if (record.type == "REFUND") "待确认退款" else "待确认"
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_AUTO_RECORD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$typeTitle · $amountText")
            .setContentText("${record.merchant} · 推荐分类「$catName」· 账户：${record.accountHint.ifBlank { record.sourceApp }}")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "一键入账", confirmPending)
            .addAction(0, "忽略", dismissPending)
            .addExtras(hyperExtras)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Shown immediately after zero-touch background auto-booking (or after tapping "一键入账").
     * Provides a 1-tap "误记撤回" button directly inside the notification shade so false triggers
     * are reverted atomically without even opening the app.
     */
    fun showAutoBookedWithUndoNotification(
        context: Context,
        record: PendingAutoRecordEntity,
        txId: Long
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return

        val notifId = (txId.toInt() and 0x7FFF) + 9000
        val sign = if (record.type == "INCOME" || record.type == "REFUND") "+" else "-"
        val amountText = "$sign¥${String.format(Locale.US, "%.2f", record.amount)}"
        val catName = FinanceCatalog.findCategory(record.categoryId).name

        val openPending = buildOpenAppPendingIntent(context, notifId)
        val undoIntent = Intent(context, AutoRecordActionReceiver::class.java).apply {
            action = ACTION_UNDO_BOOKED
            putExtra(EXTRA_TX_ID, txId)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        val undoPending = PendingIntent.getBroadcast(
            context,
            notifId + 3,
            undoIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val hyperExtras = buildHyperOsFocusExtras(
            title = record.merchant.take(12).ifBlank { record.sourceApp },
            subtitle = "已入账 · $catName",
            amountText = amountText,
            isPositive = record.type == "INCOME" || record.type == "REFUND",
            statusBadge = "已记账"
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_AUTO_RECORD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("已自动记账 · ${record.sourceApp} $amountText")
            .setContentText("${record.merchant} · 分类「$catName」· 如有误判点下方一键撤回")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(30_000L)
            .setContentIntent(openPending)
            .addAction(0, "误记撤回", undoPending)
            .addExtras(hyperExtras)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Pure-Kotlin Xiaomi HyperOS Focus Notification / Super Island (`miui.focus.param` v2 + `param_island`)
     * JSON payload builder. Guaranteed compact (< 3072 bytes per HyperOS Focus spec).
     */
    fun buildHyperOsFocusParamJson(
        title: String,
        subtitle: String,
        amountText: String,
        isPositive: Boolean,
        statusBadge: String
    ): String {
        val highlight = if (isPositive) "#22C55E" else "#E5C898"
        val cleanTitle = title.trim().take(14).ifBlank { "光羽记账" }
        val cleanSub = subtitle.trim().take(20)
        val cleanAmt = amountText.trim().take(14)

        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("islandTimeout", 8)
            put("highlightColor", highlight)
            put("bigIslandArea", JSONObject().apply {
                put("imageTextInfoLeft", JSONObject().apply {
                    put("type", 1)
                    put("textInfo", JSONObject().apply {
                        put("title", cleanTitle)
                        put("content", cleanSub)
                    })
                })
                put("imageTextInfoRight", JSONObject().apply {
                    put("type", 2)
                    put("textInfo", JSONObject().apply {
                        put("title", cleanAmt)
                        put("content", statusBadge.take(8))
                        put("showHighlightColor", true)
                    })
                })
            })
            put("smallIslandArea", JSONObject().apply {
                put("combinePicInfo", JSONObject().apply {
                    put("title", cleanAmt)
                })
            })
        }

        val paramV2 = JSONObject().apply {
            put("business", "lumaledger_auto_book")
            put("ticker", "光羽 $cleanAmt · $cleanTitle")
            put("enableFloat", true)
            put("updatable", true)
            put("timeout", 2)
            put("baseInfo", JSONObject().apply {
                put("type", 2)
                put("title", "$cleanTitle $cleanAmt")
                put("content", cleanSub)
                put("colorTitle", highlight)
            })
            put("param_island", paramIsland)
        }

        return JSONObject().apply {
            put("param_v2", paramV2)
        }.toString()
    }

    private fun buildHyperOsFocusExtras(
        title: String,
        subtitle: String,
        amountText: String,
        isPositive: Boolean,
        statusBadge: String
    ): Bundle = Bundle().apply {
        val focusJson = buildHyperOsFocusParamJson(title, subtitle, amountText, isPositive, statusBadge)
        if (focusJson.toByteArray(Charsets.UTF_8).size < 3072) {
            putString("miui.focus.param", focusJson)
            putString("miui.focus.ticker", "光羽 $amountText · ${title.take(10)}")
        }
    }

    fun showUndoCompletedNotification(context: Context, notifId: Int) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_AUTO_RECORD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("已撤回误记账单")
            .setContentText("该笔自动记录已删除，账户余额已原样恢复")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setTimeoutAfter(4_000L)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun buildOpenAppPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = android.provider.Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabledListeners.contains(context.packageName)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val enabled = android.provider.Settings.Secure.getString(
            context.contentResolver,
            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(context.packageName) &&
            enabled.contains(PaymentAccessibilityService::class.java.simpleName)
    }
}
