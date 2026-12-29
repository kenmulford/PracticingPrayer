package com.multithreadedllc.prayercards

import android.content.res.Configuration
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun opensOnOneEmptySurfaceThatFillsTheWindow() {
        val surface = compose.onNodeWithTag("main-surface")

        surface.assertIsDisplayed()
        surface.onChildren().assertCountEquals(0)
        val window = compose.activity.window.decorView
        assertEquals(IntSize(window.width, window.height), surface.fetchSemanticsNode().size)

        // The default Material 3 color, which a dynamic scheme would replace with the wallpaper's.
        val night = compose.activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val expected = if (night) darkColorScheme().surface else lightColorScheme().surface
        val pixels = surface.captureToImage().toPixelMap()
        assertEquals(expected.toArgb(), pixels[pixels.width / 2, pixels.height / 2].toArgb())
    }
}
