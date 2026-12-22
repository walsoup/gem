package com.walsoup.gemwallet.data

import androidx.room.withTransaction
import com.walsoup.gemwallet.domain.Recurring
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Every write to the ledger goes through here. */
class Ledger(private val db: GemDatabase, private val zone: () -> ZoneId = ZoneId::systemDefault) {
    private val dao = db.ledger()
    private val recurringLock = Mutex()

    val categories = dao.categories()
    val entries = dao.entries()
    val goals = dao.goals()
    val repeats = dao.repeats()

    suspend fun seed() {
        if (dao.categoryCount() > 0) return
        dao.addMissingCategories(defaultCategories())
    }

    suspend fun save(entry: Entry) = dao.put(entry.copy(updatedAt = System.currentTimeMillis()))
    suspend fun saveAll(entries: List<Entry>) {
        if (entries.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.putAll(entries.map { it.copy(updatedAt = now) })
    }
    suspend fun deleteEntry(id: String) = dao.deleteEntry(id)
    suspend fun deleteEntries(ids: List<String>) {
        if (ids.isEmpty()) return
        dao.deleteEntries(ids)
    }

    suspend fun save(category: Category) = dao.put(category.copy(updatedAt = System.currentTimeMillis()))

    /** Entries move to "Other" so no money disappears from the totals. */
    suspend fun delete(category: Category) {
        if (category.isLocked) return
        val home = if (category.isIncome) OTHER_INCOME_ID else MISC_ID
        db.withTransaction {
            dao.addMissingCategories(defaultCategories().filter { it.id == home })
            dao.moveEntries(category.id, home)
            dao.moveRepeats(category.id, home)
            dao.deleteCategory(category.id)
        }
    }

    suspend fun save(goal: Goal) = dao.put(goal.copy(completed = goal.savedCents >= goal.targetCents))
    suspend fun deleteGoal(id: String) = dao.deleteGoal(id)
    suspend fun addToGoal(id: String, delta: Long) = dao.addToGoal(id, delta)

    suspend fun save(repeat: Repeat) {
        val anchor = repeat.anchorDay.takeIf { it in 1..31 }
            ?: Instant.ofEpochMilli(repeat.nextRun).atZone(zone()).dayOfMonth
        dao.put(repeat.copy(anchorDay = anchor))
    }

    suspend fun deleteRepeat(id: String) = dao.deleteRepeat(id)

    /**
     * Posts everything that has come due. Entry ids are derived from the schedule and the date, so
     * running this twice (the worker and an app launch at once, say) can't post anything twice.
     */
    suspend fun postDue(now: Long = System.currentTimeMillis()): Int = recurringLock.withLock {
        val due = dao.dueRepeats(now)
        if (due.isEmpty()) return@withLock 0
        var posted = 0
        db.withTransaction {
            for (repeat in dao.dueRepeats(now)) {
                val (dates, next) = Recurring.due(repeat, now, zone())
                dao.addMissing(dates.map {
                    Entry(
                        id = "${repeat.id}:$it",
                        amountCents = repeat.amountCents,
                        type = repeat.type,
                        timestamp = it,
                        categoryId = repeat.categoryId,
                        note = repeat.name,
                    )
                })
                dao.put(repeat.copy(nextRun = next))
                posted += dates.size
            }
        }
        posted
    }

    suspend fun eraseAll() = db.withTransaction {
        dao.clearEntries()
        dao.clearGoals()
        dao.clearRepeats()
        dao.clearCategories()
        dao.addMissingCategories(defaultCategories())
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}
