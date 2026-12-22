package com.walsoup.gemwallet.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Goal
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.Ledger
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.domain.Every
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.components.Choice
import com.walsoup.gemwallet.ui.components.MainButton
import com.walsoup.gemwallet.ui.components.MoneyField
import com.walsoup.gemwallet.ui.components.PickDate
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.TipIconButton
import com.walsoup.gemwallet.ui.components.cents
import com.walsoup.gemwallet.ui.components.editable
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.components.shortDay
import com.walsoup.gemwallet.ui.entry.CategoryStrip
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.launch

/** A titled form in a bottom sheet. Content gets a `close` that animates the sheet away first. */
@Composable
fun FormSheet(title: String, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMediumEmphasized)
                if (onDelete != null) TipIconButton(R.drawable.ic_delete, "Delete", { onDelete(); close() })
            }
            content(close)
        }
    }
}

@Composable
fun NameField(state: TextFieldState, label: String) = OutlinedTextField(
    state, Modifier.fillMaxWidth(), label = { Text(label) }, lineLimits = TextFieldLineLimits.SingleLine, shape = MaterialTheme.shapes.large,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
)

@Composable
internal fun LimitSheet(book: Book, category: Category?, onSave: (Category) -> Unit, onDismiss: () -> Unit) {
    val open = remember { book.spendCategories.filter { it.limitCents == null } }
    var id by rememberSaveable { mutableStateOf(category?.id ?: open.firstOrNull()?.id) }
    val amount = rememberTextFieldState(category?.limitCents?.editable().orEmpty())
    val target = book.spendCategories.firstOrNull { it.id == id }
    FormSheet(if (category == null) "Set a limit" else category.name + " limit", onDismiss) { close ->
        if (category == null) {
            if (open.isEmpty()) Text("Every category already has a limit. Tap one in the list to change it.", style = MaterialTheme.typography.bodyLarge)
            CategoryStrip(open, id) { id = it }
        }
        MoneyField(amount, "Most to spend in a month")
        MainButton("Save", { target?.let { onSave(it.copy(limitCents = amount.cents)) }; close() }, Modifier.fillMaxWidth(), enabled = target != null && (amount.cents ?: 0) > 0)
        if (category != null) TextButton({ onSave(category.copy(limitCents = null)); close() }, ButtonDefaults.shapes(), Modifier.align(Alignment.CenterHorizontally)) { Text("Remove limit") }
    }
}

@Composable
internal fun GoalSheet(book: Book, goal: Goal?, onSave: (Goal) -> Unit, onDelete: (Goal) -> Unit, onDismiss: () -> Unit) {
    val name = rememberTextFieldState(goal?.name.orEmpty())
    val target = rememberTextFieldState(goal?.targetCents?.editable().orEmpty())
    var due by rememberSaveable { mutableStateOf(goal?.dueDate) }
    var picking by rememberSaveable { mutableStateOf(false) }
    FormSheet(if (goal == null) "New goal" else "Edit goal", onDismiss, onDelete = goal?.let { { onDelete(it) } }) { close ->
        NameField(name, "What it's for")
        MoneyField(target, "How much you need")
        DateChoice("Finish by", due?.let { Instant.ofEpochMilli(it).atZone(book.zone).toLocalDate() }, book.today, { picking = true }) { due = null }
        MainButton("Save", {
            val base = goal ?: Goal(Ledger.newId(), "", 0)
            onSave(base.copy(name = name.text.toString().trim(), targetCents = target.cents ?: 0, dueDate = due))
            close()
        }, Modifier.fillMaxWidth(), enabled = name.text.isNotBlank() && (target.cents ?: 0) > 0)
    }
    if (picking) {
        val from = book.today.plusDays(1)
        PickDate(due?.let { Instant.ofEpochMilli(it).atZone(book.zone).toLocalDate() }?.coerceAtLeast(from) ?: book.today.plusMonths(3), from..book.today.plusYears(40), {
            due = it.atTime(12, 0).atZone(book.zone).toInstant().toEpochMilli()
        }) { picking = false }
    }
}

@Composable
private fun DateChoice(label: String, date: LocalDate?, today: LocalDate, onPick: () -> Unit, onClear: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodyLarge)
        if (date != null && onClear != null) TipIconButton(R.drawable.ic_close, "Clear date", onClear)
        FilledTonalButton(onPick, ButtonDefaults.shapes(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            Sym(R.drawable.ic_calendar_today, null, size = 18.dp)
            Text(date?.let { shortDay(it, today) } ?: "No date", Modifier.padding(start = 8.dp))
        }
    }
}

