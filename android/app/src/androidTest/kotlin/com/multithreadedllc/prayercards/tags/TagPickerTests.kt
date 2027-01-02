package com.multithreadedllc.prayercards.tags

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.confidential.ProtectedSavedState
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * Each test has a database of its own, whose tags carry the test's name. No screen opens the picker
 * yet, so each test shows it as the whole content of its activity.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagPickerTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder by lazy { context.cacheDir.resolve("TagPickerTests-${testName.methodName}") }
    private lateinit var database: PrayerDatabase
    private val store by lazy { TagStore(database) }
    private var release: CountDownLatch? = null

    private var isOpen by mutableStateOf(true)
    private var selection by mutableStateOf(emptySet<Long>())
    private val snackbar = AppSnackbar()

    @Before
    fun makeTheDatabase() {
        folder.deleteRecursively()
        database = PrayerDatabase.openOrCreate(folder.resolve("prayer_app.db").path)
        SchemaUpkeep.runAtLaunch(database)
    }

    @After
    fun removeTheDatabase() {
        release?.countDown()
        database.close()
        folder.deleteRecursively()
    }

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun seed(name: String): Long = store.createTag(named(name), "#2E5A9A", LocalDateTime.now()).id

    /** Keeps the database busy, so that a read or a write waits until [releaseDatabase]. */
    private fun holdDatabase() {
        val held = CountDownLatch(1)
        val latch = CountDownLatch(1)
        release = latch
        thread {
            database.write {
                held.countDown()
                latch.await(HOLD_SECONDS, TimeUnit.SECONDS)
            }
        }
        held.await()
    }

    private fun releaseDatabase() {
        release?.countDown()
    }

    /** With [isProtected] the picker is in an editor that a lock would close. */
    private fun showPicker(checkAccessibility: Boolean = true, isProtected: Boolean = false) {
        if (checkAccessibility) compose.enableAccessibilityChecks()
        compose.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme {
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                        // The host of the screen under the picker, which outlives it.
                        Surface { AppSnackbarHost() }
                        ProtectedSavedState(isProtected = { isProtected }) {
                            TagPicker(
                                isOpen = isOpen,
                                selection = selection,
                                onSelectionChange = { selection = it },
                                onClose = { isOpen = false },
                                database = database,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun title() = compose.onNodeWithText(string(R.string.tags))

    private fun field() = compose.onNode(hasSetTextAction())

    private fun row(name: String) = compose.onNodeWithText(named(name))

    private fun createRow(name: String) = compose.onNodeWithContentDescription(string(R.string.create_name, name))

    private val anyCreateRow = hasContentDescription("Create ", substring = true)

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitTag(name: String) = await(named(name))

    private fun storedNames() = store.tags().map { it.tag.name }

    @Test
    fun checkingAndUncheckingReportsTheNewSetAtOnce() {
        val family = seed("Family")
        seed("Urgent")
        // A checked tag that the picker does not list.
        val system = checkNotNull(store.recentlyNotifiedTagId())
        selection = setOf(system)
        showPicker()
        awaitTag("Family")
        compose.onNodeWithText(TagStore.recentlyNotifiedName).assertDoesNotExist()

        row("Family")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            .assertHeightIsAtLeast(56.dp)
            .assertIsOff()
            .performClick()
        row("Family").assertIsOn()
        compose.runOnIdle { assertEquals(setOf(system, family), selection) }

        row("Family").performClick()
        row("Family").assertIsOff()
        compose.runOnIdle { assertEquals(setOf(system), selection) }
    }

    @Test
    fun creatingFromTheSearchTextChecksTheNewTag() {
        seed("Family")
        showPicker()
        awaitTag("Family")

        field().performTextInput("  ${named("Grief")} ")
        row("Family").assertDoesNotExist()
        createRow(named("Grief")).performClick()

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 1 }
        await(string(R.string.created_tag, named("Grief")))
        compose.onNode(anyCreateRow).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.clear_text)).assertDoesNotExist()
        row("Family").assertIsOff()
        row("Grief").assertIsOn()
        val created = store.tags().map { it.tag }.single { it.name == named("Grief") }
        assertEquals("#B84040", created.color)
        compose.runOnIdle { assertEquals(setOf(created.id), selection) }
    }

    @Test
    fun aWholeNameShowsNoCreateRow() {
        seed("Family")
        showPicker()
        awaitTag("Family")

        field().performTextInput(" ${named("family")} ")

        row("Family").assertIsDisplayed()
        compose.onNode(anyCreateRow).assertDoesNotExist()
    }

    @Test
    fun withNoTagsItSaysSoAndSpacesAloneFindNothing() {
        showPicker()
        await(string(R.string.no_tags))
        compose.onNodeWithText(string(R.string.type_name_to_create_tag)).assertIsDisplayed()

        field().performTextInput("   ")

        compose.onNodeWithText(string(R.string.no_results)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.check_spelling)).assertIsDisplayed()
        compose.onNode(anyCreateRow).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.clear_text)).performClick()
        compose.onNodeWithText(string(R.string.no_tags)).assertIsDisplayed()
    }

    @Test
    fun aProgressIndicatorShowsUntilTheFirstReadReturns() {
        seed("Family")
        holdDatabase()
        showPicker()

        val indicator = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
        indicator.assertIsDisplayed()
        row("Family").assertDoesNotExist()

        releaseDatabase()
        awaitTag("Family")
        indicator.assertDoesNotExist()
    }

    @Test
    fun aFailedReadShowsItsMessageAndRetryReadsAgain() {
        seed("Family")
        database.write { it.execSQL("ALTER TABLE PrayerTag RENAME TO PrayerTagAway") }
        showPicker()
        await(string(R.string.cant_load_tags))

        database.write { it.execSQL("ALTER TABLE PrayerTagAway RENAME TO PrayerTag") }
        compose.onNodeWithText(string(R.string.retry)).performClick()

        awaitTag("Family")
        compose.onNodeWithText(string(R.string.cant_load_tags)).assertDoesNotExist()
    }

    @Test
    fun theCreateRowIsDimmedWhileACreateRunsAndCreatesOnce() {
        seed("Family")
        // No check, because a disabled row's words are below 4.5 to 1.
        showPicker(checkAccessibility = false)
        awaitTag("Family")
        field().performTextInput(named("Grief"))
        createRow(named("Grief")).assertIsEnabled()

        holdDatabase()
        createRow(named("Grief")).performClick()
        createRow(named("Grief")).assertIsNotEnabled().performClick()
        releaseDatabase()

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 1 }
        assertEquals(1, storedNames().count { it == named("Grief") })
    }

    @Test
    fun aCreateThatEndsAfterTheCloseStillChecksTheTag() {
        seed("Family")
        showPicker(checkAccessibility = false)
        awaitTag("Family")
        field().performTextInput(named("Grief"))

        holdDatabase()
        createRow(named("Grief")).performClick()
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        title().assertDoesNotExist()
        releaseDatabase()

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 1 }
        await(string(R.string.created_tag, named("Grief")))
        assertEquals(1, storedNames().count { it == named("Grief") })
    }

    @Test
    fun aFailedCreateSaysSoKeepsTheTextAndChecksNothing() {
        showPicker()
        await(string(R.string.no_tags))
        val error = string(R.string.couldnt_create_tag)
        // The system tag has the name and is not listed, so every create of it fails.
        field().performTextInput(TagStore.recentlyNotifiedName)

        repeat(2) {
            createRow(TagStore.recentlyNotifiedName).performClick()
            await(error)
            compose.onNodeWithText(error)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        }
        field().assertTextContains(TagStore.recentlyNotifiedName)
        compose.runOnIdle { assertEquals(emptySet<Long>(), selection) }

        field().performTextInput("x")
        compose.onNodeWithText(error).assertDoesNotExist()
    }

    @Test
    fun aNameTakenAfterTheReadShowsThatTagUnchecked() {
        showPicker()
        await(string(R.string.no_tags))
        seed("Race")
        field().performTextInput(named("Race"))

        createRow(named("Race")).performClick()

        compose.waitUntilDoesNotExist(anyCreateRow, TIMEOUT_MILLIS)
        compose.onNode(hasText(named("Race")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))
            .assertIsOff()
        compose.onNodeWithText(string(R.string.couldnt_create_tag)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptySet<Long>(), selection) }
    }

    @Test
    fun pastedNamesCheckAListedTagCreateANewOneOnceAndLeaveTheLastPart() {
        val family = seed("Family")
        showPicker()
        awaitTag("Family")

        field().performTextInput("${named("family")} , ,${named("Grief")},${named("Grief")}, rest ")

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 2 }
        await(string(R.string.added_tag, named("Family")))
        await(string(R.string.created_tag, named("Grief")))
        field().assertTextContains("rest")
        val created = store.tags().map { it.tag }.single { it.name == named("Grief") }
        assertEquals("#B84040", created.color)
        compose.runOnIdle { assertEquals(setOf(family, created.id), selection) }

        compose.onNodeWithContentDescription(string(R.string.clear_text)).performClick()
        row("Family").assertIsOn()
        row("Grief").assertIsOn()
    }

    @Test
    fun aCommaCreatesTheFirstTag() {
        showPicker()
        await(string(R.string.no_tags))

        field().performTextInput("${named("Grief")},")

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 1 }
        awaitTag("Grief")
        row("Grief").assertIsOn()
        compose.onNodeWithContentDescription(string(R.string.clear_text)).assertDoesNotExist()
    }

    @Test
    fun aFailedCommaCreateReturnsTheNamesToTheField() {
        val family = seed("Family")
        showPicker()
        awaitTag("Family")

        // The system tag has the name and is not listed, so its create fails.
        field().performTextInput(
            "${named("Family")},${TagStore.recentlyNotifiedName},${named("Hope")},tail",
        )

        await(string(R.string.couldnt_create_tag))
        field().assertTextContains("${TagStore.recentlyNotifiedName}, ${named("Hope")}, tail")
        createRow(TagStore.recentlyNotifiedName).assertIsEnabled()
        compose.runOnIdle { assertEquals(setOf(family), selection) }
        assertEquals(0, storedNames().count { it == named("Hope") })
    }

    @Test
    fun namesStayInTheFieldWhenTheTagsCannotBeReadAndTheCreateRowHandlesThem() {
        database.write { it.execSQL("ALTER TABLE PrayerTag RENAME TO PrayerTagAway") }
        showPicker()
        await(string(R.string.cant_load_tags))

        field().performTextInput("${named("Grief")},")

        compose.waitForIdle()
        field().assertTextContains("${named("Grief")}, ")
        database.write { it.execSQL("ALTER TABLE PrayerTagAway RENAME TO PrayerTag") }
        assertEquals(0, storedNames().count { it == named("Grief") })
        compose.onNodeWithText(string(R.string.retry)).performClick()
        compose.waitUntilAtLeastOneExists(anyCreateRow, TIMEOUT_MILLIS)
        createRow(named("Grief")).performClick()

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 1 }
        compose.onNodeWithContentDescription(string(R.string.clear_text)).assertDoesNotExist()
        assertEquals(1, storedNames().count { it == named("Grief") })
    }

    @Test
    fun namesStillBeingHandledAtTheCloseAreCheckedAndTheNextOpeningIsEmpty() {
        seed("Family")
        showPicker(checkAccessibility = false)
        awaitTag("Family")

        holdDatabase()
        field().performTextInput("${named("Grief")},")
        field().performTextInput("${named("Hope")},")
        field().performTextInput("left")
        createRow("left").assertIsNotEnabled()
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        title().assertDoesNotExist()
        releaseDatabase()

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 2 }
        assertEquals(0, storedNames().count { it == "left" })
        compose.runOnIdle { isOpen = true }
        awaitTag("Grief")
        compose.onNodeWithContentDescription(string(R.string.clear_text)).assertDoesNotExist()
    }

    @Test
    fun commaNamesThatFailAfterTheCloseAreNamedInAMessage() {
        seed("Family")
        showPicker(checkAccessibility = false)
        awaitTag("Family")

        holdDatabase()
        // The system tag has the name and is not listed, so its create fails and the name after it is not tried.
        field().performTextInput("${TagStore.recentlyNotifiedName},${named("Hope")},")
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        title().assertDoesNotExist()
        releaseDatabase()

        await("Couldn't add tags ${TagStore.recentlyNotifiedName}, ${named("Hope")}")
        assertEquals(0, storedNames().count { it == named("Hope") })
        compose.runOnIdle { assertEquals(emptySet<Long>(), selection) }
    }

    @Test
    fun aCreateRowCreateThatFailsAfterTheCloseIsNamedInAMessage() {
        showPicker(checkAccessibility = false)
        await(string(R.string.no_tags))
        field().performTextInput(TagStore.recentlyNotifiedName)

        holdDatabase()
        createRow(TagStore.recentlyNotifiedName).performClick()
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        title().assertDoesNotExist()
        releaseDatabase()

        await("Couldn't add tag ${TagStore.recentlyNotifiedName}")
        compose.runOnIdle { assertEquals(emptySet<Long>(), selection) }
    }

    @Test
    fun aProtectedEditorsTagMessagesStayOffTheScreenAfterALock() {
        seed("Family")
        showPicker(isProtected = true)
        awaitTag("Family")
        compose.runOnIdle { snackbar.sessionLocked(true) }

        field().performTextInput("${named("Family")},${named("Grief")},")

        compose.waitUntil(TIMEOUT_MILLIS) { selection.size == 2 }
        compose.onNodeWithText(string(R.string.added_tag, named("Family"))).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.created_tag, named("Grief"))).assertDoesNotExist()
    }

    @Test
    fun aLockTakesDownTheMessageThatNamesAProtectedEditorsTagsNotAdded() {
        showPicker(checkAccessibility = false, isProtected = true)
        await(string(R.string.no_tags))
        holdDatabase()
        field().performTextInput("${TagStore.recentlyNotifiedName},${named("Hope")},")
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        title().assertDoesNotExist()
        releaseDatabase()
        val message = "Couldn't add tags ${TagStore.recentlyNotifiedName}, ${named("Hope")}"
        await(message)

        // Stepped by hand, so that the message can't leave by its own time limit.
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { snackbar.sessionLocked(true) }
        // The queue hears of the lock on the main looper, apart from the clock.
        instrumentation.waitForIdleSync()
        compose.mainClock.advanceTimeBy(LEAVE_MILLIS)

        compose.onNodeWithText(message).assertDoesNotExist()
    }

    @Test
    fun aLockLeavesTheTagMessagesOfAnEditorThatItDoesNotClose() {
        showPicker()
        await(string(R.string.no_tags))
        compose.runOnIdle { snackbar.sessionLocked(true) }

        field().performTextInput("${named("Grief")},")

        await(string(R.string.created_tag, named("Grief")))
    }

    @Test
    fun aRecreatedScreenKeepsTheTextAndHandlesEveryName() {
        seed("Family")
        val snackbar = AppSnackbar()
        var checked = 0
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            var saved by rememberSaveable { mutableStateOf(longArrayOf()) }
            checked = saved.size
            WithoutKeyboard {
                PracticingPrayerTheme {
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                        TagPicker(
                            isOpen = true,
                            selection = saved.toSet(),
                            onSelectionChange = { saved = it.toLongArray() },
                            onClose = {},
                            database = database,
                        )
                    }
                }
            }
        }
        awaitTag("Family")

        holdDatabase()
        field().performTextInput("${named("Grief")},${named("Hope")},tail")
        restoration.emulateSavedInstanceStateRestore()
        field().assertTextContains("tail")
        releaseDatabase()

        compose.waitUntil(TIMEOUT_MILLIS) { checked == 2 }
        field().assertTextContains("tail")
    }

    @Test
    fun navigateUpAndSystemBackCloseThePickerAndKeepTheCheckedTags() {
        val family = seed("Family")
        showPicker()
        awaitTag("Family")
        row("Family").performClick()

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        title().assertDoesNotExist()
        compose.runOnIdle { assertEquals(setOf(family), selection) }

        compose.runOnIdle { isOpen = true }
        row("Family").assertIsOn()
        pressBack()
        compose.waitUntil(TIMEOUT_MILLIS) { !isOpen }
        title().assertDoesNotExist()
        compose.runOnIdle { assertEquals(setOf(family), selection) }
    }

    @Test
    fun eachOpeningReadsAgainWithAnEmptySearchAndNoError() {
        showPicker()
        await(string(R.string.no_tags))
        field().performTextInput(TagStore.recentlyNotifiedName)
        createRow(TagStore.recentlyNotifiedName).performClick()
        await(string(R.string.couldnt_create_tag))

        compose.runOnIdle { isOpen = false }
        seed("Later")
        compose.runOnIdle { isOpen = true }

        awaitTag("Later")
        compose.onNodeWithContentDescription(string(R.string.clear_text)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.couldnt_create_tag)).assertDoesNotExist()
    }

    @Test
    fun aRecreatedScreenKeepsTheSearchTextScrollPositionAndCheckedTags() {
        // No check, because a row scrolled halfway under the search field lies over it in the accessibility
        // tree, which the check reads as a field 32dp high.
        repeat(30) { seed("Row ${it + 10}") }
        val snackbar = AppSnackbar()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            var saved by rememberSaveable { mutableStateOf(longArrayOf()) }
            WithoutKeyboard {
                PracticingPrayerTheme {
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                        TagPicker(
                            isOpen = true,
                            selection = saved.toSet(),
                            onSelectionChange = { saved = it.toLongArray() },
                            onClose = {},
                            database = database,
                        )
                    }
                }
            }
        }
        awaitTag("Row 10")
        field().performTextInput("Row")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(named("Row 39")))
        row("Row 39").performClick()

        restoration.emulateSavedInstanceStateRestore()

        row("Row 39").assertIsDisplayed().assertIsOn()
        row("Row 10").assertDoesNotExist()
        field().assertTextContains("Row")
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeALongNameWrapsAndItsRowGrows() {
        val name = "Unreached people groups of the world and the teams that serve among them"
        seed(name)
        showPicker()
        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        awaitTag(name)

        row(name).assertIsDisplayed().assertHeightIsAtLeast(112.dp).performClick()

        row(name).assertIsOn()
        field().performTextReplacement("Grief")
        createRow("Grief").assertIsDisplayed()
    }

    /** Through the system, as the back button goes. A window that just opened takes keys once focused. */
    private fun pressBack() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    private companion object {
        const val HOLD_SECONDS = 30L
        const val LEAVE_MILLIS = 500L
        const val SETTLE_MILLIS = 300L
        const val TIMEOUT_MILLIS = 10_000L
    }
}
