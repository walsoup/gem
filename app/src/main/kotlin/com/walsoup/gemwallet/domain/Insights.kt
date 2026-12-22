package com.walsoup.gemwallet.domain

import androidx.compose.runtime.Immutable
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.MISC_ID
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

fun Entry.day(zone: ZoneId): LocalDate = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()

@Immutable
data class Slice(val category: Category, val cents: Long, val share: Float, val previousCents: Long)

@Immutable
data class MonthTotals(val month: YearMonth, val inCents: Long, val outCents: Long)

@Immutable
data class MonthReport(
    val month: YearMonth,
    val inCents: Long,
    val outCents: Long,
    /** Spending up to the same day of the month before; the whole month once this one is over. */
    val previousOutCents: Long,
    /** The day the comparison runs to. */
    val throughDay: Int,
    val slices: List<Slice>,
    /** Running total per day, only as far as today for the current month. */
    val running: List<Long>,
    val previousRunning: List<Long>,
    val perDayCents: Long,
    val quietDays: Int,
    val biggest: Entry?,
)

object Insights {
    fun balance(entries: List<Entry>, openingCents: Long): Long {
        var total = openingCents
        for (i in entries.indices) total += entries[i].signedCents
        return total
    }

    fun totals(entries: List<Entry>, month: YearMonth, zone: ZoneId): MonthTotals {
        val start = monthStartMillis(month, zone)
        val end = monthStartMillis(month.plusMonths(1), zone)
        var received = 0L
        var spent = 0L
        for (i in entries.indices) {
            val e = entries[i]
            val ts = e.timestamp
            if (ts >= start && ts < end) {
                if (e.isIncome) received += e.amountCents else spent += e.amountCents
            }
        }
        return MonthTotals(month, received, spent)
    }

    fun history(entries: List<Entry>, until: YearMonth, months: Int, zone: ZoneId): List<MonthTotals> {
        if (months <= 0) return emptyList()
        val firstMonth = until.minusMonths((months - 1).toLong())
        val monthList = Array(months) { i -> firstMonth.plusMonths(i.toLong()) }
        val bounds = LongArray(months + 1) { i ->
            monthStartMillis(if (i < months) monthList[i] else until.plusMonths(1), zone)
        }
        val windowStart = bounds[0]
        val windowEnd = bounds[months]
        val inCents = LongArray(months)
        val outCents = LongArray(months)

        for (i in entries.indices) {
            val e = entries[i]
            val ts = e.timestamp
            if (ts < windowStart || ts >= windowEnd) continue
            // Linear scan from newest month (most entries are recent) for small months count.
            var idx = months - 1
            while (idx > 0 && ts < bounds[idx]) idx--
            if (e.isIncome) inCents[idx] += e.amountCents else outCents[idx] += e.amountCents
        }
        return List(months) { i -> MonthTotals(monthList[i], inCents[i], outCents[i]) }
    }

    fun byCategory(entries: List<Entry>, categories: List<Category>, month: YearMonth, zone: ZoneId): List<Pair<Category, Long>> {
        if (categories.isEmpty()) return emptyList()
        val start = monthStartMillis(month, zone)
        val end = monthStartMillis(month.plusMonths(1), zone)
        val byId = HashMap<String, Category>(categories.size * 2)
        for (i in categories.indices) {
            val c = categories[i]
            byId[c.id] = c
        }
        val fallback = byId[MISC_ID] ?: categories[0]
        val sums = HashMap<Category, Long>()
        for (i in entries.indices) {
            val e = entries[i]
            if (e.isIncome) continue
            val ts = e.timestamp
            if (ts < start || ts >= end) continue
            val cat = byId[e.categoryId] ?: fallback
            sums[cat] = (sums[cat] ?: 0L) + e.amountCents
        }
        if (sums.isEmpty()) return emptyList()
        return sums.entries.map { it.key to it.value }.sortedByDescending { it.second }
    }

