package com.multithreadedllc.prayercards.prayers

import android.content.res.Configuration
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerInteractionRecorder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.shell
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.DarkColorScheme
import com.multithreadedllc.prayercards.ui.theme.DarkIndexCardColors
import com.multithreadedllc.prayercards.ui.theme.LightColorScheme
import com.multithreadedllc.prayercards.ui.theme.LightIndexCardColors
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDateTime
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private val CREATED = LocalDateTime.of(2027, 3, 5, 9, 0)

private fun sample(
    frequency: PrayerFrequency = PrayerFrequency.Weekly,
    canNotify: Boolean = false,
    hour: Long? = 9,
    dayOfWeek: Long? = -1,
    dayOfMonth: Long? = -1,
    date: LocalDateTime? = null,
    isAnswered: Boolean = false,
    isImported: Boolean? = null,
    details: String? = null,
) = PrayerRequestRecord(
    id = 1,
    prayerCardId = 2,
    title = "PrayerDetailScreenTests prayer",
    details = details,
    canNotify = canNotify,
    prayerFrequency = frequency,
    isAnswered = isAnswered,
    answeredAtTicks = if (isAnswered) CREATED.ticks else null,
    notifyHour = hour,
    notifyMinute = 0,
    notifyDayOfWeek = dayOfWeek,
    notifyDayOfMonth = dayOfMonth,
    notifyDateTicks = date?.ticks,
    isImported = isImported,
    createdAtTicks = CREATED.ticks,
    updatedAtTicks = CREATED.ticks,
)

private fun page(
    prayer: PrayerRequestRecord = sample(),
    tags: List<String> = emptyList(),
    prayedCount: Int = 0,
) = PrayerPage.Loaded(
    prayer = prayer,
    cardTitle = "PrayerDetailScreenTests card",
    tags = tags.mapIndexed { index, name ->
        PrayerTagRecord(index + 1L, name, "#2E5A9A", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)
    },
    prayedCount = prayedCount,
)

