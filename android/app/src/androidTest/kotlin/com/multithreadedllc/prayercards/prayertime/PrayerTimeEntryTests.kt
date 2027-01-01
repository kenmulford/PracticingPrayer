package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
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
import com.multithreadedllc.prayercards.cardOnPage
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/**
 * Every control that starts Prayer Time outside Home's button, from Home over a database of the test's
 * own, whose collections, cards, prayers and tags carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeEntryTests {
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
    private var services: AppServices? = null

    private val name: String
        get() = testName.methodName

    private val collectionName: String
        get() = "Collection $name".take(CollectionStore.maxNameLength)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerTimeEntryTests-$name")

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

    private fun AppServices.addCollection(title: String): Long =
        CollectionStore(checkNotNull(database)).create(title, LocalDateTime.now()).id

    private fun AppServices.addCard(title: String, collectionId: Long = 0): Long =
        CardMutations(checkNotNull(database), preferences)
            .create(CardDraft(title, boxId = collectionId), LocalDateTime.now())
            .id

    private fun AppServices.addPrayer(cardId: Long, title: String, tagIds: List<Long> = emptyList()): Long =
        PrayerStore(checkNotNull(database))
            .create(PrayerDraft(cardId, title, tagIds = tagIds), LocalDateTime.now())

    private fun AppServices.answer(prayerId: Long) =
        PrayerStore(checkNotNull(database)).markAnswered(prayerId, now = LocalDateTime.now())

    private fun startOnHome(services: AppServices) {
        compose.setContent { Themed { AppShell(services) } }
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun row(text: String) = hasText(text) and hasClickAction()

    private fun await(matcher: SemanticsMatcher) =
        compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun open(vararg rows: String) = rows.forEach {
        await(row(it))
        compose.onNode(row(it)).performClick()
    }

    private fun openFromCardsTab(vararg rows: String) {
        compose.onNode(destination(R.string.cards)).performClick()
        open(*rows)
    }

    private fun barButton(description: Int): SemanticsNodeInteraction =
        compose.onNode(hasContentDescription(string(description)))

    private fun tapBarButton(description: Int) {
        await(hasContentDescription(string(description)) and isEnabled())
        barButton(description).performClick()
    }

    private fun longPress(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performTouchInput { longClick() }
    }

    // The card page also has a button that says "Pray".
    private fun prayFromMenuOf(prayer: String) {
        longPress(row(prayer))
        val item = row(string(R.string.pray)) and hasAnyAncestor(isPopup())
        await(item)
        compose.onNode(item).assertIsEnabled().performClick()
    }

    private fun assertPraying(services: AppServices, vararg titles: String) {
        await(hasContentDescription(string(R.string.close_prayer_time)))
        assertEquals(titles.toList(), services.prayerSession.value?.items?.map { it.record.title })
    }

    private fun closePrayerTime(services: AppServices) {
        compose.onNode(hasContentDescription(string(R.string.close_prayer_time))).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { services.prayerSession.value == null }
        compose.waitForIdle()
    }

    private fun prayers(count: Int) =
        compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count)

    /** Prayer Time over the page that shows, as a tapped reminder opens it, in which [prayerId] is answered. */
    private fun answerInPrayerTime(services: AppServices, cardId: Long, prayerId: Long) {
        val items = PrayerTimeLauncher(checkNotNull(services.database))
            .items(PrayerTimeScope.Cards(setOf(cardId)), isSessionUnlocked = false)
        compose.runOnIdle { services.showPrayerTime(items) }
        await(hasContentDescription(string(R.string.close_prayer_time)))
        services.answer(prayerId)
        closePrayerTime(services)
    }

    @Test
    fun aPrayersPageShowsWhatPrayerTimeChanged() {
        val services = openServices()
        val card = services.addCard("Card $name")
        val prayer = services.addPrayer(card, "Chosen $name")
        startOnHome(services)
        compose.onNode(destination(R.string.prayers)).performClick()
        open("Chosen $name")
        await(row(string(R.string.mark_answered)))

        answerInPrayerTime(services, card, prayer)

        await(row(string(R.string.mark_active)))
    }

    @Test
    fun aTagsCountShowsWhatPrayerTimeChanged() {
        val services = openServices()
        val tag = TagStore(checkNotNull(services.database))
            .createTag("Tag $name", "#1E7870", LocalDateTime.now())
            .id
        val card = services.addCard("Card $name")
        val prayer = services.addPrayer(card, "Chosen $name", listOf(tag))
        services.addPrayer(card, "Other $name", listOf(tag))
        startOnHome(services)
        compose.onNode(destination(R.string.tags)).performClick()
        await(row("Tag $name") and hasContentDescription(prayers(2)))

        answerInPrayerTime(services, card, prayer)

        await(row("Tag $name") and hasContentDescription(prayers(1)))
    }

    @Test
    fun aFoundCardsCountShowsWhatPrayerTimeChanged() {
        val services = openServices()
        val card = services.addCard("Card $name")
        val prayer = services.addPrayer(card, "Chosen $name")
        services.addPrayer(card, "Other $name")
        compose.setContent { Themed { WithoutKeyboard { AppShell(services) } } }
        compose.onNode(destination(R.string.cards)).performClick()
        await(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextReplacement("Card $name")
        val found = row("Card $name") and !hasSetTextAction()
        await(found and hasContentDescription(prayers(2)))

        answerInPrayerTime(services, card, prayer)

        await(found and hasContentDescription(prayers(1)))
    }

    @Test
    fun aCollectionsPrayOpensItsActivePrayersAndThePageComesBack() {
        val services = openServices()
        val collection = services.addCollection(collectionName)
        val card = services.addCard("Card $name", collection)
        services.addPrayer(card, "Active $name")
        services.answer(services.addPrayer(card, "Answered $name"))
        services.addPrayer(services.addCard("Elsewhere $name"), "Elsewhere prayer $name")
        startOnHome(services)
        openFromCardsTab(collectionName)

        tapBarButton(R.string.pray)

        assertPraying(services, "Active $name")
        closePrayerTime(services)
        await(cardOnPage("Card $name"))
    }

    @Test
    fun looseCardsPrayOpensTheirActivePrayers() {
        val services = openServices()
        services.addPrayer(services.addCard("Card $name"), "Loose $name")
        val collection = services.addCollection(collectionName)
        services.addPrayer(services.addCard("Kept $name", collection), "Kept prayer $name")
        startOnHome(services)
        openFromCardsTab(string(R.string.loose_cards))

        tapBarButton(R.string.pray)

        assertPraying(services, "Loose $name")
    }

    @Test
    fun prayerTimeInPrayersOpensTheListAsChosenAndIsOffForAnswered() {
        val services = openServices()
        val card = services.addCard("Card $name")
        services.addPrayer(card, "Active $name")
        services.answer(services.addPrayer(card, "Answered $name"))
        startOnHome(services)
        compose.onNode(destination(R.string.prayers)).performClick()
        await(destination(R.string.all))
        compose.onNode(destination(R.string.all)).performClick()
        await(row("Answered $name"))

        tapBarButton(R.string.prayer_time)

        assertPraying(services, "Active $name")
        closePrayerTime(services)
        compose.onNode(destination(R.string.all)).assertIsSelected()

        compose.onNode(destination(R.string.answered)).performClick()
        compose.waitUntilDoesNotExist(row("Active $name"), TIMEOUT_MILLIS)
        barButton(R.string.prayer_time).assertIsNotEnabled()
    }

    @Test
    fun aRowsPrayInPrayersOpensThatOnePrayer() {
        val services = openServices()
        val card = services.addCard("Card $name")
        services.addPrayer(card, "Chosen $name")
        services.addPrayer(card, "Other $name")
        startOnHome(services)
        compose.onNode(destination(R.string.prayers)).performClick()

        prayFromMenuOf("Chosen $name")

        assertPraying(services, "Chosen $name")
    }

    @Test
    fun aRowsPrayOnTheCardPageOpensThatOnePrayer() {
        val services = openServices()
        val card = services.addCard("Card $name")
        services.addPrayer(card, "Chosen $name")
        services.addPrayer(card, "Other $name")
        startOnHome(services)
        openFromCardsTab(string(R.string.loose_cards))
        await(cardOnPage("Card $name"))
        compose.onNode(cardOnPage("Card $name")).performClick()

        prayFromMenuOf("Chosen $name")

        assertPraying(services, "Chosen $name")
    }

    @Test
    fun aRowsPrayOnATagPageOpensThatOnePrayer() {
        val services = openServices()
        val tag = TagStore(checkNotNull(services.database))
            .createTag("Tag $name", "#1E7870", LocalDateTime.now())
            .id
        val card = services.addCard("Card $name")
        services.addPrayer(card, "Chosen $name", listOf(tag))
        services.addPrayer(card, "Other $name", listOf(tag))
        startOnHome(services)
        compose.onNode(destination(R.string.tags)).performClick()
        open("Tag $name")

        prayFromMenuOf("Chosen $name")

        assertPraying(services, "Chosen $name")
    }

    @Test
    fun prayIsOffWithNoActivePrayerAndGoneWhileCardsAreSelected() {
        val services = openServices()
        val collection = services.addCollection(collectionName)
        val card = services.addCard("Card $name", collection)
        services.answer(services.addPrayer(card, "Answered $name"))
        startOnHome(services)
        openFromCardsTab(collectionName)
        await(cardOnPage("Card $name"))

        barButton(R.string.pray).assertIsNotEnabled()

        longPress(cardOnPage("Card $name"))
        compose.waitUntilDoesNotExist(hasContentDescription(string(R.string.pray)), TIMEOUT_MILLIS)
    }

    @Test
    fun aFailedReadGivesTheDialogAndLeavesThePersonOnThePage() {
        val services = openServices()
        val collection = services.addCollection(collectionName)
        services.addPrayer(services.addCard("Card $name", collection), "Active $name")
        startOnHome(services)
        openFromCardsTab(collectionName)
        await(hasContentDescription(string(R.string.pray)) and isEnabled())
        checkNotNull(services.database).close()
        val title = hasText(string(R.string.couldnt_start_prayer_time))
        val leaves = listOf<() -> Unit>(
            { compose.onNode(row(string(R.string.ok))).performClick() },
            {
                settleWindow()
                compose.pressSystemBack()
            },
            {
                settleWindow()
                compose.tapOutside()
            },
        )

        leaves.forEach { leave ->
            tapBarButton(R.string.pray)
            await(title)
            leave()
            compose.waitUntilDoesNotExist(title, TIMEOUT_MILLIS)
        }

        assertNull(services.prayerSession.value)
        compose.onNode(cardOnPage("Card $name")).assertExists()
    }

    // A window that just opened takes keys and touches only once the system has settled it.
    private fun settleWindow() {
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
    }

    @Test
    @LargestSizes
    fun bothControlsStayInTheBarsAtTheLargestSizes() {
        val services = openServices()
        services.addPrayer(services.addCard("Card $name"), "Active $name")
        startOnHome(services)

        openFromCardsTab(string(R.string.loose_cards))
        assertFullTarget(R.string.pray)

        compose.onNode(destination(R.string.prayers)).performClick()
        assertFullTarget(R.string.prayer_time)
    }

    private fun assertFullTarget(description: Int) {
        await(hasContentDescription(string(description)) and isEnabled())
        val button = barButton(description)
        compose.assertOnScreen(button)
        val touch = button.fetchSemanticsNode().touchBoundsInRoot
        val smallest = 48 * compose.activity.resources.displayMetrics.density - 1
        assertTrue("$touch", touch.width >= smallest && touch.height >= smallest)
    }
}
