package com.multithreadedllc.prayercards.reminders

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import java.time.LocalDateTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** A reminder set on the app's own screens leaves its alarm pending. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ReminderRebuildFlowTests {
    @get:Rule
    val testName = TestName()

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val services = (context.applicationContext as PracticingPrayerApplication).services
    private val center = SystemReminderCenter(context, prayerIds = { emptyList() })

    private var prayerId = 0L
    private var cardId = 0L

    private val title get() = "Reminded ${testName.methodName}"

    private fun Job.await() = runBlocking { withTimeout(TIMEOUT_MILLIS) { join() } }

    private fun string(id: Int) = context.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    @Before
    fun seedAPrayerOfTheTestsOwn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        allowExactAlarms()
        services.openIfNeeded().await()
        services.preferences.allowNotifications = true
        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        cardId = CardMutations(database, services.preferences)
            .create(CardDraft("Card ${testName.methodName}"), now)
            .id
        prayerId = PrayerStore(database).create(PrayerDraft(cardId, title), now)
    }

    @After
    fun removeWhatTheTestMade() {
        val database = checkNotNull(services.database)
        PrayerStore(database).delete(prayerId)
        database.write { it.execSQL("DELETE FROM PrayerCard WHERE Id = $cardId") }
        services.reconcileReminders().await()
    }

    @Test
    fun aReminderSetFromHomeLeavesItsAlarmPending() {
        val row = hasText(title) and hasClickAction() and !hasSetTextAction()
        val edit = hasContentDescription(string(R.string.edit_prayer))
        val remindMe = hasText(string(R.string.remind_me)) and isToggleable()
        assertTrue(center.recordedRequests().none { it.prayerId == prayerId })

        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(destination(R.string.home)).assertIsSelected()
        compose.onNode(destination(R.string.prayers)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput(title)
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitUntilAtLeastOneExists(row, TIMEOUT_MILLIS)
        compose.onNode(row).performClick()
        compose.waitUntilAtLeastOneExists(edit, TIMEOUT_MILLIS)
        compose.onNode(edit).performClick()
        compose.waitUntilAtLeastOneExists(remindMe, TIMEOUT_MILLIS)
        compose.onNode(remindMe).performScrollTo().performClick()
        compose.onNode(hasText(string(R.string.repeat))).performScrollTo().performClick()
        compose.onNode(hasText(string(R.string.daily)) and hasAnyAncestor(isPopup())).performClick()
        compose.onNode(hasText(string(R.string.save))).performClick()

        compose.waitUntilDoesNotExist(remindMe, TIMEOUT_MILLIS)
        compose.waitUntil(TIMEOUT_MILLIS) { center.recordedRequests().any { it.prayerId == prayerId } }
        val fireAt = center.recordedRequests().single { it.prayerId == prayerId }.fireAt.toEpochMilli()
        assertTrue(pendingAlarms(ReminderAlarmReceiver::class.java.name).any { it.fireAtMillis == fireAt })
    }
}
