package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LedgerEntity::class,
        AccountEntity::class,
        TransactionEntity::class,
        BudgetEntity::class,
        RecurringRuleEntity::class,
        SavingsGoalEntity::class,
        SavingsChallengeEntity::class,
        PendingAutoRecordEntity::class,
        QuickTemplateEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun financeDao(): FinanceDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * Explicit non-destructive migration from v1 to v2 preserving all existing user ledgers,
         * accounts, transactions, budgets, goals, and challenges.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN tagsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN refundTargetTxId INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE transactions ADD COLUMN refundedAmountCny REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE budgets ADD COLUMN rolloverEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quick_templates` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `ledgerId` INTEGER NOT NULL,
                        `accountId` INTEGER NOT NULL,
                        `type` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `currencyCode` TEXT NOT NULL,
                        `categoryId` TEXT NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `useCount` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Non-destructive v2 -> v3 performance migration adding composite SQLite B-tree indices
         * across transactions, budgets, recurring_rules, and quick_templates for O(log N) queries.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tx_ledger_ts` ON `transactions` (`ledgerId`, `timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tx_ts_id` ON `transactions` (`timestamp`, `id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tx_account` ON `transactions` (`accountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tx_target_account` ON `transactions` (`targetAccountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tx_refund_target` ON `transactions` (`refundTargetTxId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_budget_lookup` ON `budgets` (`ledgerId`, `monthKey`, `categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_recurring_enabled_dom` ON `recurring_rules` (`enabled`, `dayOfMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_template_usage` ON `quick_templates` (`useCount`, `lastUsedAt`)")
            }
        }

        /**
         * Non-destructive v3 -> v4 migration adding rich life journal text and isolated media vault
         * attachments onto existing transactions without losing any user records.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN journalBody TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN mediaAttachmentsJson TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * Non-destructive v4 -> v5 migration adding memoryUpdatedAt for latest-wins journal/media sync.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN memoryUpdatedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "luma_ledger.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
