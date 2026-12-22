package com.walsoup.gemwallet.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

const val EXPENSE = "expense"
const val INCOME = "income"
const val SYSTEM = "system"

/** Expenses with no better home, and what's left behind when a category is deleted. */
const val MISC_ID = "expense-misc"
const val OTHER_INCOME_ID = "income-custom"

@Immutable
@Entity(tableName = "categories")
data class Category(
    @PrimaryKey val id: String,
    val name: String,
    /** `sym:<name>` for a bundled symbol, otherwise a literal emoji from version 1. */
    @ColumnInfo(name = "emoji") val icon: String,
    val kind: String,
    val isLocked: Boolean = false,
    @ColumnInfo(name = "maxBudgetLimitCents") val limitCents: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "") val shape: String = "",
    @ColumnInfo(defaultValue = "0") val tone: Int = 0,
) {
    val isIncome get() = kind == INCOME
}

@Immutable
@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["isVoided", "timestamp", "createdAt"]),
        Index(value = ["categoryId"]),
    ],
)
data class Entry(
    @PrimaryKey val id: String,
    val amountCents: Long,
    val type: String,
    val timestamp: Long,
    val categoryId: String,
    val note: String? = null,
    val isVoided: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isIncome get() = type == INCOME
    val signedCents get() = if (isIncome) amountCents else -amountCents
}

@Immutable
@Entity(
    tableName = "goals",
    indices = [Index(value = ["enabled", "completed", "createdAt"])],
)
data class Goal(
    @PrimaryKey val id: String,
    val name: String,
    val targetCents: Long,
    val savedCents: Long = 0,
    val dueDate: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completed: Boolean = false,
    val enabled: Boolean = true,
) {
    val progress get() = if (targetCents <= 0) 0f else (savedCents.toFloat() / targetCents).coerceIn(0f, 1f)
}

@Immutable
@Entity(
    tableName = "recurring_events",
    indices = [Index(value = ["enabled", "nextRun"])],
)
data class Repeat(
    @PrimaryKey val id: String,
    val name: String,
    val amountCents: Long,
    val type: String,
    val categoryId: String,
    val interval: String,
    val nextRun: Long,
    val enabled: Boolean = true,
    /** Day of month the schedule was made for, so the 31st survives February. */
    @ColumnInfo(defaultValue = "0") val anchorDay: Int = 0,
) {
    val isIncome get() = type == INCOME
}

@Dao
interface LedgerDao {
    @Query("SELECT COUNT(*) FROM categories")
    suspend fun categoryCount(): Int

    @Query("SELECT * FROM categories ORDER BY createdAt, rowid")
    fun categories(): Flow<List<Category>>

    @Query("SELECT * FROM transactions WHERE isVoided = 0 ORDER BY timestamp DESC, createdAt DESC")
    fun entries(): Flow<List<Entry>>

    @Query("SELECT * FROM goals WHERE enabled = 1 ORDER BY completed, createdAt")
    fun goals(): Flow<List<Goal>>

    @Query("SELECT * FROM recurring_events ORDER BY enabled DESC, nextRun")
    fun repeats(): Flow<List<Repeat>>

    @Query("SELECT * FROM recurring_events WHERE enabled = 1 AND nextRun <= :now")
    suspend fun dueRepeats(now: Long): List<Repeat>

