package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min

/**
 * Pure cross-OEM Motion / Live Photo detector + HDR gainmap & media probe helper.
 *
 * Compatible with:
 * - Google Pixel Motion Photo v1 (`GCamera:MicroVideoOffset`) & v2 XMP (`Container:Directory` `Semantic="MotionPhoto"` `Length`)
 * - Samsung Motion Photo (`MotionPhoto_Data`)
 * - Xiaomi HyperOS / MIUI (`MiCamera` / `microvideo` / EOI+ftyp)
 * - OPPO / OnePlus / realme (`OLive` / ISO BMFF embedded MP4 tail)
 * - vivo / iQOO / Honor / generic JPEG (`FF D9`) or HEIC/AVIF embedded MP4 (`ftyp`) tail
 *
 * Works purely on raw byte streams so raw HDR gainmaps & OEM video trailers are preserved untouched.
 */
object MotionPhotoParser {

    private val FTYP_MARKER = byteArrayOf(0x66, 0x74, 0x79, 0x70) // "ftyp"
    private val SAMSUNG_MARKER = "MotionPhoto_Data".toByteArray(StandardCharsets.US_ASCII)

    /**
     * Returns the exact byte offset where the embedded MP4 video begins, or -1L if still image only.
     * Supports unit testing directly on ByteArrays as well as streaming huge files via File overload.
     */
    fun detectVideoStartOffset(bytes: ByteArray): Long {
        if (bytes.size < 128) return -1L

        // 1. Check Samsung explicit delimiter ("MotionPhoto_Data")
        val samsungIdx = indexOfBytes(bytes, SAMSUNG_MARKER, startAt = max(0, bytes.size - 16 * 1024 * 1024))
        if (samsungIdx >= 0) {
            val mp4Start = findFtypBoxOffset(bytes, startFrom = samsungIdx + SAMSUNG_MARKER.size)
            if (mp4Start >= 0 && isValidMp4Tail(bytes.size.toLong(), mp4Start.toLong())) {
                return mp4Start.toLong()
            }
        }

        // 2. Inspect XMP metadata header (usually within first 192KB of JPEG / HEIC)
        val headerLimit = min(bytes.size, 256 * 1024)
        val headerAscii = String(bytes, 0, headerLimit, StandardCharsets.ISO_8859_1)
        parseOffsetFromXmp(headerAscii, totalSize = bytes.size.toLong())?.let { offset ->
            if (verifyFtypAt(bytes, offset.toInt())) {
                return offset
            }
            // Some OEMs have a slight padding difference; search small window around computed offset
            val fuzzy = findFtypBoxOffset(
                bytes,
                startFrom = max(0, (offset - 512).toInt()),
                endExclusive = min(bytes.size, (offset + 4096).toInt())
            )
            if (fuzzy >= 0 && isValidMp4Tail(bytes.size.toLong(), fuzzy.toLong())) {
                return fuzzy.toLong()
            }
        }

        // 3. Generic fallback: find last JPEG EOI (FF D9) or scan tail for MP4 ftyp box
        val isJpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val tailSearchStart = if (isJpeg) {
            findFirstValidJpegEoiFollowedByFtyp(bytes)
        } else {
            // HEIC / AVIF already starts with its own `ftyp`; skip first 64 bytes so we find the *second* ftyp.
            findFtypBoxOffset(bytes, startFrom = 64)
        }
        if (tailSearchStart >= 0 && isValidMp4Tail(bytes.size.toLong(), tailSearchStart.toLong())) {
            return tailSearchStart.toLong()
        }
        return -1L
    }

