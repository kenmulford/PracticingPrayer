package com.multithreadedllc.prayercards

import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabaseError
import com.multithreadedllc.prayercards.prayerkit.data.RowCounts
import java.io.File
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppServicesTests {
    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val opens = AtomicInteger()
    private var opened: PrayerDatabase? = null

    private val file: File
        get() = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            .resolve("AppServicesTests-${testName.methodName}.db")

    private fun services(beforeOpen: () -> Unit = {}) = AppServices(
        databasePath = file.path,
        scope = scope,
        openDatabase = { path ->
            opens.incrementAndGet()
            beforeOpen()
            PrayerDatabase(path).also { opened = it }
        },
    )

    private fun Job.await() = runBlocking { withTimeout(10_000) { join() } }

    private fun createDatabase(vararg tables: String) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
            tables.forEach { database.execSQL("CREATE TABLE $it (Id integer primary key)") }
        }
    }

    private fun createPrayerDatabase() = createDatabase("PrayerCard", "PrayerRequest", "PrayerTag", "CardBox")

    private fun assertOpenedConnectionIsClosed() {
        assertThrows(RuntimeException::class.java) {
            opened!!.read { connection -> connection.prepare("SELECT 1").use { it.step() } }
        }
    }

    @Before
    fun removeFile() {
        SQLiteDatabase.deleteDatabase(file)
    }

    @After
    fun tearDown() {
        scope.cancel()
        opened?.close()
        SQLiteDatabase.deleteDatabase(file)
    }

    @Test
    fun aMissingFileFailsAndCreatesNothing() {
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertFalse(file.exists())
        assertThrows(PrayerDatabaseError.FileNotFound::class.java) { PrayerDatabase(file.path) }
    }

    @Test
    fun aFileThatIsNotSqliteFailsAndKeepsItsBytes() {
        val bytes = ByteArray(4096) { 0x41 }
        file.writeBytes(bytes)
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertThrows(PrayerDatabaseError.NotADatabase::class.java) { PrayerDatabase(file.path) }
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun aZeroLengthFileFailsAndItsConnectionIsClosed() {
        file.writeBytes(ByteArray(0))
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertEquals(0L, file.length())
        assertOpenedConnectionIsClosed()
    }

    @Test
    fun aDatabaseWithoutTheFourTablesFailsAndItsConnectionIsClosed() {
        createDatabase("Something")
        val bytes = file.readBytes()
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertArrayEquals(bytes, file.readBytes())
        assertOpenedConnectionIsClosed()
    }

    @Test
    fun tryingAgainOpensOnceTheFileIsThere() {
        val release = CountDownLatch(1)
        val services = services { if (opens.get() > 1) release.await(10, TimeUnit.SECONDS) }
        services.open().await()
        createPrayerDatabase()

        val retry = services.open()

        assertEquals(AppServices.Phase.Opening, services.phase.value)
        release.countDown()
        retry.await()
        assertEquals(AppServices.Phase.Open(RowCounts(0, 0, 0, 0)), services.phase.value)
    }

    @Test
    fun theDatabaseIsOpenedOffTheMainThread() {
        createPrayerDatabase()
        var onMainThread: Boolean? = null
        val services = services { onMainThread = Looper.getMainLooper().isCurrentThread }

        InstrumentationRegistry.getInstrumentation().runOnMainSync { services.openIfNeeded() }
        services.openIfNeeded().await()

        assertEquals(false, onMainThread)
    }

    @Test
    fun aRunningOrSucceededOpenIsNotRepeated() {
        createPrayerDatabase()
        val release = CountDownLatch(1)
        val services = services { release.await(10, TimeUnit.SECONDS) }

        val first = services.openIfNeeded()
        assertSame(first, services.open())
        assertSame(first, services.openIfNeeded())
        release.countDown()
        first.await()
        services.open().await()

        assertEquals(1, opens.get())
        assertTrue(services.phase.value is AppServices.Phase.Open)
    }

    @Test
    fun openIfNeededDoesNotOpenAgainAfterAFailure() {
        val services = services()
        services.openIfNeeded().await()

        services.openIfNeeded().await()

        assertEquals(1, opens.get())
    }
}
