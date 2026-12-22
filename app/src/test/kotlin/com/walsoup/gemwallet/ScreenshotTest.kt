package com.walsoup.gemwallet

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.Entry
import com.walsoup.gemwallet.data.Goal
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.data.PinResult
import com.walsoup.gemwallet.data.Prefs
import com.walsoup.gemwallet.data.Repeat
import com.walsoup.gemwallet.data.ThemeMode
import com.walsoup.gemwallet.data.defaultCategories
import com.walsoup.gemwallet.domain.Draft
import com.walsoup.gemwallet.ui.Actions
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.Tab
import com.walsoup.gemwallet.ui.Toolbar
import com.walsoup.gemwallet.ui.assistant.AssistantActions
import com.walsoup.gemwallet.ui.assistant.AssistantScreen
import com.walsoup.gemwallet.ui.assistant.Message
import com.walsoup.gemwallet.ui.entry.EntryEditor
import com.walsoup.gemwallet.ui.home.HomeScreen
import com.walsoup.gemwallet.ui.insights.InsightsScreen
import com.walsoup.gemwallet.ui.lock.LockScreen
import com.walsoup.gemwallet.ui.onboarding.Onboarding
import com.walsoup.gemwallet.ui.plan.GoalSheet
import com.walsoup.gemwallet.ui.plan.LimitSheet
import com.walsoup.gemwallet.ui.plan.MoveMoneySheet
import com.walsoup.gemwallet.ui.plan.PlanScreen
import com.walsoup.gemwallet.ui.plan.RepeatSheet
import com.walsoup.gemwallet.ui.settings.CategoriesPage
import com.walsoup.gemwallet.ui.settings.CategorySheet
import com.walsoup.gemwallet.ui.settings.CurrencyPage
import com.walsoup.gemwallet.ui.settings.SettingsLinks
import com.walsoup.gemwallet.ui.settings.SettingsScreen
import com.walsoup.gemwallet.ui.theme.GemTheme
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A believable three months of someone's money, on a fixed date. */
object Sample {
    val zone: ZoneId = ZoneId.of("Africa/Casablanca")
    val today: LocalDate = LocalDate.of(2026, 12, 22)
    private fun at(date: LocalDate, hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private val entries = buildList {
        fun add(ago: Int, hour: Int, type: String, category: String, amount: Double, note: String?) =
            add(Entry("e$size", Math.round(amount * 100), type, at(today.minusDays(ago.toLong()), hour), category, note))
        add(0, 13, EXPENSE, "expense-food", 48.0, "Lunch at Amine")
        add(0, 9, EXPENSE, "expense-coffee", 18.0, null)
        add(1, 19, EXPENSE, "expense-shopping", 349.0, "Winter jacket")
        add(1, 8, EXPENSE, "expense-transit", 22.5, "Taxi")
        add(2, 18, INCOME, "income-side-hustle", 1200.0, "Logo for Yasmine")
        add(2, 12, EXPENSE, "expense-food", 312.4, "Groceries")
        for (month in 0..5) {
            val scale = listOf(1.0, 1.22, .9, 1.05, .8, .95)[month]
            fun day(d: Int) = java.time.temporal.ChronoUnit.DAYS.between(today.minusMonths(month.toLong()).withDayOfMonth(d), today).toInt()
            add(day(1), 8, INCOME, "income-paycheck", 9200.0, "Salary")
            add(day(2), 10, EXPENSE, "expense-bills", 2400.0, "Rent")
            add(day(4), 10, EXPENSE, "expense-subscriptions", 134.0, "Netflix and Spotify")
            add(day(5), 20, EXPENSE, "expense-entertainment", 260.0 * scale, "Padel with Omar")
            add(day(7), 13, EXPENSE, "expense-food", 640.0 * scale, "Groceries")
            add(day(9), 9, EXPENSE, "expense-transit", 180.0 * scale, "Train to Rabat")
            add(day(11), 16, EXPENSE, "expense-coffee", 96.0 * scale, "Coffee with friends")
            add(day(12), 16, EXPENSE, "expense-misc", 75.0 * scale, "Haircut")
            add(day(14), 13, EXPENSE, "expense-food", 410.0 * scale, "Dinner for Mama")
            add(day(17), 13, EXPENSE, "expense-shopping", 520.0 * scale, "Shoes")
        }
    }.sortedByDescending { it.timestamp }

    val categories = defaultCategories(0).map {
        when (it.id) { "expense-food" -> it.copy(limitCents = 180_000); "expense-shopping" -> it.copy(limitCents = 80_000); "expense-transit" -> it.copy(limitCents = 40_000); else -> it }
    }
    private fun prefs(theme: ThemeMode) = Prefs(true, "MAD", 350_000, theme)

    fun book(theme: ThemeMode) = Book(
        categories, entries,
        listOf(
            Goal("g1", "New laptop", 1_200_000, 460_000, at(today.plusMonths(7), 12)),
            Goal("g2", "Eid gifts", 150_000, 150_000, completed = true),
        ),
        listOf(
            Repeat("r1", "Rent", 240_000, EXPENSE, "expense-bills", "monthly", at(LocalDate.of(2027, 1, 2), 8), anchorDay = 2),
            Repeat("r2", "Salary", 920_000, INCOME, "income-paycheck", "monthly", at(LocalDate.of(2027, 1, 1), 8), anchorDay = 1),
            Repeat("r3", "Gym", 25_000, EXPENSE, "expense-entertainment", "monthly", at(LocalDate.of(2027, 1, 9), 8), enabled = false, anchorDay = 9),
        ),
        prefs(theme), today, zone,
    )

    fun empty(theme: ThemeMode) = Book(categories = defaultCategories(0), prefs = prefs(theme).copy(openingCents = 0), today = today, zone = zone)

    val chat = listOf(
        Message.Mine(0, "Lunch 45 and taxi 20"),
        Message.Proposal(1, listOf(Draft(4500, EXPENSE, "expense-food", "Lunch", today), Draft(2000, EXPENSE, "expense-transit", "Taxi", today)), listOf("a", "b")),
        Message.Mine(2, "How much did I spend on food last month?"),
        Message.Reply(3, "You spent MAD 1,281 on food last month, across 2 entries."),
        Message.Mine(4, "Coffee 18 yesterday"),
        Message.Proposal(5, listOf(Draft(1800, EXPENSE, "expense-coffee", null, today.minusDays(1)))),
    )
}

@OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rMA-w412dp-h915dp-420dpi")
class ScreenshotTest(private val theme: ThemeMode) {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val book = Sample.book(theme)
    private val none = object : Actions {}

