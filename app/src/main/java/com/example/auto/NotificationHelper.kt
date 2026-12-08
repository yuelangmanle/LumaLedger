package com.example.auto

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.FinanceCatalog
import com.example.data.PendingAutoRecordEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class HyperOsIslandCapability(
    val isXiaomiDevice: Boolean,
    val protocolVersion: Int,
    val hasSuperIslandFeature: Boolean,
    val canShowSystemFocus: Boolean,
    val supportsAndroid16LiveUpdates: Boolean = false,
    val canPostPromotedUpdates: Boolean = false
) {
    val isHyperOs4OrLater: Boolean
        get() = protocolVersion >= 4 || (isXiaomiDevice && hasSuperIslandFeature && supportsAndroid16LiveUpdates)

    val badgeLabel: String
        get() = when {
            canShowSystemFocus && isHyperOs4OrLater -> "澎湃 OS 4 超级岛已放行"
            canShowSystemFocus -> "系统超级岛已放行"
            canPostPromotedUpdates && isHyperOs4OrLater -> "OS 4 实况胶囊 + 光羽岛"
            canPostPromotedUpdates -> "Android 16 实况胶囊就绪"
            isHyperOs4OrLater -> "澎湃 OS 4 · 光羽双轨岛"
            isXiaomiDevice -> "光羽原生级灵动岛"
            else -> "灵动胶囊就绪"
        }

    val statusSummary: String
        get() = when {
            !isXiaomiDevice && canPostPromotedUpdates ->
                "已启用 Android 16 实况胶囊（Live Updates）+ 光羽内置挖孔灵动岛双轨渲染"
            !isXiaomiDevice ->
                "非小米澎湃设备 · 自动启用光羽内置挖孔灵动岛胶囊"
            canShowSystemFocus && isHyperOs4OrLater ->
                "澎湃 OS 4 超级岛已就绪（协议 v${protocolVersion.coerceAtLeast(4)} · 支持三岛并存与原生焦点卡片）"
            canShowSystemFocus && (protocolVersion >= 3 || hasSuperIslandFeature) ->
                "澎湃 OS 3 超级岛已就绪（协议 v$protocolVersion · 焦点权限已授权）"
            canShowSystemFocus && protocolVersion >= 2 ->
                "澎湃 OS 2 焦点通知已就绪（协议 v$protocolVersion · 焦点权限已授权）"
            isHyperOs4OrLater && canPostPromotedUpdates ->
                "已识别澎湃 OS 4（协议 v${protocolVersion.coerceAtLeast(3)} · 焦点协议仍需小米企业白名单；已同步启用 Android 16 实况胶囊 + 光羽内置挖孔超级岛三轨兜底）"
            isHyperOs4OrLater ->
                "已识别澎湃 OS 4 超级岛（协议 v${protocolVersion.coerceAtLeast(3)} · 小米官方焦点接口仍限制企业白名单，已自动双轨接管光羽挖孔超级岛并附带 OS 4 / Android 16 实况参数）"
            protocolVersion >= 3 || hasSuperIslandFeature ->
                "已识别澎湃 OS 3 超级岛（协议 v$protocolVersion · 未入小米企业白名单，已自动双轨接管内置超级岛）"
            protocolVersion >= 1 ->
                "已识别澎湃焦点通知（协议 v$protocolVersion · 系统暂未授权焦点白名单，已启用内置超级岛）"
            else ->
                "已识别小米设备 · 自动三轨发送澎湃 OS 4 焦点协议、Android 16 实况参数并启用内置挖孔超级岛"
        }
}

