package com.multithreadedllc.prayercards.`import`

import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.cards.cardDetailEntries
import com.multithreadedllc.prayercards.cards.cardsEntry
import com.multithreadedllc.prayercards.cards.collectionCardsEntry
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
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddPrayer
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddRequest
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddSaver
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddTarget
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.prayers.QuickAddContent
import com.multithreadedllc.prayercards.prayers.QuickAddEntry
import com.multithreadedllc.prayercards.prayers.QuickAddState
import com.multithreadedllc.prayercards.prayers.QuickAddTo
import com.multithreadedllc.prayercards.prayers.assertShownInFull
import com.multithreadedllc.prayercards.prayers.field
import com.multithreadedllc.prayercards.prayers.scrollTo
import com.multithreadedllc.prayercards.prayers.text
import com.multithreadedllc.prayercards.prayers.type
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
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * Confirm Import over a Home that stands in for the real one, with the pages of Cards that a save opens.
 * Each test has a database of its own, seeds cards named for it, starts on Home and opens the screen on a
 * draft of its own payload.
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
                        cardsEntry(services, current)
                        collectionCardsEntry(services, current)
                        cardDetailEntries(services, current)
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
        assertEquals(named("Family"), compose.text(CARD_TITLE))
        assertEquals(named("HEALING"), compose.text(TITLE))
        choose(EXISTING_CARD)
        compose.onNodeWithContentDescription("$CARD, None").assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        pick(named("Sarah"))

        waitForSave()
        compose.scrollTo("wont-be-added")
        compose.onNodeWithText("Already on This Card (1)").assertExists()
        compose.onNodeWithText("These won't be added.").assertExists()
        compose.onNodeWithContentDescription("Add ${named("HEALING")}").performScrollTo().performClick()

        assertSpokenOnceAndShown("Added ${named("HEALING")}")
        compose.onNodeWithText("Already on This Card (1)").assertDoesNotExist()
        assertEquals(named("HEALING"), compose.text(TITLE, at = 0))
        compose.onNodeWithText(SAVE).assertIsEnabled().performClick()

        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        assertSpokenOnceAndShown("2 prayers saved")
        awaitOpenCard(named("Sarah"), LOOSE)
        listOf(named("Healing"), named("Travel"), named("HEALING")).forEach {
            compose.waitUntilAtLeastOneExists(hasText(it), TIMEOUT)
        }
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
        assertEquals(named("Healing"), compose.text(TITLE))
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun deletingAnAddedBackPrayerReturnsItAndSaysSo() {
        card(named("Sarah"), prayer = named("Healing"))
        show()
        open(SharePayload.Request(SharedPrayer(named("Healing"), null)))
        compose.onNodeWithContentDescription("Delete Prayer 1").assertDoesNotExist()
        choose(EXISTING_CARD)
        pick(named("Sarah"))
        val everything = hasText("Everything in this share is already on ${named("Sarah")}.")
        compose.waitUntilAtLeastOneExists(everything, TIMEOUT)
        compose.scrollTo("wont-be-added")
        compose.onNodeWithContentDescription("Add ${named("Healing")}").performScrollTo().performClick()
        compose.waitUntilDoesNotExist(everything, TIMEOUT)

        compose.scrollTo(0)
        compose.onNodeWithContentDescription("Delete Prayer 1").performScrollTo().performClick()

        val returned = "Returned ${named("Healing")} to Already on this card"
        compose.waitUntilAtLeastOneExists(hasContentDescription(returned), TIMEOUT)
        compose.onNode(hasContentDescription(returned))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        compose.onNodeWithText(returned, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.scrollTo("everything-on-card")
        compose.onNode(everything).assertIsDisplayed()
        compose.onNodeWithText("Already on This Card (1)").assertExists()
        compose.onNodeWithContentDescription("Add ${named("Healing")}").assertExists()
        compose.scrollTo("add-prayer")
        compose.onNodeWithText("Add Prayer").assertIsEnabled()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
    }

    @Test
    fun anAddedBackPrayerCannotBeDeletedWhileASaveRuns() {
        val state = QuickAddState(
            addTo = QuickAddTo.ExistingCard,
            entries = listOf(QuickAddEntry(0, "First")),
            addedBack = setOf(0),
            startingEntries = emptyList(),
            pickedCardId = 1,
            pickedCardTitle = "Family",
            isSaving = true,
        )
        compose.setContent {
            PracticingPrayerTheme {
                QuickAddContent(
                    title = CONFIRM_IMPORT,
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

        compose.scrollTo(0)
        compose.onNodeWithContentDescription("Delete Prayer 1").assertIsNotEnabled()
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
        compose.onNodeWithText(HOME).assertIsDisplayed()
    }

    @Test
    fun leavingSelectCardReturnsToTheScreenAndKeepsItsDraft() {
        card(named("Sarah"), prayer = named("Rest"))
        show()
        open(share(named("Family"), named("Healing")))
        compose.type(TITLE, named("Edited"))
        choose(EXISTING_CARD)

        listOf({ compose.onNodeWithContentDescription("Navigate up").performClick(); Unit }, ::back).forEach { leave ->
            compose.onNodeWithContentDescription("$CARD, None").performClick()
            compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)

            leave()

            compose.waitUntilAtLeastOneExists(hasText(ADD_TO), TIMEOUT)
            compose.onNodeWithText(DISCARD).assertDoesNotExist()
            compose.onNodeWithContentDescription("$CARD, None").assertIsDisplayed()
            assertTrue(draftFile.exists())
        }
        assertEquals(named("Edited"), compose.text(TITLE))
    }

    @Test
    fun savingANewCardOpensItAndBackGoesToItsCardList() {
        card(named("Other"), prayer = named("Rest"))
        show()
        open(share(named("Family"), named("Healing")))

        compose.onNodeWithText(SAVE).performClick()

        assertSpokenOnceAndShown("Prayer saved")
        awaitOpenCard(named("Family"), LOOSE)
        compose.waitUntilAtLeastOneExists(hasText(named("Healing")), TIMEOUT)

        back()

        compose.waitUntilDoesNotExist(header(named("Family"), LOOSE), TIMEOUT)
        compose.waitUntilAtLeastOneExists(listed(named("Other")), TIMEOUT)
        compose.onNode(listed(named("Family"))).assertExists()
        compose.onNodeWithText(HOME).assertDoesNotExist()
    }

    @Test
    fun aProtectedCardSavedWhileUnlockedOpens() {
        val box = lockedCollection(named("Box"))
        show()
        unlock()
        open(share(named("Family"), named("Healing")))
        chooseCollection(box = named("Box"), isLocked = false)

        compose.onNodeWithText(SAVE).performClick()

        awaitOpenCard(named("Family"), named("Box"))
        assertTrue(cards().any { it.title == named("Family") && it.boxId == box })
    }

    @Test
    fun aProtectedCardSavedWhileLockedOpensNothing() {
        val box = lockedCollection(named("Box"))
        show()
        open(share(named("Family"), named("Healing")))
        chooseCollection(box = named("Box"))

        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(ADD_TO), TIMEOUT)
        assertSpokenOnceAndShown("Prayer saved")
        compose.onNodeWithText(HOME).assertIsDisplayed()
        compose.onNodeWithText(named("Family"), substring = true).assertDoesNotExist()
        compose.onNodeWithText(named("Box"), substring = true).assertDoesNotExist()
        assertTrue(cards().any { it.title == named("Family") && it.boxId == box })
    }

    @Test
    fun theFormSurvivesRecreation() {
        card(named("Sarah"), prayer = named("Healing"))
        show()
        open(share(named("Family"), named("Healing"), named("Travel")))
        compose.type(TITLE, named("Edited"), at = 1)
        choose(EXISTING_CARD)
        pick(named("Sarah"))
        waitForSave()

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(ADD_TO), TIMEOUT)
        compose.onNodeWithContentDescription("$CARD, ${named("Sarah")}").assertIsDisplayed()
        assertEquals(named("Edited"), compose.text(TITLE, at = 1))
        compose.scrollTo("wont-be-added")
        compose.onNodeWithText("Already on This Card (1)").assertExists()
        compose.onNodeWithContentDescription("Add ${named("Healing")}").assertExists()
    }

    @Test
    fun aLongShareComposesAPrayerOnlyWhenScrolledTo() {
        show()
        open(share(named("Many"), *Array(100) { "Shared $it" }))
        compose.onNodeWithText("Prayer 100").assertDoesNotExist()
        compose.type(TITLE, named("First"))

        compose.scrollTo(99)
        compose.onNodeWithText("Prayer 100").assertIsDisplayed()
        compose.scrollTo(0)

        assertEquals(named("First"), compose.text(TITLE))
    }

    @Test
    fun theSavedStateOfALargeShareHoldsNoneOfItsText() {
        val notes = "n".repeat(10_000)
        show()
        open(SharePayload.Card(named("Large"), List(100) { SharedPrayer("Shared $it", notes) }))
        compose.type(TITLE, named("First"))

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

    @Test
    fun theHeadingsAndADuplicateRowReadAsTheyShould() {
        card(named("Sarah"), prayer = named("Healing"))
        show()
        open(share(named("Family"), named("Healing"), named("Travel")))
        choose(EXISTING_CARD)
        pick(named("Sarah"))
        waitForSave()

        compose.scrollTo("target")
        compose.onNodeWithText(ADD_TO).assert(isHeading)
        // The second shared prayer, which is the first of the form now.
        compose.scrollTo(1)
        compose.onNodeWithText("Prayer 1").assert(isHeading)
        compose.scrollTo("wont-be-added")

        val heading = compose.onNodeWithText("Already on This Card (1)").assert(isHeading)
        val row = compose.onNode(hasText(named("Healing")) and hasText("Already on this card"))
            .assert(!hasClickAction())
        compose.onNodeWithContentDescription("Add ${named("Healing")}")
            .assert(hasClickAction() and !hasText("Already on this card"))
        val note = compose.onNodeWithText("These won't be added.")
        assertTrue(top(heading) < top(row))
        assertTrue(top(row) < top(note))
    }

    @Test
    fun aShareWithNoPrayersOffersAddPrayerAndNoSave() {
        show()
        open(SharePayload.Card(named("Empty"), emptyList()))

        compose.scrollTo("add-prayer")
        compose.onNodeWithText("Add Prayer").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Prayer 1").assertDoesNotExist()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
    }

    @Test
    fun eachAddButtonReadsAsOffWhileASaveRuns() {
        val state = QuickAddState(
            addTo = QuickAddTo.ExistingCard,
            entries = emptyList(),
            alreadyOnCard = listOf(QuickAddEntry(0, "First"), QuickAddEntry(1, "Second")),
            startingEntries = emptyList(),
            pickedCardId = 1,
            pickedCardTitle = "Family",
            isSaving = true,
        )
        compose.setContent {
            PracticingPrayerTheme {
                QuickAddContent(
                    title = CONFIRM_IMPORT,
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
                    extra = { alreadyOnCardItems(it) {} },
                )
            }
        }

        listOf("First", "Second").forEach {
            compose.scrollTo("duplicate-${if (it == "First") 0 else 1}")
            compose.onNodeWithContentDescription("Add $it").assertIsNotEnabled()
        }
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheTitleWrapsInFull() {
        show()
        open(share(named("Family"), named("Healing")))

        compose.assertShownInFull(CONFIRM_IMPORT, compose.onNodeWithText(CONFIRM_IMPORT, useUnmergedTree = true))
    }

    /** The snackbar shows [message] with nothing for TalkBack there, so the announcer is the one voice. */
    private fun assertSpokenOnceAndShown(message: String) {
        compose.waitUntilAtLeastOneExists(hasContentDescription(message), TIMEOUT)
        compose.onAllNodes(hasContentDescription(message)).assertCountEquals(1)
        compose.onNode(hasContentDescription(message))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasText(message), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(message, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(message).assertDoesNotExist()
    }

    private fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().positionInRoot.y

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

    private fun lockedCollection(name: String): Long {
        val store = CollectionStore(database)
        val id = store.create(name, now).id
        store.setProtection(id, true, CardProtectionMode.LockedVisible, now, ownerVerified = false)
        return id
    }

    private fun unlock() {
        compose.runOnUiThread { services.confidential.toggle() }
        compose.waitUntil(TIMEOUT) { services.confidential.isUnlocked.value }
    }

    /** Puts the new card in [box], which the menu names as locked while it [isLocked]. */
    private fun chooseCollection(box: String, isLocked: Boolean = true) {
        compose.scrollTo("target")
        compose.onNodeWithTag("collection-field").performClick()
        val item = (if (isLocked) hasContentDescription("$box, locked") else hasText(box)) and hasClickAction()
        compose.waitUntilAtLeastOneExists(item, TIMEOUT)
        compose.onNode(item).performClick()
        compose.waitForIdle()
    }

    /** The heading of the opened card's page. */
    private fun header(card: String, collection: String) =
        hasContentDescription("$card, $collection", substring = true)

    /** A card's row in its collection. */
    private fun listed(card: String) = hasContentDescription("$card, ", substring = true)

    private fun awaitOpenCard(card: String, collection: String) {
        compose.waitUntilAtLeastOneExists(header(card, collection), TIMEOUT)
        compose.waitForIdle()
    }

    private fun open(payload: SharePayload) {
        val id = runBlocking { withTimeout(TIMEOUT) { services.importDrafts.create(payload) } }
        compose.runOnIdle { navigator.open(EditorRoute.ConfirmImport(id)) }
        compose.waitUntilAtLeastOneExists(hasText(ADD_TO), TIMEOUT)
        compose.waitForIdle()
    }

    private fun choose(addTo: String) {
        compose.scrollTo("target")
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
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()

        const val HOME = "Confirm Import test home"
        const val LOOSE = "Loose Cards"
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
        val isHeading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
    }
}
