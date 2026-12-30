package com.multithreadedllc.prayercards.tags

import androidx.compose.runtime.saveable.SaverScope
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomColorTests {
    private fun typed(text: String) = CustomColor.opening("#336699").typed(text)

    private fun assertSliders(color: CustomColor, hue: Float, saturation: Float, brightness: Float) {
        assertEquals(hue, color.hue, 0.01f)
        assertEquals(saturation, color.saturation, 0.001f)
        assertEquals(brightness, color.brightness, 0.001f)
    }

    @Test
    fun hexReadsAsHueSaturationAndBrightness() {
        assertEquals(Hsv(0.0, 1.0, 1.0), hsvOf("#FF0000"))
        assertEquals(Hsv(120.0, 1.0, 1.0), hsvOf("00ff00"))
        assertEquals(Hsv(240.0, 1.0, 1.0), hsvOf("#0000Ff"))
        assertSliders(CustomColor.opening("#336699"), hue = 210f, saturation = 0.6667f, brightness = 0.6f)
    }

    @Test
    fun hueSaturationAndBrightnessGoBackToTheSameHex() {
        val steps = (0..255 step 15).toList()
        for (red in steps) {
            for (green in steps) {
                for (blue in steps) {
                    val hex = "#%02X%02X%02X".format(red, green, blue)

                    assertEquals(hex, CustomColor.opening(hex).shownHex)
                }
            }
        }
    }

    @Test
    fun theDialogOpensOnTheColorInUpperCase() {
        val color = CustomColor.opening("#aabbcc")

        assertEquals("AABBCC", color.hex)
        assertEquals("#AABBCC", color.shownHex)
        assertTrue(color.isValid)
    }

    @Test
    fun theDialogOpensOnTheFirstDefaultWithNoColorToRead() {
        val first = UserColorStore.defaultPaletteHexValues.first()

        for (hex in listOf(null, "", "blue", "#12345")) {
            assertEquals("$hex", first, CustomColor.opening(hex).shownHex)
        }
    }

    @Test
    fun sixDigitsTypedInEitherCaseMoveTheSliders() {
        for (text in listOf("00ff00", "00FF00", "#00Ff00", "##00ff00")) {
            val color = typed(text)

            assertTrue(text, color.isValid)
            assertEquals(text.trimStart('#'), color.hex)
            assertEquals("#00FF00", color.shownHex)
            assertSliders(color, hue = 120f, saturation = 1f, brightness = 1f)
        }
    }

    @Test
    fun aTypedGrayKeepsTheHue() {
        val color = typed("808080")

        assertSliders(color, hue = 210f, saturation = 0f, brightness = 0.502f)
        assertEquals("#808080", color.shownHex)
    }

    @Test
    fun aTypedBlackKeepsTheHueAndTheSaturation() {
        val color = typed("000000")

        assertSliders(color, hue = 210f, saturation = 0.6667f, brightness = 0f)
        assertEquals("#000000", color.shownHex)
    }

    @Test
    fun textThatIsNotSixDigitsKeepsTheLastColor() {
        val invalid = listOf("", "#", "12345", "1234567", "12345G", " 112233", "١٢٣٤٥٦")

        for (text in invalid) {
            val color = typed(text)

            assertFalse(text, color.isValid)
            assertNull(text, hsvOf(color.hex))
            assertEquals(text, "#336699", color.shownHex)
        }
    }

    @Test
    fun aSliderMoveWritesSixUpperCaseDigitsOverWhatWasTyped() {
        val color = typed("12")

        val moved = color.slid(hue = 0f, saturation = 1f, brightness = 1f)

        assertEquals("FF0000", moved.hex)
        assertTrue(moved.isValid)
        assertEquals("336699", color.slid().hex)
    }

    @Test
    fun aSliderMoveIsNotReadBackFromTheHex() {
        val color = CustomColor.opening("#000000").slid(hue = 200f, saturation = 0.5f)

        assertEquals("000000", color.hex)
        assertSliders(color, hue = 200f, saturation = 0.5f, brightness = 0f)
    }

    @Test
    fun theSavedColorIsRestoredWithItsTextAndSliders() {
        val color = typed("80808").slid(hue = 77f).typed("zz")

        val saved = with(CustomColorSaver) { SaverScope { true }.save(color) }

        assertEquals(color, CustomColorSaver.restore(checkNotNull(saved)))
    }
}
