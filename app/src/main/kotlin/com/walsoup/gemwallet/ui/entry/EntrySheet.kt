package com.walsoup.gemwallet.ui.entry

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.Ledger
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.domain.day
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.components.BackspaceKey
import com.walsoup.gemwallet.ui.components.Choice
import com.walsoup.gemwallet.ui.components.Glyph
import com.walsoup.gemwallet.ui.components.Key
import com.walsoup.gemwallet.ui.components.Keypad
import com.walsoup.gemwallet.ui.components.MainButton
import com.walsoup.gemwallet.ui.components.PickDate
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.TipIconButton
import com.walsoup.gemwallet.ui.components.cutOf
import com.walsoup.gemwallet.ui.components.cutShape
import com.walsoup.gemwallet.ui.components.editable
import com.walsoup.gemwallet.ui.components.shortDay
import com.walsoup.gemwallet.ui.components.stoneColors
import com.walsoup.gemwallet.ui.theme.tabular
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
fun EntrySheet(
    book: Book, editing: Entry?, type: String, onSave: (Entry) -> Unit, onDelete: (Entry) -> Unit, onDismiss: () -> Unit,
) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(onDismiss, sheetState = sheet) {
        EntryEditor(book, editing, type, { onSave(it); close() }, { onDelete(it); close() })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryEditor(
    book: Book, editing: Entry?, initialType: String, onSave: (Entry) -> Unit, onDelete: (Entry) -> Unit, modifier: Modifier = Modifier,
) {
    var type by rememberSaveable { mutableStateOf(editing?.type ?: initialType) }
    var typed by rememberSaveable { mutableStateOf(editing?.amountCents?.editable().orEmpty()) }
    var picks by rememberSaveable { mutableStateOf(mapOf<String, String>().let { if (editing == null) it else mapOf(editing.type to editing.categoryId) }) }
    var epochDay by rememberSaveable { mutableLongStateOf((editing?.day(book.zone) ?: book.today).toEpochDay()) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    val note = rememberTextFieldState(editing?.note.orEmpty())

    val income = type == INCOME
    val date = LocalDate.ofEpochDay(epochDay)
    val options = book.categoriesFor(type)
    val categoryId = picks[type] ?: remember(type, book.entries) { usual(book, type) }
    val cents = Money.parse(typed) ?: 0
    val decimals = Money.digits(book.prefs.currency)
    val typing = WindowInsets.isImeVisible
    val roomy = with(LocalWindowInfo.current) { containerDpSize.height } > 760.dp
    val keyHeight = if (roomy) 60.dp else 46.dp

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
            .padding(horizontal = 16.dp).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val c = MaterialTheme.colorScheme
            Choice(
                listOf(EXPENSE, INCOME), type, { type = it }, { if (it == INCOME) "Received" else "Spent" }, Modifier.weight(1f),
                icon = { if (it == INCOME) R.drawable.ic_south_west else R.drawable.ic_north_east },
                colors = {
                    if (it == INCOME) ToggleButtonDefaults.colors(checkedContainerColor = c.tertiary, checkedContentColor = c.onTertiary)
                    else ToggleButtonDefaults.colors()
                },
            )
            if (editing != null) TipIconButton(R.drawable.ic_delete, "Delete entry", { onDelete(editing) })
        }

        AmountDisplay(typed, book.prefs.currency, income)

        CategoryStrip(options, categoryId) { picks = picks + (type to it) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                note, Modifier.weight(1f), placeholder = { Text("Note") }, leadingIcon = { Sym(R.drawable.ic_notes, null) },
                lineLimits = TextFieldLineLimits.SingleLine, shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            )
            FilledTonalButton({ pickingDate = true }, ButtonDefaults.shapes(), Modifier.height(56.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
                Sym(R.drawable.ic_calendar_today, "Date", size = 20.dp)
                Text(shortDay(date, book.today), Modifier.padding(start = 8.dp), maxLines = 1)
            }
        }

        AnimatedVisibility(!typing) {
            Keypad(
                onDigit = { typed = press(typed, it, decimals) }, keyHeight = keyHeight,
                left = {
                    Key({ typed = press(typed, '.', decimals) }, keyHeight, enabled = decimals > 0, quiet = true) {
                        Text(DecimalFormatSymbols.getInstance().decimalSeparator.toString(), style = MaterialTheme.typography.headlineMedium)
                    }
                },
                right = { BackspaceKey({ typed = typed.dropLast(1) }, { typed = "" }, keyHeight) },
            )
        }

        MainButton(if (editing == null) "Save" else "Save changes", {
            onSave(
                Entry(
                    id = editing?.id ?: Ledger.newId(), amountCents = cents, type = type,
                    timestamp = stamp(date, editing, book), categoryId = categoryId, note = note.text.toString().trim().ifEmpty { null },
                    createdAt = editing?.createdAt ?: System.currentTimeMillis(),
                )
            )
        }, Modifier.fillMaxWidth(), enabled = cents > 0)
    }

    if (pickingDate) PickDate(date, LocalDate.of(2000, 1, 1)..maxOf(book.today, date), { epochDay = it.toEpochDay() }) { pickingDate = false }
}

