package com.multithreadedllc.prayercards.prayerkit.tags

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.allLinks
import com.multithreadedllc.prayercards.prayerkit.allTags
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.lastInsertedRowId
import com.multithreadedllc.prayercards.prayerkit.data.sqliteResultCode
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.withDatabase
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 30, 15)

private const val SQLITE_CONSTRAINT_TRIGGER = 1811

private fun PrayerDatabase.tag(id: Long): PrayerTagRecord? = read { PrayerTagRecord.fetch(it, id) }

private fun PrayerDatabase.link(tagId: Long, prayerId: Long) = execute(
    "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
        "VALUES (0, $tagId, $prayerId, 638712864000000000)",
)

private fun PrayerDatabase.failOn(event: String) =
    execute("CREATE TRIGGER fail BEFORE $event BEGIN SELECT RAISE(ABORT, 'refused'); END")

private fun TagStore.count(id: Long, isSessionUnlocked: Boolean) =
    tags(isSessionUnlocked).single { it.tag.id == id }.prayerCount

class TagStoreTests {
    @Test
    fun listsSystemFirstThenByNameWithCounts() = withDatabase{ database ->
        database.link(tagId = 1, prayerId = 1)
        database.link(tagId = 1, prayerId = 1)

        val summaries = TagStore(database).tags(isSessionUnlocked = true)

        assertEquals(
            listOf("Recently Notified", "Family", "Fixture Tag 1", "Fixture Tag 2", "Urgent", "Work"),
            summaries.map { it.tag.name },
        )
        assertEquals(1, summaries.single { it.tag.id == 1L }.prayerCount)
        assertEquals(0, summaries.single { it.tag.id == 4L }.prayerCount)
    }

    @Test
    fun tagNamesSortWithNumbersInNumberOrderAfterTheSystemTags() = withDatabase{ database ->
        database.execute("DELETE FROM PrayerTag")
        val store = TagStore(database)
        for (name in listOf("Week 10", "Week 2", "Apart")) store.createTag(name, "#505050", now)
        database.execute(
            "INSERT INTO PrayerTag (Name, Color, IsSystem, CreatedAt, UpdatedAt) VALUES ('Zeta', '#505050', 1, 1, 1)",
        )

        assertEquals(listOf("Zeta", "Apart", "Week 2", "Week 10"), store.tags().map { it.tag.name })
    }

    @Test
    fun lockedCountsExcludeHiddenCardPrayers() = withDatabase{ database ->
        database.link(tagId = 1, prayerId = 1)
        database.execute(
            "UPDATE PrayerCard SET ProtectionMode = 2 " +
                "WHERE Id = (SELECT PrayerCardId FROM PrayerRequest WHERE Id = 1)",
        )
        val store = TagStore(database)

        assertEquals(0, store.count(1, isSessionUnlocked = false))
        assertEquals(0, store.tags().single { it.tag.id == 1L }.prayerCount)
        assertEquals(1, store.count(1, isSessionUnlocked = true))
    }

