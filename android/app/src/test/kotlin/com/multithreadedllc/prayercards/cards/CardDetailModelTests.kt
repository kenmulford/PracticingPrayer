package com.multithreadedllc.prayercards.cards

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.sharing.ShareButton
import com.multithreadedllc.prayercards.sharing.ShareItem
import com.multithreadedllc.prayercards.sharing.ShareItemBuilder
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val CARD = 1L
private const val ARCHIVED = 9L
private val PRAYED = LocalDateTime.of(2026, 12, 3, 9, 30)

private fun card(
    id: Long = CARD,
    title: String = "Sarah Mitchell",
    boxId: Long = 0,
    isFavorite: Boolean = false,
    protection: CardProtectionMode = CardProtectionMode.Unprotected,
) = PrayerCardRecord(
    id = id,
    title = title,
    canNotify = false,
    prayerFrequency = PrayerFrequency.Weekly,
    isAnswered = false,
    isFavorite = isFavorite,
    isSystem = false,
    isImported = false,
    protectionMode = protection,
    boxId = boxId,
    preArchiveBoxId = null,
    systemKey = null,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private val PEACE = samplePrayer(1, "Peace for Eli", "Sarah Mitchell")
private val KNEE = samplePrayer(2, "Knee surgery", "Sarah Mitchell", answeredOn = LocalDate.of(2026, 12, 1))

/** Holds one person's cards and applies each write to them, so that the next read shows it. */
private class FakeCardDetailCalls(
    vararg cards: PrayerCardRecord,
    var boxes: List<CardBoxRecord> = emptyList(),
) : CardDetailCalls {
    var cards = cards.toList()
    var prayers = listOf(PEACE, KNEE)
    var prayed: LocalDateTime? = PRAYED
    val writes = mutableListOf<String>()
    val reads = mutableListOf<String>()
    var readFailure: Exception? = null
    var collectionsFailure: Exception? = null
    var writeFailure: Exception? = null

    /** Whether a move, an archive or an unarchive would take protection from the card. */
    var isLowering = false
    var loweringFailure: Exception? = null

    /** For each move, archive or unarchive written, whether it was told that the owner passed. */
    val verified = mutableListOf<Boolean>()

    /** Runs inside a write, before it returns. */
    var duringWrite: () -> Unit = {}

    /** Runs inside a card read of an unlocked session, before it returns. */
    var duringUnlockedRead: () -> Unit = {}

    private fun box(card: PrayerCardRecord) = boxes.firstOrNull { it.id == card.boxId }

    override fun cardList(isSessionUnlocked: Boolean): CardList {
        readFailure?.let { throw it }
        reads += "cards unlocked=$isSessionUnlocked"
        val sections = cards
            .filterNot { ProtectionPolicy.isHiddenWhileLocked(it, box(it), isSessionUnlocked) }
            .groupBy { it.boxId ?: 0 }
            .map { (boxId, inBox) ->
                val items = inBox.map { card ->
                    val masked = ProtectionPolicy.isAccessBlocked(card, box(card), isSessionUnlocked)
                    CardListItem(
                        card = if (masked) card.copy(title = ProtectionPolicy.maskedTitle) else card,
                        activePrayerCount = null,
                        previewTitles = emptyList(),
                        hasAnsweredPrayers = null,
                        isMasked = masked,
                    )
                }
                CardSection(boxId, boxes.firstOrNull { it.id == boxId }, items)
            }
        if (isSessionUnlocked) duringUnlockedRead()
        return CardList(sections, sections.sumOf { it.cards.size })
    }

    override fun collections(): List<CardBoxRecord> {
        collectionsFailure?.let { throw it }
        return boxes
    }

    override fun prayers(cardId: Long): List<PrayerListItem> {
        reads += "prayers $cardId"
        return prayers
    }

    override fun lastPrayed(cardId: Long): LocalDateTime? = prayed

    override fun archivedFolderId(): Long = ARCHIVED

    private fun write(line: String, change: () -> Unit = {}) {
        writeFailure?.let { throw it }
        writes += line
        change()
        duringWrite()
    }

    private fun changeCard(id: Long, change: (PrayerCardRecord) -> PrayerCardRecord) {
        cards = cards.map { if (it.id == id) change(it) else it }
    }

    override fun setFavorite(id: Long, isFavorite: Boolean, now: LocalDateTime) =
        write("favorite $id $isFavorite") { changeCard(id) { it.copy(isFavorite = isFavorite) } }

    private fun lowers(): Boolean {
        loweringFailure?.let { throw it }
        return isLowering
    }

    override fun moveLowersProtection(id: Long, boxId: Long) = lowers()

    override fun archiveLowersProtection(id: Long) = lowers()

    override fun unarchiveLowersProtection(id: Long) = lowers()

    override fun move(id: Long, boxId: Long, now: LocalDateTime, ownerVerified: Boolean) =
        write("move $id to $boxId") {
            verified += ownerVerified
            changeCard(id) { it.copy(boxId = boxId) }
        }

    override fun archive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        write("archive $id") {
            verified += ownerVerified
            changeCard(id) { it.copy(boxId = ARCHIVED, preArchiveBoxId = it.boxId) }
        }

    override fun unarchive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        write("unarchive $id") {
            verified += ownerVerified
            changeCard(id) { it.copy(boxId = it.preArchiveBoxId ?: 0) }
        }

    override fun delete(id: Long) = write("delete $id") { cards = cards.filterNot { it.id == id } }

    override fun markAnswered(prayerId: Long, now: LocalDateTime) = write("answered $prayerId")

    override fun markActive(prayerId: Long, now: LocalDateTime) = write("active $prayerId")

    override fun deletePrayer(prayerId: Long) =
        write("delete prayer $prayerId") { prayers = prayers.filterNot { it.record.id == prayerId } }
}

internal class CardDetailModelTests {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private var rebuilds = 0

    private var outcome = DeviceOwnerAuthOutcome.Success
    private val prompts = mutableListOf<Int>()

    /** While set, a prompt stays open until the test answers it. */
    private var prompt: CompletableDeferred<DeviceOwnerAuthOutcome>? = null

    /** The cards that a locked session hides. */
    private val hiddenCards = mutableSetOf<Long>()

    private val session by lazy {
        ConfidentialSession(
            { reason ->
                prompts += reason
                prompt?.await() ?: outcome
            },
            CoroutineScope(main.dispatcher),
            announce = {},
        )
    }

    private fun unlock() {
        session.toggle()
        main.idle()
        prompts.clear()
    }

    private fun shareLauncher(
        calls: CardDetailCalls,
        buildCard: (PrayerCardRecord, List<PrayerRequestRecord>) -> ShareItem? = ShareItemBuilder::card,
    ) = ShareLauncher(
        readPrayers = { calls.prayers(CARD) },
        readCard = { id -> calls.cardList(false).sections.flatMap { it.cards }.firstOrNull { it.card.id == id } },
        readCardPrayers = calls::prayers,
        isShareable = { true },
        directory = folder.root,
        dispatcher = main.dispatcher,
        buildCard = buildCard,
    )

    private fun model(
        calls: CardDetailCalls,
        savedState: SavedStateHandle = SavedStateHandle(),
        dispatcher: CoroutineDispatcher = main.dispatcher,
        launcher: ShareLauncher = shareLauncher(calls),
    ) = CardDetailModel(
        CARD,
        savedState,
        calls,
        { rebuilds++ },
        session,
        { it in hiddenCards },
        launcher,
        dispatcher = dispatcher,
    )

    private fun loaded(calls: CardDetailCalls, savedState: SavedStateHandle = SavedStateHandle()) =
        model(calls, savedState).also {
            it.reload()
            main.idle()
        }

    private val CardDetailModel.detail: CardDetail
        get() = (state.value.content as CardContent.Loaded).detail

    private fun CardDetailModel.settle(action: CardDetailModel.() -> Unit) {
        action()
        main.idle()
    }

    @Test
    fun theFirstReadIsAWaitUntilItReturns() {
        val model = model(FakeCardDetailCalls(card()))

        model.reload()

        assertEquals(CardContent.Loading, model.state.value.content)
    }

    @Test
    fun aLoadReadsTheCardItsCollectionItsPrayersAndTheLastPraying() {
        val calls = FakeCardDetailCalls(card(boxId = 3), boxes = listOf(collection(3, "Church")))

        val model = loaded(calls)

        assertEquals("Sarah Mitchell", model.detail.card.title)
        assertEquals("Church", model.detail.collectionName)
        assertEquals(PRAYED, model.detail.lastPrayed)
        assertEquals(listOf(PEACE, KNEE), model.detail.prayers)
        assertFalse(model.detail.isArchived)
        assertFalse(model.state.value.isClosed)
    }

    @Test
    fun aCardInNoCollectionNamesNone() {
        assertNull(loaded(FakeCardDetailCalls(card())).detail.collectionName)
    }

    @Test
    fun aMissingLockedOrHiddenCardClosesAtTheFirstReadWithoutReadingItsPrayers() {
        listOf(
            FakeCardDetailCalls(card(id = 2)),
            FakeCardDetailCalls(card(protection = CardProtectionMode.LockedVisible)),
            FakeCardDetailCalls(card(protection = CardProtectionMode.Hidden)),
        ).forEach { calls ->
            val model = loaded(calls)

            assertTrue(model.state.value.isClosed)
            assertEquals(CardContent.Loading, model.state.value.content)
            assertEquals(listOf("cards unlocked=false"), calls.reads)
        }
    }

    @Test
    fun aProtectedCardOpenedWhileUnlockedIsReadAndAHiddenOneIsMarked() {
        unlock()
        listOf(CardProtectionMode.LockedVisible to false, CardProtectionMode.Hidden to true)
            .forEach { (mode, isHidden) ->
                val calls = FakeCardDetailCalls(card(protection = mode))

                val model = loaded(calls)

                assertEquals("Sarah Mitchell", model.detail.card.title)
                assertEquals(isHidden, model.detail.isHidden)
                assertEquals("cards unlocked=true", calls.reads.first())
            }
    }

    @Test
    fun aCardIsMarkedProtectedAndHiddenByItsEffectiveMode() {
        unlock()
        val off = CardProtectionMode.Unprotected
        val locked = CardProtectionMode.LockedVisible
        val hidden = CardProtectionMode.Hidden
        val boxes = listOf(
            collection(3, "Men", protectAllCards = true, mode = locked),
            collection(4, "Secret", protectAllCards = true, mode = hidden),
        )
        // The card's collection and own mode, then whether it is protected and whether it is Hidden.
        listOf(
            Triple(0L to off, false, false),
            Triple(0L to locked, true, false),
            Triple(0L to hidden, true, true),
            Triple(3L to off, true, false),
            Triple(4L to off, true, true),
        ).forEach { (stored, isProtected, isHidden) ->
            val calls = FakeCardDetailCalls(card(boxId = stored.first, protection = stored.second), boxes = boxes)

            val model = loaded(calls)

            assertEquals("$stored", isProtected, model.detail.isProtected)
            assertEquals("$stored", isHidden, model.detail.isHidden)
        }
    }

    @Test
    fun aShownCardThatBecomesLockedByItsOwnSettingKeepsItsNameAndIsMarkedProtected() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        assertFalse(model.detail.isProtected)
        assertTrue(model.detail.shareButton.isShown)

        model.settle {
            calls.cards = listOf(card(protection = CardProtectionMode.LockedVisible))
            reload()
        }

        assertTrue(model.detail.isProtected)
        assertFalse(model.detail.shareButton.isShown)
        assertEquals("Sarah Mitchell", model.detail.card.title)
        assertEquals(listOf(PEACE, KNEE), model.detail.prayers)
    }

    @Test
    fun onlyAnUnprotectedCardOffersShare() {
        unlock()
        listOf(
            CardProtectionMode.Unprotected to true,
            CardProtectionMode.LockedVisible to false,
            CardProtectionMode.Hidden to false,
        ).forEach { (mode, offersShare) ->
            val model = loaded(FakeCardDetailCalls(card(protection = mode)))

            assertEquals("$mode", offersShare, model.detail.shareButton.isShown)
            assertEquals("$mode", offersShare, model.detail.shareButton.isEnabled)
        }
    }

    @Test
    fun theQuickAddCardOffersNoShare() {
        val model = loaded(FakeCardDetailCalls(card().copy(isSystem = true)))

        assertEquals(ShareButton(), model.detail.shareButton)
    }

    @Test
    fun aCardWithNoUnansweredPrayerShowsShareDisabled() {
        listOf(emptyList(), listOf(KNEE)).forEach { prayers ->
            val model = loaded(FakeCardDetailCalls(card()).also { it.prayers = prayers })

            assertEquals(ShareButton(isShown = true), model.detail.shareButton)
        }
    }

    @Test
    fun aShareThatCannotBeBuiltDisablesShareAndShowsTheFailure() {
        val calls = FakeCardDetailCalls(card())
        val model = model(calls, launcher = shareLauncher(calls) { _, _ -> throw IOException("Too big") })

        model.settle { reload() }

        assertFalse(model.detail.shareButton.isEnabled)
        assertEquals(ChangeFailure("Too big"), model.state.value.share.failure)
        model.shareFailureShown()
        assertNull(model.state.value.share.failure)
    }

    @Test
    fun aTapOnShareHoldsTheShareUntilTheSheetOpens() {
        val model = loaded(FakeCardDetailCalls(card()))

        model.settle { share() }
        assertEquals("Sarah Mitchell", model.state.value.share.pending?.title)
        model.shareOpened()
        assertNull(model.state.value.share.pending)

        model.settle { sharePrayer(PEACE.record.id) }
        assertEquals(PEACE.record.title, model.state.value.share.pending?.title)
    }

    @Test
    fun aTapOnShareOfACardProtectedSinceItWasReadSendsNothingAndReadsAgain() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.cards = listOf(card(protection = CardProtectionMode.LockedVisible))

        model.settle { share() }

        assertNull(model.state.value.share.pending)
        assertTrue(model.detail.isProtected)
    }

    @Test
    fun aLockReadsThePageAgainAndWithholdsAHiddenCollectionsName() {
        unlock()
        val secret = collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden)
        val model = loaded(FakeCardDetailCalls(card(boxId = 4), boxes = listOf(secret)))
        assertEquals("Secret", model.detail.collectionName)
        assertTrue(model.detail.isHidden)

        session.relock()
        main.idle()

        assertFalse(model.state.value.isClosed)
        assertEquals("", model.detail.collectionName)
        assertEquals("Sarah Mitchell", model.detail.card.title)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDroppedFromThePage() {
        unlock()
        val calls = FakeCardDetailCalls(card(protection = CardProtectionMode.LockedVisible))
        calls.duringUnlockedRead = { session.relock() }

        val model = loaded(calls)

        assertEquals(CardContent.Loading, model.state.value.content)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aFailedReadAfterALockKeepsThePageAndShowsTheError() {
        unlock()
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.readFailure = IllegalStateException("The disk is full")

        session.relock()
        main.idle()

        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
        assertEquals("Sarah Mitchell", model.detail.card.title)
    }

    @Test
    fun aShownCardThatIsNowLockedKeepsItsNameAndRows() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.boxes = listOf(collection(4, "Private", protectAllCards = true, mode = CardProtectionMode.LockedVisible))

        model.settle { calls.cards = listOf(card(boxId = 4)); reload() }

        assertFalse(model.state.value.isClosed)
        assertEquals("Sarah Mitchell", model.detail.card.title)
        assertEquals("Private", model.detail.collectionName)
        assertEquals(listOf(PEACE, KNEE), model.detail.prayers)
    }

    @Test
    fun aShownCardInAHiddenCollectionKeepsItsPageAndWithholdsTheName() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.boxes = listOf(collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden))
        calls.cards = listOf(card(boxId = 4))

        model.settle { reload() }

        assertFalse(model.state.value.isClosed)
        assertEquals("", model.detail.collectionName)
    }

    @Test
    fun aCardThatNoLongerExistsAtALaterReadCloses() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.cards = emptyList()

        model.settle { reload() }

        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aFailedFirstReadShowsItsMessageAndRetryReadsAgain() {
        val calls = FakeCardDetailCalls(card())
        calls.readFailure = IllegalStateException("The disk is full")
        val model = loaded(calls)

        assertEquals(CardContent.Failed("The disk is full"), model.state.value.content)
        assertNull(model.state.value.failure)

        calls.readFailure = null
        model.settle { retry() }

        assertEquals("Sarah Mitchell", model.detail.card.title)
    }

    @Test
    fun aFailedLaterReadKeepsThePageAndShowsTheError() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.readFailure = IllegalStateException("The disk is full")

        model.settle { reload() }

        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
        assertEquals("Sarah Mitchell", model.detail.card.title)

        model.failureShown()

        assertNull(model.state.value.failure)
    }

    @Test
    fun aSearchKeepsTheTitlesThatContainItInAnyCase() {
        val accented = samplePrayer(3, "Ren\u00e9 and family", "Sarah Mitchell")
        val prayers = listOf(PEACE, KNEE, accented)

        assertEquals(listOf(PEACE), matchingPrayers(prayers, "  PEACE "))
        assertEquals(listOf(KNEE), matchingPrayers(prayers, "surg"))
        assertEquals(listOf(accented), matchingPrayers(prayers, "rene\u0301"))
        assertEquals(emptyList<PrayerListItem>(), matchingPrayers(prayers, "zz"))
        // The card's name is not searched.
        assertEquals(emptyList<PrayerListItem>(), matchingPrayers(prayers, "Mitchell"))
        assertEquals(prayers, matchingPrayers(prayers, " \t "))
        assertEquals(prayers, matchingPrayers(prayers, ""))
    }

    @Test
    fun closingTheSearchClearsItsTextAndBothAreSaved() {
        val savedState = SavedStateHandle()
        val model = loaded(FakeCardDetailCalls(card()), savedState)

        model.openSearch()
        model.search("peace")

        val restored = model(FakeCardDetailCalls(card()), savedState)
        assertTrue(restored.state.value.isSearchOpen)
        assertEquals("peace", restored.searchText)

        model.closeSearch()

        assertFalse(model.state.value.isSearchOpen)
        assertEquals("", model.searchText)
        assertEquals("", model(FakeCardDetailCalls(card()), savedState).searchText)
    }

    @Test
    fun theAnsweredGroupStartsClosedAndStaysAsSaved() {
        val savedState = SavedStateHandle()
        val model = loaded(FakeCardDetailCalls(card()), savedState)
        assertFalse(model.state.value.isAnsweredExpanded)

        model.toggleAnswered()

        assertTrue(model.state.value.isAnsweredExpanded)
        assertTrue(model(FakeCardDetailCalls(card()), savedState).state.value.isAnsweredExpanded)
        model.toggleAnswered()
        assertFalse(model.state.value.isAnsweredExpanded)
    }

    @Test
    fun favoriteAndUnfavoriteWriteReadAgainAndSayWhich() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)

        model.settle { toggleFavorite() }

        assertTrue(model.detail.card.isFavorite)
        assertEquals(CardResult.Favorited, model.state.value.result)
        assertFalse(model.state.value.isClosed)
        assertFalse(model.state.value.isChanging)

        model.resultShown()
        model.settle { toggleFavorite() }

        assertFalse(model.detail.card.isFavorite)
        assertEquals(CardResult.Unfavorited, model.state.value.result)
        assertEquals(listOf("favorite 1 true", "favorite 1 false"), calls.writes)
        assertEquals(0, rebuilds)
    }

    @Test
    fun moveToListsThePersonsCollectionsByNameWithoutTheHiddenOnesWhileLocked() {
        val calls = FakeCardDetailCalls(
            card(),
            boxes = listOf(
                collection(1, "System", isSystem = true),
                collection(2, "work"),
                collection(3, "Private", protectAllCards = true, mode = CardProtectionMode.LockedVisible),
                collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden),
                collection(5, "Church"),
            ),
        )
        val model = loaded(calls)
        assertNull(model.state.value.moveChoices)

        model.settle { openMoveTo() }

        val choices = model.state.value.moveChoices.orEmpty()
        assertEquals(listOf("Church", "Private", "work"), choices.map { it.name })
        assertEquals(listOf(false, true, false), choices.map { it.isLocked })

        model.dismissMoveTo()

        assertNull(model.state.value.moveChoices)
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun anOpenMoveToSheetIsReadAgainAsLockedAfterTheProcessDied() {
        val savedState = SavedStateHandle()
        val secret = collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden)
        val calls = FakeCardDetailCalls(card(), boxes = listOf(collection(5, "Church"), secret))
        loaded(calls, savedState).settle { openMoveTo() }

        val restored = loaded(calls, savedState)

        assertEquals(listOf("Church"), restored.state.value.moveChoices?.map { it.name })
    }

    @Test
    fun aFailedReadOfTheCollectionsOpensNoSheet() {
        val calls = FakeCardDetailCalls(card())
        calls.collectionsFailure = IllegalStateException("The disk is full")
        val model = loaded(calls)

        model.settle { openMoveTo() }

        assertNull(model.state.value.moveChoices)
        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
    }

    @Test
    fun aMoveClosesTheSheetAndNamesTheCollectionAlsoForTheCurrentOne() {
        val calls = FakeCardDetailCalls(card(), boxes = listOf(collection(5, "Church")))
        val model = loaded(calls)
        model.settle { openMoveTo() }

        model.settle { move(5) }

        assertNull(model.state.value.moveChoices)
        assertEquals("Church", model.detail.collectionName)
        assertEquals(CardResult.Moved("Church"), model.state.value.result)

        model.settle { openMoveTo() }
        model.settle { move(5) }
        assertEquals(CardResult.Moved("Church"), model.state.value.result)

        model.settle { openMoveTo() }
        model.settle { move(0) }

        assertNull(model.detail.collectionName)
        assertEquals(CardResult.Moved(null), model.state.value.result)
        assertEquals(listOf("move 1 to 5", "move 1 to 5", "move 1 to 0"), calls.writes)
        assertEquals(3, rebuilds)
    }

    @Test
    fun archiveClosesThePage() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)

        model.settle { archive() }

        assertEquals(listOf("archive 1"), calls.writes)
        assertEquals(CardResult.Archived, model.state.value.result)
        assertTrue(model.state.value.isClosed)
        assertEquals(1, rebuilds)
    }

    @Test
    fun unarchiveKeepsThePage() {
        val calls = FakeCardDetailCalls(card(boxId = ARCHIVED))
        val model = loaded(calls)
        assertTrue(model.detail.isArchived)

        model.settle { unarchive() }

        assertFalse(model.detail.isArchived)
        assertFalse(model.state.value.isClosed)
        assertEquals(CardResult.Unarchived, model.state.value.result)
        assertEquals(1, rebuilds)
    }

    @Test
    fun deleteAsksFirstAndClosesThePageOnYes() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)

        model.requestDelete()
        assertTrue(model.state.value.isDeletingCard)
        model.dismissDelete()
        assertFalse(model.state.value.isDeletingCard)
        model.settle { confirmDelete() }
        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(0, rebuilds)

        model.requestDelete()
        model.settle { confirmDelete() }

        assertEquals(listOf("delete 1"), calls.writes)
        assertEquals(CardResult.Deleted, model.state.value.result)
        assertTrue(model.state.value.isClosed)
        assertFalse(model.state.value.isDeletingCard)
        assertEquals(1, rebuilds)
    }

    @Test
    fun aMarkWritesReadsAgainAndSaysWhich() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)

        model.settle { setAnswered(1, true) }
        assertEquals(CardResult.PrayerAnswered, model.state.value.result)

        model.settle { setAnswered(2, false) }
        assertEquals(CardResult.PrayerActive, model.state.value.result)
        assertEquals(listOf("answered 1", "active 2"), calls.writes)
        assertEquals(2, rebuilds)
    }

    @Test
    fun aPrayerDeleteAsksFirstAndRemovesTheRow() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)

        model.requestDeletePrayer(1)
        assertEquals(1L, model.state.value.deletingPrayerId)
        model.settle { confirmDeletePrayer() }

        assertNull(model.state.value.deletingPrayerId)
        assertEquals(listOf(KNEE), model.detail.prayers)
        assertEquals(CardResult.PrayerDeleted, model.state.value.result)
        assertEquals(1, rebuilds)
    }

    @Test
    fun aPageThatClosesDuringTheWriteStillAsksForTheRebuild() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.duringWrite = { model.viewModelScope.cancel() }

        model.settle { archive() }

        assertEquals(1, rebuilds)
    }

    @Test
    fun theDeleteQuestionsSurviveTheProcess() {
        val savedState = SavedStateHandle()
        val model = loaded(FakeCardDetailCalls(card()), savedState)
        model.requestDelete()
        model.requestDeletePrayer(2)

        val restored = loaded(FakeCardDetailCalls(card()), savedState)

        assertTrue(restored.state.value.isDeletingCard)
        assertEquals(2L, restored.state.value.deletingPrayerId)
    }

    @Test
    fun aLoweringChangeAsksAlsoWhileUnlockedAndWritesAfterAPass() {
        unlock()
        val calls = FakeCardDetailCalls(card(), boxes = listOf(collection(5, "Church")))
        calls.isLowering = true
        val model = loaded(calls)

        model.settle { move(5) }
        assertEquals(CardResult.Moved("Church"), model.state.value.result)
        model.settle { archive() }
        assertEquals(CardResult.Archived, model.state.value.result)
        assertTrue(model.state.value.isClosed)

        calls.cards = listOf(card(boxId = ARCHIVED))
        val archived = loaded(calls)
        archived.settle { unarchive() }
        assertEquals(CardResult.Unarchived, archived.state.value.result)

        assertEquals(List(3) { R.string.change_card_protection }, prompts)
        assertEquals(listOf("move 1 to 5", "archive 1", "unarchive 1"), calls.writes)
        assertEquals(listOf(true, true, true), calls.verified)
        assertEquals(3, rebuilds)
        assertTrue(session.isUnlocked.value)
    }

    @Test
    fun aCancelledOrFailedCheckWritesNothingSaysNothingAndKeepsThePage() {
        val calls = FakeCardDetailCalls(card(), boxes = listOf(collection(5, "Church")))
        calls.isLowering = true
        outcome = DeviceOwnerAuthOutcome.Failed
        val model = loaded(calls)
        model.settle { openMoveTo() }

        listOf<CardDetailModel.() -> Unit>({ move(5) }, { archive() }, { unarchive() }).forEach { change ->
            model.settle(change)

            assertNull(model.state.value.failure)
            assertNull(model.state.value.result)
            assertNull(model.state.value.moveChoices)
            assertFalse(model.state.value.isClosed)
            assertFalse(model.state.value.isChanging)
        }

        assertEquals(3, prompts.size)
        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(0, rebuilds)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aChangeThatLowersNothingRunsWithoutAPrompt() {
        val calls = FakeCardDetailCalls(card(), boxes = listOf(collection(5, "Church")))
        val model = loaded(calls)

        model.settle { move(5) }
        model.settle { archive() }

        assertEquals(emptyList<Int>(), prompts)
        assertEquals(listOf(false, false), calls.verified)
    }

    @Test
    fun aChangeTheWriteWouldRefuseAsksNothingAndShowsItsError() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        val refusal = IllegalStateException("No collection has the id 999")
        calls.loweringFailure = refusal
        calls.writeFailure = refusal

        listOf<CardDetailModel.() -> Unit>({ move(999) }, { archive() }, { unarchive() }).forEach { change ->
            model.settle(change)

            assertEquals(ChangeFailure("No collection has the id 999"), model.state.value.failure)
            assertNull(model.state.value.result)
            assertFalse(model.state.value.isClosed)
            model.failureShown()
        }
        assertEquals(emptyList<Int>(), prompts)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aWriteThatFailsAfterAPassedCheckShowsItsError() {
        val calls = FakeCardDetailCalls(card())
        calls.isLowering = true
        calls.writeFailure = IllegalStateException("The disk is full")
        val model = loaded(calls)

        model.settle { archive() }

        assertEquals(1, prompts.size)
        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
        assertFalse(model.state.value.isClosed)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aSecondChangeWhileThePromptIsOpenStartsNoPromptOrWrite() {
        val calls = FakeCardDetailCalls(card())
        calls.isLowering = true
        val answer = CompletableDeferred<DeviceOwnerAuthOutcome>()
        prompt = answer
        val model = loaded(calls)

        model.settle { archive() }
        assertTrue(model.state.value.isChanging)
        model.settle {
            archive()
            toggleFavorite()
            openMoveTo()
            requestDelete()
        }

        assertEquals(1, prompts.size)
        assertEquals(emptyList<String>(), calls.writes)
        assertNull(model.state.value.moveChoices)
        assertFalse(model.state.value.isDeletingCard)

        answer.complete(DeviceOwnerAuthOutcome.Success)
        main.idle()

        assertEquals(listOf("archive 1"), calls.writes)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun anAskedChangeRunsAlsoWhenThePageClosesUnderThePrompt() {
        val calls = FakeCardDetailCalls(card())
        calls.isLowering = true
        val answer = CompletableDeferred<DeviceOwnerAuthOutcome>()
        prompt = answer
        val model = loaded(calls)
        model.settle { archive() }

        model.viewModelScope.cancel()
        answer.complete(DeviceOwnerAuthOutcome.Success)
        main.idle()

        assertEquals(listOf("archive 1"), calls.writes)
        assertEquals(1, rebuilds)
    }

    @Test
    fun favoriteAndDeleteAskNoCheck() {
        val calls = FakeCardDetailCalls(card())
        calls.isLowering = true
        val model = loaded(calls)

        model.settle { toggleFavorite() }
        model.settle { requestDelete(); confirmDelete() }

        assertEquals(emptyList<Int>(), prompts)
        assertEquals(listOf("favorite 1 true", "delete 1"), calls.writes)
    }

    @Test
    fun theSheetListsEveryCollectionWithNoMarkWhileUnlocked() {
        unlock()
        val calls = FakeCardDetailCalls(
            card(),
            boxes = listOf(
                collection(1, "System", isSystem = true),
                collection(2, "work"),
                collection(3, "Private", protectAllCards = true, mode = CardProtectionMode.LockedVisible),
                collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden),
            ),
        )
        val model = loaded(calls)

        model.settle { openMoveTo() }

        assertEquals(listOf("Private", "Secret", "work"), model.state.value.moveChoices?.map { it.name })
        assertEquals(listOf(false, false, false), model.state.value.moveChoices?.map { it.isLocked })
    }

    @Test
    fun theSheetOffersNoOwnCollectionWhileLockedAndEveryOneIsHidden() {
        val secret = collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden)
        val model = loaded(FakeCardDetailCalls(card(), boxes = listOf(secret)))

        model.settle { openMoveTo() }

        assertEquals(emptyList<ListedCollection>(), model.state.value.moveChoices)
    }

    @Test
    fun anOpenSheetDropsWhatWasReadUnlockedBeforeTheLockedReadReturns() {
        unlock()
        val secret = collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden)
        val calls = FakeCardDetailCalls(card(), boxes = listOf(collection(5, "Church"), secret))
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = model(calls, dispatcher = io)
        fun settle() {
            repeat(3) {
                main.idle()
                io.scheduler.advanceUntilIdle()
            }
            main.idle()
        }
        model.reload()
        settle()
        model.openMoveTo()
        settle()
        assertEquals(listOf("Church", "Secret"), model.state.value.moveChoices?.map { it.name })

        session.relock()
        main.idle()

        assertEquals(emptyList<ListedCollection>(), model.state.value.moveChoices)
        settle()
        assertEquals(listOf("Church"), model.state.value.moveChoices?.map { it.name })
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDroppedFromTheSheet() {
        unlock()
        val secret = collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden)
        val calls = FakeCardDetailCalls(card(), boxes = listOf(secret))
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = model(calls, dispatcher = io)
        model.openMoveTo()
        main.idle()
        // The unlocked read ends, and the lock comes before its result lands.
        io.scheduler.advanceUntilIdle()
        session.relock()
        main.idle()
        io.scheduler.advanceUntilIdle()
        main.idle()

        assertTrue(model.state.value.moveChoices.orEmpty().isEmpty())
    }

    @Test
    fun aFailedReadForAnOpenSheetClosesIt() {
        unlock()
        val calls = FakeCardDetailCalls(card(), boxes = listOf(collection(5, "Church")))
        val model = loaded(calls)
        model.settle { openMoveTo() }
        calls.collectionsFailure = IllegalStateException("The disk is full")

        session.relock()
        main.idle()

        assertNull(model.state.value.moveChoices)
        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
    }

    @Test
    fun aMoveNamesAHiddenCollectionOnlyWhileUnlockedAndMarksTheResult() {
        unlock()
        val secret = collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden)
        val calls = FakeCardDetailCalls(card(), boxes = listOf(secret))
        val model = loaded(calls)
        model.settle { openMoveTo() }

        model.settle { move(4) }
        assertEquals(CardResult.Moved("Secret", namesHidden = true), model.state.value.result)

        // The app locks while the write runs.
        calls.duringWrite = { session.relock() }
        model.settle { move(4) }
        assertEquals(CardResult.Moved(""), model.state.value.result)
    }

    @Test
    fun theStoreAsksForTheOwnerBeforeALoweringMoveAndArchive() {
        val file = File.createTempFile("detail", ".db")
        File("../../contracts/db/long-upgraded.db").copyTo(file, overwrite = true)
        val database = PrayerDatabase(file.path)
        val preferences = AppPreferences(MemoryKeyValueStore()).also { it.archivedFolderId = 2 }
        try {
            val locked = CollectionStore(database).create("Detail Locked", PRAYED).id
            CollectionStore(database)
                .setProtection(locked, true, CardProtectionMode.LockedVisible, PRAYED, ownerVerified = false)
            val id = CardMutations(database, preferences).create(CardDraft("Detail Lowered", locked), PRAYED).id
            fun boxId() = database.read { PrayerCardRecord.fetch(it, id) }?.boxId
            unlock()
            val model = CardDetailModel(
                id,
                SavedStateHandle(),
                StoreCardDetailCalls({ database }, preferences),
                { rebuilds++ },
                session,
                { it in hiddenCards },
                ShareLauncher({ database }, folder.root),
                dispatcher = main.dispatcher,
            )
            model.settle { reload() }

            outcome = DeviceOwnerAuthOutcome.Failed
            model.settle { move(0) }
            model.settle { archive() }
            assertEquals(locked, boxId())
            assertEquals(0, rebuilds)

            outcome = DeviceOwnerAuthOutcome.Success
            model.settle { move(0) }
            assertEquals(0L, boxId())
            model.settle { move(locked) }
            model.settle { archive() }
            assertEquals(2L, boxId())
            assertEquals(4, prompts.size)
            assertEquals(3, rebuilds)
        } finally {
            database.close()
            listOf("", "-journal", "-wal", "-shm").forEach { File(file.path + it).delete() }
        }
    }

    @Test
    fun aFailedChangeShowsItsErrorAndNoResult() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.writeFailure = IllegalStateException("The disk is full")
        val changes = listOf<CardDetailModel.() -> Unit>(
            { toggleFavorite() },
            { requestDelete(); confirmDelete() },
            { setAnswered(1, true) },
            { requestDeletePrayer(1); confirmDeletePrayer() },
        )

        changes.forEach { change ->
            model.settle(change)

            assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
            assertNull(model.state.value.result)
            assertFalse(model.state.value.isClosed)
            model.failureShown()
        }
        assertFalse(model.detail.card.isFavorite)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aSecondChangeWaitsForNothingAndWritesNothing() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)

        model.toggleFavorite()
        assertTrue(model.state.value.isChanging)
        model.toggleFavorite()
        model.setAnswered(1, true)
        model.archive()
        model.requestDeletePrayer(1)
        main.idle()

        assertEquals(listOf("favorite 1 true"), calls.writes)
        assertNull(model.state.value.deletingPrayerId)
        assertFalse(model.state.value.isChanging)
    }

    @Test
    fun aCardArchivedInTheEditorClosesOnTheReturn() {
        val calls = FakeCardDetailCalls(card())
        val savedState = SavedStateHandle()
        loaded(calls, savedState).editingCard()
        calls.cards = listOf(card(boxId = ARCHIVED))

        // The model of a process that died while the editor covered the page.
        val restored = loaded(calls, savedState)

        assertTrue(restored.state.value.isClosed)
    }

    @Test
    fun aCardUnarchivedInTheEditorStaysOpen() {
        val calls = FakeCardDetailCalls(card(boxId = ARCHIVED))
        val model = loaded(calls)
        model.editingCard()
        calls.cards = listOf(card())

        model.settle { reload() }

        assertFalse(model.state.value.isClosed)
        assertFalse(model.detail.isArchived)
    }

    @Test
    fun anArchivedCardEditedAndStillArchivedStaysOpen() {
        val calls = FakeCardDetailCalls(card(boxId = ARCHIVED))
        val model = loaded(calls)
        model.editingCard()

        model.settle { reload() }

        assertFalse(model.state.value.isClosed)
    }

    @Test
    fun aCardThatIsArchivedElsewhereStaysOpen() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        calls.cards = listOf(card(boxId = ARCHIVED))

        model.settle { reload() }

        assertFalse(model.state.value.isClosed)
        assertTrue(model.detail.isArchived)
    }

    @Test
    fun aCardCanBePrayedWhileItHoldsAnActivePrayerWhateverTheSearchShows() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        model.openSearch()
        model.search("zz")
        assertTrue(model.detail.canPray)

        calls.prayers = listOf(KNEE)
        model.settle { reload() }
        assertFalse(model.detail.canPray)

        calls.prayers = emptyList()
        model.settle { reload() }
        assertFalse(model.detail.canPray)
    }

    @Test
    fun aLockClosesTheQuestionsAndTheSheetOfAProtectedCardWithNothingDone() {
        val calls = FakeCardDetailCalls(card())
        val model = loaded(calls)
        model.settle { openMoveTo() }
        model.requestDelete()
        model.requestDeletePrayer(1)
        hiddenCards += CARD

        session.relock()
        main.idle()
        model.confirmDelete()
        model.confirmDeletePrayer()
        main.idle()

        assertNull(model.state.value.moveChoices)
        assertFalse(model.state.value.isDeletingCard)
        assertNull(model.state.value.deletingPrayerId)
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun aLockLeavesTheQuestionAndTheSheetOfAnUnprotectedCard() {
        val model = loaded(FakeCardDetailCalls(card()))
        model.settle { openMoveTo() }
        model.requestDelete()

        session.relock()
        main.idle()

        assertNotNull(model.state.value.moveChoices)
        assertTrue(model.state.value.isDeletingCard)
    }
}