    private fun shoot(name: String, prefs: Prefs = book.prefs, before: () -> Unit = {}, content: @Composable () -> Unit) {
        rule.setContent { GemTheme(prefs) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() } } }
        before()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screenshots/$name-${theme.name.lowercase()}.png")
    }

    private fun tab(name: String, tab: Tab, content: @Composable () -> Unit) = shoot(name) {
        Box(Modifier.fillMaxSize()) {
            content()
            Toolbar(tab, true, {}, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
        }
    }

    @Test fun home() = tab("home", Tab.Home) { HomeScreen(book, none, {}, {}, {}) }
    @Test fun homeFiltered() = tab("home-filtered", Tab.Home) { HomeScreen(book, none, {}, {}, {}, filter = "expense-food") }
    @Test fun homeEmpty() = tab("home-empty", Tab.Home) { HomeScreen(Sample.empty(theme), none, {}, {}, {}) }
    @Test fun insights() = tab("insights", Tab.Insights) { InsightsScreen(book, {}, {}) }
    @Test fun plan() = tab("plan", Tab.Plan) { PlanScreen(book, none) }
    @Test fun assistant() = tab("assistant", Tab.Assistant) { AssistantScreen(book, Sample.chat, null, AssistantActions()) }
    @Test fun assistantEmpty() = tab("assistant-empty", Tab.Assistant) { AssistantScreen(book, emptyList(), null, AssistantActions()) }

    @Test fun entry() = shoot("entry", before = {
        for (key in listOf("4", "8")) rule.onNodeWithText(key).performClick()
    }) { Box(contentAlignment = Alignment.BottomCenter) { EntryEditor(book, null, EXPENSE, {}, {}, Modifier.padding(top = 24.dp)) } }

    @Test fun entryEdit() = shoot("entry-edit") {
        Box(contentAlignment = Alignment.BottomCenter) { EntryEditor(book, book.entries.first { it.isIncome }, INCOME, {}, {}, Modifier.padding(top = 24.dp)) }
    }

    @Test fun lock() = shoot("lock", before = { repeat(3) { rule.onNodeWithText("5").performClick() } }) {
        LockScreen({ PinResult.Correct }, { 0 }, false, {})
    }

    @Test fun welcome() = shoot("welcome") { Onboarding("MAD", { _, _, _ -> }) }
    @Test fun welcomeCurrency() = shoot("welcome-currency") { Onboarding("MAD", { _, _, _ -> }, firstStep = 1) }
    @Test fun welcomeBalance() = shoot("welcome-balance") { Onboarding("MAD", { _, _, _ -> }, firstStep = 2) }
    @Test fun welcomePin() = shoot("welcome-pin") { Onboarding("MAD", { _, _, _ -> }, firstStep = 3) }

    @Test fun settings() = shoot("settings") { SettingsScreen(book, none, SettingsLinks(), hasPin = true, canScan = true, hasApiKey = false) }
    @Test fun sheetAi() = shootSheetAfter("sheet-ai", { rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Online answers")); rule.onNodeWithText("Online answers").performClick(); rule.onNodeWithText("My key").performClick() }) { SettingsScreen(book, none, SettingsLinks(), hasPin = false, canScan = false, hasApiKey = false) }
    @Test fun categories() = shoot("categories") { CategoriesPage(book, none) {} }
    @Test fun currency() = shoot("currency") { CurrencyPage(book, none) {} }

    private fun shootSheetAfter(name: String, act: () -> Unit, content: @Composable () -> Unit) {
        rule.setContent { GemTheme(book.prefs) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() } } }
        act()
        rule.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name-${theme.name.lowercase()}.png")
    }

    /** Sheets open in their own window, so these capture the whole screen. */
    private fun shootSheet(name: String, content: @Composable () -> Unit) {
        rule.setContent { GemTheme(book.prefs) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() } } }
        rule.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name-${theme.name.lowercase()}.png")
    }

    @Test fun sheetLimit() = shootSheet("sheet-limit") { LimitSheet(book, null, {}, {}) }
    @Test fun sheetGoal() = shootSheet("sheet-goal") { GoalSheet(book, book.goals.first(), {}, {}, {}) }
    @Test fun sheetMove() = shootSheet("sheet-move") { MoveMoneySheet(book, book.goals.first(), {}, {}) }
    @Test fun sheetRepeat() = shootSheet("sheet-repeat") { RepeatSheet(book, book.repeats.first(), {}, {}, {}) }
    @Test fun sheetCategory() = shootSheet("sheet-category") { CategorySheet(book.categories.first(), EXPENSE, 12, {}, {}, {}) }
    @Test fun planRest() = shoot("plan-rest", before = { rule.onNode(hasScrollToIndexAction()).performScrollToIndex(book.repeats.size + 6) }) { PlanScreen(book, none) }
    @Test fun insightsRest() = shoot("insights-rest", before = { rule.onNode(hasScrollToIndexAction()).performScrollToIndex(12) }) { InsightsScreen(book, {}, {}) }

    @Config(qualifiers = "en-rMA-w1100dp-h800dp-240dpi")
    @Test fun wide() = shoot("wide-home") { HomeScreen(book, none, {}, {}, {}, twoPane = true) }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes() = listOf(ThemeMode.Light, ThemeMode.Dark)
    }
}
