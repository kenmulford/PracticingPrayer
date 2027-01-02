package com.multithreadedllc.prayercards.`import`

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.multithreadedllc.prayercards.cards.LOOSE_CARDS_ID
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.prayerkit.`import`.ImportResolution
import com.multithreadedllc.prayercards.prayerkit.`import`.ImportResolver
import com.multithreadedllc.prayercards.prayerkit.`import`.ImportTarget
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddTarget
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.DatabaseQuickAddStore
import com.multithreadedllc.prayercards.prayers.QuickAddModel
import com.multithreadedllc.prayercards.prayers.QuickAddTo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The card that a save wrote, its collection, and whether a locked session may not show it. */
data class SavedImportCard(val cardId: Long, val collectionId: Long, val isHidden: Boolean)

/**
 * Confirm Import's form over [draft], whose text the draft file keeps and the saved instance state does not.
 * [onSaved] is called on [ioDispatcher] after a save whose card can be read.
 */
fun confirmImportForm(
    database: PrayerDatabase,
    draft: ConfirmImportDraft,
    drafts: ConfirmImportDrafts,
    session: ConfidentialSession,
    savedState: SavedStateHandle,
    announce: (savedCount: Int) -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    announceUnlock: () -> Unit = {},
    onSaved: (SavedImportCard) -> Unit = {},
): QuickAddModel {
    val resolver = ImportResolver(database, drafts.dateFormatter())
    return QuickAddModel(
        store = DatabaseQuickAddStore(database),
        session = session,
        savedState = savedState,
        announce = announce,
        saver = { request, now ->
            val prayers = request.prayers.map { SharedPrayer(it.title, it.details) }
            val result = when (val target = request.target) {
                is QuickAddTarget.NewCard -> resolver.save(
                    ImportResolution(ImportTarget.NewCard, prayers),
                    newCardTitle = target.title,
                    boxId = target.boxId,
                    now = now,
                )

                is QuickAddTarget.ExistingCard ->
                    resolver.save(ImportResolution(ImportTarget.ExistingCard(target.id), prayers), now = now)
            }
            // So that a screen restored after the app was stopped cannot save the same prayers again.
            drafts.close(draft.id)
            savedImportCard(database, result.cardId)?.let(onSaved)
            result.savedCount
        },
        ioDispatcher = ioDispatcher,
        draftStore = drafts.formStore(draft),
        announceUnlock = announceUnlock,
    )
}

// A failed read leaves the save a success, because the draft is deleted by then and nothing is lost.
private fun savedImportCard(database: PrayerDatabase, cardId: Long): SavedImportCard? = try {
    database.read { PrayerCardRecord.fetch(it, cardId) }?.let {
        SavedImportCard(cardId, it.boxId ?: LOOSE_CARDS_ID, ProtectedContent(database).hidesCard(cardId))
    }
} catch (_: Exception) {
    null
}

/** Sets aside the prayers of [form] that the chosen card already has. */
class ConfirmImportModel(
    val form: QuickAddModel,
    private val resolver: ImportResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    // At once, so that a lock which clears the pick is never missed.
    init {
        form.onTargetChange(::match)
    }

    fun addBack(id: Int) = form.addBack(id)

    private suspend fun match() {
        val state = form.state.value
        val cardId = state.selectedCardId.takeIf { state.addTo == QuickAddTo.ExistingCard }
        if (cardId == null) {
            form.setAside(null) { false }
            return
        }
        // The same card again, which keeps what was added back.
        if (cardId == state.matchedCardId) return
        val titles = (state.entries + state.alreadyOnCard).map { SharedPrayer(it.title.text.toString(), null) }
        val resolution = withContext(ioDispatcher) {
            resolver.resolve(SharePayload.Card("", titles), ImportTarget.ExistingCard(cardId))
        }
        if (resolution.lookupError != null) {
            form.setAside(null) { false }
            form.failRead(ChangeFailure(null))
            return
        }
        val onCard = resolution.alreadyOnCard.mapTo(mutableSetOf()) { it.title }
        form.setAside(cardId) { it in onCard }
    }
}
