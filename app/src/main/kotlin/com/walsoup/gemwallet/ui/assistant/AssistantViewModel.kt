package com.walsoup.gemwallet.ui.assistant

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.walsoup.gemwallet.BuildConfig
import com.walsoup.gemwallet.GemApp
import com.walsoup.gemwallet.ai.AiException
import com.walsoup.gemwallet.ai.DeviceProof
import com.walsoup.gemwallet.ai.Endpoint
import com.walsoup.gemwallet.ai.Llm
import com.walsoup.gemwallet.ai.Turn
import com.walsoup.gemwallet.data.AiMode
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.Ledger
import com.walsoup.gemwallet.domain.Answers
import com.walsoup.gemwallet.domain.Draft
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.domain.QuickParser
import com.walsoup.gemwallet.domain.Understood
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
    data class Reply(override val id: Long, val text: String, val source: String? = null, val busy: Boolean = false, val problem: Boolean = false) : Message

    /** Entries read out of a message. [savedIds] is filled once they're in the ledger. */
    data class Proposal(override val id: Long, val drafts: List<Draft>, val savedIds: List<String>? = null, val dismissed: Boolean = false) : Message
}

class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val gem = app as GemApp
    private val llm by lazy { Llm() }
    private val proof by lazy { DeviceProof(gem) }
    private var nextId = 0L
    private var asking: Job? = null

    private val messageState = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = messageState.asStateFlow()

    fun send(text: String, book: Book) {
        val clean = text.trim()
        if (clean.isEmpty() || asking?.isActive == true) return
        messageState.update { it + Message.Mine(nextId++, clean) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                val understood = QuickParser(book.categories, book.entries, book.today).read(clean)
                if (understood is Understood.Entries) understood to null
                else understood to Answers(book.entries, book.categories, book.available, book.setAside, book.today, book.zone) {
                    Money.format(it, book.prefs.currency)
                }.answer(understood)
            }
            val (understood, answer) = result
            when (understood) {
                is Understood.Entries -> messageState.update { it + Message.Proposal(nextId++, understood.drafts) }
                else -> {
                    if (answer != null) reply(answer)
                    else if (assistantReach(book.prefs, gem.secrets.hasApiKey.value) != null) askModel(book)
                    else reply("I didn't catch that. Tell me what you spent, like \"taxi 40\", or ask \"how much did I spend on food last month?\"")
                }
            }
        }
    }

    fun stop() { asking?.cancel() }

    fun confirm(proposal: Message.Proposal, book: Book) {
        if (proposal.savedIds != null) return
        val now = System.currentTimeMillis()
        val entries = proposal.drafts.mapIndexed { i, d ->
            val at = if (d.date == book.today) now + i else d.date.atTime(12, 0).atZone(book.zone).toInstant().toEpochMilli() + i
            Entry(Ledger.newId(), d.cents, d.type, at, d.categoryId, d.note)
        }
        replace(proposal.copy(savedIds = entries.map { it.id }))
        viewModelScope.launch(Dispatchers.IO) { gem.ledger.saveAll(entries) }
    }

    fun undo(proposal: Message.Proposal) {
        val ids = proposal.savedIds ?: return
        replace(proposal.copy(savedIds = null))
        viewModelScope.launch(Dispatchers.IO) { gem.ledger.deleteEntries(ids) }
    }

    fun edit(proposal: Message.Proposal, index: Int, change: (Draft) -> Draft) =
        replace(proposal.copy(drafts = proposal.drafts.mapIndexed { i, d -> if (i == index) change(d) else d }))

    fun dismiss(proposal: Message.Proposal) = replace(proposal.copy(dismissed = true))

    fun clear() {
        stop()
        messageState.value = emptyList()
    }

    private suspend fun endpoint(book: Book): Endpoint {
        val prefs = book.prefs
        if (prefs.aiMode != AiMode.Own) return Endpoint.Included(BuildConfig.AI_PROXY_URL, proof)
        val key = gem.secrets.apiKey() ?: throw AiException("The saved API key can't be read any more. Add it again in Settings.")
        return Endpoint.Own(prefs.aiProvider, prefs.aiUrl, prefs.aiModel, key)
    }

    private fun askModel(book: Book) {
        val id = nextId++
        val turns = messageState.value.mapNotNull {
            when (it) {
                is Message.Mine -> Turn(true, it.text)
                is Message.Reply -> if (it.problem || it.text.isEmpty()) null else Turn(false, it.text)
                is Message.Proposal -> null
            }
        }.takeLast(12)
        val source = if (book.prefs.aiMode == AiMode.Own) book.prefs.aiModel else "AI"
        messageState.update { it + Message.Reply(id, "", source = source, busy = true) }
        asking = viewModelScope.launch {
            try {
                val to = endpoint(book)
                val brief = withContext(Dispatchers.Default) {
                    Llm.brief(book.entries, book.categories, book.goals, book.prefs.openingCents, book.prefs.currency, LocalDate.now(), book.zone)
                }
                llm.ask(to, brief, turns).collect { chunk -> amend(id) { it.copy(text = it.text + chunk) } }
                amend(id) { if (it.text.isBlank()) it.copy(text = "The model sent back an empty answer. Try asking another way.", problem = true) else it }
            } catch (e: CancellationException) {
                amend(id) { it.copy(text = it.text.ifBlank { "Stopped." }, busy = false) }
                throw e
            } catch (e: AiException) {
                amend(id) { it.copy(text = e.message.orEmpty(), problem = true) }
            } catch (e: IOException) {
                amend(id) { it.copy(text = "Couldn't reach the assistant. Check your connection and try again.", problem = true) }
            }
            amend(id) { it.copy(busy = false, text = it.text.trim()) }
        }
    }

    private fun reply(text: String) = messageState.update { it + Message.Reply(nextId++, text) }

    private fun amend(id: Long, change: (Message.Reply) -> Message.Reply) =
        messageState.update { list -> list.map { if (it is Message.Reply && it.id == id) change(it) else it } }

    private fun replace(message: Message) = messageState.update { list -> list.map { if (it.id == message.id) message else it } }
}
