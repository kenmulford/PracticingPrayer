package com.multithreadedllc.prayercards.prayerkit.prayers

import com.multithreadedllc.prayercards.prayerkit.count
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.storedRows
import com.multithreadedllc.prayercards.prayerkit.withDatabase
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 30, 15)
private val later: LocalDateTime = now.plusDays(3)

private fun PrayerDatabase.tagLinks(prayerId: Long): List<PrayerCardTagRecord> = read { connection ->
    PrayerCardTagRecord.fetchAll(connection).filter { it.prayerRequestId == prayerId }.sortedBy { it.prayerTagId }
}

private fun ids(items: List<PrayerListItem>) = items.map { it.record.id }

private fun PrayerStore.list(
    segment: PrayerSegment = PrayerSegment.All,
    search: String = "",
    tagIds: Set<Long> = emptySet(),
    isSessionUnlocked: Boolean = true,
    includesArchived: Boolean = false,
) = prayers(segment, search, tagIds, isSessionUnlocked, includesArchived)

private fun item(store: PrayerStore, id: Long) = store.list(includesArchived = true).single { it.record.id == id }

private val fullReminder = PrayerReminder(
    canNotify = true, frequency = PrayerFrequency.Yearly, hour = 6, minute = 45, dayOfWeek = 2, dayOfMonth = 28,
    dateTicks = LocalDateTime.of(2027, 3, 28, 6, 45).ticks,
)

