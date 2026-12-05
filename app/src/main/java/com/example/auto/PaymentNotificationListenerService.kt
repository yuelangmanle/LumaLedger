package com.example.auto

import android.app.Notification
import android.content.ComponentName
import android.os.Build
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
 * Universal Background Payment Notification Listener.
 * Monitors spending & income notifications across WeChat, Alipay, UnionPay, 18+ Banks, SMS,
 * Meituan, Ele.me, JD, Taobao, PDD, Douyin, Didi, and any payment-capable app — even when
 * LumaLedger is completely closed in the background.
 *
 * Includes `onListenerDisconnected -> requestRebind` resilience and 12-second signature deduplication.
 */
class PaymentNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dedupMutex = Mutex()
    private val recentSignatures = LinkedHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "Universal payment notification listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.w(TAG, "Notification listener disconnected; requesting OS rebind for background stability")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                requestRebind(ComponentName(applicationContext, PaymentNotificationListenerService::class.java))
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == packageName) return
        // Ignore ongoing persistent notifications (music players, VPNs, step counters, downloads)
        if (sbn.isOngoing) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString(" ") { it.toString() }
            .orEmpty()

        val body = listOf(bigText, text, textLines, subText)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
        if (title.isBlank() && body.isBlank()) return

        serviceScope.launch {
            try {
                val store = LocalSecureStore(applicationContext)
                val prefs = store.getPreferencesOnce()

                val isWeChat = pkg.contains("tencent.mm") || title.contains("微信") || body.contains("微信支付")
                val isAlipay = pkg.contains("AlipayGphone", ignoreCase = true) || title.contains("支付宝") || body.contains("支付宝")
                val isBankOrSms = pkg.contains("unionpay", ignoreCase = true) ||
                    pkg.contains("bank", ignoreCase = true) ||
                    pkg.contains("cmb", ignoreCase = true) ||
                    pkg.contains("icbc", ignoreCase = true) ||
                    pkg.contains("mms", ignoreCase = true) ||
                    pkg.contains("sms", ignoreCase = true) ||
                    title.contains("银行") || body.contains("银行") || body.contains("云闪付") || body.contains("信用卡")
                val isOtherPlatform = !isWeChat && !isAlipay && !isBankOrSms

                if (isWeChat && !prefs.autoListenWeChat) return@launch
                if (isAlipay && !prefs.autoListenAlipay) return@launch
                if (isBankOrSms && !prefs.autoListenBank) return@launch
                if (isOtherPlatform && !prefs.autoListenAllApps) return@launch

                val parsed = LocalNlpParser.parsePaymentNotification(pkg, title, body) ?: return@launch

                val now = System.currentTimeMillis()
                // Cross-app dedup key (same amount & type within 12s prevents double-booking when both Bank SMS and Meituan/WeChat fire!)
                val sig = "${parsed.type}|${String.format(java.util.Locale.US, "%.2f", parsed.amount)}"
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

                if (prefs.autoBookImmediately) {
                    // Zero-touch instant booking + 1-tap Undo right in the system notification shade
                    val txId = repo.bookAutoRecordDirectly(entity)
                    NotificationHelper.showAutoBookedWithUndoNotification(applicationContext, entity, txId)
                } else {
                    val id = repo.enqueuePendingAutoRecord(entity)
                    NotificationHelper.showConfirmationNotification(applicationContext, entity.copy(id = id))
                }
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
        private const val DEDUP_WINDOW_MS = 12_000L
    }
}
