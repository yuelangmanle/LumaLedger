package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.auto.GestureOverlayActivity
import com.example.data.AppDatabase
import com.example.data.LocalSecureStore
import com.example.data.MoneyMath
import com.example.domain.BillingCycleEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Lightweight native Android Home Screen Widget (zero extra dependencies).
 * Displays current billing-cycle net expense, income, and pending review count,
 * plus 1-tap launch pills for Manual Entry, AI Quick Parse, and Global Gesture Pad.
 */
class LumaSummaryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val snapshot = loadSnapshot(context.applicationContext)
                appWidgetIds.forEach { widgetId ->
                    val views = buildRemoteViews(context, snapshot)
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private data class WidgetSnapshot(
        val cycleTitle: String,
        val expenseText: String,
        val incomeText: String,
        val pendingBadge: String
    )

    private suspend fun loadSnapshot(context: Context): WidgetSnapshot {
        return runCatching {
            val store = LocalSecureStore(context)
            val prefs = store.getPreferencesOnce()
            val db = AppDatabase.getInstance(context)
            val dao = db.financeDao()
            val ledgers = dao.getLedgersOnce()
            val defaultLedger = ledgers.firstOrNull { it.isDefault } ?: ledgers.firstOrNull()
            val (y, m) = BillingCycleEngine.currentCycleAnchor(System.currentTimeMillis(), prefs.paydayStartDay)
            val cycle = BillingCycleEngine.cycleFor(y, m, prefs.paydayStartDay)
            val allTxs = dao.getAllTransactionsOnce()
            val cycleTxs = if (defaultLedger != null) {
                BillingCycleEngine.filterTransactionsInCycle(allTxs, defaultLedger.id, cycle)
            } else emptyList()

            val expense = MoneyMath.roundCents(cycleTxs.filter { it.type == "EXPENSE" }.sumOf { it.netExpenseCny })
            val income = MoneyMath.roundCents(cycleTxs.filter { it.type == "INCOME" }.sumOf { it.amountCny })
            val mask = prefs.privacyMask
            val expText = if (mask) "¥****" else "¥${String.format(Locale.US, "%.2f", expense)}"
            val incText = if (mask) "¥****" else "¥${String.format(Locale.US, "%.2f", income)}"
            val ledgerLabel = defaultLedger?.name ?: "日常账本"
            WidgetSnapshot(
                cycleTitle = "$ledgerLabel · ${cycle.displayTitle}",
                expenseText = expText,
                incomeText = incText,
                pendingBadge = "${cycleTxs.size} 笔"
            )
        }.getOrElse {
            WidgetSnapshot("光羽记账", "¥0.00", "¥0.00", "极速记账")
        }
    }

    private fun buildRemoteViews(context: Context, snap: WidgetSnapshot): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_luma_summary)
        views.setTextViewText(R.id.widget_cycle_title, snap.cycleTitle)
        views.setTextViewText(R.id.widget_expense_value, snap.expenseText)
        views.setTextViewText(R.id.widget_income_value, snap.incomeText)
        views.setTextViewText(R.id.widget_count_badge, snap.pendingBadge)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(
                context,
                8100,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val manualIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_LAUNCH_MODE, MainActivity.LAUNCH_MODE_MANUAL)
        }
        views.setOnClickPendingIntent(
            R.id.widget_btn_manual,
            PendingIntent.getActivity(
                context,
                8101,
                manualIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val aiIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_LAUNCH_MODE, MainActivity.LAUNCH_MODE_AI_SINGLE)
        }
        views.setOnClickPendingIntent(
            R.id.widget_btn_ai,
            PendingIntent.getActivity(
                context,
                8102,
                aiIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val gestureIntent = Intent(context, GestureOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.widget_btn_gesture,
            PendingIntent.getActivity(
                context,
                8103,
                gestureIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        return views
    }

    companion object {
        fun requestRefresh(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(
                    ComponentName(context, LumaSummaryWidgetProvider::class.java)
                )
                if (ids.isNotEmpty()) {
                    val intent = Intent(context, LumaSummaryWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            }
        }
    }
}