@Composable
private fun AmountDisplay(typed: String, currency: String, income: Boolean) {
    val whole = typed.substringBefore('.').ifEmpty { "0" }.toLong()
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    val fraction = if ('.' in typed) separator + typed.substringAfter('.') else ""
    val number = NumberFormat.getIntegerInstance().format(whole)
    val c = MaterialTheme.colorScheme
    val color by animateColorAsState(if (typed.isEmpty()) c.outline else if (income) c.tertiary else c.primary, label = "amount")
    val type = MaterialTheme.typography
    val style = when { number.length + fraction.length <= 7 -> type.displayLargeEmphasized; number.length + fraction.length <= 10 -> type.displayMediumEmphasized; else -> type.displaySmallEmphasized }.tabular
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clearAndSetSemantics {
            contentDescription = "$number$fraction $currency"
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Text(number + fraction, Modifier.alignByBaseline(), style = style, color = color, maxLines = 1)
        Text(currency, Modifier.alignByBaseline(), style = type.titleLarge, color = c.onSurfaceVariant)
    }
}

@Composable
internal fun CategoryStrip(options: List<Category>, selectedId: String?, onSelect: (String) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(options) {
        val at = options.indexOfFirst { it.id == selectedId }
        if (at > 3) list.scrollToItem(at - 1)
    }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(options, key = { it.id }) { CategoryPick(it, it.id == selectedId, 56.dp) { onSelect(it.id) } }
    }
}

/** Grey until chosen, then it takes its own colour and turns to face you. */
@Composable
fun CategoryPick(category: Category, selected: Boolean, size: Dp, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val own = stoneColors(if (category.tone == 3) 0 else category.tone, category.isIncome)
    val container by animateColorAsState(if (selected) own.container else c.surfaceContainerHighest, label = "container")
    val content by animateColorAsState(if (selected) own.content else c.onSurfaceVariant, label = "content")
    val scale by animateFloatAsState(if (selected) 1f else .84f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "scale")
    val turn by animateFloatAsState(if (selected) 0f else -40f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "turn")
    val shape = cutOf(category).cutShape()
    Column(
        Modifier.width(76.dp).clip(MaterialTheme.shapes.large)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().graphicsLayer { scaleX = scale; scaleY = scale; rotationZ = turn }.clip(shape).background(container))
            Glyph(category.icon, size * .44f, content)
        }
        Text(
            category.name, Modifier.padding(horizontal = 2.dp).padding(top = 2.dp), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (selected) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.labelMedium,
            color = if (selected) c.onSurface else c.onSurfaceVariant,
        )
    }
}

/** What this kind of entry is most often filed under lately. */
private fun usual(book: Book, type: String): String {
    val options = book.categoriesFor(type)
    val recent = book.entries.asSequence().filter { it.type == type }.take(40).groupingBy { it.categoryId }.eachCount()
    return recent.entries.filter { (id, _) -> options.any { it.id == id } }.maxByOrNull { it.value }?.key ?: options.firstOrNull()?.id.orEmpty()
}

private fun stamp(date: LocalDate, editing: Entry?, book: Book): Long = when {
    editing != null && editing.day(book.zone) == date -> editing.timestamp
    date == book.today -> System.currentTimeMillis()
    else -> date.atTime(12, 0).atZone(book.zone).toInstant().toEpochMilli()
}

internal fun press(typed: String, key: Char, decimals: Int): String = when {
    key == '.' -> if ('.' in typed || decimals == 0) typed else typed.ifEmpty { "0" } + "."
    '.' in typed -> if (typed.substringAfter('.').length >= decimals) typed else typed + key
    typed == "0" -> if (key == '0') typed else key.toString()
    typed.length >= 9 -> typed
    else -> typed + key
}
