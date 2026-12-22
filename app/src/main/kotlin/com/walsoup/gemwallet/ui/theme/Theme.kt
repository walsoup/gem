package com.walsoup.gemwallet.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Prefs
import com.walsoup.gemwallet.data.ThemeMode

/** Chart marks need more contrast between them than the text colours have. */
@Immutable
data class FlowColors(val out: Color, val received: Color)

private val LightFlow = FlowColors(Color(0xFFC3265F), Color(0xFF2FA878))
private val DarkFlow = FlowColors(Color(0xFFDB3A70), Color(0xFF4BB282))
private val LocalFlow = staticCompositionLocalOf { LightFlow }

val MaterialTheme.flow: FlowColors
    @Composable get() = LocalFlow.current

/** Currency and privacy settings that every amount on screen follows. */
@Immutable
data class MoneyStyle(val currency: String = "USD", val hidden: Boolean = false)

val LocalMoney = compositionLocalOf { MoneyStyle() }

@OptIn(ExperimentalTextApi::class)
private fun rounded(width: Float) = FontFamily(
    listOf(400, 500, 600, 700, 800).map { weight ->
        Font(
            R.font.google_sans_flex_rounded,
            FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
        )
    }
)

private val Text = rounded(100f)
private val Wide = rounded(112f)

private val GemTypography = Typography().run {
    fun TextStyle.text(weight: Int? = null) = copy(fontFamily = Text, fontWeight = weight?.let(::FontWeight) ?: fontWeight)
    fun TextStyle.wide(weight: Int) = copy(fontFamily = Wide, fontWeight = FontWeight(weight))
    copy(
        displayLarge = displayLarge.wide(500), displayMedium = displayMedium.wide(500), displaySmall = displaySmall.wide(500),
        headlineLarge = headlineLarge.wide(500), headlineMedium = headlineMedium.wide(500), headlineSmall = headlineSmall.wide(500),
        titleLarge = titleLarge.text(500), titleMedium = titleMedium.text(), titleSmall = titleSmall.text(),
        bodyLarge = bodyLarge.text(), bodyMedium = bodyMedium.text(), bodySmall = bodySmall.text(),
        labelLarge = labelLarge.text(), labelMedium = labelMedium.text(), labelSmall = labelSmall.text(),
        displayLargeEmphasized = displayLargeEmphasized.wide(700), displayMediumEmphasized = displayMediumEmphasized.wide(700),
        displaySmallEmphasized = displaySmallEmphasized.wide(700), headlineLargeEmphasized = headlineLargeEmphasized.wide(700),
        headlineMediumEmphasized = headlineMediumEmphasized.wide(700), headlineSmallEmphasized = headlineSmallEmphasized.wide(700),
        titleLargeEmphasized = titleLargeEmphasized.text(700), titleMediumEmphasized = titleMediumEmphasized.text(600),
        titleSmallEmphasized = titleSmallEmphasized.text(600), bodyLargeEmphasized = bodyLargeEmphasized.text(600),
        bodyMediumEmphasized = bodyMediumEmphasized.text(600), bodySmallEmphasized = bodySmallEmphasized.text(600),
        labelLargeEmphasized = labelLargeEmphasized.text(600), labelMediumEmphasized = labelMediumEmphasized.text(600),
        labelSmallEmphasized = labelSmallEmphasized.text(600),
    )
}

/** Digits of equal width, so columns line up and a changing total doesn't wobble. */
val TextStyle.tabular get() = copy(fontFeatureSettings = "tnum")

@Composable
fun GemTheme(prefs: Prefs = Prefs(), content: @Composable () -> Unit) {
    val dark = when (prefs.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    val wallpaper = prefs.wallpaperColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = remember(dark, wallpaper, prefs.trueBlack, prefs.highContrast, context) {
        val base = when {
            wallpaper -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            prefs.highContrast -> if (dark) DarkContrastScheme else LightContrastScheme
            else -> if (dark) DarkScheme else LightScheme
        }
        if (dark && prefs.trueBlack) base.onBlack() else base
    }
    val flow = when {
        wallpaper -> FlowColors(scheme.primary, scheme.tertiary)
        dark -> DarkFlow
        else -> LightFlow
    }
    val view = LocalView.current
    if (!view.isInEditMode) LaunchedEffect(view, dark) {
        (view.context as? Activity)?.window?.let {
            WindowCompat.getInsetsController(it, view).run {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(
        LocalFlow provides flow,
        LocalMoney provides MoneyStyle(prefs.currency, prefs.hideAmounts),
    ) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            typography = GemTypography,
            content = content,
        )
    }
}

private fun ColorScheme.onBlack() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = surfaceContainerLowest,
    surfaceContainer = surfaceContainerLow,
    surfaceContainerHigh = surfaceContainer,
    surfaceContainerHighest = surfaceContainerHigh,
)
