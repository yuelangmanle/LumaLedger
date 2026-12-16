package com.example.auto

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import java.util.Locale

/**
 * Unified Multi-OEM Dynamic Island / Live Notification Adapter.
 *
 * Bridges mainstream Chinese Android OEM live-capsule protocols alongside
 * Xiaomi HyperOS 2/3/4 Super Island and Android 16 (API 36) Live Updates:
 * - Xiaomi / Redmi / POCO -> HyperOS 2/3/4 超级岛 (`miui.focus.param`)
 * - OPPO / OnePlus / realme -> ColorOS 14/15/16 流体云 (Fluid Cloud + Android 16 Live Updates)
 * - vivo / iQOO -> OriginOS 4/5 原子岛 / 原子通知 (`notification.superx.*`)
 * - Honor -> MagicOS 8/9 灵动胶囊 / 实况窗 (`notification.live.*` + `com.hihonor.liveview.*`)
 * - Meizu -> Flyme 10/11/AIOS 实况通知 / 灵动胶囊 (`is_live` + `flyme.notification.live.*`)
 * - Android 16+ -> Native Promoted Live Updates (`android.requestPromotedOngoing`)
 * - All devices -> Luma built-in camera-cutout-aware Liquid Glass Super Island fallback
 */
enum class OemIslandBrand(
    val displayName: String,
    val islandName: String,
    val shortChipLabel: String
) {
    XIAOMI_HYPEROS("小米 / 红米 / POCO", "澎湃超级岛", "小米超级岛"),
    OPPO_COLOROS("OPPO / 一加 / 真我", "ColorOS 流体云", "OPPO 流体云"),
    VIVO_ORIGINOS("vivo / iQOO", "OriginOS 原子岛", "vivo 原子岛"),
    HONOR_MAGICOS("荣耀", "MagicOS 灵动胶囊", "荣耀灵动胶囊"),
    MEIZU_FLYME("魅族", "Flyme 实况胶囊", "魅族实况胶囊"),
    ANDROID_16_GENERIC("Android 16", "系统实况胶囊", "Android 16 实况"),
    UNIVERSAL_OVERLAY("通用安卓", "拾光挖孔灵动岛", "通用灵动岛")
}

data class OemIslandCapability(
    val brand: OemIslandBrand,
    val romVersionHint: String,
    val supportsAndroid16LiveUpdates: Boolean,
    val canPostPromotedUpdates: Boolean,
    val hasNativeSystemProtocol: Boolean,
    val badgeLabel: String,
    val protocolSummary: String,
    val setupHint: String
)

object OemLiveIslandAdapter {

    const val OP_CREATE = 0
    const val OP_UPDATE = 1
    const val OP_END = 2

    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val EXTRA_SHORT_CRITICAL_TEXT = "android.shortCriticalText"

    /**
     * Pure-Kotlin brand detector (unit-testable with arbitrary manufacturer/brand/display strings).
     */
    fun detectBrand(
        brand: String,
        manufacturer: String,
        display: String = "",
        sdkInt: Int = 0
    ): OemIslandBrand {
        val combined = "$brand $manufacturer $display".lowercase(Locale.US)
        return when {
            listOf("xiaomi", "redmi", "poco", "blackshark", "hyperos", "miui").any { combined.contains(it) } ->
                OemIslandBrand.XIAOMI_HYPEROS
            listOf("oppo", "oneplus", "realme", "coloros", "oxygenos", "oplus").any { combined.contains(it) } ->
                OemIslandBrand.OPPO_COLOROS
            listOf("vivo", "iqoo", "originos", "funtouch").any { combined.contains(it) } ->
                OemIslandBrand.VIVO_ORIGINOS
            listOf("honor", "magicos", "hihonor").any { combined.contains(it) } ->
                OemIslandBrand.HONOR_MAGICOS
            listOf("meizu", "flyme", "xingji").any { combined.contains(it) } ->
                OemIslandBrand.MEIZU_FLYME
            sdkInt >= 36 ->
                OemIslandBrand.ANDROID_16_GENERIC
            else ->
                OemIslandBrand.UNIVERSAL_OVERLAY
        }
    }

