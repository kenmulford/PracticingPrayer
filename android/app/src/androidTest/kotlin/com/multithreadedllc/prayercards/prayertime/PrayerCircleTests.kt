package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val TITLE = "Healing after knee surgery"
private const val CHECK = "prayed-check"

private val PHONE = DpSize(400.dp, 800.dp)

/** The width of the narrowest phones, which the largest display size gives a wider one. */
private val LARGEST_DISPLAY = DpSize(320.dp, 640.dp)

/** In memory, so that no test writes the app's settings. */
private class MarkSettings : KeyValueStore {
    private val values = mutableMapOf<String, Any>()

    override fun get(key: String): Any? = values[key]

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun putString(key: String, value: String) {
        values[key] = value
    }
}

/** So that no test sets an alarm. */
private object MarkNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/**
 * The "I Prayed" checkbox, the More button and the answered mark with values that a test names, and
 * their flow from Home through the app over a database of the test's own, whose card and prayers carry
 * the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerCircleTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val calls = mutableListOf<String>()
    private var isChecked by mutableStateOf(false)
    private var isAnswered by mutableStateOf(false)
    private var state by mutableStateOf(sampleSessionState())
    private lateinit var density: Density

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MarkSettings())
    private val opened = mutableListOf<AppServices>()

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerCircleTests-${testName.methodName}")

    @After
    fun closeDatabases() {
        scope.cancel()
        opened.forEach { it.database?.close() }
        directory.deleteRecursively()
    }

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    private fun showPrayer(
        details: String? = "Surgery is on Tuesday.",
        size: DpSize = PHONE,
        fontScale: Float = 1f,
    ) {
        val sample = samplePrayer(1, TITLE, "Sarah Mitchell")
        val prayer = sample.copy(record = sample.record.copy(details = details))
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                density = LocalDensity.current
                Themed {
                    Surface {
                        FacePrayer(
                            item = prayer,
                            isChecked = isChecked,
                            isAnswered = isAnswered,
                            onCheckedChange = { isChecked = it },
                            onToggleAnswered = { calls += "toggle" },
                        )
                    }
                }
            }
        }
    }

    private fun showSession(initial: PrayerSessionState) {
        state = initial
        val actions = PrayerSessionActions(
            onDismissError = { calls += "dismissError" },
            onResultShown = { calls += "resultShown" },
        )
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(PHONE)) {
                Themed { PrayerSessionContent(state, actions) }
            }
        }
    }

    private fun string(id: Int, vararg values: Any) = compose.activity.getString(id, *values)

    private fun checkbox(title: String = TITLE) =
        compose.onNode(hasContentDescription(string(R.string.i_prayed_for, title)) and isToggleable())

    private fun more(title: String = TITLE) =
        compose.onNode(hasContentDescription(string(R.string.more_options_for, title)) and hasClickAction())

    private fun words() = compose.onNodeWithText(string(R.string.i_prayed), useUnmergedTree = true)

    private fun checkMark() = compose.onNodeWithTag(CHECK, useUnmergedTree = true)

    private val isCheckbox = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun choose(label: Int, title: String = TITLE) {
        more(title).performClick()
        compose.onNodeWithText(string(label)).performClick()
        compose.waitForIdle()
    }

    // A window that just opened takes keys only once it has the focus.
    private fun back() {
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
    }

    @Test
    fun theCheckboxShowsBothStatesWithItsWordsInOnePlaceAndACheckOnlyWhenChecked() {
        showPrayer()
        compose.onAllNodes(isCheckbox).assertCountEquals(1)
        checkbox().assertIsOff()
        checkMark().assertDoesNotExist()
        val place = words().getUnclippedBoundsInRoot()

        words().performClick()

        checkbox().assertIsOn()
        checkMark().assertExists()
        assertEquals(place, words().getUnclippedBoundsInRoot())

        checkbox().performClick()

        checkbox().assertIsOff()
        checkMark().assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun atTheLargestSizesBothControlsKeepTheirTargetsApartAndTheWordsShow() {
        showPrayer(size = LARGEST_DISPLAY, fontScale = 2f)

        val box = checkbox().fetchSemanticsNode().touchBoundsInRoot
        val button = more().fetchSemanticsNode().touchBoundsInRoot
        val least = with(density) { 48.dp.roundToPx() }

        listOf(box, button).forEach {
            assertTrue("$it is narrow", it.width >= least)
            assertTrue("$it is short", it.height >= least)
        }
        assertFalse("$box overlaps $button", box.overlaps(button))
        compose.onNodeWithText(TITLE).assertIsDisplayed()
        compose.onNodeWithText("Surgery is on Tuesday.").assertIsDisplayed()
        words().assertIsDisplayed()
    }

    @Test
    fun theMenuOffersMarkAnsweredAndThenMarkActiveAndTheMarkIsNoControl() {
        showPrayer()
        compose.onNodeWithText(string(R.string.answered)).assertDoesNotExist()

        more().performClick()
        compose.onNodeWithText(string(R.string.mark_active)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.mark_answered)).performClick()
        compose.onNodeWithText(string(R.string.mark_answered)).assertDoesNotExist()
        isAnswered = true

        compose.onNodeWithText(string(R.string.answered)).assertIsDisplayed().assertHasNoClickAction()
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        choose(R.string.mark_active)

        assertEquals(listOf("toggle", "toggle"), calls)
    }

    @Test
    fun aPrayerWithNoDetailsShowsItsCheckbox() {
        showPrayer(details = null)

        checkbox().assertIsDisplayed()
        more().assertIsDisplayed()
    }

    @Test
    fun theEndShowsNoCheckboxAndNoMoreButton() {
        showSession(sampleSessionState(faceIndex = 3))

        compose.onAllNodes(isCheckbox).assertCountEquals(0)
        compose.onAllNodesWithContentDescription(string(R.string.more_options), substring = true)
            .assertCountEquals(0)
    }

    @Test
    fun theLineShowsOnlyWhileSomeOfAFaceAreChecked() {
        showSession(sampleSessionState())
        val line = compose.onNodeWithText(string(R.string.only_checked_prayers_count))
        line.assertDoesNotExist()

        state = state.copy(checkedIds = setOf(10))
        line.assertIsDisplayed()

        state = state.copy(checkedIds = setOf(10, 11))
        line.assertDoesNotExist()
    }

    @Test
    fun aMarksMessageCoversNeitherButtonAndIsAnnounced() {
        showSession(sampleSessionState().copy(markResult = MarkResult(TITLE, isAnswered = true)))
        val message = hasText(string(R.string.name_marked_answered, TITLE))

        compose.waitUntilAtLeastOneExists(message, TIMEOUT_MILLIS)
        compose.waitForIdle()

        compose.onNode(message and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)))
            .assertIsDisplayed()
        val bottom = compose.onNode(message).getUnclippedBoundsInRoot().bottom
        assertTrue(bottom <= button(R.string.previous).getUnclippedBoundsInRoot().top)
        assertTrue(bottom <= button(R.string.next).getUnclippedBoundsInRoot().top)
        assertEquals(listOf("resultShown"), calls)
    }

    @Test
    fun autoAdvanceWaitsWhileAFailedMarksDialogIsOpen() {
        var starts = 0
        state = sampleSessionState().copy(isAuto = true, errorMessage = "The disk is full")
        compose.setContent {
            Themed { PrayerSessionContent(state, PrayerSessionActions(), countDown = { starts++ }) }
        }
        compose.runOnIdle {
            assertEquals(0, starts)
            state = state.copy(errorMessage = null)
        }

        compose.runOnIdle { assertEquals(1, starts) }
    }

    @Test
    fun aFailedMarkShowsItsDialogWhichOkBackAndATapOutsideDismiss() {
        showSession(sampleSessionState().copy(errorMessage = "The disk is full"))

        compose.onNodeWithText(string(R.string.couldnt_mark_answered)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        button(R.string.ok).performClick()
        compose.tapOutside()
        back()

        assertEquals(List(3) { "dismissError" }, calls)
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        directory.mkdirs()
        return reopenServices()
    }

    /** Over the database as it stands, which is what the app holds after the system ends its process. */
    private fun reopenServices(): AppServices {
        val services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { MarkNoReminders },
            isOnboardingSuppressed = true,
        )
        opened += services
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        return services
    }

    private fun AppServices.addCard(title: String) =
        CardMutations(checkNotNull(database), preferences).create(CardDraft(title), LocalDateTime.now()).id

    private fun AppServices.addPrayer(cardId: Long, title: String) =
        PrayerStore(checkNotNull(database)).create(PrayerDraft(cardId, title), LocalDateTime.now())

    private fun AppServices.prayedIds(): List<Long> =
        checkNotNull(database).read { PrayerInteractionRecord.fetchAll(it) }.map { it.prayerId }.sorted()

    private fun AppServices.isAnswered(prayerId: Long): Boolean =
        checkNotNull(checkNotNull(database).read { PrayerRequestRecord.fetch(it, prayerId) }).isAnswered

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun openCardFromHome(title: String) {
        compose.onNode(destination(R.string.home)).assertExists()
        compose.onNode(destination(R.string.cards)).performClick()
        listOf(string(R.string.loose_cards), title).forEach {
            compose.waitUntilAtLeastOneExists(hasText(it) and hasClickAction(), TIMEOUT_MILLIS)
            compose.onNode(hasText(it) and hasClickAction()).performClick()
        }
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.pray)) and hasClickAction(), TIMEOUT_MILLIS)
    }

    private fun pray() {
        button(R.string.pray).performClick()
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(string(R.string.close_prayer_time)),
            TIMEOUT_MILLIS,
        )
    }

    private fun awaitEnd() = compose.waitUntilAtLeastOneExists(
        hasText(string(R.string.prayed_through_all_cards)),
        TIMEOUT_MILLIS,
    )

    private fun answeredMark() =
        hasText(string(R.string.answered)) and hasAnyAncestor(hasTestTag("prayer-time-card"))

    private fun awaitMessage(message: Int, title: String) =
        compose.waitUntilAtLeastOneExists(hasText(string(message, title)), TIMEOUT_MILLIS)

    /** A card of three prayers named for the test, in Prayer Time, opened from Home. */
    private fun prayOverThree(): Triple<AppServices, List<String>, List<Long>> {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        val titles = listOf("A $name", "B $name", "C $name")
        val ids = titles.map { services.addPrayer(card, it) }
        compose.setContent { Themed { AppShell(services) } }
        openCardFromHome("Card $name")
        pray()
        return Triple(services, titles, ids)
    }

    @Test
    fun nextRecordsOnlyTheOneOfThreePrayersThatIsChecked() {
        val (services, titles, ids) = prayOverThree()

        checkbox(titles[1]).performClick()
        compose.onNodeWithText(string(R.string.only_checked_prayers_count)).assertIsDisplayed()
        button(R.string.next).performClick()
        awaitEnd()

        assertEquals(listOf(ids[1]), services.prayedIds())
    }

    @Test
    fun nextRecordsAllThreePrayersWithNoneChecked() {
        val (services, _, ids) = prayOverThree()

        button(R.string.next).performClick()
        awaitEnd()

        assertEquals(ids, services.prayedIds())
    }

    @Test
    fun aPrayerIsMarkedAnsweredAndActiveFromItsMenuAndListedAsAnsweredOnItsCard() {
        val services = openServices()
        val name = testName.methodName
        val title = "Pray $name"
        val id = services.addPrayer(services.addCard("Card $name"), title)
        compose.setContent { Themed { AppShell(services) } }
        openCardFromHome("Card $name")
        pray()

        choose(R.string.mark_answered, title)
        awaitMessage(R.string.name_marked_answered, title)
        compose.waitUntilAtLeastOneExists(answeredMark(), TIMEOUT_MILLIS)
        assertTrue(services.isAnswered(id))

        choose(R.string.mark_active, title)
        awaitMessage(R.string.name_marked_active, title)
        compose.waitUntilDoesNotExist(answeredMark(), TIMEOUT_MILLIS)
        assertFalse(services.isAnswered(id))
        assertEquals(emptyList<Long>(), services.prayedIds())

        choose(R.string.mark_answered, title)
        compose.waitUntilAtLeastOneExists(answeredMark(), TIMEOUT_MILLIS)
        compose.onNode(hasContentDescription(string(R.string.close_prayer_time))).performClick()

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.answered_count, 1)), TIMEOUT_MILLIS)
    }

    @Test
    fun aCheckedBoxAndAnAnsweredMarkComeBackAfterTheProcessEnds() {
        var services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        services.addPrayer(card, "A $name")
        services.addPrayer(card, "B $name")
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(services) } }
        openCardFromHome("Card $name")
        pray()
        checkbox("A $name").performClick()
        choose(R.string.mark_answered, "B $name")
        compose.waitUntilAtLeastOneExists(answeredMark(), TIMEOUT_MILLIS)

        services = reopenServices()
        restoration.emulateSavedInstanceStateRestore()

        compose.waitUntilAtLeastOneExists(answeredMark(), TIMEOUT_MILLIS)
        checkbox("A $name").assertIsOn()
        checkbox("B $name").assertIsOff()
    }
}
