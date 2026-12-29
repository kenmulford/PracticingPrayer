package com.multithreadedllc.prayercards

import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    private val databaseFile =
        InstrumentationRegistry.getInstrumentation().targetContext.filesDir.resolve("prayer_app.db")
    private val compose = createAndroidComposeRule<MainActivity>()

    // The activity opens the app's own database as it launches, so the file goes before that.
    private val noDatabase = object : ExternalResource() {
        override fun before() {
            SQLiteDatabase.deleteDatabase(databaseFile)
        }

        override fun after() {
            SQLiteDatabase.deleteDatabase(databaseFile)
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(noDatabase).around(compose)

    @Test
    fun fillsTheWindowWithTheDefaultMaterialBackground() {
        val surface = compose.onNodeWithTag("main-surface")

        surface.assertIsDisplayed()
        val window = compose.activity.window.decorView
        assertEquals(IntSize(window.width, window.height), surface.fetchSemanticsNode().size)

        // The default Material 3 color, which a dynamic scheme would replace with the wallpaper's.
        val night = compose.activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val expected = if (night) darkColorScheme().background else lightColorScheme().background
        val pixels = surface.captureToImage().toPixelMap()
        assertEquals(expected.toArgb(), pixels[1, pixels.height / 2].toArgb())
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aFailedOpenStaysThroughRecreationUntilTryAgainFindsTheDatabase() {
        compose.waitUntilAtLeastOneExists(hasText("Can't Open Your Prayers"), TIMEOUT_MILLIS)
        assertFalse(databaseFile.exists())

        createDatabase()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Can't Open Your Prayers").assertIsDisplayed()

        compose.onNodeWithText("Try Again").performClick()
        compose.waitUntilAtLeastOneExists(hasText("1 card"), TIMEOUT_MILLIS)
        compose.onNodeWithText("0 prayers").assertIsDisplayed()
        compose.onNodeWithText("1 tag").assertIsDisplayed()
        compose.onNodeWithText("2 collections").assertIsDisplayed()
    }

    private fun createDatabase() {
        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { database ->
            listOf("PrayerCard", "PrayerRequest", "PrayerTag", "CardBox").forEach {
                database.execSQL("CREATE TABLE $it (Id integer primary key)")
            }
            listOf("PrayerCard", "PrayerTag", "CardBox", "CardBox").forEach {
                database.execSQL("INSERT INTO $it DEFAULT VALUES")
            }
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
