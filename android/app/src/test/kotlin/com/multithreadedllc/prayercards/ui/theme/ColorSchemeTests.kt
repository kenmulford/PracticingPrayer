package com.multithreadedllc.prayercards.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorSchemeTests {
    private class Theme(val scheme: ColorScheme, val extras: IndexCardColors, val table: Table)

    /** The "Color roles" table of the design spec, one column of it. */
    private class Table(
        val page: Long,
        val surfaceContainer: Long,
        val surfaceContainerHigh: Long,
        val primary: Long,
        val onPrimary: Long,
        val secondaryContainer: Long,
        val onSecondaryContainer: Long,
        val onSurface: Long,
        val onSurfaceVariant: Long,
        val outline: Long,
        val outlineVariant: Long,
        val error: Long,
        val accentText: Long,
        val paper: Long,
        val cardsUnderneath: Long,
        val redRule: Long,
        val blueRule: Long,
        val favoriteStar: Long,
        val prayerTimeBackground: Long,
    )

    private val light = Theme(
        LightColorScheme,
        LightIndexCardColors,
        Table(
            page = 0xFFEBE4D3,
            surfaceContainer = 0xFFE1D9C4,
            surfaceContainerHigh = 0xFFF6F0DF,
            primary = 0xFF5A6E4B,
            onPrimary = 0xFFFFFFFF,
            secondaryContainer = 0xFFCBD9BD,
            onSecondaryContainer = 0xFF25331B,
            onSurface = 0xFF1F1B12,
            onSurfaceVariant = 0xFF5F5A4C,
            outline = 0xFF857E6B,
            outlineVariant = 0xFFCFC5AC,
            error = 0xFFA2352D,
            accentText = 0xFF4A5D3D,
            paper = 0xFFFFFDF5,
            cardsUnderneath = 0xFFF6F0DF,
            redRule = 0xFFCF5A52,
            blueRule = 0xFFA9C4DC,
            favoriteStar = 0xFF9A6F00,
            prayerTimeBackground = 0xFFE3E8DA,
        ),
    )

    private val dark = Theme(
        DarkColorScheme,
        DarkIndexCardColors,
        Table(
            page = 0xFF12110B,
            surfaceContainer = 0xFF1F1D15,
            surfaceContainerHigh = 0xFF27241A,
            primary = 0xFF9DB58A,
            onPrimary = 0xFF10160B,
            secondaryContainer = 0xFF3B4A2F,
            onSecondaryContainer = 0xFFD6E8C6,
            onSurface = 0xFFF1EBDA,
            onSurfaceVariant = 0xFFC4BCA8,
            outline = 0xFF948D79,
            outlineVariant = 0xFF5A5140,
            error = 0xFFF0958C,
            accentText = 0xFF9DB58A,
            paper = 0xFF322C1F,
            cardsUnderneath = 0xFF3D3626,
            redRule = 0xFFE58279,
            blueRule = 0xFF6F8BA3,
            favoriteStar = 0xFFE3B94A,
            prayerTimeBackground = 0xFF1D2218,
        ),
    )

    private val themes = listOf("light" to light, "dark" to dark)

    @Test
    fun theSchemeHoldsTheTableOfColorRoles() {
        themes.forEach { (name, theme) ->
            val scheme = theme.scheme
            val table = theme.table
            listOf(
                scheme.background to table.page,
                scheme.surface to table.page,
                scheme.surfaceContainer to table.surfaceContainer,
                scheme.surfaceContainerHigh to table.surfaceContainerHigh,
                scheme.primary to table.primary,
                scheme.onPrimary to table.onPrimary,
                scheme.secondaryContainer to table.secondaryContainer,
                scheme.onSecondaryContainer to table.onSecondaryContainer,
                scheme.onSurface to table.onSurface,
                scheme.onSurfaceVariant to table.onSurfaceVariant,
                scheme.outline to table.outline,
                scheme.outlineVariant to table.outlineVariant,
                scheme.error to table.error,
            ).forEachIndexed { row, (actual, expected) ->
                assertEquals("$name row $row", Color(expected), actual)
            }
        }
    }

    @Test
    fun theExtraTokensHoldTheirValues() {
        themes.forEach { (name, theme) ->
            val extras = theme.extras
            val table = theme.table
            listOf(
                extras.accentText to table.accentText,
                extras.paper to table.paper,
                extras.cardsUnderneath to table.cardsUnderneath,
                extras.redRule to table.redRule,
                extras.blueRule to table.blueRule,
                extras.favoriteStar to table.favoriteStar,
                extras.prayerTimeBackground to table.prayerTimeBackground,
            ).forEachIndexed { row, (actual, expected) ->
                assertEquals("$name row $row", Color(expected), actual)
            }
        }
    }

    @Test
    fun theRolesTheTableDoesNotNameTakeAPaletteValue() {
        listOf(light to dark, dark to light).forEach { (theme, other) ->
            val s = theme.scheme
            listOf(s.primaryContainer, s.secondary, s.tertiary, s.surfaceTint, s.primaryFixed, s.primaryFixedDim)
                .forEach { assertEquals(s.primary, it) }
            listOf(
                s.onPrimaryContainer, s.onSecondary, s.onTertiary, s.onError, s.onErrorContainer,
                s.onPrimaryFixed, s.onPrimaryFixedVariant,
            ).forEach { assertEquals(s.onPrimary, it) }
            listOf(
                s.tertiaryContainer, s.secondaryFixed, s.secondaryFixedDim,
                s.tertiaryFixed, s.tertiaryFixedDim,
            ).forEach { assertEquals(s.secondaryContainer, it) }
            listOf(
                s.onTertiaryContainer, s.onSecondaryFixed, s.onSecondaryFixedVariant,
                s.onTertiaryFixed, s.onTertiaryFixedVariant,
            ).forEach { assertEquals(s.onSecondaryContainer, it) }
            listOf(s.surfaceContainerLowest, s.surfaceContainerLow, s.surfaceContainerHighest)
                .forEach { assertEquals(s.surfaceContainerHigh, it) }
            listOf(s.surfaceDim, s.surfaceBright, s.inverseOnSurface)
                .forEach { assertEquals(s.surface, it) }
            assertEquals(s.onSurface, s.onBackground)
            assertEquals(s.onSurface, s.inverseSurface)
            assertEquals(s.surfaceContainer, s.surfaceVariant)
            assertEquals(s.error, s.errorContainer)
            assertEquals(other.scheme.primary, s.inversePrimary)
            assertEquals(Color.Black, s.scrim)
        }
    }

    @Test
    fun noSchemeColorFallsOutsideThePalette() {
        // `Color` is a value class, so each role's getter returns its bits as a long.
        val getters = ColorScheme::class.java.methods.filter {
            it.name.startsWith("get") && it.returnType == Long::class.javaPrimitiveType
        }
        assertEquals("Material added or removed a role", 48, getters.size)

        val palette = themes.flatMap { (_, theme) ->
            with(theme.table) {
                listOf(
                    page, surfaceContainer, surfaceContainerHigh, primary, onPrimary, secondaryContainer,
                    onSecondaryContainer, onSurface, onSurfaceVariant, outline, outlineVariant, error,
                )
            }
        }.map { Color(it) } + Color.Black
        themes.forEach { (name, theme) ->
            getters.forEach { getter ->
                val color = Color((getter.invoke(theme.scheme) as Long).toULong())
                assertTrue("$name ${getter.name} is $color", color in palette)
            }
        }
    }

    @Test
    fun textPairsMeasureAtLeastFourAndAHalfToOne() {
        themes.forEach { (name, theme) ->
            val s = theme.scheme
            val extras = theme.extras
            val pages = listOf(s.surface, s.surfaceContainer, s.surfaceContainerHigh, extras.paper)
            val pairs = pages.map { s.onSurface to it } +
                pages.map { s.onSurfaceVariant to it } +
                listOf(
                    s.onPrimary to s.primary,
                    s.onSecondaryContainer to s.secondaryContainer,
                    extras.accentText to s.surface,
                    extras.accentText to extras.paper,
                    s.error to s.surface,
                )
            pairs.forEachIndexed { index, (text, page) ->
                assertContrast("$name pair $index", 4.5f, text, page)
            }
        }
    }

    @Test
    fun iconAndBorderPairsMeasureAtLeastThreeToOne() {
        themes.forEach { (name, theme) ->
            val s = theme.scheme
            assertContrast("$name star on paper", 3f, theme.extras.favoriteStar, theme.extras.paper)
            assertContrast("$name outline on the page", 3f, s.outline, s.surface)
            assertContrast("$name outline on paper", 3f, s.outline, theme.extras.paper)
            // The "I Prayed" hands, unchecked and then checked with their check.
            assertContrast("$name unchecked hands on paper", 3f, s.onSurfaceVariant, theme.extras.paper)
            assertContrast("$name checked hands on paper", 3f, s.primary, theme.extras.paper)
        }
    }

    @Test
    fun cardNamesAreBoldAtEighteenAndTwentyTwo() {
        with(PracticingPrayerTheme.typography) {
            assertEquals(18.sp, cardName.fontSize)
            assertEquals(22.sp, openedCardName.fontSize)
            listOf(cardName, openedCardName).forEach {
                assertEquals(FontWeight.Bold, it.fontWeight)
                assertEquals(1.3.em, it.lineHeight)
            }
        }
    }

    private fun assertContrast(what: String, least: Float, first: Color, second: Color) {
        val (low, high) = listOf(first.luminance(), second.luminance()).sorted()
        val ratio = (high + 0.05f) / (low + 0.05f)
        assertTrue("$what is $ratio", ratio >= least)
    }
}
