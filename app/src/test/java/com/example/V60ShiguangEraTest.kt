package com.example

import com.example.data.AccountEntity
import com.example.data.EncryptedFullBackupEngine
import com.example.data.MonthlyPdfStatementExporter
import com.example.data.RecurringRuleEntity
import com.example.data.TransactionEntity
import com.example.domain.BillRadarEngine
import com.example.domain.BillUrgency
import com.example.domain.BillingCycleEngine
import com.example.domain.BudgetTrafficLight
import com.example.domain.CashflowForecastEngine
import com.example.domain.CreditCardCycleConfig
import com.example.domain.DailyBudgetAllowance
import com.example.domain.MemoryFilterCriteria
import com.example.domain.MemoryMoodPreset
import com.example.domain.MemoryTimelineEngine
import com.example.domain.UpcomingBillKind
import com.example.media.CameraOpticsMath
import com.example.media.MediaKind
import com.example.media.TransactionMediaAttachment
import com.example.media.TransactionMediaCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V60ShiguangEraTest {

    @Test
    fun memoryTimeline_detectsMoodsFiltersAndBuildsMonthlyPoster() {
        val cycle = BillingCycleEngine.cycleFor(2026, 12, paydayStartDay = 1)
        val day5 = cycle.startMillis + 4L * 86_400_000L
        val day8 = cycle.startMillis + 7L * 86_400_000L

        val photoAtt = TransactionMediaAttachment(
            id = "att_photo_1",
            kind = MediaKind.PHOTO,
            displayName = "ramen.jpg",
            vaultFileName = "ww_ramen_1.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 2048L
        )
        val audioAtt = TransactionMediaAttachment(
            id = "att_audio_1",
            kind = MediaKind.AUDIO,
            displayName = "rant.m4a",
            vaultFileName = "ww_rant_1.m4a",
            mimeType = "audio/mp4",
            durationMs = 8000L,
            sizeBytes = 4096L
        )

        val txs = listOf(
            TransactionEntity(
                id = 1L,
                ledgerId = 1L,
                accountId = 1L,
                type = "EXPENSE",
                amountCny = 68.0,
                originalAmount = 68.0,
                categoryId = "food",
                note = "深夜拉面",
                journalBody = "🍜 味道记录：汤底浓郁超好吃",
                mediaAttachmentsJson = TransactionMediaCodec.encode(listOf(photoAtt)),
                tagsCsv = "美食,探店",
                timestamp = day8
            ),
            TransactionEntity(
                id = 2L,
                ledgerId = 1L,
                accountId = 1L,
                type = "EXPENSE",
                amountCny = 45.0,
                originalAmount = 45.0,
                categoryId = "transport",
                note = "高峰打车",
                journalBody = "💬 吐槽一下：下雨排队等了半小时",
                mediaAttachmentsJson = TransactionMediaCodec.encode(listOf(audioAtt)),
                timestamp = day5
            ),
            TransactionEntity(
                id = 3L,
                ledgerId = 1L,
                accountId = 1L,
                type = "INCOME",
                amountCny = 8000.0,
                originalAmount = 8000.0,
                categoryId = "salary",
                note = "月薪",
                timestamp = day5
            )
        )

        val entries = MemoryTimelineEngine.buildTimelineEntries(txs)
        assertEquals(2, entries.size)
        assertEquals(MemoryMoodPreset.DELICIOUS, entries[0].mood)
        assertEquals(MemoryMoodPreset.RANT, entries[1].mood)

        val byMood = MemoryTimelineEngine.filterEntries(
            entries,
            MemoryFilterCriteria(mood = MemoryMoodPreset.DELICIOUS)
        )
        assertEquals(1, byMood.size)
        assertEquals(1L, byMood.first().transaction.id)

        val byQueryAndAudio = MemoryTimelineEngine.filterEntries(
            entries,
            MemoryFilterCriteria(query = "排队", mediaKind = MediaKind.AUDIO)
        )
        assertEquals(1, byQueryAndAudio.size)
        assertEquals(2L, byQueryAndAudio.first().transaction.id)

        val poster = MemoryTimelineEngine.computeMonthlyPoster(
            ledgerName = "日常账本",
            cycle = cycle,
            periodTxs = txs,
            streakDays = 14
        )
        assertEquals(113.0, poster.netExpense, 0.01)
        assertEquals(8000.0, poster.totalIncome, 0.01)
        assertEquals(7887.0, poster.netSavings, 0.01)
        assertEquals(2, poster.memoryEntryCount)
        assertEquals(1, poster.photoCount)
        assertEquals(1, poster.audioCount)
        assertEquals(14, poster.streakDays)
        assertTrue(poster.highlightQuote.isNotBlank())
    }

    @Test
    fun cashflowForecast_bayesianSmoothingAndTrafficLights() {
        val cycle = BillingCycleEngine.cycleFor(2026, 12, paydayStartDay = 1)
        val prevCycle = BillingCycleEngine.cycleFor(2026, 11, paydayStartDay = 1)

        // Historical baseline: ~100/day in November (30 days = 3000)
        val histTx = TransactionEntity(
            id = 10L,
            ledgerId = 1L,
            accountId = 1L,
            type = "EXPENSE",
            amountCny = 3000.0,
            originalAmount = 3000.0,
            categoryId = "food",
            note = "上月总餐饮",
            timestamp = prevCycle.startMillis + 10L * 86_400_000L
        )
        // Day 2 one-off big spend (1000 on Day 1)
        val day2Now = cycle.startMillis + 1L * 86_400_000L + 3_600_000L
        val currentBigTx = TransactionEntity(
            id = 11L,
            ledgerId = 1L,
            accountId = 1L,
            type = "EXPENSE",
            amountCny = 1000.0,
            originalAmount = 1000.0,
            categoryId = "shopping",
            note = "大额采购",
            timestamp = cycle.startMillis + 1000L
        )
        val allowance = DailyBudgetAllowance(
            baseBudget = 4000.0,
            carryInRollover = 0.0,
            effectiveBudget = 4000.0,
            currentSpent = 1000.0,
            remainingBudget = 3000.0,
            remainingDays = 30,
            dailyAllowance = 100.0,
            baselineDaily = 4000.0 / 31.0,
            isOverBudget = false,
            rolloverActive = false
        )

        val smoothed = CashflowForecastEngine.computeForecast(
            allTransactions = listOf(histTx, currentBigTx),
            ledgerId = 1L,
            activeCycle = cycle,
            dailyAllowance = allowance,
            nowMillis = day2Now
        )
        // Raw naive linear projection would be 500/day * 31 = 15,500; Bayesian shrinkage must pull it down
        assertTrue(
            "Bayesian smoothing should dampen Day-2 spike (< 9000), got ${smoothed.projectedMonthExpense}",
            smoothed.projectedMonthExpense < 9000.0
        )
        assertEquals(BudgetTrafficLight.DANGER, smoothed.trafficLight)

        // Safe pacing mid-month: spent 1000 of 4000 by Day 15
        val day15Now = cycle.startMillis + 14L * 86_400_000L + 3_600_000L
        val safeAllowance = DailyBudgetAllowance(
            baseBudget = 4000.0,
            carryInRollover = 0.0,
            effectiveBudget = 4000.0,
            currentSpent = 1000.0,
            remainingBudget = 3000.0,
            remainingDays = 17,
            dailyAllowance = 3000.0 / 17.0,
            baselineDaily = 4000.0 / 31.0,
            isOverBudget = false,
            rolloverActive = false
        )
        val safeForecast = CashflowForecastEngine.computeForecast(
            allTransactions = listOf(currentBigTx),
            ledgerId = 1L,
            activeCycle = cycle,
            dailyAllowance = safeAllowance,
            nowMillis = day15Now
        )
        assertEquals(BudgetTrafficLight.SAFE, safeForecast.trafficLight)
        assertTrue(safeForecast.projectedMonthExpense < 2500.0)
    }

    @Test
    fun billRadar_computesCreditCardCountdownAcrossMonthRolloverAndSubscriptions() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 28, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = nowCal.timeInMillis

        val creditAcc = AccountEntity(
            id = 5L,
            name = "招商信用卡",
            type = "CREDIT",
            balance = -1250.0,
            accentHex = 0xFFD9534FL,
            iconKey = "credit_card",
            isLiability = true
        )
        val cycles = mapOf(
            5L to CreditCardCycleConfig(accountId = 5L, statementDay = 28, repaymentDay = 2, creditLimit = 20000.0)
        )
        val rules = listOf(
            RecurringRuleEntity(
                id = 1L,
                title = "iCloud+ 200GB",
                ledgerId = 1L,
                accountId = 5L,
                type = "EXPENSE",
                amount = 21.0,
                categoryId = "entertainment",
                dayOfMonth = 30,
                enabled = true
            ),
            RecurringRuleEntity(
                id = 2L,
                title = "音乐会员",
                ledgerId = 1L,
                accountId = 5L,
                type = "EXPENSE",
                amount = 15.0,
                categoryId = "entertainment",
                dayOfMonth = 10,
                enabled = true
            )
        )

        val radar = BillRadarEngine.computeRadar(
            accounts = listOf(creditAcc),
            creditCycles = cycles,
            recurringRules = rules,
            nowMillis = nowMs
        )

        assertEquals(36.0, radar.monthlyFixedExpenseTotal, 0.01)
        assertEquals(432.0, radar.annualizedFixedExpenseTotal, 0.01)
        assertEquals(1250.0, radar.totalCreditLiability, 0.01)

        val stmt = radar.upcomingBills.first { it.kind == UpcomingBillKind.CREDIT_STATEMENT }
        assertEquals(0, stmt.daysUntilDue)
        assertEquals(BillUrgency.DUE_TODAY, stmt.urgency)

        // Dec 28 -> Dec 30 is 2 days (DUE_SOON)
        val icloudSub = radar.upcomingBills.first { it.title == "iCloud+ 200GB" }
        assertEquals(2, icloudSub.daysUntilDue)
        assertEquals(BillUrgency.DUE_SOON, icloudSub.urgency)

        // Dec 28 -> Jan 2 is 5 days across year rollover (UPCOMING, within 7-day window)
        val repay = radar.upcomingBills.first { it.kind == UpcomingBillKind.CREDIT_REPAYMENT }
        assertEquals(5, repay.daysUntilDue)
        assertEquals(BillUrgency.UPCOMING, repay.urgency)
        assertEquals(3, radar.dueWithin7DaysCount)

        val encoded = CreditCardCycleConfig.serializeMap(cycles)
        val decoded = CreditCardCycleConfig.deserializeMap(encoded)
        assertEquals(cycles, decoded)
    }

    @Test
    fun encryptedFullBackup_roundTripAndTamperRejection() {
        val tempDir = Files.createTempDirectory("v60_ebak_test").toFile()
        try {
            val sampleMedia = File(tempDir, "ww_sample_photo.jpg")
            val mediaBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x12, 0x34, 0x56, 0x78, 0xFF.toByte(), 0xD9.toByte())
            sampleMedia.writeBytes(mediaBytes)

            val snapshotJson = """{"version":5,"transactions":[{"note":"咖啡","journalBody":"很香"}]}"""
            val outBytes = ByteArrayOutputStream()
            val stats = EncryptedFullBackupEngine.writeEncryptedBackup(
                ledgerSnapshotJson = snapshotJson,
                mediaFiles = listOf("ww_sample_photo.jpg" to sampleMedia),
                passphrase = "Shiguang2026!",
                output = outBytes
            )
            val encrypted = outBytes.toByteArray()
            assertEquals(1, stats.mediaFilesPacked)
            assertTrue(EncryptedFullBackupEngine.isEncryptedBackupHeader(encrypted))
            assertFalse("Plaintext JSON must not leak into encrypted container", String(encrypted, Charsets.ISO_8859_1).contains("咖啡"))

            val restoreDir = File(tempDir, "restored")
            val payload = EncryptedFullBackupEngine.readEncryptedBackup(
                input = ByteArrayInputStream(encrypted),
                passphrase = "Shiguang2026!",
                mediaExtractDir = restoreDir
            )
            assertEquals(snapshotJson, payload.ledgerSnapshotJson)
            assertEquals(1, payload.restoredMediaFiles.size)
            assertArrayEquals(mediaBytes, payload.restoredMediaFiles.first().readBytes())

            var wrongPwdFailed = false
            try {
                EncryptedFullBackupEngine.readEncryptedBackup(
                    input = ByteArrayInputStream(encrypted),
                    passphrase = "WrongPassword",
                    mediaExtractDir = File(tempDir, "wrong_pwd")
                )
            } catch (_: Exception) {
                wrongPwdFailed = true
            }
            assertTrue("Wrong password must be rejected", wrongPwdFailed)

            val tampered = encrypted.copyOf()
            tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
            var tamperFailed = false
            try {
                EncryptedFullBackupEngine.readEncryptedBackup(
                    input = ByteArrayInputStream(tampered),
                    passphrase = "Shiguang2026!",
                    mediaExtractDir = File(tempDir, "tampered")
                )
            } catch (_: Exception) {
                tamperFailed = true
            }
            assertTrue("Tampered ciphertext must be rejected", tamperFailed)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun monthlyPdfStatementExporter_computesSummaryAndMultiPageLayout() {
        val baseTs = 1765000000000L
        val txs = (1..36).map { i ->
            TransactionEntity(
                id = i.toLong(),
                ledgerId = 1L,
                accountId = 1L,
                type = if (i % 10 == 0) "INCOME" else "EXPENSE",
                amountCny = 25.0 + i,
                originalAmount = 25.0 + i,
                categoryId = if (i % 10 == 0) "salary" else "food",
                note = "测试消费 #$i",
                journalBody = if (i == 1) "✨ 今日满足：美味午餐" else "",
                timestamp = baseTs + i * 3_600_000L
            )
        }
        val metrics = MonthlyPdfStatementExporter.computeMetrics(txs)
        assertEquals(36, metrics.sortedTransactions.size)
        assertEquals(1, metrics.journalCount)
        assertTrue("Expected multi-page layout for 36 transactions, got ${metrics.estimatedPageCount}", metrics.estimatedPageCount >= 2)
        // Income indices: 10 (35), 20 (45), 30 (55) => 135.0
        assertEquals(135.0, metrics.totalIncome, 0.01)
        assertTrue(metrics.totalExpense > 1000.0)
        assertEquals(metrics.totalIncome - metrics.totalExpense, metrics.netBalance, 0.01)
        assertEquals("food", metrics.topCategoryCents.first().key)
    }

    @Test
    fun cameraOptics_selectsNative25MpAndHighResTiers() {
        val standardSizes = listOf(
            4000 to 3000, // 12MP 4:3
            4000 to 2250, // 9MP 16:9
            5760 to 4320, // 24.88MP (Native 25MP) 4:3
            5760 to 3240  // 18.66MP 16:9
        )
        val maxResSizes = listOf(
            8192 to 6144, // 50.3MP 4:3 (API 31+ max resolution mode)
            8192 to 4608  // 37.7MP 16:9
        )

        val tiers43 = CameraOpticsMath.selectPhotoResolutionTiers(
            standardJpegSizes = standardSizes,
            maxResJpegSizes = maxResSizes,
            preferAspect43 = true
        )
        assertEquals(3, tiers43.size)
        assertEquals("12MP", tiers43[0].label)
        assertEquals(4000, tiers43[0].width)
        assertFalse(tiers43[0].isNative25Mp)

        assertEquals("25MP", tiers43[1].label)
        assertEquals(5760, tiers43[1].width)
        assertEquals(4320, tiers43[1].height)
        assertTrue(tiers43[1].isNative25Mp)
        assertFalse(tiers43[1].usesMaximumResolutionMode)

        assertEquals("50MP", tiers43[2].label)
        assertEquals(8192, tiers43[2].width)
        assertTrue(tiers43[2].usesMaximumResolutionMode)

        val tiers169 = CameraOpticsMath.selectPhotoResolutionTiers(
            standardJpegSizes = standardSizes,
            maxResJpegSizes = maxResSizes,
            preferAspect43 = false
        )
        assertTrue(tiers169.any { it.width == 4000 && it.height == 2250 })
        assertTrue(tiers169.any { it.width == 8192 && it.height == 4608 && it.usesMaximumResolutionMode })
    }

    @Test
    fun cameraOptics_adapts100MpAnd200MpSensorsAndLocksConstantFpsRange() {
        val standardSizes = listOf(
            4080 to 3060,   // 12.5MP
            5792 to 4344    // 25.1MP
        )
        val maxResSizes = listOf(
            8160 to 6120,   // 50MP
            12000 to 9000,  // 108MP (1亿)
            16320 to 12240  // 200MP (2亿)
        )
        val tiers = CameraOpticsMath.selectPhotoResolutionTiers(
            standardJpegSizes = standardSizes,
            maxResJpegSizes = maxResSizes,
            preferAspect43 = true
        )
        val labels = tiers.map { it.label }
        assertTrue("Expected 12MP tier in $labels", "12MP" in labels)
        assertTrue("Expected 25MP tier in $labels", "25MP" in labels)
        assertTrue("Expected 50MP tier in $labels", "50MP" in labels)
        assertTrue("Expected 1亿 tier in $labels", "1亿" in labels)
        assertTrue("Expected 2亿 tier in $labels", "2亿" in labels)

        val locked60 = CameraOpticsMath.pickLockedFpsRange(
            targetFps = 60,
            ranges = listOf(15 to 30, 30 to 30, 15 to 60, 60 to 60)
        )
        assertEquals(60 to 60, locked60)

        val fallback24 = CameraOpticsMath.pickLockedFpsRange(
            targetFps = 24,
            ranges = listOf(15 to 30, 20 to 24, 30 to 30)
        )
        assertEquals(20 to 24, fallback24)
    }

    @Test
    fun monthlyPdfStatementExporter_accountsForEmbeddedPhotosInPagination() {
        val baseTs = 1765000000000L
        val txs = (1..14).map { i ->
            TransactionEntity(
                id = i.toLong(),
                ledgerId = 1L,
                accountId = 1L,
                type = "EXPENSE",
                amountCny = 50.0,
                originalAmount = 50.0,
                categoryId = "food",
                note = "拾光消费 #$i",
                timestamp = baseTs + i * 3_600_000L
            )
        }
        val noPhotoMetrics = MonthlyPdfStatementExporter.computeMetrics(txs, embeddedPhotoCount = 0)
        val withSixPhotosMetrics = MonthlyPdfStatementExporter.computeMetrics(txs, embeddedPhotoCount = 6)
        assertEquals(1, noPhotoMetrics.estimatedPageCount)
        assertTrue(
            "Embedding 6 photos should push 14-row statement onto >= 2 pages, got ${withSixPhotosMetrics.estimatedPageCount}",
            withSixPhotosMetrics.estimatedPageCount >= 2
        )
    }
}
