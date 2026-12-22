package com.walsoup.gemwallet.ui.assistant

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.domain.Draft
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.components.Stone
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.TipIconButton
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.components.rowColors
import com.walsoup.gemwallet.ui.components.shortDay
import com.walsoup.gemwallet.ui.entry.CategoryPick
import com.walsoup.gemwallet.ui.plan.FormSheet
import com.walsoup.gemwallet.ui.plan.lowercaseWord
import com.walsoup.gemwallet.ui.theme.tabular

/** Callbacks grouped so the screen can be drawn in tests without a view model. */
class AssistantActions(
    val send: (String) -> Unit = {}, val stop: () -> Unit = {}, val clear: () -> Unit = {},
    val confirm: (Message.Proposal) -> Unit = {}, val undo: (Message.Proposal) -> Unit = {}, 
    val edit: (Message.Proposal, Int, (Draft) -> Draft) -> Unit = { _, _, _ -> },
    val record: () -> Unit = {}, val finishRecording: () -> Unit = {}, val cancelRecording: () -> Unit = {},
    val apply: (Message.Change) -> Unit = {}, val reject: (Message.Change) -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(
    book: Book, messages: List<Message>, reach: String?, actions: AssistantActions, modifier: Modifier = Modifier, bottomSpace: Dp = 104.dp,
    seconds: Int? = null, canHear: Boolean = true,
) {
    val draft = rememberTextFieldState()
    val list = rememberLazyListState()
    val busy = (messages.lastOrNull() as? Message.Reply)?.busy == true
    val typing = WindowInsets.isImeVisible
    var recategorise by rememberSaveable { mutableStateOf<Pair<Long, Int>?>(null) }
    LaunchedEffect(messages.size, (messages.lastOrNull() as? Message.Reply)?.text?.length, typing) {
        if (messages.isNotEmpty()) list.animateScrollToItem(messages.lastIndex, Int.MAX_VALUE / 2)
    }

    Box(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().imePadding()) {
            if (messages.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Assistant", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
                TipIconButton(R.drawable.ic_restart_alt, "Start over", actions.clear)
            }
            if (messages.isEmpty()) Welcome(book, reach, Modifier.weight(1f)) { draft.setTextAndPlaceCursorAtEnd(it) }
            else LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(messages, key = { it.id }) { message ->
                    val slot = Modifier.animateItem()
                    when (message) {
                        is Message.Mine -> Bubble(message.text, slot)
                        is Message.Reply -> Answer(message, slot)
                        is Message.Proposal -> Proposal(message, book, actions, slot) { recategorise = message.id to it }
                        is Message.Change -> Change(message, actions, slot)
                    }
                }
            }
            Composer(draft, busy, typing, bottomSpace, actions, reach != null, canHear, seconds)
        }
    }

    recategorise?.let { (id, index) ->
        val proposal = messages.firstOrNull { it.id == id } as? Message.Proposal
        val current = proposal?.drafts?.getOrNull(index)
        if (proposal != null && current != null) FormSheet("Category", { recategorise = null }) { close ->
            FlowRow {
                book.categoriesFor(current.type).forEach { category ->
                    CategoryPick(category, category.id == current.categoryId, 60.dp) {
                        actions.edit(proposal, index) { it.copy(categoryId = category.id) }
                        close()
                    }
                }
            }
        }
    }
}

@Composable
private fun Composer(
    draft: TextFieldState, busy: Boolean, typing: Boolean, bottomSpace: Dp, actions: AssistantActions, on: Boolean, canHear: Boolean, seconds: Int?,
) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) actions.record() }
    val send = {
        if (busy) actions.stop()
        else if (on && draft.text.isNotBlank()) { actions.send(draft.text.toString()); draft.clearText() }
    }
    val empty by remember(draft) { derivedStateOf { draft.text.isBlank() } }
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (typing) 8.dp else bottomSpace),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom,
    ) {
        if (seconds != null) {
            TipIconButton(R.drawable.ic_close, "Cancel recording", actions.cancelRecording)
            Box(Modifier.weight(1f).height(56.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    "Recording %d:%02d of 1:30".format(seconds / 60, seconds % 60), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMediumEmphasized.tabular, color = MaterialTheme.colorScheme.primary,
                )
            }
            FilledIconButton(actions.finishRecording, IconButtonDefaults.shapes(), Modifier.size(56.dp)) { Sym(R.drawable.ic_send, "Send recording") }
        } else {
            TextField(
                draft, Modifier.weight(1f), enabled = on, placeholder = { Text(if (on) "Message Gem" else "The assistant is off", maxLines = 1) },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4), shape = RoundedCornerShape(28.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                onKeyboardAction = { send() },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
            )
            val mic = canHear && !busy && empty
            val tap = {
                if (!mic) send()
                else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) actions.record()
                else ask.launch(Manifest.permission.RECORD_AUDIO)
            }
            FilledIconButton(tap, IconButtonDefaults.shapes(), Modifier.size(56.dp), enabled = busy || (on && (mic || !empty))) {
                Sym(if (busy) R.drawable.ic_stop else if (mic) R.drawable.ic_mic else R.drawable.ic_send, if (busy) "Stop" else if (mic) "Record" else "Send")
            }
        }
    }
}

