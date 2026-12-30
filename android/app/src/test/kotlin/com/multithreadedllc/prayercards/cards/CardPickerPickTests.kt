package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CARD = 5L

/** A tap on a masked row of the card picker. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardPickerPickTests {
    private val reasons = mutableListOf<Int>()
    private var outcome = DeviceOwnerAuthOutcome.Success
    private var whenAnnounced: ConfidentialSession.() -> Unit = {}

    private fun TestScope.session(): ConfidentialSession {
        lateinit var session: ConfidentialSession
        session = ConfidentialSession(
            authenticator = { reason ->
                reasons += reason
                outcome
            },
            scope = this,
            announce = { session.whenAnnounced() },
        )
        return session
    }

    private suspend fun TestScope.pick(session: ConfidentialSession, readTitle: (Long) -> String?) =
        unlockedTitle(session, CARD, readTitle, StandardTestDispatcher(testScheduler))

    @Test
    fun aSuccessfulUnlockPicksTheCardByItsRealName() = runTest {
        val session = session()

        val title = pick(session) { id -> "Private".takeIf { id == CARD } }

        assertEquals("Private", title)
        assertTrue(session.isUnlocked.value)
        assertEquals(listOf(R.string.open_protected_card), reasons)
    }

    @Test
    fun aFailedUnlockPicksNothingAndReadsNoName() = runTest {
        outcome = DeviceOwnerAuthOutcome.Failed
        val session = session()
        var reads = 0

        val title = pick(session) { "Private".also { reads++ } }

        assertNull(title)
        assertFalse(session.isUnlocked.value)
        assertEquals(0, reads)
    }

    @Test
    fun aCardDeletedWhileThePromptWasUpIsNotPicked() = runTest {
        assertNull(pick(session()) { null })
    }

    @Test
    fun aLockBeforeThePromptEndedPicksNothing() = runTest {
        whenAnnounced = { relock() }
        val session = session()

        val title = pick(session) { "Private" }

        assertNull(title)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aFailedCardReadIsThrown() = runTest {
        val session = session()

        val failure = runCatching { pick(session) { throw IOException("Unreadable") } }.exceptionOrNull()

        assertEquals("Unreadable", failure?.message)
    }
}
