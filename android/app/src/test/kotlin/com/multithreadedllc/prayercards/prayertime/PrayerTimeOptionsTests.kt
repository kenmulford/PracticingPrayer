package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import java.io.File
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Archived Cards collection of the fixture. */
private const val ARCHIVED_BOX = 2L

/** The fixture's own system card. */
private const val SYSTEM_CARD = 4L

private val NOW = LocalDateTime.of(2026, 12, 3, 9, 30)

internal class PrayerTimeOptionsTests {
    // Gradle runs a module's tests from the module's directory.
    private val file = File.createTempFile("options", ".db").also {
        File("../../contracts/db/long-upgraded.db").copyTo(it, overwrite = true)
    }
    private val database = PrayerDatabase(file.path)
    private val preferences = AppPreferences(MemoryKeyValueStore()).also { it.archivedFolderId = ARCHIVED_BOX.toInt() }
    private val launcher = PrayerTimeLauncher(database)
    private val cards = CardMutations(database, preferences)
    private val collections = CollectionStore(database)
    private val store = PrayerStore(database)
    private val tags = TagStore(database)

    @After
    fun closeDatabase() {
        database.close()
        listOf("", "-journal", "-wal", "-shm").forEach { File(file.path + it).delete() }
    }

    private fun collection(name: String) = collections.create(name, NOW).id

    private fun protect(boxId: Long, mode: CardProtectionMode) =
        collections.setProtection(boxId, protectAllCards = true, mode = mode, now = NOW, ownerVerified = true)

