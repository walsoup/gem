package com.walsoup.gemwallet.ui

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.walsoup.gemwallet.GemApp
import com.walsoup.gemwallet.data.AiMode
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.Csv
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.Goal
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.MISC_ID
import com.walsoup.gemwallet.data.Prefs
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.domain.Insights
import com.walsoup.gemwallet.domain.MonthTotals
import com.walsoup.gemwallet.domain.day
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class DayGroup(val date: LocalDate, val entries: List<Entry>, val net: Long)

/**
 * Heavy ledger derivations computed once off the main thread whenever entries, categories, or date
 * change, and reused across unrelated prefs/goal/repeat updates and tab switches.
 */
@Immutable
class LedgerSummary(
    categories: List<Category>,
    entries: List<Entry>,
    today: LocalDate,
    zone: ZoneId,
) {
    val byId: Map<String, Category> = HashMap<String, Category>(categories.size * 2).apply {
        for (i in categories.indices) put(categories[i].id, categories[i])
    }
    val spendCategories: List<Category> = categories.filter { !it.isIncome }
    val incomeCategories: List<Category> = categories.filter { it.isIncome }
    val entriesNetCents: Long = Insights.balance(entries, 0L)

    val month: YearMonth = YearMonth.from(today)
    val monthTotals: MonthTotals = Insights.totals(entries, month, zone)
    val monthSpending: List<Pair<Category, Long>> = Insights.byCategory(entries, categories, month, zone)
    val topSpending: List<Pair<Category, Long>> = if (monthSpending.size <= MAX_TOP_STONES) monthSpending else monthSpending.subList(0, MAX_TOP_STONES)
    val monthSpentByCategory: Map<String, Long> = HashMap<String, Long>(monthSpending.size * 2).apply {
        for (i in monthSpending.indices) put(monthSpending[i].first.id, monthSpending[i].second)
    }
    val dayGroups: List<DayGroup> = groupByDay(entries, zone)

    private companion object {
        const val MAX_TOP_STONES = 9

        fun groupByDay(entries: List<Entry>, zone: ZoneId): List<DayGroup> {
            if (entries.isEmpty()) return emptyList()
            val byDate = LinkedHashMap<LocalDate, MutableList<Entry>>()
            // Fast path: entries from Room are sorted by timestamp DESC, so consecutive entries
            // usually fall on the same day. Cache the current day's [startMs, endMs) range to avoid
            // repeated Instant.atZone().toLocalDate() conversions.
            var cachedDay: LocalDate? = null
            var cachedStart = Long.MAX_VALUE
            var cachedEnd = Long.MIN_VALUE
            for (i in entries.indices) {
                val e = entries[i]
                val ts = e.timestamp
                val d = if (ts >= cachedStart && ts < cachedEnd && cachedDay != null) {
                    cachedDay
                } else {
                    val computed = e.day(zone)
                    cachedDay = computed
                    cachedStart = computed.atStartOfDay(zone).toInstant().toEpochMilli()
                    cachedEnd = computed.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    computed
                }
                byDate.getOrPut(d) { ArrayList(4) }.add(e)
            }
            return byDate.entries.map { (date, list) ->
                var net = 0L
                for (i in list.indices) net += list[i].signedCents
                DayGroup(date, list, net)
            }
        }
    }
}

/** Everything the screens draw from, as one snapshot. */
@Immutable
data class Book(
    val categories: List<Category> = emptyList(),
    val entries: List<Entry> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val repeats: List<Repeat> = emptyList(),
    val prefs: Prefs = Prefs(),
    val today: LocalDate = LocalDate.now(),
    val zone: ZoneId = ZoneId.systemDefault(),
    private val precomputed: LedgerSummary? = null,
) {
    private val lazySummary: LedgerSummary by lazy(LazyThreadSafetyMode.PUBLICATION) {
        precomputed ?: LedgerSummary(categories, entries, today, zone)
    }

    val summary: LedgerSummary get() = precomputed ?: lazySummary
    val balance: Long = prefs.openingCents + summary.entriesNetCents
    val setAside: Long = goals.sumOf { it.savedCents }
    val available: Long = balance - setAside

    val spendCategories: List<Category> get() = summary.spendCategories
    val incomeCategories: List<Category> get() = summary.incomeCategories

    fun category(id: String): Category = summary.byId[id] ?: summary.byId[MISC_ID] ?: Unfiled
    fun categoriesFor(type: String) = if (type == INCOME) incomeCategories else spendCategories

    private companion object {
        val Unfiled = Category(MISC_ID, "Other", "sym:category", "system", true, null, 0, 0, "circle", 3)
    }
}

/** What screens can do to the ledger. The defaults do nothing, which is what previews and tests want. */
@Stable
interface Actions {
    fun save(entry: Entry) {}
    fun delete(entry: Entry) {}
    fun save(category: Category) {}
    fun delete(category: Category) {}
    fun save(goal: Goal) {}
    fun delete(goal: Goal) {}
    fun addToGoal(goal: Goal, delta: Long) {}
    fun save(repeat: Repeat) {}
    fun delete(repeat: Repeat) {}
    fun updatePrefs(change: (Prefs) -> Prefs) {}
}

class Notice(val text: String, val undo: (() -> Unit)? = null)

enum class Phase { Loading, Onboarding, Locked, Open }

