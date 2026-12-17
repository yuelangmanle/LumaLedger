package com.example.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.ExifInterface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix as GlMatrix
import android.os.Build
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

enum class VaultCompressionPreset(
    val label: String,
    val qualityPercent: Int,
    val subtitle: String
) {
    HIGH_QUALITY("高清轻压", 85, "保留细腻画质，温和瘦身"),
    BALANCED("均衡省空间", 72, "清晰观感与体积最优平衡"),
    COMPACT("极限瘦身", 55, "最大幅度压缩存储占用")
}

data class CompressionOutcome(
    val attachment: TransactionMediaAttachment,
    val originalBytes: Long,
    val compressedBytes: Long,
    val replacedFile: File?,
    val skippedAlreadyOptimal: Boolean = false
) {
    val savedBytes: Long
        get() = (originalBytes - compressedBytes).coerceAtLeast(0L)
}

/**
 * High-preservation adaptive compressor for Photos, Live/Motion Photos, Videos, and Audio.
 * - Uses qualityPercent (40..95) to tune max edge, JPEG quality, video bitrate, and AAC bitrate.
 * - Re-muxes Motion Photo MP4 trailers cleanly so Live playback continues working after compression.
 * - Rejects compressed outputs that do not reduce file size (`skippedAlreadyOptimal = true`).
 */
object MediaCompressionEngine {

