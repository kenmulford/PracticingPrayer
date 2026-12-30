package com.multithreadedllc.prayercards.confidential

import com.multithreadedllc.prayercards.AppServices.Phase
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.confidential.PrivacyCoverPolicy
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SecureWindowStateTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val phase = MutableStateFlow<Phase>(Phase.Opening)
    private val generation = MutableStateFlow(0)
    private val commits = MutableStateFlow(0L)
    private var reads = 0
    private var hasProtectedCards = false

    private val read = {
        reads += 1
        hasProtectedCards
    }

    private fun TestScope.state(
        commits: () -> Flow<Long> = { this@SecureWindowStateTests.commits },
        io: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
        hasProtectedCards: () -> Boolean = read,
    ): StateFlow<Boolean> = secureWindowState(
        phase = phase,
        generation = generation,
        commits = commits,
        hasProtectedCards = hasProtectedCards,
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        ioDispatcher = io,
    )

    @Test
    fun everyPhaseButOpenIsSecureWithNothingRead() = runTest {
        val state = state()

        for (closed in listOf(Phase.Opening, Phase.Failed, Phase.Restoring)) {
            phase.value = closed

            assertEquals("$closed", true, state.value)
        }
        assertEquals(0, reads)
    }

    @Test
    fun openTakesTheAnswerOfTheRead() = runTest {
        for (answer in listOf(false, true)) {
            phase.value = Phase.Opening
            hasProtectedCards = answer
            val state = state()

            phase.value = Phase.Open

            assertEquals(answer, state.value)
        }
    }

    @Test
    fun leavingOpenIsSecureAgainAndReturningReadsAgain() = runTest {
        val state = state()
        phase.value = Phase.Open
        assertEquals(false, state.value)

        phase.value = Phase.Restoring
        assertEquals(true, state.value)

        phase.value = Phase.Open
        assertEquals(false, state.value)
        assertEquals(2, reads)
    }

    @Test
    fun eachCommitReadsAgain() = runTest {
        val state = state()
        phase.value = Phase.Open

        hasProtectedCards = true
        commits.value = 1
        assertEquals(true, state.value)

        hasProtectedCards = false
        commits.value = 2
        assertEquals(false, state.value)
    }

    @Test
    fun aCommitOutsideOpenReadsNothing() = runTest {
        val state = state()
        phase.value = Phase.Restoring

        commits.value = 1

        assertEquals(true, state.value)
        assertEquals(0, reads)
    }

    @Test
    fun aReplacedDatabaseIsReadAndItsCommitsAreFollowed() = runTest {
        val replacement = MutableStateFlow(0L)
        var current = commits
        val state = state(commits = { current })
        phase.value = Phase.Open

        current = replacement
        hasProtectedCards = true
        generation.value = 1
        assertEquals(true, state.value)

        hasProtectedCards = false
        replacement.value = 1
        assertEquals(false, state.value)

        commits.value = 5
        assertEquals(3, reads)
    }

    @Test
    fun aReadThatFailsIsSecureAndTheNextCommitReadsAgain() = runTest {
        var fails = false
        val state = state(
            hasProtectedCards = {
                check(!fails) { "unreadable" }
                false
            },
        )
        phase.value = Phase.Open
        assertEquals(false, state.value)

        fails = true
        commits.value = 1
        assertEquals(true, state.value)

        fails = false
        commits.value = 2
        assertEquals(false, state.value)
    }

    @Test
    fun aReadThatANewerCommitOvertookIsDropped() = runTest {
        val state = state(
            io = StandardTestDispatcher(testScheduler),
            hasProtectedCards = {
                reads += 1
                if (reads == 1) {
                    // Lands while this read runs, so its answer is out of date.
                    commits.value = 1
                    false
                } else {
                    true
                }
            },
        )
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { state.toList(seen) }

        phase.value = Phase.Open
        runCurrent()

        assertEquals(2, reads)
        assertEquals(listOf(true), seen)
    }

    @Test
    fun aWriteThatRollsBackLeavesTheFlagAndACommittedOneMovesIt() = runTest {
        val database = PrayerDatabase.openOrCreate(folder.root.resolve("secure.db").path)
        database.use {
            SchemaUpkeep.runAtLaunch(database)
            val state = state(
                commits = { database.commits },
                hasProtectedCards = { PrivacyCoverPolicy.hasProtectedCards(database) },
            )
            phase.value = Phase.Open
            assertEquals(false, state.value)

            assertThrows(IllegalStateException::class.java) {
                database.write { error("stop") }
            }
            assertEquals(false, state.value)

            CardMutations(database, AppPreferences(MemoryKeyValueStore())).create(
                CardDraft("Secure window card", protectionMode = CardProtectionMode.Hidden),
                LocalDateTime.of(2026, 3, 10, 9, 0),
            )
            assertEquals(true, state.value)
        }
    }
}
