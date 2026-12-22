package com.walsoup.gemwallet.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.Ledger
import com.walsoup.gemwallet.domain.Currencies
import com.walsoup.gemwallet.ui.Actions
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.components.Choice
import com.walsoup.gemwallet.ui.components.ConfirmDialog
import com.walsoup.gemwallet.ui.components.Cuts
import com.walsoup.gemwallet.ui.components.cutShape
import com.walsoup.gemwallet.ui.components.Glyph
import com.walsoup.gemwallet.ui.components.MainButton
import com.walsoup.gemwallet.ui.components.Page
import com.walsoup.gemwallet.ui.components.Stone
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.Symbols
import com.walsoup.gemwallet.ui.components.TONES
import com.walsoup.gemwallet.ui.components.rowColors
import com.walsoup.gemwallet.ui.components.stoneColors
import com.walsoup.gemwallet.ui.plan.FormSheet
import com.walsoup.gemwallet.ui.plan.NEW
import com.walsoup.gemwallet.ui.plan.NameField

/** Searchable list of every currency; used by onboarding and Settings. */
@Composable
fun CurrencyList(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val all = remember { Currencies.all().let { list -> list.sortedByDescending { it.code == selected } } }
    val query = rememberTextFieldState()
    val q = query.text.toString().trim()
    val shown = remember(q) { if (q.isEmpty()) all else all.filter { it.name.contains(q, true) || it.code.contains(q, true) || it.symbol.contains(q, true) } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(
            query, Modifier.fillMaxWidth(), placeholder = { Text("Search currencies") }, leadingIcon = { Sym(R.drawable.ic_search, null) },
            lineLimits = TextFieldLineLimits.SingleLine, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), shape = MaterialTheme.shapes.extraLarge,
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            if (shown.isEmpty()) item { Text("No currency matches \"$q\".", Modifier.padding(8.dp), style = MaterialTheme.typography.bodyLarge) }
            itemsIndexed(shown, key = { _, c -> c.code }) { i, c ->
                SegmentedListItem(
                    selected = c.code == selected, onClick = { onSelect(c.code) }, shapes = ListItemDefaults.segmentedShapes(i, shown.size), colors = rowColors(),
                    supportingContent = { Text(if (c.symbol == c.code) c.code else "${c.code}, ${c.symbol}") },
                    trailingContent = { if (c.code == selected) Sym(R.drawable.ic_check, null) }, verticalAlignment = Alignment.CenterVertically,
                ) { Text(c.name.replaceFirstChar(Char::uppercase), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
fun CurrencyPage(book: Book, actions: Actions, onBack: () -> Unit) {
    Page("Currency", subtitle = "Existing amounts aren't converted", onBack = onBack) {
        item {
            Box(Modifier.fillParentMaxHeight(.82f)) {
                CurrencyList(book.prefs.currency, { code -> actions.updatePrefs { it.copy(currency = code) }; onBack() }, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun CategoriesPage(book: Book, actions: Actions, onBack: () -> Unit) {
    var type by rememberSaveable { mutableStateOf(EXPENSE) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = book.categoriesFor(type)
    Page("Categories", onBack = onBack, actions = {
        FilledTonalButton({ editing = NEW }, ButtonDefaults.shapes(), Modifier.padding(end = 8.dp).semantics { contentDescription = "Add a category" }) {
            Sym(R.drawable.ic_add, null, size = 20.dp)
            Text("Add", Modifier.padding(start = 6.dp))
        }
    }) {
        item(key = "type") {
            Choice(listOf(EXPENSE, INCOME), type, { type = it }, { if (it == INCOME) "Money in" else "Money out" }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                icon = { if (it == INCOME) R.drawable.ic_south_west else R.drawable.ic_north_east })
        }
        itemsIndexed(shown, key = { _, c -> c.id }) { i, category ->
            SegmentedListItem(
                onClick = { editing = category.id }, shapes = ListItemDefaults.segmentedShapes(i, shown.size), colors = rowColors(),
                modifier = Modifier.animateItem().padding(bottom = ListItemDefaults.SegmentedGap),
                leadingContent = { Stone(category, 48.dp) }, trailingContent = { Sym(R.drawable.ic_chevron_right, null) }, verticalAlignment = Alignment.CenterVertically,
            ) { Text(category.name) }
        }
    }
    editing?.let { id ->
        val category = book.categories.firstOrNull { it.id == id }
        if (category != null || id == NEW) CategorySheet(
            category, type, inUse = category?.let { c -> book.entries.count { it.categoryId == c.id } } ?: 0,
            onSave = { actions.save(it) }, onDelete = { actions.delete(it) },
        ) { editing = null }
    }
}

@Composable
fun CategorySheet(category: Category?, type: String, inUse: Int, onSave: (Category) -> Unit, onDelete: (Category) -> Unit, onDismiss: () -> Unit) {
    val base = remember { category ?: Category(Ledger.newId(), "", "sym:" + Symbols.keys.random(), type, shape = Cuts.keys.random(), tone = (0 until TONES).random()) }
    val name = rememberTextFieldState(base.name)
    var icon by rememberSaveable { mutableStateOf(base.icon) }
    var shape by rememberSaveable { mutableStateOf(base.shape) }
    var tone by rememberSaveable { mutableIntStateOf(base.tone) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val now = base.copy(icon = icon, shape = shape, tone = tone)
    val named by remember { derivedStateOf { name.text.isNotBlank() } }
    val deletable = category != null && !category.isLocked

    FormSheet(if (category == null) "New category" else "Edit category", onDismiss, onDelete = if (deletable && inUse == 0) ({ onDelete(category) }) else null) { close ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Stone(now, 80.dp)
            NameField(name, "Name")
        }
        Label("Shape")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(Cuts.keys.toList()) { key ->
                val color by animateColorAsState(if (key == shape) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, label = "shape")
                Pick(key == shape, "Shape $key", { shape = key }) { Box(Modifier.size(40.dp).clip(Cuts.getValue(key).cutShape()).background(color)) }
            }
        }
        Label("Colour")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (t in 0 until TONES) Pick(t == tone, "Colour ${t + 1}", { tone = t }) { Stone(now.copy(tone = t), 40.dp) }
        }
        Label("Icon")
        FlowRow {
            // The dots belong to the built-in "Other"; no point offering them for anything else.
            for (key in Symbols.keys) if (key != "more_horiz" || base.icon == "sym:more_horiz") {
                val on = icon == "sym:$key"
                val own = stoneColors(if (tone == 3) 0 else tone, type == INCOME)
                Pick(on, key.replace('_', ' '), { icon = "sym:$key" }) {
                    Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.medium).background(if (on) own.container else Color.Transparent), contentAlignment = Alignment.Center) {
                        Glyph("sym:$key", 24.dp, if (on) own.content else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        MainButton("Save", { onSave(now.copy(name = name.text.toString().trim())); close() }, Modifier.fillMaxWidth(), enabled = named)
        if (deletable && inUse > 0) androidx.compose.material3.TextButton({ asking = true }, ButtonDefaults.shapes(), Modifier.align(Alignment.CenterHorizontally)) {
            Text("Delete category", color = MaterialTheme.colorScheme.error)
        }
        if (asking && category != null) ConfirmDialog(
            "Delete ${category.name}?", "Its $inUse ${if (inUse == 1) "entry moves" else "entries move"} to ${if (category.isIncome) "Other income" else "Other"}.", "Delete",
            { onDelete(category); close() },
        ) { asking = false }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Pick(selected: Boolean, label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val ring by animateColorAsState(if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, label = "ring")
    Box(
        Modifier.size(52.dp).aspectRatio(1f).clip(MaterialTheme.shapes.large).background(ring)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun LicencesPage(onBack: () -> Unit) {
    val resources = LocalResources.current
    val font = remember(resources) { resources.openRawResource(R.raw.google_sans_flex_ofl).bufferedReader().use { it.readText() } }
    Page("Licences", onBack = onBack) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Gem is MIT licensed. It's built with Jetpack Compose, Material 3, Room, WorkManager and other AndroidX libraries, Kotlin, OkHttp and Material Symbols, all under the Apache License 2.0.", style = MaterialTheme.typography.bodyLarge)
                Text("The typeface is Google Sans Flex, under the SIL Open Font License:", style = MaterialTheme.typography.bodyLarge)
                Text(font, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