    suspend fun compressAttachmentToTemp(
        attachment: TransactionMediaAttachment,
        sourceFile: File,
        tempDir: File,
        qualityPercent: Int
    ): Result<CompressionOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists() && sourceFile.length() > 0L) { "源文件不存在" }
            val q = qualityPercent.coerceIn(40, 95)
            val origLen = sourceFile.length()

            when (attachment.kind) {
                MediaKind.PHOTO -> compressPhoto(attachment, sourceFile, tempDir, q, origLen)
                MediaKind.MOTION_PHOTO -> compressMotionPhoto(attachment, sourceFile, tempDir, q, origLen)
                MediaKind.VIDEO -> compressVideo(attachment, sourceFile, tempDir, q, origLen)
                MediaKind.AUDIO -> compressAudio(attachment, sourceFile, tempDir, q, origLen)
            }
        }
    }

    private fun targetMaxPhotoDim(qualityPercent: Int): Int = when {
        qualityPercent >= 85 -> 2560
        qualityPercent >= 70 -> 1920
        qualityPercent >= 55 -> 1600
        else -> 1280
    }

    private fun compressPhoto(
        attachment: TransactionMediaAttachment,
        sourceFile: File,
        tempDir: File,
        qualityPercent: Int,
        origLen: Long
    ): CompressionOutcome {
        val outFile = File(tempDir, "cmp_img_${UUID.randomUUID().toString().take(6)}.jpg")
        val maxDim = targetMaxPhotoDim(qualityPercent)
        val (newW, newH) = encodeCompressedJpeg(
            jpegSourceFile = sourceFile,
            destJpegFile = outFile,
            qualityPercent = qualityPercent,
            maxDimensionPx = maxDim
        )
        if (!outFile.exists() || outFile.length() <= 0L || outFile.length() >= origLen) {
            outFile.delete()
            return CompressionOutcome(attachment, origLen, origLen, null, skippedAlreadyOptimal = true)
        }
        val probedHdr = MediaProbeHelper.probeImageFile(outFile)
        val updated = attachment.copy(
            width = if (newW > 0) newW else attachment.width,
            height = if (newH > 0) newH else attachment.height,
            hasHdrGainmap = probedHdr.hasHdrGainmap,
            hdrFormat = probedHdr.hdrFormat,
            sizeBytes = outFile.length()
        )
        return CompressionOutcome(updated, origLen, outFile.length(), outFile, skippedAlreadyOptimal = false)
    }

    private fun compressMotionPhoto(
        attachment: TransactionMediaAttachment,
        sourceFile: File,
        tempDir: File,
        qualityPercent: Int,
        origLen: Long
    ): CompressionOutcome {
        val offset = attachment.motionVideoOffsetBytes
        if (offset <= 128L || offset >= sourceFile.length()) {
            return compressPhoto(attachment, sourceFile, tempDir, qualityPercent, origLen)
        }
        val rawStill = File(tempDir, "mp_still_${UUID.randomUUID().toString().take(6)}.jpg")
        val rawVideo = File(tempDir, "mp_vid_${UUID.randomUUID().toString().take(6)}.mp4")
        val cmpStill = File(tempDir, "mp_cstill_${UUID.randomUUID().toString().take(6)}.jpg")
        val cmpVideo = File(tempDir, "mp_cvid_${UUID.randomUUID().toString().take(6)}.mp4")
        val finalMuxed = File(tempDir, "mp_mux_${UUID.randomUUID().toString().take(6)}.jpg")

        return try {
            // 1. Split raw still JPEG portion + MP4 trailer
            FileInputStream(sourceFile).use { fis ->
                FileOutputStream(rawStill).use { fos ->
                    var remaining = offset
                    val buf = ByteArray(32 * 1024)
                    while (remaining > 0L) {
                        val read = fis.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        fos.write(buf, 0, read)
                        remaining -= read
                    }
                    fos.flush()
                }
            }
            val hasVideo = MotionPhotoParser.extractVideoSegment(sourceFile, offset, rawVideo)
            val (newW, newH) = encodeCompressedJpeg(
                jpegSourceFile = rawStill,
                destJpegFile = cmpStill,
                qualityPercent = qualityPercent,
                maxDimensionPx = targetMaxPhotoDim(qualityPercent)
            )
            val stillToMux = if (cmpStill.exists() && cmpStill.length() in 1024L until rawStill.length()) cmpStill else rawStill

            val videoToMux = if (hasVideo && rawVideo.length() > 900_000L) {
                val vidOk = runCatching {
                    transcodeMp4Video(rawVideo, cmpVideo, qualityPercent)
                }.getOrDefault(false)
                if (vidOk && cmpVideo.exists() && cmpVideo.length() in 2048L until rawVideo.length()) {
                    cmpVideo
                } else {
                    rawVideo
                }
            } else {
                rawVideo
            }

            if (hasVideo && videoToMux.exists() && videoToMux.length() > 1024L) {
                val newOffset = MotionPhotoMuxer.muxJpegWithMotionVideo(stillToMux, videoToMux, finalMuxed)
                if (newOffset > 0L && finalMuxed.exists() && finalMuxed.length() < origLen) {
                    val updated = attachment.copy(
                        width = if (newW > 0) newW else attachment.width,
                        height = if (newH > 0) newH else attachment.height,
                        motionVideoOffsetBytes = newOffset,
                        sizeBytes = finalMuxed.length()
                    )
                    return CompressionOutcome(updated, origLen, finalMuxed.length(), finalMuxed, skippedAlreadyOptimal = false)
                }
            }
            finalMuxed.delete()
            CompressionOutcome(attachment, origLen, origLen, null, skippedAlreadyOptimal = true)
        } finally {
            rawStill.delete()
            rawVideo.delete()
            cmpStill.delete()
            cmpVideo.delete()
        }
    }

    private fun encodeCompressedJpeg(
        jpegSourceFile: File,
        destJpegFile: File,
        qualityPercent: Int,
        maxDimensionPx: Int
    ): Pair<Int, Int> {
        val orientation = runCatching {
            ExifInterface(jpegSourceFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        var decoded: Bitmap? = null
        try {
            decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    val src = ImageDecoder.createSource(jpegSourceFile)
                    ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                        val maxEdge = max(info.size.width, info.size.height)
                        if (maxEdge > maxDimensionPx) {
                            val scale = maxDimensionPx.toFloat() / maxEdge.toFloat()
                            decoder.setTargetSize(
                                max(1, (info.size.width * scale).roundToInt()),
                                max(1, (info.size.height * scale).roundToInt())
                            )
                        }
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }.getOrNull()
            } else null

            if (decoded == null) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(jpegSourceFile.absolutePath, bounds)
                var sample = 1
                while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDimensionPx * 2) {
                    sample *= 2
                }
                val rawBmp = BitmapFactory.decodeFile(
                    jpegSourceFile.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                ) ?: return 0 to 0

                val rotated = applyExifRotationIfNeeded(rawBmp, orientation)
                if (rotated !== rawBmp) rawBmp.recycle()

                val curMax = max(rotated.width, rotated.height)
                decoded = if (curMax > maxDimensionPx) {
                    val scale = maxDimensionPx.toFloat() / curMax.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        rotated,
                        max(1, (rotated.width * scale).roundToInt()),
                        max(1, (rotated.height * scale).roundToInt()),
                        true
                    )
                    if (scaled !== rotated) rotated.recycle()
                    scaled
                } else {
                    rotated
                }
            }

            FileOutputStream(destJpegFile).use { fos ->
                decoded.compress(Bitmap.CompressFormat.JPEG, qualityPercent, fos)
                fos.flush()
            }
            return decoded.width to decoded.height
        } finally {
            decoded?.recycle()
        }
    }

    private fun applyExifRotationIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun compressAudio(
        attachment: TransactionMediaAttachment,
        sourceFile: File,
        tempDir: File,
        qualityPercent: Int,
        origLen: Long
    ): CompressionOutcome {
        val outFile = File(tempDir, "cmp_aud_${UUID.randomUUID().toString().take(6)}.m4a")
        val targetBitrate = when {
            qualityPercent >= 85 -> 96_000
            qualityPercent >= 70 -> 64_000
            else -> 40_000
        }
        val ok = runCatching {
            transcodeAudioToAac(sourceFile, outFile, targetBitrate)
        }.getOrDefault(false)

        if (!ok || !outFile.exists() || outFile.length() <= 1024L || outFile.length() >= origLen) {
            outFile.delete()
            return CompressionOutcome(attachment, origLen, origLen, null, skippedAlreadyOptimal = true)
        }
        val probe = MediaProbeHelper.probeAudioFile(outFile)
        val updated = attachment.copy(
            durationMs = if (probe.durationMs > 0L) probe.durationMs else attachment.durationMs,
            sizeBytes = outFile.length()
        )
        return CompressionOutcome(updated, origLen, outFile.length(), outFile, skippedAlreadyOptimal = false)
    }

    private fun transcodeAudioToAac(sourceFile: File, destFile: File, targetBitrate: Int): Boolean {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            var audioTrack = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrack < 0 || inputFormat == null) return false
            val inMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val inBitrate = if (inputFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_BIT_RATE)
            } else 128_000
            if (inBitrate <= targetBitrate + 4_000 && inMime.contains("mp4a")) {
                return false
            }

            extractor.selectTrack(audioTrack)
            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtMost(44100)
            } else 44100
            val channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else 1

            decoder = MediaCodec.createDecoderByType(inMime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }
            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(destFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var decInputDone = false
            var decOutputDone = false
            var encOutputDone = false
            var encMuxerTrack = -1
            var pendingPcm: ByteArray? = null
            var pendingPts = 0L

            while (!encOutputDone) {
                if (!decInputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            decInputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decOutputDone && pendingPcm == null) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5000L)
                    if (outIdx >= 0) {
                        if (decInfo.size > 0) {
                            val outBuf = decoder.getOutputBuffer(outIdx)!!
                            outBuf.position(decInfo.offset)
                            outBuf.limit(decInfo.offset + decInfo.size)
                            val chunk = ByteArray(decInfo.size)
                            outBuf.get(chunk)
                            pendingPcm = chunk
                            pendingPts = decInfo.presentationTimeUs
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decOutputDone = true
                        }
                    }
                }

                if (pendingPcm != null || decOutputDone) {
                    val encInIdx = encoder.dequeueInputBuffer(5000L)
                    if (encInIdx >= 0) {
                        val buf = encoder.getInputBuffer(encInIdx)!!
                        buf.clear()
                        val data = pendingPcm
                        if (data != null) {
                            val count = minOf(data.size, buf.remaining())
                            buf.put(data, 0, count)
                            encoder.queueInputBuffer(encInIdx, 0, count, pendingPts, 0)
                            pendingPcm = null
                        } else if (decOutputDone) {
                            encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        }
                    }
                }

                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5000L)
                    if (encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            encMuxerTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (encOutIdx >= 0) {
                        val encoded = encoder.getOutputBuffer(encOutIdx)!!
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                            encoded.position(encInfo.offset)
                            encoded.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(encMuxerTrack, encoded, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encOutputDone = true
                            break
                        }
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun compressVideo(
        attachment: TransactionMediaAttachment,
        sourceFile: File,
        tempDir: File,
        qualityPercent: Int,
        origLen: Long
    ): CompressionOutcome {
        val outFile = File(tempDir, "cmp_vid_${UUID.randomUUID().toString().take(6)}.mp4")
        val ok = runCatching {
            transcodeMp4Video(sourceFile, outFile, qualityPercent)
        }.getOrDefault(false)

        if (!ok || !outFile.exists() || outFile.length() <= 2048L || outFile.length() >= origLen) {
            outFile.delete()
            return CompressionOutcome(attachment, origLen, origLen, null, skippedAlreadyOptimal = true)
        }
        val probe = MediaProbeHelper.probeVideoFile(outFile)
        val updated = attachment.copy(
            width = if (probe.width > 0) probe.width else attachment.width,
            height = if (probe.height > 0) probe.height else attachment.height,
            durationMs = if (probe.durationMs > 0L) probe.durationMs else attachment.durationMs,
            hasHdrGainmap = probe.hasHdrGainmap,
            hdrFormat = probe.hdrFormat,
            colorTransfer = probe.colorTransfer,
            sizeBytes = outFile.length()
        )
        return CompressionOutcome(updated, origLen, outFile.length(), outFile, skippedAlreadyOptimal = false)
    }

    private fun transcodeMp4Video(sourceFile: File, destFile: File, qualityPercent: Int): Boolean {
        val retriever = MediaMetadataRetriever()
        var rotation = 0
        var srcWidth = 0
        var srcHeight = 0
        try {
            retriever.setDataSource(sourceFile.absolutePath)
            srcWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            srcHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } finally {
            runCatching { retriever.release() }
        }
        if (srcWidth <= 0 || srcHeight <= 0) return false

        val extractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var surfaceHolder: EglSurfaceTranscoderHelper? = null

        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            var videoTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && videoTrackIdx < 0) {
                    videoTrackIdx = i
                    videoFormat = fmt
                } else if (mime.startsWith("audio/") && audioTrackIdx < 0) {
                    audioTrackIdx = i
                    audioFormat = fmt
                }
            }
            if (videoTrackIdx < 0 || videoFormat == null) return false

            val maxLongEdge = when {
                qualityPercent >= 85 -> 1920
                qualityPercent >= 70 -> 1280
                else -> 960
            }
            val longEdge = max(srcWidth, srcHeight)
            val scale = if (longEdge > maxLongEdge) maxLongEdge.toFloat() / longEdge.toFloat() else 1f
            // Hardware video encoders require even dimensions (multiple of 2 or 16)
            val outW = ((srcWidth * scale).roundToInt().coerceAtLeast(16) / 2) * 2
            val outH = ((srcHeight * scale).roundToInt().coerceAtLeast(16) / 2) * 2
            val targetBitrate = when {
                qualityPercent >= 85 -> (outW * outH * 2.2f).roundToInt().coerceIn(2_000_000, 8_000_000)
                qualityPercent >= 70 -> (outW * outH * 1.45f).roundToInt().coerceIn(1_200_000, 4_500_000)
                else -> (outW * outH * 0.95f).roundToInt().coerceIn(700_000, 2_500_000)
            }

            val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            val encInputSurface = encoder.createInputSurface()
            encoder.start()

            surfaceHolder = EglSurfaceTranscoderHelper(encInputSurface)
            surfaceHolder.makeCurrent()
            val decodeSurface = surfaceHolder.createDecoderOutputSurface()

            val inMime = videoFormat.getString(MediaFormat.KEY_MIME)!!
            decoder = MediaCodec.createDecoderByType(inMime).apply {
                configure(videoFormat, decodeSurface, null, 0)
                start()
            }
            extractor.selectTrack(videoTrackIdx)

            muxer = MediaMuxer(destFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)

            var muxVideoTrack = -1
            var muxAudioTrack = -1
            var inputDone = false
            var decodeDone = false
            var encodeDone = false
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            while (!encodeDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decodeDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5000L)
                    if (outIdx >= 0) {
                        val doRender = decInfo.size > 0
                        decoder.releaseOutputBuffer(outIdx, doRender)
                        if (doRender) {
                            surfaceHolder.awaitAndDrawFrame(decInfo.presentationTimeUs * 1000L)
                        }
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoder.signalEndOfInputStream()
                            decodeDone = true
                        }
                    }
                }

                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5000L)
                    if (encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (audioTrackIdx >= 0 && audioFormat != null) {
                                muxAudioTrack = runCatching { muxer.addTrack(audioFormat) }.getOrDefault(-1)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (encOutIdx >= 0) {
                        val outBuf = encoder.getOutputBuffer(encOutIdx)!!
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxVideoTrack, outBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encodeDone = true
                            break
                        }
                    }
                }
            }

            // Copy original audio stream losslessly if present
            if (muxerStarted && muxAudioTrack >= 0) {
                audioExtractor.setDataSource(sourceFile.absolutePath)
                audioExtractor.selectTrack(audioTrackIdx)
                val audioBuf = ByteBuffer.allocateDirect(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                while (true) {
                    val sz = audioExtractor.readSampleData(audioBuf, 0)
                    if (sz < 0) break
                    audioInfo.offset = 0
                    audioInfo.size = sz
                    audioInfo.presentationTimeUs = audioExtractor.sampleTime
                    audioInfo.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(muxAudioTrack, audioBuf, audioInfo)
                    audioExtractor.advance()
                }
            }
            muxerStarted
        } catch (_: Exception) {
            false
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { surfaceHolder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { audioExtractor.release() }
        }
    }
}

