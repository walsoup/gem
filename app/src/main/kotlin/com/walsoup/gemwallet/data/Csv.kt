package com.walsoup.gemwallet.data

import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Csv {
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun export(entries: List<Entry>, categories: List<Category>, currency: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val names = categories.associate { it.id to it.name }
        return buildString {
            append("Date,Type,Category,Note,Amount,Currency\r\n")
            for (e in entries.sortedBy { it.timestamp }) {
                listOf(
                    stamp.format(Instant.ofEpochMilli(e.timestamp).atZone(zone)),
                    if (e.isIncome) "Received" else "Spent",
                    text(names[e.categoryId] ?: "Other"),
                    text(e.note.orEmpty()),
                    BigDecimal.valueOf(e.signedCents, 2).toPlainString(),
                    currency,
                ).joinTo(this, ",")
                append("\r\n")
            }
        }
    }

    /** Quotes where needed, and stops spreadsheets from running a note as a formula. */
    private fun text(raw: String): String {
        val safe = if (raw.firstOrNull() in setOf('=', '+', '-', '@', '\t')) "'$raw" else raw
        return if (safe.any { it in "\",\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
