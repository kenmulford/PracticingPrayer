package com.multithreadedllc.prayercards.prayerkit.cards

import com.multithreadedllc.prayercards.prayerkit.card
import com.multithreadedllc.prayercards.prayerkit.count
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.storedRows
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.sqliteResultCode
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 0)
private val later: LocalDateTime = now.plusDays(1)

private const val SQLITE_CONSTRAINT_TRIGGER = 1811

private const val FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"
private const val FLAG = "\uD83C\uDDFA\uD83C\uDDF8"
private const val NO_BREAK_SPACE = "\u00A0"

private val protectedModes = listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)

private fun withCopy(file: String = "fresh-install.db", body: (PrayerDatabase, CollectionStore) -> Unit) =
    withContractCopy(file) { copy ->
        PrayerDatabase(copy.path).use { database -> body(database, CollectionStore(database)) }
    }

private fun PrayerDatabase.box(id: Long): CardBoxRecord? = read { CardBoxRecord.fetch(it, id) }

/** A tag link and an interaction for one prayer, as the app writes them. */
private fun PrayerDatabase.addHistory(prayerId: Long) {
    val ticks = now.ticks
    execute(
        "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
            "VALUES (0, 1, $prayerId, $ticks)",
        "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt) " +
            "VALUES ($prayerId, 'Prayed', $ticks, $ticks, $ticks)",
    )
}

private fun CollectionStore.protect(
    id: Long,
    mode: CardProtectionMode,
    protectAllCards: Boolean = true,
    ownerVerified: Boolean = false,
) = setProtection(id, protectAllCards, mode, now, ownerVerified)

private fun hiddenCollection(database: PrayerDatabase, store: CollectionStore, name: String): CardBoxRecord {
    val id = store.create(name, now).id
    store.protect(id, CardProtectionMode.Hidden)
    return requireNotNull(database.box(id))
}

private fun CollectionStore.names() = collections().map { it.name }

private fun assertEmptyName(save: () -> Unit) {
    assertThrows(CollectionError.EmptyName::class.java) { save() }
}

private fun assertDuplicateName(save: () -> Unit) {
    assertThrows(CollectionError.DuplicateName::class.java) { save() }
}

private fun assertNeedsOwner(change: () -> Unit) {
    assertThrows(ProtectionError.OwnerVerificationRequired::class.java) { change() }
}

private fun assertAbortedWrite(write: () -> Unit) {
    val error = assertThrows(RuntimeException::class.java) { write() }
    assertEquals(SQLITE_CONSTRAINT_TRIGGER, sqliteResultCode(error))
}

class CollectionStoreTests {
    @Test
    fun createPersistsTrimmedNameWithProtectAllOff() = withCopy { database, store ->
        val created = store.create("$NO_BREAK_SPACE  Family \n", now)

        assertEquals(
            CardBoxRecord(
                id = created.id,
                name = "Family",
                isSystem = false,
                systemKey = null,
                sortOrder = 0,
                protectAllCards = false,
                cardProtectionMode = CardProtectionMode.Unprotected,
                createdAtTicks = now.ticks,
                updatedAtTicks = now.ticks,
            ),
            created,
        )
        assertEquals(created, database.box(created.id))
        assertEquals(3, database.count("CardBox"))
        val stored = "IsSystem = 0 AND SystemKey IS NULL AND SortOrder = 0 AND ProtectAllCards = 0 " +
            "AND CardProtectionMode = 0"
        assertEquals(1, database.count("CardBox", "Id = ${created.id} AND $stored"))
    }

    @Test
    fun listOnFreshInstallIsSystemThenArchived() = withCopy { _, store ->
        assertEquals(listOf("System", "Archived"), store.names())
    }

    @Test
    fun listOrdersBySortOrderThenName() = withCopy { _, store ->
        store.create("Zeta", now)
        store.create("alpha", now)

        assertEquals(listOf("alpha", "Zeta", "System", "Archived"), store.names())
    }

