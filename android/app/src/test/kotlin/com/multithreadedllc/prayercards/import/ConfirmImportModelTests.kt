package com.multithreadedllc.prayercards.`import`

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.cards.LOOSE_CARDS_ID
import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.SavedValuesKey
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.`import`.ImportResolver
import com.multithreadedllc.prayercards.prayerkit.`import`.TextSelectionParser
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareDecodeResult
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.prayers.QuickAddEntry
import com.multithreadedllc.prayercards.prayers.QuickAddTo
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val GENERAL = 1L
private const val SAMPLE = "Sample Prayer Entry 1"
private const val DRAFT_FILE = "confirm-import-draft.json"

private val NOW = LocalDateTime.of(2026, 3, 5, 12, 0)
private val MONTH_AND_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private val PAYLOAD = SharePayload.Card("Shared", listOf(SharedPrayer(SAMPLE, null), SharedPrayer("New One", null)))

/** The first and last prayers are both on General, with one that is not between them. */
private val SAMPLE_AGAIN = SAMPLE.uppercase()
private val TWO_ON_CARD =
    SharePayload.Card("Shared", PAYLOAD.requests + SharedPrayer(SAMPLE_AGAIN, null))

@OptIn(ExperimentalCoroutinesApi::class)
internal class ConfirmImportModelTests {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    // Gradle runs a module's tests from the module's directory.
    private val file = File.createTempFile("confirm-import", ".db").also {
        File("../../contracts/db/long-upgraded.db").copyTo(it, overwrite = true)
    }
    private val database = PrayerDatabase(file.path)

    private val session = ConfidentialSession(
        authenticator = { DeviceOwnerAuthOutcome.Success },
        scope = CoroutineScope(main.dispatcher),
        announce = {},
    )
    private val saved = mutableListOf<Int>()
    private val savedCards = mutableListOf<SavedImportCard>()

    private fun newDrafts() = ConfirmImportDrafts(
        folder = { folder.root },
        scope = CoroutineScope(main.dispatcher),
        ioDispatcher = main.dispatcher,
        now = { NOW },
        formatter = { MONTH_AND_DAY },
    )

    private val drafts = newDrafts()

    @After
    fun closeDatabase() {
        database.close()
        file.delete()
    }

    @Test
    fun seedsEntriesAndDefaultTitle() {
        val model = open()

        assertEquals("Shared", model.cardTitle)
        assertEquals(listOf(SAMPLE, "New One"), model.titles)
        assertFalse(model.current.isChanged(model.cardTitle))
    }

    @Test
    fun `Opens on New Card and Existing Card starts with no card`() {
        val model = open()

        assertEquals(QuickAddTo.NewCard, model.current.addTo)
        assertNull(model.current.selectedCardId)
        model.form.chooseAddTo(QuickAddTo.ExistingCard)
        settle()

        assertNull(model.current.selectedCardId)
        assertNull(model.current.pickedCardTitle)
        assertFalse(model.canSave)
    }

    @Test
    fun `A single prayer title starts Card Title`() {
        val model = open(SharePayload.Request(SharedPrayer("Safe travel", null)))

        assertEquals("Safe travel", model.cardTitle)
    }

    @Test
    fun `Curly quotes in the title become straight`() {
        val model = open(SharePayload.Card("\u201CJo\u2019s\u201D \u2018Family\u2019", emptyList()))

        assertEquals("\"Jo's\" 'Family'", model.cardTitle)
    }

    @Test
    fun `A blank shared title falls back to the default`() {
        for (title in listOf("", " \n\t ")) {
            assertEquals("Imported Mar 5", open(SharePayload.Card(title, emptyList())).cardTitle)
        }
    }

    @Test
    fun `A text selection without a header keeps the default title`() {
        val parsed = TextSelectionParser.parse("Mom's surgery\nDad's new job", NOW, MONTH_AND_DAY)
        val shared = SharePayload.Card(parsed.suggestedCardTitle, parsed.prayers)

        val model = open(shared, cardTitle = parsed.suggestedCardTitle)

        assertEquals("Imported Mar 5", model.cardTitle)
    }

    @Test
    fun `A handed-in title wins over the payload title`() {
        assertEquals("Church Family", open(cardTitle = "Church Family").cardTitle)
    }

