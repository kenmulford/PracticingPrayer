package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthenticating
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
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

private fun List<PrayerListItem>.ids() = map { it.record.id }.toSet()

/** Answers every owner check with [outcome] and records the reason of each. */
private class CountingOwnerAuthenticator(
    var outcome: DeviceOwnerAuthOutcome = DeviceOwnerAuthOutcome.Success,
    private val onPrompt: () -> Unit = {},
) : DeviceOwnerAuthenticating {
    val reasons = mutableListOf<Int>()
    val calls get() = reasons.size

    override suspend fun authenticate(reason: Int): DeviceOwnerAuthOutcome {
        reasons += reason
        onPrompt()
        return outcome
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class PrayerTimeLauncherTests {
    // Gradle runs a module's tests from the module's directory.
    private val file = File.createTempFile("launcher", ".db").also {
        File("../../contracts/db/long-upgraded.db").copyTo(it, overwrite = true)
    }
    private val database = PrayerDatabase(file.path)
    private val preferences = AppPreferences(MemoryKeyValueStore()).also { it.archivedFolderId = ARCHIVED_BOX.toInt() }
    private val launcher = PrayerTimeLauncher(database)
    private val cards = CardMutations(database, preferences)
    private val store = PrayerStore(database)

    @After
    fun closeDatabase() {
        database.close()
        listOf("", "-journal", "-wal", "-shm").forEach { File(file.path + it).delete() }
    }

    private fun card(
        title: String,
        boxId: Long = 0,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = cards.create(CardDraft(title, boxId, protection), NOW).id

    private fun prayer(cardId: Long, title: String, tagIds: List<Long> = emptyList()) =
        store.create(PrayerDraft(cardId, title, tagIds = tagIds), NOW)

    private fun titles(scope: PrayerTimeScope, isSessionUnlocked: Boolean = false) =
        launcher.items(scope, isSessionUnlocked).map { it.record.title }

    @Test
    fun allHoldsTheActivePrayersOutsideArchivedCards() {
        val kept = card("Kept all")
        val archived = card("Archived all")
        val keptPrayer = prayer(kept, "kept")
        val answered = prayer(kept, "answered")
        val gone = prayer(archived, "gone")
        store.markAnswered(answered, now = NOW)
        cards.archive(archived, NOW, ownerVerified = false)

        val items = launcher.items(PrayerTimeScope.All)

        assertEquals(
            store.prayers(PrayerSegment.Active, isSessionUnlocked = false, includesArchived = false),
            items,
        )
        assertTrue(keptPrayer in items.ids())
        assertTrue(answered !in items.ids())
        assertTrue(gone !in items.ids())
    }

    @Test
    fun chosenCardsAndACollectionOrderByCardNameAndThenPrayerTitle() {
        val box = CollectionStore(database).create("Order collection", NOW).id
        val zulu = card("zulu order", box)
        val mike = card("Mike order", box)
        val alpha = card("alpha order", box)
        val locked = card("bravo order", box, CardProtectionMode.LockedVisible)
        val loose = card("november order")
        cards.setFavorite(zulu, true, NOW)
        val names = mapOf(zulu to "zulu", mike to "Mike", alpha to "alpha", locked to "bravo", loose to "november")
        names.forEach { (id, name) ->
            listOf("Beta", "amen").forEach { prayer(id, "$it $name") }
        }
        fun pairs(vararg of: String) = of.flatMap { listOf("amen $it", "Beta $it") }
        val chosen = PrayerTimeScope.Cards(names.keys)

        assertEquals(pairs("alpha", "Mike", "november", "zulu"), titles(chosen))
        assertEquals(pairs("alpha", "bravo", "Mike", "november", "zulu"), titles(chosen, isSessionUnlocked = true))
        assertEquals(pairs("alpha", "Mike", "zulu"), titles(PrayerTimeScope.Collection(box)))
        assertEquals(
            pairs("alpha", "bravo", "Mike", "zulu"),
            titles(PrayerTimeScope.Collection(box), isSessionUnlocked = true),
        )
    }

    @Test
    fun chosenCardsTakeArchivedAndSystemCards() {
        val archived = card("Archived chosen")
        val archivedPrayer = prayer(archived, "archived")
        cards.archive(archived, NOW, ownerVerified = false)
        val systemPrayer = prayer(SYSTEM_CARD, "system")

        val items = launcher.items(PrayerTimeScope.Cards(setOf(archived, SYSTEM_CARD)))

        assertTrue(items.ids().containsAll(listOf(archivedPrayer, systemPrayer)))
    }

    @Test
    fun tagsTakeAPrayerWithAnyChosenTagAndLeaveOutArchivedCards() {
        val tags = TagStore(database)
        val red = tags.createTag("Red launcher", "#C0392B", NOW).id
        val blue = tags.createTag("Blue launcher", "#2874A6", NOW).id
        val kept = card("Kept tags")
        val archived = card("Archived tags")
        val redPrayer = prayer(kept, "red", listOf(red))
        val bluePrayer = prayer(kept, "blue", listOf(blue))
        prayer(kept, "none")
        prayer(archived, "gone", listOf(red))
        cards.archive(archived, NOW, ownerVerified = false)

        val items = launcher.items(PrayerTimeScope.Tags(setOf(red, blue)))

        assertEquals(setOf(redPrayer, bluePrayer), items.ids())
    }

    @Test
    fun chosenPrayersKeepTheirOrderAndDropTheAnsweredAndProtected() {
        val open = card("Open prayers")
        val secret = card("Secret prayers", protection = CardProtectionMode.LockedVisible)
        val archived = card("Archived prayers")
        val first = prayer(open, "b")
        val second = prayer(open, "a")
        val answered = prayer(open, "answered")
        val hidden = prayer(secret, "secret")
        val filed = prayer(archived, "filed")
        store.markAnswered(answered, now = NOW)
        cards.archive(archived, NOW, ownerVerified = false)

        val items = launcher.items(PrayerTimeScope.Prayers(listOf(first, answered, hidden, filed, second)))

        assertEquals(listOf(first, filed, second), items.map { it.record.id })
        assertEquals(items, launcher.items(PrayerTimeScope.Overdue(listOf(first, answered, hidden, filed, second))))
    }

    @Test
    fun aCollectionLeavesOutSystemCardsAndArchivedCardsIsEmpty() {
        val archived = card("Archived collection")
        prayer(archived, "filed")
        cards.archive(archived, NOW, ownerVerified = false)
        prayer(SYSTEM_CARD, "system")

        assertTrue(launcher.items(PrayerTimeScope.Collection(ARCHIVED_BOX)).isEmpty())
        val inSystemBox = launcher.items(PrayerTimeScope.Collection(boxOf(SYSTEM_CARD)))
        assertTrue(inSystemBox.none { it.record.prayerCardId == SYSTEM_CARD })
    }

    private fun eligibleIds(search: String = "") =
        launcher.eligibleCards(search).flatMap { it.cards }.map { it.card.id }

    @Test
    fun eligibleCardsExcludeArchivedAndEmpty() {
        val kept = card("Kept eligible")
        val archived = card("Archived eligible")
        val empty = card("Empty eligible")
        val answeredOnly = card("Answered eligible")
        prayer(kept, "k")
        prayer(archived, "x")
        store.markAnswered(prayer(answeredOnly, "done"), now = NOW)
        cards.archive(archived, NOW, ownerVerified = false)

        val found = eligibleIds()

        assertTrue(kept in found)
        assertTrue(archived !in found)
        assertTrue(empty !in found)
        assertTrue(answeredOnly !in found)
        assertTrue(launcher.eligibleCards().none { it.box?.systemKey == "archived" })
    }

    @Test
    fun eligibleCardsLeaveOutSystemLockedAndHiddenCardsAlsoFromASearch() {
        val collections = CollectionStore(database)
        val hiddenBox = collections.create("Zeta hidden collection", NOW).id
        val inHidden = card("Zeta in hidden", hiddenBox)
        val locked = card("Zeta locked", protection = CardProtectionMode.LockedVisible)
        val hidden = card("Zeta hidden", protection = CardProtectionMode.Hidden)
        val open = card("Zeta open")
        listOf(inHidden, locked, hidden, open, SYSTEM_CARD).forEach { prayer(it, "eligible") }
        collections.setProtection(
            hiddenBox,
            protectAllCards = true,
            mode = CardProtectionMode.Hidden,
            now = NOW,
            ownerVerified = true,
        )

        for (search in listOf("", "zeta")) {
            val found = eligibleIds(search)
            assertTrue(open in found)
            assertTrue(listOf(inHidden, locked, hidden, SYSTEM_CARD).none { it in found })
            assertTrue(launcher.eligibleCards(search).none { it.boxId == hiddenBox })
        }
    }

    @Test
    fun eligibleCardsGoByCollectionWithFavoritesFirstAndMatchTheTrimmedName() {
        val collections = CollectionStore(database)
        val second = collections.create("yankee eligible", NOW).id
        val first = collections.create("Xray eligible", NOW).id
        collections.create("Whiskey eligible with no card", NOW)
        val inSecond = card("eligible sort second", second)
        val inFirst = card("eligible sort first", first)
        val beta = card("Eligible Sort beta")
        val amen = card("eligible sort amen")
        val favorite = card("eligible sort zulu")
        cards.setFavorite(favorite, true, NOW)
        listOf(inSecond, inFirst, beta, amen, favorite).forEach { prayer(it, "p") }

        val sections = launcher.eligibleCards("  ELIGIBLE sort ")

        assertEquals(listOf(0L, first, second), sections.map { it.boxId })
        assertEquals(listOf(favorite, amen, beta), sections.first().cards.map { it.card.id })
    }

    @Test
    fun theActivePrayersOfAListAreNoScopeWhenAllAreAnswered() {
        val card = card("Answered only")
        val answered = prayer(card, "answered")
        val active = prayer(card, "active")
        store.markAnswered(answered, now = NOW)
        val items = store.prayers(card)

        assertEquals(PrayerTimeScope.Prayers(listOf(active)), PrayerTimeScope.activePrayers(items))
        assertNull(PrayerTimeScope.activePrayers(items.filter { it.record.isAnswered }))
    }

    private fun TestScope.session(authenticator: DeviceOwnerAuthenticating) =
        ConfidentialSession(authenticator, this) {}

    private suspend fun TestScope.started(scope: PrayerTimeScope, session: ConfidentialSession) =
        launcher.items(scope, session, StandardTestDispatcher(testScheduler))

    private fun lockedCard(title: String, boxId: Long = 0) = card(title, boxId, CardProtectionMode.LockedVisible)

    private fun protectedCollection(name: String, mode: CardProtectionMode, fill: (Long) -> Unit): Long {
        val collections = CollectionStore(database)
        val box = collections.create(name, NOW).id
        fill(box)
        collections.setProtection(box, protectAllCards = true, mode = mode, now = NOW, ownerVerified = true)
        return box
    }

    @Test
    fun allPrayersPromptsOnEveryStartAlsoWhileTheSessionIsUnlocked() = runTest {
        val secret = prayer(lockedCard("Secret allScope"), "secret")
        val authenticator = CountingOwnerAuthenticator()
        val session = session(authenticator)

        assertTrue(secret in started(PrayerTimeScope.All, session).ids())
        assertEquals(1, authenticator.calls)
        assertTrue(session.isUnlocked.value)
        assertTrue(secret in started(PrayerTimeScope.All, session).ids())
        assertEquals(2, authenticator.calls)

        authenticator.outcome = DeviceOwnerAuthOutcome.Failed
        assertFalse(secret in started(PrayerTimeScope.All, session).ids())
        assertEquals(List(3) { R.string.start_prayer_time_with_protected }, authenticator.reasons)
        assertTrue(session.isUnlocked.value)
    }

    @Test
    fun aLockThatComesDuringTheCheckStartsTheUnprotectedPrayersAlone() = runTest {
        val open = prayer(card("Open relocked"), "open")
        val secret = prayer(lockedCard("Secret relocked"), "secret")
        var session: ConfidentialSession? = null
        var locksDuringTheCheck = false
        val authenticator = CountingOwnerAuthenticator(
            onPrompt = { if (locksDuringTheCheck) session?.relock() },
        )
        val checked = session(authenticator).also { session = it }
        checked.authenticate(R.string.show_confidential_cards)
        locksDuringTheCheck = true

        // First from an unlocked session, and then from the locked one that this leaves.
        repeat(2) {
            val items = started(PrayerTimeScope.All, checked).ids()

            assertTrue(open in items)
            assertFalse(secret in items)
        }
    }

    @Test
    fun aCancelledCheckStartsTheUnprotectedPrayersAloneAndStaysLocked() = runTest {
        val open = prayer(card("Open cancelled"), "open")
        val secret = prayer(lockedCard("Secret cancelled"), "secret")
        val authenticator = CountingOwnerAuthenticator(DeviceOwnerAuthOutcome.Failed)
        val session = session(authenticator)

        val items = started(PrayerTimeScope.All, session)

        assertEquals(launcher.items(PrayerTimeScope.All), items)
        assertTrue(open in items.ids())
        assertFalse(secret in items.ids())
        assertEquals(1, authenticator.calls)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aChoiceWithNoProtectedPrayerStartsWithNoPrompt() = runTest {
        val open = card("Open noPrompt")
        val prayer = prayer(open, "open")
        lockedCard("Secret noPrompt")
        val authenticator = CountingOwnerAuthenticator()
        val session = session(authenticator)
        session.authenticate(R.string.show_confidential_cards)
        authenticator.reasons.clear()

        val items = started(PrayerTimeScope.All, session)

        assertTrue(prayer in items.ids())
        assertEquals(0, authenticator.calls)
    }

    @Test
    fun aLockedCollectionStartPromptsWithNoActivePrayer() = runTest {
        val box = protectedCollection("Locked startNoActive", CardProtectionMode.LockedVisible) {
            store.markAnswered(prayer(card("Secret startNoActive", it), "done"), now = NOW)
        }

        val allowing = CountingOwnerAuthenticator()
        val thrown = runCatching { started(PrayerTimeScope.Collection(box), session(allowing)) }.exceptionOrNull()
        assertTrue("$thrown", thrown is PrayerTimeLauncherError.NoActivePrayers)
        assertEquals(1, allowing.calls)

        val failing = CountingOwnerAuthenticator(DeviceOwnerAuthOutcome.Failed)
        assertTrue(started(PrayerTimeScope.Collection(box), session(failing)).isEmpty())
        assertEquals(1, failing.calls)
    }

    @Test
    fun aLockedCollectionStartPromptsAndReturnsProtectedPrayers() = runTest {
        var secret = 0L
        val box = protectedCollection("Locked startProtected", CardProtectionMode.LockedVisible) {
            secret = prayer(card("Secret startProtected", it), "secret")
        }
        val authenticator = CountingOwnerAuthenticator()

        val items = started(PrayerTimeScope.Collection(box), session(authenticator))

        assertEquals(setOf(secret), items.ids())
        assertEquals(1, authenticator.calls)
    }

    @Test
    fun aLockedAllStartPromptsForALockedCardWithNoActivePrayer() = runTest {
        store.markAnswered(prayer(lockedCard("Secret allLockedAnswered"), "done"), now = NOW)
        val open = prayer(card("Open allLockedAnswered"), "open")
        val authenticator = CountingOwnerAuthenticator()

        val items = started(PrayerTimeScope.All, session(authenticator))

        assertTrue(open in items.ids())
        assertEquals(1, authenticator.calls)
    }

    @Test
    fun aLockedAllStartAsksNothingForAHiddenCollection() = runTest {
        var hidden = 0L
        protectedCollection("Hidden allHidden", CardProtectionMode.Hidden) {
            hidden = prayer(card("Secret allHidden", it), "hidden")
        }
        val authenticator = CountingOwnerAuthenticator()

        val items = started(PrayerTimeScope.All, session(authenticator))

        assertEquals(launcher.items(PrayerTimeScope.All).ids(), items.ids())
        assertFalse(hidden in items.ids())
        assertEquals(0, authenticator.calls)
    }

    @Test
    fun byTagsAsksNothingForALockedArchivedCard() = runTest {
        val tag = TagStore(database).createTag("tagsArchived", "#FF0000", NOW).id
        val open = prayer(card("Open tagsArchived"), "open", listOf(tag))
        val locked = lockedCard("Secret tagsArchived")
        store.markAnswered(prayer(locked, "done", listOf(tag)), now = NOW)
        cards.archive(locked, NOW, ownerVerified = false)
        val authenticator = CountingOwnerAuthenticator()

        val items = started(PrayerTimeScope.Tags(setOf(tag)), session(authenticator))

        assertEquals(setOf(open), items.ids())
        assertEquals(0, authenticator.calls)
    }

    @Test
    fun byTagsAsksForALockedCardWhateverItsTags() = runTest {
        val tag = TagStore(database).createTag("tagsUntagged", "#FF0000", NOW).id
        val open = prayer(card("Open tagsUntagged"), "open", listOf(tag))
        lockedCard("Secret tagsUntagged")
        val authenticator = CountingOwnerAuthenticator()

        val items = started(PrayerTimeScope.Tags(setOf(tag)), session(authenticator))

        assertEquals(setOf(open), items.ids())
        assertEquals(1, authenticator.calls)
    }

    @Test
    fun aLockedCardsStartPromptsForAMaskedCardWithNoActivePrayer() = runTest {
        val card = lockedCard("Secret cardsMasked")
        store.markAnswered(prayer(card, "done"), now = NOW)

        val allowing = CountingOwnerAuthenticator()
        val thrown = runCatching { started(PrayerTimeScope.Cards(setOf(card)), session(allowing)) }.exceptionOrNull()
        assertTrue("$thrown", thrown is PrayerTimeLauncherError.NoActivePrayers)
        assertEquals(1, allowing.calls)

        val failing = CountingOwnerAuthenticator(DeviceOwnerAuthOutcome.Failed)
        assertTrue(started(PrayerTimeScope.Cards(setOf(card)), session(failing)).isEmpty())
        assertEquals(1, failing.calls)
    }

    @Test
    fun aLockedCardsStartAsksNothingForUnmaskedCards() = runTest {
        val card = card("Open cardsUnmasked")
        val prayer = prayer(card, "p")
        lockedCard("Secret cardsUnmasked")
        val authenticator = CountingOwnerAuthenticator()

        val items = started(PrayerTimeScope.Cards(setOf(card)), session(authenticator))

        assertEquals(setOf(prayer), items.ids())
        assertEquals(0, authenticator.calls)
    }

    @Test
    fun chosenPrayersAskNothingWhileLocked() = runTest {
        val open = prayer(card("Open chosen"), "open")
        val secret = prayer(lockedCard("Secret chosen"), "secret")
        val authenticator = CountingOwnerAuthenticator()
        val session = session(authenticator)

        for (scope in listOf(
            PrayerTimeScope.Prayers(listOf(open, secret)),
            PrayerTimeScope.Overdue(listOf(open, secret)),
        )) {
            assertEquals(setOf(open), started(scope, session).ids())
        }
        assertEquals(0, authenticator.calls)
    }

    @Test
    fun aSystemCardNeverCountsAsAProtectedCardInReach() {
        database.write { connection ->
            connection.prepare(
                "UPDATE PrayerCard SET ProtectionMode = ${CardProtectionMode.LockedVisible.rawValue} " +
                    "WHERE Id = $SYSTEM_CARD",
            ).use { it.step() }
        }

        assertFalse(launcher.holdsMaskedUserCard(PrayerTimeScope.All))
        assertFalse(launcher.holdsMaskedUserCard(PrayerTimeScope.Cards(setOf(SYSTEM_CARD))))
    }

    @Test
    fun aReadThatFailsAfterTheCheckThrows() = runTest {
        prayer(lockedCard("Secret failsAfter"), "secret")
        val authenticator = CountingOwnerAuthenticator(
            onPrompt = { database.write { it.prepare("DROP TABLE PrayerRequest").use { drop -> drop.step() } } },
        )

        val result = runCatching { started(PrayerTimeScope.All, session(authenticator)) }

        assertTrue(result.isFailure)
        assertEquals(1, authenticator.calls)
    }

    private fun boxOf(cardId: Long): Long = database.read { connection ->
        connection.prepare("SELECT BoxId FROM PrayerCard WHERE Id = $cardId").use { row ->
            row.step()
            row.getLong(0)
        }
    }
}