    @Test
    fun listHoldsHiddenAndLockedCollectionsAndOrdersEqualNamesById() = withCopy { database, store ->
        val first = store.create("beta", now)
        val second = store.create("Beta", now)
        store.protect(first.id, CardProtectionMode.Hidden)
        store.protect(second.id, CardProtectionMode.LockedVisible)
        hiddenCollection(database, store, "Alpha")

        assertEquals(listOf("Alpha", "beta", "Beta", "System", "Archived"), store.names())
    }

    @Test
    fun anEmptiedCardBoxTableListsNothing() = withCopy { database, store ->
        database.execute("DELETE FROM CardBox")

        assertEquals(emptyList<CardBoxRecord>(), store.collections())
    }

    @Test
    fun aFailedReadOrARowThatCannotBeDecodedThrows() {
        withCopy { database, store ->
            database.execute("UPDATE CardBox SET CreatedAt = 'abc' WHERE Id = 2")

            assertThrows(RecordDecodingError::class.java) { store.collections() }
        }
        withCopy { database, store ->
            database.execute("DROP TABLE CardBox")

            assertThrows(RuntimeException::class.java) { store.collections() }
        }
    }

    @Test
    fun renameBumpsUpdatedAt() = withCopy { database, store ->
        val created = store.create("Home", now)

        store.rename(created.id, "  Work ", later)

        assertEquals(created.copy(name = "Work", updatedAtTicks = later.ticks), database.box(created.id))
    }

    @Test
    fun renameAndSetProtectionKeepTheNullsOfTheOtherColumns() = withCopy { database, store ->
        val id = store.create("Home", now).id
        database.execute("UPDATE CardBox SET IsSystem = NULL, SortOrder = NULL, ProtectAllCards = NULL WHERE Id = $id")
        val nulls = "Id = $id AND IsSystem IS NULL AND SortOrder IS NULL"

        store.rename(id, "Work", later)

        assertEquals(1, database.count("CardBox", "$nulls AND ProtectAllCards IS NULL"))

        store.protect(id, CardProtectionMode.LockedVisible)

        assertEquals(1, database.count("CardBox", nulls))
    }

    @Test
    fun emptyWhitespaceOrOverlongNameThrowsAndWritesNothing() = withCopy { database, store ->
        val home = store.create("Home", now)
        val before = database.storedRows()

        for (name in listOf("", "   ", "$NO_BREAK_SPACE\t\n", "a".repeat(51))) {
            assertEmptyName { store.create(name, later) }
            assertEmptyName { store.rename(home.id, name, later) }
        }

        assertEquals(before, database.storedRows())
        assertEquals("a".repeat(50), store.create("  " + "a".repeat(50) + "  ", now).name)
    }

    @Test
    fun emojiCountAsOneCharacterEach() {
        for (emoji in listOf(FAMILY, FLAG)) {
            withCopy { database, store ->
                val home = store.create("Home", now)
                val before = database.storedRows()

                assertEmptyName { store.create(emoji.repeat(51), later) }
                assertEmptyName { store.rename(home.id, emoji.repeat(51), later) }
                assertEquals(before, database.storedRows())

                store.rename(home.id, emoji.repeat(50), later)
                assertEquals(emoji.repeat(50), database.box(home.id)?.name)
            }
        }
    }

    @Test
    fun duplicateNameThrowsAndWritesNothing() = withCopy { database, store ->
        assertDuplicateName { store.create("System", now) }
        assertEquals(2, database.count("CardBox"))
        val first = store.create("First", now)
        val second = store.create("Second", now)

        assertDuplicateName { store.rename(second.id, "First", later) }

        assertEquals(first, database.box(first.id))
        assertEquals(second, database.box(second.id))
        assertEquals(4, database.count("CardBox"))
    }

    @Test
    fun `Create while locked renames only the Hidden collection`() = withCopy("long-upgraded.db") { database, store ->
        val hidden = hiddenCollection(database, store, "Family")
        database.execute(
            "UPDATE CardBox SET SortOrder = 7 WHERE Id = ${hidden.id}",
            "UPDATE PrayerCard SET BoxId = ${hidden.id} WHERE Id IN (2, 3)",
        )
        val cards = listOf(database.card(2), database.card(3))
        val expected = requireNotNull(database.box(hidden.id)).copy(name = "Family 2", updatedAtTicks = later.ticks)

        val created = store.create("  Family ", later)

        assertEquals("Family", created.name)
        assertEquals(expected, database.box(hidden.id))
        assertEquals(cards, listOf(database.card(2), database.card(3)))
    }

