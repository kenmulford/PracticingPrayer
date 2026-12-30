package com.multithreadedllc.prayercards.confidential

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.defaultAppSnackbar
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.items
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** What the app closes when it locks as it is left, with the app's own session and database. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ProtectedContentLockTests {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val services
        get() = (instrumentation.targetContext.applicationContext as PracticingPrayerApplication).services

    private val session get() = services.confidential

    private val database: PrayerDatabase get() = checkNotNull(services.database)

    // The database is the app's own, which keeps what earlier runs wrote.
    private val suffix = UUID.randomUUID().toString().take(8)

    private val cards = mutableListOf<Long>()

    private fun string(id: Int) = instrumentation.targetContext.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private val inADialog = hasSetTextAction() and hasAnyAncestor(isDialog())

    @Before
    fun startLockedOnHome() {
        StubDeviceOwnerAuthenticator.testOutcome = DeviceOwnerAuthOutcome.Success
        await(destination(R.string.home))
        choose(R.string.home)
        compose.runOnUiThread { session.relock() }
        clearMessages()
    }

    @After
    fun lockAndDeleteTheCards() {
        compose.runOnUiThread {
            services.closePrayerTime()
            session.relock()
        }
        StubDeviceOwnerAuthenticator.testOutcome = null
        cards.forEach { CardMutations(database, services.preferences).delete(it) }
        clearMessages()
    }

    @Test
    fun aProtectedPageIsGoneAfterTheAppIsLeft() {
        val title = "Locked prayer $suffix"
        lockedPrayer(title)
        unlock()
        openPrayerPage(title)

        leaveAndReturn()

        await(hasSetTextAction() and hasText(suffix))
        compose.onNode(hasContentDescription(string(R.string.edit_prayer))).assertDoesNotExist()
        compose.onNode(row(title)).assertDoesNotExist()

        unlock()

        await(row(title))
        compose.onNode(hasContentDescription(string(R.string.edit_prayer))).assertDoesNotExist()
    }

    @Test
    fun aProtectedEditorClosesWithNothingWrittenOrAsked() {
        val title = "Locked prayer $suffix"
        val prayer = lockedPrayer(title)
        unlock()
        openPrayerPage(title)
        compose.onNodeWithContentDescription(string(R.string.edit_prayer)).performClick()
        await(inADialog and hasText(title))
        type(inADialog and hasText(title), "Changed $suffix")

        leaveAndReturn()

        await(hasSetTextAction() and hasText(suffix))
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        compose.onNodeWithText(string(R.string.discard_changes)).assertDoesNotExist()
        compose.onNode(hasContentDescription(string(R.string.edit_prayer))).assertDoesNotExist()
        assertEquals(title, database.read { PrayerRequestRecord.fetch(it, prayer) }?.title)
    }

    @Test
    fun anUnprotectedEditorKeepsItsTypedText() {
        unlock()
        choose(R.string.tags)
        await(hasContentDescription(string(R.string.new_tag)))
        compose.onNodeWithContentDescription(string(R.string.new_tag)).performClick()
        await(inADialog)
        type(inADialog, "Typed $suffix")

        leaveAndReturn()

        await(inADialog and hasText("Typed $suffix"))
        compose.onNode(inADialog).assertIsDisplayed()
    }

    @Test
    fun anActivityRecreatedWhileAwayShowsNoProtectedPageOrPrayerTime() {
        val title = "Locked prayer $suffix"
        val prayer = lockedPrayer(title)
        unlock()
        openPrayerPage(title)
        val items = PrayerStore(database)
            .prayers(PrayerSegment.All, isSessionUnlocked = true, includesArchived = false)
            .items(withIds = listOf(prayer))
        assertTrue(services.showPrayerTime(items))
        await(hasContentDescription(string(R.string.close_prayer_time)))

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        await(hasSetTextAction() and hasText(suffix))
        compose.waitUntilDoesNotExist(hasContentDescription(string(R.string.close_prayer_time)), TIMEOUT_MILLIS)
        compose.onNode(hasContentDescription(string(R.string.edit_prayer))).assertDoesNotExist()
        assertNull(services.prayerSession.value)
    }

    @Test
    fun theCollectionsPageGivesWayToSettings() {
        unlock()
        choose(R.string.settings)
        val collectionsRow = hasText(string(R.string.collections)) and hasClickAction()
        await(collectionsRow)
        compose.onNode(collectionsRow).performClick()
        // The button of the page, or of its empty state.
        val add = hasContentDescription(string(R.string.add_collection)) or hasText(string(R.string.add_collection))
        await(add)

        leaveAndReturn()

        await(hasText(string(R.string.about)) and hasClickAction())
        compose.onNode(add).assertDoesNotExist()
    }

    /** A prayer on a Locked card of its own. */
    private fun lockedPrayer(title: String): Long {
        val card = CardMutations(database, services.preferences).create(
            CardDraft("Locked card $suffix", protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
        ).id
        cards += card
        return PrayerStore(database).create(PrayerDraft(card, title), LocalDateTime.now())
    }

    private fun openPrayerPage(title: String) {
        choose(R.string.prayers)
        await(hasSetTextAction())
        type(hasSetTextAction(), suffix)
        await(row(title))
        compose.onNode(row(title)).performClick()
        await(hasContentDescription(string(R.string.edit_prayer)))
    }

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun await(node: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(node, TIMEOUT_MILLIS)

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    /** Sets the text with no focus, so that no keyboard covers the screen. */
    private fun type(field: SemanticsMatcher, text: String) {
        compose.onNode(field).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun unlock() {
        assertTrue(
            runBlocking {
                withContext(Dispatchers.Main) { session.authenticate(R.string.show_confidential_cards) }
            },
        )
        clearMessages()
    }

    private fun leaveAndReturn() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    private fun clearMessages() = compose.waitUntil(TIMEOUT_MILLIS) {
        val showing = defaultAppSnackbar.hostState.currentSnackbarData ?: return@waitUntil true
        compose.runOnUiThread { showing.dismiss() }
        false
    }
}
