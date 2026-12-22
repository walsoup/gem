package com.walsoup.gemwallet.ui.insights

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.domain.MonthReport
import com.walsoup.gemwallet.domain.MonthTotals
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.theme.LocalMoney
import com.walsoup.gemwallet.ui.theme.flow
import com.walsoup.gemwallet.ui.theme.tabular
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

internal fun YearMonth.name(): String = month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
internal fun YearMonth.shortName(): String = month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault())

/** The next round number up, chosen so that half of it is round too. */
internal fun niceCeiling(value: Long): Long {
    if (value <= 0) return 100
    val power = 10.0.pow(kotlin.math.floor(log10(value.toDouble())))
    val step = listOf(1.0, 1.6, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0).first { value <= it * power + .5 }
    return ceil(step * power).toLong()
}

@Composable
fun LegendKey(color: Color, text: String, dashed: Boolean = false, line: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(if (line) 18.dp else 12.dp, 12.dp)) {
            if (line) drawLine(
                color, Offset(1.dp.toPx(), center.y), Offset(size.width - 1.dp.toPx(), center.y), 3.dp.toPx(), StrokeCap.Round,
                if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())) else null,
            ) else drawRoundRect(color, cornerRadius = CornerRadius(4.dp.toPx()))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium.tabular, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Room for the amounts left of the plot. */
private val GUTTER = 38.dp

/** Spending so far, day by day, over last month's dashed line. Drag across it to read any day. */
@Composable
fun RunningChart(report: MonthReport, modifier: Modifier = Modifier) {
    var day by remember(report.month) { mutableStateOf<Int?>(null) }
    val days = report.month.lengthOfMonth()
    val before = report.month.minusMonths(1)
    val top = niceCeiling(maxOf(report.running.maxOrNull() ?: 0, report.previousRunning.maxOrNull() ?: 0))
    val flow = MaterialTheme.flow
    val c = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelMedium.tabular
    val measurer = rememberTextMeasurer()
    val hidden = LocalMoney.current.hidden
    val reveal = remember(report.month) { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(report.month) { reveal.animateTo(1f, spec) }

    val shownDay = day
    val summary = "${report.month.name()}: ${money(report.outCents)} by day ${report.throughDay}. ${before.name()}: ${money(report.previousOutCents)}"

    Column(modifier) {
        val nowAt = report.running.getOrNull((shownDay ?: report.throughDay) - 1)
        val thenAt = report.previousRunning.getOrNull((shownDay ?: report.throughDay).coerceAtMost(before.lengthOfMonth()) - 1) ?: 0
        Text(
            "By the ${ordinal(shownDay ?: report.throughDay)}", style = MaterialTheme.typography.labelLargeEmphasized, color = c.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendKey(flow.out, "${report.month.shortName()} ${nowAt?.let { money(it) } ?: "–"}", line = true)
            LegendKey(c.outline, "${before.shortName()} ${money(thenAt)}", dashed = true, line = true)
        }
        Spacer(
            Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = summary }
                .pointerInput(days, hidden) {
                    val left = if (hidden) 0f else GUTTER.toPx()
                    fun at(x: Float) = ((x - left) / (size.width - left) * (days - 1)).roundToInt().coerceIn(0, days - 1) + 1
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume(); day = at(change.position.x) }
                        if (drag != null) horizontalDrag(drag.id) { it.consume(); day = at(it.position.x) }
                        day = null
                    }
                }
                // Labels and paths are built once per size; reveal and drag only redraw.
                .drawWithCache {
                    val axis = 22.dp.toPx()
                    val h = size.height - axis
                    val left = if (hidden) 0f else GUTTER.toPx()
                    fun px(i: Int) = left + (size.width - left) * i / (days - 1)
                    fun py(v: Long) = h - h * (v.toFloat() / top) * .94f
                    val levels = listOf(0L, top / 2, top)
                    val amounts = if (hidden) emptyList() else levels.map { measurer.measure(Money.short(it), label.copy(color = c.onSurfaceVariant)) }
                    val dates = listOf(1, 10, 20, days).map { it to measurer.measure(it.toString(), label.copy(color = c.onSurfaceVariant)) }
                    fun path(values: List<Long>) = Path().apply {
                        values.forEachIndexed { i, v -> if (i == 0) moveTo(px(0), py(v)) else lineTo(px(i), py(v)) }
                    }
                    val previous = path(report.previousRunning.take(days))
                    val running = path(report.running)
                    val dashed = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx())))
                    val solid = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    onDrawBehind {
                        levels.forEachIndexed { i, v ->
                            drawLine(c.outlineVariant, Offset(left, py(v)), Offset(size.width, py(v)), 1.dp.toPx())
                            amounts.getOrNull(i)?.let { drawText(it, topLeft = Offset(0f, py(v) - it.size.height / 2f)) }
                        }
                        dates.forEach { (d, t) ->
                            drawText(t, topLeft = Offset((px(d - 1) - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), h + 6.dp.toPx()))
                        }
                        val shown = day
                        clipRect(right = size.width * reveal.value + 8.dp.toPx(), top = -8.dp.toPx()) {
                            drawPath(previous, c.outline, style = dashed)
                            drawPath(running, flow.out, style = solid)
                            if (shown == null) report.running.lastOrNull()?.let { dot(Offset(px(report.running.lastIndex), py(it)), flow.out, c.surfaceContainer) }
                        }
                        if (shown != null) {
                            val x = px(shown - 1)
                            drawLine(c.onSurfaceVariant, Offset(x, 0f), Offset(x, h), 1.dp.toPx())
                            dot(Offset(x, py(report.previousRunning.getOrNull(shown.coerceAtMost(before.lengthOfMonth()) - 1) ?: 0)), c.outline, c.surfaceContainer)
                            report.running.getOrNull(shown - 1)?.let { dot(Offset(x, py(it)), flow.out, c.surfaceContainer) }
                        }
                    }
                }
        )
    }
}