    @SuppressLint("PrivateApi")
    fun detectCapability(context: Context): OemIslandCapability {
        val brand = detectBrand(
            brand = Build.BRAND.orEmpty(),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            display = Build.DISPLAY.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT
        )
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
        val romHint = detectRomVersionHint(brand)
        return buildCapabilityDescriptor(
            brand = brand,
            romVersionHint = romHint,
            supportsAndroid16LiveUpdates = supportsA16,
            canPostPromotedUpdates = canPostPromoted
        )
    }

    /**
     * Pure-Kotlin descriptor builder so UI previews and unit tests stay 100% consistent.
     */
    fun buildCapabilityDescriptor(
        brand: OemIslandBrand,
        romVersionHint: String = "",
        supportsAndroid16LiveUpdates: Boolean = false,
        canPostPromotedUpdates: Boolean = false
    ): OemIslandCapability {
        val romLabel = romVersionHint.ifBlank { brand.islandName }
        return when (brand) {
            OemIslandBrand.XIAOMI_HYPEROS -> OemIslandCapability(
                brand = brand,
                romVersionHint = romLabel,
                supportsAndroid16LiveUpdates = supportsAndroid16LiveUpdates,
                canPostPromotedUpdates = canPostPromotedUpdates,
                hasNativeSystemProtocol = true,
                badgeLabel = if (canPostPromotedUpdates) "澎湃超级岛 + 实况" else "澎湃超级岛适配",
                protocolSummary = "已注入小米澎湃 OS 2/3/4 焦点协议（miui.focus.param）+ Android 16 实况胶囊 + 拾光挖孔岛三轨联动。",
                setupHint = "若系统未对个人应用开放焦点白名单，拾光内置挖孔超级岛会自动无缝接管，支持一键改分类与标签。"
            )
            OemIslandBrand.OPPO_COLOROS -> OemIslandCapability(
                brand = brand,
                romVersionHint = romLabel,
                supportsAndroid16LiveUpdates = supportsAndroid16LiveUpdates,
                canPostPromotedUpdates = canPostPromotedUpdates,
                hasNativeSystemProtocol = true,
                badgeLabel = if (canPostPromotedUpdates) "ColorOS 流体云已就绪" else "ColorOS 流体云适配",
                protocolSummary = "已适配 OPPO / 一加 / 真我 ColorOS 14/15/16 流体云胶囊参数（oplus.capsule.*）与 Android 16 实时活动协议，并联动拾光挖孔岛。",
                setupHint = "请在「设置 → 通知与状态栏 → 流体云 / 实时活动」中允许文文拾光展示；未开启白名单的旧系统自动由拾光挖孔岛承接。"
            )
            OemIslandBrand.VIVO_ORIGINOS -> OemIslandCapability(
                brand = brand,
                romVersionHint = romLabel,
                supportsAndroid16LiveUpdates = supportsAndroid16LiveUpdates,
                canPostPromotedUpdates = canPostPromotedUpdates,
                hasNativeSystemProtocol = true,
                badgeLabel = "OriginOS 原子岛适配",
                protocolSummary = "已适配 vivo / iQOO OriginOS 4/5 原子岛协议（notification.superx.*）与 Android 16 实况胶囊，并联动拾光挖孔岛。",
                setupHint = "请在「设置 → 通知与状态栏 → 原子通知 / 原子岛」开启文文拾光；交互式编辑与差额校准会自动展开拾光挖孔岛。"
            )
            OemIslandBrand.HONOR_MAGICOS -> OemIslandCapability(
                brand = brand,
                romVersionHint = romLabel,
                supportsAndroid16LiveUpdates = supportsAndroid16LiveUpdates,
                canPostPromotedUpdates = canPostPromotedUpdates,
                hasNativeSystemProtocol = true,
                badgeLabel = "MagicOS 灵动胶囊适配",
                protocolSummary = "已适配荣耀 MagicOS 8/9 灵动胶囊 / 实况窗协议（notification.live.* / com.hihonor.liveview.*）与 Android 16 实况更新。",
                setupHint = "请在「设置 → 通知和状态栏 → 灵动胶囊」确认已允许文文拾光；点击或主动补记时同步展开拾光交互岛。"
            )
            OemIslandBrand.MEIZU_FLYME -> OemIslandCapability(
                brand = brand,
                romVersionHint = romLabel,
                supportsAndroid16LiveUpdates = supportsAndroid16LiveUpdates,
                canPostPromotedUpdates = canPostPromotedUpdates,
                hasNativeSystemProtocol = true,
                badgeLabel = "Flyme 实况胶囊适配",
                protocolSummary = "已适配魅族 Flyme 10/11/AIOS 实况通知协议（is_live / flyme.notification.live.* / ticker 胶囊）与 Android 16 实况更新。",
                setupHint = "请在「设置 → 通知和状态栏 → 实况通知」允许文文拾光展示实况胶囊，并保持通知权限开启。"
            )
            OemIslandBrand.ANDROID_16_GENERIC -> OemIslandCapability(
                brand = brand,
                romVersionHint = "Android 16 Live Updates",
                supportsAndroid16LiveUpdates = true,
                canPostPromotedUpdates = canPostPromotedUpdates,
                hasNativeSystemProtocol = true,
                badgeLabel = if (canPostPromotedUpdates) "Android 16 实况胶囊已放行" else "Android 16 实况适配",
                protocolSummary = "已启用 Android 16 官方实时更新（Promoted Live Updates）胶囊与拾光挖孔灵动岛双轨渲染。",
                setupHint = "可在系统通知设置中允许「实时更新」以获得状态栏常驻胶囊体验。"
            )
            OemIslandBrand.UNIVERSAL_OVERLAY -> OemIslandCapability(
                brand = brand,
                romVersionHint = romLabel,
                supportsAndroid16LiveUpdates = supportsAndroid16LiveUpdates,
                canPostPromotedUpdates = canPostPromotedUpdates,
                hasNativeSystemProtocol = false,
                badgeLabel = "拾光挖孔灵动岛就绪",
                protocolSummary = "当前系统自动启用拾光内置挖孔灵动岛 + 高优先级实时通知，支持自动记账、撤回与余额校准。",
                setupHint = "开启无障碍或悬浮通知权限后，可享受贴合摄像头挖孔的液态玻璃灵动岛交互。"
            )
        }
    }

