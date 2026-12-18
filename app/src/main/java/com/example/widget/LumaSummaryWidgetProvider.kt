package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.auto.GestureOverlayActivity
import com.example.data.AppDatabase
import com.example.data.LocalSecureStore
import com.example.data.MoneyMath
import com.example.domain.BillingCycleEngine
import com.example.domain.BudgetRolloverEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Lightweight native Android Home Screen Widget (zero extra dependencies).
 * Displays current billing-cycle net expense, daily remaining budget allowance (or income),
 * continuous recording streak badge, and 1-tap launch pills for Manual Entry, AI Quick Parse,
 * and Global Gesture Pad.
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
        val secondaryLabel: String,
        val secondaryValueText: String,
        val secondaryIsOverBudget: Boolean,
        val streakText: String,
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
            val nowMs = System.currentTimeMillis()
            val (y, m) = BillingCycleEngine.currentCycleAnchor(nowMs, prefs.paydayStartDay)
            val cycle = BillingCycleEngine.cycleFor(y, m, prefs.paydayStartDay)
            val (prevY, prevM) = BillingCycleEngine.shiftAnchor(y, m, -1)
            val prevCycle = BillingCycleEngine.cycleFor(prevY, prevM, prefs.paydayStartDay)

            val allTxs = dao.getAllTransactionsOnce()
            val budgets = dao.getBudgetsOnce()
            val ledgerId = defaultLedger?.id ?: 1L
            val cycleTxs = if (defaultLedger != null) {
                BillingCycleEngine.filterTransactionsInCycle(allTxs, ledgerId, cycle)
            } else emptyList()
            val prevCycleTxs = if (defaultLedger != null) {
                BillingCycleEngine.filterTransactionsInCycle(allTxs, ledgerId, prevCycle)
            } else emptyList()

            val expenseCents = cycleTxs.filter { it.type == "EXPENSE" }.sumOf { MoneyMath.toCents(it.netExpenseCny) }
            val prevExpenseCents = prevCycleTxs.filter { it.type == "EXPENSE" }.sumOf { MoneyMath.toCents(it.netExpenseCny) }
            val expense = MoneyMath.fromCents(expenseCents)
            val income = MoneyMath.roundCents(cycleTxs.filter { it.type == "INCOME" }.sumOf { it.amountCny })

            val dailyAllowance = BudgetRolloverEngine.calculateDailyAllowanceFromTotals(
                budgets = budgets,
                ledgerId = ledgerId,
                currentCycle = cycle,
                prevCycleKey = prevCycle.cycleKey,
                currentSpentCents = expenseCents,
                prevCycleSpentCents = prevExpenseCents,
                globalRolloverEnabled = prefs.budgetRolloverEnabled,
                nowMillis = nowMs
            )

            val mask = prefs.privacyMask
            val expText = if (mask) "¥****" else "¥${String.format(Locale.US, "%.2f", expense)}"
            val (secLabel, secValue, overBudget) = if (dailyAllowance != null) {
                val dailyText = if (mask) {
                    "¥****/天"
                } else if (dailyAllowance.isOverBudget) {
                    "已超 ¥${String.format(Locale.US, "%.0f", kotlin.math.abs(dailyAllowance.remainingBudget))}"
                } else {
                    "¥${String.format(Locale.US, "%.0f", dailyAllowance.dailyAllowance)}/天"
                }
                Triple("今日可用额度", dailyText, dailyAllowance.isOverBudget)
            } else {
                val incText = if (mask) "¥****" else "¥${String.format(Locale.US, "%.2f", income)}"
                Triple("本周期收入", incText, false)
            }

            val ledgerLabel = defaultLedger?.name ?: "日常账本"
            val streakLabel = if (prefs.currentStreak > 0) "🔥 连记 ${prefs.currentStreak} 天" else "拾光打卡"
            WidgetSnapshot(
                cycleTitle = "$ledgerLabel · ${cycle.displayTitle}",
                expenseText = expText,
                secondaryLabel = secLabel,
                secondaryValueText = secValue,
                secondaryIsOverBudget = overBudget,
                streakText = streakLabel,
                pendingBadge = "${cycleTxs.size} 笔"
            )
        }.getOrElse {
            WidgetSnapshot("文文拾光", "¥0.00", "今日可用额度", "¥0.00", false, "拾光打卡", "极速记账")
        }
    }

    private fun buildRemoteViews(context: Context, snap: WidgetSnapshot): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_luma_summary)
        views.setTextViewText(R.id.widget_cycle_title, snap.cycleTitle)
        views.setTextViewText(R.id.widget_expense_value, snap.expenseText)
        views.setTextViewText(R.id.widget_secondary_label, snap.secondaryLabel)
        views.setTextViewText(R.id.widget_income_value, snap.secondaryValueText)
        views.setTextColor(
            R.id.widget_income_value,
            if (snap.secondaryIsOverBudget) 0xFFE07A7A.toInt() else 0xFF4BA87D.toInt()
        )
        views.setTextViewText(R.id.widget_streak_badge, snap.streakText)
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

        /**
         * Requests the system launcher to pin the Luma Summary Widget directly to the home screen
         * (Android 8.0+ / API 26+). Returns true if the system pin request was accepted.
         */
        fun requestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            return runCatching {
                val manager = AppWidgetManager.getInstance(context)
                if (!manager.isRequestPinAppWidgetSupported) return false
                val provider = ComponentName(context, LumaSummaryWidgetProvider::class.java)
                manager.requestPinAppWidget(provider, null, null)
            }.getOrDefault(false)
        }
    }
}
