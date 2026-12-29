package com.multithreadedllc.prayercards.prayerkit.protection

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode.Hidden
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode.LockedVisible
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode.Unprotected
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun card(id: Long = 1, protectionMode: CardProtectionMode?, boxId: Long? = null) = PrayerCardRecord(
    id = id, title = "Card $id", canNotify = false, prayerFrequency = PrayerFrequency.Weekly,
    isAnswered = false, isFavorite = false, isSystem = null, isImported = null,
    protectionMode = protectionMode, boxId = boxId, preArchiveBoxId = null,
    systemKey = null, createdAtTicks = 0, updatedAtTicks = 0,
)

internal fun box(id: Long = 10, protectAll: Boolean, mode: CardProtectionMode, isSystem: Boolean = false) =
    CardBoxRecord(
        id = id, name = "Box $id", isSystem = isSystem, systemKey = null, sortOrder = 1,
        protectAllCards = protectAll, cardProtectionMode = mode, createdAtTicks = 0, updatedAtTicks = 0,
    )

private val bothSessionStates = listOf(true, false)

class ProtectionPolicyTests {
    @Test
    fun modeCrossedWithSessionState() {
        for (mode in CardProtectionMode.entries) {
            for (unlocked in bothSessionStates) {
                val c = card(protectionMode = mode)
                assertEquals(
                    "$mode, unlocked $unlocked",
                    mode != Unprotected && !unlocked,
                    ProtectionPolicy.isAccessBlocked(c, box = null, isSessionUnlocked = unlocked),
                )
                assertEquals(
                    "$mode, unlocked $unlocked",
                    mode == Hidden && !unlocked,
                    ProtectionPolicy.isHiddenWhileLocked(c, box = null, isSessionUnlocked = unlocked),
                )
            }
        }
    }

    @Test
    fun nilOwnModeWithNoBoxIsUnprotected() {
        assertEquals(Unprotected, ProtectionPolicy.effectiveMode(card(protectionMode = null), box = null))
    }

    @Test
    fun ownModeBeatsBox() {
        val result = ProtectionPolicy.effectiveMode(
            card(protectionMode = LockedVisible, boxId = 10), box = box(protectAll = true, mode = Hidden),
        )
        assertEquals(LockedVisible, result)
    }

    @Test
    fun unprotectedCardTakesBoxModeOnlyWithProtectAll() {
        for (own in listOf(null, Unprotected)) {
            for (protectAll in listOf(true, false)) {
                val result = ProtectionPolicy.effectiveMode(
                    card(protectionMode = own, boxId = 10), box = box(protectAll = protectAll, mode = Hidden),
                )
                assertEquals("$own, protectAll $protectAll", if (protectAll) Hidden else Unprotected, result)
            }
        }
    }

    @Test
    fun blockedCardIdsEmptyInput() {
        for (unlocked in bothSessionStates) {
            assertEquals(
                emptySet<Long>(),
                ProtectionPolicy.blockedCardIds(cards = emptyList(), boxes = emptyList(), isSessionUnlocked = unlocked),
            )
        }
    }

    @Test
    fun rawValuesMatch172() {
        assertEquals(
            listOf(Unprotected to 0L, LockedVisible to 1L, Hidden to 2L),
            CardProtectionMode.entries.map { it to it.rawValue },
        )
    }

    @Test
    fun legacyRowsDecodeToSameEffectiveMode() = withContractCopy("long-upgraded.db") { file ->
        PrayerDatabase(file.path).use { database ->
            database.write { it.execSQL("UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 3") }
            val cards = database.read { PrayerCardRecord.fetchAll(it) }
            val one = cards.first { it.id == 1L }
            val three = cards.first { it.id == 3L }
            assertEquals(Unprotected, ProtectionPolicy.effectiveMode(one, box = null))
            assertEquals(Hidden, ProtectionPolicy.effectiveMode(three, box = null))
        }
    }

    @Test
    fun ownProtectedModeWinsOverEveryBox() {
        for (own in listOf(LockedVisible, Hidden)) {
            for (mode in CardProtectionMode.entries) {
                for (protectAll in listOf(true, false)) {
                    val result = ProtectionPolicy.effectiveMode(
                        card(protectionMode = own, boxId = 10), box = box(protectAll = protectAll, mode = mode),
                    )
                    assertEquals("$own in $mode, protectAll $protectAll", own, result)
                }
            }
        }
    }

    @Test
    fun effectiveModeTakesASystemBoxModeAsOnIos() {
        val system = box(protectAll = true, mode = Hidden, isSystem = true)

        assertEquals(Hidden, ProtectionPolicy.effectiveMode(card(protectionMode = null, boxId = 10), box = system))
    }

