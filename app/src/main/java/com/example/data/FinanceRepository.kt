package com.example.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class FinanceRepository(
    private val db: AppDatabase,
    private val secureStore: LocalSecureStore
) {
    private val dao: FinanceDao = db.financeDao()

    val ledgers: Flow<List<LedgerEntity>> = dao.observeLedgers()
    val accounts: Flow<List<AccountEntity>> = dao.observeAccounts()
    val transactions: Flow<List<TransactionEntity>> = dao.observeAllTransactions()
    val budgets: Flow<List<BudgetEntity>> = dao.observeBudgets()
    val recurringRules: Flow<List<RecurringRuleEntity>> = dao.observeRecurringRules()
    val savingsGoals: Flow<List<SavingsGoalEntity>> = dao.observeSavingsGoals()
    val savingsChallenges: Flow<List<SavingsChallengeEntity>> = dao.observeSavingsChallenges()
    val pendingAutoRecords: Flow<List<PendingAutoRecordEntity>> = dao.observePendingAutoRecords()
    val preferences: Flow<UserPreferencesState> = secureStore.preferencesFlow

    suspend fun ensureSeedData() {
        db.withTransaction {
            if (dao.getLedgersOnce().isEmpty()) {
                dao.insertLedger(LedgerEntity(name = "日常账本", accentHex = 0xFF9A7B4F, iconKey = "daily", defaultCurrency = "CNY", isDefault = true))
                dao.insertLedger(LedgerEntity(name = "旅行账本", accentHex = 0xFF3A6B6E, iconKey = "travel", defaultCurrency = "JPY", isDefault = false))
                dao.insertLedger(LedgerEntity(name = "合租账本", accentHex = 0xFF495666, iconKey = "home", defaultCurrency = "CNY", isDefault = false))
            }
            if (dao.getAccountsOnce().isEmpty()) {
                dao.insertAccount(AccountEntity(name = "微信钱包", type = "WALLET", balance = 0.0, accentHex = 0xFF287050, iconKey = "wechat"))
                dao.insertAccount(AccountEntity(name = "支付宝", type = "WALLET", balance = 0.0, accentHex = 0xFF3C5F80, iconKey = "alipay"))
                dao.insertAccount(AccountEntity(name = "招商储蓄卡", type = "BANK", balance = 0.0, accentHex = 0xFF495666, iconKey = "bank"))
                dao.insertAccount(AccountEntity(name = "现金零钱", type = "CASH", balance = 0.0, accentHex = 0xFF9A7B4F, iconKey = "cash"))
                dao.insertAccount(AccountEntity(name = "信用卡", type = "CREDIT", balance = 0.0, accentHex = 0xFFB84437, iconKey = "credit", isLiability = true))
            }
            if (dao.getSavingsChallengesOnce().isEmpty()) {
                val week52Amounts = (1..52).joinToString(",") { (it * 10).toString() }
                dao.insertSavingsChallenge(
                    SavingsChallengeEntity(
                        title = "52 周阶梯存钱挑战",
                        subtitle = "每周递增 ¥10，一年轻松攒下 ¥13,780",
                        templateType = "WEEK52",
                        totalSteps = 52,
                        stepAmountsCsv = week52Amounts
                    )
                )
                val tea30Amounts = (1..30).joinToString(",") { "22" }
                dao.insertSavingsChallenge(
                    SavingsChallengeEntity(
                        title = "30 天饮品替代计划",
                        subtitle = "少喝一杯饮品存 ¥22，克制消费稳步积攒",
                        templateType = "MILK_TEA_30",
                        totalSteps = 30,
                        stepAmountsCsv = tea30Amounts
                    )
                )
                val spare21Amounts = listOf(5, 8, 10, 12, 15, 20, 6, 9, 11, 14, 18, 25, 10, 12, 15, 20, 30, 16, 18, 22, 50).joinToString(",")
                dao.insertSavingsChallenge(
                    SavingsChallengeEntity(
                        title = "21 天零钱盲盒积攒",
                        subtitle = "每天点亮一格零花钱，养成储蓄微习惯",
                        templateType = "DAILY_SPARE",
                        totalSteps = 21,
                        stepAmountsCsv = spare21Amounts
                    )
                )
            }
            if (dao.getSavingsGoalsOnce().isEmpty()) {
                dao.insertSavingsGoal(
                    SavingsGoalEntity(
                        title = "京都秋季自由行",
                        targetAmount = 8000.0,
                        currentAmount = 0.0,
                        accentHex = 0xFF9A7B4F,
                        note = "机票与温泉旅馆基金"
                    )
                )
                dao.insertSavingsGoal(
                    SavingsGoalEntity(
                        title = "应急备用金罐",
                        targetAmount = 10000.0,
                        currentAmount = 0.0,
                        accentHex = 0xFF287050,
                        note = "3 个月生活安全垫"
                    )
                )
            }
        }
    }

    suspend fun addTransaction(tx: TransactionEntity): Pair<Int, List<String>> {
        val normalized = normalizeTx(tx)
        val totalCount = db.withTransaction {
            dao.insertTransaction(normalized)
            applyBalanceDelta(normalized, sign = 1.0)
            dao.getTransactionCount()
        }

        val todayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val cal = Calendar.getInstance()
        val today = todayFmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = todayFmt.format(cal.time)

        val badges = mutableSetOf("first_record")
        if (normalized.entrySource in listOf("AI_SINGLE", "AI_BATCH", "SHARE")) badges.add("ai_pioneer")
        if (normalized.entrySource in listOf("AUTO_NOTIFY", "BACK_TAP", "GESTURE")) badges.add("auto_master")
        if (totalCount >= 10) badges.add("asset_pilot")

        return secureStore.updateStreakAndBadges(today, yesterday, badges)
    }

    suspend fun addTransactionsBatch(txs: List<TransactionEntity>): Pair<Int, List<String>> {
        if (txs.isEmpty()) return 1 to emptyList()
        val normalizedList = txs.map(::normalizeTx).filter { it.amountCny > 0.0 }
        if (normalizedList.isEmpty()) return 1 to emptyList()

        val totalCount = db.withTransaction {
            normalizedList.forEach { tx ->
                dao.insertTransaction(tx)
                applyBalanceDelta(tx, sign = 1.0)
            }
            dao.getTransactionCount()
        }

        val todayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val cal = Calendar.getInstance()
        val today = todayFmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = todayFmt.format(cal.time)

        val badges = mutableSetOf("first_record")
        if (normalizedList.any { it.entrySource in listOf("AI_SINGLE", "AI_BATCH", "SHARE") }) badges.add("ai_pioneer")
        if (normalizedList.any { it.entrySource in listOf("AUTO_NOTIFY", "BACK_TAP", "GESTURE") }) badges.add("auto_master")
        if (totalCount >= 10) badges.add("asset_pilot")

        return secureStore.updateStreakAndBadges(today, yesterday, badges)
    }

    suspend fun updateTransaction(oldTx: TransactionEntity, newTx: TransactionEntity) {
        val normalizedNew = normalizeTx(newTx)
        db.withTransaction {
            // Re-read latest persisted row to guarantee accurate rollback even under concurrent edits
            val persisted = dao.getTransactionById(oldTx.id) ?: oldTx
            applyBalanceDelta(persisted, sign = -1.0)
            dao.updateTransaction(normalizedNew)
            applyBalanceDelta(normalizedNew, sign = 1.0)
        }
    }

    suspend fun deleteTransaction(tx: TransactionEntity) {
        db.withTransaction {
            val persisted = dao.getTransactionById(tx.id) ?: return@withTransaction
            applyBalanceDelta(persisted, sign = -1.0)
            dao.deleteTransaction(persisted)
        }
    }

    /**
     * Idempotent reimbursement / AA settlement guarded inside a Room transaction so double-taps
     * can never create duplicate refund income records.
     */
    suspend fun settleReimbursement(tx: TransactionEntity, receiveAccountId: Long): Boolean {
        val refundTx = db.withTransaction {
            val fresh = dao.getTransactionById(tx.id) ?: return@withTransaction null
            if (fresh.reimburseStatus != "PENDING_REIMBURSE" && fresh.reimburseStatus != "PENDING_AA") {
                return@withTransaction null
            }
            val settledAmount = MoneyMath.roundCents(
                if (fresh.splitAmount > 0.0) fresh.splitAmount else fresh.amountCny
            )
            if (settledAmount <= 0.0) return@withTransaction null
            val newStatus = if (fresh.reimburseStatus == "PENDING_AA") "AA_SETTLED" else "REIMBURSED"
            dao.updateTransaction(fresh.copy(reimburseStatus = newStatus))
            val refund = TransactionEntity(
                ledgerId = fresh.ledgerId,
                accountId = receiveAccountId,
                type = "INCOME",
                amountCny = settledAmount,
                originalAmount = settledAmount,
                currencyCode = "CNY",
                exchangeRate = 1.0,
                categoryId = "reimburse_in",
                note = "核销回款：${fresh.note.ifBlank { FinanceCatalog.findCategory(fresh.categoryId).name }}",
                timestamp = System.currentTimeMillis(),
                entrySource = "REIMBURSE_SETTLE"
            )
            dao.insertTransaction(refund)
            applyBalanceDelta(refund, sign = 1.0)
            refund
        }
        return refundTx != null
    }

    private fun normalizeTx(tx: TransactionEntity): TransactionEntity {
        val roundedCny = MoneyMath.roundCents(tx.amountCny.coerceAtLeast(0.0))
        val roundedOrig = MoneyMath.roundCents(tx.originalAmount.coerceAtLeast(0.0))
        val roundedSplit = MoneyMath.roundCents(tx.splitAmount.coerceAtLeast(0.0))
        val safeTarget = if (tx.type == "TRANSFER" && tx.targetAccountId != tx.accountId) tx.targetAccountId else null
        return tx.copy(
            amountCny = roundedCny,
            originalAmount = roundedOrig,
            splitAmount = roundedSplit,
            targetAccountId = safeTarget
        )
    }

    private suspend fun applyBalanceDelta(tx: TransactionEntity, sign: Double) {
        val amount = MoneyMath.roundCents(tx.amountCny * sign)
        if (amount == 0.0) return
        when (tx.type) {
            "EXPENSE" -> {
                val acc = dao.getAccountById(tx.accountId)
                if (acc != null) {
                    val delta = if (acc.isLiability) amount else -amount
                    dao.adjustAccountBalance(acc.id, MoneyMath.roundCents(delta))
                }
            }
            "INCOME" -> {
                val acc = dao.getAccountById(tx.accountId)
                if (acc != null) {
                    val delta = if (acc.isLiability) -amount else amount
                    dao.adjustAccountBalance(acc.id, MoneyMath.roundCents(delta))
                }
            }
            "TRANSFER" -> {
                if (tx.targetAccountId == null || tx.targetAccountId == tx.accountId) return
                val fromAcc = dao.getAccountById(tx.accountId)
                val toAcc = dao.getAccountById(tx.targetAccountId)
                if (fromAcc != null && toAcc != null) {
                    dao.adjustAccountBalance(fromAcc.id, MoneyMath.roundCents(if (fromAcc.isLiability) amount else -amount))
                    dao.adjustAccountBalance(toAcc.id, MoneyMath.roundCents(if (toAcc.isLiability) -amount else amount))
                }
            }
        }
    }

    // Ledgers (safe delete migrates transactions/recurring rules to default ledger so no orphans exist)
    suspend fun createLedger(name: String, accentHex: Long, iconKey: String, defaultCurrency: String) {
        dao.insertLedger(
            LedgerEntity(
                name = name.trim(),
                accentHex = accentHex,
                iconKey = iconKey,
                defaultCurrency = defaultCurrency,
                isDefault = false
            )
        )
    }

    suspend fun deleteLedger(ledger: LedgerEntity) {
        if (ledger.isDefault) return
        db.withTransaction {
            val fallbackId = dao.getLedgersOnce().firstOrNull { it.isDefault && it.id != ledger.id }?.id
                ?: dao.getLedgersOnce().firstOrNull { it.id != ledger.id }?.id
                ?: return@withTransaction
            dao.reassignTransactionsLedger(ledger.id, fallbackId)
            dao.reassignRecurringLedger(ledger.id, fallbackId)
            dao.deleteBudgetsByLedger(ledger.id)
            dao.deleteLedger(ledger)
        }
    }

    // Accounts (prevents deleting the last remaining account and migrates references safely)
    suspend fun createAccount(name: String, type: String, balance: Double, accentHex: Long, iconKey: String, isLiability: Boolean) {
        dao.insertAccount(
            AccountEntity(
                name = name.trim(),
                type = type,
                balance = MoneyMath.roundCents(balance),
                accentHex = accentHex,
                iconKey = iconKey,
                isLiability = isLiability
            )
        )
    }

    suspend fun updateAccountBalance(account: AccountEntity, newBalance: Double) {
        dao.updateAccount(account.copy(balance = MoneyMath.roundCents(newBalance)))
    }

    suspend fun deleteAccount(account: AccountEntity): Boolean {
        return db.withTransaction {
            val all = dao.getAccountsOnce()
            if (all.size <= 1) return@withTransaction false
            val fallbackId = all.firstOrNull { it.id != account.id }?.id ?: return@withTransaction false
            dao.reassignTransactionsAccount(account.id, fallbackId)
            dao.reassignTransferTargetsAccount(account.id, fallbackId)
            dao.deleteAccount(account)
            true
        }
    }

    // Budgets
    suspend fun upsertBudget(ledgerId: Long, monthKey: String, categoryId: String, limitAmount: Double): Boolean {
        val rounded = MoneyMath.roundCents(limitAmount)
        db.withTransaction {
            val existing = dao.findBudget(ledgerId, monthKey, categoryId)
            if (existing != null) {
                dao.updateBudget(existing.copy(limitAmount = rounded))
            } else {
                dao.insertBudget(BudgetEntity(ledgerId = ledgerId, monthKey = monthKey, categoryId = categoryId, limitAmount = rounded))
            }
        }
        return secureStore.unlockBadge("budget_guard")
    }

    suspend fun deleteBudget(budget: BudgetEntity) = dao.deleteBudget(budget)

    // Recurring Rules
    suspend fun addRecurringRule(rule: RecurringRuleEntity) =
        dao.insertRecurringRule(rule.copy(amount = MoneyMath.roundCents(rule.amount)))

    suspend fun updateRecurringRule(rule: RecurringRuleEntity) = dao.updateRecurringRule(rule)
    suspend fun deleteRecurringRule(rule: RecurringRuleEntity) = dao.deleteRecurringRule(rule)

    suspend fun processDueRecurringRules(): Int {
        val cal = Calendar.getInstance()
        val currentMonthKey = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(cal.time)
        val todayDom = cal.get(Calendar.DAY_OF_MONTH)
        var executed = 0
        db.withTransaction {
            val rules = dao.getEnabledRecurringRules()
            for (rule in rules) {
                if (rule.autoLog && rule.lastTriggeredMonth != currentMonthKey && todayDom >= rule.dayOfMonth) {
                    val tx = normalizeTx(
                        TransactionEntity(
                            ledgerId = rule.ledgerId,
                            accountId = rule.accountId,
                            type = rule.type,
                            amountCny = rule.amount,
                            originalAmount = rule.amount,
                            currencyCode = "CNY",
                            exchangeRate = 1.0,
                            categoryId = rule.categoryId,
                            note = "[周期自动] ${rule.title}",
                            timestamp = System.currentTimeMillis(),
                            entrySource = "RECURRING"
                        )
                    )
                    dao.insertTransaction(tx)
                    applyBalanceDelta(tx, sign = 1.0)
                    dao.updateRecurringRule(rule.copy(lastTriggeredMonth = currentMonthKey))
                    executed++
                }
            }
        }
        return executed
    }

    // Savings Goals
    suspend fun addSavingsGoal(title: String, target: Double, accentHex: Long, note: String) {
        dao.insertSavingsGoal(
            SavingsGoalEntity(
                title = title.trim(),
                targetAmount = MoneyMath.roundCents(target),
                accentHex = accentHex,
                note = note.trim()
            )
        )
    }

    suspend fun depositToGoal(goal: SavingsGoalEntity, amount: Double): Boolean {
        val nextAmount = MoneyMath.roundCents((goal.currentAmount + amount).coerceAtLeast(0.0))
        val nowAchieved = nextAmount >= goal.targetAmount && goal.targetAmount > 0
        dao.updateSavingsGoal(goal.copy(currentAmount = nextAmount, achieved = nowAchieved))
        return if (nowAchieved) secureStore.unlockBadge("goal_achiever") else false
    }

    suspend fun deleteSavingsGoal(goal: SavingsGoalEntity) = dao.deleteSavingsGoal(goal)

    // Savings Challenges
    suspend fun toggleChallengeStep(challenge: SavingsChallengeEntity, stepIndex: Int) {
        val amounts = challenge.stepAmountsCsv.split(",").mapNotNull { it.toDoubleOrNull() }
        val completed = challenge.completedStepsCsv.split(",").mapNotNull { it.toIntOrNull() }.toMutableSet()
        if (completed.contains(stepIndex)) completed.remove(stepIndex) else completed.add(stepIndex)
        val total = MoneyMath.roundCents(completed.sumOf { idx -> amounts.getOrElse(idx) { 0.0 } })
        dao.updateSavingsChallenge(
            challenge.copy(
                completedStepsCsv = completed.sorted().joinToString(","),
                totalSaved = total
            )
        )
    }

    // Pending Auto Records (strictly atomic so notification tap & in-app tap can never double-book)
    suspend fun enqueuePendingAutoRecord(record: PendingAutoRecordEntity): Long =
        dao.insertPendingAutoRecord(record)

    suspend fun confirmPendingAutoRecord(
        recordId: Long,
        ledgerIdOverride: Long? = null,
        accountIdOverride: Long? = null
    ): Pair<Int, List<String>>? {
        val confirmedTx = db.withTransaction {
            val pending = dao.getPendingAutoRecordById(recordId) ?: return@withTransaction null
            val ledgers = dao.getLedgersOnce()
            val accounts = dao.getAccountsOnce()
            val targetLedgerId = ledgerIdOverride ?: ledgers.firstOrNull { it.isDefault }?.id ?: ledgers.firstOrNull()?.id ?: 1L
            val matchedAccount = accounts.firstOrNull { acc ->
                pending.accountHint.isNotBlank() && acc.name.contains(pending.accountHint, ignoreCase = true)
            } ?: accounts.firstOrNull()
            val targetAccountId = accountIdOverride ?: matchedAccount?.id ?: 1L

            val tx = normalizeTx(
                TransactionEntity(
                    ledgerId = targetLedgerId,
                    accountId = targetAccountId,
                    type = pending.type,
                    amountCny = pending.amount,
                    originalAmount = pending.amount,
                    currencyCode = "CNY",
                    exchangeRate = 1.0,
                    categoryId = pending.categoryId,
                    note = pending.merchant.ifBlank { pending.sourceApp },
                    timestamp = pending.createdAt,
                    entrySource = "AUTO_NOTIFY"
                )
            )
            dao.insertTransaction(tx)
            applyBalanceDelta(tx, sign = 1.0)
            dao.deletePendingAutoRecordById(recordId)
            tx
        } ?: return null

        val todayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val cal = Calendar.getInstance()
        val today = todayFmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = todayFmt.format(cal.time)
        val totalCount = dao.getTransactionCount()
        val badges = mutableSetOf("first_record", "auto_master")
        if (totalCount >= 10) badges.add("asset_pilot")
        return secureStore.updateStreakAndBadges(today, yesterday, badges)
    }

    suspend fun dismissPendingAutoRecord(recordId: Long) = dao.deletePendingAutoRecordById(recordId)

    // Export CSV (UTF-8 BOM for clean Excel Chinese display)
    suspend fun buildCsvExport(): String {
        val ledgers = dao.getLedgersOnce().associateBy { it.id }
        val accounts = dao.getAccountsOnce().associateBy { it.id }
        val txs = dao.getAllTransactionsOnce()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("日期时间,账本,收支类型,分类,折算人民币(CNY),原币种,原金额,资金账户,备注,来源,报销/AA状态")
        txs.forEach { tx ->
            val ledgerName = ledgers[tx.ledgerId]?.name ?: "默认账本"
            val accountName = accounts[tx.accountId]?.name ?: "默认账户"
            val catName = FinanceCatalog.findCategory(tx.categoryId).name
            val typeCn = when (tx.type) {
                "INCOME" -> "收入"
                "TRANSFER" -> "转账"
                else -> "支出"
            }
            val safeNote = tx.note.replace(",", "，").replace("\n", " ").replace("\r", " ")
            sb.appendLine(
                "${fmt.format(Date(tx.timestamp))},$ledgerName,$typeCn,$catName," +
                    "${String.format(Locale.US, "%.2f", tx.amountCny)},${tx.currencyCode}," +
                    "${String.format(Locale.US, "%.2f", tx.originalAmount)},$accountName,$safeNote,${tx.entrySource},${tx.reimburseStatus}"
            )
        }
        return sb.toString()
    }

    // JSON Backup & Restore (v2 format with ledgers + accounts + deduplicated transactions, backward compatible with v1)
    suspend fun buildJsonBackup(): String {
        val root = JSONObject()
        root.put("version", 2)
        root.put("exportedAt", System.currentTimeMillis())

        val ledgersArr = JSONArray()
        dao.getLedgersOnce().forEach { l ->
            ledgersArr.put(JSONObject().apply {
                put("id", l.id)
                put("name", l.name)
                put("accentHex", l.accentHex)
                put("iconKey", l.iconKey)
                put("defaultCurrency", l.defaultCurrency)
                put("isDefault", l.isDefault)
            })
        }
        root.put("ledgers", ledgersArr)

        val accountsArr = JSONArray()
        dao.getAccountsOnce().forEach { a ->
            accountsArr.put(JSONObject().apply {
                put("id", a.id)
                put("name", a.name)
                put("type", a.type)
                put("balance", a.balance)
                put("accentHex", a.accentHex)
                put("iconKey", a.iconKey)
                put("isLiability", a.isLiability)
            })
        }
        root.put("accounts", accountsArr)

        val txArr = JSONArray()
        dao.getAllTransactionsOnce().forEach { tx ->
            txArr.put(JSONObject().apply {
                put("ledgerId", tx.ledgerId)
                put("accountId", tx.accountId)
                if (tx.targetAccountId != null) put("targetAccountId", tx.targetAccountId)
                put("type", tx.type)
                put("amountCny", tx.amountCny)
                put("originalAmount", tx.originalAmount)
                put("currencyCode", tx.currencyCode)
                put("exchangeRate", tx.exchangeRate)
                put("categoryId", tx.categoryId)
                put("note", tx.note)
                put("timestamp", tx.timestamp)
                put("entrySource", tx.entrySource)
                put("reimburseStatus", tx.reimburseStatus)
                put("splitAmount", tx.splitAmount)
            })
        }
        root.put("transactions", txArr)
        return root.toString(2)
    }

    suspend fun restoreFromJsonBackup(jsonStr: String): Int {
        val root = JSONObject(jsonStr)
        val arr = root.optJSONArray("transactions") ?: return 0
        return db.withTransaction {
            // Optional v2 ledgers & accounts restore with oldId -> localId mapping
            val ledgerIdMap = mutableMapOf<Long, Long>()
            val existingLedgersByName = dao.getLedgersOnce().associateBy { it.name }.toMutableMap()
            root.optJSONArray("ledgers")?.let { lArr ->
                for (i in 0 until lArr.length()) {
                    val obj = lArr.optJSONObject(i) ?: continue
                    val oldId = obj.optLong("id", -1L)
                    val name = obj.optString("name", "").trim()
                    if (name.isBlank()) continue
                    val existing = existingLedgersByName[name]
                    val localId = if (existing != null) {
                        existing.id
                    } else {
                        val newLedger = LedgerEntity(
                            name = name,
                            accentHex = obj.optLong("accentHex", 0xFF9A7B4F),
                            iconKey = obj.optString("iconKey", "daily"),
                            defaultCurrency = obj.optString("defaultCurrency", "CNY"),
                            isDefault = false
                        )
                        val insertedId = dao.insertLedger(newLedger)
                        existingLedgersByName[name] = newLedger.copy(id = insertedId)
                        insertedId
                    }
                    if (oldId > 0L) ledgerIdMap[oldId] = localId
                }
            }

            val accountIdMap = mutableMapOf<Long, Long>()
            val existingAccountsByName = dao.getAccountsOnce().associateBy { it.name }.toMutableMap()
            root.optJSONArray("accounts")?.let { aArr ->
                for (i in 0 until aArr.length()) {
                    val obj = aArr.optJSONObject(i) ?: continue
                    val oldId = obj.optLong("id", -1L)
                    val name = obj.optString("name", "").trim()
                    if (name.isBlank()) continue
                    val existing = existingAccountsByName[name]
                    val localId = if (existing != null) {
                        existing.id
                    } else {
                        val newAccount = AccountEntity(
                            name = name,
                            type = obj.optString("type", "WALLET"),
                            balance = MoneyMath.roundCents(obj.optDouble("balance", 0.0)),
                            accentHex = obj.optLong("accentHex", 0xFF495666),
                            iconKey = obj.optString("iconKey", "wallet"),
                            isLiability = obj.optBoolean("isLiability", false)
                        )
                        val insertedId = dao.insertAccount(newAccount)
                        existingAccountsByName[name] = newAccount.copy(id = insertedId)
                        insertedId
                    }
                    if (oldId > 0L) accountIdMap[oldId] = localId
                }
            }

            val ledgers = dao.getLedgersOnce()
            val accounts = dao.getAccountsOnce()
            val fallbackLedgerId = ledgers.firstOrNull { it.isDefault }?.id ?: ledgers.firstOrNull()?.id ?: 1L
            val fallbackAccountId = accounts.firstOrNull()?.id ?: 1L
            val validLedgerIds = ledgers.map { it.id }.toSet()
            val validAccountIds = accounts.map { it.id }.toSet()

            // Deduplicate against already persisted transactions
            val existingKeys = dao.getAllTransactionsOnce()
                .map { "${it.timestamp}_${it.type}_${MoneyMath.roundCents(it.amountCny)}_${it.note}" }
                .toMutableSet()

            var imported = 0
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawLedgerId = obj.optLong("ledgerId", fallbackLedgerId)
                val mappedLedgerId = ledgerIdMap[rawLedgerId] ?: rawLedgerId.takeIf { it in validLedgerIds } ?: fallbackLedgerId
                val rawAccountId = obj.optLong("accountId", fallbackAccountId)
                val mappedAccountId = accountIdMap[rawAccountId] ?: rawAccountId.takeIf { it in validAccountIds } ?: fallbackAccountId
                val mappedTargetId = if (obj.has("targetAccountId")) {
                    val rawT = obj.optLong("targetAccountId", -1L)
                    (accountIdMap[rawT] ?: rawT.takeIf { it in validAccountIds })?.takeIf { it != mappedAccountId }
                } else null

                val amountCny = MoneyMath.roundCents(obj.optDouble("amountCny", 0.0))
                if (amountCny <= 0.0) continue
                val ts = obj.optLong("timestamp", System.currentTimeMillis())
                val type = obj.optString("type", "EXPENSE")
                val note = obj.optString("note", "")
                val key = "${ts}_${type}_${amountCny}_${note}"
                if (!existingKeys.add(key)) continue

                val tx = normalizeTx(
                    TransactionEntity(
                        ledgerId = mappedLedgerId,
                        accountId = mappedAccountId,
                        targetAccountId = mappedTargetId,
                        type = type,
                        amountCny = amountCny,
                        originalAmount = obj.optDouble("originalAmount", amountCny),
                        currencyCode = obj.optString("currencyCode", "CNY"),
                        exchangeRate = obj.optDouble("exchangeRate", 1.0),
                        categoryId = obj.optString("categoryId", "other_exp"),
                        note = note,
                        timestamp = ts,
                        entrySource = obj.optString("entrySource", "MANUAL"),
                        reimburseStatus = obj.optString("reimburseStatus", "NONE"),
                        splitAmount = obj.optDouble("splitAmount", 0.0)
                    )
                )
                dao.insertTransaction(tx)
                applyBalanceDelta(tx, sign = 1.0)
                imported++
            }
            imported
        }
    }

    /**
     * Cross-device atomic Firestore snapshot merge that remaps remote `localId`s to this device's
     * matched Room ledger/account IDs by name, preventing cross-device ID collisions.
     */
    suspend fun mergeCloudSnapshot(bundle: com.example.firebase.CloudSnapshotBundle): Int {
        return db.withTransaction {
            val ledgerIdMap = mutableMapOf<Long, Long>()
            if (bundle.ledgers.isNotEmpty()) {
                val existingByName = dao.getLedgersOnce().associateBy { it.name }.toMutableMap()
                bundle.ledgers.forEach { cl ->
                    val name = cl.name.trim()
                    if (name.isNotBlank()) {
                        val existing = existingByName[name]
                        val resolvedId = if (existing != null) {
                            existing.id
                        } else {
                            val newLedger = LedgerEntity(
                                name = name,
                                accentHex = cl.accentHex,
                                iconKey = cl.iconKey,
                                defaultCurrency = cl.defaultCurrency,
                                isDefault = false
                            )
                            val newId = dao.insertLedger(newLedger)
                            existingByName[name] = newLedger.copy(id = newId)
                            newId
                        }
                        if (cl.localId > 0L) ledgerIdMap[cl.localId] = resolvedId
                    }
                }
            }

            val accountIdMap = mutableMapOf<Long, Long>()
            if (bundle.accounts.isNotEmpty()) {
                val existingAccounts = dao.getAccountsOnce().associateBy { it.name }.toMutableMap()
                bundle.accounts.forEach { ca ->
                    val name = ca.name.trim()
                    if (name.isNotBlank()) {
                        val match = existingAccounts[name]
                        val resolvedId = if (match == null) {
                            val newAccount = AccountEntity(
                                name = name,
                                type = ca.type,
                                balance = MoneyMath.roundCents(ca.balance),
                                accentHex = ca.accentHex,
                                iconKey = ca.iconKey,
                                isLiability = ca.liability
                            )
                            val newId = dao.insertAccount(newAccount)
                            existingAccounts[name] = newAccount.copy(id = newId)
                            newId
                        } else {
                            dao.updateAccount(match.copy(balance = MoneyMath.roundCents(ca.balance)))
                            match.id
                        }
                        if (ca.localId > 0L) accountIdMap[ca.localId] = resolvedId
                    }
                }
            }

            if (bundle.savingsGoals.isNotEmpty()) {
                val existingGoals = dao.getSavingsGoalsOnce().map { it.title }.toSet()
                bundle.savingsGoals.forEach { cg ->
                    if (cg.title.isNotBlank() && cg.title !in existingGoals) {
                        dao.insertSavingsGoal(
                            SavingsGoalEntity(
                                title = cg.title,
                                targetAmount = MoneyMath.roundCents(cg.targetAmount),
                                currentAmount = MoneyMath.roundCents(cg.currentAmount),
                                accentHex = cg.accentHex,
                                note = cg.note,
                                achieved = cg.achieved
                            )
                        )
                    }
                }
            }

            val allLedgers = dao.getLedgersOnce()
            val allAccounts = dao.getAccountsOnce()
            val validLedgerIds = allLedgers.map { it.id }.toSet()
            val validAccountIds = allAccounts.map { it.id }.toSet()
            val fallbackLedger = allLedgers.firstOrNull { it.isDefault }?.id ?: allLedgers.firstOrNull()?.id ?: 1L
            val fallbackAccount = allAccounts.firstOrNull()?.id ?: 1L

            if (bundle.budgets.isNotEmpty()) {
                bundle.budgets.forEach { cb ->
                    val targetLedger = ledgerIdMap[cb.ledgerId] ?: cb.ledgerId.takeIf { it in validLedgerIds } ?: fallbackLedger
                    val existing = dao.findBudget(targetLedger, cb.monthKey, cb.categoryId)
                    if (existing != null) {
                        dao.updateBudget(existing.copy(limitAmount = MoneyMath.roundCents(cb.limitAmount)))
                    } else {
                        dao.insertBudget(
                            BudgetEntity(
                                ledgerId = targetLedger,
                                monthKey = cb.monthKey,
                                categoryId = cb.categoryId,
                                limitAmount = MoneyMath.roundCents(cb.limitAmount)
                            )
                        )
                    }
                }
            }

            val existingTxKeys = dao.getAllTransactionsOnce()
                .map { "${it.timestamp}_${it.type}_${MoneyMath.roundCents(it.amountCny)}_${it.note}" }
                .toMutableSet()

            var mergedCount = 0
            bundle.transactions.forEach { ct ->
                val roundedAmt = MoneyMath.roundCents(ct.amountCny)
                val key = "${ct.recordedAtMs}_${ct.type}_${roundedAmt}_${ct.note}"
                if (roundedAmt > 0.0 && existingTxKeys.add(key)) {
                    val mappedLedger = ledgerIdMap[ct.ledgerId] ?: ct.ledgerId.takeIf { it in validLedgerIds } ?: fallbackLedger
                    val mappedAccount = accountIdMap[ct.accountId] ?: ct.accountId.takeIf { it in validAccountIds } ?: fallbackAccount
                    val mappedTarget = ct.targetAccountId?.let { rawT ->
                        (accountIdMap[rawT] ?: rawT.takeIf { it in validAccountIds })?.takeIf { it != mappedAccount }
                    }
                    dao.insertTransaction(
                        normalizeTx(
                            TransactionEntity(
                                ledgerId = mappedLedger,
                                accountId = mappedAccount,
                                targetAccountId = mappedTarget,
                                type = ct.type,
                                amountCny = roundedAmt,
                                originalAmount = ct.originalAmount,
                                currencyCode = ct.currencyCode,
                                exchangeRate = ct.exchangeRate,
                                categoryId = ct.categoryId,
                                note = ct.note,
                                timestamp = ct.recordedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                entrySource = ct.entrySource,
                                reimburseStatus = ct.reimburseStatus,
                                splitAmount = ct.splitAmount
                            )
                        )
                    )
                    mergedCount++
                }
            }
            mergedCount
        }
    }
}
