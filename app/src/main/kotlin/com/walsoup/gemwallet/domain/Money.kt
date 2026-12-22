package com.walsoup.gemwallet.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.round

/**
 * Amounts are whole hundredths everywhere, whatever the currency, so switching currency never
 * rescales the ledger. Currencies without a minor unit (yen, won) just don't show the last two digits.
 */
object Money {
    /** A formatted amount in pieces, so the symbol and decimals can be set smaller. */
    data class Parts(val before: String, val whole: String, val fraction: String, val after: String) {
        override fun toString() = before + whole + fraction + after
    }

    private data class FormatSpec(
        val before: String,
        val after: String,
        val digits: Int,
        val decimalSep: Char,
        val groupingSep: Char,
        val groupingUsed: Boolean,
        val groupingSize: Int,
        val asciiDigits: Boolean,
    )

    private val digitCache = ConcurrentHashMap<String, Int>()
    private val specCache = ConcurrentHashMap<Pair<String, Locale>, FormatSpec>()
    private val symbolsCache = ConcurrentHashMap<Locale, DecimalFormatSymbols>()
    private val groupingSizeCache = ConcurrentHashMap<Locale, Int>()

    fun digits(currency: String): Int = digitCache.computeIfAbsent(currency) {
        runCatching { Currency.getInstance(it).defaultFractionDigits }.getOrDefault(2).coerceIn(0, 2)
    }

    fun decimalSeparator(locale: Locale = Locale.getDefault()): Char = symbols(locale).decimalSeparator

    fun formatInteger(whole: Long, locale: Locale = Locale.getDefault()): String {
        val sym = symbols(locale)
        if (sym.zeroDigit != '0') return NumberFormat.getIntegerInstance(locale).format(whole)
        val groupSize = groupingSizeCache.computeIfAbsent(locale) {
            (NumberFormat.getIntegerInstance(locale) as? DecimalFormat)?.takeIf { it.isGroupingUsed }?.groupingSize ?: 3
        }
        return formatWholeAscii(whole, sym.groupingSeparator, groupSize > 0, groupSize)
    }

    fun parts(cents: Long, currency: String, locale: Locale = Locale.getDefault()): Parts {
        val spec = specFor(currency, locale)
        val minus = if (cents < 0) "−" else ""
        if (!spec.asciiDigits) return partsSlow(cents, currency, locale, minus)

        val absCents = abs(cents)
        val wholeVal: Long
        val fracVal: Int
        when (spec.digits) {
            0 -> {
                wholeVal = (absCents + 50L) / 100L
                fracVal = 0
            }
            1 -> {
                val tenths = (absCents + 5L) / 10L
                wholeVal = tenths / 10L
                fracVal = (tenths % 10L).toInt()
            }
            else -> {
                wholeVal = absCents / 100L
                fracVal = (absCents % 100L).toInt()
            }
        }

        val whole = formatWholeAscii(wholeVal, spec.groupingSep, spec.groupingUsed, spec.groupingSize)
        val fraction = when (spec.digits) {
            0 -> ""
            1 -> "${spec.decimalSep}$fracVal"
            else -> {
                val buf = CharArray(3)
                buf[0] = spec.decimalSep
                buf[1] = ('0'.code + fracVal / 10).toChar()
                buf[2] = ('0'.code + fracVal % 10).toChar()
                String(buf)
            }
        }
        return Parts(minus + spec.before, whole, fraction, spec.after)
    }

    /** Full amount, dropping ",00" on round numbers. */
    fun format(cents: Long, currency: String, signed: Boolean = false, locale: Locale = Locale.getDefault()): String {
        val p = parts(cents, currency, locale)
        val shown = if (cents % 100 == 0L) p.copy(fraction = "") else p
        return (if (signed && cents > 0) "+" else "") + shown
    }