/**
 * Minimal self-contained GLES20 SurfaceTexture -> EGLSurface blitter so hardware video transcode
 * scales resolution cleanly without OEM YUV stride/color-format bugs.
 */
private class EglSurfaceTranscoderHelper(encoderInputSurface: Surface) : SurfaceTexture.OnFrameAvailableListener {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var textureId = 0
    private var program = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var outputSurface: Surface? = null
    private val frameSync = Object()
    private var frameAvailable = false

    private val vertexData: FloatBuffer = ByteBuffer.allocateDirect(4 * 20)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply {
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 0f, 0f,
                    1f, -1f, 0f, 1f, 0f,
                    -1f, 1f, 0f, 0f, 1f,
                    1f, 1f, 0f, 1f, 1f
                )
            )
            position(0)
        }
    private val stMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16).also { GlMatrix.setIdentityM(it, 0) }
    private var uMvpHandle = 0
    private var uStHandle = 0
    private var aPosHandle = 0
    private var aTexHandle = 0

    init {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE
        )
        EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0)
        eglContext = EGL14.eglCreateContext(
            eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay, configs[0], encoderInputSurface, intArrayOf(EGL14.EGL_NONE), 0
        )
        encoderInputSurface.release()
    }

    fun makeCurrent() {
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    fun createDecoderOutputSurface(): Surface {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        setupProgram()
        surfaceTexture = SurfaceTexture(textureId).apply { setOnFrameAvailableListener(this@EglSurfaceTranscoderHelper) }
        outputSurface = Surface(surfaceTexture)
        return outputSurface!!
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        synchronized(frameSync) {
            frameAvailable = true
            frameSync.notifyAll()
        }
    }

    fun awaitAndDrawFrame(ptsNanos: Long) {
        synchronized(frameSync) {
            val deadline = System.currentTimeMillis() + 2500L
            while (!frameAvailable && System.currentTimeMillis() < deadline) {
                frameSync.wait(500L)
            }
            frameAvailable = false
        }
        val st = surfaceTexture ?: return
        st.updateTexImage()
        st.getTransformMatrix(stMatrix)

        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        vertexData.position(0)
        GLES20.glVertexAttribPointer(aPosHandle, 3, GLES20.GL_FLOAT, false, 20, vertexData)
        GLES20.glEnableVertexAttribArray(aPosHandle)
        vertexData.position(3)
        GLES20.glVertexAttribPointer(aTexHandle, 2, GLES20.GL_FLOAT, false, 20, vertexData)
        GLES20.glEnableVertexAttribArray(aTexHandle)

        GLES20.glUniformMatrix4fv(uMvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uStHandle, 1, false, stMatrix, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        android.opengl.EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNanos)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun setupProgram() {
        val vs = """
            uniform mat4 uMVPMatrix;
            uniform mat4 uSTMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
              gl_Position = uMVPMatrix * aPosition;
              vTextureCoord = (uSTMatrix * aTextureCoord).xy;
            }
        """.trimIndent()
        val fs = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            void main() {
              gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
        """.trimIndent()
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vs)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vShader)
        GLES20.glAttachShader(program, fShader)
        GLES20.glLinkProgram(program)
        aPosHandle = GLES20.glGetAttribLocation(program, "aPosition")
        aTexHandle = GLES20.glGetAttribLocation(program, "aTextureCoord")
        uMvpHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix")
        uStHandle = GLES20.glGetUniformLocation(program, "uSTMatrix")
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    fun release() {
        runCatching { outputSurface?.release() }
        runCatching { surfaceTexture?.release() }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
    }
}