    @Test
    fun `Rename while locked renames the Hidden collection`() = withCopy { database, store ->
        val hidden = hiddenCollection(database, store, "Family")
        val home = store.create("Home", now)

        store.rename(home.id, "Family", later)

        assertEquals("Family", database.box(home.id)?.name)
        assertEquals("Family 2", database.box(hidden.id)?.name)
    }

    @Test
    fun `Taken numbers are skipped`() = withCopy { database, store ->
        val hidden = hiddenCollection(database, store, "Family")
        store.create("Family 2", now)
        store.create("Family 3", now)

        store.create("Family", later)

        assertEquals("Family 4", database.box(hidden.id)?.name)
    }

    @Test
    fun `The name of the collection being renamed counts as taken`() = withCopy { database, store ->
        val hidden = hiddenCollection(database, store, "Family")
        val renamed = store.create("Family 2", now)

        store.rename(renamed.id, "Family", later)

        assertEquals("Family", database.box(renamed.id)?.name)
        assertEquals("Family 3", database.box(hidden.id)?.name)
    }

    @Test
    fun `A long Hidden name is shortened to the limit`() {
        val cases = listOf(
            "a".repeat(50) to "a".repeat(48) + " 2",
            "a".repeat(47) + " bb" to "a".repeat(47) + " 2",
            "a".repeat(47) + NO_BREAK_SPACE + "bb" to "a".repeat(47) + " 2",
            FAMILY.repeat(50) to FAMILY.repeat(48) + " 2",
            "a".repeat(47) + FAMILY + "bb" to "a".repeat(47) + FAMILY + " 2",
        )
        for ((name, expected) in cases) {
            withCopy { database, store ->
                val hidden = hiddenCollection(database, store, name)

                store.create(name, later)

                assertEquals(expected, database.box(hidden.id)?.name)
            }
        }
    }

    @Test
    fun `The name of a collection that shows still throws while locked`() = withCopy { database, store ->
        val locked = store.create("Locked", now)
        store.protect(locked.id, CardProtectionMode.LockedVisible)
        store.create("Open", now)
        database.execute(
            "UPDATE CardBox SET CardProtectionMode = 2 WHERE Name = 'Open'",
            "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 2 WHERE IsSystem = 1",
        )
        val other = store.create("Other", now)
        val before = store.collections()

        for (name in listOf("Locked", "Open", "System", "Archived")) {
            assertDuplicateName { store.create(name, later) }
            assertDuplicateName { store.rename(other.id, name, later) }
            assertDuplicateName { store.create(name, later, isSessionUnlocked = true) }
            assertDuplicateName { store.rename(other.id, name, later, isSessionUnlocked = true) }
        }
        assertEquals(before, store.collections())
    }

    @Test
    fun `A Hidden name still throws while unlocked`() = withCopy { database, store ->
        hiddenCollection(database, store, "Family")
        val home = store.create("Home", now)
        val before = store.collections()

        assertDuplicateName { store.create("Family", later, isSessionUnlocked = true) }
        assertDuplicateName { store.rename(home.id, "Family", later, isSessionUnlocked = true) }

        assertEquals(before, store.collections())
    }

    @Test
    fun `A name differing only in case leaves the Hidden collection`() = withCopy { database, store ->
        val hidden = hiddenCollection(database, store, "Family")

        val created = store.create("family", later)

        assertEquals("family", created.name)
        assertEquals(hidden, database.box(hidden.id))
    }

    @Test
    fun `A failed write rolls back the Hidden rename`() = withCopy { database, store ->
        val hidden = hiddenCollection(database, store, "Family")
        val home = store.create("Home", now)
        database.execute(
            "CREATE TRIGGER abort_insert BEFORE INSERT ON CardBox BEGIN SELECT RAISE(ABORT, 'aborted'); END",
            "CREATE TRIGGER abort_update BEFORE UPDATE ON CardBox WHEN OLD.Id = ${home.id} " +
                "BEGIN SELECT RAISE(ABORT, 'aborted'); END",
        )
        val before = store.collections()

        assertAbortedWrite { store.create("Family", later) }
        assertAbortedWrite { store.rename(home.id, "Family", later) }

        assertEquals(before, store.collections())
        assertEquals(hidden, database.box(hidden.id))
    }