    fun report(entries: List<Entry>, categories: List<Category>, month: YearMonth, today: LocalDate, zone: ZoneId): MonthReport {
        val before = month.minusMonths(1)
        val isCurrent = YearMonth.from(today) == month
        val through = if (isCurrent) today.dayOfMonth else month.lengthOfMonth()
        val compareWholeBefore = through >= month.lengthOfMonth()

        val beforeDays = before.lengthOfMonth()
        val monthDays = month.lengthOfMonth()
        val beforeDayBounds = dayBoundsMillis(before, beforeDays, zone)
        val monthDayBounds = dayBoundsMillis(month, monthDays, zone)
        val beforeStart = beforeDayBounds[0]
        val monthStart = monthDayBounds[0]
        val monthEnd = monthDayBounds[monthDays]

        val byId = HashMap<String, Category>(categories.size * 2)
        for (i in categories.indices) {
            val c = categories[i]
            byId[c.id] = c
        }
        val fallback = byId[MISC_ID] ?: categories.firstOrNull()

        var inCents = 0L
        var spent = 0L
        var previousOut = 0L
        var biggest: Entry? = null
        var maxSpentDay = 0
        var spentDayMask = 0L

        val nowPerDay = LongArray(monthDays + 1)
        val beforePerDay = LongArray(beforeDays + 1)
        val nowByCat = HashMap<Category, Long>()
        val prevByCat = HashMap<Category, Long>()

        for (i in entries.indices) {
            val e = entries[i]
            val ts = e.timestamp
            if (ts < beforeStart || ts >= monthEnd) continue
            if (ts >= monthStart) {
                if (e.isIncome) {
                    inCents += e.amountCents
                } else {
                    val amount = e.amountCents
                    spent += amount
                    if (biggest == null || amount > biggest.amountCents) biggest = e
                    val day = dayIndex(monthDayBounds, monthDays, ts)
                    nowPerDay[day] += amount
                    spentDayMask = spentDayMask or (1L shl day)
                    if (day > maxSpentDay) maxSpentDay = day
                    if (fallback != null) {
                        val cat = byId[e.categoryId] ?: fallback
                        nowByCat[cat] = (nowByCat[cat] ?: 0L) + amount
                    }
                }
            } else if (!e.isIncome) {
                val amount = e.amountCents
                val day = dayIndex(beforeDayBounds, beforeDays, ts)
                beforePerDay[day] += amount
                if (compareWholeBefore || day <= through) {
                    previousOut += amount
                    if (fallback != null) {
                        val cat = byId[e.categoryId] ?: fallback
                        prevByCat[cat] = (prevByCat[cat] ?: 0L) + amount
                    }
                }
            }
        }

        val slices = if (nowByCat.isEmpty()) emptyList() else nowByCat.entries.map { (category, cents) ->
            Slice(category, cents, if (spent == 0L) 0f else cents.toFloat() / spent, prevByCat[category] ?: 0L)
        }.sortedByDescending { it.cents }

        val runDays = maxOf(through, maxSpentDay)
        val running = ArrayList<Long>(runDays)
        var acc = 0L
        for (d in 1..runDays) {
            acc += nowPerDay[d]
            running.add(acc)
        }

        val prevRunning = ArrayList<Long>(beforeDays)
        acc = 0L
        for (d in 1..beforeDays) {
            acc += beforePerDay[d]
            prevRunning.add(acc)
        }

        var quiet = 0
        for (d in 1..through) {
            if ((spentDayMask and (1L shl d)) == 0L) quiet++
        }

        return MonthReport(
            month = month,
            inCents = inCents,
            outCents = spent,
            previousOutCents = previousOut,
            throughDay = through,
            slices = slices,
            running = running,
            previousRunning = prevRunning,
            perDayCents = spent / through,
            quietDays = quiet,
            biggest = biggest,
        )
    }

    internal fun monthStartMillis(month: YearMonth, zone: ZoneId): Long =
        month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun dayBoundsMillis(month: YearMonth, days: Int, zone: ZoneId): LongArray {
        val bounds = LongArray(days + 1)
        var date = month.atDay(1)
        for (d in 0 until days) {
            bounds[d] = date.atStartOfDay(zone).toInstant().toEpochMilli()
            date = date.plusDays(1)
        }
        bounds[days] = date.atStartOfDay(zone).toInstant().toEpochMilli()
        return bounds
    }

    /** Returns 1-indexed day of month for [ts] within [bounds[0], bounds[days]). */
    private fun dayIndex(bounds: LongArray, days: Int, ts: Long): Int {
        var lo = 0
        var hi = days - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (bounds[mid] <= ts) lo = mid else hi = mid - 1
        }
        return lo + 1
    }
}
