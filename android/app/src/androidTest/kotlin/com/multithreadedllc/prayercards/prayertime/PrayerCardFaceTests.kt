package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val CARD = "Long Card of the face tests"

private val TALL = DpSize(400.dp, 800.dp)
private val SHORT = DpSize(400.dp, 600.dp)

/** A session over one card on the screen, so that its faces come from the heights the screen measures. */
@RunWith(AndroidJUnit4::class)
class PrayerCardFaceTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val records = mutableListOf<List<Long>>()
    private val scope = CoroutineScope(SupervisorJob())
    private var size by mutableStateOf(TALL)
    private var fontScale by mutableFloatStateOf(1f)

    @After
    fun stop() {
        scope.cancel()
    }

    private fun title(id: Long) = "Face test prayer $id"

    private fun show(prayers: Int): PrayerSession {
        val session = checkNotNull(
            PrayerSession.of(
                items = (1L..prayers).map { samplePrayer(it, title(it), CARD) },
                cardList = CardList(emptyList(), 0),
                recordPrayed = { records += it },
                markAnswered = {},
                markActive = {},
                reconcile = {},
                scope = scope,
                // So that a move is done when the call that asks for it returns.
                ioDispatcher = Dispatchers.Main.immediate,
            ),
        )
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                PracticingPrayerTheme { PrayerSessionView(session, AppPreferences(MemoryStore()), onClose = {}) }
            }
        }
        compose.waitForIdle()
        return session
    }

    private val PrayerSession.now get() = state.value

    private fun PrayerSession.awaitFaces(condition: (Int) -> Boolean) {
        compose.waitUntil(TIMEOUT_MILLIS) { condition(now.faces.size) }
        compose.waitForIdle()
    }

    private fun position(number: Int, count: Int) =
        compose.activity.getString(R.string.position_of_total, number, count)

    private fun next() {
        compose.onNode(hasText(compose.activity.getString(R.string.next)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    @Test
    fun aLongCardSplitsIntoNumberedFacesUnderItsName() {
        val session = show(prayers = 24)
        session.awaitFaces { it > 1 }
        val faces = session.now.faces
        assertTrue(faces.size < 24)
        val first = faces[0].items.map { it.record.id }
        val second = faces[1].items.first().record.id

        compose.onNodeWithText(CARD).assertIsDisplayed()
        compose.onNodeWithText(position(1, faces.size)).assertIsDisplayed()
        compose.onNodeWithText(title(first.last())).assertIsDisplayed()
        compose.onNodeWithText(title(second)).assertDoesNotExist()

        next()

        compose.onNodeWithText(CARD).assertIsDisplayed()
        compose.onNodeWithText(position(2, faces.size)).assertIsDisplayed()
        compose.onNodeWithText(title(second)).assertIsDisplayed()
        assertEquals(listOf(first), records)
    }

    @Test
    fun aSmallerSpaceKeepsTheFirstPrayerOnScreenAndRecordsNothing() {
        val session = show(prayers = 24)
        session.awaitFaces { it > 1 }
        val tall = session.now.faces.size
        next()
        val first = session.now.face!!.id
        val recorded = records.toList()
        val moves = session.now.moves

        size = SHORT
        session.awaitFaces { it > tall }

        compose.onNodeWithText(title(first)).assertIsDisplayed()
        assertEquals(moves, session.now.moves)
        assertEquals(recorded, records)

        size = TALL
        session.awaitFaces { it == tall }

        assertEquals(first, session.now.face!!.id)
        assertEquals(recorded, records)
    }

    @Test
    fun theEndStaysThroughASizeChangeAndGoingBackShowsTheLastFace() {
        val session = show(prayers = 24)
        session.awaitFaces { it > 1 }
        val tall = session.now.faces.size
        compose.runOnUiThread { while (!session.now.isComplete) session.next() }
        compose.waitForIdle()
        val done = compose.activity.getString(R.string.done)
        compose.onNodeWithText(done).assertIsDisplayed()

        size = SHORT
        compose.waitForIdle()
        compose.onNodeWithText(done).assertIsDisplayed()

        compose.runOnUiThread { session.previous() }
        session.awaitFaces { it > tall }

        assertEquals(session.now.faces.lastIndex, session.now.faceIndex)
        compose.onNodeWithText(title(24)).assertIsDisplayed()
    }

    @Test
    fun largeTextGivesEachPrayerAFaceAndPutsTheNumberUnderTheName() {
        fontScale = 2f
        val session = show(prayers = 3)
        session.awaitFaces { it == 3 }

        compose.onNodeWithText(title(1)).assertIsDisplayed()
        compose.onNodeWithText(title(2)).assertDoesNotExist()
        val name = compose.onNodeWithText(CARD).getUnclippedBoundsInRoot()
        val number = compose.onNodeWithText(position(1, 3)).getUnclippedBoundsInRoot()
        assertTrue(number.top >= name.bottom)
    }
}