    @Test
    fun `A rejected save leaves the Hidden collection`() = withCopy { database, store ->
        val hidden = hiddenCollection(database, store, "Family")
        val before = store.collections()

        for (name in listOf("", "   ", "a".repeat(51))) {
            assertEmptyName { store.create(name, later) }
            assertEmptyName { store.rename(hidden.id, name, later) }
        }
        store.rename(999, "Family", later)
        store.rename(1, "Family", later)

        assertEquals(before, store.collections())
    }

    @Test
    fun aHiddenCollectionRenamedToItsOwnNameKeepsIt() = withCopy { database, store ->
        val hidden = hiddenCollection(database, store, "Family")

        store.rename(hidden.id, " Family ", later)

        assertEquals(hidden.copy(updatedAtTicks = later.ticks), database.box(hidden.id))
        assertEquals(3, database.count("CardBox"))
    }

    @Test
    fun protectAllCascadesToUnprotectedCardsOnly() = withCopy("long-upgraded.db") { database, store ->
        val created = store.create("Locked", now)
        database.execute(
            "UPDATE PrayerCard SET BoxId = ${created.id} WHERE Id IN (2, 3)",
            "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 3",
        )

        store.setProtection(created.id, true, CardProtectionMode.Hidden, later, ownerVerified = false)

        val updated = database.box(created.id)
        assertEquals(
            created.copy(
                protectAllCards = true,
                cardProtectionMode = CardProtectionMode.Hidden,
                updatedAtTicks = later.ticks,
            ),
            updated,
        )
        assertEquals(CardProtectionMode.Hidden, ProtectionPolicy.effectiveMode(database.card(2), updated))
        assertEquals(CardProtectionMode.LockedVisible, ProtectionPolicy.effectiveMode(database.card(3), updated))
    }

    @Test
    fun protectAllOffResolvesToNoneWithoutRewritingCards() = withCopy("long-upgraded.db") { database, store ->
        val created = store.create("Locked", now)
        database.execute("UPDATE PrayerCard SET BoxId = ${created.id} WHERE Id IN (2, 3)")
        val before = database.card(2)

        store.protect(created.id, CardProtectionMode.Hidden)
        store.protect(created.id, CardProtectionMode.Hidden, protectAllCards = false, ownerVerified = true)

        val updated = requireNotNull(database.box(created.id))
        assertEquals(false, updated.protectAllCards)
        assertEquals(CardProtectionMode.Hidden, updated.cardProtectionMode)
        assertEquals(CardProtectionMode.Unprotected, ProtectionPolicy.effectiveMode(database.card(2), updated))
        assertEquals(before, database.card(2))
    }

    @Test
    fun loweringProtectionAndDeletingProtectedNeedOwnerVerification() =
        withCopy("long-upgraded.db") { database, store ->
            val created = store.create("Locked", now)
            store.protect(created.id, CardProtectionMode.Hidden)
            val before = database.storedRows()

            assertNeedsOwner { store.protect(created.id, CardProtectionMode.Hidden, protectAllCards = false) }
            assertNeedsOwner { store.protect(created.id, CardProtectionMode.LockedVisible) }
            assertNeedsOwner {
                store.delete(created.id, CollectionDeleteOption.UnassignCards, ownerVerified = false)
            }
            assertEquals(before, database.storedRows())

            store.protect(created.id, CardProtectionMode.Hidden)
            store.delete(created.id, CollectionDeleteOption.UnassignCards, ownerVerified = true)
            assertNull(database.box(created.id))
        }

