package com.example

import com.example.data.FinanceCatalog
import com.example.data.FinanceRepository
import com.example.data.TransactionEntity
import com.example.domain.BillingCycleEngine
import com.example.domain.HabitAnalyticsEngine
import com.example.media.HdrMetadataDetector
import com.example.media.MediaKind
import com.example.media.TransactionMediaAttachment
import com.example.media.VaultCompressionPreset
import com.example.ui.screens.MediaVaultIndex
import com.example.ui.screens.VaultGroupingMode
import com.example.ui.screens.VaultIndexedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Pure-JVM regression suite for v5.8.0 (Charts, Short-Term Refund Offset, Native Photo/Video HDR,
 * Dolby Vision classification, Compression Presets, and Vault File Manager Indexing).
 */
class V58MediaAndChartsTest {

    private fun makeExpense(
        id: Long,
        categoryId: String,
        amount: Double,
        timestamp: Long,
        accountId: Long = 1L,
        refundedAmountCny: Double = 0.0
    ): TransactionEntity = TransactionEntity(
        id = id,
        ledgerId = 1L,
        accountId = accountId,
        type = "EXPENSE",
        amountCny = amount,
        originalAmount = amount,
        currencyCode = "CNY",
        categoryId = categoryId,
        note = "tx_$id",
        timestamp = timestamp,
        refundedAmountCny = refundedAmountCny
    )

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

    @Test
    fun computeTimeTrendSeries_supportsChronologicalMonthsDaysAndCategoryFiltering() {
        val tJan = tsFor(2026, 1, 15)
        val tMar1 = tsFor(2026, 3, 5)
        val tMar2 = tsFor(2026, 3, 20)
        val tMarTransport = tsFor(2026, 3, 20)

        val txs = listOf(
            makeExpense(1L, "food", 45.0, tJan),
            makeExpense(2L, "food", 30.0, tMar1),
            makeExpense(3L, "food", 70.0, tMar2),
            makeExpense(4L, "transport", 120.0, tMarTransport)
        )

        val cycleMar = BillingCycleEngine.cycleFor(2026, 3, paydayStartDay = 1)

        // 1. Year mode -> 12 chronological monthly buckets (`1月`..`12月`), scoped to "food"
        val foodMonthly = HabitAnalyticsEngine.computeTimeTrendSeries(
            periodTxs = txs,
            targetType = "EXPENSE",
            isYearMode = true,
            cycle = cycleMar,
            selectedYear = 2026,
            categoryIdFilter = "food"
        )
        assertEquals(12, foodMonthly.size)
        assertEquals("1月", foodMonthly[0].axisLabel)
        assertEquals("12月", foodMonthly[11].axisLabel)
        assertEquals(45.0, foodMonthly[0].amount, 0.01)
        assertEquals(100.0, foodMonthly[2].amount, 0.01)
        assertEquals(2, foodMonthly[2].txCount)
        // Transport spike in March must NOT leak into "food" series
        assertEquals(0.0, foodMonthly[5].amount, 0.01)

        // 2. Cycle mode -> daily chronological buckets across March (31 days), overall EXPENSE
        val marchDailyAll = HabitAnalyticsEngine.computeTimeTrendSeries(
            periodTxs = txs,
            targetType = "EXPENSE",
            isYearMode = false,
            cycle = cycleMar,
            selectedYear = 2026,
            categoryIdFilter = null
        )
        assertEquals(31, marchDailyAll.size)
        assertEquals(30.0, marchDailyAll[4].amount, 0.01) // March 5
        assertEquals(190.0, marchDailyAll[19].amount, 0.01) // March 20: 70 + 120
    }

