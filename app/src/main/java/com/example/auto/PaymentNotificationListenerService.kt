package com.example.auto

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.ai.LocalNlpParser
import com.example.data.AppDatabase
import com.example.data.FinanceRepository
import com.example.data.LocalSecureStore
import com.example.data.PendingAutoRecordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Listens for payment notifications from WeChat Pay, Alipay, UnionPay, and Bank apps.
 * Uses a thread-safe Mutex + sliding 10-second signature cache to prevent duplicate captures
 * when payment apps post grouped summary + detail notifications simultaneously.
 */
class PaymentNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dedupMutex = Mutex()
    private val recentSignatures = LinkedHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == packageName) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val body = bigText.ifBlank { text }
        if (title.isBlank() && body.isBlank()) return

        serviceScope.launch {
            try {
                val store = LocalSecureStore(applicationContext)
                val prefs = store.getPreferencesOnce()

                val isWeChat = pkg.contains("tencent.mm") || title.contains("微信") || body.contains("微信支付")
                val isAlipay = pkg.contains("AlipayGphone") || title.contains("支付宝") || body.contains("支付宝")
                val isBank = !isWeChat && !isAlipay

                if (isWeChat && !prefs.autoListenWeChat) return@launch
                if (isAlipay && !prefs.autoListenAlipay) return@launch
                if (isBank && !prefs.autoListenBank) return@launch

                val parsed = LocalNlpParser.parsePaymentNotification(pkg, title, body) ?: return@launch

                val now = System.currentTimeMillis()
                val sig = "${parsed.sourceApp}|${parsed.type}|${parsed.amount}|${parsed.merchant}"
                val isDuplicate = dedupMutex.withLock {
                    val iter = recentSignatures.entries.iterator()
                    while (iter.hasNext()) {
                        if (now - iter.next().value > DEDUP_WINDOW_MS) iter.remove()
                    }
                    val prev = recentSignatures[sig]
                    if (prev != null && now - prev < DEDUP_WINDOW_MS) {
                        true
                    } else {
                        recentSignatures[sig] = now
                        false
                    }
                }
                if (isDuplicate) return@launch

                val db = AppDatabase.getInstance(applicationContext)
                val repo = FinanceRepository(db, store)
                repo.ensureSeedData()
                val entity = PendingAutoRecordEntity(
                    sourceApp = parsed.sourceApp,
                    accountHint = parsed.accountHint,
                    merchant = parsed.merchant,
                    amount = parsed.amount,
                    type = parsed.type,
                    categoryId = parsed.categoryId,
                    rawText = parsed.rawText,
                    createdAt = now
                )
                val id = repo.enqueuePendingAutoRecord(entity)
                NotificationHelper.showConfirmationNotification(applicationContext, entity.copy(id = id))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process payment notification", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "PaymentNotifyListener"
        private const val DEDUP_WINDOW_MS = 10_000L
    }
}
