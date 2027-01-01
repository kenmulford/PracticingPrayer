package com.multithreadedllc.prayercards.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.tags.tagColor
import com.multithreadedllc.prayercards.tags.tagMarkColor
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every pair of colors that the app draws text or an icon in, Material's own defaults included. Text takes
 * 4.5 to 1, and an icon or a control's mark 3 to 1. Disabled controls, the dimmed next card of a half folded
 * Prayer Time, rules, card borders and dividers are none of those.
 */
class ContrastTests {
    private class Theme(val name: String, val scheme: ColorScheme, val extras: IndexCardColors)

    private class Role(val name: String, val of: Theme.() -> Color)

    private class Drawn(val use: String, val ink: Role, val ground: Role, val least: Float)

    private val themes = listOf(
        Theme("light", LightColorScheme, LightIndexCardColors),
        Theme("dark", DarkColorScheme, DarkIndexCardColors),
    )

    private val surface = Role("surface") { scheme.surface }
    private val container = Role("surfaceContainer") { scheme.surfaceContainer }
    private val containerHigh = Role("surfaceContainerHigh") { scheme.surfaceContainerHigh }
    private val containerHighest = Role("surfaceContainerHighest") { scheme.surfaceContainerHighest }
    private val primary = Role("primary") { scheme.primary }
    private val primaryContainer = Role("primaryContainer") { scheme.primaryContainer }
    private val onPrimary = Role("onPrimary") { scheme.onPrimary }
    private val onPrimaryContainer = Role("onPrimaryContainer") { scheme.onPrimaryContainer }
    private val secondaryContainer = Role("secondaryContainer") { scheme.secondaryContainer }
    private val onSecondaryContainer = Role("onSecondaryContainer") { scheme.onSecondaryContainer }
    private val tertiaryContainer = Role("tertiaryContainer") { scheme.tertiaryContainer }
    private val onTertiaryContainer = Role("onTertiaryContainer") { scheme.onTertiaryContainer }
    private val onSurface = Role("onSurface") { scheme.onSurface }
    private val onSurfaceVariant = Role("onSurfaceVariant") { scheme.onSurfaceVariant }
    private val outline = Role("outline") { scheme.outline }
    private val error = Role("error") { scheme.error }
    private val onError = Role("onError") { scheme.onError }
    private val inverseSurface = Role("inverseSurface") { scheme.inverseSurface }
    private val inverseOnSurface = Role("inverseOnSurface") { scheme.inverseOnSurface }
    private val inversePrimary = Role("inversePrimary") { scheme.inversePrimary }
    private val accentText = Role("accentText") { extras.accentText }
    private val paper = Role("paper") { extras.paper }
    private val cardsUnderneath = Role("cardsUnderneath") { extras.cardsUnderneath }
    private val favoriteStar = Role("favoriteStar") { extras.favoriteStar }
    private val prayerTime = Role("prayerTimeBackground") { extras.prayerTimeBackground }

    private fun text(use: String, ink: Role, vararg on: Role) = on.map { Drawn(use, ink, it, 4.5f) }

    private fun icon(use: String, ink: Role, vararg on: Role) = on.map { Drawn(use, ink, it, 3f) }