private val examples = listOf("I spent 18 on coffee", "How am I doing this month?", "Where can I cut back?", "Limit food to 1500", "Help me save for a laptop")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Welcome(book: Book, reach: String?, modifier: Modifier, onPick: (String) -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
        Text("Tell me about your day", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmallEmphasized)
        Text(
            if (reach == null) "The assistant is off. Turn on online answers in Settings."
            else "Type or talk: I'll write down what you spent, answer questions and help you plan. What you say goes to $reach, with your totals, limits, goals and latest 120 entries.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            examples.forEach { OutlinedButton({ onPick(it) }, ButtonDefaults.shapes()) { Text(it) } }
        }
    }
}

@Composable
private fun Bubble(text: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
        Surface(shape = RoundedCornerShape(24.dp, 24.dp, 6.dp, 24.dp), color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Text(text, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Answer(message: Message.Reply, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(end = 32.dp).semantics { if (!message.busy) liveRegion = LiveRegionMode.Polite }) {
        Surface(
            shape = RoundedCornerShape(24.dp, 24.dp, 24.dp, 6.dp),
            color = if (message.problem) c.errorContainer else c.surfaceContainerHigh, contentColor = if (message.problem) c.onErrorContainer else c.onSurface,
        ) {
            if (message.text.isEmpty()) LoadingIndicator(Modifier.padding(10.dp).size(40.dp).semantics { contentDescription = "Thinking" })
            else SelectionContainer { Text(message.text, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
        }
        if (message.source != null && !message.problem) Text(message.source, Modifier.padding(start = 8.dp, top = 4.dp), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
    }
}

@Composable
private fun Proposal(message: Message.Proposal, book: Book, actions: AssistantActions, modifier: Modifier, onRecategorise: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val saved = message.savedIds != null
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        message.drafts.forEachIndexed { i, draft ->
            val category = book.category(draft.categoryId)
            val income = draft.type == INCOME
            SegmentedListItem(
                onClick = { onRecategorise(i) }, enabled = !message.dismissed, shapes = ListItemDefaults.segmentedShapes(i, message.drafts.size),
                colors = rowColors(),
                verticalAlignment = Alignment.CenterVertically,
                leadingContent = { Stone(category, 44.dp) },
                supportingContent = { Text(if (draft.note == null) shortDay(draft.date, book.today) else category.name + ", " + shortDay(draft.date, book.today).lowercaseWord(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = {
                    Text(money(if (income) draft.cents else -draft.cents, signed = true), style = MaterialTheme.typography.titleMediumEmphasized.tabular, color = if (income) c.tertiary else c.onSurface)
                },
            ) { Text(draft.note ?: category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                saved -> {
                    Sym(R.drawable.ic_check, null, Modifier.padding(start = 8.dp), size = 20.dp, tint = c.tertiary)
                    Text("Added", style = MaterialTheme.typography.labelLargeEmphasized, color = c.tertiary)
                    TextButton({ actions.undo(message) }, ButtonDefaults.shapes()) { Text("Undo") }
                }
                else -> {
                    Text("Removed", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                    TextButton({ actions.confirm(message) }, ButtonDefaults.shapes()) { Text("Add back") }
                }
            }
        }
    }
}

@Composable
private fun Change(message: Message.Change, actions: AssistantActions, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = c.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message.title, style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    message.done -> Text("Done", style = MaterialTheme.typography.labelLargeEmphasized, color = c.tertiary)
                    message.dismissed -> Text("Left as it was", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                    else -> {
                        Button({ actions.apply(message) }, ButtonDefaults.shapes()) { Text("Apply") }
                        TextButton({ actions.reject(message) }, ButtonDefaults.shapes()) { Text("No") }
                    }
                }
            }
        }
    }
}