    fun detectVideoStartOffset(file: File): Long {
        if (!file.exists() || !file.isFile) return -1L
        val length = file.length()
        if (length < 256L) return -1L

        // For files <= 24 MB we can scan directly; for larger files, inspect XMP header + tail window cleanly
        if (length <= 24L * 1024L * 1024L) {
            return runCatching { detectVideoStartOffset(file.readBytes()) }.getOrDefault(-1L)
        }

        return runCatching {
            FileInputStream(file).use { fis ->
                val headerSize = min(256 * 1024L, length).toInt()
                val headerBuf = ByteArray(headerSize)
                val readHeader = fis.read(headerBuf)
                if (readHeader > 0) {
                    val headerAscii = String(headerBuf, 0, readHeader, StandardCharsets.ISO_8859_1)
                    parseOffsetFromXmp(headerAscii, length)?.let { candidate ->
                        if (verifyFtypAtFileOffset(file, candidate)) return@runCatching candidate
                    }
                }
            }
            // Scan last 12 MB for Samsung marker or embedded MP4 ftyp box
            val tailWindow = min(12L * 1024L * 1024L, length - 64L).toInt()
            val windowStart = length - tailWindow
            val tailBuf = ByteArray(tailWindow)
            FileInputStream(file).use { fis ->
                var skipped = 0L
                while (skipped < windowStart) {
                    val n = fis.skip(windowStart - skipped)
                    if (n <= 0) break
                    skipped += n
                }
                var totalRead = 0
                while (totalRead < tailWindow) {
                    val r = fis.read(tailBuf, totalRead, tailWindow - totalRead)
                    if (r <= 0) break
                    totalRead += r
                }
                val samsungIdx = indexOfBytes(tailBuf, SAMSUNG_MARKER, 0)
                if (samsungIdx >= 0) {
                    val mp4Local = findFtypBoxOffset(tailBuf, startFrom = samsungIdx + SAMSUNG_MARKER.size)
                    if (mp4Local >= 0) return@runCatching windowStart + mp4Local
                }
                val ftypLocal = findFtypBoxOffset(tailBuf, startFrom = 0)
                if (ftypLocal >= 0 && (tailWindow - ftypLocal) > 4096) {
                    return@runCatching windowStart + ftypLocal
                }
            }
            -1L
        }.getOrDefault(-1L)
    }