class GemViewModel(app: Application) : AndroidViewModel(app), Actions {
    private val gem = app as GemApp
    private val ledger = gem.ledger
    val secrets = gem.secrets

    private val today = MutableStateFlow(LocalDate.now())
    private val unlocked = MutableStateFlow(false)
    private var leftAt: Long? = null

    private data class CoreLedger(
        val categories: List<Category>,
        val entries: List<Entry>,
        val today: LocalDate,
        val zone: ZoneId,
        val summary: LedgerSummary,
    )

    private val coreLedger = combine(ledger.categories, ledger.entries, today) { categories, entries, today ->
        val zone = ZoneId.systemDefault()
        CoreLedger(categories, entries, today, zone, LedgerSummary(categories, entries, today, zone))
    }.flowOn(Dispatchers.Default)

    /** Null until the ledger has been read once. */
    val book: StateFlow<Book?> = combine(
        coreLedger,
        combine(ledger.goals, ledger.repeats, ::Pair),
        gem.prefs.prefs,
    ) { core, (goals, repeats), prefs ->
        Book(core.categories, core.entries, goals, repeats, prefs, core.today, core.zone, core.summary)
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val phase: StateFlow<Phase> = combine(book, gem.prefs.prefs, secrets.hasPin, unlocked) { book, prefs, hasPin, unlocked ->
        when {
            book == null || book.categories.isEmpty() -> Phase.Loading
            !prefs.onboarded -> Phase.Onboarding
            hasPin && !unlocked -> Phase.Locked
            else -> Phase.Open
        }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, Phase.Loading)

    private val noticeQueue = Channel<Notice>(Channel.BUFFERED)
    val notices = noticeQueue.receiveAsFlow()

    /** `expense` or `income` when a shortcut asked for the add sheet; null once it has opened. */
    private val addRequestState = MutableStateFlow<String?>(null)
    val addRequest: StateFlow<String?> = addRequestState.asStateFlow()

    init {
        io {
            ledger.seed()
            ledger.postDue()
        }
    }

    fun requestAdd(type: String?) { addRequestState.value = type }

    fun unlock() { unlocked.value = true }

    fun onLeave() { leftAt = SystemClock.elapsedRealtime() }

    fun onReturn() {
        today.value = LocalDate.now()
        val away = leftAt?.let { SystemClock.elapsedRealtime() - it } ?: 0
        leftAt = null
        if (away > RELOCK_AFTER) unlocked.value = false
        if (away > 0) io { ledger.postDue() }
    }

    override fun save(entry: Entry) = io { ledger.save(entry) }

    override fun delete(entry: Entry) = io {
        ledger.deleteEntry(entry.id)
        noticeQueue.send(Notice("Entry deleted") { save(entry) })
    }

    override fun save(category: Category) = io { ledger.save(category) }

    override fun delete(category: Category) = io {
        ledger.delete(category)
        noticeQueue.send(Notice("${category.name} deleted. Its entries are under Other."))
    }

    override fun save(goal: Goal) = io { ledger.save(goal) }

    override fun delete(goal: Goal) = io {
        ledger.deleteGoal(goal.id)
        noticeQueue.send(Notice("${goal.name} deleted") { save(goal) })
    }

    override fun addToGoal(goal: Goal, delta: Long) = io {
        ledger.addToGoal(goal.id, delta)
        if (!goal.completed && goal.savedCents + delta >= goal.targetCents) noticeQueue.send(Notice("${goal.name} is fully saved"))
    }

    override fun save(repeat: Repeat) = io {
        ledger.save(repeat)
        ledger.postDue()
    }

    override fun delete(repeat: Repeat) = io {
        ledger.deleteRepeat(repeat.id)
        noticeQueue.send(Notice("${repeat.name} won't repeat any more") { save(repeat) })
    }

    override fun updatePrefs(change: (Prefs) -> Prefs) = gem.prefs.update(change)

    fun finishOnboarding(currency: String, openingCents: Long, pin: String?) {
        viewModelScope.launch {
            if (pin != null) secrets.setPin(pin)
            unlocked.value = true
            updatePrefs { it.copy(onboarded = true, currency = currency, openingCents = openingCents) }
        }
    }

    fun setPin(pin: String) {
        unlocked.value = true
        viewModelScope.launch {
            secrets.setPin(pin)
            noticeQueue.send(Notice("PIN lock is on"))
        }
    }

    fun removePin() {
        secrets.clearPin()
        updatePrefs { it.copy(fingerprint = false) }
        noticeQueue.trySend(Notice("PIN lock is off"))
    }

    fun setApiKey(key: String) {
        viewModelScope.launch { secrets.setApiKey(key) }
    }

    fun say(text: String) { noticeQueue.trySend(Notice(text)) }

    suspend fun csv(): String? = book.value?.let { b ->
        kotlinx.coroutines.withContext(Dispatchers.Default) { Csv.export(b.entries, b.categories, b.prefs.currency) }
    }

    fun eraseAll() = io {
        ledger.eraseAll()
        secrets.clear()
        // Erasing must not switch online answers back on for someone who turned them off.
        gem.prefs.update { Prefs(currency = it.currency, aiMode = if (it.aiMode == AiMode.Off) AiMode.Off else AiMode.Included) }
    }

    private fun io(block: suspend CoroutineScope.() -> Unit) {
        viewModelScope.launch(Dispatchers.IO, block = block)
    }

    private companion object {
        const val RELOCK_AFTER = 30_000L
    }
}
