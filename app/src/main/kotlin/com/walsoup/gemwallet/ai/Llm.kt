package com.walsoup.gemwallet.ai

import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.Goal
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.domain.Insights
import com.walsoup.gemwallet.domain.day
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** [audio] is a base64 WAV, only ever on the newest turn. */
data class Turn(val fromUser: Boolean, val text: String, val audio: String? = null)

class AiException(message: String) : IOException(message)

/** The three request formats the assistant speaks. */
enum class Provider(val label: String, val defaultUrl: String, val hears: Boolean = true) {
    OpenAI("OpenAI", "https://api.openai.com/v1"),
    Gemini("Gemini", "https://generativelanguage.googleapis.com/v1beta"),
    Anthropic("Anthropic", "https://api.anthropic.com/v1", hears = false),
}

/** Where a question goes: the built-in proxy, or the person's own endpoint and key. */
sealed interface Endpoint {
    /** Gem's proxy. It holds the key, picks the model and counts questions per day. */
    class Included(val url: String, val proof: Proof) : Endpoint
    data class Own(val provider: Provider, val url: String, val model: String, val key: String) : Endpoint
}

class Llm(
    // Redirects stay off so a key is only ever sent to the address the person typed.
    private val client: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(60, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build(),
) {
    fun ask(to: Endpoint, brief: String, turns: List<Turn>): Flow<String> = flow {
        val asked = turns.dropWhile { !it.fromUser }
        fun build(fresh: Boolean) = try {
            request(to, brief, asked, fresh)
        } catch (e: IllegalArgumentException) {
            throw AiException("That endpoint address or key isn't usable. Check them in Settings.")
        }
        val provider = (to as? Endpoint.Own)?.provider ?: Provider.OpenAI
        var call: Call? = null
        val stop = currentCoroutineContext().job.invokeOnCompletion { call?.cancel() }
        fun send(fresh: Boolean) = client.newCall(build(fresh)).also { call = it }.execute()
        try {
            var first = send(fresh = false)
            // The proxy no longer accepts the saved proof, so make a new one, once.
            if (to is Endpoint.Included && first.code == 401) {
                first.close()
                currentCoroutineContext().ensureActive()
                first = send(fresh = true)
            }
            first.use { response ->
                if (!response.isSuccessful) throw AiException(problem(to, response.code, response.body.string()))
                val source = response.body.source()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    textOf(provider, line.removePrefix("data:").trim())?.let { emit(it) }
                }
            }
        } finally {
            stop.dispose()
        }
    }.flowOn(Dispatchers.IO)

    private fun request(to: Endpoint, brief: String, turns: List<Turn>, fresh: Boolean): Request {
        val builder = Request.Builder()
        val body = JSONObject()
        when (to) {
            is Endpoint.Included -> {
                val base = to.url.trimEnd('/')
                val bytes = JSONObject().put("messages", chat(brief, turns)).toString().toByteArray()
                builder.url("$base/v1/chat/completions")
                to.proof.headers(client, base, bytes, fresh).forEach { (name, value) -> builder.header(name, value) }
                return builder.post(bytes.toRequestBody("application/json".toMediaType())).build()
            }
            is Endpoint.Own -> {
                val base = to.url.trim().trimEnd('/')
                require(base.startsWith("https://"))
                when (to.provider) {
                    Provider.OpenAI -> {
                        builder.url("$base/chat/completions").header("Authorization", "Bearer ${to.key}")
                        body.put("model", to.model).put("stream", true).put("messages", chat(brief, turns))
                    }
                    Provider.Anthropic -> {
                        builder.url("$base/messages").header("x-api-key", to.key).header("anthropic-version", "2023-06-01")
                        body.put("model", to.model).put("stream", true).put("max_tokens", 4096).put("system", brief)
                            .put("messages", JSONArray().apply { turns.forEach { put(message(if (it.fromUser) "user" else "assistant", it.text)) } })
                    }
                    Provider.Gemini -> {
                        builder.url("$base/models/${to.model.removePrefix("models/")}:streamGenerateContent?alt=sse").header("x-goog-api-key", to.key)
                        fun parts(text: String, audio: String? = null) = JSONArray().put(JSONObject().put("text", text)).apply {
                            if (audio != null) put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", audio)))
                        }
                        body.put("systemInstruction", JSONObject().put("parts", parts(brief))).put("contents", JSONArray().apply {
                            turns.forEach { put(JSONObject().put("role", if (it.fromUser) "user" else "model").put("parts", parts(it.text, it.audio))) }
                        })
                    }
                }
            }
        }
        return builder.post(body.toString().toRequestBody("application/json".toMediaType())).build()
    }

    private fun message(role: String, content: String) = JSONObject().put("role", role).put("content", content)

    private fun chat(brief: String, turns: List<Turn>) = JSONArray().apply {
        put(message("system", brief))
        turns.forEach {
            if (it.audio == null) put(message(if (it.fromUser) "user" else "assistant", it.text))
            else put(JSONObject().put("role", "user").put("content", JSONArray()
                .put(JSONObject().put("type", "text").put("text", it.text))
                .put(JSONObject().put("type", "input_audio").put("input_audio", JSONObject().put("data", it.audio).put("format", "wav")))))
        }
    }

    private fun problem(to: Endpoint, code: Int, body: String): String = when (to) {
        is Endpoint.Included -> proxyProblem(code, body)
        is Endpoint.Own -> when (code) {
            401, 403 -> "${to.provider.label} didn't accept the API key. Check it in Settings."
            400, 404 -> "The endpoint rejected the request (error $code). Check the address and model name in Settings."
            429 -> "That key has hit its rate limit or quota. Try again later."
            else -> "The endpoint isn't answering right now (error $code)."
        }
    }

    private fun textOf(provider: Provider, data: String): String? {
        val json = runCatching { JSONObject(data) }.getOrNull() ?: return null
        if (json.has("error") && !json.isNull("error")) throw AiException("The answer was cut off by an error. Try again.")
        return when (provider) {
            Provider.OpenAI -> json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.string("content")
            Provider.Anthropic -> json.optJSONObject("delta")?.takeIf { it.optString("type") == "text_delta" }?.string("text")
            Provider.Gemini -> json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.let { parts ->
                (0 until parts.length()).map { parts.getJSONObject(it) }.filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }
            }
        }?.ifEmpty { null }
    }

    /** `optString` turns an explicit null into the word "null". */
    private fun JSONObject.string(name: String): String? = if (isNull(name)) null else optString(name)

    companion object {
        const val ENTRIES = 120

        /** Who the model is, what it may do, and everything it gets to see. Entries are numbered so it can point at one. */
        fun brief(
            entries: List<Entry>, categories: List<Category>, goals: List<Goal>, repeats: List<Repeat>, openingCents: Long, currency: String,
            today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(),
        ): String {
            fun Long.plain() = BigDecimal.valueOf(this, 2).toPlainString()
            val names = categories.associate { it.id to it.name }
            return buildString {
                appendLine("You are Gem, the assistant inside a money tracker app, helping one person with their money and their day. Today is $today, a ${today.dayOfWeek.name.lowercase()}. Amounts are in $currency.")
                appendLine("Be a real assistant: warm, direct and useful. Answer questions, give honest advice and ideas, and help plan. Plain text without markdown. Keep it short unless more is asked for. Reply in the person's language.")
                appendLine("Use only the figures below for facts about their money, and never invent an amount.")
                appendLine()
                appendLine("You can change the ledger. To do so, end your reply with one block: <actions>[...]</actions> holding a JSON array of:")
                appendLine("""{"do":"add","type":"expense"|"income","amount":45,"category":"<name>","note":"Lunch","date":"YYYY-MM-DD"}""")
                appendLine("""{"do":"edit","entry":3,"amount":50,"category":"<name>","note":"...","date":"YYYY-MM-DD"} with only the fields that change""")
                appendLine("""{"do":"delete","entry":3}""")
                appendLine("""{"do":"limit","category":"<name>","amount":1500} where amount null removes the monthly limit""")
                appendLine("""{"do":"goal","name":"Laptop","target":12000,"saved":0}""")
                appendLine("""{"do":"goal_money","name":"Laptop","amount":500} where a negative amount takes money out""")
                appendLine("""{"do":"repeat","name":"Rent","type":"expense","amount":2400,"category":"<name>","every":"daily"|"weekly"|"monthly"|"yearly","start":"YYYY-MM-DD"}""")
                appendLine("Additions are saved at once; the other actions wait for the person to approve them, so say what you propose, not that it is done.")
                appendLine("Add an entry whenever they say they spent or received a known amount. A quantity is not a price: \"2 pizzas\" has no amount, so ask what they cost. Never add something that is already listed below unless they say it happened again. Without a block, nothing is changed.")
                appendLine("When the message is a voice recording, start with <heard>what they said, word for word</heard>, then reply, adding every purchase and payment they mention.")
                appendLine()
                appendLine("Expense categories: ${categories.filter { !it.isIncome }.joinToString { it.name }}")
                appendLine("Income categories: ${categories.filter { it.isIncome }.joinToString { it.name }}")
                appendLine("Balance: ${Insights.balance(entries, openingCents).plain()}. Set aside in goals: ${goals.sumOf { it.savedCents }.plain()}.")
                appendLine("Months (received / spent):")
                Insights.history(entries, YearMonth.from(today), 6, zone).forEach { appendLine("${it.month}: ${it.inCents.plain()} / ${it.outCents.plain()}") }
                appendLine("This month by category:")
                Insights.byCategory(entries, categories, YearMonth.from(today), zone).forEach { (c, cents) ->
                    appendLine("${c.name}: ${cents.plain()}" + (c.limitCents?.let { " of a ${it.plain()} limit" } ?: ""))
                }
                categories.filter { it.limitCents != null }.forEach { appendLine("Limit on ${it.name}: ${it.limitCents!!.plain()}") }
                goals.forEach { appendLine("Goal ${it.name}: ${it.savedCents.plain()} of ${it.targetCents.plain()}") }
                repeats.filter { it.enabled }.forEach { appendLine("Repeats ${it.interval}: ${it.name} ${it.amountCents.plain()} ${it.type}") }
                appendLine("Latest entries (#number date amount category note):")
                entries.take(ENTRIES).forEachIndexed { i, it ->
                    appendLine("#${i + 1} ${it.day(zone)} ${it.signedCents.plain()} ${names[it.categoryId] ?: "Other"} ${it.note.orEmpty().take(60)}")
                }
            }
        }
    }
}
