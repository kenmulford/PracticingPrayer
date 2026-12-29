package com.multithreadedllc.prayercards.prayerkit.confidential

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.protection.box
import com.multithreadedllc.prayercards.prayerkit.protection.card
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PROTECTING_BOX =
    "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) " +
        "VALUES (10, 'Vault', 0, 1, 1, 2, 638712864000000000, 638712864000000000)"

private fun withDatabase(file: String, vararg sql: String, body: (PrayerDatabase) -> Unit) =
    withContractCopy(file) { copy ->
        PrayerDatabase(copy.path).use { database ->
            database.write { connection -> sql.forEach { connection.execSQL(it) } }
            body(database)
        }
    }

private fun listAnswer(database: PrayerDatabase): Boolean {
    val (cards, boxes) = database.read { PrayerCardRecord.fetchAll(it) to CardBoxRecord.fetchAll(it) }
    return PrivacyCoverPolicy.hasProtectedCards(cards, boxes)
}

class PrivacyCoverPolicyTests {
    @Test
    fun activeSceneIsNeverCovered() {
        assertFalse(PrivacyCoverPolicy.isCovered(isSceneActive = true, hasProtectedCards = true))
        assertFalse(PrivacyCoverPolicy.isCovered(isSceneActive = true, hasProtectedCards = false))
    }

    @Test
    fun inactiveSceneIsCoveredOnlyWithProtectedCards() {
        assertTrue(PrivacyCoverPolicy.isCovered(isSceneActive = false, hasProtectedCards = true))
        assertFalse(PrivacyCoverPolicy.isCovered(isSceneActive = false, hasProtectedCards = false))
    }

    @Test
    fun emptyDatabaseHasNoProtectedCards() {
        assertFalse(PrivacyCoverPolicy.hasProtectedCards(cards = emptyList(), boxes = emptyList()))
    }

    @Test
    fun unprotectedCardsAreNotProtected() {
        val cards = listOf(card(protectionMode = CardProtectionMode.Unprotected))

        assertFalse(PrivacyCoverPolicy.hasProtectedCards(cards, boxes = emptyList()))
    }

    @Test
    fun ownHiddenOrLockedModeIsProtected() {
        for (mode in listOf(CardProtectionMode.Hidden, CardProtectionMode.LockedVisible)) {
            val cards = listOf(card(protectionMode = mode))

            assertTrue("$mode", PrivacyCoverPolicy.hasProtectedCards(cards, boxes = emptyList()))
        }
    }

    @Test
    fun protectAllBoxCascades() {
        val cards = listOf(card(protectionMode = CardProtectionMode.Unprotected, boxId = 10))
        val boxes = listOf(box(id = 10, protectAll = true, mode = CardProtectionMode.LockedVisible))

        assertTrue(PrivacyCoverPolicy.hasProtectedCards(cards, boxes))
    }

    @Test
    fun unreadableDatabaseFailsClosed() = withDatabase("long-upgraded.db") { database ->
        assertFalse(PrivacyCoverPolicy.hasProtectedCards(database))

        database.close()

        assertTrue(PrivacyCoverPolicy.hasProtectedCards(database))
    }

    @Test
    fun unknownStoredModeFailsClosed() = withDatabase("long-upgraded.db") { database ->
        assertFalse(PrivacyCoverPolicy.hasProtectedCards(database))

        database.write { it.execSQL("UPDATE PrayerCard SET ProtectionMode = 7 WHERE Id = 1") }

        assertTrue(PrivacyCoverPolicy.hasProtectedCards(database))
    }

    @Test
    fun databaseWithNoCardsHasNoProtectedCards() =
        withDatabase("fresh-install.db", "DELETE FROM PrayerCard") { database ->
            assertFalse(PrivacyCoverPolicy.hasProtectedCards(database))
        }

    @Test
    fun databaseGivesTheSameAnswerAsTheLists() {
        val cases = listOf(
            emptyList<String>() to false,
            listOf("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2") to true,
            listOf("UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 3") to true,
            listOf(PROTECTING_BOX) to false,
            listOf(PROTECTING_BOX, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2") to true,
        )
        for ((sql, expected) in cases) {
            withDatabase("long-upgraded.db", *sql.toTypedArray()) { database ->
                assertEquals("$sql", expected, listAnswer(database))
                assertEquals("$sql", expected, PrivacyCoverPolicy.hasProtectedCards(database))
            }
        }
    }

    @Test
    fun readingTheDatabaseWritesNothing() = withContractCopy("long-upgraded.db") { copy ->
        val before = copy.readBytes()

        PrayerDatabase(copy.path).use { PrivacyCoverPolicy.hasProtectedCards(it) }

        assertArrayEquals(before, copy.readBytes())
    }
}
