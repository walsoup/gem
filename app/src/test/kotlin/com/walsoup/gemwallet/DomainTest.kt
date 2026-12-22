package com.walsoup.gemwallet

import com.walsoup.gemwallet.data.Csv
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.MISC_ID
import com.walsoup.gemwallet.data.OTHER_INCOME_ID
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.data.defaultCategories
import com.walsoup.gemwallet.domain.Insights
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.domain.Packing
import com.walsoup.gemwallet.domain.Recurring
import com.walsoup.gemwallet.ui.entry.press
import com.walsoup.gemwallet.ui.insights.niceCeiling
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val zone = ZoneId.of("Africa/Casablanca")
private fun at(date: String, hour: Int = 12) = LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
private fun dates(list: List<Long>) = list.map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() }

class MoneyTest {
    @Test fun parsesWhatPeopleType() {
        mapOf(
            "12" to 1200L, "12.5" to 1250L, "12,50" to 1250L, "1,234.50" to 123450L, "1.234,50" to 123450L, "1 234" to 123400L,
            "1,234" to 123400L, "0.05" to 5L, ".5" to 50L, "7." to 700L, "1,234,567" to 123456700L,
        ).forEach { (raw, cents) -> assertEquals(raw, cents, Money.parse(raw)) }
        listOf("", "abc", "12a", "-4", "999999999999").forEach { assertNull(it, Money.parse(it)) }
    }

    @Test fun formats() {
        assertEquals("$1,234.50", Money.format(123450, "USD", locale = Locale.US))
        assertEquals("$1,234", Money.format(123400, "USD", locale = Locale.US))
        assertEquals("+$5", Money.format(500, "USD", signed = true, locale = Locale.US))
        assertEquals("−$5.05", Money.format(-505, "USD", signed = true, locale = Locale.US))
        assertEquals("¥1,235", Money.format(123450, "JPY", locale = Locale.US))
        assertEquals("MAD\u00A045", Money.format(4500, "MAD", locale = Locale.US))
        val eur = Money.parts(123456, "EUR", Locale.GERMANY)
        assertEquals("1.234", eur.whole)
        assertEquals(",56", eur.fraction)
    }

    @Test fun shortens() {
        assertEquals("940", Money.short(94000, Locale.US))
        assertEquals("1.2K", Money.short(123400, Locale.US))
        assertEquals("1K", Money.short(99960, Locale.US))
        assertEquals("250K", Money.short(25_000_000, Locale.US))
        assertEquals("3.4M", Money.short(340_000_000, Locale.US))
    }

    @Test fun keypad() {
        fun type(keys: String, decimals: Int = 2) = keys.fold("") { s, c -> press(s, c, decimals) }
        assertEquals("12.34", type("12.345"))
        assertEquals("5", type("05"))
        assertEquals("0.", type("."))
        assertEquals("125", type("12.5", 0))
        assertEquals("123456789", type("1234567890"))
    }

    @Test fun axisTops() {
        assertEquals(100, niceCeiling(0))
        assertEquals(300_000, niceCeiling(230_000))
        assertEquals(1000, niceCeiling(1000))
        assertEquals(1600, niceCeiling(1001))
    }
}

class RecurringTest {
    private fun repeat(next: String, every: String, anchor: Int = 0) = Repeat("r", "Rent", 100, EXPENSE, "expense-bills", every, at(next), anchorDay = anchor)

    @Test fun endOfMonthDoesNotDrift() {
        val due = Recurring.due(repeat("2026-01-31", "monthly", 31), at("2026-04-30", 13), zone)
        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"), dates(due.dates))
        assertEquals(listOf("2026-05-31"), dates(listOf(due.next)))
    }

    @Test fun leapDayComesBack() {
        val due = Recurring.due(repeat("2024-02-29", "yearly", 29), at("2028-03-01"), zone)
        assertEquals(listOf("2024-02-29", "2025-02-28", "2026-02-28", "2027-02-28", "2028-02-29"), dates(due.dates))
    }

    @Test fun nothingBeforeItsTime() {
        val due = Recurring.due(repeat("2026-05-10", "weekly"), at("2026-05-09"), zone)
        assertTrue(due.dates.isEmpty())
        assertEquals(at("2026-05-10"), due.next)
    }
}