    private fun card(
        title: String,
        boxId: Long = 0,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = cards.create(CardDraft(title, boxId, protection), NOW).id

    private fun prayer(cardId: Long, title: String, tagIds: List<Long> = emptyList()) =
        store.create(PrayerDraft(cardId, title, tagIds = tagIds), NOW)

    private fun tag(name: String) = tags.createTag(name, "#C0392B", NOW).id

    private fun tagOption(id: Long, isSessionUnlocked: Boolean = false) =
        launcher.tagOptions(isSessionUnlocked).firstOrNull { it.id == id }

    private fun collectionOption(id: Long, isSessionUnlocked: Boolean = false) =
        launcher.collectionOptions(isSessionUnlocked).firstOrNull { it.id == id }

    @Test
    fun collectionOptionsListOnlyCollectionsWithEligibleCards() {
        val empty = collection("Empty options")
        val full = collection("Full options")
        val card = card("In full", full)
        prayer(card, "p1")
        prayer(card, "p2")

        assertNull(collectionOption(empty))
        assertEquals(PrayerTimeOption(full, "Full options", color = null, activeCount = 2), collectionOption(full))
    }

    @Test
    fun collectionOptionsRunByNameAndLeaveOutLooseSystemAndArchivedCards() {
        val zulu = collection("zulu options")
        val alpha = collection("Alpha options")
        prayer(card("In zulu", zulu), "z")
        prayer(card("In alpha", alpha), "a")
        prayer(card("Loose options"), "loose")
        val archived = card("Archived options", alpha)
        prayer(archived, "filed")
        cards.archive(archived, NOW, ownerVerified = false)
        prayer(SYSTEM_CARD, "system")

        val options = launcher.collectionOptions()

        val ids = options.map { it.id }
        assertTrue(ids.indexOf(alpha) < ids.indexOf(zulu))
        assertFalse(0L in ids)
        assertFalse(ARCHIVED_BOX in ids)
        val systemBoxes = collections.collections().filter { it.isSystem }.map { it.id }
        assertTrue(ids.none { it in systemBoxes })
        assertEquals(1, options.single { it.id == alpha }.activeCount)
    }

    private fun locked(id: Long, name: String) =
        PrayerTimeOption(id, name, color = null, activeCount = 0, isLocked = true)

    @Test
    fun collectionOptionsMarkALockedCollectionWhileLocked() {
        val box = collection("Locked markLocked")
        val card = card("Secret markLocked", box)
        prayer(card, "p1")
        prayer(card, "p2")
        protect(box, CardProtectionMode.LockedVisible)

        assertEquals(locked(box, "Locked markLocked"), collectionOption(box))
        assertEquals(
            PrayerTimeOption(box, "Locked markLocked", color = null, activeCount = 2),
            collectionOption(box, isSessionUnlocked = true),
        )
        assertTrue(launcher.items(PrayerTimeScope.Collection(box)).isEmpty())
        assertEquals(2, launcher.items(PrayerTimeScope.Collection(box), isSessionUnlocked = true).size)
    }

    @Test
    fun collectionOptionsListALockedCollectionWithNoActivePrayerWhileLocked() {
        val box = collection("Locked noActive")
        val done = prayer(card("Secret noActive", box), "done")
        store.markAnswered(done, now = NOW)
        protect(box, CardProtectionMode.LockedVisible)

        assertEquals(locked(box, "Locked noActive"), collectionOption(box))
        assertNull(collectionOption(box, isSessionUnlocked = true))
    }

    @Test
    fun collectionOptionsMarkAnyCollectionWithNoUnprotectedPrayerThatHoldsALockedCard() {
        val box = collection("Plain holdsLocked")
        card("Open holdsLocked", box)
        card("Secret holdsLocked", box, CardProtectionMode.LockedVisible)

        assertEquals(locked(box, "Plain holdsLocked"), collectionOption(box))
        assertNull(collectionOption(box, isSessionUnlocked = true))
    }

    @Test
    fun collectionOptionsLeaveOutALockedCollectionWithNoCard() {
        val box = collection("Locked noCard")
        protect(box, CardProtectionMode.LockedVisible)

        assertNull(collectionOption(box))
    }

    @Test
    fun collectionOptionsOmitAHiddenCollectionWhileLocked() {
        val box = collection("Hidden omitHidden")
        prayer(card("Secret omitHidden", box), "p1")
        protect(box, CardProtectionMode.Hidden)

        assertNull(collectionOption(box))
        assertEquals(1, collectionOption(box, isSessionUnlocked = true)?.activeCount)
    }

    @Test
    fun collectionOptionsCountOnlyUnmaskedPrayersWhileLocked() {
        val box = collection("Mixed countUnmasked")
        val open = card("Open countUnmasked", box)
        val secret = card("Secret countUnmasked", box, CardProtectionMode.LockedVisible)
        prayer(open, "o1")
        prayer(open, "o2")
        prayer(secret, "s1")

        assertEquals(2, collectionOption(box)?.activeCount)
        assertEquals(3, collectionOption(box, isSessionUnlocked = true)?.activeCount)
    }

    @Test
    fun collectionOptionsIgnoreHiddenCardsWhileLocked() {
        val box = collection("Hidden ignoreHidden")
        prayer(card("Secret ignoreHidden", box, CardProtectionMode.Hidden), "p1")

        assertNull(collectionOption(box))
    }

    @Test
    fun collectionOptionsOmitAHiddenCollectionHoldingALockedCardWhileLocked() {
        val box = collection("Hidden holdsLocked")
        prayer(card("Secret holdsLocked", box, CardProtectionMode.LockedVisible), "p1")
        protect(box, CardProtectionMode.Hidden)

        assertNull(collectionOption(box))
        assertEquals(1, collectionOption(box, isSessionUnlocked = true)?.activeCount)
    }

    @Test
    fun tagOptionsCountActivePrayersOnly() {
        val mixed = tag("Mixed options")
        val answeredOnly = tag("Answered only")
        val card = card("Tag options")
        prayer(card, "live", listOf(mixed))
        val first = prayer(card, "done1", listOf(mixed))
        val second = prayer(card, "done2", listOf(answeredOnly))
        store.markAnswered(first, now = NOW)
        store.markAnswered(second, now = NOW)

        assertEquals(1, tagOption(mixed)?.activeCount)
        assertNull(tagOption(answeredOnly))
    }

    @Test
    fun tagOptionsMatchTheTagsTabLockedAndUnlocked() {
        val shared = tag("Shared byTags")
        val lockedOnly = tag("Locked only byTags")
        val archivedOnly = tag("Archived byTags")
        val uncolored = tag("Uncolored byTags")
        database.write { connection ->
            connection.prepare("UPDATE PrayerTag SET Color = NULL WHERE Id = $uncolored").use { it.step() }
        }
        val open = card("Open byTags")
        val locked = card("Secret byTags", protection = CardProtectionMode.LockedVisible)
        val archived = card("Old byTags")
        prayer(open, "o", listOf(shared, uncolored))
        prayer(locked, "s", listOf(shared, lockedOnly))
        prayer(archived, "a", listOf(archivedOnly))
        cards.archive(archived, NOW, ownerVerified = false)

        for (isUnlocked in listOf(false, true)) {
            val tabRows = tags.tags(isUnlocked).filter { it.prayerCount > 0 }
            val options = launcher.tagOptions(isUnlocked)
            assertEquals(tabRows.map { it.tag.id }, options.map { it.id })
            assertEquals(tabRows.map { it.prayerCount }, options.map { it.activeCount })
        }
        assertEquals(1, tagOption(shared)?.activeCount)
        assertNull(tagOption(lockedOnly))
        assertNull(tagOption(archivedOnly))
        assertEquals(UserColorStore.defaultPaletteHexValues[0], tagOption(uncolored)?.color)
        assertEquals(2, tagOption(shared, isSessionUnlocked = true)?.activeCount)
        assertEquals(1, tagOption(lockedOnly, isSessionUnlocked = true)?.activeCount)
    }

    @Test
    fun tagOptionsPutRecentlyNotifiedFirstAndTheRestByName() {
        tags.seedSystemTags(NOW)
        val notified = checkNotNull(tags.recentlyNotifiedTagId())
        val zulu = tag("zulu byName")
        val alpha = tag("Alpha byName")
        prayer(card("Order byName"), "p", listOf(zulu, alpha, notified))

        val ids = launcher.tagOptions().map { it.id }

        assertEquals(notified, ids.first())
        assertTrue(ids.indexOf(alpha) < ids.indexOf(zulu))
    }
}
