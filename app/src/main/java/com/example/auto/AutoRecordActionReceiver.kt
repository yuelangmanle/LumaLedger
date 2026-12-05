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
        val txId = intent.getLongExtra(NotificationHelper.EXTRA_TX_ID, -1L)
        val notifId = intent.getIntExtra(NotificationHelper.EXTRA_NOTIFICATION_ID, -1)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = FinanceRepository(
                    AppDatabase.getInstance(context.applicationContext),
                    LocalSecureStore(context.applicationContext)
                )
                when (intent.action) {
                    NotificationHelper.ACTION_CONFIRM -> {
                        if (recordId > 0L) {
                            val booked = repo.confirmPendingAutoRecordReturningTx(recordId)
                            if (notifId > 0) {
                                NotificationManagerCompat.from(context).cancel(notifId)
                            }
                            if (booked != null) {
                                val (bookedTxId, pending) = booked.first
                                NotificationHelper.showAutoBookedWithUndoNotification(
                                    context.applicationContext,
                                    pending,
                                    bookedTxId
                                )
                            }
                        }
                    }
                    NotificationHelper.ACTION_DISMISS -> {
                        if (recordId > 0L) {
                            repo.dismissPendingAutoRecord(recordId)
                        }
                        if (notifId > 0) {
                            NotificationManagerCompat.from(context).cancel(notifId)
                        }
                    }
                    NotificationHelper.ACTION_UNDO_BOOKED -> {
                        if (txId > 0L) {
                            val undone = repo.undoAutoBookedTransaction(txId)
                            if (notifId > 0) {
                                if (undone) {
                                    NotificationHelper.showUndoCompletedNotification(context.applicationContext, notifId)
                                } else {
                                    NotificationManagerCompat.from(context).cancel(notifId)
                                }
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
