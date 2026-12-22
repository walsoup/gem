package com.walsoup.gemwallet.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.Goal
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.domain.Every
import com.walsoup.gemwallet.domain.Recurring
import com.walsoup.gemwallet.ui.Actions
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.components.Page
import com.walsoup.gemwallet.ui.components.SectionHeader
import com.walsoup.gemwallet.ui.components.Stone
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.amountText
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.components.cutShape
import com.walsoup.gemwallet.ui.components.rowColors
import com.walsoup.gemwallet.ui.components.shortDay
import com.walsoup.gemwallet.ui.theme.tabular
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun PlanScreen(book: Book, actions: Actions, modifier: Modifier = Modifier, bottomSpace: Dp = 104.dp) {
    // Ids rather than objects, so an open sheet survives rotation and always shows fresh data.
    var limitFor by rememberSaveable { mutableStateOf<String?>(null) }
    var goalSheet by rememberSaveable { mutableStateOf<String?>(null) }
    var moveFor by rememberSaveable { mutableStateOf<String?>(null) }
    var repeatSheet by rememberSaveable { mutableStateOf<String?>(null) }
    val spent = book.summary.monthSpentByCategory
    val limited = book.spendCategories.filter { it.limitCents != null }

    Page("Plan", modifier, bottomSpace = bottomSpace) {
        item(key = "limits") {
            SectionHeader("Monthly limits") { AddButton("Set a limit") { limitFor = NEW } }
            if (limited.isEmpty()) Hint("Pick a category and the most you want to spend on it each month.")
            else LimitSummary(limited, spent, book.today)
        }
        itemsIndexed(limited, key = { _, c -> "limit-" + c.id }) { i, category ->
            LimitRow(category, spent[category.id] ?: 0, i, limited.size, { limitFor = category.id }, Modifier.animateItem())
        }

        item(key = "goals") {
            SectionHeader("Goals") { AddButton("Add a goal") { goalSheet = NEW } }
            if (book.goals.isEmpty()) Hint("Money you put towards a goal is held back from what's available on Home.")
        }
        itemsIndexed(book.goals, key = { _, g -> "goal-" + g.id }) { _, goal ->
            GoalCard(goal, book, { goalSheet = goal.id }, { moveFor = goal.id }, Modifier.animateItem().padding(bottom = 8.dp))
        }

        item(key = "repeats") {
            SectionHeader("Repeating") { AddButton("Add a repeating entry") { repeatSheet = NEW } }
            if (book.repeats.isEmpty()) Hint("Rent, salary, subscriptions: anything that comes round on a schedule gets added for you.")
            else RepeatSummary(book.repeats)
        }
        itemsIndexed(book.repeats, key = { _, r -> "repeat-" + r.id }) { i, repeat ->
            RepeatRow(repeat, book, i, { repeatSheet = repeat.id }, { actions.save(repeat.resumed(it, book)) }, Modifier.animateItem())
        }
    }

    limitFor?.let { id -> LimitSheet(book, book.spendCategories.firstOrNull { it.id == id }, { actions.save(it) }) { limitFor = null } }
    goalSheet?.let { id ->
        val goal = book.goals.firstOrNull { it.id == id }
        if (goal != null || id == NEW) GoalSheet(book, goal, { actions.save(it) }, { actions.delete(it) }) { goalSheet = null }
    }
    moveFor?.let { id -> book.goals.firstOrNull { it.id == id }?.let { goal -> MoveMoneySheet(book, goal, { actions.addToGoal(goal, it) }) { moveFor = null } } }
    repeatSheet?.let { id ->
        val repeat = book.repeats.firstOrNull { it.id == id }
        if (repeat != null || id == NEW) RepeatSheet(book, repeat, { actions.save(it) }, { actions.delete(it) }) { repeatSheet = null }
    }
}

internal const val NEW = "new"