    @Test
    fun everyProtectedModeNeedsTheOwnerToBeLoweredOrDeleted() {
        for (mode in protectedModes) {
            withCopy("long-upgraded.db") { database, store ->
                val id = store.create("Private", now).id
                database.execute("UPDATE PrayerCard SET BoxId = $id WHERE Id IN (2, 3)")
                store.protect(id, CardProtectionMode.Unprotected)
                store.protect(id, mode)
                store.protect(id, mode)
                val before = database.storedRows()

                assertNeedsOwner { store.protect(id, CardProtectionMode.Unprotected) }
                assertNeedsOwner { store.protect(id, mode, protectAllCards = false) }
                for (option in CollectionDeleteOption.entries) {
                    assertNeedsOwner { store.delete(id, option, ownerVerified = false) }
                }
                assertEquals(before, database.storedRows())

                store.delete(id, CollectionDeleteOption.DeleteAll, ownerVerified = true)
                assertNull(database.box(id))
                assertEquals(0, database.count("PrayerCard", "Id IN (2, 3)"))
            }
        }
    }

    @Test
    fun `Delete All refuses a collection with a protected card while locked`() {
        for (mode in protectedModes) {
            for (archived in listOf(false, true)) {
                withCopy("long-upgraded.db") { database, store ->
                    val id = store.create("Temp", now).id
                    database.execute(
                        "UPDATE PrayerCard SET BoxId = $id WHERE Id IN (2, 3)",
                        "UPDATE PrayerCard SET ProtectionMode = ${mode.rawValue} WHERE Id = 3",
                    )
                    // An archived card sits in the Archived collection, which keeps where it came from.
                    if (archived) database.execute("UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = $id WHERE Id = 3")
                    val before = database.storedRows()

                    assertNeedsOwner { store.delete(id, CollectionDeleteOption.DeleteAll, ownerVerified = false) }

                    assertEquals(before, database.storedRows())
                }
            }
        }
    }

    @Test
    fun `Delete All takes a protected card once the session is unlocked or the owner verified`() {
        for ((ownerVerified, isSessionUnlocked) in listOf(false to true, true to false)) {
            withCopy("long-upgraded.db") { database, store ->
                val id = store.create("Temp", now).id
                database.execute(
                    "UPDATE PrayerCard SET BoxId = $id WHERE Id IN (2, 3)",
                    "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 3",
                )

                store.delete(id, CollectionDeleteOption.DeleteAll, ownerVerified, isSessionUnlocked)

                assertNull(database.box(id))
                assertEquals(0, database.count("PrayerCard", "Id IN (2, 3)"))
            }
        }
    }

    @Test
    fun `Unassign Cards keeps a protected card with no owner check`() = withCopy("long-upgraded.db") { database, store ->
        val id = store.create("Temp", now).id
        database.execute("UPDATE PrayerCard SET BoxId = $id, ProtectionMode = 2 WHERE Id = 3")

        store.delete(id, CollectionDeleteOption.UnassignCards, ownerVerified = false)

        assertNull(database.box(id))
        assertEquals(0L, database.card(3).boxId)
        assertEquals(CardProtectionMode.Hidden, database.card(3).protectionMode)
    }

    @Test
    fun `A card archived from elsewhere or moved out of Archived does not hold up Delete All`() =
        withCopy("long-upgraded.db") { database, store ->
            val id = store.create("Temp", now).id
            database.execute(
                "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 999, ProtectionMode = 2 WHERE Id = 2",
                // Move To leaves the old collection behind on a card that was archived from it.
                "UPDATE PrayerCard SET BoxId = 0, PreArchiveBoxId = $id, ProtectionMode = 2 WHERE Id = 3",
            )

            store.delete(id, CollectionDeleteOption.DeleteAll, ownerVerified = false)

            assertNull(database.box(id))
            assertEquals(4, database.count("PrayerCard"))
        }

    @Test
    fun `A session unlock does not delete a protected collection`() = withCopy { database, store ->
        val id = hiddenCollection(database, store, "Private").id

        assertNeedsOwner {
            store.delete(id, CollectionDeleteOption.DeleteAll, ownerVerified = false, isSessionUnlocked = true)
        }
    }