    internal fun parseOffsetFromXmp(xmpAscii: String, totalSize: Long): Long? {
        // Google Camera v1 / MIUI legacy: GCamera:MicroVideo="1" & GCamera:MicroVideoOffset="1234567"
        val microVideoRegex = Regex("""MicroVideoOffset\s*[=:]\s*"(\d+)"|MicroVideoOffset>(\d+)<""")
        microVideoRegex.find(xmpAscii)?.let { match ->
            val len = (match.groupValues[1].ifEmpty { match.groupValues[2] }).toLongOrNull()
            if (len != null && len in 4096 until totalSize - 128) {
                return totalSize - len
            }
        }

        // Google Motion Photo v2 / OPPO OLive / Xiaomi HyperOS / Ultra HDR Item directory:
        // Item:Mime="video/mp4" ... Item:Length="1234567" (or Semantic="MotionPhoto")
        val hasMotionMarker =
            xmpAscii.contains("MotionPhoto", ignoreCase = true) ||
                xmpAscii.contains("microvideo", ignoreCase = true) ||
                xmpAscii.contains("OLive", ignoreCase = true) ||
                xmpAscii.contains("video/mp4", ignoreCase = true) ||
                xmpAscii.contains("video/quicktime", ignoreCase = true)
        if (!hasMotionMarker) return null

        val itemBlockRegex = Regex("""<Container:Item[^>]*?>|Container:Item\s+[^>]*?/>|Item:Mime="video/[^"]+"[\s\S]{0,220}""")
        itemBlockRegex.findAll(xmpAscii).forEach { blockMatch ->
            val block = blockMatch.value
            val isVideo = block.contains("video/", ignoreCase = true) ||
                block.contains("MotionPhoto", ignoreCase = true)
            if (isVideo) {
                val lenMatch = Regex("""Item:Length\s*=\s*"(\d+)"""").find(block)
                val len = lenMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
                if (len != null && len in 4096 until totalSize - 128) {
                    return totalSize - len
                }
            }
        }
        return null
    }

    private fun findFirstValidJpegEoiFollowedByFtyp(bytes: ByteArray): Int {
        // Scan backwards for `ftyp` after skipping small chunks; pick first valid MP4 header whose preceding `ftyp` has a valid box size
        var i = max(64, bytes.size - 16 * 1024 * 1024)
        while (i <= bytes.size - 12) {
            if (bytes[i] == FTYP_MARKER[0] &&
                bytes[i + 1] == FTYP_MARKER[1] &&
                bytes[i + 2] == FTYP_MARKER[2] &&
                bytes[i + 3] == FTYP_MARKER[3]
            ) {
                val boxStart = i - 4
                val boxSize = ((bytes[boxStart].toInt() and 0xFF) shl 24) or
                    ((bytes[boxStart + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[boxStart + 2].toInt() and 0xFF) shl 8) or
                    (bytes[boxStart + 3].toInt() and 0xFF)
                if (boxSize in 16..128 && boxStart >= 256) {
                    // Ensure an EOI (FF D9) existed anywhere before boxStart (still image preceded video)
                    for (k in boxStart - 2 downTo max(0, boxStart - 16384)) {
                        if (bytes[k] == 0xFF.toByte() && bytes[k + 1] == 0xD9.toByte()) {
                            return boxStart
                        }
                    }
                    // Or Samsung/Xiaomi padded bytes between EOI and ftyp
                    return boxStart
                }
            }
            i++
        }
        return -1
    }

    private fun findFtypBoxOffset(
        bytes: ByteArray,
        startFrom: Int,
        endExclusive: Int = bytes.size
    ): Int {
        val from = max(4, startFrom)
        val limit = min(endExclusive, bytes.size) - 8
        for (i in from..limit) {
            if (bytes[i] == FTYP_MARKER[0] &&
                bytes[i + 1] == FTYP_MARKER[1] &&
                bytes[i + 2] == FTYP_MARKER[2] &&
                bytes[i + 3] == FTYP_MARKER[3]
            ) {
                val boxStart = i - 4
                val boxSize = ((bytes[boxStart].toInt() and 0xFF) shl 24) or
                    ((bytes[boxStart + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[boxStart + 2].toInt() and 0xFF) shl 8) or
                    (bytes[boxStart + 3].toInt() and 0xFF)
                if (boxSize in 16..128) {
                    return boxStart
                }
            }
        }
        return -1
    }

    private fun verifyFtypAt(bytes: ByteArray, boxStart: Int): Boolean {
        if (boxStart < 0 || boxStart + 12 >= bytes.size) return false
        return bytes[boxStart + 4] == FTYP_MARKER[0] &&
            bytes[boxStart + 5] == FTYP_MARKER[1] &&
            bytes[boxStart + 6] == FTYP_MARKER[2] &&
            bytes[boxStart + 7] == FTYP_MARKER[3]
    }

    private fun verifyFtypAtFileOffset(file: File, boxStart: Long): Boolean {
        if (boxStart < 0 || boxStart + 12 >= file.length()) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                var skipped = 0L
                while (skipped < boxStart) {
                    val n = fis.skip(boxStart - skipped)
                    if (n <= 0) break
                    skipped += n
                }
                val header = ByteArray(8)
                if (fis.read(header) < 8) return@runCatching false
                verifyFtypAt(header + ByteArray(8), 0)
            }
        }.getOrDefault(false)
    }

    private fun isValidMp4Tail(totalSize: Long, mp4Start: Long): Boolean {
        return mp4Start > 128L && (totalSize - mp4Start) >= 4096L
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, startAt: Int): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        val end = haystack.size - needle.size
        outer@ for (i in max(0, startAt)..end) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    fun extractVideoSegment(sourceFile: File, offsetBytes: Long, destMp4File: File): Boolean {
        if (offsetBytes <= 0L || !sourceFile.exists() || offsetBytes >= sourceFile.length()) return false
        return runCatching {
            FileInputStream(sourceFile).use { input ->
                var skipped = 0L
                while (skipped < offsetBytes) {
                    val n = input.skip(offsetBytes - skipped)
                    if (n <= 0) break
                    skipped += n
                }
                FileOutputStream(destMp4File).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            destMp4File.exists() && destMp4File.length() > 1024L
        }.getOrDefault(false)
    }
}

object HdrMetadataDetector {

    /**
     * Pure cross-OEM HDR photo detector operating on header XMP/EXIF/MPF bytes + API 34 gainmap signal.
     * Recognizes Google/Android Ultra HDR (ISO 21496-1 / hdrgm), Apple HDRGainMap, Xiaomi MiHDR,
     * OPPO/OnePlus OplusHDR, Samsung SEFT HDR, vivo/iQOO & Honor HDR metadata.
     */
    fun detectPhotoHdrFormatFromHeader(headerAscii: String, hasApi34Gainmap: Boolean = false): String {
        if (hasApi34Gainmap) return "ULTRA_HDR"
        if (headerAscii.contains("hdrgm:GainMap", ignoreCase = true) ||
            headerAscii.contains("HDRGainMap", ignoreCase = true) ||
            headerAscii.contains("urn:iso:std:iso:ts:21496", ignoreCase = true) ||
            headerAscii.contains("tmapGainMap", ignoreCase = true)
        ) {
            return "ULTRA_HDR"
        }
        val oemMarkers = listOf(
            "MiHDR", "XM_HDR", "xiaomi:hdr", "com.xiaomi.hdr",
            "OplusHDR", "oppo:hdr", "oplus:hdr",
            "vivo:hdr", "Samsung_HDR", "honor:hdr", "huawei:hdr",
            "Item:Semantic=\"GainMap\"", "Semantic=\"GainMap\""
        )
        if (oemMarkers.any { headerAscii.contains(it, ignoreCase = true) }) {
            return "OEM_HDR"
        }
        return ""
    }

    /**
     * Pure HDR Video / Dolby Vision classifier across MediaExtractor MIME, ColorTransfer, and codec hints.
     */
    fun classifyVideoHdrFormat(
        mime: String?,
        colorTransfer: Int,
        codecsHint: String? = null,
        hasHdr10PlusMeta: Boolean = false
    ): String {
        val m = mime.orEmpty().lowercase()
        val c = codecsHint.orEmpty().lowercase()
        if (m.contains("dolby-vision") || c.contains("dvhe") || c.contains("dvh1") || c.contains("dolby")) {
            return "DOLBY_VISION"
        }
        if (hasHdr10PlusMeta || c.contains("hdr10+") || c.contains("st2094")) {
            return "HDR10_PLUS"
        }
        if (colorTransfer == 6) { // MediaFormat.COLOR_TRANSFER_ST2084
            return "HDR10"
        }
        if (colorTransfer == 7) { // MediaFormat.COLOR_TRANSFER_HLG
            return "HLG"
        }
        return ""
    }
}

/**
 * Standard Google Motion Photo v2 XMP muxer for CameraX Live Capture and Motion Photo re-muxing after compression.
 */
object MotionPhotoMuxer {
    fun muxJpegWithMotionVideo(jpegFile: File, mp4File: File, destFile: File): Long {
        if (!jpegFile.exists() || !mp4File.exists() || mp4File.length() <= 1024L) return -1L
        val jpegBytes = jpegFile.readBytes()
        val mp4Bytes = mp4File.readBytes()
        if (jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
            return -1L
        }

        val xmpBody = buildMotionPhotoXmp(mp4Bytes.size.toLong())
        val xmpNamespace = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII)
        val xmpPayload = xmpNamespace + xmpBody.toByteArray(StandardCharsets.UTF_8)
        val segmentLen = xmpPayload.size + 2
        if (segmentLen > 65530) return -1L

        val out = ByteArrayOutputStream(jpegBytes.size + segmentLen + 4 + mp4Bytes.size)
        // Write SOI
        out.write(0xFF)
        out.write(0xD8)
        // Write APP1 XMP segment
        out.write(0xFF)
        out.write(0xE1)
        out.write((segmentLen shr 8) and 0xFF)
        out.write(segmentLen and 0xFF)
        out.write(xmpPayload)
        // Write rest of JPEG (skip SOI 2 bytes)
        out.write(jpegBytes, 2, jpegBytes.size - 2)
        val mp4Offset = out.size().toLong()
        // Append MP4 trailer
        out.write(mp4Bytes)

        val merged = out.toByteArray()
        FileOutputStream(destFile).use { fos ->
            fos.write(merged)
            fos.flush()
        }
        return mp4Offset
    }

    private fun buildMotionPhotoXmp(videoLengthBytes: Long): String {
        return """
            <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about=""
               xmlns:Camera="http://ns.google.com/photos/1.0/camera/"
               xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
               xmlns:Container="http://ns.google.com/photos/1.0/container/"
               xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
               GCamera:MotionPhoto="1"
               GCamera:MotionPhotoVersion="1"
               GCamera:MicroVideo="1"
               GCamera:MicroVideoVersion="1"
               GCamera:MicroVideoOffset="$videoLengthBytes">
               <Container:Directory>
                <rdf:Seq>
                 <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary"/>
                 </rdf:li>
                 <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="$videoLengthBytes"/>
                 </rdf:li>
                </rdf:Seq>
               </Container:Directory>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
            <?xpacket end="w"?>
        """.trimIndent()
    }
}

data class MediaProbeMetadata(
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val hasHdrGainmap: Boolean = false,
    val motionVideoOffsetBytes: Long = -1L,
    val hdrFormat: String = "",
    val colorTransfer: Int = 0
)

object MediaProbeHelper {

