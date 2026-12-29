package com.multithreadedllc.prayercards.prayerkit.prayers

import com.multithreadedllc.prayercards.prayerkit.allLinks
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.withDatabase
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 0)

private class Face(val prayers: List<Long>, val recent: Long, val other: Long)

/** Three new prayers: the first two carry Recently Notified and another tag, the third only the other tag. */
private fun addFace(database: PrayerDatabase): Face {
    val tags = TagStore(database)
    tags.seedSystemTags(now)
    val recent = checkNotNull(tags.recentlyNotifiedTagId())
    val other = tags.createTag("Recorder Fixture", "#123456", now).id
    val store = PrayerStore(database)
    val prayers = listOf(listOf(recent, other), listOf(recent, other), listOf(other)).map {
        store.create(PrayerDraft(prayerCardId = 2, title = "Face", tagIds = it), now)
    }
    return Face(prayers, recent, other)
}

private fun PrayerDatabase.interactions() = read { PrayerInteractionRecord.fetchAll(it) }.sortedBy { it.id }

private fun PrayerDatabase.taggedPrayers(tag: Long): Set<Long> =
    allLinks().filter { it.prayerTagId == tag }.mapNotNull { it.prayerRequestId }.toSet()

class PrayerInteractionRecorderTests {
    @Test
    fun `A face records each prayer once and clears only its Recently Notified tags`() = withDatabase{ database ->
        val face = addFace(database)
        val outside = PrayerStore(database)
            .create(PrayerDraft(prayerCardId = 2, title = "Outside", tagIds = listOf(face.recent)), now)
        val kept = database.allLinks().filterNot { it.prayerRequestId in face.prayers && it.prayerTagId == face.recent }

        PrayerInteractionRecorder(database).recordPrayed(face.prayers, now)

        assertEquals(listOf(1, 1, 1), face.prayers.map { database.interactionCount(it) })
        assertEquals(setOf(outside), database.taggedPrayers(face.recent))
        assertTrue(database.taggedPrayers(face.other).containsAll(face.prayers))
        assertEquals(kept, database.allLinks())
    }

    @Test
    fun `A write that fails part way through a face leaves no prayed entry and every tag`() = withDatabase{ database ->
        val face = addFace(database)
        val links = database.allLinks()
        database.execute(
            "CREATE TEMP TRIGGER force_fail BEFORE INSERT ON PrayerInteraction " +
                "WHEN NEW.PrayerId = ${face.prayers[1]} BEGIN SELECT RAISE(ABORT, 'forced'); END",
        )

        assertThrows(RuntimeException::class.java) {
            PrayerInteractionRecorder(database).recordPrayed(face.prayers, now)
        }

        assertEquals(listOf(0, 0, 0), face.prayers.map { database.interactionCount(it) })
        assertEquals(links, database.allLinks())
    }

    @Test
    fun anEmptyListChangesNoRow() = withDatabase{ database ->
        addFace(database)
        val links = database.allLinks()
        val interactions = database.interactions()

        PrayerInteractionRecorder(database).recordPrayed(emptyList(), now)

        assertEquals(links, database.allLinks())
        assertEquals(interactions, database.interactions())
    }

    @Test
    fun aDatabaseWithNoRecentlyNotifiedTagStillRecords() = withDatabase{ database ->
        val face = addFace(database)
        database.execute("DELETE FROM PrayerTag WHERE Id = ${face.recent}")
        val links = database.allLinks()

        PrayerInteractionRecorder(database).recordPrayed(face.prayers, now)

        assertEquals(listOf(1, 1, 1), face.prayers.map { database.interactionCount(it) })
        assertEquals(links, database.allLinks())
    }
}