    /**
     * Pure-Kotlin OEM extras map generator (100% JVM unit-testable without Android Bundle stubs).
     */
    fun buildOemLivePayloadMap(
        brand: OemIslandBrand,
        title: String,
        subtitle: String,
        chipText: String,
        accentColorInt: Int,
        operation: Int = OP_CREATE,
        progressPercent: Int? = null
    ): Map<String, Any> {
        val cleanTitle = title.trim().take(18).ifBlank { "文文拾光" }
        val cleanSub = subtitle.trim().take(32)
        val cleanChip = chipText.trim().take(12).ifBlank { cleanTitle.take(8) }
        val isEnding = operation == OP_END

        val map = linkedMapOf<String, Any>()
        if (!isEnding) {
            map[EXTRA_REQUEST_PROMOTED_ONGOING] = true
        }
        map[EXTRA_SHORT_CRITICAL_TEXT] = cleanChip

        when (brand) {
            OemIslandBrand.OPPO_COLOROS -> {
                map["oplus.capsule.status"] = if (isEnding) 0 else 1
                map["oplus.capsule.title"] = cleanChip
                map["oplus.capsule.content"] = cleanSub.ifBlank { cleanTitle }
                map["oplus.capsule.bgColor"] = accentColorInt
                map["oplus.capsule.textColor"] = 0xFFFFFFFF.toInt()
                map["com.oplus.notification.capsule.enabled"] = !isEnding
                map["com.oplus.notification.capsule.title"] = cleanChip
                map["com.oplus.notification.capsule.content"] = cleanTitle
                if (progressPercent != null) {
                    map["oplus.capsule.progress"] = progressPercent.coerceIn(0, 100)
                }
            }
            OemIslandBrand.VIVO_ORIGINOS -> {
                map["notification.superx.operation"] = operation.coerceIn(OP_CREATE, OP_END)
                map["notification.superx.showNotify"] = true
                map["notification.superx.template"] = 1
                map["notification.superx.scene"] = "FINANCE"
                map["notification.superx.capsule.title"] = cleanChip
                map["notification.superx.capsule.content"] = cleanTitle
                map["notification.superx.capsule.bgColor"] = accentColorInt
                map["notification.superx.card.title"] = cleanTitle
                map["notification.superx.card.content"] = cleanSub
                if (progressPercent != null) {
                    map["notification.superx.progress"] = progressPercent.coerceIn(0, 100)
                }
            }
            OemIslandBrand.HONOR_MAGICOS -> {
                map["notification.live.operation"] = operation.coerceIn(OP_CREATE, OP_END)
                map["notification.live.type"] = 1
                map["notification.live.keepNotificationAfterEnd"] = false
                map["notification.live.capsule.title"] = cleanChip
                map["notification.live.capsule.content"] = cleanTitle
                map["notification.live.capsule.bgColor"] = accentColorInt
                map["com.hihonor.liveview.capsule"] = !isEnding
                map["com.hihonor.liveview.title"] = cleanTitle
                map["com.hihonor.liveview.content"] = cleanSub
                if (progressPercent != null) {
                    map["notification.live.progress"] = progressPercent.coerceIn(0, 100)
                }
            }
            OemIslandBrand.MEIZU_FLYME -> {
                map["is_live"] = !isEnding
                map["flyme.notification.live.type"] = 1
                map["flyme.notification.live.event"] = if (isEnding) "end" else "update"
                map["notification_live_capsule_title"] = cleanChip
                map["notification_live_capsule_content"] = cleanTitle
                map["notification_live_capsule_bg_color"] = accentColorInt
                map["notification_live_capsule_content_color"] = 0xFFFFFFFF.toInt()
                if (progressPercent != null) {
                    map["flyme.notification.live.progress"] = progressPercent.coerceIn(0, 100)
                }
            }
            OemIslandBrand.XIAOMI_HYPEROS,
            OemIslandBrand.ANDROID_16_GENERIC,
            OemIslandBrand.UNIVERSAL_OVERLAY -> {
                // Xiaomi miui.focus.param is built separately by NotificationHelper.buildHyperOsFocusExtras;
                // Android 16 Promoted Live Updates extras are already populated above.
            }
        }
        return map
    }

