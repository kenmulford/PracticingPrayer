package com.multithreadedllc.prayercards.tags

import androidx.compose.ui.graphics.Color
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import org.junit.Assert.assertEquals
import org.junit.Test

class TagContrastTests {
    @Test
    fun tagTextContrast() {
        assertEquals(Color.Black, tagMarkColor("#FFFF00"))
        assertEquals(Color.White, tagMarkColor("#000080"))
        assertEquals(Color.Black, tagMarkColor("#F0CE54"))
    }

    @Test
    fun theMarkTurnsBlackAboveALuminanceOfPoint179() {
        // The grays on either side: 0.178 and 0.181.
        assertEquals(Color.White, tagMarkColor("#757575"))
        assertEquals(Color.Black, tagMarkColor("#767676"))
    }

    @Test
    fun aPresetTagColorTakesAWhiteMark() {
        UserColorStore.defaultPaletteHexValues.forEach {
            assertEquals(it, Color.White, tagMarkColor(it))
        }
    }

    @Test
    fun sixHexDigitsAreReadWithOrWithoutTheHash() {
        assertEquals(Color(0xFF2E5A9A), tagColor("#2E5A9A"))
        assertEquals(Color(0xFF2E5A9A), tagColor("2e5a9a"))
    }

    @Test
    fun aMissingOrUnreadableColorIsTheFirstDefault() {
        val first = Color(0xFFB84040)
        listOf(null, "", "#", "#FFF", "#FFFFFFFF", "##FFFF00", "#GGGGGG", "+FFFF0", " #FFFF00", "#ＦFFF00")
            .forEach {
                assertEquals("$it", first, tagColor(it))
                assertEquals("$it", Color.White, tagMarkColor(it))
            }
    }
}
