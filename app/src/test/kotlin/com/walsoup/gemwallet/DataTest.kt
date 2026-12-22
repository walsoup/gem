package com.walsoup.gemwallet

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.walsoup.gemwallet.data.Box
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.GemDatabase
import com.walsoup.gemwallet.data.Goal
import com.walsoup.gemwallet.data.Ledger
import com.walsoup.gemwallet.data.MISC_ID
import com.walsoup.gemwallet.data.PinResult
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.data.Secrets
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class DataTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Africa/Casablanca")
    private fun at(date: String) = LocalDate.parse(date).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()

    private fun <T> ledger(block: suspend (Ledger) -> T): T {
        val db = Room.inMemoryDatabaseBuilder(context, GemDatabase::class.java).build()
        return try { runBlocking { Ledger(db) { zone }.let { it.seed(); block(it) } } } finally { db.close() }
    }

    /** The exact tables version 1 created. Opening through Room also validates the migrated schema. */
    @Test fun migratesVersion1WithoutLosingAnything() {
        val file = context.getDatabasePath(GemDatabase.NAME).apply { parentFile!!.mkdirs(); delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            old.execSQL("CREATE TABLE `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `emoji` TEXT NOT NULL, `kind` TEXT NOT NULL, `isLocked` INTEGER NOT NULL, `maxBudgetLimitCents` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            old.execSQL("CREATE TABLE `transactions` (`id` TEXT NOT NULL, `amountCents` INTEGER NOT NULL, `type` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `categoryId` TEXT NOT NULL, `note` TEXT, `isVoided` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            old.execSQL("CREATE TABLE `goals` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `targetCents` INTEGER NOT NULL, `savedCents` INTEGER NOT NULL, `dueDate` INTEGER, `createdAt` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            old.execSQL("CREATE TABLE `recurring_events` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amountCents` INTEGER NOT NULL, `type` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `interval` TEXT NOT NULL, `nextRun` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            old.execSQL("INSERT INTO categories VALUES ('expense-food','Food','🍔','expense',0,50000,1,1), ('mine','Horses','🐎','expense',0,NULL,2,2)")
            old.execSQL("INSERT INTO transactions VALUES ('t1',1250,'expense',5,'expense-food','Lunch',0,5,5), ('t2',99,'expense',6,'expense-food',NULL,1,6,6)")
            old.execSQL("INSERT INTO goals VALUES ('g','Bike',100000,2500,NULL,1,0,1)")
            old.execSQL("INSERT INTO recurring_events VALUES ('r','Rent',300000,'expense','expense-bills','monthly',7,1)")
            old.version = 1
        }
        val db = GemDatabase.open(context)
        runBlocking {
            val ledger = Ledger(db)
            val categories = ledger.categories.first().associateBy { it.id }
            assertEquals("sym:restaurant", categories.getValue("expense-food").icon)
            assertEquals(50000L, categories.getValue("expense-food").limitCents)
            assertEquals("🐎", categories.getValue("mine").icon)
            assertEquals(listOf("t1"), ledger.entries.first().map { it.id }) // t2 was voided
            assertEquals(2500L, ledger.goals.first().single().savedCents)
            assertEquals("Rent", ledger.repeats.first().single().name)
        }
        db.close()
    }

    @Test fun postingTwiceAddsOnce() = ledger { ledger ->
        ledger.save(Repeat("r", "Rent", 5000, EXPENSE, "expense-bills", "monthly", at("2026-01-31")))
        assertEquals(3, ledger.postDue(at("2026-03-31")))
        assertEquals(0, ledger.postDue(at("2026-03-31")))
        assertEquals(3, ledger.entries.first().size)
        assertEquals(at("2026-04-30"), ledger.repeats.first().single().nextRun)
    }

    @Test fun deletingACategoryKeepsItsEntries() = ledger { ledger ->
        ledger.save(Category("mine", "Horses", "🐎", EXPENSE))
        ledger.save(Entry("e", 100, EXPENSE, 1, "mine"))
        ledger.delete(ledger.categories.first().first { it.id == "mine" })
        assertEquals(MISC_ID, ledger.entries.first().single().categoryId)
        assertTrue(ledger.categories.first().none { it.id == "mine" })
        ledger.delete(ledger.categories.first().first { it.id == MISC_ID })
        assertTrue(ledger.categories.first().any { it.id == MISC_ID })
    }

    @Test fun goalsTakeMoneyAndGiveItBack() = ledger { ledger ->
        ledger.save(Goal("g", "Bike", 1000))
        ledger.addToGoal("g", 1000)
        assertTrue(ledger.goals.first().single().completed)
        ledger.addToGoal("g", -1500)
        ledger.goals.first().single().run { assertEquals(0L, savedCents); assertTrue(!completed) }
    }

    @Test fun pinLocksOutAfterFiveWrongTries() = runBlocking {
        val secrets = Secrets(context, object : Box {
            override fun seal(plain: ByteArray) = plain.reversedArray()
            override fun open(sealed: ByteArray) = sealed.reversedArray()
        })
        secrets.setPin("2580")
        assertEquals(PinResult.Correct, secrets.checkPin("2580"))
        repeat(4) { assertEquals(PinResult.Wrong(0), secrets.checkPin("0000")) }
        assertEquals(PinResult.Wrong(30_000), secrets.checkPin("0000"))
        assertTrue(secrets.checkPin("2580") is PinResult.Wrong)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(31))
        assertEquals(PinResult.Correct, secrets.checkPin("2580"))
        secrets.setApiKey(" abc ")
        assertEquals("abc", secrets.apiKey())
        secrets.setApiKey("")
        assertNull(secrets.apiKey())
    }
}