    @Test
    fun `The card link fixture starts with its title`() {
        val link = File("../../contracts/share/card.url").readText().trim()
        val decoded = ShareCodec.decode(link) as ShareDecodeResult.Payload

        assertEquals("Family", open(decoded.payload).cardTitle)
    }

    @Test
    fun `Saving the untouched form creates a card with the whole trimmed title`() {
        val long = "Family ".repeat(40) + "end"
        val model = open(SharePayload.Card("  $long \n", listOf(SharedPrayer("New One", null))))

        save(model)

        assertTrue(model.current.isSaved)
        assertEquals(long, text("SELECT Title FROM PrayerCard ORDER BY Id DESC LIMIT 1"))
        assertEquals("1", text("SELECT IsImported FROM PrayerCard ORDER BY Id DESC LIMIT 1"))
        assertEquals(listOf(1), saved)
    }

    @Test
    fun existingCardMovesDuplicates() {
        val model = open()

        chooseGeneral(model)

        assertEquals(listOf(SAMPLE), model.alreadyOnCard)
        assertEquals(listOf("New One"), model.titles)
    }

    @Test
    fun addBackMovesEntry() {
        val model = open()
        chooseGeneral(model)

        model.addBack(model.current.alreadyOnCard[0].id)
        settle()

        assertEquals(emptyList<String>(), model.alreadyOnCard)
        assertEquals(2, model.current.entries.size)
    }

    @Test
    fun `Add puts the last duplicate back and says its title`() {
        val model = open()
        chooseGeneral(model)
        val spoken = mutableListOf<String>()

        addBack(model.current.alreadyOnCard[0], model, "Added %1\$s") { spoken += it }
        settle()

        assertEquals(listOf("Added $SAMPLE"), spoken)
        assertEquals(emptyList<String>(), model.alreadyOnCard)
        assertEquals(listOf("New One", SAMPLE), model.titles)
    }

    @Test
    fun `Deleting an added back prayer returns it at its place with its text, and Save leaves it out`() {
        val model = open(TWO_ON_CARD)
        val count = "SELECT COUNT(*) FROM PrayerRequest WHERE PrayerCardId = $GENERAL"
        val before = text(count).toInt()
        chooseGeneral(model)
        model.addBack(0)
        model.current.entries.last().title.setTextAndPlaceCursorAtEnd("Edited Prayer")
        model.current.entries.last().details.setTextAndPlaceCursorAtEnd("Soon")
        val spoken = mutableListOf<String>()

        removePrayer(0, model.form, "Returned %1\$s") { spoken += it }
        settle()

        assertEquals(listOf("Returned Edited Prayer"), spoken)
        assertEquals(listOf("Edited Prayer", SAMPLE_AGAIN), model.alreadyOnCard)
        assertEquals("Soon", model.current.alreadyOnCard[0].details.text.toString())
        assertEquals(listOf("New One"), model.titles)
        save(model)
        assertEquals(before + 1, text(count).toInt())
    }

    @Test
    fun `The only added back prayer goes back, and can be added and returned again`() {
        val model = open(SharePayload.Request(SharedPrayer(SAMPLE, null)))
        chooseGeneral(model)
        model.form.addPrayer()
        model.addBack(0)
        model.form.removePrayer(1)

        assertEquals(0, model.form.removePrayer(0)?.id)
        settle()

        assertEquals(emptyList<String>(), model.titles)
        assertEquals(listOf(SAMPLE), model.alreadyOnCard)
        assertFalse(model.canSave)
        model.addBack(0)
        assertEquals(0, model.form.removePrayer(0)?.id)
        assertEquals(listOf(SAMPLE), model.alreadyOnCard)
    }

    @Test
    fun `Deleting a prayer that was not added back drops it and says nothing`() {
        val model = open()
        chooseGeneral(model)
        model.form.addPrayer()
        val spoken = mutableListOf<String>()

        removePrayer(1, model.form, "Returned %1\$s") { spoken += it }
        removePrayer(2, model.form, "Returned %1\$s") { spoken += it }

        assertEquals(emptyList<String>(), spoken)
        // The last one stays.
        assertEquals(listOf(""), model.titles)
        assertEquals(listOf(SAMPLE), model.alreadyOnCard)
    }

