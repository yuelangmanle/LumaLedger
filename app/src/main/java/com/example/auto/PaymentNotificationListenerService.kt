package com.example.auto

import android.app.Notification
import android.content.ComponentName
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.ai.LocalNlpParser
import com.example.data.AppDatabase
import com.example.data.FinanceRepository
import com.example.data.LocalSecureStore
import com.example.data.PendingAutoRecordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Immutable
data class NotificationCaptureEvent(
    val timeLabel: String,
    val sourcePkg: String,
    val snippet: String,
    val outcome: String,
    val matched: Boolean
)

/**
 * In-memory live diagnostic ring buffer (inspired by open-source AutoAccounting)
 * so users can immediately verify whether Android/WeChat/Alipay notifications reach the listener
 * and why any notification was matched or skipped (e.g., hidden lockscreen details).
 */
object NotificationCaptureDiagnostics {
    private val _events = MutableStateFlow<List<NotificationCaptureEvent>>(emptyList())
    val events: StateFlow<List<NotificationCaptureEvent>> = _events.asStateFlow()

    private val _isServiceBound = MutableStateFlow(false)
    val isServiceBound: StateFlow<Boolean> = _isServiceBound.asStateFlow()

    fun setBound(bound: Boolean) {
        _isServiceBound.value = bound
    }

    fun record(pkg: String, snippet: String, outcome: String, matched: Boolean) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = NotificationCaptureEvent(
            timeLabel = time,
            sourcePkg = pkg.substringAfterLast('.').ifBlank { pkg },
            snippet = snippet.replace("\n", " ").take(44),
            outcome = outcome,
            matched = matched
        )
        _events.update { list -> (listOf(entry) + list).take(8) }
    }
}

/**
 * Universal Background Payment Notification Listener.
 * Monitors spending & income notifications across WeChat, Alipay, UnionPay, 18+ Banks, SMS,
 * Meituan, Ele.me, JD, Taobao, PDD, Douyin, Didi, and any payment-capable app — even when
 * LumaLedger is completely closed in the background.
 *
 * Reads ALL Android notification text fields (`EXTRA_TITLE`, `EXTRA_TITLE_BIG`, `EXTRA_TEXT`,
 * `EXTRA_BIG_TEXT`, `EXTRA_SUB_TEXT`, `EXTRA_SUMMARY_TEXT`, `EXTRA_TEXT_LINES`, and `tickerText`)
 * to prevent missed captures on MIUI/HyperOS, ColorOS, OriginOS, and HarmonyOS.
 */
class PaymentNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dedupMutex = Mutex()
    private val recentSignatures = LinkedHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationCaptureDiagnostics.setBound(true)
        Log.i(TAG, "Universal payment notification listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationCaptureDiagnostics.setBound(false)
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
        if (sbn.isOngoing) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val title = listOf(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty()
        ).filter { it.isNotBlank() }.distinct().joinToString(" ")

        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()
        val ticker = notification.tickerText?.toString().orEmpty()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString(" ") { it.toString() }
            .orEmpty()

        val body = listOf(bigText, text, textLines, ticker, subText, summaryText)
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

                val parsed = LocalNlpParser.parsePaymentNotification(pkg, title, body)
                if (parsed == null) {
                    // Record diagnostic clue for payment-related apps so users can spot hidden-detail notifications
                    if (isWeChat || isAlipay || isBankOrSms) {
                        val hint = if (body.contains("条消息") || body.contains("新消息")) {
                            "微信/应用隐藏了通知详情，请在应用内开启「通知显示消息详情」"
                        } else {
                            "非消费通知（已安全忽略）"
                        }
                        NotificationCaptureDiagnostics.record(pkg, "$title $body", hint, matched = false)
                    }
                    return@launch
                }

                val now = System.currentTimeMillis()
                val sig = "${parsed.type}|${String.format(Locale.US, "%.2f", parsed.amount)}"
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
                if (isDuplicate) {
                    NotificationCaptureDiagnostics.record(
                        pkg,
                        "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                        "12秒跨平台去重已跳过",
                        matched = false
                    )
                    return@launch
                }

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
                    val txId = repo.bookAutoRecordDirectly(entity)
                    NotificationHelper.showAutoBookedWithUndoNotification(applicationContext, entity, txId)
                    NotificationCaptureDiagnostics.record(
                        pkg,
                        "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                        "已极速自动入账（支持撤回）",
                        matched = true
                    )
                } else {
                    val id = repo.enqueuePendingAutoRecord(entity)
                    NotificationHelper.showConfirmationNotification(applicationContext, entity.copy(id = id))
                    NotificationCaptureDiagnostics.record(
                        pkg,
                        "${parsed.merchant} ¥${String.format(Locale.US, "%.2f", parsed.amount)}",
                        "已入待审核队列（通知栏可一键入账）",
                        matched = true
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process payment notification", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        NotificationCaptureDiagnostics.setBound(false)
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "PaymentNotifyListener"
        private const val DEDUP_WINDOW_MS = 12_000L
    }
}