private enum class Move { Add, Take }

@Composable
internal fun MoveMoneySheet(book: Book, goal: Goal, onMove: (Long) -> Unit, onDismiss: () -> Unit) {
    var move by rememberSaveable { mutableStateOf(Move.Add) }
    val amount = rememberTextFieldState()
    val cents = amount.cents ?: 0
    val short = move == Move.Take && cents > goal.savedCents
    FormSheet(goal.name, onDismiss) { close ->
        if (goal.savedCents > 0) Choice(
            Move.entries, move, { move = it }, { if (it == Move.Add) "Add" else "Take out" }, Modifier.fillMaxWidth(),
            icon = { if (it == Move.Add) R.drawable.ic_add else R.drawable.ic_remove },
        )
        MoneyField(
            amount, "Amount",
            supporting = when {
                short -> "There's only ${money(goal.savedCents)} in this goal."
                move == Move.Take -> "${money(goal.savedCents)} saved so far"
                cents > book.available -> "That's more than the ${money(book.available)} you have available."
                else -> "${money(book.available)} available, ${money((goal.targetCents - goal.savedCents).coerceAtLeast(0))} to go"
            },
        )
        MainButton(
            if (move == Move.Add) "Set aside" else "Take out", { onMove(if (move == Move.Add) cents else -cents); close() },
            Modifier.fillMaxWidth(), enabled = cents > 0 && !short,
        )
    }
}

@Composable
internal fun RepeatSheet(book: Book, repeat: Repeat?, onSave: (Repeat) -> Unit, onDelete: (Repeat) -> Unit, onDismiss: () -> Unit) {
    var type by rememberSaveable { mutableStateOf(repeat?.type ?: EXPENSE) }
    val name = rememberTextFieldState(repeat?.name.orEmpty())
    val amount = rememberTextFieldState(repeat?.amountCents?.editable().orEmpty())
    var categoryId by rememberSaveable { mutableStateOf(repeat?.categoryId ?: "expense-bills") }
    var every by rememberSaveable { mutableStateOf(Every.of(repeat?.interval ?: Every.Month.key)) }
    val startDate = remember(repeat) { repeat?.let { Instant.ofEpochMilli(it.nextRun).atZone(book.zone).toLocalDate() } ?: book.today }
    var next by rememberSaveable { mutableLongStateOf(startDate.toEpochDay()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val options = book.categoriesFor(type)
    val chosen = options.firstOrNull { it.id == categoryId } ?: options.firstOrNull()

    FormSheet(if (repeat == null) "New repeating entry" else "Edit repeating entry", onDismiss, onDelete = repeat?.let { { onDelete(it) } }) { close ->
        Choice(
            listOf(EXPENSE, INCOME), type, { type = it }, { if (it == INCOME) "Money in" else "Money out" }, Modifier.fillMaxWidth(),
            icon = { if (it == INCOME) R.drawable.ic_south_west else R.drawable.ic_north_east },
        )
        NameField(name, "Name")
        MoneyField(amount, "Amount")
        CategoryStrip(options, chosen?.id) { categoryId = it }
        Choice(Every.entries, every, { every = it }, { it.name }, Modifier.fillMaxWidth())
        DateChoice(if (repeat == null) "Starting" else "Next", LocalDate.ofEpochDay(next), book.today, { picking = true }, null)
        MainButton("Save", {
            val date = LocalDate.ofEpochDay(next)
            // Keep the original anchor (the 31st, say) unless the date was actually changed.
            val moved = repeat == null || date != startDate
            onSave(
                Repeat(
                    id = repeat?.id ?: Ledger.newId(), name = name.text.toString().trim(), amountCents = amount.cents ?: 0, type = type,
                    categoryId = chosen?.id.orEmpty(), interval = every.key,
                    nextRun = if (moved) date.atTime(8, 0).atZone(book.zone).toInstant().toEpochMilli() else repeat.nextRun,
                    enabled = repeat?.enabled ?: true, anchorDay = if (moved) date.dayOfMonth else repeat.anchorDay,
                )
            )
            close()
        }, Modifier.fillMaxWidth(), enabled = name.text.isNotBlank() && (amount.cents ?: 0) > 0 && chosen != null)
    }
    if (picking) PickDate(LocalDate.ofEpochDay(next), minOf(book.today, startDate)..book.today.plusYears(5), { next = it.toEpochDay() }) { picking = false }
}