    @Test
    fun `The same card again keeps what was added back, and another choice forgets it`() {
        val model = open()
        chooseGeneral(model)
        model.addBack(0)

        model.form.selectCard(GENERAL, "General")
        settle()
        assertEquals(setOf(0), model.current.addedBack)

        model.form.chooseAddTo(QuickAddTo.NewCard)
        settle()

        assertEquals(emptySet<Int>(), model.current.addedBack)
        assertNull(model.form.removePrayer(0))
        assertEquals(listOf("New One"), model.titles)
        assertEquals(emptyList<String>(), model.alreadyOnCard)
    }

    @Test
    fun `A card whose prayers cannot be read leaves none counted as added back`() {
        val model = open()
        chooseGeneral(model)
        model.addBack(0)
        database.write { it.execSQL("ALTER TABLE PrayerRequest RENAME TO Gone") }

        model.form.selectCard(999, "Other")
        settle()

        assertNotNull(model.current.readFailure)
        assertEquals(listOf(SAMPLE, "New One"), model.titles)
        assertEquals(emptySet<Int>(), model.current.addedBack)
    }

    @Test
    fun `No prayer goes back while a save runs, and one still does after it fails`() {
        val model = open()
        chooseGeneral(model)
        model.addBack(0)
        database.write { it.execSQL("ALTER TABLE PrayerRequest RENAME TO Gone") }

        model.form.save()
        assertNull(model.form.removePrayer(0))
        assertEquals(listOf("New One", SAMPLE), model.titles)
        settle()

        assertNotNull(model.current.saveFailure)
        assertEquals(listOf("New One", SAMPLE), model.titles)
        assertEquals(0, model.form.removePrayer(0)?.id)
        assertEquals(listOf(SAMPLE), model.alreadyOnCard)
    }

    @Test
    fun `The draft brings back which prayers were added back`() {
        val id = create(PAYLOAD)
        val model = model(checkNotNull(read(drafts, id)))
        chooseGeneral(model)
        model.addBack(0)
        settle()

        val later = newDrafts()
        val restored = model(checkNotNull(read(later, id)), later)

        assertEquals(0, restored.form.removePrayer(0)?.id)
        assertEquals(listOf(SAMPLE), restored.alreadyOnCard)
        assertEquals(listOf("New One"), restored.titles)
    }

    @Test
    fun allDuplicatesDisablesSave() {
        val model = open(SharePayload.Request(SharedPrayer(SAMPLE, null)))

        chooseGeneral(model)

        assertEquals(emptyList<String>(), model.titles)
        assertFalse(model.canSave)
    }

    @Test
    fun emptyPayloadDisablesSave() {
        val model = open(SharePayload.Card("Empty", emptyList()))

        assertEquals("Empty", model.cardTitle)
        assertEquals(emptyList<String>(), model.titles)
        assertFalse(model.canSave)
    }

    @Test
    fun switchingBackRestoresTitleAndEdits() {
        val model = open()
        model.current.entries[0].title.setTextAndPlaceCursorAtEnd("Edited Prayer")
        chooseGeneral(model)

        model.form.chooseAddTo(QuickAddTo.NewCard)
        settle()

        assertEquals("Shared", model.cardTitle)
        assertEquals(listOf("Edited Prayer", "New One"), model.titles)
        assertEquals(emptyList<String>(), model.alreadyOnCard)
    }

    @Test
    fun saveExistingWritesOnlyToImport() {
        val model = open()
        val count = "SELECT COUNT(*) FROM PrayerRequest WHERE PrayerCardId = $GENERAL"
        val before = text(count).toInt()
        chooseGeneral(model)

        save(model)

        assertTrue(model.current.isSaved)
        assertEquals(before + 1, text(count).toInt())
    }

    @Test
    fun `A lock clears a protected pick and puts every prayer back with its edits`() {
        database.write { it.execSQL("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = $GENERAL") }
        session.toggle()
        val model = open()
        model.current.entries[1].title.setTextAndPlaceCursorAtEnd("Edited Prayer")
        chooseGeneral(model)
        assertEquals(listOf(SAMPLE), model.alreadyOnCard)

        session.relock()
        settle()

        assertNull(model.current.selectedCardId)
        assertNull(model.current.pickedCardTitle)
        assertEquals(listOf(SAMPLE, "Edited Prayer"), model.titles)
        assertEquals(emptyList<String>(), model.alreadyOnCard)
        assertFalse(model.canSave)
    }