    @Test
    fun hdrMetadataDetector_distinguishesUltraHdrOemHdrDolbyVisionHdr10PlusHdr10AndHlg() {
        // Photo HDR formats
        assertEquals(
            "ULTRA_HDR",
            HdrMetadataDetector.detectPhotoHdrFormatFromHeader("", hasApi34Gainmap = true)
        )
        assertEquals(
            "ULTRA_HDR",
            HdrMetadataDetector.detectPhotoHdrFormatFromHeader("""<rdf:Description hdrgm:GainMapMin="0"/>""")
        )
        assertEquals(
            "OEM_HDR",
            HdrMetadataDetector.detectPhotoHdrFormatFromHeader("XMP OplusHDR MiHDR marker")
        )
        assertEquals(
            "",
            HdrMetadataDetector.detectPhotoHdrFormatFromHeader("Plain JPEG sRGB header", hasApi34Gainmap = false)
        )

        // Video HDR / Dolby Vision formats
        assertEquals(
            "DOLBY_VISION",
            HdrMetadataDetector.classifyVideoHdrFormat(mime = "video/dolby-vision", colorTransfer = 7)
        )
        assertEquals(
            "DOLBY_VISION",
            HdrMetadataDetector.classifyVideoHdrFormat(mime = "video/hevc", colorTransfer = 6, codecsHint = "dvhe.08.06")
        )
        assertEquals(
            "HDR10_PLUS",
            HdrMetadataDetector.classifyVideoHdrFormat(mime = "video/hevc", colorTransfer = 6, hasHdr10PlusMeta = true)
        )
        assertEquals(
            "HDR10",
            HdrMetadataDetector.classifyVideoHdrFormat(mime = "video/hevc", colorTransfer = 6)
        )
        assertEquals(
            "HLG",
            HdrMetadataDetector.classifyVideoHdrFormat(mime = "video/hevc", colorTransfer = 7)
        )
        assertEquals(
            "",
            HdrMetadataDetector.classifyVideoHdrFormat(mime = "video/avc", colorTransfer = 3)
        )
    }

    @Test
    fun transactionMediaAttachment_exposesNativeHdrAndDolbyVisionBadgesCorrectly() {
        val dvVideo = TransactionMediaAttachment(
            id = "v1",
            kind = MediaKind.VIDEO,
            displayName = "night_walk.mp4",
            vaultFileName = "v1.mp4",
            mimeType = "video/dolby-vision",
            hasHdrGainmap = true,
            hdrFormat = "DOLBY_VISION",
            colorTransfer = 7
        )
        assertTrue(dvVideo.hasNativeHdr)
        assertTrue(dvVideo.isDolbyVision)
        assertEquals("杜比视界", dvVideo.hdrBadgeLabel)

        val ultraPhoto = TransactionMediaAttachment(
            id = "p1",
            kind = MediaKind.PHOTO,
            displayName = "sun.jpg",
            vaultFileName = "p1.jpg",
            mimeType = "image/jpeg",
            hasHdrGainmap = true,
            hdrFormat = "ULTRA_HDR"
        )
        assertTrue(ultraPhoto.hasNativeHdr)
        assertFalse(ultraPhoto.isDolbyVision)
        assertEquals("Ultra HDR", ultraPhoto.hdrBadgeLabel)

        val sdrPhoto = TransactionMediaAttachment(
            id = "p2",
            kind = MediaKind.PHOTO,
            displayName = "sdr.jpg",
            vaultFileName = "p2.jpg",
            mimeType = "image/jpeg"
        )
        assertFalse(sdrPhoto.hasNativeHdr)
        assertEquals("", sdrPhoto.hdrBadgeLabel)
    }

