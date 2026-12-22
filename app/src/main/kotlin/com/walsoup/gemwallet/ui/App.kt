package com.walsoup.gemwallet.ui

import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FadeThroughNavigationTransitions
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.HorizontalSharedAxisNavigationTransitions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.AiMode
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.ui.assistant.AssistantActions
import com.walsoup.gemwallet.ui.assistant.AssistantScreen
import com.walsoup.gemwallet.ui.assistant.AssistantViewModel
import com.walsoup.gemwallet.ui.assistant.assistantReach
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.TipIconButton
import com.walsoup.gemwallet.ui.entry.EntrySheet
import com.walsoup.gemwallet.ui.home.HomeScreen
import com.walsoup.gemwallet.ui.insights.InsightsScreen
import com.walsoup.gemwallet.ui.lock.Biometrics
import com.walsoup.gemwallet.ui.lock.LockScreen
import com.walsoup.gemwallet.ui.lock.PinSetup
import com.walsoup.gemwallet.ui.onboarding.Onboarding
import com.walsoup.gemwallet.ui.plan.PlanScreen
import com.walsoup.gemwallet.ui.settings.CategoriesPage
import com.walsoup.gemwallet.ui.settings.CurrencyPage
import com.walsoup.gemwallet.ui.settings.LicencesPage
import com.walsoup.gemwallet.ui.settings.SettingsLinks
import com.walsoup.gemwallet.ui.settings.SettingsScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
sealed interface Route : NavKey {
    @Serializable data object Home : Route
    @Serializable data object Insights : Route
    @Serializable data object Plan : Route
    @Serializable data object Assistant : Route
    @Serializable data object Settings : Route
    @Serializable data object Currency : Route
    @Serializable data object Categories : Route
    @Serializable data object Pin : Route
    @Serializable data object Licences : Route
}

enum class Tab(val route: Route, val label: String, @DrawableRes val icon: Int, @DrawableRes val filled: Int) {
    Home(Route.Home, "Home", R.drawable.ic_home, R.drawable.ic_home_filled),
    Insights(Route.Insights, "Insights", R.drawable.ic_donut_small, R.drawable.ic_donut_small_filled),
    Plan(Route.Plan, "Plan", R.drawable.ic_flag, R.drawable.ic_flag_filled),
    Assistant(Route.Assistant, "Ask", R.drawable.ic_forum, R.drawable.ic_forum_filled),
}