    @Test
    fun `A lock keeps an unprotected pick and its duplicates`() {
        session.toggle()
        val model = open()
        chooseGeneral(model)

        session.relock()
        settle()

        assertEquals(GENERAL, model.current.selectedCardId)
        assertEquals(listOf(SAMPLE), model.alreadyOnCard)
    }

    @Test
    fun failedSaveKeepsEntries() {
        val model = open()
        model.form.chooseAddTo(QuickAddTo.ExistingCard)
        model.form.selectCard(999, "Missing")
        settle()

        save(model)

        assertFalse(model.current.isSaved)
        assertNotNull(model.current.saveFailure)
        assertEquals(2, model.current.entries.size + model.current.alreadyOnCard.size)
        assertTrue(File(folder.root, DRAFT_FILE).exists())
    }

    @Test
    fun `Save is off while the chosen card is matched`() {
        val model = open()
        model.form.chooseAddTo(QuickAddTo.ExistingCard)
        model.form.selectCard(GENERAL, "General")

        assertTrue(model.current.isMatching)
        assertFalse(model.canSave)
        settle()

        assertFalse(model.current.isMatching)
        assertTrue(model.canSave)
    }

    @Test
    fun `The draft brings back the form as it was left`() {
        val id = create(PAYLOAD)
        val model = model(checkNotNull(read(drafts, id)))
        model.current.entries[1].title.setTextAndPlaceCursorAtEnd("Edited Prayer")
        chooseGeneral(model)
        model.form.addPrayer()
        settle()
        model.current.entries.last().title.setTextAndPlaceCursorAtEnd("Typed")
        settle()

        val later = newDrafts()
        val restored = model(checkNotNull(read(later, id)), later)

        assertEquals(QuickAddTo.ExistingCard, restored.current.addTo)
        assertEquals(GENERAL, restored.current.selectedCardId)
        assertEquals("General", restored.current.pickedCardTitle)
        assertEquals(listOf("Edited Prayer", "Typed"), restored.titles)
        assertEquals(listOf(SAMPLE), restored.alreadyOnCard)
        restored.form.chooseAddTo(QuickAddTo.NewCard)
        settle()
        assertEquals("Shared", restored.cardTitle)
        assertEquals(listOf(SAMPLE, "Edited Prayer", "Typed"), restored.titles)
    }

    @Test
    fun `A new draft takes the place of the one before it`() {
        val first = create(PAYLOAD)
        val second = create(SharePayload.Request(SharedPrayer("Safe travel", null)))

        assertNull(read(drafts, first))
        drafts.close(first)
        settle()

        assertEquals("Safe travel", read(drafts, second)?.form?.cardTitle)
    }

    @Test
    fun `No write lands after the draft is closed`() {
        val id = create(PAYLOAD)
        val draft = checkNotNull(read(drafts, id))

        // Sent before the delete has run, as a change made while the screen closes is.
        drafts.close(id)
        drafts.keep(draft)
        settle()
        drafts.keep(draft)
        settle()

        assertFalse(File(folder.root, DRAFT_FILE).exists())
    }

    @Test
    fun `A draft that cannot be read is null`() {
        val id = create(PAYLOAD)
        File(folder.root, DRAFT_FILE).writeText("{")

        assertNull(read(drafts, id))
    }

    @Test
    fun `A save deletes the draft`() {
        val model = open()

        save(model)

        assertFalse(File(folder.root, DRAFT_FILE).exists())
    }

    @Test
    fun `A save of a new card names that card, Loose Cards and no lock`() {
        val model = open()

        save(model)

        val cardId = text("SELECT Id FROM PrayerCard ORDER BY Id DESC LIMIT 1").toLong()
        assertEquals(listOf(SavedImportCard(cardId, LOOSE_CARDS_ID, isHidden = false)), savedCards)
    }

