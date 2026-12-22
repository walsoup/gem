package com.walsoup.gemwallet.ui.assistant

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.walsoup.gemwallet.BuildConfig
import com.walsoup.gemwallet.GemApp
import com.walsoup.gemwallet.ai.Action
import com.walsoup.gemwallet.ai.AiException
import com.walsoup.gemwallet.ai.Answer
import com.walsoup.gemwallet.ai.Recorder
import com.walsoup.gemwallet.ai.DeviceProof
import com.walsoup.gemwallet.ai.Endpoint
import com.walsoup.gemwallet.ai.Llm
import com.walsoup.gemwallet.ai.Turn
import com.walsoup.gemwallet.data.AiMode
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.Goal
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.Ledger
import com.walsoup.gemwallet.data.MISC_ID
import com.walsoup.gemwallet.data.OTHER_INCOME_ID
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.domain.Draft
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.domain.day
import com.walsoup.gemwallet.ui.Book
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
sealed interface Message {
    val id: Long

    data class Mine(override val id: Long, val text: String) : Message

    /** [raw] is the reply as the model wrote it, which is what it gets to see of it later. */
    data class Reply(override val id: Long, val text: String, val source: String? = null, val busy: Boolean = false, val problem: Boolean = false, val raw: String = text) : Message

    /** Entries the assistant wrote down. [savedIds] is filled while they're in the ledger. */
    data class Proposal(override val id: Long, val drafts: List<Draft>, val savedIds: List<String>? = null, val dismissed: Boolean = false) : Message

    /** Any other change, which waits for a yes. */
    data class Change(override val id: Long, val title: String, val done: Boolean = false, val dismissed: Boolean = false, val apply: suspend (Ledger) -> Unit = {}) : Message
}

