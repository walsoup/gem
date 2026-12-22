package com.walsoup.gemwallet.domain

import com.walsoup.gemwallet.data.Repeat
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

enum class Every(val key: String, val label: String) {
    Day("daily", "Every day"),
    Week("weekly", "Every week"),
    Month("monthly", "Every month"),
    Year("yearly", "Every year");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: Month
    }
}

object Recurring {
    data class Due(val dates: List<Long>, val next: Long)

    fun next(from: ZonedDateTime, every: Every, anchorDay: Int): ZonedDateTime = when (every) {
        Every.Day -> from.plusDays(1)
        Every.Week -> from.plusWeeks(1)
        Every.Month -> from.withDayOfMonth(1).plusMonths(1).onAnchor(anchorDay)
        Every.Year -> from.withDayOfMonth(1).plusYears(1).onAnchor(anchorDay)
    }

    /** All dates up to [now] that haven't been posted yet, and the first one after it. */
    fun due(repeat: Repeat, now: Long, zone: ZoneId): Due {
        val every = Every.of(repeat.interval)
        var at = Instant.ofEpochMilli(repeat.nextRun).atZone(zone)
        val anchor = repeat.anchorDay.takeIf { it in 1..31 } ?: at.dayOfMonth
        val dates = mutableListOf<Long>()
        while (at.toInstant().toEpochMilli() <= now) {
            dates += at.toInstant().toEpochMilli()
            at = next(at, every, anchor)
        }
        return Due(dates, at.toInstant().toEpochMilli())
    }

    /** What a schedule costs per month on average, for the summary line. */
    fun perMonth(repeat: Repeat): Long = when (Every.of(repeat.interval)) {
        Every.Day -> repeat.amountCents * 365 / 12
        Every.Week -> repeat.amountCents * 52 / 12
        Every.Month -> repeat.amountCents
        Every.Year -> repeat.amountCents / 12
    }

    private fun ZonedDateTime.onAnchor(day: Int): ZonedDateTime =
        withDayOfMonth(day.coerceAtMost(YearMonth.from(this).lengthOfMonth()))
}
