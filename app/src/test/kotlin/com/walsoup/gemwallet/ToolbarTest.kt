package com.walsoup.gemwallet

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import com.walsoup.gemwallet.ui.Tab
import com.walsoup.gemwallet.ui.Toolbar
import com.walsoup.gemwallet.ui.theme.GemTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w384dp-h854dp-450dpi")
class ToolbarTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun switchingTabsMovesNothing() {
        var tab by mutableStateOf(Tab.Home)
        rule.setContent { GemTheme { Toolbar(tab, true, { tab = it }, {}) } }
        val names = Tab.entries.map { it.label } + "Add an entry"
        fun places() = names.map { rule.onNode(hasContentDescription(it)).fetchSemanticsNode().boundsInRoot }
        val still = places()
        rule.mainClock.autoAdvance = false
        for (next in listOf("Ask", "Insights", "Plan", "Home")) {
            rule.onNode(hasContentDescription(next)).performClick()
            repeat(40) {
                rule.mainClock.advanceTimeByFrame()
                assertEquals("after choosing $next, frame $it", still, places())
            }
        }
    }
}
