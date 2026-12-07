package com.gowthaman.steady.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The same palette as the printed field card, so the app and the page in your pocket look
 * like one thing.
 *
 * A steel blue for anything the app is telling you, an ochre for the target, and neutrals
 * with a slight green bias rather than a flat grey. The five-step ramp below is the only
 * place colour carries information: it encodes effort, which is the one scale this product
 * has, and it is why the palette is not simply Material's default.
 */

private val Steel = Color(0xFF1F6B86)
private val SteelLight = Color(0xFF6FB6CE)
private val Ochre = Color(0xFF8D6111)
private val OchreLight = Color(0xFFDFA84A)

private val Chalk = Color(0xFFEDF0EF)
private val ChalkSurface = Color(0xFFFFFFFF)
private val ChalkRaised = Color(0xFFE2E8E7)
private val Ink = Color(0xFF16242B)
private val InkMuted = Color(0xFF53666E)

private val Night = Color(0xFF0E1619)
private val NightSurface = Color(0xFF141F23)
private val NightRaised = Color(0xFF1C2A2F)
private val Snow = Color(0xFFE6EDEC)
private val SnowMuted = Color(0xFF9BB0B4)

/** Walk, easy, steady, fast, all out. Cool to warm, because that is what effort does. */
class EffortColors(
    val walk: Color,
    val easy: Color,
    val steady: Color,
    val fast: Color,
    val allOut: Color,
) {
    /** 1 to 5, as the plan numbers them. Anything else reads as walking. */
    fun forEffort(effort: Int?): Color = when (effort) {
        2 -> easy
        3 -> steady
        4 -> fast
        5 -> allOut
        else -> walk
    }
}

private val LightEfforts = EffortColors(
    walk = Color(0xFF9FB3B8),
    easy = Color(0xFF3E7F9B),
    steady = Color(0xFF2F7F6A),
    fast = Color(0xFFB07714),
    allOut = Color(0xFF9B4A2F),
)

private val DarkEfforts = EffortColors(
    walk = Color(0xFF6E868C),
    easy = Color(0xFF5EA6C2),
    steady = Color(0xFF4FA98E),
    fast = Color(0xFFD9A33F),
    allOut = Color(0xFFCF7352),
)

private val LocalEfforts = staticCompositionLocalOf { LightEfforts }

object SteadyTheme {
    val efforts: EffortColors
        @Composable @ReadOnlyComposable get() = LocalEfforts.current
}

private val LightScheme = lightColorScheme(
    primary = Steel,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4EC),
    onPrimaryContainer = Color(0xFF0B3240),
    secondary = Ochre,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF2E3C4),
    onSecondaryContainer = Color(0xFF3A2704),
    background = Chalk,
    onBackground = Ink,
    surface = ChalkSurface,
    onSurface = Ink,
    surfaceVariant = ChalkRaised,
    onSurfaceVariant = InkMuted,
    // The container family has to be set explicitly. Material 3 derives these from a seed
    // when you let it, and the default seed is a purple -- which is why an app that sets
    // only `surface` ends up with a pink navigation bar sitting under its own palette.
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F8F7),
    surfaceContainer = Color(0xFFE8EDEC),
    surfaceContainerHigh = Color(0xFFE2E8E7),
    surfaceContainerHighest = Color(0xFFDAE2E1),
    surfaceDim = Color(0xFFD9E0DF),
    surfaceBright = Color(0xFFFBFDFC),
    surfaceTint = Steel,
    inverseSurface = Color(0xFF26343A),
    inverseOnSurface = Color(0xFFEDF0EF),
    inversePrimary = SteelLight,
    outline = Color(0xFFA9BAB9),
    outlineVariant = Color(0xFFCBD5D4),
    error = Color(0xFF8C3A26),
    onError = Color.White,
    errorContainer = Color(0xFFF4DCD5),
    onErrorContainer = Color(0xFF3B1409),
)

private val DarkScheme = darkColorScheme(
    primary = SteelLight,
    onPrimary = Color(0xFF05222D),
    primaryContainer = Color(0xFF1C4A5C),
    onPrimaryContainer = Color(0xFFCCE6F0),
    secondary = OchreLight,
    onSecondary = Color(0xFF2B1C00),
    secondaryContainer = Color(0xFF4A3609),
    onSecondaryContainer = Color(0xFFF6E3BE),
    background = Night,
    onBackground = Snow,
    surface = NightSurface,
    onSurface = Snow,
    surfaceVariant = NightRaised,
    onSurfaceVariant = SnowMuted,
    surfaceContainerLowest = Color(0xFF090F11),
    surfaceContainerLow = Color(0xFF121C20),
    surfaceContainer = Color(0xFF161F23),
    surfaceContainerHigh = Color(0xFF1C2A2F),
    surfaceContainerHighest = Color(0xFF24343A),
    surfaceDim = Color(0xFF0E1619),
    surfaceBright = Color(0xFF2B3C42),
    surfaceTint = SteelLight,
    inverseSurface = Color(0xFFE6EDEC),
    inverseOnSurface = Color(0xFF16242B),
    inversePrimary = Steel,
    outline = Color(0xFF3A5056),
    outlineVariant = Color(0xFF26383D),
    error = Color(0xFFE09078),
    onError = Color(0xFF2B0C04),
    errorContainer = Color(0xFF53241A),
    onErrorContainer = Color(0xFFF7DDD5),
)

/**
 * Numbers line up in columns everywhere in this app, so every style that can carry a time or
 * a pace is monospaced.
 *
 * No font files are shipped. A bundled face is 300 KB for a benefit nobody asked for, and
 * the platform's own monospace is already the one its user is used to.
 */
private val typography = Typography().let { base ->
    val mono = FontFamily.Monospace
    base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = mono, fontWeight = FontWeight.Medium),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Medium),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Medium),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.copy(fontFamily = mono, letterSpacing = 0.8.sp),
    )
}

/** For a time, a pace or a distance: digits that do not move as they change. */
val MonoNumber = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp)

@Composable
fun SteadyTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalEfforts provides if (dark) DarkEfforts else LightEfforts,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = typography,
            content = content,
        )
    }
}