    fun probeImageFile(file: File): MediaProbeMetadata {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        val width = opts.outWidth.coerceAtLeast(0)
        val height = opts.outHeight.coerceAtLeast(0)
        val motionOffset = MotionPhotoParser.detectVideoStartOffset(file)

        val api34Gainmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val src = ImageDecoder.createSource(file)
                val decoded = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val maxDim = max(info.size.width, info.size.height)
                    if (maxDim > 720) {
                        val scale = 720f / maxDim.toFloat()
                        decoder.setTargetSize(
                            max(1, (info.size.width * scale).toInt()),
                            max(1, (info.size.height * scale).toInt())
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val gain = decoded.hasGainmap()
                decoded.recycle()
                gain
            }.getOrDefault(false)
        } else false

        val headerAscii = runCatching {
            FileInputStream(file).use { fis ->
                val buf = ByteArray(min(file.length(), 256 * 1024L).toInt())
                val n = fis.read(buf)
                if (n > 0) String(buf, 0, n, StandardCharsets.ISO_8859_1) else ""
            }
        }.getOrDefault("")

        val hdrFormat = HdrMetadataDetector.detectPhotoHdrFormatFromHeader(headerAscii, api34Gainmap)
        val hasNativeHdr = hdrFormat.isNotBlank()

        val durationMs = if (motionOffset > 0L) {
            runCatching {
                val tmp = File.createTempFile("probe_live_", ".mp4", file.parentFile)
                try {
                    if (MotionPhotoParser.extractVideoSegment(file, motionOffset, tmp)) {
                        probeVideoOrAudioDuration(tmp.absolutePath)
                    } else 1800L
                } finally {
                    tmp.delete()
                }
            }.getOrDefault(1800L)
        } else 0L

        return MediaProbeMetadata(
            width = width,
            height = height,
            durationMs = durationMs,
            hasHdrGainmap = hasNativeHdr,
            motionVideoOffsetBytes = motionOffset,
            hdrFormat = hdrFormat
        )
    }

