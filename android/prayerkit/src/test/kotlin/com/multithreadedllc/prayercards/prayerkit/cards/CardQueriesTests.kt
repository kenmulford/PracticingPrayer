package com.multithreadedllc.prayercards.prayerkit.cards

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private fun <T> withDatabase(file: String, sql: List<String> = emptyList(), body: (PrayerDatabase) -> T): T =
    withContractCopy(file) { copy ->
        PrayerDatabase(copy.path).use { database ->
            database.write { connection -> sql.forEach { connection.execSQL(it) } }
            body(database)
        }
    }

private fun list(
    file: String,
    sql: List<String> = emptyList(),
    filter: CardListFilter = CardListFilter(),
    isSessionUnlocked: Boolean = true,
): CardList = withDatabase(file, sql) { it.cardList(filter, isSessionUnlocked) }

private fun boxIds(list: CardList) = list.sections.map { it.boxId }

private fun ids(list: CardList, box: Long) =
    list.sections.firstOrNull { it.boxId == box }?.cards.orEmpty().map { it.card.id }

private fun allIds(list: CardList) = list.sections.flatMap { it.cards }.map { it.card.id }

private fun newCard(id: Int, title: String, box: Int, favorite: Int = 0) =
    "INSERT INTO PrayerCard (Id, Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, " +
        "BoxId) VALUES ($id, '$title', 0, 0, 0, $favorite, 638712864000000000, 638712864000000000, $box)"

private fun newBox(id: Int, name: String, protectAll: Int = 0, mode: Int = 0) =
    "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) " +
        "VALUES ($id, '$name', 0, 1, $protectAll, $mode, 638712864000000000, 638712864000000000)"

private fun newPrayer(id: Int, title: String, card: Int, answered: Int = 0) =
    "INSERT INTO PrayerRequest (Id, PrayerCardId, Title, CanNotify, PrayerFrequency, IsAnswered, CreatedAt, " +
        "UpdatedAt) VALUES ($id, $card, '$title', 0, 0, $answered, 638712864000000000, 638712864000000000)"

private fun newTagRow(id: Int, tag: Int, request: Int) =
    "INSERT INTO PrayerCardTag (Id, PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) " +
        "VALUES ($id, 0, $tag, 638712864000000000, $request)"

private fun protect(card: Int, mode: Int) = "UPDATE PrayerCard SET ProtectionMode = $mode WHERE Id = $card"

private fun item(list: CardList, card: Long): CardListItem =
    list.sections.flatMap { it.cards }.first { it.card.id == card }

// Prayer 6 is unanswered and prayer 7 is answered in the fixture.
private val tagInserts = listOf(newTagRow(10, tag = 4, request = 6), newTagRow(11, tag = 5, request = 7))

class CardQueriesTests {
    @Test
    fun defaultOrderOnLongUpgraded() {
        val result = list("long-upgraded.db")

        assertEquals(listOf(0L, 1L, 2L), boxIds(result))
        assertEquals(listOf(3L, 1L, 2L), ids(result, box = 0))
        assertEquals(listOf(1, 4, 1), result.sections[0].cards.map { it.activePrayerCount })
        assertEquals(listOf(4L), ids(result, box = 1))
        assertEquals(emptyList<Long>(), ids(result, box = 2))
        assertEquals(4, result.totalMatchCount)
    }

    @Test
    fun userCollectionsSortByNameThenId() {
        val result = list("long-upgraded.db", listOf(newBox(10, "beta"), newBox(11, "Alpha"), newBox(12, "alpha")))

        assertEquals(listOf(0L, 11L, 12L, 10L, 1L, 2L), boxIds(result))
    }

    @Test
    fun cardsSortFavoriteThenTitleThenId() {
        val result = list("long-upgraded.db", listOf(newCard(20, "same", box = 0), newCard(21, "Same", box = 0)))

        assertEquals(listOf(3L, 1L, 2L, 20L, 21L), ids(result, box = 0))
    }

    @Test
    fun emptyDatabaseKeepsUserAndArchivedSections() {
        val result = list("fresh-install.db", listOf("DELETE FROM PrayerCard", newBox(10, "Mine")))

        assertEquals(listOf(10L, 2L), boxIds(result))
        assertTrue(result.sections.all { it.cards.isEmpty() })
        assertEquals(0, result.totalMatchCount)
    }

