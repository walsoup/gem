package com.walsoup.gemwallet.domain

import androidx.compose.runtime.Immutable
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.MISC_ID
import com.walsoup.gemwallet.data.OTHER_INCOME_ID
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

@Immutable
data class Draft(
    val cents: Long,
    val type: String,
    val categoryId: String,
    val note: String?,
    val date: LocalDate,
)

/** An inclusive stretch of days and how to say it back. */
@Immutable
data class Span(val from: LocalDate, val to: LocalDate, val label: String)

sealed interface Understood {
    data class Entries(val drafts: List<Draft>) : Understood
    data class Spent(val span: Span, val category: Category?) : Understood
    data class Received(val span: Span) : Understood
    data class Biggest(val span: Span) : Understood
    data object Balance : Understood
    data object Budget : Understood
    data object Unknown : Understood
}

/** Turns "coffee 25 and taxi 40 yesterday" into entries, and simple questions into lookups. On-device. */
class QuickParser(
    private val categories: List<Category>,
    private val history: List<Entry> = emptyList(),
    private val today: LocalDate = LocalDate.now(),
) {
    fun read(raw: String): Understood {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return Understood.Unknown
        return if (isQuestion(text)) question(text) else entries(raw.trim())
    }

    // Questions

    private fun isQuestion(text: String) =
        text.endsWith("?") || QUESTION_START.containsMatchIn(text)

    private fun question(text: String): Understood {
        val span = span(text)
        return when {
            Q_BIGGEST.containsMatchIn(text) -> Understood.Biggest(span)
            Q_BUDGET.containsMatchIn(text) -> Understood.Budget
            Q_SPENT.containsMatchIn(text) ->
                Understood.Spent(span, category(text, EXPENSE))
            Q_RECEIVED.containsMatchIn(text) -> Understood.Received(span)
            Q_BALANCE.containsMatchIn(text) -> Understood.Balance
            else -> Understood.Unknown
        }
    }

    private fun span(text: String): Span {
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val month = YearMonth.from(today)
        return when {
            "yesterday" in text -> Span(today.minusDays(1), today.minusDays(1), "yesterday")
            "today" in text -> Span(today, today, "today")
            "last week" in text -> Span(weekStart.minusWeeks(1), weekStart.minusDays(1), "last week")
            "week" in text -> Span(weekStart, today, "this week")
            "last month" in text -> month.minusMonths(1).let { Span(it.atDay(1), it.atEndOfMonth(), "last month") }
            "year" in text -> Span(today.withDayOfYear(1), today, "this year")
            else -> {
                val named = MONTH_PATTERNS.firstOrNull { (_, regex) -> regex.containsMatchIn(text) }?.first
                if (named == null) Span(month.atDay(1), today, "this month")
                else {
                    val year = if (named > today.month) today.year - 1 else today.year
                    val m = YearMonth.of(year, named)
                    Span(m.atDay(1), minOf(m.atEndOfMonth(), today), "in " + named.name.lowercase().replaceFirstChar(Char::uppercase))
                }
            }
        }
    }

    // Entries

    private data class Piece(val text: String, val cents: Long, val date: LocalDate?, val signed: Boolean)

    private fun entries(raw: String): Understood {
        val pieces = mutableListOf<Piece>()
        var waiting = ""
        for (part in raw.split(SPLIT).map(String::trim).filter(String::isNotEmpty)) {
            val (withoutDate, date) = takeDate(part)
            val amount = AMOUNT.findAll(withoutDate).maxByOrNull { score(it) }
            val cents = amount?.let(::cents)
            if (amount == null || cents == null || cents == 0L) {
                // "bread and milk 30": keep the words for the amount that follows, or the one before.
                if (date != null && withoutDate.isBlank() && pieces.isNotEmpty()) pieces[pieces.lastIndex] = pieces.last().copy(date = date)
                else waiting = listOf(waiting, part).filter(String::isNotBlank).joinToString(" and ")
                continue
            }
            val words = withoutDate.removeRange(amount.range)
            pieces += Piece(
                text = listOf(waiting, words).filter(String::isNotBlank).joinToString(" and "),
                cents = cents,
                date = date,
                signed = amount.groupValues[1] == "+",
            )
            waiting = ""
        }
        if (pieces.isEmpty()) return Understood.Unknown
        if (waiting.isNotEmpty()) pieces[pieces.lastIndex] = pieces.last().let { it.copy(text = it.text + " and " + waiting) }
        val shared = pieces.mapNotNull { it.date }.singleOrNull()
        return Understood.Entries(pieces.map { draft(it, it.date ?: shared ?: today) })
    }

    private fun draft(piece: Piece, date: LocalDate): Draft {
        val lower = piece.text.lowercase()
        val received = piece.signed || INCOME_CUES.containsMatchIn(lower)
        val type = if (received && !EXPENSE_CUES.containsMatchIn(lower)) INCOME else EXPENSE
        val category = category(lower, type) ?: remembered(lower, type)
        val note = tidy(piece.text)
        return Draft(
            cents = piece.cents,
            type = type,
            categoryId = category?.id ?: if (type == INCOME) OTHER_INCOME_ID else MISC_ID,
            note = note.takeUnless { it.isEmpty() || it.equals(category?.name, ignoreCase = true) },
            date = date,
        )
    }

    private fun score(m: MatchResult): Int =
        (if (m.groupValues[1].isNotEmpty()) 2 else 0) + (if (m.groupValues[4].isNotEmpty()) 4 else 0) +
            (if (m.groupValues[3].isNotEmpty()) 1 else 0) + (if (m.value.any { it in "$€£" }) 4 else 0)

    private fun cents(m: MatchResult): Long? {
        val base = Money.parse(m.groupValues[2]) ?: return null
        val scale = when (m.groupValues[3].lowercase()) { "k" -> 1_000L; "m" -> 1_000_000L; else -> 1L }
        return (base * scale).takeIf { it <= Money.MAX_CENTS }
    }

    /** Your own category names win, then a table of everyday words. */
    private fun category(text: String, type: String): Category? {
        val pool = categories.filter { if (type == INCOME) it.isIncome else !it.isIncome }
        val words = WORD.findAll(text).map { it.value }.toList()
        pool.filter { it.id != MISC_ID && it.id != OTHER_INCOME_ID }.firstOrNull { c ->
            val name = c.name.lowercase()
            if (' ' in name) name in text else words.any { same(it, name) }
        }?.let { return it }
        val table = if (type == INCOME) INCOME_WORDS else EXPENSE_WORDS
        for ((id, keys) in table) if (words.any { w -> keys.any { same(w, it) } }) pool.firstOrNull { it.id == id }?.let { return it }
        return null
    }

    /** Falls back on where you filed a similar note before. */
    private fun remembered(text: String, type: String): Category? {
        val words = WORD.findAll(text).map { it.value }.filter { it.length > 2 && it !in FILLER }.toSet()
        if (words.isEmpty()) return null
        val hit = history.asSequence().filter { it.type == type && it.note != null }
            .firstOrNull { e -> WORD.findAll(e.note!!.lowercase()).any { it.value in words } }
        return hit?.let { h -> categories.firstOrNull { it.id == h.categoryId } }
    }

    private fun same(word: String, key: String) = word == key || word == key + "s" || word + "s" == key

    private fun takeDate(part: String): Pair<String, LocalDate?> {
        DAYS_AGO.find(part)?.let { m ->
            val n = m.groupValues[1].toLong() * if (m.groupValues[2].startsWith("week", true)) 7 else 1
            return part.removeRange(m.range) to today.minusDays(n.coerceAtMost(3650))
        }
        DAY_WORD.find(part)?.let { m ->
            val date = when (val word = m.groupValues[1].lowercase()) {
                "today", "tonight", "this morning" -> today
                "yesterday", "last night" -> today.minusDays(1)
                else -> today.with(TemporalAdjusters.previous(DayOfWeek.valueOf(word.removePrefix("last ").uppercase())))
            }
            return part.removeRange(m.range) to date
        }
        return part to null
    }

    private fun tidy(text: String): String {
        val words = text.trim().split(WHITESPACE).toMutableList()
        while (words.isNotEmpty() && words.first().lowercase().trim(*PUNCT) in FILLER) words.removeAt(0)
        while (words.isNotEmpty() && words.last().lowercase().trim(*PUNCT) in FILLER) words.removeAt(words.lastIndex)
        return words.joinToString(" ").trim(*PUNCT).replaceFirstChar(Char::uppercase)
    }

    private companion object {
        val PUNCT = charArrayOf(' ', '.', ',', ':', ';', '-', '!')
        val WHITESPACE = Regex("\\s+")
        val Q_BIGGEST = Regex("\\b(biggest|largest|most expensive)\\b")
        val Q_BUDGET = Regex("\\b(budget|limits?|can i (spend|afford))\\b")
        val Q_SPENT = Regex("\\b(spend|spent|spending|cost|paid for|pay for)\\b")
        val Q_RECEIVED = Regex("\\b(earn(ed)?|receive(d)?|made|make|income|came in|get paid)\\b")
        val Q_BALANCE = Regex("\\b(balance|left|have|available|broke)\\b")
        val MONTH_PATTERNS = Month.entries.map { it to Regex("\\b(in|during|for)\\s+${it.name.lowercase()}\\b") }
        val WORD = Regex("[\\p{L}']+")
        val SPLIT = Regex("\\s*(?:\\n|;|,\\s+|\\s+(?:and|then|plus|et)\\s+|\\s+&\\s+)\\s*", RegexOption.IGNORE_CASE)
        // sign, number, k/m, currency word
        val AMOUNT = Regex("(\\+?)\\s*[$€£]?\\s*(?<![\\p{L}\\d])(\\d[\\d.,]*\\d|\\d)([km](?!\\p{L}))?\\s*(dhs?\\b|dirhams?\\b|mad\\b|eur(?:os?)?\\b|usd\\b|dollars?\\b|bucks\\b|gbp\\b|pounds?\\b|[$€£])?", RegexOption.IGNORE_CASE)
        val DAYS_AGO = Regex("\\b(\\d{1,3})\\s+(days?|weeks?)\\s+ago\\b", RegexOption.IGNORE_CASE)
        val DAY_WORD = Regex("\\b(?:on\\s+)?(today|tonight|this morning|yesterday|last night|(?:last\\s+)?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday))\\b", RegexOption.IGNORE_CASE)
        val QUESTION_START = Regex("^(how|what|what's|whats|where|when|which|why|who|can|could|am|do|did|is|are|show|tell)\\b")
        val INCOME_CUES = Regex("\\b(got paid|paid me|gave me|sent me|received?|earned|income|salary|paycheck|payday|refund(ed)?|reimbursed|sold|bonus|won|found|deposit)\\b")
        val EXPENSE_CUES = Regex("\\b(spent|bought|paid for|paid to|lost)\\b")
        val FILLER = setOf(
            "i", "i've", "a", "an", "the", "on", "for", "at", "to", "in", "of", "my", "some", "from", "with", "and", "was", "were", "it",
            "spent", "spend", "paid", "pay", "bought", "buy", "got", "get", "add", "log", "put", "received", "receive", "earned", "just", "me", "cost", "costs",
        )
        val EXPENSE_WORDS = listOf(
            "expense-coffee" to setOf("coffee", "cafe", "café", "latte", "espresso", "cappuccino", "starbucks", "tea", "atay", "qahwa"),
            "expense-food" to setOf(
                "food", "lunch", "dinner", "breakfast", "brunch", "snack", "groceries", "grocery", "restaurant", "pizza", "burger", "sandwich",
                "tacos", "taco", "tajine", "sushi", "bread", "milk", "meat", "chicken", "fruit", "vegetable", "supermarket", "marjane", "carrefour", "bim",
                "mcdonald's", "mcdonalds", "kfc", "meal", "courses", "hanout",
            ),
            "expense-transit" to setOf(
                "bus", "taxi", "tram", "train", "metro", "uber", "careem", "indrive", "petrol", "gas", "fuel", "diesel", "gasoil", "parking", "toll", "ticket", "oncf", "flight", "transport",
            ),
            "expense-bills" to setOf("bill", "rent", "electricity", "water", "internet", "wifi", "phone", "recharge", "insurance", "tax", "taxes", "heating", "loan"),
            "expense-subscriptions" to setOf("subscription", "netflix", "spotify", "youtube", "icloud", "prime", "disney", "patreon", "membership"),
            "expense-entertainment" to setOf("game", "games", "steam", "movie", "cinema", "concert", "party", "bar", "bowling", "fun", "psn", "xbox", "book"),
            "expense-shopping" to setOf("shopping", "clothes", "shoes", "shirt", "pants", "jacket", "amazon", "zara", "electronics", "headphones", "gift"),
            "expense-savings" to setOf("savings", "saving"),
        )
        val INCOME_WORDS = listOf(
            "income-paycheck" to setOf("salary", "paycheck", "wage", "wages", "payday", "paid", "bonus"),
            "income-side-hustle" to setOf("freelance", "client", "gig", "sold", "commission", "tutoring"),
            "income-gift" to setOf("gift", "birthday", "mom", "dad", "gave", "eid"),
            "income-atm" to setOf("cash", "atm", "withdrew", "withdrawal"),
        )
    }
}