    private val pairs = listOf(
        text("words", onSurface, surface, container, containerHigh, paper, cardsUnderneath, prayerTime),
        text("second lines", onSurfaceVariant, surface, container, containerHigh, paper, cardsUnderneath, prayerTime),
        text("placeholders and unfocused field labels", onSurfaceVariant, surface, containerHigh),
        text(
            "accent words, links, focused field labels and Pause",
            accentText,
            surface, container, containerHigh, paper, cardsUnderneath, prayerTime,
        ),
        text("error text and destructive buttons", error, surface, container, containerHigh),
        text("filled buttons and the mark swipe", onPrimary, primary),
        text("the delete swipe", onError, error),
        text("the marked row and card", onSecondaryContainer, secondaryContainer),
        text("second lines of the marked row and card", onSurfaceVariant, secondaryContainer),
        text("snackbar words", inverseOnSurface, inverseSurface),
        text("snackbar action", inversePrimary, inverseSurface),
        text("menu, dialog and sheet words", onSurface, container, containerHigh),
        text("dialog and sheet supporting words", onSurfaceVariant, containerHigh),
        text("date picker today and current year", accentText, containerHigh),
        text("date picker chosen day", onPrimary, primary),
        text("clock and time field numbers", onSurface, containerHighest),
        text("chosen hour or minute", onPrimaryContainer, primaryContainer),
        text("chosen half of the day", onTertiaryContainer, tertiaryContainer),
        text("tooltip words", onSurfaceVariant, container),

        icon("icons", onSurfaceVariant, surface, container, containerHigh, paper, prayerTime),
        icon("unchecked checkboxes and radio buttons", onSurfaceVariant, surface, containerHigh),
        icon("checked checkboxes, sliders and progress", primary, surface, containerHigh),
        icon("the mark on a checked checkbox and floating buttons", onPrimary, primary),
        icon("icons on the marked row and card", onSurfaceVariant, secondaryContainer),
        icon("the answered mark", primary, surface, paper, secondaryContainer),
        icon("the favorite star", favoriteStar, surface, container, containerHigh, paper, secondaryContainer),
        icon("the chosen destination", onSecondaryContainer, secondaryContainer),
        icon("unchecked I Prayed hands", onSurfaceVariant, paper),
        icon("checked I Prayed hands and check", primary, paper),
        icon("the ring of a tag's dot", outline, surface),
        icon("an unchecked switch", outline, containerHighest),
    ).flatten()

    private fun ratio(first: Color, second: Color): Float {
        val (low, high) = listOf(first.luminance(), second.luminance()).sorted()
        return (high + 0.05f) / (low + 0.05f)
    }

    private fun hex(color: Color) = "#%06X".format(color.toArgb() and 0xFFFFFF)

    /** Why [pair] fails in [theme], or null where it passes. */
    private fun failure(theme: Theme, pair: Drawn): String? {
        val ground = pair.ground.of(theme)
        val ink = pair.ink.of(theme).compositeOver(ground)
        val ratio = ratio(ink, ground)
        if (ratio >= pair.least) return null
        return "${theme.name}: ${pair.ink.name} ${hex(ink)} on ${pair.ground.name} ${hex(ground)} is " +
            "${"%.2f".format(Locale.ROOT, ratio)} to 1, under ${pair.least} (${pair.use})"
    }

    @Test
    fun everyPairTheAppDrawsMeetsItsLimitInBothThemes() {
        val failures = themes.flatMap { theme -> pairs.mapNotNull { failure(theme, it) } }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun aPairUnderItsLimitNamesBothColorsTheThemeAndTheRatio() {
        // Translucent, so that it is measured as it looks over its background and not as its own color.
        val faint = Role("faint") { scheme.onSurface.copy(alpha = 0.38f) }
        assertEquals(
            "light: faint #9D988A on surface #EBE4D3 is 2.27 to 1, under 4.5 (made up)",
            failure(themes.first(), Drawn("made up", faint, surface, 4.5f)),
        )
    }

    @Test
    fun theMarkOnAnyTagColorIsBlackOrWhiteWhicheverHasMoreContrast() {
        // Every seventeenth value of each channel, which is a custom color of each kind.
        val steps = 0..255 step 17
        val custom = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> "#%02X%02X%02X".format(r, g, b) } } }
        (UserColorStore.defaultPaletteHexValues + custom).forEach { saved ->
            val color = tagColor(saved)
            val mark = tagMarkColor(saved)
            val more = maxOf(ratio(Color.Black, color), ratio(Color.White, color))
            assertTrue("$saved takes $mark", mark == Color.Black || mark == Color.White)
            assertEquals(saved, more, ratio(mark, color), 0.01f)
            assertTrue("$saved measures $more", more >= 4.5f)
        }
    }
}
