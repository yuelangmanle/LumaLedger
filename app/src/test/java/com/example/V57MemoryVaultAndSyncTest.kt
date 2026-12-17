package com.example

import com.example.media.MediaKind
import com.example.media.MotionPhotoParser
import com.example.media.TransactionMediaAttachment
import com.example.sync.StreakMergeCalculator
import com.example.sync.SyncAccountDto
import com.example.sync.SyncDiffEngine
import com.example.sync.SyncFingerprint
import com.example.sync.SyncLedgerDto
import com.example.sync.SyncScopeOptions
import com.example.sync.SyncSnapshotPayload
import com.example.sync.SyncStreakDto
import com.example.sync.SyncTxDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class V57MemoryVaultAndSyncTest {

    private fun makeMinimalJpegPrefix(xmpSnippet: String = ""): ByteArray {
        val out = ArrayList<Byte>(8192)
        // SOI
        out.add(0xFF.toByte())
        out.add(0xD8.toByte())
        if (xmpSnippet.isNotEmpty()) {
            xmpSnippet.toByteArray(StandardCharsets.ISO_8859_1).forEach { out.add(it) }
        }
        // Pad JPEG body to > 256 bytes
        while (out.size < 1024) {
            out.add(0x20.toByte())
        }
        // JPEG EOI
        out.add(0xFF.toByte())
        out.add(0xD9.toByte())
        return out.toByteArray()
    }

    private fun makeFakeMp4Tail(sizeBytes: Int = 5000): ByteArray {
        val buf = ByteArray(sizeBytes)
        // 4-byte big-endian ftyp box size = 24
        buf[0] = 0x00
        buf[1] = 0x00
        buf[2] = 0x00
        buf[3] = 0x18
        // "ftyp"
        buf[4] = 'f'.code.toByte()
        buf[5] = 't'.code.toByte()
        buf[6] = 'y'.code.toByte()
        buf[7] = 'p'.code.toByte()
        // brand "mp42"
        buf[8] = 'm'.code.toByte()
        buf[9] = 'p'.code.toByte()
        buf[10] = '4'.code.toByte()
        buf[11] = '2'.code.toByte()
        return buf
    }

    @Test
    fun motionPhotoParserDetectsAllMajorOemFormatsAndRejectsStillJpeg() {
        // 1. Plain still JPEG must return -1L
        val stillJpeg = makeMinimalJpegPrefix()
        assertEquals(-1L, MotionPhotoParser.detectVideoStartOffset(stillJpeg))

        // 2. Google Pixel v1 GCamera:MicroVideoOffset
        val mp4Tail = makeFakeMp4Tail(5000)
        val pixelHeader = """<rdf:Description GCamera:MicroVideo="1" GCamera:MicroVideoOffset="5000"/>"""
        val pixelPrefix = makeMinimalJpegPrefix(pixelHeader)
        val pixelBytes = pixelPrefix + mp4Tail
        assertEquals(pixelPrefix.size.toLong(), MotionPhotoParser.detectVideoStartOffset(pixelBytes))

        // 3. Google Motion Photo v2 / OPPO OLive / HyperOS XMP Container:Item
        val xmpV2Header = """<Container:Directory><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="5000"/></Container:Directory>"""
        val v2Prefix = makeMinimalJpegPrefix(xmpV2Header)
        val v2Bytes = v2Prefix + mp4Tail
        assertEquals(v2Prefix.size.toLong(), MotionPhotoParser.detectVideoStartOffset(v2Bytes))

        // 4. Samsung MotionPhoto_Data delimiter
        val samsungPrefix = makeMinimalJpegPrefix() + "MotionPhoto_Data".toByteArray(StandardCharsets.US_ASCII)
        val samsungBytes = samsungPrefix + mp4Tail
        assertEquals(samsungPrefix.size.toLong(), MotionPhotoParser.detectVideoStartOffset(samsungBytes))

        // 5. Generic OEM (Xiaomi/vivo/Honor) JPEG EOI + MP4 ftyp fallback without XMP
        val genericPrefix = makeMinimalJpegPrefix()
        val genericBytes = genericPrefix + mp4Tail
        assertEquals(genericPrefix.size.toLong(), MotionPhotoParser.detectVideoStartOffset(genericBytes))
    }

    @Test
    fun transactionMediaAttachmentFlagsAndFormattedDuration() {
        val motion = TransactionMediaAttachment(
            id = "m1",
            kind = MediaKind.MOTION_PHOTO,
            displayName = "lunch_live.jpg",
            vaultFileName = "m1.jpg",
            mimeType = "image/jpeg",
            hasHdrGainmap = true,
            motionVideoOffsetBytes = 1024L
        )
        assertTrue(motion.isMotionPhoto)
        assertTrue(motion.isVisualMedia)
        assertFalse(motion.isVideo)
        assertFalse(motion.isAudio)

        val audio = TransactionMediaAttachment(
            id = "a1",
            kind = MediaKind.AUDIO,
            displayName = "voice_note.m4a",
            vaultFileName = "a1.m4a",
            mimeType = "audio/mp4",
            durationMs = 125_000L
        )
        assertTrue(audio.isAudio)
        assertFalse(audio.isVisualMedia)
        assertEquals("02:05", audio.formattedDuration())
    }

    @Test
    fun streakMergeCalculatorUnionsTwoDevicesAndRecomputesContinuousStreak() {
        // Phone A recorded days 1..3; Phone B recorded days 4..6 (today = day 6)
        val localDates = setOf("2026-12-10", "2026-12-11", "2026-12-12")
        val remoteStreak = SyncStreakDto(
            currentStreak = 3,
            bestStreak = 4,
            lastRecordDate = "2026-12-15",
            checkInDates = setOf("2026-12-13", "2026-12-14", "2026-12-15"),
            unlockedBadges = setOf("streak_3")
        )

        val merged = StreakMergeCalculator.merge(
            localDates = localDates,
            localCurrentStreak = 0,
            localBestStreak = 3,
            localLastRecordDate = "2026-12-12",
            localBadges = emptySet(),
            remoteStreak = remoteStreak,
            extraInferredDates = setOf("2026-12-09"),
            todayKey = "2026-12-15",
            yesterdayKey = "2026-12-14"
        )

        // Merged check-in window spans continuous 2026-12-09 .. 2026-12-15 = 7 days!
        assertEquals(7, merged.currentStreak)
        assertEquals(7, merged.bestStreak)
        assertEquals("2026-12-15", merged.lastRecordDate)
        assertEquals(4, merged.newlyAddedDatesCount)
        assertTrue(merged.mergedBadges.contains("streak_3"))
        assertTrue(merged.mergedBadges.contains("streak_7"))
        assertEquals(7, merged.mergedCheckInDates.size)
    }

    @Test
    fun syncDiffEnginePropagatesJournalBodyAndCheckInStreakChanges() {
        val t0 = 1_765_500_000_000L
        val remoteTx = SyncTxDto(
            syncHash = SyncFingerprint.exactTxHash(
                type = "EXPENSE",
                amountCny = 68.0,
                currencyCode = "CNY",
                timestampMs = t0,
                categoryId = "food",
                accountName = "微信钱包",
                targetAccountName = "",
                note = "巷口砂锅米线"
            ),
            ledgerName = "日常账本",
            accountName = "微信钱包",
            targetAccountName = "",
            type = "EXPENSE",
            amountCny = 68.0,
            originalAmount = 68.0,
            currencyCode = "CNY",
            exchangeRate = 1.0,
            categoryId = "food",
            note = "巷口砂锅米线",
            timestamp = t0,
            entrySource = "MANUAL",
            reimburseStatus = "NONE",
            splitAmount = 0.0,
            tagsCsv = "晚餐",
            refundTargetHash = "",
            refundedAmountCny = 0.0,
            journalBody = "加班后吃得超级满足，微辣加腐竹刚刚好。"
        )
        val defaultLedger = SyncLedgerDto("日常账本", 0xFFE5C898L, "book", "CNY", true)
        val local = SyncSnapshotPayload(
            deviceName = "PhoneA",
            ledgers = listOf(defaultLedger),
            accounts = listOf(SyncAccountDto("微信钱包", "WECHAT", 500.0, 0xFF4ADE80L, "wechat", false)),
            transactions = emptyList(),
            streakData = SyncStreakDto(
                currentStreak = 1,
                bestStreak = 2,
                lastRecordDate = "2026-12-10",
                checkInDates = setOf("2026-12-10"),
                unlockedBadges = emptySet()
            )
        )
        val remote = SyncSnapshotPayload(
            deviceName = "PhoneB",
            ledgers = listOf(defaultLedger),
            accounts = listOf(SyncAccountDto("微信钱包", "WECHAT", 432.0, 0xFF4ADE80L, "wechat", false)),
            transactions = listOf(remoteTx),
            streakData = SyncStreakDto(
                currentStreak = 4,
                bestStreak = 4,
                lastRecordDate = "2026-12-14",
                checkInDates = setOf("2026-12-11", "2026-12-12", "2026-12-13", "2026-12-14"),
                unlockedBadges = setOf("streak_3")
            )
        )

        val diff = SyncDiffEngine.computeDiff(local, remote, "LAN", SyncScopeOptions.ledgerOnly())
        assertEquals(1, diff.newTransactions.size)
        assertEquals("加班后吃得超级满足，微辣加腐竹刚刚好。", diff.newTransactions.first().journalBody)
        assertTrue(diff.hasStreakChanges)
        assertTrue(diff.newCheckInDatesCount >= 4)
        assertEquals(4, diff.incomingStreakData?.currentStreak)
    }
}
