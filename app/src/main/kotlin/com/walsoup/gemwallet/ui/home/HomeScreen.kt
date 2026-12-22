package com.walsoup.gemwallet.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.ui.Actions
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.DayGroup
import com.walsoup.gemwallet.ui.components.BigAmount
import com.walsoup.gemwallet.ui.components.EmptyNote
import com.walsoup.gemwallet.ui.components.MainButton
import com.walsoup.gemwallet.ui.components.Mark
import com.walsoup.gemwallet.ui.components.SectionHeader
import com.walsoup.gemwallet.ui.components.Stone
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.TipIconButton
import com.walsoup.gemwallet.ui.components.dayName
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.components.rowColors
import com.walsoup.gemwallet.ui.insights.name
import com.walsoup.gemwallet.ui.theme.LocalMoney
import com.walsoup.gemwallet.ui.theme.tabular

@Composable
fun HomeScreen(
    book: Book, actions: Actions, onOpen: (Entry) -> Unit, onAdd: (String) -> Unit, onSettings: () -> Unit,
    modifier: Modifier = Modifier, twoPane: Boolean = false, bottomSpace: Int = 104,
    filter: String? = null, onFilter: (String?) -> Unit = {},
) {
    val query = rememberTextFieldState()
    var searching by rememberSaveable { mutableStateOf(false) }
    // Read inside the list's scope, so typing a search doesn't recompose the screen.
    val groups = remember(book, filter) { derivedStateOf { group(book, filter, query.text.toString().trim()) } }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val padding = PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp, end = insets.calculateEndPadding(direction) + 16.dp,
        top = insets.calculateTopPadding() + 8.dp, bottom = insets.calculateBottomPadding() + bottomSpace.dp,
    )

    if (twoPane) Row(modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(start = padding.calculateStartPadding(direction), top = padding.calculateTopPadding(), end = 12.dp, bottom = 24.dp)
        ) { Overview(book, actions, onSettings, filter, onFilter, twoPane = true) }
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(start = 12.dp, end = padding.calculateEndPadding(direction), top = padding.calculateTopPadding(), bottom = 24.dp),
        ) { ledger(book, actions, groups.value, filter, onFilter, query, searching, { searching = it }, onOpen, onAdd) }
    } else LazyColumn(modifier.fillMaxSize(), contentPadding = padding) {
        item(key = "overview", contentType = "overview") { Overview(book, actions, onSettings, filter, onFilter, twoPane = false) }
        ledger(book, actions, groups.value, filter, onFilter, query, searching, { searching = it }, onOpen, onAdd)
    }
}

