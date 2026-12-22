package com.walsoup.gemwallet.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.ui.theme.LocalMoney
import com.walsoup.gemwallet.ui.theme.tabular
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

const val HIDDEN = "•••"

/** An amount as plain text, in the ledger's currency. */
@Composable
fun money(cents: Long, signed: Boolean = false): String {
    val style = LocalMoney.current
    return if (style.hidden) HIDDEN else Money.format(cents, style.currency, signed)
}

/** A big amount: whole units at full size, symbol and decimals smaller. Digits roll when it changes. */
@Composable
fun BigAmount(cents: Long, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, animate: Boolean = true) {
    val money = LocalMoney.current
    val parts = Money.parts(cents, money.currency)
    val spoken = if (money.hidden) "Hidden" else parts.toString()
    val number = style.tabular
    val small = number.copy(fontSize = number.fontSize * .5f, lineHeight = number.lineHeight)
    Row(modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.Bottom) {
        val aside = @Composable { text: String -> if (text.isNotEmpty()) Text(text, Modifier.alignByBaseline(), style = small, color = color, maxLines = 1) }
        aside(parts.before)
        if (money.hidden) {
            Text(HIDDEN, Modifier.alignByBaseline(), style = number, color = color, maxLines = 1)
        } else {
            parts.whole.forEachIndexed { i, c ->
                val place = parts.whole.length - i
                androidx.compose.runtime.key(place) {
                    if (animate && c.isDigit()) RollingDigit(c, number, color, Modifier.alignByBaseline())
                    else Text(c.toString(), Modifier.alignByBaseline(), style = number, color = color)
                }
            }
            aside(parts.fraction)
        }
        aside(parts.after)
    }
}

@Composable
private fun RollingDigit(digit: Char, style: TextStyle, color: Color, modifier: Modifier) {
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    AnimatedContent(
        digit, modifier, label = "digit",
        transitionSpec = {
            val up = if (targetState > initialState) 1 else -1
            (slideInVertically(spatial) { it / 2 * up } + fadeIn(effects) togetherWith
                slideOutVertically(spatial) { -it / 2 * up } + fadeOut(effects)).using(SizeTransform(clip = false))
        },
    ) { Text(it.toString(), style = style, color = color) }
}

/** The same small-symbol treatment on one text line, for places that don't animate. */
@Composable
fun amountText(cents: Long) = buildAnnotatedString {
    val money = LocalMoney.current
    if (money.hidden) { append(HIDDEN); return@buildAnnotatedString }
    val p = Money.parts(cents, money.currency)
    withStyle(SpanStyle(fontSize = .6.em)) { append(p.before) }
    append(p.whole)
    withStyle(SpanStyle(fontSize = .6.em)) { append((if (cents % 100 == 0L) "" else p.fraction) + p.after) }
}

/** Fill for grouped rows, one step up from the page behind them. */
@Composable
fun rowColors(): ListItemColors = MaterialTheme.colorScheme.run {
    ListItemDefaults.segmentedColors(
        containerColor = surfaceContainer, disabledContainerColor = surfaceContainer,
        disabledContentColor = onSurface, disabledSupportingContentColor = onSurfaceVariant,
    )
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLargeEmphasized)
        trailing()
    }
}

@Composable
fun TipIconButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TooltipBox(
        TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState(), modifier = modifier,
    ) {
        IconButton(onClick, IconButtonDefaults.shapes(), enabled = enabled) { Sym(icon, label) }
    }
}

/** A row of connected toggle buttons where exactly one is on. */
@Composable
fun <T> Choice(
    options: List<T>, selected: T, onSelect: (T) -> Unit, label: (T) -> String, modifier: Modifier = Modifier,
    icon: (T) -> Int? = { null },
    colors: @Composable (T) -> ToggleButtonColors = { ToggleButtonDefaults.colors() },
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                icon = icon(option)?.let { { Sym(it, null, size = 18.dp) } },
                colors = colors(option),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** The one main action of a sheet or page. */
@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = ButtonDefaults.MediumContainerHeight) {
    Button(
        onClick, ButtonDefaults.shapesFor(height), modifier.heightIn(min = height), enabled = enabled,
        contentPadding = ButtonDefaults.contentPaddingFor(height),
    ) { Text(text, style = ButtonDefaults.textStyleFor(height)) }
}

@Composable
fun MoneyField(state: TextFieldState, label: String, modifier: Modifier = Modifier, supporting: String? = null) {
    OutlinedTextField(
        state, modifier.fillMaxWidth(), label = { Text(label) },
        suffix = { Text(LocalMoney.current.currency) },
        supportingText = supporting?.let { { Text(it) } },
        inputTransformation = DecimalOnly,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = MaterialTheme.shapes.large,
    )
}

val TextFieldState.cents: Long? get() = Money.parse(text.toString())

private object DecimalOnly : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val s = asCharSequence()
        if (s.length > 14 || s.any { !it.isDigit() && it != '.' && it != ',' && it != ' ' }) revertAllChanges()
    }
}

/** Cents as someone would type them, for prefilled fields. */
fun Long.editable(): String =
    java.math.BigDecimal.valueOf(this, 2).let { if (this % 100 == 0L) it.toBigInteger().toString() else it.toPlainString() }

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                { onConfirm(); onDismiss() }, ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onDismiss, ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

@Composable
fun PickDate(initial: LocalDate, range: ClosedRange<LocalDate>, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = range.start.year..range.endInclusive.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcDate(utcTimeMillis) in range
            override fun isSelectableYear(year: Int) = year in range.start.year..range.endInclusive.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({ state.selectedDateMillis?.let { onPick(utcDate(it)) }; onDismiss() }, ButtonDefaults.shapes()) { Text("OK") }
        },
        dismissButton = { TextButton(onDismiss, ButtonDefaults.shapes()) { Text("Cancel") } },
    ) { DatePicker(state) }
}

private fun utcDate(millis: Long) = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()

@Composable
fun EmptyNote(title: String, text: String, modifier: Modifier = Modifier, art: @Composable () -> Unit = { Mark(96.dp) }, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        art()
        Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
        Text(text, Modifier.widthIn(max = 360.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action()
    }
}

private val sameYear = DateTimeFormatter.ofPattern("EEEE, d MMMM")
private val otherYear = DateTimeFormatter.ofPattern("d MMMM yyyy")
private val shortSameYear = DateTimeFormatter.ofPattern("d MMM")
private val shortOtherYear = DateTimeFormatter.ofPattern("d MMM yyyy")

fun dayName(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    today.plusDays(1) -> "Tomorrow"
    else -> (if (date.year == today.year) sameYear else otherYear).format(date)
}

fun shortDay(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    today.plusDays(1) -> "Tomorrow"
    else -> (if (date.year == today.year) shortSameYear else shortOtherYear).format(date)
}