    /**
     * Converts the pure-Kotlin OEM live payload into an Android Notification extras [Bundle],
     * also adding nested OEM capsule sub-bundles where required by OriginOS / MagicOS / ColorOS / Flyme.
     */
    fun buildOemLiveExtras(
        brand: OemIslandBrand,
        title: String,
        subtitle: String,
        chipText: String,
        accentColorHex: String = "#1D2430",
        operation: Int = OP_CREATE,
        clickIntent: PendingIntent? = null,
        progressPercent: Int? = null
    ): Bundle {
        val accentInt = runCatching { Color.parseColor(accentColorHex) }.getOrDefault(0xFF1D2430.toInt())
        val map = buildOemLivePayloadMap(
            brand = brand,
            title = title,
            subtitle = subtitle,
            chipText = chipText,
            accentColorInt = accentInt,
            operation = operation,
            progressPercent = progressPercent
        )
        return Bundle().apply {
            map.forEach { (k, v) ->
                when (v) {
                    is Boolean -> putBoolean(k, v)
                    is Int -> putInt(k, v)
                    is String -> putString(k, v)
                }
            }
            val cleanTitle = title.trim().take(18).ifBlank { "文文拾光" }
            val cleanSub = subtitle.trim().take(32)
            val cleanChip = chipText.trim().take(12).ifBlank { cleanTitle.take(8) }

            when (brand) {
                OemIslandBrand.VIVO_ORIGINOS -> {
                    if (clickIntent != null) {
                        putParcelable("notification.superx.clickResp", clickIntent)
                    }
                    putBundle("notification.superx.capsule", Bundle().apply {
                        putString("title", cleanChip)
                        putString("content", cleanTitle)
                        putInt("bgColor", accentInt)
                        putInt("textColor", Color.WHITE)
                    })
                }
                OemIslandBrand.HONOR_MAGICOS -> {
                    putBundle("notification.live.capsule", Bundle().apply {
                        putString("capsuleTitle", cleanChip)
                        putString("capsuleContent", cleanTitle)
                        putInt("capsuleBgColor", accentInt)
                        putInt("capsuleTextColor", Color.WHITE)
                    })
                }
                OemIslandBrand.OPPO_COLOROS -> {
                    putBundle("oplus_capsule", Bundle().apply {
                        putInt("status", if (operation == OP_END) 0 else 1)
                        putString("title", cleanChip)
                        putString("content", cleanSub.ifBlank { cleanTitle })
                        putInt("bgColor", accentInt)
                        putInt("textColor", Color.WHITE)
                    })
                }
                OemIslandBrand.MEIZU_FLYME -> {
                    putBundle("flyme.notification.live", Bundle().apply {
                        putBoolean("is_live", operation != OP_END)
                        putInt("type", 1)
                        putString("title", cleanChip)
                        putString("content", cleanTitle)
                        putInt("bg_color", accentInt)
                        putInt("content_color", Color.WHITE)
                    })
                }
                else -> Unit
            }
        }
    }

