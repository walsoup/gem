package com.walsoup.gemwallet.ai

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Something the model wants done to the ledger. Categories and goals are named, entries are numbered as in the brief. */
sealed interface Action {
    data class Add(val cents: Long, val income: Boolean, val category: String, val note: String?, val date: LocalDate?) : Action
    data class Edit(val ref: Int, val cents: Long?, val category: String?, val note: String?, val date: LocalDate?) : Action
    data class Delete(val ref: Int) : Action
    /** A null [cents] removes the limit. */
    data class Limit(val category: String, val cents: Long?) : Action
    data class NewGoal(val name: String, val targetCents: Long, val savedCents: Long) : Action
    /** Negative [cents] takes money back out. */
    data class GoalMoney(val name: String, val cents: Long) : Action
    data class NewRepeat(val name: String, val cents: Long, val income: Boolean, val category: String, val every: String, val start: LocalDate?) : Action
}

/** A reply split into what to show, what was heard in a recording, and what to do. */
object Answer {
    private val heardBlock = Regex("<heard>(.*?)</heard>", RegexOption.DOT_MATCHES_ALL)
    private val actionBlock = Regex("<actions>(.*?)</actions>", RegexOption.DOT_MATCHES_ALL)
    private val openers = listOf("<heard>", "<actions>")

    /** The text for the screen, also while the reply is still arriving. */
    fun visible(raw: String): String {
        var text = raw.replace(heardBlock, "").replace(actionBlock, "")
        openers.forEach { val at = text.indexOf(it); if (at >= 0) text = text.substring(0, at) }
        val last = text.lastIndexOf('<')
        if (last >= 0 && openers.any { it.startsWith(text.substring(last)) }) text = text.substring(0, last)
        return text.trim()
    }

    fun heard(raw: String): String? = heardBlock.find(raw)?.groupValues?.get(1)?.trim()?.ifEmpty { null }

    /** Null when the reply has a list of actions that can't be read; items that make no sense are left out. */
    fun actions(raw: String): List<Action>? {
        val start = raw.indexOf("<actions>")
        if (start < 0) return emptyList()
        val body = actionBlock.find(raw)?.groupValues?.get(1) ?: return null
        val array = try {
            JSONArray(body.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        } catch (e: JSONException) {
            return null
        }
        return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::action) }
    }

    private fun action(o: JSONObject): Action? {
        val income = o.optString("type") == "income"
        return when (o.optString("do")) {
            "add" -> o.cents("amount")?.takeIf { it > 0 }?.let { Action.Add(it, income, o.text("category").orEmpty(), o.text("note"), o.date("date")) }
            "edit" -> o.ref()?.let { Action.Edit(it, o.cents("amount")?.takeIf { c -> c > 0 }, o.text("category"), o.text("note"), o.date("date")) }
            "delete" -> o.ref()?.let { Action.Delete(it) }
            "limit" -> o.text("category")?.let { Action.Limit(it, o.cents("amount")?.takeIf { c -> c > 0 }) }
            "goal" -> {
                val name = o.text("name") ?: return null
                o.cents("target")?.takeIf { it > 0 }?.let { Action.NewGoal(name, it, (o.cents("saved") ?: 0).coerceAtLeast(0)) }
            }
            "goal_money" -> {
                val name = o.text("name") ?: return null
                o.cents("amount")?.takeIf { it != 0L }?.let { Action.GoalMoney(name, it) }
            }
            "repeat" -> {
                val name = o.text("name") ?: return null
                val every = o.optString("every").takeIf { it in setOf("daily", "weekly", "monthly", "yearly") } ?: return null
                o.cents("amount")?.takeIf { it > 0 }?.let { Action.NewRepeat(name, it, income, o.text("category").orEmpty(), every, o.date("start")) }
            }
            else -> null
        }
    }

    private fun JSONObject.text(name: String) = if (isNull(name)) null else optString(name).trim().take(120).ifEmpty { null }
    private fun JSONObject.ref() = optInt("entry", 0).takeIf { it > 0 }
    private fun JSONObject.date(name: String) = text(name)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    private fun JSONObject.cents(name: String): Long? = text(name)?.let {
        runCatching { BigDecimal(it).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact() }.getOrNull()
    }?.takeIf { it in -100_000_000_000L..100_000_000_000L }
}
