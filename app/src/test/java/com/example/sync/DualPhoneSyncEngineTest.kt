package com.example.sync

import com.example.ai.CustomLocalRule
import com.example.ai.LearnedCorrectionRule
import com.example.data.CustomCategorySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DualPhoneSyncEngineTest {

    @Test
    fun pairingTicketRoundTripUriAndOpticalTag() {
        val original = SyncPairingTicket(
            deviceName = "Xiaomi 15 Ultra",
            hostIp = "192.168.31.88",
            port = 39482,
            pin = "482910",
            modeHint = "LAN"
        )
        val uri = original.toUriString()
        val parsedUri = SyncPairingTicket.parseFromUriOrText(uri)
        assertNotNull(parsedUri)
        assertEquals("Xiaomi 15 Ultra", parsedUri!!.deviceName)
        assertEquals("192.168.31.88", parsedUri.hostIp)
        assertEquals(39482, parsedUri.port)
        assertEquals("482910", parsedUri.pin)

        val optical = original.toCompactOpticalTag()
        assertEquals("LUMA 192.168.31.88:39482 #482910", optical)
        val parsedOptical = SyncPairingTicket.parseFromUriOrText("识别结果：\n$optical\n其他文字")
        assertNotNull(parsedOptical)
        assertEquals("192.168.31.88", parsedOptical!!.hostIp)
        assertEquals(39482, parsedOptical.port)
        assertEquals("482910", parsedOptical.pin)
    }

    @Test
    fun qrCodeGeneratorProducesValidMatrixWithFinderPatterns() {
        val uri = SyncPairingTicket(
            deviceName = "Pixel 9 Pro",
            hostIp = "192.168.1.42",
            port = 39482,
            pin = "905312"
        ).toUriString()

        val matrix = LumaQrCodeGenerator.encode(uri)
        assertNotNull("QR matrix should encode realistic pairing URI", matrix)
        val qr = matrix!!
        assertTrue("QR dimension must be >= 21 and 4*v+17", qr.size >= 21 && (qr.size - 17) % 4 == 0)
        // Top-left 7x7 finder outer ring corner checks
        assertTrue(qr.get(0, 0))
        assertTrue(qr.get(6, 0))
        assertTrue(qr.get(0, 6))
        assertTrue(qr.get(3, 3))
        // Top-right finder
        assertTrue(qr.get(qr.size - 1, 0))
        assertTrue(qr.get(qr.size - 4, 3))
        // Bottom-left finder
        assertTrue(qr.get(0, qr.size - 1))
        assertTrue(qr.get(3, qr.size - 4))
    }

    @Test
    fun diffEngineDeduplicatesExactAndFuzzyTransactionsAndComputesAccountDeltas() {
        val baseTs = 1_733_700_000_000L

        val txExactLocal = makeTx(
            type = "EXPENSE", amount = 38.50, ts = baseTs,
            categoryId = "food", accountName = "微信零钱", note = "星巴克拿铁"
        )
        val txFuzzyLocal = makeTx(
            type = "EXPENSE", amount = 62.00, ts = baseTs + 600_000L,
            categoryId = "food", accountName = "支付宝", note = "麦当劳双人套餐"
        )
        val txLocalOnly = makeTx(
            type = "INCOME", amount = 500.00, ts = baseTs + 1_200_000L,
            categoryId = "salary", accountName = "招商银行", note = "报销打款"
        )

        val localSnapshot = SyncSnapshotPayload(
            deviceName = "Phone A",
            ledgers = listOf(SyncLedgerDto("日常账本", 0xFF1F2430, "book", "CNY", true)),
            accounts = listOf(
                SyncAccountDto("微信零钱", "WECHAT", 1000.0, 0xFF22A06B, "wallet", false),
                SyncAccountDto("支付宝", "ALIPAY", 2000.0, 0xFF1677FF, "wallet", false)
            ),
            transactions = listOf(txExactLocal, txFuzzyLocal, txLocalOnly),
            customCategories = listOf(CustomCategorySpec("custom_1", "咖啡豆", "EXPENSE", "coffee", 0xFF8B5E3C)),
            customTags = listOf("加班餐")
        )

        // Remote has: 1 exact dupe, 1 fuzzy dupe (+45s, shorter merchant note), 1 brand-new expense on existing account,
        // and 1 brand-new expense on a brand-new account.
        val txExactRemote = txExactLocal.copy()
        val txFuzzyRemote = makeTx(
            type = "EXPENSE", amount = 62.00, ts = baseTs + 645_000L,
            categoryId = "food", accountName = "支付宝", note = "麦当劳"
        )
        val txNewOnExisting = makeTx(
            type = "EXPENSE", amount = 128.00, ts = baseTs + 2_400_000L,
            categoryId = "shopping", accountName = "微信零钱", note = "山姆会员店采购"
        )
        val txNewOnPeerAccount = makeTx(
            type = "EXPENSE", amount = 250.00, ts = baseTs + 3_000_000L,
            categoryId = "transport", accountName = "信用卡A", note = "高铁票"
        )

        val remoteSnapshot = SyncSnapshotPayload(
            deviceName = "Phone B",
            ledgers = listOf(
                SyncLedgerDto("日常账本", 0xFF1F2430, "book", "CNY", true),
                SyncLedgerDto("旅行账本", 0xFF3E68A8, "flight", "CNY", false)
            ),
            accounts = listOf(
                SyncAccountDto("微信零钱", "WECHAT", 872.0, 0xFF22A06B, "wallet", false),
                SyncAccountDto("信用卡A", "CREDIT_CARD", 250.0, 0xFFD9534F, "credit_card", true)
            ),
            transactions = listOf(txExactRemote, txFuzzyRemote, txNewOnExisting, txNewOnPeerAccount),
            customCategories = listOf(
                CustomCategorySpec("custom_1", "咖啡豆", "EXPENSE", "coffee", 0xFF8B5E3C),
                CustomCategorySpec("custom_2", "露营装备", "EXPENSE", "star", 0xFF2F855A)
            ),
            customTags = listOf("加班餐", "差旅"),
            customRules = listOf(
                CustomLocalRule(
                    id = "r_1",
                    name = "山姆超市",
                    keywords = listOf("山姆"),
                    targetType = "EXPENSE",
                    targetCategoryId = "shopping"
                )
            ),
            learnedRules = listOf(
                LearnedCorrectionRule(
                    pattern = "瑞幸",
                    preferredType = "EXPENSE",
                    preferredCategoryId = "coffee"
                )
            )
        )

        val diff = SyncDiffEngine.computeDiff(
            local = localSnapshot,
            remote = remoteSnapshot,
            transportLabel = "测试通道",
            scope = SyncScopeOptions(includeCategoriesAndTags = true, includeRulesAndMemory = true)
        )

        assertEquals(1, diff.exactDuplicateTxCount)
        assertEquals(1, diff.fuzzyDuplicateTxCount)
        assertEquals(2, diff.newTransactions.size)
        assertEquals(1, diff.peerExpectedNewTxCount)
        assertEquals(1, diff.newLedgers.size)
        assertEquals("旅行账本", diff.newLedgers.first().name)
        assertEquals(1, diff.newAccounts.size)
        assertEquals("信用卡A", diff.newAccounts.first().name)
        assertEquals(1, diff.mergedExistingAccountCount)

        val wechatDiff = diff.accountDiffs.first { it.accountName == "微信零钱" }
        assertEquals(-128.0, wechatDiff.incrementalDeltaCny, 0.001)
        assertEquals(1, wechatDiff.newTxCount)

        // Optional extras deduplicated cleanly
        assertEquals(1, diff.newCustomCategories.size)
        assertEquals("露营装备", diff.newCustomCategories.first().name)
        assertEquals(listOf("差旅"), diff.newCustomTags)
        assertEquals(1, diff.newCustomRules.size)
        assertEquals(1, diff.newLearnedRules.size)

        // Verify scope toggles suppress optional extras when disabled
        val coreOnlyDiff = SyncDiffEngine.computeDiff(
            local = localSnapshot,
            remote = remoteSnapshot,
            transportLabel = "测试通道",
            scope = SyncScopeOptions(includeCategoriesAndTags = false, includeRulesAndMemory = false)
        )
        assertEquals(0, coreOnlyDiff.totalOptionalExtrasCount)
    }

    private fun makeTx(
        type: String,
        amount: Double,
        ts: Long,
        categoryId: String,
        accountName: String,
        note: String
    ): SyncTxDto {
        val hash = SyncFingerprint.exactTxHash(
            type = type,
            amountCny = amount,
            currencyCode = "CNY",
            timestampMs = ts,
            categoryId = categoryId,
            accountName = accountName,
            targetAccountName = "",
            note = note
        )
        return SyncTxDto(
            syncHash = hash,
            ledgerName = "日常账本",
            accountName = accountName,
            targetAccountName = "",
            type = type,
            amountCny = amount,
            originalAmount = amount,
            currencyCode = "CNY",
            exchangeRate = 1.0,
            categoryId = categoryId,
            note = note,
            timestamp = ts,
            entrySource = "MANUAL",
            reimburseStatus = "NONE",
            splitAmount = 0.0,
            tagsCsv = "",
            refundTargetHash = "",
            refundedAmountCny = 0.0
        )
    }
}
