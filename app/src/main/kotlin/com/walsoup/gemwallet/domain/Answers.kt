package com.walsoup.gemwallet.domain

import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.Entry
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Plain-sentence answers to what [QuickParser] recognised, worked out on the phone. */
class Answers(
    private val entries: List<Entry>,
    private val categories: List<Category>,
    private val availableCents: Long,
    private val setAsideCents: Long,
    private val today: LocalDate,
    private val zone: ZoneId,
    private val money: (Long) -> String,
) {
    private val names = categories.associate { it.id to it.name }

    fun answer(question: Understood): String? = when (question) {
        is Understood.Spent -> {
            val list = within(question.span).filter { !it.isIncome && (question.category == null || it.categoryId == question.category.id) }
            val on = question.category?.let { " on ${it.name.lowercase()}" }.orEmpty()
            val label = question.span.label
            if (list.isEmpty()) "You haven't spent anything$on $label."
            else buildString {
                append("You spent ${money(list.sumOf { it.amountCents })}$on $label")
                append(if (list.size == 1) ", in one entry." else ", across ${list.size} entries.")
                if (question.category == null) {
                    val (id, sum) = list.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { it.amountCents } }.maxBy { it.value }
                    if (sum < list.sumOf { it.amountCents }) append(" The most went on ${(names[id] ?: "other").lowercase()}: ${money(sum)}.")
                }
            }
        }
        is Understood.Received -> {
            val sum = within(question.span).filter { it.isIncome }.sumOf { it.amountCents }
            if (sum == 0L) "Nothing has come in ${question.span.label}." else "${money(sum)} came in ${question.span.label}."
        }
        is Understood.Biggest -> within(question.span).filter { !it.isIncome }.maxByOrNull { it.amountCents }?.let {
            "Your biggest expense ${question.span.label} was ${money(it.amountCents)} for ${it.note ?: (names[it.categoryId] ?: "other").lowercase()}."
        } ?: "You haven't spent anything ${question.span.label}."
        Understood.Balance -> "You have ${money(availableCents)} available." + if (setAsideCents > 0) " Another ${money(setAsideCents)} is set aside for goals." else ""
        Understood.Budget -> budget()
        else -> null
    }

    private fun budget(): String {
        val limited = categories.filter { it.limitCents != null }
        if (limited.isEmpty()) return "You haven't set any limits yet. You can add them under Plan. You have ${money(availableCents)} available."
        val spent = Insights.byCategory(entries, categories, YearMonth.from(today), zone).associate { it.first.id to it.second }
        val left = limited.map { it to it.limitCents!! - (spent[it.id] ?: 0) }
        val total = left.sumOf { it.second }
        val over = left.filter { it.second < 0 }.minByOrNull { it.second }
        return (if (total >= 0) "You have ${money(total)} left within your limits this month." else "You're ${money(-total)} over your limits this month.") +
            (over?.let { " ${it.first.name} is over by ${money(-it.second)}." } ?: "")
    }

    private fun within(span: Span) = entries.filter { it.day(zone) in span.from..span.to }
}
