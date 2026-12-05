package com.example.auto

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.data.AppDatabase
import com.example.data.FinanceRepository
import com.example.data.LocalSecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AutoRecordActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val recordId = intent.getLongExtra(NotificationHelper.EXTRA_RECORD_ID, -1L)
        val notifId = intent.getIntExtra(NotificationHelper.EXTRA_NOTIFICATION_ID, -1)
        if (recordId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = FinanceRepository(
                    AppDatabase.getInstance(context.applicationContext),
                    LocalSecureStore(context.applicationContext)
                )
                when (intent.action) {
                    NotificationHelper.ACTION_CONFIRM -> repo.confirmPendingAutoRecord(recordId)
                    NotificationHelper.ACTION_DISMISS -> repo.dismissPendingAutoRecord(recordId)
                }
                if (notifId > 0) {
                    NotificationManagerCompat.from(context).cancel(notifId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