object NotificationHelper {
    const val CHANNEL_AUTO_RECORD = "luma_auto_record_channel"
    const val ACTION_CONFIRM = "com.example.auto.ACTION_CONFIRM_RECORD"
    const val ACTION_DISMISS = "com.example.auto.ACTION_DISMISS_RECORD"
    const val ACTION_UNDO_BOOKED = "com.example.auto.ACTION_UNDO_BOOKED_TX"
    const val EXTRA_RECORD_ID = "extra_record_id"
    const val EXTRA_TX_ID = "extra_tx_id"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    private const val PIC_KEY_APP_ICON = "miui.focus.pic_app"
    private const val ACTION_KEY_PRIMARY = "miui.focus.action_primary"
    private const val ACTION_KEY_SECONDARY = "miui.focus.action_secondary"
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val EXTRA_SHORT_CRITICAL_TEXT = "android.shortCriticalText"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_AUTO_RECORD,
                "光羽全平台自动记账与超级岛",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "监测到微信、支付宝、银行、电商或手势补记消费时，推送澎湃 OS 4 超级岛 / Android 16 实况胶囊或 1 秒确认卡片"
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

    /**
     * Queries official Xiaomi HyperOS 2/3/4 Focus Notification & Super Island runtime capabilities
     * PLUS Android 16 (API 36) Live Updates (`canPostPromotedNotifications`):
     * 1. `persist.sys.feature.island` system property (HyperOS 3/4 Super Island hardware/OS flag)
     * 2. `Settings.System.getInt(..., "notification_focus_protocol", 0)` (1=OS1, 2=OS2, 3=OS3, 4=OS4)
     * 3. `content://miui.statusbar.notification.public` -> `canShowFocus` (OEM whitelist permission check)
     * 4. `NotificationManager.canPostPromotedNotifications()` on Android 16+ (API 36)
     */
    @SuppressLint("PrivateApi")
    fun detectHyperOsIslandCapability(context: Context): HyperOsIslandCapability {
        val brand = "${Build.BRAND} ${Build.MANUFACTURER}".lowercase(Locale.US)
        val isXiaomi = listOf("xiaomi", "redmi", "poco", "blackshark").any { brand.contains(it) }

        val protocolVersion = runCatching {
            Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
        }.getOrDefault(0)

        val hasIslandProp = runCatching {
            val spClass = Class.forName("android.os.SystemProperties")
            val getBool = spClass.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            getBool.invoke(null, "persist.sys.feature.island", false) as? Boolean ?: false
        }.getOrElse {
            runCatching {
                val spClass = Class.forName("android.os.SystemProperties")
                val getStr = spClass.getMethod("get", String::class.java, String::class.java)
                val v = (getStr.invoke(null, "persist.sys.feature.island", "") as? String).orEmpty()
                v.equals("true", ignoreCase = true) || v == "1"
            }.getOrDefault(false)
        }

        val canShowFocus = runCatching {
            val uri = Uri.parse("content://miui.statusbar.notification.public")
            val extras = Bundle().apply { putString("package", context.packageName) }
            val res = context.contentResolver.call(uri, "canShowFocus", null, extras)
            res?.getBoolean("canShowFocus", false) ?: false
        }.getOrDefault(false)

        val supportsA16 = Build.VERSION.SDK_INT >= 36
        val canPostPromoted = if (supportsA16) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                val method = NotificationManager::class.java.getMethod("canPostPromotedNotifications")
                method.invoke(nm) as? Boolean ?: false
            }.getOrDefault(false)
        } else {
            false
        }

        return HyperOsIslandCapability(
            isXiaomiDevice = isXiaomi,
            protocolVersion = protocolVersion,
            hasSuperIslandFeature = hasIslandProp || protocolVersion >= 3,
            canShowSystemFocus = canShowFocus,
            supportsAndroid16LiveUpdates = supportsA16,
            canPostPromotedUpdates = canPostPromoted
        )
    }

    /**
     * Attaches standard Android 16 (API 36) Live Updates / Promoted Ongoing Notification metadata
     * (`android.requestPromotedOngoing` + `shortCriticalText`) without using `setColorized` or
     * `RemoteViews`, so HyperOS 4 and stock Android 16 can surface a live status-bar pill chip.
     */
    private fun buildLiveUpdateNotification(
        context: Context,
        title: String,
        body: String,
        shortCriticalChipText: String,
        openPending: PendingIntent,
        timeoutMs: Long,
        hyperExtras: Bundle,
        actions: List<Pair<String, PendingIntent>>
    ): Notification {
        val mergedExtras = Bundle(hyperExtras)
        if (Build.VERSION.SDK_INT >= 36) {
            mergedExtras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
            mergedExtras.putString(EXTRA_SHORT_CRITICAL_TEXT, shortCriticalChipText.take(12))
            return runCatching {
                val nb = Notification.Builder(context, CHANNEL_AUTO_RECORD)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setAutoCancel(true)
                    .setOngoing(true)
                    .setTimeoutAfter(timeoutMs)
                    .setContentIntent(openPending)
                    .addExtras(mergedExtras)
                runCatching {
                    val m = Notification.Builder::class.java.getMethod("setShortCriticalText", String::class.java)
                    m.invoke(nb, shortCriticalChipText.take(12))
                }
                actions.forEach { (label, pi) ->
                    val icon = Icon.createWithResource(context, R.mipmap.ic_launcher)
                    nb.addAction(Notification.Action.Builder(icon, label, pi).build())
                }
                nb.build()
            }.getOrElse {
                buildCompatNotification(context, title, body, openPending, timeoutMs, mergedExtras, actions)
            }
        }
        return buildCompatNotification(context, title, body, openPending, timeoutMs, mergedExtras, actions)
    }

    private fun buildCompatNotification(
        context: Context,
        title: String,
        body: String,
        openPending: PendingIntent,
        timeoutMs: Long,
        extras: Bundle,
        actions: List<Pair<String, PendingIntent>>
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_AUTO_RECORD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addExtras(extras)
        if (timeoutMs > 0L) {
            builder.setTimeoutAfter(timeoutMs)
        }
        actions.forEach { (label, pi) ->
            builder.addAction(0, label, pi)
        }
        return builder.build()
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

        val primaryLabel = if (record.type == "REFUND") "退款冲抵" else "一键入账"
        val hyperExtras = buildHyperOsFocusExtras(
            context = context,
            title = record.merchant.take(14).ifBlank { record.sourceApp },
            subtitle = "$catName · ${record.accountHint.ifBlank { record.sourceApp }}",
            amountText = amountText,
            isPositive = record.type == "INCOME" || record.type == "REFUND",
            statusBadge = if (record.type == "REFUND") "待确认退款" else "待确认",
            primaryActionLabel = primaryLabel,
            primaryActionIntent = confirmPending,
            secondaryActionLabel = "忽略",
            secondaryActionIntent = dismissPending
        )

        val notification = buildLiveUpdateNotification(
            context = context,
            title = "$typeTitle · $amountText",
            body = "${record.merchant} · 推荐分类「$catName」· 账户：${record.accountHint.ifBlank { record.sourceApp }}",
            shortCriticalChipText = amountText,
            openPending = openPending,
            timeoutMs = 45_000L,
            hyperExtras = hyperExtras,
            actions = listOf(primaryLabel to confirmPending, "忽略" to dismissPending)
        )

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Shown immediately after zero-touch background auto-booking (or after tapping "一键入账").
     * Sends official Xiaomi HyperOS 2/3/4 Super Island Focus Notification extras + Android 16 Live Update chip.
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
            context = context,
            title = record.merchant.take(14).ifBlank { record.sourceApp },
            subtitle = "已入账 · $catName · ${record.accountHint.ifBlank { record.sourceApp }}",
            amountText = amountText,
            isPositive = record.type == "INCOME" || record.type == "REFUND",
            statusBadge = "已记账",
            primaryActionLabel = "误记撤回",
            primaryActionIntent = undoPending,
            secondaryActionLabel = null,
            secondaryActionIntent = null
        )

        val notification = buildLiveUpdateNotification(
            context = context,
            title = "已自动记账 · ${record.sourceApp} $amountText",
            body = "${record.merchant} · 分类「$catName」· 如有误判点下方一键撤回",
            shortCriticalChipText = "已记 $amountText",
            openPending = openPending,
            timeoutMs = 30_000L,
            hyperExtras = hyperExtras,
            actions = listOf("误记撤回" to undoPending)
        )

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Sends a safe, non-destructive demo notification with full HyperOS 2/3/4 Super Island extras
     * + Android 16 Live Updates promoted chip so users can immediately verify native rendering.
     */
    fun showHyperOsIslandTestNotification(context: Context) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return
        val notifId = 9981
        val openPending = buildOpenAppPendingIntent(context, notifId)
        val hyperExtras = buildHyperOsFocusExtras(
            context = context,
            title = "瑞幸咖啡 · 生椰拿铁",
            subtitle = "饮品 · 微信支付 · 演示",
            amountText = "-¥16.80",
            isPositive = false,
            statusBadge = "超级岛演示",
            primaryActionLabel = "打开光羽",
            primaryActionIntent = openPending,
            secondaryActionLabel = null,
            secondaryActionIntent = null
        )
        val notification = buildLiveUpdateNotification(
            context = context,
            title = "光羽超级岛测试 · -¥16.80",
            body = "瑞幸咖啡 · 生椰拿铁 · 饮品（仅界面演示，不写入账本）",
            shortCriticalChipText = "-¥16.80",
            openPending = openPending,
            timeoutMs = 10_000L,
            hyperExtras = hyperExtras,
            actions = emptyList()
        )
        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Pure-Kotlin official Xiaomi HyperOS 2/3/4 Focus Notification & Super Island (`miui.focus.param`)
     * JSON payload builder.
     *
     * Implements Xiaomi official `param_v2` + `param_island` schema:
     * - `tickerPic` & `picInfo.pic` bound to `miui.focus.pics` Bundle Icon (`miui.focus.pic_app`)
     * - `bigIslandArea` (left icon+text, right highlight amount+status)
     * - `smallIslandArea` (`combinePicInfo` with app icon + amount)
     * - `actions` bound to `miui.focus.actions` Bundle (`Notification.Action`)
     * - Strictly bounded < 3072 bytes per Xiaomi HyperOS Focus Notification specification.
     */
    fun buildHyperOsFocusParamJson(
        title: String,
        subtitle: String,
        amountText: String,
        isPositive: Boolean,
        statusBadge: String,
        primaryActionLabel: String? = null,
        secondaryActionLabel: String? = null
    ): String {
        val highlight = if (isPositive) "#22C55E" else "#E5C898"
        val cleanTitle = title.trim().take(14).ifBlank { "光羽记账" }
        val cleanSub = subtitle.trim().take(22)
        val cleanAmt = amountText.trim().take(14)
        val cleanBadge = statusBadge.trim().take(8)

        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("islandOrder", true)
            put("dismissIsland", false)
            put("islandTimeout", 8)
            put("highlightColor", highlight)
            put("bigIslandArea", JSONObject().apply {
                put("imageTextInfoLeft", JSONObject().apply {
                    put("type", 1)
                    put("picInfo", JSONObject().apply {
                        put("type", 1)
                        put("pic", PIC_KEY_APP_ICON)
                    })
                    put("textInfo", JSONObject().apply {
                        put("title", cleanTitle)
                        put("content", cleanSub)
                    })
                })
                put("imageTextInfoRight", JSONObject().apply {
                    put("type", 2)
                    put("textInfo", JSONObject().apply {
                        put("title", cleanAmt)
                        put("content", cleanBadge)
                        put("showHighlightColor", true)
                    })
                })
            })
            put("smallIslandArea", JSONObject().apply {
                put("combinePicInfo", JSONObject().apply {
                    put("picInfo", JSONObject().apply {
                        put("type", 1)
                        put("pic", PIC_KEY_APP_ICON)
                    })
                    put("title", cleanAmt)
                })
            })
        }

        val actionsArray = JSONArray().apply {
            if (!primaryActionLabel.isNullOrBlank()) {
                put(JSONObject().apply {
                    put("type", 2)
                    put("action", ACTION_KEY_PRIMARY)
                    put("actionTitle", primaryActionLabel.take(8))
                    put("actionBgColor", highlight)
                    put("actionTitleColor", "#101216")
                })
            }
            if (!secondaryActionLabel.isNullOrBlank()) {
                put(JSONObject().apply {
                    put("type", 2)
                    put("action", ACTION_KEY_SECONDARY)
                    put("actionTitle", secondaryActionLabel.take(8))
                    put("actionBgColor", "#2A2D36")
                    put("actionTitleColor", "#E5E7EB")
                })
            }
        }

        val paramV2 = JSONObject().apply {
            put("business", "lumaledger_auto_book")
            put("ticker", "光羽 $cleanAmt · $cleanTitle")
            put("tickerPic", PIC_KEY_APP_ICON)
            put("aodTitle", "$cleanTitle $cleanAmt")
            put("enableFloat", true)
            put("updatable", true)
            put("timeout", 3)
            put("baseInfo", JSONObject().apply {
                put("type", 2)
                put("title", "$cleanTitle  $cleanAmt")
                put("content", cleanSub)
                put("colorTitle", highlight)
                put("showDivider", false)
            })
            if (actionsArray.length() > 0) {
                put("actions", actionsArray)
            }
            put("param_island", paramIsland)
        }

        return JSONObject().apply {
            put("param_v2", paramV2)
        }.toString()
    }

    private fun buildHyperOsFocusExtras(
        context: Context,
        title: String,
        subtitle: String,
        amountText: String,
        isPositive: Boolean,
        statusBadge: String,
        primaryActionLabel: String?,
        primaryActionIntent: PendingIntent?,
        secondaryActionLabel: String?,
        secondaryActionIntent: PendingIntent?
    ): Bundle = Bundle().apply {
        val focusJson = buildHyperOsFocusParamJson(
            title = title,
            subtitle = subtitle,
            amountText = amountText,
            isPositive = isPositive,
            statusBadge = statusBadge,
            primaryActionLabel = if (primaryActionIntent != null) primaryActionLabel else null,
            secondaryActionLabel = if (secondaryActionIntent != null) secondaryActionLabel else null
        )
        if (focusJson.toByteArray(Charsets.UTF_8).size < 3072) {
            putString("miui.focus.param", focusJson)
            putString("miui.focus.ticker", "光羽 $amountText · ${title.take(10)}")
            // Official Xiaomi HyperOS 2/3 Icon resource bundle (`miui.focus.pics`)
            runCatching {
                val picsBundle = Bundle().apply {
                    putParcelable(PIC_KEY_APP_ICON, Icon.createWithResource(context, R.mipmap.ic_launcher))
                }
                putBundle("miui.focus.pics", picsBundle)
            }
            // Official Xiaomi HyperOS 2/3 Action bundle (`miui.focus.actions`)
            if (primaryActionIntent != null || secondaryActionIntent != null) {
                runCatching {
                    val actionsBundle = Bundle()
                    if (primaryActionIntent != null && !primaryActionLabel.isNullOrBlank()) {
                        val icon = Icon.createWithResource(context, R.mipmap.ic_launcher)
                        val act = Notification.Action.Builder(icon, primaryActionLabel, primaryActionIntent).build()
                        actionsBundle.putParcelable(ACTION_KEY_PRIMARY, act)
                    }
                    if (secondaryActionIntent != null && !secondaryActionLabel.isNullOrBlank()) {
                        val icon = Icon.createWithResource(context, R.mipmap.ic_launcher)
                        val act = Notification.Action.Builder(icon, secondaryActionLabel, secondaryActionIntent).build()
                        actionsBundle.putParcelable(ACTION_KEY_SECONDARY, act)
                    }
                    if (!actionsBundle.isEmpty) {
                        putBundle("miui.focus.actions", actionsBundle)
                    }
                }
            }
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
        val enabledListeners = Settings.Secure.getString(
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
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(context.packageName) &&
            enabled.contains(PaymentAccessibilityService::class.java.simpleName)
    }
}