    @Test
    fun collectionModeIsUnprotectedForASystemBoxOrWithoutProtectAll() {
        for (mode in CardProtectionMode.entries) {
            for (isSystem in listOf(true, false)) {
                for (protectAll in listOf(true, false)) {
                    assertEquals(
                        "$mode, isSystem $isSystem, protectAll $protectAll",
                        if (!isSystem && protectAll) mode else Unprotected,
                        ProtectionPolicy.collectionMode(box(protectAll = protectAll, mode = mode, isSystem = isSystem)),
                    )
                }
            }
        }
    }

    @Test
    fun accessFollowsTheModeTakenFromTheBox() {
        val c = card(protectionMode = null, boxId = 10)
        for (mode in CardProtectionMode.entries) {
            val b = box(protectAll = true, mode = mode)
            assertEquals(mode != Unprotected, ProtectionPolicy.isAccessBlocked(c, b, isSessionUnlocked = false))
            assertEquals(mode == Hidden, ProtectionPolicy.isHiddenWhileLocked(c, b, isSessionUnlocked = false))
            assertEquals(false, ProtectionPolicy.isAccessBlocked(c, b, isSessionUnlocked = true))
            assertEquals(false, ProtectionPolicy.isHiddenWhileLocked(c, b, isSessionUnlocked = true))
        }
    }

    @Test
    fun blockedCardIdsJudgesEachCardWithTheBoxItNames() {
        val cards = listOf(
            card(id = 1, protectionMode = null, boxId = 10),
            card(id = 2, protectionMode = null, boxId = 20),
            card(id = 3, protectionMode = null, boxId = null),
            card(id = 4, protectionMode = null, boxId = 99),
            card(id = 5, protectionMode = LockedVisible, boxId = null),
            card(id = 6, protectionMode = Hidden, boxId = 99),
            card(id = 7, protectionMode = Unprotected, boxId = 30),
        )
        val boxes = listOf(
            box(id = 10, protectAll = true, mode = Hidden),
            box(id = 20, protectAll = false, mode = Hidden),
            box(id = 30, protectAll = true, mode = LockedVisible),
        )

        assertEquals(
            setOf(1L, 5L, 6L, 7L),
            ProtectionPolicy.blockedCardIds(cards, boxes, isSessionUnlocked = false),
        )
        assertEquals(emptySet<Long>(), ProtectionPolicy.blockedCardIds(cards, boxes, isSessionUnlocked = true))
    }

    @Test
    fun blockedCardIdsUsesTheFirstOfTwoBoxesWithOneId() {
        val cards = listOf(card(protectionMode = null, boxId = 10))
        val open = box(protectAll = false, mode = Hidden)
        val protecting = box(protectAll = true, mode = Hidden)

        assertEquals(
            emptySet<Long>(),
            ProtectionPolicy.blockedCardIds(cards, listOf(open, protecting), isSessionUnlocked = false),
        )
        assertEquals(
            setOf(1L),
            ProtectionPolicy.blockedCardIds(cards, listOf(protecting, open), isSessionUnlocked = false),
        )
    }

    @Test
    fun lockedPrayersExcludeProtectedCards() = withContractCopy("long-upgraded.db") { file ->
        PrayerDatabase(file.path).use { database ->
            database.write { it.execSQL("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1") }
            val store = PrayerStore(database)
            fun list(isSessionUnlocked: Boolean) = store.prayers(
                PrayerSegment.All, isSessionUnlocked = isSessionUnlocked, includesArchived = false,
            )

            assertEquals(setOf(5L, 6L, 7L), list(isSessionUnlocked = false).map { it.record.id }.toSet())
            assertEquals(7, list(isSessionUnlocked = true).size)
        }
    }

    @Test
    fun isLoweringOnlyFromAStrongerModeToAWeakerOne() {
        val lowering = setOf(Hidden to LockedVisible, Hidden to Unprotected, LockedVisible to Unprotected)
        for (old in CardProtectionMode.entries) {
            for (new in CardProtectionMode.entries) {
                assertEquals("$old to $new", old to new in lowering, ProtectionPolicy.isLowering(from = old, to = new))
            }
        }
    }

    @Test
    fun maskedTitleAndOwnerCheckError() {
        val error: Exception = ProtectionError.OwnerVerificationRequired()

        assertEquals("Protected", ProtectionPolicy.maskedTitle)
        assertTrue(error is ProtectionError)
    }
}
