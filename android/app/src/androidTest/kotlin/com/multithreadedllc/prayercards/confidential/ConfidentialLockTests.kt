package com.multithreadedllc.prayercards.confidential

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.defaultAppSnackbar
import com.multithreadedllc.prayercards.instrumentation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The app's own session, whose system prompt the stub answers. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ConfidentialLockTests {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val services
        get() = (instrumentation.targetContext.applicationContext as PracticingPrayerApplication).services

    private val session get() = services.confidential

    private fun string(id: Int) = instrumentation.targetContext.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    @Before
    fun startLockedOnHome() {
        StubDeviceOwnerAuthenticator.testOutcome = DeviceOwnerAuthOutcome.Success
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(destination(R.string.home)).performClick()
        compose.runOnUiThread { session.relock() }
        clearMessages()
    }

    @After
    fun lockAndGiveTheSystemPromptBack() {
        compose.runOnUiThread {
            services.pinFlow.cancel()
            session.relock()
        }
        StubDeviceOwnerAuthenticator.testOutcome = null
        clearMessages()
    }

    private fun authenticate(): Boolean = runBlocking {
        withContext(Dispatchers.Main) { session.authenticate(R.string.show_confidential_cards) }
    }

    private fun clearMessages() = compose.waitUntil(TIMEOUT_MILLIS) {
        val showing = defaultAppSnackbar.hostState.currentSnackbarData ?: return@waitUntil true
        compose.runOnUiThread { showing.dismiss() }
        false
    }

    private fun assertNoMessage() {
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        assertNull(defaultAppSnackbar.hostState.currentSnackbarData?.visuals?.message)
    }

    private fun awaitMessage(id: Int) = compose.waitUntilAtLeastOneExists(hasText(string(id)), TIMEOUT_MILLIS)

    @Test
    fun theStubsSuccessUnlocksAndSaysSo() {
        assertTrue(authenticate())

        assertTrue(session.isUnlocked.value)
        awaitMessage(R.string.confidential_cards_unlocked)
    }

    @Test
    fun theStubsCancelStaysLockedAndSaysNothing() {
        StubDeviceOwnerAuthenticator.testOutcome = DeviceOwnerAuthOutcome.Failed

        assertFalse(authenticate())

        assertFalse(session.isUnlocked.value)
        assertNoMessage()
    }

    @Test
    fun withNoScreenLockAndNoPinClosingSetPinLeavesTheSessionLocked() {
        StubDeviceOwnerAuthenticator.testOutcome = DeviceOwnerAuthOutcome.PasscodeNotSet
        val answer = MainScope().async { session.authenticate(R.string.show_confidential_cards) }
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.set_pin)), TIMEOUT_MILLIS)

        compose.onNodeWithContentDescription(string(R.string.close)).performClick()

        assertFalse(runBlocking { withTimeout(TIMEOUT_MILLIS) { answer.await() } })
        assertFalse(session.isUnlocked.value)
        assertNoMessage()
    }

    @Test
    fun toggleUnlocksAndLocksWithAMessageForEach() {
        compose.runOnUiThread { session.toggle() }
        awaitMessage(R.string.confidential_cards_unlocked)
        assertTrue(session.isUnlocked.value)
        clearMessages()

        compose.runOnUiThread { session.toggle() }

        awaitMessage(R.string.confidential_cards_locked)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun anEditorShowsTheMessageItself() {
        compose.onNode(destination(R.string.tags)).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.new_tag)), TIMEOUT_MILLIS)
        compose.onNodeWithContentDescription(string(R.string.new_tag)).performClick()
        compose.waitUntilAtLeastOneExists(isDialog(), TIMEOUT_MILLIS)

        compose.runOnUiThread { session.toggle() }

        val inTheEditor = hasText(string(R.string.confidential_cards_unlocked)) and hasAnyAncestor(isDialog())
        compose.waitUntilAtLeastOneExists(inTheEditor, TIMEOUT_MILLIS)
        compose.onNode(inTheEditor).assertIsDisplayed()
    }

    @Test
    fun stoppingTheAppLocksTheSessionAndSaysNothing() {
        assertTrue(authenticate())
        clearMessages()
        val locks = session.relockCount.value

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        assertFalse(session.isUnlocked.value)
        assertEquals(locks + 1, session.relockCount.value)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertNoMessage()
    }

    @Test
    fun recreatingTheActivityKeepsTheSessionUnlocked() {
        assertTrue(authenticate())
        val locks = session.relockCount.value

        compose.activityRule.scenario.recreate()
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)

        assertTrue(session.isUnlocked.value)
        assertEquals(locks, session.relockCount.value)
    }
}
