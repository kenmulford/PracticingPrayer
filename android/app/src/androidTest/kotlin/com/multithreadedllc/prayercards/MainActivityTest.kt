package com.multithreadedllc.prayercards

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayertime.displaySmallestWidthDp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** The process opens the app's database once, so no test here depends on which of them runs first. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    private val databaseFile =
        InstrumentationRegistry.getInstrumentation().targetContext.filesDir.resolve("prayer_app.db")
    private val compose = createAndroidComposeRule<MainActivity>()

    // The activity opens the app's own database as it launches, so the file goes before that. Not
    // once the process has it open, because a removed file refuses the later writes of other tests.
    private val noDatabase = object : ExternalResource() {
        override fun before() {
            val application = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
            if ((application as PracticingPrayerApplication).services.database == null) {
                SQLiteDatabase.deleteDatabase(databaseFile)
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(noDatabase).around(compose)

    private fun destination(label: String) = hasText(label) and isSelectable()

    private fun waitForShell() = compose.waitUntilAtLeastOneExists(destination("Home"), TIMEOUT_MILLIS)

    @Test
    fun aLaunchShowsTheFiveDestinationsInOrderAndStartsOnHome() {
        waitForShell()

        val lefts = listOf("Home", "Cards", "Prayers", "Tags", "Settings").map {
            compose.onNode(destination(it)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left
        }
        assertEquals(lefts.sorted(), lefts)
        compose.onNode(destination("Home")).assertIsSelected()
    }

    @Test
    fun fillsTheWindowWithThePageColor() {
        waitForShell()
        val surface = compose.onNodeWithTag("main-surface")

        surface.assertIsDisplayed()
        val window = compose.activity.window.decorView
        assertEquals(IntSize(window.width, window.height), surface.fetchSemanticsNode().size)

        // The palette's page color, which a dynamic scheme would replace with the wallpaper's.
        val night = compose.activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val expected = if (night) Color(0xFF12110B) else Color(0xFFEBE4D3)
        val pixels = surface.captureToImage().toPixelMap()
        // At the end edge, because a rail is over the start edge.
        assertEquals(expected.toArgb(), pixels[pixels.width - 2, pixels.height / 2].toArgb())
    }

    @Test
    fun theChosenDestinationSurvivesRecreationAndSystemBackGoesHome() {
        waitForShell()
        compose.onNode(destination("Tags")).performClick()

        compose.activityRule.scenario.recreate()
        compose.waitUntilAtLeastOneExists(destination("Tags"), TIMEOUT_MILLIS)
        compose.onNode(destination("Tags")).assertIsSelected()

        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNode(destination("Home")).assertIsSelected()
    }

    @Test
    fun onlyADisplayUnder600IsHeldInPortraitAndOnlyARailHasTheNavigationScrim() {
        waitForShell()
        val activity = compose.activity

        val expected = if (displaySmallestWidthDp(activity) < 600) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        assertEquals(expected, activity.requestedOrientation)
        val hasRail = activity.resources.configuration.screenWidthDp >= 600
        if (Build.VERSION.SDK_INT >= 29) assertEquals(hasRail, activity.window.isNavigationBarContrastEnforced)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
