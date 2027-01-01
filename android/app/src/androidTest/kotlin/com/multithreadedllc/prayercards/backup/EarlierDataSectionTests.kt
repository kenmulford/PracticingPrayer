package com.multithreadedllc.prayercards.backup

import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.backup.KeptDatabase
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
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
private const val PAGE_TAG = "backup-page"

private val morning = LocalDateTime.of(2026, 12, 20, 8, 14).atZone(ZoneId.systemDefault()).toInstant()
private val evening = LocalDateTime.of(2026, 11, 2, 19, 30).atZone(ZoneId.systemDefault()).toInstant()
private val morningFile = File("prayer_app_kept_morning.db")
private val eveningFile = File("prayer_app_kept_evening.db")

/** The section with rows that a test names, and the page in the app over kept files of the test's own. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class EarlierDataSectionTests {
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

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("EarlierDataSectionTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    private fun string(id: Int, vararg values: Any) = compose.activity.getString(id, *values)

    private fun dateAndTime(instant: java.time.Instant): String {
        val date = Date.from(instant)
        return string(
            R.string.date_at_time,
            DateFormat.getMediumDateFormat(compose.activity).format(date),
            DateFormat.getTimeFormat(compose.activity).format(date),
        )
    }

    private fun counts(cards: Int, prayers: Int): String {
        val resources = compose.activity.resources
        return string(
            R.string.card_and_prayer_counts,
            resources.getQuantityString(R.plurals.card_count, cards, cards),
            resources.getQuantityString(R.plurals.prayer_count, prayers, prayers),
        )
    }

    private fun showPage(
        rows: List<EarlierDataRow>,
        width: Int = 400,
        fontScale: Float = 1f,
        isBusy: Boolean = false,
    ) = compose.setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(DpSize(width.dp, 800.dp)) then
                DeviceConfigurationOverride.FontScale(fontScale),
        ) {
            PracticingPrayerTheme {
                BackupRestoreContent(
                    isBusy = isBusy,
                    isRunning = isBusy,
                    onBackUpNow = {},
                    onNavigateUp = {},
                    modifier = Modifier.testTag(PAGE_TAG),
                    restoreGroup = { RestoreGroup(isBusy = isBusy, isChecking = false, onRestore = {}) },
                    earlierData = { EarlierDataGroup(rows) },
                )
            }
        }
    }

    private fun heading() = compose.onNodeWithText(string(R.string.earlier_data_found))

    private fun footer() = compose.onNodeWithText(string(R.string.older_data_kept))

    private fun row(text: String) = compose.onNode(hasText(text))

    private fun top(text: String) = row(text).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun withNoRowThereIsNoHeadingOrFooter() {
        showPage(emptyList())

        heading().assertDoesNotExist()
        footer().assertDoesNotExist()
    }

    @Test
    fun theSectionStandsBelowTheRestoreGroupWithOneStopForEachRow() {
        showPage(
            listOf(
                EarlierDataRow(morningFile, morning, KeptDatabase.Counts(cards = 12, prayers = 48)),
                EarlierDataRow(eveningFile, evening, KeptDatabase.Counts(cards = 1, prayers = 1)),
            ),
            isBusy = true,
        )

        heading().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        assertTrue(heading().fetchSemanticsNode().boundsInRoot.top > top(string(R.string.replace_data_description)))
        for ((date, count) in listOf(
            dateAndTime(morning) to counts(12, 48),
            dateAndTime(evening) to counts(1, 1),
        )) {
            val node = row(date)
            node.assertIsDisplayed().assertHasNoClickAction()
            assertEquals(
                listOf(date, count),
                node.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text },
            )
        }
        assertTrue(top(dateAndTime(morning)) < top(dateAndTime(evening)))
        assertTrue(top(string(R.string.older_data_kept)) > top(dateAndTime(evening)))
    }

    @Test
    fun aRowWithNoCountsShowsItsDateAndTimeAlone() {
        showPage(listOf(EarlierDataRow(morningFile, morning, counts = null)))

        assertEquals(
            listOf(dateAndTime(morning)),
            row(dateAndTime(morning)).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text },
        )
    }

    @Test
    fun atTwiceTheTextSizeThePageScrollsToTheFooter() {
        val rows = List(6) {
            val changed = morning.minusSeconds(86_400L * it)
            EarlierDataRow(File("prayer_app_kept_$it.db"), changed, KeptDatabase.Counts(12, 48))
        }
        showPage(rows, fontScale = 2f)

        footer().performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aWideWindowCentersTheSectionAt600() {
        showPage(listOf(EarlierDataRow(morningFile, morning, KeptDatabase.Counts(12, 48))), width = 900)

        val page = compose.onNodeWithTag(PAGE_TAG).fetchSemanticsNode().boundsInRoot
        val row = row(dateAndTime(morning)).fetchSemanticsNode().boundsInRoot

        assertTrue("${row.width} px", row.width <= with(compose.density) { 600.dp.toPx() })
        assertEquals(page.center.x, row.center.x, 2f)
    }

    @Test
    fun thePageCountsItsKeptFileAndFollowsALockAndAnUnlock() {
        directory.deleteRecursively()
        directory.mkdirs()
        val kept = directory.resolve("prayer_app_kept_a.db")
        PrayerDatabase.openOrCreate(kept.path).use { database ->
            SchemaUpkeep.runAtLaunch(database)
            val cards = CardMutations(database, preferences)
            cards.create(CardDraft("Kept open"), LocalDateTime.now())
            cards.create(
                CardDraft("Kept guarded", protectionMode = CardProtectionMode.LockedVisible),
                LocalDateTime.now(),
            )
        }
        assertTrue(kept.setLastModified(morning.toEpochMilli()))
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
            authenticator = { DeviceOwnerAuthOutcome.Success },
        )
        services = opened
        opened.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        compose.setContent { PracticingPrayerTheme { AppShell(opened) } }

        compose.onNode(hasText(string(R.string.settings)) and isSelectable()).performClick()
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.backup_and_restore)) and hasClickAction()).performClick()
        compose.waitUntilAtLeastOneExists(hasText(counts(1, 0)), TIMEOUT_MILLIS)

        compose.runOnUiThread { opened.confidential.toggle() }
        compose.waitUntilAtLeastOneExists(hasText(counts(2, 0)), TIMEOUT_MILLIS)

        compose.runOnUiThread { opened.confidential.relock() }
        compose.waitUntilAtLeastOneExists(hasText(counts(1, 0)), TIMEOUT_MILLIS)
        row(dateAndTime(morning)).assertIsDisplayed()
        compose.onNodeWithText("Kept guarded", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Kept open", substring = true).assertDoesNotExist()
    }
}
