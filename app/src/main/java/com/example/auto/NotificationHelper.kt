package com.example.auto

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.FinanceCatalog
import com.example.data.PendingAutoRecordEntity
import java.util.Locale

object NotificationHelper {
    const val CHANNEL_AUTO_RECORD = "luma_auto_record_channel"
    const val ACTION_CONFIRM = "com.example.auto.ACTION_CONFIRM_RECORD"
    const val ACTION_DISMISS = "com.example.auto.ACTION_DISMISS_RECORD"
    const val EXTRA_RECORD_ID = "extra_record_id"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_AUTO_RECORD,
                "光羽自动记账确认提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "监测到微信、支付宝或银行支付通知时，弹出 1 秒确认记账卡片"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    fun showConfirmationNotification(context: Context, record: PendingAutoRecordEntity) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notifId = (record.id.toInt() and 0x7FFF) + 4000
        val sign = if (record.type == "INCOME") "+" else "-"
        val amountText = "$sign¥${String.format(Locale.US, "%.2f", record.amount)}"
        val catName = FinanceCatalog.findCategory(record.categoryId).name

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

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

        val notification = NotificationCompat.Builder(context, CHANNEL_AUTO_RECORD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("自动监测到${record.sourceApp} · $amountText")
            .setContentText("${record.merchant} · 推荐分类「$catName」· 来源：${record.accountHint.ifBlank { record.sourceApp }}")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "一键入账", confirmPending)
            .addAction(0, "忽略", dismissPending)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = android.provider.Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabledListeners.contains(context.packageName)
    }
}
