package com.multithreadedllc.prayercards

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.backup.PreparedRestore
import com.multithreadedllc.prayercards.backup.RestoreCompletion
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.data.prayerIds
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private class LeftoverReminderCenter : ReminderCenter {
    /** The prayers that a rebuild set an alarm for. */
    val added = CopyOnWriteArrayList<Long>()

    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit

    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) {
        added += request.prayerId
    }

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/** The file that a cut off restore leaves, at a launch and in a receiver, each test in a folder of its own. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LeftoverLaunchTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val store = MemoryStore()
    private val center = LeftoverReminderCenter()
    private val opens = AtomicInteger()
    private val connections = CopyOnWriteArrayList<PrayerDatabase>()

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("LeftoverLaunchTests-${testName.methodName}")

    private val file: File get() = directory.resolve("prayer_app.db")
    private val leftover: File get() = directory.resolve("prayer_app_backup.tmp")

    /** Each one stands for the services of a process of its own. */
    private fun services(beforeOpen: () -> Unit = {}, afterOpen: () -> Unit = {}) = AppServices(
        databasePath = file.path,
        scope = scope,
        preferences = AppPreferences(store),
        diagnosticLog = DiagnosticLog(directory),
        reminderCenter = { center },
        openDatabase = { path ->
            opens.incrementAndGet()
            beforeOpen()
            PrayerDatabase.openOrCreate(path).also {
                connections += it
                afterOpen()
            }
        },
        isOnboardingSuppressed = true,
    ).also { it.notificationAuthorization = FakeNotificationAuthorization() }

    private fun createDatabase(at: File, collection: String? = null) {
        PrayerDatabase.openOrCreate(at.path).use { database ->
            SchemaUpkeep.runAtLaunch(database)
            collection?.let { CollectionStore(database).create(it, LocalDateTime.now()) }
        }
    }

    private fun copyFixtureDatabase(to: File) {
        instrumentation.context.assets.open("long-upgraded.db").use { from -> to.outputStream().use(from::copyTo) }
    }

    private fun writeDamagedFile(at: File) = at.writeBytes(ByteArray(4096) { 0x41 })

    private fun keptFiles(): List<File> =
        directory.listFiles().orEmpty().filter { it.name.startsWith("prayer_app_kept_") }

    /** The collections that a person added to the open database. */
    private fun AppServices.collections(): List<String> =
        CollectionStore(checkNotNull(database)).collections().filterNot { it.isSystem }.map { it.name }

    private fun Job.await() = runBlocking { withTimeout(TIMEOUT_MILLIS) { join() } }

    private fun CountDownLatch.awaitWithin() =
        assertTrue("timed out", await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))

    private fun runReceiver(work: (finished: () -> Unit) -> Job) {
        val finished = CountDownLatch(1)
        work(finished::countDown).await()
        finished.awaitWithin()
    }

    private fun string(id: Int) = compose.activity.getString(id)

    @Before
    fun createDirectory() {
        removeDirectory()
        assertTrue(directory.mkdirs())
    }

    @After
    fun tearDown() {
        scope.cancel()
        connections.forEach { it.close() }
        removeDirectory()
    }

    private fun removeDirectory() {
        directory.setWritable(true)
        directory.deleteRecursively()
    }

    @Test
    fun aLeftoverWithNoDatabaseIsPutBackAndItsRemindersAreSet() {
        copyFixtureDatabase(to = leftover)
        val services = services()

        services.openIfNeeded().await()

        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals((1L..7L).toList(), services.database!!.prayerIds())
        assertTrue(7L in center.added)
        assertFalse(leftover.exists())
        assertEquals(emptyList<File>(), keptFiles())
    }

    @Test
    fun aLeftoverBesideAnEmptyDatabaseIsPutBackAndThatDatabaseIsKept() {
        createDatabase(file)
        val empty = file.readBytes()
        createDatabase(leftover, "Leftover over empty")
        val services = services()

        services.openIfNeeded().await()

        assertEquals(listOf("Leftover over empty"), services.collections())
        assertFalse(leftover.exists())
        assertArrayEquals(empty, keptFiles().single().readBytes())
    }

    @Test
    fun aLeftoverBesideAUsedDatabaseIsKeptAfterThatOpensAndIsNeverUsedAgain() {
        createDatabase(file, "Used current")
        createDatabase(leftover, "Used leftover")
        val old = leftover.readBytes()
        var hadItsNameAtTheOpen = false
        val first = services(beforeOpen = { hadItsNameAtTheOpen = leftover.exists() })

        first.openIfNeeded().await()

        assertTrue(hadItsNameAtTheOpen)
        assertEquals(listOf("Used current"), first.collections())
        assertFalse(leftover.exists())
        val kept = keptFiles().single()
        assertArrayEquals(old, kept.readBytes())

        first.database!!.write { it.execSQL("DELETE FROM CardBox WHERE IsSystem IS NOT 1") }
        first.database!!.close()
        val later = services()
        later.openIfNeeded().await()
        assertEquals(emptyList<String>(), later.collections())

        val copy = directory.resolve("copy.db").also { createDatabase(it) }
        later.replaceData(PrayerDatabase::close, File::renameTo) {
            PreparedRestore(copy, RestoreCompletion.Everything)
        }!!.await()

        assertEquals(emptyList<String>(), later.collections())
        assertEquals(listOf(kept), keptFiles())
        assertArrayEquals(old, kept.readBytes())
    }

    @Test
    fun aDamagedLeftoverBesideAnEmptyDatabaseIsKeptAfterThatOpens() {
        createDatabase(file)
        writeDamagedFile(leftover)
        val damaged = leftover.readBytes()
        var hadItsNameAtTheOpen = false
        val services = services(beforeOpen = { hadItsNameAtTheOpen = leftover.exists() })

        services.openIfNeeded().await()

        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertTrue(hadItsNameAtTheOpen)
        assertFalse(leftover.exists())
        assertArrayEquals(damaged, keptFiles().single().readBytes())
    }

    @Test
    fun anUnreadableDatabaseAndItsLeftoverStayAsTheyAre() {
        writeDamagedFile(file)
        val current = file.readBytes()
        createDatabase(leftover, "Beside unreadable")
        val old = leftover.readBytes()
        val services = services()

        services.openIfNeeded().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertArrayEquals(current, file.readBytes())
        assertArrayEquals(old, leftover.readBytes())
        assertEquals(emptyList<File>(), keptFiles())
    }

    @Test
    fun aDatabaseThatFailsToUpgradeLeavesTheLeftoverItsName() {
        // A card, and a table under the name that the upkeep gives an index.
        PrayerDatabase.openOrCreate(file.path).use { database ->
            database.write {
                it.execSQL("CREATE TABLE PrayerCard (Id integer primary key)")
                it.execSQL("INSERT INTO PrayerCard (Id) VALUES (1)")
                it.execSQL("CREATE TABLE PrayerRequest_PrayerCardId (Id integer primary key)")
            }
        }
        createDatabase(leftover, "Beside failed upgrade")
        val old = leftover.readBytes()
        val services = services()

        services.openIfNeeded().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertArrayEquals(old, leftover.readBytes())
        assertEquals(emptyList<File>(), keptFiles())
    }

    @Test
    fun aReceiverBeforeAnyLaunchRecoversAndTheNextLaunchShowsTheData() {
        createDatabase(file)
        copyFixtureDatabase(to = leftover)
        val receiver = services()

        runReceiver(receiver::rebuildRemindersAfterBroadcast)

        assertTrue(7L in center.added)
        assertFalse(leftover.exists())
        receiver.database!!.close()
        val launch = services()
        launch.openIfNeeded().await()
        assertEquals((1L..7L).toList(), launch.database!!.prayerIds())
        assertEquals(1, keptFiles().size)
    }

    @Test
    fun anAlarmAndALaunchRecoverOnceAndBothContinueAfterThatOpening() {
        createDatabase(file)
        createDatabase(leftover, "Two openers")
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        val services = services(beforeOpen = {
            arrived.countDown()
            release.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        })
        val finished = CountDownLatch(1)

        services.rebuildRemindersAfterAlarm(finished = finished::countDown)
        arrived.awaitWithin()
        val launch = services.openIfNeeded()

        assertFalse("finished before the opening did", finished.await(500, TimeUnit.MILLISECONDS))
        assertFalse(launch.isCompleted)
        release.countDown()
        launch.await()
        finished.awaitWithin()
        assertEquals(1, opens.get())
        assertEquals(1, keptFiles().size)
        assertEquals(listOf("Two openers"), services.collections())
    }

    @Test
    fun anAlarmWaitsForAnOpeningThatHasNotYetMadeTheDatabase() {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        val services = services(beforeOpen = {
            arrived.countDown()
            release.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        })
        val launch = services.openIfNeeded()
        arrived.awaitWithin()
        val finished = CountDownLatch(1)

        services.rebuildRemindersAfterAlarm(finished = finished::countDown)

        assertFalse("finished before the opening did", finished.await(500, TimeUnit.MILLISECONDS))
        release.countDown()
        launch.await()
        finished.awaitWithin()
        assertEquals(1, opens.get())
    }

    @Test
    fun tryAgainAfterAFailedPutBackShowsTheRecoveredData() {
        createDatabase(leftover, "Leftover retry")
        // The Collections page shows no collection until there is a card.
        PrayerDatabase.openOrCreate(leftover.path).use {
            CardMutations(it, AppPreferences(store)).create(CardDraft("Leftover card"), LocalDateTime.now())
        }
        val old = leftover.readBytes()
        assertTrue(directory.setWritable(false))
        val services = services()
        services.openIfNeeded().await()

        compose.setContent { PracticingPrayerTheme { AppShell(services) } }

        compose.onNodeWithText(string(R.string.cant_open_title)).assertIsDisplayed()
        assertFalse(file.exists())
        assertArrayEquals(old, leftover.readBytes())
        assertEquals(0, opens.get())

        assertTrue(directory.setWritable(true))
        compose.onNodeWithText(string(R.string.try_again)).performClick()

        val cards = hasText(string(R.string.cards)) and isSelectable()
        compose.waitUntilAtLeastOneExists(cards, TIMEOUT_MILLIS)
        compose.onNode(cards).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Leftover retry"), TIMEOUT_MILLIS)
    }

    @Test
    fun aReceiverAfterAFailedRecoveryFinishesAndCreatesNoDatabase() {
        createDatabase(leftover, "Failed recovery")
        val old = leftover.readBytes()
        assertTrue(directory.setWritable(false))
        val launched = services()
        launched.openIfNeeded().await()
        val alarmStarted = services()
        val broadcastStarted = services()

        runReceiver { launched.rebuildRemindersAfterAlarm(finished = it) }
        runReceiver(launched::rebuildRemindersAfterBroadcast)
        runReceiver { alarmStarted.rebuildRemindersAfterAlarm(finished = it) }
        runReceiver(broadcastStarted::rebuildRemindersAfterBroadcast)

        assertEquals(0, opens.get())
        assertFalse(file.exists())
        assertArrayEquals(old, leftover.readBytes())
    }

    @Test
    fun aLeftoverThatCannotBeRenamedStaysForALaterLaunch() {
        createDatabase(file, "Rename current")
        createDatabase(leftover, "Rename leftover")
        val old = leftover.readBytes()
        val first = services(afterOpen = { assertTrue(directory.setWritable(false)) })

        first.openIfNeeded().await()

        assertEquals(AppServices.Phase.Open, first.phase.value)
        assertEquals(listOf("Rename current"), first.collections())
        assertArrayEquals(old, leftover.readBytes())
        assertEquals(emptyList<File>(), keptFiles())

        first.database!!.close()
        assertTrue(directory.setWritable(true))
        val later = services()
        later.openIfNeeded().await()
        assertEquals(listOf("Rename current"), later.collections())
        assertFalse(leftover.exists())
        assertArrayEquals(old, keptFiles().single().readBytes())
    }
}
