package com.multithreadedllc.prayercards.prayers

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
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
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddSaver
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val CARD_TITLE = "Card Title"

// The Quick Add form is also Confirm Import's, so its tests use these too.

internal fun ComposeTestRule.scrollTo(key: Any) = onNode(hasScrollToKeyAction()).performScrollToKey(key)

/** The field [label] of the target, or of the prayer with the entry ID [at], which the list scrolls to. */
internal fun ComposeTestRule.field(label: String, at: Int = 0): SemanticsNodeInteraction {
    val field = hasSetTextAction() and hasText(label)
    if (label == CARD_TITLE) {
        scrollTo("target")
        return onNode(field)
    }
    scrollTo(at)
    return onNode(field and hasAnyAncestor(hasTestTag(prayerTestTag(at))))
}

/** Sets the text with no focus, so that no keyboard takes the next Back. */
internal fun ComposeTestRule.type(label: String, text: String, at: Int = 0) {
    field(label, at).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
    waitForIdle()
}

internal fun ComposeTestRule.text(label: String, at: Int = 0): String =
    field(label, at).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

/**
 * Quick Add over a Home that stands in for the real one. Each test has a database of its own, seeds cards
 * and collections named for it, starts on Home and opens the form by its key.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class QuickAddViewTests {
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
        get() = instrumentation.targetContext.cacheDir.resolve("QuickAddViewTests-${testName.methodName}")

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
                        quickAddEntry(services, current)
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
    fun aPrayerGoesToTheQuickAddCardAndTheFormCloses() {
        show()
        open()

        compose.onNodeWithText(QUICK_ADD).assertIsDisplayed()
        compose.onNodeWithText(ADD_TO).assertIsDisplayed()
        compose.onNodeWithContentDescription("$CARD, $QUICK_ADD").assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()

        compose.type(TITLE, named("Healing"))
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Prayer saved"), TIMEOUT)
        assertEquals(listOf(named("Healing") to null), prayers(checkNotNull(quickAddCardId())))
    }

    @Test
    fun aNewCardInACollectionTakesEveryPrayerWithATitle() {
        val boxId = CollectionStore(database).create(named("Church"), now).id
        show()
        open()
        choose(NEW_CARD)

        compose.type(TITLE, named("First"))
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.type(CARD_TITLE, named("Family"))
        compose.onNodeWithTag(COLLECTION_FIELD).performScrollTo().performClick()
        val church = hasText(named("Church")) and hasClickAction() and hasAnyAncestor(isPopup())
        compose.waitUntilAtLeastOneExists(church, TIMEOUT)
        compose.onNode(church).performClick()
        addPrayer()
        compose.type(TITLE, named("Second"), at = 1)
        compose.type(DETAILS, "Soon", at = 1)
        addPrayer()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("2 prayers saved"), TIMEOUT)
        val card = cards().single { it.title == named("Family") }
        assertEquals(boxId, card.boxId)
        assertEquals(listOf(named("First") to null, named("Second") to "Soon"), prayers(card.id))
        assertNull(quickAddCardId())
    }

    @Test
    fun aPrayerGoesToTheCardPickedInSelectCard() {
        val cardId = CardMutations(database, preferences).create(CardDraft(named("Sarah"), 0), now).id
        show()
        open()

        compose.onNodeWithContentDescription("$CARD, $QUICK_ADD").performClick()
        val row = hasText(named("Sarah")) and isSelectable()
        compose.waitUntilAtLeastOneExists(row, TIMEOUT)
        compose.onNode(row).performClick()

        compose.waitUntilDoesNotExist(hasText("Select Card"), TIMEOUT)
        compose.onNodeWithContentDescription("$CARD, ${named("Sarah")}").assertIsDisplayed()
        compose.type(TITLE, named("Healing"))
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        assertEquals(listOf(named("Healing") to null), prayers(cardId))
        assertNull(quickAddCardId())
    }

    @Test
    fun anUnlockFromSelectCardPicksTheCardAndKeepsTheTypedTextAndALockClearsIt() {
        val draft = CardDraft(named("Private"), 0, CardProtectionMode.LockedVisible)
        CardMutations(database, preferences).create(draft, now)
        show()
        open()
        compose.type(TITLE, named("Healing"))

        compose.onNodeWithContentDescription("$CARD, $QUICK_ADD").performClick()
        val row = hasContentDescription(LOCKED_ROW) and isSelectable()
        compose.waitUntilAtLeastOneExists(row, TIMEOUT)
        compose.onNodeWithText(named("Private")).assertDoesNotExist()
        compose.onNode(row).performClick()

        compose.waitUntilDoesNotExist(hasText("Select Card"), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasContentDescription("$CARD, ${named("Private")}"), TIMEOUT)
        assertEquals(named("Healing"), compose.text(TITLE))

        compose.runOnUiThread { services.confidential.relock() }

        compose.waitUntilAtLeastOneExists(hasContentDescription("$CARD, $QUICK_ADD"), TIMEOUT)
        compose.onNode(hasContentDescription(named("Private"), substring = true)).assertDoesNotExist()
        assertEquals(named("Healing"), compose.text(TITLE))
    }

    @Test
    fun prayersAreAddedAndRemovedAndTheLastOneStays() {
        show()
        open()

        compose.onNodeWithText("Prayer 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete Prayer 1").assertDoesNotExist()
        compose.type(TITLE, named("First"))
        addPrayer()
        compose.type(TITLE, named("Second"), at = 1)
        compose.onNodeWithContentDescription("Delete Prayer 2").assertExists()

        compose.scrollTo(0)
        compose.onNodeWithContentDescription("Delete Prayer 1").performScrollTo().performClick()

        compose.onNodeWithText("Prayer 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Delete Prayer 1").assertDoesNotExist()
        assertEquals(named("Second"), compose.text(TITLE, at = 1))
    }

    @Test
    fun anUnchangedFormClosesAtOnceAndAChangedOneAsks() {
        show()
        open()
        choose(NEW_CARD)
        close()
        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()

        open()
        compose.type(TITLE, named("Healing"))
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        compose.onNodeWithText(KEEP).performClick()
        assertEquals(named("Healing"), compose.text(TITLE))

        back()
        compose.onNodeWithText(DISCARD).performClick()
        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        assertNull(quickAddCardId())
    }

    @Test
    fun whatWasTypedSurvivesRecreation() {
        show()
        open()
        choose(NEW_CARD)
        compose.type(CARD_TITLE, named("Family"))
        compose.type(TITLE, named("First"))
        addPrayer()
        compose.type(TITLE, named("Second"), at = 1)

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(named("Second")), TIMEOUT)
        assertEquals(named("Family"), compose.text(CARD_TITLE))
        assertEquals(named("First"), compose.text(TITLE))
        assertEquals(named("Second"), compose.text(TITLE, at = 1))
        compose.onNodeWithText(SAVE).assertIsEnabled()
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
    }

    @Test
    fun aFailedSaveShowsCouldntSaveAndKeepsTheEntries() {
        showContent(state(saveFailure = ChangeFailure("The disk is full")))

        compose.onNodeWithText("Couldn't Save").assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(OK).assertIsDisplayed()
        compose.onNodeWithText("Typed").assertExists()
    }

    @Test
    fun aFailedReadShowsCantLoadCards() {
        showContent(state(readFailure = ChangeFailure("The database is busy")))

        compose.onNodeWithText("Can't Load Cards").assertIsDisplayed()
        compose.onNodeWithText("The database is busy").assertIsDisplayed()
        compose.onNodeWithText(OK).assertIsDisplayed()
    }

    @Test
    fun theFormTakesNoInputWhileItSaves() {
        showContent(state(isSaving = true))

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(EXISTING_CARD).assertIsNotEnabled()
        compose.onNodeWithContentDescription("$CARD, $QUICK_ADD").assertIsNotEnabled()
        // A disabled field offers no text action, so it is found by its text.
        compose.onNodeWithText("Typed").assertIsNotEnabled()
        compose.scrollTo("add-prayer")
        compose.onNodeWithText(ADD_PRAYER).assertIsNotEnabled()
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        CollectionStore(database).create("Neighbors and friends who asked us to keep praying", now)
        show()
        open()
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        compose.assertOnScreen(compose.onNodeWithContentDescription("Close"))
        compose.assertOnScreen(compose.onNodeWithText(SAVE))
        compose.onNodeWithContentDescription("$CARD, $QUICK_ADD").performScrollTo().assertIsDisplayed()
        // The two choices are one button with a menu at this size.
        compose.onNode(hasText(EXISTING_CARD) and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText(NEW_CARD) and hasAnyAncestor(isPopup())).performClick()
        compose.field(CARD_TITLE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(COLLECTION_FIELD).performScrollTo().assertIsDisplayed()
        addPrayer()
        compose.scrollTo(1)
        compose.onNodeWithContentDescription("Delete Prayer 2").performScrollTo().assertIsDisplayed()
        compose.field(DETAILS, at = 1).performScrollTo().assertIsDisplayed()
        compose.scrollTo("add-prayer")
        compose.onNodeWithText(ADD_PRAYER).performScrollTo().assertIsDisplayed()
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun state(
        isSaving: Boolean = false,
        saveFailure: ChangeFailure? = null,
        readFailure: ChangeFailure? = null,
    ) = QuickAddState(
        addTo = QuickAddTo.ExistingCard,
        entries = listOf(QuickAddEntry(0, "Typed")),
        startingEntries = listOf(QuickAddText(0, "", "")),
        preselectsSystemCard = true,
        isSaving = isSaving,
        saveFailure = saveFailure,
        readFailure = readFailure,
    )

    private fun showContent(state: QuickAddState) = compose.setContent {
        PracticingPrayerTheme {
            QuickAddContent(
                title = QUICK_ADD,
                state = state,
                cardTitle = rememberTextFieldState(),
                onAddToChange = {},
                onCollectionChange = {},
                onPickCard = {},
                onAddPrayer = {},
                onRemovePrayer = {},
                onSave = {},
                onDismissSaveFailure = {},
                onDismissReadFailure = {},
                onClose = {},
            )
        }
    }

    private fun open() {
        compose.runOnIdle { navigator.open(EditorRoute.QuickAdd) }
        compose.waitUntilAtLeastOneExists(hasText(ADD_TO), TIMEOUT)
        compose.waitForIdle()
    }

    private fun choose(addTo: String) {
        compose.onNode(hasText(addTo) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun addPrayer() {
        compose.scrollTo("add-prayer")
        compose.onNodeWithText(ADD_PRAYER).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun close() = compose.onNodeWithContentDescription("Close").performClick()

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun quickAddCardId(): Long? = QuickAddSaver(database).systemCard()?.card?.id

    private fun cards(): List<PrayerCardRecord> = database.read { PrayerCardRecord.fetchAll(it) }

    private fun prayers(cardId: Long): List<Pair<String, String?>> =
        PrayerStore(database).prayers(cardId).map { it.record.title to it.record.details }

    private companion object {
        const val HOME = "Quick Add test home"
        const val COLLECTION_FIELD = "collection-field"
        const val QUICK_ADD = "Quick Add"
        const val ADD_TO = "Add To"
        const val NEW_CARD = "New Card"
        const val EXISTING_CARD = "Existing Card"
        const val CARD = "Card"
        const val TITLE = "Title"
        const val DETAILS = "Details"
        const val ADD_PRAYER = "Add Prayer"
        const val SAVE = "Save"
        const val OK = "OK"
        const val DISCARD = "Discard Changes"
        const val KEEP = "Keep Editing"
        const val LOCKED_ROW = "Protected, locked"
        const val TIMEOUT = 10_000L
    }
}
