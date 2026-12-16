package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FinanceDao {
    // Ledgers
    @Query("SELECT * FROM ledgers ORDER BY isDefault DESC, id ASC")
    fun observeLedgers(): Flow<List<LedgerEntity>>

    @Query("SELECT * FROM ledgers ORDER BY isDefault DESC, id ASC")
    suspend fun getLedgersOnce(): List<LedgerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLedger(ledger: LedgerEntity): Long

    @Update
    suspend fun updateLedger(ledger: LedgerEntity)

    @Delete
    suspend fun deleteLedger(ledger: LedgerEntity)

    // Accounts
    @Query("SELECT * FROM accounts ORDER BY isLiability ASC, id ASC")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY isLiability ASC, id ASC")
    suspend fun getAccountsOnce(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getAccountById(id: Long): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: AccountEntity): Long

    @Update
    suspend fun updateAccount(account: AccountEntity)

    @Query("UPDATE accounts SET balance = balance + :delta WHERE id = :accountId")
    suspend fun adjustAccountBalance(accountId: Long, delta: Double)

    @Delete
    suspend fun deleteAccount(account: AccountEntity)

    // Transactions
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC, id DESC")
    fun observeAllTransactions(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY timestamp DESC, id DESC")
    suspend fun getAllTransactionsOnce(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE id IN (:ids)")
    suspend fun getTransactionsByIds(ids: List<Long>): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE refundTargetTxId = :targetTxId")
    suspend fun getRefundsForTarget(targetTxId: Long): List<TransactionEntity>

    @Query("UPDATE transactions SET refundTargetTxId = NULL WHERE refundTargetTxId = :targetTxId")
    suspend fun clearRefundTargetLinks(targetTxId: Long)

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun getTransactionCount(): Int

    @Query("UPDATE transactions SET ledgerId = :targetLedgerId WHERE ledgerId = :oldLedgerId")
    suspend fun reassignTransactionsLedger(oldLedgerId: Long, targetLedgerId: Long)

    @Query("UPDATE transactions SET accountId = :targetAccountId WHERE accountId = :oldAccountId")
    suspend fun reassignTransactionsAccount(oldAccountId: Long, targetAccountId: Long)

    @Query("UPDATE transactions SET targetAccountId = :targetAccountId WHERE targetAccountId = :oldAccountId")
    suspend fun reassignTransferTargetsAccount(oldAccountId: Long, targetAccountId: Long)

    @Query("UPDATE transactions SET targetAccountId = NULL WHERE type = 'TRANSFER' AND accountId = targetAccountId")
    suspend fun clearDegenerateSelfTransfers()

    @Query("UPDATE recurring_rules SET ledgerId = :targetLedgerId WHERE ledgerId = :oldLedgerId")
    suspend fun reassignRecurringLedger(oldLedgerId: Long, targetLedgerId: Long)

    @Query("UPDATE recurring_rules SET accountId = :targetAccountId WHERE accountId = :oldAccountId")
    suspend fun reassignRecurringAccount(oldAccountId: Long, targetAccountId: Long)

    @Query("UPDATE quick_templates SET ledgerId = :targetLedgerId WHERE ledgerId = :oldLedgerId")
    suspend fun reassignTemplatesLedger(oldLedgerId: Long, targetLedgerId: Long)

    @Query("UPDATE quick_templates SET accountId = :targetAccountId WHERE accountId = :oldAccountId")
    suspend fun reassignTemplatesAccount(oldAccountId: Long, targetAccountId: Long)

    @Query("DELETE FROM budgets WHERE ledgerId = :ledgerId")
    suspend fun deleteBudgetsByLedger(ledgerId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(tx: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransactions(txs: List<TransactionEntity>): List<Long>

    @Update
    suspend fun updateTransaction(tx: TransactionEntity)

    @Update
    suspend fun updateTransactions(txs: List<TransactionEntity>)

    @Delete
    suspend fun deleteTransaction(tx: TransactionEntity)

    @Query("DELETE FROM transactions")
    suspend fun clearAllTransactions()

    // Budgets
    @Query("SELECT * FROM budgets ORDER BY id ASC")
    fun observeBudgets(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets ORDER BY id ASC")
    suspend fun getBudgetsOnce(): List<BudgetEntity>

    @Query("SELECT * FROM budgets WHERE ledgerId = :ledgerId AND monthKey = :monthKey AND categoryId = :categoryId LIMIT 1")
    suspend fun findBudget(ledgerId: Long, monthKey: String, categoryId: String): BudgetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBudget(budget: BudgetEntity): Long

    @Update
    suspend fun updateBudget(budget: BudgetEntity)

    @Delete
    suspend fun deleteBudget(budget: BudgetEntity)

    // Recurring Rules
    @Query("SELECT * FROM recurring_rules ORDER BY dayOfMonth ASC, id ASC")
    fun observeRecurringRules(): Flow<List<RecurringRuleEntity>>

    @Query("SELECT * FROM recurring_rules WHERE enabled = 1")
    suspend fun getEnabledRecurringRules(): List<RecurringRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecurringRule(rule: RecurringRuleEntity): Long

    @Update
    suspend fun updateRecurringRule(rule: RecurringRuleEntity)

    @Delete
    suspend fun deleteRecurringRule(rule: RecurringRuleEntity)

    // Savings Goals
    @Query("SELECT * FROM savings_goals ORDER BY achieved ASC, id DESC")
    fun observeSavingsGoals(): Flow<List<SavingsGoalEntity>>

    @Query("SELECT * FROM savings_goals")
    suspend fun getSavingsGoalsOnce(): List<SavingsGoalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavingsGoal(goal: SavingsGoalEntity): Long

    @Update
    suspend fun updateSavingsGoal(goal: SavingsGoalEntity)

    @Delete
    suspend fun deleteSavingsGoal(goal: SavingsGoalEntity)

    // Savings Challenges
    @Query("SELECT * FROM savings_challenges ORDER BY id ASC")
    fun observeSavingsChallenges(): Flow<List<SavingsChallengeEntity>>

    @Query("SELECT * FROM savings_challenges")
    suspend fun getSavingsChallengesOnce(): List<SavingsChallengeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavingsChallenge(challenge: SavingsChallengeEntity): Long

    @Update
    suspend fun updateSavingsChallenge(challenge: SavingsChallengeEntity)

    @Delete
    suspend fun deleteSavingsChallenge(challenge: SavingsChallengeEntity)

    // Pending Auto Records
    @Query("SELECT * FROM pending_auto_records ORDER BY createdAt DESC")
    fun observePendingAutoRecords(): Flow<List<PendingAutoRecordEntity>>

    @Query("SELECT * FROM pending_auto_records ORDER BY createdAt DESC")
    suspend fun getPendingAutoRecordsOnce(): List<PendingAutoRecordEntity>

    @Query("SELECT * FROM pending_auto_records WHERE id = :id LIMIT 1")
    suspend fun getPendingAutoRecordById(id: Long): PendingAutoRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingAutoRecord(record: PendingAutoRecordEntity): Long

    @Query("DELETE FROM pending_auto_records WHERE id = :id")
    suspend fun deletePendingAutoRecordById(id: Long)

    // Quick Templates (2-Second One-Tap Recording)
    @Query("SELECT * FROM quick_templates ORDER BY useCount DESC, lastUsedAt DESC, id ASC")
    fun observeQuickTemplates(): Flow<List<QuickTemplateEntity>>

    @Query("SELECT * FROM quick_templates ORDER BY useCount DESC, lastUsedAt DESC, id ASC")
    suspend fun getQuickTemplatesOnce(): List<QuickTemplateEntity>

    @Query("SELECT * FROM quick_templates WHERE id = :id LIMIT 1")
    suspend fun getQuickTemplateById(id: Long): QuickTemplateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuickTemplate(template: QuickTemplateEntity): Long

    @Update
    suspend fun updateQuickTemplate(template: QuickTemplateEntity)

    @Delete
    suspend fun deleteQuickTemplate(template: QuickTemplateEntity)
}
