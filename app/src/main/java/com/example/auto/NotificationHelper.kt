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
    val canPostPromotedUpdates: Boolean = false,
    val oemCapability: OemIslandCapability? = null
) {
    val isHyperOs4OrLater: Boolean
        get() = protocolVersion >= 4 || (isXiaomiDevice && hasSuperIslandFeature && supportsAndroid16LiveUpdates)

    val canRenderSuperIsland: Boolean
        get() = canShowSystemFocus || canPostPromotedUpdates || (oemCapability?.hasNativeSystemProtocol == true)

    val badgeLabel: String
        get() = when {
            canShowSystemFocus && isHyperOs4OrLater -> "澎湃 OS 4 超级岛已放行"
            canShowSystemFocus -> "系统超级岛已放行"
            canPostPromotedUpdates && isHyperOs4OrLater -> "OS 4 实况胶囊 + 拾光岛"
            isHyperOs4OrLater -> "澎湃 OS 4 · 拾光双轨岛"
            isXiaomiDevice -> "澎湃超级岛适配"
            oemCapability != null -> oemCapability.badgeLabel
            canPostPromotedUpdates -> "Android 16 实况胶囊就绪"
            else -> "灵动胶囊就绪"
        }

    val statusSummary: String
        get() = when {
            !isXiaomiDevice && oemCapability != null ->
                "${oemCapability.protocolSummary} ${oemCapability.setupHint}"
            !isXiaomiDevice && canPostPromotedUpdates ->
                "已启用 Android 16 实况胶囊（Live Updates）+ 拾光内置挖孔灵动岛双轨渲染"
            !isXiaomiDevice ->
                "已自动适配主流厂商实况胶囊与拾光内置挖孔灵动岛"
            canShowSystemFocus && isHyperOs4OrLater ->
                "澎湃 OS 4 超级岛已就绪（协议 v${protocolVersion.coerceAtLeast(4)} · 支持三岛并存与原生焦点卡片）"
            canShowSystemFocus && (protocolVersion >= 3 || hasSuperIslandFeature) ->
                "澎湃 OS 3 超级岛已就绪（协议 v$protocolVersion · 焦点权限已授权）"
            canShowSystemFocus && protocolVersion >= 2 ->
                "澎湃 OS 2 焦点通知已就绪（协议 v$protocolVersion · 焦点权限已授权）"
            isHyperOs4OrLater && canPostPromotedUpdates ->
                "已识别澎湃 OS 4（协议 v${protocolVersion.coerceAtLeast(3)} · 焦点协议仍需小米企业白名单；已同步启用 Android 16 实况胶囊 + 拾光内置挖孔超级岛三轨兜底）"
            isHyperOs4OrLater ->
                "已识别澎湃 OS 4 超级岛（协议 v${protocolVersion.coerceAtLeast(3)} · 小米官方焦点接口仍限制企业白名单，已自动双轨接管拾光挖孔超级岛并附带 OS 4 / Android 16 实况参数）"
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
                "文文拾光自动记账与多厂商灵动岛",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "监测到微信、支付宝、银行、电商或手势补记消费时，推送小米超级岛 / ColorOS 流体云 / OriginOS 原子岛 / 荣耀灵动胶囊 / Flyme 实况通知 / Android 16 实况胶囊"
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

        val oemCapability = OemLiveIslandAdapter.detectCapability(context)
        return HyperOsIslandCapability(
            isXiaomiDevice = isXiaomi,
            protocolVersion = protocolVersion,
            hasSuperIslandFeature = hasIslandProp || protocolVersion >= 3,
            canShowSystemFocus = canShowFocus,
            supportsAndroid16LiveUpdates = supportsA16,
            canPostPromotedUpdates = canPostPromoted,
            oemCapability = oemCapability
        )
    }

    private const val PARSING_ISLAND_NOTIF_ID = 9970
    private const val BUDGET_ALERT_ISLAND_NOTIF_ID = 9972
    private const val DEMO_ISLAND_NOTIF_ID = 9981

    /**
     * Builds a genuine Xiaomi HyperOS 2/3/4 Super Island (`miui.focus.param`) AND Android 16 (API 36)
     * Promoted Live Update (`android.requestPromotedOngoing` + `android.shortCriticalText`) notification.
     *
     * Never stacks a duplicate fake overlay on top — this IS the native system Super Island capsule.
     */
    @SuppressLint("PrivateApi")
    private fun buildLiveUpdateNotification(
        context: Context,
        title: String,
        body: String,
        shortCriticalChipText: String,
        openPending: PendingIntent,
        timeoutMs: Long,
        hyperExtras: Bundle,
        actions: List<Pair<String, PendingIntent>>,
        ongoingForIsland: Boolean = true,
        progressPercent: Int? = null,
        indeterminateProgress: Boolean = false
    ): Notification {
        val oemCap = OemLiveIslandAdapter.detectCapability(context)
        val cleanChip = shortCriticalChipText.trim().take(12)
        val oemExtras = OemLiveIslandAdapter.buildOemLiveExtras(
            brand = oemCap.brand,
            title = title,
            subtitle = body,
            chipText = cleanChip.ifBlank { title.take(10) },
            accentColorHex = when {
                progressPercent != null && progressPercent >= 95 -> "#DC2626"
                progressPercent != null && progressPercent >= 80 -> "#D97706"
                shortCriticalChipText.startsWith("+") -> "#15803D"
                else -> "#1E293B"
            },
            operation = OemLiveIslandAdapter.OP_CREATE,
            clickIntent = openPending,
            progressPercent = progressPercent
        )

        val mergedExtras = Bundle().apply {
            if (!oemExtras.isEmpty) {
                putAll(oemExtras)
            }
            if (!hyperExtras.isEmpty) {
                putAll(hyperExtras)
            }
            if (ongoingForIsland) {
                putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
            }
            if (cleanChip.isNotEmpty()) {
                putString(EXTRA_SHORT_CRITICAL_TEXT, cleanChip)
            }
        }

        // Native Notification.Builder path on Android 8+ so API 36 promoted live-update setters,
        // Xiaomi HyperOS Bundle Parcelables, and OPPO/vivo/Honor/Meizu live capsule extras pass through cleanly.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return runCatching {
                val nb = Notification.Builder(context, CHANNEL_AUTO_RECORD)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setTicker(if (cleanChip.isNotBlank()) "文文拾光 $cleanChip" else title)
                    .setStyle(Notification.BigTextStyle().bigText(body))
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setOngoing(ongoingForIsland)
                    .setCategory(Notification.CATEGORY_STATUS)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setContentIntent(openPending)
                    .addExtras(mergedExtras)

                if (timeoutMs > 0L) {
                    nb.setTimeoutAfter(timeoutMs)
                }
                if (indeterminateProgress) {
                    nb.setProgress(100, 0, true)
                } else if (progressPercent != null) {
                    nb.setProgress(100, progressPercent.coerceIn(0, 100), false)
                }

                // Android 16 (API 36) official Promoted Ongoing Live Update setters via safe reflection
                if (Build.VERSION.SDK_INT >= 36) {
                    if (ongoingForIsland) {
                        runCatching {
                            Notification.Builder::class.java
                                .getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                                .invoke(nb, true)
                        }
                    }
                    val cleanChip = shortCriticalChipText.trim().take(12)
                    if (cleanChip.isNotEmpty()) {
                        runCatching {
                            Notification.Builder::class.java
                                .getMethod("setShortCriticalText", CharSequence::class.java)
                                .invoke(nb, cleanChip)
                        }
                    }
                }

                actions.forEach { (label, pi) ->
                    val icon = Icon.createWithResource(context, R.mipmap.ic_launcher)
                    nb.addAction(Notification.Action.Builder(icon, label, pi).build())
                }
                nb.build()
            }.getOrElse {
                buildCompatNotification(
                    context = context,
                    title = title,
                    body = body,
                    openPending = openPending,
                    timeoutMs = timeoutMs,
                    extras = mergedExtras,
                    actions = actions,
                    ongoingForIsland = ongoingForIsland,
                    progressPercent = progressPercent,
                    indeterminateProgress = indeterminateProgress
                )
            }
        }

        return buildCompatNotification(
            context = context,
            title = title,
            body = body,
            openPending = openPending,
            timeoutMs = timeoutMs,
            extras = mergedExtras,
            actions = actions,
            ongoingForIsland = ongoingForIsland,
            progressPercent = progressPercent,
            indeterminateProgress = indeterminateProgress
        )
    }

    private fun buildCompatNotification(
        context: Context,
        title: String,
        body: String,
        openPending: PendingIntent,
        timeoutMs: Long,
        extras: Bundle,
        actions: List<Pair<String, PendingIntent>>,
        ongoingForIsland: Boolean = false,
        progressPercent: Int? = null,
        indeterminateProgress: Boolean = false
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_AUTO_RECORD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoingForIsland)
            .setContentIntent(openPending)
        if (indeterminateProgress) {
            builder.setProgress(100, 0, true)
        } else if (progressPercent != null) {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), false)
        }
        if (!extras.isEmpty) {
            builder.addExtras(extras)
        }
        if (timeoutMs > 0L) {
            builder.setTimeoutAfter(timeoutMs)
        }
        actions.forEach { (label, pi) ->
            builder.addAction(0, label, pi)
        }
        return builder.build()
    }

    /**
     * Shows a live Xiaomi HyperOS Super Island / Android 16 Live Update while OCR / AI parses a payment screen.
     */
    fun showParsingProgressIsland(
        context: Context,
        title: String = "正在识别当前账单",
        subtitle: String = "光羽离线引擎分析商户与实付金额…"
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return
        val openPending = buildOpenAppPendingIntent(context, PARSING_ISLAND_NOTIF_ID)
        val hyperExtras = buildHyperOsFocusExtras(
            context = context,
            title = title,
            subtitle = subtitle,
            amountText = "识别中…",
            isPositive = false,
            statusBadge = "解析中",
            primaryActionLabel = null,
            primaryActionIntent = null,
            secondaryActionLabel = null,
            secondaryActionIntent = null,
            progressPercent = 45,
            islandTimeoutSec = 10
        )
        val notification = buildLiveUpdateNotification(
            context = context,
            title = title,
            body = subtitle,
            shortCriticalChipText = "识别中",
            openPending = openPending,
            timeoutMs = 10_000L,
            hyperExtras = hyperExtras,
            actions = emptyList(),
            ongoingForIsland = true,
            indeterminateProgress = true
        )
        try {
            NotificationManagerCompat.from(context).notify(PARSING_ISLAND_NOTIF_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun dismissParsingProgressIsland(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(PARSING_ISLAND_NOTIF_ID)
        }
    }

    fun showConfirmationNotification(context: Context, record: PendingAutoRecordEntity) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return

        val notifId = (record.id.toInt() and 0x7FFF) + 4000
        val isPos = record.type == "INCOME" || record.type == "REFUND"
        val sign = if (isPos) "+" else "-"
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
        val subLine = "$catName · ${record.accountHint.ifBlank { record.sourceApp }}"
        val hyperExtras = buildHyperOsFocusExtras(
            context = context,
            title = record.merchant.ifBlank { typeTitle },
            subtitle = subLine,
            amountText = amountText,
            isPositive = isPos,
            statusBadge = if (record.type == "REFUND") "待冲抵" else "待入账",
            primaryActionLabel = primaryLabel,
            primaryActionIntent = confirmPending,
            secondaryActionLabel = "忽略",
            secondaryActionIntent = dismissPending,
            islandTimeoutSec = 15
        )
        val notification = buildLiveUpdateNotification(
            context = context,
            title = "$typeTitle · $amountText",
            body = "${record.merchant} · 推荐分类「$catName」· 账户：${record.accountHint.ifBlank { record.sourceApp }}",
            shortCriticalChipText = amountText,
            openPending = openPending,
            timeoutMs = 45_000L,
            hyperExtras = hyperExtras,
            actions = listOf(primaryLabel to confirmPending, "忽略" to dismissPending),
            ongoingForIsland = true
        )

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Genuine Xiaomi HyperOS 3/4 Super Island & Android 16 Live Update for instant auto-booked bills
     * with 1-tap Undo directly inside the system Super Island card.
     */
    fun showAutoBookedWithUndoNotification(
        context: Context,
        record: PendingAutoRecordEntity,
        txId: Long,
        budgetHint: String = "",
        budgetRatio: Float = 0f
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return

        val notifId = (txId.toInt() and 0x7FFF) + 9000
        val isPos = record.type == "INCOME" || record.type == "REFUND"
        val sign = if (isPos) "+" else "-"
        val amountText = "$sign¥${String.format(Locale.US, "%.2f", record.amount)}"
        val catName = FinanceCatalog.findCategory(record.categoryId).name
        val accountLabel = record.accountHint.ifBlank { record.sourceApp }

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

        val islandSub = if (budgetHint.isNotBlank()) {
            "$catName · $budgetHint"
        } else {
            "$catName · $accountLabel"
        }
        val progressPct = if (budgetRatio >= 0.80f) (budgetRatio * 100f).toInt().coerceIn(80, 100) else null
        val hyperExtras = buildHyperOsFocusExtras(
            context = context,
            title = record.merchant.ifBlank { record.sourceApp },
            subtitle = islandSub,
            amountText = amountText,
            isPositive = isPos,
            statusBadge = if (record.type == "REFUND") "已冲抵" else "已自动记账",
            primaryActionLabel = "误记撤回",
            primaryActionIntent = undoPending,
            secondaryActionLabel = null,
            secondaryActionIntent = null,
            progressPercent = progressPct,
            islandTimeoutSec = 10
        )

        val bodyText = buildString {
            append("${record.merchant} · 分类「$catName」· $accountLabel")
            if (budgetHint.isNotBlank()) append(" · $budgetHint")
        }

        val notification = buildLiveUpdateNotification(
            context = context,
            title = "已自动记账 · $amountText",
            body = bodyText,
            shortCriticalChipText = amountText,
            openPending = openPending,
            timeoutMs = 15_000L,
            hyperExtras = hyperExtras,
            actions = listOf("误记撤回" to undoPending),
            ongoingForIsland = true,
            progressPercent = progressPct
        )

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Genuine Xiaomi HyperOS 3/4 Super Island & Android 16 Live Update for Monthly Budget Warning (>=80% / >=100%).
     */
    fun showBudgetAlertSuperIsland(
        context: Context,
        title: String,
        detail: String,
        ratio: Float
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return
        val pct = (ratio * 100f).toInt().coerceIn(0, 100)
        val openPending = buildOpenAppPendingIntent(context, BUDGET_ALERT_ISLAND_NOTIF_ID)
        val hyperExtras = buildHyperOsFocusExtras(
            context = context,
            title = title.take(14),
            subtitle = detail.take(22),
            amountText = "${(ratio * 100f).toInt()}%",
            isPositive = false,
            statusBadge = if (ratio >= 1f) "预算超支" else "预算预警",
            primaryActionLabel = null,
            primaryActionIntent = null,
            secondaryActionLabel = null,
            secondaryActionIntent = null,
            progressPercent = pct,
            islandTimeoutSec = 10
        )
        val notification = buildLiveUpdateNotification(
            context = context,
            title = title,
            body = detail,
            shortCriticalChipText = "预算${(ratio * 100f).toInt()}%",
            openPending = openPending,
            timeoutMs = 12_000L,
            hyperExtras = hyperExtras,
            actions = emptyList(),
            ongoingForIsland = true,
            progressPercent = pct
        )
        try {
            NotificationManagerCompat.from(context).notify(BUDGET_ALERT_ISLAND_NOTIF_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Multi-scenario REAL Xiaomi HyperOS 3/4 Super Island + Android 16 Live Update preview.
     * Works with Notification permission alone (no Accessibility overlay stacking!).
     * - 0: 自动记账成功超级岛（含一键撤回）
     * - 1: 跨端电商+银行卡校准超级岛（先展示识别进度，1.1 秒无缝更新为结果岛）
     * - 2: 退款冲抵原单超级岛
     * - 3: 月度预算 86% 进度条预警超级岛
     */
    fun showRealSuperIslandScenarioDemo(context: Context, scenario: Int = 0): Boolean {
        ensureChannel(context)
        if (!canPostNotifications(context)) return false
        val openPending = buildOpenAppPendingIntent(context, DEMO_ISLAND_NOTIF_ID)

        val (title, subtitle, amountText, isPos, badge, progressPct, chipText) = when (scenario) {
            1 -> DemoIslandPayload(
                title = "索尼 WH-1000XM5",
                subtitle = "拼多多→招商储蓄卡 · 数码",
                amountText = "-¥1899.00",
                isPos = false,
                badge = "跨端校准",
                progressPct = null,
                chipText = "-¥1899"
            )
            2 -> DemoIslandPayload(
                title = "运动跑鞋退货退款",
                subtitle = "已冲抵原单 · 微信收款",
                amountText = "+¥168.00",
                isPos = true,
                badge = "退款冲抵",
                progressPct = null,
                chipText = "+¥168"
            )
            3 -> DemoIslandPayload(
                title = "月度预算已用 86%",
                subtitle = "本月已花 ¥2,580 · 剩余 ¥420",
                amountText = "86%",
                isPos = false,
                badge = "预算预警",
                progressPct = 86,
                chipText = "预算86%"
            )
            else -> DemoIslandPayload(
                title = "瑞幸咖啡 · 生椰拿铁",
                subtitle = "咖啡奶茶 · 微信支付",
                amountText = "-¥16.80",
                isPos = false,
                badge = "已自动记账",
                progressPct = null,
                chipText = "-¥16.80"
            )
        }

        val hyperExtras = buildHyperOsFocusExtras(
            context = context,
            title = title,
            subtitle = subtitle,
            amountText = amountText,
            isPositive = isPos,
            statusBadge = badge,
            primaryActionLabel = null,
            primaryActionIntent = null,
            secondaryActionLabel = null,
            secondaryActionIntent = null,
            progressPercent = progressPct,
            islandTimeoutSec = 10
        )

        val notification = buildLiveUpdateNotification(
            context = context,
            title = "$title · $amountText",
            body = "$subtitle（演示体验，不会写入真实账本）",
            shortCriticalChipText = chipText,
            openPending = openPending,
            timeoutMs = 10_000L,
            hyperExtras = hyperExtras,
            actions = emptyList(),
            ongoingForIsland = true,
            progressPercent = progressPct
        )
        return runCatching {
            NotificationManagerCompat.from(context).notify(DEMO_ISLAND_NOTIF_ID, notification)
            true
        }.getOrDefault(false)
    }

    private data class DemoIslandPayload(
        val title: String,
        val subtitle: String,
        val amountText: String,
        val isPos: Boolean,
        val badge: String,
        val progressPct: Int?,
        val chipText: String
    )

    fun showHyperOsIslandTestNotification(context: Context) {
        showRealSuperIslandScenarioDemo(context, scenario = 0)
    }

    /**
     * Pure-Kotlin official Xiaomi HyperOS 2/3/4 Focus Notification & Super Island (`miui.focus.param`)
     * JSON payload builder.
     *
     * Implements Xiaomi official `param_v2` + `param_island` schema:
     * - `tickerPic` & `picInfo.pic` bound to `miui.focus.pics` Bundle Icon (`miui.focus.pic_app`)
     * - `bigIslandArea` (left icon+text, right highlight amount+status)
     * - `smallIslandArea` (`combinePicInfo` with app icon + amount)
     * - Optional `progressInfo` for budget threshold & live parsing progress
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
        secondaryActionLabel: String? = null,
        progressPercent: Int? = null,
        islandTimeoutSec: Int = 8
    ): String {
        val highlight = when {
            progressPercent != null && progressPercent >= 95 -> "#EF4444"
            progressPercent != null && progressPercent >= 80 -> "#F59E0B"
            isPositive -> "#22C55E"
            else -> "#E5C898"
        }
        val cleanTitle = title.trim().take(14).ifBlank { "文文拾光" }
        val cleanSub = subtitle.trim().take(22)
        val cleanAmt = amountText.trim().take(14)
        val cleanBadge = statusBadge.trim().take(8)

        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("islandOrder", true)
            put("dismissIsland", false)
            put("islandTimeout", islandTimeoutSec.coerceIn(4, 30))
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
            if (progressPercent != null) {
                put("progressInfo", JSONObject().apply {
                    put("progress", progressPercent.coerceIn(0, 100))
                    put("colorProgress", highlight)
                    put("isCCW", false)
                })
            }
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
        secondaryActionIntent: PendingIntent?,
        progressPercent: Int? = null,
        islandTimeoutSec: Int = 8
    ): Bundle = Bundle().apply {
        val focusJson = buildHyperOsFocusParamJson(
            title = title,
            subtitle = subtitle,
            amountText = amountText,
            isPositive = isPositive,
            statusBadge = statusBadge,
            primaryActionLabel = if (primaryActionIntent != null) primaryActionLabel else null,
            secondaryActionLabel = if (secondaryActionIntent != null) secondaryActionLabel else null,
            progressPercent = progressPercent,
            islandTimeoutSec = islandTimeoutSec
        )
        if (focusJson.toByteArray(Charsets.UTF_8).size < 3072) {
            putString("miui.focus.param", focusJson)
            putString("miui.focus.ticker", "光羽 $amountText · ${title.take(10)}")
            // Official Xiaomi HyperOS 2/3/4 Icon resource bundle (`miui.focus.pics`)
            runCatching {
                val picsBundle = Bundle().apply {
                    putParcelable(PIC_KEY_APP_ICON, Icon.createWithResource(context, R.mipmap.ic_launcher))
                }
                putBundle("miui.focus.pics", picsBundle)
            }
            // Official Xiaomi HyperOS 2/3/4 Action bundle (`miui.focus.actions`)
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
