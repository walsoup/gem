package com.walsoup.gemwallet

import com.walsoup.gemwallet.data.Csv
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.MISC_ID
import com.walsoup.gemwallet.data.OTHER_INCOME_ID
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.data.defaultCategories
import com.walsoup.gemwallet.domain.Answers
import com.walsoup.gemwallet.domain.Insights
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.domain.Packing
import com.walsoup.gemwallet.domain.QuickParser
import com.walsoup.gemwallet.domain.Recurring
import com.walsoup.gemwallet.domain.Understood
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

class QuickParserTest {
    private val categories = defaultCategories(0)
    private val today = LocalDate.of(2026, 12, 22) // a Tuesday
    private val history = listOf(Entry("h", 100, EXPENSE, 0, "expense-entertainment", "Padel with Omar"))
    private val parser = QuickParser(categories, history, today)
    private fun drafts(text: String) = (parser.read(text) as Understood.Entries).drafts
    private fun one(text: String) = drafts(text).single()

    @Test fun simple() = one("coffee 25").run {
        assertEquals(2500, cents); assertEquals(EXPENSE, type); assertEquals("expense-coffee", categoryId); assertNull(note); assertEquals(today, date)
    }

    @Test fun sentence() = one("I spent 45.50 dh on lunch at Snack Amine yesterday").run {
        assertEquals(4550, cents); assertEquals("expense-food", categoryId); assertEquals("Lunch at Snack Amine", note); assertEquals(today.minusDays(1), date)
    }

    @Test fun several() {
        val d = drafts("lunch 45 and taxi 20, netflix 65")
        assertEquals(listOf(4500L, 2000L, 6500L), d.map { it.cents })
        assertEquals(listOf("expense-food", "expense-transit", "expense-subscriptions"), d.map { it.categoryId })
    }

    @Test fun wordsBeforeTheAmountStayTogether() = one("Bread and milk 32 yesterday").run {
        assertEquals(3200, cents); assertEquals("Bread and milk", note); assertEquals("expense-food", categoryId); assertEquals(today.minusDays(1), date)
    }

    @Test fun decimalCommaIsNotASeparator() = assertEquals(1250, one("coffee 12,50").cents)

    @Test fun income() {
        one("got paid 9k").run { assertEquals(900000, cents); assertEquals(INCOME, type); assertEquals("income-paycheck", categoryId) }
        one("+200 from mom").run { assertEquals(INCOME, type); assertEquals("income-gift", categoryId); assertEquals("Mom", note) }
        one("received 50").run { assertEquals(INCOME, type); assertEquals(OTHER_INCOME_ID, categoryId); assertNull(note) }
    }

    @Test fun dates() {
        assertEquals(LocalDate.of(2026, 12, 21), one("taxi 20 on monday").date)
        assertEquals(LocalDate.of(2026, 12, 15), one("taxi 20 last tuesday").date)
        one("taxi 20 3 days ago").run { assertEquals(2000, cents); assertEquals(LocalDate.of(2026, 12, 19), date) }
    }

    @Test fun picksTheMoneyNotTheCount() = assertEquals(6000, one("2 pizzas for 60 dh").cents)

    @Test fun remembersWhereYouPutThings() = assertEquals("expense-entertainment", one("padel 80").categoryId)

    @Test fun unknownWordsGoToOther() = assertEquals(MISC_ID, one("zorblax 80").categoryId)

    @Test fun questions() {
        (parser.read("how much did I spend on food last month?") as Understood.Spent).run {
            assertEquals("expense-food", category?.id); assertEquals(LocalDate.of(2026, 11, 1), span.from); assertEquals(LocalDate.of(2026, 11, 30), span.to)
        }
        assertEquals("this week", (parser.read("How much did I spend this week?") as Understood.Spent).span.label)
        assertEquals("in November", (parser.read("what did i spend in november") as Understood.Spent).span.label)
        assertTrue(parser.read("what's my balance") is Understood.Balance)
        assertTrue(parser.read("how much do I have left?") is Understood.Balance)
        assertTrue(parser.read("biggest expense this year?") is Understood.Biggest)
        assertTrue(parser.read("how much did I earn this year?") is Understood.Received)
        assertTrue(parser.read("am I over my budget?") is Understood.Budget)
        assertTrue(parser.read("should I buy a boat?") is Understood.Unknown)
        assertTrue(parser.read("hello") is Understood.Unknown)
    }

    @Test fun answers() {
        val entries = listOf(
            Entry("a", 4000, EXPENSE, at("2026-12-21"), "expense-food", "Lunch"), Entry("b", 9000, EXPENSE, at("2026-12-22"), "expense-transit"),
        )
        val answers = Answers(entries, categories, 100_00, 0, today, zone) { Money.format(it, "USD", locale = Locale.US) }
        assertEquals("You spent $130 this week, across 2 entries. The most went on transit: $90.", answers.answer(parser.read("how much did I spend this week?")))
        assertEquals("You spent $40 on food this month, in one entry.", answers.answer(parser.read("how much did I spend on food?")))
        assertEquals("Your biggest expense today was $90 for transit.", answers.answer(parser.read("biggest expense today?")))
        assertNull(answers.answer(Understood.Unknown))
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