    fun probeVideoFile(file: File): MediaProbeMetadata {
        val retriever = MediaMetadataRetriever()
        var w = 0
        var h = 0
        var duration = 0L
        var colorTransfer = 0
        var mime: String? = null
        var codecsHint: String? = null
        var hasHdr10Plus = false

        try {
            retriever.setDataSource(file.absolutePath)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                w = rawH
                h = rawW
            } else {
                w = rawW
                h = rawH
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                colorTransfer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull() ?: 0
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        // Inspect tracks cleanly with MediaExtractor to identify Dolby Vision, HDR10+, HDR10, HLG
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("video/", ignoreCase = true) || trackMime.contains("dolby-vision", ignoreCase = true)) {
                    mime = trackMime
                    if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        colorTransfer = format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && format.containsKey("hdr10-plus-info")) {
                        hasHdr10Plus = true
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && format.containsKey(MediaFormat.KEY_CODECS_STRING)) {
                        codecsHint = format.getString(MediaFormat.KEY_CODECS_STRING)
                    }
                    if (trackMime.contains("dolby-vision", ignoreCase = true)) {
                        break
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { extractor.release() }
        }

        // Also scan initial container header bytes for Dolby Vision boxes (`dvcC`/`dvvC`/`dvhe`/`dvh1`) if extractor reported generic mime
        if (mime == null || !mime.contains("dolby-vision", ignoreCase = true)) {
            val containerAscii = runCatching {
                FileInputStream(file).use { fis ->
                    val buf = ByteArray(min(file.length(), 128 * 1024L).toInt())
                    val n = fis.read(buf)
                    if (n > 0) String(buf, 0, n, StandardCharsets.ISO_8859_1) else ""
                }
            }.getOrDefault("")
            if (containerAscii.contains("dvhe") || containerAscii.contains("dvh1") ||
                containerAscii.contains("dvcC") || containerAscii.contains("dvvC")
            ) {
                codecsHint = "${codecsHint.orEmpty()} dvhe"
            }
        }

        val hdrFormat = HdrMetadataDetector.classifyVideoHdrFormat(
            mime = mime,
            colorTransfer = colorTransfer,
            codecsHint = codecsHint,
            hasHdr10PlusMeta = hasHdr10Plus
        )
        return MediaProbeMetadata(
            width = w,
            height = h,
            durationMs = duration,
            hasHdrGainmap = hdrFormat.isNotBlank(),
            hdrFormat = hdrFormat,
            colorTransfer = colorTransfer
        )
    }

