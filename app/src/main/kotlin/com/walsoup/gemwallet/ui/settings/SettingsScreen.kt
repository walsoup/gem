package com.walsoup.gemwallet.ui.settings

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.BuildConfig
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.AiMode
import com.walsoup.gemwallet.data.Prefs
import com.walsoup.gemwallet.ai.Provider
import com.walsoup.gemwallet.ui.assistant.assistantReach
import com.walsoup.gemwallet.data.ThemeMode
import com.walsoup.gemwallet.ui.Actions
import com.walsoup.gemwallet.ui.Book
import com.walsoup.gemwallet.ui.components.Choice
import com.walsoup.gemwallet.ui.components.ConfirmDialog
import com.walsoup.gemwallet.ui.components.MainButton
import com.walsoup.gemwallet.ui.components.Mark
import com.walsoup.gemwallet.ui.components.MoneyField
import com.walsoup.gemwallet.ui.components.Page
import com.walsoup.gemwallet.ui.components.SectionHeader
import com.walsoup.gemwallet.ui.components.Sym
import com.walsoup.gemwallet.ui.components.cents
import com.walsoup.gemwallet.ui.components.editable
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.components.rowColors
import com.walsoup.gemwallet.ui.plan.FormSheet

/** Everything Settings does beyond the ledger itself. */
class SettingsLinks(
    val back: () -> Unit = {}, val currency: () -> Unit = {}, val categories: () -> Unit = {}, val licences: () -> Unit = {},
    val setPin: () -> Unit = {}, val removePin: () -> Unit = {}, val setApiKey: (String) -> Unit = {},
    val export: () -> Unit = {}, val erase: () -> Unit = {},
)

private data class Setting(
    @DrawableRes val icon: Int, val title: String, val detail: String? = null, val checked: Boolean? = null,
    val danger: Boolean = false, val onClick: () -> Unit,
)

