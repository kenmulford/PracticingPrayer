package com.multithreadedllc.prayercards.`import`

import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddPrayer
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddRequest
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddSaver
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddTarget
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.prayers.prayerTestTag
import com.multithreadedllc.prayercards.settings.DiagnosticLog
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * Confirm Import over a Home that stands in for the real one. Each test has a database of its own, seeds
 * cards named for it, starts on Home and opens the screen on a draft of its own payload.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ConfirmImportViewTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ConfirmImportViewTests-${testName.methodName}")

    private val draftFile: File
        get() = directory.resolve("confirm-import-draft.json")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    private val app: @Composable () -> Unit = {
        CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
            PracticingPrayerTheme {
                AppShell(
                    phase = AppServices.Phase.Open,
                    databaseGeneration = 0,
                    onTryAgain = {},
                    entries = { current ->
                        navigator = current
                        entry(AppTab.Home) {
                            ListScaffold(state = ListContentState.Empty(title = HOME)) {}
                        }
                        confirmImportEntry(services, current)
                    },
                )
            }
        }
    }

    @Before
    fun openDatabase() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.Success),
        )
        runBlocking { withTimeout(TIMEOUT) { services.open().join() } }
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    private fun named(name: String) = "$name ${testName.methodName.take(38)}"

    @Test
    fun aDuplicateMovesOutAndAddPutsItBackForSave() {
        val cardId = card(named("Sarah"), prayer = named("Healing"))
        show()
        open(share(named("Family"), named("HEALING"), named("Travel")))

        compose.onNodeWithText(CONFIRM_IMPORT).assertIsDisplayed()
        assertEquals(named("Family"), text(CARD_TITLE))
        assertEquals(named("HEALING"), text(TITLE))
        choose(EXISTING_CARD)
        compose.onNodeWithContentDescription("$CARD, None").assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        pick(named("Sarah"))

        waitForSave()
        scrollTo("wont-be-added")
        compose.onNodeWithText("Already on This Card (1)").assertExists()
        compose.onNodeWithText("These won't be added.").assertExists()
        compose.onNodeWithContentDescription("Add ${named("HEALING")}").performScrollTo().performClick()

        compose.waitUntilAtLeastOneExists(hasText("Added ${named("HEALING")}"), TIMEOUT)
        compose.onNodeWithText("Already on This Card (1)").assertDoesNotExist()
        assertEquals(named("HEALING"), text(TITLE, at = 0))
        compose.onNodeWithText(SAVE).assertIsEnabled().performClick()

        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("2 prayers saved"), TIMEOUT)
        val expected = listOf(named("Healing"), named("Travel"), named("HEALING"))
        assertEquals(expected.sorted(), prayers(cardId).sorted())
        compose.waitUntil(TIMEOUT) { !draftFile.exists() }
    }

    @Test
    fun aShareThatIsAllOnTheCardCannotBeSaved() {
        card(named("Sarah"), prayer = named("Healing"))
        show()
        open(SharePayload.Request(SharedPrayer(named("Healing"), null)))
        choose(EXISTING_CARD)
        pick(named("Sarah"))

        val everything = hasText("Everything in this share is already on ${named("Sarah")}.")
        compose.waitUntilAtLeastOneExists(everything, TIMEOUT)
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()

        choose(NEW_CARD)

        compose.waitUntilDoesNotExist(everything, TIMEOUT)
        assertEquals(named("Healing"), text(TITLE))
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun anUnchangedScreenClosesAtOnceAndAChangedOneAsks() {
        show()
        open(share(named("Family"), named("Healing")))
        close()
        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        compose.waitUntil(TIMEOUT) { !draftFile.exists() }

        open(share(named("Family"), named("Healing")))
        back()
        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        compose.waitUntil(TIMEOUT) { !draftFile.exists() }

        open(share(named("Family"), named("Healing")))
        choose(EXISTING_CARD)
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        compose.onNodeWithText(KEEP).performClick()

        back()
        compose.onNodeWithText(DISCARD).performClick()
        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        compose.waitUntil(TIMEOUT) { !draftFile.exists() }
        assertTrue(cards().none { it.title == named("Family") })
    }

    @Test
    fun theFormSurvivesRecreation() {
        card(named("Sarah"), prayer = named("Healing"))
        show()
        open(share(named("Family"), named("Healing"), named("Travel")))
        type(TITLE, named("Edited"), at = 1)
        choose(EXISTING_CARD)
        pick(named("Sarah"))
        waitForSave()

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(ADD_TO), TIMEOUT)
        compose.onNodeWithContentDescription("$CARD, ${named("Sarah")}").assertIsDisplayed()
        assertEquals(named("Edited"), text(TITLE, at = 1))
        scrollTo("wont-be-added")
        compose.onNodeWithText("Already on This Card (1)").assertExists()
        compose.onNodeWithContentDescription("Add ${named("Healing")}").assertExists()
    }

    @Test
    fun aLongShareComposesAPrayerOnlyWhenScrolledTo() {
        show()
        open(share(named("Many"), *Array(100) { "Shared $it" }))
        compose.onNodeWithText("Prayer 100").assertDoesNotExist()
        type(TITLE, named("First"))

        scrollTo(99)
        compose.onNodeWithText("Prayer 100").assertIsDisplayed()
        scrollTo(0)

        assertEquals(named("First"), text(TITLE))
    }

    @Test
    fun theSavedStateOfALargeShareHoldsNoneOfItsText() {
        val notes = "n".repeat(10_000)
        show()
        open(SharePayload.Card(named("Large"), List(100) { SharedPrayer("Shared $it", notes) }))
        type(TITLE, named("First"))

        var size = 0
        compose.activityRule.scenario.onActivity { activity ->
            val state = Bundle()
            instrumentation.callActivityOnSaveInstanceState(activity, state)
            val parcel = Parcel.obtain()
            parcel.writeBundle(state)
            size = parcel.dataSize()
            parcel.recycle()
        }

        assertTrue("The saved state is $size bytes", size < 100_000)
    }

    @Test
    fun aMissingDraftClosesTheScreenAndWritesNothing() {
        show()
        val before = cards().size

        compose.runOnIdle { navigator.open(EditorRoute.ConfirmImport(named("gone"))) }

        compose.waitUntilDoesNotExist(hasText(CONFIRM_IMPORT), TIMEOUT)
        compose.onNodeWithText(HOME).assertIsDisplayed()
        assertEquals(before, cards().size)
    }

    @Test
    fun untilTheDraftIsReadOnlyCloseAndAProgressIndicatorShow() {
        compose.setContent { PracticingPrayerTheme { ConfirmImportLoading(onClose = {}) } }

        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
        compose.onNodeWithText(CONFIRM_IMPORT).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun share(title: String, vararg prayers: String) =
        SharePayload.Card(title, prayers.map { SharedPrayer(it, null) })

    private fun card(title: String, prayer: String): Long {
        val cardId = CardMutations(database, preferences).create(CardDraft(title, 0), now).id
        val request = QuickAddRequest(QuickAddTarget.ExistingCard(cardId), listOf(QuickAddPrayer(prayer)))
        QuickAddSaver(database).save(request, now)
        return cardId
    }

    private fun open(payload: SharePayload) {
        val id = runBlocking { withTimeout(TIMEOUT) { services.importDrafts.create(payload) } }
        compose.runOnIdle { navigator.open(EditorRoute.ConfirmImport(id)) }
        compose.waitUntilAtLeastOneExists(hasText(ADD_TO), TIMEOUT)
        compose.waitForIdle()
    }

    private fun choose(addTo: String) {
        scrollTo("target")
        compose.onNode(hasText(addTo) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun pick(card: String) {
        compose.onNodeWithContentDescription("$CARD, None").performClick()
        val row = hasText(card) and isSelectable()
        compose.waitUntilAtLeastOneExists(row, TIMEOUT)
        compose.onNode(row).performClick()
        compose.waitUntilDoesNotExist(hasText("Select Card"), TIMEOUT)
        compose.waitForIdle()
    }

    /** Save comes on once the chosen card's prayers are matched. */
    private fun waitForSave() = compose.waitUntilAtLeastOneExists(hasText(SAVE) and isEnabled(), TIMEOUT)

    private fun scrollTo(key: Any) = compose.onNode(hasScrollToKeyAction()).performScrollToKey(key)

    /** The field [label] of the target, or of the prayer with the entry ID [at], which the list scrolls to. */
    private fun field(label: String, at: Int): SemanticsNodeInteraction {
        val field = hasSetTextAction() and hasText(label)
        if (label == CARD_TITLE) {
            scrollTo("target")
            return compose.onNode(field)
        }
        scrollTo(at)
        return compose.onNode(field and hasAnyAncestor(hasTestTag(prayerTestTag(at))))
    }

    /** Sets the text with no focus, so that no keyboard takes the next Back. */
    private fun type(label: String, text: String, at: Int = 0) {
        field(label, at).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun text(label: String, at: Int = 0): String =
        field(label, at).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun close() = compose.onNodeWithContentDescription("Close").performClick()

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun cards(): List<PrayerCardRecord> = database.read { PrayerCardRecord.fetchAll(it) }

    private fun prayers(cardId: Long): List<String> =
        PrayerStore(database).prayers(cardId).map { it.record.title }

    private companion object {
        const val HOME = "Confirm Import test home"
        const val CONFIRM_IMPORT = "Confirm Import"
        const val ADD_TO = "Add To"
        const val NEW_CARD = "New Card"
        const val EXISTING_CARD = "Existing Card"
        const val CARD = "Card"
        const val CARD_TITLE = "Card Title"
        const val TITLE = "Title"
        const val SAVE = "Save"
        const val DISCARD = "Discard Changes"
        const val KEEP = "Keep Editing"
        const val TIMEOUT = 10_000L
    }
}