class PrayerStoreTests {
    @Test
    fun createPersistsAndActiveReturnsIt() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)

        val id = store.create(PrayerDraft(prayerCardId = 1, title = "Heal"), now = now)

        val active = store.list(PrayerSegment.Active)
        assertEquals(listOf(id), ids(active))
        assertEquals("Quick Add", active[0].cardTitle)
    }

    @Test
    fun createStoresTheDraftAndTheDefaultsOfNoReminder() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)

        val id = store.create(
            PrayerDraft(prayerCardId = 1, title = "Heal", details = "Body", tagIds = listOf(2)), now = now,
        )

        val expected = PrayerRequestRecord(
            id = id, prayerCardId = 1, title = "Heal", details = "Body", canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly, isAnswered = false, answeredAtTicks = null, notifyHour = 9,
            notifyMinute = 0, notifyDayOfWeek = -1, notifyDayOfMonth = -1, notifyDateTicks = null,
            isImported = false, createdAtTicks = now.ticks, updatedAtTicks = now.ticks,
        )
        assertEquals(expected, item(store, id).record)
        assertEquals(listOf(2L), item(store, id).tagIds)
        // NULL reads back as false, so the stored values are asked for too.
        assertEquals(1, database.count("PrayerRequest", "CanNotify = 0 AND IsAnswered = 0 AND PrayerFrequency = 2"))
    }

    @Test
    fun editPersistsTitleDetailsCardAndTags() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        store.update(5, PrayerDraft(prayerCardId = 3, title = "New", details = "Body", tagIds = listOf(4)), now = now)

        val fetched = item(store, 5)
        assertEquals("New", fetched.record.title)
        assertEquals("Body", fetched.record.details)
        assertEquals(3L, fetched.record.prayerCardId)
        assertEquals(listOf(4L), fetched.tagIds)
    }

    @Test
    fun updateWithNoReminderLeavesEveryOtherColumnAsStored() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        for (isImported in listOf(true, false)) {
            val id = store.create(
                PrayerDraft(prayerCardId = 1, title = "Old", isImported = isImported, reminder = fullReminder),
                now = now,
            )
            store.markAnswered(id, now = now)
            val stored = item(store, id).record

            store.update(
                id, PrayerDraft(prayerCardId = 1, title = "New", isImported = !isImported), now = later,
            )

            assertEquals(stored.copy(title = "New", updatedAtTicks = later.ticks), item(store, id).record)
        }
    }

    @Test
    fun createWithReminderPersistsFields() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        val reminder = PrayerReminder(
            canNotify = true, frequency = PrayerFrequency.Weekly, hour = 7, minute = 30, dayOfWeek = 3,
        )

        val id = store.create(PrayerDraft(prayerCardId = 1, title = "Heal", reminder = reminder), now = now)

        val record = item(store, id).record
        assertTrue(record.canNotify)
        assertEquals(PrayerFrequency.Weekly, record.prayerFrequency)
        assertEquals(7L, record.notifyHour)
        assertEquals(30L, record.notifyMinute)
        assertEquals(3L, record.notifyDayOfWeek)
        assertEquals(-1L, record.notifyDayOfMonth)
        assertEquals(null, record.notifyDateTicks)
    }

    @Test
    fun createWithReminderWritesEveryValueItHolds() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)

        val id = store.create(PrayerDraft(prayerCardId = 1, title = "Heal", reminder = fullReminder), now = now)
        val bare = store.create(
            PrayerDraft(
                prayerCardId = 1, title = "Rest",
                reminder = PrayerReminder(canNotify = false, frequency = PrayerFrequency.Daily, hour = 0, minute = 0),
            ),
            now = now,
        )

        val record = item(store, id).record
        assertEquals(2L, record.notifyDayOfWeek)
        assertEquals(28L, record.notifyDayOfMonth)
        assertEquals(fullReminder.dateTicks, record.notifyDateTicks)
        val without = item(store, bare).record
        assertEquals(-1L, without.notifyDayOfWeek)
        assertEquals(-1L, without.notifyDayOfMonth)
        assertEquals(null, without.notifyDateTicks)
    }

    @Test
    fun updateWithReminderPersistsFields() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        val reminder = PrayerReminder(
            canNotify = true, frequency = PrayerFrequency.Monthly, hour = 20, minute = 5, dayOfMonth = 17,
        )

        store.update(5, PrayerDraft(prayerCardId = 3, title = "New", reminder = reminder), now = now)

        val record = item(store, 5).record
        assertTrue(record.canNotify)
        assertEquals(PrayerFrequency.Monthly, record.prayerFrequency)
        assertEquals(20L, record.notifyHour)
        assertEquals(5L, record.notifyMinute)
        assertEquals(17L, record.notifyDayOfMonth)
    }

    @Test
    fun updateWithReminderKeepsTheDaysAndDateItDoesNotHold() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        val id = store.create(PrayerDraft(prayerCardId = 1, title = "Heal", reminder = fullReminder), now = now)
        val stored = item(store, id).record
        val reminder = PrayerReminder(canNotify = false, frequency = PrayerFrequency.Daily, hour = 8, minute = 15)

        store.update(id, PrayerDraft(prayerCardId = 1, title = "Heal", reminder = reminder), now = later)

        val expected = stored.copy(
            canNotify = false, prayerFrequency = PrayerFrequency.Daily, notifyHour = 8, notifyMinute = 15,
            updatedAtTicks = later.ticks,
        )
        assertEquals(expected, item(store, id).record)
    }

    @Test
    fun titleAndDetailsAreSavedUntrimmed() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        val title = "\u00a0 Heal \n"
        val details = "  Body\t\n"

        val id = store.create(PrayerDraft(prayerCardId = 1, title = title, details = details), now = now)

        assertEquals(title, item(store, id).record.title)
        assertEquals(details, item(store, id).record.details)

        store.update(id, PrayerDraft(prayerCardId = 1, title = " New ", details = " "), now = later)

        assertEquals(" New ", item(store, id).record.title)
        assertEquals(" ", item(store, id).record.details)
    }

    @Test
    fun tagLinksAreOneRowForEachDistinctTag() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        val other = store.create(PrayerDraft(prayerCardId = 1, title = "Other", tagIds = listOf(1)), now = now)
        val otherLinks = database.tagLinks(other)
        fun links(id: Long) = database.tagLinks(id).map { Triple(it.prayerCardId, it.prayerTagId, it.createdAtTicks) }

        val id = store.create(PrayerDraft(prayerCardId = 1, title = "Heal", tagIds = listOf(2, 1, 2)), now = now)

        assertEquals(listOf(Triple(0L, 1L, now.ticks), Triple(0L, 2L, now.ticks)), links(id))

        store.update(id, PrayerDraft(prayerCardId = 1, title = "Heal", tagIds = listOf(3, 3)), now = later)

        assertEquals(listOf(Triple(0L, 3L, later.ticks)), links(id))

        store.update(id, PrayerDraft(prayerCardId = 1, title = "Heal"), now = later)

        assertEquals(emptyList<Any>(), links(id))
        assertEquals(otherLinks, database.tagLinks(other))
    }

    @Test
    fun markAnsweredStampsMidnightOfNow() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        store.markAnswered(5, now = now)

        val record = item(store, 5).record
        assertTrue(record.isAnswered)
        assertEquals(LocalDateTime.of(2027, 1, 15, 0, 0).ticks, record.answeredAtTicks)
        assertEquals(now.ticks, record.updatedAtTicks)
    }

    @Test
    fun markAnsweredExplicitDateOverrides() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        store.markAnswered(5, answeredDate = now.minusDays(10), now = now)

        assertEquals(LocalDateTime.of(2027, 1, 5, 0, 0).ticks, item(store, 5).record.answeredAtTicks)
        assertEquals(now.ticks, item(store, 5).record.updatedAtTicks)
    }

    @Test
    fun markActiveClearsAnsweredAt() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        store.markAnswered(5, now = now)

        store.markActive(5, now = later)

        val record = item(store, 5).record
        assertEquals(false, record.isAnswered)
        assertEquals(null, record.answeredAtTicks)
        assertEquals(later.ticks, record.updatedAtTicks)
    }

    @Test
    fun segmentsSplitAnswered() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        store.markAnswered(5, now = now)

        val active = ids(store.list(PrayerSegment.Active))
        assertTrue(5L !in active && 6L !in active)
        assertEquals(listOf(5L, 6L), ids(store.list(PrayerSegment.Answered)))
        assertEquals(7, store.list(PrayerSegment.All).size)
    }

    @Test
    fun allSortsByCardTitleThenTitle() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        assertEquals(listOf<Long>(5, 6, 7, 1, 2, 3, 4), ids(store.list()))
    }

    @Test
    fun sortIsCaseInsensitive() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        for (title in listOf("beta", "Alpha", "Charlie")) {
            store.create(PrayerDraft(prayerCardId = 1, title = title), now = now)
        }

        assertEquals(listOf("Alpha", "beta", "Charlie"), store.list().map { it.record.title })
    }

    @Test
    fun sortIgnoresCardTitleCaseAndEndsOnTheId() = withDatabase("fresh-install.db") { database ->
        database.execute(
            "INSERT INTO PrayerCard (Id, Title, CreatedAt, UpdatedAt) VALUES (100, 'alpha', 0, 0), (101, 'ALPHA', 0, 0)",
        )
        val store = PrayerStore(database)
        val first = store.create(PrayerDraft(prayerCardId = 101, title = "b"), now = now)
        val second = store.create(PrayerDraft(prayerCardId = 100, title = "B"), now = now)
        val third = store.create(PrayerDraft(prayerCardId = 100, title = "a"), now = now)

        assertEquals(listOf(third, first, second), ids(store.list()))
        assertEquals(listOf(third, second), ids(store.prayers(cardId = 100)))
    }

    @Test
    fun searchTrimsAndMatchesTitleOrCardTitle() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        assertEquals(listOf(7L), ids(store.list(search = "  fixture card 2 ")))
        assertEquals(listOf(3L), ids(store.list(search = "ENTRY 3")))
        assertEquals(listOf(3L), ids(store.list(search = "\u00a0entry 3\u202f\n")))
        assertEquals(7, store.list(search = "\u00a0\u2007").size)
    }

    @Test
    fun searchTreatsComposedAndDecomposedLettersAsEqual() = withDatabase("fresh-install.db") { database ->
        database.execute(
            "INSERT INTO PrayerCard (Id, Title, CreatedAt, UpdatedAt) VALUES (100, 'Ren\u00e9e', 0, 0)",
        )
        val store = PrayerStore(database)
        val decomposed = store.create(PrayerDraft(prayerCardId = 1, title = "Cafe\u0301 visit"), now = now)
        val composed = store.create(PrayerDraft(prayerCardId = 100, title = "Health"), now = now)

        assertEquals(listOf(decomposed), ids(store.list(search = "CAF\u00c9")))
        assertEquals(listOf(composed), ids(store.list(search = "rene\u0301e")))
    }

    @Test
    fun searchFindsASharpSByDoubleSThroughTitleAndCardName() = withDatabase("fresh-install.db") { database ->
        database.execute(
            "INSERT INTO PrayerCard (Id, Title, CreatedAt, UpdatedAt) VALUES (100, 'Haupt Stra\u00dfe', 0, 0)",
        )
        val store = PrayerStore(database)
        val byTitle = store.create(PrayerDraft(prayerCardId = 1, title = "Stra\u00dfe"), now = now)
        val byCard = store.create(PrayerDraft(prayerCardId = 100, title = "Health"), now = now)

        assertEquals(setOf(byTitle, byCard), ids(store.list(search = "STRASSE")).toSet())
    }

    @Test
    fun tagFilterIsOrAndComposes() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        val a = store.create(PrayerDraft(prayerCardId = 1, title = "Aaa", tagIds = listOf(1)), now = now)
        val b = store.create(PrayerDraft(prayerCardId = 1, title = "Bbb", tagIds = listOf(2)), now = now)
        store.create(PrayerDraft(prayerCardId = 1, title = "Ccc"), now = now)

        assertEquals(listOf(a, b), ids(store.list(tagIds = setOf(1, 2))))
        assertEquals(listOf(a), ids(store.list(search = "Aaa", tagIds = setOf(1, 2))))
        assertEquals(emptyList<Long>(), ids(store.list(PrayerSegment.Answered, tagIds = setOf(1, 2))))
    }

    @Test
    fun archivedCardPrayersShowOnlyWhenIncluded() = withDatabase("long-upgraded.db") { database ->
        database.execute(
            "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
                "VALUES (0, 1, 5, 0), (0, 1, 6, 0)",
        )
        val store = PrayerStore(database)
        fun results(includesArchived: Boolean) = PrayerSegment.entries.flatMap { segment ->
            listOf("", "fixture").flatMap { search ->
                listOf(emptySet(), setOf(1L)).map { tagIds ->
                    ids(store.list(segment, search, tagIds, includesArchived = includesArchived))
                }
            }
        }
        val before = results(includesArchived = false)

        database.execute("UPDATE PrayerCard SET PreArchiveBoxId = BoxId, BoxId = 2 WHERE Id = 2")

        assertEquals(before.map { list -> list - setOf(5L, 6L) }, results(includesArchived = false))
        assertEquals(before, results(includesArchived = true))

        database.execute("UPDATE PrayerCard SET BoxId = PreArchiveBoxId, PreArchiveBoxId = NULL WHERE Id = 2")

        assertEquals(before, results(includesArchived = false))
    }

    @Test
    fun lockedSessionHidesCardsProtectedByThemselvesOrTheirCollection() = withDatabase("long-upgraded.db") { database ->
        database.execute(
            "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, " +
                "UpdatedAt) VALUES (10, 'Locked box', 0, 1, 1, 1, 0, 0), (11, 'Hidden box', 0, 2, 1, 2, 0, 0)",
            "INSERT INTO PrayerCard (Id, Title, CreatedAt, UpdatedAt) VALUES (100, 'Open', 0, 0)",
        )
        val store = PrayerStore(database)
        val fromHiddenBox = store.create(PrayerDraft(prayerCardId = 4, title = "Prayer", tagIds = listOf(1)), now = now)
        val open = store.create(PrayerDraft(prayerCardId = 100, title = "Prayer", tagIds = listOf(1)), now = now)
        database.execute(
            "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1",
            "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 2",
            "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 3",
            "UPDATE PrayerCard SET BoxId = 11 WHERE Id = 4",
        )

        for (segment in PrayerSegment.entries) {
            for (search in listOf("", "prayer")) {
                for (tagIds in listOf(emptySet(), setOf(1L))) {
                    val unlocked = ids(store.list(segment, search, tagIds))
                    assertEquals(
                        "$segment, '$search', $tagIds",
                        unlocked.filter { it == open },
                        ids(store.list(segment, search, tagIds, isSessionUnlocked = false)),
                    )
                }
            }
        }
        assertEquals(9, store.list().size)
        assertTrue(fromHiddenBox in ids(store.list()))
    }

    @Test
    fun isImportedSurvivesSaveEditQuery() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        val id = store.create(PrayerDraft(prayerCardId = 1, title = "Imp", isImported = true), now = now)

        store.update(id, PrayerDraft(prayerCardId = 1, title = "Imp2"), now = now)

        assertEquals(true, item(store, id).record.isImported)
    }

    @Test
    fun emptyStoreReturnsEmpty() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)

        for (segment in PrayerSegment.entries) {
            assertEquals(emptyList<PrayerListItem>(), store.list(segment))
        }
        assertEquals(emptyList<PrayerListItem>(), store.prayers(cardId = 1))
    }

    @Test
    fun blankSearchAndEmptyTagsApplyNoFilter() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        assertEquals(7, store.list(search = "   ").size)
        assertEquals(7, store.list(tagIds = emptySet()).size)
    }

    @Test
    fun noMatchReturnsEmpty() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        assertEquals(emptyList<PrayerListItem>(), store.list(search = "zzz"))
        assertEquals(emptyList<PrayerListItem>(), store.list(tagIds = setOf(999)))
    }

    @Test
    fun createValidates() = withDatabase("fresh-install.db") { database ->
        val store = PrayerStore(database)
        val before = database.storedRows()

        assertThrows(PrayerStoreError.EmptyTitle::class.java) {
            store.create(PrayerDraft(prayerCardId = 1, title = "   "), now = now)
        }
        val missing = assertThrows(PrayerStoreError.CardNotFound::class.java) {
            store.create(PrayerDraft(prayerCardId = 999, title = "X", tagIds = listOf(1)), now = now)
        }
        assertEquals(PrayerStoreError.CardNotFound(999), missing)
        assertEquals(before, database.storedRows())
    }

    @Test
    fun whiteSpaceTitleThrowsAndWritesNothing() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        val before = database.storedRows()

        for (title in listOf("", " \t\n", "\u00a0", "\u00a0\u2007\u202f\u3000", "\u0085")) {
            val draft = PrayerDraft(prayerCardId = 1, title = title, tagIds = listOf(1))
            assertThrows(PrayerStoreError.EmptyTitle::class.java) { store.create(draft, now = now) }
            assertThrows(PrayerStoreError.EmptyTitle::class.java) { store.update(5, draft, now = now) }
        }
        assertEquals(before, database.storedRows())
    }

    @Test
    fun aTitleOfZeroWidthSpacesThrowsAndWritesNothing() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        val before = database.storedRows()
        val draft = PrayerDraft(prayerCardId = 1, title = "\u200B \u200B", tagIds = listOf(1))

        assertThrows(PrayerStoreError.EmptyTitle::class.java) { store.create(draft, now = now) }
        assertThrows(PrayerStoreError.EmptyTitle::class.java) { store.update(5, draft, now = now) }
        assertEquals(before, database.storedRows())
    }

    // The JVM's own predicate counts the information separators, which Unicode and Swift do not.
    @Test
    fun aTitleOfInformationSeparatorsIsNotBlank(): Unit = withDatabase("fresh-install.db") { database ->
        PrayerStore(database).create(PrayerDraft(prayerCardId = 1, title = "\u001c\u001d\u001e\u001f"), now = now)
    }

    @Test
    fun missingIdThrowsNotFound() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        val before = database.storedRows()
        val calls = listOf<() -> Unit>(
            { store.update(999, PrayerDraft(prayerCardId = 1, title = "X", tagIds = listOf(1)), now = now) },
            { store.delete(999) },
            { store.markAnswered(999, now = now) },
            { store.markActive(999, now = now) },
        )

        for (call in calls) {
            val error = assertThrows(PrayerStoreError.PrayerNotFound::class.java) { call() }
            assertEquals(PrayerStoreError.PrayerNotFound(999), error)
        }
        assertEquals(7, database.count("PrayerRequest"))
        assertEquals(before, database.storedRows())
    }

    @Test
    fun updateToAMissingCardThrowsAndWritesNothing() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        val before = database.storedRows()

        val error = assertThrows(PrayerStoreError.CardNotFound::class.java) {
            store.update(5, PrayerDraft(prayerCardId = 999, title = "X", tagIds = listOf(1)), now = now)
        }

        assertEquals(PrayerStoreError.CardNotFound(999), error)
        assertEquals(before, database.storedRows())
    }

    @Test
    fun theFirstOfTwoWrongThingsIsReported(): Unit = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        val blank = PrayerDraft(prayerCardId = 999, title = " ")

        assertThrows(PrayerStoreError.EmptyTitle::class.java) { store.create(blank, now = now) }
        assertThrows(PrayerStoreError.EmptyTitle::class.java) { store.update(999, blank, now = now) }
        assertThrows(PrayerStoreError.PrayerNotFound::class.java) {
            store.update(999, blank.copy(title = "X"), now = now)
        }
    }

    @Test
    fun deleteRemovesPrayerInteractionsAndTags() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        store.update(5, PrayerDraft(prayerCardId = 2, title = "T", tagIds = listOf(1)), now = now)

        store.delete(5)

        assertEquals(0, database.count("PrayerRequest", "Id = 5"))
        assertEquals(0, database.count("PrayerInteraction", "PrayerId = 5"))
        assertEquals(0, database.count("PrayerCardTag", "PrayerRequestId = 5"))
        assertEquals(2, database.count("PrayerInteraction"))
        assertEquals(2, database.count("PrayerCardTag"))
        assertEquals(6, database.count("PrayerRequest"))
    }

    @Test
    fun writeFailureLeavesNoRow() = withDatabase("fresh-install.db") { database ->
        database.execute(
            "CREATE TEMP TRIGGER force_fail BEFORE INSERT ON PrayerCardTag BEGIN SELECT RAISE(ABORT, 'forced'); END",
        )
        val store = PrayerStore(database)

        assertThrows(RuntimeException::class.java) {
            store.create(PrayerDraft(prayerCardId = 1, title = "X", tagIds = listOf(1)), now = now)
        }
        assertEquals(0, database.count("PrayerRequest"))
    }

    @Test
    fun updateOrDeleteThatFailsPartwayChangesNoRow() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)
        store.update(5, PrayerDraft(prayerCardId = 2, title = "T", tagIds = listOf(1)), now = now)
        val before = database.storedRows()
        database.execute(
            "CREATE TEMP TRIGGER fail_link BEFORE INSERT ON PrayerCardTag BEGIN SELECT RAISE(ABORT, 'forced'); END",
            "CREATE TEMP TRIGGER fail_delete BEFORE DELETE ON PrayerRequest BEGIN SELECT RAISE(ABORT, 'forced'); END",
        )

        assertThrows(RuntimeException::class.java) {
            store.update(5, PrayerDraft(prayerCardId = 3, title = "New", tagIds = listOf(2)), now = later)
        }
        assertThrows(RuntimeException::class.java) { store.delete(5) }

        assertEquals(before, database.storedRows())
    }

    @Test
    fun prayersByCard() = withDatabase("long-upgraded.db") { database ->
        val store = PrayerStore(database)

        assertEquals(listOf(5L, 6L), ids(store.prayers(cardId = 2)))
    }

    @Test
    fun prayersByCardTakesAProtectedOrArchivedCard() = withDatabase("long-upgraded.db") { database ->
        database.execute("UPDATE PrayerCard SET ProtectionMode = 2, BoxId = 2 WHERE Id = 2")
        val store = PrayerStore(database)

        assertEquals(listOf(5L, 6L), ids(store.prayers(cardId = 2)))
    }

    @Test
    fun aPrayerWithNoCardRowHasAnEmptyCardTitle() = withDatabase("long-upgraded.db") { database ->
        database.execute("DELETE FROM PrayerCard WHERE Id = 3")
        val store = PrayerStore(database)

        for (isSessionUnlocked in listOf(true, false)) {
            val listed = store.list(isSessionUnlocked = isSessionUnlocked).first()
            assertEquals(7L, listed.record.id)
            assertEquals("", listed.cardTitle)
        }
    }

    @Test
    fun aRowThatDoesNotDecodeThrows(): Unit = withDatabase("long-upgraded.db") { database ->
        database.execute("UPDATE PrayerRequest SET PrayerFrequency = 42 WHERE Id = 7")
        val store = PrayerStore(database)

        for (segment in PrayerSegment.entries) {
            assertThrows(RecordDecodingError::class.java) { store.list(segment) }
        }
        assertThrows(RecordDecodingError::class.java) { store.prayers(cardId = 2) }
    }

    @Test
    fun aCardThatDoesNotDecodeThrowsWhileLocked(): Unit = withDatabase("long-upgraded.db") { database ->
        database.execute("UPDATE PrayerCard SET ProtectionMode = 42 WHERE Id = 3")
        val store = PrayerStore(database)

        assertThrows(RecordDecodingError::class.java) { store.list(isSessionUnlocked = false) }
    }

    @Test
    fun aDatabaseFailureThrows(): Unit = withDatabase("long-upgraded.db") { database ->
        database.execute("DROP TABLE PrayerCardTag")
        val store = PrayerStore(database)

        assertThrows(RuntimeException::class.java) { store.list() }
        assertThrows(RuntimeException::class.java) { store.prayers(cardId = 2) }
    }

    @Test
    fun itemsWithIdsFollowsTheGivenOrder() = withDatabase("long-upgraded.db") { database ->
        val items = PrayerStore(database).list()

        assertEquals(listOf<Long>(7, 1, 5), ids(items.items(withIds = listOf(7, 999, 1, 5))))
        assertEquals(emptyList<PrayerListItem>(), items.items(withIds = emptyList()))
        assertEquals(emptyList<PrayerListItem>(), emptyList<PrayerListItem>().items(withIds = listOf(1)))
    }
}