    @Test
    fun shortTermFullRefundCollapseRule_cancelsOnlySameAccountFullRefundWithin72Hours() {
        val tBuy = tsFor(2026, 3, 10, 10)
        val expense = makeExpense(id = 10L, categoryId = "shopping", amount = 299.0, timestamp = tBuy, accountId = 2L)

        // 1. 100% full refund back to same account 12h later -> collapse cleanly
        assertTrue(
            FinanceRepository.shouldCollapseShortTermFullRefund(
                expense = expense,
                refundAmountCny = 299.0,
                receiveAccountId = 2L,
                refundTimestampMs = tBuy + 12L * 3600_000L
            )
        )

        // 2. Partial refund -> keep original & record offset
        assertFalse(
            FinanceRepository.shouldCollapseShortTermFullRefund(
                expense = expense,
                refundAmountCny = 100.0,
                receiveAccountId = 2L,
                refundTimestampMs = tBuy + 12L * 3600_000L
            )
        )

        // 3. Different account -> keep audit trail
        assertFalse(
            FinanceRepository.shouldCollapseShortTermFullRefund(
                expense = expense,
                refundAmountCny = 299.0,
                receiveAccountId = 5L,
                refundTimestampMs = tBuy + 12L * 3600_000L
            )
        )

        // 4. After 72h -> preserve history via REFUND tx
        assertFalse(
            FinanceRepository.shouldCollapseShortTermFullRefund(
                expense = expense,
                refundAmountCny = 299.0,
                receiveAccountId = 2L,
                refundTimestampMs = tBuy + 96L * 3600_000L
            )
        )

        // 5. Expense already had partial refund -> do not collapse
        assertFalse(
            FinanceRepository.shouldCollapseShortTermFullRefund(
                expense = expense.copy(refundedAmountCny = 50.0),
                refundAmountCny = 249.0,
                receiveAccountId = 2L,
                refundTimestampMs = tBuy + 12L * 3600_000L
            )
        )
    }

    @Test
    fun mediaVaultIndexAndPresets_groupByTimeCategoryAndTypeCorrectly() {
        val now = tsFor(2026, 3, 15, 18)
        val foodCat = FinanceCatalog.findCategory("food")
        val travelCat = FinanceCatalog.findCategory("travel")
        val dummyTx = makeExpense(1L, "food", 88.0, now)

        val photoItem = VaultIndexedItem(
            attachment = TransactionMediaAttachment("1", MediaKind.PHOTO, "a.jpg", "1.jpg", mimeType = "image/jpeg", sizeBytes = 1_500_000L),
            tx = dummyTx,
            category = foodCat,
            sortTimestamp = now
        )
        val dvItem = VaultIndexedItem(
            attachment = TransactionMediaAttachment(
                "2", MediaKind.VIDEO, "b.mp4", "2.mp4",
                mimeType = "video/dolby-vision", hasHdrGainmap = true, hdrFormat = "DOLBY_VISION", sizeBytes = 15_000_000L
            ),
            tx = dummyTx,
            category = travelCat,
            sortTimestamp = now - 3L * 24L * 3600_000L
        )
        val audioItem = VaultIndexedItem(
            attachment = TransactionMediaAttachment("3", MediaKind.AUDIO, "c.m4a", "3.m4a", mimeType = "audio/mp4", durationMs = 9000L, sizeBytes = 64_000L),
            tx = dummyTx,
            category = foodCat,
            sortTimestamp = now - 40L * 24L * 3600_000L
        )

        val all = listOf(photoItem, dvItem, audioItem)

        val byTime = MediaVaultIndex.groupItems(all, VaultGroupingMode.BY_TIME, nowMs = now)
        assertEquals("今天", byTime[0].first)
        assertEquals("最近 7 天", byTime[1].first)
        assertEquals(3, byTime.size)

        val byCat = MediaVaultIndex.groupItems(all, VaultGroupingMode.BY_CATEGORY, nowMs = now)
        assertEquals(2, byCat.size)
        assertEquals(2, byCat.first { it.first.startsWith(foodCat.name) }.second.size)

        val byType = MediaVaultIndex.groupItems(all, VaultGroupingMode.BY_TYPE, nowMs = now)
        assertTrue(byType.any { it.first == "杜比视界视频" && it.second.size == 1 })
        assertTrue(byType.any { it.first == "随手语音录音" && it.second.size == 1 })
        assertTrue(byType.any { it.first == "普通照片" && it.second.size == 1 })

        assertEquals("512 B", MediaVaultIndex.formatBytes(512L))
        assertEquals("10 KB", MediaVaultIndex.formatBytes(10 * 1024L))
        assertEquals("2.50 MB", MediaVaultIndex.formatBytes((2.5 * 1024 * 1024).toLong()))

        assertEquals(85, VaultCompressionPreset.HIGH_QUALITY.qualityPercent)
        assertEquals(72, VaultCompressionPreset.BALANCED.qualityPercent)
        assertEquals(55, VaultCompressionPreset.COMPACT.qualityPercent)
    }
}