    @Upsert suspend fun put(category: Category)
    @Upsert suspend fun put(entry: Entry)
    @Upsert suspend fun putAll(entries: List<Entry>)
    @Upsert suspend fun put(goal: Goal)
    @Upsert suspend fun put(repeat: Repeat)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMissing(entries: List<Entry>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMissingCategories(categories: List<Category>)

    @Query("DELETE FROM transactions WHERE id = :id") suspend fun deleteEntry(id: String)
    @Query("DELETE FROM transactions WHERE id IN (:ids)") suspend fun deleteEntries(ids: List<String>)
    @Query("DELETE FROM goals WHERE id = :id") suspend fun deleteGoal(id: String)
    @Query("DELETE FROM recurring_events WHERE id = :id") suspend fun deleteRepeat(id: String)
    @Query("DELETE FROM categories WHERE id = :id") suspend fun deleteCategory(id: String)

    @Query("UPDATE transactions SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveEntries(from: String, to: String)

    @Query("UPDATE recurring_events SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveRepeats(from: String, to: String)

    @Query("UPDATE goals SET savedCents = MAX(0, savedCents + :delta), completed = (MAX(0, savedCents + :delta) >= targetCents) WHERE id = :id")
    suspend fun addToGoal(id: String, delta: Long)

    @Query("DELETE FROM transactions") suspend fun clearEntries()
    @Query("DELETE FROM goals") suspend fun clearGoals()
    @Query("DELETE FROM recurring_events") suspend fun clearRepeats()
    @Query("DELETE FROM categories") suspend fun clearCategories()
}

@Database(entities = [Category::class, Entry::class, Goal::class, Repeat::class], version = 3)
abstract class GemDatabase : RoomDatabase() {
    abstract fun ledger(): LedgerDao

    companion object {
        const val NAME = "gemwallet_database"

        fun open(context: Context): GemDatabase =
            Room.databaseBuilder(context, GemDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()

        /** Keeps every row from version 1; default categories trade their emoji for symbols. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN shape TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE categories ADD COLUMN tone INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE recurring_events ADD COLUMN anchorDay INTEGER NOT NULL DEFAULT 0")
                for (c in defaultCategories(0)) {
                    db.execSQL(
                        "UPDATE categories SET emoji = ?, shape = ?, tone = ? WHERE id = ?",
                        arrayOf<Any>(c.icon, c.shape, c.tone, c.id),
                    )
                }
            }
        }

        /** Adds query indexes for fast sorting, filtering, and recurring checks. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_isVoided_timestamp_createdAt` ON `transactions` (`isVoided`, `timestamp`, `createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_goals_enabled_completed_createdAt` ON `goals` (`enabled`, `completed`, `createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recurring_events_enabled_nextRun` ON `recurring_events` (`enabled`, `nextRun`)")
            }
        }
    }
}

fun defaultCategories(now: Long = System.currentTimeMillis()): List<Category> {
    var t = now
    fun c(id: String, name: String, icon: String, kind: String, shape: String, tone: Int, locked: Boolean = false) =
        Category(id, name, "sym:$icon", kind, locked, null, t, t++, shape, tone)
    return listOf(
        c("expense-food", "Food", "restaurant", EXPENSE, "cookie9", 0),
        c("expense-coffee", "Coffee", "local_cafe", EXPENSE, "clover4", 3),
        c("expense-transit", "Transit", "directions_bus", EXPENSE, "slanted", 2),
        c("expense-shopping", "Shopping", "shopping_bag", EXPENSE, "gem", 3),
        c("expense-bills", "Bills", "receipt_long", EXPENSE, "arch", 1),
        c("expense-entertainment", "Fun", "sports_esports", EXPENSE, "sunny", 2),
        c("expense-subscriptions", "Subscriptions", "subscriptions", EXPENSE, "pill", 3),
        c("expense-savings", "Savings", "savings", SYSTEM, "cookie6", 1, locked = true),
        c(MISC_ID, "Other", "category", SYSTEM, "circle", 3, locked = true),
        c("income-paycheck", "Paycheck", "work", INCOME, "cookie7", 0),
        c("income-side-hustle", "Side job", "rocket_launch", INCOME, "clover8", 1),
        c("income-gift", "Gift", "redeem", INCOME, "flower", 2),
        c("income-atm", "Cash", "local_atm", INCOME, "bun", 3),
        c(OTHER_INCOME_ID, "Other income", "payments", INCOME, "circle", 1, locked = true),
    )
}