@Composable
fun App(vm: GemViewModel) {
    val phase by vm.phase.collectAsStateWithLifecycle()
    val book by vm.book.collectAsStateWithLifecycle()
    // Leaving the shell for the lock screen closes its sheets, but keeps where you were.
    val saved = rememberSaveableStateHolder()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(phase, label = "phase", transitionSpec = { FadeThroughNavigationTransitions.transform() }) { at ->
            val current = book
            if (current != null) when (at) {
                Phase.Loading -> Box(Modifier.fillMaxSize())
                Phase.Onboarding -> Onboarding(current.prefs.currency, vm::finishOnboarding)
                Phase.Locked -> LockScreen(vm.secrets::checkPin, vm.secrets::waitMillis, current.prefs.fingerprint, vm::unlock)
                Phase.Open -> saved.SaveableStateProvider("shell") { Shell(vm, current) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Shell(vm: GemViewModel, book: Book) {
    val stack = rememberNavBackStack(Route.Home)
    val here = stack.lastOrNull()
    val tab = Tab.entries.firstOrNull { it.route == here }
    val wide = LocalWindowInfo.current.containerDpSize.width >= 600.dp
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbars = remember { SnackbarHostState() }
    // "new:<type>" or "edit:<id>"
    // Held as state objects and read only by the hosts below, so they don't recompose the pages.
    val sheet = rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val toolbarOpen = rememberSaveable { mutableStateOf(true) }
    val request by vm.addRequest.collectAsStateWithLifecycle()

    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun go(route: Route) { if (stack.lastOrNull() != route) stack.add(route) }
    fun switchTo(route: Route) {
        toolbarOpen.value = true
        if (stack.lastOrNull() == route) return
        if (route != Route.Home) stack.add(route)
        while (stack.size > (if (route == Route.Home) 1 else 2)) stack.removeAt(1)
    }

    LaunchedEffect(request) { request?.let { sheet.value = "new:$it"; vm.requestAdd(null) } }
    LaunchedEffect(Unit) {
        vm.notices.collect { notice ->
            launch {
                snackbars.currentSnackbarData?.dismiss()
                val result = snackbars.showSnackbar(notice.text, notice.undo?.let { "Undo" }, duration = if (notice.undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) notice.undo?.invoke()
            }
        }
    }

    val share: () -> Unit = {
        scope.launch {
            val csv = vm.csv() ?: return@launch
            val file = withContext(Dispatchers.IO) {
                File(context.cacheDir, "exports").apply { mkdirs() }.resolve("gem-${book.today}.csv").apply { writeText("\uFEFF" + csv) }
            }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".provider", file)
            val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Export entries"))
        }
    }

    val pages = @Composable { modifier: Modifier ->
        val inner = subPage()
        val bottom = if (wide) 24.dp else 104.dp
        NavDisplay(
            backStack = stack, modifier = modifier, onBack = back,
            transitionSpec = { FadeThroughNavigationTransitions.transform() },
            popTransitionSpec = { FadeThroughNavigationTransitions.transform() },
            predictivePopTransitionSpec = { FadeThroughNavigationTransitions.transform() },
            entryProvider = entryProvider {
                entry<Route.Home> {
                    HomeScreen(
                        book, vm, { sheet.value = "edit:" + it.id }, { sheet.value = "new:$it" }, { go(Route.Settings) },
                        twoPane = LocalWindowInfo.current.containerDpSize.width >= 840.dp, bottomSpace = if (wide) 24 else 104, filter = filter, onFilter = { filter = it },
                    )
                }
                entry<Route.Insights> { InsightsScreen(book, { filter = it.id; switchTo(Route.Home) }, { sheet.value = "edit:" + it.id }, bottomSpace = bottom) }
                entry<Route.Plan> { PlanScreen(book, vm, bottomSpace = bottom) }
                entry<Route.Assistant> {
                    val chat: AssistantViewModel = viewModel(context as androidx.activity.ComponentActivity)
                    val messages by chat.messages.collectAsStateWithLifecycle()
                    val hasKey by vm.secrets.hasApiKey.collectAsStateWithLifecycle()
                    val actions = remember(chat, book) {
                        AssistantActions(
                            { chat.send(it, book) }, chat::stop, chat::clear, { chat.confirm(it, book) }, chat::undo,
                            { proposal, index, change -> chat.edit(proposal, index, book, change) },
                            { chat.record(book) }, chat::finishRecording, chat::cancelRecording, chat::apply, chat::dismiss,
                        )
                    }
                    val seconds by chat.seconds.collectAsStateWithLifecycle()
                    // Leaving the page or the app turns the microphone off.
                    LifecycleStartEffect(chat) { onStopOrDispose { chat.cancelRecording() } }
                    AssistantScreen(
                        book, messages, assistantReach(book.prefs, hasKey), actions,
                        bottomSpace = if (wide) 16.dp else 96.dp,
                        seconds = seconds, canHear = book.prefs.aiMode != AiMode.Own || book.prefs.aiProvider.hears,
                    )
                }
                entry<Route.Settings>(metadata = inner) {
                    val hasPin by vm.secrets.hasPin.collectAsStateWithLifecycle()
                    val hasKey by vm.secrets.hasApiKey.collectAsStateWithLifecycle()
                    SettingsScreen(
                        book, vm,
                        SettingsLinks(
                            back, { go(Route.Currency) }, { go(Route.Categories) }, { go(Route.Licences) }, { go(Route.Pin) }, vm::removePin, vm::setApiKey, share,
                            { filter = null; vm.eraseAll() },
                        ),
                        hasPin, remember { Biometrics.available(context) }, hasKey,
                    )
                }
                entry<Route.Currency>(metadata = inner) { CurrencyPage(book, vm, back) }
                entry<Route.Categories>(metadata = inner) { CategoriesPage(book, vm, back) }
                entry<Route.Licences>(metadata = inner) { LicencesPage(back) }
                entry<Route.Pin>(metadata = inner) {
                    PinSetup({ vm.setPin(it); back() }) { TipIconButton(R.drawable.ic_close, "Cancel", back) }
                }
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        if (wide) Row {
            AnimatedVisibility(tab != null, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                WideNavigationRail(header = { AddFab(Modifier.padding(horizontal = 20.dp)) { sheet.value = "new:$EXPENSE" } }) {
                    Tab.entries.forEach {
                        WideNavigationRailItem(it == tab, { switchTo(it.route) }, { Sym(if (it == tab) it.filled else it.icon, null) }, { Text(it.label) }, railExpanded = false)
                    }
                }
            }
            pages(Modifier.weight(1f))
        } else {
            ScrollHost(toolbarOpen) { pages(Modifier) }
            ToolbarHost(tab, toolbarOpen, { switchTo(it.route) }, { sheet.value = "new:$EXPENSE" })
        }
        SnackbarPlace(snackbars, lifted = tab != null && !wide)
    }

    SheetHost(vm, book, sheet)
}

/** Hides the toolbar on the way down the page and brings it back on the way up. */
@Composable
private fun ScrollHost(open: MutableState<Boolean>, content: @Composable () -> Unit) {
    Box(Modifier.floatingToolbarVerticalNestedScroll(open.value, { open.value = true }, { open.value = false })) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.ToolbarHost(tab: Tab?, open: MutableState<Boolean>, onTab: (Tab) -> Unit, onAdd: () -> Unit) {
    val slide = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    AnimatedVisibility(
        tab != null && !WindowInsets.isImeVisible, Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(slide) { it } + fadeIn(), exit = slideOutVertically(slide) { it } + fadeOut(),
    ) { Toolbar(tab, open.value, onTab, onAdd, Modifier.navigationBarsPadding().padding(bottom = 16.dp)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.SnackbarPlace(state: SnackbarHostState, lifted: Boolean) {
    SnackbarHost(
        state, Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding()
            .padding(bottom = if (lifted && !WindowInsets.isImeVisible) 88.dp else 8.dp).widthIn(max = 560.dp)
    )
}

@Composable
private fun SheetHost(vm: GemViewModel, book: Book, sheet: MutableState<String?>) {
    val request = sheet.value ?: return
    val (kind, value) = request.split(":", limit = 2)
    val entry = if (kind == "edit") book.entries.firstOrNull { it.id == value } else null
    if (kind == "new" || entry != null) androidx.compose.runtime.key(request) {
        EntrySheet(book, entry, if (kind == "new") value else entry!!.type, { vm.save(it) }, { vm.delete(it) }) { sheet.value = null }
    }
}

/** Pages under Settings slide sideways; tabs fade through. */
private fun subPage(): Map<String, Any> =
    NavDisplay.transitionSpec { HorizontalSharedAxisNavigationTransitions.forwardTransform() } +
        NavDisplay.popTransitionSpec { HorizontalSharedAxisNavigationTransitions.backwardTransform() } +
        NavDisplay.predictivePopTransitionSpec { HorizontalSharedAxisNavigationTransitions.backwardTransform() }

@Composable
fun Toolbar(tab: Tab?, expanded: Boolean, onTab: (Tab) -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    HorizontalFloatingToolbar(
        expanded = expanded, modifier = modifier,
        floatingActionButton = { AddFab(onClick = onAdd) },
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) { Tab.entries.forEach { TabItem(it, it == tab) { onTab(it) } } }
}

@Composable
private fun AddFab(modifier: Modifier = Modifier, onClick: () -> Unit) = FloatingActionButton(
    onClick, modifier, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
) { Sym(R.drawable.ic_add, "Add an entry", size = 28.dp) }

/** The current tab spells out its name; the rest are icons with tooltips. */
@Composable
private fun TabItem(tab: Tab, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val container by animateColorAsState(if (selected) c.tertiary else Color.Transparent, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "tab")
    val content by animateColorAsState(if (selected) c.onTertiary else c.onSurfaceVariant, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "tab")
    // One tween for every tab: what one pill gains the other loses, so the bar never changes width.
    val open by animateFloatAsState(if (selected) 1f else 0f, tween(250), label = "tab")
    val label = 76.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    TooltipBox(TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above), { PlainTooltip { Text(tab.label) } }, rememberTooltipState()) {
        Row(
            Modifier.height(48.dp).width(48.dp + label * open).clip(CircleShape).background(container).selectable(selected, role = Role.Tab, onClick = onClick)
                .semantics { contentDescription = tab.label },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Sym(if (selected) tab.filled else tab.icon, null, tint = content)
            if (open > 0f) Text(
                tab.label, Modifier.padding(start = 8.dp).graphicsLayer { alpha = open }, color = content,
                style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1, softWrap = false,
            )
        }
    }
}
