package com.multithreadedllc.prayercards.backup

import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private object UnusedReminderCenter : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit

    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit
}

/** Whether Get Back asks for the owner when it can't tell what the kept files hold. */
@OptIn(ExperimentalCoroutinesApi::class)
class GetBackOwnerCheckTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val main = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)

    /** The reason of each owner check. */
    private val reasons = mutableListOf<Int>()
    private val logged = mutableListOf<String>()
    private lateinit var data: File

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        data = folder.newFolder("data")
    }

    @After
    fun tearDown() {
        // So that the folder can be deleted.
        data.setReadable(true)
        scope.cancel()
        Dispatchers.resetMain()
    }

    // Gradle runs these tests in the module folder, android/app.
    private fun kept(id: String): File =
        File("../../contracts/db/fresh-install.db").copyTo(File(data, "prayer_app_kept_$id.db"))

    /** Confirms a Get Back of [kept] with a refused owner check, on services that never open a database. */
    private fun confirmGetBack(kept: File) {
        val services = AppServices(
            databasePath = File(data, "prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(MemoryKeyValueStore()),
            diagnosticLog = DiagnosticLog(folder.newFolder("log")),
            reminderCenter = { UnusedReminderCenter },
            ioDispatcher = main,
            authenticator = { reason ->
                reasons += reason
                DeviceOwnerAuthOutcome.Failed
            },
        )
        val flow = GetBackFlow(services, folder.newFolder("work"), ioDispatcher = main, log = logged::add)

        flow.start(EarlierDataRow(kept, Instant.ofEpochMilli(kept.lastModified()), counts = null))
        flow.confirm()

        assertEquals(GetBackStep.Idle, flow.step.value)
    }

    @Test
    fun aKeptFileThatCannotBeReadAsksForTheOwner() {
        val plain = kept("a")
        val unread = kept("b")
        unread.setReadable(false)
        assertFalse(unread.canRead())

        confirmGetBack(plain)

        assertEquals(listOf(R.string.get_back_earlier_data), reasons)
    }

    @Test
    fun aFolderThatCannotBeListedAsksForTheOwner() {
        val plain = kept("a")
        data.setReadable(false)
        assertNull(data.listFiles())

        confirmGetBack(plain)

        assertEquals(listOf(R.string.get_back_earlier_data), reasons)
        assertEquals(listOf("Kept files unreadable: IOException"), logged)
    }

    @Test
    fun aDamagedFileAsksForNoOwnerCheck() {
        val plain = kept("a")
        // A database with no tables. A SQLite error has no message on the JVM, so one would read as unread here.
        File(data, "prayer_app_kept_b.db").createNewFile()

        confirmGetBack(plain)

        assertEquals(emptyList<Int>(), reasons)
    }
}