/** Turning a schedule back on skips whatever it missed while it was off. */
internal fun Repeat.resumed(on: Boolean, book: Book): Repeat {
    if (!on) return copy(enabled = false)
    val now = System.currentTimeMillis()
    val next = if (nextRun <= now) Recurring.due(this, now, book.zone).next else nextRun
    return copy(enabled = true, nextRun = next)
}

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick, ButtonDefaults.shapes(), Modifier.semantics { contentDescription = label },
        contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight, hasStartIcon = true),
    ) {
        Sym(R.drawable.ic_add, null, size = 20.dp)
        Text("Add", Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, Modifier.padding(start = 4.dp, bottom = 8.dp, end = 24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun LimitSummary(limited: List<Category>, spent: Map<String, Long>, today: LocalDate) {
    val left = limited.sumOf { it.limitCents!! - (spent[it.id] ?: 0) }
    val days = today.lengthOfMonth() - today.dayOfMonth + 1
    Text(
        if (left > 0) "${money(left)} left, or ${money(left / days / 100 * 100)} a day until the month ends."
        else "You've gone ${money(-left)} over your limits this month.",
        Modifier.padding(start = 4.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LimitRow(category: Category, spent: Long, index: Int, count: Int, onClick: () -> Unit, modifier: Modifier) {
    val limit = category.limitCents ?: return
    val over = spent > limit
    val c = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = onClick, shapes = ListItemDefaults.segmentedShapes(index, count), colors = rowColors(),
        modifier = modifier.padding(bottom = ListItemDefaults.SegmentedGap), verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Stone(category, 44.dp) },
    ) {
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(category.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (over) "${money(spent - limit)} over" else "${money(limit - spent)} left",
                    style = MaterialTheme.typography.titleMediumEmphasized.tabular, color = if (over) c.error else c.onSurface,
                )
            }
            LinearWavyProgressIndicator(
                progress = { (spent.toFloat() / limit).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                color = if (over) c.error else c.primary, trackColor = c.surfaceContainerHighest,
            )
            Text("${money(spent)} of ${money(limit)}", style = MaterialTheme.typography.bodyMedium.tabular, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun GoalCard(goal: Goal, book: Book, onEdit: () -> Unit, onMove: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Surface(
        onEdit, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        color = if (goal.completed) c.tertiaryContainer else c.surfaceContainer,
        contentColor = if (goal.completed) c.onTertiaryContainer else c.onSurface,
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            GoalDial(goal, 84.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(goal.name, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(amountText(goal.savedCents), style = MaterialTheme.typography.headlineMediumEmphasized.tabular, maxLines = 1)
                Text(goalLine(goal, book), style = MaterialTheme.typography.bodyMedium, color = if (goal.completed) c.onTertiaryContainer else c.onSurfaceVariant)
                TextButton(onMove, ButtonDefaults.shapes(), Modifier.padding(top = 4.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp)) {
                    Text(if (goal.savedCents > 0) "Add or take money" else "Add money", color = if (goal.completed) c.onTertiaryContainer else c.primary)
                }
            }
        }
    }
}

@Composable
private fun goalLine(goal: Goal, book: Book): String {
    if (goal.completed) return "Fully saved"
    val left = goal.targetCents - goal.savedCents
    val due = goal.dueDate?.let { Instant.ofEpochMilli(it).atZone(book.zone).toLocalDate() } ?: return "of ${money(goal.targetCents)}"
    if (due <= book.today) return "of ${money(goal.targetCents)}, was due ${shortDay(due, book.today)}"
    val months = ChronoUnit.MONTHS.between(book.today, due).coerceAtLeast(1)
    return "of ${money(goal.targetCents)}. Put in ${money((left + months * 100 - 1) / (months * 100) * 100)} a month to make it by ${shortDay(due, book.today)}."
}

@Composable
internal fun GoalDial(goal: Goal, size: Dp) {
    val c = MaterialTheme.colorScheme
    val percent = (goal.progress * 100).toInt()
    Box(Modifier.size(size).clearAndSetSemantics { contentDescription = "$percent percent saved" }, contentAlignment = Alignment.Center) {
        if (goal.completed) Box(Modifier.size(size * .9f).clip(MaterialShapes.SoftBurst.cutShape()).background(c.tertiary), contentAlignment = Alignment.Center) {
            Sym(R.drawable.ic_check, null, size = size * .4f, tint = c.onTertiary)
        } else {
            CircularWavyProgressIndicator({ goal.progress }, Modifier.size(size), color = c.tertiary, trackColor = c.surfaceContainerHighest)
            Text("$percent%", style = MaterialTheme.typography.titleMediumEmphasized.tabular)
        }
    }
}

@Composable
private fun RepeatSummary(repeats: List<Repeat>) {
    val on = repeats.filter { it.enabled }
    val out = on.filter { !it.isIncome }.sumOf(Recurring::perMonth)
    val received = on.filter { it.isIncome }.sumOf(Recurring::perMonth)
    val text = listOfNotNull(
        out.takeIf { it > 0 }?.let { "${money(it / 100 * 100)} goes out" }, received.takeIf { it > 0 }?.let { "${money(it / 100 * 100)} comes in" },
    ).joinToString(" and ").ifEmpty { "Nothing is switched on" }
    Hint(if (out + received > 0) "In an average month $text." else "$text.")
}

@Composable
private fun RepeatRow(repeat: Repeat, book: Book, index: Int, onClick: () -> Unit, onToggle: (Boolean) -> Unit, modifier: Modifier) {
    val next = Instant.ofEpochMilli(repeat.nextRun).atZone(book.zone).toLocalDate()
    SegmentedListItem(
        onClick = onClick, shapes = ListItemDefaults.segmentedShapes(index, book.repeats.size), colors = rowColors(),
        modifier = modifier.padding(bottom = ListItemDefaults.SegmentedGap), verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Stone(book.category(repeat.categoryId), 44.dp) },
        supportingContent = {
            Text(
                Every.of(repeat.interval).label + if (repeat.enabled) ", next ${shortDay(next, book.today).lowercaseWord()}" else ", paused",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = { Switch(repeat.enabled, onToggle, Modifier.semantics { contentDescription = "Repeat ${repeat.name}" }) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(repeat.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                money(if (repeat.isIncome) repeat.amountCents else -repeat.amountCents, signed = true),
                style = MaterialTheme.typography.titleMediumEmphasized.tabular,
                color = if (repeat.isIncome) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** "Today" and "Tomorrow" mid-sentence; dates like "3 Jan" stay as they are. */
internal fun String.lowercaseWord() = if (firstOrNull()?.isLetter() == true) replaceFirstChar(Char::lowercase) else this