class InsightsTest {
    private val categories = defaultCategories(0)
    private fun spend(cents: Long, date: String, category: String = "expense-food") = Entry("$date-$cents-$category", cents, EXPENSE, at(date), category)

    @Test fun comparesWithTheSamePointLastMonth() {
        val entries = listOf(spend(1000, "2026-03-05"), spend(5000, "2026-03-25"), spend(700, "2026-04-02"), spend(300, "2026-04-10", "expense-transit"))
        val report = Insights.report(entries, categories, YearMonth.of(2026, 4), LocalDate.of(2026, 4, 10), zone)
        assertEquals(1000, report.outCents)
        assertEquals(1000, report.previousOutCents)
        assertEquals(10, report.running.size)
        assertEquals(1000, report.running.last())
        assertEquals(6000, report.previousRunning.last())
        assertEquals("expense-food", report.slices.first().category.id)
        assertEquals(.7f, report.slices.first().share, 1e-4f)
        assertEquals(8, report.quietDays)
        assertEquals(100, report.perDayCents)
    }

    @Test fun finishedMonthsCompareWhole() {
        val entries = listOf(spend(1000, "2026-01-31"), spend(900, "2026-02-03"))
        val report = Insights.report(entries, categories, YearMonth.of(2026, 2), LocalDate.of(2026, 4, 10), zone)
        assertEquals(1000, report.previousOutCents)
        assertEquals(28, report.throughDay)
    }

    @Test fun orphansCountAsOther() {
        val list = Insights.byCategory(listOf(spend(100, "2026-04-01", "gone")), categories, YearMonth.of(2026, 4), zone)
        assertEquals(MISC_ID, list.single().first.id)
    }

    @Test fun history() {
        val h = Insights.history(listOf(spend(100, "2026-04-01"), Entry("i", 500, INCOME, at("2026-02-01"), "income-gift")), YearMonth.of(2026, 4), 3, zone)
        assertEquals(listOf(500L, 0L, 0L), h.map { it.inCents })
        assertEquals(listOf(0L, 0L, 100L), h.map { it.outCents })
    }
}

class PackingTest {
    @Test fun neverOverlapsAndStaysInside() {
        for (n in 1..12) for ((w, h) in listOf(380f to 300f, 300f to 500f)) {
            val circles = Packing.pack((1..n).map { (it * 37 % 11 + 1).toFloat() }, w, h, 5f)
            assertEquals(n, circles.size)
            circles.forEachIndexed { i, a ->
                assertTrue("inside n=$n", a.x - a.r >= -.5f && a.x + a.r <= w + .5f && a.y - a.r >= -.5f && a.y + a.r <= h + .5f)
                for (b in circles.drop(i + 1)) assertTrue("overlap n=$n", hypot(a.x - b.x, a.y - b.y) >= a.r + b.r)
            }
        }
    }

    @Test fun moreMoneyNeverLooksSmaller() {
        val spread = listOf(1.2f, 1f, 1.3f, 1f, 1.1f)
        val sizes = Packing.pack(listOf(2400f, 1400f, 202f, 75f, 134f), 380f, 300f, 5f, spread).mapIndexed { i, c -> c.r / spread[i] }
        assertTrue(sizes[0] > sizes[1] && sizes[1] > sizes[2])
        assertEquals(sizes[2], sizes[3], .01f)
        assertEquals(sizes[3], sizes[4], .01f)
    }
}

class CsvTest {
    @Test fun escapes() {
        val categories = defaultCategories(0).map { if (it.id == "expense-food") it.copy(name = "Food, \"good\"") else it }
        val csv = Csv.export(
            listOf(
                Entry("1", 1250, EXPENSE, at("2026-12-01", 9), "expense-food", "=SUM(A1)"),
                Entry("2", 5, INCOME, at("2026-12-02", 9), "income-gift", "two\nlines"),
            ), categories, "MAD", zone,
        )
        assertEquals(
            "Date,Type,Category,Note,Amount,Currency\r\n" +
                "2026-12-01 09:00,Spent,\"Food, \"\"good\"\"\",'=SUM(A1),-12.50,MAD\r\n" +
                "2026-12-02 09:00,Received,Gift,\"two\nlines\",0.05,MAD\r\n", csv,
        )
    }
}
