package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.endedProcess
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private val TODAY = LocalDate.of(2026, 3, 9)

private const val CARD = 2L

private data class StoredPrayer(
    val draft: PrayerDraft,
    val answeredOn: LocalDateTime? = null,
)

/** The store's calls, in place of a database. */
private class FakePrayerEditorStore : PrayerEditorStore {
    val prayers = mutableMapOf<Long, StoredPrayer>()
    val cardNames = mutableMapOf(CARD to "Sarah Mitchell", 3L to "Church")
    var tagRecords = listOf(tag(1, "Health"), tag(2, "Family"))
    val calls = mutableListOf<String>()
    val drafts = mutableListOf<PrayerDraft>()

    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    var markFailure: Exception? = null
    var duringCreate: () -> Unit = {}

    private var nextId = 100L

    /** The cards that a locked read leaves out, with their prayers. */
    val protectedCards = mutableSetOf<Long>()

    /** The session flag of each read of a prayer, a card's name or the tags. */
    val sessionFlags = mutableListOf<Boolean>()

    /** Runs inside a read of a prayer, before it returns. */
    var duringRead: () -> Unit = {}

    override fun prayer(id: Long, isSessionUnlocked: Boolean): PrayerListItem? {
        sessionFlags += isSessionUnlocked
        duringRead()
        readFailure?.let { throw it }
        val stored = prayers[id] ?: return null
        if (!isSessionUnlocked && stored.draft.prayerCardId in protectedCards) return null
        return PrayerListItem(
            record = record(id, stored),
            cardTitle = cardNames[stored.draft.prayerCardId].orEmpty(),
            tagIds = stored.draft.tagIds,
        )
    }

    override fun cardName(id: Long, isSessionUnlocked: Boolean): String? {
        sessionFlags += isSessionUnlocked
        readFailure?.let { throw it }
        return cardNames[id]?.takeIf { isSessionUnlocked || id !in protectedCards }
    }

    override fun tags(isSessionUnlocked: Boolean): List<PrayerTagRecord> {
        sessionFlags += isSessionUnlocked
        readFailure?.let { throw it }
        return tagRecords
    }

    override fun create(draft: PrayerDraft, now: LocalDateTime): Long {
        calls += "create"
        writeFailure?.let { throw it }
        val id = nextId++
        drafts += draft
        prayers[id] = StoredPrayer(draft)
        duringCreate()
        return id
    }

    override fun update(id: Long, draft: PrayerDraft, now: LocalDateTime) {
        calls += "update"
        writeFailure?.let { throw it }
        drafts += draft
        prayers[id] = prayers.getValue(id).copy(draft = draft)
    }

    override fun markAnswered(id: Long, answeredDate: LocalDateTime, now: LocalDateTime) {
        calls += "markAnswered"
        markFailure?.let { throw it }
        prayers[id] = prayers.getValue(id).copy(answeredOn = answeredDate)
    }

    override fun markActive(id: Long, now: LocalDateTime) {
        calls += "markActive"
        markFailure?.let { throw it }
        prayers[id] = prayers.getValue(id).copy(answeredOn = null)
    }

    override fun delete(id: Long) {
        calls += "delete"
        writeFailure?.let { throw it }
        prayers.remove(id)
    }
}

/** Settings with nothing stored, so every value reads as its default. */
private class DefaultSettings : KeyValueStore {
    override fun get(key: String): Any? = null

    override fun putBoolean(key: String, value: Boolean) = Unit

    override fun putInt(key: String, value: Int) = Unit

    override fun putString(key: String, value: String) = Unit
}

private fun tag(id: Long, name: String) =
    PrayerTagRecord(id, name, "#505050", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)