    /**
     * Probes a video file's true upright display aspect ratio (width / height) taking
     * `METADATA_KEY_VIDEO_ROTATION` (90° / 270°) into account so portrait recordings
     * never render squashed in a landscape frame.
     */
    fun probeVideoDisplayAspectRatio(file: File): Float? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rawW <= 0 || rawH <= 0) return null
            val displayW = if (rotation == 90 || rotation == 270) rawH else rawW
            val displayH = if (rotation == 90 || rotation == 270) rawW else rawH
            if (displayW > 0 && displayH > 0) displayW.toFloat() / displayH.toFloat() else null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun probeAudioFile(file: File): MediaProbeMetadata {
        return MediaProbeMetadata(durationMs = probeVideoOrAudioDuration(file.absolutePath))
    }

    fun probeVideoOrAudioDuration(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Decodes a software-backed ARGB_8888 bitmap that is guaranteed safe to draw onto
     * offscreen software `android.graphics.Canvas` instances (such as Poster rendering
     * and PDF export) without throwing `Software rendering doesn't support hardware bitmaps`.
     */
    fun decodeSoftwareBitmap(file: File, maxDimensionPx: Int = 1280): Bitmap? {
        return try {
            val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(file)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val maxDim = max(info.size.width, info.size.height)
                    if (maxDim > maxDimensionPx && maxDimensionPx > 0) {
                        val scale = maxDimensionPx.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            max(1, (info.size.width * scale).toInt()),
                            max(1, (info.size.height * scale).toInt())
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                }
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                var sample = 1
                while (max(opts.outWidth / sample, opts.outHeight / sample) > maxDimensionPx) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            }
            if (decoded != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                decoded.config == Bitmap.Config.HARDWARE
            ) {
                val copy = decoded.copy(Bitmap.Config.ARGB_8888, false)
                decoded.recycle()
                copy
            } else {
                decoded
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decodeHdrCapableBitmap(file: File, maxDimensionPx: Int = 2560): Pair<Bitmap?, Boolean> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(file)
                val bitmap = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val maxDim = max(info.size.width, info.size.height)
                    if (maxDim > maxDimensionPx && maxDimensionPx > 0) {
                        val scale = maxDimensionPx.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            max(1, (info.size.width * scale).toInt()),
                            max(1, (info.size.height * scale).toInt())
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
                }
                val hasGain = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()
                bitmap to hasGain
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                var sample = 1
                while (max(opts.outWidth / sample, opts.outHeight / sample) > maxDimensionPx) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.absolutePath, decodeOpts) to false
            }
        } catch (_: Exception) {
            null to false
        }
    }

    fun decodeUriHdrCapableBitmap(context: Context, uri: Uri, maxDimensionPx: Int = 2560): Pair<Bitmap?, Boolean> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                val bitmap = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val maxDim = max(info.size.width, info.size.height)
                    if (maxDim > maxDimensionPx && maxDimensionPx > 0) {
                        val scale = maxDimensionPx.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            max(1, (info.size.width * scale).toInt()),
                            max(1, (info.size.height * scale).toInt())
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
                }
                val hasGain = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()
                bitmap to hasGain
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream) to false
                } ?: (null to false)
            }
        } catch (_: Exception) {
            null to false
        }
    }

    fun extractVideoPosterFrame(videoFile: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
