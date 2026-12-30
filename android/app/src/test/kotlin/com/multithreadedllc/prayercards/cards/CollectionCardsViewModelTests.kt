package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionCardsViewModelTests {
    @get:Rule
    internal val main = MainDispatcherRule()

    private val cardsOf = mutableMapOf<Long, List<CardListItem>>()
    private var collections = emptyList<CardBoxRecord>()
    private var cardFailure: Exception? = null
    private var collectionFailure: Exception? = null
    private val unlockedReads = mutableListOf<Boolean>()

    /** Runs as a card read is about to return what it found. */
    private var duringCardRead: () -> Unit = {}

    /** What a locked read finds, where that differs from what an unlocked one does. */
    private var lockedCardsOf: Map<Long, List<CardListItem>>? = null

    private val session by lazy {
        ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(main.dispatcher), announce = {})
    }

    private fun unlock() {
        session.toggle()
        main.idle()
    }

    private val sarah = listItem("Sarah", id = 1)
    private val david = listItem("David", id = 2)

    private fun model(id: Long) = CollectionCardsViewModel(
        collectionId = id,
        readCards = { isSessionUnlocked ->
            unlockedReads += isSessionUnlocked
            cardFailure?.let { throw it }
            val found = lockedCardsOf?.takeUnless { isSessionUnlocked } ?: cardsOf
            val sections = found.map { (boxId, cards) -> CardSection(boxId, box = null, cards) }
            CardList(sections, totalMatchCount = sections.sumOf { it.cards.size }).also { duringCardRead() }
        },
        readCollections = {
            collectionFailure?.let { throw it }
            collections
        },
        session = session,
        ioDispatcher = main.dispatcher,
    )

    private fun read(id: Long) = model(id).also {
        it.reload()
        main.idle()
    }

    @Test
    fun nothingIsShownAsReadBeforeTheFirstReadReturns() {
        val model = model(7)
        main.idle()

        assertEquals(CollectionCardsState(), model.state.value)
    }

    @Test
    fun aCollectionOfThePersonShowsItsNameAndItsCards() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(sarah)
        cardsOf[8] = listOf(david)

        val model = read(7)

        assertEquals(
            CollectionCardsState(name = "Church", isUserCollection = true, cards = listOf(sarah)),
            model.state.value,
        )
    }

    @Test
    fun aCollectionWithNoSectionHasNoCards() {
        collections = listOf(collection(7, "Church"))

        assertEquals(emptyList<CardListItem>(), read(7).state.value.cards)
    }

    @Test
    fun looseCardsAreShownWithoutReadingTheCollections() {
        collectionFailure = IllegalStateException("Not read")
        cardsOf[LOOSE_CARDS_ID] = listOf(sarah)

        val model = read(LOOSE_CARDS_ID)

        assertEquals(CollectionCardsState(isLooseCards = true, cards = listOf(sarah)), model.state.value)
    }

    @Test
    fun looseCardsWithNoCardNeverClose() {
        assertEquals(
            CollectionCardsState(isLooseCards = true, cards = emptyList()),
            read(LOOSE_CARDS_ID).state.value,
        )
    }

    @Test
    fun aSystemCollectionAndArchivedCardsAreNotThePersons() {
        collections = listOf(
            collection(1, "System", isSystem = true),
            collection(2, "Archived Cards").copy(systemKey = "archived"),
        )

        for (box in collections) {
            val state = read(box.id).state.value

            assertEquals(box.name, state.name)
            assertEquals(false, state.isUserCollection)
            assertEquals(emptyList<CardListItem>(), state.cards)
        }
    }

    @Test
    fun aCollectionThatIsNotThereIsGone() {
        assertEquals(CollectionCardsState(isGone = true), read(7).state.value)
    }

    @Test
    fun aLockedOrAHiddenCollectionIsGoneAndUnnamed() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            collections = listOf(collection(7, "Kept apart", protectAllCards = true, mode = mode))
            cardsOf[7] = listOf(sarah)

            assertEquals(CollectionCardsState(isGone = true), read(7).state.value)
        }
    }

    @Test
    fun aCollectionThatBecomesProtectedLosesItsName() {
        collections = listOf(collection(7, "Church"))
        val model = read(7)

        collections = listOf(
            collection(7, "Church", protectAllCards = true, mode = CardProtectionMode.Hidden),
        )
        model.reload()
        main.idle()

        assertEquals(CollectionCardsState(isGone = true), model.state.value)
    }

    @Test
    fun aFailedReadKeepsTheNameAndDoesNotClose() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(sarah)
        val model = read(7)

        for (failCards in listOf(true, false)) {
            cardFailure = IllegalStateException("Disk").takeIf { failCards }
            collectionFailure = IllegalStateException("Disk").takeUnless { failCards }
            model.reload()
            main.idle()

            assertEquals(true, model.state.value.hasFailed)
            assertEquals("Church", model.state.value.name)
            assertEquals(false, model.state.value.isGone)
        }
    }

    @Test
    fun retryReadsAgain() {
        collections = listOf(collection(7, "Church"))
        cardFailure = IllegalStateException("Disk")
        val model = read(7)
        assertEquals(CollectionCardsState(hasFailed = true), model.state.value)

        cardFailure = null
        cardsOf[7] = listOf(sarah)
        model.reload()
        main.idle()

        assertEquals(
            CollectionCardsState(name = "Church", isUserCollection = true, cards = listOf(sarah)),
            model.state.value,
        )
    }

    @Test
    fun anOlderReadNeverReplacesANewerOne() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(sarah)
        val model = model(7)
        duringCardRead = {
            duringCardRead = {}
            cardsOf[7] = listOf(david)
            model.reload()
        }

        val shown = statesOf(model) { model.reload() }

        assertEquals(listOf(null, listOf(david)), shown.map { it.cards })
    }

    @Test
    fun anOlderReadThatFailsShowsNoError() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(david)
        val model = model(7)
        duringCardRead = {
            duringCardRead = {}
            model.reload()
            throw IllegalStateException("Disk")
        }

        val shown = statesOf(model) { model.reload() }

        assertEquals(listOf(false, false), shown.map { it.hasFailed })
        assertEquals(listOf(david), shown.last().cards)
    }

    /** Every state [model] takes while [action] and the reads it starts run. */
    private fun statesOf(model: CollectionCardsViewModel, action: () -> Unit): List<CollectionCardsState> {
        val states = mutableListOf<CollectionCardsState>()
        val watcher = CoroutineScope(UnconfinedTestDispatcher(main.dispatcher.scheduler))
        watcher.launch { model.state.collect { states += it } }
        action()
        main.idle()
        watcher.cancel()
        return states
    }

    @Test
    fun aCollectionOfThePersonIsPrayedAsACollection() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(listItem("Sarah", id = 1, active = 2))

        assertEquals(PrayerTimeScope.Collection(7), read(7).state.value.prayScope)
    }

    @Test
    fun looseCardsSystemAndArchivedCardsPrayEveryCardTheyList() {
        collections = listOf(
            collection(1, "System", isSystem = true),
            collection(2, "Archived Cards").copy(systemKey = "archived"),
        )
        val quickAdd = listItem("Quick Add", id = 1, active = 1).let { it.copy(card = it.card.copy(isSystem = true)) }

        for (box in listOf(LOOSE_CARDS_ID, 1L, 2L)) {
            cardsOf[box] = listOf(quickAdd, listItem("Masked", id = 2, isMasked = true))

            assertEquals(PrayerTimeScope.Cards(setOf(1, 2)), read(box).state.value.prayScope)
        }
    }

    @Test
    fun aPageWithNothingToPrayOffersNoScope() {
        collections = listOf(collection(7, "Church"))
        val quickAdd = listItem("Quick Add", active = 1).let { it.copy(card = it.card.copy(isSystem = true)) }
        val nothing = listOf(
            emptyList(),
            listOf(sarah),
            listOf(listItem("Masked", active = 1, isMasked = true)),
        )

        for (cards in nothing + listOf(listOf(quickAdd))) {
            cardsOf[7] = cards
            assertNull(read(7).state.value.prayScope)
        }
        for (cards in nothing) {
            cardsOf[LOOSE_CARDS_ID] = cards
            assertNull(read(LOOSE_CARDS_ID).state.value.prayScope)
        }
    }

    @Test
    fun aFailedReadTakesTheScopeAway() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(listItem("Sarah", active = 1))
        val model = read(7)

        cardFailure = IllegalStateException("Disk")
        model.reload()
        main.idle()

        assertNull(model.state.value.prayScope)
    }

    @Test
    fun eachReadTakesTheSessionsLockState() {
        collections = listOf(collection(7, "Church"))
        read(7)

        unlock()

        assertEquals(listOf(false, true), unlockedReads)
    }

    @Test
    fun aProtectedCollectionStaysOpenWhileUnlockedAndLeavesWhenTheAppLocks() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            collections = listOf(collection(7, "Kept apart", protectAllCards = true, mode = mode))
            cardsOf[7] = listOf(sarah)
            session.relock()
            unlock()

            val model = read(7)

            assertEquals("Kept apart", model.state.value.name)
            assertEquals(listOf(sarah), model.state.value.cards)
            assertEquals(false, model.state.value.isGone)

            session.relock()
            main.idle()

            assertEquals(CollectionCardsState(isGone = true), model.state.value)
        }
    }

    @Test
    fun aHiddenCardIsMarkedByItsOwnSettingOrByItsCollections() {
        val own = sarah.copy(card = sarah.card.copy(protectionMode = CardProtectionMode.Hidden))
        collections = listOf(
            collection(7, "Church"),
            collection(8, "Kept apart", protectAllCards = true, mode = CardProtectionMode.Hidden),
        )
        cardsOf[7] = listOf(own, david)
        cardsOf[8] = listOf(david)
        cardsOf[LOOSE_CARDS_ID] = listOf(own, david)
        unlock()

        assertEquals(setOf(own.card.id), read(7).state.value.hiddenIds)
        assertEquals(setOf(david.card.id), read(8).state.value.hiddenIds)
        assertEquals(setOf(own.card.id), read(LOOSE_CARDS_ID).state.value.hiddenIds)
    }

    @Test
    fun aLockDropsTheUnlockedRowsBeforeTheLockedReadReturns() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(listItem("Sarah", id = 1, active = 1))
        val masked = listItem("Protected", id = 1, isMasked = true)
        lockedCardsOf = mapOf(7L to listOf(masked))
        unlock()
        val model = read(7)
        var duringLockedRead: CollectionCardsState? = null
        duringCardRead = { duringLockedRead = model.state.value }

        session.relock()
        main.idle()

        assertEquals(CollectionCardsState(isDroppedByLock = true), duringLockedRead)
        assertEquals(listOf(masked), model.state.value.cards)
        assertNull(model.state.value.prayScope)
        assertEquals(false, model.state.value.canSelect)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(sarah)
        lockedCardsOf = mapOf(7L to listOf(david))
        val model = read(7)
        duringCardRead = { if (unlockedReads.last()) session.relock() }

        val shown = statesOf(model) { session.toggle() }

        assertEquals(false, shown.any { it.cards == listOf(sarah) })
        assertEquals(listOf(david), model.state.value.cards)
    }

    @Test
    fun aFailedReadAfterALockShowsNoNameAndNoCard() {
        collections = listOf(collection(7, "Church"))
        cardsOf[7] = listOf(sarah)
        unlock()
        val model = read(7)
        cardFailure = IllegalStateException("Disk")

        session.relock()
        main.idle()

        assertEquals(CollectionCardsState(hasFailed = true, isDroppedByLock = true), model.state.value)
    }

    @Test
    fun aTapOnAMaskedCardOpensItAfterTheUnlock() {
        collections = listOf(collection(7, "Church"))
        val model = read(7)

        model.protectedOpen.ask(sarah.card.id, R.string.open_protected_card)
        main.idle()

        assertEquals(sarah.card.id, model.protectedOpen.id.value)
    }
}
