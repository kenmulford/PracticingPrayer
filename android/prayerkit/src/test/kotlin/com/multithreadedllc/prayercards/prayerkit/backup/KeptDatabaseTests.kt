package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.TICKS
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.legacySchema
import com.multithreadedllc.prayercards.prayerkit.names
import java.io.File
import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val LIVE_NAME = "prayer_app.db"
private const val ARCHIVED_BOX = "(SELECT Id FROM CardBox WHERE SystemKey = 'archived')"

private fun card(id: Int, box: String = "0", protection: Int = 0, isSystem: Boolean = false) =
    "INSERT INTO PrayerCard (Id, Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, IsSystem, IsImported, " +
        "ProtectionMode, BoxId, CreatedAt, UpdatedAt) VALUES ($id, 'Card $id', 0, 1, 0, 0, ${if (isSystem) 1 else 0}, " +
        "0, $protection, $box, $TICKS, $TICKS)"

private fun prayer(card: Int, isAnswered: Boolean = false) =
    "INSERT INTO PrayerRequest (PrayerCardId, Title, CanNotify, PrayerFrequency, IsAnswered, CreatedAt, UpdatedAt) " +
        "VALUES ($card, 'Prayer on $card', 0, 1, ${if (isAnswered) 1 else 0}, $TICKS, $TICKS)"

private fun collection(id: Int, mode: Int) =
    "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) " +
        "VALUES ($id, 'Collection $id', 0, 0, ${if (mode == 0) 0 else 1}, $mode, $TICKS, $TICKS)"

private val plainCard = arrayOf(card(10), prayer(10))

/** Card 20 and its two prayers, protected in each way. */
private val protections: Map<String, Array<String>> = run {
    val prayers = arrayOf(prayer(20), prayer(20, isAnswered = true))
    mapOf(
        "locked card" to arrayOf(card(20, protection = 1), *prayers),
        "hidden card" to arrayOf(card(20, protection = 2), *prayers),
        "locked collection" to arrayOf(collection(100, mode = 1), card(20, box = "100"), *prayers),
        "hidden collection" to arrayOf(collection(100, mode = 2), card(20, box = "100"), *prayers),
    )
}

private fun counts(file: KeptDatabase, unlocked: Boolean = false): List<Int>? =
    file.counts(unlocked)?.let { listOf(it.cards, it.prayers) }

class KeptDatabaseTests {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var directory: File
    private lateinit var work: File

    @Before
    fun makeFolders() {
        directory = folder.newFolder("data")
        work = folder.newFolder("work")
    }

    private fun database(file: File, vararg sql: String) {
        PrayerDatabase.openOrCreate(file.path).use { database ->
            SchemaUpkeep.runAtLaunch(database)
            database.execute(*sql)
        }
    }

    private fun kept(name: String, vararg sql: String, changed: Long? = null): File {
        val file = File(directory, "prayer_app_kept_$name.db")
        database(file, *sql)
        if (changed != null) assertTrue(file.setLastModified(changed))
        return file
    }

    private fun list() = BackupArchive.keptDatabases(File(directory, LIVE_NAME), work)

    @Test
    fun noKeptFileListsNothing() {
        listOf(LIVE_NAME, "prayer_app_backup.tmp", "prayer_app_restore.db", "prayer_app_kept_a.db-journal")
            .forEach { File(directory, it).writeText("x") }

        assertEquals(emptyList<KeptDatabase>(), list())
    }

    @Test
    fun aFolderThatCannotBeListedThrows() {
        assertThrows(IOException::class.java) {
            BackupArchive.keptDatabases(File(directory, "missing/$LIVE_NAME"), work)
        }
    }

    @Test
    fun aKeptFileIsListedWithItsDateAndCountsAndNothingChanges() {
        val live = File(directory, LIVE_NAME)
        database(live, card(1))
        val changed = 1_797_772_440_000
        val file = kept("a", *plainCard, card(11), prayer(11), prayer(11), changed = changed)
        val before = file.readBytes()
        val current = live.readBytes()

        val listed = list().single()

        assertEquals(file.name, listed.file.name)
        assertEquals(Instant.ofEpochMilli(changed), listed.lastChanged)
        assertEquals(listOf(2, 3), counts(listed))
        assertArrayEquals(before, file.readBytes())
        assertEquals(changed, file.lastModified())
        assertArrayEquals(current, live.readBytes())
        assertEquals(setOf(LIVE_NAME, file.name), names(directory))
        assertEquals(emptySet<String>(), names(work))
    }

    @Test
    fun keptFilesAreListedNewestFirst() {
        for ((name, changed) in listOf("a" to 2_000_000L, "b" to 3_000_000L, "c" to 1_000_000L)) {
            kept(name, *plainCard, changed = changed)
        }

        assertEquals(
            listOf("prayer_app_kept_b.db", "prayer_app_kept_a.db", "prayer_app_kept_c.db"),
            list().map { it.file.name },
        )
    }

