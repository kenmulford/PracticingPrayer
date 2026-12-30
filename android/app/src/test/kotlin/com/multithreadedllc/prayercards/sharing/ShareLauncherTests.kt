package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.listedCard
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.samplePrayer
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private val NOW = LocalDateTime.of(2026, 12, 3, 9, 30)

/** The fixture's own system card. */
private const val SYSTEM_CARD = 4L

/** Too random to compress into a link. */
private val LONG_DETAILS = Random(42).let { random ->
    String(CharArray(4000) { "abcdefghijklmnopqrstuvwxyz0123456789"[random.nextInt(36)] })
}

/** A launcher over a list's [items] for text shares only, so nothing is written. */
internal fun textShareLauncher(
    items: () -> List<PrayerListItem>,
    protectedCards: Set<Long>,
    dispatcher: CoroutineDispatcher,
) = ShareLauncher(
    readPrayers = items,
    readCard = { null },
    readCardPrayers = { emptyList() },
    isShareable = { it !in protectedCards },
    directory = File("unwritten"),
    dispatcher = dispatcher,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ShareLauncherTests {
    @get:Rule
    val folder = TemporaryFolder()

    // Gradle runs a module's tests from the module's directory.
    private val file = File.createTempFile("share", ".db").also {
        File("../../contracts/db/long-upgraded.db").copyTo(it, overwrite = true)
    }
    private val database = PrayerDatabase(file.path)
    private val preferences = AppPreferences(MemoryKeyValueStore()).also { it.archivedFolderId = 2 }
    private val cards = CardMutations(database, preferences)
    private val store = PrayerStore(database)

    @After
    fun closeDatabase() {
        database.close()
        listOf("", "-journal", "-wal", "-shm").forEach { File(file.path + it).delete() }
    }

    private val cache by lazy { folder.newFolder("cache") }

    private val written get() = cache.resolve("prayercards").list()?.toList().orEmpty()

    private val launcher by lazy { ShareLauncher({ database }, cache) }

    private fun card(title: String, protection: CardProtectionMode = CardProtectionMode.Unprotected) =
        cards.create(CardDraft(title, 0, protection), NOW).id

    private fun prayer(cardId: Long, title: String, details: String? = null) =
        store.create(PrayerDraft(cardId, title, details), NOW)

    private fun protectedCollection(mode: CardProtectionMode): Long {
        val collections = CollectionStore(database)
        val id = collections.create("Share $mode", NOW).id
        collections.setProtection(id, true, mode, NOW, ownerVerified = false)
        return id
    }

    private fun text(share: PendingShare?) = (share as PendingShare.Text).text

    @Test
    fun aPrayerSharesItsStoredTitleAndDetails() = runTest {
        val id = prayer(card("Share card"), "Peace for Eli", "At school")

        val share = launcher.prayer(id)

        assertEquals("Peace for Eli", share?.title)
        assertTrue(text(share).contains("\n\nPeace for Eli\nAt school\n\n(Shared via Practicing Prayer)"))
        assertEquals(emptyList<String>(), written)
    }

    @Test
    fun aCardSharesItsUnansweredPrayers() = runTest {
        val id = card("Share family")
        prayer(id, "One")
        prayer(id, "Two")
        store.markAnswered(prayer(id, "Done"), now = NOW)

        val share = launcher.card(id)

        assertEquals("Share family", share?.title)
        assertTrue(text(share).contains("\n\nShare family\n+ 2 prayers\n\n"))
    }

    @Test
    fun aLargeShareIsWrittenToTheOneCardFile() = runTest {
        val id = prayer(card("Share large"), "Long one", LONG_DETAILS)

        val share = launcher.prayer(id) as PendingShare.File

        assertEquals("Long one", share.title)
        assertEquals("Long one.prayercard", share.file.name)
        assertEquals(cache.resolve("prayercards"), share.file.parentFile)
        assertEquals(listOf("Long one.prayercard"), written)
    }

    @Test
    fun aCardProtectedSinceTheScreenWasReadSendsNothing() = runTest {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            val own = card("Own $mode")
            val ownPrayer = prayer(own, "On its own $mode", LONG_DETAILS)
            val collected = card("Collected $mode")
            val collectedPrayer = prayer(collected, "Collected $mode", LONG_DETAILS)
            cards.move(collected, protectedCollection(mode), NOW, ownerVerified = false)
            cards.update(own, CardDraft("Own $mode", 0, mode), NOW, ownerVerified = false)

            assertNull(launcher.card(own))
            assertNull(launcher.prayer(ownPrayer))
            assertNull(launcher.card(collected))
            assertNull(launcher.prayer(collectedPrayer))
        }
        assertEquals(emptyList<String>(), written)
    }

    @Test
    fun aPrayerMovedToAProtectedCardSendsNothing() = runTest {
        val id = prayer(card("Share open"), "Moving", LONG_DETAILS)
        val locked = card("Share locked", CardProtectionMode.LockedVisible)
        store.update(id, PrayerDraft(locked, "Moving", LONG_DETAILS), NOW)

        assertNull(launcher.prayer(id))
        assertEquals(emptyList<String>(), written)
    }

    @Test
    fun aDeletedRecordSendsNothing() = runTest {
        val cardId = card("Share gone")
        val id = prayer(cardId, "Gone", LONG_DETAILS)
        store.delete(id)

        assertNull(launcher.prayer(id))

        cards.delete(cardId)

        assertNull(launcher.card(cardId))
        assertEquals(emptyList<String>(), written)
    }

    @Test
    fun theSystemCardSendsNothingAndItsPrayerIsShared() = runTest {
        assertEquals(true, database.listedCard(SYSTEM_CARD, isSessionUnlocked = false)?.card?.isSystem)
        val id = prayer(SYSTEM_CARD, "Quick one")

        assertNull(launcher.card(SYSTEM_CARD))
        assertEquals("Quick one", launcher.prayer(id)?.title)
    }

    @Test
    fun aCardWithNoUnansweredPrayerSendsNothing() = runTest {
        val id = card("Share empty")

        assertNull(launcher.card(id))
    }

    @Test
    fun aFileThatCannotBeWrittenThrows() = runTest {
        val id = prayer(card("Share unwritable"), "Unwritable", LONG_DETAILS)
        val launcher = ShareLauncher({ database }, folder.newFile("not-a-folder"))

        val failure = runCatching { launcher.prayer(id) }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
    }

    @Test
    fun theRowsOfferShareForTheUnprotectedCardsOnly() {
        val open = card("Rows open")
        val locked = card("Rows locked", CardProtectionMode.LockedVisible)
        val hidden = card("Rows hidden", CardProtectionMode.Hidden)

        assertEquals(setOf(open), launcher.shareableCardIds(listOf(open, locked, hidden, open, -1)))
    }

    /** A launcher over one shareable prayer, in place of a database. */
    private fun TestScope.fake(
        readPrayers: () -> List<Long> = { listOf(1L) },
        isShareable: (Long) -> Boolean = { true },
        build: () -> ShareItem? = { ShareItem("Peace", ShareItem.Content.Text("body")) },
    ) = ShareLauncher(
        readPrayers = { readPrayers().map { samplePrayer(it, "Peace", "Card") } },
        readCard = { null },
        readCardPrayers = { emptyList() },
        isShareable = isShareable,
        directory = folder.root,
        dispatcher = StandardTestDispatcher(testScheduler),
        buildPrayer = { checkNotNull(build()) },
        buildCard = { _, _ -> build() },
    )

    @Test
    fun aProtectionReadThatFailsLeavesShareOut() = runTest {
        val launcher = fake(isShareable = { if (it == 2L) throw IOException("no read") else true })

        assertEquals(setOf(1L, 3L), launcher.shareableCardIds(listOf(1L, 2L, 3L)))
    }

    @Test
    fun aPageButtonShowsForAShareableCardAndIsDisabledWithNothingToSend() = runTest {
        val record = samplePrayer(1, "Peace", "Card").record
        val card = checkNotNull(database.listedCard(SYSTEM_CARD, isSessionUnlocked = false)).card
        val own = card.copy(isSystem = false)

        assertEquals(ShareButton(isShown = true, isEnabled = true), fake().prayerButton(record))
        assertEquals(ShareButton(), fake(isShareable = { false }).prayerButton(record))
        assertEquals(ShareButton(isShown = true, isEnabled = true), fake().cardButton(own, false, listOf(record)))
        assertEquals(ShareButton(isShown = true), fake(build = { null }).cardButton(own, false, emptyList()))
        assertEquals(ShareButton(), fake().cardButton(own, true, listOf(record)))
        assertEquals(ShareButton(), fake().cardButton(card, false, listOf(record)))
    }

    @Test
    fun aPageButtonWhoseItemCannotBeBuiltIsDisabledAndSaysWhy() = runTest {
        val launcher = fake(build = { throw IOException("Too big") })
        val record = samplePrayer(1, "Peace", "Card").record

        assertEquals(
            ShareButton(isShown = true, failure = ChangeFailure("Too big")),
            launcher.prayerButton(record),
        )
    }

    @Test
    fun aSecondTapWhileAShareIsPreparedDoesNothing() = runTest {
        var reads = 0
        val launcher = fake(readPrayers = { reads++; listOf(1L) })
        var state = ShareState()
        val requests = ShareRequests(launcher, this, { state }, { state = it }, {})

        requests.prayer(1)
        requests.prayer(1)
        advanceUntilIdle()
        requests.prayer(1)
        advanceUntilIdle()

        assertEquals(1, reads)
        assertEquals(PendingShare.Text("Peace", "body"), state.pending)

        requests.opened()
        assertNull(state.pending)
        requests.prayer(1)
        advanceUntilIdle()
        assertEquals(2, reads)
    }

    @Test
    fun aTapWithNothingToSendReadsTheScreenAgain() = runTest {
        var state = ShareState()
        var rereads = 0
        val requests = ShareRequests(fake(isShareable = { false }), this, { state }, { state = it }, { rereads++ })

        requests.prayer(1)
        advanceUntilIdle()

        assertEquals(1, rereads)
        assertEquals(ShareState(), state)
    }

    @Test
    fun aTapWhoseShareCannotBeBuiltShowsTheFailure() = runTest {
        var state = ShareState()
        var rereads = 0
        val launcher = fake(build = { throw IOException("Disk full") })
        val requests = ShareRequests(launcher, this, { state }, { state = it }, { rereads++ })

        requests.prayer(1)
        advanceUntilIdle()

        assertEquals(ShareState(failure = ChangeFailure("Disk full")), state)
        assertEquals(0, rereads)
        requests.failureShown()
        assertEquals(ShareState(), state)
        assertFalse(folder.root.resolve("prayercards").exists())
    }
}
