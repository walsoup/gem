package com.walsoup.gemwallet.ui.lock

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.ui.components.cutShape
import com.walsoup.gemwallet.data.PinResult
import com.walsoup.gemwallet.ui.components.BackspaceKey
import com.walsoup.gemwallet.ui.components.Cuts
import com.walsoup.gemwallet.ui.components.Key
import com.walsoup.gemwallet.ui.components.Keypad
import com.walsoup.gemwallet.ui.components.Mark
import com.walsoup.gemwallet.ui.components.Sym
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val MIN_PIN = 4
private const val MAX_PIN = 10

/** Platform prompt, so there's no extra dependency. Needs Android 11; older phones use the PIN. */
object Biometrics {
    fun available(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        context.getSystemService(BiometricManager::class.java)
            ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    fun ask(activity: Activity, title: String, onSuccess: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        BiometricPrompt.Builder(activity).setTitle(title)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setNegativeButton("Use PIN", activity.mainExecutor) { _, _ -> }
            .build()
            .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onSuccess()
            })
    }
}

@Composable
fun LockScreen(check: suspend (String) -> PinResult, waitMillis: () -> Long, useBiometrics: Boolean, onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val canScan = remember(useBiometrics) { useBiometrics && Biometrics.available(context) }
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(waitMillis()) }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(canScan) { if (canScan && activity != null) Biometrics.ask(activity, "Unlock Gem", onUnlock) }
    LaunchedEffect(wait > 0) { while (wait > 0) { delay(500); wait = waitMillis() } }

    PinPage(
        title = "Enter your PIN",
        message = when {
            wait > 0 -> "Too many tries. Wait ${waitText(wait)}."
            wrong -> "That's not it. Try again."
            else -> ""
        },
        isError = wrong || wait > 0, pin = pin, onPin = { pin = it; wrong = false }, busy = checking, enabled = wait <= 0 && !checking,
        shake = { shake.value }, modifier = modifier,
        extra = { if (canScan && activity != null) TextButton({ Biometrics.ask(activity, "Unlock Gem", onUnlock) }, ButtonDefaults.shapes()) {
            Sym(R.drawable.ic_fingerprint, null, size = 20.dp)
            Text("Use fingerprint or face", Modifier.padding(start = 8.dp))
        } },
        onDone = {
            checking = true
            scope.launch {
                val result = check(pin)
                checking = false
                pin = ""
                when (result) {
                    PinResult.Correct -> { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onUnlock() }
                    is PinResult.Wrong -> {
                        haptics.performHapticFeedback(HapticFeedbackType.Reject)
                        wrong = true
                        wait = result.waitMillis
                        shake.animateTo(0f, keyframes { durationMillis = 360; -18f at 50; 16f at 120; -10f at 200; 6f at 280 })
                    }
                }
            }
        },
    )
}

private fun waitText(millis: Long): String {
    val s = (millis + 999) / 1000
    return if (s < 60) "$s seconds" else "${(s + 59) / 60} minutes"
}

/** Asks for a new PIN twice. */
@Composable
fun PinSetup(onDone: (String) -> Unit, modifier: Modifier = Modifier, extra: @Composable () -> Unit = {}) {
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf(false) }
    PinPage(
        title = if (first == null) "Choose a PIN" else "Type it again",
        message = if (mismatch) "Those didn't match. Start over." else if (first == null) "At least $MIN_PIN digits. If you forget it, the only way back in is to clear the app's data." else "",
        isError = mismatch, pin = pin, onPin = { pin = it; mismatch = false }, extra = extra, modifier = modifier,
        onDone = {
            when (first) {
                null -> first = pin
                pin -> onDone(pin)
                else -> { mismatch = true; first = null }
            }
            pin = ""
        },
    )
}

@Composable
private fun PinPage(
    title: String, message: String, isError: Boolean, pin: String, onPin: (String) -> Unit, onDone: () -> Unit,
    modifier: Modifier = Modifier, busy: Boolean = false, enabled: Boolean = true, shake: () -> Float = { 0f }, extra: @Composable () -> Unit = {},
) {
    val window = LocalWindowInfo.current.containerDpSize
    val short = window.height < 560.dp
    val keyHeight = if (window.height > 760.dp) 76.dp else if (short) 48.dp else 60.dp
    val heading = @Composable { m: Modifier ->
        Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (!short) Mark(72.dp)
            Text(title, Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMediumEmphasized, textAlign = TextAlign.Center)
            Box(Modifier.padding(top = 20.dp).height(44.dp).graphicsLayer { translationX = shake() * density }, contentAlignment = Alignment.Center) {
                if (busy) LoadingIndicator(Modifier.size(44.dp)) else PinStones(pin.length)
            }
            Text(
                message, Modifier.padding(horizontal = 24.dp, vertical = 12.dp).heightIn(min = 40.dp).widthIn(max = 360.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val pad = @Composable { m: Modifier ->
        Column(m.widthIn(max = 400.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
            extra()
            Spacer(Modifier.height(8.dp))
            Keypad(
                onDigit = { if (pin.length < MAX_PIN) onPin(pin + it) }, keyHeight = keyHeight, enabled = enabled,
                left = { BackspaceKey({ onPin(pin.dropLast(1)) }, { onPin("") }, keyHeight, enabled) },
                right = { DoneKey(onDone, keyHeight, enabled && pin.length >= MIN_PIN) },
            )
        }
    }
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (short && window.width > window.height) Row(Modifier.safeDrawingPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            heading(Modifier.weight(1f))
            pad(Modifier.weight(1f))
        } else Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            heading(Modifier.weight(1f))
            pad(Modifier)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.DoneKey(onDone: () -> Unit, height: Dp, enabled: Boolean) {
    val c = MaterialTheme.colorScheme
    androidx.compose.material3.Button(
        onDone, ButtonDefaults.shapesFor(height), Modifier.weight(1f).height(height), enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(c.tertiary, c.onTertiary),
    ) { Sym(R.drawable.ic_check, "Done", size = 28.dp) }
}

/** One stone per digit. The cuts are random each time, so they say nothing about what was typed. */
@Composable
private fun PinStones(count: Int) {
    val cuts = remember { Cuts.values.shuffled().let { it + it } }
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clearAndSetSemantics { contentDescription = if (count == 1) "1 digit" else "$count digits" },
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until maxOf(MIN_PIN, count)) {
            if (i < count) {
                val pop = remember { Animatable(.2f) }
                val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                LaunchedEffect(Unit) { pop.animateTo(1f, spec) }
                Box(Modifier.size(28.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(cuts[i].cutShape()).background(if (i % 2 == 0) c.primary else c.tertiary))
            } else Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(12.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.outlineVariant))
            }
        }
    }
}