    @Test
    fun searchIsTrimmedCaseInsensitiveSubstring() {
        val result = list("long-upgraded.db", filter = CardListFilter(searchText = "  fixture CARD "))

        assertEquals(listOf(0L, 1L, 2L), boxIds(result))
        assertEquals(listOf(3L, 2L), ids(result, box = 0))
        assertEquals(2, result.totalMatchCount)
    }

    @Test
    fun searchTreatsComposedAndDecomposedLettersAsEqual() {
        val sql = listOf(newCard(20, "Caf\u00E9 one", box = 0), newCard(21, "Cafe\u0301 two", box = 0))

        for (query in listOf("caf\u00E9", "CAFE\u0301", "\u00A0cafe\u0301\u00A0")) {
            val result = list("long-upgraded.db", sql, CardListFilter(searchText = query))

            assertEquals(query, listOf(20L, 21L), allIds(result))
        }
    }

    @Test
    fun tagFilterUsesUnansweredPrayerTagsOnly() {
        val both = list("long-upgraded.db", tagInserts, CardListFilter(tagIds = setOf(4, 5)))

        assertEquals(listOf(3L), ids(both, box = 0))
        assertEquals(1, both.totalMatchCount)
        val answeredOnly = list("long-upgraded.db", tagInserts, CardListFilter(tagIds = setOf(4)))
        assertEquals(0, answeredOnly.totalMatchCount)
    }

    @Test
    fun tagRowsWithoutAPrayerIdAboveZeroAreIgnored() {
        val sql = listOf(
            newPrayer(0, "zero", card = 2),
            newPrayer(-1, "negative", card = 3),
            newTagRow(10, tag = 8, request = 0),
            newTagRow(11, tag = 9, request = -1),
        )

        val result = list("long-upgraded.db", sql, CardListFilter(tagIds = setOf(8, 9)))

        assertEquals(0, result.totalMatchCount)
    }

    @Test
    fun searchAndTagFilterBothMustMatch() {
        val result = list("long-upgraded.db", tagInserts, CardListFilter(searchText = "General", tagIds = setOf(5)))

        assertEquals(0, result.totalMatchCount)
    }

    @Test
    fun noMatchReturnsEverySectionEmpty() {
        val result = list("long-upgraded.db", filter = CardListFilter(searchText = "zzz"))

        assertEquals(listOf(0L, 1L, 2L), boxIds(result))
        assertTrue(result.sections.all { it.cards.isEmpty() })
        assertEquals(0, result.totalMatchCount)
    }

    @Test
    fun whitespaceSearchAndEmptyTagsAreNoFilter() {
        val blank = CardListFilter(searchText = "  \n", tagIds = emptySet())

        assertEquals(list("long-upgraded.db"), list("long-upgraded.db", filter = blank))
        // While locked, a filter that counted would leave out the protected card instead of masking it.
        val sql = listOf(protect(card = 2, mode = 1))
        val locked = list("long-upgraded.db", sql, blank, isSessionUnlocked = false)
        assertEquals(list("long-upgraded.db", sql, isSessionUnlocked = false), locked)
        assertTrue(item(locked, 2).isMasked)
    }

    @Test
    fun orphanBoxIdCardIsOmitted() {
        val result = list("long-upgraded.db", listOf("UPDATE PrayerCard SET BoxId = 99 WHERE Id = 2"))

        assertFalse(2L in allIds(result))
        assertEquals(3, result.totalMatchCount)
    }

    @Test
    fun missingArchivedBoxOmitsArchivedSection() {
        val result = list("long-upgraded.db", listOf("DELETE FROM CardBox WHERE Id = 2"))

        assertEquals(listOf(0L, 1L), boxIds(result))
    }

    @Test
    fun lockedLooseAndSystemSectionsOfHiddenCardsAreLeftOut() {
        val sql = (1..4).map { protect(card = it, mode = 2) }

        assertEquals(listOf(2L), boxIds(list("long-upgraded.db", sql, isSessionUnlocked = false)))
        assertEquals(listOf(0L, 1L, 2L), boxIds(list("long-upgraded.db", sql)))
    }

