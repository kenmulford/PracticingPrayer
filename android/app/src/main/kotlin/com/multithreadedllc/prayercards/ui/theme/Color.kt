package com.multithreadedllc.prayercards.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** The index card palette's colors that Material has no role for. */
@Immutable
data class IndexCardColors(
    val paper: Color,
    val cardsUnderneath: Color,
    val redRule: Color,
    val blueRule: Color,
    val favoriteStar: Color,
    val prayerTimeBackground: Color,
    /** For accent text, because `primary` on the page is too faint for small text in light. */
    val accentText: Color,
)

internal val LightIndexCardColors = IndexCardColors(
    paper = Color(0xFFFFFDF5),
    cardsUnderneath = Color(0xFFF6F0DF),
    redRule = Color(0xFFCF5A52),
    blueRule = Color(0xFFA9C4DC),
    favoriteStar = Color(0xFF9A6F00),
    prayerTimeBackground = Color(0xFFE3E8DA),
    accentText = Color(0xFF4A5D3D),
)

internal val DarkIndexCardColors = IndexCardColors(
    paper = Color(0xFF322C1F),
    cardsUnderneath = Color(0xFF3D3626),
    redRule = Color(0xFFE58279),
    blueRule = Color(0xFF6F8BA3),
    favoriteStar = Color(0xFFE3B94A),
    prayerTimeBackground = Color(0xFF1D2218),
    accentText = Color(0xFF9DB58A),
)

private val LightPrimary = Color(0xFF5A6E4B)
private val DarkPrimary = Color(0xFF9DB58A)

internal val LightColorScheme = paletteScheme(
    page = Color(0xFFEBE4D3),
    surfaceContainer = Color(0xFFE1D9C4),
    surfaceContainerHigh = Color(0xFFF6F0DF),
    primary = LightPrimary,
    onPrimary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCBD9BD),
    onSecondaryContainer = Color(0xFF25331B),
    onSurface = Color(0xFF1F1B12),
    onSurfaceVariant = Color(0xFF5F5A4C),
    outline = Color(0xFF857E6B),
    outlineVariant = Color(0xFFCFC5AC),
    error = Color(0xFFA2352D),
    inversePrimary = DarkPrimary,
)

internal val DarkColorScheme = paletteScheme(
    page = Color(0xFF12110B),
    surfaceContainer = Color(0xFF1F1D15),
    surfaceContainerHigh = Color(0xFF27241A),
    primary = DarkPrimary,
    onPrimary = Color(0xFF10160B),
    secondaryContainer = Color(0xFF3B4A2F),
    onSecondaryContainer = Color(0xFFD6E8C6),
    onSurface = Color(0xFFF1EBDA),
    onSurfaceVariant = Color(0xFFC4BCA8),
    outline = Color(0xFF948D79),
    outlineVariant = Color(0xFF5A5140),
    error = Color(0xFFF0958C),
    inversePrimary = LightPrimary,
)

/** Every role is passed, so none keeps a Material baseline color. */
private fun paletteScheme(
    page: Color,
    surfaceContainer: Color,
    surfaceContainerHigh: Color,
    primary: Color,
    onPrimary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    outline: Color,
    outlineVariant: Color,
    error: Color,
    inversePrimary: Color,
): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primary,
    onPrimaryContainer = onPrimary,
    inversePrimary = inversePrimary,
    secondary = primary,
    onSecondary = onPrimary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = primary,
    onTertiary = onPrimary,
    tertiaryContainer = secondaryContainer,
    onTertiaryContainer = onSecondaryContainer,
    background = page,
    onBackground = onSurface,
    surface = page,
    onSurface = onSurface,
    surfaceVariant = surfaceContainer,
    onSurfaceVariant = onSurfaceVariant,
    surfaceTint = primary,
    inverseSurface = onSurface,
    inverseOnSurface = page,
    error = error,
    onError = onPrimary,
    errorContainer = error,
    onErrorContainer = onPrimary,
    outline = outline,
    outlineVariant = outlineVariant,
    scrim = Color.Black,
    surfaceBright = page,
    surfaceDim = page,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHigh,
    surfaceContainerLow = surfaceContainerHigh,
    surfaceContainerLowest = surfaceContainerHigh,
    primaryFixed = primary,
    primaryFixedDim = primary,
    onPrimaryFixed = onPrimary,
    onPrimaryFixedVariant = onPrimary,
    secondaryFixed = secondaryContainer,
    secondaryFixedDim = secondaryContainer,
    onSecondaryFixed = onSecondaryContainer,
    onSecondaryFixedVariant = onSecondaryContainer,
    tertiaryFixed = secondaryContainer,
    tertiaryFixedDim = secondaryContainer,
    onTertiaryFixed = onSecondaryContainer,
    onTertiaryFixedVariant = onSecondaryContainer,
)
