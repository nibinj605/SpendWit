package com.example.spendwit.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Expense::class, Income::class, Budget::class, FamilyMember::class, CustomCategory::class],
    version = 13,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun incomeDao(): IncomeDao
    abstract fun budgetDao(): BudgetDao
    abstract fun familyMemberDao(): FamilyMemberDao
    abstract fun customCategoryDao(): CustomCategoryDao

    companion object {
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN isRecurring INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN recurringStartDateMillis INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE expenses ADD COLUMN recurringEndDateMillis INTEGER DEFAULT NULL")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `budgets` (
                        `id` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `limitCents` INTEGER NOT NULL,
                        `monthStartMillis` INTEGER NOT NULL,
                        `isRecurring` INTEGER NOT NULL DEFAULT 0,
                        `lastNotifiedThreshold` INTEGER NOT NULL DEFAULT 0,
                        `updatedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL DEFAULT 0,
                        `dirty` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`id`)
                    )"""
                )
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `family_members` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `relationship` TEXT NOT NULL,
                        `email` TEXT NOT NULL DEFAULT '',
                        `note` TEXT NOT NULL DEFAULT '',
                        `updatedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL DEFAULT 0,
                        `dirty` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`id`)
                    )"""
                )
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE family_members ADD COLUMN linkedUid TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE family_members ADD COLUMN status TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE family_members ADD COLUMN linkId TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN recurringDays TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE incomes ADD COLUMN isRecurring INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE incomes ADD COLUMN recurringStartDateMillis INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE incomes ADD COLUMN recurringEndDateMillis INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE budgets ADD COLUMN recurringStartDateMillis INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE budgets ADD COLUMN recurringEndDateMillis INTEGER DEFAULT NULL")
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_deleted_dateMillis` ON `expenses` (`deleted`, `dateMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_dirty` ON `expenses` (`dirty`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_incomes_deleted_dateMillis` ON `incomes` (`deleted`, `dateMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_incomes_dirty` ON `incomes` (`dirty`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budgets_deleted_monthStartMillis` ON `budgets` (`deleted`, `monthStartMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budgets_dirty` ON `budgets` (`dirty`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_family_members_deleted_name` ON `family_members` (`deleted`, `name`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_family_members_dirty` ON `family_members` (`dirty`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_family_members_email` ON `family_members` (`email`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_family_members_linkId` ON `family_members` (`linkId`)")
            }
        }

        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `custom_categories` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL DEFAULT 0,
                        `dirty` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_custom_categories_deleted_type` ON `custom_categories` (`deleted`, `type`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_custom_categories_dirty` ON `custom_categories` (`dirty`)")
            }
        }

        @Volatile private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "spendwit.db"
                )
                    .addMigrations(
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13
                    )
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build().also { INSTANCE = it }
            }
    }
}