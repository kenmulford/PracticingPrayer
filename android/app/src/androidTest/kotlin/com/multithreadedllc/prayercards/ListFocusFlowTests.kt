package com.multithreadedllc.prayercards

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tags.TagRows
import com.multithreadedllc.prayercards.tags.TagsActions
import com.multithreadedllc.prayercards.tags.TagsContent
import com.multithreadedllc.prayercards.tags.TagsUiState
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private const val SETTLE_MILLIS = 300L

private const val LONG_ENOUGH_MILLIS = 2_000L

/** Stands in for TalkBack, which no test turns on: it says what TalkBack's focus is on. */
private class FakeScreenReader : ScreenReader {
    override var isOn = true
    var focused: String? = null

    /** Whether the focus is gone once it is read, as it is when its row leaves the screen. */
    var isLostOnRead = false

    override fun focusedName(): String? = focused.also { if (isLostOnRead) focused = null }

    fun holdsUntilRead(name: String) {
        focused = name
        isLostOnRead = true
    }
}

/**
 * Where TalkBack's focus goes as lists reload and pages, dialogs, sheets and menus close. Compose shows it as
 * input focus, which TalkBack follows.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ListFocusFlowTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val reader = FakeScreenReader()
    private lateinit var services: AppServices
    private var state by mutableStateOf(TagsUiState())

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ListFocusFlowTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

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
            isOnboardingSuppressed = true,
            authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.Success),
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun aRowKeepsFocusThroughAReloadThatMovesItOffTheScreen() {
        val ids = (1L..40L).toList()
        showTags(loaded(ids))

        reader.holdsUntilRead(tagStop(2))
        compose.runOnIdle { state = TagsUiState() }
        compose.waitForIdle()
        compose.runOnIdle { state = loaded(ids - 2L + 2L) }

        awaitFocus(tagStop(2))
    }

    @Test
    fun theListKeepsItsPlaceWhenItsFirstRowMoves() {
        val ids = (1L..40L).toList()
        val list = LazyListState()
        showTags(loaded(ids), list)

        reader.holdsUntilRead(tagStop(2))
        compose.runOnIdle { state = loaded(ids - 1L + 1L) }

        awaitFocus(tagStop(2))
        compose.runOnIdle { assertEquals(0, list.firstVisibleItemIndex) }
    }

    @Test
    fun aRemovedRowHandsFocusToTheRowThatMovedUp() {
        showTags(loaded(listOf(1, 2, 3)))

        reader.holdsUntilRead(tagStop(2))
        compose.runOnIdle { state = loaded(listOf(1, 3)) }

        awaitFocus(tagStop(3))
    }

    @Test
    fun theOnlyRowLeavingHandsFocusToTheWordsOfTheEmptyList() {
        showTags(loaded(listOf(1)))

        reader.holdsUntilRead(tagStop(1))
        compose.runOnIdle { state = loaded(emptyList()) }

        awaitFocus(STATE_WORDS)
    }

    @Test
    fun aFailedReloadHandsFocusFromARowToItsMessage() {
        showTags(loaded(listOf(1, 2)))

        reader.holdsUntilRead(tagStop(2))
        compose.runOnIdle { state = TagsUiState(TagRows.Failed) }

        awaitFocus(STATE_WORDS)
    }

    @Test
    fun aFirstReadAndFocusOffTheRowsMoveNothing() {
        reader.focused = tagStop(2)
        showTags(TagsUiState())
        compose.runOnIdle { state = loaded(listOf(1, 2, 3)) }
        assertNothingTakesFocus()

        reader.focused = "new-tag"
        compose.runOnIdle { state = loaded(listOf(1, 3)) }
        assertNothingTakesFocus()
    }

    @Test
    fun aCancelledDialogReturnsFocusToItsRow() {
        showTags(loaded(listOf(1, 2, 3)))

        reader.focused = tagStop(2)
        compose.runOnIdle { state = state.copy(deletingId = 2) }
        awaitCover()
        compose.onNode(button(R.string.cancel)).performClick()

        awaitFocus(tagStop(2))
    }

    @Test
    fun aFailedChangeReturnsFocusToItsRowAfterOk() {
        showTags(loaded(listOf(1, 2, 3)))

        reader.focused = tagStop(3)
        compose.runOnIdle { state = state.copy(failure = ChangeFailure("The disk is full")) }
        awaitCover()
        compose.onNode(button(R.string.ok)).performClick()

        awaitFocus(tagStop(3))
    }

    @Test
    fun aMenuClosedWithBackReturnsFocusToItsRow() {
        showTags(loaded(listOf(1, 2, 3)))

        reader.focused = tagStop(2)
        compose.onNodeWithTag(tagStop(2)).performTouchInput { longClick() }
        awaitCover()
        back()

        awaitFocus(tagStop(2))
    }

    @Test
    fun withTalkBackOffNothingTakesFocus() {
        reader.isOn = false
        reader.focused = tagStop(22)
        val ids = (1L..40L).toList()
        val list = LazyListState()
        showTags(loaded(ids), list)
        scrollTo(list, 20)

        compose.runOnIdle { state = state.copy(deletingId = 22) }
        awaitWindowFocus(false)
        compose.onNode(button(R.string.cancel)).performClick()
        awaitWindowFocus(true)
        compose.runOnIdle { state = loaded(ids - 22L) }

        assertNothingTakesFocus()
        assertAt(list, 20)
    }

    @Test
    fun goingBackFromATagsPageReturnsFocusToItsRow() {
        val tag = addTag("Family")
        addPrayer(addCard(), "Peace", listOf(tag))
        startOnHome()
        choose(R.string.tags)
        await(hasTestTag(tagStop(tag)))

        reader.focused = tagStop(tag)
        compose.onNodeWithTag(tagStop(tag)).performClick()
        await(hasText(named("Peace")))
        reader.focused = null
        back()

        awaitFocus(tagStop(tag))
    }

    @Test
    fun deletingATagHandsFocusToTheTagThatMovedUp() {
        val first = addTag("Able")
        val second = addTag("Baker")
        startOnHome()
        choose(R.string.tags)
        await(hasTestTag(tagStop(first)))

        reader.focused = tagStop(first)
        compose.onNodeWithTag(tagStop(first)).performCustomAccessibilityActionWithLabel(string(R.string.delete_tag))
        awaitCover()
        compose.onNode(button(R.string.delete_tag)).performClick()

        compose.waitUntilDoesNotExist(hasTestTag(tagStop(first)), TIMEOUT_MILLIS)
        awaitFocus(tagStop(second))
    }

    @Test
    fun closingTheFilterSheetReturnsFocusToItsButton() {
        addPrayer(addCard(), "Peace", listOf(addTag("Family")))
        startOnHome()
        choose(R.string.prayers)
        await(hasTestTag("tag-filter") and isEnabled())

        reader.focused = "tag-filter"
        compose.onNodeWithTag("tag-filter").performClick()
        awaitCover()
        back()

        awaitFocus("tag-filter")
    }

    @Test
    fun markingTheOnlyPrayerAnsweredHandsFocusToTheAnsweredLine() {
        assumeOnePane()
        val box = CollectionStore(database).create("Room", LocalDateTime.now()).id
        val card = addCard("Sarah", box)
        val prayer = addPrayer(card, "Rest")
        startOnHome()
        openCollection(box)
        compose.onNodeWithTag(cardStop(card)).performClick()
        await(hasTestTag(prayerStop(prayer)))

        reader.focused = prayerStop(prayer)
        compose.onNodeWithTag(prayerStop(prayer))
            .performCustomAccessibilityActionWithLabel(string(R.string.mark_answered))

        awaitFocus("answered")
    }

    @Test
    fun closingCardSelectionReturnsFocusToTheLongPressedCard() {
        assumeOnePane()
        val box = CollectionStore(database).create("Kin", LocalDateTime.now()).id
        addCard("Able", box)
        val second = addCard("Baker", box)
        startOnHome()
        openCollection(box)

        compose.onNodeWithTag(cardStop(second)).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(string(R.string.close)).performClick()

        awaitFocus(cardStop(second))
    }

    @Test
    fun aDeletedRowKeepsTheListWhereItWasScrolled() {
        val ids = (1L..40L).toList()
        val list = LazyListState()
        showTags(loaded(ids), list)
        scrollTo(list, 20)

        reader.holdsUntilRead(tagStop(23))
        compose.runOnIdle { state = loaded(ids - 23L) }

        awaitFocus(tagStop(24))
        assertAt(list, 20)
    }

    @Test
    fun aCancelledDialogAMenuAndAFailedChangeKeepTheListWhereItWasScrolled() {
        val list = LazyListState()
        showTags(loaded((1L..40L).toList()), list)
        scrollTo(list, 20)

        reader.focused = tagStop(23)
        compose.runOnIdle { state = state.copy(deletingId = 23) }
        awaitCover()
        compose.onNode(button(R.string.cancel)).performClick()
        awaitFocus(tagStop(23))
        assertAt(list, 20)

        reader.focused = tagStop(23)
        compose.runOnIdle { state = state.copy(failure = ChangeFailure("The disk is full")) }
        awaitCover()
        compose.onNode(button(R.string.ok)).performClick()
        awaitWindowFocus(true)
        awaitFocus(tagStop(23))
        assertAt(list, 20)

        reader.focused = tagStop(23)
        compose.onNodeWithTag(tagStop(23)).performTouchInput { longClick() }
        awaitCover()
        back()
        awaitWindowFocus(true)
        awaitFocus(tagStop(23))
        assertAt(list, 20)
    }

    @Test
    fun goingBackAndClosingTheFilterSheetKeepTheListWhereItWasScrolled() {
        val family = listOf(addTag("Family"))
        val card = addCard()
        val ids = (10..39).map { addPrayer(card, "Peace $it", family) }
        startOnHome()
        choose(R.string.prayers)
        await(hasTestTag("tag-filter") and isEnabled())
        val row = prayerStop(ids[14])
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag(row))
        compose.waitForIdle()
        val top = topOf(row)

        reader.focused = row
        compose.onNodeWithTag(row).performClick()
        await(hasContentDescription(string(R.string.edit_prayer)))
        reader.focused = null
        back()
        awaitFocus(row)
        assertEquals(top, topOf(row), 1f)

        reader.focused = "tag-filter"
        compose.onNodeWithTag("tag-filter").performClick()
        awaitCover()
        back()
        awaitFocus("tag-filter")
        assertEquals(top, topOf(row), 1f)
    }

    @Test
    fun aRowThatARelockProtectsKeepsFocusAndTheListItsPlace() {
        assumeOnePane()
        val cards = relockingCards()
        val top = topOf(cardStop(cards.locked))

        reader.holdsUntilRead(cardStop(cards.locked))
        compose.runOnIdle { services.confidential.relock() }

        await(hasTestTag(cardStop(cards.locked)) and isFocused())
        compose.waitUntilDoesNotExist(hasTestTag(cardStop(cards.hidden)), TIMEOUT_MILLIS)
        assertEquals(top, topOf(cardStop(cards.locked)), 1f)
    }

    @Test
    fun aRowThatARelockHidesHandsFocusToTheNextOne() {
        assumeOnePane()
        val cards = relockingCards()
        val top = topOf(cardStop(cards.locked))

        reader.holdsUntilRead(cardStop(cards.hidden))
        compose.runOnIdle { services.confidential.relock() }

        awaitFocus(cardStop(cards.next))
        compose.onAllNodes(hasTestTag(cardStop(cards.hidden))).assertCountEquals(0)
        assertEquals(top, topOf(cardStop(cards.locked)), 1f)
    }

    @Test
    fun goingBackToARowOfTodayThatHasLeftHandsFocusToTheRowBeforeIt() {
        val prayer = addPrayer(addCard(), "Peace")
        val store = PrayerStore(database)
        // Four years back, so that the day is there to go back to on a leap day too.
        store.markAnswered(prayer, now = LocalDateTime.now().minusYears(4))
        startOnHome()
        val row = "today-answered-on-this-day"
        await(hasTestTag(row))

        reader.focused = row
        compose.onNodeWithTag(row).performClick()
        await(hasText(named("Peace")))
        reader.focused = null
        store.markActive(prayer, LocalDateTime.now())
        back()

        awaitFocus("today-active-cards")
    }

    private class RelockingCards(val locked: Long, val hidden: Long, val next: Long)

    // Unlocked, on the page of a collection that is scrolled to a protected card and a hidden one.
    private fun relockingCards(): RelockingCards {
        val box = CollectionStore(database).create("Kin", LocalDateTime.now()).id
        fun add(title: String, mode: CardProtectionMode = CardProtectionMode.Unprotected) =
            CardMutations(database, preferences)
                .create(CardDraft(named(title), box, protectionMode = mode), LocalDateTime.now())
                .id
        (10..29).forEach { add("A $it") }
        val locked = add("B", CardProtectionMode.LockedVisible)
        val hidden = add("C", CardProtectionMode.Hidden)
        val next = add("D")
        (30..49).forEach { add("E $it") }
        runBlocking {
            withContext(Dispatchers.Main) { services.confidential.authenticate(R.string.show_confidential_cards) }
        }
        startOnHome()
        openCollection(box)
        await(hasScrollToIndexAction())
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(19)
        compose.waitForIdle()
        return RelockingCards(locked, hidden, next)
    }

    private fun scrollTo(list: LazyListState, index: Int) {
        compose.runOnIdle { list.requestScrollToItem(index) }
        compose.waitForIdle()
    }

    private fun assertAt(list: LazyListState, index: Int) {
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(index, list.firstVisibleItemIndex) }
    }

    private fun topOf(tag: String): Float {
        await(hasTestTag(tag))
        return compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
    }

    private fun showTags(first: TagsUiState, list: LazyListState = LazyListState()) {
        state = first
        val actions = TagsActions(
            onConfirmDelete = {},
            onDismissDelete = { state = state.copy(deletingId = null) },
            onFailureShown = { state = state.copy(failure = null) },
        )
        compose.setContent {
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalScreenReader provides reader) {
                    TagsContent(state = state, actions = actions, list = list)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun loaded(ids: List<Number>) = TagsUiState(
        TagRows.Loaded(
            ids.map { id ->
                val name = named("Tag ${id.toLong().toString().padStart(2, '0')}")
                TagSummary(PrayerTagRecord(id.toLong(), name, null, false, 0, 0), 0)
            },
        ),
    )

    private fun startOnHome() {
        val snackbar = AppSnackbar()
        compose.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme {
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar, LocalScreenReader provides reader) {
                        AppShell(services)
                    }
                }
            }
        }
        compose.onNode(destination(R.string.home)).assertExists()
    }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun openCollection(id: Long) {
        choose(R.string.cards)
        await(hasTestTag(collectionStop(id)))
        compose.onNodeWithTag(collectionStop(id)).performClick()
        compose.waitForIdle()
    }

    // A wide window shows the page beside its list, where a name is on the screen twice.
    private fun assumeOnePane() =
        assumeTrue(compose.activity.resources.configuration.smallestScreenWidthDp < 600)

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun addTag(name: String): Long =
        TagStore(database).createTag(named(name), UserColorStore.defaultPaletteHexValues[0], LocalDateTime.now()).id

    private fun addCard(title: String = "Card", box: Long = 0): Long =
        CardMutations(database, preferences).create(CardDraft(named(title), box), LocalDateTime.now()).id

    private fun addPrayer(card: Long, title: String, tags: List<Long> = emptyList()): Long =
        PrayerStore(database).create(PrayerDraft(card, named(title), tagIds = tags), LocalDateTime.now())

    private fun string(id: Int): String = compose.activity.getString(id)

    private fun button(label: Int) = hasText(string(label)) and hasClickAction()

    private fun await(matcher: androidx.compose.ui.test.SemanticsMatcher) =
        compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun awaitWindowFocus(isFocused: Boolean) =
        compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.hasWindowFocus() == isFocused }

    // The page notes TalkBack's place as another window takes the focus, and TalkBack leaves it after that.
    private fun awaitCover() {
        awaitWindowFocus(false)
        compose.waitForIdle()
        reader.focused = null
    }

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.pressSystemBack()
    }

    private fun awaitFocus(name: String) {
        compose.waitUntilAtLeastOneExists(hasTestTag(name) and isFocused(), TIMEOUT_MILLIS)
    }

    private fun assertNothingTakesFocus() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(LONG_ENOUGH_MILLIS)
        compose.onAllNodes(isFocused()).assertCountEquals(0)
    }
}
