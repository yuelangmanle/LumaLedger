package com.example.data

import androidx.room.withTransaction
import com.example.firebase.CloudSnapshotBundle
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
    val quickTemplates: Flow<List<QuickTemplateEntity>> = dao.observeQuickTemplates()
    val preferences: Flow<UserPreferencesState> = secureStore.preferencesFlow

    suspend fun ensureSeedData() {
        db.withTransaction {
            if (dao.getLedgersOnce().isEmpty()) {
                dao.insertLedger(LedgerEntity(name = "日常账本", accentHex = 0xFF9A7B4F, iconKey = "daily", defaultCurrency = "CNY", isDefault = true))
                dao.insertLedger(LedgerEntity(name = "旅行账本", accentHex = 0xFF3A6B6E, iconKey = "travel", defaultCurrency = "JPY", isDefault = false))
                dao.insertLedger(LedgerEntity(name = "合租账本", accentHex = 0xFF495666, iconKey = "home", defaultCurrency = "CNY", isDefault = false))
            }
            val existingAccounts = dao.getAccountsOnce()
            if (existingAccounts.isEmpty()) {
                dao.insertAccount(AccountEntity(name = "微信钱包", type = "WALLET", balance = 0.0, accentHex = 0xFF287050, iconKey = "wechat"))
                dao.insertAccount(AccountEntity(name = "支付宝", type = "WALLET", balance = 0.0, accentHex = 0xFF3C5F80, iconKey = "alipay"))
                dao.insertAccount(AccountEntity(name = "招商储蓄卡", type = "BANK", balance = 0.0, accentHex = 0xFF495666, iconKey = "bank"))
                dao.insertAccount(AccountEntity(name = "现金零钱", type = "CASH", balance = 0.0, accentHex = 0xFF9A7B4F, iconKey = "cash"))
                dao.insertAccount(AccountEntity(name = "信用卡", type = "CREDIT", balance = 0.0, accentHex = 0xFFB84437, iconKey = "credit", isLiability = true))
                dao.insertAccount(AccountEntity(name = "其他账户", type = "OTHER", balance = 0.0, accentHex = 0xFF6B7280, iconKey = "other"))
            } else if (existingAccounts.none { it.type == "OTHER" || it.name == "其他账户" }) {
                dao.insertAccount(AccountEntity(name = "其他账户", type = "OTHER", balance = 0.0, accentHex = 0xFF6B7280, iconKey = "other"))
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
            if (dao.getQuickTemplatesOnce().isEmpty() && dao.getTransactionCount() == 0) {
                val allLedgers = dao.getLedgersOnce()
                val allAccounts = dao.getAccountsOnce()
                val defaultLedgerId = allLedgers.firstOrNull { it.isDefault }?.id ?: allLedgers.firstOrNull()?.id ?: 1L
                val defaultAccId = allAccounts.firstOrNull()?.id ?: 1L
                val alipayId = allAccounts.firstOrNull { it.iconKey == "alipay" }?.id ?: defaultAccId
                dao.insertQuickTemplate(
                    QuickTemplateEntity(
                        title = "早午简餐",
                        ledgerId = defaultLedgerId,
                        accountId = defaultAccId,
                        type = "EXPENSE",
                        amount = 25.0,
                        categoryId = "food",
                        tagsCsv = "工作日",
                        note = "工作餐简餐"
                    )
                )
                dao.insertQuickTemplate(
                    QuickTemplateEntity(
                        title = "咖啡饮品",
                        ledgerId = defaultLedgerId,
                        accountId = alipayId,
                        type = "EXPENSE",
                        amount = 18.0,
                        categoryId = "drink",
                        tagsCsv = "提神",
                        note = "美式/拿铁"
                    )
                )
                dao.insertQuickTemplate(
                    QuickTemplateEntity(
                        title = "地铁通勤",
                        ledgerId = defaultLedgerId,
                        accountId = alipayId,
                        type = "EXPENSE",
                        amount = 6.0,
                        categoryId = "transport",
                        tagsCsv = "通勤",
                        note = "日常地铁公交"
                    )
                )
                dao.insertQuickTemplate(
                    QuickTemplateEntity(
                        title = "日用买菜",
                        ledgerId = defaultLedgerId,
                        accountId = defaultAccId,
                        type = "EXPENSE",
                        amount = 48.0,
                        categoryId = "shopping",
                        tagsCsv = "居家",
                        note = "商超生鲜补货"
                    )
                )
            }
        }
    }

    suspend fun addTransaction(tx: TransactionEntity): Pair<TransactionEntity, Pair<Int, List<String>>> {
        val normalized = normalizeTx(tx)
        var insertedId = normalized.id
        val totalCount = db.withTransaction {
            insertedId = dao.insertTransaction(normalized)
            applyBalanceDelta(normalized, sign = 1.0)
            dao.getTransactionCount()
        }

        val badges = buildBadgesForEntry(normalized.entrySource, totalCount)
        val streakResult = updateStreakNow(badges)
        return normalized.copy(id = insertedId) to streakResult
    }

    suspend fun addTransactionsBatch(txs: List<TransactionEntity>): Pair<Int, List<String>> {
        if (txs.isEmpty()) return 1 to emptyList()
        val normalizedList = txs.map(::normalizeTx).filter { it.amountCny > 0.0 }
        if (normalizedList.isEmpty()) return 1 to emptyList()

        val totalCount = db.withTransaction {
            dao.insertTransactions(normalizedList)
            applyAggregatedBalanceDeltas(normalizedList, sign = 1.0)
            dao.getTransactionCount()
        }

        val badges = mutableSetOf("first_record")
        if (normalizedList.any { it.entrySource in listOf("AI_SINGLE", "AI_BATCH", "SHARE") }) badges.add("ai_pioneer")
        if (normalizedList.any { it.entrySource in listOf("AUTO_NOTIFY", "BACK_TAP", "GESTURE") }) badges.add("auto_master")
        if (totalCount >= 10) badges.add("asset_pilot")
        return updateStreakNow(badges)
    }

    suspend fun updateTransaction(oldTx: TransactionEntity, newTx: TransactionEntity) {
        val normalizedNew = normalizeTx(newTx)
        db.withTransaction {
            val persisted = dao.getTransactionById(oldTx.id) ?: oldTx
            applyBalanceDelta(persisted, sign = -1.0)

            // Keep refund link invariants consistent when amounts or types change
            val finalNew = if (persisted.type == "EXPENSE" && normalizedNew.type != "EXPENSE") {
                dao.clearRefundTargetLinks(persisted.id)
                normalizedNew.copy(refundedAmountCny = 0.0)
            } else if (normalizedNew.type == "EXPENSE") {
                normalizedNew.copy(
                    refundedAmountCny = MoneyMath.roundCents(
                        persisted.refundedAmountCny.coerceIn(0.0, normalizedNew.amountCny)
                    )
                )
            } else {
                normalizedNew
            }

            if (persisted.type == "REFUND" && persisted.refundTargetTxId != null) {
                val deltaRefund = if (finalNew.type == "REFUND" && finalNew.refundTargetTxId == persisted.refundTargetTxId) {
                    MoneyMath.roundCents(finalNew.amountCny - persisted.amountCny)
                } else {
                    -persisted.amountCny
                }
                if (deltaRefund != 0.0) {
                    dao.getTransactionById(persisted.refundTargetTxId)?.let { target ->
                        val nextRefunded = MoneyMath.roundCents(
                            (target.refundedAmountCny + deltaRefund).coerceIn(0.0, target.amountCny)
                        )
                        dao.updateTransaction(target.copy(refundedAmountCny = nextRefunded))
                    }
                }
            }

            dao.updateTransaction(finalNew)
            applyBalanceDelta(finalNew, sign = 1.0)
        }
    }

    suspend fun updateTransactionJournalAndMedia(
        txId: Long,
        journalBody: String,
        mediaAttachmentsJson: String
    ): TransactionEntity? {
        return db.withTransaction {
            val fresh = dao.getTransactionById(txId) ?: return@withTransaction null
            val updated = fresh.copy(
                journalBody = journalBody.trim(),
                mediaAttachmentsJson = mediaAttachmentsJson,
                memoryUpdatedAt = System.currentTimeMillis()
            )
            dao.updateTransaction(updated)
            updated
        }
    }

    suspend fun migrateMediaVaultLocation(
        vaultManager: com.example.media.MediaVaultManager,
        targetTreeUriStr: String
    ): Int {
        val txsWithMedia = dao.getAllTransactionsOnce().filter { it.mediaAttachmentsJson.isNotBlank() }
        val allAttachments = txsWithMedia.flatMap { it.parsedMediaAttachments }
        if (allAttachments.isEmpty()) {
            if (targetTreeUriStr.isNotBlank()) {
                runCatching { vaultManager.ensureSafNoMedia(android.net.Uri.parse(targetTreeUriStr)) }
            } else {
                vaultManager.internalVaultRoot()
            }
            secureStore.setMediaVaultTreeUri(targetTreeUriStr)
            return 0
        }
        val (migratedMap, count) = vaultManager.migrateAttachments(allAttachments, targetTreeUriStr)
        if (migratedMap.isNotEmpty()) {
            db.withTransaction {
                val freshTxs = dao.getTransactionsByIds(txsWithMedia.map { it.id })
                val updatedList = freshTxs.mapNotNull { tx ->
                    val atts = tx.parsedMediaAttachments
                    if (atts.none { it.id in migratedMap }) return@mapNotNull null
                    val nextAtts = atts.map { migratedMap[it.id] ?: it }
                    tx.copy(mediaAttachmentsJson = com.example.media.TransactionMediaCodec.encode(nextAtts))
                }
                if (updatedList.isNotEmpty()) {
                    dao.updateTransactions(updatedList)
                }
            }
        }
        secureStore.setMediaVaultTreeUri(targetTreeUriStr)
        return count
    }

    suspend fun replaceCompressedAttachments(
        updatedById: Map<String, com.example.media.TransactionMediaAttachment>
    ): Int {
        if (updatedById.isEmpty()) return 0
        val nowMs = System.currentTimeMillis()
        return db.withTransaction {
            val txsWithMedia = dao.getAllTransactionsOnce().filter { it.mediaAttachmentsJson.isNotBlank() }
            val updatedList = txsWithMedia.mapNotNull { tx ->
                val atts = tx.parsedMediaAttachments
                if (atts.none { it.id in updatedById }) return@mapNotNull null
                val nextAtts = atts.map { updatedById[it.id] ?: it }
                tx.copy(
                    mediaAttachmentsJson = com.example.media.TransactionMediaCodec.encode(nextAtts),
                    memoryUpdatedAt = nowMs
                )
            }
            if (updatedList.isNotEmpty()) {
                dao.updateTransactions(updatedList)
            }
            updatedList.size
        }
    }

    /**
     * Detaches the specified media attachment IDs from every referencing transaction, bumps [memoryUpdatedAt],
     * and returns the removed attachments paired with the set of vaultFileNames still referenced elsewhere.
     */
    suspend fun deleteAttachmentsByIds(
        attachmentIds: Set<String>
    ): Pair<List<com.example.media.TransactionMediaAttachment>, Set<String>> {
        if (attachmentIds.isEmpty()) return emptyList<com.example.media.TransactionMediaAttachment>() to emptySet()
        val nowMs = System.currentTimeMillis()
        return db.withTransaction {
            val txsWithMedia = dao.getAllTransactionsOnce().filter { it.mediaAttachmentsJson.isNotBlank() }
            val removed = mutableListOf<com.example.media.TransactionMediaAttachment>()
            val remainingFileNames = HashSet<String>()
            val updatedTxs = mutableListOf<TransactionEntity>()

            for (tx in txsWithMedia) {
                val atts = tx.parsedMediaAttachments
                val (toRemove, toKeep) = atts.partition { it.id in attachmentIds }
                toKeep.forEach { remainingFileNames.add(it.vaultFileName) }
                if (toRemove.isNotEmpty()) {
                    removed.addAll(toRemove)
                    updatedTxs.add(
                        tx.copy(
                            mediaAttachmentsJson = com.example.media.TransactionMediaCodec.encode(toKeep),
                            memoryUpdatedAt = nowMs
                        )
                    )
                }
            }
            if (updatedTxs.isNotEmpty()) {
                dao.updateTransactions(updatedTxs)
            }
            removed to remainingFileNames
        }
    }

    suspend fun deleteTransaction(tx: TransactionEntity) {
        db.withTransaction {
            deletePersistedTxInternal(tx.id)
        }
    }

    private suspend fun deletePersistedTxInternal(txId: Long): Boolean {
        val persisted = dao.getTransactionById(txId) ?: return false
        applyBalanceDelta(persisted, sign = -1.0)
        when (persisted.type) {
            "REFUND" -> {
                persisted.refundTargetTxId?.let { targetId ->
                    dao.getTransactionById(targetId)?.let { target ->
                        val nextRefunded = MoneyMath.roundCents(
                            (target.refundedAmountCny - persisted.amountCny).coerceAtLeast(0.0)
                        )
                        dao.updateTransaction(target.copy(refundedAmountCny = nextRefunded))
                    }
                }
            }
            "EXPENSE" -> {
                dao.clearRefundTargetLinks(persisted.id)
            }
        }
        dao.deleteTransaction(persisted)
        return true
    }

    sealed class RefundOffsetOutcome {
        data class RecordedOffset(val refundTx: TransactionEntity) : RefundOffsetOutcome()
        data class CollapsedShortTermExpense(
            val collapsedExpenseId: Long,
            val collapsedAmountCny: Double,
            val note: String
        ) : RefundOffsetOutcome()
    }

    companion object {
        const val SHORT_TERM_REFUND_WINDOW_MS: Long = 72L * 3600_000L

        /**
         * Returns true when a refund is a 100% full refund back to the exact same account within
         * the short-term purchase window (72h) and no partial refund was previously recorded,
         * meaning cancelling/deleting the original expense leaves a cleaner ledger with exact balances.
         */
        fun shouldCollapseShortTermFullRefund(
            expense: TransactionEntity,
            refundAmountCny: Double,
            receiveAccountId: Long,
            refundTimestampMs: Long
        ): Boolean {
            if (expense.type != "EXPENSE") return false
            if (expense.refundedAmountCny > 0.01) return false
            if (receiveAccountId != expense.accountId) return false
            if (refundAmountCny < expense.amountCny - 0.01) return false
            return kotlin.math.abs(refundTimestampMs - expense.timestamp) <= SHORT_TERM_REFUND_WINDOW_MS
        }
    }

    /**
     * Records a refund that offsets an existing expense without inflating total income or spending.
     * Credits the receiving account balance and increases [TransactionEntity.refundedAmountCny] on the target.
     */
    suspend fun recordRefundOffset(
        originalExpenseId: Long,
        refundAmountCny: Double,
        receiveAccountId: Long,
        note: String = ""
    ): TransactionEntity? {
        return when (
            val outcome = recordRefundOffsetDetailed(
                originalExpenseId = originalExpenseId,
                refundAmountCny = refundAmountCny,
                receiveAccountId = receiveAccountId,
                note = note,
                collapseIfFullShortTerm = false
            )
        ) {
            is RefundOffsetOutcome.RecordedOffset -> outcome.refundTx
            else -> null
        }
    }

    suspend fun recordRefundOffsetDetailed(
        originalExpenseId: Long,
        refundAmountCny: Double,
        receiveAccountId: Long,
        note: String = "",
        collapseIfFullShortTerm: Boolean = true,
        refundTimestampMs: Long = System.currentTimeMillis()
    ): RefundOffsetOutcome? {
        return db.withTransaction {
            val fresh = dao.getTransactionById(originalExpenseId) ?: return@withTransaction null
            if (fresh.type != "EXPENSE") return@withTransaction null
            val maxRefund = MoneyMath.roundCents((fresh.amountCny - fresh.refundedAmountCny).coerceAtLeast(0.0))
            val actualRefund = MoneyMath.roundCents(refundAmountCny.coerceIn(0.0, maxRefund))
            if (actualRefund <= 0.0) return@withTransaction null

            val accounts = dao.getAccountsOnce()
            val safeAccId = accounts.firstOrNull { it.id == receiveAccountId }?.id
                ?: accounts.firstOrNull { it.id == fresh.accountId }?.id
                ?: accounts.firstOrNull()?.id
                ?: return@withTransaction null

            if (collapseIfFullShortTerm &&
                shouldCollapseShortTermFullRefund(
                    expense = fresh,
                    refundAmountCny = actualRefund,
                    receiveAccountId = safeAccId,
                    refundTimestampMs = refundTimestampMs
                )
            ) {
                deletePersistedTxInternal(fresh.id)
                return@withTransaction RefundOffsetOutcome.CollapsedShortTermExpense(
                    collapsedExpenseId = fresh.id,
                    collapsedAmountCny = actualRefund,
                    note = fresh.note
                )
            }

            val updatedRefunded = MoneyMath.roundCents((fresh.refundedAmountCny + actualRefund).coerceAtMost(fresh.amountCny))
            dao.updateTransaction(fresh.copy(refundedAmountCny = updatedRefunded))

            val refundTx = normalizeTx(
                TransactionEntity(
                    ledgerId = fresh.ledgerId,
                    accountId = safeAccId,
                    type = "REFUND",
                    amountCny = actualRefund,
                    originalAmount = actualRefund,
                    currencyCode = "CNY",
                    exchangeRate = 1.0,
                    categoryId = fresh.categoryId,
                    note = note.trim().ifBlank {
                        "退款冲抵：${fresh.note.ifBlank { FinanceCatalog.findCategory(fresh.categoryId).name }}"
                    }.take(200),
                    timestamp = refundTimestampMs,
                    entrySource = "REFUND_OFFSET",
                    tagsCsv = fresh.tagsCsv,
                    refundTargetTxId = fresh.id,
                    refundedAmountCny = 0.0
                )
            )
            val newId = dao.insertTransaction(refundTx)
            applyBalanceDelta(refundTx, sign = 1.0)
            RefundOffsetOutcome.RecordedOffset(refundTx.copy(id = newId))
        }
    }

    // --- Batch Operations for Heavy-User Multi-Select ---

    private suspend fun getTransactionsByIdsChunked(txIds: List<Long>): List<TransactionEntity> {
        val uniqueIds = txIds.distinct()
        if (uniqueIds.isEmpty()) return emptyList()
        if (uniqueIds.size <= 500) return dao.getTransactionsByIds(uniqueIds)
        val result = ArrayList<TransactionEntity>(uniqueIds.size)
        uniqueIds.chunked(500).forEach { chunk ->
            result.addAll(dao.getTransactionsByIds(chunk))
        }
        return result
    }

    suspend fun bulkUpdateCategory(txIds: List<Long>, newCategoryId: String): Int {
        if (txIds.isEmpty()) return 0
        return db.withTransaction {
            val rows = getTransactionsByIdsChunked(txIds)
            val toUpdate = rows.mapNotNull { tx ->
                if (tx.type != "TRANSFER" && tx.categoryId != newCategoryId) {
                    tx.copy(categoryId = newCategoryId)
                } else null
            }
            if (toUpdate.isNotEmpty()) {
                toUpdate.chunked(500).forEach { dao.updateTransactions(it) }
            }
            toUpdate.size
        }
    }

    suspend fun bulkMoveAccount(txIds: List<Long>, newAccountId: Long): Int {
        if (txIds.isEmpty()) return 0
        return db.withTransaction {
            dao.getAccountById(newAccountId) ?: return@withTransaction 0
            val rows = getTransactionsByIdsChunked(txIds)
            val originals = ArrayList<TransactionEntity>(rows.size)
            val updatedList = ArrayList<TransactionEntity>(rows.size)
            rows.forEach { tx ->
                if (tx.accountId != newAccountId) {
                    originals.add(tx)
                    val updated = if (tx.type == "TRANSFER" && tx.targetAccountId == newAccountId) {
                        tx.copy(accountId = newAccountId, targetAccountId = tx.accountId)
                    } else {
                        tx.copy(accountId = newAccountId)
                    }
                    updatedList.add(updated)
                }
            }
            if (updatedList.isNotEmpty()) {
                applyAggregatedBalanceDeltas(originals, sign = -1.0)
                updatedList.chunked(500).forEach { dao.updateTransactions(it) }
                applyAggregatedBalanceDeltas(updatedList, sign = 1.0)
            }
            updatedList.size
        }
    }

    suspend fun bulkAddTags(txIds: List<Long>, tagsToAdd: List<String>): Int {
        val cleanAdd = tagsToAdd.map { it.trim().removePrefix("#").take(24) }.filter { it.isNotBlank() }.distinct()
        if (txIds.isEmpty() || cleanAdd.isEmpty()) return 0
        return db.withTransaction {
            val rows = getTransactionsByIdsChunked(txIds)
            val toUpdate = rows.mapNotNull { tx ->
                val merged = (tx.parsedTags + cleanAdd).distinct().joinToString(",")
                if (merged != tx.tagsCsv) tx.copy(tagsCsv = merged) else null
            }
            if (toUpdate.isNotEmpty()) {
                toUpdate.chunked(500).forEach { dao.updateTransactions(it) }
            }
            toUpdate.size
        }
    }

    suspend fun bulkDeleteTransactions(txIds: List<Long>): Int {
        if (txIds.isEmpty()) return 0
        return db.withTransaction {
            var count = 0
            txIds.distinct().forEach { id ->
                if (deletePersistedTxInternal(id)) count++
            }
            count
        }
    }

    // --- Quick Templates (2-Second One-Tap Recording) ---

    suspend fun addQuickTemplate(template: QuickTemplateEntity): Long {
        val safe = template.copy(
            title = template.title.trim().ifBlank { FinanceCatalog.findCategory(template.categoryId).name }.take(32),
            amount = MoneyMath.roundCents(template.amount.coerceAtLeast(0.01)),
            tagsCsv = normalizeTagsCsv(template.tagsCsv),
            note = template.note.trim().take(120)
        )
        return dao.insertQuickTemplate(safe)
    }

    suspend fun deleteQuickTemplate(template: QuickTemplateEntity) =
        dao.deleteQuickTemplate(template)

    suspend fun executeQuickTemplate(
        template: QuickTemplateEntity,
        activeLedgerId: Long
    ): Pair<TransactionEntity, Pair<Int, List<String>>>? {
        val createdTx = db.withTransaction {
            val freshTemplate = dao.getQuickTemplateById(template.id) ?: template
            val ledgers = dao.getLedgersOnce()
            val accounts = dao.getAccountsOnce()
            val targetLedgerId = ledgers.firstOrNull { it.id == activeLedgerId }?.id
                ?: ledgers.firstOrNull { it.id == freshTemplate.ledgerId }?.id
                ?: ledgers.firstOrNull()?.id
                ?: return@withTransaction null
            val targetAccountId = accounts.firstOrNull { it.id == freshTemplate.accountId }?.id
                ?: accounts.firstOrNull()?.id
                ?: return@withTransaction null

            val rate = FinanceCatalog.findCurrency(freshTemplate.currencyCode).defaultRateToCny
            val amountCny = MoneyMath.roundCents(freshTemplate.amount * rate)
            val tx = normalizeTx(
                TransactionEntity(
                    ledgerId = targetLedgerId,
                    accountId = targetAccountId,
                    type = if (freshTemplate.type == "INCOME") "INCOME" else "EXPENSE",
                    amountCny = amountCny,
                    originalAmount = MoneyMath.roundCents(freshTemplate.amount),
                    currencyCode = freshTemplate.currencyCode,
                    exchangeRate = rate,
                    categoryId = freshTemplate.categoryId,
                    note = freshTemplate.note.ifBlank { freshTemplate.title },
                    timestamp = System.currentTimeMillis(),
                    entrySource = "TEMPLATE",
                    tagsCsv = freshTemplate.tagsCsv
                )
            )
            val newId = dao.insertTransaction(tx)
            applyBalanceDelta(tx, sign = 1.0)
            dao.updateQuickTemplate(
                freshTemplate.copy(
                    useCount = freshTemplate.useCount + 1,
                    lastUsedAt = System.currentTimeMillis()
                )
            )
            val totalCount = dao.getTransactionCount()
            tx.copy(id = newId) to totalCount
        } ?: return null

        val badges = buildBadgesForEntry(createdTx.first.entrySource, createdTx.second)
        val streakResult = updateStreakNow(badges)
        return createdTx.first to streakResult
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
                entrySource = "REIMBURSE_SETTLE",
                tagsCsv = fresh.tagsCsv
            )
            dao.insertTransaction(refund)
            applyBalanceDelta(refund, sign = 1.0)
            refund
        }
        return refundTx != null
    }

    private fun buildBadgesForEntry(entrySource: String, totalCount: Int): Set<String> {
        val badges = mutableSetOf("first_record")
        if (entrySource in listOf("AI_SINGLE", "AI_BATCH", "SHARE")) badges.add("ai_pioneer")
        if (entrySource in listOf("AUTO_NOTIFY", "BACK_TAP", "GESTURE")) badges.add("auto_master")
        if (totalCount >= 10) badges.add("asset_pilot")
        return badges
    }

    private suspend fun updateStreakNow(badges: Set<String>): Pair<Int, List<String>> {
        val todayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val today = todayFmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = todayFmt.format(cal.time)
        return secureStore.updateStreakAndBadges(today, yesterday, badges)
    }

    private fun normalizeTx(tx: TransactionEntity): TransactionEntity {
        val roundedCny = MoneyMath.roundCents(tx.amountCny.coerceAtLeast(0.0))
        val roundedOrig = MoneyMath.roundCents(tx.originalAmount.coerceAtLeast(0.0))
        val roundedSplit = MoneyMath.roundCents(tx.splitAmount.coerceAtLeast(0.0))
        val safeTarget = if (tx.type == "TRANSFER" && tx.targetAccountId != tx.accountId) tx.targetAccountId else null
        val safeRefundTarget = if (tx.type == "REFUND") tx.refundTargetTxId else null
        val safeRefunded = if (tx.type == "EXPENSE") {
            MoneyMath.roundCents(tx.refundedAmountCny.coerceIn(0.0, roundedCny))
        } else 0.0
        return tx.copy(
            amountCny = roundedCny,
            originalAmount = roundedOrig,
            splitAmount = roundedSplit,
            targetAccountId = safeTarget,
            tagsCsv = normalizeTagsCsv(tx.tagsCsv),
            refundTargetTxId = safeRefundTarget,
            refundedAmountCny = safeRefunded
        )
    }

    private suspend fun applyBalanceDelta(tx: TransactionEntity, sign: Double) {
        if (tx.accountId <= 0L) return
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
            "INCOME", "REFUND" -> {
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

    /**
     * Aggregates per-account balance deltas in integer cents and performs at most 1 SQLite UPDATE
     * per affected account (instead of 2*N queries during batch imports / bulk moves / sync commits).
     */
    private suspend fun applyAggregatedBalanceDeltas(
        txs: List<TransactionEntity>,
        sign: Double,
        skipAccountIds: Set<Long> = emptySet()
    ) {
        if (txs.isEmpty()) return
        val accountsById = dao.getAccountsOnce().associateBy { it.id }
        val deltaCentsByAcc = HashMap<Long, Long>(accountsById.size)
        val signInt = if (sign >= 0.0) 1L else -1L

        fun addDelta(acc: AccountEntity, rawAssetDeltaCents: Long) {
            if (acc.id in skipAccountIds || rawAssetDeltaCents == 0L) return
            val signed = if (acc.isLiability) -rawAssetDeltaCents else rawAssetDeltaCents
            deltaCentsByAcc[acc.id] = (deltaCentsByAcc[acc.id] ?: 0L) + signed
        }

        txs.forEach { tx ->
            if (tx.accountId <= 0L) return@forEach
            val cents = MoneyMath.toCents(tx.amountCny) * signInt
            if (cents == 0L) return@forEach
            when (tx.type) {
                "EXPENSE" -> accountsById[tx.accountId]?.let { addDelta(it, -cents) }
                "INCOME", "REFUND" -> accountsById[tx.accountId]?.let { addDelta(it, cents) }
                "TRANSFER" -> {
                    val targetId = tx.targetAccountId
                    if (targetId != null && targetId != tx.accountId) {
                        val fromAcc = accountsById[tx.accountId]
                        val toAcc = accountsById[targetId]
                        if (fromAcc != null && toAcc != null) {
                            addDelta(fromAcc, -cents)
                            addDelta(toAcc, cents)
                        }
                    }
                }
            }
        }

        deltaCentsByAcc.forEach { (accId, totalCents) ->
            if (totalCents != 0L) {
                dao.adjustAccountBalance(accId, MoneyMath.fromCents(totalCents))
            }
        }
    }

    // Ledgers (safe delete migrates transactions/recurring rules/templates to default ledger so no orphans exist)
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
            dao.reassignTemplatesLedger(ledger.id, fallbackId)
            dao.deleteBudgetsByLedger(ledger.id)
            dao.deleteLedger(ledger)
        }
    }

    // Accounts (prevents deleting the last remaining account and migrates references safely)
    suspend fun createAccount(name: String, type: String, balance: Double, accentHex: Long, iconKey: String, isLiability: Boolean): Long {
        return dao.insertAccount(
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

    suspend fun updateAccount(account: AccountEntity) {
        dao.updateAccount(
            account.copy(
                name = account.name.trim(),
                balance = MoneyMath.roundCents(account.balance)
            )
        )
    }

    suspend fun updateAccountBalance(account: AccountEntity, newBalance: Double) {
        dao.updateAccount(account.copy(balance = MoneyMath.roundCents(newBalance)))
    }

    /**
     * Reconciles a detected real-world account balance into [accountId] (or creates a new account if
     * [accountId] == null) using one of two explicit accounting modes:
     * - [recordDifferenceAsOtherTx] == false: directly updates `AccountEntity.balance` with zero
     *   synthetic transaction (monthly expense/income stats remain unchanged).
     * - [recordDifferenceAsOtherTx] == true: computes exact delta (handling asset vs liability signs)
     *   and atomically creates a real `EXPENSE` (`other_exp`) or `INCOME` (`other_inc`) transaction
     *   that moves the account balance cleanly to [newBalance] so cashflow & balance stay 100% aligned.
     */
    suspend fun reconcileAccountBalance(
        accountId: Long?,
        fallbackAccountName: String,
        isLiability: Boolean,
        newBalance: Double,
        recordDifferenceAsOtherTx: Boolean,
        sourceLabel: String = "主动识别校准"
    ): Pair<AccountEntity, TransactionEntity?> {
        ensureSeedData()
        val roundedTarget = MoneyMath.roundCents(newBalance)
        val existing = accountId?.let { dao.getAccountById(it) }
        if (existing == null) {
            val createdId = createAccount(
                name = fallbackAccountName.trim().ifBlank { "识别账户" },
                type = if (isLiability) "CREDIT" else "BANK",
                balance = roundedTarget,
                accentHex = if (isLiability) 0xFFB84437 else 0xFF3C5F80,
                iconKey = if (isLiability) "credit" else "bank",
                isLiability = isLiability
            )
            val created = dao.getAccountById(createdId) ?: AccountEntity(
                id = createdId,
                name = fallbackAccountName.trim().ifBlank { "识别账户" },
                type = if (isLiability) "CREDIT" else "BANK",
                balance = roundedTarget,
                accentHex = if (isLiability) 0xFFB84437 else 0xFF3C5F80,
                iconKey = if (isLiability) "credit" else "bank",
                isLiability = isLiability
            )
            return created to null
        }

        val plan = com.example.ai.AccountBalanceScreenParser.buildReconciliationPlan(
            oldBalance = existing.balance,
            newBalance = roundedTarget,
            isLiability = existing.isLiability,
            accountName = existing.name
        )

        if (!recordDifferenceAsOtherTx || plan.adjustmentTxType == null || plan.adjustmentAmount < 0.01) {
            val updated = existing.copy(balance = roundedTarget)
            dao.updateAccount(updated)
            return updated to null
        }

        val defaultLedger = dao.getLedgersOnce().firstOrNull { it.isDefault }
            ?: dao.getLedgersOnce().firstOrNull()
        val ledgerId = defaultLedger?.id ?: 1L
        val tx = TransactionEntity(
            ledgerId = ledgerId,
            accountId = existing.id,
            type = plan.adjustmentTxType,
            amountCny = plan.adjustmentAmount,
            originalAmount = plan.adjustmentAmount,
            currencyCode = "CNY",
            exchangeRate = 1.0,
            categoryId = plan.adjustmentCategoryId ?: if (plan.adjustmentTxType == "INCOME") "other_inc" else "other_exp",
            note = "余额校准差额 · ${existing.name}",
            timestamp = System.currentTimeMillis(),
            entrySource = "BALANCE_SYNC",
            tagsCsv = "余额校准,$sourceLabel"
        )
        val (savedTx, _) = addTransaction(tx)
        val refreshed = dao.getAccountById(existing.id) ?: existing.copy(balance = roundedTarget)
        return refreshed to savedTx
    }

    suspend fun deleteAccount(account: AccountEntity): Boolean {
        return db.withTransaction {
            val all = dao.getAccountsOnce()
            if (all.size <= 1) return@withTransaction false
            val fallbackId = all.firstOrNull { it.id != account.id }?.id ?: return@withTransaction false
            dao.reassignTransactionsAccount(account.id, fallbackId)
            dao.reassignTransferTargetsAccount(account.id, fallbackId)
            dao.clearDegenerateSelfTransfers()
            dao.reassignRecurringAccount(account.id, fallbackId)
            dao.reassignTemplatesAccount(account.id, fallbackId)
            dao.deleteAccount(account)
            true
        }
    }

    // Budgets
    suspend fun upsertBudget(
        ledgerId: Long,
        monthKey: String,
        categoryId: String,
        limitAmount: Double,
        rolloverEnabled: Boolean = false
    ): Boolean {
        val rounded = MoneyMath.roundCents(limitAmount)
        db.withTransaction {
            val existing = dao.findBudget(ledgerId, monthKey, categoryId)
            if (existing != null) {
                dao.updateBudget(existing.copy(limitAmount = rounded, rolloverEnabled = rolloverEnabled))
            } else {
                dao.insertBudget(
                    BudgetEntity(
                        ledgerId = ledgerId,
                        monthKey = monthKey,
                        categoryId = categoryId,
                        limitAmount = rounded,
                        rolloverEnabled = rolloverEnabled
                    )
                )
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

    suspend fun processDueRecurringRules(nowMillis: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance(Locale.US).apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
            timeInMillis = nowMillis
        }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val currentMonthKey = String.format(Locale.US, "%04d-%02d", year, month)
        val isoWeekYear = cal.weekYear
        val isoWeek = cal.get(Calendar.WEEK_OF_YEAR)
        val currentWeekKey = String.format(Locale.US, "%04d-W%02d", isoWeekYear, isoWeek)
        val todayDom = cal.get(Calendar.DAY_OF_MONTH)
        val maxDomInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val calDow = cal.get(Calendar.DAY_OF_WEEK)
        val todayMon1 = if (calDow == Calendar.SUNDAY) 7 else (calDow - 1) // 1=Mon..7=Sun

        var executed = 0
        db.withTransaction {
            val rules = dao.getEnabledRecurringRules()
            val newlyCreated = ArrayList<TransactionEntity>()
            for (rule in rules) {
                if (!rule.autoLog) continue
                val isWeekly = rule.frequency.equals("WEEKLY", ignoreCase = true)
                val periodKey = if (isWeekly) currentWeekKey else currentMonthKey
                val due = if (isWeekly) {
                    val targetDow = rule.dayOfMonth.coerceIn(1, 7)
                    rule.lastTriggeredMonth != periodKey && todayMon1 >= targetDow
                } else {
                    // Clamp dayOfMonth (e.g. 31st -> Feb 28/29 or Apr 30) so month-end bills never silently skip!
                    val effectiveDom = rule.dayOfMonth.coerceIn(1, maxDomInMonth)
                    rule.lastTriggeredMonth != periodKey && todayDom >= effectiveDom
                }
                if (due) {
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
                            timestamp = nowMillis,
                            entrySource = "RECURRING"
                        )
                    )
                    newlyCreated.add(tx)
                    dao.updateRecurringRule(rule.copy(lastTriggeredMonth = periodKey))
                    executed++
                }
            }
            if (newlyCreated.isNotEmpty()) {
                dao.insertTransactions(newlyCreated)
                applyAggregatedBalanceDeltas(newlyCreated, sign = 1.0)
            }
        }
        return executed
    }

    data class GoalTransferOutcome(
        val newlyAchieved: Boolean,
        val updatedAmount: Double,
        val flowSummary: String
    )

    data class ChallengeStepOutcome(
        val isNowCompleted: Boolean,
        val stepAmount: Double,
        val flowSummary: String
    )

    // Savings Goals
    suspend fun addSavingsGoal(
        title: String,
        target: Double,
        accentHex: Long,
        note: String
    ): Long = dao.insertSavingsGoal(
        SavingsGoalEntity(
            title = title.trim(),
            targetAmount = MoneyMath.roundCents(target),
            accentHex = accentHex,
            note = note.trim()
        )
    )

    suspend fun updateSavingsGoal(goal: SavingsGoalEntity) {
        val cleanTarget = MoneyMath.roundCents(goal.targetAmount.coerceAtLeast(1.0))
        val cleanCurrent = MoneyMath.roundCents(goal.currentAmount.coerceAtLeast(0.0))
        dao.updateSavingsGoal(
            goal.copy(
                title = goal.title.trim(),
                note = goal.note.trim(),
                targetAmount = cleanTarget,
                currentAmount = cleanCurrent,
                achieved = cleanCurrent >= cleanTarget && cleanTarget > 0.0
            )
        )
    }

    suspend fun depositToGoal(goal: SavingsGoalEntity, amount: Double): Boolean {
        val nextAmount = MoneyMath.roundCents((goal.currentAmount + amount).coerceAtLeast(0.0))
        val nowAchieved = nextAmount >= goal.targetAmount && goal.targetAmount > 0
        dao.updateSavingsGoal(goal.copy(currentAmount = nextAmount, achieved = nowAchieved))
        return if (nowAchieved) secureStore.unlockBadge("goal_achiever") else false
    }

    /**
     * Atomically deposits into or withdraws from [goal], optionally recording a real
     * ledger transaction (`TRANSFER`, `EXPENSE`, or `INCOME`) and updating account balances
     * inside a single Room SQLite transaction.
     */
    suspend fun transferSavingsGoal(
        goal: SavingsGoalEntity,
        amount: Double,
        isWithdraw: Boolean,
        mode: com.example.domain.SavingsFundingMode,
        sourceAccountId: Long?,
        targetAccountId: Long?,
        ledgerId: Long
    ): GoalTransferOutcome {
        val rawAmt = MoneyMath.roundCents(amount.coerceAtLeast(0.0))
        val effectiveAmt = if (isWithdraw) MoneyMath.roundCents(rawAmt.coerceAtMost(goal.currentAmount)) else rawAmt
        if (effectiveAmt <= 0.0) {
            return GoalTransferOutcome(false, goal.currentAmount, "金额无效")
        }

        var newlyAchieved = false
        var updatedAmount = goal.currentAmount
        var flowSummary = "仅更新心愿进度"

        db.withTransaction {
            val allAccounts = dao.getAccountsOnce()
            val srcAcc = sourceAccountId?.let { id -> allAccounts.firstOrNull { it.id == id } }
            val dstAcc = targetAccountId?.let { id -> allAccounts.firstOrNull { it.id == id } }
            val resolvedLedgerId = ledgerId.takeIf { it > 0L }
                ?: dao.getLedgersOnce().firstOrNull { it.isDefault }?.id
                ?: 1L

            val delta = if (isWithdraw) -effectiveAmt else effectiveAmt
            updatedAmount = MoneyMath.roundCents((goal.currentAmount + delta).coerceAtLeast(0.0))
            val nowAchieved = updatedAmount >= goal.targetAmount && goal.targetAmount > 0.0
            newlyAchieved = !goal.achieved && nowAchieved
            dao.updateSavingsGoal(goal.copy(currentAmount = updatedAmount, achieved = nowAchieved))

            val txToInsert: TransactionEntity? = when (mode) {
                com.example.domain.SavingsFundingMode.BOOKKEEPING_ONLY -> {
                    flowSummary = if (isWithdraw) "仅调减心愿进度" else "仅记录心愿进度"
                    null
                }
                com.example.domain.SavingsFundingMode.TRANSFER -> {
                    if (srcAcc != null && dstAcc != null && srcAcc.id != dstAcc.id) {
                        val fromAcc = if (isWithdraw) dstAcc else srcAcc
                        val toAcc = if (isWithdraw) srcAcc else dstAcc
                        flowSummary = "${fromAcc.name} → ${toAcc.name}"
                        TransactionEntity(
                            ledgerId = resolvedLedgerId,
                            accountId = fromAcc.id,
                            targetAccountId = toAcc.id,
                            type = "TRANSFER",
                            amountCny = effectiveAmt,
                            originalAmount = effectiveAmt,
                            currencyCode = "CNY",
                            exchangeRate = 1.0,
                            categoryId = "transfer",
                            note = if (isWithdraw) "心愿取出：${goal.title}" else "心愿存入：${goal.title}",
                            timestamp = System.currentTimeMillis(),
                            entrySource = "SAVINGS_GOAL",
                            tagsCsv = "心愿储蓄"
                        )
                    } else if (srcAcc != null) {
                        flowSummary = if (isWithdraw) "退回至 ${srcAcc.name}" else "从 ${srcAcc.name} 扣款"
                        TransactionEntity(
                            ledgerId = resolvedLedgerId,
                            accountId = srcAcc.id,
                            type = if (isWithdraw) "INCOME" else "EXPENSE",
                            amountCny = effectiveAmt,
                            originalAmount = effectiveAmt,
                            currencyCode = "CNY",
                            exchangeRate = 1.0,
                            categoryId = if (isWithdraw) "other_inc" else "other_exp",
                            note = if (isWithdraw) "心愿取出：${goal.title}" else "心愿存入：${goal.title}",
                            timestamp = System.currentTimeMillis(),
                            entrySource = "SAVINGS_GOAL",
                            tagsCsv = "心愿储蓄"
                        )
                    } else {
                        flowSummary = if (isWithdraw) "仅调减心愿进度" else "仅记录心愿进度"
                        null
                    }
                }
                com.example.domain.SavingsFundingMode.EXPENSE -> {
                    if (srcAcc != null) {
                        flowSummary = if (isWithdraw) "退回至 ${srcAcc.name}" else "从 ${srcAcc.name} 扣款"
                        TransactionEntity(
                            ledgerId = resolvedLedgerId,
                            accountId = srcAcc.id,
                            type = if (isWithdraw) "INCOME" else "EXPENSE",
                            amountCny = effectiveAmt,
                            originalAmount = effectiveAmt,
                            currencyCode = "CNY",
                            exchangeRate = 1.0,
                            categoryId = if (isWithdraw) "other_inc" else "other_exp",
                            note = if (isWithdraw) "心愿取出：${goal.title}" else "心愿存入：${goal.title}",
                            timestamp = System.currentTimeMillis(),
                            entrySource = "SAVINGS_GOAL",
                            tagsCsv = "心愿储蓄"
                        )
                    } else {
                        flowSummary = if (isWithdraw) "仅调减心愿进度" else "仅记录心愿进度"
                        null
                    }
                }
            }

            if (txToInsert != null) {
                val normalized = normalizeTx(txToInsert)
                dao.insertTransaction(normalized)
                applyBalanceDelta(normalized, sign = 1.0)
            }
        }

        if (newlyAchieved) {
            secureStore.unlockBadge("goal_achiever")
        }
        return GoalTransferOutcome(
            newlyAchieved = newlyAchieved,
            updatedAmount = updatedAmount,
            flowSummary = flowSummary
        )
    }

    suspend fun deleteSavingsGoal(goal: SavingsGoalEntity) = dao.deleteSavingsGoal(goal)

    suspend fun createDedicatedSavingsAccount(name: String = "心愿小金库"): AccountEntity {
        val cleanName = name.trim().ifBlank { "心愿小金库" }
        val existing = dao.getAccountsOnce().firstOrNull { it.name == cleanName }
        if (existing != null) return existing
        val entity = AccountEntity(
            name = cleanName,
            type = "BANK",
            balance = 0.0,
            accentHex = 0xFF9A7B4F,
            iconKey = "bank",
            isLiability = false
        )
        val newId = dao.insertAccount(entity)
        return entity.copy(id = newId)
    }

    // Savings Challenges
    suspend fun addSavingsChallenge(challenge: SavingsChallengeEntity): Long =
        dao.insertSavingsChallenge(challenge)

    suspend fun deleteSavingsChallenge(challenge: SavingsChallengeEntity) =
        dao.deleteSavingsChallenge(challenge)

    suspend fun resetSavingsChallenge(challenge: SavingsChallengeEntity) {
        dao.updateSavingsChallenge(
            challenge.copy(
                completedStepsCsv = "",
                totalSaved = 0.0
            )
        )
    }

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

    /**
     * Atomically toggles a challenge step AND books the real account transfer / expense on check-in.
     * On uncheck/undo, cancels and deletes the original check-in transaction directly (offset/vanish)
     * rather than cluttering the ledger with a noisy reverse transaction.
     */
    suspend fun toggleChallengeStepWithFunding(
        challenge: SavingsChallengeEntity,
        stepIndex: Int,
        mode: com.example.domain.SavingsFundingMode,
        sourceAccountId: Long?,
        targetAccountId: Long?,
        ledgerId: Long
    ): ChallengeStepOutcome {
        val amounts = challenge.stepAmountsCsv.split(",").mapNotNull { it.toDoubleOrNull() }
        val stepAmt = MoneyMath.roundCents(amounts.getOrElse(stepIndex) { 0.0 }.coerceAtLeast(0.0))
        val completed = challenge.completedStepsCsv.split(",").mapNotNull { it.toIntOrNull() }.toMutableSet()
        val isNowCompleted = if (completed.contains(stepIndex)) {
            completed.remove(stepIndex)
            false
        } else {
            completed.add(stepIndex)
            true
        }
        val total = MoneyMath.roundCents(completed.sumOf { idx -> amounts.getOrElse(idx) { 0.0 } })
        var flowSummary = if (isNowCompleted) "仅打卡记进度" else "已取消该格打卡进度"

        db.withTransaction {
            dao.updateSavingsChallenge(
                challenge.copy(
                    completedStepsCsv = completed.sorted().joinToString(","),
                    totalSaved = total
                )
            )
            if (stepAmt <= 0.0) {
                return@withTransaction
            }

            val stepLabel = "第${stepIndex + 1}格"
            if (!isNowCompleted) {
                // Undo check-in: cancel & remove the original check-in transaction directly so no clutter remains!
                val exactNote = "存钱挑战打卡：${challenge.title}($stepLabel)"
                val matchedTx = dao.getAllTransactionsOnce()
                    .filter { tx ->
                        tx.entrySource == "SAVINGS_CHALLENGE" && (
                            tx.note == exactNote ||
                                (tx.tagsCsv.contains("存钱挑战") &&
                                    tx.note.contains(challenge.title) &&
                                    tx.note.contains(stepLabel) &&
                                    kotlin.math.abs(tx.amountCny - stepAmt) < 0.01)
                            )
                    }
                    .maxWithOrNull(compareBy<TransactionEntity> { it.timestamp }.thenBy { it.id })
                if (matchedTx != null) {
                    deletePersistedTxInternal(matchedTx.id)
                    flowSummary = "已直接抵消原打卡流水并回滚余额"
                } else {
                    flowSummary = "已取消该格打卡进度（无关联流水需清理）"
                }
                return@withTransaction
            }

            if (mode == com.example.domain.SavingsFundingMode.BOOKKEEPING_ONLY) {
                return@withTransaction
            }

            val allAccounts = dao.getAccountsOnce()
            val srcAcc = sourceAccountId?.let { id -> allAccounts.firstOrNull { it.id == id } }
            val dstAcc = targetAccountId?.let { id -> allAccounts.firstOrNull { it.id == id } }
            val resolvedLedgerId = ledgerId.takeIf { it > 0L }
                ?: dao.getLedgersOnce().firstOrNull { it.isDefault }?.id
                ?: 1L

            val txToInsert: TransactionEntity? = when (mode) {
                com.example.domain.SavingsFundingMode.TRANSFER -> {
                    if (srcAcc != null && dstAcc != null && srcAcc.id != dstAcc.id) {
                        flowSummary = "${srcAcc.name} → ${dstAcc.name}"
                        TransactionEntity(
                            ledgerId = resolvedLedgerId,
                            accountId = srcAcc.id,
                            targetAccountId = dstAcc.id,
                            type = "TRANSFER",
                            amountCny = stepAmt,
                            originalAmount = stepAmt,
                            currencyCode = "CNY",
                            exchangeRate = 1.0,
                            categoryId = "transfer",
                            note = "存钱挑战打卡：${challenge.title}($stepLabel)",
                            timestamp = System.currentTimeMillis(),
                            entrySource = "SAVINGS_CHALLENGE",
                            tagsCsv = "存钱挑战"
                        )
                    } else if (srcAcc != null) {
                        flowSummary = "从 ${srcAcc.name} 扣款"
                        TransactionEntity(
                            ledgerId = resolvedLedgerId,
                            accountId = srcAcc.id,
                            type = "EXPENSE",
                            amountCny = stepAmt,
                            originalAmount = stepAmt,
                            currencyCode = "CNY",
                            exchangeRate = 1.0,
                            categoryId = "other_exp",
                            note = "存钱挑战打卡：${challenge.title}($stepLabel)",
                            timestamp = System.currentTimeMillis(),
                            entrySource = "SAVINGS_CHALLENGE",
                            tagsCsv = "存钱挑战"
                        )
                    } else null
                }
                com.example.domain.SavingsFundingMode.EXPENSE -> {
                    if (srcAcc != null) {
                        flowSummary = "从 ${srcAcc.name} 扣款"
                        TransactionEntity(
                            ledgerId = resolvedLedgerId,
                            accountId = srcAcc.id,
                            type = "EXPENSE",
                            amountCny = stepAmt,
                            originalAmount = stepAmt,
                            currencyCode = "CNY",
                            exchangeRate = 1.0,
                            categoryId = "other_exp",
                            note = "存钱挑战打卡：${challenge.title}($stepLabel)",
                            timestamp = System.currentTimeMillis(),
                            entrySource = "SAVINGS_CHALLENGE",
                            tagsCsv = "存钱挑战"
                        )
                    } else null
                }
                com.example.domain.SavingsFundingMode.BOOKKEEPING_ONLY -> null
            }

            if (txToInsert != null) {
                val normalized = normalizeTx(txToInsert)
                dao.insertTransaction(normalized)
                applyBalanceDelta(normalized, sign = 1.0)
            }
        }

        return ChallengeStepOutcome(
            isNowCompleted = isNowCompleted,
            stepAmount = stepAmt,
            flowSummary = flowSummary
        )
    }

    // Pending Auto Records (strictly atomic so notification tap & in-app tap can never double-book)
    suspend fun enqueuePendingAutoRecord(record: PendingAutoRecordEntity): Long =
        dao.insertPendingAutoRecord(record)

    /**
     * Immediately books a detected payment notification into the ledger (used in zero-touch
     * background auto-accounting mode) and returns the inserted transaction ID so the user
     * can one-tap Undo directly from the system notification shade if it was a false trigger.
     */
    suspend fun bookAutoRecordDirectly(
        record: PendingAutoRecordEntity,
        ledgerIdOverride: Long? = null,
        explicitTags: List<String> = emptyList()
    ): Long {
        val bankAliases = runCatching { secureStore.getPreferencesOnce().accountBankAliases }.getOrDefault(emptyMap())
        val insertedId = db.withTransaction {
            val ledgers = dao.getLedgersOnce()
            val accounts = dao.getAccountsOnce()
            val targetLedgerId = ledgerIdOverride ?: ledgers.firstOrNull { it.isDefault }?.id ?: ledgers.firstOrNull()?.id ?: 1L
            val trimmedHint = record.accountHint.trim()
            val targetAccountId = when {
                trimmedHint == "不记账户" || trimmedHint == "不记录账户" -> TransactionEntity.NO_ACCOUNT_ID
                else -> {
                    val exactAccount = accounts.firstOrNull { it.name.equals(trimmedHint, ignoreCase = true) }
                    if (exactAccount != null) {
                        exactAccount.id
                    } else {
                        val fundingHint = com.example.auto.FundingAccountResolver.extractFundingHint("${record.accountHint} ${record.rawText}")
                            ?: record.accountHint
                        val matchedAccount = com.example.auto.FundingAccountResolver.resolveAccount(
                            fundingHint = fundingHint,
                            platformFallback = record.sourceApp,
                            accounts = accounts,
                            bankAliases = bankAliases
                        ) ?: accounts.firstOrNull()
                        matchedAccount?.id ?: 1L
                    }
                }
            }

            if (record.type == "REFUND") {
                val recent = dao.getAllTransactionsOnce()
                val best = com.example.auto.RefundAutoMatcher.findCandidates(
                    refundAmount = record.amount,
                    merchantOrNote = "${record.merchant} ${record.rawText}",
                    refundTimestampMs = record.createdAt,
                    recentExpenses = recent
                ).firstOrNull()
                if (best != null) {
                    val fresh = best.expenseTx
                    val actualRefund = MoneyMath.roundCents(record.amount.coerceIn(0.0, best.remainingRefundable))
                    if (actualRefund > 0.0) {
                        if (shouldCollapseShortTermFullRefund(fresh, actualRefund, targetAccountId, record.createdAt)) {
                            deletePersistedTxInternal(fresh.id)
                            return@withTransaction 0L
                        }
                        val updatedRefunded = MoneyMath.roundCents((fresh.refundedAmountCny + actualRefund).coerceAtMost(fresh.amountCny))
                        dao.updateTransaction(fresh.copy(refundedAmountCny = updatedRefunded))
                        val refundTx = normalizeTx(
                            TransactionEntity(
                                ledgerId = fresh.ledgerId,
                                accountId = targetAccountId,
                                type = "REFUND",
                                amountCny = actualRefund,
                                originalAmount = actualRefund,
                                currencyCode = "CNY",
                                exchangeRate = 1.0,
                                categoryId = fresh.categoryId,
                                note = "退款冲抵 · ${record.merchant.ifBlank { fresh.note }}".take(200),
                                timestamp = record.createdAt,
                                entrySource = "AUTO_NOTIFY",
                                tagsCsv = fresh.tagsCsv,
                                refundTargetTxId = fresh.id,
                                refundedAmountCny = 0.0
                            )
                        )
                        val rId = dao.insertTransaction(refundTx)
                        applyBalanceDelta(refundTx, sign = 1.0)
                        return@withTransaction rId
                    }
                }
            }

            val autoTagsCsv = if (explicitTags.isNotEmpty()) {
                normalizeTagsCsv(explicitTags.joinToString(","))
            } else {
                com.example.ai.SmartTaggingEngine.inferTags(
                    rawText = "${record.merchant} ${record.rawText}",
                    categoryId = record.categoryId,
                    type = record.type,
                    timestampMillis = record.createdAt
                ).joinToString(",")
            }
            val effectiveType = if (record.type == "REFUND") "INCOME" else record.type
            val tx = normalizeTx(
                TransactionEntity(
                    ledgerId = targetLedgerId,
                    accountId = targetAccountId,
                    type = effectiveType,
                    amountCny = record.amount,
                    originalAmount = record.amount,
                    currencyCode = "CNY",
                    exchangeRate = 1.0,
                    categoryId = if (record.type == "REFUND") "reimburse_in" else record.categoryId,
                    note = record.merchant.ifBlank { record.sourceApp },
                    timestamp = record.createdAt,
                    entrySource = "AUTO_NOTIFY",
                    tagsCsv = autoTagsCsv
                )
            )
            val txId = dao.insertTransaction(tx)
            applyBalanceDelta(tx, sign = 1.0)
            txId
        }
        val totalCount = dao.getTransactionCount()
        val badges = mutableSetOf("first_record", "auto_master")
        if (totalCount >= 10) badges.add("asset_pilot")
        updateStreakNow(badges)
        return insertedId
    }

    /**
     * Atomically reverses and deletes an auto-booked transaction (triggered by notification "误记撤回").
     */
    suspend fun undoAutoBookedTransaction(txId: Long): Boolean {
        if (txId <= 0L) return false
        return db.withTransaction {
            deletePersistedTxInternal(txId)
        }
    }

    suspend fun confirmPendingAutoRecord(
        recordId: Long,
        ledgerIdOverride: Long? = null,
        accountIdOverride: Long? = null
    ): Pair<Int, List<String>>? {
        val booked = confirmPendingAutoRecordReturningTx(recordId, ledgerIdOverride, accountIdOverride)
            ?: return null
        return booked.second
    }

    suspend fun confirmPendingAutoRecordReturningTx(
        recordId: Long,
        ledgerIdOverride: Long? = null,
        accountIdOverride: Long? = null
    ): Pair<Pair<Long, PendingAutoRecordEntity>, Pair<Int, List<String>>>? {
        val bankAliases = runCatching { secureStore.getPreferencesOnce().accountBankAliases }.getOrDefault(emptyMap())
        val inserted = db.withTransaction {
            val pending = dao.getPendingAutoRecordById(recordId) ?: return@withTransaction null
            val ledgers = dao.getLedgersOnce()
            val accounts = dao.getAccountsOnce()
            val targetLedgerId = ledgerIdOverride ?: ledgers.firstOrNull { it.isDefault }?.id ?: ledgers.firstOrNull()?.id ?: 1L
            val fundingHint = com.example.auto.FundingAccountResolver.extractFundingHint("${pending.accountHint} ${pending.rawText}")
                ?: pending.accountHint
            val targetAccountId = when {
                accountIdOverride != null -> accountIdOverride
                pending.accountHint == "不记账户" -> TransactionEntity.NO_ACCOUNT_ID
                else -> com.example.auto.FundingAccountResolver.resolveAccount(
                    fundingHint = fundingHint,
                    platformFallback = pending.sourceApp,
                    accounts = accounts,
                    bankAliases = bankAliases
                )?.id ?: accounts.firstOrNull()?.id ?: TransactionEntity.NO_ACCOUNT_ID
            }

            if (pending.type == "REFUND") {
                val recent = dao.getAllTransactionsOnce()
                val best = com.example.auto.RefundAutoMatcher.findCandidates(
                    refundAmount = pending.amount,
                    merchantOrNote = "${pending.merchant} ${pending.rawText}",
                    refundTimestampMs = pending.createdAt,
                    recentExpenses = recent
                ).firstOrNull()
                if (best != null) {
                    val fresh = best.expenseTx
                    val actualRefund = MoneyMath.roundCents(pending.amount.coerceIn(0.0, best.remainingRefundable))
                    if (actualRefund > 0.0) {
                        if (shouldCollapseShortTermFullRefund(fresh, actualRefund, targetAccountId, pending.createdAt)) {
                            deletePersistedTxInternal(fresh.id)
                            dao.deletePendingAutoRecordById(recordId)
                            return@withTransaction 0L to pending
                        }
                        val updatedRefunded = MoneyMath.roundCents((fresh.refundedAmountCny + actualRefund).coerceAtMost(fresh.amountCny))
                        dao.updateTransaction(fresh.copy(refundedAmountCny = updatedRefunded))
                        val refundTx = normalizeTx(
                            TransactionEntity(
                                ledgerId = fresh.ledgerId,
                                accountId = targetAccountId,
                                type = "REFUND",
                                amountCny = actualRefund,
                                originalAmount = actualRefund,
                                currencyCode = "CNY",
                                exchangeRate = 1.0,
                                categoryId = fresh.categoryId,
                                note = "退款冲抵 · ${pending.merchant.ifBlank { fresh.note }}".take(200),
                                timestamp = pending.createdAt,
                                entrySource = if (pending.sourceApp.contains("AI")) "AI_BATCH" else "AUTO_NOTIFY",
                                tagsCsv = fresh.tagsCsv,
                                refundTargetTxId = fresh.id,
                                refundedAmountCny = 0.0
                            )
                        )
                        val txId = dao.insertTransaction(refundTx)
                        applyBalanceDelta(refundTx, sign = 1.0)
                        dao.deletePendingAutoRecordById(recordId)
                        return@withTransaction txId to pending
                    }
                }
            }

            val autoTagsCsv = com.example.ai.SmartTaggingEngine.inferTags(
                rawText = "${pending.merchant} ${pending.rawText}",
                categoryId = pending.categoryId,
                type = pending.type,
                timestampMillis = pending.createdAt
            ).joinToString(",")
            val effectiveType = if (pending.type == "REFUND") "INCOME" else pending.type

            val tx = normalizeTx(
                TransactionEntity(
                    ledgerId = targetLedgerId,
                    accountId = targetAccountId,
                    type = effectiveType,
                    amountCny = pending.amount,
                    originalAmount = pending.amount,
                    currencyCode = "CNY",
                    exchangeRate = 1.0,
                    categoryId = if (pending.type == "REFUND") "reimburse_in" else pending.categoryId,
                    note = pending.merchant.ifBlank { pending.sourceApp },
                    timestamp = pending.createdAt,
                    entrySource = if (pending.sourceApp.contains("AI")) "AI_BATCH" else "AUTO_NOTIFY",
                    tagsCsv = autoTagsCsv
                )
            )
            val txId = dao.insertTransaction(tx)
            applyBalanceDelta(tx, sign = 1.0)
            dao.deletePendingAutoRecordById(recordId)
            txId to pending
        } ?: return null

        val totalCount = dao.getTransactionCount()
        val badges = mutableSetOf("first_record", "auto_master")
        if (totalCount >= 10) badges.add("asset_pilot")
        return inserted to updateStreakNow(badges)
    }

    suspend fun dismissPendingAutoRecord(recordId: Long) = dao.deletePendingAutoRecordById(recordId)

    /**
     * One-tap batch approval for all pending auto-detected & background AI-recognized records.
     */
    suspend fun confirmAllPendingAutoRecords(ledgerIdOverride: Long? = null): Int {
        val bankAliases = runCatching { secureStore.getPreferencesOnce().accountBankAliases }.getOrDefault(emptyMap())
        val bookedCount = db.withTransaction {
            val pendingList = dao.getPendingAutoRecordsOnce()
            if (pendingList.isEmpty()) return@withTransaction 0
            val ledgers = dao.getLedgersOnce()
            val accounts = dao.getAccountsOnce()
            val targetLedgerId = ledgerIdOverride ?: ledgers.firstOrNull { it.isDefault }?.id ?: ledgers.firstOrNull()?.id ?: 1L
            val defaultAccountId = accounts.firstOrNull()?.id ?: TransactionEntity.NO_ACCOUNT_ID

            var count = 0
            pendingList.forEach { pending ->
                val fundingHint = com.example.auto.FundingAccountResolver.extractFundingHint("${pending.accountHint} ${pending.rawText}")
                    ?: pending.accountHint
                val matchedAccountId = if (pending.accountHint == "不记账户") {
                    TransactionEntity.NO_ACCOUNT_ID
                } else {
                    com.example.auto.FundingAccountResolver.resolveAccount(
                        fundingHint = fundingHint,
                        platformFallback = pending.sourceApp,
                        accounts = accounts,
                        bankAliases = bankAliases
                    )?.id ?: defaultAccountId
                }

                if (pending.type == "REFUND") {
                    val recent = dao.getAllTransactionsOnce()
                    val best = com.example.auto.RefundAutoMatcher.findCandidates(
                        refundAmount = pending.amount,
                        merchantOrNote = "${pending.merchant} ${pending.rawText}",
                        refundTimestampMs = pending.createdAt,
                        recentExpenses = recent
                    ).firstOrNull()
                    if (best != null) {
                        val fresh = best.expenseTx
                        val actualRefund = MoneyMath.roundCents(pending.amount.coerceIn(0.0, best.remainingRefundable))
                        if (actualRefund > 0.0) {
                            if (shouldCollapseShortTermFullRefund(fresh, actualRefund, matchedAccountId, pending.createdAt)) {
                                deletePersistedTxInternal(fresh.id)
                                dao.deletePendingAutoRecordById(pending.id)
                                count++
                                return@forEach
                            }
                            val updatedRefunded = MoneyMath.roundCents((fresh.refundedAmountCny + actualRefund).coerceAtMost(fresh.amountCny))
                            dao.updateTransaction(fresh.copy(refundedAmountCny = updatedRefunded))
                            val refundTx = normalizeTx(
                                TransactionEntity(
                                    ledgerId = fresh.ledgerId,
                                    accountId = matchedAccountId,
                                    type = "REFUND",
                                    amountCny = actualRefund,
                                    originalAmount = actualRefund,
                                    currencyCode = "CNY",
                                    exchangeRate = 1.0,
                                    categoryId = fresh.categoryId,
                                    note = "退款冲抵 · ${pending.merchant.ifBlank { fresh.note }}".take(200),
                                    timestamp = pending.createdAt,
                                    entrySource = if (pending.sourceApp.contains("AI")) "AI_BATCH" else "AUTO_NOTIFY",
                                    tagsCsv = fresh.tagsCsv,
                                    refundTargetTxId = fresh.id,
                                    refundedAmountCny = 0.0
                                )
                            )
                            dao.insertTransaction(refundTx)
                            applyBalanceDelta(refundTx, sign = 1.0)
                            dao.deletePendingAutoRecordById(pending.id)
                            count++
                            return@forEach
                        }
                    }
                }

                val effectiveType = if (pending.type == "REFUND") "INCOME" else pending.type
                val effectiveCat = if (pending.type == "REFUND") "reimburse_in" else pending.categoryId
                val autoTagsCsv = com.example.ai.SmartTaggingEngine.inferTags(
                    rawText = "${pending.merchant} ${pending.rawText}",
                    categoryId = effectiveCat,
                    type = effectiveType,
                    timestampMillis = pending.createdAt
                ).joinToString(",")
                val tx = normalizeTx(
                    TransactionEntity(
                        ledgerId = targetLedgerId,
                        accountId = matchedAccountId,
                        type = effectiveType,
                        amountCny = pending.amount,
                        originalAmount = pending.amount,
                        currencyCode = "CNY",
                        exchangeRate = 1.0,
                        categoryId = effectiveCat,
                        note = pending.merchant.ifBlank { pending.sourceApp },
                        timestamp = pending.createdAt,
                        entrySource = if (pending.sourceApp.contains("AI")) "AI_BATCH" else "AUTO_NOTIFY",
                        tagsCsv = autoTagsCsv
                    )
                )
                dao.insertTransaction(tx)
                applyBalanceDelta(tx, sign = 1.0)
                dao.deletePendingAutoRecordById(pending.id)
                count++
            }
            count
        }
        if (bookedCount > 0) {
            val totalCount = dao.getTransactionCount()
            val badges = mutableSetOf("first_record", "auto_master")
            if (totalCount >= 10) badges.add("asset_pilot")
            updateStreakNow(badges)
        }
        return bookedCount
    }

    // Export CSV (UTF-8 BOM for clean Excel Chinese display)
    suspend fun buildCsvExport(): String {
        val ledgers = dao.getLedgersOnce().associateBy { it.id }
        val accounts = dao.getAccountsOnce().associateBy { it.id }
        val txs = dao.getAllTransactionsOnce()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("日期时间,账本,收支类型,分类,折算人民币(CNY),净支出(CNY),已退款(CNY),原币种,原金额,资金账户,标签,备注,生活随笔,来源,报销/AA状态")
        txs.forEach { tx ->
            val ledgerName = ledgers[tx.ledgerId]?.name ?: "默认账本"
            val accountName = if (tx.accountId <= 0L) "不记账户" else (accounts[tx.accountId]?.name ?: "其他账户")
            val catName = FinanceCatalog.findCategory(tx.categoryId).name
            val typeCn = when (tx.type) {
                "INCOME" -> "收入"
                "TRANSFER" -> "转账"
                "REFUND" -> "退款冲抵"
                else -> "支出"
            }
            val tagsText = tx.parsedTags.joinToString(" ") { "#$it" }
            val safeNote = tx.note.replace(",", "，").replace("\n", " ").replace("\r", " ")
            val safeJournal = tx.journalBody.replace(",", "，").replace("\n", " ").replace("\r", " ")
            sb.appendLine(
                "${fmt.format(Date(tx.timestamp))},$ledgerName,$typeCn,$catName," +
                    "${String.format(Locale.US, "%.2f", tx.amountCny)}," +
                    "${String.format(Locale.US, "%.2f", tx.netExpenseCny)}," +
                    "${String.format(Locale.US, "%.2f", tx.refundedAmountCny)}," +
                    "${tx.currencyCode},${String.format(Locale.US, "%.2f", tx.originalAmount)}," +
                    "$accountName,$tagsText,$safeNote,$safeJournal,${tx.entrySource},${tx.reimburseStatus}"
            )
        }
        return sb.toString()
    }

    // JSON Backup & Restore (v4 format with journalBody & continuous check-in streak; backward compatible with v1/v2/v3)
    suspend fun buildJsonBackup(): String {
        val prefs = secureStore.getPreferencesOnce()
        val root = JSONObject()
        root.put("version", 4)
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

        val budgetsArr = JSONArray()
        dao.getBudgetsOnce().forEach { b ->
            budgetsArr.put(JSONObject().apply {
                put("ledgerId", b.ledgerId)
                put("monthKey", b.monthKey)
                put("categoryId", b.categoryId)
                put("limitAmount", b.limitAmount)
                put("rolloverEnabled", b.rolloverEnabled)
            })
        }
        root.put("budgets", budgetsArr)

        val templatesArr = JSONArray()
        dao.getQuickTemplatesOnce().forEach { t ->
            templatesArr.put(JSONObject().apply {
                put("title", t.title)
                put("ledgerId", t.ledgerId)
                put("accountId", t.accountId)
                put("type", t.type)
                put("amount", t.amount)
                put("currencyCode", t.currencyCode)
                put("categoryId", t.categoryId)
                put("tagsCsv", t.tagsCsv)
                put("note", t.note)
                put("useCount", t.useCount)
            })
        }
        root.put("quickTemplates", templatesArr)

        val allTxs = dao.getAllTransactionsOnce()
        val txArr = JSONArray()
        allTxs.forEach { tx ->
            txArr.put(JSONObject().apply {
                put("localId", tx.id)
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
                if (tx.journalBody.isNotBlank()) put("journalBody", tx.journalBody)
                if (tx.mediaAttachmentsJson.isNotBlank()) put("mediaAttachmentsJson", tx.mediaAttachmentsJson)
                if (tx.memoryUpdatedAt > 0L) put("memoryUpdatedAt", tx.memoryUpdatedAt)
                put("timestamp", tx.timestamp)
                put("entrySource", tx.entrySource)
                put("reimburseStatus", tx.reimburseStatus)
                put("splitAmount", tx.splitAmount)
                put("tagsCsv", tx.tagsCsv)
                if (tx.refundTargetTxId != null) put("refundTargetTxId", tx.refundTargetTxId)
                put("refundedAmountCny", tx.refundedAmountCny)
            })
        }
        root.put("transactions", txArr)

        val mergedCheckInDates = (prefs.recentCheckInDates +
            com.example.sync.StreakMergeCalculator.dayKeysFromTimestamps(allTxs.map { it.timestamp }))
            .sortedDescending()
            .take(365)
        root.put("streak", JSONObject().apply {
            put("currentStreak", prefs.currentStreak)
            put("bestStreak", prefs.bestStreak)
            put("lastRecordDate", prefs.lastRecordDate)
            put("checkInDates", JSONArray(mergedCheckInDates))
            put("unlockedBadges", JSONArray(prefs.unlockedBadges.sorted()))
        })
        return root.toString(2)
    }

    suspend fun restoreFromJsonBackup(
        jsonStr: String,
        remappedMediaByFileName: Map<String, com.example.media.TransactionMediaAttachment> = emptyMap()
    ): Int {
        val root = JSONObject(jsonStr)
        val arr = root.optJSONArray("transactions") ?: return 0
        return db.withTransaction {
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
            val newlyCreatedAccIds = HashSet<Long>()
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
                        newlyCreatedAccIds.add(insertedId)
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

            root.optJSONArray("budgets")?.let { bArr ->
                for (i in 0 until bArr.length()) {
                    val obj = bArr.optJSONObject(i) ?: continue
                    val rawL = obj.optLong("ledgerId", fallbackLedgerId)
                    val mappedL = ledgerIdMap[rawL] ?: rawL.takeIf { it in validLedgerIds } ?: fallbackLedgerId
                    val mKey = obj.optString("monthKey", "")
                    val catId = obj.optString("categoryId", "ALL")
                    val limit = MoneyMath.roundCents(obj.optDouble("limitAmount", 0.0))
                    if (mKey.isNotBlank() && limit > 0.0) {
                        val existing = dao.findBudget(mappedL, mKey, catId)
                        if (existing == null) {
                            dao.insertBudget(
                                BudgetEntity(
                                    ledgerId = mappedL,
                                    monthKey = mKey,
                                    categoryId = catId,
                                    limitAmount = limit,
                                    rolloverEnabled = obj.optBoolean("rolloverEnabled", false)
                                )
                            )
                        }
                    }
                }
            }

            root.optJSONArray("quickTemplates")?.let { tArr ->
                val existingTitles = dao.getQuickTemplatesOnce().map { it.title }.toMutableSet()
                for (i in 0 until tArr.length()) {
                    val obj = tArr.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "").trim()
                    if (title.isBlank() || !existingTitles.add(title)) continue
                    val rawL = obj.optLong("ledgerId", fallbackLedgerId)
                    val rawA = obj.optLong("accountId", fallbackAccountId)
                    val mappedL = ledgerIdMap[rawL] ?: rawL.takeIf { it in validLedgerIds } ?: fallbackLedgerId
                    val mappedA = accountIdMap[rawA] ?: rawA.takeIf { it in validAccountIds } ?: fallbackAccountId
                    dao.insertQuickTemplate(
                        QuickTemplateEntity(
                            title = title.take(32),
                            ledgerId = mappedL,
                            accountId = mappedA,
                            type = obj.optString("type", "EXPENSE"),
                            amount = MoneyMath.roundCents(obj.optDouble("amount", 0.0).coerceAtLeast(0.01)),
                            currencyCode = obj.optString("currencyCode", "CNY"),
                            categoryId = obj.optString("categoryId", "other_exp"),
                            tagsCsv = normalizeTagsCsv(obj.optString("tagsCsv", "")),
                            note = obj.optString("note", ""),
                            useCount = obj.optInt("useCount", 0)
                        )
                    )
                }
            }

            val existingKeys = dao.getAllTransactionsOnce()
                .map { "${it.timestamp}_${it.type}_${MoneyMath.roundCents(it.amountCny)}_${it.note}" }
                .toMutableSet()

            val oldTxToNewTx = mutableMapOf<Long, Long>()
            val pendingRefundLinkFixups = mutableListOf<Triple<Long, Long, Double>>() // newRefundId, oldTargetId, refundAmount
            val newlyImportedTxs = ArrayList<TransactionEntity>(arr.length())
            var imported = 0
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawLedgerId = obj.optLong("ledgerId", fallbackLedgerId)
                val mappedLedgerId = ledgerIdMap[rawLedgerId] ?: rawLedgerId.takeIf { it in validLedgerIds } ?: fallbackLedgerId
                val rawAccountId = obj.optLong("accountId", fallbackAccountId)
                val mappedAccountId = if (rawAccountId == TransactionEntity.NO_ACCOUNT_ID) {
                    TransactionEntity.NO_ACCOUNT_ID
                } else {
                    accountIdMap[rawAccountId] ?: rawAccountId.takeIf { it in validAccountIds } ?: fallbackAccountId
                }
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

                val oldLocalId = obj.optLong("localId", -1L)
                val oldRefundTarget = if (obj.has("refundTargetTxId")) obj.optLong("refundTargetTxId", -1L) else -1L
                val rawMediaJson = obj.optString("mediaAttachmentsJson", "")
                val resolvedMediaJson = if (rawMediaJson.isNotBlank() && remappedMediaByFileName.isNotEmpty()) {
                    val decoded = com.example.media.TransactionMediaCodec.decode(rawMediaJson)
                    val mapped = decoded.map { att ->
                        remappedMediaByFileName[att.vaultFileName] ?: att
                    }
                    com.example.media.TransactionMediaCodec.encode(mapped)
                } else {
                    rawMediaJson
                }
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
                        splitAmount = obj.optDouble("splitAmount", 0.0),
                        tagsCsv = obj.optString("tagsCsv", ""),
                        refundTargetTxId = null,
                        refundedAmountCny = obj.optDouble("refundedAmountCny", 0.0),
                        journalBody = obj.optString("journalBody", ""),
                        mediaAttachmentsJson = resolvedMediaJson,
                        memoryUpdatedAt = obj.optLong("memoryUpdatedAt", 0L)
                    )
                )
                val newId = dao.insertTransaction(tx)
                newlyImportedTxs.add(tx.copy(id = newId))
                if (oldLocalId > 0L) oldTxToNewTx[oldLocalId] = newId
                if (type == "REFUND" && oldRefundTarget > 0L) {
                    pendingRefundLinkFixups.add(Triple(newId, oldRefundTarget, amountCny))
                }
                imported++
            }
            // Apply aggregated balance deltas ONLY to pre-existing accounts; newly created accounts already inherited their snapshot balance!
            if (newlyImportedTxs.isNotEmpty()) {
                applyAggregatedBalanceDeltas(newlyImportedTxs, sign = 1.0, skipAccountIds = newlyCreatedAccIds)
            }
            pendingRefundLinkFixups.forEach { (newRefundId, oldTargetId, _) ->
                val resolvedTarget = oldTxToNewTx[oldTargetId]
                if (resolvedTarget != null) {
                    dao.getTransactionById(newRefundId)?.let { r ->
                        dao.updateTransaction(r.copy(refundTargetTxId = resolvedTarget))
                    }
                }
            }
            imported to newlyImportedTxs.map { it.timestamp }
        }.let { (importedCount, importedTimestamps) ->
            val backupStreak = root.optJSONObject("streak")?.let { so ->
                val dates = linkedSetOf<String>()
                so.optJSONArray("checkInDates")?.let { da ->
                    for (i in 0 until da.length()) {
                        val d = da.optString(i, "").trim()
                        if (d.isNotBlank()) dates.add(d)
                    }
                }
                val badges = linkedSetOf<String>()
                so.optJSONArray("unlockedBadges")?.let { ba ->
                    for (i in 0 until ba.length()) {
                        val b = ba.optString(i, "").trim()
                        if (b.isNotBlank()) badges.add(b)
                    }
                }
                com.example.sync.SyncStreakDto(
                    currentStreak = so.optInt("currentStreak", 0),
                    bestStreak = so.optInt("bestStreak", 0),
                    lastRecordDate = so.optString("lastRecordDate", ""),
                    checkInDates = dates,
                    unlockedBadges = badges
                )
            }
            val inferredDates = com.example.sync.StreakMergeCalculator.dayKeysFromTimestamps(importedTimestamps)
            if (backupStreak != null || inferredDates.isNotEmpty()) {
                val (todayKey, yesterdayKey) = com.example.sync.StreakMergeCalculator.todayAndYesterdayKeys()
                secureStore.mergeSyncedStreakAndBadges(
                    remoteStreak = backupStreak,
                    extraInferredDates = inferredDates,
                    todayKey = todayKey,
                    yesterdayKey = yesterdayKey
                )
            }
            importedCount
        }
    }

    /**
     * Cross-device atomic Firestore snapshot merge that remaps remote `localId`s to this device's
     * matched Room ledger/account IDs by name, preventing cross-device ID collisions.
     */
    suspend fun mergeCloudSnapshot(bundle: CloudSnapshotBundle): Int {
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
                        dao.updateBudget(
                            existing.copy(
                                limitAmount = MoneyMath.roundCents(cb.limitAmount),
                                rolloverEnabled = cb.rolloverEnabled
                            )
                        )
                    } else {
                        dao.insertBudget(
                            BudgetEntity(
                                ledgerId = targetLedger,
                                monthKey = cb.monthKey,
                                categoryId = cb.categoryId,
                                limitAmount = MoneyMath.roundCents(cb.limitAmount),
                                rolloverEnabled = cb.rolloverEnabled
                            )
                        )
                    }
                }
            }

            if (bundle.quickTemplates.isNotEmpty()) {
                val existingTemplateTitles = dao.getQuickTemplatesOnce().map { it.title }.toMutableSet()
                bundle.quickTemplates.forEach { cqt ->
                    val title = cqt.title.trim()
                    if (title.isNotBlank() && existingTemplateTitles.add(title)) {
                        val mappedLedger = ledgerIdMap[cqt.ledgerId] ?: cqt.ledgerId.takeIf { it in validLedgerIds } ?: fallbackLedger
                        val mappedAccount = accountIdMap[cqt.accountId] ?: cqt.accountId.takeIf { it in validAccountIds } ?: fallbackAccount
                        dao.insertQuickTemplate(
                            QuickTemplateEntity(
                                title = title.take(32),
                                ledgerId = mappedLedger,
                                accountId = mappedAccount,
                                type = cqt.type,
                                amount = MoneyMath.roundCents(cqt.amount.coerceAtLeast(0.01)),
                                currencyCode = cqt.currencyCode,
                                categoryId = cqt.categoryId,
                                tagsCsv = normalizeTagsCsv(cqt.tagsCsv),
                                note = cqt.note,
                                useCount = cqt.useCount
                            )
                        )
                    }
                }
            }

            val existingTxKeys = dao.getAllTransactionsOnce()
                .map { "${it.timestamp}_${it.type}_${MoneyMath.roundCents(it.amountCny)}_${it.note}" }
                .toMutableSet()

            val oldTxToNewTx = mutableMapOf<Long, Long>()
            val pendingRefundLinkFixups = mutableListOf<Pair<Long, Long>>()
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
                    val newId = dao.insertTransaction(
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
                                splitAmount = ct.splitAmount,
                                tagsCsv = ct.tagsCsv,
                                refundTargetTxId = null,
                                refundedAmountCny = ct.refundedAmountCny
                            )
                        )
                    )
                    if (ct.localId > 0L) oldTxToNewTx[ct.localId] = newId
                    if (ct.type == "REFUND" && ct.refundTargetTxId != null && ct.refundTargetTxId > 0L) {
                        pendingRefundLinkFixups.add(newId to ct.refundTargetTxId)
                    }
                    mergedCount++
                }
            }
            pendingRefundLinkFixups.forEach { (newRefundId, oldTargetId) ->
                val resolvedTarget = oldTxToNewTx[oldTargetId]
                if (resolvedTarget != null) {
                    dao.getTransactionById(newRefundId)?.let { r ->
                        dao.updateTransaction(r.copy(refundTargetTxId = resolvedTarget))
                    }
                }
            }
            mergedCount
        }
    }

    // --- Dual-Phone Near-Field Bidirectional Sync & Deduplicated Atomic Merge ---

    suspend fun getAllAttachmentsByVaultFileName(): Map<String, com.example.media.TransactionMediaAttachment> {
        val txs = dao.getAllTransactionsOnce()
        val out = LinkedHashMap<String, com.example.media.TransactionMediaAttachment>()
        txs.forEach { tx ->
            if (tx.mediaAttachmentsJson.isBlank()) return@forEach
            com.example.media.TransactionMediaCodec.decode(tx.mediaAttachmentsJson).forEach { att ->
                val fn = att.vaultFileName.trim()
                if (fn.isNotBlank() && fn !in out) {
                    out[fn] = att
                }
            }
        }
        return out
    }

    suspend fun buildSyncSnapshot(
        deviceName: String,
        scope: com.example.sync.SyncScopeOptions
    ): com.example.sync.SyncSnapshotPayload {
        val prefs = secureStore.getPreferencesOnce()
        val ledgers = if (scope.includeLedgerData) dao.getLedgersOnce() else emptyList()
        val accounts = if (scope.includeLedgerData) dao.getAccountsOnce() else emptyList()
        val txs = if (scope.includeLedgerData) dao.getAllTransactionsOnce() else emptyList()
        val includeMedia = scope.includeLedgerData && scope.includeMediaAttachments
        val rawTxDtos = if (scope.includeLedgerData) {
            com.example.sync.SyncFingerprint.toSyncTxDtos(ledgers, accounts, txs)
        } else emptyList()
        val txDtos = if (includeMedia) {
            rawTxDtos
        } else {
            rawTxDtos.map { if (it.mediaAttachmentsJson.isBlank()) it else it.copy(mediaAttachmentsJson = "") }
        }
        val mediaManifest = if (includeMedia) {
            val seen = HashSet<String>()
            buildList {
                txs.forEach { tx ->
                    if (tx.mediaAttachmentsJson.isBlank()) return@forEach
                    com.example.media.TransactionMediaCodec.decode(tx.mediaAttachmentsJson).forEach { att ->
                        val fn = att.vaultFileName.trim()
                        if (fn.isNotBlank() && seen.add(fn)) {
                            add(
                                com.example.sync.SyncMediaFileDescriptor(
                                    id = att.id,
                                    vaultFileName = fn,
                                    kind = att.kind.name,
                                    displayName = att.displayName,
                                    mimeType = att.mimeType,
                                    sizeBytes = att.sizeBytes
                                )
                            )
                        }
                    }
                }
            }
        } else emptyList()
        val apiProfiles = if (scope.includeApiProfiles) {
            secureStore.exportCustomApiProfilesForEncryptedSync()
        } else emptyList()

        val allTxsForStreak = if (scope.includeLedgerData) txs else dao.getAllTransactionsOnce()
        val combinedCheckInDates = (prefs.recentCheckInDates +
            com.example.sync.StreakMergeCalculator.dayKeysFromTimestamps(allTxsForStreak.map { it.timestamp }))
            .sortedDescending()
            .take(365)
            .toSet()

        return com.example.sync.SyncSnapshotPayload(
            protocolVersion = 3,
            deviceName = deviceName,
            exportedAt = System.currentTimeMillis(),
            includeLedgerData = scope.includeLedgerData,
            ledgers = ledgers.map {
                com.example.sync.SyncLedgerDto(
                    name = it.name,
                    accentHex = it.accentHex,
                    iconKey = it.iconKey,
                    defaultCurrency = it.defaultCurrency,
                    isDefault = it.isDefault
                )
            },
            accounts = accounts.map {
                com.example.sync.SyncAccountDto(
                    name = it.name,
                    type = it.type,
                    balance = MoneyMath.roundCents(it.balance),
                    accentHex = it.accentHex,
                    iconKey = it.iconKey,
                    isLiability = it.isLiability
                )
            },
            transactions = txDtos,
            includeCategoriesAndTags = scope.includeCategoriesAndTags,
            customCategories = if (scope.includeCategoriesAndTags) prefs.customCategories else emptyList(),
            customTags = if (scope.includeCategoriesAndTags) prefs.customTags else emptyList(),
            includeRulesAndMemory = scope.includeRulesAndMemory,
            customRules = if (scope.includeRulesAndMemory) prefs.customRules else emptyList(),
            learnedRules = if (scope.includeRulesAndMemory) prefs.learnedRules else emptyList(),
            includeApiProfiles = scope.includeApiProfiles,
            apiProfiles = apiProfiles,
            apiRouting = if (scope.includeApiProfiles) prefs.routing else null,
            cloudModelPool = if (scope.includeApiProfiles) prefs.cloudModelPool else null,
            streakData = com.example.sync.SyncStreakDto(
                currentStreak = prefs.currentStreak,
                bestStreak = prefs.bestStreak,
                lastRecordDate = prefs.lastRecordDate,
                checkInDates = combinedCheckInDates,
                unlockedBadges = prefs.unlockedBadges
            ),
            includeMediaAttachments = includeMedia,
            mediaManifest = mediaManifest
        )
    }

    suspend fun applySyncMerge(
        diff: com.example.sync.SyncDiffReport,
        balancePolicy: com.example.sync.AccountBalanceMergePolicy,
        importApiProfiles: Boolean = true,
        importApiRoutingAndPool: Boolean = false,
        importMediaAttachments: Boolean = true,
        mediaVaultManager: com.example.media.MediaVaultManager? = null,
        stagedMediaDir: java.io.File? = null
    ): com.example.sync.SyncCommitSummary {
        // Step 1: Import any staged P2P media files into the user's configured media vault BEFORE DB commit
        val existingLocalMediaByFileName = if (importMediaAttachments) {
            getAllAttachmentsByVaultFileName()
        } else emptyMap()
        val importedMediaByFileName = LinkedHashMap<String, com.example.media.TransactionMediaAttachment>()
        var importedMediaFileCount = 0

        if (importMediaAttachments && mediaVaultManager != null && stagedMediaDir != null && stagedMediaDir.exists()) {
            val activeTreeUri = secureStore.getPreferencesOnce().mediaVaultTreeUri
            val remoteAttachmentsByFileName = LinkedHashMap<String, com.example.media.TransactionMediaAttachment>()
            fun collectRemoteAttachments(rawJson: String) {
                if (rawJson.isBlank()) return
                com.example.media.TransactionMediaCodec.decode(rawJson).forEach { att ->
                    val safeName = com.example.sync.SyncFramedChannel.sanitizeMediaFileName(att.vaultFileName)
                    if (safeName.isNotBlank() && safeName !in remoteAttachmentsByFileName) {
                        remoteAttachmentsByFileName[safeName] = att.copy(vaultFileName = safeName)
                    }
                }
            }
            diff.newTransactions.forEach { collectRemoteAttachments(it.mediaAttachmentsJson) }
            diff.memoryUpdates.forEach { if (it.remoteIncludedMedia) collectRemoteAttachments(it.remoteTx.mediaAttachmentsJson) }

            remoteAttachmentsByFileName.forEach { (safeName, remoteAtt) ->
                if (safeName in existingLocalMediaByFileName) {
                    importedMediaByFileName[safeName] = existingLocalMediaByFileName[safeName]!!
                    return@forEach
                }
                val stagedFile = java.io.File(stagedMediaDir, safeName)
                if (stagedFile.exists() && stagedFile.length() > 0L) {
                    val res = mediaVaultManager.importSyncedMediaFile(
                        stagedFile = stagedFile,
                        remoteAttachment = remoteAtt,
                        activeTreeUriStr = activeTreeUri
                    )
                    res.getOrNull()?.let { savedAtt ->
                        importedMediaByFileName[safeName] = savedAtt
                        importedMediaFileCount++
                    }
                }
            }
        }

        fun resolveSyncedMediaJson(rawRemoteJson: String): String {
            if (!importMediaAttachments || rawRemoteJson.isBlank()) return ""
            val remoteList = com.example.media.TransactionMediaCodec.decode(rawRemoteJson)
            if (remoteList.isEmpty()) return ""
            val resolved = remoteList.mapNotNull { att ->
                val safeName = com.example.sync.SyncFramedChannel.sanitizeMediaFileName(att.vaultFileName)
                importedMediaByFileName[safeName] ?: existingLocalMediaByFileName[safeName]
            }
            return com.example.media.TransactionMediaCodec.encode(resolved)
        }

        val shouldAlignExistingBalances =
            balancePolicy == com.example.sync.AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES &&
                diff.hasBalanceBaselineMismatch

        data class DbMergeCounts(
            val insertedTxs: Int = 0,
            val createdAccounts: Int = 0,
            val createdLedgers: Int = 0,
            val updatedMemories: Int = 0
        )

        val dbSummary = if (diff.newLedgers.isEmpty() &&
            diff.newAccounts.isEmpty() &&
            diff.newTransactions.isEmpty() &&
            diff.memoryUpdates.isEmpty() &&
            !shouldAlignExistingBalances
        ) {
            DbMergeCounts()
        } else db.withTransaction {
            val existingLedgers = dao.getLedgersOnce().toMutableList()
            val ledgerIdByKey = existingLedgers
                .associate { com.example.sync.SyncFingerprint.normalizeKey(it.name) to it.id }
                .toMutableMap()
            var createdLedgers = 0
            diff.newLedgers.forEach { l ->
                val k = com.example.sync.SyncFingerprint.normalizeKey(l.name)
                if (k.isNotBlank() && k !in ledgerIdByKey) {
                    val insertedId = dao.insertLedger(
                        LedgerEntity(
                            name = l.name.trim(),
                            accentHex = l.accentHex,
                            iconKey = l.iconKey,
                            defaultCurrency = l.defaultCurrency,
                            isDefault = false
                        )
                    )
                    ledgerIdByKey[k] = insertedId
                    createdLedgers++
                }
            }
            val fallbackLedgerId = existingLedgers.firstOrNull { it.isDefault }?.id
                ?: ledgerIdByKey.values.firstOrNull()
                ?: 1L

            val existingAccounts = dao.getAccountsOnce().toMutableList()
            val existingAccByKey = existingAccounts
                .associateBy { com.example.sync.SyncDiffEngine.accountKey(it.name, it.isLiability) }
                .toMutableMap()
            val existingAccByNormName = existingAccounts
                .associateBy { com.example.sync.SyncFingerprint.normalizeKey(it.name) }
                .toMutableMap()
            val newlyCreatedAccIds = HashSet<Long>()
            var createdAccounts = 0

            diff.newAccounts.forEach { a ->
                val accKey = com.example.sync.SyncDiffEngine.accountKey(a.name, a.isLiability)
                val normName = com.example.sync.SyncFingerprint.normalizeKey(a.name)
                if (accKey !in existingAccByKey && normName !in existingAccByNormName) {
                    val entity = AccountEntity(
                        name = a.name.trim(),
                        type = a.type,
                        balance = MoneyMath.roundCents(a.balance),
                        accentHex = a.accentHex,
                        iconKey = a.iconKey,
                        isLiability = a.isLiability
                    )
                    val insertedId = dao.insertAccount(entity)
                    val saved = entity.copy(id = insertedId)
                    existingAccByKey[accKey] = saved
                    existingAccByNormName[normName] = saved
                    newlyCreatedAccIds.add(insertedId)
                    createdAccounts++
                }
            }

            // Build lookup of existing tx hashes for cross-device refund target re-linking & Latest-Wins memory merge
            val allExistingLedgers = dao.getLedgersOnce()
            val allExistingAccounts = dao.getAccountsOnce()
            val allExistingTxs = dao.getAllTransactionsOnce()
            val preExistingTxIds = HashSet<Long>(allExistingTxs.size * 2)
            val existingTxById = HashMap<Long, TransactionEntity>(allExistingTxs.size * 2)
            allExistingTxs.forEach {
                preExistingTxIds.add(it.id)
                existingTxById[it.id] = it
            }
            val txIdByHash = HashMap<String, Long>(allExistingTxs.size + diff.newTransactions.size)
            val existingDtos = com.example.sync.SyncFingerprint.toSyncTxDtos(
                allExistingLedgers,
                allExistingAccounts,
                allExistingTxs
            )
            existingDtos.forEachIndexed { idx, dto ->
                txIdByHash[dto.syncHash] = allExistingTxs[idx].id
            }

            // diff.newTransactions has already passed 1-to-1 ConsumableTxMultisetIndex deduplication;
            // never filter against txIdByHash again or legitimate same-minute multi-row items would be dropped!
            val nonRefundDtos = ArrayList<com.example.sync.SyncTxDto>(diff.newTransactions.size)
            val refundDtos = ArrayList<com.example.sync.SyncTxDto>()
            diff.newTransactions.forEach { dto ->
                if (dto.amountCny <= 0.0) return@forEach
                if (dto.type == "REFUND") refundDtos.add(dto) else nonRefundDtos.add(dto)
            }

            fun buildEntityForDto(dto: com.example.sync.SyncTxDto, refundTargetId: Long?): TransactionEntity {
                val mappedLedgerId = ledgerIdByKey[com.example.sync.SyncFingerprint.normalizeKey(dto.ledgerName)]
                    ?: fallbackLedgerId
                val mappedAccount = if (dto.accountName.isBlank()) {
                    null
                } else {
                    existingAccByNormName[com.example.sync.SyncFingerprint.normalizeKey(dto.accountName)]
                }
                val mappedAccountId = mappedAccount?.id ?: TransactionEntity.NO_ACCOUNT_ID
                val mappedTarget = if (dto.type == "TRANSFER" && dto.targetAccountName.isNotBlank()) {
                    existingAccByNormName[com.example.sync.SyncFingerprint.normalizeKey(dto.targetAccountName)]
                        ?.takeIf { it.id != mappedAccountId }
                } else null
                val effectiveType = if (dto.type == "TRANSFER" && mappedTarget == null) "EXPENSE" else dto.type
                val resolvedMediaJson = resolveSyncedMediaJson(dto.mediaAttachmentsJson)
                return normalizeTx(
                    TransactionEntity(
                        ledgerId = mappedLedgerId,
                        accountId = mappedAccountId,
                        targetAccountId = mappedTarget?.id,
                        type = effectiveType,
                        amountCny = MoneyMath.roundCents(dto.amountCny),
                        originalAmount = MoneyMath.roundCents(dto.originalAmount),
                        currencyCode = dto.currencyCode,
                        exchangeRate = dto.exchangeRate,
                        categoryId = dto.categoryId,
                        note = dto.note,
                        timestamp = dto.timestamp,
                        entrySource = dto.entrySource,
                        reimburseStatus = dto.reimburseStatus,
                        splitAmount = MoneyMath.roundCents(dto.splitAmount),
                        tagsCsv = normalizeTagsCsv(dto.tagsCsv),
                        refundTargetTxId = refundTargetId,
                        refundedAmountCny = MoneyMath.roundCents(dto.refundedAmountCny),
                        journalBody = dto.journalBody,
                        mediaAttachmentsJson = resolvedMediaJson,
                        memoryUpdatedAt = dto.memoryUpdatedAt
                    )
                )
            }

            val insertedEntities = ArrayList<TransactionEntity>(nonRefundDtos.size + refundDtos.size)

            // Batch 1: Non-refund transactions
            val batchNonRefunds = ArrayList<Pair<com.example.sync.SyncTxDto, TransactionEntity>>(nonRefundDtos.size)
            nonRefundDtos.forEach { dto ->
                batchNonRefunds.add(dto to buildEntityForDto(dto, refundTargetId = null))
            }
            if (batchNonRefunds.isNotEmpty()) {
                val ids = dao.insertTransactions(batchNonRefunds.map { it.second })
                batchNonRefunds.forEachIndexed { idx, (dto, entity) ->
                    val newId = ids[idx]
                    txIdByHash[dto.syncHash] = newId
                    insertedEntities.add(entity.copy(id = newId))
                }
            }

            // Batch 2: Refund transactions + automatic refundedAmountCny synchronization on pre-existing target expenses!
            val batchRefunds = ArrayList<Pair<com.example.sync.SyncTxDto, TransactionEntity>>(refundDtos.size)
            val preExistingTargetRefundIncrements = HashMap<Long, Long>()
            refundDtos.forEach { dto ->
                val targetId = dto.refundTargetHash.takeIf { it.isNotBlank() }?.let { txIdByHash[it] }
                val entity = buildEntityForDto(dto, refundTargetId = targetId)
                batchRefunds.add(dto to entity)
                if (targetId != null && targetId in preExistingTxIds) {
                    preExistingTargetRefundIncrements[targetId] =
                        (preExistingTargetRefundIncrements[targetId] ?: 0L) + MoneyMath.toCents(entity.amountCny)
                }
            }
            if (batchRefunds.isNotEmpty()) {
                val ids = dao.insertTransactions(batchRefunds.map { it.second })
                batchRefunds.forEachIndexed { idx, (dto, entity) ->
                    val newId = ids[idx]
                    txIdByHash[dto.syncHash] = newId
                    insertedEntities.add(entity.copy(id = newId))
                }
            }

            // Update refundedAmountCny on pre-existing local expenses that received a newly synced REFUND
            if (preExistingTargetRefundIncrements.isNotEmpty()) {
                val targetRows = getTransactionsByIdsChunked(preExistingTargetRefundIncrements.keys.toList())
                val updatedTargets = targetRows.mapNotNull { target ->
                    val incCents = preExistingTargetRefundIncrements[target.id] ?: return@mapNotNull null
                    if (target.type != "EXPENSE") return@mapNotNull null
                    val nextRefunded = MoneyMath.fromCents(
                        (MoneyMath.toCents(target.refundedAmountCny) + incCents)
                            .coerceIn(0L, MoneyMath.toCents(target.amountCny))
                    )
                    if (nextRefunded != target.refundedAmountCny) target.copy(refundedAmountCny = nextRefunded) else null
                }
                if (updatedTargets.isNotEmpty()) {
                    dao.updateTransactions(updatedTargets)
                }
            }

            // Batch 3: Latest-Wins conflict resolution for journal text & media attachments on existing transactions
            var updatedMemoriesCount = 0
            if (diff.memoryUpdates.isNotEmpty()) {
                val memoryEntitiesToUpdate = ArrayList<TransactionEntity>(diff.memoryUpdates.size)
                diff.memoryUpdates.forEach { upd ->
                    val localId = txIdByHash[upd.localSyncHash] ?: return@forEach
                    val existing = existingTxById[localId] ?: return@forEach
                    val nextJournal = upd.remoteTx.journalBody.trim()
                    val nextMediaJson = if (upd.remoteIncludedMedia && importMediaAttachments) {
                        resolveSyncedMediaJson(upd.remoteTx.mediaAttachmentsJson)
                    } else {
                        // Preserve local media untouched when either sender or receiver disabled media transfer
                        existing.mediaAttachmentsJson
                    }
                    val nextUpdatedAt = maxOf(existing.memoryUpdatedAt, upd.remoteMemoryUpdatedAt)
                    if (nextJournal != existing.journalBody ||
                        nextMediaJson != existing.mediaAttachmentsJson ||
                        nextUpdatedAt != existing.memoryUpdatedAt
                    ) {
                        memoryEntitiesToUpdate.add(
                            existing.copy(
                                journalBody = nextJournal,
                                mediaAttachmentsJson = nextMediaJson,
                                memoryUpdatedAt = nextUpdatedAt
                            )
                        )
                    }
                }
                if (memoryEntitiesToUpdate.isNotEmpty()) {
                    dao.updateTransactions(memoryEntitiesToUpdate)
                    updatedMemoriesCount = memoryEntitiesToUpdate.size
                }
            }

            when (balancePolicy) {
                com.example.sync.AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES -> {
                    val alignedUpdates = diff.accountDiffs.mapNotNull { item ->
                        if (item.isNewAccount) return@mapNotNull null
                        val accKey = com.example.sync.SyncDiffEngine.accountKey(item.accountName, item.isLiability)
                        val existing = existingAccByKey[accKey]
                            ?: existingAccByNormName[com.example.sync.SyncFingerprint.normalizeKey(item.accountName)]
                            ?: return@mapNotNull null
                        val targetBalance = item.alignedTargetBalance
                        if (kotlin.math.abs(existing.balance - targetBalance) >= 0.005) {
                            existing.copy(balance = targetBalance)
                        } else {
                            null
                        }
                    }
                    alignedUpdates.forEach { dao.updateAccount(it) }
                }
                com.example.sync.AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA -> {
                    if (insertedEntities.isNotEmpty()) {
                        applyAggregatedBalanceDeltas(
                            txs = insertedEntities,
                            sign = 1.0,
                            skipAccountIds = newlyCreatedAccIds
                        )
                    }
                }
                com.example.sync.AccountBalanceMergePolicy.KEEP_EXISTING_BALANCES -> Unit
            }

            DbMergeCounts(
                insertedTxs = insertedEntities.size,
                createdAccounts = createdAccounts,
                createdLedgers = createdLedgers,
                updatedMemories = updatedMemoriesCount
            )
        }

        // Merge optional preferences (categories, tags, custom rules, learned memory)
        secureStore.mergeSyncedPreferences(
            newCategories = diff.newCustomCategories,
            newTags = diff.newCustomTags,
            newCustomRules = diff.newCustomRules,
            newLearnedRules = diff.newLearnedRules
        )

        // Merge user-confirmed P2P synced AI API profiles (immediately re-encrypted by this phone's Keystore)
        val (addedApi, updatedApi) = if (importApiProfiles && diff.hasApiChanges) {
            secureStore.mergeSyncedApiProfiles(
                diffs = diff.apiProfileDiffs,
                incomingRouting = diff.incomingApiRouting,
                incomingPool = diff.incomingCloudModelPool,
                applyRoutingAndPool = importApiRoutingAndPool
            )
        } else 0 to 0

        // Merge continuous recording check-in dates, streak counter, and unlocked badges across phones!
        val (todayKey, yesterdayKey) = com.example.sync.StreakMergeCalculator.todayAndYesterdayKeys()
        val inferredTxDates = com.example.sync.StreakMergeCalculator.dayKeysFromTimestamps(
            diff.newTransactions.map { it.timestamp }
        )
        val streakOutcome = secureStore.mergeSyncedStreakAndBadges(
            remoteStreak = diff.incomingStreakData,
            extraInferredDates = inferredTxDates,
            todayKey = todayKey,
            yesterdayKey = yesterdayKey
        )

        return com.example.sync.SyncCommitSummary(
            importedTxCount = dbSummary.insertedTxs,
            skippedDuplicateCount = diff.totalDuplicateTxCount,
            createdAccountCount = dbSummary.createdAccounts,
            mergedAccountCount = diff.mergedExistingAccountCount,
            createdLedgerCount = dbSummary.createdLedgers,
            importedCategoryCount = diff.newCustomCategories.size,
            importedTagCount = diff.newCustomTags.size,
            importedRuleCount = diff.newCustomRules.size,
            importedLearnedCount = diff.newLearnedRules.size,
            importedApiProfileCount = addedApi,
            updatedApiProfileCount = updatedApi,
            skippedDuplicateApiCount = diff.duplicateApiProfileCount,
            importedCheckInDaysCount = streakOutcome.newlyAddedDatesCount,
            syncedCurrentStreak = streakOutcome.currentStreak,
            updatedMemoryCount = dbSummary.updatedMemories,
            importedMediaFileCount = importedMediaFileCount,
            peerDeviceName = diff.peerDeviceName
        )
    }
}