    /** Short amount for axes and small stones: 940, 1.2K, 3.4M. No currency symbol. */
    fun short(cents: Long, locale: Locale = Locale.getDefault()): String {
        val units = abs(cents) / 100.0
        val sign = if (cents < 0) "−" else ""
        val sym = symbols(locale)
        if (sym.zeroDigit != '0') {
            fun scaled(value: Double, suffix: String): String =
                DecimalFormat(if (value < 99.95) "0.#" else "0", sym).format(value) + suffix
            return sign + when {
                units < 999.5 -> scaled(round(units), "")
                units < 999_500 -> scaled(units / 1_000, "K")
                else -> scaled(units / 1_000_000, "M")
            }
        }
        val dec = sym.decimalSeparator
        fun scaledAscii(value: Double, suffix: String): String {
            if (value >= 99.95) return "${round(value).toLong()}$suffix"
            val tenths = round(value * 10.0).toLong()
            val w = tenths / 10L
            val f = (tenths % 10L).toInt()
            return if (f == 0) "$w$suffix" else "$w$dec$f$suffix"
        }
        return sign + when {
            units < 999.5 -> "${round(units).toLong()}"
            units < 999_500 -> scaledAscii(units / 1_000.0, "K")
            else -> scaledAscii(units / 1_000_000.0, "M")
        }
    }

    /** Reads what a person typed: "12", "12.5", "1,234.50", "1.234,50", "1 234". */
    fun parse(raw: String): Long? {
        val len = raw.length
        if (len == 0) return null
        val cleaned = StringBuilder(len)
        for (i in 0 until len) {
            val ch = raw[i]
            if (ch.isWhitespace() || ch == '\u00A0' || ch == '\u202F' || ch == '\'') continue
            if (!ch.isDigit() && ch != '.' && ch != ',') return null
            cleaned.append(ch)
        }
        val n = cleaned.length
        if (n == 0) return null

        var lastSep = -1
        for (i in n - 1 downTo 0) {
            val ch = cleaned[i]
            if (ch == '.' || ch == ',') {
                lastSep = i
                break
            }
        }
        var isDecimal = false
        if (lastSep >= 0) {
            val fracLen = n - lastSep - 1
            if (fracLen in 0..2) {
                val sepChar = cleaned[lastSep]
                var sepCount = 0
                for (i in 0 until n) if (cleaned[i] == sepChar) sepCount++
                isDecimal = sepCount == 1
            }
        }

        val wholeEnd = if (isDecimal) lastSep else n
        var whole = 0L
        val maxWhole = MAX_CENTS / 100L
        for (i in 0 until wholeEnd) {
            val ch = cleaned[i]
            if (ch in '0'..'9') {
                val d = ch.code - '0'.code
                if (whole > (maxWhole - d) / 10L) return null
                whole = whole * 10L + d
            } else if (ch != '.' && ch != ',') {
                return null
            }
        }

        var frac = 0L
        if (isDecimal) {
            val fracStart = lastSep + 1
            val fracLen = n - fracStart
            if (fracLen == 1) {
                val c0 = cleaned[fracStart]
                if (c0 !in '0'..'9') return null
                frac = (c0.code - '0'.code) * 10L
            } else if (fracLen == 2) {
                val c0 = cleaned[fracStart]
                val c1 = cleaned[fracStart + 1]
                if (c0 !in '0'..'9' || c1 !in '0'..'9') return null
                frac = (c0.code - '0'.code) * 10L + (c1.code - '0'.code)
            }
        }

        val result = whole * 100L + frac
        return result.takeIf { it in 0..MAX_CENTS }
    }

    const val MAX_CENTS = 99_999_999_999L

    private fun symbols(locale: Locale): DecimalFormatSymbols =
        symbolsCache.computeIfAbsent(locale) { DecimalFormatSymbols.getInstance(it) }