@Composable
fun SettingsScreen(book: Book, actions: Actions, links: SettingsLinks, hasPin: Boolean, canScan: Boolean, hasApiKey: Boolean, modifier: Modifier = Modifier) {
    val prefs = book.prefs
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val uri = LocalUriHandler.current

    Page("Settings", modifier, onBack = links.back) {
        item {
            SectionHeader("Look")
            Choice(
                ThemeMode.entries, prefs.theme, { mode -> actions.updatePrefs { it.copy(theme = mode) } }, { it.name }, Modifier.fillMaxWidth().padding(bottom = 8.dp),
                icon = { when (it) { ThemeMode.System -> R.drawable.ic_contrast; ThemeMode.Light -> R.drawable.ic_light_mode; ThemeMode.Dark -> R.drawable.ic_dark_mode } },
            )
        }
        settings(listOfNotNull(
            Setting(R.drawable.ic_dark_mode, "True black", "Turns pixels off behind dark mode", prefs.trueBlack) { actions.updatePrefs { it.copy(trueBlack = !it.trueBlack) } },
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                Setting(R.drawable.ic_wallpaper, "Wallpaper colours", "Swap the pink and green for colours from your wallpaper", prefs.wallpaperColors) { actions.updatePrefs { it.copy(wallpaperColors = !it.wallpaperColors) } }
            else null,
            if (!prefs.wallpaperColors) Setting(R.drawable.ic_contrast, "High contrast", null, prefs.highContrast) { actions.updatePrefs { it.copy(highContrast = !it.highContrast) } } else null,
        ))

        item { SectionHeader("Money") }
        settings(listOf(
            Setting(R.drawable.ic_payments, "Currency", prefs.currency, onClick = links.currency),
            Setting(R.drawable.ic_account_balance_wallet, "Starting balance", null) { sheet = "opening" },
            Setting(R.drawable.ic_category, "Categories", "${book.categories.size}, with their own shapes and icons", onClick = links.categories),
        ))

        item { SectionHeader("Privacy") }
        settings(listOfNotNull(
            Setting(R.drawable.ic_lock, "PIN lock", if (hasPin) "Asks again after 30 seconds away" else "Off", hasPin) { if (hasPin) sheet = "unlock" else links.setPin() },
            if (hasPin && canScan) Setting(R.drawable.ic_fingerprint, "Fingerprint or face", "Instead of typing the PIN", prefs.fingerprint) { actions.updatePrefs { it.copy(fingerprint = !it.fingerprint) } } else null,
            Setting(R.drawable.ic_lock_open, "Hide amounts", "You can also tap the balance on Home", prefs.hideAmounts) { actions.updatePrefs { it.copy(hideAmounts = !it.hideAmounts) } },
        ))

        item { SectionHeader("Assistant") }
        settings(listOf(
            Setting(
                R.drawable.ic_key, "Online answers",
                when (prefs.aiMode) {
                    AiMode.Included -> if (BuildConfig.AI_PROXY_URL.isBlank()) "Included service isn't set up in this build" else "Included, with a daily limit"
                    AiMode.Own -> if (assistantReach(prefs, hasApiKey) != null) "Your key: ${prefs.aiModel}" else "Your key: not finished"
                    AiMode.Off -> "Off. Nothing leaves this phone"
                },
            ) { sheet = "ai" },
        ))

        item { SectionHeader("Your data") }
        settings(listOf(
            Setting(R.drawable.ic_ios_share, "Export as CSV", "${book.entries.size} entries", onClick = links.export),
            Setting(R.drawable.ic_delete_forever, "Erase everything", "Entries, goals, schedules, PIN and key", danger = true) { sheet = "erase" },
        ))

        item { SectionHeader("About") }
        item {
            Row(Modifier.padding(start = 4.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Mark(56.dp)
                Column {
                    Text("Gem ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleLargeEmphasized)
                    Text("Made by walsoup. MIT licence.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        settings(listOf(
            Setting(R.drawable.ic_info, "Source code", "github.com/walsoup/gem") { uri.openUri("https://github.com/walsoup/gem") },
            Setting(R.drawable.ic_menu_book, "Licences", null, onClick = links.licences),
        ))
    }

    when (sheet) {
        "opening" -> OpeningSheet(prefs.openingCents, { cents -> actions.updatePrefs { it.copy(openingCents = cents) } }) { sheet = null }
        "ai" -> AiSheet(prefs, hasApiKey, actions, links.setApiKey) { sheet = null }
        "unlock" -> ConfirmDialog("Turn off the PIN?", "Anyone holding your unlocked phone will be able to open Gem.", "Turn off", links.removePin) { sheet = null }
        "erase" -> ConfirmDialog(
            "Erase everything?", "This deletes all ${book.entries.size} entries, your goals and schedules, and can't be undone. Export a CSV first if you might want them back.",
            "Erase", links.erase,
        ) { sheet = null }
    }
}

private fun LazyListScope.settings(rows: List<Setting>) {
    rows.forEachIndexed { i, row ->
        item(key = row.title) { SettingRow(row, i, rows.size, Modifier.animateItem()) }
    }
}

@Composable
private fun SettingRow(row: Setting, index: Int, count: Int, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    val spaced = modifier.padding(bottom = ListItemDefaults.SegmentedGap)
    val leading = @Composable { Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Sym(row.icon, null, tint = if (row.danger) c.error else c.tertiary) } }
    val supporting: (@Composable () -> Unit)? = row.detail?.let { { Text(it) } }
    val title = @Composable { Text(row.title, color = if (row.danger) c.error else Color.Unspecified) }
    if (row.checked != null) SegmentedListItem(
        checked = row.checked, onCheckedChange = { row.onClick() }, shapes = shapes, modifier = spaced, leadingContent = leading,
        supportingContent = supporting, verticalAlignment = Alignment.CenterVertically,
        // The row says it's on through the switch; keep its fill the same either way.
        colors = ListItemDefaults.segmentedColors(containerColor = c.surfaceContainer, selectedContainerColor = c.surfaceContainer, selectedContentColor = c.onSurface, selectedSupportingContentColor = c.onSurfaceVariant),
        trailingContent = { Switch(row.checked, null) }, content = title,
    ) else SegmentedListItem(
        onClick = row.onClick, shapes = shapes, colors = rowColors(), modifier = spaced, leadingContent = leading, supportingContent = supporting,
        verticalAlignment = Alignment.CenterVertically, content = title,
    )
}

@Composable
private fun OpeningSheet(cents: Long, onSave: (Long) -> Unit, onDismiss: () -> Unit) {
    val amount = rememberTextFieldState(if (cents == 0L) "" else cents.editable())
    FormSheet("Starting balance", onDismiss) { close ->
        Text("What you had before the first entry. It's ${money(cents)} now.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MoneyField(amount, "Amount")
        MainButton("Save", { onSave(amount.cents ?: 0); close() }, Modifier.fillMaxWidth(), enabled = amount.text.isEmpty() || amount.cents != null)
    }
}

@Composable
private fun AiSheet(prefs: Prefs, hasKey: Boolean, actions: Actions, saveKey: (String) -> Unit, onDismiss: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(prefs.aiMode) }
    var provider by rememberSaveable { mutableStateOf(prefs.aiProvider) }
    val url = rememberTextFieldState(prefs.aiUrl.ifBlank { prefs.aiProvider.defaultUrl })
    val model = rememberTextFieldState(prefs.aiModel)
    val key = rememberTextFieldState()
    val address = url.text.toString().trim().trimEnd('/')
    // A saved key is only reused for the address it was saved with.
    val keepsKey = hasKey && provider == prefs.aiProvider && address == prefs.aiUrl
    val ready = mode != AiMode.Own || (address.startsWith("https://") && model.text.isNotBlank() && (key.text.isNotBlank() || keepsKey))
    val colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)

    FormSheet("Online answers", onDismiss) { close ->
        Choice(AiMode.entries, mode, { mode = it }, { when (it) { AiMode.Included -> "Included"; AiMode.Own -> "My key"; AiMode.Off -> "Off" } }, Modifier.fillMaxWidth())
        Text(
            when (mode) {
                AiMode.Included -> "What you type or say to the assistant goes to Gem's AI service, with your totals, limits, goals and latest 120 entries. There's a limit on messages per day."
                AiMode.Own -> "What you type or say to the assistant goes straight to your endpoint, with your totals, limits, goals and latest 120 entries. No daily limit from Gem. The key is stored encrypted on this phone."
                AiMode.Off -> "The assistant is off and nothing leaves this phone."
            },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (mode == AiMode.Own) {
            Choice(
                Provider.entries, provider,
                { next ->
                    if (url.text.isBlank() || Provider.entries.any { it.defaultUrl == address }) url.setTextAndPlaceCursorAtEnd(next.defaultUrl)
                    provider = next
                },
                { it.label }, Modifier.fillMaxWidth(),
            )
            TextField(url, Modifier.fillMaxWidth(), label = { Text("Endpoint (https)") }, lineLimits = TextFieldLineLimits.SingleLine, shape = MaterialTheme.shapes.large, colors = colors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            TextField(model, Modifier.fillMaxWidth(), label = { Text("Model") }, lineLimits = TextFieldLineLimits.SingleLine, shape = MaterialTheme.shapes.large, colors = colors,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
            SecureTextField(key, Modifier.fillMaxWidth(), label = { Text(if (keepsKey) "Replace the saved key" else "API key") }, shape = MaterialTheme.shapes.large, colors = colors)
        }
        MainButton("Save", {
            if (mode == AiMode.Own) {
                if (key.text.isNotBlank()) saveKey(key.text.toString())
                actions.updatePrefs { it.copy(aiMode = mode, aiProvider = provider, aiUrl = address, aiModel = model.text.toString().trim()) }
            } else actions.updatePrefs { it.copy(aiMode = mode) }
            close()
        }, Modifier.fillMaxWidth(), enabled = ready)
        if (hasKey) TextButton({ saveKey(""); close() }, ButtonDefaults.shapes(), Modifier.align(Alignment.CenterHorizontally)) { Text("Remove my key") }
    }
}
