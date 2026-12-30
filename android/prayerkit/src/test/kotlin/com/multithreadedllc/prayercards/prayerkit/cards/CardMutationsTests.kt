package com.multithreadedllc.prayercards.prayerkit.cards

import com.multithreadedllc.prayercards.prayerkit.MapStore
import com.multithreadedllc.prayercards.prayerkit.allLinks
import com.multithreadedllc.prayercards.prayerkit.allTags
import com.multithreadedllc.prayercards.prayerkit.card
import com.multithreadedllc.prayercards.prayerkit.count
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.prayersOn
import com.multithreadedllc.prayercards.prayerkit.storedRows
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 0)
private val later: LocalDateTime = now.plusMinutes(1)

private fun withCopy(
    file: String,
    archivedFolderId: Int = 2,
    body: (PrayerDatabase, CardMutations) -> Unit,
) = withContractCopy(file) { copy ->
    PrayerDatabase(copy.path).use { database ->
        val preferences = AppPreferences(MapStore())
        preferences.archivedFolderId = archivedFolderId
        body(database, CardMutations(database, preferences))
    }
}

private fun PrayerDatabase.addBox(id: Long, protecting: CardProtectionMode = CardProtectionMode.Unprotected) {
    val ticks = now.ticks
    val protectsAll = if (protecting == CardProtectionMode.Unprotected) 0 else 1
    execute(
        "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, " +
            "UpdatedAt) VALUES ($id, 'Box$id', 0, 1, $protectsAll, ${protecting.rawValue}, $ticks, $ticks)",
    )
}

// SQL, because no store call protects the Archived collection.
private fun PrayerDatabase.protectArchived(mode: CardProtectionMode) =
    execute("UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = ${mode.rawValue} WHERE Id = 2")

private val loweringPairs = listOf(
    CardProtectionMode.Hidden to CardProtectionMode.LockedVisible,
    CardProtectionMode.Hidden to CardProtectionMode.Unprotected,
    CardProtectionMode.LockedVisible to CardProtectionMode.Unprotected,
)

private val protectedModes = listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)

class CardMutationsTests {
    @Test
    fun createPersistsValuesAndReturnsId() = withCopy("fresh-install.db") { database, mutations ->
        database.addBox(10)
        CardProtectionMode.entries.forEachIndexed { index, mode ->
            val created = mutations.create(
                CardDraft(title = "T$index", boxId = 10, protectionMode = mode, isImported = index == 1), now = now,
            )

            val expected = PrayerCardRecord(
                id = created.id, title = "T$index", canNotify = false, prayerFrequency = PrayerFrequency.Weekly,
                isAnswered = false, isFavorite = false, isSystem = false, isImported = index == 1,
                protectionMode = mode, boxId = 10, preArchiveBoxId = null, systemKey = null,
                createdAtTicks = now.ticks, updatedAtTicks = now.ticks,
            )
            assertNotEquals(0L, created.id)
            assertEquals(expected, created)
            assertEquals(expected, database.card(created.id))
        }
    }

    @Test
    fun createFromATitleAloneMakesAnUnprotectedCardInNoCollection() =
        withCopy("fresh-install.db") { database, mutations ->
            val created = mutations.create(CardDraft(title = "  Heal \n"), now = now)

            assertEquals("  Heal \n", database.card(created.id).title)
            assertEquals(0L, created.boxId)
            assertEquals(CardProtectionMode.Unprotected, created.protectionMode)
            assertEquals(false, created.isImported)
            // NULL reads back as false, so the stored values are asked for too.
            val stored = "Id = ${created.id} AND CanNotify = 0 AND IsAnswered = 0 AND IsFavorite = 0 " +
                "AND IsSystem = 0 AND IsImported = 0 AND ProtectionMode = 0 AND BoxId = 0 " +
                "AND PreArchiveBoxId IS NULL AND SystemKey IS NULL"
            assertEquals(1, database.count("PrayerCard", stored))
        }

