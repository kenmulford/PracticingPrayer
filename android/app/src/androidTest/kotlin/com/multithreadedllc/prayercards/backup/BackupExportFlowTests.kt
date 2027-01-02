package com.multithreadedllc.prayercards.backup

import android.net.Uri
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.BackupExporter
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupCrypto
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupError
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val PASSPHRASE = "abcdefghijkl"

/** Each case on its own copy of `long-upgraded.db`. */
@RunWith(AndroidJUnit4::class)
class BackupExportFlowTests {
    @get:Rule
    val testName = TestName()

    private val opened = mutableListOf<PrayerDatabase>()

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("BackupExportFlowTests-${testName.methodName}")

    private val exports: File
        get() = directory.resolve("exports")

    @Before
    fun emptyFolder() {
        directory.deleteRecursively()
        directory.mkdirs()
    }

    @After
    fun closeDatabases() {
        opened.forEach { it.close() }
        directory.deleteRecursively()
    }

    private fun database(protectCard: Boolean = false): PrayerDatabase {
        val live = directory.resolve("live.db")
        instrumentation.context.assets.open("long-upgraded.db").use { asset ->
            live.outputStream().use { asset.copyTo(it) }
        }
        return PrayerDatabase(live.path).also {
            opened += it
            if (protectCard) it.protectCard()
        }
    }

    private fun PrayerDatabase.protectCard() =
        write { it.execSQL("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2") }

    private fun flow(
        database: PrayerDatabase = database(),
        folder: File = exports,
        savedState: SavedStateHandle = SavedStateHandle(),
        hasConfidentialCards: (PrayerDatabase) -> Boolean = BackupExporter::hasConfidentialCards,
        openPicked: ((Uri) -> OutputStream?)? = null,
        deletePicked: ((Uri) -> Unit)? = null,
    ): BackupExportFlow {
        val resolver = instrumentation.targetContext.contentResolver
        return BackupExportFlow(
            database = { database },
            directory = folder,
            resolver = resolver,
            savedState = savedState,
            hasConfidentialCards = hasConfidentialCards,
            openPicked = openPicked ?: { resolver.openOutputStream(it, "wt") },
            deletePicked = deletePicked ?: { check(File(checkNotNull(it.path)).delete()) },
        )
    }

    /** Runs [action] where the app runs it, and returns once no export or write is under way. */
    private fun BackupExportFlow.settle(action: BackupExportFlow.() -> Unit) = runBlocking(Dispatchers.Main) {
        action()
        withTimeout(TIMEOUT_MILLIS) { phase.first { it != BackupPhase.Exporting } }
    }

    private fun BackupExportFlow.savedFile(): File {
        val phase = phase.value
        assertTrue("expected Saving, got $phase", phase is BackupPhase.Saving)
        return (phase as BackupPhase.Saving).file
    }

    private fun exported(): List<String> = exports.list().orEmpty().toList()

    /** Where the system's picker would have made the file, which it leaves empty. */
    private fun picked(name: String = "picked.pcrd"): File = directory.resolve(name).apply { createNewFile() }

    private fun assertFailed(flow: BackupExportFlow) {
        assertTrue(flow.showsFailure.value)
        assertEquals(BackupPhase.Idle, flow.phase.value)
    }

    private fun assertIdle(flow: BackupExportFlow) {
        assertFalse(flow.showsFailure.value)
        assertEquals(BackupPhase.Idle, flow.phase.value)
    }

    @Test
    fun noProtectedCardsGoesStraightToThePicker() {
        val flow = flow()

        flow.settle { backUpNow() }

        val file = flow.savedFile()
        assertTrue(file.name, Regex("""practicing_prayer_\d{4}-\d{2}-\d{2}\.pcrd""").matches(file.name))
        assertTrue(file.exists())
        assertEquals(exports, file.parentFile)
        assertEquals(file.name, flow.takePickerName())
        assertNull("a second picker", flow.takePickerName())
    }

    @Test
    fun anEmptyDatabaseIsBackedUpInTheSameWay() {
        val empty = PrayerDatabase.openOrCreate(directory.resolve("empty.db").path).also { opened += it }
        SchemaUpkeep.runAtLaunch(empty)
        val flow = flow(database = empty)

        flow.settle { backUpNow() }

        assertNull(BackupArchive.inspect(flow.savedFile()).confidentialPayload)
    }