    @Test
    fun `A tag's count matches the active prayers its page lists`() {
        for (isSessionUnlocked in listOf(false, true)) {
            withDatabase{ database ->
                database.write { connection ->
                    connection.execSQL(
                        "INSERT INTO CardBox " +
                            "(Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) " +
                            "VALUES ('Private', 0, 0, 1, 1, 638712864000000000, 638712864000000000)",
                    )
                    val privateBox = lastInsertedRowId(connection)
                    connection.execSQL(
                        "INSERT INTO PrayerCard (Title, BoxId, CreatedAt, UpdatedAt) " +
                            "VALUES ('In a locked collection', $privateBox, 638712864000000000, 638712864000000000)",
                    )
                    connection.execSQL(
                        "UPDATE PrayerRequest SET PrayerCardId = ${lastInsertedRowId(connection)} WHERE Id = 3",
                    )
                    connection.execSQL(
                        "INSERT INTO PrayerCard (Title, BoxId, CreatedAt, UpdatedAt) " +
                            "SELECT 'Put away', Id, 638712864000000000, 638712864000000000 " +
                            "FROM CardBox WHERE SystemKey = 'archived'",
                    )
                    connection.execSQL(
                        "UPDATE PrayerRequest SET PrayerCardId = ${lastInsertedRowId(connection)} WHERE Id = 4",
                    )
                    connection.execSQL("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
                    connection.execSQL("UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 3")
                    connection.execSQL("UPDATE PrayerRequest SET IsAnswered = 1 WHERE Id = 2")
                }
                // Urgent (1) and Recently Notified (6). Prayer 4 is archived, 6 is answered and 999 does not exist.
                val links = listOf(1 to 1, 1 to 1, 1 to 3, 1 to 4, 1 to 999, 3 to 6, 6 to 1, 6 to 2, 6 to 5, 6 to 7)
                for ((tagId, prayerId) in links) database.link(tagId.toLong(), prayerId.toLong())

                val summaries = TagStore(database).tags(isSessionUnlocked)

                val expected = if (isSessionUnlocked) {
                    mapOf(1L to 2, 2L to 0, 3L to 0, 4L to 0, 5L to 0, 6L to 3)
                } else {
                    mapOf(1L to 1, 2L to 0, 3L to 0, 4L to 0, 5L to 0, 6L to 1)
                }
                assertEquals(expected, summaries.associate { it.tag.id to it.prayerCount })
                val prayers = PrayerStore(database)
                for (summary in summaries) {
                    val listed = prayers.prayers(
                        segment = PrayerSegment.Active,
                        tagIds = setOf(summary.tag.id),
                        isSessionUnlocked = isSessionUnlocked,
                        includesArchived = false,
                    )
                    assertEquals(summary.tag.name, listed.size, summary.prayerCount)
                }
            }
        }
    }

    @Test
    fun aPrayerOnAnArchivedCardCountsAgainOnceTheCardIsUnarchived() = withDatabase{ database ->
        database.link(tagId = 1, prayerId = 1)
        val cardId = "(SELECT PrayerCardId FROM PrayerRequest WHERE Id = 1)"
        database.execute(
            "UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = $cardId",
        )
        val store = TagStore(database)
        assertEquals(0, store.count(1, isSessionUnlocked = true))

        database.execute("UPDATE PrayerCard SET BoxId = 0 WHERE Id = $cardId")

        assertEquals(1, store.count(1, isSessionUnlocked = true))
    }

    @Test
    fun `A failed read of the tags throws`() {
        for (isSessionUnlocked in listOf(false, true)) {
            for (table in listOf("PrayerRequest", "PrayerTag")) {
                withDatabase{ database ->
                    database.execute("DROP TABLE $table")

                    assertThrows(table, RuntimeException::class.java) {
                        TagStore(database).tags(isSessionUnlocked)
                    }
                }
            }
            withDatabase{ database ->
                database.execute("UPDATE PrayerRequest SET CreatedAt = 'abc' WHERE Id = 1")

                assertThrows(RecordDecodingError::class.java) { TagStore(database).tags(isSessionUnlocked) }
            }
        }
    }

    @Test
    fun emptyTableListsEmpty() = withDatabase{ database ->
        database.execute("DELETE FROM PrayerTag")

        assertEquals(emptyList<TagSummary>(), TagStore(database).tags(isSessionUnlocked = true))
    }

    @Test
    fun createStoresTag() = withDatabase("fresh-install.db") { database ->
        val store = TagStore(database)

        val created = store.createTag("Hope", "#112233", now)
        val asGiven = store.createTag("  hope ", "#aAbBcC", now)

        assertEquals(PrayerTagRecord(created.id, "Hope", "#112233", false, now.ticks, now.ticks), created)
        assertEquals(created, database.tag(created.id))
        assertEquals(PrayerTagRecord(asGiven.id, "  hope ", "#aAbBcC", false, now.ticks, now.ticks), asGiven)
        assertEquals(asGiven, database.tag(asGiven.id))
    }

    @Test
    fun renameAndRecolorUpdateFields() = withDatabase{ database ->
        val store = TagStore(database)
        val before = database.tag(2)!!

        store.renameTag(2, "Kin", now)
        assertEquals(before.copy(name = "Kin", updatedAtTicks = now.ticks), database.tag(2))

        store.recolorTag(2, "#ABCDEF", now.plusDays(1))
        assertEquals(
            before.copy(name = "Kin", color = "#ABCDEF", updatedAtTicks = now.plusDays(1).ticks),
            database.tag(2),
        )
    }

    @Test
    fun duplicateNameOnCreateThrows() = withDatabase{ database ->
        val before = database.allTags()

        assertThrows(TagError.DuplicateName::class.java) { TagStore(database).createTag("Work", "#000000", now) }

        assertEquals(before, database.allTags())
    }

    @Test
    fun duplicateNameOnRenameThrows() = withDatabase{ database ->
        val before = database.allTags()

        assertThrows(TagError.DuplicateName::class.java) { TagStore(database).renameTag(2, "Work", now) }

        assertEquals(before, database.allTags())
    }

    @Test
    fun aNameThatDiffersOnlyInCaseSaves() = withDatabase{ database ->
        val store = TagStore(database)

        val created = store.createTag("WORK", "#000000", now)
        store.renameTag(2, "work", now)

        assertEquals("WORK", database.tag(created.id)?.name)
        assertEquals("work", database.tag(2)?.name)
    }

    @Test
    fun anyOtherDatabaseFailureIsRethrownUnchanged() = withDatabase{ database ->
        val store = TagStore(database)
        val before = database.allTags()

        database.failOn("INSERT ON PrayerTag")
        val onCreate = assertThrows(RuntimeException::class.java) { store.createTag("Hope", "#000000", now) }
        database.execute("DROP TRIGGER fail")
        database.failOn("UPDATE ON PrayerTag")
        val onRename = assertThrows(RuntimeException::class.java) { store.renameTag(2, "Kin", now) }

        assertEquals(SQLITE_CONSTRAINT_TRIGGER, sqliteResultCode(onCreate))
        assertEquals(SQLITE_CONSTRAINT_TRIGGER, sqliteResultCode(onRename))
        assertEquals(before, database.allTags())
    }

    @Test
    fun systemTagRenameAndDeleteThrow() = withDatabase{ database ->
        val before = database.allTags()
        val links = database.allLinks()
        val store = TagStore(database)

        assertThrows(TagError.SystemTag::class.java) { store.renameTag(6, "Other", now) }
        assertThrows(TagError.SystemTag::class.java) { store.deleteTag(6) }

        assertEquals(before, database.allTags())
        assertEquals(links, database.allLinks())
    }

    @Test
    fun systemTagRecolorAllowed() = withDatabase{ database ->
        TagStore(database).recolorTag(6, "#010203", now)

        assertEquals("#010203", database.tag(6)?.color)
        assertEquals(now.ticks, database.tag(6)?.updatedAtTicks)
    }

    @Test
    fun deleteRemovesTagAndAssignments() = withDatabase{ database ->
        database.link(tagId = 4, prayerId = 1)
        val otherLinks = database.allLinks().filter { it.prayerTagId != 4L }

        TagStore(database).deleteTag(4)

        assertNull(database.tag(4))
        assertEquals(otherLinks, database.allLinks())
    }

    @Test
    fun aDeleteThatFailsPartwayKeepsTheTagAndItsAssignments() = withDatabase{ database ->
        database.link(tagId = 4, prayerId = 1)
        val tags = database.allTags()
        val links = database.allLinks()
        database.failOn("DELETE ON PrayerTag")

        assertThrows(RuntimeException::class.java) { TagStore(database).deleteTag(4) }

        assertEquals(tags, database.allTags())
        assertEquals(links, database.allLinks())
    }

    @Test
    fun anIdThatNoTagHasChangesNothing() = withDatabase{ database ->
        database.link(tagId = 999, prayerId = 1)
        val tags = database.allTags()
        val links = database.allLinks()
        val store = TagStore(database)

        store.renameTag(999, "Work", now)
        store.recolorTag(999, "#000000", now)
        store.deleteTag(999)

        assertEquals(tags, database.allTags())
        assertEquals(links, database.allLinks())
    }

    @Test
    fun recentlyNotifiedTagIdMatchesTheNameInAnyCase() = withDatabase{ database ->
        val store = TagStore(database)
        assertEquals(6L, store.recentlyNotifiedTagId())

        database.execute("UPDATE PrayerTag SET Name = 'recently NOTIFIED' WHERE Id = 6")
        assertEquals(6L, store.recentlyNotifiedTagId())

        database.execute("DELETE FROM PrayerTag WHERE Id = 6")
        assertNull(store.recentlyNotifiedTagId())
    }

    // The uppercase name sorts first in the case-sensitive index on the name.
    @Test
    fun theSystemTagIsTakenBeforeAPersonsTagThatDiffersOnlyInCase() = withDatabase{ database ->
        val store = TagStore(database)
        val own = store.createTag("RECENTLY NOTIFIED", "#000000", now)
        database.link(tagId = own.id, prayerId = 1)
        database.link(tagId = 6, prayerId = 1)
        val kept = database.allLinks().filterNot { it.prayerRequestId == 1L && it.prayerTagId == 6L }

        assertEquals(6L, store.recentlyNotifiedTagId())
        database.write { TagStore.removeRecentlyNotified(1, it) }

        assertEquals(kept, database.allLinks())
    }

    @Test
    fun removeRecentlyNotifiedDeletesOnlyThatPrayersLinkToThatTag() = withDatabase{ database ->
        database.link(tagId = 6, prayerId = 1)
        database.link(tagId = 6, prayerId = 2)
        database.link(tagId = 1, prayerId = 1)
        val kept = database.allLinks().filterNot { it.prayerRequestId == 1L && it.prayerTagId == 6L }

        database.write { TagStore.removeRecentlyNotified(1, it) }

        assertEquals(kept, database.allLinks())
    }

    @Test
    fun removeRecentlyNotifiedDoesNothingWithoutTheTag() = withDatabase{ database ->
        database.link(tagId = 6, prayerId = 1)
        database.execute("DELETE FROM PrayerTag WHERE Id = 6")
        val links = database.allLinks()

        database.write { TagStore.removeRecentlyNotified(1, it) }

        assertEquals(links, database.allLinks())
    }

    @Test
    fun seedAddsSystemTagOnceWhenAbsent() = withDatabase("fresh-install.db") { database ->
        database.execute("DELETE FROM PrayerTag")
        val store = TagStore(database)

        store.seedSystemTags(now)
        store.seedSystemTags(now.plusDays(1))

        val tag = database.allTags().single()
        assertEquals(
            PrayerTagRecord(tag.id, TagStore.recentlyNotifiedName, "#505050", true, now.ticks, now.ticks),
            tag,
        )
    }

    @Test
    fun seedAddsNoTagWhenOneHasTheNameInAnyCase() = withDatabase("fresh-install.db") { database ->
        database.execute("UPDATE PrayerTag SET Name = 'RECENTLY notified', IsSystem = 0")
        val before = database.allTags()

        TagStore(database).seedSystemTags(now)

        assertEquals(before, database.allTags())
    }
}