    @Test
    fun lockedSearchLeavesOutLooseAndSystemSectionsOfProtectedCards() {
        val sql = (1..4).map { protect(card = it, mode = 1) }
        val filter = CardListFilter(searchText = "zzz")

        assertEquals(listOf(0L, 1L, 2L), boxIds(list("long-upgraded.db", sql, isSessionUnlocked = false)))
        assertEquals(listOf(2L), boxIds(list("long-upgraded.db", sql, filter, isSessionUnlocked = false)))
        assertEquals(listOf(0L, 1L, 2L), boxIds(list("long-upgraded.db", sql, filter)))
    }

    @Test
    fun lockedTagFilterLeavesOutProtectedCards() {
        val sql = tagInserts + protect(card = 3, mode = 1)
        val filter = CardListFilter(tagIds = setOf(5))
        val tagged = sql + newTagRow(12, tag = 5, request = 6)

        assertEquals(listOf(3L), allIds(list("long-upgraded.db", tagged, filter)))
        assertEquals(0, list("long-upgraded.db", tagged, filter, isSessionUnlocked = false).totalMatchCount)
    }

    @Test
    fun maskedCardKeepsThePlaceOfItsStoredTitle() {
        val sql = listOf(newCard(20, "Aardvark", box = 0), newCard(21, "zebra", box = 0), protect(card = 20, mode = 1))

        withDatabase("long-upgraded.db", sql) { database ->
            val locked = database.cardList(isSessionUnlocked = false)

            assertEquals(listOf(3L, 1L, 20L, 2L, 21L), ids(locked, box = 0))
            val stored = database.read { PrayerCardRecord.fetch(it, 20) }!!
            assertEquals(stored.copy(title = ProtectionPolicy.maskedTitle), item(locked, 20).card)
        }
    }

    @Test
    fun readFailureThrows() {
        withDatabase("long-upgraded.db", listOf("DROP TABLE PrayerRequest")) { database ->
            assertThrows(RuntimeException::class.java) { database.cardList(isSessionUnlocked = true) }
        }
        withDatabase("long-upgraded.db", listOf("DROP TABLE CardBox")) { database ->
            assertThrows(RuntimeException::class.java) { database.effectiveProtectionMode(cardId = 4) }
        }
        withDatabase("long-upgraded.db", listOf("DROP TABLE PrayerCard")) { database ->
            assertThrows(RuntimeException::class.java) { database.effectiveProtectionMode(cardId = 4) }
        }
    }

    @Test
    fun rowThatCannotBeDecodedThrows() {
        withDatabase("long-upgraded.db", listOf(protect(card = 2, mode = 9))) { database ->
            assertThrows(RecordDecodingError::class.java) { database.cardList(isSessionUnlocked = true) }
            assertThrows(RecordDecodingError::class.java) { database.effectiveProtectionMode(cardId = 2) }
        }
        val badBox = listOf("UPDATE CardBox SET CardProtectionMode = 9 WHERE Id = 1")
        withDatabase("long-upgraded.db", badBox) { database ->
            assertThrows(RecordDecodingError::class.java) { database.cardList(isSessionUnlocked = false) }
            assertThrows(RecordDecodingError::class.java) { database.effectiveProtectionMode(cardId = 4) }
        }
    }

    @Test
    fun `Previews the first two active prayers by title without regard to case, then id`() {
        val result = list(
            "long-upgraded.db",
            listOf(
                newCard(20, "previewed", box = 0),
                newPrayer(100, "beta", card = 20),
                newPrayer(101, "alpha", card = 20),
                newPrayer(102, "Alpha", card = 20),
            ),
        )

        val card = item(result, 20)
        assertEquals(listOf("alpha", "Alpha"), card.previewTitles)
        assertEquals(3, card.activePrayerCount)
        assertEquals(false, card.hasAnsweredPrayers)
    }

    @Test
    fun `A card with one or two active prayers previews them all`() {
        val cases = listOf(listOf("beta") to listOf("beta"), listOf("beta", "alpha") to listOf("alpha", "beta"))
        for ((titles, preview) in cases) {
            val prayers = titles.mapIndexed { index, title -> newPrayer(100 + index, title, card = 20) }

            val card = item(list("long-upgraded.db", listOf(newCard(20, "previewed", box = 0)) + prayers), 20)

            assertEquals(preview, card.previewTitles)
            assertEquals(titles.size, card.activePrayerCount)
        }
    }

