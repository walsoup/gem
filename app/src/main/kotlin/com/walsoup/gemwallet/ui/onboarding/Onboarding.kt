package com.walsoup.gemwallet.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalSharedAxisNavigationTransitions
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.defaultCategories
import com.walsoup.gemwallet.ui.components.MainButton
import com.walsoup.gemwallet.ui.components.Mark
import com.walsoup.gemwallet.ui.components.MoneyField
import com.walsoup.gemwallet.ui.components.Stone
import com.walsoup.gemwallet.ui.components.TipIconButton
import com.walsoup.gemwallet.ui.components.cents
import com.walsoup.gemwallet.ui.lock.PinSetup
import com.walsoup.gemwallet.ui.settings.CurrencyList
import com.walsoup.gemwallet.ui.theme.LocalMoney
import com.walsoup.gemwallet.ui.theme.MoneyStyle

private const val STEPS = 4

@Composable
fun Onboarding(suggestedCurrency: String, onDone: (currency: String, openingCents: Long, pin: String?) -> Unit, modifier: Modifier = Modifier, firstStep: Int = 0) {
    var step by rememberSaveable { mutableIntStateOf(firstStep) }
    var currency by rememberSaveable { mutableStateOf(suggestedCurrency) }
    val opening = rememberTextFieldState()
    BackHandler(step > 0) { step-- }

    CompositionLocalProvider(LocalMoney provides MoneyStyle(currency)) {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                if (step > 0) Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 24.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TipIconButton(R.drawable.ic_arrow_back, "Back", { step-- })
                    val progress by animateFloatAsState(step / (STEPS - 1f), MaterialTheme.motionScheme.slowEffectsSpec(), label = "progress")
                    LinearWavyProgressIndicator({ progress }, Modifier.weight(1f).clearAndSetSemantics {})
                }
                AnimatedContent(
                    step, Modifier.weight(1f).fillMaxWidth(), label = "step",
                    transitionSpec = {
                        if (targetState > initialState) HorizontalSharedAxisNavigationTransitions.forwardTransform()
                        else HorizontalSharedAxisNavigationTransitions.backwardTransform()
                    },
                ) { at ->
                    when (at) {
                        0 -> Intro { step = 1 }
                        1 -> StepColumn("Which money do you use?", "Amounts are shown in one currency. You can change it later.", scrolls = false, action = { MainButton("Use $currency", { step = 2 }, Modifier.fillMaxWidth()) }) {
                            CurrencyList(currency, { currency = it }, Modifier.weight(1f))
                        }
                        2 -> StepColumn(
                            "How much do you have now?", "Count what you'd spend from: cash and your everyday account. Gem adds and subtracts from here.",
                            action = {
                                MainButton("Continue", { step = 3 }, Modifier.fillMaxWidth(), enabled = opening.text.isEmpty() || opening.cents != null)
                                TextButton({ opening.edit { replace(0, length, "") }; step = 3 }, ButtonDefaults.shapes()) { Text("Start from zero") }
                            },
                        ) { MoneyField(opening, "Right now I have", Modifier.padding(top = 8.dp)) }
                        else -> PinSetup({ onDone(currency, opening.cents ?: 0, it) }) {
                            TextButton({ onDone(currency, opening.cents ?: 0, null) }, ButtonDefaults.shapes()) { Text("Skip, I don't need a lock") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Intro(onNext: () -> Unit) {
    val stones = remember { defaultCategories(0).filter { it.shape != "circle" } }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            Mark(168.dp)
            // Stones scattered around the mark: which one, its size, and where it sits.
            listOf(
                Triple(0, 76, -124 to -128), Triple(3, 60, 118 to -150), Triple(5, 68, 138 to -28), Triple(1, 56, -146 to 6),
                Triple(8, 64, -98 to 132), Triple(2, 50, 14 to -186), Triple(9, 74, 104 to 112), Triple(6, 46, 6 to 164),
            ).forEach { (i, size, at) -> stones.getOrNull(i)?.let { Stone(it, size.dp, Modifier.offset(at.first.dp, at.second.dp)) } }
        }
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Know where your money went", Modifier.semantics { heading() }, style = MaterialTheme.typography.displayMediumEmphasized)
            Text(
                "Write down what comes in and what goes out. It all stays on this phone: no account, no bank login.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MainButton("Get started", onNext, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

@Composable
private fun StepColumn(
    title: String, text: String, scrolls: Boolean = true, action: @Composable () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).fillMaxWidth().then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLargeEmphasized)
                Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                content()
            }
            Column(Modifier.padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) { action() }
        }
    }
}
