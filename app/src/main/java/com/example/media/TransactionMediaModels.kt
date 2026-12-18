package com.example.media

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

@Immutable
enum class MediaKind {
    PHOTO,
    MOTION_PHOTO,
    VIDEO,
    AUDIO;

    companion object {
        fun fromName(raw: String?): MediaKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PHOTO
    }
}

@Immutable
data class TransactionMediaAttachment(
    val id: String,
    val kind: MediaKind,
    val displayName: String,
    val vaultFileName: String,
    val vaultUriString: String = "",
    val mimeType: String,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val hasHdrGainmap: Boolean = false,
    val motionVideoOffsetBytes: Long = -1L,
    val sizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val hdrFormat: String = "",
    val colorTransfer: Int = 0,
    val compressedBackupFileName: String = "",
    val compressedOriginalSizeBytes: Long = 0L,
    val compressedAtMs: Long = 0L,
    val backupExpiresAtMs: Long = 0L,
    val compressionQualityPct: Int = 0
) {
    val isMotionPhoto: Boolean
        get() = kind == MediaKind.MOTION_PHOTO && motionVideoOffsetBytes > 0L

    val isVideo: Boolean
        get() = kind == MediaKind.VIDEO

    val isAudio: Boolean
        get() = kind == MediaKind.AUDIO

    val isVisualMedia: Boolean
        get() = kind == MediaKind.PHOTO || kind == MediaKind.MOTION_PHOTO || kind == MediaKind.VIDEO

    val hasNativeHdr: Boolean
        get() = hasHdrGainmap || hdrFormat.isNotBlank()

    val isDolbyVision: Boolean
        get() = hdrFormat.equals("DOLBY_VISION", ignoreCase = true)

    fun hasRollbackBackup(nowMs: Long = System.currentTimeMillis()): Boolean =
        compressedBackupFileName.isNotBlank() && (backupExpiresAtMs <= 0L || nowMs < backupExpiresAtMs)

    fun isRollbackExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        compressedBackupFileName.isNotBlank() && backupExpiresAtMs > 0L && nowMs >= backupExpiresAtMs

    fun rollbackRemainingDays(nowMs: Long = System.currentTimeMillis()): Int {
        if (!hasRollbackBackup(nowMs)) return 0
        if (backupExpiresAtMs <= 0L) return 30
        val remainMs = (backupExpiresAtMs - nowMs).coerceAtLeast(1L)
        return ((remainMs + 86_399_999L) / 86_400_000L).toInt().coerceAtLeast(1)
    }

    val hdrBadgeLabel: String
        get() = when (hdrFormat.uppercase(Locale.US)) {
            "DOLBY_VISION" -> "杜比视界"
            "HDR10_PLUS" -> "HDR10+"
            "HDR10" -> "HDR10"
            "HLG" -> "HLG HDR"
            "ULTRA_HDR" -> "Ultra HDR"
            "OEM_HDR" -> "原生 HDR"
            else -> if (hasHdrGainmap) "原生 HDR" else ""
        }

    fun formattedDuration(): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        put("displayName", displayName)
        put("vaultFileName", vaultFileName)
        put("vaultUriString", vaultUriString)
        put("mimeType", mimeType)
        put("durationMs", durationMs)
        put("width", width)
        put("height", height)
        put("hasHdrGainmap", hasHdrGainmap)
        put("motionVideoOffsetBytes", motionVideoOffsetBytes)
        put("sizeBytes", sizeBytes)
        put("createdAt", createdAt)
        put("hdrFormat", hdrFormat)
        put("colorTransfer", colorTransfer)
        if (compressedBackupFileName.isNotBlank()) {
            put("compressedBackupFileName", compressedBackupFileName)
            put("compressedOriginalSizeBytes", compressedOriginalSizeBytes)
            put("compressedAtMs", compressedAtMs)
            put("backupExpiresAtMs", backupExpiresAtMs)
            put("compressionQualityPct", compressionQualityPct)
        }
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): TransactionMediaAttachment? {
            val id = obj.optString("id").trim()
            val vaultFileName = obj.optString("vaultFileName").trim()
            if (id.isEmpty() || vaultFileName.isEmpty()) return null
            return TransactionMediaAttachment(
                id = id,
                kind = MediaKind.fromName(obj.optString("kind")),
                displayName = obj.optString("displayName", vaultFileName),
                vaultFileName = vaultFileName,
                vaultUriString = obj.optString("vaultUriString", ""),
                mimeType = obj.optString("mimeType", "application/octet-stream"),
                durationMs = obj.optLong("durationMs", 0L),
                width = obj.optInt("width", 0),
                height = obj.optInt("height", 0),
                hasHdrGainmap = obj.optBoolean("hasHdrGainmap", false),
                motionVideoOffsetBytes = obj.optLong("motionVideoOffsetBytes", -1L),
                sizeBytes = obj.optLong("sizeBytes", 0L),
                createdAt = obj.optLong("createdAt", 0L),
                hdrFormat = obj.optString("hdrFormat", ""),
                colorTransfer = obj.optInt("colorTransfer", 0),
                compressedBackupFileName = obj.optString("compressedBackupFileName", ""),
                compressedOriginalSizeBytes = obj.optLong("compressedOriginalSizeBytes", 0L),
                compressedAtMs = obj.optLong("compressedAtMs", 0L),
                backupExpiresAtMs = obj.optLong("backupExpiresAtMs", 0L),
                compressionQualityPct = obj.optInt("compressionQualityPct", 0)
            )
        }
    }
}

object TransactionMediaCodec {
    fun encode(items: List<TransactionMediaAttachment>): String {
        if (items.isEmpty()) return ""
        val arr = JSONArray()
        items.forEach { arr.put(it.toJsonObject()) }
        return arr.toString()
    }

    fun decode(rawJson: String?): List<TransactionMediaAttachment> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    TransactionMediaAttachment.fromJsonObject(obj)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }
}
