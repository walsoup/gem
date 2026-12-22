package com.walsoup.gemwallet.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.walsoup.gemwallet.ai.Provider
import com.walsoup.gemwallet.domain.Currencies
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { System, Light, Dark }

/** Who answers the questions the phone can't. */
enum class AiMode { Included, Own, Off }

@Immutable
data class Prefs(
    val onboarded: Boolean = false,
    val currency: String = "USD",
    val openingCents: Long = 0,
    val theme: ThemeMode = ThemeMode.System,
    val trueBlack: Boolean = false,
    val wallpaperColors: Boolean = false,
    val highContrast: Boolean = false,
    val fingerprint: Boolean = false,
    val hideAmounts: Boolean = false,
    val aiMode: AiMode = AiMode.Included,
    val aiProvider: Provider = Provider.OpenAI,
    val aiUrl: String = "",
    val aiModel: String = "",
)

class PrefsStore(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("gem_prefs", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val prefs: StateFlow<Prefs> = state.asStateFlow()

    private fun read() = Prefs(
        onboarded = sp.getBoolean("onboarded", false),
        currency = sp.getString("currency", null) ?: Currencies.localDefault(),
        openingCents = sp.getLong("opening", 0),
        theme = ThemeMode.entries.firstOrNull { it.name == sp.getString("theme", null) } ?: ThemeMode.System,
        trueBlack = sp.getBoolean("trueBlack", false),
        wallpaperColors = sp.getBoolean("wallpaper", false),
        highContrast = sp.getBoolean("highContrast", false),
        fingerprint = sp.getBoolean("fingerprint", false),
        hideAmounts = sp.getBoolean("hideAmounts", false),
        aiMode = AiMode.entries.firstOrNull { it.name == sp.getString("aiMode", null) } ?: AiMode.Included,
        aiProvider = Provider.entries.firstOrNull { it.name == sp.getString("aiProvider", null) } ?: Provider.OpenAI,
        aiUrl = sp.getString("aiUrl", null).orEmpty(),
        aiModel = sp.getString("aiModel", null).orEmpty(),
    )

    @Synchronized
    fun update(change: (Prefs) -> Prefs) {
        val p = change(state.value)
        sp.edit {
            putBoolean("onboarded", p.onboarded)
            putString("currency", p.currency)
            putLong("opening", p.openingCents)
            putString("theme", p.theme.name)
            putBoolean("trueBlack", p.trueBlack)
            putBoolean("wallpaper", p.wallpaperColors)
            putBoolean("highContrast", p.highContrast)
            putBoolean("fingerprint", p.fingerprint)
            putBoolean("hideAmounts", p.hideAmounts)
            putString("aiMode", p.aiMode.name)
            putString("aiProvider", p.aiProvider.name)
            putString("aiUrl", p.aiUrl)
            putString("aiModel", p.aiModel)
        }
        state.value = p
    }
}