class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val gem = app as GemApp
    private val llm by lazy { Llm() }
    private val proof by lazy { DeviceProof(gem) }
    private var nextId = 0L
    private var asking: Job? = null
    private var recording: Job? = null
    @Volatile private var finishRecording = false

    private val messageState = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = messageState.asStateFlow()

    private val recordedSeconds = MutableStateFlow<Int?>(null)
    /** How long the current recording is, or null when the microphone is off. */
    val seconds: StateFlow<Int?> = recordedSeconds.asStateFlow()

    private val busy get() = asking?.isActive == true

    fun send(text: String, book: Book) {
        val clean = text.trim()
        if (clean.isEmpty() || busy) return
        messageState.update { it + Message.Mine(nextId++, clean) }
        askModel(book, null)
    }

    /** The caller has made sure the microphone permission is granted. */
    fun record(book: Book) {
        if (busy || recording?.isActive == true) return
        finishRecording = false
        recordedSeconds.value = 0
        recording = viewModelScope.launch {
            val wav = withContext(Dispatchers.IO) { Recorder.record({ finishRecording }) { recordedSeconds.value = it } }
            val length = recordedSeconds.value ?: 0
            recordedSeconds.value = null
            if (wav == null) reply("Couldn't use the microphone. Close other apps that are recording and try again.", problem = true)
            else {
                messageState.update { it + Message.Mine(nextId++, "Voice message, %d:%02d".format(length / 60, length % 60)) }
                askModel(book, wav)
            }
        }
    }

    fun finishRecording() { finishRecording = true }

    fun cancelRecording() {
        recording?.cancel()
        recordedSeconds.value = null
    }

    fun stop() { asking?.cancel() }

    fun confirm(proposal: Message.Proposal, book: Book) {
        if (proposal.savedIds != null) return
        val entries = entries(proposal.drafts, book)
        replace(proposal.copy(savedIds = entries.map { it.id }, dismissed = false))
        viewModelScope.launch(Dispatchers.IO) { gem.ledger.saveAll(entries) }
    }

    fun undo(proposal: Message.Proposal) {
        val ids = proposal.savedIds ?: return
        replace(proposal.copy(savedIds = null, dismissed = true))
        viewModelScope.launch(Dispatchers.IO) { gem.ledger.deleteEntries(ids) }
    }

    fun edit(proposal: Message.Proposal, index: Int, book: Book, change: (Draft) -> Draft) {
        val drafts = proposal.drafts.mapIndexed { i, d -> if (i == index) change(d) else d }
        replace(proposal.copy(drafts = drafts))
        val id = proposal.savedIds?.getOrNull(index) ?: return
        val entry = entries(drafts, book)[index].copy(id = id)
        viewModelScope.launch(Dispatchers.IO) { gem.ledger.save(entry) }
    }

    fun apply(change: Message.Change) {
        if (change.done || change.dismissed) return
        replace(change.copy(done = true))
        viewModelScope.launch(Dispatchers.IO) { change.apply(gem.ledger) }
    }

    fun dismiss(change: Message.Change) = replace(change.copy(dismissed = true))

    fun clear() {
        stop()
        cancelRecording()
        messageState.value = emptyList()
    }

    private fun entries(drafts: List<Draft>, book: Book): List<Entry> {
        val now = System.currentTimeMillis()
        return drafts.mapIndexed { i, d ->
            val at = if (d.date == book.today) now + i else d.date.atTime(12, 0).atZone(book.zone).toInstant().toEpochMilli() + i
            Entry(Ledger.newId(), d.cents, d.type, at, d.categoryId, d.note)
        }
    }

    private suspend fun endpoint(book: Book): Endpoint {
        val prefs = book.prefs
        if (prefs.aiMode != AiMode.Own) return Endpoint.Included(BuildConfig.AI_PROXY_URL, proof)
        val key = gem.secrets.apiKey() ?: throw AiException("The saved API key can't be read any more. Add it again in Settings.")
        return Endpoint.Own(prefs.aiProvider, prefs.aiUrl, prefs.aiModel, key)
    }

    private fun askModel(book: Book, audio: String?) {
        val id = nextId++
        var turns = messageState.value.mapNotNull {
            when (it) {
                is Message.Mine -> Turn(true, it.text)
                is Message.Reply -> if (it.problem || it.raw.isBlank()) null else Turn(false, it.raw)
                else -> null
            }
        }.takeLast(12)
        if (audio != null) turns = turns.dropLast(1) + Turn(true, "This is my voice message.", audio)
        val source = if (book.prefs.aiMode == AiMode.Own) book.prefs.aiModel else "AI"
        messageState.update { it + Message.Reply(id, "", source = source, busy = true) }
        // The entries the model is shown, in the order it numbers them.
        val shown = book.entries.take(Llm.ENTRIES)
        asking = viewModelScope.launch {
            val raw = StringBuilder()
            try {
                val to = endpoint(book)
                val brief = withContext(Dispatchers.Default) {
                    Llm.brief(book.entries, book.categories, book.goals, book.repeats, book.prefs.openingCents, book.prefs.currency, LocalDate.now(), book.zone)
                }
                llm.ask(to, brief, turns).collect { chunk ->
                    raw.append(chunk)
                    amend(id) { it.copy(text = Answer.visible(raw.toString())) }
                }
                finish(id, raw.toString(), audio != null, shown, book)
            } catch (e: CancellationException) {
                amend(id) { it.copy(text = it.text.ifBlank { "Stopped." }, busy = false) }
                throw e
            } catch (e: AiException) {
                amend(id) { it.copy(text = e.message.orEmpty(), problem = true) }
            } catch (e: IOException) {
                amend(id) { it.copy(text = "Couldn't reach the assistant. Check your connection and try again.", problem = true) }
            }
            amend(id) { it.copy(busy = false) }
        }
    }

    /** Only a reply that arrived whole gets to change anything. */
    private fun finish(id: Long, raw: String, spoken: Boolean, shown: List<Entry>, book: Book) {
        if (spoken) Answer.heard(raw)?.let { heard ->
            messageState.update { list ->
                val at = list.indexOfLast { it is Message.Mine }
                list.mapIndexed { i, m -> if (i == at) Message.Mine(m.id, heard) else m }
            }
        }
        val actions = Answer.actions(raw)
        val text = Answer.visible(raw)
        val added = actions.orEmpty().filterIsInstance<Action.Add>().map { it.draft(book) }
        val changes = actions.orEmpty().filter { it !is Action.Add }.mapNotNull { change(it, shown, book) }
        val problem = when {
            actions == null -> "I couldn't finish writing that down. Try again, maybe in smaller pieces."
            text.isBlank() && added.isEmpty() && changes.isEmpty() -> "The model sent back an empty answer. Try asking another way."
            else -> null
        }
        amend(id) {
            it.copy(
                text = text.ifBlank { problem ?: "Here you go." }, problem = problem != null && text.isBlank(),
                raw = raw.replace(Regex("<heard>.*?</heard>", RegexOption.DOT_MATCHES_ALL), "").trim(),
            )
        }
        if (problem != null && text.isNotBlank()) reply(problem, problem = true)
        if (added.isNotEmpty()) {
            val proposal = Message.Proposal(nextId++, added)
            messageState.update { it + proposal }
            confirm(proposal, book)
        }
        changes.forEach { change -> messageState.update { it + change } }
    }

    private fun category(name: String, income: Boolean, book: Book): String {
        val list = book.categoriesFor(if (income) INCOME else EXPENSE)
        return (list.firstOrNull { it.name.equals(name, ignoreCase = true) })?.id ?: if (income) OTHER_INCOME_ID else MISC_ID
    }

    private fun Action.Add.draft(book: Book) =
        Draft(cents, if (income) INCOME else EXPENSE, category(category, income, book), note, date ?: book.today)

    /** Null when the model points at something that isn't there. */
    private fun change(action: Action, shown: List<Entry>, book: Book): Message.Change? {
        fun money(cents: Long) = Money.format(cents, book.prefs.currency)
        fun named(entry: Entry) = "${entry.note ?: book.category(entry.categoryId).name}, ${money(entry.amountCents)}, ${entry.day(book.zone)}"
        fun change(title: String, apply: suspend (Ledger) -> Unit) = Message.Change(nextId++, title, apply = apply)
        return when (action) {
            is Action.Add -> null
            is Action.Delete -> shown.getOrNull(action.ref - 1)?.let { entry -> change("Delete ${named(entry)}") { it.deleteEntry(entry.id) } }
            is Action.Edit -> shown.getOrNull(action.ref - 1)?.let { old ->
                val new = old.copy(
                    amountCents = action.cents ?: old.amountCents,
                    categoryId = action.category?.let { category(it, old.isIncome, book) } ?: old.categoryId,
                    note = action.note ?: old.note,
                    timestamp = action.date?.takeIf { it != old.day(book.zone) }?.atTime(12, 0)?.atZone(book.zone)?.toInstant()?.toEpochMilli() ?: old.timestamp,
                )
                change("Change ${named(old)} to ${named(new)}, ${book.category(new.categoryId).name}") { it.save(new) }
            }
            is Action.Limit -> book.spendCategories.firstOrNull { it.name.equals(action.category, ignoreCase = true) }?.let { c: Category ->
                change(action.cents?.let { "Limit ${c.name} to ${money(it)} a month" } ?: "Remove the limit on ${c.name}") { it.save(c.copy(limitCents = action.cents)) }
            }
            is Action.NewGoal -> change("New goal: ${action.name}, ${money(action.targetCents)}") {
                it.save(Goal(Ledger.newId(), action.name, action.targetCents, action.savedCents))
            }
            is Action.GoalMoney -> book.goals.firstOrNull { it.name.equals(action.name, ignoreCase = true) }?.let { goal ->
                val title = if (action.cents > 0) "Put ${money(action.cents)} towards ${goal.name}" else "Take ${money(-action.cents)} out of ${goal.name}"
                change(title) { it.addToGoal(goal.id, action.cents) }
            }
            is Action.NewRepeat -> {
                val start = maxOf(action.start ?: book.today, book.today)
                val type = if (action.income) INCOME else EXPENSE
                val categoryId = category(action.category, action.income, book)
                change("Repeat ${action.name}, ${money(action.cents)} ${action.every}, from $start") {
                    it.save(Repeat(Ledger.newId(), action.name, action.cents, type, categoryId, action.every, start.atTime(9, 0).atZone(book.zone).toInstant().toEpochMilli()))
                }
            }
        }
    }

    private fun reply(text: String, problem: Boolean = false) = messageState.update { it + Message.Reply(nextId++, text, problem = problem) }

    private fun amend(id: Long, change: (Message.Reply) -> Message.Reply) =
        messageState.update { list -> list.map { if (it is Message.Reply && it.id == id) change(it) else it } }

    private fun replace(message: Message) = messageState.update { list -> list.map { if (it.id == message.id) message else it } }
}