@Composable
private fun Overview(book: Book, actions: Actions, onSettings: () -> Unit, filter: String?, onFilter: (String?) -> Unit, twoPane: Boolean) {
    val summary = book.summary
    val spending = summary.monthSpending
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mark(44.dp)
            Spacer(Modifier.weight(1f))
            TipIconButton(R.drawable.ic_settings, "Settings", onSettings)
        }
        Hero(book) { actions.updatePrefs { it.copy(hideAmounts = !it.hideAmounts) } }
        Row(Modifier.padding(top = 20.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val name = summary.month.name()
            FlowTile("In, $name", summary.monthTotals.inCents, true, Modifier.weight(1f))
            FlowTile("Out, $name", summary.monthTotals.outCents, false, Modifier.weight(1f))
        }
        if (spending.isNotEmpty()) {
            SectionHeader("Where it went")
            StoneCluster(summary.topSpending, filter, onFilter, Modifier.fillMaxWidth().height(if (twoPane) 340.dp else 300.dp))
            if (spending.size > summary.topSpending.size) Text(
                "And ${spending.size - summary.topSpending.size} smaller ones in Insights", Modifier.padding(top = 8.dp, start = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Hero(book: Book, onToggleHidden: () -> Unit) {
    val type = MaterialTheme.typography
    val length = Money.parts(book.available, LocalMoney.current.currency).run { before.length + whole.length + after.length }
    val style = when {
        length <= 9 -> type.displayLargeEmphasized
        length <= 12 -> type.displayMediumEmphasized
        else -> type.displaySmallEmphasized
    }
    Column(
        Modifier.padding(top = 12.dp).clip(MaterialTheme.shapes.large)
            .clickable(onClickLabel = if (book.prefs.hideAmounts) "Show amounts" else "Hide amounts", onClick = onToggleHidden)
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Text("Available", style = type.titleMediumEmphasized, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BigAmount(book.available, style, color = if (book.available < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (book.setAside > 0) Text(
            "${money(book.setAside)} set aside for goals", style = type.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FlowTile(label: String, cents: Long, received: Boolean, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val outer = 28.dp
    val inner = 8.dp
    Surface(
        modifier.fillMaxHeight(),
        shape = if (received) androidx.compose.foundation.shape.RoundedCornerShape(outer, inner, inner, outer)
        else androidx.compose.foundation.shape.RoundedCornerShape(inner, outer, outer, inner),
        color = if (received) c.tertiaryContainer else c.primaryContainer,
        contentColor = if (received) c.onTertiaryContainer else c.onPrimaryContainer,
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Sym(if (received) R.drawable.ic_south_west else R.drawable.ic_north_east, null, size = 18.dp)
                Text(label, style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val style = MaterialTheme.typography.titleLargeEmphasized.tabular
            Text(money(cents), Modifier.padding(top = 4.dp), style = style, maxLines = 1, autoSize = TextAutoSize.StepBased(12.sp, style.fontSize, .5.sp))
        }
    }
}

private fun LazyListScope.ledger(
    book: Book, actions: Actions, groups: List<DayGroup>, filter: String?, onFilter: (String?) -> Unit,
    query: TextFieldState, searching: Boolean, onSearching: (Boolean) -> Unit,
    onOpen: (Entry) -> Unit, onAdd: (String) -> Unit,
) {
    if (book.entries.isEmpty()) {
        item(key = "empty") {
            EmptyNote("Your ledger is empty", "Add the last thing you paid for and the rest follows from there.", Modifier.padding(top = 32.dp)) {
                MainButton("Add an expense", { onAdd(EXPENSE) }, Modifier.padding(top = 12.dp))
            }
        }
        return
    }
    item(key = "ledger-header") {
        Column {
            SectionHeader("Entries") {
                TipIconButton(
                    if (searching) R.drawable.ic_close else R.drawable.ic_search, if (searching) "Close search" else "Search entries",
                    { if (searching) query.clearText(); onSearching(!searching) },
                )
            }
            AnimatedVisibility(searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { SearchField(query) }
            val category = filter?.let(book::category)
            AnimatedVisibility(category != null) {
                InputChip(
                    selected = true, onClick = { onFilter(null) }, modifier = Modifier.padding(bottom = 4.dp),
                    label = { Text(category?.name.orEmpty()) },
                    trailingIcon = { Sym(R.drawable.ic_close, "Show everything", size = InputChipDefaults.IconSize) },
                )
            }
        }
    }
    if (groups.isEmpty()) item(key = "no-match") {
        Text(
            "No entries match.", Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    for (day in groups) {
        item(key = "day-${day.date}", contentType = "day") {
            Row(Modifier.animateItem().fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
                Text(
                    dayName(day.date, book.today), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(money(day.net, signed = true), style = MaterialTheme.typography.titleSmall.tabular, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        itemsIndexed(day.entries, key = { _, e -> e.id + e.updatedAt }, contentType = { _, _ -> "entry" }) { i, entry ->
            EntryRow(entry, book.category(entry.categoryId), i, day.entries.size, { onOpen(entry) }, { actions.delete(entry) }, Modifier.animateItem())
        }
    }
}

@Composable
private fun SearchField(query: TextFieldState) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        query, Modifier.fillMaxWidth().padding(bottom = 8.dp).focusRequester(focus),
        placeholder = { Text("Note, category or amount") },
        leadingIcon = { Sym(R.drawable.ic_search, null) },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
    )
}

@Composable
private fun EntryRow(entry: Entry, category: Category, index: Int, count: Int, onOpen: () -> Unit, onDelete: () -> Unit, modifier: Modifier) {
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    val state = rememberSwipeToDismissBoxState()
    val c = MaterialTheme.colorScheme
    SwipeToDismissBox(
        state = state, modifier = modifier.padding(bottom = ListItemDefaults.SegmentedGap),
        enableDismissFromStartToEnd = false,
        onDismiss = { onDelete() },
        backgroundContent = {
            if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) Box(
                Modifier.fillMaxSize().clip(shapes.shape).background(c.errorContainer).padding(end = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { Sym(R.drawable.ic_delete, null, tint = c.onErrorContainer) }
        },
    ) {
        SegmentedListItem(
            onClick = onOpen, shapes = shapes, colors = rowColors(),
            modifier = Modifier.semantics { customActions = listOf(CustomAccessibilityAction("Delete") { onDelete(); true }) },
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { Stone(category, 44.dp) },
            supportingContent = if (entry.note.isNullOrBlank()) null else { { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            trailingContent = {
                Text(
                    money(entry.signedCents, signed = true), style = MaterialTheme.typography.titleMediumEmphasized.tabular,
                    color = if (entry.isIncome) c.tertiary else c.onSurface,
                )
            },
        ) { Text(entry.note?.ifBlank { null } ?: category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

private fun group(book: Book, filter: String?, query: String): List<DayGroup> {
    if (filter == null && query.isEmpty()) return book.summary.dayGroups
    val cents = Money.parse(query)
    return book.summary.dayGroups.mapNotNull { day ->
        val kept = day.entries.filter { e ->
            (filter == null || book.category(e.categoryId).id == filter) &&
                (query.isEmpty() || e.note?.contains(query, true) == true ||
                    book.category(e.categoryId).name.contains(query, true) || (cents != null && e.amountCents == cents))
        }
        if (kept.isEmpty()) null else DayGroup(day.date, kept, kept.sumOf { it.signedCents })
    }
}
