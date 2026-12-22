package com.walsoup.gemwallet

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real app, database and all, from first launch. One long test on purpose: Room and WorkManager keep
 * process-wide state, and a second launch in the same JVM isn't the fresh process it would be on a phone.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rMA-w412dp-h915dp-420dpi")
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun wait(matcher: SemanticsMatcher) =
        rule.waitUntil(20_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(matcher: SemanticsMatcher) {
        wait(matcher and hasClickAction())
        rule.onAllNodes(matcher and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
    }

    @Test fun firstLaunchToEverywhere() {
        tap(hasText("Get started"))
        tap(hasText("Use MAD"))
        wait(hasText("How much do you have now?"))
        rule.onNode(hasSetTextAction()).performTextInput("1000")
        tap(hasText("Continue"))
        tap(hasText("Skip, I don't need a lock"))
        wait(hasContentDescription("MAD\u00A01,000.00"))

        tap(hasContentDescription("Add an entry"))
        for (key in listOf("4", "2", ".", "5")) tap(hasText(key))
        tap(hasText("Save"))
        wait(hasContentDescription("MAD\u00A0957.50"))

        tap(hasContentDescription("Insights"))
        wait(hasText("By category"))
        tap(hasContentDescription("Plan"))
        wait(hasText("Monthly limits"))

        tap(hasContentDescription("Ask"))
        wait(hasText("Say it like you'd text it"))
        rule.onNode(hasSetTextAction()).performTextInput("taxi 20 and got paid 100")
        tap(hasContentDescription("Send"))
        tap(hasText("Add all 2"))
        wait(hasText("Added"))
        tap(hasContentDescription("Home"))
        wait(hasContentDescription("MAD\u00A01,037.50"))

        tap(hasContentDescription("Settings"))
        rule.onNode(hasText("Categories")).performScrollTo().performClick()
        wait(hasText("Food"))
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        wait(hasText("Money"))
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        wait(hasText("Available"))

        // The "Received" launcher shortcut.
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("gemwallet://add/income"))
        rule.runOnUiThread { MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).invoke(rule.activity, link) }
        wait(hasText("Paycheck"))
        assertTrue(rule.onAllNodesWithText("Save").fetchSemanticsNodes().isNotEmpty())
        assertEquals(1, rule.onAllNodesWithText("Received").fetchSemanticsNodes().size)
    }
}
