package com.walsoup.gemwallet.ui.insights

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.domain.Insights
import com.walsoup.gemwallet.domain.MonthReport
import com.walsoup.gemwallet.domain.Slice
import com.walsoup.gemwallet.domain.day
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.components.BigAmount
import com.walsoup.gemwallet.ui.components.EmptyNote
import com.walsoup.gemwallet.ui.components.Page
import com.walsoup.gemwallet.ui.components.SectionHeader
import com.walsoup.gemwallet.ui.components.Stone
import com.walsoup.gemwallet.ui.components.TipIconButton
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.components.rowColors
import com.walsoup.gemwallet.ui.components.shortDay
import com.walsoup.gemwallet.ui.plan.lowercaseWord
import com.walsoup.gemwallet.ui.theme.flow
import com.walsoup.gemwallet.ui.theme.tabular
import java.time.YearMonth

@Composable
fun InsightsScreen(
    book: Book, onCategory: (Category) -> Unit, onOpen: (Entry) -> Unit, modifier: Modifier = Modifier,
    bottomSpace: Dp = 104.dp, initialMonth: YearMonth = YearMonth.from(book.today),
) {
    val current = YearMonth.from(book.today)
    var shown by rememberSaveable { mutableStateOf(initialMonth.toString()) }
    val month = YearMonth.parse(shown)
    val first = remember(book.entries) { book.entries.lastOrNull()?.let { YearMonth.from(it.day(book.zone)) } ?: current }
    val report = remember(book, month) { Insights.report(book.entries, book.categories, month, book.today, book.zone) }
    // Six months ending at the current one, or further back once you page past them.
    val chartEnd = if (month < current.minusMonths(5)) month else current
    val history = remember(book, chartEnd) { Insights.history(book.entries, chartEnd, 6, book.zone) }

    Page(
        month.name(), modifier, subtitle = month.year.toString(), bottomSpace = bottomSpace,
        actions = {
            TipIconButton(R.drawable.ic_chevron_left, "Month before", { shown = month.minusMonths(1).toString() }, enabled = month > first)
            TipIconButton(R.drawable.ic_chevron_right, "Month after", { shown = month.plusMonths(1).toString() }, enabled = month < current)
        },
    ) {
        if (book.entries.isEmpty()) {
            item { EmptyNote("Nothing to compare yet", "Once you've added a few entries, this is where you'll see what changed from month to month.", Modifier.padding(top = 48.dp)) }
            return@Page
        }
        item(key = "spent") { Headline(report) }
        item(key = "running") { Panel(Modifier.padding(top = 16.dp)) { RunningChart(report) } }
        if (report.slices.isNotEmpty()) {
            item(key = "by-category") { SectionHeader("By category") }
            itemsIndexed(report.slices, key = { _, s -> s.category.id }) { i, slice ->
                SliceRow(slice, report, i, onClick = { onCategory(slice.category) }, Modifier.animateItem().padding(bottom = ListItemDefaults.SegmentedGap))
            }
        }
        item(key = "flow") {
            SectionHeader("In and out")
            Panel { FlowChart(history, month, { shown = it.toString() }) }
        }
        item(key = "facts") { Facts(report, book, onOpen) }
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(Modifier.padding(20.dp)) { content() }
    }
}

@Composable
private fun Headline(report: MonthReport) {
    val before = report.month.minusMonths(1).name()
    val difference = report.outCents - report.previousOutCents
    val whole = report.throughDay == report.month.lengthOfMonth()
    Column(Modifier.padding(horizontal = 4.dp)) {
        Text("Spent", style = MaterialTheme.typography.titleMediumEmphasized, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BigAmount(report.outCents, MaterialTheme.typography.displayMediumEmphasized)
        Text(
            when {
                report.previousOutCents == 0L -> "There's nothing in $before to compare with."
                difference == 0L -> "Exactly the same as in $before."
                else -> money(kotlin.math.abs(difference)) + (if (difference > 0) " more" else " less") +
                    if (whole) " than in $before." else " than at this point in $before."
            },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SliceRow(slice: Slice, report: MonthReport, index: Int, onClick: () -> Unit, modifier: Modifier) {
    val largest = report.slices.first().cents.coerceAtLeast(1)
    val width = animateFloatAsState(slice.cents.toFloat() / largest, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "bar")
    val delta = slice.cents - slice.previousCents
    SegmentedListItem(
        onClick = onClick, shapes = ListItemDefaults.segmentedShapes(index, report.slices.size), modifier = modifier, colors = rowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Stone(slice.category, 44.dp) },
    ) {
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(slice.category.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(money(slice.cents), style = MaterialTheme.typography.titleMediumEmphasized.tabular)
            }
            val bar = MaterialTheme.flow.out
            // The growing bar is only drawn, so its animation costs no layout.
            Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(8.dp).drawBehind {
                val length = size.width * width.value.coerceIn(.02f, 1f)
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - length else 0f
                drawRoundRect(bar, Offset(x, 0f), Size(length, size.height), CornerRadius(size.height / 2))
            })
            Text(
                "${(slice.share * 100).let { if (it < 1) "<1" else Math.round(it).toString() }}%" + when {
                    slice.previousCents == 0L -> ""
                    delta == 0L -> ", same as before"
                    else -> ", ${money(kotlin.math.abs(delta))} ${if (delta > 0) "more" else "less"} than before"
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Facts(report: MonthReport, book: Book, onOpen: (Entry) -> Unit) {
    if (report.outCents == 0L) return
    SectionHeader("Worth knowing")
    val biggest = report.biggest
    val rows = listOfNotNull(
        Triple("A day costs you", money(report.perDayCents), null),
        Triple("Days without spending", "${report.quietDays} of ${report.throughDay}", null),
        biggest?.let { Triple("Biggest expense", money(it.amountCents), it) },
    )
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        rows.forEachIndexed { i, (label, value, entry) ->
            val shapes = ListItemDefaults.segmentedShapes(i, rows.size)
            val trailing = @Composable { Text(value, style = MaterialTheme.typography.titleMediumEmphasized.tabular, color = MaterialTheme.colorScheme.onSurface) }
            if (entry == null) SegmentedListItem(shapes, trailingContent = trailing, colors = rowColors()) { Text(label) }
            else SegmentedListItem(
                onClick = { onOpen(entry) }, shapes = shapes, colors = rowColors(), trailingContent = trailing, verticalAlignment = Alignment.CenterVertically,
                supportingContent = { Text((entry.note ?: book.category(entry.categoryId).name) + ", " + shortDay(entry.day(book.zone), book.today).lowercaseWord(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            ) { Text(label) }
        }
    }
}