    @Test
    fun protectedCardsAskFirst() {
        val flow = flow(database(protectCard = true))

        flow.settle { backUpNow() }

        assertEquals(BackupPhase.Choosing, flow.phase.value)
        assertEquals(emptyList<String>(), exported())
        assertNull(flow.takePickerName())
    }

    @Test
    fun cancelWritesNothing() {
        val flow = flow(database(protectCard = true))
        flow.settle { backUpNow() }

        flow.settle { cancel() }

        assertIdle(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun aFailedExportShowsTheFailure() {
        val blocker = directory.resolve("blocker").apply { writeText("x") }
        val flow = flow(database(protectCard = true), folder = blocker)
        flow.settle { backUpNow() }

        flow.settle { continueUnencrypted() }

        assertFailed(flow)
        flow.settle { dismissFailure() }
        assertIdle(flow)
    }

    @Test
    fun aDatabaseThatCannotBeReadShowsTheFailure() {
        val database = database()
        database.close()
        opened.clear()
        val flow = flow(database)

        flow.settle { backUpNow() }

        assertFailed(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun thePickedFileIsTheExportByteForByteAndTheCopyIsDeleted() {
        val flow = flow()
        flow.settle { backUpNow() }
        val copy = flow.savedFile()
        val bytes = copy.readBytes()
        val target = picked()

        flow.settle { onPickerResult(Uri.fromFile(target)) }

        assertIdle(flow)
        assertArrayEquals(bytes, target.readBytes())
        assertFalse(copy.exists())
    }

    @Test
    fun aClosedPickerDeletesTheCopyAndShowsNothing() {
        val flow = flow()
        flow.settle { backUpNow() }
        flow.takePickerName()

        flow.settle { onPickerResult(null) }

        assertIdle(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun aPickerThatCannotOpenShowsTheFailureAndDeletesTheCopy() {
        val flow = flow()
        flow.settle { backUpNow() }
        flow.takePickerName()

        flow.settle { pickerFailed() }

        assertFailed(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun anOpenPickerTakesNoSecondBackup() {
        val flow = flow()
        flow.settle { backUpNow() }
        val phase = flow.phase.value
        flow.takePickerName()

        flow.settle { backUpNow() }

        assertEquals(phase, flow.phase.value)
        assertEquals(1, exported().size)
    }

    @Test
    fun aLateResultChangesNothing() {
        val flow = flow(database(protectCard = true))
        flow.settle { backUpNow() }
        val late = picked("late.pcrd")

        flow.settle { onPickerResult(Uri.fromFile(late)) }

        assertEquals(BackupPhase.Choosing, flow.phase.value)
        assertEquals(0, late.length())
        assertTrue(late.exists())
    }

    @Test
    fun thePassphraseExportsAtOnce() {
        val flow = flow(database(protectCard = true))
        flow.settle { backUpNow() }
        flow.settle { chooseProtect() }
        assertEquals(BackupPhase.PromptingPassphrase, flow.phase.value)
        assertEquals(emptyList<String>(), exported())

        flow.settle { confirmPassphrase(PASSPHRASE) }

        assertNotNull(BackupArchive.inspect(flow.savedFile()).confidentialPayload)
    }

    @Test
    fun leavingThePassphraseStepWritesNothing() {
        val flow = flow(database(protectCard = true))
        flow.settle { backUpNow() }
        flow.settle { chooseProtect() }

        flow.settle { cancel() }

        assertIdle(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun aPassphraseActsOnlyWhileItIsAskedFor() {
        val flow = flow(database(protectCard = true))

        flow.settle { confirmPassphrase(PASSPHRASE) }

        assertIdle(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun aShortPassphraseFailsWithoutWritingAFile() {
        val flow = flow(database(protectCard = true))
        flow.settle { backUpNow() }
        flow.settle { chooseProtect() }

        flow.settle { confirmPassphrase("abcdefghijk") }

        assertFailed(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun continueUnencryptedSavesTheProtectedCardsInReadableForm() {
        val flow = flow(database(protectCard = true))
        flow.settle { backUpNow() }

        flow.settle { continueUnencrypted() }

        val copy = directory.resolve("inside.db")
        ZipFile(flow.savedFile()).use { zip ->
            assertNull(zip.getEntry(BackupArchive.confidentialEntry))
            zip.getInputStream(zip.getEntry(BackupArchive.databaseEntry)).use { entry ->
                copy.outputStream().use { entry.copyTo(it) }
            }
        }
        val mode = PrayerDatabase(copy.path).use { database ->
            database.read { connection ->
                connection.prepare("SELECT ProtectionMode FROM PrayerCard WHERE Id = 2").use {
                    it.step()
                    it.getLong(0)
                }
            }
        }
        assertEquals(1L, mode)
    }

    @Test
    fun aCardProtectedAfterTheCheckBringsTheQuestionBack() {
        val database = database()
        var isFirst = true
        val flow = flow(
            database,
            hasConfidentialCards = {
                val answer = BackupExporter.hasConfidentialCards(it)
                if (isFirst) it.protectCard()
                isFirst = false
                answer
            },
        )

        flow.settle { backUpNow() }

        assertEquals(BackupPhase.Choosing, flow.phase.value)
        assertFalse(flow.showsFailure.value)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun aPassphraseIsUsableFromTwelveCharactersToProtectAndFromOneToRestore() {
        assertFalse(Use.ProtectBackup.canConfirm(""))
        assertFalse(Use.ProtectBackup.canConfirm("abcdefghijk"))
        assertTrue(Use.ProtectBackup.canConfirm(PASSPHRASE))
        assertFalse(Use.EnterPassphrase.canConfirm(""))
        assertTrue(Use.EnterPassphrase.canConfirm("a"))
    }

    private fun BackupExportFlow.promptForPassphrase() {
        settle { backUpNow() }
        settle { chooseProtect() }
    }

    @Test
    fun aSecondConfirmStartsNoSecondExport() {
        val flow = flow(database(protectCard = true))
        flow.promptForPassphrase()

        flow.settle {
            confirmPassphrase(PASSPHRASE)
            // Too short, so an export that took it would fail.
            confirmPassphrase("short")
        }
        val file = flow.savedFile()
        flow.settle { confirmPassphrase("short") }

        assertFalse(flow.showsFailure.value)
        assertEquals(file, flow.savedFile())
    }

    @Test
    fun theKeyComesFromThePassphraseExactlyAsTyped() {
        val flow = flow(database(protectCard = true))
        flow.promptForPassphrase()

        flow.settle { confirmPassphrase("  Typed exactly  ") }

        val blob = checkNotNull(BackupArchive.inspect(flow.savedFile()).confidentialPayload)
        ConfidentialBackupCrypto.decrypt(blob, "  Typed exactly  ")
        assertThrows(ConfidentialBackupError.AuthenticationFailed::class.java) {
            ConfidentialBackupCrypto.decrypt(blob, "Typed exactly")
        }
    }

    @Test
    fun theFieldIsEmptiedWhenThePassphraseStepEnds() {
        val flow = flow(database(protectCard = true))
        flow.promptForPassphrase()

        flow.settle {
            passphrase.setTextAndPlaceCursorAtEnd(PASSPHRASE)
            cancel()
        }
        assertEquals("", flow.passphrase.text.toString())

        flow.promptForPassphrase()
        flow.settle {
            passphrase.setTextAndPlaceCursorAtEnd(PASSPHRASE)
            confirmPassphrase(PASSPHRASE)
        }
        assertEquals("", flow.passphrase.text.toString())
    }

    @Test
    fun thePassphraseIsNotAmongTheSavedValues() {
        val savedState = SavedStateHandle()
        val flow = flow(database(protectCard = true), savedState = savedState)
        flow.promptForPassphrase()

        flow.settle {
            passphrase.setTextAndPlaceCursorAtEnd(PASSPHRASE)
            confirmPassphrase(PASSPHRASE)
        }

        assertTrue(savedState.keys().isNotEmpty())
        assertFalse(savedState.keys().any { PASSPHRASE in savedState.get<Any>(it).toString() })
    }

    @Test
    fun aFailedProtectedExportShowsTheFailureAndLeavesNoCopy() {
        val blocker = directory.resolve("blocker").apply { writeText("x") }
        val flow = flow(database(protectCard = true), folder = blocker)
        flow.promptForPassphrase()

        flow.settle { confirmPassphrase(PASSPHRASE) }

        assertFailed(flow)
        assertEquals(emptyList<String>(), directory.list().orEmpty().filter { "scrub" in it || it.endsWith(".pcrd") })
    }

    private fun failingStream() = object : OutputStream() {
        override fun write(byte: Int) = throw IOException("No space left on device")
    }

    @Test
    fun aFailedWriteRemovesThePickedFileAndTheCopy() {
        val flow = flow(openPicked = { failingStream() })
        flow.settle { backUpNow() }
        val target = picked()

        flow.settle { onPickerResult(Uri.fromFile(target)) }

        assertFailed(flow)
        assertFalse(target.exists())
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun aPickedFileThatGivesNoStreamIsRemoved() {
        val flow = flow(openPicked = { null })
        flow.settle { backUpNow() }
        val target = picked()

        flow.settle { onPickerResult(Uri.fromFile(target)) }

        assertFailed(flow)
        assertFalse(target.exists())
    }

    @Test
    fun aRefusedRemovalStillShowsTheFailure() {
        val flow = flow(
            openPicked = { failingStream() },
            deletePicked = { throw UnsupportedOperationException() },
        )
        flow.settle { backUpNow() }

        flow.settle { onPickerResult(Uri.fromFile(picked())) }

        assertFailed(flow)
        assertEquals(emptyList<String>(), exported())
    }

    @Test
    fun aRecreatedFlowWritesTheAwaitedFile() {
        val savedState = SavedStateHandle()
        val database = database()
        val first = flow(database, savedState = savedState)
        first.settle { backUpNow() }
        val copy = first.savedFile()
        val bytes = copy.readBytes()
        first.takePickerName()

        // What the system hands a new process: the saved values, and nothing that was in memory.
        val restored = SavedStateHandle(savedState.keys().associateWith { savedState.get<Any>(it) })
        val second = flow(database, savedState = restored)
        assertEquals(copy, second.savedFile())
        assertNull("a second picker", second.takePickerName())

        val target = picked()
        second.settle { onPickerResult(Uri.fromFile(target)) }

        assertIdle(second)
        assertArrayEquals(bytes, target.readBytes())
        assertFalse(copy.exists())
    }

    private fun leftover(): File {
        exports.mkdirs()
        return exports.resolve("practicing_prayer_2026-01-01.pcrd").apply { writeText("every prayer") }
    }

    @Test
    fun aCopyLeftByAnEndedProcessIsDeletedByANewFlow() {
        val leftover = leftover()

        flow()

        runBlocking { withTimeout(TIMEOUT_MILLIS) { while (leftover.exists()) delay(20) } }
    }

    @Test
    fun anAwaitedPathThatIsNotInTheExportFolderIsForgotten() {
        val database = database()
        val live = directory.resolve("live.db")
        val paths = listOf(
            live.path,
            exports.resolve("../live.db").path,
            exports.path,
            exports.resolve(".").path,
        )
        for (path in paths) {
            val leftover = leftover()
            val savedState = SavedStateHandle(mapOf("awaitedFile" to path, "pickerOpened" to true))
            val target = picked()

            val flow = flow(database, savedState = savedState)

            assertIdle(flow)
            assertNull(path, flow.takePickerName())
            assertEquals(path, emptySet<String>(), savedState.keys())
            flow.settle { pickerFailed() }
            flow.settle { onPickerResult(Uri.fromFile(target)) }
            assertIdle(flow)
            assertEquals(path, 0L, target.length())
            assertTrue(path, live.exists())
            assertTrue(path, exports.isDirectory)
            // As with nothing awaited, the copies that an ended process left are deleted.
            runBlocking { withTimeout(TIMEOUT_MILLIS) { while (leftover.exists()) delay(20) } }
        }
    }

    @Test
    fun aPathSavedAfterTheFlowWasMadeIsNeitherCopiedOutNorDeleted() {
        val database = database()
        val live = directory.resolve("live.db")
        val savedState = SavedStateHandle()
        val flow = flow(database, savedState = savedState)
        val target = picked()

        savedState["awaitedFile"] = live.path
        flow.settle { onPickerResult(Uri.fromFile(target)) }

        assertIdle(flow)
        assertEquals(0L, target.length())
        assertTrue(live.exists())

        savedState["awaitedFile"] = live.path
        flow.settle { pickerFailed() }

        assertIdle(flow)
        assertTrue(live.exists())
    }

    @Test
    fun aCopyThatAPickerResultIsAwaitedForStays() {
        val savedState = SavedStateHandle()
        val database = database()
        val first = flow(database, savedState = savedState)
        first.settle { backUpNow() }
        val copy = first.savedFile()

        val second = flow(database, savedState = savedState)

        second.settle { backUpNow() }
        assertTrue(copy.exists())
    }
}
