package com.multithreadedllc.prayercards.prayers

import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.sqlite.execSQL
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
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerInteractionRecorder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** One pane on every device, and tall enough that a short list is composed whole. */
private val TALL_PHONE = DpSize(400.dp, 1200.dp)

/** As narrow as the largest display size may make a screen. */
private val LARGEST_DISPLAY = DpSize(320.dp, 640.dp)

private val ANSWERED_ON = LocalDate.of(2026, 12, 3)

private val IS_HEADING = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

private val IS_BUTTON = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

private val IS_UNREAD = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)

/**
 * What TalkBack reads and does on prayer rows and on a prayer's page, and how both hold the largest text.
 * Each test of the app starts on Home over a database of its own, whose names carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerAccessibilityTests {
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

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private lateinit var services: AppServices

    private var fontScale by mutableFloatStateOf(1f)
    private var dark by mutableStateOf(false)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerAccessibilityTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    private val store: PrayerStore
        get() = PrayerStore(database)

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
            isOnboardingSuppressed = true,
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
    fun prayersRowsAreReadOnceAndOfferEveryChoiceInOrder() {
        val card = addCard(named("Card"))
        val active = addPrayer(card, named("Active"))
        addPrayer(card, named("Imported"), isImported = true)
        answer(addPrayer(card, named("Answered")))
        val undated = addPrayer(card, named("Undated"))
        answer(undated)
        database.write { it.execSQL("UPDATE PrayerRequest SET AnsweredAt = NULL WHERE Id = $undated") }
        openAllPrayers()

        val cardName = named("Card")
        val answeredWords = string(R.string.answered_date, mediumDate(ANSWERED_ON))
        val activeChoices = choices(R.string.pray, R.string.share, R.string.mark_answered)
        val answeredChoices = choices(R.string.share, R.string.mark_active)
        assertRow(named("Active"), "${named("Active")}, $cardName", activeChoices)
        assertRow(
            named("Imported"),
            "${named("Imported")}, $cardName, ${string(R.string.imported)}",
            activeChoices,
        )
        assertRow(named("Answered"), "${named("Answered")}, $cardName, $answeredWords", answeredChoices)
        assertRow(
            named("Undated"),
            "${named("Undated")}, $cardName, ${string(R.string.answered)}",
            answeredChoices,
        )
        assertUnread(named("Active"), "${named("Active")}, $cardName")
        assertUnread(cardName, "${named("Active")}, $cardName")

        rowNode(named("Active")).performTouchInput {
            down(center)
            moveBy(Offset(width / 3f, 0f))
        }
        compose.onNodeWithText(string(R.string.mark_answered), useUnmergedTree = true).assert(IS_UNREAD)
        rowNode(named("Active")).performTouchInput { cancel() }
        compose.waitForIdle()
        assertFalse(stored(PrayerSegment.Answered).any { it.record.id == active })

        rowNode(named("Active")).performClick()
        await(hasText(named("Active")) and IS_HEADING)
    }

    @Test
    fun tagPrayersRowsOfferEveryChoice() {
        val tag = addTag(named("Tag"))
        addPrayer(addCard(named("Card")), named("Tagged"), tagIds = listOf(tag))
        startOnHome()
        choose(R.string.tags)
        await(row(named("Tag")))
        rowNode(named("Tag")).performClick()
        await(row(named("Tagged")))

        assertRow(
            named("Tagged"),
            "${named("Tagged")}, ${named("Card")}",
            choices(R.string.pray, R.string.share, R.string.mark_answered),
        )
    }

    @Test
    fun homeListRowsLeaveOutPrayAndEdit() {
        val card = addCard(named("Card"))
        val waiting = addPrayer(card, named("Waiting"))
        val prayedAt = LocalDateTime.now().minusDays(90)
        PrayerInteractionRecorder(database).recordPrayed(listOf(waiting), prayedAt)
        val thankful = addPrayer(card, named("Thankful"))
        val yearsAgo = LocalDateTime.now().minusYears(4)
        store.markAnswered(thankful, answeredDate = yearsAgo, now = LocalDateTime.now())
        val named = "${named("Waiting")}, ${named("Card")}"
        val skeleton = if (prayedAt.year == LocalDate.now().year) "MMMMd" else "yMMMMd"
        val lastPrayed = string(R.string.last_prayed_date, formatted(prayedAt.toLocalDate(), skeleton))
        val active = choices(R.string.share, R.string.mark_answered, withEdit = false)
        startOnHome()

        openHomeList(R.string.been_a_while, named("Waiting"))
        assertRow(named("Waiting"), "${named("Waiting")}, $lastPrayed", active)
        navigateUp()
        openHomeList(R.string.unanswered, named("Waiting"))
        assertRow(named("Waiting"), named, active)
        navigateUp()
        openHomeList(R.string.active_cards, named("Waiting"))
        assertRow(named("Waiting"), named, active)
        navigateUp()
        openHomeList(R.string.answered_on_this_day, named("Thankful"))
        val answeredWords = string(R.string.answered_date, mediumDate(yearsAgo.toLocalDate()))
        assertRow(
            named("Thankful"),
            "${named("Thankful")}, ${named("Card")}, $answeredWords",
            choices(R.string.share, R.string.mark_active, withEdit = false),
        )
    }

    @Test
    fun aCardPageRowReadsItsTitleAndAnsweredDateAlone() {
        val card = addCard(named("Card"))
        addPrayer(card, named("Active"), isImported = true)
        answer(addPrayer(card, named("Answered")))
        openAllPrayers()
        openCardOf(named("Active"))

        assertRow(
            named("Active"),
            named("Active"),
            choices(R.string.pray, R.string.share, R.string.mark_answered),
        )
        compose.onNode(hasText(string(R.string.answered_count, 1)) and hasClickAction())
            .performScrollTo()
            .performClick()
        await(row(named("Answered")))
        assertRow(
            named("Answered"),
            "${named("Answered")}, ${string(R.string.answered_date, mediumDate(ANSWERED_ON))}",
            choices(R.string.share, R.string.mark_active),
        )
    }

    @Test
    fun aProtectedCardsRowsLeaveShareOut() {
        val card = addCard(named("Card"), CardProtectionMode.LockedVisible)
        addPrayer(card, named("Locked"))
        val isUnlocked = runBlocking {
            withContext(Dispatchers.Main) { services.confidential.authenticate(R.string.show_confidential_cards) }
        }
        assertTrue(isUnlocked)
        openAllPrayers()
        val choices = choices(R.string.pray, R.string.mark_answered)

        assertRow(named("Locked"), "${named("Locked")}, ${named("Card")}", choices)
        openCardOf(named("Locked"))

        assertRow(named("Locked"), named("Locked"), choices)
    }

    @Test
    fun eachActionDoesWhatItsMenuItemDoes() {
        val calls = mutableListOf<String>()
        val title = named("Active")
        compose.setContent {
            PracticingPrayerTheme {
                PrayerRow(
                    samplePrayer(1, title, named("Card")),
                    onOpen = { calls += "open" },
                    onSetAnswered = { calls += "answered $it" },
                    onDelete = { calls += "askDelete" },
                    onEdit = { calls += "edit" },
                    onPray = { calls += "pray" },
                    onShare = { calls += "share" },
                )
            }
        }
        val labels = choices(R.string.pray, R.string.share, R.string.mark_answered)
        assertEquals(labels.map(::string), actions(title))

        labels.forEach { label ->
            calls.clear()
            runAction(title, label)
            val byAction = calls.toList()
            calls.clear()
            rowNode(title).performTouchInput { longClick() }
            compose.waitForIdle()
            menuItem(label).performClick()
            compose.waitForIdle()

            assertEquals(string(label), 1, byAction.size)
            assertEquals(string(label), byAction, calls)
        }
    }

    @Test
    fun theDeleteActionAsksFirstAndCancelKeepsThePrayer() {
        addPrayer(addCard(named("Card")), named("Kept"))
        openAllPrayers()
        val question = string(R.string.delete_named, named("Kept"))

        runAction(named("Kept"), R.string.delete)
        await(hasText(question))
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.waitUntilDoesNotExist(hasText(question), TIMEOUT_MILLIS)

        assertEquals(1, stored(PrayerSegment.All).size)
        runAction(named("Kept"), R.string.delete)
        await(hasText(question))
        compose.onNodeWithText(string(R.string.delete_prayer)).performClick()
        compose.waitUntilDoesNotExist(row(named("Kept")), TIMEOUT_MILLIS)
        assertEquals(0, stored(PrayerSegment.All).size)
    }

    @Test
    fun aFailedActionShowsTheMenusMessageAndTheRowKeepsItsActions() {
        addPrayer(addCard(named("Card")), named("Refused"))
        refuseUpdates()
        openAllPrayers()
        val before = actions(named("Refused"))
        val fromMenu: () -> Unit = {
            rowNode(named("Refused")).performTouchInput { longClick() }
            compose.waitForIdle()
            menuItem(R.string.mark_answered).performClick()
        }

        listOf({ runAction(named("Refused"), R.string.mark_answered) }, fromMenu).forEach { mark ->
            mark()

            await(hasText(string(R.string.couldnt_update_prayer)))
            compose.onNodeWithText("refused by the test", substring = true).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.ok)).performClick()
            compose.waitUntilDoesNotExist(hasText(string(R.string.couldnt_update_prayer)), TIMEOUT_MILLIS)
            assertEquals(before, actions(named("Refused")))
        }
    }

    @Test
    fun thePageHasHeadingsMergedRowsOneMarkButtonAndChips() {
        val short = named("Tag")
        val long = named("Unreached people groups of the world and the teams that serve among them")
        addPrayer(
            addCard(named("Card")),
            named("Prayer"),
            details = named("Details"),
            tagIds = listOf(addTag(short), addTag(long)),
            isImported = true,
        )
        openAllPrayers()
        rowNode(named("Prayer")).performClick()
        await(hasText(named("Prayer")) and IS_HEADING)

        compose.onNode(hasText(string(R.string.tags)) and IS_HEADING).assertExists()
        val labelAndValue = SemanticsMatcher("has a label and a value") {
            it.config.getOrNull(SemanticsProperties.Text)?.size == 2
        }
        listOf(R.string.card, R.string.started, R.string.reminder, R.string.source).forEach {
            compose.onNode(hasText(string(it)) and labelAndValue).assertExists()
        }
        compose.onNode(hasText(string(R.string.source)) and hasText(string(R.string.imported))).assertExists()
        listOf(short, long).forEach {
            compose.onNode(hasText(it) and hasClickAction())
                .assert(IS_BUTTON)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        assertChipsAreApart(short, long)

        val answered = compose.onNode(hasText(string(R.string.mark_answered)) and hasClickAction())
        val button = answered.fetchSemanticsNode().id
        answered.performScrollTo().performClick()
        val active = hasText(string(R.string.mark_active)) and hasClickAction()
        await(active)
        assertEquals(button, compose.onNode(active).fetchSemanticsNode().id)
        compose.onAllNodes(hasText(string(R.string.mark_answered)) and hasClickAction()).assertCountEquals(0)

        compose.onNode(hasText(string(R.string.card)) and hasText(named("Card")))
            .assert(IS_BUTTON)
            .performScrollTo()
            .performClick()
        await(hasTestTag("card-page"))
    }

    @Test
    fun atTheLargestTextRowsAndThePageWrapInFullInLightAndDark() {
        val card = addCard(named("The Mitchell family and everyone on their street"))
        val first = addTag(named("Family"))
        val second = addTag(named("Health"))
        val title = named("Healing for a neighbor who waits on a long test")
        val id = addPrayer(card, title, tagIds = listOf(first, second), isImported = true)
        answer(id)
        val cardName = named("The Mitchell family and everyone on their street")
        val date = mediumDate(ANSWERED_ON)
        val speech = "$title, $cardName, ${string(R.string.answered_date, date)}, ${string(R.string.imported)}"
        fontScale = 2f
        startOnHome(LARGEST_DISPLAY)
        choose(R.string.prayers)
        compose.onNode(hasText(string(R.string.active)) and hasClickAction()).performClick()
        compose.onNodeWithText(string(R.string.all)).performClick()
        compose.waitForIdle()
        val list = compose.onNode(hasScrollToIndexAction())

        listOf(false, true).forEach { isDark ->
            dark = isDark
            compose.waitForIdle()
            list.performScrollToNode(saysOnly(speech))
            compose.onNode(saysOnly(speech)).assertIsDisplayed()
            listOf(title, cardName, date).forEach { assertInFull(it, unmergedIn(speech, hasText(it))) }
            val cardBottom = bottom(unmergedIn(speech, hasText(cardName)))
            assertTrue(top(unmergedIn(speech, hasTestTag("answered-mark"))) >= cardBottom - 1f)
            assertTrue(top(unmergedIn(speech, hasText(date))) >= cardBottom - 1f)
        }

        compose.onNode(saysOnly(speech)).performSemanticsAction(SemanticsActions.OnClick)
        await(hasText(title) and IS_HEADING)
        val texts = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and hasAnyAncestor(hasScrollAction())
        listOf(false, true).forEach { isDark ->
            dark = isDark
            compose.waitForIdle()
            val nodes = compose.onAllNodes(texts, useUnmergedTree = true)
            val count = nodes.fetchSemanticsNodes().size
            // The title, five labels and their values, the Tags heading, two chips and two buttons.
            assertTrue("$count texts", count >= 15)
            (0 until count).forEach {
                nodes[it].performScrollTo().assertIsDisplayed()
                assertInFull("text $it", nodes[it])
            }
            assertOneChipPerLine(named("Family"), named("Health"))
        }
    }

    @LargestSizes
    @Test
    fun theMenuAndTheDialogsShowInFullAtTheLargestSizes() {
        val title = named("Healing for a neighbor who waits on the results of a long test before winter, ".repeat(2))
        addPrayer(addCard(named("Card")), title)
        refuseUpdates()
        startOnHome(window = null)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        choose(R.string.prayers)
        await(row(title))

        rowNode(title).performSemanticsAction(SemanticsActions.OnLongClick)
        await(menuItemMatcher(R.string.delete))
        (choices(R.string.pray, R.string.share, R.string.mark_answered)).forEach {
            compose.assertOnScreen(menuItem(it).performScrollTo())
            assertInFull(
                string(it),
                compose.onNode(hasText(string(it)) and hasAnyAncestor(isPopup()), useUnmergedTree = true),
            )
        }
        menuItem(R.string.delete).performClick()

        val question = string(R.string.delete_named, title)
        await(hasText(question))
        val words = compose.onNodeWithText(question)
        words.performScrollTo().assertIsDisplayed()
        assertInFull("question", words)
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.delete_prayer)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.cancel)))
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.waitUntilDoesNotExist(hasText(question), TIMEOUT_MILLIS)

        rowNode(title).performSemanticsAction(SemanticsActions.OnClick)
        await(hasText(title) and IS_HEADING)
        compose.onNodeWithText(string(R.string.mark_answered)).performScrollTo().performClick()

        await(hasText(string(R.string.couldnt_update_prayer)))
        assertInFull("title", compose.onNodeWithText(string(R.string.couldnt_update_prayer)))
        assertInFull("message", compose.onNodeWithText("refused by the test", substring = true))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.ok)))
    }

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun formatted(day: LocalDate, skeleton: String): String {
        val locale = compose.activity.resources.configuration.locales[0]
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(day)
    }

    private fun mediumDate(day: LocalDate): String {
        val format = DateFormat.getMediumDateFormat(compose.activity)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()))
    }

    private fun addCard(title: String, protection: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, preferences)
            .create(CardDraft(title, protectionMode = protection), LocalDateTime.now())
            .id

    private fun addTag(name: String): Long =
        TagStore(database).createTag(name, "#2E5A9A", LocalDateTime.now()).id

    private fun addPrayer(
        cardId: Long,
        title: String,
        details: String? = null,
        tagIds: List<Long> = emptyList(),
        isImported: Boolean? = null,
    ): Long = store.create(
        PrayerDraft(cardId, title, details = details, tagIds = tagIds, isImported = isImported),
        LocalDateTime.now(),
    )

    private fun answer(id: Long) =
        store.markAnswered(id, answeredDate = ANSWERED_ON.atTime(9, 0), now = LocalDateTime.now())

    private fun refuseUpdates() = database.write {
        it.execSQL(
            "CREATE TRIGGER refuse_update BEFORE UPDATE ON PrayerRequest " +
                "BEGIN SELECT RAISE(ABORT, 'refused by the test'); END",
        )
    }

    private fun stored(segment: PrayerSegment) =
        store.prayers(segment, isSessionUnlocked = true, includesArchived = true)

    @Composable
    private fun App(snackbar: AppSnackbar) = WithoutKeyboard {
        PracticingPrayerTheme {
            CompositionLocalProvider(LocalAppSnackbar provides snackbar) { AppShell(services) }
        }
    }

    /** A null [window] takes the window as the device gives it, which a test at its largest sizes needs. */
    private fun startOnHome(window: DpSize? = TALL_PHONE) {
        val snackbar = AppSnackbar()
        compose.setContent {
            if (window == null) {
                App(snackbar)
            } else {
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.WindowSize(window) then
                        DeviceConfigurationOverride.FontScale(fontScale) then
                        DeviceConfigurationOverride.DarkMode(dark),
                ) {
                    App(snackbar)
                }
            }
        }
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun openAllPrayers() {
        startOnHome()
        choose(R.string.prayers)
        compose.onNode(hasText(string(R.string.all)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun openHomeList(list: Int, title: String) {
        val homeRow = hasContentDescription(string(list), substring = true) and hasClickAction()
        await(homeRow)
        compose.onNode(homeRow).performClick()
        await(row(title))
    }

    private fun navigateUp() {
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        compose.waitForIdle()
    }

    /** Through the prayer's page, whose Card row opens the card. */
    private fun openCardOf(title: String) {
        await(row(title))
        rowNode(title).performClick()
        await(hasText(title) and IS_HEADING)
        compose.onNode(hasText(string(R.string.card)) and hasClickAction()).performClick()
        await(row(title) and saysOnly(title))
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun rowNode(title: String) = compose.onNode(row(title))

    private fun saysOnly(words: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(words))

    private fun actions(title: String) =
        rowNode(title).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    private fun runAction(title: String, label: Int) {
        val config = rowNode(title).fetchSemanticsNode().config
        val action = config[SemanticsActions.CustomActions].first { it.label == string(label) }
        compose.runOnIdle { action.action() }
    }

    /** The choices of a row in menu order, which end with "Edit" where it is offered and "Delete". */
    private fun choices(vararg first: Int, withEdit: Boolean = true): List<Int> =
        first.toList() + listOfNotNull(R.string.edit.takeIf { withEdit }, R.string.delete)

    private fun assertRow(title: String, speech: String, choices: List<Int>) {
        await(row(title))
        compose.onAllNodes(row(title)).assertCountEquals(1)
        rowNode(title).assert(saysOnly(speech))
        assertEquals(title, choices.map(::string), actions(title))
    }

    private fun unmergedIn(speech: String, matcher: SemanticsMatcher) =
        compose.onNode(matcher and hasAnyAncestor(saysOnly(speech)), useUnmergedTree = true)

    private fun assertUnread(text: String, speech: String) {
        unmergedIn(speech, hasText(text)).assert(IS_UNREAD)
    }

    private fun menuItemMatcher(id: Int) = hasText(string(id)) and hasClickAction() and hasAnyAncestor(isPopup())

    private fun menuItem(id: Int) = compose.onNode(menuItemMatcher(id))

    // Where the node is laid out, which `boundsInRoot` cuts to what shows.
    private fun top(interaction: SemanticsNodeInteraction) = interaction.fetchSemanticsNode().positionInRoot.y

    private fun bottom(interaction: SemanticsNodeInteraction) =
        interaction.fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }

    private fun assertChipsAreApart(first: String, second: String) {
        val one = compose.onNode(hasText(first) and hasClickAction()).fetchSemanticsNode()
        val two = compose.onNode(hasText(second) and hasClickAction()).fetchSemanticsNode()
        val gap = 8 * one.layoutInfo.density.density - 1
        val isBeside = two.positionInRoot.x - (one.positionInRoot.x + one.size.width) >= gap
        val isUnder = two.positionInRoot.y - (one.positionInRoot.y + one.size.height) >= gap
        assertTrue("${one.positionInRoot} ${two.positionInRoot}", isBeside || isUnder)
    }

    private fun assertOneChipPerLine(first: String, second: String) {
        val one = compose.onNode(hasText(first) and hasClickAction()).fetchSemanticsNode()
        val two = compose.onNode(hasText(second) and hasClickAction()).fetchSemanticsNode()
        val gap = 8 * one.layoutInfo.density.density - 1
        assertTrue(
            "${one.positionInRoot} ${two.positionInRoot}",
            two.positionInRoot.y - (one.positionInRoot.y + one.size.height) >= gap,
        )
        assertEquals(one.positionInRoot.x, two.positionInRoot.x, 1f)
    }

    private fun assertInFull(name: String, interaction: SemanticsNodeInteraction) {
        val layouts = mutableListOf<TextLayoutResult>()
        interaction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        val layout = layouts.single()
        assertFalse(name, layout.didOverflowHeight)
        // A line is measured, because `didOverflowWidth` is true for a short text narrower than its column.
        (0 until layout.lineCount).forEach { line ->
            val width = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue("$name: $width px in ${layout.size.width}", width <= layout.size.width + 1f)
            assertFalse(name, layout.isLineEllipsized(line))
        }
        assertEquals(name, layout.layoutInput.text.length, layout.getLineEnd(layout.lineCount - 1))
    }
}
