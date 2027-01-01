package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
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
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private val TAGS = listOf(
    PrayerTimeOption(1, "Recently Notified", "#505050", activeCount = 1),
    PrayerTimeOption(2, "Family", "#B84040", activeCount = 3),
)

private val COLLECTIONS = listOf(
    PrayerTimeOption(5, "Church", color = null, activeCount = 1),
    PrayerTimeOption(6, "Friends", color = null, activeCount = 3),
)

/**
 * The two rows of the Prayer Time sheet and their screens with values that a test names, and the way from
 * Home into a session over a database of the test's own, whose tags, collections, cards and prayers carry
 * the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ChooseScopeTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private var sheet by mutableStateOf<PrayerTimeSheet?>(null)
    private var rows by mutableStateOf(PrayerTimeRows(byTags = true, byCollection = true))
    private var tags by mutableStateOf<ScopeLoad<List<PrayerTimeOption>>>(ScopeLoad.Loaded(TAGS))
    private var collections by mutableStateOf<ScopeLoad<List<PrayerTimeOption>>>(
        ScopeLoad.Loaded(COLLECTIONS),
    )
    private var tagIds by mutableStateOf(emptySet<Long>())
    private var collectionId by mutableStateOf<Long?>(null)
    private val started = mutableListOf<PrayerTimeScope>()
    private val opened = mutableListOf<PrayerTimeSheet>()
    private val retried = mutableListOf<PrayerTimeSheet>()
    private var dismissals = 0

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ChooseScopeTests-${testName.methodName}")

    private val collectionName: String
        get() = "Collection ${testName.methodName}".take(CollectionStore.maxNameLength)

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    // A queue of its own, so that no message of an earlier test is shown first.
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    @Composable
    private fun Launcher() = Themed {
        PrayerTimeLauncherContent(
            sheet = sheet,
            failure = null,
            onStart = {
                started += it
                sheet = null
            },
            onDismissSheet = {
                dismissals++
                sheet = null
            },
            onDismissFailure = {},
            onChooseCards = {},
            eligibleCards = { emptyList() },
            rows = rows,
            onOpen = {
                opened += it
                sheet = it
            },
            screens = PrayerTimeScreens(
                tags = tags,
                collections = collections,
                selectedTagIds = tagIds,
                selectedCollectionId = collectionId,
                onToggleTag = { tagIds = if (it in tagIds) tagIds - it else tagIds + it },
                onChooseCollection = { collectionId = it },
                onRetry = { retried += it },
            ),
        )
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun prayerCount(count: Int) =
        compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count)

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun row(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    private fun title(id: Int) = compose.onNode(hasText(string(id)) and heading)

    private fun tagRow(name: String) = compose.onNode(hasText(name) and isToggleable())

    private fun collectionRow(name: String) = compose.onNode(hasText(name) and isSelectable())

    private fun start() = compose.onNode(hasText(string(R.string.start)) and hasClickAction())

    private fun close() = compose.onNodeWithContentDescription(string(R.string.close))

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitGone(text: String) = compose.waitUntilDoesNotExist(hasText(text), TIMEOUT_MILLIS)

    private fun awaitTitle(id: Int) =
        compose.waitUntilAtLeastOneExists(hasText(string(id)) and heading, TIMEOUT_MILLIS)

    private fun awaitNoTitle(id: Int) =
        compose.waitUntilDoesNotExist(hasText(string(id)) and heading, TIMEOUT_MILLIS)

    /** A window that just opened takes keys only once it has settled. */
    private fun settleWindow() {
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
    }

    @Test
    fun theSheetHoldsBothRowsInOrderAndOnlyWhenTheirListHasSomething() {
        sheet = PrayerTimeSheet.Choice
        compose.setContent { Launcher() }
        awaitTitle(R.string.prayer_time)

        val labels = listOf(
            R.string.all_prayers,
            R.string.choose_cards_ellipsis,
            R.string.by_tags_ellipsis,
            R.string.by_collection_ellipsis,
        )
        val tops = labels.map {
            row(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assert(role(Role.Button))
                .fetchSemanticsNode().boundsInRoot.top
        }
        assertEquals(tops.sorted(), tops)

        rows = PrayerTimeRows(byTags = false, byCollection = true)
        row(R.string.by_tags_ellipsis).assertDoesNotExist()
        row(R.string.by_collection_ellipsis).assertIsDisplayed()

        rows = PrayerTimeRows(byTags = true, byCollection = false)
        row(R.string.by_tags_ellipsis).assertIsDisplayed()
        row(R.string.by_collection_ellipsis).assertDoesNotExist()
    }

    @Test
    fun aRowClosesTheSheetAndThenOpensItsScreen() {
        compose.setContent { Launcher() }
        val screens = listOf(
            Triple(R.string.by_tags_ellipsis, R.string.by_tags, PrayerTimeSheet.Tags),
            Triple(R.string.by_collection_ellipsis, R.string.by_collection, PrayerTimeSheet.Collection),
        )

        screens.forEach { (label, screenTitle, screen) ->
            sheet = PrayerTimeSheet.Choice
            awaitTitle(R.string.prayer_time)
            row(label).performClick()
            awaitTitle(screenTitle)
            awaitNoTitle(R.string.prayer_time)
            compose.runOnIdle { assertEquals(screen, opened.last()) }
            sheet = null
            awaitNoTitle(screenTitle)
        }
        compose.runOnIdle { assertEquals(0, dismissals) }
    }

    @Test
    fun byTagsChecksSeveralAndStartNeedsOne() {
        sheet = PrayerTimeSheet.Tags
        compose.setContent { Launcher() }
        awaitTitle(R.string.by_tags)

        start().assertIsDisplayed().assertIsNotEnabled()
        close().assertIsDisplayed()
        tagRow("Family").assertIsOff().assertHeightIsAtLeast(48.dp).assert(role(Role.Checkbox))
            .assert(hasContentDescription(prayerCount(3)))
        tagRow("Recently Notified").assert(hasContentDescription(prayerCount(1)))

        tagRow("Family").performClick()
        tagRow("Recently Notified").performClick()

        tagRow("Family").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On),
        )
        tagRow("Recently Notified").assertIsOn()
        start().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf<PrayerTimeScope>(PrayerTimeScope.Tags(setOf(1L, 2L))), started) }
    }

    @Test
    fun byCollectionChoosesOneAndStartNeedsIt() {
        sheet = PrayerTimeSheet.Collection
        compose.setContent { Launcher() }
        awaitTitle(R.string.by_collection)

        start().assertIsNotEnabled()
        collectionRow("Church").assertIsNotSelected().assertHeightIsAtLeast(48.dp).assert(role(Role.RadioButton))
            .assert(hasContentDescription(prayerCount(1)))

        collectionRow("Church").performClick()
        collectionRow("Friends").performClick()

        collectionRow("Friends").assertIsSelected()
        collectionRow("Church").assertIsNotSelected()
        start().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf<PrayerTimeScope>(PrayerTimeScope.Collection(6)), started) }
    }

    @Test
    fun eachScreenShowsItsLoadingFailedAndEmptyStatesWithStartDisabled() {
        tagIds = setOf(2L)
        collectionId = 5
        compose.setContent { Launcher() }
        val screens = listOf<Triple<PrayerTimeSheet, Int, (ScopeLoad<List<PrayerTimeOption>>) -> Unit>>(
            Triple(PrayerTimeSheet.Tags, R.string.no_tags) { tags = it },
            Triple(PrayerTimeSheet.Collection, R.string.no_collections) { collections = it },
        )

        screens.forEach { (screen, emptyWords, set) ->
            set(ScopeLoad.Loading)
            sheet = screen
            compose.waitUntilAtLeastOneExists(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
                TIMEOUT_MILLIS,
            )
            start().assertIsNotEnabled()

            set(ScopeLoad.Failed("The disk is full"))
            await("The disk is full")
            compose.onNodeWithText(string(R.string.unable_to_load)).assertIsDisplayed()
            start().assertIsNotEnabled()
            row(R.string.retry).performClick()
            compose.runOnIdle { assertEquals(screen, retried.last()) }

            set(ScopeLoad.Loaded(emptyList()))
            await(string(emptyWords))
            start().assertIsNotEnabled()

            sheet = null
            awaitGone(string(emptyWords))
        }
    }

    @Test
    fun closeAndSystemBackCloseEachScreenAndStartNothing() {
        compose.setContent { Launcher() }
        var count = 0

        listOf(
            PrayerTimeSheet.Tags to R.string.by_tags,
            PrayerTimeSheet.Collection to R.string.by_collection,
        ).forEach { (screen, screenTitle) ->
            sheet = screen
            awaitTitle(screenTitle)
            close().performClick()
            awaitNoTitle(screenTitle)
            compose.runOnIdle { assertEquals(++count, dismissals) }

            sheet = screen
            awaitTitle(screenTitle)
            settleWindow()
            compose.pressSystemBack()
            awaitNoTitle(screenTitle)
            compose.runOnIdle { assertEquals(++count, dismissals) }
        }
        compose.runOnIdle { assertEquals(emptyList<PrayerTimeScope>(), started) }
    }

    @Test
    fun aRestoreKeepsTheOpenScreenAndItsScrollPosition() {
        tags = ScopeLoad.Loaded((1L..60L).map { PrayerTimeOption(it, "Tag $it", "#B84040", activeCount = 1) })
        sheet = PrayerTimeSheet.Tags
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Launcher() }
        awaitTitle(R.string.by_tags)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(59)
        tagRow("Tag 60").performClick()

        restoration.emulateSavedInstanceStateRestore()

        awaitTitle(R.string.by_tags)
        tagRow("Tag 60").assertIsDisplayed().assertIsOn()
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.addCollection(name: String) =
        CollectionStore(checkNotNull(database)).create(name, LocalDateTime.now()).id

    private fun AppServices.addCard(title: String, boxId: Long = 0) =
        CardMutations(checkNotNull(database), preferences).create(CardDraft(title, boxId), LocalDateTime.now()).id

    private fun AppServices.addTag(name: String) =
        TagStore(checkNotNull(database)).createTag(name, "#B84040", LocalDateTime.now()).id

    private fun AppServices.addPrayer(cardId: Long, title: String, vararg tagIds: Long) =
        PrayerStore(checkNotNull(database))
            .create(PrayerDraft(cardId, title, tagIds = tagIds.toList()), LocalDateTime.now())

    /** A tag, a collection, a card in it and a loose card, with a prayer for each way in. */
    private fun AppServices.seed() {
        val name = testName.methodName
        val tag = addTag("Tag $name")
        val box = addCollection(collectionName)
        val inBox = addCard("Card $name", box)
        val loose = addCard("Loose $name")
        addPrayer(inBox, "Filed $name")
        addPrayer(inBox, "Tagged $name", tag)
        addPrayer(loose, "Loose tagged $name", tag)
        addPrayer(loose, "Untagged $name")
    }

    private fun startOnHome(services: AppServices) {
        compose.setContent { Themed { AppShell(services) } }
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsSelected()
    }

    private fun openScreen(label: Int, screenTitle: Int) {
        compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction()).performClick()
        awaitTitle(R.string.prayer_time)
        row(label).performClick()
        awaitTitle(screenTitle)
    }

    private fun sessionTitles(services: AppServices): List<String>? {
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(string(R.string.close_prayer_time)),
            TIMEOUT_MILLIS,
        )
        return services.prayerSession.value?.items?.map { it.record.title }
    }

    private fun closePrayerTime(services: AppServices) {
        compose.onNodeWithContentDescription(string(R.string.close_prayer_time)).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { services.prayerSession.value == null }
    }

    @Test
    fun byTagsFromHomeStartsOverTheCheckedTagsAndHomeComesBack() {
        val services = openServices()
        services.seed()
        val name = testName.methodName
        startOnHome(services)

        openScreen(R.string.by_tags_ellipsis, R.string.by_tags)
        await("Tag $name")
        tagRow("Tag $name").assert(hasContentDescription(prayerCount(2))).performClick()
        start().performClick()

        // Loose Cards leads the order of Collections.
        assertEquals(listOf("Loose tagged $name", "Tagged $name"), sessionTitles(services))
        closePrayerTime(services)
        awaitNoTitle(R.string.by_tags)
        awaitNoTitle(R.string.prayer_time)
        compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun byCollectionFromHomeStartsOverThatCollection() {
        val services = openServices()
        services.seed()
        val name = testName.methodName
        startOnHome(services)

        openScreen(R.string.by_collection_ellipsis, R.string.by_collection)
        await(collectionName)
        collectionRow(collectionName).assert(hasContentDescription(prayerCount(2))).performClick()
        start().performClick()

        assertEquals(listOf("Filed $name", "Tagged $name"), sessionTitles(services))
        closePrayerTime(services)
        awaitNoTitle(R.string.by_collection)
        compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun aScreenOpenedAgainFromHomeHasNothingChosen() {
        val services = openServices()
        services.seed()
        val name = testName.methodName
        startOnHome(services)

        openScreen(R.string.by_tags_ellipsis, R.string.by_tags)
        await("Tag $name")
        tagRow("Tag $name").performClick()
        start().assertIsEnabled()
        close().performClick()
        awaitNoTitle(R.string.by_tags)
        awaitNoTitle(R.string.prayer_time)

        openScreen(R.string.by_tags_ellipsis, R.string.by_tags)

        await("Tag $name")
        tagRow("Tag $name").assertIsOff()
        start().assertIsNotEnabled()
    }

    @Test
    fun aRestoreKeepsTheChosenCollection() {
        val services = openServices()
        services.seed()
        val name = testName.methodName
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(services) } }

        openScreen(R.string.by_collection_ellipsis, R.string.by_collection)
        await(collectionName)
        collectionRow(collectionName).performClick()

        restoration.emulateSavedInstanceStateRestore()

        awaitTitle(R.string.by_collection)
        collectionRow(collectionName).assertIsSelected()
        start().assertIsEnabled()
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesTheCountGoesUnderTheNameAndTheBarKeepsItsButtons() {
        val services = openServices()
        services.seed()
        val name = testName.methodName
        startOnHome(services)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        openScreen(R.string.by_collection_ellipsis, R.string.by_collection)
        await(collectionName)

        compose.assertOnScreen(close())
        compose.assertOnScreen(start())
        val count = compose.onNodeWithText(prayerCount(2), useUnmergedTree = true)
        val label = compose.onNodeWithText(collectionName, useUnmergedTree = true)
        assertTrue(count.fetchSemanticsNode().boundsInRoot.top >= label.fetchSemanticsNode().boundsInRoot.bottom)
        val layouts = mutableListOf<TextLayoutResult>()
        label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(collectionName.length, layout.getLineEnd(layout.lineCount - 1))
        title(R.string.by_collection).assertIsDisplayed()
    }
}