private fun DrawScope.dot(at: Offset, color: Color, ring: Color) {
    drawCircle(ring, 7.dp.toPx(), at)
    drawCircle(color, 5.dp.toPx(), at)
}

private fun ordinal(day: Int) = "$day" + when {
    day in 11..13 -> "th"
    day % 10 == 1 -> "st"
    day % 10 == 2 -> "nd"
    day % 10 == 3 -> "rd"
    else -> "th"
}

/** In and out side by side for each month. Tapping one moves the whole page to it. */
@Composable
fun FlowChart(history: List<MonthTotals>, selected: YearMonth, onSelect: (YearMonth) -> Unit, modifier: Modifier = Modifier) {
    val top = history.maxOf { maxOf(it.inCents, it.outCents) }.coerceAtLeast(1)
    val flow = MaterialTheme.flow
    val c = MaterialTheme.colorScheme
    val current = history.first { it.month == selected }
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendKey(flow.received, "In ${money(current.inCents)}")
            LegendKey(flow.out, "Out ${money(current.outCents)}")
        }
        Row(Modifier.fillMaxWidth().height(188.dp).padding(top = 12.dp)) {
            history.forEach { m ->
                val on = m.month == selected
                val description = "${m.month.name()}: ${money(m.inCents)} in, ${money(m.outCents)} out"
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                        .selectable(on, role = Role.Tab) { onSelect(m.month) }
                        .semantics(mergeDescendants = true) { contentDescription = description }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Canvas(Modifier.fillMaxSize()) {
                            val bar = 14.dp.toPx().coerceAtMost(size.width * .32f)
                            val gap = 2.dp.toPx()
                            fun draw(v: Long, left: Float, color: Color) {
                                if (v <= 0) return
                                val height = (size.height * v / top).coerceAtLeast(3.dp.toPx())
                                val r = CornerRadius(minOf(4.dp.toPx(), height))
                                drawPath(Path().apply {
                                    addRoundRect(RoundRect(Rect(left, size.height - height, left + bar, size.height), topLeft = r, topRight = r))
                                }, color)
                            }
                            draw(m.inCents, center.x - gap / 2 - bar, flow.received)
                            draw(m.outCents, center.x + gap / 2, flow.out)
                            drawLine(c.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                        }
                    }
                    Text(
                        m.month.shortName(), Modifier.padding(top = 6.dp), textAlign = TextAlign.Center, maxLines = 1,
                        style = if (on) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                        color = if (on) c.onSurface else c.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