private fun record(id: Long, stored: StoredPrayer) = PrayerRequestRecord(
    id = id,
    prayerCardId = stored.draft.prayerCardId,
    title = stored.draft.title,
    details = stored.draft.details,
    canNotify = false,
    prayerFrequency = PrayerFrequency.Weekly,
    isAnswered = stored.answeredOn != null,
    answeredAtTicks = stored.answeredOn?.ticks,
    notifyHour = 9,
    notifyMinute = 0,
    notifyDayOfWeek = -1,
    notifyDayOfMonth = -1,
    notifyDateTicks = null,
    isImported = false,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PrayerEditorModelTests {
    private val dispatcher = StandardTestDispatcher()
    private val store = FakePrayerEditorStore()
    private val announced = mutableListOf<Int>()

    /** For each rebuild asked for, the store's calls made before it. */
    private val rebuilds = mutableListOf<List<String>>()
    private var rebuildFailure: Exception? = null

    /** For each shown reminder removed: its prayer, and the store's calls and rebuilds made before it. */
    private val removals = mutableListOf<Triple<Long, List<String>, Int>>()

    private val session = newSession()

    private fun newSession() = ConfidentialSession(
        authenticator = { DeviceOwnerAuthOutcome.Success },
        scope = CoroutineScope(dispatcher),
        announce = {},
    )

    @Before
    fun replaceTheMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun restoreTheMainDispatcher() = Dispatchers.resetMain()

    private fun unloaded(
        prayerId: Long? = null,
        cardId: Long? = null,
        savedState: SavedStateHandle = SavedStateHandle(),
        session: ConfidentialSession = this.session,
    ) = PrayerEditorModel(
        prayerId = prayerId,
        cardId = cardId,
        store = store,
        session = session,
        hidesCard = { it in store.protectedCards },
        hidesPrayer = { id -> store.prayers[id]?.let { it.draft.prayerCardId in store.protectedCards } ?: true },
        savedState = savedState,
        announce = { announced += it },
        preferences = AppPreferences(DefaultSettings()),
        reconcile = {
            rebuilds += store.calls.toList()
            rebuildFailure?.let { throw it }
        },
        removeShownReminder = { removals += Triple(it, store.calls.toList(), rebuilds.size) },
        clock = Clock.fixed(TODAY.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC),
        ioDispatcher = dispatcher,
    )

    private fun editor(
        prayerId: Long? = null,
        cardId: Long? = null,
        savedState: SavedStateHandle = SavedStateHandle(),
        session: ConfidentialSession = this.session,
    ) = unloaded(prayerId, cardId, savedState, session).also {
        it.load()
        settle()
    }

    private fun settle() = dispatcher.scheduler.advanceUntilIdle()

    private fun unlock() {
        session.toggle()
        settle()
    }

    private fun PrayerEditorModel.type(title: String, details: String? = null) {
        this.title.setTextAndPlaceCursorAtEnd(title)
        if (details != null) this.details.setTextAndPlaceCursorAtEnd(details)
    }

    private val PrayerEditorModel.current get() = state.value

    private val PrayerEditorModel.isChanged get() = current.isChanged(title.text, details.text)

    private val PrayerEditorModel.canSave get() = current.canSave(title.text)

    private fun PrayerEditorModel.saveAndSettle() {
        save()
        settle()
    }

    private fun stored(
        title: String,
        details: String? = null,
        tagIds: List<Long> = emptyList(),
        answeredOn: LocalDate? = null,
    ): Long {
        val id = 7L
        store.prayers[id] = StoredPrayer(
            PrayerDraft(prayerCardId = CARD, title = title, details = details, tagIds = tagIds),
            answeredOn?.atStartOfDay(),
        )
        return id
    }

    @Test
    fun aNewEditorWithoutACardCannotSave() {
        val model = editor()

        assertEquals("", model.title.text.toString())
        assertEquals("", model.details.text.toString())
        assertFalse(model.current.isAnswered)
        assertEquals(emptySet<Long>(), model.current.tagIds)
        assertNull(model.current.cardId)
        model.type("No card")
        assertFalse(model.canSave)
        model.saveAndSettle()
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aPassedCardIsPreselectedAndCountsAsNoChange() {
        val model = editor(cardId = CARD)

        assertEquals(CARD, model.current.cardId)
        assertEquals("Sarah Mitchell", model.current.cardName)
        assertFalse(model.isChanged)
        assertFalse(model.canSave)
        model.type("Typed")
        assertTrue(model.isChanged)
        assertTrue(model.canSave)
    }

    @Test
    fun aPassedCardThatMayNotBeShownIsNotPreselected() {
        val model = editor(cardId = 99)

        assertNull(model.current.cardId)
        assertNull(model.current.cardName)
        assertFalse(model.isChanged)
    }

    @Test
    fun anExistingPrayerLoadsItsStoredValuesAndIsUnchanged() {
        val id = stored("Loaded", "Notes", tagIds = listOf(2), answeredOn = TODAY.minusDays(3))
        val loading = unloaded(prayerId = id)
        assertEquals(PrayerEditorPhase.Loading, loading.current.phase)
        assertFalse(loading.canSave)

        loading.load()
        settle()

        assertEquals(PrayerEditorPhase.Ready, loading.current.phase)
        assertEquals("Loaded", loading.title.text.toString())
        assertEquals("Notes", loading.details.text.toString())
        assertEquals(CARD, loading.current.cardId)
        assertEquals("Sarah Mitchell", loading.current.cardName)
        assertTrue(loading.current.isAnswered)
        assertEquals(TODAY.minusDays(3), loading.current.answeredOn)
        assertEquals(listOf("Family"), loading.current.tagNames)
        assertFalse(loading.isChanged)
        loading.type("Loaded, then edited")
        assertTrue(loading.isChanged)
        loading.type("Loaded")
        assertFalse(loading.isChanged)
    }

    @Test
    fun anAnsweredCreateStoresTheDayTheTrimmedTitleAndTheDetailsAsTyped() {
        val model = editor(cardId = CARD)
        model.type("  Answered create \n", "  as typed  ")
        model.setAnswered(true)
        model.setAnsweredOn(TODAY.minusDays(1))
        model.selectTags(setOf(2, 1))

        model.saveAndSettle()

        val prayer = store.prayers.values.single()
        assertEquals("Answered create", prayer.draft.title)
        assertEquals("  as typed  ", prayer.draft.details)
        assertEquals(listOf(1L, 2L), prayer.draft.tagIds)
        assertEquals(TODAY.minusDays(1).atStartOfDay(), prayer.answeredOn)
        assertEquals(listOf("create", "markAnswered"), store.calls)
        assertEquals(listOf(R.string.prayer_saved), announced)
        assertTrue(model.current.isFinished)
        assertFalse(model.canSave)
    }

    @Test
    fun blankDetailsAreStoredAsNone() {
        val model = editor(cardId = CARD)
        model.type("Blank details", " \n\u00A0")

        model.saveAndSettle()

        assertNull(store.drafts.single().details)
    }

    @Test
    fun turningAnsweredOffMakesThePrayerActive() {
        val id = stored("Back to active", answeredOn = TODAY.minusDays(3))
        val model = editor(prayerId = id)
        model.setAnswered(false)

        model.saveAndSettle()

        assertNull(store.prayers.getValue(id).answeredOn)
        assertEquals(listOf("update", "markActive"), store.calls)
    }

    @Test
    fun saveAndAddAnotherKeepsTheCardAndEmptiesTheRest() {
        val model = editor(cardId = CARD)
        model.selectCard(3, "Church")
        model.type("First", "Notes")
        model.setAnswered(true)
        model.setAnsweredOn(TODAY.minusDays(2))
        model.selectTags(setOf(1))

        model.saveAndAddAnother()
        settle()

        assertEquals("", model.title.text.toString())
        assertEquals("", model.details.text.toString())
        assertFalse(model.current.isAnswered)
        assertEquals(TODAY, model.current.answeredOn)
        assertEquals(emptySet<Long>(), model.current.tagIds)
        assertEquals(3L, model.current.cardId)
        assertEquals("Church", model.current.cardName)
        assertEquals(1, model.current.clearings)
        assertFalse(model.isChanged)
        assertFalse(model.current.isFinished)
        assertEquals(listOf(R.string.prayer_saved), announced)

        model.type("Second")
        model.saveAndSettle()

        assertEquals(listOf("First", "Second"), store.prayers.values.map { it.draft.title })
        assertEquals(2, rebuilds.size)
    }

    @Test
    fun saveAndAddAnotherKeepsTextTypedWhileItRuns() {
        val model = editor(cardId = CARD)
        model.type("First", "Notes")
        store.duringCreate = { model.type("Second", "More") }

        model.saveAndAddAnother()
        settle()

        assertEquals("Second", model.title.text.toString())
        assertEquals("More", model.details.text.toString())
        assertTrue(model.isChanged)
    }

    @Test
    fun aDeleteRemovesThePrayerAndAnnouncesIt() {
        val id = stored("Deleted")
        val model = editor(prayerId = id)

        model.delete()
        settle()

        assertTrue(store.prayers.isEmpty())
        assertEquals(listOf(R.string.prayer_deleted), announced)
        assertTrue(model.current.isFinished)
        assertEquals(listOf(listOf("delete")), rebuilds)
    }

    @Test
    fun aSaveAsksForOneRebuildAfterEveryWriteOfIt() {
        val model = editor(cardId = CARD)
        model.type("Heal")
        model.setAnswered(true)

        model.saveAndSettle()

        assertEquals(listOf(listOf("create", "markAnswered")), rebuilds)
    }

    @Test
    fun aSaveOfAStoredPrayerAsksForOneRebuild() {
        val model = editor(prayerId = stored("Stored"))
        model.type("Changed")

        model.saveAndSettle()

        assertEquals(listOf(listOf("update")), rebuilds)
    }

    @Test
    fun aSaveOfAStoredPrayerRemovesItsShownReminderAfterTheWritesAndBeforeTheRebuild() {
        val id = stored("Stored")
        val model = editor(prayerId = id)
        model.setAnswered(true)

        model.saveAndSettle()

        assertEquals(listOf(Triple(id, listOf("update", "markAnswered"), 0)), removals)
    }

    @Test
    fun aNewPrayerHasNoShownReminderToRemove() {
        val model = editor(cardId = CARD)
        model.type("First")
        model.saveAndAddAnother()
        settle()
        model.type("Second")

        model.saveAndSettle()

        assertEquals(emptyList<Triple<Long, List<String>, Int>>(), removals)
    }

    @Test
    fun aFailedRebuildAfterASaveShowsItsErrorAndASecondSaveMakesNoSecondPrayer() {
        val model = editor(cardId = CARD)
        model.type("Stored")
        rebuildFailure = IOException("The alarms were not set")

        model.saveAndSettle()

        assertEquals(ChangeFailure("The alarms were not set"), model.current.failure)
        assertFalse(model.current.isFinished)
        assertFalse(model.current.isBusy)
        assertEquals("Stored", store.prayers.values.single().draft.title)
        assertEquals(emptyList<Int>(), announced)

        rebuildFailure = null
        model.saveAndSettle()

        assertEquals(1, store.prayers.size)
        assertEquals(listOf("create", "update"), store.calls)
        assertTrue(model.current.isFinished)
    }

    @Test
    fun aFailedRebuildAfterADeleteShowsItsErrorWithThePrayerGone() {
        val model = editor(prayerId = stored("Deleted"))
        rebuildFailure = IOException("The alarms were not set")

        model.delete()
        settle()

        assertEquals(ChangeFailure("The alarms were not set"), model.current.failure)
        assertTrue(store.prayers.isEmpty())
        assertFalse(model.current.isFinished)
    }

    @Test
    fun aMissingPrayerIsNotFoundAndNothingIsWritten() {
        val model = editor(prayerId = 404)

        assertEquals(PrayerEditorPhase.NotFound, model.current.phase)
        model.type("Nothing")
        assertFalse(model.canSave)
        assertFalse(model.isChanged)
        model.saveAndSettle()
        model.delete()
        settle()
        assertEquals(emptyList<String>(), store.calls)
        assertNull(model.current.failure)
    }

    @Test
    fun theDraftCarriesNoImportFlag() {
        val model = editor(cardId = CARD)
        model.type("No import")

        model.saveAndSettle()

        assertNull(store.drafts.single().isImported)
    }

    @Test
    fun aFailedMarkThenARetryLeavesOnePrayer() {
        val model = editor(cardId = CARD)
        model.type("First try")
        model.setAnswered(true)
        store.markFailure = IOException("The disk is full")

        model.saveAndSettle()

        assertEquals(ChangeFailure("The disk is full"), model.current.failure)
        assertFalse(model.current.isFinished)
        assertEquals(emptyList<Int>(), announced)
        assertEquals("First try", model.title.text.toString())
        assertEquals(emptyList<List<String>>(), rebuilds)

        store.markFailure = null
        model.dismissFailure()
        model.type("Second try", "More")
        model.setAnswered(false)
        model.saveAndSettle()

        val prayer = store.prayers.values.single()
        assertEquals("Second try", prayer.draft.title)
        assertEquals("More", prayer.draft.details)
        assertNull(prayer.answeredOn)
        assertEquals(listOf("create", "markAnswered", "update"), store.calls)
        assertEquals(1, rebuilds.size)
    }

    @Test
    fun aRetryOfSaveAndAddAnotherUpdatesThePrayerAlreadyCreated() {
        val model = editor(cardId = CARD)
        model.type("Retried")
        model.setAnswered(true)
        store.markFailure = IOException()
        model.saveAndAddAnother()
        settle()
        assertEquals(ChangeFailure(null), model.current.failure)
        assertEquals("Retried", model.title.text.toString())

        store.markFailure = null
        model.saveAndAddAnother()
        settle()

        assertEquals(1, store.prayers.size)
        assertEquals(listOf("create", "markAnswered", "update", "markAnswered"), store.calls)
    }

    @Test
    fun aRetryAfterProcessDeathUpdatesThePrayerAlreadyCreated() {
        val model = editor(cardId = CARD)
        model.type("Before")
        model.setAnswered(true)
        store.markFailure = IOException()
        model.saveAndSettle()

        store.markFailure = null
        val restored = editor(cardId = CARD, savedState = endedProcess(model.savedValues()))
        assertEquals("Before", restored.title.text.toString())
        restored.type("After")
        assertTrue(restored.current.isAnswered)
        restored.saveAndSettle()

        assertEquals("After", store.prayers.values.single().draft.title)
    }

    @Test
    fun aRestoredEditorKeepsItsEditsOverTheStoredPrayer() {
        val id = stored("Stored")
        val model = editor(prayerId = id)
        model.selectCard(3, "Church")
        model.setAnswered(true)
        model.selectTags(setOf(1))
        model.type("Typed", "Typed notes")
        settle()

        val restored = editor(prayerId = id, savedState = endedProcess(model.savedValues()))

        assertEquals(PrayerEditorPhase.Ready, restored.current.phase)
        assertEquals("Typed", restored.title.text.toString())
        assertEquals("Typed notes", restored.details.text.toString())
        assertTrue(restored.isChanged)
        assertEquals(3L, restored.current.cardId)
        assertEquals("Church", restored.current.cardName)
        assertTrue(restored.current.isAnswered)
        assertEquals(listOf("Health"), restored.current.tagNames)
        assertEquals("Stored", restored.current.opened.title)
    }

    @Test
    fun aTitleEmptiedAfterAFailureTurnsSaveOffAndLeavesThePrayer() {
        val model = editor(cardId = CARD)
        model.type("Created")
        model.setAnswered(true)
        store.markFailure = IOException()
        model.saveAndSettle()
        store.markFailure = null

        model.type("  ")

        assertFalse(model.canSave)
        model.saveAndSettle()
        model.saveAndAddAnother()
        settle()
        assertEquals("Created", store.prayers.values.single().draft.title)
        assertEquals(listOf("create", "markAnswered"), store.calls)
    }

    @Test
    fun aSecondSaveWhileOneRunsWritesNothing() {
        val model = editor(cardId = CARD)
        model.type("Once")

        model.save()
        assertTrue(model.current.isBusy)
        assertFalse(model.canSave)
        model.save()
        model.saveAndAddAnother()
        settle()
        model.saveAndSettle()

        assertEquals(listOf("create"), store.calls)
    }

    @Test
    fun aSaveFinishesWhenTheEditorIsClosedWhileItRuns() {
        val model = unloaded(cardId = CARD)
        val owner = ViewModelStore()
        ViewModelProvider.create(owner, viewModelFactory { initializer { model } })[PrayerEditorModel::class]
        model.load()
        settle()
        model.type("Closed")
        model.setAnswered(true)
        store.duringCreate = { owner.clear() }

        model.saveAndSettle()

        assertEquals(listOf("create", "markAnswered"), store.calls)
        assertEquals(listOf(R.string.prayer_saved), announced)
        assertEquals(1, rebuilds.size)
    }

    @Test
    fun aFailedDeleteShowsItsErrorAndKeepsTheEditorOpen() {
        val id = stored("Kept")
        val model = editor(prayerId = id)
        store.writeFailure = IOException("Locked")

        model.delete()
        settle()

        assertEquals(ChangeFailure("Locked"), model.current.failure)
        assertFalse(model.current.isFinished)
        assertFalse(model.current.isBusy)
        assertEquals(emptyList<Int>(), announced)
        assertEquals("Kept", model.title.text.toString())
        assertEquals(emptyList<List<String>>(), rebuilds)
    }

    @Test
    fun aFailedFirstReadOfAPrayerIsNotFoundWithItsError() {
        val id = stored("Unread")
        store.readFailure = IOException("Unreadable")

        val model = editor(prayerId = id)

        assertEquals(PrayerEditorPhase.NotFound, model.current.phase)
        assertEquals(ChangeFailure("Unreadable"), model.current.failure)
        assertFalse(model.canSave)
    }

    @Test
    fun aFailedReadForANewPrayerShowsItsErrorAndKeepsTheFields() {
        store.readFailure = IOException("Unreadable")

        val model = editor(cardId = CARD)

        assertEquals(PrayerEditorPhase.Ready, model.current.phase)
        assertEquals(ChangeFailure("Unreadable"), model.current.failure)
        model.type("Still usable")
        model.selectCard(3, "Church")
        assertTrue(model.canSave)
    }

    @Test
    fun aTagCreatedInThePickerIsNamed() {
        val model = editor(cardId = CARD)
        store.tagRecords = store.tagRecords + tag(3, "Grief")

        model.selectTags(setOf(3))
        settle()

        assertEquals(listOf("Grief"), model.current.tagNames)
        assertTrue(model.isChanged)
    }

    @Test
    fun anUnlockedEditorLoadsAProtectedPrayer() {
        val id = stored("Protected", "Notes", tagIds = listOf(2))
        store.protectedCards += CARD
        unlock()

        val model = editor(prayerId = id)

        assertEquals(PrayerEditorPhase.Ready, model.current.phase)
        assertEquals("Protected", model.title.text.toString())
        assertEquals("Notes", model.details.text.toString())
        assertEquals("Sarah Mitchell", model.current.cardName)
        assertEquals(listOf("Family"), model.current.tagNames)
        assertTrue("${store.sessionFlags}", store.sessionFlags.all { it })
    }

    @Test
    fun anUnlockedEditorNamesAPassedProtectedCard() {
        store.protectedCards += CARD
        unlock()

        val model = editor(cardId = CARD)

        assertEquals(CARD, model.current.cardId)
        assertEquals("Sarah Mitchell", model.current.cardName)
    }

    @Test
    fun aFirstReadThatALockOvertakesIsReadAgainLocked() {
        val id = stored("Protected", "Notes")
        store.protectedCards += CARD
        unlock()
        store.duringRead = { if (session.isUnlocked.value) session.relock() }

        val model = editor(prayerId = id)

        assertEquals(PrayerEditorPhase.NotFound, model.current.phase)
        assertEquals("", model.title.text.toString())
        assertEquals("", model.details.text.toString())
        assertEquals(false, store.sessionFlags.last())
    }

    @Test
    fun aLockOrUnlockAfterTheFirstReadOverwritesNoField() {
        val id = stored("Protected", "Notes")
        store.protectedCards += CARD
        unlock()
        val model = editor(prayerId = id)
        model.type("Typed", "Typed notes")
        val reads = store.sessionFlags.size

        session.relock()
        settle()
        unlock()

        assertEquals(PrayerEditorPhase.Ready, model.current.phase)
        assertEquals("Typed", model.title.text.toString())
        assertEquals("Typed notes", model.details.text.toString())
        assertEquals(reads, store.sessionFlags.size)
    }

    @Test
    fun aRestoredEditorOfAPrayerProtectedSinceItWasSavedIsNotFoundWithNothingRestored() {
        val id = stored("Protected", "Notes", tagIds = listOf(2))
        val model = editor(prayerId = id)
        model.setAnswered(true)
        val saved = model.savedValues()
        assertFalse(saved.toString().contains("Sarah Mitchell"))
        store.protectedCards += CARD

        val restored = unloaded(prayerId = id, savedState = endedProcess(saved), session = newSession())
        assertEquals(PrayerEditorPhase.Loading, restored.current.phase)
        assertNull(restored.current.cardName)
        restored.load()
        settle()

        assertEquals(PrayerEditorPhase.NotFound, restored.current.phase)
        assertNull(restored.current.cardId)
        assertNull(restored.current.cardName)
        assertFalse(restored.current.isAnswered)
        assertEquals(emptySet<Long>(), restored.current.tagIds)
        assertEquals("", restored.title.text.toString())
        assertEquals("", restored.details.text.toString())
        restored.type("Typed over it")
        assertFalse(restored.canSave)
        assertFalse(restored.isChanged)
    }

    @Test
    fun aRestoredEditorThatCannotBeCheckedShowsNoRestoredField() {
        val id = stored("Stored")
        val saved = editor(prayerId = id).savedValues()
        store.readFailure = IOException("Unreadable")

        val restored = editor(prayerId = id, savedState = endedProcess(saved))

        assertEquals(PrayerEditorPhase.NotFound, restored.current.phase)
        assertEquals(ChangeFailure("Unreadable"), restored.current.failure)
        assertNull(restored.current.cardName)
    }

    @Test
    fun aRestoredNewPrayerOnACardProtectedSinceItWasSavedClosesBeforeAnyOfItShows() {
        val model = editor(cardId = CARD)
        model.type("Typed", "Typed notes")
        val saved = model.savedValues()
        store.protectedCards += CARD

        val restored = unloaded(cardId = CARD, savedState = endedProcess(saved), session = newSession())
        assertEquals(PrayerEditorPhase.Loading, restored.current.phase)
        restored.load()
        settle()

        assertTrue(restored.current.isFinished)
        assertEquals(PrayerEditorPhase.Loading, restored.current.phase)
        assertNull(restored.current.cardName)
    }

    @Test
    fun aRestoredNewPrayerOnAnOpenCardShowsOnceItsCardIsChecked() {
        val saved = editor(cardId = CARD).savedValues()

        val restored = editor(cardId = CARD, savedState = endedProcess(saved), session = newSession())

        assertFalse(restored.current.isFinished)
        assertEquals(PrayerEditorPhase.Ready, restored.current.phase)
        assertEquals("Sarah Mitchell", restored.current.cardName)
    }

    @Test
    fun aRestoredUnchangedEditorIsUnchanged() {
        val id = stored("Stored", "Notes")

        val restored = editor(prayerId = id, savedState = endedProcess(editor(prayerId = id).savedValues()))

        assertFalse(restored.isChanged)
        assertTrue(restored.canSave)
    }

    @Test
    fun anEditorOfAProtectedPrayerSavesOnlyTheCloseMarker() {
        val id = stored("Protected", "Notes", tagIds = listOf(2))
        store.protectedCards += CARD
        unlock()
        val model = editor(prayerId = id)
        model.type("Typed", "Typed notes")

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aNewPrayerOnAProtectedCardSavesOnlyTheCloseMarker() {
        store.protectedCards += CARD
        unlock()
        val model = editor(cardId = CARD)
        model.type("Typed")

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aPickedCardCountsAsProtectedUntilItsReadAnswers() {
        val model = editor()
        model.type("Typed")

        model.selectCard(3, "Church")
        assertEquals(CloseMarker, model.savedValues())

        settle()
        assertEquals("Typed", model.savedValues()["title"])
    }

    @Test
    fun aPickedProtectedCardKeepsTheEditorOnTheCloseMarker() {
        store.protectedCards += 3L
        val model = editor()
        model.type("Typed")

        model.selectCard(3, "Church")
        settle()

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aSaveInFlightSavesOnlyTheCloseMarkerAndSoDoesTheSavedEditor() {
        val model = editor(cardId = CARD)
        model.type("Once")

        model.save()
        assertEquals(CloseMarker, model.savedValues())
        settle()

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aFailedSaveSavesTheTypedTextAgain() {
        val model = editor(cardId = CARD)
        model.type("Kept", "Notes")
        store.writeFailure = IOException()

        model.saveAndSettle()

        assertEquals("Kept", model.savedValues()["title"])
        assertEquals("Notes", model.savedValues()["details"])
    }

    @Test
    fun aFormClearedBySaveAndAddAnotherIsSavedCleared() {
        val model = editor(cardId = CARD)
        model.type("First", "Notes")

        model.saveAndAddAnother()
        settle()

        val restored = editor(cardId = CARD, savedState = endedProcess(model.savedValues()))
        assertEquals("", restored.title.text.toString())
        assertEquals("", restored.details.text.toString())
        assertFalse(restored.isChanged)
    }

    @Test
    fun anEditorRestoredFromTheCloseMarkerClosesAndShowsNothing() {
        val id = stored("Stored")

        val restored = editor(prayerId = id, savedState = endedProcess(CloseMarker))

        assertTrue(restored.current.isFinished)
        assertEquals(PrayerEditorPhase.Loading, restored.current.phase)
        assertEquals("", restored.title.text.toString())
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aMaskedTapPicksTheCardByNameAndKeepsTheTypedText() {
        store.protectedCards += 3
        val model = editor(cardId = CARD)
        model.type("Typed", "Typed notes")
        model.picker.open()

        model.picker.pickMasked(3)
        settle()

        assertEquals(3L, model.current.cardId)
        assertEquals("Church", model.current.cardName)
        assertEquals("Typed", model.title.text.toString())
        assertEquals("Typed notes", model.details.text.toString())
        assertFalse(model.picker.isOpen.value)
        assertEquals(listOf(R.string.confidential_cards_unlocked), announced)
    }

    private fun lock() {
        session.relock()
        settle()
    }

    @Test
    fun aLockClosesTheEditorOfAProtectedPrayerAndNothingIsWritten() {
        val model = editor(prayerId = stored("Healing"))
        model.type("Typed before the lock")
        store.protectedCards += CARD

        lock()
        model.saveAndSettle()
        model.delete()
        settle()

        assertTrue(model.current.isFinished)
        assertEquals(emptyList<String>(), store.calls)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aLockClosesTheEditorOfAMissingPrayer() {
        val model = editor(prayerId = stored("Healing"))
        store.prayers.clear()

        lock()

        assertTrue(model.current.isFinished)
    }

    @Test
    fun aLockClosesANewPrayerWithAProtectedCardPicked() {
        val model = editor()
        model.selectCard(3, "Church")
        model.type("Typed before the lock")
        store.protectedCards += 3L

        lock()
        model.saveAndSettle()

        assertTrue(model.current.isFinished)
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aLockLeavesAnUnprotectedEditorWithItsTypedText() {
        val model = editor(cardId = CARD)
        model.type("Typed before the lock")

        lock()

        assertFalse(model.current.isFinished)
        assertEquals("Typed before the lock", model.title.text.toString())
        assertTrue(model.canSave)
    }

    @Test
    fun aLockLeavesANewEditorWithNoCardOpen() {
        val model = editor()
        store.protectedCards += CARD

        lock()

        assertFalse(model.current.isFinished)
    }
}
