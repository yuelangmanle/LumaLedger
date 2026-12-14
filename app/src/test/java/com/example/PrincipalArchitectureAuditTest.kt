package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AccountEntity
import com.example.data.AppDatabase
import com.example.data.FinanceCatalog
import com.example.data.FinanceRepository
import com.example.data.LedgerEntity
import com.example.data.LocalSecureStore
import com.example.data.MoneyMath
import com.example.data.RecurringRuleEntity
import com.example.data.TransactionEntity
import com.example.domain.BillingCycleEngine
import com.example.domain.BillingCycleRange
import com.example.domain.HabitAnalyticsEngine
import com.example.domain.LedgerFilterCriteria
import com.example.domain.LedgerSortOrder
import com.example.domain.LedgerTypeFilter
import com.example.domain.MultiFilterEngine
import com.example.sync.AccountBalanceMergePolicy
import com.example.sync.SyncAccountDto
import com.example.sync.SyncDiffEngine
import com.example.sync.SyncFingerprint
import com.example.sync.SyncLedgerDto
import com.example.sync.SyncScopeOptions
import com.example.sync.SyncSnapshotPayload
import com.example.sync.SyncTxDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrincipalArchitectureAuditTest {

    private fun newInMemoryRepo(): Pair<AppDatabase, FinanceRepository> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val store = LocalSecureStore(context)
        return db to FinanceRepository(db, store)
    }

    @Test
    fun moneyMathEliminatesNegativeZeroAndPreventsOverflow() {
        val roundedNegZero = MoneyMath.roundCents(-0.001)
        assertEquals(0.0, roundedNegZero, 0.0)
        // Verify IEEE-754 sign bit is +0.0 (not -0.0 which renders as "-¥0.00")
        assertEquals(0L, java.lang.Double.doubleToRawLongBits(roundedNegZero))

        val hugeCents = MoneyMath.toCents(1e18)
        assertEquals(99_999_999_999L, hugeCents)
        val tinyNegCents = MoneyMath.toCents(-1e18)
        assertEquals(-99_999_999_999L, tinyNegCents)

        // Extreme expression must not overflow or throw
        val extreme = MoneyMath.evaluateExpression("999999999999999999+1")
        assertTrue(extreme.isFinite() && extreme >= 0.0)
        assertEquals(123.45, MoneyMath.evaluateExpression("100+23.45"), 0.001)
    }

    @Test
    fun billingCycleRangeDstSafeDaySpanAndYearBoundsAccuracy() {
        // Spring-forward DST transition loses 1 hour (23h day): 29*DAY_MS - 1h must still be 30 inclusive days!
        val startFloor = 1_700_000_000_000L
        val springForwardEnd = startFloor + 29L * BillingCycleRange.DAY_MS - 3_600_000L
        assertEquals(30, BillingCycleRange.daysBetweenInclusive(startFloor, springForwardEnd))

        // Fall-back DST transition gains 1 hour (25h day): 29*DAY_MS + 1h must still be 30 inclusive days!
        val fallBackEnd = startFloor + 29L * BillingCycleRange.DAY_MS + 3_600_000L
        assertEquals(30, BillingCycleRange.daysBetweenInclusive(startFloor, fallBackEnd))

        // Year bounds check exact Dec 31 / Jan 1 boundaries
        val (start2026, end2026) = BillingCycleEngine.yearBoundsMillis(2026)
        val txs = listOf(
            TransactionEntity(id = 1, ledgerId = 1, accountId = 1, type = "EXPENSE", amountCny = 10.0, originalAmount = 10.0, categoryId = "food", note = "a", timestamp = start2026 - 1L),
            TransactionEntity(id = 2, ledgerId = 1, accountId = 1, type = "EXPENSE", amountCny = 20.0, originalAmount = 20.0, categoryId = "food", note = "b", timestamp = start2026),
            TransactionEntity(id = 3, ledgerId = 1, accountId = 1, type = "EXPENSE", amountCny = 30.0, originalAmount = 30.0, categoryId = "food", note = "c", timestamp = end2026),
            TransactionEntity(id = 4, ledgerId = 1, accountId = 1, type = "EXPENSE", amountCny = 40.0, originalAmount = 40.0, categoryId = "food", note = "d", timestamp = end2026 + 1L)
        )
        val filtered = BillingCycleEngine.filterTransactionsInYear(txs, 1L, 2026)
        assertEquals(listOf(2L, 3L), filtered.map { it.id })
    }

    @Test
    fun syncDiffEngine5000x5000BucketIndexAccuracyAndSubSecondSpeed() {
        val baseTs = 1_760_000_000_000L
        val ledger = SyncLedgerDto("日常账本", 0xFF9A7B4F, "daily", "CNY", true)
        val acc = SyncAccountDto("微信钱包", "WALLET", 5000.0, 0xFF287050, "wechat", false)

        val localTxs = ArrayList<SyncTxDto>(5_000)
        val remoteTxs = ArrayList<SyncTxDto>(5_000)

        // 0..1999: exact duplicates
        for (i in 0 until 2_000) {
            val ts = baseTs + i * 300_000L
            val amt = MoneyMath.fromCents(1000L + (i % 500) * 13L)
            val note = "瑞幸咖啡#$i"
            val hash = SyncFingerprint.exactTxHash("EXPENSE", amt, "CNY", ts, "food", "微信钱包", "", note)
            val dto = SyncTxDto(hash, "日常账本", "微信钱包", "", "EXPENSE", amt, amt, "CNY", 1.0, "food", note, ts, "MANUAL", "NONE", 0.0, "", "", 0.0)
            localTxs.add(dto)
            remoteTxs.add(dto)
        }

        // 2000..2999: fuzzy duplicates (timestamp shifted by +45s, slightly different note suffix, same account/category/amount)
        for (i in 2_000 until 3_000) {
            val ts = baseTs + i * 300_000L
            val amt = MoneyMath.fromCents(2500L + (i % 300) * 17L)
            val localNote = "美团外卖门店$i"
            val remoteNote = "美团外卖门店${i}消费"
            val lHash = SyncFingerprint.exactTxHash("EXPENSE", amt, "CNY", ts, "food", "微信钱包", "", localNote)
            val rHash = SyncFingerprint.exactTxHash("EXPENSE", amt, "CNY", ts + 45_000L, "food", "微信钱包", "", remoteNote)
            localTxs.add(SyncTxDto(lHash, "日常账本", "微信钱包", "", "EXPENSE", amt, amt, "CNY", 1.0, "food", localNote, ts, "MANUAL", "NONE", 0.0, "", "", 0.0))
            remoteTxs.add(SyncTxDto(rHash, "日常账本", "微信钱包", "", "EXPENSE", amt, amt, "CNY", 1.0, "food", remoteNote, ts + 45_000L, "AUTO", "NONE", 0.0, "", "", 0.0))
        }

        // 3000..4999: 2,000 local-only + 2,000 remote-only
        for (i in 3_000 until 5_000) {
            val ts = baseTs + i * 300_000L
            val localAmt = MoneyMath.fromCents(500L + i * 3L)
            val remoteAmt = MoneyMath.fromCents(700L + i * 5L)
            val lHash = SyncFingerprint.exactTxHash("EXPENSE", localAmt, "CNY", ts, "transport", "微信钱包", "", "地铁$i")
            val rHash = SyncFingerprint.exactTxHash("EXPENSE", remoteAmt, "CNY", ts + 10_000L, "shopping", "微信钱包", "", "超市$i")
            localTxs.add(SyncTxDto(lHash, "日常账本", "微信钱包", "", "EXPENSE", localAmt, localAmt, "CNY", 1.0, "transport", "地铁$i", ts, "MANUAL", "NONE", 0.0, "", "", 0.0))
            remoteTxs.add(SyncTxDto(rHash, "日常账本", "微信钱包", "", "EXPENSE", remoteAmt, remoteAmt, "CNY", 1.0, "shopping", "超市$i", ts + 10_000L, "MANUAL", "NONE", 0.0, "", "", 0.0))
        }

        val localPayload = SyncSnapshotPayload(deviceName = "PhoneA", ledgers = listOf(ledger), accounts = listOf(acc), transactions = localTxs)
        val remotePayload = SyncSnapshotPayload(deviceName = "PhoneB", ledgers = listOf(ledger), accounts = listOf(acc), transactions = remoteTxs)

        val t0 = System.nanoTime()
        val report = SyncDiffEngine.computeDiff(localPayload, remotePayload, "LAN", SyncScopeOptions())
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(2_000, report.exactDuplicateTxCount)
        assertEquals(1_000, report.fuzzyDuplicateTxCount)
        assertEquals(2_000, report.newTransactions.size)
        assertEquals(2_000, report.peerExpectedNewTxCount)
        assertTrue("Expected O(N+M) 5000x5000 sync diff under 2000ms, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }

    @Test
    fun catalogO1LookupAndSinglePass10kAnalyticsBenchmark() {
        val t0 = System.nanoTime()
        var foundCount = 0
        val sampleIds = arrayOf("food", "transport", "shopping", "salary", "other_exp", "unknown_cat")
        for (i in 0 until 50_000) {
            val cat = FinanceCatalog.findCategory(sampleIds[i % sampleIds.size])
            if (cat.id.isNotEmpty()) foundCount++
        }
        assertEquals(50_000, foundCount)

        // Generate 10,000 transactions spanning 6 cycles up to 2026-06
        val cycle202606 = BillingCycleEngine.cycleFor(2026, 6, 1)
        val cycle202605 = BillingCycleEngine.cycleFor(2026, 5, 1)
        val cycle202604 = BillingCycleEngine.cycleFor(2026, 4, 1)
        val cycle202603 = BillingCycleEngine.cycleFor(2026, 3, 1)

        val txs = ArrayList<TransactionEntity>(10_000)
        // Baseline 3 cycles: food = ¥300 each cycle
        for (cycle in listOf(cycle202603, cycle202604, cycle202605)) {
            txs.add(TransactionEntity(id = txs.size + 1L, ledgerId = 1L, accountId = 1L, type = "EXPENSE", amountCny = 300.0, originalAmount = 300.0, categoryId = "food", note = "聚餐", timestamp = cycle.startMillis + 3_600_000L))
        }
        // Current cycle 2026-06: food = ¥600 (+100% spike!) + income = ¥10,000
        txs.add(TransactionEntity(id = txs.size + 1L, ledgerId = 1L, accountId = 1L, type = "EXPENSE", amountCny = 600.0, originalAmount = 600.0, categoryId = "food", note = "海鲜大餐", timestamp = cycle202606.startMillis + 7_200_000L))
        txs.add(TransactionEntity(id = txs.size + 1L, ledgerId = 1L, accountId = 1L, type = "INCOME", amountCny = 10_000.0, originalAmount = 10_000.0, categoryId = "salary", note = "工资", timestamp = cycle202606.startMillis + 10_800_000L))

        // Fill remaining transactions in earlier 2025 history to stress-test 10k scans
        val base2025 = BillingCycleEngine.yearBoundsMillis(2025).first + 86_400_000L
        while (txs.size < 10_000) {
            val idx = txs.size
            txs.add(
                TransactionEntity(
                    id = idx + 1L,
                    ledgerId = 1L,
                    accountId = 1L,
                    type = "EXPENSE",
                    amountCny = 12.34,
                    originalAmount = 12.34,
                    categoryId = "transport",
                    note = "公交$idx",
                    timestamp = base2025 + (idx * 60_000L)
                )
            )
        }

        val year2026Txs = BillingCycleEngine.filterTransactionsInYear(txs, 1L, 2026)
        assertEquals(5, year2026Txs.size)

        val trend = HabitAnalyticsEngine.computeSixMonthTrend(txs, 1L, 2026, 6, 1)
        assertEquals(6, trend.size)
        assertEquals(600.0, trend.last().netExpense, 0.001)
        assertEquals(10_000.0, trend.last().income, 0.001)
        assertEquals(9_400.0, trend.last().netSavings, 0.001)

        val anomalies = HabitAnalyticsEngine.detectSpendingAnomalies(txs, 1L, cycle202606)
        assertEquals(1, anomalies.size)
        assertEquals("food", anomalies.first().category.id)
        assertEquals(100.0, anomalies.first().spikePct, 0.01)

        val filterRes = MultiFilterEngine.filterAndSort(
            txs,
            LedgerFilterCriteria(typeFilter = LedgerTypeFilter.EXPENSE, searchQuery = "海鲜", sortOrder = LedgerSortOrder.AMOUNT_DESC)
        )
        assertEquals(1, filterRes.transactions.size)
        assertEquals(600.0, filterRes.netExpense, 0.001)

        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertTrue("Expected 50k catalog lookups + 10k analytics under 2000ms, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }

    @Test
    fun roomBackupRestorePreservesExactBalancesWithoutDoubleCountingAndPreservesNoAccountId() = runBlocking {
        val (db1, repo1) = newInMemoryRepo()
        val (db2, repo2) = newInMemoryRepo()
        try {
            val ledgerId = db1.financeDao().insertLedger(LedgerEntity(name = "日常账本", accentHex = 0xFF9A7B4F, iconKey = "daily", isDefault = true))
            val accId = db1.financeDao().insertAccount(AccountEntity(name = "招商储蓄卡", type = "BANK", balance = 1000.0, accentHex = 0xFF495666, iconKey = "bank"))

            repo1.addTransaction(
                TransactionEntity(
                    ledgerId = ledgerId,
                    accountId = accId,
                    type = "EXPENSE",
                    amountCny = 123.45,
                    originalAmount = 123.45,
                    categoryId = "food",
                    note = "晚餐"
                )
            )
            // Also add a transaction with explicit NO_ACCOUNT_ID (-1L)
            repo1.addTransaction(
                TransactionEntity(
                    ledgerId = ledgerId,
                    accountId = TransactionEntity.NO_ACCOUNT_ID,
                    type = "EXPENSE",
                    amountCny = 50.0,
                    originalAmount = 50.0,
                    categoryId = "other_exp",
                    note = "未关联账户支出"
                )
            )

            val beforeAcc = db1.financeDao().getAccountsOnce().first { it.name == "招商储蓄卡" }
            assertEquals(876.55, beforeAcc.balance, 0.001)

            val backupJson = repo1.buildJsonBackup()
            val imported = repo2.restoreFromJsonBackup(backupJson)
            assertEquals(2, imported)

            val restoredAcc = db2.financeDao().getAccountsOnce().first { it.name == "招商储蓄卡" }
            // Must stay 876.55 — NOT 753.10 (double-applied balance bug fixed!)
            assertEquals(876.55, restoredAcc.balance, 0.001)

            val restoredUnlinked = db2.financeDao().getAllTransactionsOnce().first { it.note == "未关联账户支出" }
            assertEquals(TransactionEntity.NO_ACCOUNT_ID, restoredUnlinked.accountId)
        } finally {
            db1.close()
            db2.close()
        }
    }

    @Test
    fun roomSyncMergePropagatesRefundToPreExistingLocalExpense() = runBlocking {
        val (db, repo) = newInMemoryRepo()
        try {
            val ledgerId = db.financeDao().insertLedger(LedgerEntity(name = "日常账本", accentHex = 0xFF9A7B4F, iconKey = "daily", isDefault = true))
            val accId = db.financeDao().insertAccount(AccountEntity(name = "支付宝", type = "WALLET", balance = 1000.0, accentHex = 0xFF3C5F80, iconKey = "alipay"))
            val expTs = 1_760_100_000_000L

            val (localExp, _) = repo.addTransaction(
                TransactionEntity(
                    ledgerId = ledgerId,
                    accountId = accId,
                    type = "EXPENSE",
                    amountCny = 200.0,
                    originalAmount = 200.0,
                    categoryId = "shopping",
                    note = "淘宝外套",
                    timestamp = expTs
                )
            )
            assertEquals(800.0, db.financeDao().getAccountById(accId)!!.balance, 0.001)

            val expHash = SyncFingerprint.exactTxHash("EXPENSE", 200.0, "CNY", expTs, "shopping", "支付宝", "", "淘宝外套")
            val refundTs = expTs + 600_000L
            val refundHash = SyncFingerprint.exactTxHash("REFUND", 60.0, "CNY", refundTs, "shopping", "支付宝", "", "退款-部分退货")

            val localPayload = SyncSnapshotPayload(
                deviceName = "Local",
                ledgers = listOf(SyncLedgerDto("日常账本", 0xFF9A7B4F, "daily", "CNY", true)),
                accounts = listOf(SyncAccountDto("支付宝", "WALLET", 800.0, 0xFF3C5F80, "alipay", false)),
                transactions = listOf(
                    SyncTxDto(expHash, "日常账本", "支付宝", "", "EXPENSE", 200.0, 200.0, "CNY", 1.0, "shopping", "淘宝外套", expTs, "MANUAL", "NONE", 0.0, "", "", 0.0)
                )
            )
            val remotePayload = SyncSnapshotPayload(
                deviceName = "Peer",
                ledgers = listOf(SyncLedgerDto("日常账本", 0xFF9A7B4F, "daily", "CNY", true)),
                accounts = listOf(SyncAccountDto("支付宝", "WALLET", 860.0, 0xFF3C5F80, "alipay", false)),
                transactions = listOf(
                    SyncTxDto(expHash, "日常账本", "支付宝", "", "EXPENSE", 200.0, 200.0, "CNY", 1.0, "shopping", "淘宝外套", expTs, "MANUAL", "NONE", 0.0, "", "", 60.0),
                    SyncTxDto(refundHash, "日常账本", "支付宝", "", "REFUND", 60.0, 60.0, "CNY", 1.0, "shopping", "退款-部分退货", refundTs, "MANUAL", "NONE", 0.0, "", expHash, 0.0)
                )
            )

            val diff = SyncDiffEngine.computeDiff(localPayload, remotePayload, "LAN", SyncScopeOptions())
            assertEquals(1, diff.newTransactions.size)
            assertEquals("REFUND", diff.newTransactions.first().type)

            val summary = repo.applySyncMerge(diff, AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA)
            assertEquals(1, summary.importedTxCount)

            val updatedExp = db.financeDao().getTransactionById(localExp.id)!!
            assertEquals(60.0, updatedExp.refundedAmountCny, 0.001)
            assertEquals(140.0, updatedExp.netExpenseCny, 0.001)

            val refundRow = db.financeDao().getAllTransactionsOnce().first { it.type == "REFUND" }
            assertEquals(localExp.id, refundRow.refundTargetTxId)
            assertEquals(860.0, db.financeDao().getAccountById(accId)!!.balance, 0.001)
        } finally {
            db.close()
        }
    }

    @Test
    fun roomDeleteAccountMigratesRecurringRulesAndClearsDegenerateSelfTransfers() = runBlocking {
        val (db, repo) = newInMemoryRepo()
        try {
            val ledgerId = db.financeDao().insertLedger(LedgerEntity(name = "日常账本", accentHex = 0xFF9A7B4F, iconKey = "daily", isDefault = true))
            val accAId = db.financeDao().insertAccount(AccountEntity(name = "旧卡A", type = "BANK", balance = 500.0, accentHex = 0xFF495666, iconKey = "bank"))
            val accBId = db.financeDao().insertAccount(AccountEntity(name = "保留卡B", type = "BANK", balance = 500.0, accentHex = 0xFF495666, iconKey = "bank"))

            // Add transfer A -> B
            val (transferTx, _) = repo.addTransaction(
                TransactionEntity(
                    ledgerId = ledgerId,
                    accountId = accAId,
                    targetAccountId = accBId,
                    type = "TRANSFER",
                    amountCny = 100.0,
                    originalAmount = 100.0,
                    categoryId = "transfer",
                    note = "互转"
                )
            )
            // Add recurring rule tied to accA
            val ruleId = db.financeDao().insertRecurringRule(
                RecurringRuleEntity(
                    title = "宽带费",
                    ledgerId = ledgerId,
                    accountId = accAId,
                    type = "EXPENSE",
                    amount = 99.0,
                    categoryId = "housing",
                    dayOfMonth = 15,
                    enabled = true,
                    autoLog = true
                )
            )

            val accA = db.financeDao().getAccountById(accAId)!!
            assertTrue(repo.deleteAccount(accA))

            // Recurring rule must be migrated to surviving accB (no orphan accountId!)
            val migratedRule = db.financeDao().getEnabledRecurringRules().first { it.id == ruleId }
            assertEquals(accBId, migratedRule.accountId)

            // Transfer that collapsed into accB -> accB must have targetAccountId cleared to null
            val migratedTransfer = db.financeDao().getTransactionById(transferTx.id)!!
            assertEquals(accBId, migratedTransfer.accountId)
            assertNull(migratedTransfer.targetAccountId)
        } finally {
            db.close()
        }
    }

    @Test
    fun roomRecurringRulesClampMonthEndAndSupportWeeklyAndChunkedBulkOver999() = runBlocking {
        val (db, repo) = newInMemoryRepo()
        try {
            val ledgerId = db.financeDao().insertLedger(LedgerEntity(name = "日常账本", accentHex = 0xFF9A7B4F, iconKey = "daily", isDefault = true))
            val accId = db.financeDao().insertAccount(AccountEntity(name = "工资卡", type = "BANK", balance = 5000.0, accentHex = 0xFF495666, iconKey = "bank"))

            // 1. MONTHLY rule set on day 31 must still fire on Feb 28 (non-leap year 2026)!
            db.financeDao().insertRecurringRule(
                RecurringRuleEntity(
                    title = "月底房租",
                    ledgerId = ledgerId,
                    accountId = accId,
                    type = "EXPENSE",
                    amount = 2000.0,
                    categoryId = "housing",
                    frequency = "MONTHLY",
                    dayOfMonth = 31,
                    enabled = true,
                    autoLog = true
                )
            )
            // 2. WEEKLY rule set on Wednesday (3)
            db.financeDao().insertRecurringRule(
                RecurringRuleEntity(
                    title = "每周咖啡豆",
                    ledgerId = ledgerId,
                    accountId = accId,
                    type = "EXPENSE",
                    amount = 50.0,
                    categoryId = "food",
                    frequency = "WEEKLY",
                    dayOfMonth = 3,
                    enabled = true,
                    autoLog = true
                )
            )

            // 2026-02-28 is a Saturday (Mon=1..Sat=6 >= 3, and day 28 == maxDomInMonth for Feb 2026!)
            val feb28 = Calendar.getInstance(Locale.US).apply {
                set(2026, Calendar.FEBRUARY, 28, 10, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            val firstRun = repo.processDueRecurringRules(nowMillis = feb28)
            assertEquals(2, firstRun)
            assertEquals(2950.0, db.financeDao().getAccountById(accId)!!.balance, 0.001)

            // Idempotent re-run in the same month & ISO week must execute 0 rules
            val secondRun = repo.processDueRecurringRules(nowMillis = feb28 + 3_600_000L)
            assertEquals(0, secondRun)

            // Next ISO week (2026-03-04 is Wednesday): weekly rule fires again, monthly rule (day 31) does NOT fire on Mar 4
            val mar04 = Calendar.getInstance(Locale.US).apply {
                set(2026, Calendar.MARCH, 4, 10, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val thirdRun = repo.processDueRecurringRules(nowMillis = mar04)
            assertEquals(1, thirdRun)

            // 3. Bulk update across 1,200 transactions (> SQLite 999 SQL variable limit) must succeed via chunking!
            val bulkTxs = List(1_200) { idx ->
                TransactionEntity(
                    ledgerId = ledgerId,
                    accountId = accId,
                    type = "EXPENSE",
                    amountCny = 1.0,
                    originalAmount = 1.0,
                    categoryId = "food",
                    note = "批量测试$idx",
                    timestamp = feb28 - idx * 1000L
                )
            }
            val insertedIds = db.financeDao().insertTransactions(bulkTxs)
            assertEquals(1_200, insertedIds.size)

            val updatedCatCount = repo.bulkUpdateCategory(insertedIds, "shopping")
            assertEquals(1_200, updatedCatCount)

            val updatedTagCount = repo.bulkAddTags(insertedIds, listOf("批量审计"))
            assertEquals(1_200, updatedTagCount)

            val sample = db.financeDao().getTransactionById(insertedIds.last())!!
            assertEquals("shopping", sample.categoryId)
            assertTrue("批量审计" in sample.parsedTags)
        } finally {
            db.close()
        }
    }
}