    @Test
    fun `Answered prayers are neither counted nor previewed`() {
        val result = list(
            "long-upgraded.db",
            listOf(
                newCard(20, "mixed", box = 0),
                newPrayer(100, "aardvark", card = 20, answered = 1),
                newPrayer(101, "beta", card = 20),
            ),
        )

        val card = item(result, 20)
        assertEquals(listOf("beta"), card.previewTitles)
        assertEquals(1, card.activePrayerCount)
        assertEquals(true, card.hasAnsweredPrayers)
    }

    @Test
    fun `No prayers and all answered differ only in the answered state`() {
        val result = list(
            "long-upgraded.db",
            listOf(
                newCard(20, "empty", box = 0),
                newCard(21, "answered", box = 0),
                newPrayer(100, "alpha", card = 21, answered = 1),
                newPrayer(101, "beta", card = 21, answered = 1),
            ),
        )

        val empty = item(result, 20)
        assertEquals(0, empty.activePrayerCount)
        assertEquals(emptyList<String>(), empty.previewTitles)
        assertEquals(false, empty.hasAnsweredPrayers)
        val answered = item(result, 21)
        assertEquals(0, answered.activePrayerCount)
        assertEquals(emptyList<String>(), answered.previewTitles)
        assertEquals(true, answered.hasAnsweredPrayers)
    }

    @Test
    fun `A masked card carries no previews, count or answered state until unlocked`() {
        val sql = listOf(
            newCard(20, "secret", box = 0),
            protect(card = 20, mode = 1),
            newPrayer(100, "alpha", card = 20, answered = 1),
            newPrayer(101, "beta", card = 20),
        )

        val locked = item(list("long-upgraded.db", sql, isSessionUnlocked = false), 20)
        assertTrue(locked.isMasked)
        assertEquals(ProtectionPolicy.maskedTitle, locked.card.title)
        assertEquals(emptyList<String>(), locked.previewTitles)
        assertNull(locked.activePrayerCount)
        assertNull(locked.hasAnsweredPrayers)
        val unlocked = item(list("long-upgraded.db", sql), 20)
        assertFalse(unlocked.isMasked)
        assertEquals(listOf("beta"), unlocked.previewTitles)
        assertEquals(1, unlocked.activePrayerCount)
        assertEquals(true, unlocked.hasAnsweredPrayers)
    }

    @Test
    fun effectiveProtectionModeFollowsCardThenCollection() {
        val sql = listOf(
            newBox(10, "Locked", protectAll = 1, mode = 1),
            newCard(20, "inBox", box = 10),
            newCard(21, "loose", box = 0),
        )

        withDatabase("fresh-install.db", sql) { database ->
            assertEquals(CardProtectionMode.LockedVisible, database.effectiveProtectionMode(cardId = 20))
            assertEquals(CardProtectionMode.Unprotected, database.effectiveProtectionMode(cardId = 21))
            assertNull(database.effectiveProtectionMode(cardId = 999))
        }
    }

    @Test
    fun effectiveProtectionModeTakesTheCardsOwnModeFirst() {
        val sql = listOf(
            newBox(10, "Locked", protectAll = 1, mode = 1),
            newBox(11, "Off", mode = 2),
            newCard(20, "own", box = 10),
            protect(card = 20, mode = 2),
            newCard(21, "off", box = 11),
        )

        withDatabase("fresh-install.db", sql) { database ->
            assertEquals(CardProtectionMode.Hidden, database.effectiveProtectionMode(cardId = 20))
            assertEquals(CardProtectionMode.Unprotected, database.effectiveProtectionMode(cardId = 21))
        }
    }

    @Test
    fun neitherQueryWritesToTheDatabase() = withContractCopy("long-upgraded.db") { copy ->
        val before = copy.readBytes()

        PrayerDatabase(copy.path).use { database ->
            database.cardList(isSessionUnlocked = false)
            database.cardList(CardListFilter(searchText = "fixture", tagIds = setOf(4)), isSessionUnlocked = true)
            database.effectiveProtectionMode(cardId = 4)
        }

        assertArrayEquals(before, copy.readBytes())
    }
}
