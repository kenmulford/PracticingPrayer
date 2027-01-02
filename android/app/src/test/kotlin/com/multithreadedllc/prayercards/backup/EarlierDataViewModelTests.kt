package com.multithreadedllc.prayercards.backup

import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.backup.KeptDatabase
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private val newer = Instant.ofEpochSecond(2_000)
private val older = Instant.ofEpochSecond(1_000)
private val newerFile = File("prayer_app_kept_a.db")
private val olderFile = File("prayer_app_kept_b.db")

private fun card(id: Long, protection: CardProtectionMode = CardProtectionMode.Unprotected) = PrayerCardRecord(
    id = id, title = "Card $id", canNotify = false, prayerFrequency = PrayerFrequency.Weekly,
    isAnswered = false, isFavorite = false, isSystem = false, isImported = false,
    protectionMode = protection, boxId = 0, preArchiveBoxId = null,
    systemKey = null, createdAtTicks = 0, updatedAtTicks = 0,
)

/** One open card with a prayer and one Locked card with two, and then a damaged file. */
private val files = listOf(
    KeptDatabase(
        newerFile,
        newer,
        KeptDatabase.Reading.Read(
            KeptDatabase.Contents(
                cards = listOf(card(1), card(2, CardProtectionMode.LockedVisible)),
                boxes = emptyList(),
                prayerCardIds = listOf(1, 2, 2),
            ),
        ),
    ),
    KeptDatabase(olderFile, older, KeptDatabase.Reading.Damaged),
)

private val lockedRows = listOf(
    EarlierDataRow(newerFile, newer, KeptDatabase.Counts(cards = 1, prayers = 1)),
    EarlierDataRow(olderFile, older, counts = null),
)

private val unlockedRows = listOf(
    EarlierDataRow(newerFile, newer, KeptDatabase.Counts(cards = 2, prayers = 3)),
    EarlierDataRow(olderFile, older, counts = null),
)

@OptIn(ExperimentalCoroutinesApi::class)
class EarlierDataViewModelTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)
    private val session = ConfidentialSession(
        authenticator = { DeviceOwnerAuthOutcome.Success },
        scope = CoroutineScope(main),
        announce = {},
    )
    private var reads = 0
    private var failure: Exception? = null
    private val logged = mutableListOf<String>()

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun read(): List<KeptDatabase> {
        reads++
        failure?.let { throw it }
        return files
    }

    private fun model() = EarlierDataViewModel(session, ::read, io, logged::add)

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    @Test
    fun noRowShowsUntilTheReadReturnsAndThenTheLockedCounts() = runTest(main) {
        val model = model()
        assertEquals(emptyList<EarlierDataRow>(), model.rows.value)

        advanceUntilIdle()

        assertEquals(lockedRows, model.rows.value)
        assertEquals(1, reads)
    }

    @Test
    fun theReadRunsOnTheInjectedDispatcher() = runTest(main) {
        // A clock of its own, so that nothing on it runs with the main dispatcher's work.
        val other = StandardTestDispatcher(TestCoroutineScheduler())
        val model = EarlierDataViewModel(session, ::read, other, logged::add)
        advanceUntilIdle()
        assertEquals(0, reads)

        other.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        assertEquals(lockedRows, model.rows.value)
    }

    @Test
    fun anUnlockAndALockCountAgainWithoutAnotherRead() = runTest(main) {
        val model = model()
        advanceUntilIdle()

        unlock()
        assertEquals(unlockedRows, model.rows.value)

        session.relock()
        advanceUntilIdle()

        assertEquals(lockedRows, model.rows.value)
        assertEquals(1, reads)
    }

    @Test
    fun aReadThatEndsUnlockedShowsTheUnlockedCounts() = runTest(main) {
        session.toggle()
        val model = model()

        advanceUntilIdle()

        assertEquals(unlockedRows, model.rows.value)
    }

    @Test
    fun aFailedReadShowsNoRowAndLogsTheClassOfTheErrorAlone() = runTest(main) {
        failure = IOException("/data/user/0/secret")
        val model = model()

        advanceUntilIdle()

        assertEquals(emptyList<EarlierDataRow>(), model.rows.value)
        assertEquals(listOf("Kept files unreadable: IOException"), logged)
    }

    @Test
    fun aCopyLeftByAnEndedProcessGoesWithTheNextRead() {
        val data = folder.newFolder("data")
        val work = folder.newFolder("work")
        val left = File(work, "kept-left/prayer_app.db")
        assertTrue(left.parentFile!!.mkdirs())
        left.writeText("every prayer")
        // Gradle runs these tests in the module folder, android/app.
        File("../../contracts/db/fresh-install.db").copyTo(File(data, "prayer_app_kept_a.db"))

        val listed = readKeptDatabases(File(data, "prayer_app.db"), work)

        assertTrue(listed.single().reading is KeptDatabase.Reading.Read)
        assertEquals(emptyList<String>(), work.list().orEmpty().toList())
    }
}