    @Test
    fun aModeThatProtectAllCardsDoesNotApplyNeedsNoOwner() {
        for (option in CollectionDeleteOption.entries) {
            withCopy { database, store ->
                val id = store.create("Off", now).id

                store.protect(id, CardProtectionMode.Hidden, protectAllCards = false)
                assertEquals(CardProtectionMode.Hidden, database.box(id)?.cardProtectionMode)
                store.protect(id, CardProtectionMode.LockedVisible, protectAllCards = false)
                store.protect(id, CardProtectionMode.Hidden, protectAllCards = false)
                store.delete(id, option, ownerVerified = false)

                assertNull(database.box(id))
            }
        }
    }

    @Test
    fun deleteUnassignKeepsCardsPrayersInteractions() = withCopy("long-upgraded.db") { database, store ->
        val created = store.create("Temp", now)
        database.addHistory(prayerId = 5)
        database.execute("UPDATE PrayerCard SET BoxId = ${created.id} WHERE Id IN (2, 3)")
        val links = database.count("PrayerCardTag")

        store.delete(created.id, CollectionDeleteOption.UnassignCards, ownerVerified = false)

        assertEquals(0L, database.card(2).boxId)
        assertEquals(0L, database.card(3).boxId)
        assertEquals(4, database.count("PrayerCard"))
        assertEquals(7, database.count("PrayerRequest"))
        assertEquals(4, database.count("PrayerInteraction"))
        assertEquals(links, database.count("PrayerCardTag"))
        assertNull(database.box(created.id))
    }

    @Test
    fun deleteAllRemovesCardsAndPrayers() = withCopy("long-upgraded.db") { database, store ->
        val created = store.create("Temp", now)
        database.addHistory(prayerId = 1)
        database.addHistory(prayerId = 5)
        database.execute("UPDATE PrayerCard SET BoxId = ${created.id} WHERE Id IN (2, 3)")

        store.delete(created.id, CollectionDeleteOption.DeleteAll, ownerVerified = false)

        assertEquals(2, database.count("PrayerCard"))
        assertEquals(4, database.count("PrayerRequest"))
        assertEquals(1, database.count("PrayerInteraction"))
        assertEquals(1, database.count("PrayerInteraction", "PrayerId = 1"))
        assertEquals(0, database.count("PrayerCardTag", "PrayerRequestId = 5"))
        assertEquals(1, database.count("PrayerCardTag", "PrayerRequestId = 1"))
        assertNull(database.box(created.id))
    }

    @Test
    fun deleteEmptyCollectionUnderEitherOption() = withCopy { database, store ->
        val before = database.storedRows()
        val one = store.create("One", now)
        val two = store.create("Two", now)

        store.delete(one.id, CollectionDeleteOption.UnassignCards, ownerVerified = false)
        store.delete(two.id, CollectionDeleteOption.DeleteAll, ownerVerified = false)

        assertEquals(before, database.storedRows())
    }

    @Test
    fun aDeleteThatFailsPartwayChangesNoRow() {
        for (option in CollectionDeleteOption.entries) {
            withCopy("long-upgraded.db") { database, store ->
                val id = store.create("Temp", now).id
                database.addHistory(prayerId = 5)
                database.execute(
                    "UPDATE PrayerCard SET BoxId = $id WHERE Id IN (2, 3)",
                    "CREATE TRIGGER abort_delete BEFORE DELETE ON CardBox BEGIN SELECT RAISE(ABORT, 'aborted'); END",
                )
                val before = database.storedRows()

                assertAbortedWrite { store.delete(id, option, ownerVerified = false) }

                assertEquals(before, database.storedRows())
            }
        }
    }

    @Test
    fun systemAndArchivedAreImmutable() = withCopy { database, store ->
        val before = database.storedRows()

        for (id in listOf(1L, 2L)) {
            store.rename(id, "Renamed", later)
            store.setProtection(id, true, CardProtectionMode.Hidden, later, ownerVerified = false)
            for (option in CollectionDeleteOption.entries) store.delete(id, option, ownerVerified = false)
        }

        assertEquals(before, database.storedRows())
    }

    @Test
    fun missingIdIsNoOp() = withCopy { database, store ->
        val before = database.storedRows()

        store.delete(999, CollectionDeleteOption.DeleteAll, ownerVerified = false)
        store.rename(999, "Nope", later)
        store.setProtection(999, true, CardProtectionMode.Hidden, later, ownerVerified = false)

        assertEquals(before, database.storedRows())
    }
}