/**
 * The page alone with the values a test names, and the page in the app over a database of the test's
 * own, whose names carry the test's name. The lists that link to a prayer are not built yet, so a flow
 * starts on Home and pushes the prayer's key.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerDetailScreenTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder by lazy { context.cacheDir.resolve("PrayerDetailScreenTests-${testName.methodName}") }
    private lateinit var database: PrayerDatabase
    private val store by lazy { PrayerStore(database) }
    private lateinit var navigator: Navigator
    private val snackbar = AppSnackbar()
    private val session =
        ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(Dispatchers.Main), announce = {})

    private var state by mutableStateOf(PrayerDetailState())
    private var locale by mutableStateOf("en-US")
    private val calls = mutableListOf<String>()

    @Before
    fun makeTheDatabase() {
        folder.deleteRecursively()
        database = PrayerDatabase.openOrCreate(folder.resolve("prayer_app.db").path)
        SchemaUpkeep.runAtLaunch(database)
    }

    @After
    fun removeTheDatabase() {
        database.close()
        folder.deleteRecursively()
    }

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun showContent(fontScale: Float = 1f, checkAccessibility: Boolean = true) {
        if (checkAccessibility) compose.enableAccessibilityChecks()
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.Locales(LocaleList(locale))) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                    Content()
                }
            }
        }
    }

    @Composable
    private fun Content() {
        PracticingPrayerTheme {
            PrayerDetailContent(
                state = state,
                isAskingDelete = false,
                onAskingDeleteChange = { calls += "ask $it" },
                onNavigateUp = { calls += "up" },
                onEdit = { calls += "edit" },
                onOpenCard = { calls += "card $it" },
                onOpenTag = { calls += "tag $it" },
                onMarkAnswered = { calls += "answered" },
                onMarkActive = { calls += "active" },
                onDelete = { calls += "delete" },
                onErrorShown = { calls += "error shown" },
            )
        }
    }

    /** The time of 9:00 as the device writes it in [languageTag]. */
    private fun nineOClock(languageTag: String): String {
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(languageTag))
        val time = GregorianCalendar(2000, Calendar.JANUARY, 1, 9, 0).time
        return DateFormat.getTimeFormat(context.createConfigurationContext(configuration)).format(time)
    }

    private fun assertReminderWordings(languageTag: String, monthDay: String, fullDate: String) {
        locale = languageTag
        state = PrayerDetailState(page())
        showContent()
        val time = nineOClock(languageTag)
        val march5 = LocalDateTime.of(2027, 3, 5, 0, 0)

        listOf(
            sample() to "Off",
            sample(PrayerFrequency.Daily, canNotify = true) to "Daily at $time",
            sample(PrayerFrequency.Daily, canNotify = true, hour = null) to "Daily at $time",
            sample(canNotify = true, dayOfWeek = 0) to "Weekly on Sunday at $time",
            sample(canNotify = true, dayOfWeek = 6) to "Weekly on Saturday at $time",
            sample(canNotify = true, dayOfWeek = -1) to "Weekly at $time",
            sample(canNotify = true, dayOfWeek = 7) to "Weekly at $time",
            sample(canNotify = true, dayOfWeek = null) to "Weekly at $time",
            sample(PrayerFrequency.Monthly, canNotify = true, dayOfMonth = 3) to "Monthly on the 3rd at $time",
            sample(PrayerFrequency.Monthly, canNotify = true, dayOfMonth = -1) to "Monthly at $time",
            sample(PrayerFrequency.Monthly, canNotify = true, dayOfMonth = 32) to "Monthly at $time",
            sample(PrayerFrequency.Yearly, canNotify = true, date = march5) to "Yearly on $monthDay at $time",
            sample(PrayerFrequency.OneTime, canNotify = true, date = march5) to "Once on $fullDate at $time",
        ).forEach { (prayer, words) ->
            compose.runOnIdle { state = PrayerDetailState(page(prayer)) }
            compose.onNodeWithText(words).assertIsDisplayed()
        }
        // Started is written as the "Once on" date is.
        compose.onNodeWithText(fullDate).assertIsDisplayed()
    }

    @Test
    fun eachReminderIsWordedInAmericanEnglish() {
        assertReminderWordings("en-US", monthDay = "Mar 5", fullDate = "Mar 5, 2027")
    }

    @Test
    fun eachReminderIsWordedInBritishEnglish() {
        assertReminderWordings("en-GB", monthDay = "5 Mar", fullDate = "5 Mar 2027")
    }

    @Test
    fun theReminderTimeFollowsThe12Or24HourSettingAfterAResume() {
        val before = shell("settings get system time_12_24").trim()
        try {
            shell("settings put system time_12_24 24")
            state = PrayerDetailState(page(sample(PrayerFrequency.Daily, canNotify = true, hour = 21)))
            showContent()
            compose.onNodeWithText("Daily at 21:00").assertIsDisplayed()

            shell("settings put system time_12_24 12")
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

            compose.onNodeWithText("Daily at 9:00", substring = true).assertIsDisplayed()
        } finally {
            shell(
                if (before == "null") "settings delete system time_12_24"
                else "settings put system time_12_24 $before",
            )
        }
    }

    @Test
    fun loadingShowsAnIndicatorAndAMissingPrayerSaysSoWithNoEdit() {
        showContent()
        val indicator = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
        indicator.assertIsDisplayed()
        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).assertDoesNotExist()

        compose.runOnIdle { state = PrayerDetailState(PrayerPage.NotFound) }

        indicator.assertDoesNotExist()
        compose.onNodeWithText(string(R.string.prayer_not_found)).assertIsDisplayed()
        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.card)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.delete_prayer)).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        compose.runOnIdle { assertEquals(listOf("up"), calls) }
    }

    @Test
    fun aPrayerWithNothingOptionalLeavesThoseRowsAndTagsOut() {
        state = PrayerDetailState(page(sample(details = "  ")))
        showContent()

        listOf(R.string.card, R.string.started, R.string.reminder).forEach {
            compose.onNodeWithText(string(it)).assertIsDisplayed()
        }
        listOf(R.string.answered, R.string.prayed, R.string.source, R.string.tags).forEach {
            compose.onNodeWithText(string(it)).assertDoesNotExist()
        }
        compose.onNodeWithText(string(R.string.mark_answered)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_prayer)).assertIsDisplayed()
        val isEmptyText = SemanticsMatcher("has an empty text") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.isBlank() }
        }
        compose.onAllNodes(isEmptyText, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun detailsOfOnlyZeroWidthSpacesAreNotShown() {
        state = PrayerDetailState(page(sample(details = "\u200B")))
        showContent()

        compose.onNodeWithText(string(R.string.card)).assertIsDisplayed()
        compose.onNodeWithText("\u200B", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun atTwiceTheFontScaleTheLoadingMissingAndFailedStatesShowInFull() {
        showContent(fontScale = 2f)
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()

        compose.runOnIdle { state = PrayerDetailState(PrayerPage.NotFound) }
        assertInFull(string(R.string.prayer_not_found))

        val message = "The disk that holds the prayers of this test is full, so nothing could be read"
        compose.runOnIdle { state = PrayerDetailState(PrayerPage.Failed(message)) }
        listOf(string(R.string.couldnt_update_prayer), message, string(R.string.retry)).forEach(::assertInFull)
    }

    private fun assertInFull(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        node.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertUncut(text, layouts.single())
    }

    @Test
    fun everyRowSitsInItsOrderAndIsOneItemWithItsLabelAndValue() {
        val prayer = sample(isAnswered = true, isImported = true, details = named("Details"))
        state = PrayerDetailState(page(prayer, prayedCount = 1))
        showContent()

        val tops = listOf(
            "PrayerDetailScreenTests prayer",
            named("Details"),
            string(R.string.card),
            string(R.string.started),
            string(R.string.reminder),
            string(R.string.answered),
            string(R.string.prayed),
            string(R.string.source),
        ).map { compose.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals(tops.sorted(), tops)
        compose.onNode(hasText(string(R.string.started)) and hasText("Mar 5, 2027")).assertHeightIsAtLeast(56.dp)
        compose.onNode(hasText(string(R.string.answered)) and hasText("Mar 5, 2027")).assertIsDisplayed()
        compose.onNode(hasText(string(R.string.prayed)) and hasText("1 time since Mar 5, 2027")).assertIsDisplayed()
        compose.onNode(hasText(string(R.string.source)) and hasText(string(R.string.imported))).assertIsDisplayed()
        compose.onNodeWithText("PrayerDetailScreenTests prayer")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        compose.runOnIdle { state = PrayerDetailState(page(prayer, prayedCount = 3)) }

        compose.onNodeWithText("3 times since Mar 5, 2027").assertIsDisplayed()
    }

    @Test
    fun theCardRowAndEachChipAreLinks() {
        state = PrayerDetailState(page(tags = listOf("Family PrayerDetailScreenTests")))
        showContent()

        compose.onNodeWithText(string(R.string.tags))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNode(hasText(string(R.string.card)) and hasText("PrayerDetailScreenTests card"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        // A touch at the label, away from the card's name, because the whole row opens the card.
        compose.onNodeWithText(string(R.string.card), useUnmergedTree = true).performClick()
        compose.onNodeWithText("Family PrayerDetailScreenTests")
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        compose.runOnIdle { assertEquals(listOf("card 2", "card 2", "tag 1"), calls) }
    }

    @Test
    fun fromTheLargeTextSwitchOnEachLabelSitsAboveItsValue() {
        state = PrayerDetailState(page(sample(isImported = true)))
        showContent(fontScale = 1.65f)

        listOf(
            R.string.card to "PrayerDetailScreenTests card",
            R.string.reminder to "Off",
            R.string.source to string(R.string.imported),
        ).forEach { (label, value) ->
            compose.onNodeWithText(string(label), useUnmergedTree = true).performScrollTo()
            val labelBounds = compose.onNodeWithText(string(label), useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val valueBounds = compose.onNodeWithText(value, useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            assertTrue("$labelBounds $valueBounds", labelBounds.bottom <= valueBounds.top)
            assertEquals(labelBounds.left, valueBounds.left, 1f)
        }
    }

    @Test
    fun fromTheLargeTextSwitchOnALabelIsSmallAndGrayAndItsValueLargerInTheTextColor() {
        state = PrayerDetailState(page(sample(isImported = true)))
        showContent(fontScale = 1.65f)
        val colors = scheme()

        listOf(R.string.card, R.string.started, R.string.reminder, R.string.source).forEach {
            val label = style(string(it))
            assertEquals(14f, label.fontSize.value)
            assertEquals(colors.onSurfaceVariant, label.color)
        }
        listOf("Off", string(R.string.imported)).forEach {
            val value = style(it)
            assertEquals(16f, value.fontSize.value)
            assertEquals(colors.onSurface, value.color)
        }
        val card = style("PrayerDetailScreenTests card")
        assertEquals(16f, card.fontSize.value)
        assertEquals(accentText(), card.color)
        compose.onNodeWithText(string(R.string.prayed)).assertDoesNotExist()
    }

    private fun style(text: String): TextStyle {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        return layouts.single().layoutInput.style
    }

    // The theme of [Content] follows the system.
    private fun isSystemDark() = context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun scheme() = if (isSystemDark()) DarkColorScheme else LightColorScheme

    private fun accentText() = (if (isSystemDark()) DarkIndexCardColors else LightIndexCardColors).accentText

    @Test
    fun belowTheLargeTextSwitchAValueSitsBesideItsLabel() {
        state = PrayerDetailState(page())
        showContent(fontScale = 1.64f)

        val label = compose.onNodeWithText(string(R.string.reminder), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val value = compose.onNodeWithText("Off", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$label $value", label.right <= value.left)
    }

    @Test
    fun oneButtonMarksAnsweredThenActive() {
        state = PrayerDetailState(page())
        showContent()
        compose.onNodeWithText(string(R.string.mark_answered)).assertHeightIsAtLeast(56.dp).performClick()

        compose.runOnIdle { state = PrayerDetailState(page(sample(isAnswered = true))) }
        compose.onNodeWithText(string(R.string.mark_answered)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.mark_active)).performClick()

        compose.runOnIdle { assertEquals(listOf("answered", "active"), calls) }
    }

    @Test
    fun whileAChangeRunsMarkDeleteAndEditAreDisabled() {
        state = PrayerDetailState(page(), isChanging = true)
        // No check, because a disabled button's words are below 4.5 to 1.
        showContent(checkAccessibility = false)

        compose.onNodeWithText(string(R.string.mark_answered)).assertIsNotEnabled().performClick()
        compose.onNodeWithText(string(R.string.delete_prayer)).assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }

        compose.runOnIdle { state = PrayerDetailState(page()) }
        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("edit"), calls) }
    }

    private class Seeded(val cardId: Long, val tagId: Long, val prayerId: Long)

    private fun seedCard(mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, AppPreferences(MemoryStore()))
            .create(CardDraft(title = named("Card"), protectionMode = mode), LocalDateTime.now())
            .id

    private fun seed(details: String? = null, mode: CardProtectionMode = CardProtectionMode.Unprotected): Seeded {
        val cardId = seedCard(mode)
        val tagId = TagStore(database).createTag(named("Tag"), "#2E5A9A", LocalDateTime.now()).id
        val draft = PrayerDraft(cardId, named("Prayer"), details = details, tagIds = listOf(tagId))
        return Seeded(cardId, tagId, store.create(draft, LocalDateTime.now()))
    }

    private fun EntryProviderScope<NavKey>.otherScreens(navigator: Navigator) {
        entry<AppTab> { tab ->
            Scaffold(snackbarHost = { AppSnackbarHost() }) { padding ->
                Text("Below ${tab.name}", Modifier.padding(padding))
            }
        }
        // Stands in for the editor, whose Delete this is.
        editorEntry<EditorRoute.PrayerEditor> { key ->
            Button(
                onClick = {
                    store.delete(checkNotNull(key.prayerId))
                    navigator.goBack()
                },
            ) {
                Text("Delete in editor")
            }
        }
    }

    @Composable
    private fun Shell() {
        PracticingPrayerTheme {
            CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                AppShell(
                    phase = AppServices.Phase.Open,
                    databaseGeneration = 0,
                    onTryAgain = {},
                    entries = { current ->
                        navigator = current
                        prayerDetailEntries({ database }, current, session) {}
                        otherScreens(current)
                    },
                )
            }
        }
    }

    private fun open(key: NavKey) {
        compose.waitForIdle()
        compose.runOnIdle { navigator.open(key) }
    }

    private fun showPrayer(prayerId: Long) {
        compose.setContent { Shell() }
        open(HomeRoute.Prayer(prayerId))
    }

    private fun top(destination: AppTab = AppTab.Home) = compose.runOnIdle { navigator.stack(destination).last() }

    private val deleteButton = hasText("Delete Prayer") and !hasAnyAncestor(isDialog())

    private val confirmDelete = hasText("Delete Prayer") and hasAnyAncestor(isDialog())

    private fun question() = compose.onNodeWithText(string(R.string.delete_named, named("Prayer")))

    /** Through the system, as the back button goes. A window that just opened takes keys once focused. */
    private fun pressBack() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    @Test
    fun thePageShowsAStoredPrayerAndNavigateUpGoesBack() {
        val seeded = seed(details = named("Details"))
        PrayerInteractionRecorder(database).recordPrayed(listOf(seeded.prayerId), LocalDateTime.now())
        compose.enableAccessibilityChecks()
        showPrayer(seeded.prayerId)

        await(named("Prayer"))
        compose.onNodeWithText(named("Details")).assertIsDisplayed()
        compose.onNodeWithText(named("Card")).assertIsDisplayed()
        compose.onNodeWithText(named("Tag")).assertIsDisplayed()
        compose.onNodeWithText("1 time since", substring = true).assertIsDisplayed()

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()

        await("Below Home")
        assertEquals(AppTab.Home, top())
    }

    @Test
    fun theCardAndTagLinksOpenWithinTheDestination() {
        val seeded = seed()
        showPrayer(seeded.prayerId)
        await(named("Prayer"))

        compose.onNodeWithText(named("Card")).performClick()
        assertEquals(HomeRoute.Card(seeded.cardId), top())
        compose.runOnIdle { navigator.goBack() }
        compose.onNodeWithText(named("Tag")).performClick()
        assertEquals(HomeRoute.TagPrayers(seeded.tagId), top())

        compose.runOnIdle { navigator.select(AppTab.Tags) }
        open(TagsRoute.Prayer(seeded.prayerId))
        await(named("Prayer"))
        compose.onNodeWithText(named("Tag")).performClick()
        assertEquals(TagsRoute.OpenedTag(seeded.tagId), top(AppTab.Tags))
        compose.runOnIdle { navigator.goBack() }
        compose.onNodeWithText(named("Card")).performClick()
        assertEquals(TagsRoute.Card(seeded.cardId), top(AppTab.Tags))
    }

    @Test
    fun markingShowsTheAnsweredRowAndItsMessageAndMarkingActiveTakesItAway() {
        val seeded = seed()
        showPrayer(seeded.prayerId)
        await(named("Prayer"))

        compose.onNodeWithText(string(R.string.mark_answered)).performScrollTo().performClick()

        await(string(R.string.prayer_marked_answered))
        compose.onNodeWithText(string(R.string.answered)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.mark_active)).performScrollTo().performClick()

        await(string(R.string.prayer_marked_active))
        compose.onNodeWithText(string(R.string.answered)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.mark_answered)).assertIsDisplayed()
    }

    @Test
    fun deleteAsksFirstAndCancelBackAndATapOutsideChangeNothing() {
        val seeded = seed()
        showPrayer(seeded.prayerId)
        await(named("Prayer"))

        listOf<() -> Unit>(
            { compose.onNodeWithText(string(R.string.cancel)).performClick() },
            ::pressBack,
            { compose.tapOutside() },
        ).forEach { dismiss ->
            compose.onNode(deleteButton).performScrollTo().performClick()
            question().assertIsDisplayed()

            dismiss()

            question().assertDoesNotExist()
        }
        assertEquals(1, stored().size)
        assertEquals(HomeRoute.Prayer(seeded.prayerId), top())

        compose.onNode(deleteButton).performClick()
        compose.onNode(confirmDelete).performClick()

        await(string(R.string.prayer_deleted))
        compose.onNodeWithText("Below Home").assertIsDisplayed()
        assertEquals(AppTab.Home, top())
        assertEquals(0, stored().size)
    }

    private fun stored() = store.prayers(PrayerSegment.All, isSessionUnlocked = true, includesArchived = true)

    @Test
    fun aDeleteInTheEditorClosesThePage() {
        val seeded = seed()
        showPrayer(seeded.prayerId)
        await(named("Prayer"))

        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).performClick()
        assertEquals(EditorRoute.PrayerEditor(seeded.prayerId, cardId = null), top())
        compose.onNodeWithText("Delete in editor").performClick()

        await("Below Home")
        compose.onNodeWithText(string(R.string.prayer_not_found)).assertDoesNotExist()
        assertEquals(AppTab.Home, top())
    }

    @Test
    fun aPrayerOnAHiddenCardIsNotFoundAndNothingOfItShows() {
        val seeded = seed(mode = CardProtectionMode.Hidden)
        showPrayer(seeded.prayerId)

        await(string(R.string.prayer_not_found))
        compose.onNodeWithText(named("Prayer")).assertDoesNotExist()
        compose.onNodeWithText(named("Card")).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).assertDoesNotExist()
    }

    @Test
    fun aPrayerInALockedCollectionIsNotFound() {
        val seeded = seed()
        database.write {
            it.execSQL(
                "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, " +
                    "CreatedAt, UpdatedAt) VALUES ('${named("Collection")}', 0, 0, 1, 1, 0, 0)",
            )
            it.execSQL("UPDATE PrayerCard SET BoxId = last_insert_rowid() WHERE Id = ${seeded.cardId}")
        }
        showPrayer(seeded.prayerId)

        await(string(R.string.prayer_not_found))
        compose.onNodeWithText(named("Prayer")).assertDoesNotExist()
    }

    @Test
    fun thePageReadsAgainWhenTheAppComesBack() {
        val seeded = seed()
        showPrayer(seeded.prayerId)
        await(named("Prayer"))

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val changed = PrayerDraft(seeded.cardId, named("Changed"))
        store.update(seeded.prayerId, changed, LocalDateTime.now())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        await(named("Changed"))
    }

    @Test
    fun aFailedMarkShowsItsMessageAndKeepsThePage() {
        val seeded = seed()
        database.write {
            it.execSQL(
                "CREATE TRIGGER refuse_update BEFORE UPDATE ON PrayerRequest " +
                    "BEGIN SELECT RAISE(ABORT, 'refused by the test'); END",
            )
        }
        showPrayer(seeded.prayerId)
        await(named("Prayer"))

        compose.onNodeWithText(string(R.string.mark_answered)).performScrollTo().performClick()

        await(string(R.string.couldnt_update_prayer))
        compose.onNodeWithText("refused by the test", substring = true).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.prayer_marked_answered)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.ok)).performClick()
        compose.onNodeWithText(string(R.string.couldnt_update_prayer)).assertDoesNotExist()
        compose.onNodeWithText(named("Prayer")).assertIsDisplayed()
    }

    @Test
    fun aFailedFirstReadShowsItsMessageAndRetryReadsAgain() {
        val seeded = seed()
        database.write { it.execSQL("ALTER TABLE PrayerInteraction RENAME TO PrayerInteractionAway") }
        showPrayer(seeded.prayerId)

        await(string(R.string.couldnt_update_prayer))
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText(named("Prayer")).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).assertIsDisplayed()

        database.write { it.execSQL("ALTER TABLE PrayerInteractionAway RENAME TO PrayerInteraction") }
        compose.onNodeWithText(string(R.string.retry)).performClick()

        await(named("Prayer"))
    }

    @Test
    fun theDeleteQuestionAndScrollPositionSurviveASwitchOfDestinationAndARestore() {
        val seeded = seed(details = "A long line of details. ".repeat(200))
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Shell() }
        open(HomeRoute.Prayer(seeded.prayerId))
        await(named("Prayer"))
        compose.onNode(deleteButton).performScrollTo()

        compose.runOnIdle { navigator.select(AppTab.Cards) }
        await("Below Cards")
        compose.runOnIdle { navigator.select(AppTab.Home) }
        compose.onNode(deleteButton).assertIsDisplayed()
        compose.onNodeWithText(named("Prayer")).assertIsNotDisplayed()
        compose.onNode(deleteButton).performClick()

        restoration.emulateSavedInstanceStateRestore()

        question().assertIsDisplayed()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.onNode(deleteButton).assertIsDisplayed()
        compose.onNodeWithText(named("Prayer")).assertIsNotDisplayed()
    }

    private companion object {
        const val SETTLE_MILLIS = 300L
        const val TIMEOUT_MILLIS = 10_000L
    }
}
