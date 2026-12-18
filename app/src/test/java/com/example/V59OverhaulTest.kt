package com.example

import com.example.data.TransactionEntity
import com.example.domain.BillingCycleEngine
import com.example.domain.HabitAnalyticsEngine
import com.example.domain.TrendTimeScale
import com.example.media.CameraOpticsMath
import com.example.media.MediaKind
import com.example.media.TransactionMediaAttachment
import com.example.media.TransactionMediaCodec
import com.example.sync.SyncDiffEngine
import com.example.sync.SyncFingerprint
import com.example.sync.SyncFramedChannel
import com.example.sync.SyncMediaFileDescriptor
import com.example.sync.SyncMemoryConflictResolver
import com.example.sync.SyncPayloadCodec
import com.example.sync.SyncScopeOptions
import com.example.sync.SyncSnapshotPayload
import com.example.sync.SyncTxDto
import com.example.ui.components.LumaMarkdownParser
import com.example.ui.components.MarkdownBlock
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.Calendar
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Comprehensive regression suite for v5.9.0:
 * 1. Multi-scale Trend Line Chart (Day / Month / Year + category filtering)
 * 2. Pro Camera Optics Math (real sensor focal length, dynamic optical presets, log wheel, video FPS)
 * 3. Media Vault Reversible Compression Cooling-Off & Rollback Metadata Codec
 * 4. Dual-Phone P2P Protocol v3 Media Sync, Send/Receive Toggles, Latest-Wins Conflict Resolution,
 *    Path Traversal Sanitization & AES-256-GCM Encrypted Media Streaming
 * 5. AI Advisor Markdown Parser LRU Caching & Streaming Safety
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V59OverhaulTest {

    private fun tsFor(year: Int, month1Based: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month1Based - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun makeExpense(
        id: Long,
        categoryId: String,
        amount: Double,
        timestamp: Long
    ): TransactionEntity = TransactionEntity(
        id = id,
        ledgerId = 1L,
        accountId = 1L,
        type = "EXPENSE",
        amountCny = amount,
        originalAmount = amount,
        currencyCode = "CNY",
        categoryId = categoryId,
        note = "tx_$id",
        timestamp = timestamp
    )

    private fun makeSyncTx(
        amount: Double = 68.5,
        timestamp: Long = 1_770_000_000_000L,
        note: String = "拉面晚餐",
        journalBody: String = "",
        mediaAttachmentsJson: String = "",
        memoryUpdatedAt: Long = 0L
    ): SyncTxDto {
        val hash = SyncFingerprint.exactTxHash(
            type = "EXPENSE",
            amountCny = amount,
            currencyCode = "CNY",
            timestampMs = timestamp,
            categoryId = "food",
            accountName = "微信钱包",
            targetAccountName = "",
            note = note
        )
        return SyncTxDto(
            syncHash = hash,
            ledgerName = "日常账本",
            accountName = "微信钱包",
            targetAccountName = "",
            type = "EXPENSE",
            amountCny = amount,
            originalAmount = amount,
            currencyCode = "CNY",
            exchangeRate = 1.0,
            categoryId = "food",
            note = note,
            timestamp = timestamp,
            entrySource = "MANUAL",
            reimburseStatus = "NONE",
            splitAmount = 0.0,
            tagsCsv = "",
            refundTargetHash = "",
            refundedAmountCny = 0.0,
            journalBody = journalBody,
            mediaAttachmentsJson = mediaAttachmentsJson,
            memoryUpdatedAt = memoryUpdatedAt
        )
    }

    @Test
    fun multiScaleTimeTrend_computesDayMonthAndYearBucketsWithCategoryFilter() {
        val t2024 = tsFor(2024, 6, 10)
        val t2025 = tsFor(2025, 11, 8)
        val t2026Jan = tsFor(2026, 1, 14)
        val t2026Mar5 = tsFor(2026, 3, 5)
        val t2026Mar20 = tsFor(2026, 3, 20)

        val allTxs = listOf(
            makeExpense(1L, "food", 120.0, t2024),
            makeExpense(2L, "food", 240.0, t2025),
            makeExpense(3L, "food", 55.0, t2026Jan),
            makeExpense(4L, "food", 40.0, t2026Mar5),
            makeExpense(5L, "food", 60.0, t2026Mar20),
            makeExpense(6L, "transport", 300.0, t2026Mar20)
        )
        val marchCycle = BillingCycleEngine.cycleFor(2026, 3, paydayStartDay = 1)
        val marchTxs = allTxs.filter { it.timestamp in marchCycle.startMillis..marchCycle.endMillis }

        // 1. DAY scale (March 2026 -> 31 days) filtered to food
        val daySeries = HabitAnalyticsEngine.computeMultiScaleTimeTrend(
            allLedgerTxs = allTxs,
            periodTxs = marchTxs,
            targetType = "EXPENSE",
            scale = TrendTimeScale.DAY,
            cycle = marchCycle,
            selectedYear = 2026,
            categoryIdFilter = "food"
        )
        assertEquals(31, daySeries.size)
        assertEquals(40.0, daySeries[4].amount, 0.01)
        assertEquals(60.0, daySeries[19].amount, 0.01)

        // 2. MONTH scale (all 12 months of 2026) filtered to food
        val monthSeries = HabitAnalyticsEngine.computeMultiScaleTimeTrend(
            allLedgerTxs = allTxs,
            periodTxs = marchTxs,
            targetType = "EXPENSE",
            scale = TrendTimeScale.MONTH,
            cycle = marchCycle,
            selectedYear = 2026,
            categoryIdFilter = "food"
        )
        assertEquals(12, monthSeries.size)
        assertEquals("1月", monthSeries[0].axisLabel)
        assertEquals(55.0, monthSeries[0].amount, 0.01)
        assertEquals(100.0, monthSeries[2].amount, 0.01)
        assertEquals(0.0, monthSeries[5].amount, 0.01)

        // 3. YEAR scale (2024, 2025, 2026) filtered to food
        val yearSeries = HabitAnalyticsEngine.computeMultiScaleTimeTrend(
            allLedgerTxs = allTxs,
            periodTxs = marchTxs,
            targetType = "EXPENSE",
            scale = TrendTimeScale.YEAR,
            cycle = marchCycle,
            selectedYear = 2026,
            categoryIdFilter = "food"
        )
        assertTrue("Year scale must span 2024..2026", yearSeries.size >= 3)
        val byKey = yearSeries.associateBy { it.key }
        assertEquals(120.0, byKey["2024"]?.amount ?: -1.0, 0.01)
        assertEquals(240.0, byKey["2025"]?.amount ?: -1.0, 0.01)
        assertEquals(155.0, byKey["2026"]?.amount ?: -1.0, 0.01)
    }

    @Test
    fun cameraOpticsMath_derivesRealPresetsLogWheelRoundTripAndVideoFps() {
        // Sensor 6.4mm focal length on 9.6mm wide sensor -> 24mm 35mm-eq
        val baseEq = CameraOpticsMath.computeBaseEquivalentFocalLengthMm(6.4f, 9.6f)
        assertEquals(24.0f, baseEq, 0.2f)
        assertEquals(48, CameraOpticsMath.computeEquivalentMm(2.0f, baseEq))
        assertEquals(14, CameraOpticsMath.computeEquivalentMm(0.6f, baseEq))

        // Device WITHOUT ultra-wide (minZoom = 1.0, maxZoom = 4.0) must NOT fabricate 0.6x
        val noUltraWide = CameraOpticsMath.deriveOpticalPresets(1.0f, 4.0f)
        assertFalse(noUltraWide.any { it < 1.0f })
        assertEquals(listOf(1.0f, 2.0f, 3.0f), noUltraWide)

        // Flagship phone with 0.5x..10x
        val flagship = CameraOpticsMath.deriveOpticalPresets(0.5f, 10.0f)
        assertEquals(listOf(0.5f, 1.0f, 2.0f, 3.0f, 5.0f), flagship)

        // Logarithmic wheel fraction round-trip precision
        val testZooms = listOf(0.5f, 0.8f, 1.0f, 2.0f, 3.7f, 8.5f, 10.0f)
        for (z in testZooms) {
            val frac = CameraOpticsMath.zoomToWheelFraction(z, 0.5f, 10.0f)
            val back = CameraOpticsMath.wheelFractionToZoom(frac, 0.5f, 10.0f)
            assertEquals("Round-trip zoom $z", z, back, 0.01f)
        }

        // Video FPS extraction from Camera2 ranges
        val fps = CameraOpticsMath.extractSupportedVideoFps(
            listOf(15 to 30, 24 to 24, 30 to 30, 60 to 60)
        )
        assertEquals(listOf(24, 30, 60), fps)
        assertEquals(listOf(30), CameraOpticsMath.extractSupportedVideoFps(emptyList()))

        assertEquals("2x", CameraOpticsMath.formatZoomLabel(2.01f))
        assertEquals("0.6x", CameraOpticsMath.formatZoomLabel(0.6f))
    }

    @Test
    fun mediaAttachmentRollbackCoolingOff_roundTripsCodecAndTracksExpiry() {
        val now = 1_770_000_000_000L
        val fifteenDaysMs = 15L * 86_400_000L
        val att = TransactionMediaAttachment(
            id = "att_01",
            kind = MediaKind.PHOTO,
            displayName = "ramen.jpg",
            vaultFileName = "media_ramen.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 420_000L,
            compressedBackupFileName = "backup_media_ramen.jpg",
            compressedOriginalSizeBytes = 3_200_000L,
            compressedAtMs = now,
            backupExpiresAtMs = now + fifteenDaysMs,
            compressionQualityPct = 78
        )

        assertTrue(att.hasRollbackBackup(now))
        assertFalse(att.isRollbackExpired(now))
        assertEquals(15, att.rollbackRemainingDays(now))

        val after16Days = now + 16L * 86_400_000L
        assertFalse(att.hasRollbackBackup(after16Days))
        assertTrue(att.isRollbackExpired(after16Days))
        assertEquals(0, att.rollbackRemainingDays(after16Days))

        val encoded = TransactionMediaCodec.encode(listOf(att))
        val decoded = TransactionMediaCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals("backup_media_ramen.jpg", decoded[0].compressedBackupFileName)
        assertEquals(3_200_000L, decoded[0].compressedOriginalSizeBytes)
        assertEquals(78, decoded[0].compressionQualityPct)
        assertEquals(now + fifteenDaysMs, decoded[0].backupExpiresAtMs)

        // Portable wire sanitization must strip device-local SAF URI & rollback backup metadata
        val portable = TransactionMediaCodec.decode(SyncFingerprint.portableMediaJson(encoded))
        assertEquals(1, portable.size)
        assertEquals("", portable[0].vaultUriString)
        assertEquals("", portable[0].compressedBackupFileName)
        assertEquals(0L, portable[0].backupExpiresAtMs)
    }

    @Test
    fun syncLatestWinsConflictResolver_andProtocolV3PayloadAndEncryptedMediaStream() {
        val photoA = TransactionMediaAttachment(
            id = "p1",
            kind = MediaKind.PHOTO,
            displayName = "dinner.jpg",
            vaultFileName = "media_dinner.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 1024L
        )
        val photoB = TransactionMediaAttachment(
            id = "p2",
            kind = MediaKind.AUDIO,
            displayName = "voice.m4a",
            vaultFileName = "media_voice.m4a",
            mimeType = "audio/mp4",
            sizeBytes = 2048L
        )
        val mediaJsonA = TransactionMediaCodec.encode(listOf(photoA))
        val mediaJsonAB = TransactionMediaCodec.encode(listOf(photoA, photoB))

        // 1. Latest-Wins conflict resolution
        val localOld = makeSyncTx(
            journalBody = "第一版随笔",
            mediaAttachmentsJson = mediaJsonA,
            memoryUpdatedAt = 1_770_000_100_000L
        )
        val remoteNew = makeSyncTx(
            journalBody = "修改后的最新随笔",
            mediaAttachmentsJson = mediaJsonAB,
            memoryUpdatedAt = 1_770_000_200_000L
        )
        assertTrue(SyncMemoryConflictResolver.shouldRemoteWin(localOld, remoteNew, remoteIncludedMedia = true))
        assertFalse(SyncMemoryConflictResolver.shouldRemoteWin(remoteNew, localOld, remoteIncludedMedia = true))

        // Sender disabling media sync must NOT trigger a media-only diff that wipes local media
        val remoteNoMedia = makeSyncTx(
            journalBody = "第一版随笔",
            mediaAttachmentsJson = "",
            memoryUpdatedAt = 1_770_000_300_000L
        )
        assertFalse(SyncMemoryConflictResolver.shouldRemoteWin(localOld, remoteNoMedia, remoteIncludedMedia = false))

        // 2. SyncDiffEngine detects Latest-Wins memory update & deduplicated incoming media files
        val localSnap = SyncSnapshotPayload(
            protocolVersion = 3,
            deviceName = "PhoneA",
            transactions = listOf(localOld),
            includeMediaAttachments = true,
            mediaManifest = listOf(
                SyncMediaFileDescriptor("p1", "media_dinner.jpg", "PHOTO", "dinner.jpg", "image/jpeg", 1024L)
            )
        )
        val remoteSnap = SyncSnapshotPayload(
            protocolVersion = 3,
            deviceName = "PhoneB",
            transactions = listOf(remoteNew),
            includeMediaAttachments = true,
            mediaManifest = listOf(
                SyncMediaFileDescriptor("p1", "media_dinner.jpg", "PHOTO", "dinner.jpg", "image/jpeg", 1024L),
                SyncMediaFileDescriptor("p2", "media_voice.m4a", "AUDIO", "voice.m4a", "audio/mp4", 2048L)
            )
        )
        val diff = SyncDiffEngine.computeDiff(
            local = localSnap,
            remote = remoteSnap,
            transportLabel = "LAN",
            scope = SyncScopeOptions.ledgerOnly(includeMedia = true)
        )
        assertEquals(0, diff.newTransactions.size)
        assertEquals(1, diff.memoryUpdates.size)
        assertEquals("修改后的最新随笔", diff.memoryUpdates[0].remoteTx.journalBody)
        // media_dinner.jpg already exists locally; only media_voice.m4a should be requested!
        assertEquals(listOf("media_voice.m4a"), diff.incomingMediaFiles.map { it.vaultFileName })

        // 3. Protocol v3 payload codec round-trip
        val encodedSnap = SyncPayloadCodec.encodeSnapshotGzip(remoteSnap)
        val decodedSnap = SyncPayloadCodec.decodeSnapshotGzip(encodedSnap)
        assertEquals(3, decodedSnap.protocolVersion)
        assertTrue(decodedSnap.includeMediaAttachments)
        assertEquals(2, decodedSnap.mediaManifest.size)
        assertEquals(1_770_000_200_000L, decodedSnap.transactions[0].memoryUpdatedAt)
        assertEquals(2, TransactionMediaCodec.decode(decodedSnap.transactions[0].mediaAttachmentsJson).size)

        // 4. Path traversal filename sanitizer
        assertEquals("passwd", SyncFramedChannel.sanitizeMediaFileName("../../etc/passwd"))
        assertEquals("", SyncFramedChannel.sanitizeMediaFileName(".."))
        assertEquals("media_photo_01.jpg", SyncFramedChannel.sanitizeMediaFileName("media_photo_01.jpg"))

        // 5. End-to-end AES-256-GCM encrypted media streaming over piped streams
        val tempSrcDir = File(System.getProperty("java.io.tmpdir"), "luma_v59_src_${System.nanoTime()}").apply { mkdirs() }
        val tempDstDir = File(System.getProperty("java.io.tmpdir"), "luma_v59_dst_${System.nanoTime()}").apply { mkdirs() }
        try {
            val payloadBytes = ByteArray(300_000) { idx -> ((idx * 31 + 7) and 0xFF).toByte() } // spans 2x 256KB chunks
            val srcFile = File(tempSrcDir, "media_voice.m4a").apply { writeBytes(payloadBytes) }

            val cToHIn = PipedInputStream(64 * 1024)
            val cToHOut = PipedOutputStream(cToHIn)
            val hToCIn = PipedInputStream(64 * 1024)
            val hToCOut = PipedOutputStream(hToCIn)

            val hostErr = AtomicReference<Throwable?>()
            val latch = CountDownLatch(1)

            val hostThread = Thread {
                try {
                    val hostCh = SyncFramedChannel(cToHIn, hToCOut, "654321")
                    hostCh.exchangeSnapshots(encodedSnap, "PhoneB", isHost = true, localDeviceId = "devB")
                    val req = hostCh.readMediaFileRequest()
                    assertEquals(listOf("media_voice.m4a"), req)
                    val (sentCount, sentBytes) = hostCh.sendMediaFiles(req, { name -> File(tempSrcDir, name) })
                    assertEquals(1, sentCount)
                    assertEquals(payloadBytes.size.toLong(), sentBytes)
                } catch (t: Throwable) {
                    hostErr.set(t)
                } finally {
                    latch.countDown()
                }
            }
            hostThread.start()

            val clientCh = SyncFramedChannel(hToCIn, cToHOut, "654321")
            clientCh.exchangeSnapshots(SyncPayloadCodec.encodeSnapshotGzip(localSnap), "PhoneA", isHost = false, localDeviceId = "devA")
            clientCh.sendMediaFileRequest(listOf("media_voice.m4a"))
            val (recCount, recBytes) = clientCh.receiveMediaFiles(tempDstDir, payloadBytes.size.toLong())

            assertTrue("Host thread timed out", latch.await(10, TimeUnit.SECONDS))
            hostErr.get()?.let { throw it }

            assertEquals(1, recCount)
            assertEquals(payloadBytes.size.toLong(), recBytes)
            val receivedFile = File(tempDstDir, "media_voice.m4a")
            assertTrue(receivedFile.exists())
            assertArrayEquals(srcFile.readBytes(), receivedFile.readBytes())
        } finally {
            tempSrcDir.deleteRecursively()
            tempDstDir.deleteRecursively()
        }
    }

    @Test
    fun markdownParser_cachesParsedBlocksAndHandlesStreamingIncompleteTokens() {
        LumaMarkdownParser.clearCache()
        val md = """
            ### 本月财务洞察
            - **餐饮占比** 约 `32%`
            - 建议控制周末外卖频次
            
            | 类别 | 金额 |
            | --- | ---: |
            | 餐饮 | ¥1,240 |
        """.trimIndent()

        val first = LumaMarkdownParser.parse(md)
        val second = LumaMarkdownParser.parse(md)
        // LRU cache must return exact same immutable block list instance on cache hit
        assertTrue("Second parse should hit LRU cache", first === second)
        assertTrue(first.any { it is MarkdownBlock.Heading })
        assertTrue(first.any { it is MarkdownBlock.Table })

        // Partial streaming markdown must never throw
        val streamingPartial = "### 正在分析\n- **未闭合加粗\n```kotlin\nval x = 1"
        val partialBlocks = LumaMarkdownParser.parse(streamingPartial)
        assertTrue(partialBlocks.isNotEmpty())
    }
}