    @SuppressLint("PrivateApi")
    private fun getSystemProperty(key: String): String {
        return runCatching {
            val spClass = Class.forName("android.os.SystemProperties")
            val getStr = spClass.getMethod("get", String::class.java, String::class.java)
            (getStr.invoke(null, key, "") as? String).orEmpty().trim()
        }.getOrDefault("")
    }

    private fun detectRomVersionHint(brand: OemIslandBrand): String {
        return when (brand) {
            OemIslandBrand.OPPO_COLOROS -> {
                val ver = getSystemProperty("ro.build.version.oplusrom").ifBlank {
                    getSystemProperty("ro.build.version.opporom")
                }
                if (ver.isNotBlank()) "ColorOS $ver" else "ColorOS 流体云"
            }
            OemIslandBrand.VIVO_ORIGINOS -> {
                val ver = getSystemProperty("ro.vivo.os.build.display.id").ifBlank {
                    getSystemProperty("ro.vivo.os.version")
                }
                if (ver.isNotBlank()) ver else "OriginOS 原子岛"
            }
            OemIslandBrand.HONOR_MAGICOS -> {
                val ver = getSystemProperty("ro.build.version.magic")
                if (ver.isNotBlank()) "MagicOS $ver" else "MagicOS 灵动胶囊"
            }
            OemIslandBrand.MEIZU_FLYME -> {
                val ver = getSystemProperty("ro.build.display.id")
                if (ver.contains("Flyme", ignoreCase = true)) ver.take(24) else "Flyme 实况胶囊"
            }
            OemIslandBrand.XIAOMI_HYPEROS -> {
                val ver = getSystemProperty("ro.mi.os.version.name")
                if (ver.isNotBlank()) "HyperOS $ver" else "澎湃超级岛"
            }
            else -> brand.islandName
        }
    }
}