    private fun specFor(currency: String, locale: Locale): FormatSpec =
        specCache.computeIfAbsent(currency to locale) { (cur, loc) ->
            val digits = digits(cur)
            val format = formatter(cur, loc, digits)
            val sample = format.format(BigDecimal.ZERO)
            val first = sample.indexOfFirst(Char::isDigit)
            val last = sample.indexOfLast(Char::isDigit) + 1
            // Codes such as MAD need a space before the number; not every platform's formatter adds it.
            val before = sample.substring(0, first).let { if (it.lastOrNull()?.isLetter() == true) it + '\u00A0' else it }
            val after = sample.substring(last)
            val df = format as? DecimalFormat
            val sym = df?.decimalFormatSymbols ?: symbols(loc)
            val groupingSize = df?.groupingSize?.takeIf { it > 0 } ?: 3
            FormatSpec(
                before = before,
                after = after,
                digits = digits,
                decimalSep = sym.decimalSeparator,
                groupingSep = sym.groupingSeparator,
                groupingUsed = format.isGroupingUsed,
                groupingSize = groupingSize,
                asciiDigits = sym.zeroDigit == '0',
            )
        }

    private fun partsSlow(cents: Long, currency: String, locale: Locale, minus: String): Parts {
        val format = formatter(currency, locale, digits(currency))
        val text = format.format(BigDecimal.valueOf(abs(cents), 2))
        val first = text.indexOfFirst(Char::isDigit)
        val last = text.indexOfLast(Char::isDigit) + 1
        val number = text.substring(first, last)
        val point = if (format.minimumFractionDigits > 0) number.length - format.minimumFractionDigits - 1 else number.length
        val before = text.substring(0, first).let { if (it.lastOrNull()?.isLetter() == true) it + '\u00A0' else it }
        return Parts(minus + before, number.substring(0, point), number.substring(point), text.substring(last))
    }

    private fun formatWholeAscii(value: Long, sep: Char, grouping: Boolean, groupSize: Int): String {
        val s = value.toString()
        if (!grouping || s.length <= groupSize) return s
        val seps = (s.length - 1) / groupSize
        val out = CharArray(s.length + seps)
        var outIdx = out.lastIndex
        var count = 0
        for (i in s.lastIndex downTo 0) {
            if (count == groupSize) {
                out[outIdx--] = sep
                count = 0
            }
            out[outIdx--] = s[i]
            count++
        }
        return String(out)
    }

    private fun formatter(currency: String, locale: Locale, digits: Int): NumberFormat =
        NumberFormat.getCurrencyInstance(locale).apply {
            runCatching { this.currency = Currency.getInstance(currency) }
            minimumFractionDigits = digits
            maximumFractionDigits = digits
            roundingMode = RoundingMode.HALF_UP
        }
}

object Currencies {
    data class Info(val code: String, val name: String, val symbol: String)

    private val allCache = ConcurrentHashMap<Locale, List<Info>>()

    /** Every currency still in circulation, common ones first. */
    fun all(locale: Locale = Locale.getDefault()): List<Info> = allCache.computeIfAbsent(locale) { loc ->
        val seenCountries = HashSet<String>(256)
        val live = HashSet<Currency>(180)
        for (l in Locale.getAvailableLocales()) {
            val country = l.country
            if (country.length == 2 && seenCountries.add(country)) {
                runCatching { Currency.getInstance(l) }.getOrNull()?.let { live.add(it) }
            }
        }
        val commonSet = COMMON.toHashSet()
        val commonList = COMMON.mapNotNull { runCatching { Currency.getInstance(it) }.getOrNull() }
        val rest = live.filter { it.currencyCode !in commonSet }.sortedBy { it.getDisplayName(loc) }
        (commonList + rest).map { Info(it.currencyCode, it.getDisplayName(loc), it.getSymbol(loc)) }
    }

    fun localDefault(locale: Locale = Locale.getDefault()): String =
        runCatching { Currency.getInstance(locale)?.currencyCode }.getOrNull() ?: "USD"

    private val COMMON = listOf("MAD", "EUR", "USD", "GBP", "CAD", "CHF", "AED", "SAR", "JPY", "INR")
}
