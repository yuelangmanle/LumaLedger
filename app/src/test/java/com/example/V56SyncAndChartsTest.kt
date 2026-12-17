package com.example

import com.example.sync.SyncAccountDto
import com.example.sync.SyncDiffEngine
import com.example.sync.SyncFingerprint
import com.example.sync.SyncLedgerDto
import com.example.sync.SyncScopeOptions
import com.example.sync.SyncSnapshotPayload
import com.example.sync.SyncTxDto
import com.example.ui.components.StatsChartType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression suite for multiset sync deduplication, peer balance convergence, and 5-mode chart studio.
 */
class V56SyncAndChartsTest {

    private fun makeTx(
        type: String,
        amount: Double,
        timestampMs: Long,
        accountName: String = "微信钱包",
        categoryId: String = if (type == "INCOME") "transfer_in" else "food",
        note: String = if (type == "INCOME") "微信红包" else "午餐"
    ): SyncTxDto {
        val hash = SyncFingerprint.exactTxHash(
            type = type,
            amountCny = amount,
            currencyCode = "CNY",
            timestampMs = timestampMs,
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
            timestamp = timestampMs,
            entrySource = "MANUAL",
            reimburseStatus = "NONE",
            splitAmount = 0.0,
            tagsCsv = "",
            refundTargetHash = "",
            refundedAmountCny = 0.0
        )
    }

    @Test
    fun multisetSyncPreservesSameMinuteDuplicateIncomes() {
        val t0 = 1_765_000_020_000L
        val inc1 = makeTx(type = "INCOME", amount = 200.0, timestampMs = t0, note = "微信红包")
        val inc2 = makeTx(type = "INCOME", amount = 200.0, timestampMs = t0 + 15_000L, note = "微信红包")
        // Verify they indeed collide on the same minute-bucket exactTxHash
        assertEquals(inc1.syncHash, inc2.syncHash)

        val defaultLedger = SyncLedgerDto("日常账本", 0xFFE5C898L, "book", "CNY", true)
        val localEmpty = SyncSnapshotPayload(
            deviceName = "PhoneA",
            ledgers = listOf(defaultLedger),
            accounts = listOf(SyncAccountDto("微信钱包", "WECHAT", 0.0, 0xFF4ADE80L, "wechat", false)),
            transactions = emptyList()
        )
        val remoteTwoIncomes = SyncSnapshotPayload(
            deviceName = "PhoneB",
            ledgers = listOf(defaultLedger),
            accounts = listOf(SyncAccountDto("微信钱包", "WECHAT", 400.0, 0xFF4ADE80L, "wechat", false)),
            transactions = listOf(inc1, inc2)
        )

        val diff0 = SyncDiffEngine.computeDiff(localEmpty, remoteTwoIncomes, "LAN", SyncScopeOptions.ledgerOnly())
        assertEquals("Both same-minute ¥200 incomes must be imported", 2, diff0.newTransactions.size)
        assertEquals(400.0, diff0.newTransactions.sumOf { it.amountCny }, 0.001)
        assertEquals(0, diff0.exactDuplicateTxCount)
        assertEquals(0, diff0.fuzzyDuplicateTxCount)

        // If Local already has 1 of the two ¥200 incomes, exactly 1 should be imported and 1 skipped
        val localOneIncome = localEmpty.copy(transactions = listOf(inc1))
        val diff1 = SyncDiffEngine.computeDiff(localOneIncome, remoteTwoIncomes, "LAN", SyncScopeOptions.ledgerOnly())
        assertEquals("Exactly 1 remaining ¥200 income must be imported", 1, diff1.newTransactions.size)
        assertEquals(1, diff1.exactDuplicateTxCount)
    }

    @Test
    fun alignedTargetBalanceConvergesBothDevicesExactly() {
        val t0 = 1_765_100_000_000L
        val sharedExpense = makeTx(type = "EXPENSE", amount = 100.0, timestampMs = t0, accountName = "微信钱包", note = "超市采购")
        val phoneAOnlyExpense = makeTx(type = "EXPENSE", amount = 30.0, timestampMs = t0 + 600_000L, accountName = "微信钱包", note = "咖啡")

        val ledger = SyncLedgerDto("日常账本", 0xFFE5C898L, "book", "CNY", true)
        val phoneA = SyncSnapshotPayload(
            deviceName = "PhoneA",
            ledgers = listOf(ledger),
            accounts = listOf(SyncAccountDto("微信钱包", "WECHAT", 814.43, 0xFF4ADE80L, "wechat", false)),
            transactions = listOf(sharedExpense, phoneAOnlyExpense)
        )
        val phoneB = SyncSnapshotPayload(
            deviceName = "PhoneB",
            ledgers = listOf(ledger),
            accounts = listOf(SyncAccountDto("微信钱包", "WECHAT", 2957.18, 0xFF4ADE80L, "wechat", false)),
            transactions = listOf(sharedExpense)
        )

        val diffOnA = SyncDiffEngine.computeDiff(phoneA, phoneB, "LAN", SyncScopeOptions.ledgerOnly())
        assertEquals(0, diffOnA.newTransactions.size)
        assertTrue(diffOnA.hasBalanceBaselineMismatch)
        assertEquals(1, diffOnA.mismatchedAccountBalanceCount)

        val wechatDiff = diffOnA.accountDiffs.first { it.accountName == "微信钱包" }
        assertTrue(wechatDiff.hasBaselineMismatch)
        assertEquals(-30.0, wechatDiff.localOnlyDeltaCny, 0.001)
        // Phone B (2957.18) + Phone A's unsynced -30.00 = 2927.18
        assertEquals(2927.18, wechatDiff.alignedTargetBalance, 0.001)

        // Meanwhile when Phone B pulls Phone A using incremental delta:
        // Phone B merges Phone A's -30.00 -> 2957.18 - 30.00 = 2927.18 (exact cent match!)
        val diffOnB = SyncDiffEngine.computeDiff(phoneB, phoneA, "LAN", SyncScopeOptions.ledgerOnly())
        assertEquals(1, diffOnB.newTransactions.size)
        val wechatOnB = diffOnB.accountDiffs.first { it.accountName == "微信钱包" }
        val phoneBResult = (wechatOnB.localBalance ?: 0.0) + wechatOnB.incrementalDeltaCny
        assertEquals(2927.18, phoneBResult, 0.001)
    }

    @Test
    fun statsChartTypesExposeAllFiveExpressiveModes() {
        val types = StatsChartType.entries
        assertEquals(5, types.size)
        assertTrue(types.contains(StatsChartType.DONUT))
        assertTrue(types.contains(StatsChartType.PIE_3D))
        assertTrue(types.contains(StatsChartType.BAR_3D))
        assertTrue(types.contains(StatsChartType.LINE_CURVE))
        assertTrue(types.contains(StatsChartType.ROSE))
        types.forEach { mode ->
            assertFalse(mode.label.isBlank())
            assertFalse(mode.hint.isBlank())
        }
    }
}