    @Test
    fun `A save on an existing card names its collection`() {
        val box = CollectionStore(database).create("Shared box", NOW).id
        database.write { it.execSQL("UPDATE PrayerCard SET BoxId = $box WHERE Id = $GENERAL") }
        val model = open()
        chooseGeneral(model)

        save(model)

        assertEquals(listOf(SavedImportCard(GENERAL, box, isHidden = false)), savedCards)
    }

    @Test
    fun `A save to a protected card says that a locked session may not show it`() {
        database.write { it.execSQL("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = $GENERAL") }
        session.toggle()
        val model = open()
        chooseGeneral(model)

        save(model)

        assertTrue(savedCards.single().isHidden)
    }

    @Test
    fun `A save that fails names no card`() {
        val model = open()
        model.form.chooseAddTo(QuickAddTo.ExistingCard)
        model.form.selectCard(999, "Missing")
        settle()

        save(model)

        assertEquals(emptyList<SavedImportCard>(), savedCards)
    }

    @Test
    fun `A save whose card cannot be read is still a success and names no card`() {
        // Damages the card's row once its prayer is written, so that only a later read of it fails.
        database.write {
            it.execSQL(
                "CREATE TRIGGER damaged_card AFTER INSERT ON PrayerRequest BEGIN " +
                    "UPDATE PrayerCard SET CreatedAt = 'damaged' WHERE Id = NEW.PrayerCardId; END",
            )
        }
        val model = open(SharePayload.Request(SharedPrayer("New One", null)))

        save(model)

        assertTrue(model.current.isSaved)
        assertNull(model.current.saveFailure)
        assertEquals(listOf(1), saved)
        assertEquals(emptyList<SavedImportCard>(), savedCards)
        assertFalse(File(folder.root, DRAFT_FILE).exists())
    }

    private fun settle() {
        Snapshot.sendApplyNotifications()
        main.idle()
    }

    private fun create(payload: SharePayload, cardTitle: String? = null): String {
        val id = CoroutineScope(main.dispatcher).async { drafts.create(payload, cardTitle) }
        settle()
        return id.getCompleted()
    }

    private fun read(from: ConfirmImportDrafts, id: String): ConfirmImportDraft? {
        val draft = CoroutineScope(main.dispatcher).async { from.read(id) }
        settle()
        return draft.getCompleted()
    }

    private fun open(payload: SharePayload = PAYLOAD, cardTitle: String? = null): ConfirmImportModel =
        model(checkNotNull(read(drafts, create(payload, cardTitle))))

    @Test
    fun `No value of the form goes to the saved state, because the draft file keeps them`() {
        val savedState = SavedStateHandle()
        val model = model(checkNotNull(read(drafts, create(PAYLOAD))), savedState = savedState)
        model.current.entries[0].title.setTextAndPlaceCursorAtEnd("Typed Prayer")
        settle()

        assertFalse(SavedValuesKey in savedState.keys())
    }

    private fun model(
        draft: ConfirmImportDraft,
        from: ConfirmImportDrafts = drafts,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): ConfirmImportModel {
        val form = confirmImportForm(
            database = database,
            draft = draft,
            drafts = from,
            session = session,
            savedState = savedState,
            announce = { saved += it },
            ioDispatcher = main.dispatcher,
            onSaved = { savedCards += it },
        )
        val model = ConfirmImportModel(form, ImportResolver(database, MONTH_AND_DAY), main.dispatcher)
        form.load()
        settle()
        return model
    }

    private fun chooseGeneral(model: ConfirmImportModel) {
        model.form.chooseAddTo(QuickAddTo.ExistingCard)
        model.form.selectCard(GENERAL, "General")
        settle()
    }

    private fun save(model: ConfirmImportModel) {
        model.form.save()
        settle()
    }

    private fun text(sql: String): String = database.read { connection ->
        connection.prepare(sql).use {
            check(it.step())
            it.getText(0)
        }
    }

    private val ConfirmImportModel.current get() = form.state.value

    private val ConfirmImportModel.cardTitle get() = form.cardTitle.text.toString()

    private val ConfirmImportModel.titles get() = current.entries.titles()

    private val ConfirmImportModel.alreadyOnCard get() = current.alreadyOnCard.titles()

    private val ConfirmImportModel.canSave get() = current.canSave(cardTitle)

    private fun List<QuickAddEntry>.titles() = map { it.title.text.toString() }
}
