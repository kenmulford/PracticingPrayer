package com.multithreadedllc.prayercards

import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.cards.CardsPaneTest
import com.multithreadedllc.prayercards.cards.markedPaneCard
import com.multithreadedllc.prayercards.cards.openPaneCard
import com.multithreadedllc.prayercards.cards.openPaneCollection
import com.multithreadedllc.prayercards.cards.paneCard
import com.multithreadedllc.prayercards.confidential.setSecureContent
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.ui.theme.LightColorScheme
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDateTime
import kotlin.math.abs
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

// Past the outline of a row, whose bounds can start at the row's margin, and short of any mark that is primary.
private const val EDGE_DP = 12f

// Inside a selected card's 3 dp outline and past a chosen card's 2 dp one.
private const val SELECTED_ONLY_DP = 2.5f

/**
 * The fill and the outline of the row or card that the other pane shows, in the app's own screens over a
 * database of one test's own, with the contrast setting given by the test. A test is skipped on a device with
 * no room for two panes.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ChosenMarkPanesTests : CardsPaneTest {
    private val foldable = FoldHelper()
    override val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    override val testName = TestName()

    private var contrast by mutableFloatStateOf(0f)

    private val family get() = "Family ${testName.methodName}"

    /** Home in two panes, with the app drawn light and at a contrast of [setting]. */
    private fun start(setting: Float) {
        app.awaitTwoPaneHome(foldable)
        addCollections()
        contrast = setting
        compose.activityRule.scenario.onActivity { activity ->
            activity.setSecureContent(app.services.secureWindow) {
                CompositionLocalProvider(LocalContrast provides contrast) {
                    PracticingPrayerTheme(darkTheme = false) { AppShell(app.services) }
                }
            }
        }
        app.awaitHome()
    }

    private fun openSarahBesideChurch() {
        click(app.destination(R.string.cards))
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)
    }

    private fun addTag() {
        val now = LocalDateTime.now()
        val tag = TagStore(app.database).createTag(family, "#B84040", now).id
        val card = CardMutations(app.database, AppPreferences(MemoryStore()))
            .create(CardDraft("Tagged ${testName.methodName}"), now).id
        PrayerStore(app.database).create(PrayerDraft(card, "Peace ${testName.methodName}", tagIds = listOf(tag)), now)
    }

    private fun pixels(matcher: SemanticsMatcher): PixelMap = compose.onNode(matcher).captureToImage().toPixelMap()

    private fun px(dp: Float) = (dp * compose.activity.resources.displayMetrics.density).toInt()

    private fun Color.isNear(other: Color) =
        listOf(red - other.red, green - other.green, blue - other.blue).all { abs(it) <= 2f / 255 }

    private fun isOutlined(matcher: SemanticsMatcher): Boolean {
        val pixels = pixels(matcher)
        return (0 until px(EDGE_DP)).any { pixels[it, pixels.height / 2].isNear(LightColorScheme.primary) }
    }

    private fun isFilled(matcher: SemanticsMatcher): Boolean {
        val pixels = pixels(matcher)
        return (0 until pixels.height).any { pixels[px(EDGE_DP), it].isNear(LightColorScheme.secondaryContainer) }
    }

    // Waits, because the press effect of the tap that opened the item can still lie over its fill.
    private fun assertMark(matcher: SemanticsMatcher, isFilled: Boolean, isOutlined: Boolean) {
        await(matcher)
        compose.waitUntil(TIMEOUT_MILLIS) { isFilled(matcher) == isFilled && isOutlined(matcher) == isOutlined }
    }

    private fun assertOutlined(matcher: SemanticsMatcher) = assertMark(matcher, isFilled = true, isOutlined = true)

    private fun assertFilledOnly(matcher: SemanticsMatcher) = assertMark(matcher, isFilled = true, isOutlined = false)

    private fun assertUnmarked(matcher: SemanticsMatcher) = assertMark(matcher, isFilled = false, isOutlined = false)

    @Test
    fun theOutlineComesAndGoesWithTheContrastSettingWhileTheContentIsUp() {
        // Below Android 14 the outline always shows.
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        start(setting = 0f)
        click(app.destination(R.string.cards))
        compose.openPaneCollection(church, sarah)

        // The collection's row shows beside its page, and leaves as a card of it opens.
        assertFilledOnly(marked(church))
        compose.runOnIdle { contrast = 1f }
        assertOutlined(marked(church))
        compose.runOnIdle { contrast = 0f }
        assertFilledOnly(marked(church))

        compose.openPaneCard(sarah)

        assertFilledOnly(markedPaneCard(sarah))
        assertUnmarked(paneCard(david))

        compose.runOnIdle { contrast = 1f }

        assertOutlined(markedPaneCard(sarah))
        assertUnmarked(paneCard(david))

        compose.runOnIdle { contrast = 0f }

        assertFilledOnly(markedPaneCard(sarah))
    }

    @Test
    fun atRaisedContrastTheChosenSearchResultPrayerTagAndSettingsRowsAreOutlined() {
        start(setting = 1f)
        addTag()

        click(app.destination(R.string.cards))
        await(row(church))
        compose.onNode(hasSetTextAction()).performTextInput("Sarah")
        click(row(sarah))
        assertOutlined(marked(sarah))

        click(app.destination(R.string.prayers))
        click(row(app.prayer))
        assertOutlined(marked(app.prayer))

        click(app.destination(R.string.tags))
        click(row(family))
        assertOutlined(marked(family))

        // Settings divides at a fold alone, so a tablet has no second pane to mark a row for.
        if (!foldable.isFoldable) return
        click(app.destination(R.string.settings))
        assertOutlined(hasText(string(R.string.app_settings)) and isSelected())
    }

    @Test
    fun selectingCardsBesideTheOpenCardTakesItsMarkUntilTheSelectionEnds() {
        start(setting = 1f)
        openSarahBesideChurch()
        assertOutlined(markedPaneCard(sarah))

        compose.onNode(paneCard(david)).performTouchInput { longClick() }
        await(selected(1))

        compose.onNode(paneCard(sarah)).assertIsNotSelected()
        assertUnmarked(paneCard(sarah))
        compose.onNode(paneCard(david)).assertIsSelected()
        compose.waitUntil(TIMEOUT_MILLIS) {
            val pixels = pixels(paneCard(david))
            pixels[px(SELECTED_ONLY_DP), pixels.height / 2].isNear(LightColorScheme.primary)
        }

        compose.pressSystemBack()

        awaitGone(selected(1))
        assertOutlined(markedPaneCard(sarah))
    }
}