    @Test
    fun editChangesOnlyTitleBoxAndMode() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10)
        for (isImported in listOf(true, false, null)) {
            val before = database.card(2)

            mutations.update(
                2,
                CardDraft(
                    title = " Renamed ", boxId = 10, protectionMode = CardProtectionMode.Hidden,
                    isImported = isImported,
                ),
                now = later, ownerVerified = false,
            )

            val expected = before.copy(
                title = " Renamed ", boxId = 10, protectionMode = CardProtectionMode.Hidden,
                updatedAtTicks = later.ticks,
            )
            assertEquals(expected, database.card(2))
        }
    }

    @Test
    fun loweringProtectionNeedsOwnerVerification() = withCopy("long-upgraded.db") { database, mutations ->
        database.execute("UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 2")
        val before = database.card(2)
        val draft = CardDraft(title = "Open", protectionMode = CardProtectionMode.Unprotected)

        assertThrows(ProtectionError.OwnerVerificationRequired::class.java) {
            mutations.update(2, draft, now = now, ownerVerified = false)
        }
        assertEquals(before, database.card(2))

        mutations.update(2, draft, now = now, ownerVerified = true)
        assertEquals(CardProtectionMode.Unprotected, database.card(2).protectionMode)
    }

    @Test
    fun updateOutOfAProtectedCollectionNeedsOwnerVerification() {
        for ((from, to) in loweringPairs) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10, protecting = from)
                database.addBox(11, protecting = to)
                database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
                val before = database.card(2)
                val draft = CardDraft(title = "Moved", boxId = 11)

                assertThrows(ProtectionError.OwnerVerificationRequired::class.java) {
                    mutations.update(2, draft, now = now, ownerVerified = false)
                }
                assertEquals(before, database.card(2))

                mutations.update(2, draft, now = now, ownerVerified = true)
                assertEquals(11L, database.card(2).boxId)
            }
        }
    }

    @Test
    fun favoriteAndUnfavoritePersist() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10, protecting = CardProtectionMode.Hidden)
        database.execute("UPDATE PrayerCard SET BoxId = 10, ProtectionMode = 2 WHERE Id = 2")
        val before = database.card(2)

        mutations.setFavorite(2, true, now = now)
        assertEquals(before.copy(isFavorite = true, updatedAtTicks = now.ticks), database.card(2))

        mutations.setFavorite(2, false, now = later)
        assertEquals(before.copy(isFavorite = false, updatedAtTicks = later.ticks), database.card(2))
    }

    @Test
    fun moveSetsBoxIdAndZeroMakesLoose() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10)
        database.execute("UPDATE PrayerCard SET PreArchiveBoxId = 7 WHERE Id = 2")
        val before = database.card(2)

        mutations.move(2, 10, now = now, ownerVerified = false)
        assertEquals(before.copy(boxId = 10, updatedAtTicks = now.ticks), database.card(2))

        mutations.move(2, 10, now = later, ownerVerified = false)
        assertEquals(before.copy(boxId = 10, updatedAtTicks = later.ticks), database.card(2))

        mutations.move(2, 0, now = now, ownerVerified = false)
        assertEquals(before.copy(boxId = 0, updatedAtTicks = now.ticks), database.card(2))
    }

    @Test
    fun updateFavoriteAndMoveWorkOnASystemCard() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10)
        assertEquals(true, database.card(4).isSystem)

        mutations.update(4, CardDraft(title = "Quick"), now = now, ownerVerified = false)
        mutations.setFavorite(4, true, now = now)
        mutations.move(4, 10, now = now, ownerVerified = false)

        val record = database.card(4)
        assertEquals("Quick", record.title)
        assertTrue(record.isFavorite)
        assertEquals(10L, record.boxId)
        assertEquals(true, record.isSystem)
    }

    @Test
    fun archiveStashesBoxAndUnarchiveRestores() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10)
        mutations.move(2, 10, now = now, ownerVerified = false)
        val moved = database.card(2)

        mutations.archive(2, now = later, ownerVerified = false)
        assertEquals(
            moved.copy(boxId = 2, preArchiveBoxId = 10, updatedAtTicks = later.ticks),
            database.card(2),
        )

        mutations.unarchive(2, now = now, ownerVerified = false)
        assertEquals(moved.copy(preArchiveBoxId = null), database.card(2))
    }

    @Test
    fun archiveStashesZeroForACardInNoCollection() {
        for (boxId in listOf("0", "NULL")) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.execute("UPDATE PrayerCard SET BoxId = $boxId WHERE Id = 2")

                mutations.archive(2, now = now, ownerVerified = false)

                assertEquals(1, database.count("PrayerCard", "Id = 2 AND BoxId = 2 AND PreArchiveBoxId = 0"))
            }
        }
    }

    @Test
    fun deleteRemovesCardPrayersInteractionsAndTagRows() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.execute(
                "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
                    "SELECT 0, Id, 5, CreatedAt FROM PrayerTag LIMIT 1",
            )
            assertEquals(1, database.count("PrayerCardTag", "PrayerRequestId = 5"))

            mutations.delete(2)

            assertEquals(0, database.count("PrayerCard", "Id = 2"))
            assertEquals(0, database.count("PrayerRequest", "PrayerCardId = 2"))
            assertEquals(0, database.count("PrayerRequest", "Id IN (5, 6)"))
            assertEquals(0, database.count("PrayerInteraction", "PrayerId IN (5, 6)"))
            assertEquals(0, database.count("PrayerCardTag", "PrayerRequestId IN (5, 6)"))
            assertEquals(3, database.count("PrayerCard", "Id IN (1, 3, 4)"))
            assertEquals(5, database.count("PrayerRequest", "Id IN (1, 2, 3, 4, 7)"))
            assertEquals(1, database.count("PrayerInteraction", "PrayerId = 7"))
        }

    @Test
    fun deleteOfACardWithNoPrayersRemovesOnlyTheCardRow() = withCopy("long-upgraded.db") { database, mutations ->
        val created = mutations.create(CardDraft(title = "Empty"), now = now)
        val before = database.storedRows()

        mutations.delete(created.id)

        assertEquals(before - created, database.storedRows())
    }

    @Test
    fun emptyTitleThrowsAndWritesNothing() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()

        for (title in listOf("", "  \n", "\u00A0", " \u2007\u202F\t")) {
            assertThrows(CardMutationError.EmptyTitle::class.java) {
                mutations.create(CardDraft(title = title), now = now)
            }
            assertThrows(CardMutationError.EmptyTitle::class.java) {
                mutations.update(2, CardDraft(title = title), now = now, ownerVerified = false)
            }
        }
        assertEquals(before, database.storedRows())
    }

    @Test
    fun unarchiveFallsBackToLoose() {
        for (stash in listOf("NULL", "0", "99")) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = $stash WHERE Id = 2")

                mutations.unarchive(2, now = now, ownerVerified = false)

                val record = database.card(2)
                assertEquals(0L, record.boxId)
                assertEquals(null, record.preArchiveBoxId)
                assertEquals(now.ticks, record.updatedAtTicks)
            }
        }
    }

    @Test
    fun systemCardRejectsArchiveUnarchiveDelete() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()
        val calls = listOf(
            { mutations.archive(4, now = now, ownerVerified = false) },
            { mutations.unarchive(4, now = now, ownerVerified = false) },
            { mutations.delete(4) },
        )

        for (call in calls) {
            val error = assertThrows(CardMutationError.SystemCard::class.java) { call() }
            assertEquals(CardMutationError.SystemCard(4), error)
        }
        assertEquals(before, database.storedRows())
    }

    @Test
    fun moveToMissingBoxThrows() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()
        val calls = listOf<() -> Unit>(
            { mutations.move(2, 99, now = now, ownerVerified = false) },
            { mutations.create(CardDraft(title = "X", boxId = 99), now = now) },
            { mutations.update(2, CardDraft(title = "X", boxId = 99), now = now, ownerVerified = false) },
        )

        for (call in calls) {
            val error = assertThrows(CardMutationError.BoxNotFound::class.java) { call() }
            assertEquals(CardMutationError.BoxNotFound(99), error)
        }
        assertEquals(before, database.storedRows())
    }

    @Test
    fun archiveWithUnsetFolderThrows() =
        withCopy("long-upgraded.db", archivedFolderId = 0) { database, mutations ->
            val before = database.storedRows()

            assertThrows(CardMutationError.ArchivedFolderUnset::class.java) {
                mutations.archive(2, now = now, ownerVerified = false)
            }
            assertEquals(before, database.storedRows())
        }

    @Test
    fun archiveTwiceAndUnarchiveLooseAreNoOps() = withCopy("long-upgraded.db") { database, mutations ->
        val loose = database.card(3)
        mutations.unarchive(3, now = now, ownerVerified = false)
        assertEquals(loose, database.card(3))

        mutations.archive(2, now = now, ownerVerified = false)
        val archived = database.card(2)
        mutations.archive(2, now = later, ownerVerified = false)
        assertEquals(archived, database.card(2))
    }

    @Test
    fun unarchiveWithUnsetFolderWritesNothing() =
        withCopy("long-upgraded.db", archivedFolderId = 0) { database, mutations ->
            database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 0 WHERE Id = 2")
            val before = database.card(2)

            mutations.unarchive(2, now = later, ownerVerified = false)

            assertEquals(before, database.card(2))
        }

    @Test
    fun missingCardThrowsNotFound() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()
        val calls = listOf(
            { mutations.update(999, CardDraft(title = "X"), now = now, ownerVerified = false) },
            { mutations.setFavorite(999, true, now = now) },
            { mutations.move(999, 0, now = now, ownerVerified = false) },
            { mutations.archive(999, now = now, ownerVerified = false) },
            { mutations.unarchive(999, now = now, ownerVerified = false) },
            { mutations.delete(999) },
        )

        for (call in calls) {
            val error = assertThrows(CardMutationError.CardNotFound::class.java) { call() }
            assertEquals(CardMutationError.CardNotFound(999), error)
        }
        assertEquals(before, database.storedRows())
    }

    @Test
    fun theFirstOfSeveralFaultsIsReported() =
        withCopy("long-upgraded.db", archivedFolderId = 0) { _, mutations ->
            assertThrows(CardMutationError.EmptyTitle::class.java) {
                mutations.create(CardDraft(title = " ", boxId = 99), now = now)
            }
            assertThrows(CardMutationError.EmptyTitle::class.java) {
                mutations.update(999, CardDraft(title = " ", boxId = 99), now = now, ownerVerified = false)
            }
            assertThrows(CardMutationError.CardNotFound::class.java) {
                mutations.update(999, CardDraft(title = "X", boxId = 99), now = now, ownerVerified = false)
            }
            assertThrows(CardMutationError.CardNotFound::class.java) {
                mutations.move(999, 99, now = now, ownerVerified = false)
            }
            assertThrows(CardMutationError.CardNotFound::class.java) {
                mutations.archive(999, now = now, ownerVerified = false)
            }
            assertThrows(CardMutationError.SystemCard::class.java) {
                mutations.archive(4, now = now, ownerVerified = false)
            }
        }

    @Test
    fun failedDeleteRollsBack() = withCopy("long-upgraded.db") { database, mutations ->
        database.execute(
            "CREATE TRIGGER pk_fail BEFORE DELETE ON PrayerRequest WHEN OLD.Id = 6 " +
                "BEGIN SELECT RAISE(ABORT, 'fail'); END",
        )
        val before = database.storedRows()

        assertThrows(RuntimeException::class.java) { mutations.delete(2) }

        assertEquals(before, database.storedRows())
    }

    @Test
    fun longUpgradedArchivedCardRoundTrips() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10)
        database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")

        mutations.unarchive(2, now = now, ownerVerified = false)
        var record = database.card(2)
        assertEquals(10L, record.boxId)
        assertEquals(null, record.preArchiveBoxId)

        mutations.archive(2, now = now, ownerVerified = false)
        record = database.card(2)
        assertEquals(2L, record.boxId)
        assertEquals(10L, record.preArchiveBoxId)
    }

    @Test
    fun `A move that lowers protection needs owner verification`() {
        for ((from, to) in loweringPairs) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10, protecting = from)
                database.addBox(11, protecting = to)
                database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
                val before = database.card(2)

                assertTrue(mutations.moveLowersProtection(2, 11))
                assertEquals(before, database.card(2))
                assertThrows(ProtectionError.OwnerVerificationRequired::class.java) {
                    mutations.move(2, 11, now = now, ownerVerified = false)
                }
                assertEquals(before, database.card(2))

                mutations.move(2, 11, now = now, ownerVerified = true)
                assertEquals(11L, database.card(2).boxId)
            }
        }
    }

    @Test
    fun `A Quick Add move that lowers protection needs owner verification`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10, protecting = CardProtectionMode.LockedVisible)
            database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 4")
            val before = database.card(4)

            assertTrue(mutations.moveLowersProtection(4, 0))
            assertThrows(ProtectionError.OwnerVerificationRequired::class.java) {
                mutations.move(4, 0, now = now, ownerVerified = false)
            }
            assertEquals(before, database.card(4))
        }

    @Test
    fun `Archive out of a protected collection needs owner verification`() {
        for (mode in protectedModes) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10, protecting = mode)
                database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
                val before = database.card(2)

                assertTrue(mutations.archiveLowersProtection(2))
                assertThrows(ProtectionError.OwnerVerificationRequired::class.java) {
                    mutations.archive(2, now = now, ownerVerified = false)
                }
                assertEquals(before, database.card(2))

                mutations.archive(2, now = now, ownerVerified = true)
                assertEquals(2L, database.card(2).boxId)
                assertEquals(10L, database.card(2).preArchiveBoxId)
            }
        }
    }

    // A stored collection that is gone, or none, sends the card to Loose Cards.
    @Test
    fun `Unarchive that lowers protection needs owner verification`() {
        for ((stash, destination) in listOf("10" to 10L, "99" to 0L, "NULL" to 0L)) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10)
                database.protectArchived(CardProtectionMode.LockedVisible)
                database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = $stash WHERE Id = 2")
                val before = database.card(2)

                assertTrue(mutations.unarchiveLowersProtection(2))
                assertThrows(ProtectionError.OwnerVerificationRequired::class.java) {
                    mutations.unarchive(2, now = now, ownerVerified = false)
                }
                assertEquals(before, database.card(2))

                mutations.unarchive(2, now = now, ownerVerified = true)
                assertEquals(destination, database.card(2).boxId)
            }
        }
    }

    @Test
    fun `A move that keeps or raises protection asks nothing`() {
        val pairs = listOf(
            CardProtectionMode.Unprotected to CardProtectionMode.Unprotected,
            CardProtectionMode.Unprotected to CardProtectionMode.LockedVisible,
            CardProtectionMode.Unprotected to CardProtectionMode.Hidden,
            CardProtectionMode.LockedVisible to CardProtectionMode.LockedVisible,
            CardProtectionMode.LockedVisible to CardProtectionMode.Hidden,
            CardProtectionMode.Hidden to CardProtectionMode.Hidden,
        )
        for ((from, to) in pairs) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10, protecting = from)
                database.addBox(11, protecting = to)
                database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")

                assertFalse(mutations.moveLowersProtection(2, 11))
                mutations.move(2, 11, now = now, ownerVerified = false)
                assertEquals(11L, database.card(2).boxId)
            }
        }
    }

    @Test
    fun `A card with its own protection asks nothing`() {
        for (own in protectedModes) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10, protecting = CardProtectionMode.Hidden)
                database.execute(
                    "UPDATE PrayerCard SET BoxId = 10, ProtectionMode = ${own.rawValue} WHERE Id = 2",
                )

                assertFalse(mutations.moveLowersProtection(2, 0))
                assertFalse(mutations.archiveLowersProtection(2))
                mutations.move(2, 0, now = now, ownerVerified = false)
                mutations.move(2, 10, now = now, ownerVerified = false)
                mutations.archive(2, now = now, ownerVerified = false)
                database.protectArchived(CardProtectionMode.Hidden)
                assertFalse(mutations.unarchiveLowersProtection(2))
                mutations.unarchive(2, now = now, ownerVerified = false)
                assertEquals(10L, database.card(2).boxId)
            }
        }
    }

    @Test
    fun `A move to the card's own collection asks nothing`() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10, protecting = CardProtectionMode.Hidden)
        database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")

        assertFalse(mutations.moveLowersProtection(2, 10))
        mutations.move(2, 10, now = now, ownerVerified = false)
        assertEquals(10L, database.card(2).boxId)
    }

    @Test
    fun `Archiving an archived card and unarchiving an active one ask nothing`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10, protecting = CardProtectionMode.Hidden)
            database.execute(
                "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2",
                "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 3",
            )
            val active = database.card(2)
            val archived = database.card(3)

            assertFalse(mutations.unarchiveLowersProtection(2))
            assertFalse(mutations.archiveLowersProtection(3))
            mutations.unarchive(2, now = now, ownerVerified = false)
            mutations.archive(3, now = now, ownerVerified = false)
            assertEquals(active, database.card(2))
            assertEquals(archived, database.card(3))
        }

    @Test
    fun `Unarchive from an unprotected Archived collection asks nothing`() {
        for (stash in listOf("10", "99", "NULL")) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10, protecting = CardProtectionMode.Hidden)
                database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = $stash WHERE Id = 2")

                assertFalse(mutations.unarchiveLowersProtection(2))
                mutations.unarchive(2, now = now, ownerVerified = false)
                assertNotEquals(2L, database.card(2).boxId)
            }
        }
    }

    @Test
    fun `Unarchive into a collection as protected as Archived asks nothing`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10, protecting = CardProtectionMode.LockedVisible)
            database.protectArchived(CardProtectionMode.LockedVisible)
            database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")

            assertFalse(mutations.unarchiveLowersProtection(2))
            mutations.unarchive(2, now = now, ownerVerified = false)
            assertEquals(10L, database.card(2).boxId)
        }

    @Test
    fun `A refused change throws from the answer as from the write`() {
        withCopy("long-upgraded.db") { _, mutations ->
            val missing = listOf<() -> Unit>(
                { mutations.moveLowersProtection(999, 0) },
                { mutations.archiveLowersProtection(999) },
                { mutations.unarchiveLowersProtection(999) },
            )
            for (question in missing) {
                val error = assertThrows(CardMutationError.CardNotFound::class.java) { question() }
                assertEquals(CardMutationError.CardNotFound(999), error)
            }
            val box = assertThrows(CardMutationError.BoxNotFound::class.java) {
                mutations.moveLowersProtection(2, 99)
            }
            assertEquals(CardMutationError.BoxNotFound(99), box)
            val system = listOf<() -> Unit>(
                { mutations.archiveLowersProtection(4) },
                { mutations.unarchiveLowersProtection(4) },
            )
            for (question in system) {
                val error = assertThrows(CardMutationError.SystemCard::class.java) { question() }
                assertEquals(CardMutationError.SystemCard(4), error)
            }
        }
        withCopy("long-upgraded.db", archivedFolderId = 0) { database, mutations ->
            database.addBox(10, protecting = CardProtectionMode.Hidden)
            database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")

            assertThrows(CardMutationError.ArchivedFolderUnset::class.java) {
                mutations.archiveLowersProtection(2)
            }
            // With no folder set nothing is archived, so Unarchive writes nothing.
            assertFalse(mutations.unarchiveLowersProtection(2))
        }
    }

    @Test
    fun aRowThatCannotBeDecodedThrowsFromEveryWriteAndQuestion() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10)
            database.execute(
                "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2",
                "UPDATE CardBox SET CardProtectionMode = 7 WHERE Id = 10",
            )
            val before = database.storedRows()
            val throughTheCollection = listOf<() -> Unit>(
                { mutations.update(2, CardDraft(title = "X"), now = now, ownerVerified = true) },
                { mutations.move(2, 0, now = now, ownerVerified = false) },
                { mutations.archive(2, now = now, ownerVerified = false) },
                { mutations.moveLowersProtection(2, 0) },
                { mutations.archiveLowersProtection(2) },
            )
            for (call in throughTheCollection) {
                assertThrows(RecordDecodingError::class.java) { call() }
            }
            assertEquals(before, database.storedRows())

            database.execute("UPDATE PrayerCard SET BoxId = 2, CreatedAt = 'x' WHERE Id = 2")
            val throughTheCard = listOf<() -> Unit>(
                { mutations.update(2, CardDraft(title = "X"), now = now, ownerVerified = true) },
                { mutations.setFavorite(2, true, now = now) },
                { mutations.move(2, 0, now = now, ownerVerified = true) },
                { mutations.unarchive(2, now = now, ownerVerified = true) },
                { mutations.delete(2) },
                { mutations.unarchiveLowersProtection(2) },
            )
            for (call in throughTheCard) {
                assertThrows(RecordDecodingError::class.java) { call() }
            }
            assertEquals(1, database.count("PrayerCard", "Id = 2 AND BoxId = 2 AND CreatedAt = 'x'"))
            assertEquals(2, database.count("PrayerRequest", "Id IN (5, 6)"))
        }

    @Test
    fun aFailedReadThrowsFromEveryQuestion() = withCopy("long-upgraded.db") { database, mutations ->
        database.addBox(10)
        database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2", "DROP TABLE CardBox")
        val questions = listOf<() -> Unit>(
            { mutations.moveLowersProtection(2, 0) },
            { mutations.archiveLowersProtection(2) },
        )

        for (question in questions) {
            assertThrows(RuntimeException::class.java) { question() }
        }
    }

    @Test
    fun insertRowAndDeleteRowsRunInsideACallersWrite() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()
        assertThrows(IllegalStateException::class.java) {
            database.write { connection ->
                CardMutations.insertRow(CardDraft(title = "Rolled back"), now.ticks, connection = connection)
                CardMutations.deleteRows(2, connection)
                error("the caller fails")
            }
        }
        assertEquals(before, database.storedRows())

        // The system card of the fixture has no prayer of its own.
        database.execute("UPDATE PrayerRequest SET PrayerCardId = 4 WHERE Id = 5")
        val (plain, keyed) = database.write { connection ->
            val plain = CardMutations.insertRow(
                CardDraft(title = " ", boxId = 99), now.ticks, connection = connection,
            )
            val keyed = CardMutations.insertRow(
                CardDraft(title = "Keyed"), now.ticks, isSystem = true, systemKey = "key", connection = connection,
            )
            CardMutations.deleteRows(4, connection)
            plain to keyed
        }

        assertEquals(" ", database.card(plain).title)
        assertEquals(99L, database.card(plain).boxId)
        assertEquals(false, database.card(plain).isSystem)
        assertEquals(null, database.card(plain).systemKey)
        assertEquals(true, database.card(keyed).isSystem)
        assertEquals("key", database.card(keyed).systemKey)
        assertEquals(0, database.count("PrayerCard", "Id = 4"))
        assertEquals(0, database.count("PrayerRequest", "Id = 5"))
        assertEquals(0, database.count("PrayerInteraction", "PrayerId = 5"))
    }

    @Test
    fun `A merge moves every prayer to one new card and deletes the originals`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10)
            database.execute("UPDATE PrayerCard SET BoxId = 10, IsFavorite = 0 WHERE Id IN (2, 3)")
            // Two prayers of one title, with every field that a move could drop.
            database.execute(
                "UPDATE PrayerRequest SET Title = 'Same', Details = 'Kept', CanNotify = 1, NotifyHour = 7, " +
                    "NotifyMinute = 30, IsImported = 1 WHERE Id IN (5, 7)",
            )
            database.execute(
                "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
                    "SELECT 0, Id, 5, CreatedAt FROM PrayerTag LIMIT 1",
            )
            val prayers = database.prayers()
            val cards = database.cardIds()
            val tags = database.allTags()
            val links = database.allLinks()
            val history = database.history()

            val id = mutations.merge(listOf(3, 2), "Worship Team", now = now)

            val merged = database.card(id)
            assertEquals("Worship Team", merged.title)
            assertEquals(10L, merged.boxId)
            assertEquals(null, merged.preArchiveBoxId)
            assertEquals(CardProtectionMode.Unprotected, merged.protectionMode)
            assertFalse(merged.isFavorite)
            assertEquals(now.ticks, merged.createdAtTicks)
            assertEquals(cards - setOf(2L, 3L) + id, database.cardIds())
            val expected = prayers.map {
                if (it.prayerCardId == 2L || it.prayerCardId == 3L) {
                    it.copy(prayerCardId = id, updatedAtTicks = now.ticks)
                } else {
                    it
                }
            }
            assertEquals(expected, database.prayers())
            assertEquals(3, database.prayersOn(id).size)
            assertTrue(database.prayersOn(id).any { it.isAnswered })
            assertEquals(2, database.prayersOn(id).count { it.title == "Same" })
            assertEquals(tags, database.allTags())
            assertEquals(links, database.allLinks())
            assertEquals(history, database.history())
        }

    @Test
    fun `Cards with no prayers merge into one with none`() = withCopy("long-upgraded.db") { database, mutations ->
        val first = mutations.addEmptyCard()
        val second = mutations.addEmptyCard()
        val prayers = database.prayers()

        val id = mutations.merge(listOf(first, second), "Both", now = now)

        assertEquals(0, database.count("PrayerCard", "Id IN ($first, $second)"))
        assertEquals(0, database.prayersOn(id).size)
        assertEquals(prayers, database.prayers())
    }

    // Card 3 is a favorite in the fixture and card 2 is not.
    @Test
    fun `A merged card is a favorite if any original was`() {
        val expected = listOf(listOf(2L, 3L) to true, listOf(3L, 2L) to true, listOf(2L) to false)
        for ((cards, isFavorite) in expected) {
            withCopy("long-upgraded.db") { database, mutations ->
                val all = if (cards.size > 1) cards else cards + mutations.addEmptyCard()

                val id = mutations.merge(all, "Merged", now = now)

                assertEquals("$cards", isFavorite, database.card(id).isFavorite)
            }
        }
    }

    @Test
    fun `An archived merge stays archived and unarchives to the first collection a card has`() {
        // The stored collection of the first selected card: none, a deleted one, or a real one.
        for ((stash, destination) in listOf("NULL" to 11L, "99" to 11L, "0" to 11L, "10" to 10L)) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10)
                database.addBox(11)
                database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = $stash WHERE Id = 2")
                database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 11 WHERE Id = 3")

                val id = mutations.merge(listOf(2, 3), "Archived", now = now)

                assertEquals(2L, database.card(id).boxId)
                assertEquals(stash, destination, database.card(id).preArchiveBoxId)
                mutations.unarchive(id, now = now, ownerVerified = false)
                assertEquals(stash, destination, database.card(id).boxId)
            }
        }
    }

    @Test
    fun `A merge refuses the Quick Add card`() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()

        assertThrows(CardMutationError.SystemCard::class.java) { mutations.merge(listOf(2, 4), "X", now = now) }
        assertThrows(CardMutationError.SystemCard::class.java) { mutations.mergePlan(listOf(4, 2)) }

        assertEquals(before, database.storedRows())
    }

    @Test
    fun `A merge of a missing card changes nothing`() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()

        val error = assertThrows(CardMutationError.CardNotFound::class.java) {
            mutations.merge(listOf(2, 3, 999), "X", now = now)
        }

        assertEquals(999L, error.id)
        assertEquals(before, database.storedRows())
    }

    @Test
    fun `A merge needs a name`() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()

        assertThrows(CardMutationError.EmptyTitle::class.java) { mutations.merge(listOf(2, 3), " \n", now = now) }

        assertEquals(before, database.storedRows())
    }

    @Test
    fun `A merge needs two cards`() = withCopy("long-upgraded.db") { database, mutations ->
        val before = database.storedRows()

        for (cards in listOf(emptyList(), listOf(2L), listOf(2L, 2L))) {
            assertThrows(CardMutationError.TooFewCards::class.java) { mutations.merge(cards, "X", now = now) }
        }

        assertEquals(before, database.storedRows())
    }

    // The second card fails to delete, after the prayers have moved and the first card is gone.
    @Test
    fun `A merge that fails part way changes nothing`() = withCopy("long-upgraded.db") { database, mutations ->
        database.execute(
            "CREATE TRIGGER pk_fail BEFORE DELETE ON PrayerCard WHEN OLD.Id = 3 " +
                "BEGIN SELECT RAISE(ABORT, 'fail'); END",
        )
        val before = database.storedRows()

        assertThrows(RuntimeException::class.java) { mutations.merge(listOf(2, 3), "X", now = now) }

        assertEquals(before, database.storedRows())
    }

    @Test
    fun `A merge of cards with no protection of their own follows the collection`() {
        for (mode in CardProtectionMode.entries) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.addBox(10, protecting = mode)
                database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id IN (2, 3)")

                assertEquals(null, mutations.mergePlan(listOf(2, 3)).addedProtection)
                val id = mutations.merge(listOf(2, 3), "Merged", now = now)

                assertEquals(CardProtectionMode.Unprotected, database.card(id).protectionMode)
                assertEquals(mode, database.effectiveMode(id))
            }
        }
    }

    @Test
    fun `A merge takes the strongest protection of its cards`() {
        val cases = listOf(
            Triple(CardProtectionMode.LockedVisible, CardProtectionMode.Unprotected, CardProtectionMode.LockedVisible),
            Triple(CardProtectionMode.Unprotected, CardProtectionMode.Hidden, CardProtectionMode.Hidden),
            Triple(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden, CardProtectionMode.Hidden),
            Triple(CardProtectionMode.Hidden, CardProtectionMode.LockedVisible, CardProtectionMode.Hidden),
        )
        for ((first, second, strongest) in cases) {
            withCopy("long-upgraded.db") { database, mutations ->
                database.execute("UPDATE PrayerCard SET ProtectionMode = ${first.rawValue} WHERE Id = 2")
                database.execute("UPDATE PrayerCard SET ProtectionMode = ${second.rawValue} WHERE Id = 3")
                // The line shows only when a card whose prayers were open joins the protected one.
                val isOpen = CardProtectionMode.Unprotected in listOf(first, second)

                val plan = mutations.mergePlan(listOf(2, 3))
                val id = mutations.merge(listOf(2, 3), "Merged", now = now)

                assertEquals("$first $second", strongest.takeIf { isOpen }, plan.addedProtection)
                assertTrue(plan.isProtected)
                assertEquals("$first $second", strongest, database.card(id).protectionMode)
            }
        }
    }

    @Test
    fun `A card's own Locked in a Hidden collection merges to Hidden`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10, protecting = CardProtectionMode.Hidden)
            database.execute("UPDATE PrayerCard SET BoxId = 10 WHERE Id IN (2, 3)")
            database.execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 3")

            assertEquals(null, mutations.mergePlan(listOf(2, 3)).addedProtection)
            val id = mutations.merge(listOf(2, 3), "Merged", now = now)

            assertEquals(CardProtectionMode.Hidden, database.card(id).protectionMode)
            assertEquals(CardProtectionMode.Hidden, database.effectiveMode(id))
        }

    @Test
    fun `A card with no prayers adds no protection to name`() = withCopy("long-upgraded.db") { database, mutations ->
        database.execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
        val empty = mutations.addEmptyCard()

        val plan = mutations.mergePlan(listOf(2, empty))

        assertEquals(CardProtectionMode.LockedVisible, plan.protectionMode)
        assertEquals(null, plan.addedProtection)
    }

    @Test
    fun `Cards with no protection anywhere make no protected card`() =
        withCopy("long-upgraded.db") { _, mutations ->
            assertFalse(mutations.mergePlan(listOf(2, 3)).isProtected)
        }

    @Test
    fun `An archived merge keeps the protection a card would have after unarchiving`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10)
            database.addBox(11, protecting = CardProtectionMode.Hidden)
            database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")
            database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 11 WHERE Id = 3")

            val plan = mutations.mergePlan(listOf(2, 3))
            val id = mutations.merge(listOf(2, 3), "Merged", now = now)

            assertEquals(CardProtectionMode.Hidden, plan.addedProtection)
            assertTrue(plan.isProtected)
            assertEquals(CardProtectionMode.Hidden, database.card(id).protectionMode)
            assertEquals(CardProtectionMode.Hidden, database.effectiveMode(id))
            mutations.unarchive(id, now = now, ownerVerified = false)
            assertEquals(10L, database.card(id).boxId)
            assertEquals(CardProtectionMode.Hidden, database.effectiveMode(id))
        }

    @Test
    fun `An archived merge that unarchives to the protected collection adds no protection of its own`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.addBox(10)
            database.addBox(11, protecting = CardProtectionMode.Hidden)
            database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")
            database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 11 WHERE Id = 3")

            val plan = mutations.mergePlan(listOf(3, 2))
            val id = mutations.merge(listOf(3, 2), "Merged", now = now)

            assertEquals(null, plan.addedProtection)
            assertEquals(CardProtectionMode.Unprotected, database.card(id).protectionMode)
            mutations.unarchive(id, now = now, ownerVerified = false)
            assertEquals(CardProtectionMode.Hidden, database.effectiveMode(id))
        }

    @Test
    fun `A merge in a protected Archived collection stays protected after unarchiving`() =
        withCopy("long-upgraded.db") { database, mutations ->
            database.protectArchived(CardProtectionMode.LockedVisible)
            database.execute("UPDATE PrayerCard SET BoxId = 2 WHERE Id IN (2, 3)")

            val plan = mutations.mergePlan(listOf(2, 3))
            val id = mutations.merge(listOf(2, 3), "Merged", now = now)

            assertEquals(null, plan.addedProtection)
            assertEquals(CardProtectionMode.LockedVisible, database.card(id).protectionMode)
            mutations.unarchive(id, now = now, ownerVerified = false)
            assertEquals(CardProtectionMode.LockedVisible, database.effectiveMode(id))
        }

    private fun CardMutations.addEmptyCard(): Long = create(CardDraft(title = "Empty"), now = now).id

    private fun PrayerDatabase.prayers() = read { PrayerRequestRecord.fetchAll(it) }.sortedBy { it.id }

    private fun PrayerDatabase.cardIds() = read { PrayerCardRecord.fetchAll(it) }.map { it.id }.sorted()

    private fun PrayerDatabase.history() = read { PrayerInteractionRecord.fetchAll(it) }.sortedBy { it.id }

    private fun PrayerDatabase.effectiveMode(cardId: Long): CardProtectionMode {
        val card = card(cardId)
        return ProtectionPolicy.effectiveMode(card, read { PrayerDatabase.collection(of = card, it) })
    }
}
