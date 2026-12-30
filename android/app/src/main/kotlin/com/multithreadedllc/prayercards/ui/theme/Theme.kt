package com.multithreadedllc.prayercards.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalIndexCardColors = staticCompositionLocalOf { LightIndexCardColors }

/**
 * The app's colors and type. There is no dynamic color, because the index card palette is the app's
 * identity.
 *
 * [darkTheme] follows the system by default, because `enableEdgeToEdge()` picks the system bar icon
 * color from the system theme and the icons would vanish into a page that did not.
 */
@Composable
fun PracticingPrayerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalIndexCardColors provides if (darkTheme) DarkIndexCardColors else LightIndexCardColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = PracticingPrayerTypography,
            content = content,
        )
    }
}

/** The tokens of [PracticingPrayerTheme] that [MaterialTheme] does not carry. */
object PracticingPrayerTheme {
    val colors: IndexCardColors
        @Composable @ReadOnlyComposable
        get() = LocalIndexCardColors.current

    val typography: IndexCardTypography
        get() = CardTypography
}