    @Test
    fun archivedCardsAndAnsweredPrayersCountAndBuiltInCardsDoNot() {
        kept(
            "a",
            *plainCard,
            card(11, box = ARCHIVED_BOX),
            prayer(11),
            prayer(10, isAnswered = true),
            // A prayer the person added to a built-in card is theirs.
            card(12, isSystem = true),
            prayer(12),
        )

        assertEquals(listOf(2, 4), counts(list().single()))
    }

    @Test
    fun aProtectedCardAndItsPrayersAreCountedOnlyWhileUnlocked() {
        for ((name, statements) in protections) {
            val file = kept("a", *plainCard, *statements)

            val listed = list().single()

            assertEquals(name, listOf(1, 1), counts(listed))
            assertEquals(name, listOf(2, 3), counts(listed, unlocked = true))
            assertTrue(file.delete())
        }
    }

    @Test
    fun aFileWhoseCardsAreAllProtectedHasZeroCounts() {
        kept("a", *protections.getValue("locked card"))

        assertEquals(listOf(0, 0), counts(list().single()))
    }

    @Test
    fun aDamagedKeptFileHasNoCountsAndLeavesTheOthers() {
        val garbage = File(directory, "prayer_app_kept_garbage.db")
        garbage.writeBytes(ByteArray(8192) { 7 })
        assertTrue(garbage.setLastModified(3_000_000))
        kept("untabled", "DROP TABLE PrayerRequest", changed = 2_000_000)
        kept("good", *plainCard, changed = 1_000_000)
        val before = garbage.readBytes()

        val listed = list()

        assertEquals(listOf(KeptDatabase.Reading.Damaged, KeptDatabase.Reading.Damaged), listed.take(2).map { it.reading })
        assertEquals(listOf(null, null, listOf(1, 1)), listed.map { counts(it) })
        assertEquals(Instant.ofEpochMilli(3_000_000), listed.first().lastChanged)
        assertArrayEquals(before, garbage.readBytes())
        assertEquals(emptySet<String>(), names(work))
    }

    @Test
    fun aKeptFileThatCannotBeReadIsNotCalledDamaged() {
        val file = kept("a", *plainCard)
        file.setReadable(false)
        assumeTrue(!file.canRead())

        try {
            val listed = list().single()

            assertEquals(KeptDatabase.Reading.Unread, listed.reading)
            assertNull(counts(listed))
            assertEquals(emptySet<String>(), names(work))
        } finally {
            file.setReadable(true)
        }
    }

    // An empty protected collection has no card to block, and is still one that a person protected.
    private val protectedContent = protections + mapOf(
        "empty locked collection" to arrayOf(collection(100, mode = 1)),
        "empty hidden collection" to arrayOf(collection(100, mode = 2)),
    )

    @Test
    fun aKeptFileHoldsProtectedForEachProtectionAndNotForPlainCards() {
        val plain = kept("plain", *plainCard)
        assertFalse(list().single().holdsProtected)
        assertTrue(plain.delete())

        for ((name, statements) in protectedContent) {
            val file = kept("a", *plainCard, *statements)

            assertTrue(name, list().single().holdsProtected)
            assertTrue(file.delete())
        }
    }

    @Test
    fun aKeptFileThatWasNotReadHoldsNoProtected() {
        File(directory, "prayer_app_kept_garbage.db").writeBytes(ByteArray(8192) { 7 })

        assertFalse(list().single().holdsProtected)
        assertFalse(KeptDatabase(File("a"), Instant.EPOCH, KeptDatabase.Reading.Unread).holdsProtected)
    }

    @Test
    fun theCurrentDatabaseHoldsProtectedAsAKeptFileDoes() {
        val live = File(directory, LIVE_NAME)
        database(live, *plainCard)
        PrayerDatabase(live.path).use { assertFalse(KeptDatabase.holdsProtected(it)) }

        for ((name, statements) in protectedContent) {
            assertTrue(live.delete())
            database(live, *plainCard, *statements)

            PrayerDatabase(live.path).use { assertTrue(name, KeptDatabase.holdsProtected(it)) }
        }
    }

    @Test
    fun aCurrentDatabaseThatCannotBeReadHoldsNoProtected() {
        val live = File(directory, LIVE_NAME)
        database(live, *protections.getValue("locked card"))

        PrayerDatabase(live.path).use { database ->
            database.execute("ALTER TABLE CardBox RENAME TO OtherBox")

            assertFalse(KeptDatabase.holdsProtected(database))
        }
    }

    @Test
    fun aFileFromBeforeIsSystemIsCountedFromAnUpgradedCopy() {
        val file = File(directory, "prayer_app_kept_old.db")
        execute(
            file,
            *legacySchema.toTypedArray(),
            "INSERT INTO PrayerCard (Title, CreatedAt, UpdatedAt) VALUES ('Quick Add', $TICKS, $TICKS)",
            "INSERT INTO PrayerCard (Title, CreatedAt, UpdatedAt) VALUES ('Mine', $TICKS, $TICKS)",
        )
        val before = file.readBytes()

        assertEquals(listOf(1, 0), counts(list().single()))
        assertArrayEquals(before, file.readBytes())
    }
}
